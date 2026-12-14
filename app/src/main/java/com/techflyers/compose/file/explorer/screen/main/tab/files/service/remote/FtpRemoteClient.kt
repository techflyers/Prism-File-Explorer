package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import org.apache.commons.net.io.CopyStreamAdapter
import org.apache.commons.net.util.TrustManagerUtils
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.time.Duration
import java.util.Date
import javax.net.ssl.HostnameVerifier

class FtpRemoteClient(
    private val conn: NetworkConnectionModel
) : RemoteClient {
    private var ftp: FTPClient? = null
    private var lastActivityMs: Long = 0L

    private val asciiExtensions = setOf(
        "txt", "md", "csv", "json", "xml", "html", "htm", "css", "js", "ts",
        "py", "kt", "java", "c", "cpp", "h", "sh", "bat", "ini", "conf", "yaml", "yml", "log", "srt", "vtt"
    )

    private fun resolveEndpoint(): RemotePaths.ParsedEndpoint {
        val securityMode = conn.effectiveFtpSecurityMode
        val defaultPort = if (securityMode == "FTPS_IMPLICIT") 990 else 21
        return RemotePaths.parseEndpoint(
            rawHost = conn.host,
            configuredPort = conn.port,
            defaultPort = defaultPort,
            acceptedSchemes = listOf("ftps", "ftp")
        )
    }

    @Synchronized
    override fun connect() {
        disconnect()
        val securityMode = conn.effectiveFtpSecurityMode
        val endpoint = resolveEndpoint()
        val client: FTPClient = when (securityMode) {
            "FTPS_IMPLICIT" -> FTPSClient(true).apply {
                isEndpointCheckingEnabled = conn.effectiveVerifySslCert
                if (!conn.effectiveVerifySslCert) {
                    trustManager = TrustManagerUtils.getAcceptAllTrustManager()
                    hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
            }
            "FTPS_EXPLICIT" -> FTPSClient(false).apply {
                isEndpointCheckingEnabled = conn.effectiveVerifySslCert
                if (!conn.effectiveVerifySslCert) {
                    trustManager = TrustManagerUtils.getAcceptAllTrustManager()
                    hostnameVerifier = HostnameVerifier { _, _ -> true }
                }
            }
            else -> FTPClient()
        }

        val connectTimeoutMs = conn.effectiveConnectTimeoutSec * 1000
        val readTimeoutMs = conn.effectiveReadTimeoutSec * 1000
        client.connectTimeout = connectTimeoutMs
        client.defaultTimeout = readTimeoutMs
        client.setDataTimeout(Duration.ofMillis(readTimeoutMs.toLong()))
        client.controlEncoding = conn.effectiveEncoding
        client.autodetectUTF8 = conn.effectiveEncoding.equals("UTF-8", ignoreCase = true)
        client.bufferSize = 64 * 1024
        // Many FTP servers sit behind NAT/Docker/port-forwarding and advertise a different PASV IP.
        client.isRemoteVerificationEnabled = false

        try {
            try {
                client.connect(endpoint.host, endpoint.port)
            } catch (e: org.apache.commons.net.MalformedServerReplyException) {
                if (e.message?.contains("SSH-") == true) {
                    throw IOException("This is an SSH server. Edit the connection and choose SFTP instead of FTP.", e)
                }
                throw e
            }
            val reply = client.replyCode
            if (!FTPReply.isPositiveCompletion(reply)) {
                throw IOException("FTP server refused connection. Reply code: $reply (${client.replyString.trim()})")
            }

            val isAnonymous = conn.effectiveAuthMethod == "ANONYMOUS"
            val user = if (isAnonymous || conn.username.isEmpty()) "anonymous" else conn.username
            val pass = if (isAnonymous || conn.password.isEmpty()) "anonymous@" else conn.password
            if (!client.login(user, pass)) {
                throw IOException("FTP login failed for user '$user'. Reply: ${client.replyString.trim()}")
            }

            if (client is FTPSClient) {
                try {
                    client.execPBSZ(0)
                    client.execPROT("P")
                } catch (_: Exception) {}
            }

            if (conn.effectiveFtpConnectionMode == "ACTIVE") {
                client.enterLocalActiveMode()
            } else {
                client.enterLocalPassiveMode()
            }

            applyTransferModeForPath(client, null)

            val keepAliveSec = conn.effectiveKeepAliveSec
            if (keepAliveSec > 0) {
                try {
                    client.setControlKeepAliveTimeout(Duration.ofSeconds(keepAliveSec.toLong()))
                    client.setControlKeepAliveReplyTimeout(Duration.ofSeconds(5))
                } catch (_: Throwable) {}
            }

            if (conn.effectiveEncoding.equals("UTF-8", ignoreCase = true)) {
                try {
                    client.sendCommand("OPTS UTF8", "ON")
                } catch (_: Exception) {}
            }

            ftp = client
            lastActivityMs = System.currentTimeMillis()
        } catch (e: Throwable) {
            try { if (client.isConnected) client.disconnect() } catch (_: Exception) {}
            throw e
        }
    }

    private fun applyTransferModeForPath(client: FTPClient, filePath: String?) {
        val mode = conn.effectiveTransferMode
        val fileType = when (mode) {
            "ASCII" -> FTP.ASCII_FILE_TYPE
            "AUTO" -> {
                val ext = filePath?.substringAfterLast('.', "")?.lowercase() ?: ""
                if (ext in asciiExtensions) FTP.ASCII_FILE_TYPE else FTP.BINARY_FILE_TYPE
            }
            else -> FTP.BINARY_FILE_TYPE
        }
        try {
            client.setFileType(fileType)
        } catch (_: Exception) {}
    }

    @Synchronized
    override fun disconnect() {
        val client = ftp ?: return
        try {
            if (client.isConnected) {
                try { client.logout() } catch (_: Exception) {}
                try { client.disconnect() } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
        ftp = null
        lastActivityMs = 0L
    }

    @Synchronized
    private fun getClient(): FTPClient {
        val client = ftp
        if (client == null || !client.isConnected) {
            connect()
        } else {
            val keepAliveMs = conn.effectiveKeepAliveSec * 1000L
            val idleMs = System.currentTimeMillis() - lastActivityMs
            if (keepAliveMs > 0 && idleMs >= minOf(keepAliveMs, 10_000L)) {
                try {
                    val ok = client.sendNoOp()
                    // 500/502 means server simply doesn't implement NOOP, not that the socket dropped.
                    if (!ok && client.replyCode !in 500..502) {
                        connect()
                    }
                } catch (_: Exception) {
                    connect()
                }
            }
        }
        lastActivityMs = System.currentTimeMillis()
        return ftp ?: throw IOException("FTP client not connected")
    }

    @Synchronized
    override fun listDirectory(path: String): List<RemoteFileItem> {
        val client = getClient()
        val targetPath = if (path.isEmpty()) (conn.rootPath.ifEmpty { "/" }) else path

        val changed = try {
            if (targetPath == "/") client.changeWorkingDirectory("/")
            else client.changeWorkingDirectory(targetPath)
        } catch (_: Exception) {
            false
        }

        val files: Array<FTPFile> = if (changed) {
            client.listFiles() ?: emptyArray()
        } else {
            val listed = client.listFiles(targetPath) ?: emptyArray()
            if (listed.isEmpty() && (FTPReply.isNegativePermanent(client.replyCode) || FTPReply.isNegativeTransient(client.replyCode))) {
                throw IOException("Failed to list FTP directory '$targetPath': ${client.replyString.trim()}")
            }
            listed
        }
        lastActivityMs = System.currentTimeMillis()

        return files.mapNotNull { file ->
            if (file == null) return@mapNotNull null
            val cleanName = file.name ?: return@mapNotNull null
            if (cleanName == "." || cleanName == "..") return@mapNotNull null
            val isDir = file.isDirectory || file.type == FTPFile.DIRECTORY_TYPE || file.isSymbolicLink
            val fullPath = RemotePaths.join(targetPath, cleanName)
            RemoteFileItem(
                name = cleanName,
                path = fullPath,
                isDirectory = isDir,
                size = if (isDir) 0L else file.size,
                modified = file.timestamp?.time ?: Date()
            )
        }
    }

    @Synchronized
    override fun createDirectory(path: String) {
        val client = getClient()
        var ok = client.makeDirectory(path)
        if (!ok) {
            val parent = RemotePaths.parent(path)
            val name = RemotePaths.name(path)
            if (parent != null && parent.isNotEmpty()) {
                client.changeWorkingDirectory(parent)
                ok = client.makeDirectory(name)
            }
        }
        lastActivityMs = System.currentTimeMillis()
        if (!ok) {
            throw IOException("Failed to create FTP directory: $path (${client.replyString.trim()})")
        }
    }

    @Synchronized
    override fun delete(path: String, isDir: Boolean) {
        val client = getClient()
        var ok = if (isDir) {
            client.removeDirectory(path)
        } else {
            client.deleteFile(path)
        }
        if (!ok) {
            val parent = RemotePaths.parent(path)
            val name = RemotePaths.name(path)
            if (parent != null && parent.isNotEmpty()) {
                client.changeWorkingDirectory(parent)
                ok = if (isDir) client.removeDirectory(name) else client.deleteFile(name)
            }
        }
        // Symlinks are listed with isDir = true; if it pointed to a file, try deleteFile as fallback.
        if (!ok && isDir) {
            ok = client.deleteFile(path)
        }
        lastActivityMs = System.currentTimeMillis()
        if (!ok) {
            throw IOException("Failed to delete remote item: $path (${client.replyString.trim()})")
        }
    }

    @Synchronized
    override fun downloadFile(remotePath: String, localPath: String, onProgress: (Double) -> Unit) {
        val client = getClient()
        applyTransferModeForPath(client, remotePath)
        val localFile = File(localPath)
        localFile.parentFile?.mkdirs()
        if (localFile.exists()) {
            localFile.delete()
        }

        val parent = RemotePaths.parent(remotePath) ?: "/"
        val name = RemotePaths.name(remotePath)
        // One SIZE command instead of listing the whole parent folder for every download.
        val totalSize = try { client.getSize(remotePath)?.trim()?.toLongOrNull() ?: 0L } catch (_: Exception) { 0L }

        onProgress(0.0)

        val listener = object : CopyStreamAdapter() {
            override fun bytesTransferred(totalBytesTransferred: Long, bytesTransferred: Int, streamSize: Long) {
                if (totalSize > 0) {
                    onProgress((totalBytesTransferred.toDouble() / totalSize).coerceIn(0.0, 1.0))
                }
            }
        }
        client.copyStreamListener = listener

        try {
            var ok = FileOutputStream(localFile).use { fos ->
                client.retrieveFile(remotePath, fos)
            }
            if (!ok && parent.isNotEmpty()) {
                if (localFile.exists()) localFile.delete()
                if (client.changeWorkingDirectory(parent)) {
                    ok = FileOutputStream(localFile).use { fos ->
                        client.retrieveFile(name, fos)
                    }
                }
            }
            lastActivityMs = System.currentTimeMillis()
            if (!ok) {
                throw IOException("Failed to download FTP file: $remotePath (${client.replyString.trim()})")
            }
            onProgress(1.0)
        } catch (e: Throwable) {
            runCatching { if (localFile.exists()) localFile.delete() }
            throw e
        } finally {
            client.copyStreamListener = null
        }
    }

    @Synchronized
    override fun uploadFile(localPath: String, remotePath: String, onProgress: (Double) -> Unit) {
        val client = getClient()
        applyTransferModeForPath(client, remotePath)
        val localFile = File(localPath)
        if (!localFile.exists()) throw FileNotFoundException("Local file not found: $localPath")
        val totalSize = localFile.length()

        val parent = RemotePaths.parent(remotePath)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            ensureDirectory(parent)
        }

        onProgress(0.0)

        val listener = object : CopyStreamAdapter() {
            override fun bytesTransferred(totalBytesTransferred: Long, bytesTransferred: Int, streamSize: Long) {
                if (totalSize > 0) {
                    onProgress((totalBytesTransferred.toDouble() / totalSize).coerceIn(0.0, 1.0))
                }
            }
        }
        client.copyStreamListener = listener

        try {
            var ok = FileInputStream(localFile).use { fis ->
                client.storeFile(remotePath, fis)
            }
            if (!ok) {
                val name = RemotePaths.name(remotePath)
                if (parent != null && parent.isNotEmpty() && client.changeWorkingDirectory(parent)) {
                    ok = FileInputStream(localFile).use { fis ->
                        client.storeFile(name, fis)
                    }
                }
            }
            lastActivityMs = System.currentTimeMillis()
            if (!ok) {
                throw IOException("Failed to upload FTP file to: $remotePath (${client.replyString.trim()})")
            }
            onProgress(1.0)
        } finally {
            client.copyStreamListener = null
        }
    }

    @Synchronized
    override fun createFile(path: String) {
        val client = getClient()
        applyTransferModeForPath(client, path)
        val parent = RemotePaths.parent(path)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            ensureDirectory(parent)
        }
        var ok = client.storeFile(path, ByteArrayInputStream(ByteArray(0)))
        if (!ok) {
            val name = RemotePaths.name(path)
            if (parent != null && parent.isNotEmpty() && client.changeWorkingDirectory(parent)) {
                ok = client.storeFile(name, ByteArrayInputStream(ByteArray(0)))
            }
        }
        lastActivityMs = System.currentTimeMillis()
        if (!ok) {
            throw IOException("Failed to create FTP file: $path (${client.replyString.trim()})")
        }
    }

    @Synchronized
    override fun rename(fromPath: String, toPath: String) {
        val client = getClient()
        var ok = client.rename(fromPath, toPath)
        if (!ok) {
            val parent = RemotePaths.parent(fromPath)
            if (parent != null && parent.isNotEmpty() && client.changeWorkingDirectory(parent)) {
                ok = client.rename(RemotePaths.name(fromPath), RemotePaths.name(toPath))
            }
        }
        lastActivityMs = System.currentTimeMillis()
        if (!ok) {
            throw IOException("Failed to rename FTP item: $fromPath to $toPath (${client.replyString.trim()})")
        }
    }

    @Synchronized
    override fun exists(path: String): Boolean {
        return try {
            val parent = RemotePaths.parent(path) ?: return true
            val name = RemotePaths.name(path)
            listDirectory(parent).any { it.name == name }
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    override fun openRandomAccess(remotePath: String, knownSize: Long): RemoteRandomAccess {
        val client = getClient()
        val fileSize = if (knownSize > 0L) knownSize else {
            try { client.getSize(remotePath)?.trim()?.toLongOrNull() ?: -1L } catch (_: Exception) { -1L }
        }
        val parent = RemotePaths.parent(remotePath) ?: "/"
        val name = RemotePaths.name(remotePath)

        return object : RemoteRandomAccess {
            override val size: Long = fileSize
            @Volatile private var closed = false

            override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (closed) throw IOException("FTP random access closed")
                if (length <= 0) return 0
                if (size >= 0L && position >= size) return -1
                val toRead = if (size >= 0L) minOf(length.toLong(), size - position).toInt() else length
                if (toRead <= 0) return -1

                synchronized(this@FtpRemoteClient) {
                    if (closed) throw IOException("FTP random access closed")
                    val ftpClient = getClient()
                    try { ftpClient.setFileType(FTP.BINARY_FILE_TYPE) } catch (_: Exception) {}
                    ftpClient.restartOffset = position
                    var stream = ftpClient.retrieveFileStream(remotePath)
                    if (stream == null && parent.isNotEmpty()) {
                        if (ftpClient.changeWorkingDirectory(parent)) {
                            ftpClient.restartOffset = position
                            stream = ftpClient.retrieveFileStream(name)
                        }
                    }
                    if (stream == null) {
                        ftpClient.restartOffset = 0L
                        throw IOException("FTP range read failed for '$remotePath': ${ftpClient.replyString.trim()}")
                    }

                    var totalRead = 0
                    var reachedEof = false
                    try {
                        while (totalRead < toRead) {
                            val n = stream.read(buffer, offset + totalRead, toRead - totalRead)
                            if (n < 0) {
                                reachedEof = true
                                break
                            }
                            if (n == 0) break
                            totalRead += n
                        }
                    } finally {
                        try { stream.close() } catch (_: Exception) {}
                        ftpClient.restartOffset = 0L
                        val clean = try {
                            if (reachedEof || (size >= 0L && position + totalRead >= size)) {
                                ftpClient.completePendingCommand()
                            } else {
                                // Stopped mid-stream: abort transfer; if server doesn't recover cleanly, drop socket so next call reconnects.
                                ftpClient.abort()
                            }
                        } catch (_: Exception) {
                            false
                        }
                        if (!clean) {
                            disconnect()
                        } else {
                            lastActivityMs = System.currentTimeMillis()
                        }
                    }
                    return if (totalRead == 0) -1 else totalRead
                }
            }

            override fun close() {
                closed = true
            }
        }
    }
}
