package com.ch32studio

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * Downloads a pinned, checksum-verified SDK archive and extracts only the
 * declared vendor subtree. Archive paths are normalized and extraction is
 * bounded to prevent traversal and decompression-bomb writes.
 */
object McuResourceInstaller {
    data class Result(val success: Boolean, val message: String)

    fun install(
        resource: McuResourcePackage,
        toolchainRoot: File,
        cacheRoot: File
    ): Result {
        val url = resource.downloadUrl ?: return Result(true, "Resource is supplied by the offline toolchain.")
        val expectedHash = resource.archiveSha256?.lowercase()
            ?: return Result(false, "Remote resource ${resource.id} has no pinned SHA-256.")
        val prefix = resource.archivePrefix
            ?: return Result(false, "Remote resource ${resource.id} has no archive extraction prefix.")
        require(expectedHash.matches(Regex("[0-9a-f]{64}"))) { "Invalid pinned archive SHA-256." }
        require(url.startsWith("https://")) { "MCU resources must be downloaded over HTTPS." }

        val destination = File(toolchainRoot, resource.installPath).canonicalFile
        require(destination.toPath().startsWith(toolchainRoot.canonicalFile.toPath())) {
            "MCU resource destination escapes the toolchain directory."
        }
        val marker = File(destination, ".ch32-resource-sha256")
        if (destination.isDirectory && marker.isFile &&
            marker.readText().trim().equals(expectedHash, ignoreCase = true) &&
            verifyExtractedTree(destination)
        ) {
            return Result(true, "Pinned SDK archive already installed: ${resource.id}.")
        }

        return try {
            if (!cacheRoot.exists() && !cacheRoot.mkdirs()) error("Could not create MCU resource cache.")
            val archive = File(cacheRoot, "${resource.id}.zip")
            if (!archive.isFile || sha256(archive) != expectedHash) {
                download(url, archive)
            }
            require(sha256(archive) == expectedHash) {
                "Downloaded ${resource.id} archive failed its pinned SHA-256 check."
            }

            val parent = destination.parentFile ?: error("MCU resource destination has no parent.")
            if (!parent.exists() && !parent.mkdirs()) error("Could not create SDK parent directory.")
            val staging = File(parent, ".staging-${resource.id}")
            if (staging.exists()) staging.deleteRecursively()
            require(staging.mkdirs()) { "Could not create SDK staging directory." }

            var files = 0
            var totalBytes = 0L
            val normalizedPrefix = prefix.trim('/').trimEnd('/') + "/"
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val raw = entry.name
                    if (!raw.contains(normalizedPrefix)) {
                        zip.closeEntry()
                        continue
                    }
                    val prefixIndex = raw.indexOf(normalizedPrefix)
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
                                require(totalBytes <= MAX_EXTRACTED_BYTES) { "MCU SDK archive exceeds extraction size limit." }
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
            val headerText = header.readText()
            val originalGuard = "#if !defined(CH32V002) && !defined(CH32V005) && !defined(CH32V006)&& !defined(CH32V007_M007)"
            require(headerText.contains(originalGuard)) {
                "CH32VM00X device header changed; refusing an unreviewed V004 macro patch."
            }
            header.writeText(
                headerText.replace(
                    originalGuard,
                    "#if !defined(CH32V002) && !defined(CH32V004) && !defined(CH32V005) && !defined(CH32V006)&& !defined(CH32V007_M007)"
                )
            )
            File(staging, ".ch32-resource-sha256").writeText(expectedHash + "\n")
            writeExtractedManifest(staging)

            if (destination.exists()) require(destination.deleteRecursively()) { "Could not replace old MCU SDK resource." }
            require(staging.renameTo(destination)) { "Could not commit downloaded MCU SDK resource." }
            Result(true, "Downloaded and verified ${resource.id}; extracted ${files} vendor files.")
        } catch (error: Exception) {
            Result(false, "MCU resource ${resource.id} installation failed: ${error.message}")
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
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        try {
            connection.setRequestProperty("User-Agent", "CH32-Studio-MCU-Resource-Manager")
            connection.connect()
            require(connection.responseCode in 200..299) {
                "SDK server returned HTTP ${connection.responseCode}."
            }
            val length = connection.contentLengthLong
            require(length in 1..MAX_ARCHIVE_BYTES) { "SDK archive has an invalid or excessive size." }
            val temporary = File(destination.parentFile, destination.name + ".download")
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
                    require(total == length) { "SDK archive download was incomplete." }
                }
            }
            if (destination.exists()) destination.delete()
            require(temporary.renameTo(destination)) { "Could not commit downloaded SDK archive." }
        } finally {
            connection.disconnect()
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

    private const val MAX_ARCHIVE_BYTES = 8L * 1024L * 1024L
    private const val MAX_EXTRACTED_BYTES = 16L * 1024L * 1024L
    private const val MAX_FILES = 2_000
}
