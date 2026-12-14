package com.ch32studio

import android.content.Context
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * CH32 Studio toolchain host.
 *
 * Executable tools are launched only from Android's APK-extracted
 * nativeLibraryDir. Target-side runtime libraries and WCH SDK sources are
 * copied as data into app-private storage and verified against SHA256SUMS.
 */
class ToolchainRunner(context: Context) {
    private val appContext = context.applicationContext
    private val assets = appContext.assets
    private val nativeDir = File(appContext.applicationInfo.nativeLibraryDir).canonicalFile
    private val hostProbe = executable(HOST_PROBE_NAME)
    private val clang = executable(CLANG_NAME)
    private val linker = executable(LLD_NAME)
    private val linkerWrapper = executable(LLD_WRAPPER_NAME)
    private val objcopy = executable(OBJCOPY_NAME)
    private val sizeTool = executable(SIZE_NAME)
    private val readelf = executable(READELF_NAME)
    private val toolchainRoot = File(appContext.filesDir, "toolchain")
    private val sdkRoot = File(toolchainRoot, "sdk/ch32v003")
    private val libraryRoot = File(appContext.filesDir, "libraries")

    data class Result(val success: Boolean, val exitCode: Int?, val output: String)

    private data class CommandResult(val exitCode: Int?, val output: String) {
        val success: Boolean get() = exitCode == 0
    }

    fun checkInstalled(): Result {
        val missing = listOf(
            hostProbe, clang, linker, linkerWrapper, objcopy, sizeTool, readelf
        ).filterNot { it.isFile && it.canExecute() }
        if (missing.isNotEmpty()) {
            return Result(false, null, "Missing APK-bundled native tools: " +
                missing.joinToString { it.name } +
                "\nInstall the compiler-enabled CH32 Studio APK.")
        }
        val marker = runCatching { assets.open("toolchain/CH32_STUDIO_TOOLCHAIN.txt").close(); true }
            .getOrDefault(false)
        if (!marker) {
            return Result(false, null, "Native tools are packaged, but CH32 compiler data is missing from this APK.")
        }
        val sdkReady = File(toolchainRoot, "sdk/ch32v003/include/ch32v00x.h").isFile &&
            File(toolchainRoot, "lib/clang-runtimes/multilib.yaml").isFile
        return Result(
            true,
            0,
            "PASS: Android ARM64 tool executables are packaged.\n" +
                "CH32-aware Clang/LLD: present\n" +
                "Target: RV32EC + Zicsr / ILP32E\n" +
                "Target SDK/runtime data: " + if (sdkReady) "extracted and present" else "packaged; extraction on first build"
        )
    }

    /** Execute the small diagnostic binary and then verify that Clang accepts the exact MCU ABI. */
    fun runHostProbe(): Result {
        val probe = runCommand(
            hostProbe,
            listOf("--ch32-probe"),
            appContext.cacheDir,
            timeoutSeconds = 12
        )
        if (!probe.success) {
            return Result(false, probe.exitCode, "Native host probe failed.\n" + probe.output)
        }

        val install = ensureToolchainAssets()
        if (!install.success) return install

        val testDir = File(appContext.cacheDir, "ch32-abi-check").apply { mkdirs() }
        val source = File(testDir, "abi-check.c")
        source.writeText("volatile unsigned int test_value; int main(void) { return (int)test_value; }\n")
        val objectFile = File(testDir, "abi-check.o")
        val compile = runCommand(
            clang,
            compilerBaseArgs() + listOf("-c", source.absolutePath, "-o", objectFile.absolutePath),
            testDir,
            timeoutSeconds = 30
        )
        val combined = buildString {
            append(probe.output)
            append("\nCompiler ABI check:\n")
            append(compile.output)
        }
        return Result(compile.success, compile.exitCode, if (compile.success) {
            "PASS: Android ARM64 executable launched.\n" +
                "PASS: bundled Clang accepts RV32EC/ILP32E and produced an object file.\n" +
                combined
        } else {
            "FAIL: Android host probe passed but compiler ABI check failed.\n$combined"
        })
    }

    /**
     * Compile the current editor source together with the pinned WCH startup,
     * clock initialisation and RCC implementation, then generate ELF/HEX/BIN.
     */

    /**
     * Compile every C source in the project workspace and installed C library
     * packages. The selected target SDK supplies startup, system clock and
     * peripheral support. Build outputs remain separate from editable files.
     */
    fun buildProject(
        projectName: String,
        source: String,
        workspaceRoot: File = File(appContext.filesDir, "projects/" + projectName)
    ): Result {
        if (!projectName.matches(Regex("[A-Za-z0-9_-]{1,40}"))) {
            return Result(false, null, "Invalid project name.")
        }
        val installed = ensureToolchainAssets()
        if (!installed.success) return installed

        return try {
            val expectedWorkspace = File(appContext.filesDir, "projects/" + projectName).canonicalFile
            val userRoot = workspaceRoot.canonicalFile
            if (userRoot != expectedWorkspace || !userRoot.isDirectory) {
                return Result(false, null, "Refusing to build outside the selected project workspace.")
            }

            val projectRoot = File(appContext.filesDir, "build/" + projectName).canonicalFile
            val buildBase = File(appContext.filesDir, "build").canonicalFile
            if (projectRoot.parentFile != buildBase) {
                return Result(false, null, "Refusing to build outside the app-private build directory.")
            }
            projectRoot.mkdirs()

            val sourceFile = File(userRoot, "main.c")
            atomicWrite(sourceFile, source)
            val common = compilerBaseArgs()
            val sdkInclude = File(sdkRoot, "include")
            val startup = File(sdkRoot, "startup/startup_ch32v00x.S")
            val system = File(sdkRoot, "system/system_ch32v00x.c")
            val rcc = File(sdkRoot, "peripheral/ch32v00x_rcc.c")
            val linkerScript = File(sdkRoot, "linker/ch32v003f4p6.ld")
            val required = listOf(startup, system, rcc, linkerScript, File(sdkInclude, "ch32v00x.h"))
            val missing = required.filterNot { it.isFile }
            if (missing.isNotEmpty()) {
                return Result(false, null, "WCH target SDK files missing: " + missing.joinToString { it.path })
            }

            val projectSources = userRoot.walkTopDown()
                .filter { it.isFile && it.extension.equals("c", ignoreCase = true) }
                .filter { it.canonicalFile.toPath().startsWith(userRoot.toPath()) }
                .sortedBy { it.relativeTo(userRoot).invariantSeparatorsPath }
                .toList()
            val packageDirectories = libraryRoot.listFiles()
                ?.filter { it.isDirectory && !it.name.startsWith(".") }
                ?: emptyList()
            val librarySources = packageDirectories.flatMap { packageDirectory ->
                packageDirectory.walkTopDown()
                    .filter { it.isFile && it.extension.equals("c", ignoreCase = true) }
                    .filter { it.canonicalFile.toPath().startsWith(packageDirectory.canonicalFile.toPath()) }
                    .toList()
            }.sortedBy { it.absolutePath }

            require(projectSources.any { it.canonicalFile == sourceFile.canonicalFile }) {
                "Project main.c was not found in the workspace."
            }
            require(projectSources.size + librarySources.size <= 128) {
                "Project and library source count exceeds the 128-file build limit."
            }
            val oversized = (projectSources + librarySources).firstOrNull { it.length() > MAX_SOURCE_FILE_BYTES }
            require(oversized == null) { "Source file exceeds the 2 MB build limit: " + oversized?.name }

            val includeDirectories = linkedSetOf<File>()
            includeDirectories += sdkInclude
            includeDirectories += userRoot
            userRoot.walkTopDown()
                .filter { it.isFile && it.extension.equals("h", ignoreCase = true) }
                .forEach { includeDirectories += it.parentFile }
            for (packageDirectory in packageDirectories) {
                val include = File(packageDirectory, "include")
                val src = File(packageDirectory, "src")
                if (include.isDirectory) includeDirectories += include
                if (src.isDirectory) includeDirectories += src
                packageDirectory.walkTopDown()
                    .filter { it.isFile && it.extension.equals("h", ignoreCase = true) }
                    .forEach { includeDirectories += it.parentFile }
            }
            val includeArgs = includeDirectories
                .filter { it.isDirectory }
                .map { "-I" + it.absolutePath }

            val log = StringBuilder()
            fun compileObject(name: String, input: File, output: File): CommandResult {
                val result = runCommand(
                    clang,
                    common + includeArgs + listOf("-c", input.absolutePath, "-o", output.absolutePath),
                    projectRoot,
                    timeoutSeconds = 45
                )
                log.append("\n[").append(name).append("]\n").append(result.output)
                return result
            }

            val startupObj = File(projectRoot, "startup.o")
            val systemObj = File(projectRoot, "system.o")
            val rccObj = File(projectRoot, "rcc.o")
            val fixedObjects = listOf(
                Triple("WCH startup", startup, startupObj),
                Triple("WCH SystemInit", system, systemObj),
                Triple("WCH RCC driver", rcc, rccObj)
            )
            for ((label, input, output) in fixedObjects) {
                val result = compileObject(label, input, output)
                if (!result.success) {
                    return Result(false, result.exitCode, "BUILD FAILED: " + label + "\n" + log)
                }
            }

            val userObjects = mutableListOf<File>()
            fun compileSources(files: List<File>, prefix: String, base: File?) {
                for (input in files) {
                    val relative = if (base != null) input.relativeTo(base).invariantSeparatorsPath
                        else input.absolutePath
                    val objectName = prefix + "-" + sha256(relative.toByteArray(Charsets.UTF_8)).take(16) + ".o"
                    val output = File(projectRoot, "objects/" + objectName)
                    output.parentFile?.mkdirs()
                    val label = prefix + ": " + relative
                    val result = compileObject(label, input, output)
                    if (!result.success) {
                        throw BuildStepException(label, result.exitCode, log.toString())
                    }
                    userObjects += output
                }
            }
            try {
                compileSources(projectSources, "project", userRoot)
                for (packageDirectory in packageDirectories) {
                    val sources = librarySources.filter {
                        it.canonicalFile.toPath().startsWith(packageDirectory.canonicalFile.toPath())
                    }
                    compileSources(sources, "lib-" + packageDirectory.name, packageDirectory)
                }
            } catch (failure: BuildStepException) {
                return Result(false, failure.exitCode, "BUILD FAILED: " + failure.step + "\n" + failure.log)
            }

            val elf = File(projectRoot, "firmware.elf")
            val map = File(projectRoot, "firmware.map")
            val objectArguments = listOf(startupObj, systemObj, rccObj)
                .plus(userObjects)
                .map { it.absolutePath }
            val runtimeLibrary = File(toolchainRoot, "lib/clang-runtimes/rv32ec/ilp32e/lib")
            val linkArgs = common + includeArgs + listOf(
                "-L" + runtimeLibrary.absolutePath,
                "-nostdlib",
                "-fuse-ld=lld",
                "--ld-path=" + linkerWrapper.absolutePath,
                "-Wl,-T," + linkerScript.absolutePath,
                "-Wl,--gc-sections",
                "-Wl,--build-id=none",
                "-Wl,-Map," + map.absolutePath
            ) + objectArguments + listOf(
                "-lc",
                "-lclang_rt.builtins",
                "-o",
                elf.absolutePath
            )
            val link = runCommand(
                clang,
                linkArgs,
                projectRoot,
                timeoutSeconds = 60,
                extraEnvironment = mapOf("CH32_LLD_REAL" to linker.absolutePath)
            )
            log.append("\n[Link]\n").append(link.output)
            if (!link.success || !elf.isFile || elf.length() == 0L) {
                return Result(false, link.exitCode, "LINK FAILED\n" + log)
            }

            val hex = File(projectRoot, "firmware.hex")
            val bin = File(projectRoot, "firmware.bin")
            val hexResult = runCommand(
                objcopy, listOf("-O", "ihex", elf.absolutePath, hex.absolutePath),
                projectRoot, timeoutSeconds = 30
            )
            log.append("\n[ELF to Intel HEX]\n").append(hexResult.output)
            if (!hexResult.success || !hex.isFile || hex.length() == 0L) {
                return Result(false, hexResult.exitCode, "HEX export failed.\n" + log)
            }

            val binResult = runCommand(
                objcopy, listOf("-O", "binary", elf.absolutePath, bin.absolutePath),
                projectRoot, timeoutSeconds = 30
            )
            log.append("\n[ELF to BIN]\n").append(binResult.output)
            if (!binResult.success || !bin.isFile || bin.length() == 0L || bin.length() > 16L * 1024L) {
                return Result(false, binResult.exitCode, "BIN export failed or exceeded the 16 KB Flash limit.\n" + log)
            }

            val header = runCommand(
                readelf, listOf("--file-header", elf.absolutePath),
                projectRoot, timeoutSeconds = 15
            )
            log.append("\n[ELF header]\n").append(header.output)
            if (!header.success || !header.output.contains("ELF32") ||
                !header.output.contains("RISC-V", ignoreCase = true) ||
                !header.output.contains("RVE")) {
                return Result(false, header.exitCode, "ELF header validation failed or ILP32E RVE flag is missing.\n" + log)
            }

            val size = runCommand(sizeTool, listOf(elf.absolutePath), projectRoot, timeoutSeconds = 15)
            log.append("\n[Memory usage]\n").append(size.output)
            if (!size.success) return Result(false, size.exitCode, "Could not inspect firmware size.\n" + log)

            val sourceTreeDigest = treeSha256(userRoot, setOf("c", "h", "s", "inc"))
            val libraryTreeDigest = treeSha256(libraryRoot, null)
            File(projectRoot, ".ch32-build-manifest").writeText(
                "format=2\n" +
                    "target=CH32V003F4P6\n" +
                    "flash_base=0x08000000\n" +
                    "source_sha256=" + sha256(sourceFile) + "\n" +
                    "workspace_sha256=" + sourceTreeDigest + "\n" +
                    "libraries_sha256=" + libraryTreeDigest + "\n" +
                    "elf_sha256=" + sha256(elf) + "\n" +
                    "hex_sha256=" + sha256(hex) + "\n" +
                    "bin_sha256=" + sha256(bin) + "\n"
            )

            Result(
                true,
                0,
                "BUILD SUCCESS\n" +
                    "Target: CH32V003F4P6 / RV32EC / ILP32E\n" +
                    "Project C sources: " + projectSources.size + "\n" +
                    "Installed library C sources: " + librarySources.size + "\n" +
                    "Installed library include paths: " + includeDirectories.size + "\n" +
                    "Flash limit: 16 KB; SRAM limit: 2 KB (linker assertions active)\n" +
                    "ELF: " + elf.absolutePath + " (" + elf.length() + " bytes)\n" +
                    "HEX: " + hex.absolutePath + " (" + hex.length() + " bytes)\n" +
                    "BIN: " + bin.absolutePath + " (" + bin.length() + " bytes)\n" +
                    "MAP: " + map.absolutePath + "\n" + log.toString()
            )
        } catch (error: Exception) {
            Result(false, null, "Build failed: " + error.javaClass.simpleName + ": " + error.message)
        }
    }

    private class BuildStepException(
        val step: String,
        val exitCode: Int?,
        val log: String
    ) : RuntimeException(step)
    
    /** Verifies all project sources, installed library contents and firmware outputs. */
    fun verifyBuiltFirmware(
        projectName: String,
        source: String,
        workspaceRoot: File = File(appContext.filesDir, "projects/" + projectName)
    ): Result {
        if (!projectName.matches(Regex("[A-Za-z0-9_-]{1,40}"))) {
            return Result(false, null, "Invalid project name.")
        }
        return try {
            val root = File(appContext.filesDir, "build/" + projectName).canonicalFile
            val buildRoot = File(appContext.filesDir, "build").canonicalFile
            if (root.parentFile != buildRoot) return Result(false, null, "Unsafe firmware path.")
            val expectedWorkspace = File(appContext.filesDir, "projects/" + projectName).canonicalFile
            val userRoot = workspaceRoot.canonicalFile
            if (userRoot != expectedWorkspace || !userRoot.isDirectory) {
                return Result(false, null, "Unsafe project workspace.")
            }
            val manifest = File(root, ".ch32-build-manifest")
            if (!manifest.isFile) return Result(false, null, "No verified build manifest. Build the current project first.")
            val fields = manifest.readLines().mapNotNull { line ->
                val split = line.indexOf('=')
                if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
            }.toMap()
            if (fields["format"] != "2" || fields["target"] != "CH32V003F4P6" ||
                fields["flash_base"] != "0x08000000") {
                return Result(false, null, "Firmware manifest is invalid or targets a different MCU. Rebuild the project.")
            }
            val sourceFile = File(userRoot, "main.c")
            val elf = File(root, "firmware.elf")
            val hex = File(root, "firmware.hex")
            val bin = File(root, "firmware.bin")
            val sourceDigest = sha256(source.toByteArray(Charsets.UTF_8))
            if (!sourceFile.isFile || fields["source_sha256"] != sourceDigest ||
                sha256(sourceFile) != sourceDigest) {
                return Result(false, null, "Project main.c differs from the last successful build. Rebuild before flashing.")
            }
            if (fields["workspace_sha256"] != treeSha256(userRoot, setOf("c", "h", "s", "inc"))) {
                return Result(false, null, "Project source or header files changed after build. Rebuild before flashing.")
            }
            if (fields["libraries_sha256"] != treeSha256(libraryRoot, null)) {
                return Result(false, null, "Installed libraries changed after build. Rebuild before flashing.")
            }
            for ((key, file) in listOf("elf_sha256" to elf, "hex_sha256" to hex, "bin_sha256" to bin)) {
                if (!file.isFile || file.length() == 0L || fields[key] != sha256(file)) {
                    return Result(false, null, "Firmware output integrity check failed: " + file.name + ". Rebuild before flashing.")
                }
            }
            if (bin.length() > 16L * 1024L) return Result(false, null, "Firmware exceeds the 16 KB Flash limit.")
            Result(true, 0, "PASS: project sources, installed libraries and ELF/HEX/BIN match the successful build manifest.")
        } catch (error: Exception) {
            Result(false, null, "Firmware verification failed: " + error.message)
        }
    }

    private val MAX_SOURCE_FILE_BYTES = 2L * 1024L * 1024L

    private fun compilerBaseArgs(): List<String> = listOf(
        "--target=riscv32-unknown-elf",
        "-march=rv32ec_zicsr",
        "-mabi=ilp32e",
        "-Oz",
        "-g0",
        "-ffreestanding",
        "-fno-builtin",
        "-fno-common",
        "-fno-stack-protector",
        "-ffunction-sections",
        "-fdata-sections",
        "-fno-unwind-tables",
        "-fno-asynchronous-unwind-tables",
        // The Android-hosted clang executable lives in nativeLibraryDir, while
        // target runtimes are verified data in app-private storage. Do not pass
        // this directory as --sysroot: it is a Clang multilib bundle, not a
        // conventional sysroot. Resolve the selected CH32V003 multilib explicitly.
        "-I${File(toolchainRoot, "lib/clang-runtimes/common/include").absolutePath}",
        "-resource-dir=${File(toolchainRoot, "lib/clang/23").absolutePath}"
    )

    private fun ensureToolchainAssets(): Result {
        return try {
            if (File(toolchainRoot, "SHA256SUMS").isFile &&
                File(sdkRoot, "include/ch32v00x.h").isFile &&
                verifyChecksums(toolchainRoot).success
            ) {
                return Result(true, 0, "PASS: previously installed toolchain data passed SHA-256 verification.")
            }
            val manifest = "toolchain/SHA256SUMS"
            assets.open("toolchain/CH32_STUDIO_TOOLCHAIN.txt").close()
            assets.open(manifest).close()
            val staging = File(appContext.filesDir, "toolchain-installing")
            if (staging.exists()) staging.deleteRecursively()
            staging.mkdirs()
            copyAssetTree("toolchain", staging)
            val verification = verifyChecksums(staging)
            if (!verification.success) {
                staging.deleteRecursively()
                return verification
            }
            val sdkHeader = File(staging, "sdk/ch32v003/include/ch32v00x.h")
            val runtimeManifest = File(staging, "lib/clang-runtimes/multilib.yaml")
            if (!sdkHeader.isFile || !runtimeManifest.isFile) {
                staging.deleteRecursively()
                return Result(false, null, "Toolchain package is incomplete: WCH SDK or RV32EC multilib is missing.")
            }
            if (toolchainRoot.exists() && !toolchainRoot.deleteRecursively()) {
                staging.deleteRecursively()
                return Result(false, null, "Could not replace the previous toolchain data.")
            }
            if (!staging.renameTo(toolchainRoot)) {
                staging.deleteRecursively()
                return Result(false, null, "Could not install toolchain data into app-private storage.")
            }
            Result(true, 0, "PASS: offline target SDK and runtime data installed and SHA-256 verified.")
        } catch (error: Exception) {
            Result(false, null, "Toolchain data installation failed: ${error.message}")
        }
    }

    private fun copyAssetTree(assetPath: String, target: File) {
        val children = assets.list(assetPath) ?: emptyArray()
        if (children.isNotEmpty()) {
            if (!target.exists() && !target.mkdirs()) error("Could not create ${target.path}")
            for (child in children) {
                copyAssetTree("$assetPath/$child", File(target, child))
            }
            // Android's asset packaging omits Clang's cuda_wrappers/__utility
            // directory. The build stages that one directory as "utility";
            // restore the exact LLVM resource-header path in app-private data.
            if (assetPath == "toolchain/lib/clang/23/include/cuda_wrappers") {
                val packaged = File(target, "utility")
                val restored = File(target, "__utility")
                if (packaged.isDirectory && !restored.exists()) {
                    packaged.copyRecursively(restored, overwrite = false)
                }
            }
            return
        }

        try {
            assets.open(assetPath).use { input ->
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { output ->
                    input.copyTo(output)
                    output.fd.sync()
                }
            }
        } catch (_: FileNotFoundException) {
            if (!target.exists() && !target.mkdirs()) error("Could not create ${target.path}")
        }
    }

    private fun verifyChecksums(root: File): Result {
        val manifest = File(root, "SHA256SUMS")
        if (!manifest.isFile) return Result(false, null, "Toolchain SHA256SUMS manifest is missing.")
        val lines = manifest.readLines()
        if (lines.isEmpty()) return Result(false, null, "Toolchain SHA256SUMS manifest is empty.")
        for (line in lines) {
            val match = Regex("^([a-fA-F0-9]{64})\\s+\\*?(.*)$").matchEntire(line.trim())
                ?: return Result(false, null, "Malformed checksum manifest entry.")
            val expected = match.groupValues[1].lowercase()
            val relative = match.groupValues[2].removePrefix("./")
            if (relative.isBlank() || relative.contains("..") || relative.startsWith("/")) {
                return Result(false, null, "Unsafe path in toolchain checksum manifest.")
            }
            val file = File(root, relative).canonicalFile
            if (!file.toPath().startsWith(root.canonicalFile.toPath()) || !file.isFile) {
                return Result(false, null, "Missing or unsafe toolchain data file: $relative")
            }
            val actual = sha256(file)
            if (actual != expected) return Result(
                false, null, "SHA-256 mismatch for $relative (expected $expected, got $actual)."
            )
        }
        return Result(true, 0, "Toolchain file hashes verified (${lines.size} files).")
    }


    private fun treeSha256(root: File, extensions: Set<String>?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        if (root.isDirectory) {
            root.walkTopDown()
                .filter { it.isFile }
                .filter { it.canonicalFile.toPath().startsWith(root.canonicalFile.toPath()) }
                .filter { extensions == null || it.extension.lowercase() in extensions }
                .sortedBy { it.relativeTo(root).invariantSeparatorsPath }
                .forEach { file ->
                    digest.update(file.relativeTo(root).invariantSeparatorsPath.toByteArray(Charsets.UTF_8))
                    digest.update(0)
                    file.inputStream().use { input ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            digest.update(buffer, 0, count)
                        }
                    }
                }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        return digest.digest(bytes).joinToString("") { "%02x".format(it) }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun runCommand(
        executable: File,
        arguments: List<String>,
        workingDirectory: File,
        timeoutSeconds: Long,
        extraEnvironment: Map<String, String> = emptyMap()
    ): CommandResult {
        val safeExecutable = executable.canonicalFile
        if (safeExecutable.parentFile != nativeDir || !safeExecutable.isFile || !safeExecutable.canExecute()) {
            return CommandResult(null, "Refusing to execute an unbundled or non-executable tool: ${executable.path}")
        }
        val logFile = File(workingDirectory, "command-${System.nanoTime()}.log")
        return try {
            val process = ProcessBuilder(listOf(safeExecutable.absolutePath) + arguments)
                .directory(workingDirectory)
                .redirectErrorStream(true)
                .redirectOutput(logFile)
                .apply {
                    environment()["TMPDIR"] = appContext.cacheDir.absolutePath
                    environment()["HOME"] = appContext.filesDir.absolutePath
                    environment()["CH32_TOOLCHAIN_ROOT"] = toolchainRoot.absolutePath
                    environment().putAll(extraEnvironment)
                }
                .start()
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
                return CommandResult(null, "Timed out after $timeoutSeconds seconds.")
            }
            val output = if (logFile.isFile) logFile.readText().takeLast(30000) else "(no output)"
            logFile.delete()
            CommandResult(process.exitValue(), output)
        } catch (error: Exception) {
            CommandResult(null, "Could not run ${executable.name}: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    private fun atomicWrite(target: File, value: String) {
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temporary).use { stream ->
            stream.write(value.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        try {
            java.nio.file.Files.move(
                temporary.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            java.nio.file.Files.move(
                temporary.toPath(), target.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING
            )
        }
    }

    private fun executable(name: String) = File(nativeDir, name)

    companion object {
        private const val HOST_PROBE_NAME = "libch32-host-probe.so"
        private const val CLANG_NAME = "libch32clang.so"
        private const val LLD_NAME = "libch32ldlld.so"
        private const val LLD_WRAPPER_NAME = "libch32ldwrapper.so"
        private const val OBJCOPY_NAME = "libch32objcopy.so"
        private const val SIZE_NAME = "libch32size.so"
        private const val READELF_NAME = "libch32readelf.so"
    }
}
