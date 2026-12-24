package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import com.techflyers.compose.file.explorer.App.Companion.globalClass

object RemoteConnectionPool {
    private val lock = Any()
    private val sessions = mutableMapOf<String, PooledRemoteClient>()

    fun createRaw(connection: NetworkConnectionModel): RemoteClient {
        return when (connection.type.uppercase()) {
            "FTP", "FTPS" -> FtpRemoteClient(connection)
            "SFTP" -> SftpRemoteClient(connection)
            "WEBDAV" -> WebDavRemoteClient(connection)
            else -> LanRemoteClient(globalClass, connection)
        }
    }

    /**
     * Returns a pooled [RemoteClient] for [connection] without performing synchronous
     * network I/O on the calling thread (preventing NetworkOnMainThreadException when
     * called from Compose UI state initialization). The underlying socket connection is
     * established lazily on the first I/O call or explicit [RemoteClient.connect] call.
     */
    fun clientFor(connection: NetworkConnectionModel): RemoteClient {
        synchronized(lock) {
            val existing = sessions[connection.id]
            if (existing != null) {
                if (existing.matchesConfig(connection)) {
                    return existing
                }
                try {
                    existing.disconnect()
                } catch (_: Exception) {
                }
                sessions.remove(connection.id)
            }
            val pooled = PooledRemoteClient(connection, createRaw(connection))
            sessions[connection.id] = pooled
            return pooled
        }
    }

    private const val THUMBNAIL_SUFFIX = "#thumbnails"

    /** Separate session so thumbnail downloads don't block browsing on the main session's lock. */
    fun thumbnailClientFor(connection: NetworkConnectionModel): RemoteClient =
        clientFor(connection.copy(id = connection.id + THUMBNAIL_SUFFIX))

    fun isConnected(connectionId: String): Boolean {
        synchronized(lock) {
            return sessions[connectionId]?.isConnected == true
        }
    }

    fun release(connectionId: String) {
        if (!connectionId.endsWith(THUMBNAIL_SUFFIX)) release(connectionId + THUMBNAIL_SUFFIX)
        val removed = synchronized(lock) {
            sessions.remove(connectionId)
        }
        if (removed != null) {
            try {
                removed.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private class PooledRemoteClient(
        private val connection: NetworkConnectionModel,
        private var inner: RemoteClient
    ) : RemoteClient {
        @Volatile
        var connected: Boolean = false
            private set

        val isConnected: Boolean get() = connected

        fun matchesConfig(other: NetworkConnectionModel): Boolean {
            return connection.copy(id = other.id) == other
        }

        @Synchronized
        override fun connect() {
            inner.connect()
            connected = true
        }

        @Synchronized
        override fun disconnect() {
            connected = false
            try {
                inner.disconnect()
            } catch (_: Exception) {
            }
        }

        @Synchronized
        override fun listDirectory(path: String) = withReconnect { listDirectory(path) }

        @Synchronized
        override fun createDirectory(path: String) = withReconnect { createDirectory(path) }

        @Synchronized
        override fun createFile(path: String) = withReconnect { createFile(path) }

        @Synchronized
        override fun delete(path: String, isDir: Boolean) = withReconnect { delete(path, isDir) }

        @Synchronized
        override fun deleteRecursive(path: String, isDir: Boolean) =
            withReconnect { deleteRecursive(path, isDir) }

        @Synchronized
        override fun rename(fromPath: String, toPath: String) =
            withReconnect { rename(fromPath, toPath) }

        @Synchronized
        override fun exists(path: String) = withReconnect { exists(path) }

        @Synchronized
        override fun downloadFile(
            remotePath: String,
            localPath: String,
            onProgress: (Double) -> Unit
        ) = withReconnect { downloadFile(remotePath, localPath, onProgress) }

        @Synchronized
        override fun uploadFile(
            localPath: String,
            remotePath: String,
            onProgress: (Double) -> Unit
        ) = withReconnect { uploadFile(localPath, remotePath, onProgress) }

        @Synchronized
        override fun openRandomAccess(
            remotePath: String,
            knownSize: Long
        ): RemoteRandomAccess? = withReconnect { openRandomAccess(remotePath, knownSize) }

        private fun isNonRetryableError(error: Throwable): Boolean {
            if (error is java.io.FileNotFoundException || error is SecurityException) return true
            val msg = error.message?.lowercase() ?: ""
            return msg.contains("access denied") ||
                msg.contains("status_access_denied") ||
                msg.contains("permission denied") ||
                msg.contains("authentication failed") ||
                msg.contains("login failed") ||
                msg.contains("401 unauthorized") ||
                msg.contains("403 forbidden") ||
                msg.contains("404 not found") ||
                msg.contains("not found") ||
                msg.contains("already exists") ||
                msg.contains("host key")
        }

        private fun <T> withReconnect(block: RemoteClient.() -> T): T {
            if (!connected) {
                try {
                    inner.connect()
                    connected = true
                    return inner.block()
                } catch (e: Exception) {
                    connected = false
                    runCatching { inner.disconnect() }
                    throw e
                }
            }
            return try {
                inner.block()
            } catch (first: Exception) {
                if (isNonRetryableError(first)) throw first
                try {
                    reconnect()
                    inner.block()
                } catch (second: Exception) {
                    connected = false
                    throw second
                }
            }
        }

        private fun reconnect() {
            connected = false
            try {
                inner.disconnect()
            } catch (_: Exception) {
            }
            inner = createRaw(connection)
            inner.connect()
            connected = true
        }
    }
}
