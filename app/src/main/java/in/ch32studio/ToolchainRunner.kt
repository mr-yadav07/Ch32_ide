package com.ch32studio

import android.content.Context
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Return the first absent or changed manifest field. Keeping this comparison
 * pure makes firmware freshness rules independently regression-testable.
 */
internal fun firstBuildManifestMismatch(
    actual: Map<String, String>,
    expected: Map<String, String>
): String? = expected.entries.firstOrNull { (key, value) -> actual[key] != value }?.key

internal data class BuildInputFingerprint(
    val project: String,
    val libraries: String,
    val sdk: String,
    val runtime: String,
    val resources: String,
    val nativeTools: String,
    val studio: String
)

internal fun buildInputsChanged(
    before: BuildInputFingerprint,
    after: BuildInputFingerprint
): Boolean = before != after

/** Validate SDK source files and include roots according to their actual filesystem types. */
internal fun hasRequiredMcuTargetResources(
    sdkRoot: File,
    target: McuEnvironmentDescriptor
): Boolean {
    val requiredFiles = listOf(
        File(sdkRoot, "${target.includeDirectory}/${target.deviceHeader}"),
        File(sdkRoot, target.startupSource),
        File(sdkRoot, target.linkerScript)
    ) + target.systemSources.map { File(sdkRoot, it) } +
        target.peripheralSources.map { File(sdkRoot, it) }
    val includeDirectoriesPresent = target.additionalIncludeDirectories.all {
        File(sdkRoot, it).isDirectory
    }
    return requiredFiles.all { it.isFile } && includeDirectoriesPresent
}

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
    private val cancellation = BuildCancellationToken()
    @Volatile private var activeProcess: Process? = null

    data class Result(val success: Boolean, val exitCode: Int?, val output: String)

    /** Prepare shared compiler data and the selected MCU's verified resource packages. */
    @Synchronized
    fun prepareTargetEnvironment(targetId: String): Result {
        val environment = McuEnvironmentCatalog.resolve(targetId)
            ?: return Result(false, null, "No MCU environment is registered for $targetId.")
        return ensureToolchainAssets(environment)
    }

    /**
     * Compile and link the selected target's startup, system and peripheral
     * sources without creating a project firmware manifest or enabling builds.
     * This is a resource/backend diagnostic, not a production-support switch.
     */
    @Synchronized
    fun probeTargetEnvironment(targetId: String): Result {
        prepareBuild()
        val environment = McuEnvironmentCatalog.resolve(targetId)
            ?: return Result(false, null, "No MCU environment is registered for $targetId.")
        val install = ensureToolchainAssets(environment)
        if (!install.success) return install
        val target = environment.target
        val sdkRoot = File(toolchainRoot, target.sdkRoot)
        val includeRoot = File(sdkRoot, target.includeDirectory)
        val linkerScript = File(sdkRoot, target.linkerScript)
        val sources = listOf(File(sdkRoot, target.startupSource)) +
            target.systemSources.map { File(sdkRoot, it) } +
            target.peripheralSources.map { File(sdkRoot, it) }
        val required = listOf(File(includeRoot, target.deviceHeader), linkerScript) + sources
        val missing = required.filterNot { it.isFile }
        if (missing.isNotEmpty()) {
            return Result(false, null, "MCU backend probe cannot start; missing resources: " +
                missing.joinToString { it.relativeToOrSelf(toolchainRoot).path })
        }

        val work = File(appContext.cacheDir, "mcu-probe-${target.targetId.lowercase()}")
        if (work.exists() && !work.deleteRecursively()) {
            return Result(false, null, "Could not clear the previous MCU backend probe directory.")
        }
        if (!work.mkdirs() && !work.isDirectory) {
            return Result(false, null, "Could not create MCU backend probe directory.")
        }
        return try {
            val includeArgs = (listOf(includeRoot) +
                target.additionalIncludeDirectories.map { File(sdkRoot, it) })
                .distinct()
                .map { "-I${it.absolutePath}" }
            val common = compilerBaseArgs(target)
            val objects = mutableListOf<File>()
            val probeMain = File(work, "probe.c")
            probeMain.writeText(
                "#include <${target.deviceHeader}>\n" +
                    "int main(void) { for (;;) { } return 0; }\n"
            )
            val allSources = sources + probeMain
            for ((index, source) in allSources.withIndex()) {
                val output = File(work, "probe_$index.o")
                val result = runCommand(
                    clang,
                    common + includeArgs + listOf("-c", source.absolutePath, "-o", output.absolutePath),
                    work,
                    timeoutSeconds = 45
                )
                if (!result.success || !output.isFile) {
                    return Result(false, result.exitCode, "MCU compile probe failed for ${source.name}:\n${result.output}")
                }
                objects += output
            }
            val runtimeLib = File(toolchainRoot, "lib/clang-runtimes/${target.runtimeMultilib}/lib")
            val elf = File(work, "probe.elf")
            val args = common + includeArgs + listOf(
                "-L${runtimeLib.absolutePath}",
                "-nostdlib",
                "-fuse-ld=lld",
                "--ld-path=${linkerWrapper.absolutePath}",
                "-Wl,-T,${linkerScript.absolutePath}",
                "-Wl,--gc-sections",
                "-Wl,--build-id=none"
            ) + objects.map { it.absolutePath } +
                runtimeLinkArgs(target.runtimeLibraries) +
                listOf("-o", elf.absolutePath)
            val link = runCommand(
                clang,
                args,
                work,
                timeoutSeconds = 90,
                extraEnvironment = mapOf("CH32_LLD_REAL" to linker.absolutePath)
            )
            if (!link.success || !elf.isFile || elf.length() == 0L) {
                return Result(false, link.exitCode, "MCU link probe failed:\n${link.output}")
            }
            val header = runCommand(readelf, listOf("--file-header", elf.absolutePath), work, 15)
            if (!header.success || !header.output.contains("ELF32") ||
                !header.output.contains(target.elfMachine, ignoreCase = true) ||
                !header.output.contains(target.expectedElfFlags)
            ) {
                return Result(false, header.exitCode, "MCU probe ELF ABI validation failed:\n${header.output}")
            }
            val size = runCommand(sizeTool, listOf(elf.absolutePath), work, 15)
            if (!size.success) return Result(false, size.exitCode, "MCU probe size check failed:\n${size.output}")
            Result(true, 0,
                "PASS: ${target.targetId} SDK sources compiled and linked.\n" +
                    "ISA/ABI: ${target.march} / ${target.mabi}\n" +
                    "Memory layout: ${target.flashBytes / 1024} KB Flash / ${target.ramBytes / 1024} KB SRAM\n" +
                    "ELF: ${elf.length()} bytes\n${size.output}")
        } catch (error: Exception) {
            Result(false, null, "MCU backend probe failed: ${error.message}")
        }
    }

    /** Stop the active compiler/linker process without touching an attached MCU. */
    @Synchronized
    fun prepareBuild() {
        cancellation.reset()
    }

    fun cancelBuild() {
        cancellation.requestCancellation()
        activeProcess?.let { process ->
            runCatching { process.destroy() }
            Thread {
                runCatching { if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly() }
            }.apply { isDaemon = true; name = "CH32-Studio-Cancel-Build"; start() }
        }
    }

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
        val commonReady = File(toolchainRoot, "lib/clang-runtimes/multilib.yaml").isFile &&
            File(toolchainRoot, "lib/clang/23/include/stddef.h").isFile
        return Result(
            true,
            0,
            "PASS: Android ARM64 tool executables are packaged.\n" +
                "CH32-aware Clang/LLD: present\n" +
                "Shared Clang resources: " + (if (commonReady) "installed" else "packaged; extraction on first target build") +
                "\nMCU SDKs: installed on target selection; build/flash availability is target-specific."
        )
    }

    /** Execute the small diagnostic binary and then verify that Clang accepts the exact MCU ABI. */
    @Synchronized
    fun runHostProbe(): Result {
        prepareBuild()
        val probe = runCommand(
            hostProbe,
            listOf("--ch32-probe"),
            appContext.cacheDir,
            timeoutSeconds = 12
        )
        if (!probe.success) {
            return Result(false, probe.exitCode, "Native host probe failed.\n" + probe.output)
        }

        val install = ensureToolchainAssets(requireNotNull(McuEnvironmentCatalog.resolve(McuTargetProfiles.DEFAULT_ID)))
        if (!install.success) return install

        val testDir = File(appContext.cacheDir, "ch32-abi-check")
        if (!testDir.mkdirs() && !testDir.isDirectory) {
            return Result(false, null, "Could not create the compiler ABI-check directory.")
        }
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
    /** Backwards-compatible single-file build entry point. */
    @Synchronized
    fun buildProject(projectName: String, source: String): Result {
        prepareBuild()
        val workspace = File(appContext.filesDir, "projects/$projectName")
        return try {
            if (!workspace.isDirectory) return Result(false, null, "Project workspace does not exist.")
            atomicWrite(File(workspace, "main.c"), source)
            buildProject(projectName, workspace, emptyList(), McuTargetProfiles.DEFAULT_ID)
        } catch (error: Exception) {
            Result(false, null, "Could not prepare project source: ${error.message}")
        }
    }

    /**
     * Build every C/assembly source in the project and attached library roots.
     * Project and library files are fingerprinted into the flash manifest.
     */
    @Synchronized
    fun buildProject(
        projectName: String,
        workspace: File,
        libraryRoots: List<File>,
        targetId: String = McuTargetProfiles.DEFAULT_ID,
        onOutput: (String) -> Unit = {},
        buildConfig: ProjectBuildConfig = ProjectBuildConfig()
    ): Result {
        val environment = McuEnvironmentCatalog.resolve(targetId)
            ?: return Result(false, null, "No MCU environment is registered for $targetId.")
        if (!environment.target.buildEnabled) {
            return Result(false, null, "The MCU environment for $targetId is registered but its build backend is not validated/enabled.")
        }
        val targetProfile = requireNotNull(McuTargetProfiles.find(targetId))
        val sdkRoot = File(toolchainRoot, environment.target.sdkRoot)
        if (!projectName.matches(Regex("[A-Za-z0-9_-]{1,40}"))) {
            return Result(false, null, "Invalid project name.")
        }
        if (cancellation.isCancellationRequested()) return Result(false, null, "BUILD CANCELLED before compilation started.")
        onOutput("[Build] Checking Android compiler and $targetId environment...\n")
        val installed = ensureToolchainAssets(environment)
        if (!installed.success) {
            onOutput(installed.output + "\n")
            return installed
        }
        onOutput(installed.output + "\n")

        return try {
            val projectsRoot = File(appContext.filesDir, "projects").canonicalFile
            val projectRoot = workspace.canonicalFile
            if (projectRoot.parentFile != projectsRoot || !projectRoot.isDirectory) {
                return Result(false, null, "Refusing to build outside the selected app-private project.")
            }
            val safeLibraries = libraryRoots.map { it.canonicalFile }
            val librariesRoot = File(appContext.filesDir, "libraries").canonicalFile
            if (safeLibraries.any { !it.toPath().startsWith(librariesRoot.toPath()) || !it.isDirectory }) {
                return Result(false, null, "A selected library path is outside the installed library store.")
            }
            val staticArchives = buildConfig.staticArchives.map { relative ->
                require(!relative.contains('\\')) { "Static archive paths must use forward slashes only: $relative" }
                require(relative.endsWith(".a", ignoreCase = true)) { "Only project-local .a archives may be linked: $relative" }
                val archive = File(projectRoot, relative).canonicalFile
                require(archive.toPath().startsWith(projectRoot.toPath()) && archive.isFile &&
                    archive.length() in 1..(16L * 1024L * 1024L)) {
                    "Static archive is missing, unsafe or too large: $relative"
                }
                archive
            }
            require(buildConfig.linkerFlags.size <= 32) { "Too many custom linker flags." }
            require(buildConfig.linkerFlags.all { flag -> SAFE_LINKER_FLAGS.any { it.matches(flag) } }) {
                "Project contains an unsupported or unsafe custom linker flag."
            }

            val sourceFiles = mutableListOf<File>()
            fun collectSources(directory: File) {
                directory.walkTopDown().filter { file ->
                    file.isFile && !file.name.startsWith(".") &&
                        file.extension.lowercase() in setOf("c", "s")
                }.forEach { sourceFiles += it.canonicalFile }
            }
            collectSources(projectRoot)
            safeLibraries.forEach(::collectSources)
            val mainSource = File(projectRoot, "main.c")
            if (!mainSource.isFile) return Result(false, null, "Project main.c is missing.")
            val uniqueSources = sourceFiles.distinctBy { it.absolutePath }.sortedBy { it.absolutePath }
            if (uniqueSources.none { it == mainSource.canonicalFile }) {
                return Result(false, null, "Project main.c is not inside the source set.")
            }

            // Bind the build to a stable input snapshot. If an editor, library
            // install or toolchain replacement changes any input while the
            // compiler is running, no flashable manifest will be issued.
            val projectDigestAtStart = digestTree(listOf(projectRoot))
            val libraryDigestAtStart = digestTree(safeLibraries)
            val sdkDigestAtStart = digestTree(listOf(sdkRoot))
            val runtimeRoot = File(toolchainRoot, "lib/clang-runtimes")
            val runtimeDigestAtStart = digestTree(listOf(runtimeRoot))
            val resourceRoot = File(toolchainRoot, "lib/clang/23")
            val resourceDigestAtStart = digestTree(listOf(resourceRoot))
            val nativeToolsDigestAtStart = nativeToolsDigest()
            val studioFingerprintAtStart = studioFingerprint()
            val inputFingerprintAtStart = BuildInputFingerprint(
                projectDigestAtStart, libraryDigestAtStart, sdkDigestAtStart,
                runtimeDigestAtStart, resourceDigestAtStart,
                nativeToolsDigestAtStart, studioFingerprintAtStart
            )

            val buildBase = File(appContext.filesDir, "build").canonicalFile
            val outputRoot = File(buildBase, projectName).canonicalFile
            if (outputRoot.parentFile != buildBase) {
                return Result(false, null, "Refusing to build outside the app-private build directory.")
            }
            if (outputRoot.exists() && !outputRoot.deleteRecursively()) {
                return Result(false, null, "Could not clear stale build outputs.")
            }
            if (!outputRoot.mkdirs() && !outputRoot.isDirectory) {
                return Result(false, null, "Could not create the project build output directory.")
            }

            val log = StringBuilder()
            fun publish(chunk: String) {
                log.append(chunk)
                runCatching { onOutput(chunk) }
            }
            fun runStage(
                label: String,
                executable: File,
                arguments: List<String>,
                timeoutSeconds: Long,
                extraEnvironment: Map<String, String> = emptyMap()
            ): CommandResult {
                publish("\n[$label]\n")
                return runCommand(
                    executable, arguments, outputRoot, timeoutSeconds,
                    extraEnvironment = extraEnvironment,
                    onOutput = ::publish
                )
            }

            publish("[Build] Preparing project sources and target SDK...\n")
            val common = compilerBaseArgs(environment.target)
            val sdkInclude = File(sdkRoot, environment.target.includeDirectory)
            val startup = File(sdkRoot, environment.target.startupSource)
            val systemSources = environment.target.systemSources.map { File(sdkRoot, it) }
            val peripheralSources = environment.target.peripheralSources.map { File(sdkRoot, it) }
            val linkerScript = File(sdkRoot, environment.target.linkerScript)
            val required = listOf(startup, linkerScript, File(sdkInclude, environment.target.deviceHeader)) +
                systemSources + peripheralSources
            val missing = required.filterNot { it.isFile }
            if (missing.isNotEmpty()) {
                return Result(false, null, "WCH target SDK files missing: " + missing.joinToString { it.path })
            }

            val includeDirs = linkedSetOf<File>()
            includeDirs += sdkInclude.canonicalFile
            environment.target.additionalIncludeDirectories.forEach { relative ->
                val extra = File(sdkRoot, relative).canonicalFile
                require(extra.toPath().startsWith(sdkRoot.canonicalFile.toPath()) && extra.isDirectory) {
                    "Selected MCU SDK include directory is missing or unsafe: $relative"
                }
                includeDirs += extra
            }
            includeDirs += projectRoot
            fun collectIncludeDirs(directory: File) {
                directory.walkTopDown().filter { it.isDirectory }.forEach { includeDirs += it.canonicalFile }
            }
            collectIncludeDirs(projectRoot)
            safeLibraries.forEach(::collectIncludeDirs)
            val includeArgs = includeDirs.flatMap { listOf("-I${it.absolutePath}") }

            fun compileObject(name: String, input: File, output: File): CommandResult {
                publish("[Build] Compiling $name...\n")
                return runStage(
                    name,
                    clang,
                    common + includeArgs + listOf("-c", input.absolutePath, "-o", output.absolutePath),
                    timeoutSeconds = 45
                )
            }

            val objectDirectory = File(outputRoot, "objects").apply { mkdirs() }
            val objectFiles = mutableListOf<File>()
            val allInputs = listOf(Triple("MCU startup", startup, "startup")) +
                uniqueSources.mapIndexed { index, file ->
                    Triple("Source ${file.relativeToOrSelf(projectRoot)}", file, "source_$index")
                } +
                systemSources.mapIndexed { index, file -> Triple("MCU system $index", file, "system_$index") } +
                peripheralSources.mapIndexed { index, file -> Triple("MCU peripheral $index", file, "peripheral_$index") }

            for ((label, input, objectName) in allInputs) {
                val objectFile = File(objectDirectory, "$objectName.o")
                val result = compileObject(label, input, objectFile)
                if (!result.success || !objectFile.isFile) {
                    publish("\nBUILD FAILED: $label\n")
                    return Result(false, result.exitCode, "BUILD FAILED: $label\n$log")
                }
                objectFiles += objectFile
            }

            val elf = File(outputRoot, "firmware.elf")
            val map = File(outputRoot, "firmware.map")
            val runtimeLib = File(toolchainRoot, "lib/clang-runtimes/${environment.target.runtimeMultilib}/lib")
            val linkArgs = common + includeArgs + listOf(
                "-L${runtimeLib.absolutePath}",
                "-nostdlib",
                "-fuse-ld=lld",
                "--ld-path=${linkerWrapper.absolutePath}",
                "-Wl,-T,${linkerScript.absolutePath}",
                "-Wl,--gc-sections",
                "-Wl,--build-id=none",
                "-Wl,-Map,${map.absolutePath}"
            ) + buildConfig.linkerFlags + objectFiles.map { it.absolutePath } +
                staticArchives.map { it.absolutePath } +
                runtimeLinkArgs(environment.target.runtimeLibraries) + listOf(
                    "-o",
                    elf.absolutePath
                )
            publish("[Build] Linking firmware...\n")
            val link = runStage(
                "Link",
                clang,
                linkArgs,
                timeoutSeconds = 90,
                extraEnvironment = mapOf("CH32_LLD_REAL" to linker.absolutePath)
            )
            if (!link.success || !elf.isFile || elf.length() == 0L) {
                publish("\nLINK FAILED\n")
                return Result(false, link.exitCode, "LINK FAILED\n$log")
            }

            val hex = File(outputRoot, "firmware.hex")
            val bin = File(outputRoot, "firmware.bin")
            publish("[Build] Generating Intel HEX...\n")
            val hexResult = runStage("ELF to Intel HEX", objcopy,
                listOf("-O", "ihex", elf.absolutePath, hex.absolutePath), timeoutSeconds = 30)
            if (!hexResult.success || !hex.isFile || hex.length() == 0L) {
                publish("\nHEX export failed.\n")
                return Result(false, hexResult.exitCode, "HEX export failed.\n$log")
            }

            publish("[Build] Generating raw BIN...\n")
            val binResult = runStage("ELF to BIN", objcopy,
                listOf("-O", "binary", elf.absolutePath, bin.absolutePath), timeoutSeconds = 30)
            if (!binResult.success || !bin.isFile || bin.length() == 0L || bin.length() > targetProfile.flashBytes) {
                publish("\nBIN export failed or exceeded the ${targetProfile.flashBytes}-byte Flash limit.\n")
                return Result(false, binResult.exitCode, "BIN export failed or exceeded the ${targetProfile.flashBytes}-byte Flash limit.\n$log")
            }

            val header = runStage("ELF header validation", readelf,
                listOf("--file-header", elf.absolutePath), timeoutSeconds = 15)
            if (!header.success || !header.output.contains("ELF32") ||
                !header.output.contains(environment.target.elfMachine, ignoreCase = true) ||
                !header.output.contains(environment.target.expectedElfFlags)
            ) {
                val message = "ELF header validation failed or expected ABI flag ${environment.target.expectedElfFlags} is missing."
                publish("\n$message\n")
                return Result(false, header.exitCode, "$message\n$log")
            }

            val size = runStage("Memory usage", sizeTool, listOf(elf.absolutePath), timeoutSeconds = 15)
            if (!size.success) {
                publish("\nCould not inspect firmware size.\n")
                return Result(false, size.exitCode, "Could not inspect firmware size.\n$log")
            }

            if (cancellation.isCancellationRequested()) {
                val message = "BUILD CANCELLED before manifest creation."
                publish("\n$message\n")
                return Result(false, null, message)
            }

            val projectDigest = digestTree(listOf(projectRoot))
            val libraryDigest = digestTree(safeLibraries)
            val sdkDigest = digestTree(listOf(sdkRoot))
            val runtimeDigest = digestTree(listOf(runtimeRoot))
            val resourceDigest = digestTree(listOf(resourceRoot))
            val currentToolsDigest = nativeToolsDigest()
            val currentStudioFingerprint = studioFingerprint()
            val currentInputFingerprint = BuildInputFingerprint(
                projectDigest, libraryDigest, sdkDigest, runtimeDigest,
                resourceDigest, currentToolsDigest, currentStudioFingerprint
            )
            if (buildInputsChanged(inputFingerprintAtStart, currentInputFingerprint)) {
                val message = "BUILD INVALIDATED: project, library or toolchain inputs changed while compilation was running. No firmware manifest was created; build again."
                publish("\n$message\n")
                return Result(false, null, message)
            }
            val manifest = File(outputRoot, ".ch32-build-manifest")
            val manifestContents =
                "format=5\n" +
                    "target=$targetId\n" +
                    "studio_fingerprint=$currentStudioFingerprint\n" +
                    "flash_base=0x${targetProfile.flashBase.toString(16).padStart(8, '0')}\n" +
                    "project_sha256=$projectDigest\n" +
                    "libraries_sha256=$libraryDigest\n" +
                    "build_config_sha256=${buildConfigDigest(buildConfig)}\n" +
                    "backend_recipe_sha256=${backendRecipeDigest(targetId, buildConfig)}\n" +
                    "sdk_sha256=$sdkDigest\n" +
                    "runtime_sha256=$runtimeDigest\n" +
                    "resource_sha256=$resourceDigest\n" +
                    "compiler_sha256=${sha256(clang)}\n" +
                    "tools_sha256=$currentToolsDigest\n" +
                    "elf_sha256=${sha256(elf)}\n" +
                    "hex_sha256=${sha256(hex)}\n" +
                    "bin_sha256=${sha256(bin)}\n"
            atomicWrite(manifest, manifestContents)
            if (cancellation.isCancellationRequested()) {
                manifest.delete()
                val message = "BUILD CANCELLED before build finalization."
                publish("\n$message\n")
                return Result(false, null, message)
            }

            val summary = "BUILD SUCCESS\n" +
                "Target: $targetId / ${environment.target.march} / ${environment.target.mabi}\n" +
                "Project sources: ${uniqueSources.size}; libraries: ${safeLibraries.size}; static archives: ${staticArchives.size}\n" +
                "Flash limit: ${environment.target.flashBytes / 1024} KB; SRAM limit: ${environment.target.ramBytes / 1024} KB (linker assertions active)\n" +
                "ELF: ${elf.absolutePath} (${elf.length()} bytes)\n" +
                "HEX: ${hex.absolutePath} (${hex.length()} bytes)\n" +
                "BIN: ${bin.absolutePath} (${bin.length()} bytes)\n" +
                "MAP: ${map.absolutePath}"
            publish("\n$summary\n")
            Result(true, 0, summary + "\n" + log.toString())
        } catch (error: Exception) {
            val message = "BUILD ERROR: ${error.javaClass.simpleName}: ${error.message}"
            onOutput("\n$message\n")
            Result(false, null, message)
        }
    }

    @Synchronized
    fun verifyBuiltFirmware(projectName: String, source: String): Result {
        val workspace = File(appContext.filesDir, "projects/$projectName")
        return try {
            if (!workspace.isDirectory) return Result(false, null, "Project workspace is missing.")
            atomicWrite(File(workspace, "main.c"), source)
            verifyBuiltFirmware(projectName, workspace, emptyList(), McuTargetProfiles.DEFAULT_ID)
        } catch (error: Exception) {
            Result(false, null, "Firmware verification failed: ${error.message}")
        }
    }

    @Synchronized
    fun verifyBuiltFirmware(
        projectName: String,
        workspace: File,
        libraryRoots: List<File>,
        targetId: String = McuTargetProfiles.DEFAULT_ID,
        buildConfig: ProjectBuildConfig = ProjectBuildConfig()
    ): Result {
        val environment = McuEnvironmentCatalog.resolve(targetId)
            ?: return Result(false, null, "No MCU environment is registered for $targetId.")
        if (!environment.target.buildEnabled) {
            return Result(false, null, "The MCU build backend is not validated/enabled.")
        }
        val targetProfile = requireNotNull(McuTargetProfiles.find(targetId))
        val sdkRoot = File(toolchainRoot, environment.target.sdkRoot)
        if (!projectName.matches(Regex("[A-Za-z0-9_-]{1,40}"))) {
            return Result(false, null, "Invalid project name.")
        }
        return try {
            val projectsRoot = File(appContext.filesDir, "projects").canonicalFile
            val projectRoot = workspace.canonicalFile
            if (projectRoot.parentFile != projectsRoot || !projectRoot.isDirectory) {
                return Result(false, null, "Unsafe project workspace.")
            }
            val librariesRoot = File(appContext.filesDir, "libraries").canonicalFile
            val safeLibraries = libraryRoots.map { it.canonicalFile }
            if (safeLibraries.any { !it.toPath().startsWith(librariesRoot.toPath()) || !it.isDirectory }) {
                return Result(false, null, "Unsafe or missing library directory.")
            }
            val outputRoot = File(appContext.filesDir, "build/$projectName").canonicalFile
            val buildRoot = File(appContext.filesDir, "build").canonicalFile
            if (outputRoot.parentFile != buildRoot) return Result(false, null, "Unsafe firmware path.")
            val manifest = File(outputRoot, ".ch32-build-manifest")
            if (!manifest.isFile) return Result(false, null, "No verified build manifest. Build the current project first.")
            val fields = manifest.readLines().mapNotNull { line ->
                val split = line.indexOf('=')
                if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
            }.toMap()
            val identityMismatch = firstBuildManifestMismatch(
                fields,
                linkedMapOf(
                    "format" to "5",
                    "target" to targetId,
                    "flash_base" to "0x${targetProfile.flashBase.toString(16).padStart(8, '0')}"
                )
            )
            if (identityMismatch != null) {
                return Result(false, null, "Firmware manifest is invalid or targets a different MCU ($identityMismatch).")
            }
            val freshnessMismatch = firstBuildManifestMismatch(
                fields,
                linkedMapOf(
                    "studio_fingerprint" to studioFingerprint(),
                    "project_sha256" to digestTree(listOf(projectRoot)),
                    "libraries_sha256" to digestTree(safeLibraries),
                    "build_config_sha256" to buildConfigDigest(buildConfig),
                    "backend_recipe_sha256" to backendRecipeDigest(targetId, buildConfig),
                    "sdk_sha256" to digestTree(listOf(sdkRoot)),
                    "runtime_sha256" to digestTree(listOf(File(toolchainRoot, "lib/clang-runtimes"))),
                    "resource_sha256" to digestTree(listOf(File(toolchainRoot, "lib/clang/23"))),
                    "compiler_sha256" to sha256(clang),
                    "tools_sha256" to nativeToolsDigest()
                )
            )
            when (freshnessMismatch) {
                "studio_fingerprint" -> return Result(false, null, "CH32 Studio app was updated after this build. Rebuild before flashing.")
                "project_sha256" -> return Result(false, null, "Project files changed after the last successful build. Build again before flashing.")
                "libraries_sha256" -> return Result(false, null, "Installed library contents changed after the last build. Build again before flashing.")
                "build_config_sha256" -> return Result(false, null, "Project build settings changed after the last build. Build again before flashing.")
                "backend_recipe_sha256" -> return Result(false, null, "Compiler/linker backend recipe changed after the last build. Build again before flashing.")
                "sdk_sha256", "runtime_sha256", "resource_sha256", "compiler_sha256", "tools_sha256" ->
                    return Result(false, null, "Compiler, SDK or runtime package changed after the last build. Build again before flashing.")
            }
            val elf = File(outputRoot, "firmware.elf")
            val hex = File(outputRoot, "firmware.hex")
            val bin = File(outputRoot, "firmware.bin")
            for ((key, file) in listOf("elf_sha256" to elf, "hex_sha256" to hex, "bin_sha256" to bin)) {
                if (!file.isFile || file.length() == 0L || fields[key] != sha256(file)) {
                    return Result(false, null, "Firmware output integrity check failed: ${file.name}. Rebuild before flashing.")
                }
            }
            if (bin.length() > targetProfile.flashBytes) return Result(false, null, "Firmware exceeds the ${targetProfile.flashBytes}-byte Flash limit.")
            Result(true, 0, "PASS: project, installed libraries and ELF/HEX/BIN match the successful build manifest.")
        } catch (error: Exception) {
            Result(false, null, "Firmware verification failed: ${error.message}")
        }
    }

    private fun studioFingerprint(): String {
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val identity = "${appContext.packageName}|${info.versionName.orEmpty()}|${info.versionCode}|${info.lastUpdateTime}"
        return sha256(identity.toByteArray(Charsets.UTF_8))
    }

    private fun buildConfigDigest(config: ProjectBuildConfig): String {
        val canonical = buildString {
            config.libraryVersions.toSortedMap().forEach { (id, version) -> append("pin:$id=$version\n") }
            config.staticArchives.forEach { append("archive:$it\n") }
            config.linkerFlags.forEach { append("flag:$it\n") }
        }
        return sha256(canonical.toByteArray(Charsets.UTF_8))
    }

    /**
     * Fingerprint the effective target/compiler/linker/output policy, not only
     * its input files. Bump BACKEND_RECIPE_VERSION when a build-stage policy
     * changes in a way not represented by the arguments below.
     */
    private fun backendRecipeDigest(targetId: String, config: ProjectBuildConfig): String {
        val profile = requireNotNull(McuTargetProfiles.find(targetId))
        val environment = requireNotNull(McuEnvironmentCatalog.resolve(targetId)).target
        val canonical = buildString {
            append("recipe-version=$BACKEND_RECIPE_VERSION\n")
            append("target=${profile.id}\n")
            append("architecture=${profile.architecture}\n")
            append("elf-machine=${environment.elfMachine}\n")
            append("abi=${profile.abi}\n")
            environment.runtimeLibraries.forEach { append("runtime-library=").append(it).append('\n') }
            append("device-header=${profile.deviceHeader}\n")
            environment.additionalIncludeDirectories.forEach { append("extra-include=${environment.sdkRoot}/$it\n") }
            append("flash-base=${profile.flashBase}\n")
            append("flash-bytes=${profile.flashBytes}\n")
            append("ram-bytes=${profile.ramBytes}\n")
            append("compiler-arguments\n")
            compilerBaseArgs(environment).forEach { append(it).append('\n') }
            environment.compilerDefines.forEach { append("compiler-define=").append(it).append('\n') }
            append("compile-policy=clang <compiler-arguments> <include-arguments> -c <source> -o <object>\n")
            append("startup=${environment.sdkRoot}/${environment.startupSource}\n")
            environment.systemSources.forEach { append("system=${environment.sdkRoot}/$it\n") }
            environment.peripheralSources.forEach { append("peripheral=${environment.sdkRoot}/$it\n") }
            append("linker-script=${environment.sdkRoot}/${environment.linkerScript}\n")
            append("runtime-multilib=${environment.runtimeMultilib}\n")
            append("linker-policy=-nostdlib;-fuse-ld=lld;--ld-path;--gc-sections;--build-id=none;-Map;runtime-start-group;runtime-libraries;runtime-end-group\n")
            append("linker-flag-policy=wrap-or-undefined-symbol-v1\n")
            config.linkerFlags.forEach { append("project-linker-flag=").append(it).append('\n') }
            config.staticArchives.forEach { append("static-archive=").append(it).append('\n') }
            append("objcopy-hex=-O ihex\n")
            append("objcopy-bin=-O binary\n")
            append("elf-validation=ELF32;${environment.elfMachine};${environment.expectedElfFlags}\n")
            append("memory-validation=${profile.flashBytes};${profile.ramBytes}\n")
        }
        return sha256(canonical.toByteArray(Charsets.UTF_8))
    }

    private fun nativeToolsDigest(): String = sha256(
        listOf(hostProbe, clang, linker, linkerWrapper, objcopy, sizeTool, readelf)
            .joinToString("\n") { "${it.name}:${sha256(it)}" }
            .toByteArray(Charsets.UTF_8)
    )

    private fun digestTree(roots: List<File>): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for ((rootIndex, root) in roots.withIndex()) {
            val files: List<File> = if (root.exists()) {
                root.walkTopDown().filter { file ->
                    file.isFile && !file.name.endsWith(".tmp") && !file.name.startsWith(".staging-")
                }.sortedBy { it.relativeTo(root).path }.toList()
            } else emptyList()
            for (file in files) {
                digest.update("$rootIndex:${file.relativeTo(root).path}\n".toByteArray(Charsets.UTF_8))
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

    private fun compilerBaseArgs(target: McuEnvironmentDescriptor? = null): List<String> {
        val runtimeInclude = target?.let {
            File(toolchainRoot, "lib/clang-runtimes/${it.runtimeMultilib}/include")
        }
        return listOf(
            "--target=${target?.compilerTarget ?: "riscv32-unknown-elf"}",
            "-march=${target?.march ?: "rv32ec_zicsr"}",
            "-mabi=${target?.mabi ?: "ilp32e"}",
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
            // Target-side newlib headers are selected by the MCU ABI, never by
            // passing the data-only runtime bundle as a conventional sysroot.
            "-I${File(toolchainRoot, "lib/clang-runtimes/common/include").absolutePath}",
            "-resource-dir=${File(toolchainRoot, "lib/clang/23").absolutePath}"
        ) + (if (runtimeInclude?.isDirectory == true) listOf("-I${runtimeInclude.absolutePath}") else emptyList()) +
            (target?.compilerDefines ?: emptyList()).map { "-D$it" } +
            (target?.compilerExtraFlags ?: emptyList())
    }

    private fun runtimeLinkArgs(libraries: List<String>): List<String> =
        if (libraries.isEmpty()) emptyList()
        else listOf("-Wl,--start-group") + libraries.map { "-l$it" } + listOf("-Wl,--end-group")

    private fun hasCompleteToolchainData(
        root: File,
        environment: ResolvedMcuEnvironment
    ): Boolean {
        if (!File(root, "SHA256SUMS").isFile ||
            !File(root, "lib/clang-runtimes/multilib.yaml").isFile ||
            !File(root, "lib/clang/23/include/stddef.h").isFile
        ) return false

        val requiredPackages = environment.resources.filter { it.requiredForBuild }
        if (requiredPackages.any { !File(root, it.installPath).exists() }) return false
        if (requiredPackages.filter { it.downloadUrl != null }
                .any { !McuResourceInstaller.isInstalled(it, root) }) return false

        val target = environment.target
        val runtimeLib = File(root, "lib/clang-runtimes/${target.runtimeMultilib}/lib")
        if (target.runtimeLibraries.any { !File(runtimeLib, "lib$it.a").isFile }) return false
        if (target.runtimeLibraries.contains("nosys") &&
            !File(root, "lib/clang-runtimes/${target.runtimeMultilib}/include/stdio.h").isFile &&
            !File(root, "lib/clang-runtimes/common/include/stdio.h").isFile
        ) return false
        val sdk = File(root, target.sdkRoot)
        return hasRequiredMcuTargetResources(sdk, target) && verifyChecksums(root).success
    }

    /**
     * Installs the shared toolchain plus the selected target's declared resource
     * packages as one verified, rollback-safe environment. The package catalog
     * determines what must exist; no MCU-specific path is hardcoded here.
     */
    @Synchronized
    private fun ensureToolchainAssets(environment: ResolvedMcuEnvironment): Result {
        return try {
            if (hasCompleteToolchainData(toolchainRoot, environment)) {
                val abandonedBackup = File(appContext.filesDir, "toolchain-backup")
                if (abandonedBackup.exists()) abandonedBackup.deleteRecursively()
                return Result(true, 0, "PASS: common toolchain and ${environment.target.targetId} resources passed SHA-256 verification.")
            }
            val manifest = "toolchain/SHA256SUMS"
            assets.open("toolchain/CH32_STUDIO_TOOLCHAIN.txt").close()
            assets.open(manifest).close()
            val staging = File(appContext.filesDir, "toolchain-installing")
            if (staging.exists() && !staging.deleteRecursively()) {
                return Result(false, null, "Could not clear an incomplete previous toolchain staging directory.")
            }
            if (!staging.mkdirs() && !staging.isDirectory) {
                return Result(false, null, "Could not create the temporary toolchain staging directory.")
            }
            copyAssetTree("toolchain", staging)
            val remoteResources = environment.resources.filter { it.requiredForBuild && it.downloadUrl != null }
            for (resource in remoteResources) {
                val installedResource = McuResourceInstaller.install(
                    resource,
                    staging,
                    File(appContext.cacheDir, "mcu-resources")
                )
                if (!installedResource.success) {
                    staging.deleteRecursively()
                    return Result(false, null, installedResource.message)
                }
            }
            if (environment.target.targetId != McuTargetProfiles.CH32V003F4P6) {
                val isV003Variant = environment.target.sdkRoot == "sdk/ch32v003"
                val isVm00xVariant = environment.target.sdkRoot == "sdk/ch32v004"
                val template = when {
                    isV003Variant -> File(staging, "sdk/ch32v003/linker/ch32v003f4p6.ld")
                    isVm00xVariant -> File(staging, "sdk/ch32v004/linker/ch32v004f6p1.ld")
                    else -> null // independently generated and pinned linker script
                }
                val targetLinker = File(staging, environment.target.sdkRoot + "/" + environment.target.linkerScript)
                if (template != null) {
                    require(template.isFile) { "Pinned linker template is missing for ${environment.target.targetId}." }
                    if (targetLinker.canonicalFile != template.canonicalFile) {
                        require(targetLinker.parentFile?.mkdirs() == true || targetLinker.parentFile?.isDirectory == true)
                        val script = generateTargetLinkerScript(template.readText(), environment.target)
                        targetLinker.writeText(script)
                    }
                } else {
                    require(targetLinker.isFile) { "Pinned target linker script is missing for ${environment.target.targetId}." }
                }
            }
            if (!hasCompleteToolchainData(staging, environment)) {
                val missing = environment.resources.filter { it.requiredForBuild && !File(staging, it.installPath).exists() }
                staging.deleteRecursively()
                return Result(false, null, if (missing.isNotEmpty()) {
                    "Selected MCU environment is missing resources: " + missing.joinToString { it.id }
                } else {
                    "Toolchain package is incomplete or failed SHA-256 verification for ${environment.target.targetId}."
                })
            }

            // Preserve the last verified install until the staged environment commits.
            val backup = File(appContext.filesDir, "toolchain-backup")
            val currentComplete = hasCompleteToolchainData(toolchainRoot, environment)
            val backupComplete = hasCompleteToolchainData(backup, environment)
            if (!currentComplete && backupComplete) {
                if (toolchainRoot.exists() && !toolchainRoot.deleteRecursively()) {
                    staging.deleteRecursively()
                    return Result(false, null, "Could not remove incomplete toolchain before restoring its verified backup.")
                }
                if (!backup.renameTo(toolchainRoot)) {
                    staging.deleteRecursively()
                    return Result(false, null, "Could not restore the previous verified toolchain backup.")
                }
            }
            if (backup.exists() && !backup.deleteRecursively()) {
                staging.deleteRecursively()
                return Result(false, null, "Could not clear the previous toolchain backup.")
            }
            val hadPrevious = toolchainRoot.exists()
            if (hadPrevious && !toolchainRoot.renameTo(backup)) {
                staging.deleteRecursively()
                return Result(false, null, "Could not safely stage the previous toolchain; installed resources were left untouched.")
            }
            if (!staging.renameTo(toolchainRoot)) {
                val restored = !hadPrevious || backup.renameTo(toolchainRoot)
                staging.deleteRecursively()
                return Result(false, null, if (restored) {
                    "Could not install selected MCU resources. Previous verified environment restored."
                } else {
                    "Environment installation and rollback failed. Previous data remains in toolchain-backup."
                })
            }
            if (backup.exists()) backup.deleteRecursively()
            Result(true, 0, "PASS: common compiler environment and ${environment.target.targetId} resource packages installed and SHA-256 verified.")
        } catch (error: Exception) {
            Result(false, null, "MCU environment installation failed: ${error.message}")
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
        extraEnvironment: Map<String, String> = emptyMap(),
        onOutput: (String) -> Unit = {}
    ): CommandResult {
        if (cancellation.isCancellationRequested()) return CommandResult(null, "BUILD CANCELLED before process launch.")
        val safeExecutable = executable.canonicalFile
        if (safeExecutable.parentFile != nativeDir || !safeExecutable.isFile || !safeExecutable.canExecute()) {
            val message = "Refusing to execute an unbundled or non-executable tool: ${executable.path}"
            runCatching { onOutput(message + "\n") }
            return CommandResult(null, message)
        }
        var launchedProcess: Process? = null
        return try {
            val process = ProcessBuilder(listOf(safeExecutable.absolutePath) + arguments)
                .directory(workingDirectory)
                .redirectErrorStream(true)
                .apply {
                    environment()["TMPDIR"] = appContext.cacheDir.absolutePath
                    environment()["HOME"] = appContext.filesDir.absolutePath
                    environment()["CH32_TOOLCHAIN_ROOT"] = toolchainRoot.absolutePath
                    environment().putAll(extraEnvironment)
                }
                .start()
            launchedProcess = process

            val captured = StringBuilder()
            val captureLock = Any()
            val readerThread = Thread({
                try {
                    process.inputStream.bufferedReader().use { reader ->
                        val buffer = CharArray(2048)
                        while (true) {
                            val count = reader.read(buffer)
                            if (count < 0) break
                            val chunk = String(buffer, 0, count)
                            synchronized(captureLock) { captured.append(chunk) }
                            runCatching { onOutput(chunk) }
                        }
                    }
                } catch (_: Exception) {
                    // A timeout or process teardown can close the stream while it is being read.
                }
            }, "CH32-Studio-Compiler-Output").apply { isDaemon = true }
            readerThread.start()

            activeProcess = process
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
            var completed = false
            var cancelled = false
            while (System.nanoTime() < deadline) {
                if (cancellation.isCancellationRequested() || Thread.currentThread().isInterrupted) { cancelled = true; break }
                if (process.waitFor(200, TimeUnit.MILLISECONDS)) { completed = true; break }
            }
            cancelled = cancelled || cancellation.isCancellationRequested()
            if (!completed) {
                process.destroy()
                if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
                runCatching { process.inputStream.close() }
            }
            readerThread.join(2500)
            val text = synchronized(captureLock) { captured.toString() }
            when {
                cancelled -> {
                    val message = "\nBUILD CANCELLED.\n"
                    runCatching { onOutput(message) }
                    CommandResult(null, text + message)
                }
                !completed -> {
                    val message = "\nERROR: timed out after $timeoutSeconds seconds.\n"
                    runCatching { onOutput(message) }
                    CommandResult(null, text + message)
                }
                else -> CommandResult(process.exitValue(), text.ifBlank { "(no output)" })
            }
        } catch (error: Exception) {
            launchedProcess?.let { process ->
                runCatching { process.destroy() }
                runCatching { if (!process.waitFor(500, TimeUnit.MILLISECONDS)) process.destroyForcibly() }
            }
            if (error is InterruptedException) {
                Thread.currentThread().interrupt()
                val message = "BUILD CANCELLED: compiler thread was interrupted."
                runCatching { onOutput(message + "\n") }
                CommandResult(null, message)
            } else {
                val message = "Could not run ${executable.name}: ${error.javaClass.simpleName}: ${error.message}"
                runCatching { onOutput(message + "\n") }
                CommandResult(null, message)
            }
        } finally {
            activeProcess = null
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
        private val SAFE_LINKER_FLAGS = listOf(
            Regex("-Wl,--wrap=[A-Za-z][A-Za-z0-9_]{0,95}"),
            Regex("-Wl,--undefined=[A-Za-z][A-Za-z0-9_]{0,95}")
        )
        private const val HOST_PROBE_NAME = "libch32-host-probe.so"
        private const val CLANG_NAME = "libch32clang.so"
        private const val LLD_NAME = "libch32ldlld.so"
        private const val LLD_WRAPPER_NAME = "libch32ldwrapper.so"
        private const val OBJCOPY_NAME = "libch32objcopy.so"
        private const val SIZE_NAME = "libch32size.so"
        private const val READELF_NAME = "libch32readelf.so"
        private const val BACKEND_RECIPE_VERSION = 5
    }
}
