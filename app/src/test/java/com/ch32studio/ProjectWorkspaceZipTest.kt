package com.ch32studio

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProjectWorkspaceZipTest {
    @Test
    fun exportImportRoundTripPreservesNestedFilesAndBuildOnlyTarget() {
        val temp = Files.createTempDirectory("ch32-project-zip").toFile()
        try {
            val store = ProjectWorkspace(File(temp, "projects"), true)
            val project = requireNotNull(store.createProject("Original"))
            assertTrue(store.createFolder(project, "src"))
            val code = "int driver(void) { return 7; }\n"
            assertTrue(store.createFile(project, "src/driver.c", code))
            assertTrue(store.setTarget(project, "CH32V004F6P1"))

            val archive = ByteArrayOutputStream()
            store.exportProject(project, archive)
            val importedProject = requireNotNull(store.importProject(ByteArrayInputStream(archive.toByteArray()), "Imported"))

            assertEquals(code, store.readFile(importedProject, "src/driver.c"))
            assertEquals("CH32V004F6P1", store.targetId(importedProject))
            assertTrue(store.listEntries(importedProject).any { it.path == "src" && it.isDirectory })
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun importRejectsTraversalWithoutWritingOutsideWorkspace() {
        val temp = Files.createTempDirectory("ch32-project-zip-slip").toFile()
        try {
            val store = ProjectWorkspace(File(temp, "projects"), true)
            val archive = zip(
                "../escape.c" to "outside",
                "main.c" to "int main(void) { return 0; }\n"
            )

            assertNull(store.importProject(ByteArrayInputStream(archive), "Rejected"))
            assertFalse(File(temp, "escape.c").exists())
            assertTrue(store.listProjects().isEmpty())
        } finally {
            temp.deleteRecursively()
        }
    }

    @Test
    fun importRejectsUnknownTargetMetadataWithoutCreatingProject() {
        val temp = Files.createTempDirectory("ch32-project-invalid-target").toFile()
        try {
            val store = ProjectWorkspace(File(temp, "projects"), true)
            val metadata = """{"schema":2,"name":"Bad","target":"CH32V999","libraryVersions":{},"staticArchives":[],"linkerFlags":[]}"""
            val archive = zip(
                "Bad/main.c" to "int main(void) { return 0; }\n",
                "Bad/.ch32project.json" to metadata
            )

            assertNull(store.importProject(ByteArrayInputStream(archive), "Rejected"))
            assertTrue(store.listProjects().isEmpty())
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
