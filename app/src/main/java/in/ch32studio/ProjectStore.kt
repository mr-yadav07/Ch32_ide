package com.ch32studio

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Offline-first, sandboxed project workspace with safe nested file operations. */
class ProjectStore(context: Context) {
    data class Entry(
        val name: String,
        val path: String,
        val isDirectory: Boolean,
        val sizeBytes: Long
    )

    private val root = File(context.applicationContext.filesDir, "projects").apply { mkdirs() }

    fun listProjects(): List<String> =
        root.listFiles()
            ?.filter { it.isDirectory && File(it, "main.c").isFile }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()

    fun ensureDefaultProject(): String {
        val existing = listProjects()
        if (existing.isNotEmpty()) return existing.first()
        return createProject("CH32V003_Project") ?: "CH32V003_Project"
    }

    fun createProject(rawName: String): String? {
        val safeName = sanitizeName(rawName)
        if (safeName.isBlank()) return null
        val directory = File(root, safeName)
        if (directory.exists() || !directory.mkdirs()) return null
        val starter = """
            #include <ch32v00x.h>

            int main(void) {
                // CH32V003F4P6 firmware
                while (1) {
                }
            }
        """.trimIndent() + "\n"
        return try {
            if (!writeAtomically(File(directory, "main.c"), starter)) {
                directory.deleteRecursively()
                return null
            }
            File(directory, "src").mkdirs()
            File(directory, "include").mkdirs()
            writeAtomically(File(directory, "README.md"),
                "# " + safeName + "\n\nCH32 Studio project.\n")
            safeName
        } catch (_: Exception) {
            directory.deleteRecursively()
            null
        }
    }

    fun projectDirectory(project: String): File = resolveProject(project)

    fun listEntries(project: String, relativeDirectory: String = ""): List<Entry> {
        val directory = resolve(project, relativeDirectory)
        require(directory.isDirectory) { "Workspace directory does not exist." }
        return directory.listFiles()
            ?.filterNot { it.name.startsWith(".") || it.name.endsWith(".tmp") }
            ?.map { child ->
                val relative = if (relativeDirectory.isBlank()) child.name
                    else relativeDirectory.trimEnd('/') + "/" + child.name
                Entry(child.name, relative, child.isDirectory, if (child.isFile) child.length() else 0L)
            }
            ?.sortedWith(compareByDescending<Entry> { it.isDirectory }.thenBy { it.name.lowercase() })
            ?: emptyList()
    }

    fun loadSource(project: String): String = readTextFile(project, "main.c")

    fun saveSource(project: String, source: String): Boolean =
        saveTextFile(project, "main.c", source)

    fun readTextFile(project: String, relativePath: String): String {
        val file = resolve(project, relativePath)
        require(file.isFile) { "File does not exist." }
        require(file.length() <= MAX_TEXT_FILE_BYTES) { "File is larger than the 2 MB editor limit." }
        val data = file.readBytes()
        require(data.none { it == 0.toByte() }) { "Binary files cannot be opened in the text editor." }
        return String(data, Charsets.UTF_8)
    }

    fun saveTextFile(project: String, relativePath: String, value: String): Boolean {
        return try {
            val file = resolve(project, relativePath)
            require(file.isFile || !file.exists()) { "Target is not a regular file." }
            val bytes = value.toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_TEXT_FILE_BYTES) { "File exceeds the 2 MB editor limit." }
            writeAtomically(file, value)
        } catch (_: Exception) {
            false
        }
    }

    fun createDirectory(project: String, parentPath: String, rawName: String): Boolean {
        return try {
            val name = validateEntryName(rawName)
            val parent = resolve(project, parentPath)
            require(parent.isDirectory) { "Parent folder does not exist." }
            val destination = File(parent, name).canonicalFile
            require(isInside(resolveProject(project), destination) && !destination.exists())
            destination.mkdir()
        } catch (_: Exception) {
            false
        }
    }

    fun createFile(project: String, parentPath: String, rawName: String): Boolean {
        return try {
            val name = validateEntryName(rawName)
            val parent = resolve(project, parentPath)
            require(parent.isDirectory) { "Parent folder does not exist." }
            val destination = File(parent, name).canonicalFile
            require(isInside(resolveProject(project), destination) && !destination.exists())
            destination.parentFile?.mkdirs()
            val initial = if (name == "main.c") {
                "#include <ch32v00x.h>\n\nint main(void) {\n    while (1) {\n    }\n}\n"
            } else {
                ""
            }
            writeAtomically(destination, initial)
        } catch (_: Exception) {
            false
        }
    }

    fun renameEntry(project: String, relativePath: String, rawNewName: String): Boolean {
        return try {
            val source = resolve(project, relativePath)
            require(source.exists() && source != resolveProject(project))
            val name = validateEntryName(rawNewName)
            val destination = File(source.parentFile, name).canonicalFile
            require(isInside(resolveProject(project), destination) && !destination.exists())
            source.renameTo(destination)
        } catch (_: Exception) {
            false
        }
    }

    fun deleteEntry(project: String, relativePath: String): Boolean {
        return try {
            val target = resolve(project, relativePath)
            require(target != resolveProject(project) && target.exists())
            require(target.name != ".")
            target.deleteRecursively()
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveProject(project: String): File {
        require(project.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "Invalid project name." }
        val directory = File(root, project).canonicalFile
        require(directory.parentFile == root.canonicalFile) { "Project path is outside workspace storage." }
        return directory
    }

    private fun resolve(project: String, relativePath: String): File {
        val projectRoot = resolveProject(project)
        val clean = relativePath.replace('\\', '/').trim('/')
        require(!clean.startsWith("/") && clean.split("/").none { it == ".." || it == "." }) {
            "Unsafe workspace path."
        }
        val target = if (clean.isBlank()) projectRoot else File(projectRoot, clean).canonicalFile
        require(isInside(projectRoot, target)) { "Workspace path escaped the project directory." }
        return target
    }

    private fun isInside(projectRoot: File, target: File): Boolean {
        val rootPath = projectRoot.canonicalFile.toPath()
        val targetPath = target.canonicalFile.toPath()
        return targetPath == rootPath || targetPath.startsWith(rootPath)
    }

    private fun validateEntryName(rawName: String): String {
        val name = rawName.trim()
        require(name.isNotBlank() && name.length <= 100 &&
            name !in setOf(".", "..") &&
            !name.contains('/') && !name.contains('\\') &&
            !name.contains(':') && !name.startsWith(".")) {
            "Use a normal file or folder name without path separators."
        }
        return name
    }

    private fun sanitizeName(rawName: String): String = rawName.trim()
        .replace(Regex("[^A-Za-z0-9_-]+"), "_")
        .trim('_')
        .take(40)

    private fun writeAtomically(target: File, value: String): Boolean =
        writeAtomically(target, value.toByteArray(Charsets.UTF_8))

    private fun writeAtomically(target: File, bytes: ByteArray): Boolean {
        return try {
            target.parentFile?.mkdirs()
            val temporary = File(target.parentFile, target.name + ".tmp")
            FileOutputStream(temporary).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            try {
                Files.move(temporary.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(),
                    StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val MAX_TEXT_FILE_BYTES = 2L * 1024L * 1024L
    }
}
