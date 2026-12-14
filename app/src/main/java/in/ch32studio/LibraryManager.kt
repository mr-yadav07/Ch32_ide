package com.ch32studio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class LibraryManager(context: Context) {
    data class PackageFile(val path: String, val url: String, val sha256: String)
    data class LibraryPackage(val id: String, val name: String, val version: String, val description: String, val files: List<PackageFile>)
    data class InstalledLibrary(
        val id: String, val name: String, val version: String,
        val description: String, val directory: File, val fileCount: Int
    )

    private val root = File(context.applicationContext.filesDir, "libraries").apply { mkdirs() }
    private val cachedCatalog = File(context.applicationContext.filesDir, "library-catalog.json")

    fun refreshCatalog(): List<LibraryPackage> {
        return try {
            val bytes = download(CATALOG_URL, MAX_CATALOG_BYTES)
            cachedCatalog.writeBytes(bytes)
            parseCatalog(JSONObject(String(bytes, Charsets.UTF_8)))
        } catch (error: Exception) {
            if (!cachedCatalog.isFile) throw IllegalStateException(
                "Online catalogue unavailable and no cached catalogue exists: ${error.message}"
            )
            parseCatalog(JSONObject(cachedCatalog.readText()))
        }
    }

    fun cachedCatalog(): List<LibraryPackage> =
        if (cachedCatalog.isFile) runCatching { parseCatalog(JSONObject(cachedCatalog.readText())) }.getOrDefault(emptyList())
        else emptyList()

    fun installOnline(libraryId: String): InstalledLibrary {
        val item = (cachedCatalog().ifEmpty { refreshCatalog() }).firstOrNull { it.id == libraryId }
            ?: error("Library is not in the current catalogue.")
        val stage = File(root, ".install-${libraryId}-${System.nanoTime()}")
        require(stage.mkdirs()) { "Could not create staging directory." }
        try {
            var total = 0
            val manifestFiles = JSONArray()
            item.files.forEach { record ->
                val bytes = download(record.url, MAX_FILE_BYTES)
                total += bytes.size
                require(total <= MAX_PACKAGE_BYTES) { "Library package exceeds 10 MB." }
                require(sha256(bytes).equals(record.sha256, true)) { "SHA-256 verification failed for ${record.path}." }
                val target = File(stage, record.path).canonicalFile
                require(target.toPath().startsWith(stage.canonicalFile.toPath())) { "Library path traversal blocked." }
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
                manifestFiles.put(JSONObject().put("path", record.path).put("sha256", record.sha256.lowercase()))
            }
            File(stage, MANIFEST).writeText(
                JSONObject().put("schema", 1).put("id", item.id).put("name", item.name)
                    .put("version", item.version).put("description", item.description)
                    .put("files", manifestFiles).toString(2)
            )
            validate(stage)
            return commitStage(stage, item.id, item.version)
        } catch (error: Exception) {
            stage.deleteRecursively()
            throw error
        }
    }

    fun importOffline(input: InputStream): InstalledLibrary {
        val stage = File(root, ".offline-${System.nanoTime()}")
        require(stage.mkdirs()) { "Could not create offline staging directory." }
        try {
            var total = 0L
            var count = 0
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    count++
                    require(count <= MAX_ENTRIES) { "Offline package contains too many entries." }
                    val path = entry.name.trimEnd('/')
                    require(entry.isDirectory || path == MANIFEST || safeSourcePath(path)) { "Unsafe path in offline package." }
                    val target = File(stage, path).canonicalFile
                    require(target.toPath().startsWith(stage.canonicalFile.toPath())) { "Archive path traversal blocked." }
                    if (entry.isDirectory) target.mkdirs() else {
                        target.parentFile?.mkdirs()
                        target.outputStream().use { out ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val read = zip.read(buffer)
                                if (read < 0) break
                                total += read
                                require(total <= MAX_PACKAGE_BYTES) { "Offline package exceeds 10 MB." }
                                out.write(buffer, 0, read)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val metadata = validate(stage)
            return commitStage(stage, metadata.getString("id"), metadata.getString("version"))
        } catch (error: Exception) {
            stage.deleteRecursively()
            throw error
        }
    }

    fun installedLibraries(): List<InstalledLibrary> =
        root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.flatMap { idDir ->
            idDir.listFiles()?.filter { it.isDirectory }?.mapNotNull { versionDir ->
                runCatching {
                    val json = validate(versionDir)
                    InstalledLibrary(
                        json.getString("id"), json.getString("name"), json.getString("version"),
                        json.optString("description"), versionDir, json.getJSONArray("files").length()
                    )
                }.getOrNull()
            } ?: emptyList()
        }?.sortedBy { it.name.lowercase() } ?: emptyList()

    fun findInstalled(id: String): InstalledLibrary? = installedLibraries()
        .filter { it.id == id }.maxByOrNull { it.version }

    fun attachToProject(id: String, workspace: WorkspaceRepository, projectName: String) {
        val installed = findInstalled(id) ?: error("Install this library first.")
        workspace.attachLibrary(projectName, installed.directory, id)
    }

    fun exportOffline(id: String, version: String, output: OutputStream) {
        val directory = File(File(root, id), version).canonicalFile
        require(directory.toPath().startsWith(root.canonicalFile.toPath()) && directory.isDirectory)
        validate(directory)
        ZipOutputStream(output.buffered()).use { zip ->
            directory.walkTopDown().filter { it.isFile }.forEach { file ->
                val path = file.canonicalPath.removePrefix(directory.canonicalPath.trimEnd(File.separatorChar) + File.separator)
                    .replace(File.separatorChar, '/')
                require(path == MANIFEST || safeSourcePath(path))
                zip.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun commitStage(stage: File, id: String, version: String): InstalledLibrary {
        require(validId(id) && validVersion(version))
        val idRoot = File(root, id).canonicalFile
        require(idRoot.parentFile == root.canonicalFile)
        idRoot.mkdirs()
        val destination = File(idRoot, version)
        if (destination.exists()) {
            if (runCatching { validate(destination) }.isSuccess) {
                stage.deleteRecursively()
                return installedLibraries().first { it.id == id && it.version == version }
            }
            require(destination.deleteRecursively()) { "Could not replace corrupt library installation." }
        }
        require(stage.renameTo(destination)) { "Could not finalize library installation." }
        return installedLibraries().first { it.id == id && it.version == version }
    }

    private fun validate(directory: File): JSONObject {
        val manifest = File(directory, MANIFEST)
        require(manifest.isFile && manifest.length() <= 128 * 1024) { "Package manifest missing or too large." }
        val json = JSONObject(manifest.readText())
        require(json.optInt("schema") == 1) { "Unsupported library package schema." }
        require(validId(json.getString("id")) && validVersion(json.getString("version")))
        val records = json.getJSONArray("files")
        require(records.length() in 1..MAX_ENTRIES) { "Library package has no files or too many files." }
        var total = 0L
        val seen = HashSet<String>()
        for (index in 0 until records.length()) {
            val record = records.getJSONObject(index)
            val path = record.getString("path")
            val hash = record.getString("sha256")
            require(safeSourcePath(path) && seen.add(path)) { "Invalid or duplicate package path." }
            require(hash.matches(Regex("[a-fA-F0-9]{64}")))
            val file = File(directory, path).canonicalFile
            require(file.toPath().startsWith(directory.canonicalFile.toPath()) && file.isFile) {
                "Library file missing: $path"
            }
            total += file.length()
            require(total <= MAX_PACKAGE_BYTES) { "Library package exceeds 10 MB." }
            require(sha256(file).equals(hash, true)) { "Installed library checksum mismatch: $path" }
        }
        val actualFiles = directory.walkTopDown().filter { it.isFile && it.name != MANIFEST }
            .map { it.canonicalFile.relativeTo(directory.canonicalFile).path.replace(File.separatorChar, '/') }
            .toSet()
        require(actualFiles == seen) { "Library package contains unlisted or missing files." }
        return json
    }

    private fun parseCatalog(json: JSONObject): List<LibraryPackage> {
        require(json.optInt("schema") == 1) { "Unsupported catalogue schema." }
        val array = json.getJSONArray("packages")
        val result = ArrayList<LibraryPackage>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.getString("id")
            val version = item.getString("version")
            require(validId(id) && validVersion(version))
            val files = ArrayList<PackageFile>()
            val fileArray = item.getJSONArray("files")
            for (j in 0 until fileArray.length()) {
                val record = fileArray.getJSONObject(j)
                val path = record.getString("path")
                val url = record.getString("url")
                val hash = record.getString("sha256")
                require(safeSourcePath(path) && hash.matches(Regex("[a-fA-F0-9]{64}")))
                require(allowedUrl(url)) { "Only HTTPS GitHub raw-content package URLs are allowed." }
                files += PackageFile(path, url, hash)
            }
            require(files.isNotEmpty() && files.size <= MAX_ENTRIES)
            result += LibraryPackage(id, item.optString("name", id), version, item.optString("description"), files)
        }
        return result
    }

    private fun download(address: String, limit: Int): ByteArray {
        require(allowedUrl(address)) { "Only approved HTTPS GitHub raw URLs are allowed." }
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 12000
        connection.readTimeout = 20000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "CH32-Studio-Android")
        try {
            require(connection.responseCode == HttpURLConnection.HTTP_OK) { "HTTP download failed: ${connection.responseCode}." }
            require(connection.contentLengthLong < 0 || connection.contentLengthLong <= limit)
            val output = java.io.ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size() + count <= limit) { "Remote file exceeds size limit." }
                    output.write(buffer, 0, count)
                }
            }
            return output.toByteArray()
        } finally {
            connection.disconnect()
        }
    }

    private fun allowedUrl(value: String): Boolean = runCatching {
        val url = URL(value)
        url.protocol.equals("https", true) && url.host.equals("raw.githubusercontent.com", true)
    }.getOrDefault(false)

    private fun safeSourcePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.startsWith("\\") || path.contains('\\')) return false
        val parts = path.split('/')
        if (!parts.all { it.isNotBlank() && it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9._ -]{1,80}")) }) return false
        return parts.last().substringAfterLast('.', "").lowercase() in
            setOf("h", "c", "s", "txt", "md")
    }

    private fun validId(value: String) = value.matches(Regex("[a-z0-9][a-z0-9-]{1,63}"))
    private fun validVersion(value: String) = value.matches(Regex("""[0-9]+\.[0-9]+\.[0-9]+([+-][A-Za-z0-9.-]+)?"""))

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val CATALOG_URL = "https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/main/packages/catalog.json"
        private const val MANIFEST = "library.json"
        private const val MAX_CATALOG_BYTES = 1024 * 1024
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024
        private const val MAX_PACKAGE_BYTES = 10 * 1024 * 1024
        private const val MAX_ENTRIES = 300
    }
}
