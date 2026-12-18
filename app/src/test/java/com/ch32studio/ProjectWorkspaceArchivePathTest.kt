package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectWorkspaceArchivePathTest {
    @Test
    fun acceptsPortableProjectPathsAndMetadataFiles() {
        assertEquals("main.c", normalizeProjectArchiveEntryPath("main.c", false))
        assertEquals("src/main.c", normalizeProjectArchiveEntryPath("src/main.c", false))
        assertEquals("src/", normalizeProjectArchiveEntryPath("src/", true))
        assertEquals(".ch32project.json", normalizeProjectArchiveEntryPath(".ch32project.json", false))
        assertEquals("src/.ch32project.json", normalizeProjectArchiveEntryPath("src/.ch32project.json", false))
    }

    @Test
    fun rejectsTraversalAbsoluteAndMalformedPaths() {
        listOf(
            "../main.c",
            "src/../../outside.txt",
            "/main.c",
            "src//main.c",
            "src/./main.c",
            "src/../main.c",
            "src\\main.c",
            "src/\\\\server",
            "src/" + 0.toChar() + "main.c",
            "",
            "   "
        ).forEach { path -> expectFailure { normalizeProjectArchiveEntryPath(path, false) } }
    }

    @Test
    fun rejectsReservedInternalPathsAndMetadataDirectories() {
        listOf(
            ".import-staging-123/file",
            ".staging-sdk/file",
            ".ch32-lock",
            "src/.ch32-cache",
            ".ch32project.json/"
        ).forEach { path ->
            val isDirectory = path.endsWith("/")
            expectFailure { normalizeProjectArchiveEntryPath(path, isDirectory) }
        }
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected the project archive path to be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected validation failure.
        }
    }
}
