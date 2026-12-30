package com.dra.app.harness

import android.system.Os
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

/**
 * Pure-JVM archive extraction, streaming digest-verified downloads, process-tree termination,
 * and DSH WebView ES2024 compatibility polyfill for [LinuxContainerEngine].
 */
internal object LinuxContainerArchives {
    private const val MAX_TAR_ENTRIES = 120_000
    private const val MAX_TAR_TOTAL_BYTES = 1_800_000_000L // 1.8 GB safety ceiling

    fun isSymlink(f: File): Boolean = runCatching {
        val st = Os.lstat(f.absolutePath)
        (st.st_mode and 0xF000) == 0xA000
    }.getOrDefault(false)

    fun createSymlinkForce(target: String, linkFile: File) {
        linkFile.parentFile?.mkdirs()
        val alreadyMatches = runCatching { Os.readlink(linkFile.absolutePath) == target }.getOrDefault(false)
        if (alreadyMatches) return
        val tmpLink = File(linkFile.parentFile, ".${linkFile.name}.tmp.${Thread.currentThread().id}.${System.nanoTime()}")
        val replacedAtomically = runCatching {
            runCatching { tmpLink.delete() }
            Os.symlink(target, tmpLink.absolutePath)
            Os.rename(tmpLink.absolutePath, linkFile.absolutePath)
            true
        }.getOrDefault(false)
        if (!replacedAtomically) {
            runCatching { tmpLink.delete() }
            runCatching { if (linkFile.exists() || isSymlink(linkFile)) linkFile.delete() }
            runCatching { Os.symlink(target, linkFile.absolutePath) }
        }
    }

    /**
     * Copies a directory tree while preserving symlinks (without dereferencing guest-absolute
     * symlinks) and skipping unreadable special entries safely.
     */
    fun copyTreePreservingSymlinks(src: File, dst: File) {
        if (isSymlink(src)) {
            val target = runCatching { Os.readlink(src.absolutePath) }.getOrNull() ?: return
            createSymlinkForce(target, dst)
            return
        }
        if (src.isDirectory) {
            if (isSymlink(dst)) dst.delete()
            dst.mkdirs()
            src.listFiles()?.forEach { child ->
                runCatching { copyTreePreservingSymlinks(child, File(dst, child.name)) }
            }
            return
        }
        if (src.isFile) {
            dst.parentFile?.mkdirs()
            if (isSymlink(dst)) dst.delete()
            src.copyTo(dst, overwrite = true)
            if (src.canExecute()) dst.setExecutable(true, false)
        }
    }

    /**
     * Collects and terminates all descendant PIDs of [proc] within our app UID before forcibly
     * killing the launcher process itself, preventing orphaned PRoot/CLI subtrees.
     */
    fun killProcessTree(proc: Process) {
        val rootPid = runCatching {
            val f = proc.javaClass.getDeclaredField("pid").apply { isAccessible = true }
            (f.get(proc) as? Number)?.toInt() ?: -1
        }.getOrDefault(-1)
        if (rootPid > 1) {
            runCatching {
                val childrenByParent = HashMap<Int, MutableList<Int>>()
                File("/proc").listFiles()?.forEach { dir ->
                    val pid = dir.name.toIntOrNull() ?: return@forEach
                    val stat = runCatching { File(dir, "stat").readText(Charsets.UTF_8) }.getOrNull() ?: return@forEach
                    val rp = stat.lastIndexOf(')')
                    if (rp <= 0 || rp + 2 >= stat.length) return@forEach
                    val parts = stat.substring(rp + 2).trim().split(' ')
                    val ppid = parts.getOrNull(1)?.toIntOrNull() ?: return@forEach
                    childrenByParent.getOrPut(ppid) { ArrayList() }.add(pid)
                }
                val toKill = ArrayList<Int>()
                val queue = ArrayDeque<Int>()
                queue.add(rootPid)
                while (queue.isNotEmpty()) {
                    val cur = queue.removeFirst()
                    childrenByParent[cur]?.forEach { child ->
                        toKill.add(child)
                        queue.add(child)
                    }
                }
                toKill.asReversed().forEach { pid ->
                    runCatching { android.os.Process.killProcess(pid) }
                }
            }
        }
        runCatching { proc.destroy() }
        runCatching {
            if (!proc.waitFor(350, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly()
            }
        }
    }

    fun computeDirSizeMb(dir: File): Int {
        if (!dir.exists()) return 0
        var total = 0L
        fun walk(f: File, depth: Int) {
            if (depth > 24 || isSymlink(f)) return
            if (f.isFile) {
                total += f.length()
            } else if (f.isDirectory) {
                f.listFiles()?.forEach { walk(it, depth + 1) }
            }
        }
        runCatching { walk(dir, 0) }
        return ((total + 524_288L) / 1_048_576L).toInt()
    }

    /**
     * Streaming HTTPS download to `<dest>.part` with per-hop SSRF/scheme validation, optional
     * SHA-256 / SRI SHA-512 verification, max-byte cap, guaranteed disconnect, and atomic rename.
     */
    fun downloadStreamingVerified(
        urlStr: String,
        dest: File,
        expectedSha256Hex: String = "",
        expectedSha512Hex: String = "",
        expectedSriSha512: String = "",
        maxBytes: Long = 350_000_000L,
        allowLoopbackForTest: Boolean = false,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, "${dest.name}.part")
        runCatching { part.delete() }

        var curUrl = HarnessCore.safeUrlWithPolicy(urlStr, allowPrivateLan = allowLoopbackForTest, requireHttpsForPublic = true)
            ?: throw IllegalStateException("Blocked or invalid download URL: $urlStr")
        val visited = HashSet<String>().apply { add(curUrl) }

        var finalConn: HttpURLConnection? = null
        try {
            var hop = 0
            while (true) {
                val conn = PhoneHttp.openConnection(curUrl).apply {
                    connectTimeout = 20_000
                    readTimeout = 120_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "Drawork/${runCatching { com.dra.app.BuildConfig.VERSION_NAME }.getOrDefault("1.0.3")} (Android)")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")?.trim().orEmpty()
                    conn.disconnect()
                    if (loc.isBlank() || ++hop > 8) {
                        throw IllegalStateException("Too many redirects downloading $urlStr")
                    }
                    val resolved = URI(curUrl).resolve(loc).toString()
                    curUrl = HarnessCore.safeUrlWithPolicy(resolved, allowPrivateLan = allowLoopbackForTest, requireHttpsForPublic = true)
                        ?: throw IllegalStateException("Blocked redirect target: $resolved")
                    if (!visited.add(curUrl)) {
                        throw IllegalStateException("Redirect loop downloading $urlStr")
                    }
                    continue
                }
                if (code !in 200..299) {
                    conn.disconnect()
                    throw IllegalStateException("Download HTTP $code for $curUrl")
                }
                finalConn = conn
                break
            }

            val conn = finalConn!!
            val total = conn.contentLengthLong
            if (total > maxBytes) {
                throw IllegalStateException("Download exceeds max allowed size (${total / 1_048_576L} MB > ${maxBytes / 1_048_576L} MB)")
            }
            val sha256 = if (expectedSha256Hex.isNotBlank()) MessageDigest.getInstance("SHA-256") else null
            val sha512 = if (expectedSha512Hex.isNotBlank() || expectedSriSha512.isNotBlank()) MessageDigest.getInstance("SHA-512") else null

            var done = 0L
            var lastReport = 0L
            BufferedInputStream(conn.inputStream, 65536).use { inp ->
                BufferedOutputStream(FileOutputStream(part), 65536).use { out ->
                    val buf = ByteArray(32768)
                    while (true) {
                        val n = inp.read(buf)
                        if (n <= 0) break
                        done += n
                        if (done > maxBytes) {
                            throw IllegalStateException("Downloaded payload exceeded max size cap ($maxBytes bytes)")
                        }
                        out.write(buf, 0, n)
                        sha256?.update(buf, 0, n)
                        sha512?.update(buf, 0, n)
                        val now = System.currentTimeMillis()
                        if (now - lastReport >= 200L) {
                            lastReport = now
                            onProgress(done, total)
                        }
                    }
                    out.flush()
                }
            }
            if (done <= 0L) {
                throw IllegalStateException("Downloaded 0 bytes from $curUrl")
            }
            if (total > 0L && done != total) {
                throw IllegalStateException("Truncated download: got $done of $total bytes from $curUrl")
            }
            if (sha256 != null) {
                val actualHex = sha256.digest().joinToString("") { "%02x".format(it) }
                if (!actualHex.equals(expectedSha256Hex.trim(), ignoreCase = true)) {
                    throw SecurityException("SHA-256 mismatch for ${dest.name}: got $actualHex, expected $expectedSha256Hex")
                }
            }
            if (sha512 != null) {
                val digest = sha512.digest()
                if (expectedSha512Hex.isNotBlank()) {
                    val actualHex = digest.joinToString("") { "%02x".format(it) }
                    if (!actualHex.equals(expectedSha512Hex.trim(), ignoreCase = true)) {
                        throw SecurityException("SHA-512 mismatch for ${dest.name}")
                    }
                }
                if (expectedSriSha512.isNotBlank()) {
                    val actualSri = "sha512-" + Base64.getEncoder().encodeToString(digest)
                    if (actualSri != expectedSriSha512.trim()) {
                        throw SecurityException("SRI sha512 mismatch for ${dest.name}: got $actualSri")
                    }
                }
            }
            onProgress(done, total)
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
        } catch (t: Throwable) {
            runCatching { part.delete() }
            throw t
        } finally {
            runCatching { finalConn?.disconnect() }
        }
    }

    /**
     * Checks whether a tar symlink target stays strictly inside the guest rootfs without escaping
     * into host directories. Guest-absolute symlinks (e.g. `/usr/lib/...`) are resolved relative to
     * [destRoot] since PRoot chroots the guest to [destRoot].
     */
    internal fun isSafeGuestSymlinkTarget(destRoot: File, linkFile: File, rawTarget: String): Boolean {
        val target = rawTarget.trim()
        if (target.isEmpty() || target.contains('\u0000')) return false
        val rootNorm = destRoot.toPath().toAbsolutePath().normalize()
        val linkParent = linkFile.toPath().toAbsolutePath().normalize().parent ?: rootNorm
        if (!linkParent.startsWith(rootNorm)) return false
        val resolved = if (target.startsWith("/")) {
            rootNorm.resolve(target.trimStart('/')).normalize()
        } else {
            linkParent.resolve(target).normalize()
        }
        return resolved.startsWith(rootNorm)
    }

    /**
     * Pure-JVM streaming POSIX/GNU tar extractor with strict canonical containment (no lexical
     * bypass), deferred symlink & hardlink creation, entry/byte limits, and symlink escape checks.
     */
    internal fun unpackTarStream(
        tarStream: InputStream,
        destRoot: File,
        stripComponents: Int = 0,
        onFileCount: (Int) -> Unit = {}
    ) {
        destRoot.mkdirs()
        val canonicalRoot = destRoot.canonicalPath
        val header = ByteArray(512)
        val scratch = ByteArray(65536)
        var longName: String? = null
        var longLink: String? = null
        var fileCount = 0
        var totalEntries = 0
        var totalBytes = 0L
        val pendingSymlinks = ArrayList<Pair<String, File>>()
        val pendingHardLinks = ArrayList<Pair<File, File>>()

        while (true) {
            if (readFully(tarStream, header) < 512) break
            if (header.all { it == 0.toByte() }) break
            if (++totalEntries > MAX_TAR_ENTRIES) {
                throw SecurityException("Tar archive exceeds max entry limit ($MAX_TAR_ENTRIES)")
            }
            val rawName = parseTarStr(header, 0, 100)
            val mode = parseTarOctal(header, 100, 8).toInt()
            val size = parseTarOctal(header, 124, 12)
            val typeFlag = header[156].toInt().toChar()
            val rawLink = parseTarStr(header, 157, 100)
            val prefix = parseTarStr(header, 345, 155)

            if (typeFlag == 'L' || typeFlag == 'K') {
                val len = size.toInt().coerceIn(0, 16384)
                val b = ByteArray(len)
                if (readFully(tarStream, b) < len) throw java.io.EOFException("Truncated tar GNU long header")
                val excess = size - len.toLong()
                if (excess > 0L) skipFully(tarStream, excess, scratch)
                val s = String(b, Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                if (typeFlag == 'L') longName = s else longLink = s
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }
            if (typeFlag == 'x') {
                val len = size.toInt().coerceIn(0, 32768)
                val b = ByteArray(len)
                if (readFully(tarStream, b) < len) throw java.io.EOFException("Truncated tar PAX header")
                val excess = size - len.toLong()
                if (excess > 0L) skipFully(tarStream, excess, scratch)
                var pos = 0
                while (pos < b.size) {
                    var sp = pos
                    while (sp < b.size && b[sp] != ' '.code.toByte()) sp++
                    if (sp <= pos || sp >= b.size) break
                    val recLen = String(b, pos, sp - pos, Charsets.US_ASCII).trim().toIntOrNull() ?: break
                    if (recLen <= 0) break
                    val nextPos = (pos + recLen).coerceAtMost(b.size)
                    val kvStart = sp + 1
                    if (kvStart < nextPos) {
                        val kv = String(b, kvStart, nextPos - kvStart, Charsets.UTF_8).trimEnd('\n', '\r')
                        val eq = kv.indexOf('=')
                        if (eq > 0) {
                            val k = kv.substring(0, eq)
                            val v = kv.substring(eq + 1)
                            if (k == "path" && v.isNotBlank()) longName = v
                            else if (k == "linkpath" && v.isNotBlank()) longLink = v
                        }
                    }
                    if (nextPos <= pos) break
                    pos = nextPos
                }
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }

            var fullName = longName?.also { longName = null }
                ?: if (prefix.isNotBlank()) "$prefix/$rawName" else rawName
            val linkTarget = longLink?.also { longLink = null } ?: rawLink

            fullName = fullName.replace('\\', '/').removePrefix("./").trimStart('/')
            val rawSegments = fullName.split('/').filter { it.isNotEmpty() }
            if (rawSegments.any { it == ".." || it.contains('\u0000') }) {
                if (size > 0L) skipFully(tarStream, size, scratch)
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }
            if (stripComponents > 0) {
                if (rawSegments.size <= stripComponents) {
                    if (size > 0L) skipFully(tarStream, size, scratch)
                    val pad = ((512 - (size % 512)) % 512)
                    if (pad > 0) skipFully(tarStream, pad, scratch)
                    continue
                }
                fullName = rawSegments.drop(stripComponents).joinToString("/")
            } else {
                fullName = rawSegments.joinToString("/")
            }

            val skipEntry = fullName.isBlank() ||
                fullName.startsWith("dev/") ||
                typeFlag == 'x' || typeFlag == 'g' || typeFlag == 'c' || typeFlag == 'b' || typeFlag == '6'

            if (skipEntry) {
                if (size > 0L) skipFully(tarStream, size, scratch)
                val pad = ((512 - (size % 512)) % 512)
                if (pad > 0) skipFully(tarStream, pad, scratch)
                continue
            }

            val outFile = File(destRoot, fullName)
            val parentCanon = runCatching { outFile.parentFile?.canonicalPath }.getOrNull()
            val insideRoot = parentCanon != null &&
                (parentCanon == canonicalRoot || parentCanon.startsWith(canonicalRoot + File.separator))

            if (insideRoot) {
                when (typeFlag) {
                    '5' -> {
                        if (!isSymlink(outFile)) outFile.mkdirs()
                    }
                    '2' -> {
                        if (isSafeGuestSymlinkTarget(destRoot, outFile, linkTarget)) {
                            pendingSymlinks += (linkTarget to outFile)
                        }
                    }
                    '1' -> {
                        val cleanLink = linkTarget.replace('\\', '/').removePrefix("./").trimStart('/')
                        val lSegs = cleanLink.split('/').filter { it.isNotEmpty() }
                        if (lSegs.none { it == ".." }) {
                            val strippedLink = if (stripComponents > 0) lSegs.drop(stripComponents).joinToString("/") else lSegs.joinToString("/")
                            if (strippedLink.isNotBlank()) {
                                val targetFile = File(destRoot, strippedLink)
                                pendingHardLinks += (targetFile to outFile)
                            }
                        }
                    }
                    '0', '\u0000' -> {
                        totalBytes += size.coerceAtLeast(0L)
                        if (totalBytes > MAX_TAR_TOTAL_BYTES) {
                            throw SecurityException("Tar archive exceeds max extracted byte limit")
                        }
                        outFile.parentFile?.mkdirs()
                        if (isSymlink(outFile)) outFile.delete()
                        FileOutputStream(outFile).use { fos ->
                            var rem = size
                            while (rem > 0L) {
                                val chunk = tarStream.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
                                if (chunk <= 0) throw java.io.EOFException("Truncated tar entry: $fullName ($rem bytes remaining)")
                                fos.write(scratch, 0, chunk)
                                rem -= chunk
                            }
                        }
                        if ((mode and 0x49) != 0) outFile.setExecutable(true, false)
                        fileCount++
                        onFileCount(fileCount)
                    }
                    else -> {
                        if (size > 0L) skipFully(tarStream, size, scratch)
                    }
                }
            } else if (size > 0L) {
                skipFully(tarStream, size, scratch)
            }
            val pad = ((512 - (size % 512)) % 512)
            if (pad > 0) skipFully(tarStream, pad, scratch)
        }

        // Create validated symlinks AFTER regular files to prevent symlink-assisted write escapes.
        val canonicalRootFile = File(canonicalRoot)
        for ((target, link) in pendingSymlinks) {
            if (!isSafeGuestSymlinkTarget(destRoot, link, target)) continue
            // Reject creating a symlink when any ancestor directory inside destRoot is already a symlink (prevents chained symlink escapes)
            var parentDir = link.parentFile
            var hasSymlinkParent = false
            while (parentDir != null && parentDir.path != destRoot.path && parentDir.path.startsWith(destRoot.path)) {
                if (isSymlink(parentDir)) {
                    hasSymlinkParent = true
                    break
                }
                parentDir = parentDir.parentFile
            }
            if (hasSymlinkParent) continue
            runCatching {
                link.parentFile?.mkdirs()
                val parentCanon = link.parentFile?.canonicalFile
                if (parentCanon != null && (parentCanon.path == canonicalRootFile.path || parentCanon.path.startsWith(canonicalRootFile.path + File.separator))) {
                    createSymlinkForce(target, link)
                    if (!target.startsWith("/")) {
                        val real = runCatching { link.canonicalFile }.getOrNull()
                        if (real != null && real.path != canonicalRootFile.path && !real.path.startsWith(canonicalRootFile.path + File.separator)) {
                            link.delete()
                        }
                    }
                }
            }
        }
        for ((target, link) in pendingHardLinks) {
            val targetCanon = runCatching { target.canonicalPath }.getOrNull() ?: continue
            val linkParentCanon = runCatching { link.parentFile?.canonicalPath }.getOrNull() ?: continue
            val targetInside = targetCanon == canonicalRoot || targetCanon.startsWith(canonicalRoot + File.separator)
            val linkInside = linkParentCanon == canonicalRoot || linkParentCanon.startsWith(canonicalRoot + File.separator)
            if (targetInside && linkInside && target.isFile && !isSymlink(link)) {
                link.parentFile?.mkdirs()
                runCatching { Os.link(target.absolutePath, link.absolutePath) }.onFailure {
                    if (!isSymlink(link)) {
                        runCatching { target.copyTo(link, overwrite = true); if (target.canExecute()) link.setExecutable(true, false) }
                    }
                }
            }
        }
    }

    private fun readFully(inp: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n <= 0) break
            off += n
        }
        return off
    }

    private fun skipFully(inp: InputStream, bytes: Long, scratch: ByteArray) {
        var rem = bytes
        while (rem > 0L) {
            val n = inp.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
            if (n <= 0) break
            rem -= n
        }
    }

    private fun parseTarStr(hdr: ByteArray, off: Int, len: Int): String {
        var end = off
        val max = (off + len).coerceAtMost(hdr.size)
        while (end < max && hdr[end] != 0.toByte()) end++
        return String(hdr, off, end - off, Charsets.UTF_8).trim()
    }

    private fun parseTarOctal(hdr: ByteArray, off: Int, len: Int): Long {
        val s = parseTarStr(hdr, off, len).trim()
        return if (s.isBlank()) 0L else (s.toLongOrNull(8) ?: 0L)
    }

    const val DSH_ES2024_COMPAT_JS = """
(function(){
  if (typeof Promise !== 'undefined' && !Promise.withResolvers) {
    Promise.withResolvers = function() {
      var resolve, reject;
      var promise = new Promise(function(res, rej) { resolve = res; reject = rej; });
      return { promise: promise, resolve: resolve, reject: reject };
    };
  }
  if (typeof AbortSignal !== 'undefined' && !AbortSignal.any) {
    AbortSignal.any = function(signals) {
      var ctrl = new AbortController();
      var list = Array.from(signals || []);
      for (var i = 0; i < list.length; i++) {
        var s = list[i];
        if (!s) continue;
        if (s.aborted) { ctrl.abort(s.reason); return ctrl.signal; }
        (function(sig){
          sig.addEventListener('abort', function(){ if (!ctrl.signal.aborted) ctrl.abort(sig.reason); }, { once: true });
        })(s);
      }
      return ctrl.signal;
    };
  }
  if (typeof AbortSignal !== 'undefined' && !AbortSignal.timeout) {
    AbortSignal.timeout = function(ms) {
      var ctrl = new AbortController();
      setTimeout(function(){ ctrl.abort(new DOMException('TimeoutError', 'TimeoutError')); }, ms);
      return ctrl.signal;
    };
  }
  if (typeof Object.groupBy !== 'function') {
    Object.groupBy = function(items, fn) {
      var out = Object.create(null);
      var idx = 0;
      for (var item of items) { var k = fn(item, idx++); if (!out[k]) out[k] = []; out[k].push(item); }
      return out;
    };
  }
  if (!Array.prototype.toSorted) { Array.prototype.toSorted = function(cmp) { return this.slice().sort(cmp); }; }
  if (!Array.prototype.toReversed) { Array.prototype.toReversed = function() { return this.slice().reverse(); }; }
  if (!Array.prototype.findLast) { Array.prototype.findLast = function(fn, t) { for (var i = this.length - 1; i >= 0; i--) { if (fn.call(t, this[i], i, this)) return this[i]; } }; }
  if (!Array.prototype.findLastIndex) { Array.prototype.findLastIndex = function(fn, t) { for (var i = this.length - 1; i >= 0; i--) { if (fn.call(t, this[i], i, this)) return i; } return -1; }; }
  if (typeof Set !== 'undefined' && !Set.prototype.union) {
    Set.prototype.union = function(o) { var r = new Set(this); o.forEach(function(v){ r.add(v); }); return r; };
  }
  if (typeof window !== 'undefined' && window.DraBridge && typeof window.DraBridge.openPopupUrl === 'function') {
    var __draOrigOpen = window.open ? window.open.bind(window) : null;
    var __draDispatchPopup = function(u) {
      var s = u == null ? '' : String(u).trim();
      if (!s || s === 'about:blank') return;
      try { window.DraBridge.openPopupUrl(s); } catch (e) { if (__draOrigOpen) __draOrigOpen(s, '_blank'); }
    };
    window.open = function(url, target, features) {
      var u = url == null ? '' : String(url).trim();
      var proxy = {
        closed: false,
        opener: null,
        focus: function() {},
        close: function() { this.closed = true; },
        location: {
          _href: u,
          get href() { return this._href; },
          set href(v) { this._href = String(v || ''); __draDispatchPopup(this._href); },
          replace: function(v) { this._href = String(v || ''); __draDispatchPopup(this._href); },
          assign: function(v) { this._href = String(v || ''); __draDispatchPopup(this._href); }
        }
      };
      if (u && u !== 'about:blank') {
        __draDispatchPopup(u);
      }
      return proxy;
    };
  }
})();
"""
}
