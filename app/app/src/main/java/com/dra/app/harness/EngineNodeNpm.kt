package com.dra.app.harness

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.caoccao.javet.interop.NodeRuntime
import com.caoccao.javet.interop.V8Host
import com.caoccao.javet.interop.V8Runtime
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.EmptyTreeIterator
import top.blmmq.drawork.phone.Pyx
import top.blmmq.drawork.phone.selftestExtras
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Coordinates all embedded local runtimes on Android:
 * 1. CPython 3.13 (`top.blmmq.drawork.phone.Pyx`)
 * 2. Node.js v26 (`com.caoccao.javet:javet-node-android`)
 * 3. JGit (`org.eclipse.jgit`)
 * 4. `/system/bin/sh` + persistent background Jobs (`job_start`/`job_list`/`job_output`/`job_kill`)
 * 5. Whitelisted npm library installer (`install_tool` / `remove_tool`)
 */

internal object EngineNodeNpmHelpers {
        internal fun buildWrappedJsScript(
            code: String,
            modsDir: String,
            wsPath: String,
            textArg: String,
            rowsArg: Any?
        ): String {
            return """
                (() => {
                  globalThis.__draLastJsDone = false;
                  globalThis.__draLastJsOut = '';
                  const __logs = [];
                  const __oldLog = console.log;
                  const __oldWarn = console.warn;
                  const __oldErr = console.error;
                  const __safeStr = (v) => {
                    if (typeof v === 'string') return v;
                    if (v === undefined) return 'undefined';
                    if (v === null) return 'null';
                    if (typeof v === 'bigint') return v.toString() + 'n';
                    if (v instanceof Error) return v.stack || (v.name + ': ' + v.message);
                    if (typeof v === 'function') return '[Function ' + (v.name || 'anonymous') + ']';
                    try {
                      const seen = new WeakSet();
                      return JSON.stringify(v, (k, val) => {
                        if (typeof val === 'bigint') return val.toString() + 'n';
                        if (typeof val === 'object' && val !== null) {
                          if (seen.has(val)) return '[Circular]';
                          seen.add(val);
                        }
                        return val;
                      });
                    } catch (_) {
                      return String(v);
                    }
                  };
                  try {
                    if (typeof module !== 'undefined' && module) {
                      const __mp = module.paths || (module.paths = []);
                      if (!__mp.includes(${JsonCodec.write(modsDir)})) __mp.unshift(${JsonCodec.write(modsDir)});
                    }
                  } catch (_) {}
                  const ws_dir = ${JsonCodec.write(wsPath)};
                  try { if (typeof process !== 'undefined' && process.chdir) process.chdir(ws_dir); } catch (_) {}
                  const text = ${JsonCodec.write(textArg)};
                  const rows = ${JsonCodec.write(rowsArg ?: emptyList<Any>())};
                  console.log = (...a) => __logs.push(a.map(__safeStr).join(' '));
                  console.warn = (...a) => __logs.push('[warn] ' + a.map(__safeStr).join(' '));
                  console.error = (...a) => __logs.push('[err] ' + a.map(__safeStr).join(' '));
                  const __src = ${JsonCodec.write(code)};
                  try { delete globalThis.result; } catch (_) {}
                  const AsyncFunction = Object.getPrototypeOf(async function(){}).constructor;
                  let __fn = null;
                  try {
                    __fn = new AsyncFunction('ws_dir', 'text', 'rows', 'return (\n' + __src + '\n)');
                  } catch (_exprErr) {
                    try {
                      __fn = new AsyncFunction(
                        'ws_dir',
                        'text',
                        'rows',
                        __src + '\n;return (typeof result !== "undefined") ? result : undefined;'
                      );
                    } catch (_blockErr) {
                      console.log = __oldLog; console.warn = __oldWarn; console.error = __oldErr;
                      globalThis.__draLastJsOut = 'ERROR: ' + (_blockErr && (_blockErr.message || String(_blockErr)));
                      globalThis.__draLastJsDone = true;
                      return globalThis.__draLastJsOut;
                    }
                  }
                  Promise.resolve()
                    .then(() => __fn(ws_dir, text, rows))
                    .then((__res) => {
                      if (__res !== undefined) __logs.push(__safeStr(__res));
                      const joined = __logs.join('\n');
                      globalThis.__draLastJsOut = joined.length > 0 ? joined : '(ok)';
                    })
                    .catch((__e) => {
                      const msg = __safeStr(__e);
                      if (__logs.length > 0) {
                        globalThis.__draLastJsOut = 'ERROR: ' + msg + '\n--- Logs ---\n' + __logs.join('\n');
                      } else {
                        globalThis.__draLastJsOut = 'ERROR: ' + msg;
                      }
                    })
                    .finally(() => {
                      console.log = __oldLog; console.warn = __oldWarn; console.error = __oldErr;
                      globalThis.__draLastJsDone = true;
                    });
                  return globalThis.__draLastJsDone ? globalThis.__draLastJsOut : '__DRA_PENDING__';
                })();
            """.trimIndent()
        }

        internal val NPM_TARBALL_PREFIXES = listOf(
            "https://registry.npmjs.org/",
            "https://registry.npmmirror.com/",
            "https://cdn.npmmirror.com/"
        )

        fun isTrustedNpmTarball(url: String): Boolean =
            NPM_TARBALL_PREFIXES.any { url.startsWith(it) }

        fun buildDraInstallExecJs(scriptPath: String, jobJson: String): String =
            "require(${JsonCodec.write(scriptPath)}).install(JSON.parse(${JsonCodec.write(jobJson)}))"

        fun resolveNpmMetaUrls(pkgName: String, wantVer: String = "", preferMirror: Boolean = true): List<String> {
            val clean = pkgName.trim().lowercase()
            val encoded = clean.replace("/", "%2f")
            val trimmedVer = wantVer.trim()
            val exactSemver = Regex("^v?(\\d+\\.\\d+\\.\\d+(?:[-+][A-Za-z0-9._-]+)?)$")
                .find(trimmedVer)?.groupValues?.get(1)
            val isLatestOnly = trimmedVer.isBlank() || trimmedVer.equals("latest", true) || trimmedVer == "*"

            val out = ArrayList<String>(4)
            fun addMirror() {
                if (isLatestOnly) out.add("https://registry.npmmirror.com/$clean/latest")
                else if (exactSemver != null) out.add("https://registry.npmmirror.com/$clean/$exactSemver")
                out.add("https://registry.npmmirror.com/$clean")
            }
            fun addUpstream() {
                if (isLatestOnly) out.add("https://registry.npmjs.org/$encoded/latest")
                else if (exactSemver != null) out.add("https://registry.npmjs.org/$encoded/$exactSemver")
                out.add("https://registry.npmjs.org/$encoded")
            }
            if (preferMirror) {
                addMirror()
                addUpstream()
            } else {
                addUpstream()
                addMirror()
            }
            return out.distinct()
        }

        private fun parseSemverTuple(raw: String): IntArray? {
            val clean = raw.trim().removePrefix("v").substringBefore('-').substringBefore('+')
            val parts = clean.split('.')
            if (parts.isEmpty()) return null
            val nums = IntArray(3)
            for (i in 0..2) {
                val p = parts.getOrNull(i) ?: return if (i > 0) nums else null
                nums[i] = p.toIntOrNull() ?: return null
            }
            return nums
        }

        private fun cmpSemver(a: IntArray, b: IntArray): Int {
            for (i in 0..2) {
                if (a[i] != b[i]) return a[i].compareTo(b[i])
            }
            return 0
        }

        private fun matchesSemverClause(ver: String, clause: String): Boolean {
            val c = clause.trim()
            if (c.isEmpty() || c == "*" || c.equals("x", true) || c.equals("latest", true)) return true
            val isPre = ver.contains('-')
            val v = parseSemverTuple(ver) ?: return ver == c
            if (c.startsWith("^")) {
                if (isPre) return false
                val b = parseSemverTuple(c.drop(1)) ?: return false
                if (cmpSemver(v, b) < 0) return false
                val upper = when {
                    b[0] > 0 -> intArrayOf(b[0] + 1, 0, 0)
                    b[1] > 0 -> intArrayOf(0, b[1] + 1, 0)
                    else -> intArrayOf(0, 0, b[2] + 1)
                }
                return cmpSemver(v, upper) < 0
            }
            if (c.startsWith("~")) {
                if (isPre) return false
                val b = parseSemverTuple(c.drop(1)) ?: return false
                if (cmpSemver(v, b) < 0) return false
                val upper = intArrayOf(b[0], b[1] + 1, 0)
                return cmpSemver(v, upper) < 0
            }
            if (c.startsWith(">=")) {
                val b = parseSemverTuple(c.drop(2)) ?: return false
                return !isPre && cmpSemver(v, b) >= 0
            }
            if (c.startsWith("<=")) {
                val b = parseSemverTuple(c.drop(2)) ?: return false
                return !isPre && cmpSemver(v, b) <= 0
            }
            if (c.startsWith(">")) {
                val b = parseSemverTuple(c.drop(1)) ?: return false
                return !isPre && cmpSemver(v, b) > 0
            }
            if (c.startsWith("<")) {
                val b = parseSemverTuple(c.drop(1)) ?: return false
                return !isPre && cmpSemver(v, b) < 0
            }
            if (c.contains("x", true) || c.endsWith(".*")) {
                val parts = c.lowercase().split('.')
                val p0 = parts.getOrNull(0)?.toIntOrNull() ?: return true
                if (v[0] != p0) return false
                val p1 = parts.getOrNull(1)
                if (p1 == null || p1 == "x" || p1 == "*") return !isPre
                val m1 = p1.toIntOrNull() ?: return true
                return !isPre && v[1] == m1
            }
            val eq = parseSemverTuple(c.removePrefix("=").trim())
            return if (eq != null) cmpSemver(v, eq) == 0 && !isPre else ver == c
        }

        private fun satisfiesSemverRange(ver: String, rangeExpr: String): Boolean {
            val orBranches = rangeExpr.split("||").map { it.trim() }.filter { it.isNotEmpty() }
            if (orBranches.isEmpty()) return true
            return orBranches.any { rawBranch ->
                val normalized = rawBranch.replace(Regex("([<>]=?|=|~|\\^)\\s+"), "$1")
                val tokens = normalized.split(Regex("\\s+")).filter { it.isNotEmpty() }
                tokens.all { tok -> matchesSemverClause(ver, tok) }
            }
        }

        fun extractNpmVersionObject(doc: Map<*, *>, wantVer: String = ""): Pair<String, Map<*, *>>? {
            val versions = doc["versions"] as? Map<*, *>
            val req = wantVer.trim().removePrefix("v")
            if (versions == null) {
                val singleVer = HarnessCore.mapStr(doc, "version")
                val hasDist = doc["dist"] is Map<*, *>
                if (singleVer.isNotBlank() && hasDist) {
                    if (req.isBlank() || req.equals("latest", true) || req == "*" || satisfiesSemverRange(singleVer, req)) {
                        return singleVer to doc
                    }
                }
                return null
            }
            val distTags = doc["dist-tags"] as? Map<*, *>
            val latestTag = HarnessCore.mapStr(distTags, "latest")
            if (req.isBlank() || req.equals("latest", true) || req == "*") {
                val hit = (versions[latestTag] as? Map<*, *>)
                    ?: versions.entries.lastOrNull { it.value is Map<*, *> }?.value as? Map<*, *>
                val verStr = latestTag.ifBlank { hit?.let { HarnessCore.mapStr(it, "version") }.orEmpty() }
                return if (hit != null && verStr.isNotBlank()) verStr to hit else null
            }
            distTags?.get(req)?.toString()?.let { tagVer ->
                (versions[tagVer] as? Map<*, *>)?.let { return tagVer to it }
            }
            (versions[req] as? Map<*, *>)?.let { return req to it }
            if (latestTag.isNotBlank() && satisfiesSemverRange(latestTag, req)) {
                (versions[latestTag] as? Map<*, *>)?.let { return latestTag to it }
            }
            val matching = versions.entries.mapNotNull { (k, v) ->
                val verKey = k?.toString().orEmpty()
                val obj = v as? Map<*, *> ?: return@mapNotNull null
                val tuple = parseSemverTuple(verKey) ?: return@mapNotNull null
                if (!satisfiesSemverRange(verKey, req)) return@mapNotNull null
                Triple(verKey, tuple, obj)
            }.sortedWith { a, b -> cmpSemver(b.second, a.second) }
            val best = matching.firstOrNull() ?: return null
            return best.first to best.third
        }

}


    private fun newNodeExecutor(): ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(null, r, "drawork-node", 4L * 1024 * 1024).apply { isDaemon = true }
    }

    private val v8Lock = Any()

    internal fun EngineRuntimes.resetNodeExecutor() = synchronized(v8Lock) {
        val oldRt = v8Rt
        val oldPool = nodePool
        v8Rt = null
        nodeStarted = false
        runCatching { oldRt?.terminateExecution() }
        runCatching {
            oldPool.submit { runCatching { oldRt?.close() } }
            oldPool.shutdown()
            if (!oldPool.awaitTermination(1500, TimeUnit.MILLISECONDS)) {
                oldPool.shutdownNow()
            }
        }
        nodePool = newNodeExecutor()
    }

internal fun EngineRuntimes.nodeAvailableShallowImpl(): Boolean = is64Bit() && findLibInternal(EngineRuntimes.NODE_SO) != null

internal fun EngineRuntimes.prepareJavet() {
        val vm = System.getProperty("java.vm.name") ?: ""
        if (vm == "Dalvik") {
            System.setProperty("javet.lib.loading.type", "system")
        }
    }

internal fun EngineRuntimes.ensureNode(): Boolean = synchronized(v8Lock) {
        if (nodeStarted && v8Rt != null) return true
        if (!is64Bit()) return false
        prepareJavet()
        return try {
            val rt = nodePool.submit(Callable<V8Runtime> {
                V8Host.getNodeInstance().createV8Runtime<V8Runtime>().also { created ->
                    // Enable eval / new Function / AsyncFunction in Node.js V8 context.
                    runCatching { created.allowEval(true) }
                }
            }).get(15_000L, TimeUnit.MILLISECONDS)
            v8Rt = rt
            nodeStarted = true
            true
        } catch (_: Throwable) {
            resetNodeExecutor()
            false
        }
    }

internal fun EngineRuntimes.runJsEvalImpl(code: String): String = synchronized(v8Lock) {
        if (!ensureNode()) return "ERROR: Node.js (Javet) runtime unavailable on this ABI."
        val timeoutMs = EngineRuntimes.activeScriptTimeoutMs.coerceIn(5_000L, 180_000L)
        val fut = try {
            nodePool.submit(Callable<String> {
                val r = v8Rt ?: return@Callable "ERROR: isolate missing"
                r.getExecutor(code).executeObject<Any?>()?.toString() ?: "undefined"
            })
        } catch (e: Exception) {
            return "ERROR: ${e.message ?: e.javaClass.simpleName}"
        }
        return try {
            fut.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            fut.cancel(true)
            resetNodeExecutor()
            "ERROR: JavaScript timed out after ${timeoutMs / 1000}s (isolate recycled)"
        } catch (e: Exception) {
            val msg = e.cause?.message ?: e.message ?: e.javaClass.simpleName
            if (msg.contains("V8", true) && msg.contains("closed", true)) resetNodeExecutor()
            "ERROR: $msg"
        }
    }

internal fun EngineRuntimes.runJsImpl(args: Map<String, Any?>): ToolOutput = synchronized(v8Lock) {
        val code = HarnessCore.mapStr(args, "code")
        if (code.isBlank()) return ToolOutput(false, "run_js empty code", "Error: 'code' is required.")
        if (!ensureNode()) return ToolOutput(false, "run_js unavailable", "ERROR: Node.js (Javet) runtime unavailable on this ABI.")
        ws.pullSafToMirrorIfNeeded()
        val t0 = System.currentTimeMillis()
        val modsDir = nodeModulesDir().absolutePath
        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val wsPath = wsDir.absolutePath
        val beforeSnap = snapshotDirForChangeTracking(wsDir)
        val wrapped = EngineNodeNpmHelpers.buildWrappedJsScript(
            code = code,
            modsDir = modsDir,
            wsPath = wsPath,
            textArg = HarnessCore.mapStr(args, "text"),
            rowsArg = args["rows"] ?: emptyList<Any>()
        )
        val timeoutMs = EngineRuntimes.activeScriptTimeoutMs.coerceIn(5_000L, 180_000L)
        val out = try {
            val fut = nodePool.submit(Callable<String> {
                val r = v8Rt ?: return@Callable "ERROR: isolate missing"
                runCatching { r.allowEval(true) }
                val initial = r.getExecutor(wrapped).executeString() ?: ""
                if (initial != "__DRA_PENDING__") return@Callable initial
                // Pump Node.js microtasks / timers / promises until async wrapper completes.
                (r as? NodeRuntime)?.await()
                val done = runCatching { r.getExecutor("globalThis.__draLastJsDone === true").executeBoolean() }.getOrDefault(false)
                if (done) {
                    r.getExecutor("String(globalThis.__draLastJsOut || '')").executeString() ?: "(ok)"
                } else {
                    "ERROR: Async JavaScript promise did not settle."
                }
            })
            fut.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            resetNodeExecutor()
            "ERROR: run_js timed out after ${timeoutMs / 1000}s (V8 isolate reset)"
        } catch (e: Exception) {
            "ERROR: ${e.cause?.message ?: e.message ?: e.javaClass.simpleName}"
        }
        recordTrackedDirMutations(wsDir, beforeSnap, t0)
        ws.syncMirrorToSafSince(t0)
        val mirrored = ws.syncDeliverablesToPublicSince(t0)
        return if (out.startsWith("ERROR:")) ToolOutput(false, "run_js error", out)
        else {
            val suffix = if (mirrored.isNotEmpty()) "\n[已同步公开下载目录: ${mirrored.joinToString(", ")}]" else ""
            ToolOutput(true, "run_js finished", "$out$suffix")
        }
    }

    // ── JGit (pure JVM, confined to active workspace) ─────────────────────────

internal fun EngineRuntimes.toolsRootImpl(): File = File(ctx.filesDir, "tools").apply { if (!isDirectory) mkdirs() }
internal fun EngineRuntimes.nodeModulesDirImpl(): File = File(toolsRoot(), "node_modules").apply { if (!isDirectory) mkdirs() }
internal fun EngineRuntimes.registryFile(): File = File(toolsRoot(), "registry.json")

internal fun EngineRuntimes.listInstalledPackagesImpl(): List<Map<String, Any?>> {
        val f = registryFile()
        if (!f.isFile) return emptyList()
        return JsonCodec.parseList(f.readText()).mapNotNull { it as? Map<*, *> }.map { m ->
            m.entries.associate { (k, v) -> k.toString() to v }
        }
    }

internal fun EngineRuntimes.installToolImpl(args: Map<String, Any?>): ToolOutput = installTool(args) { _, _, _ -> }

internal fun EngineRuntimes.installToolImpl(
        args: Map<String, Any?>,
        onProgress: (phase: String, progress: Float, note: String) -> Unit
    ): ToolOutput {
        val rawName = HarnessCore.mapStr(args, "pkg").ifEmpty { HarnessCore.mapStr(args, "name") }
        val wantVer = HarnessCore.mapStr(args, "version")
        val clean = rawName.trim().lowercase()
        if (!Regex("^@?[a-z0-9._-]+(?:/[a-z0-9._-]+)?$").matches(clean) || clean.contains("..")) {
            return ToolOutput(false, "包名不合法：$rawName", "Error: invalid npm package name '$rawName'.")
        }

        val scriptFile = File(ctx.filesDir, "node/drawork-install.js").apply {
            parentFile?.mkdirs()
            ctx.assets.open(EngineRuntimes.ASSET_INSTALL_JS).use { i -> outputStream().use { o -> i.copyTo(o) } }
        }
        val nmRoot = nodeModulesDir().apply { mkdirs() }
        val metaHeaders = mapOf("Accept" to "application/vnd.npm.install-v1+json, application/json")
        val preferMirror = PhoneHttp.resolveProxyConfig() == null

        data class NpmResolvedPkg(
            val name: String,
            val version: String,
            val tarball: String,
            val integrity: String,
            val shasum: String,
            val deps: Map<String, String>
        )

        fun fetchNpmVersion(pkg: String, reqVer: String): Pair<NpmResolvedPkg?, String> {
            val urls = EngineNodeNpmHelpers.resolveNpmMetaUrls(pkg, reqVer, preferMirror)
            var lastErr = "network unreachable"
            for (u in urls) {
                val resp = PhoneHttp.call(
                    rawUrl = u,
                    extraHeaders = metaHeaders,
                    maxBytes = 20_000_000L,
                    connectTimeoutMs = 12_000,
                    readTimeoutMs = 25_000
                )
                if (!resp.ok) {
                    lastErr = "HTTP ${resp.code} ${resp.err}".trim()
                    continue
                }
                val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
                if (doc == null) {
                    lastErr = "invalid JSON from $u"
                    continue
                }
                val resolved = EngineNodeNpmHelpers.extractNpmVersionObject(doc, reqVer)
                if (resolved == null) {
                    lastErr = "version '$reqVer' not found in $u"
                    continue
                }
                val (ver, one) = resolved
                val dist = one["dist"] as? Map<*, *>
                if (dist == null) {
                    lastErr = "missing dist for $pkg@$ver"
                    continue
                }
                val tarball = HarnessCore.mapStr(dist, "tarball")
                if (!EngineNodeNpmHelpers.isTrustedNpmTarball(tarball)) {
                    lastErr = "untrusted tarball: $tarball"
                    continue
                }
                val deps = LinkedHashMap<String, String>()
                val pkgNameRx = Regex("^@?[a-z0-9._-]+(?:/[a-z0-9._-]+)?$")
                (one["dependencies"] as? Map<*, *>)?.forEach { (k, v) ->
                    val dk = k?.toString()?.trim()?.lowercase().orEmpty()
                    val dv = v?.toString()?.trim().orEmpty()
                    if (dk.isNotBlank() && dv.isNotBlank() && pkgNameRx.matches(dk) && !dk.contains("..")) {
                        deps[dk] = dv
                    }
                }
                val safeVer = ver.replace(Regex("[^A-Za-z0-9._+-]"), "_").take(64).ifBlank { "0.0.0" }
                return NpmResolvedPkg(
                    name = pkg,
                    version = safeVer,
                    tarball = tarball,
                    integrity = HarnessCore.mapStr(dist, "integrity"),
                    shasum = HarnessCore.mapStr(dist, "shasum"),
                    deps = deps
                ) to ""
            }
            return null to lastErr
        }

        fun unpackResolvedPkg(item: NpmResolvedPkg, verifyRequire: Boolean): Pair<Boolean, String> {
            val pkgNameRx = Regex("^@?[a-z0-9._-]+(?:/[a-z0-9._-]+)?$")
            if (!pkgNameRx.matches(item.name) || item.name.contains("..") || item.version.contains("..") || item.version.contains('/')) {
                return false to "拒绝非法包名/版本号：${item.name}@${item.version}"
            }
            if (item.integrity.isBlank() && item.shasum.isBlank()) {
                return false to "拒绝安装缺少 integrity/shasum 校验值的包：${item.name}@${item.version}"
            }
            val tgzResp = PhoneHttp.call(
                rawUrl = item.tarball,
                maxBytes = 32_000_000L,
                connectTimeoutMs = 15_000,
                readTimeoutMs = 45_000
            )
            if (!tgzResp.ok || tgzResp.bytes.isEmpty() || tgzResp.truncated) {
                return false to "下载 ${item.name}@${item.version} 失败或被截断：HTTP ${tgzResp.code} ${tgzResp.err}".trim()
            }
            val safeFileName = "${item.name.replace('/', '_')}-${item.version.replace(Regex("[^A-Za-z0-9._+-]"), "_")}.tgz"
            val incoming = File(toolsRoot(), "incoming/$safeFileName").apply {
                parentFile?.mkdirs()
                writeBytes(tgzResp.bytes)
            }
            val jobJson = JsonCodec.write(
                linkedMapOf(
                    "tarball" to incoming.absolutePath,
                    "dest" to nmRoot.absolutePath,
                    "pkg" to item.name,
                    "version" to item.version,
                    "integrity" to item.integrity,
                    "shasum" to item.shasum,
                    "lib" to true,
                    "verifyRequire" to verifyRequire,
                    "entry" to ""
                )
            )
            val resStr = runJsEval(EngineNodeNpmHelpers.buildDraInstallExecJs(scriptFile.absolutePath, jobJson))
            runCatching { incoming.delete() }
            val resMap = JsonCodec.parseOrNull(resStr) as? Map<*, *>
            if (resMap == null || !HarnessCore.mapBool(resMap, "ok", false)) {
                val err = resMap?.let { HarnessCore.mapStr(it, "error") }?.ifBlank { resStr } ?: resStr
                return false to "解包 ${item.name}@${item.version} 失败：$err"
            }
            return true to HarnessCore.mapStr(resMap, "entry")
        }

        onProgress("resolve", 0.14f, "正在解析 $clean 版本与依赖…")
        val (rootPkg, rootErr) = fetchNpmVersion(clean, wantVer)
        if (rootPkg == null) {
            val msg = "解析 $clean 失败：$rootErr"
            onProgress("error", 0f, msg)
            return ToolOutput(false, msg, "Failed fetching npm metadata for $clean: $rootErr")
        }

        // Resolve transitive pure-JS dependencies in BFS order so libraries like tesseract.js load completely.
        val resolvedOrder = ArrayList<NpmResolvedPkg>()
        val queuedNames = HashSet<String>().apply { add(rootPkg.name) }
        val queue = ArrayDeque<Pair<String, String>>()
        rootPkg.deps.forEach { (k, v) -> if (queuedNames.add(k)) queue.addLast(k to v) }

        val maxDeps = 48
        while (queue.isNotEmpty() && resolvedOrder.size < maxDeps) {
            val (depName, depRange) = queue.removeFirst()
            val depPkgJson = File(nmRoot, "$depName/package.json")
            if (depPkgJson.isFile) continue
            onProgress(
                "resolve",
                (0.18f + 0.16f * (resolvedOrder.size.coerceAtMost(10) / 10f)).coerceAtMost(0.35f),
                "正在解析依赖 $depName ($depRange)…"
            )
            val (depResolved, depErr) = fetchNpmVersion(depName, depRange)
            if (depResolved == null) {
                val msg = "依赖 $depName 解析失败：$depErr"
                onProgress("error", 0f, msg)
                return ToolOutput(false, msg, "Failed resolving dependency $depName@$depRange: $depErr")
            }
            resolvedOrder.add(depResolved)
            depResolved.deps.forEach { (subK, subV) ->
                if (queuedNames.add(subK) && resolvedOrder.size + queue.size < maxDeps) {
                    queue.addLast(subK to subV)
                }
            }
        }

        val totalSteps = resolvedOrder.size + 1
        resolvedOrder.forEachIndexed { idx, dep ->
            val pct = 0.36f + 0.46f * ((idx + 1).toFloat() / totalSteps.toFloat())
            onProgress("download", pct, "正在安装依赖 (${idx + 1}/$totalSteps)：${dep.name}@${dep.version}")
            val (ok, err) = unpackResolvedPkg(dep, verifyRequire = false)
            if (!ok) {
                onProgress("error", 0f, err)
                return ToolOutput(false, err, err)
            }
        }

        onProgress("extract", 0.86f, "正在安装并校验主模块 ${rootPkg.name}@${rootPkg.version}…")
        val (rootOk, rootResultOrErr) = unpackResolvedPkg(rootPkg, verifyRequire = true)
        if (!rootOk) {
            onProgress("error", 0f, rootResultOrErr)
            return ToolOutput(false, rootResultOrErr, rootResultOrErr)
        }

        val rootDir = File(nmRoot, clean)
        val list = listInstalledPackages().filter { it["pkg"] != clean }.toMutableList()
        list.add(linkedMapOf("pkg" to clean, "version" to rootPkg.version, "installedAt" to System.currentTimeMillis()))
        registryFile().writeText(JsonCodec.write(list))
        onProgress("done", 1f, "已安装 ${rootPkg.name}@${rootPkg.version}")
        return ToolOutput(
            true,
            "已安装 ${rootPkg.name}@${rootPkg.version}",
            "Installed pure JS library ${rootPkg.name}@${rootPkg.version} into ${rootDir.absolutePath} (deps=${resolvedOrder.size}, entry=$rootResultOrErr)."
        )
    }

    private val npmPkgRx = Regex("""^(@[a-z0-9._-]+/)?[a-z0-9._-]+$""")

internal fun EngineRuntimes.isValidNpmPkgNameImpl(pkg: String): Boolean {
        if (pkg.isBlank() || pkg.contains("..") || pkg.contains("\\") || pkg.startsWith(".")) return false
        return npmPkgRx.matches(pkg)
    }

internal fun EngineRuntimes.removeToolImpl(args: Map<String, Any?>): ToolOutput {
        val pkg = HarnessCore.mapStr(args, "pkg").ifEmpty { HarnessCore.mapStr(args, "name") }.trim().lowercase()
        if (!isValidNpmPkgName(pkg)) {
            return ToolOutput(false, "remove_tool invalid pkg", "Error: invalid package name '$pkg'.")
        }
        val target = HarnessCore.inside(nodeModulesDir(), pkg)
            ?: return ToolOutput(false, "remove_tool blocked", "Error: package path escapes node_modules.")
        target.deleteRecursively()
        val list = listInstalledPackages().filter { it["pkg"] != pkg }
        registryFile().writeText(JsonCodec.write(list))
        return ToolOutput(true, "removed $pkg", "Removed $pkg from local node_modules.")
    }

    // ── Live Diagnostics & Self-Check ─────────────────────────────────────────
