package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.w3c.dom.Element
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class WebDavRemoteClient(
    private val conn: NetworkConnectionModel
) : RemoteClient {
    internal companion object {
        private const val PROPFIND_ALLPROP_BODY =
            """<?xml version="1.0" encoding="utf-8"?><D:propfind xmlns:D="DAV:"><D:allprop/></D:propfind>"""

        internal data class WebDavEndpoint(
            val baseUrl: String,
            val rootPath: String
        )

        internal fun parseEndpoint(conn: NetworkConnectionModel): WebDavEndpoint {
            val defaultScheme = if (conn.protocol.equals("https", ignoreCase = true)) "https" else "http"
            val preliminary = RemotePaths.parseEndpoint(
                rawHost = conn.host,
                configuredPort = conn.port,
                defaultPort = if (defaultScheme == "https") 443 else 80,
                acceptedSchemes = listOf("https", "http")
            )
            val scheme = preliminary.scheme ?: defaultScheme
            val effectivePort = if (preliminary.scheme != null && conn.port <= 0) {
                if (scheme == "https") 443 else 80
            } else if (preliminary.scheme != null &&
                ((scheme == "https" && conn.port == 80) || (scheme == "http" && conn.port == 443)) &&
                preliminary.port == (if (defaultScheme == "https") 443 else 80)
            ) {
                if (scheme == "https") 443 else 80
            } else {
                preliminary.port
            }

            val hostPart = if (preliminary.host.contains(':') && !preliminary.host.startsWith("[")) {
                "[${preliminary.host}]"
            } else {
                preliminary.host
            }
            val embedded = preliminary.embeddedPath.trim('/')
            val configured = conn.rootPath.trim().replace('\\', '/').trim('/')
            val combinedRoot = when {
                embedded.isEmpty() && configured.isEmpty() -> "/"
                embedded.isEmpty() -> "/$configured"
                configured.isEmpty() -> "/$embedded"
                configured.equals(embedded, ignoreCase = true) ||
                    configured.startsWith("$embedded/", ignoreCase = true) -> "/$configured"
                else -> "/$embedded/$configured"
            }
            val isDefaultPort = (scheme == "https" && effectivePort == 443) || (scheme == "http" && effectivePort == 80)
            val portSuffix = if (isDefaultPort) "" else ":$effectivePort"
            return WebDavEndpoint(
                baseUrl = "$scheme://$hostPart$portSuffix",
                rootPath = combinedRoot
            )
        }

        private fun getElementsByLocalName(element: Element, localName: String): List<Element> {
            val list = mutableListOf<Element>()
            val nodes = element.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node is Element) {
                    val tagName = node.tagName ?: ""
                    if (tagName.equals(localName, ignoreCase = true) || tagName.endsWith(":$localName", ignoreCase = true)) {
                        list.add(node)
                    }
                }
            }
            return list
        }

        private fun getElementsByLocalName(doc: org.w3c.dom.Document, localName: String): List<Element> {
            val list = mutableListOf<Element>()
            val nodes = doc.getElementsByTagName("*")
            for (i in 0 until nodes.length) {
                val node = nodes.item(i)
                if (node is Element) {
                    val tagName = node.tagName ?: ""
                    if (tagName.equals(localName, ignoreCase = true) || tagName.endsWith(":$localName", ignoreCase = true)) {
                        list.add(node)
                    }
                }
            }
            return list
        }

        private fun decodeUrlPath(rawHref: String, encoding: String): String {
            val pathOnly = try {
                if (rawHref.startsWith("http://", ignoreCase = true) || rawHref.startsWith("https://", ignoreCase = true)) {
                    URI(rawHref).rawPath ?: rawHref
                } else {
                    rawHref
                }
            } catch (_: Exception) {
                rawHref
            }
            return try {
                // Preserve '+' characters when URL-decoding WebDAV href paths
                URLDecoder.decode(pathOnly.replace("+", "%2B"), encoding)
            } catch (_: Exception) {
                pathOnly
            }
        }

        private fun parseWebDavDate(raw: String): Date? {
            val text = raw.trim()
            if (text.isEmpty()) return null
            val patterns = listOf(
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEE, dd MMM yyyy HH:mm:ss Z",
                "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
                "yyyy-MM-dd'T'HH:mm:ssXXX",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ss"
            )
            for (pattern in patterns) {
                try {
                    val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                        if (pattern.endsWith("'Z'")) timeZone = TimeZone.getTimeZone("UTC")
                    }
                    return sdf.parse(text)
                } catch (_: Exception) {
                }
            }
            return null
        }

        internal fun parsePropfindXml(
            xmlString: String,
            currentDir: String,
            encoding: String = "UTF-8"
        ): List<RemoteFileItem> {
            val list = mutableListOf<RemoteFileItem>()
            val factory = DocumentBuilderFactory.newInstance().apply {
                try { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) } catch (_: Throwable) {}
                try { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) } catch (_: Throwable) {}
                try { setFeature("http://xml.org/sax/features/external-general-entities", false) } catch (_: Throwable) {}
                try { setFeature("http://xml.org/sax/features/external-parameter-entities", false) } catch (_: Throwable) {}
            }
            val builder = factory.newDocumentBuilder()
            val inputSource = org.xml.sax.InputSource(StringReader(xmlString))
            val doc = builder.parse(inputSource)

            val rootTag = doc.documentElement?.tagName ?: ""
            val rootLocal = rootTag.substringAfter(':', rootTag)
            if (!rootLocal.equals("multistatus", ignoreCase = true)) {
                throw IOException("Unexpected WebDAV response root element <$rootTag>")
            }

            val responses = getElementsByLocalName(doc, "response")
            val normalizedCurrent = "/" + currentDir.trim('/')
            val currentCompare = normalizedCurrent.trimEnd('/').ifEmpty { "/" }

            for (element in responses) {
                val hrefNode = getElementsByLocalName(element, "href").firstOrNull() ?: continue
                val hrefPath = decodeUrlPath(hrefNode.textContent ?: "", encoding)
                val hrefCompare = ("/" + hrefPath.trim('/')).trimEnd('/').ifEmpty { "/" }

                if (hrefCompare == currentCompare) {
                    continue
                }

                val name = hrefPath.trimEnd('/').substringAfterLast('/')
                if (name.isEmpty()) continue

                val propstats = getElementsByLocalName(element, "propstat")
                val okPropstats = propstats.filter { ps ->
                    val statusText = getElementsByLocalName(ps, "status").firstOrNull()?.textContent ?: ""
                    statusText.isBlank() || statusText.contains(" 200 ")
                }
                val candidatePropstats = if (okPropstats.isNotEmpty()) okPropstats else propstats

                var isDir = false
                var size = 0L
                var modified: Date? = null

                for (ps in candidatePropstats) {
                    val propNode = getElementsByLocalName(ps, "prop").firstOrNull() ?: continue
                    val resTypeNode = getElementsByLocalName(propNode, "resourcetype").firstOrNull()
                    if (resTypeNode != null && getElementsByLocalName(resTypeNode, "collection").isNotEmpty()) {
                        isDir = true
                    }
                    val sizeNode = getElementsByLocalName(propNode, "getcontentlength").firstOrNull()
                    if (sizeNode != null) {
                        sizeNode.textContent.trim().toLongOrNull()?.let { size = it }
                    }
                    val dateNode = getElementsByLocalName(propNode, "getlastmodified").firstOrNull()
                        ?: getElementsByLocalName(propNode, "creationdate").firstOrNull()
                    if (dateNode != null && modified == null) {
                        modified = parseWebDavDate(dateNode.textContent ?: "")
                    }
                }

                val fullPath = RemotePaths.join(currentDir, name)
                list.add(
                    RemoteFileItem(
                        name = name,
                        path = fullPath,
                        isDirectory = isDir,
                        size = if (isDir) 0L else size,
                        modified = modified ?: Date()
                    )
                )
            }
            return list
        }
    }
    private val client: OkHttpClient by lazy {
        val builder = OkHttpClient.Builder()
            .connectTimeout(conn.effectiveConnectTimeoutSec.toLong(), TimeUnit.SECONDS)
            .readTimeout(conn.effectiveReadTimeoutSec.toLong(), TimeUnit.SECONDS)
            .writeTimeout(conn.effectiveReadTimeoutSec.toLong(), TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)

        if (conn.effectiveKeepAliveSec > 0) {
            builder.pingInterval(conn.effectiveKeepAliveSec.toLong(), TimeUnit.SECONDS)
        }

        if (!conn.effectiveVerifySslCert) {
            try {
                val trustAllCerts = arrayOf<TrustManager>(
                    object : X509TrustManager {
                        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) {}
                        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {}
                        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
                    }
                )
                val sslContext = SSLContext.getInstance("TLS")
                sslContext.init(null, trustAllCerts, SecureRandom())
                builder.sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as X509TrustManager)
                builder.hostnameVerifier { _, _ -> true }
            } catch (_: Exception) {}
        }

        builder.build()
    }

    private val endpoint: WebDavEndpoint by lazy { parseEndpoint(conn) }

    private val baseUrl: String
        get() = endpoint.baseUrl

    private fun resolveWebDavPath(path: String): String {
        val normalized = path.trim().replace('\\', '/')
        if (normalized.isEmpty() || normalized == "/") return endpoint.rootPath
        val cleanRoot = endpoint.rootPath.trimEnd('/')
        if (cleanRoot.isEmpty() || cleanRoot == "/") return RemotePaths.normalize(normalized)
        val cleanPath = RemotePaths.normalize(normalized)
        return if (cleanPath.equals(cleanRoot, ignoreCase = true) ||
            cleanPath.startsWith("$cleanRoot/", ignoreCase = true)
        ) {
            cleanPath
        } else {
            RemotePaths.join(cleanRoot, cleanPath)
        }
    }

    private fun authHeader(): String? {
        return when (conn.effectiveAuthMethod) {
            "NONE", "ANONYMOUS" -> null
            "BEARER" -> if (conn.password.isNotBlank()) "Bearer ${conn.password.trim()}" else null
            else -> {
                if (conn.username.isEmpty() && conn.password.isEmpty()) null
                else Credentials.basic(conn.username, conn.password, java.nio.charset.Charset.forName(conn.effectiveEncoding))
            }
        }
    }

    private fun getFullUrl(path: String, isDirectory: Boolean = false): String {
        val resolved = resolveWebDavPath(path)
        val rawSegments = resolved.trim().split('/').filter { it.isNotEmpty() }
        val parsedBase = baseUrl.toHttpUrlOrNull()
        if (parsedBase != null) {
            val urlBuilder = parsedBase.newBuilder()
            for (seg in rawSegments) {
                urlBuilder.addPathSegment(seg)
            }
            if (isDirectory && rawSegments.isNotEmpty()) {
                urlBuilder.addPathSegment("")
            }
            return urlBuilder.build().toString()
        }
        val encodedPath = rawSegments.joinToString("/") { seg ->
            try {
                URI(null, null, "/$seg", null).rawPath?.removePrefix("/") ?: seg
            } catch (_: Exception) {
                seg
            }
        }
        val suffix = if (isDirectory && encodedPath.isNotEmpty()) "/" else ""
        return if (encodedPath.isEmpty()) "$baseUrl/" else "$baseUrl/$encodedPath$suffix"
    }

    private fun httpErrorMessage(action: String, code: Int, message: String): String {
        return when (code) {
            401 -> "WebDAV authentication failed (401 Unauthorized). Check credentials."
            403 -> "WebDAV access denied (403 Forbidden)."
            404 -> "WebDAV path not found (404 Not Found)."
            else -> "WebDAV $action failed: $code $message"
        }
    }

    override fun connect() {
        val cleanRoot = endpoint.rootPath
        val url = getFullUrl(cleanRoot, isDirectory = true)
        val builder = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_ALLPROP_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .addHeader("Depth", "0")

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(httpErrorMessage("connection", response.code, response.message))
            }
        }
    }

    override fun disconnect() {
    }

    override fun listDirectory(path: String): List<RemoteFileItem> {
        val targetPath = resolveWebDavPath(path)
        val url = getFullUrl(targetPath, isDirectory = true)
        val builder = Request.Builder()
            .url(url)
            .method("PROPFIND", PROPFIND_ALLPROP_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .addHeader("Depth", "1")

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(httpErrorMessage("PROPFIND", response.code, response.message))
            }

            val body = response.body?.string() ?: return emptyList()
            return try {
                parsePropfindXml(body, targetPath, conn.effectiveEncoding)
            } catch (e: Exception) {
                throw IOException("Invalid WebDAV response from server: ${e.message ?: e.javaClass.simpleName}", e)
            }
        }
    }

    override fun createDirectory(path: String) {
        val resolved = resolveWebDavPath(path)
        val url = getFullUrl(resolved, isDirectory = true)
        val builder = Request.Builder()
            .url(url)
            .method("MKCOL", ByteArray(0).toRequestBody(null))

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (response.isSuccessful || response.code == 405) return
            if (response.code == 409) {
                // 409 Conflict means one or more intermediate parent directories do not exist yet.
                val parent = RemotePaths.parent(resolved)
                if (parent != null && parent != "/" && parent != resolved) {
                    createDirectory(parent)
                    val retryBuilder = Request.Builder()
                        .url(url)
                        .method("MKCOL", ByteArray(0).toRequestBody(null))
                    authHeader()?.let { retryBuilder.addHeader("Authorization", it) }
                    client.newCall(retryBuilder.build()).execute().use { retry ->
                        if (retry.isSuccessful || retry.code == 405) return
                        throw IOException(httpErrorMessage("MKCOL", retry.code, retry.message))
                    }
                }
            }
            throw IOException(httpErrorMessage("MKCOL", response.code, response.message))
        }
    }

    override fun delete(path: String, isDir: Boolean) {
        val url = getFullUrl(path, isDirectory = isDir)
        val builder = Request.Builder()
            .url(url)
            .delete()

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful && response.code != 404) {
                throw IOException(httpErrorMessage("DELETE", response.code, response.message))
            }
        }
    }

    override fun downloadFile(remotePath: String, localPath: String, onProgress: (Double) -> Unit) {
        val url = getFullUrl(remotePath, isDirectory = false)
        val builder = Request.Builder()
            .url(url)
            .get()

        authHeader()?.let { builder.addHeader("Authorization", it) }

        val localFile = File(localPath)
        localFile.parentFile?.mkdirs()

        try {
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException(httpErrorMessage("GET", response.code, response.message))
                }
                val body = response.body ?: throw IOException("Response body is null")
                val totalSize = body.contentLength()

                onProgress(0.0)
                var bytesCopied = 0L
                body.byteStream().use { input ->
                    FileOutputStream(localFile).use { output ->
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
                onProgress(1.0)
            }
        } catch (e: Throwable) {
            runCatching { if (localFile.exists()) localFile.delete() }
            throw e
        }
    }

    override fun uploadFile(localPath: String, remotePath: String, onProgress: (Double) -> Unit) {
        val localFile = File(localPath)
        if (!localFile.exists()) throw FileNotFoundException("Local file not found: $localPath")
        val totalSize = localFile.length()

        val resolved = resolveWebDavPath(remotePath)
        val parent = RemotePaths.parent(resolved)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            try {
                ensureDirectory(parent)
            } catch (_: Exception) {}
        }

        val url = getFullUrl(resolved, isDirectory = false)
        val contentType = (if (conn.effectiveTransferMode == "ASCII") "text/plain" else "application/octet-stream").toMediaType()

        onProgress(0.0)
        val requestBody = object : RequestBody() {
            override fun contentType(): MediaType = contentType
            override fun contentLength(): Long = totalSize
            override fun writeTo(sink: BufferedSink) {
                val buffer = ByteArray(64 * 1024)
                var uploaded = 0L
                FileInputStream(localFile).use { fis ->
                    var read: Int
                    while (fis.read(buffer).also { read = it } != -1) {
                        sink.write(buffer, 0, read)
                        uploaded += read
                        if (totalSize > 0) {
                            onProgress((uploaded.toDouble() / totalSize).coerceIn(0.0, 1.0))
                        }
                    }
                }
            }
        }

        val builder = Request.Builder()
            .url(url)
            .put(requestBody)

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(httpErrorMessage("PUT", response.code, response.message))
            }
            onProgress(1.0)
        }
    }

    override fun createFile(path: String) {
        val resolved = resolveWebDavPath(path)
        val parent = RemotePaths.parent(resolved)
        if (parent != null && parent.isNotEmpty() && parent != "/") {
            try {
                ensureDirectory(parent)
            } catch (_: Exception) {}
        }
        val url = getFullUrl(resolved, isDirectory = false)
        val builder = Request.Builder()
            .url(url)
            .put(ByteArray(0).toRequestBody("application/octet-stream".toMediaType()))

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(httpErrorMessage("PUT", response.code, response.message))
            }
        }
    }

    override fun rename(fromPath: String, toPath: String) {
        val builder = Request.Builder()
            .url(getFullUrl(fromPath))
            .method("MOVE", ByteArray(0).toRequestBody(null))
            .addHeader("Destination", getFullUrl(toPath))
            .addHeader("Overwrite", "T")

        authHeader()?.let { builder.addHeader("Authorization", it) }

        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException(httpErrorMessage("MOVE", response.code, response.message))
            }
        }
    }

    override fun exists(path: String): Boolean {
        val builder = Request.Builder()
            .url(getFullUrl(path))
            .method("PROPFIND", PROPFIND_ALLPROP_BODY.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .addHeader("Depth", "0")

        authHeader()?.let { builder.addHeader("Authorization", it) }

        return try {
            client.newCall(builder.build()).execute().use { response ->
                response.isSuccessful
            }
        } catch (_: Exception) {
            false
        }
    }

    override fun deleteRecursive(path: String, isDir: Boolean) {
        delete(path, isDir)
    }

    override fun openRandomAccess(remotePath: String, knownSize: Long): RemoteRandomAccess {
        val url = getFullUrl(remotePath, isDirectory = false)
        val fileSize = if (knownSize > 0L) knownSize else {
            val headBuilder = Request.Builder()
                .url(url)
                .head()
                .addHeader("Accept-Encoding", "identity")
            authHeader()?.let { headBuilder.addHeader("Authorization", it) }
            runCatching {
                client.newCall(headBuilder.build()).execute().use { resp ->
                    if (resp.isSuccessful) resp.header("Content-Length")?.toLongOrNull() ?: -1L else -1L
                }
            }.getOrDefault(-1L)
        }
        return object : RemoteRandomAccess {
            override val size: Long = fileSize
            @Volatile private var closed = false

            override fun readAt(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
                if (closed) throw IOException("WebDAV random access closed")
                if (length <= 0) return 0
                if (size >= 0L && position >= size) return -1
                val toRead = if (size >= 0L) minOf(length.toLong(), size - position).toInt() else length
                if (toRead <= 0) return -1
                val endInclusive = position + toRead - 1

                val reqBuilder = Request.Builder()
                    .url(url)
                    .get()
                    .addHeader("Accept-Encoding", "identity")
                    .addHeader("Range", "bytes=$position-$endInclusive")
                authHeader()?.let { reqBuilder.addHeader("Authorization", it) }

                client.newCall(reqBuilder.build()).execute().use { response ->
                    when (response.code) {
                        206 -> {
                            val stream = response.body?.byteStream() ?: return -1
                            var totalRead = 0
                            while (totalRead < toRead) {
                                val n = stream.read(buffer, offset + totalRead, toRead - totalRead)
                                if (n <= 0) break
                                totalRead += n
                            }
                            return if (totalRead == 0) -1 else totalRead
                        }
                        200 -> {
                            // Server ignored Range header: only read if file is small to avoid downloading huge videos.
                            val contentLen = response.body?.contentLength() ?: size
                            if (contentLen <= 0L || contentLen > 4L * 1024 * 1024) {
                                throw IOException("WebDAV server does not support HTTP Range requests")
                            }
                            val stream = response.body?.byteStream() ?: return -1
                            var toSkip = position
                            val skipBuf = ByteArray(16 * 1024)
                            while (toSkip > 0L) {
                                val n = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), toSkip).toInt())
                                if (n <= 0) return -1
                                toSkip -= n
                            }
                            var totalRead = 0
                            while (totalRead < toRead) {
                                val n = stream.read(buffer, offset + totalRead, toRead - totalRead)
                                if (n <= 0) break
                                totalRead += n
                            }
                            return if (totalRead == 0) -1 else totalRead
                        }
                        416 -> return -1
                        else -> throw IOException(httpErrorMessage("GET Range", response.code, response.message))
                    }
                }
            }

            override fun close() {
                closed = true
            }
        }
    }
}
