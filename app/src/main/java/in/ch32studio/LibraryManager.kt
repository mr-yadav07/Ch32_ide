package com.ch32studio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import java.io.InputStream
import java.util.zip.ZipInputStream
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

data class LibraryPackage(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val license: String,
    val targets: List<String>,
    val dependencies: List<String>,
    val files: List<LibraryFile>
)

data class LibraryFile(
    val path: String,
    val sha256: String,
    val asset: String? = null,
    val url: String? = null
)

data class LibraryActionResult(val success: Boolean, val message: String)

/**
 * Select exactly one library version for the requested target.
 *
 * Explicit pins are resolved first and must be target-compatible. Without a
 * pin, incompatible versions are filtered out before semantic-version sorting.
 */
internal fun resolveLibraryDownloadRedirect(currentUrl: URL, location: String): URL {
    val resolved = URL(currentUrl, location)
    require(resolved.protocol.equals("https", true) && resolved.userInfo == null) {
        "Library downloads must remain on credential-free HTTPS URLs."
    }
    return resolved
}

internal fun verifyLibraryFileDigest(expected: String, actual: String) {
    require(Regex("^[a-fA-F0-9]{64}$").matches(expected) && expected.equals(actual, true)) {
        "Library file SHA-256 verification failed."
    }
}

internal fun normalizeLibraryArchiveEntryPath(path: String, isDirectory: Boolean): String {
    val normalized = if (isDirectory) path.removeSuffix("/") else path
    require(
        normalized.isNotBlank() && !normalized.startsWith("/") &&
            !normalized.contains('\\') && !normalized.contains('\u0000')
    ) { "Invalid package path." }
    val pieces = normalized.split('/')
    require(pieces.none { it.isBlank() || it == "." || it == ".." || it.length > 120 }) {
        "Unsafe package path: $normalized"
    }
    return normalized
}

internal fun selectCompatibleLibraryVersion(
    versions: List<LibraryPackage>,
    targetId: String,
    pinnedVersion: String?,
    compareVersions: (String, String) -> Int,
    supportsTarget: (LibraryPackage, String) -> Boolean
): LibraryPackage? {
    if (pinnedVersion != null) {
        val pinned = versions.firstOrNull { it.version == pinnedVersion }
            ?: error("Pinned library version $pinnedVersion is not installed.")
        require(supportsTarget(pinned, targetId)) {
            "Pinned library version $pinnedVersion does not support MCU $targetId."
        }
        return pinned
    }

    return versions
        .filter { supportsTarget(it, targetId) }
        .maxWithOrNull { left, right -> compareVersions(left.version, right.version) }
}

/** Semantic version ordering: numeric core, prerelease identifiers, then build metadata ignored. */
internal fun compareLibraryVersions(left: String, right: String): Int {
    data class Parts(val core: List<String>, val prerelease: List<String>?)

    fun parse(value: String): Parts {
        val withoutBuild = value.substringBefore('+')
        val pieces = withoutBuild.split('-', limit = 2)
        val core = Regex("[0-9]+|[A-Za-z]+").findAll(pieces[0]).map { it.value }.toList()
        val prerelease = pieces.getOrNull(1)?.split('.')?.filter { it.isNotEmpty() }
        return Parts(core, prerelease)
    }

    fun compareIdentifiers(a: String, b: String): Int {
        val an = a.toLongOrNull()
        val bn = b.toLongOrNull()
        return when {
            an != null && bn != null -> an.compareTo(bn)
            an != null -> -1
            bn != null -> 1
            else -> a.compareTo(b, ignoreCase = true)
        }
    }

    val a = parse(left)
    val b = parse(right)
    for (index in 0 until maxOf(a.core.size, b.core.size)) {
        val x = a.core.getOrNull(index) ?: "0"
        val y = b.core.getOrNull(index) ?: "0"
        val xn = x.toLongOrNull()
        val yn = y.toLongOrNull()
        val cmp = when {
            xn != null && yn != null -> xn.compareTo(yn)
            xn != null -> 1
            yn != null -> -1
            else -> x.compareTo(y, ignoreCase = true)
        }
        if (cmp != 0) return cmp
    }

    if (a.prerelease == null && b.prerelease == null) return 0
    if (a.prerelease == null) return 1
    if (b.prerelease == null) return -1
    for (index in 0 until maxOf(a.prerelease.size, b.prerelease.size)) {
        val x = a.prerelease.getOrNull(index) ?: return -1
        val y = b.prerelease.getOrNull(index) ?: return 1
        val cmp = compareIdentifiers(x, y)
        if (cmp != 0) return cmp
    }
    return 0
}

internal fun commitLibraryPackageStaging(staging: File, destination: File, backup: File) {
    if (backup.exists()) {
        if (!destination.exists()) {
            require(backup.renameTo(destination)) {
                "Could not recover the previous package version from its backup."
            }
        } else {
            require(backup.deleteRecursively()) { "Could not clear the stale package backup." }
        }
    }
    val hadPrevious = destination.exists()
    if (hadPrevious) {
        require(destination.renameTo(backup)) { "Could not stage the previous package version." }
    }
    if (!staging.renameTo(destination)) {
        val restored = !hadPrevious || backup.renameTo(destination)
        error(
            if (restored) "Could not commit the verified package installation; the previous version was restored."
            else "Could not commit the verified package installation or restore the previous version. Backup remains at ${backup.absolutePath}."
        )
    }
    // A leftover hidden backup is intentionally excluded from the installed
    // catalogue; cleanup failure must not hide the committed destination package.
    if (backup.exists()) backup.deleteRecursively()
}

/**
 * Resolve a package and its transitive dependencies in dependency-first order.
 * Shared dependencies are installed once; missing nodes and cycles fail closed.
 */
internal fun resolveLibraryInstallOrder(
    rootId: String,
    catalogue: Map<String, LibraryPackage>
): List<LibraryPackage> {
    val ordered = mutableListOf<LibraryPackage>()
    val visiting = linkedSetOf<String>()
    val visited = mutableSetOf<String>()

    fun visit(id: String) {
        if (id in visited) return
        require(visiting.add(id)) { "Circular dependency detected at $id." }
        val pkg = catalogue[id] ?: error("Package '$id' is absent from the catalogue.")
        pkg.dependencies.forEach(::visit)
        visiting.remove(id)
        visited.add(id)
        ordered += pkg
    }

    visit(rootId)
    return ordered
}

/**
 * Offline-first library manager.
 *
 * Online packages are fetched from an HTTPS JSON registry. Every file has a
 * mandatory SHA-256 digest. Files are staged, path-validated and atomically
 * installed only after the complete package has passed verification.
 */
class LibraryManager(context: Context) {
    private val app = context.applicationContext
    private val assets = app.assets
    private val root = File(app.filesDir, "libraries").apply { mkdirs() }
    private val cacheFile = File(root, "online-catalog.json")

    fun offlineCatalog(): List<LibraryPackage> = runCatching {
        val json = assets.open(OFFLINE_INDEX).bufferedReader().use { it.readText() }
        parseCatalog(json, offline = true)
    }.getOrDefault(emptyList())

    fun cachedOnlineCatalog(): List<LibraryPackage> = runCatching {
        if (!cacheFile.isFile) emptyList() else parseCatalog(cacheFile.readText(), offline = false)
    }.getOrDefault(emptyList())

    fun installedLibraries(): List<LibraryPackage> {
        val result = mutableListOf<LibraryPackage>()
        root.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach { idDir ->
            idDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach { versionDir ->
                val metadata = File(versionDir, PACKAGE_METADATA)
                if (metadata.isFile) {
                    runCatching { result += parseInstalled(metadata.readText()) }
                }
            }
        }
        return result.sortedBy { it.name.lowercase() }
    }

    /**
     * Resolve exactly one installed version per package ID. An explicit project
     * pin wins; otherwise the highest semantic version is selected. This avoids
     * compiling duplicate versions of the same library into one firmware image.
     */
    fun installedRootsForTarget(
        targetId: String,
        pinnedVersions: Map<String, String> = emptyMap()
    ): List<File> {
        val groups = installedLibraries().groupBy { it.id }
        val unknownPins = pinnedVersions.keys - groups.keys
        require(unknownPins.isEmpty()) {
            "Project library pin(s) are not installed: ${unknownPins.sorted().joinToString()}"
        }
        return groups.toSortedMap().mapNotNull { (id, versions) ->
            val selected = selectCompatibleLibraryVersion(
                versions = versions,
                targetId = targetId,
                pinnedVersion = pinnedVersions[id],
                compareVersions = ::compareVersions,
                supportsTarget = ::supportsTarget
            ) ?: return@mapNotNull null
            packageRoot(selected.id, selected.version).also { path ->
                require(path.isDirectory) { "Installed library files are missing: ${selected.id}@${selected.version}" }
            }
        }
    }

    fun refreshOnlineCatalog(): Pair<List<LibraryPackage>, LibraryActionResult> {
        return try {
            val bytes = download(ONLINE_INDEX_URL, MAX_CATALOG_BYTES)
            val text = bytes.toString(Charsets.UTF_8)
            val packages = parseCatalog(text, offline = false)
            require(packages.isNotEmpty()) { "The online catalogue contains no installable packages." }
            writeAtomic(cacheFile, text)
            packages to LibraryActionResult(true, "Online catalogue refreshed: ${packages.size} package(s).")
        } catch (error: Exception) {
            cachedOnlineCatalog() to LibraryActionResult(
                false,
                "Online catalogue unavailable: ${error.message ?: error.javaClass.simpleName}. Offline packages remain available."
            )
        }
    }

    fun installOffline(id: String): LibraryActionResult {
        return try {
            val catalogue = offlineCatalog().associateBy { it.id }
            installOfflineRecursive(id, catalogue)
            LibraryActionResult(true, "Installed $id from the offline package bundle.")
        } catch (error: Exception) {
            LibraryActionResult(false, "Offline install failed: ${error.message}")
        }
    }

    fun installOnline(id: String): LibraryActionResult {
        return try {
            var catalogue = cachedOnlineCatalog()
            if (catalogue.none { it.id == id }) {
                val refreshed = refreshOnlineCatalog()
                catalogue = refreshed.first
                require(refreshed.second.success || catalogue.isNotEmpty()) { refreshed.second.message }
            }
            val packages = catalogue.associateBy { it.id }
            installOnlineRecursive(id, packages)
            LibraryActionResult(true, "Installed $id from the online catalogue.")
        } catch (error: Exception) {
            LibraryActionResult(false, "Online install failed: ${error.message}")
        }
    }

    /** Import a user-selected offline ZIP with a root library.json manifest. */
    fun importZip(input: InputStream): LibraryActionResult {
        val extraction = File(root, ".import-staging-${System.nanoTime()}")
        return try {
            require(extraction.mkdirs()) { "Could not create offline import staging folder." }
            val extractedFiles = mutableListOf<LibraryFile>()
            var manifestBytes: ByteArray? = null
            var totalBytes = 0
            var entryCount = 0
            var totalEntryCount = 0
            val seenPaths = mutableSetOf<String>()
            ZipInputStream(BoundedInputStream(input, MAX_PACKAGE_ARCHIVE_BYTES).buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    totalEntryCount++
                    require(totalEntryCount <= MAX_PACKAGE_ARCHIVE_ENTRIES) {
                        "ZIP contains too many files and folders."
                    }
                    val relativePath = normalizeLibraryArchiveEntryPath(entry.name, entry.isDirectory)
                    require(seenPaths.add(relativePath)) { "ZIP contains a duplicate path: $relativePath" }
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }
                    entryCount++
                    require(entryCount <= MAX_PACKAGE_FILES + 1) { "ZIP contains too many files." }
                    val bytes = readLimited(zip, MAX_PACKAGE_FILE_BYTES)
                    totalBytes += bytes.size
                    require(totalBytes <= MAX_IMPORT_BYTES) { "ZIP expands beyond the offline import limit." }
                    if (relativePath == "library.json") {
                        require(manifestBytes == null) { "ZIP contains more than one library.json." }
                        manifestBytes = bytes
                    } else {
                        require(relativePath != PACKAGE_METADATA) { "ZIP cannot supply internal package metadata." }
                        val output = safePackagePath(extraction, relativePath)
                        val parent = output.parentFile ?: error("Invalid ZIP output path.")
                        require(parent.mkdirs() || parent.isDirectory) { "Could not create folder for $relativePath." }
                        FileOutputStream(output).use { stream ->
                            stream.write(bytes)
                            stream.fd.sync()
                        }
                        extractedFiles += LibraryFile(relativePath, sha256(bytes))
                    }
                    zip.closeEntry()
                }
            }
            val manifestText = requireNotNull(manifestBytes) {
                "Offline ZIP must contain library.json at its root."
            }.toString(Charsets.UTF_8)
            val metadata = JSONObject(manifestText)
            val pkg = LibraryPackage(
                id = metadata.getString("id"),
                name = metadata.getString("name"),
                version = metadata.getString("version"),
                description = metadata.optString("description"),
                license = metadata.optString("license", "Unspecified"),
                targets = jsonArrayStrings(metadata.optJSONArray("targets")),
                dependencies = jsonArrayStrings(metadata.optJSONArray("dependencies")),
                files = extractedFiles
            )
            validatePackage(pkg)
            val installedIds = installedLibraries().map { it.id }.toSet()
            require(pkg.dependencies.all { it in installedIds }) {
                "Install the package dependencies first: ${pkg.dependencies.filterNot { it in installedIds }.joinToString()}."
            }
            installPackage(pkg) { file ->
                safePackagePath(extraction, file.path).readBytes()
            }
            LibraryActionResult(true, "Imported offline library ${pkg.name} (${pkg.version}).")
        } catch (error: Exception) {
            LibraryActionResult(false, "Offline ZIP import failed: ${error.message}")
        } finally {
            extraction.deleteRecursively()
        }
    }

    fun uninstall(id: String): LibraryActionResult {
        return try {
            require(ID_PATTERN.matches(id)) { "Invalid library identifier." }
            val directory = File(root, id).canonicalFile
            require(directory.parentFile == root.canonicalFile) { "Invalid library path." }
            if (!directory.exists()) return LibraryActionResult(true, "Library is not installed.")
            val dependents = installedLibraries()
                .filter { it.id != id && id in it.dependencies }
                .map { "${it.id}@${it.version}" }
            require(dependents.isEmpty()) {
                "Cannot uninstall $id while installed package(s) depend on it: ${dependents.sorted().joinToString()}. Uninstall dependents first."
            }
            require(directory.deleteRecursively()) { "Could not remove the installed package." }
            LibraryActionResult(true, "Uninstalled $id.")
        } catch (error: Exception) {
            LibraryActionResult(false, "Uninstall failed: ${error.message}")
        }
    }

    private fun installOfflineRecursive(
        id: String,
        catalogue: Map<String, LibraryPackage>
    ) {
        val order = resolveLibraryInstallOrder(id, catalogue)
        for (pkg in order) {
            installPackage(pkg) { file ->
                val asset = requireNotNull(file.asset) { "Offline file is missing its asset path." }
                require(asset.startsWith("offline-libraries/") && !asset.contains("..")) { "Unsafe offline asset path." }
                assets.open(asset).use { input -> readLimited(input, MAX_PACKAGE_FILE_BYTES) }
            }
        }
    }

    private fun installOnlineRecursive(
        id: String,
        catalogue: Map<String, LibraryPackage>
    ) {
        val order = resolveLibraryInstallOrder(id, catalogue)
        for (pkg in order) {
            installPackage(pkg) { file ->
                val url = requireNotNull(file.url) { "Online file is missing its URL." }
                download(url, MAX_PACKAGE_FILE_BYTES)
            }
        }
    }

    private fun installPackage(pkg: LibraryPackage, load: (LibraryFile) -> ByteArray) {
        validatePackage(pkg)
        val staging = File(root, ".staging-${pkg.id}-${System.nanoTime()}")
        if (staging.exists()) staging.deleteRecursively()
        require(staging.mkdirs()) { "Could not create package staging folder." }
        try {
            for (entry in pkg.files) {
                val bytes = load(entry)
                val actual = sha256(bytes)
                try {
                    verifyLibraryFileDigest(entry.sha256, actual)
                } catch (_: IllegalArgumentException) {
                    error("SHA-256 mismatch for ${entry.path}; package was not installed.")
                }
                val output = safePackagePath(staging, entry.path)
                val outputParent = output.parentFile ?: error("Invalid package output path.")
                require(outputParent.mkdirs() || outputParent.isDirectory) { "Could not create package folder for ${entry.path}." }
                FileOutputStream(output).use { stream ->
                    stream.write(bytes)
                    stream.fd.sync()
                }
            }
            val metadata = JSONObject()
                .put("id", pkg.id)
                .put("name", pkg.name)
                .put("version", pkg.version)
                .put("description", pkg.description)
                .put("license", pkg.license)
                .put("targets", JSONArray(pkg.targets))
                .put("dependencies", JSONArray(pkg.dependencies))
                .put("installedFiles", JSONArray(pkg.files.map { it.path }))
                .put("schema", 1)
            writeAtomic(File(staging, PACKAGE_METADATA), metadata.toString(2))

            val destination = packageRoot(pkg.id, pkg.version)
            val parent = destination.parentFile ?: error("Invalid package destination.")
            require(parent.mkdirs() || parent.isDirectory) { "Could not create package install directory." }
            val backup = File(parent, ".previous-${pkg.version}")
            commitLibraryPackageStaging(staging, destination, backup)
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun parseCatalog(text: String, offline: Boolean): List<LibraryPackage> {
        val json = JSONObject(text)
        require(json.optInt("schema") == 1) { "Unsupported library catalogue schema." }
        val array = json.optJSONArray("libraries") ?: JSONArray()
        val packages = mutableListOf<LibraryPackage>()
        for (index in 0 until array.length()) {
            val item = array.getJSONObject(index)
            val files = item.optJSONArray("files") ?: JSONArray()
            val entries = mutableListOf<LibraryFile>()
            for (fileIndex in 0 until files.length()) {
                val file = files.getJSONObject(fileIndex)
                entries += LibraryFile(
                    path = file.getString("path"),
                    sha256 = file.getString("sha256"),
                    asset = file.optString("asset").takeIf { it.isNotBlank() },
                    url = file.optString("url").takeIf { it.isNotBlank() }
                )
            }
            packages += LibraryPackage(
                id = item.getString("id"),
                name = item.optString("name", item.getString("id")),
                version = item.getString("version"),
                description = item.optString("description"),
                license = item.optString("license", "Unspecified"),
                targets = jsonArrayStrings(item.optJSONArray("targets")),
                dependencies = jsonArrayStrings(item.optJSONArray("dependencies")),
                files = entries
            )
        }
        require(packages.map { it.id }.distinct().size == packages.size) {
            "Library catalogue contains duplicate package IDs."
        }
        packages.forEach {
            validatePackage(it)
            if (offline) require(it.files.all { f -> f.asset != null }) { "Offline package has a remote-only file." }
            else require(it.files.all { f -> f.url != null }) { "Online package has a file without a URL." }
        }
        require(packages.map { it.id }.distinct().size == packages.size) { "Duplicate library ID in catalogue." }
        return packages.sortedBy { it.name.lowercase() }
    }

    private fun parseInstalled(text: String): LibraryPackage {
        val item = JSONObject(text)
        return LibraryPackage(
            id = item.getString("id"),
            name = item.optString("name"),
            version = item.getString("version"),
            description = item.optString("description"),
            license = item.optString("license"),
            targets = jsonArrayStrings(item.optJSONArray("targets")),
            dependencies = jsonArrayStrings(item.optJSONArray("dependencies")),
            files = emptyList()
        )
    }

    private fun validatePackage(pkg: LibraryPackage) {
        require(ID_PATTERN.matches(pkg.id)) { "Invalid library ID: ${pkg.id}" }
        require(VERSION_PATTERN.matches(pkg.version)) { "Invalid library version: ${pkg.version}" }
        require(pkg.name.isNotBlank() && pkg.name.length <= 100) { "Invalid library name." }
        require(pkg.files.isNotEmpty() && pkg.files.size <= MAX_PACKAGE_FILES) { "Package file count is invalid." }
        require(pkg.targets.isNotEmpty()) { "Package target compatibility is not declared." }
        require(pkg.files.map { it.path }.distinct().size == pkg.files.size) { "Duplicate package file paths." }
        for (file in pkg.files) {
            validateRelativePath(file.path)
            require(SHA_PATTERN.matches(file.sha256)) { "Invalid SHA-256 for ${file.path}." }
            if (file.url != null) {
                val packageUrl = URL(file.url)
                require(packageUrl.protocol.equals("https", true) && packageUrl.userInfo == null) {
                    "Only credential-free HTTPS package URLs are allowed."
                }
            }
        }
        require(pkg.dependencies.all { ID_PATTERN.matches(it) }) { "Invalid dependency identifier." }
        require(pkg.dependencies.distinct().size == pkg.dependencies.size) { "Duplicate library dependencies are not allowed." }
        require(pkg.id !in pkg.dependencies) { "A library cannot depend on itself." }
    }

    private fun supportsTarget(pkg: LibraryPackage, targetId: String): Boolean =
        pkg.targets.any { it == "*" || it.equals(targetId, true) }

    private fun compareVersions(left: String, right: String): Int =
        compareLibraryVersions(left, right)

    private fun packageRoot(id: String, version: String): File =
        File(File(root, id), version).canonicalFile.also {
            require(it.toPath().startsWith(root.canonicalFile.toPath())) { "Package path escapes library storage." }
        }

    private fun safePackagePath(base: File, relative: String): File {
        validateRelativePath(relative)
        val output = File(base, relative.replace('/', File.separatorChar)).canonicalFile
        require(output.toPath().startsWith(base.canonicalFile.toPath())) { "Package file escapes staging directory." }
        return output
    }

    private fun validateRelativePath(path: String) {
        normalizeLibraryArchiveEntryPath(path, isDirectory = false)
    }

    private fun download(url: String, maxBytes: Int): ByteArray {
        var current = URL(url)
        require(current.protocol.equals("https", true) && current.userInfo == null) {
            "Only credential-free HTTPS downloads are supported."
        }

        for (redirect in 0..MAX_REDIRECTS) {
            require(current.protocol.equals("https", true)) { "HTTPS redirect to an insecure URL was blocked." }
            val connection = current.openConnection() as? HttpsURLConnection
                ?: error("Secure HTTPS connection could not be created.")
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "CH32-Studio-Android")
            connection.setRequestProperty("Accept", "application/json, application/octet-stream, */*")
            try {
                connection.connect()
                val status = connection.responseCode
                if (status in 300..399) {
                    require(redirect < MAX_REDIRECTS) { "Too many HTTPS redirects while downloading package data." }
                    val location = connection.getHeaderField("Location")
                        ?: error("HTTPS redirect did not include a Location header.")
                    current = resolveLibraryDownloadRedirect(current, location)
                    continue
                }
                require(status in 200..299) { "HTTP $status while downloading package data." }
                val length = connection.contentLengthLong
                require(length < 0 || length <= maxBytes) { "Download exceeds the permitted size." }
                return connection.inputStream.use { readLimited(it, maxBytes) }
            } finally {
                connection.disconnect()
            }
        }
        error("Too many HTTPS redirects while downloading package data.")
    }

    private fun readLimited(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= maxBytes) { "Downloaded file exceeds the permitted size." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun writeAtomic(file: File, text: String) {
        val parent = file.parentFile ?: error("Invalid package metadata path.")
        require(parent.mkdirs() || parent.isDirectory) { "Could not create package metadata folder." }
        val temp = File(parent, ".ch32-tmp-${file.name}-${System.nanoTime()}")
        try {
            FileOutputStream(temp).use { stream ->
                stream.write(text.toByteArray(Charsets.UTF_8))
                stream.fd.sync()
            }
            try {
                java.nio.file.Files.move(
                    temp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(
                    temp.toPath(), file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        } finally {
            if (temp.exists()) runCatching { temp.delete() }
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun jsonArrayStrings(array: JSONArray?): List<String> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }

    companion object {
        private const val OFFLINE_INDEX = "offline-libraries/index.json"
        private const val ONLINE_INDEX_URL =
            "https://raw.githubusercontent.com/mr-yadav07/Ch32_ide/audit/deep-completion/library-registry/index.json"
        private const val PACKAGE_METADATA = ".ch32-library.json"
        private const val MAX_CATALOG_BYTES = 1024 * 1024
        private const val MAX_PACKAGE_FILE_BYTES = 8 * 1024 * 1024
        private const val MAX_IMPORT_BYTES = 32 * 1024 * 1024
        private const val MAX_PACKAGE_ARCHIVE_BYTES = 40L * 1024L * 1024L
        private const val MAX_PACKAGE_FILES = 256
        private const val MAX_PACKAGE_ARCHIVE_ENTRIES = 1024
        private const val CONNECT_TIMEOUT_MS = 15000
        private const val READ_TIMEOUT_MS = 30000
        private const val MAX_REDIRECTS = 5
        private val ID_PATTERN = Regex("[a-z0-9][a-z0-9._-]{1,63}")
        private val VERSION_PATTERN = Regex("[0-9A-Za-z][0-9A-Za-z.+_-]{0,63}")
        private val SHA_PATTERN = Regex("[a-fA-F0-9]{64}")
    }
}
