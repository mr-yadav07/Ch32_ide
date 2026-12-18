package com.ch32studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildCancellationTokenTest {
    @Test
    fun cancellationStopsAnActiveBuildUntilTheNextBuildResetsTheToken() {
        val token = BuildCancellationToken()

        assertFalse(token.isCancellationRequested())
        token.requestCancellation()
        assertTrue(token.isCancellationRequested())

        token.reset()
        assertFalse(token.isCancellationRequested())
    }
}
