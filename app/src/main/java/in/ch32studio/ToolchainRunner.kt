package com.ch32studio

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Runs a compiler that is bundled inside the APK and copied to app-private storage.
 * Expected layout:
 * files/toolchain/bin/riscv-none-elf-gcc
 * files/toolchain/bin/riscv-none-elf-objcopy
 *
 * The binaries must be built for Android arm64-v8a (not Linux glibc).
 */
class ToolchainRunner(context: Context) {
    private val root = File(context.filesDir, "toolchain")
    private val bin = File(root, "bin")

    data class Result(
        val success: Boolean,
        val exitCode: Int?,
        val output: String,
        val missing: List<String> = emptyList()
    )

    fun checkInstalled(): Result {
        val required = listOf("riscv-none-elf-gcc", "riscv-none-elf-objcopy")
        val missing = required.map { File(bin, it) }.filterNot { it.isFile && it.canExecute() }
            .map { it.name }
        return Result(missing.isEmpty(), null,
            if (missing.isEmpty()) "Bundled compiler tools found." else
                "Android ARM64 toolchain is not bundled. Missing: ${missing.joinToString()}",
            missing)
    }

    fun compile(projectDir: File, source: File, outputDir: File): Result {
        val check = checkInstalled()
        if (!check.success) return check
        if (!source.isFile) return Result(false, null, "Source file not found: ${source.name}")
        if (!projectDir.isDirectory) return Result(false, null, "Project support directory is missing.")
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            return Result(false, null, "Cannot create build output directory.")
        }

        val elf = File(outputDir, source.nameWithoutExtension + ".elf")
        val command = listOf(
            File(bin, "riscv-none-elf-gcc").absolutePath,
            "-march=rv32ec", "-mabi=ilp32e", "-Os",
            "-ffunction-sections", "-fdata-sections",
            "-I${File(projectDir, "include").absolutePath}",
            "-T${File(projectDir, "ch32v003.ld").absolutePath}",
            source.absolutePath, "-Wl,--gc-sections", "-o", elf.absolutePath
        )
        if (!File(projectDir, "ch32v003.ld").isFile) {
            return Result(false, null, "CH32V003 linker script is missing. Build support package not installed.")
        }

        return run(command, projectDir).let { result ->
            if (!result.success) result
            else {
                val hex = File(outputDir, source.nameWithoutExtension + ".hex")
                val objcopy = listOf(File(bin, "riscv-none-elf-objcopy").absolutePath,
                    "-O", "ihex", elf.absolutePath, hex.absolutePath)
                val converted = run(objcopy, projectDir)
                Result(converted.success, converted.exitCode,
                    result.output + "\n" + converted.output +
                        if (converted.success) "\nCreated: ${elf.name}, ${hex.name}" else "")
            }
        }
    }

    private fun run(command: List<String>, workingDir: File): Result {
        return try {
            val process = ProcessBuilder(command).directory(workingDir)
                .redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val finished = process.waitFor(120, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                Result(false, null, output + "\nBuild timed out after 120 seconds.")
            } else {
                val code = process.exitValue()
                Result(code == 0, code, output)
            }
        } catch (e: Exception) {
            Result(false, null, "Could not start local compiler: ${e.message}")
        }
    }
}
