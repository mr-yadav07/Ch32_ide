package com.ch32studio

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class ProjectEntry(
    val path: String,
    val name: String,
    val isDirectory: Boolean,
    val depth: Int,
    val sizeBytes: Long
)

/**
 * Offline-first project workspace. All projects are private to the app and all
 * operations are constrained to the selected project's canonical root.
 */
class ProjectWorkspace(context: Context) {
    private val root = File(context.applicationContext.filesDir, "projects").apply { mkdirs() }

    fun listProjects(): List<String> =
        root.listFiles()?.filter { it.isDirectory && (File(it, "main.c").isFile || File(it, ".ch32project.json").isFile) }
            ?.map { it.name }?.sorted() ?: emptyList()

    fun ensureDefaultProject(): String {
        listProjects().firstOrNull()?.let { return it }
        return createProject("CH32V003_Project", McuTargetProfiles.DEFAULT_ID) ?: "CH32V003_Project"
    }

    fun createProject(rawName: String, targetId: String = McuTargetProfiles.DEFAULT_ID): String? {
        require(McuTargetProfiles.isBuildSupported(targetId)) { "No complete compiler/SDK backend is available for $targetId." }
        val name = rawName.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40)
        if (!name.matches(Regex("[A-Za-z0-9_-]{1,40}"))) return null
        val dir = File(root, name)
        if (dir.exists() || !dir.mkdirs()) return null
        return try {
            val metadata = JSONObject()
                .put("schema", 1)
                .put("name", name)
                .put("target", targetId)
            val starter = """#include <ch32v00x.h>

int main(void) {
    // Target: $targetId
    while (1) {
    }
}
"""
            check(writeAtomic(File(dir, ".ch32project.json"), metadata.toString(2)))
            check(writeAtomic(File(dir, "main.c"), starter))
            name
        } catch (_: Exception) {
            dir.deleteRecursively()
            null
        }
    }

    fun projectDirectory(project: String): File {
        require(project.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "Invalid project name." }
        val base = root.canonicalFile
        val dir = File(root, project).canonicalFile
        require(dir.parentFile == base && dir.isDirectory) { "Project does not exist or is outside workspace." }
        return dir
    }

    fun listEntries(project: String): List<ProjectEntry> {
        val projectRoot = projectDirectory(project)
        val result = mutableListOf<ProjectEntry>()
        fun visit(directory: File, parent: String, depth: Int) {
            if (depth > 12) return
            val children = directory.listFiles()?.sortedWith(
                compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })
            ) ?: return
            for (child in children) {
                if (child.name == ".ch32project.json" || child.name.startsWith(".ch32-")) continue
                val relative = if (parent.isEmpty()) child.name else "$parent/${child.name}"
                result += ProjectEntry(relative, child.name, child.isDirectory, depth, if (child.isFile) child.length() else 0L)
                if (child.isDirectory) visit(child, relative, depth + 1)
            }
        }
        visit(projectRoot, "", 0)
        return result
    }

    fun readFile(project: String, relativePath: String): String {
        val file = resolve(project, relativePath, mustExist = true)
        require(file.isFile) { "Selected project entry is not a file." }
        require(file.length() <= MAX_TEXT_FILE_BYTES) { "File is too large for the built-in text editor." }
        return file.readText(Charsets.UTF_8)
    }

    fun writeFile(project: String, relativePath: String, contents: String): Boolean {
        val file = resolve(project, relativePath, mustExist = false)
        require(file.name != ".ch32project.json" && !file.name.startsWith(".ch32-")) {
            "This is a reserved CH32 Studio metadata file."
        }
        require(file.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        require(file.exists().not() || file.isFile) { "A folder already exists at this path." }
        return writeAtomic(file, contents)
    }

    fun saveSource(project: String, source: String): Boolean = writeFile(project, "main.c", source)

    fun loadSource(project: String): String =
        runCatching { readFile(project, "main.c") }.getOrDefault("")

    fun createFolder(project: String, relativePath: String): Boolean {
        val folder = resolve(project, relativePath, mustExist = false)
        require(!folder.exists()) { "An entry with this name already exists." }
        require(folder.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        return folder.mkdir()
    }

    fun createFile(project: String, relativePath: String, template: String = ""): Boolean {
        val file = resolve(project, relativePath, mustExist = false)
        require(!file.exists()) { "An entry with this name already exists." }
        require(file.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        return writeAtomic(file, template)
    }

    fun renameEntry(project: String, oldRelativePath: String, newRelativePath: String): Boolean {
        require(oldRelativePath != "main.c" && oldRelativePath != ".ch32project.json") {
            "The main source and project metadata cannot be renamed."
        }
        val source = resolve(project, oldRelativePath, mustExist = true)
        val target = resolve(project, newRelativePath, mustExist = false)
        require(!target.exists()) { "Destination already exists." }
        require(target.parentFile?.isDirectory == true) { "Destination folder does not exist." }
        return source.renameTo(target)
    }

    fun deleteEntry(project: String, relativePath: String): Boolean {
        require(relativePath != "main.c" && relativePath != ".ch32project.json") {
            "The main source and project metadata cannot be deleted."
        }
        val entry = resolve(project, relativePath, mustExist = true)
        require(entry.isFile || entry.isDirectory) { "Unsupported project entry." }
        return if (entry.isDirectory) entry.deleteRecursively() else entry.delete()
    }

    /** Export the complete project folder into a portable ZIP archive. */
    fun exportProject(project: String, output: OutputStream) {
        val base = projectDirectory(project)
        ZipOutputStream(output.buffered()).use { zip ->
            val children = base.walkTopDown().toList()
            for (entry in children) {
                if (entry == base) continue
                if (entry.isFile && (entry.name.endsWith(".tmp") || entry.name.startsWith(".staging-"))) continue
                val relative = entry.relativeTo(base).path.replace(File.separatorChar, '/')
                val archivePath = "$project/$relative" + if (entry.isDirectory) "/" else ""
                zip.putNextEntry(ZipEntry(archivePath))
                if (entry.isFile) entry.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Import a CH32 Studio project ZIP. Archives produced by exportProject use
     * one top-level project folder and preserve nested directories and metadata.
     */
    fun importProject(input: InputStream, requestedName: String? = null): String? {
        val staging = File(root, ".import-staging-${System.nanoTime()}")
        return try {
            require(staging.mkdirs()) { "Could not create project import staging folder." }
            var totalBytes = 0L
            var entries = 0
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!name.startsWith("/") && !name.contains('\\') && !name.contains('\u0000')) {
                        "Unsafe ZIP entry path."
                    }
                    val normalized = if (entry.isDirectory) name.removeSuffix("/") else name
                    if (normalized.isBlank()) {
                        zip.closeEntry()
                        continue
                    }
                    validateProjectRelativePath(normalized)
                    val destination = safeProjectPath(staging, normalized)
                    if (entry.isDirectory) {
                        require(destination.mkdirs() || destination.isDirectory) {
                            "Could not create imported folder."
                        }
                    } else {
                        entries++
                        require(entries <= MAX_PROJECT_IMPORT_FILES) { "Project ZIP contains too many files." }
                        val bytes = readZipEntry(zip, MAX_PROJECT_IMPORT_FILE_BYTES)
                        totalBytes += bytes.size
                        require(totalBytes <= MAX_PROJECT_IMPORT_BYTES) {
                            "Project ZIP expands beyond the import limit."
                        }
                        val parent = destination.parentFile ?: error("Invalid project ZIP path.")
                        require(parent.mkdirs() || parent.isDirectory) { "Could not create imported folder." }
                        FileOutputStream(destination).use { stream ->
                            stream.write(bytes)
                            stream.fd.sync()
                        }
                    }
                    zip.closeEntry()
                }
            }

            // CH32 Studio exports <project-name>/<project-files>. Also accept a
            // flat archive containing main.c directly at its root.
            val wrappedProject = if (File(staging, "main.c").isFile) {
                null
            } else {
                val candidates = staging.listFiles()?.filter {
                    it.isDirectory && File(it, "main.c").isFile
                } ?: emptyList()
                require(candidates.size == 1) {
                    "Project ZIP must contain main.c at its root or inside one top-level project folder."
                }
                candidates.single()
            }
            val projectRoot = wrappedProject ?: staging
            require(File(projectRoot, "main.c").isFile) {
                "Project ZIP must contain main.c at its project root."
            }

            val nameSeed = requestedName?.takeIf { it.isNotBlank() }
                ?: wrappedProject?.name
                ?: "Imported_Project"
            val baseName = nameSeed.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40)
            require(baseName.isNotBlank()) { "Invalid imported project name." }
            var finalName = baseName
            var suffix = 2
            while (File(root, finalName).exists()) {
                finalName = "${baseName.take(35)}_$suffix"
                suffix++
                require(suffix < 1000) { "Too many projects have the same name." }
            }

            val metadataFile = File(projectRoot, ".ch32project.json")
            if (!metadataFile.isFile) {
                val metadata = JSONObject()
                    .put("schema", 1)
                    .put("name", finalName)
                    .put("target", McuTargetProfiles.DEFAULT_ID)
                check(writeAtomic(metadataFile, metadata.toString(2)))
            } else {
                val metadata = JSONObject(metadataFile.readText())
                metadata.put("name", finalName)
                val importedTarget = metadata.optString("target", McuTargetProfiles.DEFAULT_ID)
                require(importedTarget.matches(Regex("[A-Za-z0-9._-]{1,64}"))) {
                    "Project ZIP contains an invalid target identifier."
                }
                metadata.put("target", importedTarget)
                check(writeAtomic(metadataFile, metadata.toString(2)))
            }

            val destination = File(root, finalName)
            require(projectRoot.renameTo(destination)) {
                "Could not move the imported project into the workspace."
            }
            finalName
        } catch (_: Exception) {
            null
        } finally {
            staging.deleteRecursively()
        }
    }

    private fun safeProjectPath(base: File, relative: String): File {
        validateProjectRelativePath(relative)
        val file = File(base, relative.replace('/', File.separatorChar)).canonicalFile
        require(file.toPath().startsWith(base.canonicalFile.toPath())) { "Project ZIP entry escapes staging folder." }
        return file
    }

    private fun validateProjectRelativePath(path: String) {
        require(path.isNotBlank() && !path.startsWith("/") && !path.contains('\\') && !path.contains('\u0000')) {
            "Invalid project path."
        }
        val segments = path.split('/')
        require(segments.none { it.isBlank() || it == "." || it == ".." || it.length > 120 }) {
            "Unsafe project path: $path"
        }
    }

    private fun readZipEntry(zip: ZipInputStream, maxBytes: Int): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "A project file exceeds the import size limit." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    fun targetId(project: String): String {
        val metadata = File(projectDirectory(project), ".ch32project.json")
        return runCatching { JSONObject(metadata.readText()).optString("target", McuTargetProfiles.DEFAULT_ID) }
            .getOrDefault(McuTargetProfiles.DEFAULT_ID)
    }

    /** Change the MCU profile for this project only; libraries remain app-wide. */
    fun setTarget(project: String, targetId: String): Boolean {
        if (!McuTargetProfiles.isBuildSupported(targetId)) return false
        val metadataFile = File(projectDirectory(project), ".ch32project.json")
        return runCatching {
            val metadata = JSONObject(metadataFile.readText())
            metadata.put("target", targetId)
            writeAtomic(metadataFile, metadata.toString(2))
        }.getOrDefault(false)
    }

    private fun resolve(project: String, relativePath: String, mustExist: Boolean): File {
        val base = projectDirectory(project)
        val normalized = relativePath.trim().replace('\\', '/')
        require(normalized.isNotBlank() && !normalized.startsWith("/") && !normalized.contains('\u0000')) {
            "Invalid project path."
        }
        val segments = normalized.split('/')
        require(segments.none { it.isBlank() || it == "." || it == ".." || it.length > 100 }) {
            "Project paths cannot contain empty, dot or parent segments."
        }
        val candidate = File(base, segments.joinToString(File.separator)).canonicalFile
        require(candidate.toPath().startsWith(base.canonicalFile.toPath())) {
            "Project path escapes the selected workspace."
        }
        if (mustExist) require(candidate.exists()) { "Project entry does not exist." }
        return candidate
    }

    private fun writeAtomic(target: File, value: String): Boolean = try {
        val temp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(temp).use { stream ->
            stream.write(value.toByteArray(Charsets.UTF_8))
            stream.fd.sync()
        }
        try {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        true
    } catch (_: Exception) {
        false
    }

    companion object {
        private const val MAX_TEXT_FILE_BYTES = 2L * 1024L * 1024L
        private const val MAX_PROJECT_IMPORT_FILE_BYTES = 8 * 1024 * 1024
        private const val MAX_PROJECT_IMPORT_BYTES = 64L * 1024L * 1024L
        private const val MAX_PROJECT_IMPORT_FILES = 512
    }
}
