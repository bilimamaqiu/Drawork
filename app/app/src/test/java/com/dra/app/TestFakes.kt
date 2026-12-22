package com.dra.app

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal class FakeSharedPreferences : SharedPreferences {
    private val map = ConcurrentHashMap<String, Any?>()

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String?, defValue: String?): String? = (map[key] as? String) ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (map[key] as? Set<String>)?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = (map[key] as? Number)?.toInt() ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = (map[key] as? Number)?.toLong() ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = (map[key] as? Number)?.toFloat() ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = (map[key] as? Boolean) ?: defValue
    override fun contains(key: String?): Boolean = key != null && map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removals = LinkedHashSet<String>()
        private var clearAll = false

        override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values?.toSet() }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply { if (key != null) removals.add(key) }
        override fun clear() = apply { clearAll = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clearAll) map.clear()
            for (r in removals) map.remove(r)
            for ((k, v) in pending) {
                if (v == null) map.remove(k) else map[k] = v
            }
        }
    }
}

internal class FakeTestContext(private val rootDir: File) : ContextWrapper(null) {
    private val files = File(rootDir, "files").apply { mkdirs() }
    private val cache = File(rootDir, "cache").apply { mkdirs() }
    private val libs = File(rootDir, "nativeLibs").apply { mkdirs() }
    private val prefsMap = ConcurrentHashMap<String, FakeSharedPreferences>()
    private val appInfo = ApplicationInfo().apply { nativeLibraryDir = libs.absolutePath }
    val nativeLibsDir: File get() = libs
    val launchedIntents: MutableList<Intent> = java.util.Collections.synchronizedList(ArrayList())

    override fun getApplicationContext(): Context = this
    override fun getPackageName(): String = "com.dra.app.open"
    override fun getFilesDir(): File = files
    override fun getCacheDir(): File = cache
    override fun getApplicationInfo(): ApplicationInfo = appInfo
    override fun startActivity(intent: Intent?) { if (intent != null) launchedIntents.add(intent) }
    override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences =
        prefsMap.computeIfAbsent(name ?: "default") { FakeSharedPreferences() }
}

internal class SharedLoopbackHttp(
    private val handler: (method: String, path: String, headers: Map<String, String>, body: String) -> Pair<Int, String>
) : AutoCloseable {
    private val running = AtomicBoolean(true)
    private val server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
    val baseUrl: String get() = "http://127.0.0.1:${server.localPort}"
    val port: Int get() = server.localPort

    private val worker = Thread {
        while (running.get()) {
            val sock = try { server.accept() } catch (_: Throwable) { break }
            Thread {
                sock.use { s ->
                    runCatching {
                        s.soTimeout = 5000
                        val inp = BufferedInputStream(s.getInputStream())
                        fun readHeaderLine(): String? {
                            val baos = ByteArrayOutputStream()
                            while (true) {
                                val b = inp.read()
                                if (b < 0) return if (baos.size() == 0) null else baos.toString("UTF-8")
                                if (b == '\n'.code) {
                                    val bytes = baos.toByteArray()
                                    val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                                    return String(bytes, 0, len, Charsets.UTF_8)
                                }
                                baos.write(b)
                            }
                        }
                        val reqLine = readHeaderLine() ?: return@runCatching
                        val parts = reqLine.split(' ')
                        val method = parts.getOrNull(0).orEmpty()
                        val path = parts.getOrNull(1)?.substringBefore('?').orEmpty()
                        val hdrs = LinkedHashMap<String, String>()
                        var contentLen = 0
                        while (true) {
                            val h = readHeaderLine() ?: break
                            if (h.isEmpty()) break
                            val colon = h.indexOf(':')
                            if (colon > 0) {
                                val k = h.substring(0, colon).trim().lowercase()
                                val v = h.substring(colon + 1).trim()
                                hdrs[k] = v
                                if (k == "content-length") contentLen = v.toIntOrNull() ?: 0
                            }
                        }
                        val bodyBytes = ByteArray(contentLen.coerceIn(0, 4_000_000))
                        var read = 0
                        while (read < bodyBytes.size) {
                            val n = inp.read(bodyBytes, read, bodyBytes.size - read)
                            if (n <= 0) break
                            read += n
                        }
                        val reqBody = String(bodyBytes, 0, read, Charsets.UTF_8)
                        val (code, respBody) = handler(method, path, hdrs, reqBody)
                        val isRedirect = code in 300..399 && (respBody.startsWith("/") || respBody.startsWith("http"))
                        val bytes = if (isRedirect) ByteArray(0) else respBody.toByteArray(Charsets.UTF_8)
                        val ct = when {
                            respBody.startsWith("data:") -> "text/event-stream; charset=utf-8"
                            respBody.trimStart().startsWith("<") -> "text/html; charset=utf-8"
                            else -> "application/json; charset=utf-8"
                        }
                        val extraHdr = if (isRedirect) "Location: $respBody\r\n" else ""
                        val hdr = "HTTP/1.1 $code OK\r\n${extraHdr}Content-Type: $ct\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        val out = s.getOutputStream()
                        out.write(hdr.toByteArray(Charsets.US_ASCII))
                        out.write(bytes)
                        out.flush()
                    }
                }
            }.apply { isDaemon = true; start() }
        }
    }.apply { isDaemon = true; start() }

    override fun close() {
        running.set(false)
        runCatching { server.close() }
    }
}
