package com.dra.app.vm

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dra.app.DraApp
import com.dra.app.harness.DailyUsageBar
import com.dra.app.harness.TurnsLedger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

fun computeFileSha256(file: File): String = runCatching {
    if (!file.isFile) return ""
    val md = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { ins ->
        val buf = ByteArray(65536)
        while (true) {
            val n = ins.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
    }
    md.digest().joinToString("") { "%02x".format(it) }
}.getOrDefault("")

/**
 * Isolated controller for SHA-256 APK fingerprinting (enabling same-version hotfix update detection)
 * and 7-day relative mobile activity trend data (merging server breakdown + local ledger).
 */
class UpdateAndQuotaController(
    private val ctx: Context,
    private val app: DraApp,
    private val scope: CoroutineScope
) {
    private val prefs = ctx.getSharedPreferences("dra_update_meta", Context.MODE_PRIVATE)

    @Volatile
    private var cachedApkSha256: String = ""

    var dailyUsageBars by mutableStateOf<List<DailyUsageBar>>(TurnsLedger.last7DaysActivity())
        private set
    var usageTrendLoading by mutableStateOf(false)
        private set

    /**
     * Computes (and caches keyed by package `lastUpdateTime`) the installed APK's real SHA-256
     * so update checks catch both newer semver releases and same-version hotfix builds.
     */
    fun resolveInstalledApkSha256(): String {
        if (cachedApkSha256.length == 64) return cachedApkSha256
        val pkgInfo = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val updateTs = pkgInfo?.lastUpdateTime ?: 0L
        val savedTs = prefs.getLong("apk_update_ts", -1L)
        val savedSha = prefs.getString("apk_sha256", "").orEmpty().trim().lowercase()
        if (updateTs > 0L && savedTs == updateTs && savedSha.length == 64) {
            cachedApkSha256 = savedSha
            return savedSha
        }
        val srcPath = ctx.applicationInfo?.sourceDir.orEmpty()
        if (srcPath.isBlank()) return ""
        val computed = computeFileSha256(File(srcPath)).lowercase()
        if (computed.length == 64) {
            cachedApkSha256 = computed
            prefs.edit().putLong("apk_update_ts", updateTs).putString("apk_sha256", computed).apply()
        }
        return computed
    }

    fun refreshLocalTrendSnapshot() {
        scope.launch {
            val merged = withContext(Dispatchers.IO) {
                mergeLocalSessionHistory(TurnsLedger.last7DaysActivity())
            }
            dailyUsageBars = merged
        }
    }

    private fun mergeLocalSessionHistory(baseBars: List<DailyUsageBar>): List<DailyUsageBar> {
        val sessions = app.sessions.all(includeArchived = true)
        val dayFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        val turnsByDay = HashMap<String, Int>()
        val weightByDay = HashMap<String, Int>()
        val tokensByDay = HashMap<String, Int>()
        for (s in sessions) {
            for (m in s.messages) {
                if (m.role != "assistant" || m.ts <= 0L) continue
                val dk = dayFmt.format(java.util.Date(m.ts))
                turnsByDay[dk] = (turnsByDay[dk] ?: 0) + 1
                val w = (1 + m.steps.size + (m.content.length / 600)).coerceIn(1, 16)
                weightByDay[dk] = (weightByDay[dk] ?: 0) + w
                val estMsgTok = com.dra.app.harness.LlmGateway.estimateTokens(m.content) + com.dra.app.harness.LlmGateway.estimateTokens(m.reasoning)
                tokensByDay[dk] = (tokensByDay[dk] ?: 0) + estMsgTok
            }
        }
        val combined = baseBars.map { b ->
            val t = maxOf(b.turns, turnsByDay[b.dayKey] ?: 0)
            val tok = maxOf(b.tokens, tokensByDay[b.dayKey] ?: 0)
            val w = maxOf(if (b.activityPct > 0) b.turns.coerceAtLeast(1) * 2 else 0, weightByDay[b.dayKey] ?: 0)
            listOf(b, t, w, tok)
        }
        val useTok = combined.any { (it[3] as Int) > 0 }
        val maxMetric = combined.maxOfOrNull { row ->
            val t = row[1] as Int; val w = row[2] as Int; val tok = row[3] as Int
            if (useTok) tok.toLong().coerceAtLeast(if (t > 0) w.toLong() * 120L else 0L) else w.toLong()
        }?.coerceAtLeast(1L) ?: 1L
        return combined.map { row ->
            val b = row[0] as DailyUsageBar; val t = row[1] as Int; val w = row[2] as Int; val tok = row[3] as Int
            val metric = if (useTok) tok.toLong().coerceAtLeast(if (t > 0) w.toLong() * 120L else 0L) else w.toLong()
            val pct = when {
                metric > 0L -> ((metric * 100.0) / maxMetric).toInt().coerceIn(12, 100)
                t > 0 -> 15
                else -> 0
            }
            b.copy(turns = t, activityPct = maxOf(b.activityPct, pct), tokens = tok)
        }
    }

    fun refresh7DayTrend() {
        refreshLocalTrendSnapshot()
        if (usageTrendLoading) return
        usageTrendLoading = true
        scope.launch {
            val local = withContext(Dispatchers.IO) { mergeLocalSessionHistory(TurnsLedger.last7DaysActivity()) }
            usageTrendLoading = false
            dailyUsageBars = local
        }
    }
}
