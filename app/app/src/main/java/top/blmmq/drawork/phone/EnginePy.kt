package top.blmmq.drawork.phone

import java.io.File

/**
 * JNI bridge to bundled CPython 3.13 (`libdraworkpy.so` + `libpython3.13.so`).
 * Package/class name MUST stay `top.blmmq.drawork.phone.Pyx` because the compiled
 * native symbol names inside `libdraworkpy.so` bind to this exact class path.
 */
class Pyx(
    private val bridgeLib: File,
    private val pythonLib: File?,
    private val stdlibZip: File,
    private val extDir: File?,
    private val programName: String = "drawork-phone",
    private val extraSearchPath: String? = null
) {
    @Volatile private var started = false
    @Volatile private var lastError: String? = null

    companion object {
        val ABIS = setOf("arm64-v8a", "x86_64")

        fun supported(arch: String = System.getProperty("os.arch") ?: ""): Boolean {
            val a = arch.lowercase()
            return a.contains("aarch64") || a.contains("arm64") || a.contains("x86_64") || a.contains("amd64")
        }

        fun unpackStdlibDir(zip: File, toDir: File): Boolean {
            val probe = File(toDir, "encodings/__init__.py")
            val marker = File(toDir, ".unpack_ok_${zip.length()}")
            if (probe.isFile && probe.length() > 0L && marker.isFile) return true
            return try {
                if (!toDir.isDirectory) toDir.mkdirs()
                val baseCanon = toDir.canonicalFile
                var n = 0
                java.util.zip.ZipInputStream(zip.inputStream().buffered()).use { zin ->
                    while (true) {
                        val e = zin.nextEntry ?: break
                        if (e.isDirectory) continue
                        val name = e.name
                        if (name.isEmpty() || name.startsWith("/") || name.contains('\\') || name.contains('\u0000')) {
                            zin.closeEntry()
                            continue
                        }
                        val out = File(baseCanon, name).canonicalFile
                        if (!out.path.startsWith(baseCanon.path + File.separator)) {
                            zin.closeEntry()
                            continue
                        }
                        val parent = out.parentFile
                        if (parent != null && !parent.isDirectory) parent.mkdirs()
                        out.outputStream().use { o -> zin.copyTo(o) }
                        n++
                        zin.closeEntry()
                    }
                }
                val ok = n > 0 && probe.isFile && probe.length() > 0L
                if (ok) runCatching { marker.writeText("ok") }
                ok
            } catch (_: Exception) {
                false
            }
        }
    }

    private external fun nativeLoad(libPath: String?): String
    private external fun nativeInit(stdlibZip: String?, extDir: String?, cwd: String?): String
    private external fun nativeVersion(): String
    external fun nativeEval(expr: String): String
    external fun nativeExec(code: String): String
    private external fun nativeFinalize()

    private fun searchDirs(): String? {
        val parts = listOfNotNull(
            extDir?.absolutePath?.takeIf { it.isNotEmpty() },
            extraSearchPath?.takeIf { it.isNotEmpty() }
        )
        return parts.joinToString(File.pathSeparator).takeIf { it.isNotEmpty() }
    }

    @Synchronized
    fun start(): Boolean {
        if (started) return true
        try {
            System.load(bridgeLib.absolutePath)
        } catch (e: Throwable) {
            lastError = "libdraworkpy load failed: ${e.message ?: e.javaClass.simpleName}"
            return false
        }
        val lr = try { nativeLoad(pythonLib?.absolutePath) } catch (e: Throwable) { "EX:${e.message}" }
        if (lr != "OK") {
            lastError = "nativeLoad: $lr"
            return false
        }
        val ir = try {
            nativeInit(stdlibZip.absolutePath, searchDirs(), programName)
        } catch (e: Throwable) {
            "EX:${e.message}"
        }
        if (ir != "OK") {
            lastError = "nativeInit: $ir"
            return false
        }
        started = true
        return true
    }

    fun eval(expr: String): String =
        if (!started) "ERROR: interpreter not started (${lastError ?: "start() not called"})"
        else try { nativeEval(expr) } catch (e: Throwable) { "ERROR: eval: ${e.message ?: e.javaClass.simpleName}" }

    fun exec(code: String): String =
        if (!started) "ERROR: interpreter not started (${lastError ?: "start() not called"})"
        else try { nativeExec(code) } catch (e: Throwable) { "ERROR: exec: ${e.message ?: e.javaClass.simpleName}" }

    fun version(): String = if (started) try { nativeVersion() } catch (_: Throwable) { "" } else ""

    fun error(): String? = lastError

    @Synchronized
    fun stop() {
        if (!started) return
        try {
            nativeFinalize()
        } catch (e: Throwable) {
            com.dra.app.harness.DraLog.w("EnginePy", "nativeFinalize failed during shutdown", e)
        }
        started = false
    }
}

fun Pyx.selftest(stdlibZipName: String = "stdlib.zip"): Map<String, String> {
    exec("import sys, json, hashlib, statistics, decimal, zipfile\n")
    return linkedMapOf(
        "sys.version" to eval("sys.version"),
        "1+1" to eval("1+1"),
        "2**64" to eval("2 ** 64"),
        "sys.platform" to eval("sys.platform"),
        "print+json" to exec("print(json.dumps({'a': [1,2,3], 'b': 'cn'}, ensure_ascii=False))"),
        "json.__file__" to eval("json.__file__"),
        "from-shipped-zip" to eval("'${stdlibZipName}' in json.__file__"),
        "zero-div" to exec("1/0\n"),
        "alive-after-error" to eval("'alive'")
    )
}

fun Pyx.selftestExtras(): Map<String, String> {
    val out = linkedMapOf<String, String>()
    out["PRINT_SYS_VERSION"] = exec("import sys\nprint(sys.version)\n")
    for (m in listOf(
        "encodings", "codecs", "json", "zipfile", "statistics", "random",
        "unicodedata", "_json", "zlib", "hashlib", "decimal", "datetime", "_socket", "ssl", "sqlite3"
    )) {
        val r = exec("import $m\n").trim()
        out["IMPORT:$m"] = if (r.isEmpty()) "ok" else r.lineSequence().lastOrNull().orEmpty().take(160)
    }
    out["EXEC_LOOP"] = exec("s = 0\nfor i in range(1001):\n    s += i\nprint(s)\n")
    return out
}
