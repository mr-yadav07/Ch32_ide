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
 * Per-project build inputs. Library packages remain app-wide; a project pins
 * exact installed versions and may opt in to project-local static archives
 * and a deliberately small, validated set of LLD options.
 */
data class ProjectBuildConfig(
    val libraryVersions: Map<String, String> = emptyMap(),
    val staticArchives: List<String> = emptyList(),
    val linkerFlags: List<String> = emptyList()
)

/** Validate and normalize a ZIP entry before it is extracted into a project staging tree. */
internal fun normalizeProjectArchiveEntryPath(path: String, isDirectory: Boolean): String {
    val normalized = if (isDirectory) path.removeSuffix("/") else path
    require(
        normalized.isNotBlank() && !normalized.startsWith("/") &&
            !normalized.contains('\\') && !normalized.contains('\u0000')
    ) { "Invalid project ZIP path." }
    val segments = normalized.split('/')
    require(segments.none { it.isBlank() || it == "." || it == ".." || it.length > 120 }) {
        "Unsafe project ZIP path: $normalized"
    }
    val isMetadata = segments.size in 1..2 && segments.last() == ".ch32project.json"
    require(!isDirectory || !isMetadata) { "Project metadata path must be a file, not a directory." }
    require(segments.none {
        it.startsWith(".import-staging-") || it.startsWith(".staging-") || it.startsWith(".ch32-tmp-")
    }) { "Project ZIP contains an internal CH32 Studio staging path." }
    require(segments.none { it.startsWith(".ch32-") } || isMetadata) {
        "Project ZIP cannot create reserved CH32 Studio metadata paths."
    }
    return normalized
}

/**
 * Offline-first project workspace. All projects are private to the app and all
 * operations are constrained to the selected project's canonical root.
 */
class ProjectWorkspace private constructor(private val root: File, private val syncWrites: Boolean, private val throwOnWorkspaceErrors: Boolean) {
    constructor(context: Context) : this(File(context.applicationContext.filesDir, "projects"), true, false)
    internal constructor(rootDirectory: File) : this(rootDirectory, false, true)
    init { root.mkdirs() }

    fun listProjects(): List<String> =
        root.listFiles()?.filter { it.isDirectory && (File(it, "main.c").isFile || File(it, ".ch32project.json").isFile) }
            ?.map { it.name }?.sorted() ?: emptyList()

    fun ensureDefaultProject(): String {
        listProjects().firstOrNull()?.let { return it }
        return createProject("CH32V003_Project", McuTargetProfiles.DEFAULT_ID)
            ?: error("Could not create the default project. Check available app storage and try again.")
    }

    fun createProject(rawName: String, targetId: String = McuTargetProfiles.DEFAULT_ID): String? {
        require(McuTargetProfiles.isRegistered(targetId)) { "No MCU environment is registered for $targetId." }
        val name = rawName.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(40)
        if (!name.matches(Regex("[A-Za-z0-9_-]{1,40}"))) return null
        val dir = File(root, name)
        if (dir.exists() || !dir.mkdirs()) return null
        return try {
            val metadata = JSONObject()
                .put("schema", 2)
                .put("name", name)
                .put("target", targetId)
                .put("libraryVersions", JSONObject())
                .put("staticArchives", org.json.JSONArray())
                .put("linkerFlags", org.json.JSONArray())
            val deviceHeader = McuTargetProfiles.find(targetId)?.deviceHeader
                ?: error("Target device header is not defined.")
            val starter = """#include <$deviceHeader>

int main(void) {
    // Target: $targetId
    while (1) {
    }
}
"""
            check(writeAtomic(File(dir, ".ch32project.json"), metadata.toString(2)))
            check(writeAtomic(File(dir, "main.c"), starter))
            name
        } catch (error: Exception) {
            dir.deleteRecursively()
            if (throwOnWorkspaceErrors) throw error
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
        validateUserEntryPath(relativePath)
        val file = resolve(project, relativePath, mustExist = false)
        require(file.name != ".ch32project.json" && !file.name.startsWith(".ch32-")) {
            "This is a reserved CH32 Studio metadata file."
        }
        require(file.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        require(file.exists().not() || file.isFile) { "A folder already exists at this path." }
        require(contents.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_TEXT_FILE_BYTES) {
            "File exceeds the 2 MiB built-in editor limit."
        }
        return writeAtomic(file, contents)
    }

    fun saveSource(project: String, source: String): Boolean = writeFile(project, "main.c", source)

    /** Load the required entry source without hiding read/size failures as empty code. */
    fun readMainSource(project: String): Result<String> =
        runCatching { readFile(project, "main.c") }

    fun loadSource(project: String): String =
        readMainSource(project).getOrDefault("")

    fun createFolder(project: String, relativePath: String): Boolean {
        validateUserEntryPath(relativePath)
        val folder = resolve(project, relativePath, mustExist = false)
        require(!folder.exists()) { "An entry with this name already exists." }
        require(folder.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        return folder.mkdir()
    }

    fun createFile(project: String, relativePath: String, template: String = ""): Boolean {
        validateUserEntryPath(relativePath)
        require(template.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_TEXT_FILE_BYTES) {
            "New file template exceeds the 2 MiB text editor limit."
        }
        val file = resolve(project, relativePath, mustExist = false)
        require(!file.exists()) { "An entry with this name already exists." }
        require(file.parentFile?.isDirectory == true) { "Parent folder does not exist." }
        return writeAtomic(file, template)
    }

    fun renameEntry(project: String, oldRelativePath: String, newRelativePath: String): Boolean {
        require(oldRelativePath != "main.c" && oldRelativePath != ".ch32project.json") {
            "The main source and project metadata cannot be renamed."
        }
        validateUserEntryPath(newRelativePath)
        val source = resolve(project, oldRelativePath, mustExist = true)
        val target = resolve(project, newRelativePath, mustExist = false)
        require(!target.exists()) { "Destination already exists." }
        require(target.parentFile?.isDirectory == true) { "Destination folder does not exist." }
        return source.renameTo(target)
    }

    fun deleteEntry(project: String, relativePath: String): Boolean {
        validateUserEntryPath(relativePath)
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
        val children = base.walkTopDown().filter { entry ->
            if (entry == base) true else {
                val relative = entry.relativeTo(base).path.replace(File.separatorChar, '/')
                !isInternalWorkspacePath(relative)
            }
        }.toList()
        require(children.size - 1 <= MAX_PROJECT_ARCHIVE_ENTRIES) {
            "Project has too many total files and folders to export as a portable CH32 Studio archive."
        }
        val exportFiles = children.filter { it.isFile }
        require(exportFiles.size <= MAX_PROJECT_IMPORT_FILES) {
            "Project has too many files to export as a portable CH32 Studio archive."
        }
        var totalBytes = 0L
        for (file in exportFiles) {
            require(file.length() <= MAX_PROJECT_IMPORT_FILE_BYTES) {
                "Project file is too large for portable export: ${file.relativeTo(base).path}"
            }
            totalBytes += file.length()
            require(totalBytes <= MAX_PROJECT_IMPORT_BYTES) {
                "Project exceeds the 64 MiB portable archive limit. Remove files or export them separately."
            }
        }
        ZipOutputStream(output.buffered()).use { zip ->
            for (entry in children) {
                if (entry == base) continue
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
            var totalEntries = 0
            val seenPaths = mutableSetOf<String>()
            ZipInputStream(BoundedInputStream(input, MAX_PROJECT_IMPORT_ARCHIVE_BYTES).buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val normalized = normalizeProjectArchiveEntryPath(entry.name, entry.isDirectory)
                    totalEntries++
                    require(totalEntries <= MAX_PROJECT_ARCHIVE_ENTRIES) {
                        "Project ZIP contains too many files and folders."
                    }
                    require(seenPaths.add(normalized)) { "Project ZIP contains a duplicate path: $normalized" }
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
                            if (syncWrites) stream.fd.sync()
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
                    .put("schema", 2)
                    .put("name", finalName)
                    .put("target", McuTargetProfiles.DEFAULT_ID)
                    .put("libraryVersions", JSONObject())
                    .put("staticArchives", org.json.JSONArray())
                    .put("linkerFlags", org.json.JSONArray())
                check(writeAtomic(metadataFile, metadata.toString(2)))
            } else {
                require(metadataFile.length() <= MAX_PROJECT_METADATA_BYTES) {
                    "Project metadata exceeds the 64 KiB import limit."
                }
                val metadata = JSONObject(metadataFile.readText())
                metadata.put("name", finalName)
                val importedTarget = metadata.optString("target", McuTargetProfiles.DEFAULT_ID)
                require(McuTargetProfiles.isRegistered(importedTarget)) {
                    "Project ZIP references an MCU without a registered environment: '$importedTarget'."
                }
                metadata.put("schema", 2)
                metadata.put("target", importedTarget)
                if (!metadata.has("libraryVersions")) metadata.put("libraryVersions", JSONObject())
                if (!metadata.has("staticArchives")) metadata.put("staticArchives", org.json.JSONArray())
                if (!metadata.has("linkerFlags")) metadata.put("linkerFlags", org.json.JSONArray())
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
        require(segments.none { it.startsWith(".import-staging-") || it.startsWith(".staging-") || it.startsWith(".ch32-tmp-") }) {
            "Project ZIP contains an internal CH32 Studio staging path."
        }
        require(segments.none { it.startsWith(".ch32-") } || isProjectMetadataPath(path)) {
            "Project ZIP cannot create reserved CH32 Studio metadata paths."
        }
    }

    private fun validateUserEntryPath(path: String) {
        validateProjectRelativePath(path)
        require(!isProjectMetadataPath(path) && path.split('/').none { it.startsWith(".ch32-") }) {
            "Project path uses a reserved CH32 Studio metadata name."
        }
    }

    private fun isProjectMetadataPath(path: String): Boolean {
        val segments = path.split('/')
        return segments.size in 1..2 && segments.last() == ".ch32project.json"
    }

    private fun isInternalWorkspacePath(path: String): Boolean {
        if (path == ".ch32project.json") return false
        return path.split('/').any { segment ->
            segment.startsWith(".import-staging-") ||
                segment.startsWith(".staging-") ||
                segment.startsWith(".ch32-")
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
        val metadata = readProjectMetadata(project)
        val target = metadata.optString("target", McuTargetProfiles.DEFAULT_ID)
        require(McuTargetProfiles.isRegistered(target)) {
            "Project '$project' selects an MCU without a registered environment: $target"
        }
        return target
    }

    /** Change the MCU profile for this project only; libraries remain app-wide. */
    fun setTarget(project: String, targetId: String): Boolean {
        if (!McuTargetProfiles.isRegistered(targetId)) return false
        val metadataFile = File(projectDirectory(project), ".ch32project.json")
        return runCatching {
            val metadata = readProjectMetadata(project)
            metadata.put("target", targetId)
            writeAtomic(metadataFile, metadata.toString(2))
        }.getOrDefault(false)
    }

    /** Read version pins and explicit link inputs for the selected project. */
    fun buildConfiguration(project: String): ProjectBuildConfig {
        val metadata = readProjectMetadata(project)
        val pinsJson = metadata.optJSONObject("libraryVersions") ?: JSONObject()
        val pins = buildMap {
            val keys = pinsJson.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val version = pinsJson.getString(id)
                require(LIBRARY_ID_PATTERN.matches(id) && LIBRARY_VERSION_PATTERN.matches(version)) {
                    "Invalid project library version pin: $id=$version"
                }
                put(id, version)
            }
        }
        val archives = jsonArrayStrings(metadata.optJSONArray("staticArchives"))
        val flags = jsonArrayStrings(metadata.optJSONArray("linkerFlags"))
        val config = ProjectBuildConfig(pins, archives, flags)
        validateBuildConfiguration(project, config)
        return config
    }

    /** Projects with an explicit version pin that would break if this library is removed. */
    fun projectsPinningLibrary(libraryId: String): List<String> =
        listProjects().filter { project ->
            runCatching {
                val metadata = readProjectMetadata(project)
                metadata.optJSONObject("libraryVersions")?.has(libraryId) == true
            }.getOrDefault(true)
        }

    /** Persist a project-scoped dependency selection and safe linker inputs. */
    fun setBuildConfiguration(project: String, config: ProjectBuildConfig): Boolean = runCatching {
        validateBuildConfiguration(project, config)
        val metadataFile = File(projectDirectory(project), ".ch32project.json")
        val metadata = readProjectMetadata(project)
        val pinJson = JSONObject()
        config.libraryVersions.toSortedMap().forEach { (id, version) -> pinJson.put(id, version) }
        metadata.put("schema", 2)
        metadata.put("libraryVersions", pinJson)
        metadata.put("staticArchives", org.json.JSONArray(config.staticArchives))
        metadata.put("linkerFlags", org.json.JSONArray(config.linkerFlags))
        writeAtomic(metadataFile, metadata.toString(2))
    }.getOrDefault(false)

    private fun readProjectMetadata(project: String): JSONObject {
        val file = File(projectDirectory(project), ".ch32project.json")
        require(file.isFile) { "Project metadata is missing." }
        require(file.length() <= MAX_PROJECT_METADATA_BYTES) {
            "Project metadata exceeds the 64 KiB limit."
        }
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    private fun validateBuildConfiguration(project: String, config: ProjectBuildConfig) {
        require(config.libraryVersions.size <= MAX_PROJECT_LIBRARY_PINS) { "Too many project library pins." }
        for ((id, version) in config.libraryVersions) {
            require(LIBRARY_ID_PATTERN.matches(id)) { "Invalid library identifier in project pin: $id" }
            require(LIBRARY_VERSION_PATTERN.matches(version)) { "Invalid library version for $id." }
        }
        require(config.staticArchives.size <= MAX_PROJECT_ARCHIVES) { "Too many static archives." }
        require(config.staticArchives.distinct().size == config.staticArchives.size) { "Duplicate static archive path." }
        for (path in config.staticArchives) {
            require(!path.contains('\\')) { "Static archive paths must use forward slashes only: $path" }
            require(path.endsWith(".a", ignoreCase = true)) { "Only project-local .a archives can be linked: $path" }
            val archive = resolve(project, path, mustExist = true)
            require(archive.isFile && archive.length() in 1..MAX_STATIC_ARCHIVE_BYTES) {
                "Static archive is missing, empty or exceeds the archive limit: $path"
            }
        }
        require(config.linkerFlags.size <= MAX_PROJECT_LINKER_FLAGS) { "Too many custom linker flags." }
        require(config.linkerFlags.distinct().size == config.linkerFlags.size) { "Duplicate custom linker flag." }
        for (flag in config.linkerFlags) {
            require(SAFE_LINKER_FLAGS.any { it.matches(flag) }) {
                "Unsupported or unsafe linker flag: $flag"
            }
        }
    }

    private fun jsonArrayStrings(array: org.json.JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).map { array.getString(it) }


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

    private fun writeAtomic(target: File, value: String): Boolean {
        val temp = File(target.parentFile, ".ch32-tmp-${target.name}-${System.nanoTime()}")
        return try {
            FileOutputStream(temp).use { stream ->
                stream.write(value.toByteArray(Charsets.UTF_8))
                if (syncWrites) stream.fd.sync()
            }
            if (!temp.renameTo(target)) {
                try {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } catch (_: Exception) {
                    Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
            true
        } catch (error: Exception) {
            if (throwOnWorkspaceErrors) throw error
            false
        } finally {
            if (temp.exists()) runCatching { temp.delete() }
        }
    }

    companion object {
        private const val MAX_TEXT_FILE_BYTES = 2L * 1024L * 1024L
        private const val MAX_PROJECT_IMPORT_FILE_BYTES = 16 * 1024 * 1024
        private const val MAX_PROJECT_IMPORT_BYTES = 64L * 1024L * 1024L
        private const val MAX_PROJECT_IMPORT_ARCHIVE_BYTES = 80L * 1024L * 1024L
        private const val MAX_PROJECT_IMPORT_FILES = 512
        private const val MAX_PROJECT_ARCHIVE_ENTRIES = 1024
        private const val MAX_PROJECT_METADATA_BYTES = 64L * 1024L
        private const val MAX_PROJECT_LIBRARY_PINS = 128
        private const val MAX_PROJECT_ARCHIVES = 32
        private const val MAX_PROJECT_LINKER_FLAGS = 32
        private const val MAX_STATIC_ARCHIVE_BYTES = 16L * 1024L * 1024L
        private val LIBRARY_ID_PATTERN = Regex("[a-z0-9][a-z0-9._-]{1,63}")
        private val LIBRARY_VERSION_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9.+_-]{0,63}")
        private val SAFE_LINKER_FLAGS = listOf(
            Regex("-Wl,--wrap=[A-Za-z][A-Za-z0-9_]{0,95}"),
            Regex("-Wl,--undefined=[A-Za-z][A-Za-z0-9_]{0,95}")
        )
    }
}
