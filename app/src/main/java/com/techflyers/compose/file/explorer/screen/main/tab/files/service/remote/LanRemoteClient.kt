package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import android.content.Context
import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb.SMB1NotSupportedException
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2Dialect
import com.hierynomus.mssmb2.SMB2ImpersonationLevel
import com.hierynomus.mssmb2.SMB2MessageCommandCode
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.transport.TransportException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.common.SMBRuntimeException
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.share.NamedPipe as SmbjNamedPipe
import com.hierynomus.smbj.share.PipeShare
import com.rapid7.client.dcerpc.Interface
import com.rapid7.client.dcerpc.RPCException
import com.rapid7.client.dcerpc.io.PacketOutput
import com.rapid7.client.dcerpc.io.ndr.Alignment
import com.rapid7.client.dcerpc.mserref.SystemErrorCode
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.mssrvs.messages.NetrShareEnumRequest
import com.rapid7.client.dcerpc.mssrvs.objects.ShareInfo0
import com.rapid7.client.dcerpc.mssrvs.objects.ShareInfo1
import com.rapid7.client.dcerpc.objects.WChar
import com.rapid7.client.dcerpc.transport.RPCTransport
import com.rapid7.client.dcerpc.transport.exceptions.RPCFaultException
import com.rapid7.helper.smbj.io.SMB2Exception
import com.rapid7.helper.smbj.share.NamedPipe as RpcNamedPipe
import java.io.Closeable
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.UnknownHostException
import java.util.Date
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class LanRemoteClient(
    private val context: Context,
    private val conn: NetworkConnectionModel
) : RemoteClient {
    private var client: SMBClient? = null
    private var session: Session? = null
    private val shares = HashMap<String, DiskShare>()
    private var forcedBlankAuthMethod: String? = null
    private var forceEncryptData: Boolean = conn.smbEncryptData == true

    private data class EndpointParts(
        val host: String,
        val port: Int,
        val configuredRoot: String
    )

    internal companion object {
        /**
         * Strips duplicate protocol schemas, UNC backslashes, leading redundant hostnames,
         * and port prefixes (e.g. ":1445/share", "1445/share", "\\host:port\share") from path inputs.
         */
        private fun sanitizePathPrefix(rawPath: String, host: String, port: Int): String {
            var s = rawPath.trim().replace('\\', '/')
            if (s.startsWith("smb://", ignoreCase = true)) {
                s = s.substring(6)
            }
            s = s.trimStart('/')

            // Strip host if present at beginning of path (e.g. "192.168.1.100/share" or "[fe80::1]/share")
            if (host.isNotBlank()) {
                val bracketHost = "[$host]"
                if (s.startsWith(bracketHost, ignoreCase = true)) {
                    s = s.substring(bracketHost.length).trimStart('/')
                } else if (s.startsWith(host, ignoreCase = true) && s.getOrNull(host.length).let { it == null || it == '/' || it == ':' }) {
                    s = s.substring(host.length).trimStart('/')
                }
            }

            // Strip port prefix if present (e.g. ":1445/share", ":1445", "1445/share", or any ":<digits>/")
            val portStr = port.toString()
            if (s.startsWith(":$portStr/", ignoreCase = true) || s.equals(":$portStr", ignoreCase = true)) {
                s = s.substring(portStr.length + 1).trimStart('/')
            } else if (s.startsWith(":") && s.contains('/')) {
                val potentialPort = s.substring(1).substringBefore('/')
                if (potentialPort.isNotEmpty() && potentialPort.all { it.isDigit() }) {
                    s = s.substringAfter('/').trimStart('/')
                }
            } else if (s.startsWith("$portStr/", ignoreCase = true) || s.equals(portStr, ignoreCase = true)) {
                s = s.substring(portStr.length).trimStart('/')
            }

            return s.trim('/')
        }

        private fun parseEndpoint(conn: NetworkConnectionModel): EndpointParts {
            var rawHost = conn.host.trim().replace('\\', '/')
            if (rawHost.startsWith("smb://", ignoreCase = true)) {
                rawHost = rawHost.substring(6)
            }
            rawHost = rawHost.trimStart('/')

            val hostPortPart = rawHost.substringBefore('/')
            val embeddedPath = rawHost.substringAfter('/', "").trim('/')

            var parsedHost = hostPortPart
            var parsedPort = conn.port

            // Handle IPv6 bracket notation [fe80::1]:port or [fe80::1]
            if (hostPortPart.startsWith("[")) {
                val endBracket = hostPortPart.indexOf(']')
                if (endBracket > 0) {
                    parsedHost = hostPortPart.substring(1, endBracket)
                    val after = hostPortPart.substring(endBracket + 1)
                    if (after.startsWith(":")) {
                        val p = after.substring(1).toIntOrNull()
                        if (p != null && p > 0 && (parsedPort <= 0 || parsedPort == 445)) {
                            parsedPort = p
                        }
                    }
                }
            } else if (hostPortPart.contains(':')) {
                val h = hostPortPart.substringBeforeLast(':')
                val p = hostPortPart.substringAfterLast(':').toIntOrNull()
                if (h.isNotBlank() && p != null && p > 0) {
                    parsedHost = h
                    if (parsedPort <= 0 || parsedPort == 445) {
                        parsedPort = p
                    }
                }
            }

            val effectivePort = if (parsedPort > 0) parsedPort else 445
            val explicitRoot = sanitizePathPrefix(conn.rootPath, parsedHost, effectivePort)
            val cleanEmbedded = sanitizePathPrefix(embeddedPath, parsedHost, effectivePort)

            val combinedRoot = when {
                cleanEmbedded.isEmpty() && explicitRoot.isEmpty() -> ""
                cleanEmbedded.isEmpty() -> explicitRoot
                explicitRoot.isEmpty() -> cleanEmbedded
                explicitRoot.equals(cleanEmbedded, ignoreCase = true) ||
                    explicitRoot.startsWith("$cleanEmbedded/", ignoreCase = true) -> explicitRoot
                cleanEmbedded.startsWith("$explicitRoot/", ignoreCase = true) -> cleanEmbedded
                else -> "$cleanEmbedded/$explicitRoot"
            }

            return EndpointParts(
                host = parsedHost,
                port = effectivePort,
                configuredRoot = combinedRoot
            )
        }

        /**
         * Resolves a caller-supplied [path] against the connection's configured root share/folder
         * without duplicating [EndpointParts.configuredRoot] when [path] already begins with it,
         * handling ancestors, UNC syntax, protocol prefixes, and relative sub-paths safely.
         */
        fun resolveCombinedPath(conn: NetworkConnectionModel, path: String): String {
            val endpoint = parseEndpoint(conn)
            val configuredRoot = endpoint.configuredRoot
            val requestPath = sanitizePathPrefix(path, endpoint.host, endpoint.port)

            return when {
                configuredRoot.isEmpty() && requestPath.isEmpty() -> ""
                configuredRoot.isEmpty() -> requestPath
                requestPath.isEmpty() -> configuredRoot
                requestPath.equals(configuredRoot, ignoreCase = true) -> configuredRoot
                requestPath.startsWith("$configuredRoot/", ignoreCase = true) -> requestPath
                configuredRoot.startsWith("$requestPath/", ignoreCase = true) -> requestPath
                else -> "$configuredRoot/$requestPath"
            }
        }

        const val FILE_ATTRIBUTE_DIRECTORY = 0x10L

        /** Parent prefix for the paths of items listed in [path]; the root listing includes the configured share/base path. */
        fun listingParent(conn: NetworkConnectionModel, path: String): String {
            val combinedResolved = resolveCombinedPath(conn, path)
            return when {
                path == "/" || path.isBlank() -> if (combinedResolved.isNotEmpty()) "/$combinedResolved" else ""
                else -> "/" + path.trim().replace('\\', '/').trim('/')
            }
        }

        private val RECONNECT_NT_STATUSES = setOf(
            NtStatus.STATUS_USER_SESSION_DELETED,
            NtStatus.STATUS_NETWORK_SESSION_EXPIRED,
            NtStatus.STATUS_NETWORK_NAME_DELETED,
            NtStatus.STATUS_CONNECTION_RESET,
            NtStatus.STATUS_CONNECTION_DISCONNECTED,
            NtStatus.STATUS_FILE_CLOSED,
            NtStatus.STATUS_PIPE_NOT_AVAILABLE,
            NtStatus.STATUS_PIPE_BUSY,
            NtStatus.STATUS_INVALID_PIPE_STATE
        )

        private val IOCTL_FALLBACK_NT_STATUSES = setOf(
            NtStatus.STATUS_ACCESS_DENIED,
            NtStatus.STATUS_NOT_SUPPORTED,
            NtStatus.STATUS_NOT_IMPLEMENTED,
            NtStatus.STATUS_INVALID_PARAMETER,
            NtStatus.STATUS_INVALID_PIPE_STATE
        )

        internal fun formatSmbStatusMessage(
            status: NtStatus?,
            statusCode: Long?,
            command: SMB2MessageCommandCode?,
            action: String,
            isShareEnumeration: Boolean = false
        ): String {
            val effectiveStatus = status ?: statusCode?.let { runCatching { NtStatus.valueOf(it) }.getOrNull() }
            val hex = statusCode?.let { "0x" + (it and 0xFFFFFFFFL).toString(16).uppercase().padStart(8, '0') }
            val label = effectiveStatus?.takeIf { it.name != "UNKNOWN" && it.name != "STATUS_UNKNOWN" }?.name ?: hex ?: "UNKNOWN"

            return when (effectiveStatus) {
                NtStatus.STATUS_ACCESS_DENIED -> if (isShareEnumeration) {
                    "Access denied while listing SMB shares ($label). Enter valid credentials or set Remote Path to '/ShareName'."
                } else {
                    "Access denied by SMB server while $action ($label)."
                }
                NtStatus.STATUS_LOGON_FAILURE,
                NtStatus.STATUS_ACCOUNT_DISABLED,
                NtStatus.STATUS_PASSWORD_EXPIRED,
                NtStatus.STATUS_LOGON_TYPE_NOT_GRANTED ->
                    "SMB authentication failed ($label). Check your username, password, or domain."
                NtStatus.STATUS_BAD_NETWORK_NAME,
                NtStatus.STATUS_BAD_NETWORK_PATH ->
                    "SMB share not found or inaccessible ($label). Check the share name in Remote Path."
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND,
                NtStatus.STATUS_OBJECT_PATH_NOT_FOUND,
                NtStatus.STATUS_NO_SUCH_FILE ->
                    "SMB file or folder not found ($label)."
                NtStatus.STATUS_OBJECT_NAME_COLLISION ->
                    "A file or folder with that name already exists on the SMB server ($label)."
                NtStatus.STATUS_SHARING_VIOLATION,
                NtStatus.STATUS_FILE_LOCK_CONFLICT ->
                    "SMB file is currently in use by another process ($label)."
                NtStatus.STATUS_DISK_FULL ->
                    "SMB server storage is full ($label)."
                NtStatus.STATUS_NOT_SUPPORTED,
                NtStatus.STATUS_NOT_IMPLEMENTED ->
                    "SMB server does not support this operation (${command?.name ?: "SMB2"}: $label)."
                else -> "SMB error while $action (${command?.name ?: "SMB2"}: $label)."
            }
        }

        internal fun translateSmbException(
            error: Throwable,
            action: String,
            isShareEnumeration: Boolean = false
        ): IOException {
            val smb2 = generateSequence(error) { it.cause }.filterIsInstance<SMB2Exception>().firstOrNull()
            if (smb2 != null) {
                val msg = formatSmbStatusMessage(smb2.status, smb2.statusCode, smb2.failedCommand, action, isShareEnumeration)
                return IOException(msg, error)
            }
            val api = generateSequence(error) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull()
            if (api != null) {
                val msg = formatSmbStatusMessage(api.status, api.statusCode, api.failedCommand, action, isShareEnumeration)
                return if (api.status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND ||
                    api.status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND ||
                    api.status == NtStatus.STATUS_NO_SUCH_FILE
                ) {
                    FileNotFoundException(msg).apply { initCause(error) }
                } else {
                    IOException(msg, error)
                }
            }
            val rpcFault = generateSequence(error) { it.cause }.filterIsInstance<RPCFaultException>().firstOrNull()
            if (rpcFault != null) {
                return IOException("SMB RPC error while $action: ${rpcFault.message ?: "fault"}", error)
            }
            val rpc = generateSequence(error) { it.cause }.filterIsInstance<RPCException>().firstOrNull()
            if (rpc != null) {
                return when (rpc.errorCode) {
                    SystemErrorCode.ERROR_ACCESS_DENIED -> IOException(
                        "Access denied while listing SMB shares (ERROR_ACCESS_DENIED). Enter valid credentials or set Remote Path to '/ShareName'.",
                        error
                    )
                    SystemErrorCode.ERROR_INVALID_PARAMETER -> IOException(
                        "SMB server rejected share enumeration (ERROR_INVALID_PARAMETER). Enter the share name directly in Remote Path (e.g. '/ShareName').",
                        error
                    )
                    else -> IOException("SMB RPC error while $action: ${rpc.message ?: "error"}", error)
                }
            }
            if (error is IOException) return error
            return IOException("SMB error while $action: ${error.message ?: error.javaClass.simpleName}", error)
        }
    }

    private fun parseEndpoint() = parseEndpoint(conn)

    private fun resolveCombinedPath(path: String) = resolveCombinedPath(conn, path)

    private fun authContext(method: String, splitAtDomain: Boolean = true): AuthenticationContext {
        return when {
            method == "ANONYMOUS" -> AuthenticationContext.anonymous()
            method == "GUEST" -> AuthenticationContext.guest()
            conn.username.isNotBlank() -> {
                val explicitDomain = conn.effectiveSmbDomain.trim()
                val rawUser = conn.username.trim()
                val domain = when {
                    explicitDomain.isNotEmpty() -> explicitDomain
                    rawUser.contains("\\") -> rawUser.substringBefore("\\")
                    splitAtDomain && rawUser.contains("@") -> rawUser.substringAfter("@")
                    else -> null
                }
                val user = when {
                    rawUser.contains("\\") -> rawUser.substringAfter("\\")
                    splitAtDomain && rawUser.contains("@") && explicitDomain.isEmpty() -> rawUser.substringBefore("@")
                    else -> rawUser
                }
                AuthenticationContext(user, conn.password.toCharArray(), domain)
            }
            else -> AuthenticationContext.guest()
        }
    }

    private fun shouldSkipShare(name: String): Boolean {
        if (name.equals("IPC$", ignoreCase = true) || name.equals("print$", ignoreCase = true)) {
            return true
        }
        return conn.effectiveSmbHideAdminShares && name.endsWith("$")
    }

    private fun createClient(multiProtocolNegotiate: Boolean = false): SMBClient {
        val connTimeoutMs = conn.effectiveConnectTimeoutSec.coerceAtLeast(3) * 1000
        val readTimeoutSec = conn.effectiveReadTimeoutSec.coerceAtLeast(5).toLong()
        val encrypt = when (conn.smbEncryptData) {
            true -> true
            false -> false
            null -> forceEncryptData
        }
        val builder = SmbConfig.builder()
            .withTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .withSoTimeout(readTimeoutSec, TimeUnit.SECONDS)
            .withDfsEnabled(false)
            .withMultiProtocolNegotiate(!encrypt && (multiProtocolNegotiate || !conn.effectiveSmbEnableSmb2))
            .withSocketFactory(ConnectTimeoutSocketFactory(connTimeoutMs))
        if (encrypt) {
            builder.withDialects(SMB2Dialect.SMB_3_1_1, SMB2Dialect.SMB_3_0_2, SMB2Dialect.SMB_3_0)
            builder.withEncryptData(true)
        }
        return SMBClient(builder.build())
    }

    private fun connectTcp(resolvedHost: String, port: Int): com.hierynomus.smbj.connection.Connection {
        return try {
            createClient(multiProtocolNegotiate = false).also { client = it }.connect(resolvedHost, port)
        } catch (first: Exception) {
            disconnect()
            if (first is SMB1NotSupportedException || first is TransportException) {
                try {
                    createClient(multiProtocolNegotiate = true).also { client = it }.connect(resolvedHost, port)
                } catch (second: Exception) {
                    disconnect()
                    throw second
                }
            } else {
                throw first
            }
        }
    }

    @Synchronized
    private fun session(): Session {
        session?.takeIf { it.connection.isConnected }?.let { return it }
        disconnect()
        val endpoint = parseEndpoint()
        val resolvedHost = resolveHost(endpoint.host)
        val connection = connectTcp(resolvedHost, endpoint.port)

        val primary = conn.effectiveAuthMethod.uppercase()
        val methods = when {
            forcedBlankAuthMethod != null -> listOf(forcedBlankAuthMethod!!)
            conn.username.isBlank() && primary == "ANONYMOUS" -> listOf("ANONYMOUS", "GUEST")
            conn.username.isBlank() -> listOf("GUEST", "ANONYMOUS")
            else -> listOf(primary)
        }

        var lastError: Exception? = null
        for (method in methods) {
            try {
                return connection.authenticate(authContext(method, splitAtDomain = true)).also { session = it }
            } catch (e: Exception) {
                if (e is SMBApiException &&
                    e.status == NtStatus.STATUS_LOGON_FAILURE &&
                    conn.username.contains("@") &&
                    conn.effectiveSmbDomain.isBlank()
                ) {
                    // Support Microsoft Accounts / full UPN logins (e.g. user@outlook.com) without domain splitting.
                    try {
                        return connection.authenticate(authContext(method, splitAtDomain = false)).also { session = it }
                    } catch (upnErr: Exception) {
                        lastError = upnErr
                        continue
                    }
                }
                if (e is SMBApiException || e is SMBRuntimeException) {
                    lastError = e
                } else {
                    disconnect()
                    throw e
                }
            }
        }
        disconnect()
        throw translateSmbException(lastError ?: IOException("SMB authentication failed"), "authenticating")
    }

    /** DNS first, then a NetBIOS broadcast for bare names like "NAS", as jcifs-ng's resolve order did. */
    private fun resolveHost(host: String): String = try {
        InetAddress.getByName(host)
        host
    } catch (e: UnknownHostException) {
        LanSmbScanner.resolveNetbiosName(host)?.hostAddress ?: throw e
    }

    private fun shouldReconnectOn(error: Throwable, s: Session): Boolean {
        if (!s.connection.isConnected) return true
        if (generateSequence(error) { it.cause }.any { it is TransportException }) return true
        val smb2Status = generateSequence(error) { it.cause }.filterIsInstance<SMB2Exception>().firstOrNull()?.status
        if (smb2Status != null && smb2Status in RECONNECT_NT_STATUSES) return true
        val apiStatus = generateSequence(error) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull()?.status
        if (apiStatus != null && apiStatus in RECONNECT_NT_STATUSES) return true
        return false
    }

    private fun <T> withSession(action: (Session) -> T): T {
        var currentSession: Session? = null
        return try {
            val s = session()
            currentSession = s
            action(s)
        } catch (e: Exception) {
            if (conn.smbEncryptData == null && !forceEncryptData && isAccessDeniedError(e)) {
                // Retry once with SMBv3 packet encryption for Windows servers enforcing EncryptData.
                forceEncryptData = true
                disconnect()
                try {
                    return action(session())
                } catch (encErr: Exception) {
                    forceEncryptData = false
                    disconnect()
                    // Preserve original Access Denied error if SMBv3-only retry failed due to dialect/transport mismatch.
                    if (!isAccessDeniedError(encErr) && generateSequence<Throwable>(encErr) { it.cause }.none { it is SMBApiException }) {
                        throw e
                    }
                    throw encErr
                }
            }
            val s = currentSession
            if (s == null || !shouldReconnectOn(e, s)) throw e
            disconnect()
            action(session())
        }
    }

    @Synchronized
    private fun diskShare(s: Session, name: String): DiskShare {
        shares[name]?.takeIf { it.isConnected }?.let { return it }
        val share = s.connectShare(name) as? DiskShare
            ?: throw IOException("'$name' is not a disk share")
        shares[name] = share
        return share
    }

    /** Runs [action] with the share and the share-relative path ("a\b"; "" is the share root). */
    private fun <T> onShare(path: String, actionName: String = "accessing share", action: (DiskShare, String) -> T): T {
        val parts = resolveCombinedPath(path).split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) throw IOException("No SMB share in path '$path'")
        return try {
            withSession { s -> action(diskShare(s, parts[0]), parts.drop(1).joinToString("\\")) }
        } catch (e: Exception) {
            throw translateSmbException(e, actionName)
        }
    }

    /**
     * Named-pipe RPC transport for srvsvc share enumeration that:
     * 1. Properly closes the pipe and IPC$ share after enumeration (preventing handle leaks).
     * 2. Falls back from SMB2_IOCTL (FSCTL_PIPE_TRANSCEIVE) to SMB2_WRITE + SMB2_READ when servers
     *    reject IOCTL on named pipes (e.g. STATUS_ACCESS_DENIED / 3221225506 or STATUS_NOT_SUPPORTED).
     */
    private class SmbPipeRpcTransport private constructor(
        private val pipeShare: PipeShare,
        private val rpcPipe: RpcNamedPipe?,
        private val smbjPipe: SmbjNamedPipe?,
        initialUseWriteRead: Boolean
    ) : RPCTransport(), Closeable {
        private var useWriteRead = initialUseWriteRead

        override fun transact(inBuf: ByteArray, outBuf: ByteArray): Int {
            if (!useWriteRead && rpcPipe != null) {
                try {
                    val res = rpcPipe.transact(inBuf)
                    val len = minOf(res.size, outBuf.size)
                    System.arraycopy(res, 0, outBuf, 0, len)
                    return len
                } catch (e: SMB2Exception) {
                    if (e.status !in IOCTL_FALLBACK_NT_STATUSES &&
                        e.failedCommand != SMB2MessageCommandCode.SMB2_IOCTL
                    ) {
                        throw e
                    }
                    useWriteRead = true
                } catch (e: SMBApiException) {
                    if (e.status !in IOCTL_FALLBACK_NT_STATUSES &&
                        e.failedCommand != SMB2MessageCommandCode.SMB2_IOCTL
                    ) {
                        throw e
                    }
                    useWriteRead = true
                }
            }
            write(inBuf)
            return read(outBuf)
        }

        override fun write(buf: ByteArray) {
            when {
                rpcPipe != null -> rpcPipe.write(buf)
                smbjPipe != null -> smbjPipe.write(buf)
                else -> throw IOException("No open SMB named pipe")
            }
        }

        override fun read(buf: ByteArray): Int {
            return when {
                rpcPipe != null -> {
                    val res = rpcPipe.read()
                    val len = minOf(res.size, buf.size)
                    System.arraycopy(res, 0, buf, 0, len)
                    len
                }
                smbjPipe != null -> smbjPipe.read(buf)
                else -> throw IOException("No open SMB named pipe")
            }
        }

        override fun close() {
            try { rpcPipe?.close() } catch (_: Throwable) {}
            try { smbjPipe?.close() } catch (_: Throwable) {}
            try { pipeShare.close() } catch (_: Throwable) {}
        }

        companion object {
            fun openAndBind(session: Session, forceWriteRead: Boolean = false): SmbPipeRpcTransport {
                val pipeShare = session.connectShare("IPC$") as? PipeShare
                    ?: throw IOException("IPC$ is not a named pipe share")
                var transport: SmbPipeRpcTransport? = null
                try {
                    transport = if (!forceWriteRead) {
                        try {
                            val rpcPipe = RpcNamedPipe(session, pipeShare, "srvsvc")
                            SmbPipeRpcTransport(pipeShare, rpcPipe, null, initialUseWriteRead = false)
                        } catch (e: SMB2Exception) {
                            // Some servers reject FILE_OPEN_IF + MAXIMUM_ALLOWED on \srvsvc; retry with explicit RW + FILE_OPEN.
                            if (e.status == NtStatus.STATUS_ACCESS_DENIED || e.status == NtStatus.STATUS_NOT_SUPPORTED) {
                                val pipe = pipeShare.open(
                                    "srvsvc",
                                    SMB2ImpersonationLevel.Impersonation,
                                    EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_WRITE_DATA, AccessMask.FILE_READ_ATTRIBUTES),
                                    null,
                                    EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                                    SMB2CreateDisposition.FILE_OPEN,
                                    null
                                )
                                SmbPipeRpcTransport(pipeShare, null, pipe, initialUseWriteRead = true)
                            } else {
                                throw e
                            }
                        }
                    } else {
                        val pipe = pipeShare.open(
                            "srvsvc",
                            SMB2ImpersonationLevel.Impersonation,
                            EnumSet.of(AccessMask.FILE_READ_DATA, AccessMask.FILE_WRITE_DATA, AccessMask.FILE_READ_ATTRIBUTES),
                            null,
                            EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                            SMB2CreateDisposition.FILE_OPEN,
                            null
                        )
                        SmbPipeRpcTransport(pipeShare, null, pipe, initialUseWriteRead = true)
                    }
                    transport.bind(Interface.SRVSVC_V3_0, Interface.NDR_32BIT_V2)
                    return transport
                } catch (e: Throwable) {
                    if (transport != null) {
                        transport.close()
                    } else {
                        try { pipeShare.close() } catch (_: Throwable) {}
                    }
                    throw e
                }
            }
        }
    }

    private class CustomShareEnumRequest1(
        private val serverName: String?,
        private val prefMaxLen: Long,
        private val resume: Long?
    ) : NetrShareEnumRequest.NetShareEnumRequest1(prefMaxLen, resume) {
        override fun marshal(out: PacketOutput) {
            if (serverName.isNullOrEmpty()) {
                out.writeNull()
            } else {
                val wServer = WChar.NullTerminated.of(serverName)
                if (out.writeReferentID(wServer)) {
                    out.writeMarshallable(wServer)
                }
                out.align(Alignment.FOUR)
            }
            val level = shareEnumLevel.infoLevel
            out.writeInt(level)
            out.writeInt(level)
            out.writeReferentID()
            out.writeInt(0)
            out.writeNull()
            out.writeInt(prefMaxLen)
            if (out.writeReferentID(resume)) {
                out.writeInt(resume!!)
            }
        }
    }

    private class CustomShareEnumRequest0(
        private val serverName: String?,
        private val prefMaxLen: Long,
        private val resume: Long?
    ) : NetrShareEnumRequest.NetShareEnumRequest0(prefMaxLen, resume) {
        override fun marshal(out: PacketOutput) {
            if (serverName.isNullOrEmpty()) {
                out.writeNull()
            } else {
                val wServer = WChar.NullTerminated.of(serverName)
                if (out.writeReferentID(wServer)) {
                    out.writeMarshallable(wServer)
                }
                out.align(Alignment.FOUR)
            }
            val level = shareEnumLevel.infoLevel
            out.writeInt(level)
            out.writeInt(level)
            out.writeReferentID()
            out.writeInt(0)
            out.writeNull()
            out.writeInt(prefMaxLen)
            if (out.writeReferentID(resume)) {
                out.writeInt(resume!!)
            }
        }
    }

    private fun callCustomShareEnum1(
        transport: RPCTransport,
        serverName: String?,
        prefMaxLen: Long,
        initialResume: Long?,
        normalizedParent: String
    ): List<RemoteFileItem> {
        val items = mutableListOf<RemoteFileItem>()
        var resume = initialResume
        while (true) {
            val resp = transport.call(CustomShareEnumRequest1(serverName, prefMaxLen, resume))
            val ret = resp.returnValue
            if (!SystemErrorCode.ERROR_SUCCESS.`is`(ret) && !SystemErrorCode.ERROR_MORE_DATA.`is`(ret)) {
                throw RPCException("NetrShareEnum[1]", ret)
            }
            val entries = resp.shareEnumStruct?.shareInfoContainer?.buffer
            if (entries != null) {
                for (info: ShareInfo1 in entries) {
                    val name = info.netName?.value ?: continue
                    if (info.type and 0xFFFF != 0 || shouldSkipShare(name)) {
                        continue
                    }
                    items.add(RemoteFileItem(name, "$normalizedParent/$name", isDirectory = true, size = 0L, modified = Date()))
                }
            }
            if (!SystemErrorCode.ERROR_MORE_DATA.`is`(ret) || resp.resumeHandle == null) break
            resume = resp.resumeHandle
        }
        return items
    }

    private fun callCustomShareEnum0(
        transport: RPCTransport,
        serverName: String?,
        prefMaxLen: Long,
        initialResume: Long?,
        normalizedParent: String
    ): List<RemoteFileItem> {
        val items = mutableListOf<RemoteFileItem>()
        var resume = initialResume
        while (true) {
            val resp = transport.call(CustomShareEnumRequest0(serverName, prefMaxLen, resume))
            val ret = resp.returnValue
            if (!SystemErrorCode.ERROR_SUCCESS.`is`(ret) && !SystemErrorCode.ERROR_MORE_DATA.`is`(ret)) {
                throw RPCException("NetrShareEnum[0]", ret)
            }
            val entries = resp.shareEnumStruct?.shareInfoContainer?.buffer
            if (entries != null) {
                for (info: ShareInfo0 in entries) {
                    val name = info.netName?.value ?: continue
                    if (shouldSkipShare(name)) {
                        continue
                    }
                    items.add(RemoteFileItem(name, "$normalizedParent/$name", isDirectory = true, size = 0L, modified = Date()))
                }
            }
            if (!SystemErrorCode.ERROR_MORE_DATA.`is`(ret) || resp.resumeHandle == null) break
            resume = resp.resumeHandle
        }
        return items
    }

    private fun enumerateSharesWithSession(s: Session, normalizedParent: String): List<RemoteFileItem> {
        val serverUnc = "\\\\${parseEndpoint().host}"
        fun isFallbackWorthy(err: Throwable): Boolean {
            return err is RPCException ||
                err is RPCFaultException ||
                err is SMB2Exception ||
                err is SMBApiException
        }

        fun tryEnum(forceWriteRead: Boolean): List<RemoteFileItem> {
            return SmbPipeRpcTransport.openAndBind(s, forceWriteRead = forceWriteRead).use { transport ->
                val svc = ServerService(transport)
                var lastError: Exception? = null
                try {
                    return@use svc.shares1.mapNotNull { info ->
                        val name = info.netName ?: return@mapNotNull null
                        // Low 16 bits are the share type: 0 = disk. Printers, pipes and IPC are skipped.
                        if (info.type and 0xFFFF != 0 || shouldSkipShare(name)) {
                            return@mapNotNull null
                        }
                        RemoteFileItem(name, "$normalizedParent/$name", isDirectory = true, size = 0L, modified = Date())
                    }
                } catch (e: Exception) {
                    if (!isFallbackWorthy(e)) throw e
                    lastError = e
                }

                // Some servers (e.g. macOS smbd, Samba, ksmbd, NAS) reject NULL ServerName or 1MB buffer
                // with ERROR_INVALID_PARAMETER (0x57) or deny level 1 while allowing level 0.
                val attempts: List<(RPCTransport) -> List<RemoteFileItem>> = listOf(
                    { t -> callCustomShareEnum1(t, serverUnc, 0xFFFFFFFFL, 0L, normalizedParent) },
                    { t -> callCustomShareEnum1(t, serverUnc, 0xFFFFFFFFL, null, normalizedParent) },
                    { t ->
                        ServerService(t).shares0.mapNotNull { info ->
                            val name = info.netName ?: return@mapNotNull null
                            if (shouldSkipShare(name)) {
                                return@mapNotNull null
                            }
                            RemoteFileItem(name, "$normalizedParent/$name", isDirectory = true, size = 0L, modified = Date())
                        }
                    },
                    { t -> callCustomShareEnum0(t, serverUnc, 0xFFFFFFFFL, 0L, normalizedParent) },
                    { t -> callCustomShareEnum0(t, serverUnc, 0xFFFFFFFFL, null, normalizedParent) }
                )

                for (attempt in attempts) {
                    try {
                        return@use SmbPipeRpcTransport.openAndBind(s, forceWriteRead = forceWriteRead).use { t ->
                            attempt(t)
                        }
                    } catch (e: Exception) {
                        if (!isFallbackWorthy(e)) throw e
                        lastError = e
                    }
                }
                throw lastError!!
            }
        }

        return try {
            tryEnum(forceWriteRead = false)
        } catch (e: Exception) {
            val smbStatus = generateSequence<Throwable>(e) { it.cause }.filterIsInstance<SMB2Exception>().firstOrNull()?.status
                ?: generateSequence<Throwable>(e) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull()?.status
            if (smbStatus in IOCTL_FALLBACK_NT_STATUSES) {
                tryEnum(forceWriteRead = true)
            } else {
                throw e
            }
        }
    }

    private fun isAccessDeniedError(error: Throwable): Boolean {
        val smb2 = generateSequence(error) { it.cause }.filterIsInstance<SMB2Exception>().firstOrNull()
        if (smb2?.status == NtStatus.STATUS_ACCESS_DENIED) return true
        val api = generateSequence(error) { it.cause }.filterIsInstance<SMBApiException>().firstOrNull()
        if (api?.status == NtStatus.STATUS_ACCESS_DENIED) return true
        val rpc = generateSequence(error) { it.cause }.filterIsInstance<RPCException>().firstOrNull()
        return rpc?.errorCode == SystemErrorCode.ERROR_ACCESS_DENIED
    }


    override fun connect() {
        withSession { }
        val combined = resolveCombinedPath("")
        if (combined.isEmpty()) return
        try {
            onShare("", "validating SMB path") { share, sub ->
                if (sub.isNotEmpty() && !share.folderExists(sub)) throw FileNotFoundException(sub)
            }
        } catch (e: Exception) {
            // The session is up, so the server is reachable: the problem is the share or path.
            throw IOException(
                "Connected to SMB server, but remote path '$combined' is invalid or not accessible: ${e.message ?: e.javaClass.simpleName}",
                e
            )
        }
    }

    @Synchronized
    override fun disconnect() {
        shares.clear()
        try {
            session?.close()
        } catch (_: Throwable) {
        }
        try {
            client?.close()
        } catch (_: Throwable) {
        }
        session = null
        client = null
    }

    override fun listDirectory(path: String): List<RemoteFileItem> {
        val normalizedParent = listingParent(conn, path)

        if (resolveCombinedPath(path).isEmpty()) {
            try {
                return withSession { s -> enumerateSharesWithSession(s, normalizedParent) }
            } catch (e: Exception) {
                // If blank-username auth picked anonymous/guest and got STATUS_ACCESS_DENIED on srvsvc, try the other mode once.
                if (conn.username.isBlank() && isAccessDeniedError(e)) {
                    val alternate = if (session?.isAnonymous == true) "GUEST" else "ANONYMOUS"
                    val previousForced = forcedBlankAuthMethod
                    try {
                        forcedBlankAuthMethod = alternate
                        disconnect()
                        return withSession { s -> enumerateSharesWithSession(s, normalizedParent) }
                    } catch (altError: Exception) {
                        forcedBlankAuthMethod = previousForced
                        disconnect()
                        throw translateSmbException(altError, "listing SMB shares", isShareEnumeration = true)
                    }
                }
                throw translateSmbException(e, "listing SMB shares", isShareEnumeration = true)
            }
        }

        return onShare(path, "listing directory '$path'") { share, sub ->
            share.list(sub).mapNotNull { entry ->
                val name = entry.fileName
                if (name.isNullOrBlank() || name == "." || name == "..") return@mapNotNull null
                val isDir = entry.fileAttributes and FILE_ATTRIBUTE_DIRECTORY != 0L
                val ts = entry.lastWriteTime?.toEpochMillis() ?: 0L
                RemoteFileItem(
                    name = name,
                    path = "$normalizedParent/$name",
                    isDirectory = isDir,
                    size = if (isDir) 0L else entry.endOfFile,
                    modified = if (ts > 0L) Date(ts) else Date()
                )
            }
        }
    }

    override fun createDirectory(path: String) {
        onShare(path, "creating directory '$path'") { share, sub ->
            var current = ""
            for (part in sub.split('\\').filter { it.isNotEmpty() }) {
                current = if (current.isEmpty()) part else "$current\\$part"
                if (!share.folderExists(current)) share.mkdir(current)
            }
        }
    }

    override fun delete(path: String, isDir: Boolean) {
        onShare(path, "deleting '$path'") { share, sub ->
            // A path that resolves to the share root must never wipe the whole share.
            if (sub.isEmpty()) throw IOException("Refusing to delete SMB share root '$path'")
            when {
                share.fileExists(sub) -> share.rm(sub)
                share.folderExists(sub) -> share.rmdir(sub, true)
            }
        }
    }

    // delete() already removes folders recursively, as jcifs-ng did.
    override fun deleteRecursive(path: String, isDir: Boolean) = delete(path, isDir)

    override fun downloadFile(remotePath: String, localPath: String, onProgress: (Double) -> Unit) {
        onShare(remotePath, "downloading '$remotePath'") { share, sub ->
            if (sub.isEmpty()) throw IOException("Cannot download SMB share root '$remotePath'")
            val localFile = File(localPath)
            localFile.parentFile?.mkdirs()
            try {
                share.openFile(
                    sub, setOf(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_OPEN, null
                ).use { smbFile ->
                    val totalSize = try { smbFile.fileInformation.standardInformation.endOfFile } catch (_: Throwable) { -1L }
                    onProgress(0.0)
                    var bytesCopied = 0L
                    smbFile.inputStream.use { input ->
                        localFile.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024)
                            var read: Int
                            while (input.read(buffer).also { read = it } != -1) {
                                output.write(buffer, 0, read)
                                bytesCopied += read
                                if (totalSize > 0) {
                                    onProgress((bytesCopied.toDouble() / totalSize).coerceIn(0.0, 1.0))
                                }
                            }
                        }
                    }
                }
                onProgress(1.0)
            } catch (e: Throwable) {
                runCatching { if (localFile.exists()) localFile.delete() }
                throw e
            }
        }
    }

    override fun uploadFile(localPath: String, remotePath: String, onProgress: (Double) -> Unit) {
        val localFile = File(localPath)
        if (!localFile.exists()) throw FileNotFoundException("Local file not found: $localPath")
        val totalSize = localFile.length()

        val parent = RemotePaths.parent(remotePath)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            try {
                createDirectory(parent)
            } catch (_: Throwable) {
            }
        }

        onShare(remotePath, "uploading '$remotePath'") { share, sub ->
            if (sub.isEmpty()) throw IOException("Cannot upload to SMB share root '$remotePath'")
            onProgress(0.0)
            var bytesCopied = 0L
            share.openFile(
                sub, setOf(AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF, null
            ).use { smbFile ->
                localFile.inputStream().use { input ->
                    smbFile.outputStream.use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            bytesCopied += read
                            if (totalSize > 0) {
                                onProgress((bytesCopied.toDouble() / totalSize).coerceIn(0.0, 1.0))
                            }
                        }
                    }
                }
            }
            onProgress(1.0)
        }
    }

    override fun createFile(path: String) {
        val parent = RemotePaths.parent(path)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            try {
                createDirectory(parent)
            } catch (_: Throwable) {
            }
        }
        onShare(path, "creating file '$path'") { share, sub ->
            if (sub.isEmpty()) throw IOException("Cannot create SMB share root '$path'")
            if (!share.fileExists(sub)) {
                share.openFile(
                    sub, setOf(AccessMask.GENERIC_WRITE), null, SMB2ShareAccess.ALL,
                    SMB2CreateDisposition.FILE_CREATE, null
                ).close()
            }
        }
    }

    override fun rename(fromPath: String, toPath: String) {
        val fromShare = resolveCombinedPath(fromPath).substringBefore('/')
        val toParts = resolveCombinedPath(toPath).split('/').filter { it.isNotEmpty() }
        if (toParts.size < 2 || !toParts[0].equals(fromShare, ignoreCase = true)) {
            throw IOException("Cannot rename '$fromPath' to '$toPath': target must be inside the same SMB share")
        }
        onShare(fromPath, "renaming '$fromPath'") { share, sub ->
            if (sub.isEmpty()) throw IOException("Cannot rename SMB share root '$fromPath'")
            share.open(
                sub, setOf(AccessMask.DELETE), null, SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN, null
            ).use { it.rename(toParts.drop(1).joinToString("\\")) }
        }
    }

    override fun exists(path: String): Boolean {
        return try {
            if (resolveCombinedPath(path).isEmpty()) {
                true
            } else {
                onShare(path, "checking existence of '$path'") { share, sub ->
                    sub.isEmpty() || share.fileExists(sub) || share.folderExists(sub)
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    override fun openRandomAccess(remotePath: String, knownSize: Long): RemoteRandomAccess {
        return onShare(remotePath, "opening '$remotePath' for random access") { share, sub ->
            if (sub.isEmpty()) throw IOException("Cannot open SMB share root '$remotePath'")
            val smbFile = share.openFile(
                sub, setOf(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OPEN, null
            )
            val fileSize = if (knownSize > 0L) knownSize else try {
                smbFile.fileInformation.standardInformation.endOfFile
            } catch (_: Throwable) {
                -1L
            }
            object : RemoteRandomAccess {
                override val size: Long = fileSize
                @Volatile private var closed = false

                override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                    if (closed) throw IOException("SMB random access closed")
                    if (length <= 0) return 0
                    if (size >= 0L && position >= size) return -1
                    synchronized(this@LanRemoteClient) {
                        if (closed) throw IOException("SMB random access closed")
                        var totalRead = 0
                        while (totalRead < length) {
                            val pos = position + totalRead
                            if (size >= 0L && pos >= size) break
                            val n = smbFile.read(buffer, pos, offset + totalRead, length - totalRead)
                            if (n <= 0) break
                            totalRead += n
                        }
                        return if (totalRead == 0) -1 else totalRead
                    }
                }

                override fun close() {
                    if (!closed) {
                        closed = true
                        synchronized(this@LanRemoteClient) {
                            try { smbFile.close() } catch (_: Throwable) {}
                        }
                    }
                }
            }
        }
    }
}

/** smbj connects its socket without a timeout, so an unreachable host would hang for minutes. */
private class ConnectTimeoutSocketFactory(private val timeoutMs: Int) : SocketFactory() {
    override fun createSocket(): Socket = Socket()

    override fun createSocket(host: String, port: Int): Socket =
        Socket().apply { connect(InetSocketAddress(host, port), timeoutMs) }

    override fun createSocket(host: String, port: Int, localHost: InetAddress?, localPort: Int): Socket =
        Socket().apply {
            bind(InetSocketAddress(localHost, localPort))
            connect(InetSocketAddress(host, port), timeoutMs)
        }

    override fun createSocket(host: InetAddress, port: Int): Socket =
        Socket().apply { connect(InetSocketAddress(host, port), timeoutMs) }

    override fun createSocket(address: InetAddress, port: Int, localAddress: InetAddress?, localPort: Int): Socket =
        Socket().apply {
            bind(InetSocketAddress(localAddress, localPort))
            connect(InetSocketAddress(address, port), timeoutMs)
        }
}
