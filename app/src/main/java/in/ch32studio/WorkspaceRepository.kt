package com.ch32studio

import android.content.Context
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class WorkspaceRepository(context: Context) {
    private val projectsRoot = File(context.filesDir, "projects").apply { mkdirs() }

    data class Entry(val name: String, val relativePath: String, val isDirectory: Boolean, val size: Long)

    fun projectDirectory(projectName: String): File {
        require(projectName.matches(Regex("[A-Za-z0-9_-]{1,40}"))) { "Invalid project name." }
        val root = projectsRoot.canonicalFile
        val project = File(root, projectName).canonicalFile
        require(project.parentFile == root && project.isDirectory) { "Project does not exist or escapes workspace." }
        return project
    }

    fun projectNames(): List<String> =
        projectsRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") && File(it, "main.c").isFile }
            ?.map { it.name }?.sorted() ?: emptyList()

    fun listEntries(projectName: String, relativeDirectory: String = ""): List<Entry> {
        val directory = resolve(projectName, relativeDirectory)
        require(directory.isDirectory) { "Selected path is not a folder." }
        return directory.listFiles()?.filterNot { it.name.startsWith(".") }?.map {
            Entry(it.name, relative(projectDirectory(projectName), it), it.isDirectory, if (it.isFile) it.length() else 0L)
        }?.sortedWith(compareBy<Entry>({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
    }

    fun createFile(projectName: String, relativePath: String): Boolean {
        val file = resolve(projectName, relativePath)
        require(file.name.matches(ITEM_NAME)) { "Invalid file name." }
        require(!file.exists()) { "A file or folder with that name already exists." }
        return file.createNewFile()
    }

    fun createFolder(projectName: String, relativePath: String): Boolean {
        val folder = resolve(projectName, relativePath)
        require(folder.name.matches(ITEM_NAME)) { "Invalid folder name." }
        require(!folder.exists()) { "A file or folder with that name already exists." }
        return folder.mkdirs()
    }

    fun readText(projectName: String, relativePath: String): String {
        val file = resolve(projectName, relativePath)
        require(file.isFile && file.length() <= MAX_EDITOR_FILE_BYTES) { "File is missing or too large to open." }
        return file.readText(Charsets.UTF_8)
    }

    fun writeText(projectName: String, relativePath: String, content: String): Boolean {
        val file = resolve(projectName, relativePath)
        require(file.name.matches(ITEM_NAME)) { "Invalid file name." }
        require(file.isFile || file.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        atomicWrite(file, content.toByteArray(Charsets.UTF_8))
        return true
    }

    fun importFile(projectName: String, targetDirectory: String, displayName: String, input: InputStream): String {
        val safeName = sanitizeItemName(displayName)
        val relativePath = listOf(targetDirectory.trim('/'), safeName).filter { it.isNotBlank() }.joinToString("/")
        val target = resolve(projectName, relativePath)
        require(!target.exists()) { "A file with that name already exists." }
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, target.name + ".importing")
        input.use { source -> temporary.outputStream().use { destination -> source.copyTo(destination) } }
        require(temporary.length() <= MAX_SINGLE_FILE_BYTES) { "Imported file exceeds the 20 MB limit." }
        require(temporary.renameTo(target)) { temporary.delete(); "Could not place imported file in project." }
        return relativePath
    }

    fun exportFile(projectName: String, relativePath: String, output: OutputStream) {
        val file = resolve(projectName, relativePath)
        require(file.isFile) { "Selected item is not a file." }
        file.inputStream().use { input -> output.use { input.copyTo(it) } }
    }

    fun rename(projectName: String, relativePath: String, newName: String): String {
        val source = resolve(projectName, relativePath)
        require(source.exists()) { "Selected item no longer exists." }
        val target = File(source.parentFile, sanitizeItemName(newName)).canonicalFile
        require(target.parentFile == source.parentFile.canonicalFile && !target.exists()) { "Invalid or occupied rename destination." }
        require(source.renameTo(target)) { "Rename failed." }
        return relative(projectDirectory(projectName), target)
    }

    fun delete(projectName: String, relativePath: String) {
        require(relativePath.isNotBlank()) { "Cannot delete the project root." }
        val file = resolve(projectName, relativePath)
        require(file.exists() && file.deleteRecursively()) { "Delete failed." }
    }

    fun attachLibrary(projectName: String, libraryDirectory: File, libraryId: String) {
        require(libraryId.matches(Regex("[a-z0-9][a-z0-9-]{1,63}"))) { "Invalid library identifier." }
        require(libraryDirectory.isDirectory) { "Installed library files are missing." }
        val project = projectDirectory(projectName)
        val libRoot = File(project, "lib").canonicalFile
        require(libRoot.parentFile == project.canonicalFile)
        val destination = File(libRoot, libraryId).canonicalFile
        require(destination.parentFile == libRoot && !destination.exists()) { "Library is already added or destination is invalid." }
        libRoot.mkdirs()
        libraryDirectory.copyRecursively(destination, overwrite = false)
    }

    fun exportProjectArchive(projectName: String, output: OutputStream) {
        val project = projectDirectory(projectName)
        ZipOutputStream(output.buffered()).use { zip ->
            project.walkTopDown().filter { it.isFile }.forEach { file ->
                val path = relative(project, file)
                require(isSafeRelativePath(path))
                zip.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun importProjectArchive(input: InputStream, preferredName: String = "Imported_Project"): String {
        val staging = File(projectsRoot, ".import-\${System.nanoTime()}")
        require(staging.mkdirs()) { "Could not create import staging folder." }
        try {
            var total = 0L
            var count = 0
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    count++
                    require(count <= MAX_PROJECT_ENTRIES) { "Project archive contains too many entries." }
                    val path = entry.name.trimEnd('/')
                    require(isSafeRelativePath(path)) { "Unsafe path in project archive." }
                    val target = File(staging, path).canonicalFile
                    require(target.toPath().startsWith(staging.canonicalFile.toPath())) { "Archive path traversal blocked." }
                    if (entry.isDirectory) target.mkdirs() else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                total += read
                                require(total <= MAX_PROJECT_ARCHIVE_BYTES) { "Project archive exceeds 50 MB." }
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            require(File(staging, "main.c").isFile) { "Project archive must contain main.c at its root." }
            val base = sanitizeProjectName(preferredName)
            var name = base
            var suffix = 2
            while (File(projectsRoot, name).exists()) { name = "\${base.take(34)}_\${suffix++}" }
            require(staging.renameTo(File(projectsRoot, name))) { "Could not install imported project." }
            return name
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    fun projectDigest(projectName: String): String {
        val project = projectDirectory(projectName)
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        project.walkTopDown().filter { it.isFile }.sortedBy { relative(project, it) }.forEach { file ->
            digest.update(relative(project, file).toByteArray(Charsets.UTF_8))
            digest.update(0)
            file.inputStream().use { input ->
                val buffer = ByteArray(32768)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            digest.update(0)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun resolve(projectName: String, relativePath: String): File {
        val project = projectDirectory(projectName)
        val normalized = relativePath.replace('\\', '/').trim('/')
        require(normalized.isBlank() || isSafeRelativePath(normalized)) { "Invalid project path." }
        val target = if (normalized.isBlank()) project else File(project, normalized).canonicalFile
        require(target.toPath().startsWith(project.canonicalFile.toPath())) { "Path escapes project workspace." }
        return target
    }

    private fun relative(root: File, file: File): String =
        file.canonicalPath.removePrefix(root.canonicalPath.trimEnd(File.separatorChar) + File.separator)
            .replace(File.separatorChar, '/')

    private fun atomicWrite(target: File, bytes: ByteArray) {
        target.parentFile?.mkdirs()
        val temporary = File(target.parentFile, target.name + ".tmp")
        temporary.outputStream().use { it.write(bytes); it.flush() }
        if (target.exists() && !target.delete()) error("Could not replace existing file.")
        require(temporary.renameTo(target)) { temporary.delete(); "Atomic file replacement failed." }
    }

    companion object {
        private val ITEM_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._ -]{0,79}")
        private const val MAX_EDITOR_FILE_BYTES = 2L * 1024L * 1024L
        private const val MAX_SINGLE_FILE_BYTES = 20L * 1024L * 1024L
        private const val MAX_PROJECT_ARCHIVE_BYTES = 50L * 1024L * 1024L
        private const val MAX_PROJECT_ENTRIES = 2000

        fun sanitizeProjectName(raw: String): String =
            raw.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40).ifBlank { "Imported_Project" }

        fun sanitizeItemName(raw: String): String {
            val name = raw.trim().replace(Regex("[/\\\\:]"), "_").take(80)
            require(name.isNotBlank() && name != "." && name != ".." && name.matches(ITEM_NAME)) { "Invalid file or folder name." }
            return name
        }

        fun isSafeRelativePath(path: String): Boolean {
            if (path.isBlank() || path.startsWith("/") || path.startsWith("\\") || path.contains('\\')) return false
            return path.split('/').all { it.isNotBlank() && it != "." && it != ".." && it.matches(ITEM_NAME) }
        }
    }
}
