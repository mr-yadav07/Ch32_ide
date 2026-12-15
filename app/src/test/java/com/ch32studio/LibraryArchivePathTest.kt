package com.ch32studio

import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryArchivePathTest {
    @Test
    fun directoryEntryTrailingSlashIsNormalized() {
        assertEquals("include", normalizeLibraryArchiveEntryPath("include/", isDirectory = true))
    }

    @Test
    fun nestedFilePathIsPreserved() {
        assertEquals("include/board/ch32.h", normalizeLibraryArchiveEntryPath("include/board/ch32.h", isDirectory = false))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsParentTraversal() {
        normalizeLibraryArchiveEntryPath("../outside.h", isDirectory = false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsAbsolutePath() {
        normalizeLibraryArchiveEntryPath("/outside.h", isDirectory = false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsBackslashPath() {
        normalizeLibraryArchiveEntryPath("include\\\\outside.h", isDirectory = false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNulPath() {
        normalizeLibraryArchiveEntryPath("include/board\\u0000.h", isDirectory = false)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptySegments() {
        normalizeLibraryArchiveEntryPath("include//board.h", isDirectory = false)
    }
}
