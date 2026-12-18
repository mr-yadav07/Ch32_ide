package com.ch32studio

import java.net.URL
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryDownloadSecurityTest {
    @Test
    fun redirectsRemainOnCredentialFreeHttps() {
        val current = URL("https://packages.example.org/v1/library.zip")

        assertEquals(
            "https://cdn.example.org/library.zip",
            resolveLibraryDownloadRedirect(current, "https://cdn.example.org/library.zip").toString()
        )
        assertEquals(
            "https://packages.example.org/v2/library.zip",
            resolveLibraryDownloadRedirect(current, "/v2/library.zip").toString()
        )
        expectFailure { resolveLibraryDownloadRedirect(current, "http://packages.example.org/library.zip") }
        expectFailure { resolveLibraryDownloadRedirect(current, "https://user:secret@packages.example.org/library.zip") }
    }

    @Test
    fun fileDigestRequiresAValidSha256AndExactContentMatch() {
        val digest = "a".repeat(64)

        verifyLibraryFileDigest(digest, digest.uppercase())

        expectFailure { verifyLibraryFileDigest("not-a-digest", digest) }
        expectFailure { verifyLibraryFileDigest(digest, "b".repeat(64)) }
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected unsafe or corrupt library data to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected validation failure.
        }
    }
}
