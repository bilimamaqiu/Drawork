package com.dra.app.harness

import android.net.Uri
import com.dra.app.DraApp
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * On-demand loopback static HTTP server (`127.0.0.1:<ephemeral>/<token>/<relPath>`) so Drawork's
 * built-in MiniBrowser AND the user's external browsers (Chrome / Via / Quark / Edge) can render
 * workspace HTML/CSS/ES-module JS/SVG/images/PDFs with full fidelity and real relative URLs.
 *
 * Security invariants:
 * - Binds strictly to `127.0.0.1` (never `0.0.0.0`).
 * - Requires a 128-bit random session token path segment to block cross-app loopback snooping.
 * - Normalizes and rejects `..` / null-byte / cross-workspace traversal outside the active workspace.
 * - Auto-stops after 10 minutes of idle time so no background socket lingers indefinitely.
 */
object LocalWorkspaceHttpServer {
    private const val IDLE_TIMEOUT_MS = 10 * 60 * 1000L
    private const val MAX_SERVE_BYTES = 32 * 1024 * 1024

    private val lock = Any()
    private val running = AtomicBoolean(false)
    private val lastAccessAt = AtomicLong(0L)
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "dra-local-preview").apply { isDaemon = true }
    }

    @Volatile
    private var serverSocket: ServerSocket? = null
    @Volatile
    private var boundPort: Int = 0
    @Volatile
    private var token: String = ""
    @Volatile
    private var appRef: DraApp? = null

    fun currentBaseOrigin(): String? =
        if (running.get() && boundPort > 0) "http://127.0.0.1:$boundPort" else null

    fun isOwnPreviewUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val origin = currentBaseOrigin() ?: return false
        val tok = token
        if (tok.isBlank()) return false
        return rawUrl.startsWith("$origin/$tok/")
    }

    fun ensureStarted(app: DraApp): Int {
        appRef = app
        lastAccessAt.set(System.currentTimeMillis())
        synchronized(lock) {
            val existing = serverSocket
            if (running.get() && existing != null && !existing.isClosed && boundPort > 0) {
                return boundPort
            }
            val ss = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            ss.soTimeout = 15_000
            serverSocket = ss
            boundPort = ss.localPort
            if (token.isBlank()) {
                val rnd = ByteArray(16)
                SecureRandom().nextBytes(rnd)
                token = rnd.joinToString("") { "%02x".format(it) }
            }
            running.set(true)
            executor.submit { acceptLoop(ss) }
            return boundPort
        }
    }

    /**
     * Resolves a workspace path (including PRoot guest `/workspace/...`) into a safe loopback HTTP URL,
     * returning null if the target file does not exist inside the workspace.
     */
    fun urlFor(app: DraApp, rawPath: String): String? {
        val (node, rel) = app.workspaces.rootNode(rawPath)
        if (!node.exists() || node.isDir()) return null
        val cleanRel = sanitizeRelPath(rel) ?: return null
        val port = runCatching { ensureStarted(app) }.getOrNull() ?: return null
        val encodedSegs = cleanRel.split('/').filter { it.isNotBlank() }.joinToString("/") { seg ->
            Uri.encode(seg)
        }
        return "http://127.0.0.1:$port/$token/$encodedSegs"
    }

    fun stop() {
        synchronized(lock) {
            running.set(false)
            runCatching { serverSocket?.close() }
            serverSocket = null
            boundPort = 0
        }
    }

    internal fun sanitizeRelPath(raw: String): String? {
        val normalized = raw.replace('\\', '/').trim().trimStart('/')
        if (normalized.isBlank() || normalized.contains('\u0000')) return null
        val parts = normalized.split('/')
        val out = ArrayList<String>(parts.size)
        for (p in parts) {
            if (p.isEmpty() || p == ".") continue
            if (p == "..") return null
            out.add(p)
        }
        return if (out.isEmpty()) null else out.joinToString("/")
    }

    internal fun mimeTypeFor(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
        "html", "htm" -> "text/html; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "js", "mjs", "cjs" -> "text/javascript; charset=utf-8"
        "json", "map" -> "application/json; charset=utf-8"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "ico" -> "image/x-icon"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "pdf" -> "application/pdf"
        "xml" -> "application/xml; charset=utf-8"
        "txt", "md", "csv", "log", "py", "kt", "java", "ts", "tsx", "jsx", "yml", "yaml" -> "text/plain; charset=utf-8"
        else -> "application/octet-stream"
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running.get() && !ss.isClosed) {
            if (System.currentTimeMillis() - lastAccessAt.get() > IDLE_TIMEOUT_MS) {
                stop()
                return
            }
            val sock = try {
                ss.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: Exception) {
                if (!running.get() || ss.isClosed) return
                continue
            }
            lastAccessAt.set(System.currentTimeMillis())
            executor.submit { handleClient(sock) }
        }
    }

    private fun handleClient(sock: Socket) {
        sock.use { s ->
            s.soTimeout = 10_000
            val inp = BufferedInputStream(s.getInputStream())
            val out = BufferedOutputStream(s.getOutputStream())
            val headerBytes = ByteArrayOutputStream()
            var prev = 0
            while (headerBytes.size() < 8192) {
                val b = inp.read()
                if (b == -1) return
                headerBytes.write(b)
                if (b == '\n'.code && prev == '\r'.code) {
                    val arr = headerBytes.toByteArray()
                    val n = arr.size
                    if (n >= 4 && arr[n - 4] == '\r'.code.toByte() && arr[n - 3] == '\n'.code.toByte()) break
                }
                prev = b
            }
            val reqLine = headerBytes.toString("ISO-8859-1").lineSequence().firstOrNull().orEmpty()
            val parts = reqLine.split(' ')
            if (parts.size < 2) {
                sendSimple(out, 400, "Bad Request", "Bad Request")
                return
            }
            val method = parts[0].uppercase()
            if (method != "GET" && method != "HEAD") {
                sendSimple(out, 405, "Method Not Allowed", "Method Not Allowed")
                return
            }
            val rawTarget = parts[1].substringBefore('?').substringBefore('#')
            val decoded = runCatching { URLDecoder.decode(rawTarget.replace("+", "%2B"), "UTF-8") }.getOrDefault(rawTarget)
            val prefix = "/$token/"
            val candPrefix = if (decoded.length >= prefix.length) decoded.substring(0, prefix.length) else ""
            val tokenMatch = candPrefix.length == prefix.length && java.security.MessageDigest.isEqual(
                candPrefix.toByteArray(Charsets.UTF_8),
                prefix.toByteArray(Charsets.UTF_8)
            )
            if (!tokenMatch) {
                sendSimple(out, 403, "Forbidden", "Forbidden")
                return
            }
            val rel = sanitizeRelPath(decoded.removePrefix(prefix))
            if (rel == null) {
                sendSimple(out, 404, "Not Found", "Not Found")
                return
            }
            val app = appRef
            if (app == null) {
                sendSimple(out, 503, "Service Unavailable", "Workspace unavailable")
                return
            }
            val node = app.workspaces.nodeFor(rel)
            if (node == null || !node.exists() || node.isDir()) {
                sendSimple(out, 404, "Not Found", "File not found: $rel")
                return
            }
            val rawFile = (node as? FileNode)?.rawFile()
            if (rawFile != null && rawFile.isFile) {
                val baseCanon = runCatching { app.workspaces.activeDir().canonicalPath }.getOrNull()
                val fileCanon = runCatching { rawFile.canonicalPath }.getOrNull()
                if (baseCanon != null && fileCanon != null &&
                    fileCanon != baseCanon && !fileCanon.startsWith(baseCanon + java.io.File.separator)
                ) {
                    sendSimple(out, 403, "Forbidden", "Access denied")
                    return
                }
            }
            val size = node.size()
            if (size > MAX_SERVE_BYTES) {
                sendSimple(out, 413, "Payload Too Large", "File exceeds 32 MB preview limit")
                return
            }
            val data = node.bytes() ?: ByteArray(0)
            val mime = mimeTypeFor(rel)
            val hdr = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("X-Content-Type-Options: nosniff\r\n")
                append("Referrer-Policy: no-referrer\r\n")
                if (rel.startsWith(".dra_preview/") && (mime.startsWith("text/html") || mime.startsWith("image/svg"))) {
                    append("Content-Security-Policy: sandbox allow-scripts; default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; font-src data:;\r\n")
                }
                append("Content-Type: ").append(mime).append("\r\n")
                append("Content-Length: ").append(data.size).append("\r\n")
                append("Cache-Control: no-store\r\n")
                append("X-Content-Type-Options: nosniff\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(hdr.toByteArray(Charsets.ISO_8859_1))
            if (method == "GET") out.write(data)
            out.flush()
            lastAccessAt.set(System.currentTimeMillis())
        }
    }

    private fun sendSimple(out: BufferedOutputStream, code: Int, reason: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val hdr = "HTTP/1.1 $code $reason\r\nContent-Type: text/plain; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        runCatching {
            out.write(hdr.toByteArray(Charsets.ISO_8859_1))
            out.write(bytes)
            out.flush()
        }
    }
}
