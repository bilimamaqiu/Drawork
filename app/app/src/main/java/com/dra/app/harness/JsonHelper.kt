package com.dra.app.harness

import java.io.File
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import kotlin.math.pow

/**
 * Pure Kotlin/JVM JSON parser & serializer (no org.json Android dependency inside core algorithms,
 * so unit tests can run on standard JVM cleanly as well as Android ART).
 */
object JsonCodec {
    fun write(v: Any?): String = buildString { encode(v, this) }

    private fun encode(v: Any?, sb: StringBuilder) {
        when (v) {
            null -> sb.append("null")
            is Boolean -> sb.append(if (v) "true" else "false")
            is Int, is Long -> sb.append(v.toString())
            is Number -> {
                val d = v.toDouble()
                sb.append(if (d.isFinite()) v.toString() else "null")
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, item) in v) {
                    if (!first) sb.append(',')
                    first = false
                    str(k?.toString().orEmpty(), sb)
                    sb.append(':')
                    encode(item, sb)
                }
                sb.append('}')
            }
            is Iterable<*> -> {
                sb.append('[')
                var first = true
                for (item in v) {
                    if (!first) sb.append(',')
                    first = false
                    encode(item, sb)
                }
                sb.append(']')
            }
            is Array<*> -> encode(v.toList(), sb)
            else -> str(v.toString(), sb)
        }
    }

    private fun str(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c.code < 0x20) sb.append("\\u%04x".format(c.code)) else sb.append(c)
        }
        sb.append('"')
    }

    fun parseOrNull(s: String?): Any? = if (s.isNullOrBlank()) null else try { parse(s) } catch (_: Exception) { null } catch (_: StackOverflowError) { null }

    @Suppress("UNCHECKED_CAST")
    fun parseMap(s: String?): Map<String, Any?> = (parseOrNull(s) as? Map<String, Any?>) ?: emptyMap()

    @Suppress("UNCHECKED_CAST")
    fun parseList(s: String?): List<Any?> = (parseOrNull(s) as? List<Any?>) ?: emptyList()

    fun parse(s: String): Any? {
        val p = Parser(s)
        val out = p.valOf()
        p.ws()
        if (p.i != s.length) throw IllegalArgumentException("trailing json at ${p.i}")
        return out
    }

    private class Parser(val s: String) {
        var i = 0
        var depth = 0
        private val maxDepth = 128
        fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }
        fun next(): Char = if (i < s.length) s[i++] else throw IllegalArgumentException("eof")
        fun valOf(): Any? {
            ws()
            if (i >= s.length) throw IllegalArgumentException("eof")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> kw("true", true)
                'f' -> kw("false", false)
                'n' -> kw("null", null)
                '-', in '0'..'9' -> num()
                else -> throw IllegalArgumentException("bad '$c' at $i")
            }
        }
        private fun kw(w: String, r: Any?): Any? {
            if (!s.startsWith(w, i)) throw IllegalArgumentException("expect $w")
            i += w.length
            return r
        }
        private fun obj(): Map<String, Any?> {
            if (++depth > maxDepth) throw IllegalArgumentException("json nesting exceeds $maxDepth")
            try {
                next()
                val m = LinkedHashMap<String, Any?>()
                ws()
                if (i < s.length && s[i] == '}') { i++; return m }
                while (true) {
                    ws()
                    if (i >= s.length || s[i] != '"') throw IllegalArgumentException("expect key")
                    val k = str()
                    ws()
                    if (next() != ':') throw IllegalArgumentException("expect ':'")
                    m[k] = valOf()
                    ws()
                    when (next()) {
                        ',' -> continue
                        '}' -> return m
                        else -> throw IllegalArgumentException("expect ',' or '}'")
                    }
                }
            } finally {
                depth--
            }
        }
        private fun arr(): List<Any?> {
            if (++depth > maxDepth) throw IllegalArgumentException("json nesting exceeds $maxDepth")
            try {
                next()
                val a = ArrayList<Any?>()
                ws()
                if (i < s.length && s[i] == ']') { i++; return a }
                while (true) {
                    a.add(valOf())
                    ws()
                    when (next()) {
                        ',' -> continue
                        ']' -> return a
                        else -> throw IllegalArgumentException("expect ',' or ']'")
                    }
                }
            } finally {
                depth--
            }
        }
        private fun str(): String {
            next()
            val sb = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (i >= s.length) throw IllegalArgumentException("bad escape")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (i + 4 > s.length) throw IllegalArgumentException("bad \\u")
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            throw IllegalArgumentException("unclosed string")
        }
        private fun num(): Number {
            val start = i
            if (s[i] == '-') i++
            while (i < s.length && s[i] in '0'..'9') i++
            var isDouble = false
            if (i < s.length && s[i] == '.') {
                isDouble = true
                i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                isDouble = true
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                while (i < s.length && s[i] in '0'..'9') i++
            }
            val raw = s.substring(start, i)
            return if (!isDouble) {
                val l = raw.toLongOrNull()
                if (l != null && l in Int.MIN_VALUE..Int.MAX_VALUE) l.toInt() else (l ?: raw.toDouble())
            } else {
                raw.toDouble()
            }
        }
    }
}

/**
 * Pure JVM helpers shared across file nodes, net safety, hashing, and math evaluation.
 */
object HarnessCore {
    fun norm(raw: String): String {
        val parts = raw.trim().replace('\\', '/').split('/')
        val out = ArrayList<String>()
        for (p in parts) {
            if (p.isEmpty() || p == ".") continue
            out.add(p)
        }
        return out.joinToString("/")
    }

    fun inside(root: File, rel: String): File? {
        val clean = norm(rel)
        if (clean.split('/').any { it == ".." }) return null
        return try {
            val r = root.canonicalFile
            val f = if (clean.isEmpty()) r else File(r, clean)
            val c = f.canonicalFile
            val rPath = r.path.trimEnd(File.separatorChar)
            val cPath = c.path
            if (cPath == rPath || cPath.startsWith(rPath + File.separator)) f else null
        } catch (_: Exception) {
            null
        }
    }

    fun label(prefix: String, rel: String): String {
        val p = prefix.trimEnd('/')
        val r = norm(rel)
        return if (r.isEmpty()) p else "$p/$r"
    }

    fun nameOf(rel: String): String {
        val n = norm(rel)
        return if (n.isEmpty()) "" else n.substringAfterLast('/')
    }

    fun badName(name: String): Boolean {
        val n = name.trim()
        return n.isEmpty() || n == "." || n == ".." || n.contains('/') || n.contains('\\') || n.contains('\u0000')
    }

    fun safeName(raw: String, fallback: String): String {
        val clean = raw.trim().replace(Regex("[\\\\/:*?\"<>|\r\n\u0000]+"), "_").trim('.')
        return clean.ifBlank { fallback }
    }

    fun safeUrl(raw: String): String? = safeUrlWithPolicy(raw, allowLoopbackPort = -1, allowPrivateLan = false, requireHttpsForPublic = false)

    fun isLanPrivateHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h.isBlank()) return false
        if (h == "localhost" || h == "127.0.0.1" || h == "::1" || h.endsWith(".local")) return true
        val parts = h.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            if (a == 127 || a == 10 || (a == 192 && b == 168) || (a == 172 && b in 16..31)) return true
        }
        return false
    }

    fun safeUrlWithPolicy(
        raw: String,
        allowLoopbackPort: Int = -1,
        allowPrivateLan: Boolean = false,
        requireHttpsForPublic: Boolean = false
    ): String? {
        val s = raw.trim()
        val isHttp = s.startsWith("http://", ignoreCase = true)
        val isHttps = s.startsWith("https://", ignoreCase = true)
        if (!isHttp && !isHttps) return null
        return try {
            val u = URI(s)
            val host = u.host?.lowercase()?.trim('[', ']') ?: return null
            if (host.isBlank()) return null
            val isLoopback = host == "127.0.0.1" || host == "localhost" || host == "::1"
            if (allowLoopbackPort > 0 && isLoopback && u.port == allowLoopbackPort) {
                return u.toASCIIString()
            }
            if (allowPrivateLan && isLanPrivateHost(host)) {
                // Still block cloud metadata / link-local 169.254.x.x
                if (!host.startsWith("169.254.")) return u.toASCIIString()
            }
            if (isBlockedHost(host)) return null
            if (requireHttpsForPublic && isHttp) return null
            u.toASCIIString()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Crash-safe atomic UTF-8 file writer (C-13):
     * writes to a unique sibling temp file, flushes & fsyncs the descriptor, and replaces the target
     * without ever deleting the existing destination before a backup copy is safe.
     */
    fun writeTextAtomic(dst: File, text: String): Boolean {
        val parent = dst.parentFile ?: File(".")
        if (!parent.exists()) parent.mkdirs()
        val tmp = File(parent, "${dst.name}.${System.nanoTime()}.tmp")
        val bak = File(parent, "${dst.name}.bak")
        return try {
            val bytes = text.toByteArray(Charsets.UTF_8)
            FileOutputStream(tmp).use { fos ->
                fos.write(bytes)
                fos.flush()
                runCatching { fos.fd.sync() }
            }
            // Keep a fresh backup copy before replacing (so Windows / non-POSIX rename never loses dst)
            if (dst.isFile) {
                runCatching {
                    val bakTmp = File(parent, "${dst.name}.${System.nanoTime()}.bak.tmp")
                    dst.copyTo(bakTmp, overwrite = true)
                    if (!bakTmp.renameTo(bak)) {
                        bak.delete()
                        bakTmp.renameTo(bak)
                    }
                }
            }
            if (tmp.renameTo(dst)) {
                true
            } else {
                // On filesystems where renameTo refuses to overwrite an existing destination (e.g., Windows):
                // move dst aside (recoverable via bak) instead of deleting it permanently before promotion.
                val displaced = File(parent, "${dst.name}.${System.nanoTime()}.old")
                val movedAside = !dst.exists() || dst.renameTo(displaced)
                val promoted = movedAside && tmp.renameTo(dst)
                if (promoted) {
                    runCatching { displaced.delete() }
                    true
                } else {
                    if (movedAside && displaced.exists() && !dst.exists()) {
                        runCatching { displaced.renameTo(dst) }
                    }
                    runCatching { tmp.delete() }
                    false
                }
            }
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            false
        }
    }

    /**
     * Reads UTF-8 text from [dst], automatically falling back to `${dst.name}.bak` if [dst] is missing or empty.
     */
    fun readTextWithBackup(dst: File): String {
        val primary = runCatching { if (dst.isFile) dst.readText(Charsets.UTF_8) else "" }.getOrDefault("")
        if (primary.isNotBlank()) return primary
        val bak = File(dst.parentFile ?: File("."), "${dst.name}.bak")
        return runCatching { if (bak.isFile) bak.readText(Charsets.UTF_8) else "" }.getOrDefault("")
    }

    fun isBlockedHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h.isBlank() || h == "localhost" || h.endsWith(".local") || h.endsWith(".internal")) return true
        // Fast literal check for IPv4-mapped IPv6 or loopback/private literals even before DNS
        if (h.startsWith("::ffff:") || h.startsWith("0:0:0:0:0:ffff:")) {
            val tail = h.substringAfterLast(':')
            if (tail.contains('.')) {
                val parts = tail.split('.').mapNotNull { it.toIntOrNull() }
                if (parts.size == 4 && isBlockedIpv4Bytes(parts[0], parts[1], parts[2], parts[3])) return true
            }
        }
        return try {
            val addrs = InetAddress.getAllByName(h)
            if (addrs.isEmpty()) return true
            addrs.any { addr -> isBlockedAddress(addr) }
        } catch (_: Exception) {
            // 对疑似内网/纯数字/IPv6 字面量 fail-closed，普通公网域名（如离线单测或代理域名）在 DNS 不可达时避免误杀
            h.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' } && ('.' in h || ':' in h) ||
                h.startsWith("10.") || h.startsWith("192.168.") || h.startsWith("127.") || h.startsWith("169.254.") ||
                h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80:") || h == "::1" || h == "::"
        }
    }

    private fun isBlockedAddress(addr: InetAddress): Boolean {
        val b = addr.address
        if (b.size == 4) {
            if (isBlockedIpv4Bytes(b[0].toInt() and 0xFF, b[1].toInt() and 0xFF, b[2].toInt() and 0xFF, b[3].toInt() and 0xFF)) {
                return true
            }
        } else if (b.size == 16) {
            // Check IPv4-mapped IPv6 (::ffff:a.b.c.d) & IPv4-compatible IPv6 (::a.b.c.d)
            val zeros0to9 = (0..9).all { b[it].toInt() == 0 }
            val isV4Mapped = zeros0to9 && (b[10].toInt() and 0xFF) == 0xFF && (b[11].toInt() and 0xFF) == 0xFF
            val isV4Compat = zeros0to9 && b[10].toInt() == 0 && b[11].toInt() == 0 &&
                !((b[12].toInt() == 0 && b[13].toInt() == 0 && b[14].toInt() == 0 && (b[15].toInt() == 0 || b[15].toInt() == 1)))
            if (isV4Mapped || isV4Compat) {
                if (isBlockedIpv4Bytes(b[12].toInt() and 0xFF, b[13].toInt() and 0xFF, b[14].toInt() and 0xFF, b[15].toInt() and 0xFF)) {
                    return true
                }
            }
            val isUla = (b[0].toInt() and 0xFE) == 0xFC
            if (isUla) return true
        }
        return addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
    }

    private fun isBlockedIpv4Bytes(b0: Int, b1: Int, b2: Int, b3: Int): Boolean {
        if (b0 == 0 || b0 == 10 || b0 == 127) return true
        if (b0 == 100 && (b1 and 0xC0) == 64) return true // 100.64.0.0/10 CGNAT
        if (b0 == 169 && b1 == 254) return true // link-local / cloud metadata
        if (b0 == 172 && b1 in 16..31) return true // RFC1918
        if (b0 == 192 && b1 == 168) return true // RFC1918
        if (b0 >= 224) return true // multicast + reserved
        return false
    }

    fun sha256(bytes: ByteArray): String = try {
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { "" }

    fun sha256Short(s: String): String = sha256(s.toByteArray(Charsets.UTF_8)).take(16)

    fun mapStr(m: Map<*, *>?, k: String, def: String = ""): String =
        when (val v = m?.get(k)) {
            null -> def
            is String -> v
            else -> v.toString()
        }

    fun mapBool(m: Map<*, *>?, k: String, def: Boolean = false): Boolean =
        when (val v = m?.get(k)) {
            is Boolean -> v
            is String -> v.equals("true", true) || v == "1"
            is Number -> v.toInt() != 0
            else -> def
        }

    fun mapInt(m: Map<*, *>?, k: String, def: Int = 0): Int =
        when (val v = m?.get(k)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: def
            else -> def
        }

    /** Recursive-descent arithmetic evaluator for the `calc` tool (depth-bounded, standard unary `-2^2 = -4`). */
    fun evalCalc(expr: String): Result<Double> {
        val s = expr.replace(" ", "").replace(",", "")
        if (s.isBlank()) return Result.failure(IllegalArgumentException("empty expression"))
        if (s.length > 2048) return Result.failure(IllegalArgumentException("expression too long"))
        var pos = 0
        var depth = 0
        val maxDepth = 64
        fun peek(): Char? = if (pos < s.length) s[pos] else null

        lateinit var parseExpr: () -> Double
        fun parseFactor(): Double {
            if (++depth > maxDepth) throw IllegalArgumentException("expression nesting exceeds $maxDepth")
            try {
                var sign = 1.0
                while (peek() == '+' || peek() == '-') {
                    if (peek() == '-') sign = -sign
                    pos++
                }
                val c = peek() ?: throw IllegalArgumentException("unexpected end")
                val v = if (c == '(') {
                    pos++
                    val inner = parseExpr()
                    if (peek() != ')') throw IllegalArgumentException("missing ')'")
                    pos++
                    inner
                } else {
                    val start = pos
                    while (pos < s.length && (s[pos] in '0'..'9' || s[pos] == '.')) pos++
                    if (pos == start) throw IllegalArgumentException("bad token '${s[pos]}'")
                    var n = s.substring(start, pos).toDoubleOrNull()
                        ?: throw IllegalArgumentException("bad number")
                    if (peek() == '%') { pos++; n /= 100.0 }
                    n
                }
                val powered = if (peek() == '^') {
                    pos++
                    v.pow(parseFactor())
                } else v
                return sign * powered
            } finally {
                depth--
            }
        }

        fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                when (peek()) {
                    '*' -> { pos++; x *= parseFactor() }
                    '/' -> {
                        pos++
                        val d = parseFactor()
                        if (d == 0.0) throw ArithmeticException("division by zero")
                        x /= d
                    }
                    '%' -> {
                        pos++
                        val d = parseFactor()
                        if (d == 0.0) throw ArithmeticException("modulo by zero")
                        x %= d
                    }
                    else -> return x
                }
            }
        }

        parseExpr = {
            var x = parseTerm()
            while (true) {
                when (peek()) {
                    '+' -> { pos++; x += parseTerm() }
                    '-' -> { pos++; x -= parseTerm() }
                    else -> break
                }
            }
            x
        }

        return try {
            val ans = parseExpr()
            if (pos != s.length) Result.failure(IllegalArgumentException("trailing '${s.substring(pos)}'"))
            else if (!ans.isFinite()) Result.failure(ArithmeticException("not finite"))
            else Result.success(ans)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Extracts 2-4 concise selectable choice chips when an assistant prompt or `ask_user`
     * offers clear numbered/lettered options (matching Desktop's `extractOptions`).
     */
    fun extractQuickOptions(text: String): List<String> {
        if (text.length > 2000) return emptyList()
        val lines = text.lines().map { it.trim() }
        val out = ArrayList<String>()
        val regex = Regex("^(?:[1-5][.)、]|[-*]\\s*\\[\\s*]|[A-Da-d][.)、])\\s+(.{2,36})$")
        for (l in lines) {
            val m = regex.matchEntire(l) ?: continue
            val clean = m.groupValues[1].replace("**", "").trim()
            if (clean.isNotBlank() && clean !in out) out.add(clean)
            if (out.size >= 4) break
        }
        return if (out.size >= 2) out else emptyList()
    }

    private val VIDEO_URL_RX = Regex(
        """https?://[^\s<>"{}|\\^`\[\]，。！？；：、（）【】《》“”‘’\u4e00-\u9fff]+""",
        RegexOption.IGNORE_CASE
    )
    private val VIDEO_HOST_RX = Regex(
        """(?:youtube\.com|youtu\.be|m\.youtube\.com|bilibili\.com|b23\.tv|m\.bilibili\.com|douyin\.com|v\.douyin\.com|iesdouyin\.com|xiaohongshu\.com|xhslink\.com|tiktok\.com|vm\.tiktok\.com|vt\.tiktok\.com|kuaishou\.com|v\.kuaishou\.com|instagram\.com|instagr\.am|weibo\.com|(?:x|twitter)\.com/[^/]+/status/\d+)""",
        RegexOption.IGNORE_CASE
    )

    fun extractVideoUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        for (m in VIDEO_URL_RX.findAll(text)) {
            val cleaned = m.value.trimEnd('.', ',', ')', ']', '>', '！', '。', '，', '、', ';', '"', '\'')
            if (VIDEO_HOST_RX.containsMatchIn(cleaned)) seen.add(cleaned)
        }
        return seen.toList()
    }

    fun detectVideoPlatform(url: String): String {
        val host = runCatching { java.net.URI(url.trim()).host?.lowercase().orEmpty() }.getOrDefault("")
            .ifBlank { url.trim().lowercase().substringAfter("://").substringBefore('/').substringBefore('?') }
        return when {
            host == "youtube.com" || host.endsWith(".youtube.com") || host == "youtu.be" -> "YouTube"
            host == "bilibili.com" || host.endsWith(".bilibili.com") || host == "b23.tv" -> "Bilibili"
            host == "douyin.com" || host.endsWith(".douyin.com") || host.endsWith(".iesdouyin.com") || host == "iesdouyin.com" -> "Douyin"
            host == "xiaohongshu.com" || host.endsWith(".xiaohongshu.com") || host == "xhslink.com" -> "Xiaohongshu"
            host == "tiktok.com" || host.endsWith(".tiktok.com") -> "TikTok"
            host == "kuaishou.com" || host.endsWith(".kuaishou.com") -> "Kuaishou"
            host == "instagram.com" || host.endsWith(".instagram.com") || host == "instagr.am" -> "Instagram"
            host == "x.com" || host.endsWith(".x.com") || host == "twitter.com" || host.endsWith(".twitter.com") -> "X/Twitter"
            host == "weibo.com" || host.endsWith(".weibo.com") || host == "weibo.cn" -> "Weibo"
            else -> ""
        }
    }
}
