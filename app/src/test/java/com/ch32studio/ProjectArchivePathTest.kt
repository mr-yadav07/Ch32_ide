package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectArchivePathTest {
    @Test
    fun preservesNestedRelativeFilePath() {
        assertEquals(
            "src/drivers/gpio.c",
            normalizeProjectArchiveEntryPath("src/drivers/gpio.c", isDirectory = false)
        )
    }

    @Test
    fun normalizesDirectoryTrailingSlash() {
        assertEquals(
            "include/board",
            normalizeProjectArchiveEntryPath("include/board/", isDirectory = true)
        )
    }

    @Test
    fun rejectsAbsoluteAndTraversalPaths() {
        listOf("/absolute.c", "../escape.c", "src/../escape.c", "./main.c").forEach { path ->
            assertThrows(IllegalArgumentException::class.java) {
                normalizeProjectArchiveEntryPath(path, isDirectory = false)
            }
        }
    }

    @Test
    fun rejectsBackslashNulAndEmptySegments() {
        listOf("src\\\\escape.c", "src/\u0000escape.c", "src//main.c").forEach { path ->
            assertThrows(IllegalArgumentException::class.java) {
                normalizeProjectArchiveEntryPath(path, isDirectory = false)
            }
        }
    }

    @Test
    fun rejectsReservedInternalPaths() {
        listOf(".import-staging-123/file.c", ".staging-123/file.c", ".ch32-tmp-main.c").forEach { path ->
            assertThrows(IllegalArgumentException::class.java) {
                normalizeProjectArchiveEntryPath(path, isDirectory = false)
            }
        }
    }

    @Test
    fun permitsProjectMetadataFileButNotDirectory() {
        assertEquals(
            ".ch32project.json",
            normalizeProjectArchiveEntryPath(".ch32project.json", isDirectory = false)
        )
        assertThrows(IllegalArgumentException::class.java) {
            normalizeProjectArchiveEntryPath(".ch32project.json/", isDirectory = true)
        }
    }

    @Test
    fun rejectsOverlongPathSegments() {
        assertThrows(IllegalArgumentException::class.java) {
            normalizeProjectArchiveEntryPath("a".repeat(121), isDirectory = false)
        }
    }
}
