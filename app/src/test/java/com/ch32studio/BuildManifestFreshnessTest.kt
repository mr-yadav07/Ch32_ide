package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuildManifestFreshnessTest {
    @Test
    fun acceptsManifestOnlyWhenEveryExpectedFieldMatches() {
        val expected = expectedFields()

        assertNull(firstBuildManifestMismatch(expected, expected))
    }

    @Test
    fun rejectsMissingAndModifiedManifestFields() {
        val expected = expectedFields()

        for ((key, value) in expected) {
            val modified = expected.toMutableMap().apply { put(key, "$value-modified") }
            assertEquals(key, firstBuildManifestMismatch(modified, expected))

            val missing = expected.toMutableMap().apply { remove(key) }
            assertEquals(key, firstBuildManifestMismatch(missing, expected))
        }
    }

    @Test
    fun detectsTargetAndBuildInputChangesIndependently() {
        val expected = expectedFields()

        val wrongTarget = expected.toMutableMap().apply { put("target", "CH32V004F6P1") }
        assertEquals("target", firstBuildManifestMismatch(wrongTarget, expected))

        val changedProject = expected.toMutableMap().apply { put("project_sha256", "different-project") }
        assertEquals("project_sha256", firstBuildManifestMismatch(changedProject, expected))

        val changedToolchain = expected.toMutableMap().apply { put("compiler_sha256", "different-compiler") }
        assertEquals("compiler_sha256", firstBuildManifestMismatch(changedToolchain, expected))
    }

    private fun expectedFields() = linkedMapOf(
        "format" to "5",
        "target" to "CH32V003F4P6",
        "flash_base" to "0x08000000",
        "studio_fingerprint" to "studio",
        "project_sha256" to "project",
        "libraries_sha256" to "libraries",
        "build_config_sha256" to "config",
        "backend_recipe_sha256" to "backend",
        "sdk_sha256" to "sdk",
        "runtime_sha256" to "runtime",
        "resource_sha256" to "resources",
        "compiler_sha256" to "compiler",
        "tools_sha256" to "tools"
    )
}
