package com.techflyers.compose.file.explorer.screen.main.tab.files.service.remote

object RemotePaths {
    fun normalize(path: String): String {
        if (path.isEmpty()) return "/"
        val withSlash = if (path.startsWith("/")) path else "/$path"
        return withSlash.trimEnd('/').ifEmpty { "/" }
    }

    fun join(parent: String, child: String): String {
        val p = normalize(parent)
        val c = child.trim('/').replace('\\', '/')
        if (c.isEmpty()) return p
        return if (p == "/") "/$c" else "$p/$c"
    }

    fun parent(path: String): String? {
        val n = normalize(path)
        if (n == "/") return null
        val idx = n.lastIndexOf('/')
        return if (idx <= 0) "/" else n.substring(0, idx)
    }

    fun name(path: String): String {
        val n = normalize(path)
        if (n == "/") return "/"
        return n.substringAfterLast('/')
    }

    fun isRootOf(path: String, rootPath: String): Boolean {
        return normalize(path) == normalize(rootPath)
    }

    data class ParsedEndpoint(
        val scheme: String?,
        val host: String,
        val port: Int,
        val embeddedPath: String
    )

    /**
     * Parses a user-entered host string that may optionally include a URI scheme
     * (e.g. "ftp://", "sftp://", "https://"), bracketed IPv6 literal, ":port",
     * and/or a trailing path, falling back to [configuredPort] or [defaultPort].
     */
    fun parseEndpoint(
        rawHost: String,
        configuredPort: Int,
        defaultPort: Int,
        acceptedSchemes: List<String> = emptyList()
    ): ParsedEndpoint {
        var s = rawHost.trim().replace('\\', '/')
        var detectedScheme: String? = null
        for (scheme in acceptedSchemes) {
            val prefix = "$scheme://"
            if (s.startsWith(prefix, ignoreCase = true)) {
                detectedScheme = scheme.lowercase()
                s = s.substring(prefix.length)
                break
            }
        }
        s = s.trimStart('/')

        val hostPortPart = s.substringBefore('/')
        val embeddedPath = s.substringAfter('/', "").trim('/')

        var parsedHost = hostPortPart
        var inlinePort: Int? = null

        if (hostPortPart.startsWith("[")) {
            val endBracket = hostPortPart.indexOf(']')
            if (endBracket > 0) {
                parsedHost = hostPortPart.substring(1, endBracket)
                val after = hostPortPart.substring(endBracket + 1)
                if (after.startsWith(":")) {
                    inlinePort = after.substring(1).toIntOrNull()?.takeIf { it > 0 }
                }
            }
        } else {
            // Strip optional "user@" prefix if someone pasted "sftp://user@host:22"
            val atIdx = hostPortPart.lastIndexOf('@')
            val cleanHostPort = if (atIdx >= 0) hostPortPart.substring(atIdx + 1) else hostPortPart
            val colonCount = cleanHostPort.count { it == ':' }
            if (colonCount == 1) {
                val h = cleanHostPort.substringBefore(':')
                val p = cleanHostPort.substringAfter(':').toIntOrNull()?.takeIf { it > 0 }
                if (h.isNotBlank() && p != null) {
                    parsedHost = h
                    inlinePort = p
                } else {
                    parsedHost = cleanHostPort
                }
            } else {
                // Bare IPv6 address without brackets (multiple colons) or plain hostname
                parsedHost = cleanHostPort
            }
        }

        val effectivePort = when {
            inlinePort != null && (configuredPort <= 0 || configuredPort == defaultPort) -> inlinePort
            configuredPort > 0 -> configuredPort
            inlinePort != null -> inlinePort
            else -> defaultPort
        }

        return ParsedEndpoint(
            scheme = detectedScheme,
            host = parsedHost.trim(),
            port = effectivePort,
            embeddedPath = embeddedPath
        )
    }
}
