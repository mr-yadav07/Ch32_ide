package com.ch32studio

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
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
        return createProject("CH32V003_Project") ?: "CH32V003_Project"
    }

    fun createProject(rawName: String, targetId: String = "CH32V003F4P6"): String? {
        val name = rawName.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40)
        if (!name.matches(Regex("[A-Za-z0-9_-]{1,40}"))) return null
        val dir = File(root, name)
        if (dir.exists() || !dir.mkdirs()) return null
        return try {
            val metadata = JSONObject()
                .put("schema", 1)
                .put("name", name)
                .put("target", targetId)
                .put("libraries", org.json.JSONArray())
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

    fun targetId(project: String): String {
        val metadata = File(projectDirectory(project), ".ch32project.json")
        return runCatching { JSONObject(metadata.readText()).optString("target", "CH32V003F4P6") }
            .getOrDefault("CH32V003F4P6")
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
    }
}
