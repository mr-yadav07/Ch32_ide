package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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

    private val compareVersions: (String, String) -> Int = { left, right ->
        val a = left.split(".").map { it.toInt() }
        val b = right.split(".").map { it.toInt() }
        (0 until maxOf(a.size, b.size)).firstNotNullOfOrNull { index ->
            val x = a.getOrElse(index) { 0 }
            val y = b.getOrElse(index) { 0 }
            x.compareTo(y).takeIf { it != 0 }
        } ?: 0
    }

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
}
