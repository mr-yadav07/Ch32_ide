package com.ch32studio

import android.content.Context
import java.io.File

/**
 * Status probe for the future in-process Android compiler.
 * Do not execute a compiler copied to filesDir with ProcessBuilder: Android 10+
 * blocks exec() from an app writable home directory for apps targeting API 29+.
 * The compiler must be packaged as an Android native library in the APK and
 * called through JNI. This class intentionally does not pretend that backend exists.
 */
class ToolchainRunner(context: Context) {
    data class Result(val success: Boolean, val exitCode: Int?, val output: String)

    private val nativeLibrary = File(context.applicationInfo.nativeLibraryDir, "libch32compiler.so")

    fun checkInstalled(): Result {
        return if (nativeLibrary.isFile) {
            Result(false, null, "Android compiler library is present but not yet validated or connected.")
        } else {
            Result(false, null, "Compiler not installed. The Android-native JNI compiler is the next critical milestone.")
        }
    }
}
