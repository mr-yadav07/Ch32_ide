package com.ch32studio

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Installs MCU SDK resources from verified APK assets when available, with a
 * pinned HTTPS archive as the fallback for resources not bundled offline.
 */
internal fun resolveMcuResourceRedirect(currentUrl: URL, location: String): URL {
    val resolved = URL(currentUrl, location)
    require(resolved.protocol.equals("https", ignoreCase = true) && resolved.userInfo == null) {
        "SDK redirects must remain on credential-free HTTPS URLs."
    }
    return resolved
}

internal fun validateMcuResourceContentLength(length: Long) {
    require(length == -1L || length in 1..(8L * 1024L * 1024L)) {
        "SDK archive has an invalid or excessive size."
    }
}

object McuResourceInstaller {
    data class Result(val success: Boolean, val message: String)

    fun isInstalled(resource: McuResourcePackage, toolchainRoot: File): Boolean {
        val expectedHash = expectedResourceHash(resource, toolchainRoot) ?: return false
        val destination = File(toolchainRoot, resource.installPath).canonicalFile
        if (!destination.toPath().startsWith(toolchainRoot.canonicalFile.toPath())) return false
        val marker = File(destination, ".ch32-resource-sha256")
        return destination.isDirectory && marker.isFile &&
            marker.readText().trim().equals(expectedHash, ignoreCase = true) &&
            verifyExtractedTree(destination)
    }

    fun install(
        resource: McuResourcePackage,
        toolchainRoot: File,
        cacheRoot: File
    ): Result {
        return try {
            val destination = File(toolchainRoot, resource.installPath).canonicalFile
            require(destination.toPath().startsWith(toolchainRoot.canonicalFile.toPath())) {
                "MCU resource destination escapes the toolchain directory."
            }
            val bundledRoot = File(toolchainRoot, resource.sourcePath).canonicalFile
            if (bundledRoot.isDirectory) {
                val bundledHash = if (resource.kind == McuResourceKind.DEVICE_SDK) {
                    bundledSdkFingerprint(bundledRoot)
                } else {
                    bundledResourceFingerprint(bundledRoot)
                }
                if (isInstalled(resource, toolchainRoot)) {
                    return Result(true, "Bundled SDK resource already installed and verified: ${resource.id}.")
                }
                if (resource.kind == McuResourceKind.DEVICE_SDK) {
                    installBundledWchSdk(resource, bundledRoot, destination, bundledHash)
                } else {
                    installBundledFiles(resource, bundledRoot, destination, bundledHash)
                }
            } else {
                if (!resource.downloadFallbackAllowed) {
                    error("Required offline SDK resource is missing: ${resource.sourcePath}")
                }
                val url = resource.downloadUrl
                    ?: error("Resource ${resource.id} is not bundled and has no online source.")
                val expectedHash = resource.archiveSha256?.lowercase()
                    ?: error("Remote resource ${resource.id} has no pinned SHA-256.")
                val prefix = resource.archivePrefix
                    ?: error("Remote resource ${resource.id} has no archive extraction prefix.")
                require(expectedHash.matches(Regex("[0-9a-f]{64}"))) { "Invalid pinned archive SHA-256." }
                require(url.startsWith("https://")) { "MCU resources must be downloaded over HTTPS." }
                if (isInstalled(resource, toolchainRoot)) {
                    return Result(true, "Pinned SDK resource already installed and verified: ${resource.id}.")
                }
                if (!cacheRoot.exists() && !cacheRoot.mkdirs()) error("Could not create MCU resource cache.")
                val archive = File(cacheRoot, "${resource.id}.zip")
                if (!archive.isFile || sha256(archive) != expectedHash) download(url, archive)
                require(sha256(archive) == expectedHash) {
                    "Downloaded ${resource.id} archive failed its pinned SHA-256 check."
                }
                installArchive(resource, archive, destination, prefix, expectedHash)
            }
        } catch (error: Exception) {
            Result(false, "MCU resource ${resource.id} installation failed: ${error.message}")
        }
    }

    private fun expectedResourceHash(resource: McuResourcePackage, toolchainRoot: File): String? {
        val bundledRoot = File(toolchainRoot, resource.sourcePath).canonicalFile
        if (bundledRoot.isDirectory) {
            return runCatching {
                if (resource.kind == McuResourceKind.DEVICE_SDK) bundledSdkFingerprint(bundledRoot)
                else bundledResourceFingerprint(bundledRoot)
            }.getOrNull()
        }
        return resource.archiveSha256?.lowercase()
    }

    private fun bundledSdkFingerprint(sourceRoot: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val sourceDirectories = listOf("include", "startup", "system", "peripheral")
        for (directory in sourceDirectories) {
            val root = File(sourceRoot, directory)
            require(root.isDirectory) { "Bundled VM00X SDK directory is missing: $directory" }
            val files = root.walkTopDown().filter { it.isFile }
                .sortedBy { it.relativeTo(sourceRoot).path }.toList()
            for (file in files) {
                digest.update((file.relativeTo(sourceRoot).path + "\n").toByteArray(Charsets.UTF_8))
                file.inputStream().use { input ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun bundledResourceFingerprint(sourceRoot: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val files = sourceRoot.walkTopDown().filter { it.isFile }
            .sortedBy { it.relativeTo(sourceRoot).path }.toList()
        require(files.isNotEmpty()) { "Bundled MCU resource contains no files." }
        for (file in files) {
            digest.update((file.relativeTo(sourceRoot).path + "\n").toByteArray(Charsets.UTF_8))
            file.inputStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun installBundledFiles(
        resource: McuResourcePackage,
        sourceRoot: File,
        destination: File,
        expectedHash: String
    ): Result {
        val staging = createStaging(destination, resource.id)
        try {
            require(sourceRoot.copyRecursively(staging, overwrite = false)) {
                "Could not copy bundled MCU resource: " + resource.id
            }
            require(staging.walkTopDown().any { it.isFile }) {
                "Bundled MCU resource is empty: " + resource.id
            }
            commitStaging(staging, destination, expectedHash)
            return Result(true, "Installed verified bundled MCU resource: " + resource.id + ".")
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun installBundledWchSdk(
        resource: McuResourcePackage,
        sourceRoot: File,
        destination: File,
        expectedHash: String
    ): Result {
        val mappings = listOf(
            "include" to "SRC/Peripheral/inc",
            "startup" to "SRC/Startup",
            "system" to "USER",
            "peripheral" to "SRC/Peripheral/src"
        )
        require(mappings.all { File(sourceRoot, it.first).isDirectory }) {
            "Bundled VM00X SDK is incomplete; refusing an incomplete offline install."
        }
        val staging = createStaging(destination, resource.id)
        try {
            for ((source, relativeDestination) in mappings) {
                val from = File(sourceRoot, source)
                val to = File(staging, relativeDestination)
                require(to.mkdirs() || to.isDirectory) { "Could not create bundled SDK directory." }
                require(from.copyRecursively(to, overwrite = false)) {
                    "Could not copy bundled SDK resource directory: $source"
                }
            }
            patchV004Header(File(staging, "SRC/Peripheral/inc/ch32v00X.h"))
            commitStaging(staging, destination, expectedHash)
            return Result(true, "Installed verified bundled offline SDK resource: ${resource.id}.")
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun installArchive(
        resource: McuResourcePackage,
        archive: File,
        destination: File,
        prefix: String,
        expectedHash: String
    ): Result {
        val staging = createStaging(destination, resource.id)
        try {
            var files = 0
            var totalBytes = 0L
            val normalizedPrefix = prefix.trim('/').trimEnd('/') + "/"
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val raw = entry.name
                    val prefixIndex = raw.indexOf(normalizedPrefix)
                    if (prefixIndex < 0) {
                        zip.closeEntry()
                        continue
                    }
                    val archiveRoot = raw.substring(0, prefixIndex).trimEnd('/')
                    require(archiveRoot.isNotBlank() && !archiveRoot.contains('/')) {
                        "Unexpected archive path before the pinned SDK prefix."
                    }
                    val relative = raw.substring(prefixIndex + normalizedPrefix.length).trimEnd('/')
                    if (relative.isEmpty()) {
                        zip.closeEntry()
                        continue
                    }
                    require(!relative.startsWith("/") && !relative.contains('\\') && !relative.contains('\u0000')) {
                        "Unsafe path in MCU SDK archive."
                    }
                    val segments = relative.split('/')
                    require(segments.none { it.isBlank() || it == "." || it == ".." }) {
                        "Path traversal in MCU SDK archive."
                    }
                    val output = File(staging, relative).canonicalFile
                    require(output.toPath().startsWith(staging.canonicalFile.toPath())) {
                        "MCU SDK archive entry escapes staging directory."
                    }
                    if (entry.isDirectory) {
                        require(output.mkdirs() || output.isDirectory) { "Could not create SDK directory." }
                    } else {
                        files++
                        require(files <= MAX_FILES) { "MCU SDK archive contains too many files." }
                        output.parentFile?.let { require(it.mkdirs() || it.isDirectory) }
                        FileOutputStream(output).use { sink ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                totalBytes += count
                                require(totalBytes <= MAX_EXTRACTED_BYTES) {
                                    "MCU SDK archive exceeds extraction size limit."
                                }
                                sink.write(buffer, 0, count)
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val header = File(staging, "SRC/Peripheral/inc/ch32v00X.h")
            val startup = File(staging, "SRC/Startup/startup_ch32v00X.S")
            require(header.isFile && startup.isFile && files >= 20) {
                "Pinned archive does not contain the expected CH32VM00X SDK layout."
            }
            patchV004Header(header)
            commitStaging(staging, destination, expectedHash)
            return Result(true, "Downloaded and verified ${resource.id}; extracted ${files} vendor files.")
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun createStaging(destination: File, resourceId: String): File {
        val parent = destination.parentFile ?: error("MCU resource destination has no parent.")
        require(parent.mkdirs() || parent.isDirectory) { "Could not create SDK parent directory." }
        val staging = File(parent, ".staging-$resourceId")
        if (staging.exists()) require(staging.deleteRecursively()) { "Could not clear SDK staging directory." }
        require(staging.mkdirs()) { "Could not create SDK staging directory." }
        return staging
    }

    private fun patchV004Header(header: File) {
        require(header.isFile) { "CH32VM00X device header is missing." }
        val text = header.readText()
        val original = "#if !defined(CH32V002) && !defined(CH32V005) && !defined(CH32V006)&& !defined(CH32V007_M007)"
        val patched = "#if !defined(CH32V002) && !defined(CH32V004) && !defined(CH32V005) && !defined(CH32V006)&& !defined(CH32V007_M007)"
        when {
            text.contains(patched) -> Unit
            text.contains(original) -> header.writeText(text.replace(original, patched))
            else -> error("CH32VM00X header changed; refusing an unreviewed V004 device-selection patch.")
        }
    }

    private fun commitStaging(staging: File, destination: File, expectedHash: String) {
        File(staging, ".ch32-resource-sha256").writeText(expectedHash + "\n")
        writeExtractedManifest(staging)
        val backup = File(destination.parentFile, ".backup-${destination.name}")
        if (backup.exists()) require(backup.deleteRecursively()) {
            "Could not clear stale MCU SDK backup."
        }
        val hadPrevious = destination.exists()
        if (hadPrevious) require(destination.renameTo(backup)) {
            "Could not preserve the previous MCU SDK resource."
        }
        if (!staging.renameTo(destination)) {
            val restored = !hadPrevious || backup.renameTo(destination)
            error(if (restored) "Could not commit MCU SDK resource; previous version restored."
                else "MCU SDK commit and rollback failed; previous version remains in backup.")
        }
        if (!verifyExtractedTree(destination)) {
            destination.deleteRecursively()
            val restored = !hadPrevious || backup.renameTo(destination)
            error(if (restored) "Installed MCU SDK failed integrity verification; previous version restored."
                else "Installed MCU SDK failed integrity verification; previous version remains in backup.")
        }
        if (backup.exists()) require(backup.deleteRecursively()) {
            "New MCU SDK installed, but old backup could not be removed."
        }
    }

    private fun writeExtractedManifest(root: File) {
        val entries = root.walkTopDown()
            .filter { it.isFile && it.name != ".ch32-resource-sha256" &&
                it.name != ".ch32-resource-files.sha256" }
            .sortedBy { it.relativeTo(root).path }
            .map { file -> "${sha256(file)}  ${file.relativeTo(root).path}" }
            .toList()
        require(entries.isNotEmpty()) { "Extracted MCU SDK contains no files." }
        File(root, ".ch32-resource-files.sha256").writeText(entries.joinToString("\n", postfix = "\n"))
    }

    private fun verifyExtractedTree(root: File): Boolean {
        return runCatching {
            val manifest = File(root, ".ch32-resource-files.sha256")
            if (!manifest.isFile) return false
            val expectedPaths = linkedSetOf<String>()
            for (line in manifest.readLines()) {
                val match = Regex("^([a-fA-F0-9]{64})  (.+)$").matchEntire(line)
                    ?: return false
                val relative = match.groupValues[2]
                if (relative.isBlank() || relative.startsWith("/") ||
                    relative.contains('\\') || relative.split('/').any { it.isBlank() || it == "." || it == ".." }
                ) return false
                val file = File(root, relative).canonicalFile
                if (!file.toPath().startsWith(root.canonicalFile.toPath()) || !file.isFile) return false
                if (sha256(file) != match.groupValues[1].lowercase()) return false
                if (!expectedPaths.add(relative)) return false
            }
            val actualPaths = root.walkTopDown()
                .filter { it.isFile && it.name != ".ch32-resource-sha256" &&
                    it.name != ".ch32-resource-files.sha256" }
                .map { it.relativeTo(root).path }
                .toSet()
            actualPaths == expectedPaths
        }.getOrDefault(false)
    }

    private fun download(url: String, destination: File) {
        var currentUrl = URL(url)
        require(currentUrl.protocol.equals("https", ignoreCase = true) && currentUrl.userInfo == null) {
            "MCU resources must be downloaded from a credential-free HTTPS URL."
        }
        var redirects = 0
        while (true) {
            val connection = currentUrl.openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            try {
                connection.setRequestProperty("User-Agent", "CH32-Studio-MCU-Resource-Manager")
                connection.connect()
                val response = connection.responseCode
                if (response in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: error("SDK server returned a redirect without a Location header.")
                    require(redirects < MAX_REDIRECTS) { "SDK download exceeded the redirect limit." }
                    currentUrl = resolveMcuResourceRedirect(currentUrl, location)
                    redirects++
                    continue
                }
                require(response in 200..299) {
                    "SDK server returned HTTP $response."
                }
                val length = connection.contentLengthLong
                validateMcuResourceContentLength(length)
                val temporary = File(destination.parentFile, destination.name + ".download")
                try {
                    connection.inputStream.use { input ->
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= MAX_ARCHIVE_BYTES) { "SDK archive exceeds download size limit." }
                                output.write(buffer, 0, count)
                            }
                            require(length < 0 || total == length) { "SDK archive download was incomplete." }
                            require(total > 0) { "SDK server returned an empty archive." }
                        }
                    }
                    if (destination.exists()) require(destination.delete()) {
                        "Could not replace the previous cached SDK archive."
                    }
                    require(temporary.renameTo(destination)) { "Could not commit downloaded SDK archive." }
                } finally {
                    if (temporary.exists()) temporary.delete()
                }
                return
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private const val MAX_REDIRECTS = 5
    private const val MAX_ARCHIVE_BYTES = 8L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 16L * 1024L * 1024L
    private const val MAX_FILES = 2_000
}
