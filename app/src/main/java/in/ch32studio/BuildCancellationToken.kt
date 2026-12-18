package com.ch32studio

import java.util.concurrent.atomic.AtomicBoolean

/** Thread-safe cancellation signal shared by the build UI and native process runner. */
internal class BuildCancellationToken {
    private val requested = AtomicBoolean(false)

    fun reset() {
        requested.set(false)
    }

    fun requestCancellation() {
        requested.set(true)
    }

    fun isCancellationRequested(): Boolean = requested.get()
}
