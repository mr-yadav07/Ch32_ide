package com.ch32studio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID

/**
 * Offline-first library manager.
 *
 * Offline packages are bundled as app assets. Online packages are described by
 * a signed-by-content SHA-256 registry hosted in this repository. Package files
 * are downloaded over HTTPS, staged, hash-checked and atomically installed.
 */
class LibraryManager(context: Context) {
    data class PackageFile(
        val path: String,
        val sha256: String,
        val asset: String?,
        val url: String?
    )

    data class PackageDefinition(
        val id: String,
        val name: String,
        val version: String,
        val description: String,
        val files: List<PackageFile>
    )

    data class LibraryItem(
        val id: String,
        val name: String,
        val description: String,
        val availableVersion: String,
        val installedVersion: String?,
        val offlineAvailable: Boolean,
        val onlineAvailable: Boolean,
        val installed: Boolean
    )

    data class OperationResult(val success: Boolean, val message: String)

    private val app = context.applicationContext
    private val assets = app.assets
    private val root = File(app.filesDir, "libraries").apply { mkdirs() }
    private val cache = File(app.filesDir, "library-registry-cache.json")
    private val offlineRegistryAsset = "library-catalog/registry.json"

    fun packages(): List<LibraryItem> {
        val offline = readOfflineRegistry().associateBy { it.id }
        val online = readCachedOnlineRegistry().associateBy { it.id }
        val installed = installedVersions()
        val ids = (offline.keys + online.keys + installed.keys).toSortedSet()
        return ids.mapNotNull { id ->
            val local = offline[id]
            val remote = online[id]
            val packageInfo = remote ?: local
            if (packageInfo == null) return@mapNotNull null
            LibraryItem(
                id = id,
                name = packageInfo.name,
                description = packageInfo.description,
                availableVersion = packageInfo.version,
                installedVersion = installed[id],
                offlineAvailable = local != null,
                onlineAvailable = remote != null,
                installed = installed.containsKey(id)
            )
        }
    }

    fun refreshOnlineCatalog(): OperationResult {
        return try {
            val bytes = downloadBytes(REGISTRY_URL, MAX_REGISTRY_BYTES)
            val parsed = parseRegistry(String(bytes, Charsets.UTF_8))
            require(parsed.isNotEmpty()) { "Online registry contains no packages." }
            atomicWrite(cache, bytes)
            OperationResult(true, "Online library catalogue refreshed (" + parsed.size + " packages).")
        } catch (error: Exception) {
            OperationResult(false, "Online catalogue unavailable: " + (error.message ?: error.javaClass.simpleName))
        }
    }

    fun installOffline(id: String): OperationResult {
        val definition = readOfflineRegistry().firstOrNull { it.id == id }
            ?: return OperationResult(false, "This package is not included in the offline bundle.")
        return install(definition, offline = true)
    }

    fun installOnline(id: String): OperationResult {
        val definition = readCachedOnlineRegistry().firstOrNull { it.id == id }
            ?: return OperationResult(false, "Refresh the online catalogue before installing this package.")
        return install(definition, offline = false)
    }

    fun uninstall(id: String): OperationResult {
        if (!validId(id)) return OperationResult(false, "Invalid library identifier.")
        val installed = File(root, id).canonicalFile
        if (installed.parentFile != root.canonicalFile) {
            return OperationResult(false, "Unsafe library path.")
        }
        if (!installed.exists()) return OperationResult(true, "Library is not installed.")
        return if (installed.deleteRecursively()) {
            OperationResult(true, "Removed library " + id + ".")
        } else {
            OperationResult(false, "Could not remove library " + id + ".")
        }
    }

    fun includeDirectories(): List<File> {
        return root.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.flatMap { packageDir ->
                listOf(File(packageDir, "include"), File(packageDir, "src"))
                    .filter { it.isDirectory }
            }
            ?: emptyList()
    }

    fun sourceFiles(): List<File> {
        return root.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.flatMap { packageDir ->
                packageDir.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase() in SOURCE_EXTENSIONS }
                    .filter { it.canonicalFile.toPath().startsWith(packageDir.canonicalFile.toPath()) }
                    .toList()
            }
            ?: emptyList()
    }

    private fun install(definition: PackageDefinition, offline: Boolean): OperationResult {
        if (!validId(definition.id)) return OperationResult(false, "Invalid package identifier.")
        if (definition.files.isEmpty() || definition.files.size > MAX_PACKAGE_FILES) {
            return OperationResult(false, "Package file count is invalid.")
        }

        val staging = File(root, ".install-" + definition.id + "-" + UUID.randomUUID().toString())
        val destination = File(root, definition.id).canonicalFile
        if (destination.parentFile != root.canonicalFile) {
            return OperationResult(false, "Unsafe library destination.")
        }

        return try {
            staging.mkdirs()
            var totalBytes = 0L
            for (file in definition.files) {
                validateRelativePath(file.path)
                require(file.sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
                    "Package file has an invalid SHA-256: " + file.path
                }

                val data = if (offline) {
                    val assetPath = file.asset ?: error("Offline asset path is missing for " + file.path)
                    require(assetPath.startsWith("offline-libraries/") && !assetPath.contains("..")) {
                        "Unsafe offline asset path."
                    }
                    assets.open(assetPath).use { readLimited(it, MAX_FILE_BYTES) }
                } else {
                    val downloadUrl = file.url ?: error("Download URL is missing for " + file.path)
                    downloadBytes(downloadUrl, MAX_FILE_BYTES)
                }
                totalBytes += data.size
                require(totalBytes <= MAX_PACKAGE_BYTES) { "Package exceeds the 8 MB installation limit." }
                require(sha256(data).equals(file.sha256, ignoreCase = true)) {
                    "SHA-256 verification failed for " + file.path
                }

                val output = File(staging, file.path).canonicalFile
                require(output.toPath().startsWith(staging.canonicalFile.toPath())) {
                    "Package path escaped its installation directory."
                }
                output.parentFile?.mkdirs()
                atomicWrite(output, data)
            }

            val metadata = JSONObject()
                .put("id", definition.id)
                .put("name", definition.name)
                .put("version", definition.version)
                .put("installed_from", if (offline) "offline" else "online")
                .put("files", definition.files.size)
            atomicWrite(File(staging, "installed.json"), metadata.toString(2).toByteArray(Charsets.UTF_8))

            val backup = File(root, ".backup-" + definition.id)
            if (backup.exists()) backup.deleteRecursively()
            if (destination.exists() && !destination.renameTo(backup)) {
                error("Could not stage the previous library version.")
            }
            if (!staging.renameTo(destination)) {
                if (backup.exists()) backup.renameTo(destination)
                error("Could not activate the verified library package.")
            }
            backup.deleteRecursively()
            OperationResult(true, "Installed " + definition.name + " " + definition.version +
                (if (offline) " from offline bundle." else " from online registry."))
        } catch (error: Exception) {
            staging.deleteRecursively()
            OperationResult(false, "Library installation failed: " +
                (error.message ?: error.javaClass.simpleName))
        }
    }

    private fun installedVersions(): Map<String, String> {
        return root.listFiles()
            ?.filter { it.isDirectory && validId(it.name) }
            ?.mapNotNull { directory ->
                runCatching {
                    val metadata = JSONObject(File(directory, "installed.json").readText())
                    val id = metadata.optString("id")
                    val version = metadata.optString("version")
                    if (id == directory.name && version.isNotBlank()) id to version else null
                }.getOrNull()
            }
            ?.toMap()
            ?: emptyMap()
    }

    private fun readOfflineRegistry(): List<PackageDefinition> {
        return runCatching {
            assets.open(offlineRegistryAsset).bufferedReader().use {
                parseRegistry(it.readText())
            }
        }.getOrDefault(emptyList())
    }

    private fun readCachedOnlineRegistry(): List<PackageDefinition> {
        if (!cache.isFile) return emptyList()
        return runCatching { parseRegistry(cache.readText()) }.getOrDefault(emptyList())
    }

    private fun parseRegistry(raw: String): List<PackageDefinition> {
        val rootJson = JSONObject(raw)
        require(rootJson.optInt("schema") == 1) { "Unsupported library registry schema." }
        val array = rootJson.optJSONArray("packages") ?: JSONArray()
        require(array.length() <= MAX_PACKAGES) { "Registry contains too many packages." }
        val result = mutableListOf<PackageDefinition>()
        val ids = mutableSetOf<String>()
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val id = item.getString("id")
            require(validId(id) && ids.add(id)) { "Invalid or duplicate package id: " + id }
            val filesJson = item.optJSONArray("files") ?: JSONArray()
            require(filesJson.length() in 1..MAX_PACKAGE_FILES) { "Invalid file list for " + id }
            val files = (0 until filesJson.length()).map { fileIndex ->
                val entry = filesJson.getJSONObject(fileIndex)
                PackageFile(
                    path = entry.getString("path"),
                    sha256 = entry.getString("sha256"),
                    asset = entry.optString("asset").takeIf { it.isNotBlank() },
                    url = entry.optString("url").takeIf { it.isNotBlank() }
                )
            }
            result += PackageDefinition(
                id = id,
                name = item.getString("name"),
                version = item.getString("version"),
                description = item.optString("description"),
                files = files
            )
        }
        return result
    }

    private fun downloadBytes(address: String, maximumBytes: Int): ByteArray {
        val url = URL(address)
        require(url.protocol == "https" && url.host in ALLOWED_DOWNLOAD_HOSTS) {
            "Only HTTPS downloads from the approved GitHub raw-content host are allowed."
        }
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "CH32-Studio-Android")
            setRequestProperty("Accept", "application/json, application/octet-stream")
        }
        try {
            val status = connection.responseCode
            require(status == HttpURLConnection.HTTP_OK) { "HTTP " + status + " for " + address }
            require(connection.url.protocol == "https" && connection.url.host in ALLOWED_DOWNLOAD_HOSTS) {
                "Download redirected outside the approved HTTPS host."
            }
            val length = connection.contentLengthLong
            require(length < 0 || length <= maximumBytes) { "Download exceeds size limit." }
            connection.inputStream.use { return readLimited(it, maximumBytes) }
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(input: java.io.InputStream, maximumBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= maximumBytes) { "Downloaded file exceeds size limit." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun validateRelativePath(path: String) {
        require(path.isNotBlank() && !path.startsWith("/") && !path.startsWith("\\") &&
            !path.contains("\\") && path.split("/").none { it.isBlank() || it == "." || it == ".." }) {
            "Unsafe package file path: " + path
        }
    }

    private fun validId(id: String): Boolean =
        id.matches(Regex("[a-z0-9][a-z0-9._-]{1,63}"))

    private fun atomicWrite(file: File, data: ByteArray) {
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.outputStream().use { stream ->
            stream.write(data)
            stream.fd.sync()
        }
        if (file.exists() && !file.delete()) error("Could not replace " + file.name)
        if (!temporary.renameTo(file)) {
            temporary.delete()
            error("Could not activate " + file.name)
        }
    }

    private fun sha256(data: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(data)
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val REGISTRY_URL =
            "https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/main/packages/registry.json"
        private const val MAX_REGISTRY_BYTES = 1024 * 1024
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024
        private const val MAX_PACKAGE_BYTES = 8 * 1024 * 1024
        private const val MAX_PACKAGE_FILES = 100
        private const val MAX_PACKAGES = 500
        private val ALLOWED_DOWNLOAD_HOSTS = setOf("raw.githubusercontent.com")
        private val SOURCE_EXTENSIONS = setOf("c", "cpp", "cc")
    }
}
