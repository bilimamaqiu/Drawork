package com.dra.app.harness

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.GZIPInputStream

/**
 * Streaming digest-verified installers and pure-JVM `.tar.gz` member extraction
 * for [OfficialBackendEngine] (Codex, DeepSeek DSH, Antigravity `agy`).
 */
internal object OfficialBackendInstallers {
    /** Pure JVM streaming .tar.gz extractor for extracting a specific member without heavy RAM usage. */
    fun extractTarGzMembers(
        tgzFile: File,
        targetSuffixes: Map<String, File>
    ): List<String> {
        val extracted = ArrayList<String>()
        GZIPInputStream(BufferedInputStream(FileInputStream(tgzFile), 32768)).use { gz ->
            val header = ByteArray(512)
            val skipBuf = ByteArray(32768)
            var longName: String? = null
            while (true) {
                val readHdr = readFullyCount(gz, header)
                if (readHdr < 512) break
                if (header.all { it == 0.toByte() }) break
                val rawName = parseTarAscii(header, 0, 100)
                val prefix = parseTarAscii(header, 345, 155)
                val fullName = longName?.also { longName = null }
                    ?: if (prefix.isNotBlank()) "$prefix/$rawName" else rawName
                val size = parseTarOctal(header, 124, 12)
                val typeFlag = header[156].toInt().toChar()

                if (typeFlag == 'L') {
                    val len = size.toInt().coerceIn(0, 8192)
                    val nameBytes = ByteArray(len)
                    if (readFullyCount(gz, nameBytes) < len) throw java.io.EOFException("Truncated tar GNU long name")
                    val excess = size - len.toLong()
                    if (excess > 0L) skipFullyCount(gz, excess, skipBuf)
                    longName = String(nameBytes, Charsets.UTF_8).trimEnd('\u0000', '\n', '\r')
                    val pad = ((512 - (size % 512)) % 512).toInt()
                    if (pad > 0) skipFullyCount(gz, pad.toLong(), skipBuf)
                    continue
                }
                if (typeFlag == 'x') {
                    val len = size.toInt().coerceIn(0, 32768)
                    val paxBytes = ByteArray(len)
                    if (readFullyCount(gz, paxBytes) < len) throw java.io.EOFException("Truncated tar PAX header")
                    val excess = size - len.toLong()
                    if (excess > 0L) skipFullyCount(gz, excess, skipBuf)
                    var pos = 0
                    while (pos < paxBytes.size) {
                        var sp = pos
                        while (sp < paxBytes.size && paxBytes[sp] != ' '.code.toByte()) sp++
                        if (sp <= pos || sp >= paxBytes.size) break
                        val recLen = String(paxBytes, pos, sp - pos, Charsets.US_ASCII).trim().toIntOrNull() ?: break
                        if (recLen <= 0) break
                        val nextPos = (pos + recLen).coerceAtMost(paxBytes.size)
                        if (sp + 1 < nextPos) {
                            val kv = String(paxBytes, sp + 1, nextPos - (sp + 1), Charsets.UTF_8).trimEnd('\n', '\r')
                            val eq = kv.indexOf('=')
                            if (eq > 0 && kv.substring(0, eq) == "path") {
                                val v = kv.substring(eq + 1)
                                if (v.isNotBlank()) longName = v
                            }
                        }
                        if (nextPos <= pos) break
                        pos = nextPos
                    }
                    val pad = ((512 - (size % 512)) % 512).toInt()
                    if (pad > 0) skipFullyCount(gz, pad.toLong(), skipBuf)
                    continue
                }

                val match = if (typeFlag == '0' || typeFlag == '\u0000') {
                    targetSuffixes.entries.firstOrNull { (suf, _) ->
                        fullName == suf || fullName.endsWith("/$suf")
                    }
                } else null

                if (match != null && size > 0L) {
                    val dest = match.value
                    dest.parentFile?.mkdirs()
                    FileOutputStream(dest).use { fos ->
                        var rem = size
                        while (rem > 0L) {
                            val chunk = gz.read(skipBuf, 0, minOf(rem, skipBuf.size.toLong()).toInt())
                            if (chunk <= 0) throw java.io.EOFException("Truncated tar member: $fullName")
                            fos.write(skipBuf, 0, chunk)
                            rem -= chunk
                        }
                    }
                    extracted += fullName
                } else if (size > 0L) {
                    skipFullyCount(gz, size, skipBuf)
                }
                val pad = ((512 - (size % 512)) % 512).toInt()
                if (pad > 0) skipFullyCount(gz, pad.toLong(), skipBuf)
            }
        }
        return extracted
    }

    private fun readFullyCount(inp: java.io.InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = inp.read(buf, off, buf.size - off)
            if (n <= 0) break
            off += n
        }
        return off
    }

    private fun skipFullyCount(inp: java.io.InputStream, bytes: Long, scratch: ByteArray) {
        var rem = bytes
        while (rem > 0L) {
            val n = inp.read(scratch, 0, minOf(rem, scratch.size.toLong()).toInt())
            if (n <= 0) break
            rem -= n
        }
    }

    private fun parseTarAscii(hdr: ByteArray, off: Int, len: Int): String {
        var end = off
        val max = (off + len).coerceAtMost(hdr.size)
        while (end < max && hdr[end] != 0.toByte()) end++
        return String(hdr, off, end - off, Charsets.UTF_8).trim()
    }

    private fun parseTarOctal(hdr: ByteArray, off: Int, len: Int): Long {
        val s = parseTarAscii(hdr, off, len).trim()
        if (s.isBlank()) return 0L
        return s.toLongOrNull(8) ?: 0L
    }

    fun installOfficialCodex(
        engine: OfficialBackendEngine,
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val existing = engine.detectCodexBinPath(true)
        if (existing.isNotBlank()) {
            return Result.success(engine.refreshCodexAccountAndModels())
        }
        val lx = engine.linuxRef
        if (lx != null && lx.isArm64Device() && lx.quickStatus(includeDiskUsage = false).prootAvailable) {
            val res = lx.installBackendInLinux(OfficialBackendId.CODEX) { f, m -> onProgress("linux_codex", f, m) }
            if (res.isSuccess) {
                engine.clearResolvedBinCache(OfficialBackendId.CODEX)
                val verLabel = res.getOrNull().orEmpty()
                engine.updateState(OfficialBackendId.CODEX) { cur ->
                    cur.copy(
                        installed = true,
                        version = verLabel.ifBlank { "codex-cli ${PinnedBackendLock.CODEX_VERSION}" },
                        binOrPkgPath = engine.detectLinuxGuestBin(OfficialBackendId.CODEX).ifBlank { "linux:/usr/local/bin/codex" },
                        lastError = ""
                    )
                }
                onProgress("done", 1.0f, "Official Codex ready ($verLabel)")
                return Result.success(engine.refreshCodexAccountAndModels())
            }
            val errMsg = res.exceptionOrNull()?.message ?: "Codex Linux CLI install failed"
            engine.updateState(OfficialBackendId.CODEX) { it.copy(lastError = errMsg) }
            return Result.failure(IllegalStateException(errMsg))
        }
        if (!engine.isAnyShellRunnerReady()) {
            return Result.failure(IllegalStateException("Codex CLI needs Debian PRoot, Full Edition, Wireless ADB, or Shizuku active."))
        }
        val cacheDir = engine.cacheRootDir()
        val tgzTmp = File(cacheDir, "codex_official.tgz")
        val binTmp = File(cacheDir, "codex_bin_extracted")
        val cmhTmp = File(cacheDir, "codex_cmh_extracted")
        return try {
            onProgress("download", 0.18f, "Downloading & verifying @openai/codex@${PinnedBackendLock.CODEX_VERSION}…")
            val urls = listOf(PinnedBackendLock.CODEX_CN_TARBALL, PinnedBackendLock.CODEX_TARBALL)
            var downloaded = false
            var lastErr: Throwable? = null
            for (u in urls) {
                try {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = u,
                        dest = tgzTmp,
                        expectedSriSha512 = PinnedBackendLock.CODEX_INTEGRITY,
                        maxBytes = 180_000_000L
                    ) { got, tot ->
                        val p = if (tot > 0) (got.toFloat() / tot).coerceIn(0f, 1f) else 0.5f
                        onProgress("download", 0.18f + p * 0.48f, "Downloading Codex (${"%.1f".format(got / 1048576.0)} MB)…")
                    }
                    downloaded = true
                    break
                } catch (t: Throwable) {
                    lastErr = t
                }
            }
            if (!downloaded) {
                return Result.failure(lastErr ?: IllegalStateException("Could not download verified @openai/codex tarball."))
            }

            onProgress("extract", 0.70f, "Extracting Codex CLI & code-mode host…")
            val got = extractTarGzMembers(
                tgzTmp,
                mapOf(
                    "vendor/aarch64-unknown-linux-musl/bin/codex" to binTmp,
                    "vendor/aarch64-unknown-linux-musl/bin/codex-code-mode-host" to cmhTmp
                )
            )
            if (got.isEmpty() || !binTmp.isFile || binTmp.length() < 1_000_000L) {
                return Result.failure(IllegalStateException("Codex binary missing inside npm archive"))
            }

            onProgress("stage", 0.85f, "Staging official Codex binaries…")
            val (ok, detail) = engine.stageBinaryAcrossRunners(OfficialBackendEngine.CODEX_BIN_REL, binTmp)
            if (!ok) return Result.failure(IllegalStateException("Failed staging Codex binary: $detail"))
            if (cmhTmp.isFile && cmhTmp.length() > 1_000_000L) {
                engine.stageBinaryAcrossRunners("codex/bin/codex-code-mode-host", cmhTmp)
            }

            val stagedPath = "${PhoneUseUserService.BACKEND_ROOT_DIR}/${OfficialBackendEngine.CODEX_BIN_REL}"
            val (rc, verOut) = engine.runCommandAcrossRunners(listOf(stagedPath, "--version"), timeoutSec = 15)
            if (rc != 0) {
                return Result.failure(IllegalStateException("Codex self-test failed (rc=$rc): $verOut"))
            }
            val verLabel = verOut.trim().lines().lastOrNull { it.contains("codex", true) }?.trim().orEmpty()
            engine.updateState(OfficialBackendId.CODEX) { cur ->
                cur.copy(
                    installed = true,
                    version = verLabel.ifBlank { "codex-cli ${PinnedBackendLock.CODEX_VERSION}" },
                    binOrPkgPath = stagedPath,
                    lastError = ""
                )
            }
            onProgress("done", 1.0f, "Official Codex ready ($verLabel)")
            Result.success(engine.refreshCodexAccountAndModels())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tgzTmp.delete() }
            runCatching { binTmp.delete() }
            runCatching { cmhTmp.delete() }
        }
    }

    fun installOfficialAntigravity(
        engine: OfficialBackendEngine,
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val existing = engine.detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so", true)
        if (existing.isNotBlank()) {
            return Result.success(engine.refreshAntigravityAccountAndModels())
        }
        val lx = engine.linuxRef
        if (lx != null && lx.isArm64Device() && lx.quickStatus(includeDiskUsage = false).prootAvailable) {
            val res = lx.installBackendInLinux(OfficialBackendId.ANTIGRAVITY) { f, m -> onProgress("linux_agy", f, m) }
            if (res.isSuccess) {
                engine.clearResolvedBinCache(OfficialBackendId.ANTIGRAVITY)
                val parsedVer = res.getOrNull().orEmpty().ifBlank { PinnedBackendLock.AGY_VERSION }
                engine.updateState(OfficialBackendId.ANTIGRAVITY) { cur ->
                    cur.copy(
                        installed = true,
                        version = parsedVer,
                        binOrPkgPath = engine.detectLinuxGuestBin(OfficialBackendId.ANTIGRAVITY).ifBlank { "linux:/usr/local/bin/agy" },
                        lastError = ""
                    )
                }
                onProgress("done", 1.0f, "Antigravity $parsedVer ready")
                return Result.success(engine.refreshAntigravityAccountAndModels())
            }
            val errMsg = res.exceptionOrNull()?.message ?: "Antigravity Linux CLI install failed"
            engine.updateState(OfficialBackendId.ANTIGRAVITY) { it.copy(lastError = errMsg) }
            return Result.failure(IllegalStateException(errMsg))
        }
        if (!engine.isAnyShellRunnerReady()) {
            return Result.failure(IllegalStateException("Antigravity CLI needs Debian PRoot, Full Edition, Wireless ADB, or Shizuku active."))
        }
        val cacheDir = engine.cacheRootDir()
        val tgzTmp = File(cacheDir, "agy_android.tar.gz")
        val binTmp = File(cacheDir, "agy_bin_extracted")
        return try {
            onProgress("download", 0.20f, "Downloading & verifying Antigravity ${PinnedBackendLock.AGY_VERSION}…")
            LinuxContainerArchives.downloadStreamingVerified(
                urlStr = PinnedBackendLock.AGY_TARBALL,
                dest = tgzTmp,
                expectedSha512Hex = PinnedBackendLock.AGY_SHA512,
                maxBytes = 200_000_000L
            ) { got, tot ->
                val p = if (tot > 0) (got.toFloat() / tot).coerceIn(0f, 1f) else 0.5f
                onProgress("download", 0.20f + p * 0.46f, "Downloading Antigravity (${"%.1f".format(got / 1048576.0)} MB)…")
            }
            onProgress("extract", 0.70f, "Extracting Antigravity ARM64 binary…")
            val got = extractTarGzMembers(tgzTmp, mapOf("antigravity" to binTmp))
            if (got.isEmpty() || !binTmp.isFile || binTmp.length() < 1_000_000L) {
                return Result.failure(IllegalStateException("antigravity binary missing in tarball"))
            }
            onProgress("stage", 0.85f, "Staging Antigravity binary…")
            val (ok, detail) = engine.stageBinaryAcrossRunners(OfficialBackendEngine.AGY_BIN_REL, binTmp)
            if (!ok) return Result.failure(IllegalStateException("Stage failed: $detail"))
            val stagedPath = "${PhoneUseUserService.BACKEND_ROOT_DIR}/${OfficialBackendEngine.AGY_BIN_REL}"
            val (rc, verOut) = engine.runCommandAcrossRunners(listOf(stagedPath, "--version"), env = engine.agyEnv(), timeoutSec = 15)
            if (rc != 0) {
                return Result.failure(IllegalStateException("Antigravity self-test failed (rc=$rc): ${OfficialBackendModels.stripAnsi(verOut).take(220)}"))
            }
            val parsedVer = OfficialBackendModels.stripAnsi(verOut).lines().lastOrNull { it.contains(".") }?.trim().orEmpty()
                .ifBlank { PinnedBackendLock.AGY_VERSION }
            engine.updateState(OfficialBackendId.ANTIGRAVITY) { cur ->
                cur.copy(
                    installed = true,
                    version = parsedVer,
                    binOrPkgPath = stagedPath,
                    lastError = ""
                )
            }
            onProgress("done", 1.0f, "Antigravity $parsedVer ready")
            Result.success(engine.refreshAntigravityAccountAndModels())
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tgzTmp.delete() }
            runCatching { binTmp.delete() }
        }
    }

    fun installOfficialDsh(
        engine: OfficialBackendEngine,
        onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }
    ): Result<BackendClientState> {
        val lx = engine.linuxRef
        if (lx != null && lx.isArm64Device()) {
            val res = lx.installBackendInLinux(OfficialBackendId.DSH) { f, m -> onProgress("linux_dsh", f, m) }
            if (res.isSuccess) {
                engine.updateState(OfficialBackendId.DSH) { cur ->
                    cur.copy(
                        installed = true,
                        version = PinnedBackendLock.DSH_VERSION,
                        binOrPkgPath = "linux:/usr/local/bin/dsh",
                        lastError = ""
                    )
                }
                return Result.success(engine.refreshDshAccountAndModels())
            }
            val errMsg = res.exceptionOrNull()?.message ?: "DSH Linux CLI install failed"
            engine.updateState(OfficialBackendId.DSH) { it.copy(lastError = errMsg) }
            return Result.failure(IllegalStateException(errMsg))
        }
        return Result.failure(IllegalStateException("Official @deepseek-ai/dsh CLI requires an arm64-v8a device with Debian PRoot."))
    }
}
