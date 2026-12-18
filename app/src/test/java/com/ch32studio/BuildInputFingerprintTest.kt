package com.ch32studio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildInputFingerprintTest {
    @Test
    fun unchangedBuildInputsRemainValid() {
        val snapshot = baseline()

        assertFalse(buildInputsChanged(snapshot, snapshot.copy()))
    }

    @Test
    fun everyBuildInputMutationInvalidatesTheSnapshot() {
        val snapshot = baseline()
        val mutations = listOf(
            snapshot.copy(project = "changed-project"),
            snapshot.copy(libraries = "changed-libraries"),
            snapshot.copy(sdk = "changed-sdk"),
            snapshot.copy(runtime = "changed-runtime"),
            snapshot.copy(resources = "changed-resources"),
            snapshot.copy(nativeTools = "changed-tools"),
            snapshot.copy(studio = "changed-studio")
        )

        mutations.forEach { changed ->
            assertTrue(buildInputsChanged(snapshot, changed))
        }
    }

    private fun baseline() = BuildInputFingerprint(
        project = "project",
        libraries = "libraries",
        sdk = "sdk",
        runtime = "runtime",
        resources = "resources",
        nativeTools = "tools",
        studio = "studio"
    )
}
