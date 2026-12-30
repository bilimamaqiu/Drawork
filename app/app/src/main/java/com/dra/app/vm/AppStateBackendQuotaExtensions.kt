package com.dra.app.vm

import com.dra.app.harness.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Unified live account-quota probing across ALL connected backends:
 * - DeepSeek DSH (official account token / DeepSeek key -> `/user/balance`)
 * - OpenAI Codex (`account/rateLimits/read` via live app-server -> `Plan · 5h xx% · 7d xx%`)
 * - Antigravity (`agy usage` CLI output)
 * - API Key BYOK (DeepSeek, OpenRouter, SiliconFlow, Moonshot real balance endpoints; honest label otherwise)
 */
fun AppState.backendQuotaLabel(backendId: String, zh: Boolean = isZh()): String = when (backendId) {
    "drawork" -> {
        val prov = activeByokProvider() ?: return if (zh) "未配置 Key" else "No key"
        byokQuotaMap[prov.id]?.takeIf { it.isNotBlank() } ?: if (prov.isLocalNoKey) (if (zh) "本地免额度" else "Local") else (if (zh) "按量计费" else "Pay-as-you-go")
    }
    "dsh" -> {
        val st = backendStates[OfficialBackendId.DSH]
        when {
            st?.signedIn != true -> if (zh) "未登录" else "Not signed in"
            st.quotaSummary.isNotBlank() -> st.quotaSummary
            else -> if (zh) "点击刷新额度" else "Tap to refresh"
        }
    }
    "codex" -> {
        val st = backendStates[OfficialBackendId.CODEX]
        when {
            st?.signedIn != true -> if (zh) "未登录" else "Not signed in"
            st.quotaSummary.isNotBlank() -> st.quotaSummary
            else -> if (zh) "官方暂未返回窗口余额" else "Window unavailable"
        }
    }
    "agy" -> {
        val st = backendStates[OfficialBackendId.ANTIGRAVITY]
        when {
            st?.signedIn != true -> if (zh) "未登录" else "Not signed in"
            st.quotaSummary.isNotBlank() -> st.quotaSummary
            else -> if (zh) "官方未暴露精确余额" else "Balance not exposed"
        }
    }
    else -> ""
}

fun AppState.refreshAllBackendQuotas(manual: Boolean = false) {
    if (quotaRefreshing) return
    quotaRefreshing = true
    val zh = isZh()
    scope.launch(Dispatchers.IO) {
        try {
            coroutineScope {
                val jobs = listOf(
                    async {
                        val provs = app.byok.listProviders().filter { it.hasKey && !it.isLocalNoKey }
                        provs.forEach { p ->
                            val bal = probeByokBalance(p)
                            if (bal.isNotBlank()) {
                                withContext(Dispatchers.Main) { byokQuotaMap[p.id] = bal }
                            }
                        }
                    },
                    async {
                        if (app.backends.stateOf(OfficialBackendId.DSH).signedIn) {
                            runCatching { app.backends.refreshDshAccountAndModels() }
                        }
                    },
                    async {
                        val cSt = app.backends.stateOf(OfficialBackendId.CODEX)
                        if (cSt.signedIn || manual || cSt.installed) {
                            runCatching {
                                if (cSt.signedIn) {
                                    val rl = app.backends.warmPool.readCodexRateLimitSnapshot(app.backends.activeWorkspaceDir())
                                    if (rl != null && rl.hasWindows) {
                                        app.backends.updateState(OfficialBackendId.CODEX) {
                                            it.copy(
                                                quotaSummary = rl.formattedSummary(),
                                                quotaPlan = rl.plan.ifBlank { it.quotaPlan },
                                                quota5hLeftPct = rl.fiveHourLeftPct,
                                                quota5hReset = rl.fiveHourResetText,
                                                quota7dLeftPct = rl.weeklyLeftPct,
                                                quota7dReset = rl.weeklyResetText
                                            )
                                        }
                                    } else {
                                        app.backends.refreshCodexAccountAndModels()
                                    }
                                } else {
                                    app.backends.refreshCodexAccountAndModels()
                                }
                            }
                        }
                    },
                    async {
                        val aSt = app.backends.stateOf(OfficialBackendId.ANTIGRAVITY)
                        val staleMs = System.currentTimeMillis() - aSt.lastSyncedAt
                        val shouldProbe = manual || (aSt.signedIn && staleMs > 120_000L && !app.backends.warmPool.isWarmReady(OfficialBackendId.ANTIGRAVITY)) || (!aSt.signedIn && aSt.installed && staleMs > 120_000L)
                        if (shouldProbe) {
                            runCatching { app.backends.refreshAntigravityAccountAndModels() }
                        }
                    }
                )
                jobs.awaitAll()
            }
            val latest = app.backends.snapshotAll()
            // Alert once on system island if 5h or weekly window drops <= 15%
            listOf(OfficialBackendId.CODEX, OfficialBackendId.ANTIGRAVITY).forEach { bid ->
                val bs = latest[bid] ?: return@forEach
                val tight = listOfNotNull(
                    bs.quota5hLeftPct.takeIf { it in 0..15 }?.let { "5h" to it },
                    bs.quota7dLeftPct.takeIf { it in 0..15 }?.let { "7d" to it }
                ).minByOrNull { it.second }
                if (tight != null && bs.signedIn) {
                    val label = if (zh) bid.titleZh else bid.titleEn
                    val key = "${bid.wireId}_${tight.first}_${tight.second / 5}"
                    DynamicIslandBridge.notifyLowQuota(ctx, key, label, tight.first, tight.second)
                }
            }
            withContext(Dispatchers.Main) {
                backendStates = latest
                if (manual) showToast(if (zh) "已刷新各后端状态与额度" else "Refreshed backend status & quotas")
            }
        } finally {
            withContext(Dispatchers.Main) { quotaRefreshing = false }
        }
    }
}

fun AppState.formatAllQuotasSummary(zh: Boolean = isZh()): String = buildString {
    appendLine(if (zh) "各后端当前实时额度：" else "Live backend quotas:")
    appendLine("- OpenAI Codex: ${backendQuotaLabel("codex", zh)}")
    appendLine("- DeepSeek DSH: ${backendQuotaLabel("dsh", zh)}")
    appendLine("- Antigravity: ${backendQuotaLabel("agy", zh)}")
    val provs = app.byok.listProviders().filter { it.hasKey || it.isLocalNoKey }
    provs.forEach { p ->
        val q = byokQuotaMap[p.id]?.takeIf { it.isNotBlank() } ?: if (p.isLocalNoKey) "Local" else (if (zh) "按量计费/暂未暴露余额" else "Pay-as-you-go")
        appendLine("- API Key (${p.displayName}): $q")
    }
}.trim()

private fun probeByokBalance(prov: ByokProvider): String {
    val base = ByokStore.normBase(prov.baseUrl).trim()
    val host = runCatching { java.net.URI(base).host?.lowercase().orEmpty() }.getOrDefault("")
    val key = prov.apiKey
    if (key.isBlank() || host.isBlank()) return ""
    return runCatching {
        when (host) {
            "api.deepseek.com" -> {
                val r = PhoneHttp.call("https://api.deepseek.com/user/balance", extraHeaders = mapOf("Authorization" to "Bearer $key"), maxBytes = 64_000L, connectTimeoutMs = 8_000, readTimeoutMs = 10_000)
                if (!r.ok) return@runCatching ""
                val infos = (JsonCodec.parseOrNull(r.text) as? Map<*, *>)?.get("balance_infos") as? List<*>
                val f = infos?.firstOrNull() as? Map<*, *> ?: return@runCatching ""
                val tot = HarnessCore.mapStr(f, "total_balance")
                val cur = HarnessCore.mapStr(f, "currency", "CNY")
                if (tot.isNotBlank()) "$tot $cur" else ""
            }
            "openrouter.ai", "www.openrouter.ai" -> {
                val r = PhoneHttp.call("https://openrouter.ai/api/v1/credits", extraHeaders = mapOf("Authorization" to "Bearer $key"), maxBytes = 64_000L, connectTimeoutMs = 8_000, readTimeoutMs = 10_000)
                if (!r.ok) return@runCatching ""
                val data = (JsonCodec.parseOrNull(r.text) as? Map<*, *>)?.get("data") as? Map<*, *> ?: return@runCatching ""
                val total = (data["total_credits"] as? Number)?.toDouble() ?: return@runCatching ""
                val used = (data["total_usage"] as? Number)?.toDouble() ?: 0.0
                "$${String.format(java.util.Locale.US, "%.2f", (total - used).coerceAtLeast(0.0))} USD"
            }
            "api.siliconflow.cn" -> {
                val r = PhoneHttp.call("https://api.siliconflow.cn/v1/user/info", extraHeaders = mapOf("Authorization" to "Bearer $key"), maxBytes = 64_000L, connectTimeoutMs = 8_000, readTimeoutMs = 10_000)
                if (!r.ok) return@runCatching ""
                val data = (JsonCodec.parseOrNull(r.text) as? Map<*, *>)?.get("data") as? Map<*, *> ?: return@runCatching ""
                val bal = HarnessCore.mapStr(data, "totalBalance").ifBlank { HarnessCore.mapStr(data, "balance") }
                if (bal.isNotBlank()) "¥$bal" else ""
            }
            "api.moonshot.cn" -> {
                val r = PhoneHttp.call("https://api.moonshot.cn/v1/users/me/balance", extraHeaders = mapOf("Authorization" to "Bearer $key"), maxBytes = 64_000L, connectTimeoutMs = 8_000, readTimeoutMs = 10_000)
                if (!r.ok) return@runCatching ""
                val data = (JsonCodec.parseOrNull(r.text) as? Map<*, *>)?.get("data") as? Map<*, *> ?: return@runCatching ""
                val bal = HarnessCore.mapStr(data, "available_balance")
                if (bal.isNotBlank()) "¥$bal" else ""
            }
            else -> ""
        }
    }.getOrDefault("")
}
