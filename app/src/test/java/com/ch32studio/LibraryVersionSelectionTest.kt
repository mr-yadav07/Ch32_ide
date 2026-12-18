package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryVersionSelectionTest {
    private fun packageVersion(version: String, targets: List<String>) = LibraryPackage(
        id = "demo-library",
        name = "Demo Library",
        version = version,
        description = "",
        license = "MIT",
        targets = targets,
        dependencies = emptyList(),
        files = listOf(LibraryFile("include/demo.h", "a".repeat(64)))
    )

    private val supportsTarget: (LibraryPackage, String) -> Boolean = { pkg, target ->
        pkg.targets.any { it == "*" || it.equals(target, ignoreCase = true) }
    }

    private val compareVersions: (String, String) -> Int = ::compareLibraryVersions

    @Test
    fun newestIncompatibleVersionDoesNotHideOlderCompatibleVersion() {
        val versions = listOf(
            packageVersion("1.4.0", listOf(McuTargetProfiles.CH32V003F4P6)),
            packageVersion("2.0.0", listOf("CH32V203C8T6"))
        )

        val selected = selectCompatibleLibraryVersion(
            versions, McuTargetProfiles.CH32V003F4P6, null, compareVersions, supportsTarget
        )

        assertEquals("1.4.0", selected?.version)
    }

    @Test
    fun exactProjectPinWinsWhenTargetCompatible() {
        val versions = listOf(
            packageVersion("1.0.0", listOf("*")),
            packageVersion("2.0.0", listOf("*"))
        )

        val selected = selectCompatibleLibraryVersion(
            versions, McuTargetProfiles.CH32V003F4P6, "1.0.0", compareVersions, supportsTarget
        )

        assertEquals("1.0.0", selected?.version)
    }

    @Test
    fun targetIncompatibleProjectPinFailsClosed() {
        val versions = listOf(packageVersion("2.0.0", listOf("CH32V203C8T6")))

        assertThrows(IllegalArgumentException::class.java) {
            selectCompatibleLibraryVersion(
                versions, McuTargetProfiles.CH32V003F4P6, "2.0.0", compareVersions, supportsTarget
            )
        }
    }

    @Test
    fun unpinnedLibraryForAnotherMcuIsSkipped() {
        val versions = listOf(packageVersion("1.0.0", listOf("CH32V203C8T6")))

        val selected = selectCompatibleLibraryVersion(
            versions, McuTargetProfiles.CH32V003F4P6, null, compareVersions, supportsTarget
        )

        assertEquals(null, selected)
    }

    @Test
    fun incompatibleExplicitPinStillFailsClosed() {
        val versions = listOf(packageVersion("1.0.0", listOf("CH32V203C8T6")))

        assertThrows(IllegalArgumentException::class.java) {
            selectCompatibleLibraryVersion(
                versions, McuTargetProfiles.CH32V003F4P6, "1.0.0", compareVersions, supportsTarget
            )
        }
    }

    @Test
    fun semanticVersionsCompareNumericCoreComponents() {
        assertTrue(compareLibraryVersions("1.10.0", "1.9.9") > 0)
        assertTrue(compareLibraryVersions("2.0", "1.99.99") > 0)
    }

    @Test
    fun prereleaseVersionsSortBeforeTheirRelease() {
        assertTrue(compareLibraryVersions("1.0.0", "1.0.0-rc.9") > 0)
        assertTrue(compareLibraryVersions("1.0.0-rc.2", "1.0.0-rc.10") < 0)
        assertTrue(compareLibraryVersions("1.0.0-beta", "1.0.0-alpha") > 0)
    }

    @Test
    fun buildMetadataDoesNotChangeSemanticPrecedence() {
        assertEquals(0, compareLibraryVersions("1.2.3+build.1", "1.2.3+build.9"))
    }

}
