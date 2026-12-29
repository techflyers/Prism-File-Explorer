package com.techflyers.compose.file.explorer.common

import android.util.Log
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Localhost HTTP relay between libtectonic.so and Tectonic's bundle server.
 *
 * The bundled Tectonic binary is statically linked and resolves host names through
 * /etc/resolv.conf, which Android does not have, so it cannot download anything itself.
 * It can reach 127.0.0.1 without DNS: this relay forwards its (byte-range) bundle requests
 * to [UPSTREAM] using Android's networking, and Tectonic caches what it receives as usual.
 */
class TectonicRelay private constructor(private val server: ServerSocket) : Closeable {

    /** Pass to Tectonic as `--bundle <bundleUrl>`. */
    val bundleUrl = "http://127.0.0.1:${server.localPort}$BUNDLE_PATH"

    private val threadCounter = AtomicInteger(0)
    private val workerPool = Executors.newFixedThreadPool(MAX_CONCURRENT_CONNECTIONS) { r ->
        Thread(r, "TectonicRelay-conn-${threadCounter.incrementAndGet()}").apply { isDaemon = true }
    }

    init {
        thread(name = "TectonicRelay", isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                try {
                    workerPool.execute { socket.use(::handle) }
                } catch (_: Exception) {
                    runCatching { socket.close() }
                }
            }
        }
    }

    override fun close() {
        runCatching { server.close() }
        workerPool.shutdownNow()
    }

    // UPSTREAM redirects every bundle URL to the data host; resolve that once per relay instead of per file.
    @Volatile private var resolvedBundle: String? = null

    private fun bundleTarget(userAgent: String): String = resolvedBundle ?: synchronized(this) {
        resolvedBundle ?: runCatching {
            val conn = (URL(UPSTREAM + BUNDLE_PATH).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = false
                connectTimeout = 30_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", userAgent)
            }
            conn.getHeaderField("Location")?.takeIf { conn.responseCode in 300..399 && it.startsWith("https://") }
        }.getOrNull()?.also { resolvedBundle = it } ?: (UPSTREAM + BUNDLE_PATH)
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = SOCKET_TIMEOUT_MS
        val input = BufferedInputStream(socket.getInputStream())
        val out = socket.getOutputStream()
        val requestLine = readLineBounded(input) ?: return
        val headers = HashMap<String, String>()
        var headerCount = 0
        while (true) {
            val line = readLineBounded(input) ?: return
            if (line.isEmpty()) break
            if (++headerCount > MAX_HEADERS) {
                writeHead(out, 431, "Request Header Fields Too Large", mapOf("Content-Length" to "0"))
                return
            }
            val colon = line.indexOf(':')
            if (colon > 0) {
                headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
        }
        val (method, path) = requestLine.split(' ').let { it.getOrNull(0) to it.getOrNull(1) }

        // Only relay this exact bundle and its index suffixes, so other local apps cannot use
        // this loopback port as a general proxy or path-traversal gadget against the upstream host.
        val suffix = path?.let { extractAllowedSuffix(it) }
        if ((method != "GET" && method != "HEAD") || suffix == null) {
            writeHead(out, 403, "Forbidden", mapOf("Content-Length" to "0"))
            return
        }

        val userAgent = headers["user-agent"]?.take(128) ?: "tectonic"
        val target = bundleTarget(userAgent) + suffix
        val conn = (URL(target).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 30_000
            readTimeout = 60_000
            setRequestProperty("User-Agent", userAgent)
            headers["range"]?.let { setRequestProperty("Range", it) }
        }
        var headWritten = false
        try {
            val code = conn.responseCode
            val forwarded = listOf("Content-Type", "Content-Length", "Content-Range", "Accept-Ranges")
                .mapNotNull { name -> conn.getHeaderField(name)?.let { name to it } }.toMap()
            writeHead(out, code, conn.responseMessage ?: "", forwarded)
            headWritten = true
            if (method == "GET") {
                (if (code >= 400) conn.errorStream else conn.inputStream)?.use { it.copyTo(out) }
            }
            out.flush()
        } catch (e: Exception) {
            Log.w(TAG, "Relay request failed: $path", e)
            if (!headWritten) {
                runCatching { writeHead(out, 502, "Bad Gateway", mapOf("Content-Length" to "0")) }
            }
            conn.disconnect()
        }
        // No disconnect() on success: the fully read response returns its TLS connection to the keep-alive pool.
    }

    private fun writeHead(out: OutputStream, code: Int, message: String, headers: Map<String, String>) {
        val head = buildString {
            append("HTTP/1.1 $code $message\r\n")
            headers.forEach { (k, v) -> append("$k: $v\r\n") }
            append("Connection: close\r\n\r\n")
        }
        out.write(head.toByteArray(Charsets.ISO_8859_1))
    }

    private fun readLineBounded(input: BufferedInputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return sb.toString().ifEmpty { null }
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length >= MAX_LINE_LENGTH) return null
            sb.append(b.toChar())
        }
    }

    companion object {
        private const val TAG = "TectonicRelay"
        private const val UPSTREAM = "https://relay.fullyjustified.net"
        private const val BUNDLE_PATH = "/default_bundle_v33.tar"
        private const val MAX_CONCURRENT_CONNECTIONS = 8
        private const val SOCKET_TIMEOUT_MS = 30_000
        private const val MAX_LINE_LENGTH = 4096
        private const val MAX_HEADERS = 64
        private val ALLOWED_SUFFIXES = setOf("", ".index.gz", ".index")

        internal fun extractAllowedSuffix(path: String): String? {
            if (!path.startsWith(BUNDLE_PATH)) return null
            val suffix = path.removePrefix(BUNDLE_PATH)
            return suffix.takeIf { it in ALLOWED_SUFFIXES }
        }

        // A stable port keeps the bundle URL stable, so Tectonic reuses its cached index.
        private const val PREFERRED_PORT = 47317

        fun start(): TectonicRelay {
            // IPv4 literal (no DNS): Tectonic connects to 127.0.0.1, and Android's loopback default can be ::1
            val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
            val server = try {
                ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(loopback, PREFERRED_PORT)) }
            } catch (e: Exception) {
                Log.w(TAG, "Port $PREFERRED_PORT unavailable, using a random port", e)
                ServerSocket(0, 50, loopback)
            }
            return TectonicRelay(server)
        }

        /**
         * Tectonic keys its bundle cache by URL (`<XDG_CACHE_HOME>/Tectonic/bundles/hashes/<url>`, holding
         * the bundle digest). Seed the entry for [bundleUrl] from any earlier one for the same bundle, so files
         * cached through a previous URL (the old bundled cache, or another relay port) are found offline.
         */
        fun seedCacheEntry(cacheHome: File, bundleUrl: String) {
            val hashes = File(cacheHome, "Tectonic/bundles/hashes")
            val target = File(hashes, bundleUrl.replace(":", ",58,").replace("/", ",47,"))
            if (target.exists()) return
            val existing = hashes.listFiles()?.firstOrNull { it.name.endsWith(BUNDLE_PATH.substringAfterLast('/')) }
                ?: return
            runCatching { existing.copyTo(target) }
        }
    }
}
