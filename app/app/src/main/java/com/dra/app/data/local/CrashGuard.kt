package com.dra.app.data.local

import android.content.Context
import android.os.Build
import com.dra.app.harness.HarnessCore
import com.dra.app.harness.JsonCodec
import com.dra.app.harness.TurnsLedger
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CrashSnapshot(
    val id: String,
    val ts: Long,
    val versionName: String,
    val versionCode: Long,
    val device: String,
    val androidRelease: String,
    val threadName: String,
    val exceptionSummary: String,
    val stackTrace: String
)

/**
 * Uncaught exception guard that persists the crash stack trace to `<filesDir>/crash/last_crash.json`
 * so the next app launch surfaces an interactive Crash Recovery & Diagnostic Bundle dialog.
 */
object CrashGuard {
    private const val DIR_NAME = "crash"
    private const val LAST_FILE = "last_crash.json"
    private const val HISTORY_FILE = "crash_history.json"
    @Volatile
    private var installed = false

    fun install(ctx: Context) {
        if (installed) return
        installed = true
        val appCtx = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { recordCrash(appCtx, thread, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }

    internal fun formatSnapshot(
        versionName: String,
        versionCode: Long,
        device: String,
        androidRelease: String,
        threadName: String,
        throwable: Throwable,
        ts: Long = System.currentTimeMillis()
    ): CrashSnapshot {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val trace = sw.toString().take(12_000)
        val summary = "${throwable.javaClass.simpleName}: ${throwable.message.orEmpty().take(240)}".trimEnd(':', ' ')
        return CrashSnapshot(
            id = "crash_${ts.toString(36)}",
            ts = ts,
            versionName = versionName,
            versionCode = versionCode,
            device = device,
            androidRelease = androidRelease,
            threadName = threadName,
            exceptionSummary = summary,
            stackTrace = trace
        )
    }

    private fun recordCrash(ctx: Context, thread: Thread, throwable: Throwable) {
        val pkgInfo = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val vName = pkgInfo?.versionName.orEmpty().ifBlank { "unknown" }
        val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pkgInfo?.longVersionCode ?: 0L
        } else {
            @Suppress("DEPRECATION")
            pkgInfo?.versionCode?.toLong() ?: 0L
        }
        val device = "${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})".trim()
        val rawSnap = formatSnapshot(
            versionName = vName,
            versionCode = vCode,
            device = device,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            threadName = thread.name,
            throwable = throwable
        )
        val snap = rawSnap.copy(
            exceptionSummary = sanitizeDiagnosticText(rawSnap.exceptionSummary),
            stackTrace = sanitizeDiagnosticText(rawSnap.stackTrace)
        )
        val dir = File(ctx.filesDir, DIR_NAME).apply { mkdirs() }
        val map = toMap(snap)
        File(dir, LAST_FILE).writeText(JsonCodec.write(map), Charsets.UTF_8)

        val histFile = File(dir, HISTORY_FILE)
        val existing = if (histFile.isFile) {
            JsonCodec.parseList(runCatching { histFile.readText() }.getOrDefault("[]"))
                .mapNotNull { it as? Map<*, *> }
                .takeLast(4)
        } else emptyList()
        histFile.writeText(JsonCodec.write(existing + listOf(map)), Charsets.UTF_8)
    }

    fun loadPendingCrash(ctx: Context): CrashSnapshot? {
        val f = File(File(ctx.filesDir, DIR_NAME), LAST_FILE)
        if (!f.isFile) return null
        val m = JsonCodec.parseMap(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("{}"))
        val trace = HarnessCore.mapStr(m, "stackTrace")
        if (trace.isBlank()) return null
        return fromMap(m)
    }

    fun dismissPendingCrash(ctx: Context) {
        runCatching { File(File(ctx.filesDir, DIR_NAME), LAST_FILE).delete() }
    }

    fun recentCrashes(ctx: Context): List<CrashSnapshot> {
        val f = File(File(ctx.filesDir, DIR_NAME), HISTORY_FILE)
        if (!f.isFile) return emptyList()
        return JsonCodec.parseList(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("[]"))
            .mapNotNull { (it as? Map<*, *>)?.let(::fromMap) }
            .reversed()
    }

    private val SECRET_KEY_RX = Regex("""\b(sk-(?:ant-|proj-)?[A-Za-z0-9_-]{12,}|AIza[A-Za-z0-9_-]{20,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|glpat-[A-Za-z0-9_-]{16,}|xox[baprs]-[A-Za-z0-9-]{16,}|AKIA[0-9A-Z]{16})\b""")
    private val JWT_RX = Regex("""\beyJ[A-Za-z0-9_-]{8,}\.eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\b""")
    private val BEARER_RX = Regex("""(?i)(Bearer|Basic)\s+[A-Za-z0-9._~+/=-]{10,}""")
    private val HEADER_SECRET_RX = Regex("""(?i)(x-dsh-auth-token|x-api-key|api[_-]?key|authorization|cookie|token|secret|password)\s*[:=]\s*['"]?[A-Za-z0-9._~+/=-]{8,}['"]?""")
    private val QUERY_SECRET_RX = Regex("""(?i)([?&](?:token|key|api_key|access_token|secret|auth)=)[^&\s"'<>]+""")
    private val PRIVATE_DATA_PATH_RX = Regex("""(?:/data/(?:user/\d+|data)/|/storage/emulated/\d+/|/sdcard/)[^\s:)\]]+""")

    fun sanitizeDiagnosticText(raw: String): String = raw
        .replace(SECRET_KEY_RX, "[REDACTED_KEY]")
        .replace(JWT_RX, "[REDACTED_JWT]")
        .replace(BEARER_RX, "$1 [REDACTED]")
        .replace(HEADER_SECRET_RX, "$1=[REDACTED]")
        .replace(QUERY_SECRET_RX, "$1[REDACTED]")
        .replace(PRIVATE_DATA_PATH_RX, "<app-data>")

    fun buildDiagnosticBundle(ctx: Context, snap: CrashSnapshot? = null): String {
        val target = snap ?: loadPendingCrash(ctx) ?: recentCrashes(ctx).firstOrNull()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val gates = runCatching { TurnsLedger.recentGates(10) }.getOrDefault(emptyList())
        val zh = com.dra.app.ui.S.isZh(ctx)
        val rawText = buildString {
            append(if (zh) "=== Drawork Android 诊断报告 ===\n" else "=== Drawork Android Diagnostics ===\n")
            append(if (zh) "导出时间: " else "Exported at: ").append(fmt.format(Date())).append('\n')
            append(if (zh) "设备型号: " else "Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT).append(")\n")
            append("ABI: ").append(Build.SUPPORTED_ABIS?.joinToString(",").orEmpty().ifBlank { "unknown" }).append('\n')
            if (target != null) {
                append(if (zh) "\n--- 最近一次异常堆栈 ---\n" else "\n--- Latest Exception Trace ---\n")
                append(if (zh) "时间: " else "Time: ").append(fmt.format(Date(target.ts))).append('\n')
                append(if (zh) "版本: " else "Version: ").append(target.versionName).append(" (").append(target.versionCode).append(")\n")
                append(if (zh) "线程: " else "Thread: ").append(target.threadName).append('\n')
                append(if (zh) "摘要: " else "Summary: ").append(target.exceptionSummary).append('\n')
                append(target.stackTrace).append('\n')
            } else {
                append(if (zh) "\n--- 异常记录 ---\n无未处理崩溃记录。\n" else "\n--- Crash History ---\nNo unhandled crash records.\n")
            }
            if (gates.isNotEmpty()) {
                append(if (zh) "\n--- 最近工具与审批审计 ---\n" else "\n--- Recent Tool & Gate Audits ---\n")
                gates.forEach { g ->
                    val status = if (g.ok) "ALLOW" else "DENY"
                    append("- ").append(g.tool).append(" [").append(status).append(" / ").append(g.tier)
                    if (g.risk != "safe") append(" / ").append(g.risk)
                    append("] ").append(g.act)
                    if (g.note.isNotBlank()) append(" (").append(g.note.take(80)).append(')')
                    append('\n')
                }
            }
        }
        return sanitizeDiagnosticText(rawText)
    }

    fun buildGitHubIssueUrl(
        ctx: Context,
        versionName: String,
        snap: CrashSnapshot? = null
    ): String {
        val target = snap ?: loadPendingCrash(ctx) ?: recentCrashes(ctx).firstOrNull()
        val device = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().ifBlank { "unknown" }
        val title = if (target != null) {
            "[Bug v$versionName] ${sanitizeDiagnosticText(target.exceptionSummary).take(72)}"
        } else {
            "[Feedback v$versionName] "
        }
        val body = buildString {
            append("### Environment\n")
            append("- **Drawork Version**: `").append(versionName).append("`\n")
            append("- **Device**: `").append(device).append("`\n")
            append("- **Android**: `").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")`\n")
            append("- **ABI**: `").append(abi).append("`\n\n")
            append("### What happened / Steps to reproduce\n")
            append("<!-- Describe what you were doing (no API keys or personal data) -->\n\n")
            if (target != null) {
                append("### Sanitized Crash Summary\n```\n")
                append(sanitizeDiagnosticText(target.exceptionSummary)).append('\n')
                append(sanitizeDiagnosticText(target.stackTrace).take(1200)).append('\n')
                append("```\n")
            }
        }
        val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20") }
        return "https://github.com/bilimamaqiu/Drawork/issues/new?title=${enc(title)}&body=${enc(body)}"
    }

    private fun toMap(s: CrashSnapshot): Map<String, Any?> = linkedMapOf(
        "id" to s.id,
        "ts" to s.ts,
        "versionName" to s.versionName,
        "versionCode" to s.versionCode,
        "device" to s.device,
        "androidRelease" to s.androidRelease,
        "threadName" to s.threadName,
        "exceptionSummary" to s.exceptionSummary,
        "stackTrace" to s.stackTrace
    )

    private fun fromMap(m: Map<*, *>): CrashSnapshot = CrashSnapshot(
        id = HarnessCore.mapStr(m, "id"),
        ts = (m["ts"] as? Number)?.toLong() ?: 0L,
        versionName = HarnessCore.mapStr(m, "versionName"),
        versionCode = (m["versionCode"] as? Number)?.toLong() ?: 0L,
        device = HarnessCore.mapStr(m, "device"),
        androidRelease = HarnessCore.mapStr(m, "androidRelease"),
        threadName = HarnessCore.mapStr(m, "threadName"),
        exceptionSummary = HarnessCore.mapStr(m, "exceptionSummary"),
        stackTrace = HarnessCore.mapStr(m, "stackTrace")
    )
}
