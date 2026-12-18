package com.ch32studio

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryPackageTransactionTest {
    @Test
    fun restoresOrphanedBackupWhenCommitCannotStart() {
        val root = Files.createTempDirectory("ch32-library-recovery").toFile()
        try {
            val destination = File(root, "package/1.0.0")
            val backup = File(root, "package/.previous-1.0.0")
            val missingStaging = File(root, "missing-staging")
            requireNotNull(backup.parentFile).mkdirs()
            backup.mkdirs()
            File(backup, "library.c").writeText("previous")

            expectFailure {
                commitLibraryPackageStaging(missingStaging, destination, backup)
            }

            assertTrue(destination.isDirectory)
            assertEquals("previous", File(destination, "library.c").readText())
            assertFalse(backup.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun atomicallyReplacesExistingPackageAndCleansBackup() {
        val root = Files.createTempDirectory("ch32-library-replace").toFile()
        try {
            val destination = File(root, "package/1.0.0")
            val backup = File(root, "package/.previous-1.0.0")
            val staging = File(root, "package/.staging-new")
            destination.mkdirs()
            staging.mkdirs()
            File(destination, "library.c").writeText("old")
            File(staging, "library.c").writeText("new")

            commitLibraryPackageStaging(staging, destination, backup)

            assertEquals("new", File(destination, "library.c").readText())
            assertFalse(backup.exists())
            assertFalse(staging.exists())
        } finally {
            root.deleteRecursively()
        }
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Expected the package transaction to fail.")
        } catch (_: IllegalStateException) {
            // Expected commit failure after successful backup recovery.
        }
    }
}
