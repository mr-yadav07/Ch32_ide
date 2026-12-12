package com.ch32studio

import android.content.Context
import java.io.File
import java.util.concurrent.TimeUnit

class ToolchainRunner(context: Context) {
    private val appContext = context.applicationContext
    private val nativeDir = File(appContext.applicationInfo.nativeLibraryDir).canonicalFile
    private val hostProbe = File(nativeDir, HOST_PROBE_NAME)

    data class Result(val success: Boolean, val exitCode: Int?, val output: String)

    fun checkInstalled(): Result {
        if (!hostProbe.isFile || !hostProbe.canExecute()) {
            return Result(false, null, "Android ARM64 host probe is not packaged. The RISC-V compiler is not installed yet.")
        }
        return Result(false, null, "Android ARM64 native probe is packaged. The RISC-V compiler is still a separate pending milestone.")
    }

    /**
     * Runs only an APK-bundled executable from Android installed native library directory.
     * Never copy executable tools into filesDir, cacheDir or external storage.
     */
    fun runHostProbe(): Result {
        return try {
            val executable = hostProbe.canonicalFile
            if (executable.parentFile != nativeDir) {
                return Result(false, null, "Refusing to run a tool outside nativeLibraryDir.")
            }
            if (!executable.isFile || !executable.canExecute()) {
                return Result(false, null, "Packaged ARM64 probe is missing or not executable.")
            }

            val logFile = File(appContext.cacheDir, "ch32-host-probe.log")
            val process = ProcessBuilder(executable.absolutePath, "--ch32-probe")
                .redirectErrorStream(true)
                .redirectOutput(logFile)
                .apply {
                    environment()["TMPDIR"] = appContext.cacheDir.absolutePath
                    environment()["HOME"] = appContext.filesDir.absolutePath
                }
                .start()

            if (!process.waitFor(12, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return Result(false, null, "Native probe timed out after 12 seconds.")
            }

            val exitCode = process.exitValue()
            val output = if (logFile.isFile) logFile.readText().trim() else "(no output)"
            val status = if (exitCode == 0) {
                "PASS: APK-bundled ARM64 executable launched from nativeLibraryDir.\n$output"
            } else {
                "FAIL: native probe exited with code $exitCode.\n$output"
            }
            Result(exitCode == 0, exitCode, status)
        } catch (error: Exception) {
            Result(false, null, "Native probe could not run: ${error.javaClass.simpleName}: ${error.message}")
        }
    }

    companion object {
        private const val HOST_PROBE_NAME = "libch32-host-probe.so"
    }
}
