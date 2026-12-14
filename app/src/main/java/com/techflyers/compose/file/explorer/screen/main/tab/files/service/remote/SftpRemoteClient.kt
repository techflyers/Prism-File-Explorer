package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import com.techflyers.compose.file.explorer.App.Companion.globalClass
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.KeyType
import net.schmizz.sshj.common.SecurityUtils
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.transport.verification.OpenSSHKnownHosts
import net.schmizz.sshj.userauth.UserAuthException
import net.schmizz.sshj.userauth.method.AuthKeyboardInteractive
import net.schmizz.sshj.userauth.method.PasswordResponseProvider
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.security.PublicKey
import java.security.Security
import java.util.Date
import java.util.EnumSet

class SftpRemoteClient(
    private val conn: NetworkConnectionModel
) : RemoteClient {
    private var ssh: SSHClient? = null
    private var sftp: SFTPClient? = null

    init {
        ensureBouncyCastle()
    }

    companion object {
        // Trust on first use: remember each server's key and refuse the connection if it later changes (MITM).
        // no UI to accept a legitimately changed key (user must clear app data), add a confirm dialog if users hit it.
        internal fun tofuHostKeyVerifier(knownHosts: File) = object : OpenSSHKnownHosts(knownHosts) {
            override fun hostKeyUnverifiableAction(hostname: String, key: PublicKey): Boolean {
                write(HostEntry(null, hostname, KeyType.fromKey(key), key))
                return true
            }
        }

        @Volatile
        private var bcInitialized = false

        fun ensureBouncyCastle() {
            if (!bcInitialized) {
                synchronized(this) {
                    if (!bcInitialized) {
                        try {
                            Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
                            Security.insertProviderAt(BouncyCastleProvider(), 1)
                            SecurityUtils.setRegisterBouncyCastle(false)
                            SecurityUtils.setSecurityProvider(BouncyCastleProvider.PROVIDER_NAME)
                            bcInitialized = true
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }
    }

    private fun resolveEndpoint(): RemotePaths.ParsedEndpoint {
        return RemotePaths.parseEndpoint(
            rawHost = conn.host,
            configuredPort = conn.port,
            defaultPort = 22,
            acceptedSchemes = listOf("sftp", "ssh")
        )
    }

    private fun authenticateWithPassword(client: SSHClient, user: String, password: String) {
        try {
            client.authPassword(user, password)
        } catch (e: UserAuthException) {
            // Many macOS / PAM / Synology SSH servers require keyboard-interactive instead of raw password auth.
            try {
                client.auth(
                    user,
                    AuthKeyboardInteractive(PasswordResponseProvider(PasswordUtils.createOneOff(password.toCharArray())))
                )
            } catch (_: Exception) {
                throw e
            }
        }
    }

    @Synchronized
    override fun connect() {
        disconnect()
        ensureBouncyCastle()
        val endpoint = resolveEndpoint()
        val client = SSHClient()
        try {
            client.addHostKeyVerifier(tofuHostKeyVerifier(File(globalClass.filesDir, "sftp_known_hosts")))
            client.connectTimeout = conn.effectiveConnectTimeoutSec * 1000
            client.timeout = conn.effectiveReadTimeoutSec * 1000

            if (conn.effectiveSftpCompression) {
                try {
                    client.useCompression()
                } catch (_: Exception) {}
            }

            client.connect(endpoint.host, endpoint.port)

            if (conn.effectiveKeepAliveSec > 0) {
                try {
                    client.connection.keepAlive.keepAliveInterval = conn.effectiveKeepAliveSec
                } catch (_: Exception) {}
            }

            val user = if (conn.username.isEmpty()) "root" else conn.username
            val authMethod = conn.effectiveAuthMethod
            val keyPath = conn.effectivePrivateKeyPath.trim()
            val passphrase = conn.effectivePrivateKeyPassphrase

            when (authMethod) {
                "PRIVATE_KEY" -> {
                    if (keyPath.isEmpty() || !File(keyPath).exists()) {
                        throw FileNotFoundException("Private key file not found at: $keyPath")
                    }
                    val keyProvider = if (passphrase.isNotEmpty()) {
                        client.loadKeys(keyPath, passphrase)
                    } else {
                        client.loadKeys(keyPath)
                    }
                    client.authPublickey(user, keyProvider)
                }
                "PASSWORD_AND_KEY" -> {
                    var authed = false
                    if (keyPath.isNotEmpty() && File(keyPath).exists()) {
                        try {
                            val keyProvider = if (passphrase.isNotEmpty()) {
                                client.loadKeys(keyPath, passphrase)
                            } else {
                                client.loadKeys(keyPath)
                            }
                            client.authPublickey(user, keyProvider)
                            authed = client.isAuthenticated
                        } catch (_: Exception) {}
                    }
                    if (!authed) {
                        authenticateWithPassword(client, user, conn.password)
                    }
                }
                else -> {
                    authenticateWithPassword(client, user, conn.password)
                }
            }

            if (!client.isAuthenticated) {
                throw IOException("SFTP authentication failed for user '$user' ($authMethod)")
            }

            val sftpClient = client.newSFTPClient()
            ssh = client
            sftp = sftpClient
        } catch (e: Throwable) {
            try { client.disconnect() } catch (_: Exception) {}
            try { client.close() } catch (_: Exception) {}
            throw e
        }
    }

    @Synchronized
    override fun disconnect() {
        try { sftp?.close() } catch (_: Exception) {}
        try { ssh?.disconnect() } catch (_: Exception) {}
        try { ssh?.close() } catch (_: Exception) {}
        sftp = null
        ssh = null
    }

    @Synchronized
    private fun getSftp(): SFTPClient {
        val currentSsh = ssh
        val currentSftp = sftp
        if (currentSftp == null || currentSsh == null || !currentSsh.isConnected || !currentSsh.isAuthenticated) {
            connect()
        }
        return sftp ?: throw IOException("SFTP client not connected")
    }

    @Synchronized
    override fun listDirectory(path: String): List<RemoteFileItem> {
        val client = getSftp()
        val targetPath = if (path.isEmpty()) (conn.rootPath.ifEmpty { "/" }) else path
        val list = client.ls(targetPath) ?: emptyList()
        return list.mapNotNull { entry ->
            val cleanName = entry.name ?: return@mapNotNull null
            if (cleanName == "." || cleanName == "..") return@mapNotNull null
            val fullPath = RemotePaths.join(targetPath, cleanName)
            val attributes = entry.attributes
            val isDir = attributes.type == FileMode.Type.DIRECTORY ||
                    (attributes.type == FileMode.Type.SYMLINK && isSymlinkToDirectory(client, fullPath))
            val size = if (isDir) 0L else (attributes.size ?: 0L)
            val mtime = attributes.mtime
            val modifiedDate = if (mtime != null && mtime > 0) Date(mtime * 1000L) else Date()
            RemoteFileItem(
                name = cleanName,
                path = fullPath,
                isDirectory = isDir,
                size = size,
                modified = modifiedDate
            )
        }
    }

    private fun isSymlinkToDirectory(client: SFTPClient, path: String): Boolean {
        return try {
            client.stat(path).type == FileMode.Type.DIRECTORY
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    override fun createDirectory(path: String) {
        val client = getSftp()
        client.mkdirs(path)
    }

    @Synchronized
    override fun delete(path: String, isDir: Boolean) {
        val client = getSftp()
        if (isDir) {
            client.rmdir(path)
        } else {
            client.rm(path)
        }
    }

    @Synchronized
    override fun downloadFile(remotePath: String, localPath: String, onProgress: (Double) -> Unit) {
        val client = getSftp()
        val localFile = File(localPath)
        localFile.parentFile?.mkdirs()
        if (localFile.exists()) {
            localFile.delete()
        }

        val stat = try { client.stat(remotePath) } catch (_: Exception) { null }
        val totalSize = stat?.size ?: 0L

        onProgress(0.0)

        val remoteFile = client.open(remotePath, EnumSet.of(OpenMode.READ))
        try {
            // Read-ahead keeps up to 16 read requests in flight, so speed isn't one round trip per 32 KB chunk.
            FileOutputStream(localFile).use { fos -> remoteFile.ReadAheadRemoteFileInputStream(16).use { input ->
                val buffer = ByteArray(64 * 1024)
                var offset = 0L
                var bytesRead: Int
                while (true) {
                    bytesRead = input.read(buffer, 0, buffer.size)
                    if (bytesRead <= 0) break
                    fos.write(buffer, 0, bytesRead)
                    offset += bytesRead
                    if (totalSize > 0) {
                        onProgress((offset.toDouble() / totalSize).coerceIn(0.0, 1.0))
                    }
                }
            } }
            onProgress(1.0)
        } catch (e: Throwable) {
            runCatching { if (localFile.exists()) localFile.delete() }
            throw e
        } finally {
            try { remoteFile.close() } catch (_: Exception) {}
        }
    }

    @Synchronized
    override fun uploadFile(localPath: String, remotePath: String, onProgress: (Double) -> Unit) {
        val client = getSftp()
        val localFile = File(localPath)
        if (!localFile.exists()) throw FileNotFoundException("Local file not found: $localPath")
        val totalSize = localFile.length()

        val parent = RemotePaths.parent(remotePath)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            ensureDirectory(parent)
        }

        onProgress(0.0)

        val remoteFile = client.open(remotePath, EnumSet.of(OpenMode.CREAT, OpenMode.WRITE, OpenMode.TRUNC))
        try {
            FileInputStream(localFile).use { fis ->
                val buffer = ByteArray(64 * 1024)
                var offset = 0L
                var bytesRead: Int
                while (fis.read(buffer).also { bytesRead = it } != -1) {
                    remoteFile.write(offset, buffer, 0, bytesRead)
                    offset += bytesRead
                    if (totalSize > 0) {
                        onProgress((offset.toDouble() / totalSize).coerceIn(0.0, 1.0))
                    }
                }
            }
            onProgress(1.0)
        } finally {
            try { remoteFile.close() } catch (_: Exception) {}
        }
    }

    @Synchronized
    override fun createFile(path: String) {
        val client = getSftp()
        val parent = RemotePaths.parent(path)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            ensureDirectory(parent)
        }
        client.open(path, EnumSet.of(OpenMode.CREAT, OpenMode.WRITE, OpenMode.TRUNC)).close()
    }

    @Synchronized
    override fun rename(fromPath: String, toPath: String) {
        val client = getSftp()
        client.rename(fromPath, toPath)
    }

    @Synchronized
    override fun exists(path: String): Boolean {
        val client = getSftp()
        return try {
            client.statExistence(path) != null
        } catch (_: Exception) {
            false
        }
    }

    @Synchronized
    override fun openRandomAccess(remotePath: String, knownSize: Long): RemoteRandomAccess {
        val client = getSftp()
        val fileSize = if (knownSize > 0L) knownSize else (runCatching { client.stat(remotePath).size }.getOrNull() ?: -1L)
        val remoteFile = client.open(remotePath, EnumSet.of(OpenMode.READ))
        return object : RemoteRandomAccess {
            override val size: Long = fileSize
            @Volatile private var closed = false

            override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (closed) throw IOException("SFTP random access closed")
                if (length <= 0) return 0
                if (size >= 0L && position >= size) return -1
                synchronized(this@SftpRemoteClient) {
                    if (closed) throw IOException("SFTP random access closed")
                    var totalRead = 0
                    while (totalRead < length) {
                        val pos = position + totalRead
                        if (size >= 0L && pos >= size) break
                        val n = remoteFile.read(pos, buffer, offset + totalRead, length - totalRead)
                        if (n <= 0) break
                        totalRead += n
                    }
                    return if (totalRead == 0) -1 else totalRead
                }
            }

            override fun close() {
                if (!closed) {
                    closed = true
                    synchronized(this@SftpRemoteClient) {
                        try { remoteFile.close() } catch (_: Exception) {}
                    }
                }
            }
        }
    }
}
