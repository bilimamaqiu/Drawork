package com.dra.app.harness

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

data class HealthProbeResult(
    val id: String,
    val titleEn: String,
    val titleZh: String,
    val ok: Boolean,
    val detailEn: String,
    val detailZh: String,
    val latencyMs: Long = 0L
)

data class ConnectionHealthReport(
    val checkedAtMs: Long,
    val items: List<HealthProbeResult>
) {
    val okCount: Int get() = items.count { it.ok }
    val allPassed: Boolean get() = items.isNotEmpty() && items.all { it.ok }
}

/**
 * Stateless connection & BYOK endpoint health checkup (`0` prompt tokens billed).
 */
object ConnectionHealthEngine {
    fun runCheck(
        ctx: Context,
        byok: ByokStore,
        githubProbeUrl: String = AppUpdateEngine.UPDATE_JSON_URL
    ): ConnectionHealthReport {
        val out = ArrayList<HealthProbeResult>()

        // 1. Device active transport (Wi-Fi / Cellular / VPN)
        val tNet0 = System.currentTimeMillis()
        val transport = detectTransport(ctx)
        out += HealthProbeResult(
            id = "network",
            titleEn = "Device Network Transport",
            titleZh = "手机联网通道",
            ok = transport.first,
            detailEn = transport.second,
            detailZh = transport.third,
            latencyMs = (System.currentTimeMillis() - tNet0).coerceAtLeast(1L)
        )

        // 2. Multi-layer proxy detection
        val tProxy0 = System.currentTimeMillis()
        val proxyLabel = runCatching { PhoneHttp.detectedProxyLabel() }.getOrDefault("")
        val vpnOn = runCatching { PhoneHttp.isVpnActive() }.getOrDefault(false)
        val cfg = runCatching { PhoneHttp.proxyConfigProvider() }.getOrDefault(PhoneProxyConfig())
        val proxyEn = when {
            cfg.mode == "direct" -> "Direct mode configured by user"
            proxyLabel.isNotBlank() -> "Active proxy: $proxyLabel" + if (vpnOn) " (VPN on)" else ""
            vpnOn -> "VPN TUN active (direct-through-VPN routing)"
            else -> "No local HTTP/SOCKS proxy detected; using direct route"
        }
        val proxyZh = when {
            cfg.mode == "direct" -> "已设置为直连模式"
            proxyLabel.isNotBlank() -> "已自动命中代理：$proxyLabel" + if (vpnOn) "（VPN 开启）" else ""
            vpnOn -> "已检测到系统 VPN TUN 路由"
            else -> "未检测到本机代理端口，当前默认直连"
        }
        out += HealthProbeResult(
            id = "proxy",
            titleEn = "System / Local Proxy Detection",
            titleZh = "系统与本地代理探测",
            ok = true,
            detailEn = proxyEn,
            detailZh = proxyZh,
            latencyMs = (System.currentTimeMillis() - tProxy0).coerceAtLeast(1L)
        )

        // 3. GitHub Release manifest reachability
        val tGh0 = System.currentTimeMillis()
        val ghResp = runCatching {
            PhoneHttp.call(
                rawUrl = githubProbeUrl,
                extraHeaders = mapOf("User-Agent" to "Drawork-HealthCheck"),
                connectTimeoutMs = 5_000,
                readTimeoutMs = 6_000,
                maxBytes = 65_536L
            )
        }.getOrNull()
        val ghMs = (System.currentTimeMillis() - tGh0).coerceAtLeast(1L)
        val ghOk = ghResp?.ok == true
        out += HealthProbeResult(
            id = "github",
            titleEn = "GitHub Releases Reachability",
            titleZh = "GitHub 更新通道连通性",
            ok = ghOk,
            detailEn = if (ghOk) "HTTP ${ghResp?.code ?: 200} · ${ghMs}ms" else (ghResp?.err?.ifBlank { "HTTP ${ghResp?.code ?: 0}" } ?: "Unreachable"),
            detailZh = if (ghOk) "HTTP ${ghResp?.code ?: 200} · 耗时 ${ghMs}ms" else (ghResp?.err?.ifBlank { "HTTP ${ghResp?.code ?: 0}" } ?: "连接不可达"),
            latencyMs = ghMs
        )

        // 4. Active BYOK provider stateless /models probe (0 tokens spent)
        val tByok0 = System.currentTimeMillis()
        val (selPid, _) = runCatching { byok.activeSelection() }.getOrDefault("" to "")
        val providers = runCatching { byok.listProviders() }.getOrDefault(emptyList())
        val activeProv = providers.firstOrNull { it.id == selPid } ?: providers.firstOrNull { it.apiKey.isNotBlank() }
        val apiKey = activeProv?.apiKey.orEmpty()
        val resByok = when {
            activeProv == null -> HealthProbeResult(
                id = "byok",
                titleEn = "Active BYOK Model Endpoint",
                titleZh = "当前 BYOK 模型接口",
                ok = false,
                detailEn = "No provider configured yet — add a key in Models & API.",
                detailZh = "尚未导入任何提供商密钥，请在「模型与 API」配置。",
                latencyMs = 1L
            )
            apiKey.isBlank() && activeProv.apiProtocol != "ollama" && activeProv.apiProtocol != "lmstudio" &&
                !activeProv.baseUrl.contains("127.0.0.1") && !activeProv.baseUrl.contains("localhost", ignoreCase = true) -> HealthProbeResult(
                id = "byok",
                titleEn = "BYOK (${activeProv.displayName})",
                titleZh = "模型接口 (${activeProv.displayName})",
                ok = false,
                detailEn = "Provider added without API key; keyless demo mode ready.",
                detailZh = "已选提供商但未填 API Key（可先用欢迎页离线演示）。",
                latencyMs = 1L
            )
            else -> {
                val probe = runCatching {
                    byok.probeModelsRich(activeProv.baseUrl, apiKey, activeProv.apiProtocol)
                }.getOrNull()
                val ms = (System.currentTimeMillis() - tByok0).coerceAtLeast(1L)
                val models = probe?.getOrNull()
                if (models != null) {
                    HealthProbeResult(
                        id = "byok",
                        titleEn = "BYOK (${activeProv.displayName})",
                        titleZh = "模型接口 (${activeProv.displayName})",
                        ok = true,
                        detailEn = "HTTP 200 · ${models.size} models reachable · ${ms}ms",
                        detailZh = "接口连通 (${ms}ms) · 检出 ${models.size} 个可用模型",
                        latencyMs = ms
                    )
                } else {
                    val err = probe?.exceptionOrNull()?.message?.ifBlank { "Connection failed" } ?: "Connection failed"
                    HealthProbeResult(
                        id = "byok",
                        titleEn = "BYOK (${activeProv.displayName})",
                        titleZh = "模型接口 (${activeProv.displayName})",
                        ok = false,
                        detailEn = err.take(90),
                        detailZh = "接口不可达：${err.take(80)}",
                        latencyMs = ms
                    )
                }
            }
        }
        out += resByok
        return ConnectionHealthReport(System.currentTimeMillis(), out)
    }

    private fun detectTransport(ctx: Context): Triple<Boolean, String, String> = runCatching {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return Triple(false, "ConnectivityManager unavailable", "系统网络服务不可用")
        val active = cm.activeNetwork ?: return Triple(false, "Offline (no active network)", "当前离线（无可用网络）")
        val caps = cm.getNetworkCapabilities(active) ?: return Triple(false, "No network capabilities", "无网络能力")
        val types = ArrayList<String>()
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) types += "Wi-Fi"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) types += "Cellular"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) types += "Ethernet"
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) types += "VPN"
        val label = types.ifEmpty { listOf("Connected") }.joinToString(" + ")
        val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Triple(
            internet,
            if (internet) "Connected via $label" else "Network ($label) missing internet capability",
            if (internet) "已连网：$label" else "网络 ($label) 无外网能力"
        )
    }.getOrElse { e ->
        Triple(false, e.message ?: "Probe failed", e.message ?: "探测失败")
    }
}
