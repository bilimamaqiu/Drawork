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
        val snap = formatSnapshot(
            versionName = vName,
            versionCode = vCode,
            device = device,
            androidRelease = Build.VERSION.RELEASE.orEmpty(),
            threadName = thread.name,
            throwable = throwable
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

    fun buildDiagnosticBundle(ctx: Context, snap: CrashSnapshot? = null): String {
        val target = snap ?: loadPendingCrash(ctx) ?: recentCrashes(ctx).firstOrNull()
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
        val gates = runCatching { TurnsLedger.recentGates(10) }.getOrDefault(emptyList())
        return buildString {
            append("=== Drawork Android 诊断报告 ===\n")
            append("导出时间: ").append(fmt.format(Date())).append('\n')
            append("设备型号: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (Android ").append(Build.VERSION.RELEASE).append(" / SDK ").append(Build.VERSION.SDK_INT).append(")\n")
            append("ABI: ").append(Build.SUPPORTED_ABIS.joinToString(",")).append('\n')
            if (target != null) {
                append("\n--- 最近一次异常堆栈 ---\n")
                append("时间: ").append(fmt.format(Date(target.ts))).append('\n')
                append("版本: ").append(target.versionName).append(" (").append(target.versionCode).append(")\n")
                append("线程: ").append(target.threadName).append('\n')
                append("摘要: ").append(target.exceptionSummary).append('\n')
                append(target.stackTrace).append('\n')
            } else {
                append("\n--- 异常记录 ---\n无未处理崩溃记录。\n")
            }
            if (gates.isNotEmpty()) {
                append("\n--- 最近工具与审批审计 ---\n")
                gates.forEach { g ->
                    val status = if (g.ok) "ALLOW" else "DENY"
                    append("- ").append(g.tool).append(" [").append(status).append(" / ").append(g.tier).append("] ")
                        .append(g.act).append('\n')
                }
            }
        }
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
