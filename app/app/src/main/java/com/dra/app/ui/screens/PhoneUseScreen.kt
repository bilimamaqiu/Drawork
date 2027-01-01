package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.*
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*

/**
 * Dedicated Drawork-Phone-use v2 Control Center:
 * - Default-off master toggle & explicit Tier 0/1/2/3 selector (non-virtual Foreground Assist vs Shizuku VirtualDisplay)
 * - 5-step onboarding wizard (Explain -> Authorize -> 5-Point Self-Check -> Dry Run -> Policy & Routing)
 * - BYOK Locator model routing + per-app safety policy overrides + floating preview Pause/Stop/Takeover
 * - 10 deterministic Phone-use P0 benchmarks across 5 app categories.
 */
@Composable
fun PhoneUseScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val rev = st.phoneUseRevision
    val cfg = st.app.phoneUseConfig
    val engine = st.app.phoneUse

    val isEnabled = remember(rev) { cfg.isEnabled() }
    val configuredTier = remember(rev) { cfg.currentTier() }
    val effectiveTier = remember(rev) { engine.effectiveRuntimeTier() }
    val wizardDone = remember(rev) { cfg.completedWizardSteps() }
    var routingDraft by remember(rev) { mutableStateOf(cfg.modelRoutingMode()) }
    var locatorDraft by remember(rev) { mutableStateOf(cfg.locatorModelId()) }
    var customPkgDraft by remember { mutableStateOf("") }
    var selectedPkgPolicy by remember { mutableStateOf(PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION) }
    val shizukuAlive = remember(rev) { st.app.phoneUseVirtualDisplay.isShizukuBinderAlive() }
    val shizukuPerm = remember(rev) { st.app.phoneUseVirtualDisplay.hasShizukuPermission() }

    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "手机操作（虚拟屏 v2）" else "Phone-use (Virtual Screen v2)",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = if (isEnabled) "T${effectiveTier.level}" else (if (zh) "关" else "OFF")
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Master Dual-Engine Hub (Intent Hub + Stealth Web + Optional VirtualDisplay)
            WarmCard(accentBorder = isEnabled) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "Drawork 双擎手机操控" else "Drawork Dual-Engine Phone Control",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Txt(
                            value = if (zh) "内置 ${IntentActionHub.CATALOG.size} 项零权限 Intent 直达 + 隐形 Web 小窗；配对无线调试即可自动升级后台虚拟屏。"
                            else "${IntentActionHub.CATALOG.size} zero-permission Intents + Stealth Web built in; Wireless ADB upgrades to background VirtualDisplay.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    DraSoftSwitch(
                        checked = isEnabled,
                        onCheckedChange = { on ->
                            val target = if (!on) PhoneUseTier.TIER_0_DISABLED
                            else if ((shizukuAlive && shizukuPerm) || st.wirelessAdbStatus.connected) PhoneUseTier.TIER_2_VIRTUAL_DISPLAY
                            else PhoneUseTier.TIER_1_FOREGROUND_ASSIST
                            st.setPhoneUseEnabledAndTier(on, target)
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PhoneUseTier.TIER_1_FOREGROUND_ASSIST,
                        PhoneUseTier.TIER_2_VIRTUAL_DISPLAY,
                        PhoneUseTier.TIER_3_ENHANCED
                    ).forEach { tierOpt ->
                        val active = isEnabled && configuredTier == tierOpt
                        Pill(
                            text = if (zh) tierOpt.labelZh else tierOpt.labelEn,
                            bg = if (active) skin.btn else skin.card2,
                            fg = if (active) skin.on else skin.ink2
                        ) { st.setPhoneUseEnabledAndTier(true, tierOpt) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val adbReady = st.wirelessAdbStatus.connected || (shizukuAlive && shizukuPerm)
                    Txt(
                        value = if (st.wirelessAdbStatus.connected) (if (zh) "内置无线调试已连 (${st.wirelessAdbStatus.deviceBanner})" else "Wireless ADB ready")
                        else if (shizukuAlive && shizukuPerm) (if (zh) "Shizuku 已就绪" else "Shizuku ready")
                        else (if (zh) "当前零权限模式（Web + ${IntentActionHub.CATALOG.size} Intent 立即可用）" else "Zero-Perm Mode Ready"),
                        style = T.micro,
                        color = if (adbReady) skin.ok else skin.sub,
                        modifier = Modifier.weight(1f)
                    )
                    Pill(
                        text = if (zh) "无线调试检测" else "Probe ADB",
                        bg = skin.accentSoft,
                        fg = skin.accent
                    ) { st.probeWirelessAdbLoopback() }
                    Pill(
                        text = if (zh) "5 项自检" else "Self-Check",
                        bg = skin.card2,
                        fg = skin.ink
                    ) { st.runPhoneUseSelfCheck() }
                }
                st.phoneUseSelfCheckReport?.let { rep ->
                    Spacer(Modifier.height(6.dp))
                    rep.items.forEach { item ->
                        Txt(
                            value = "${if (item.passed) "OK" else "--"} · ${if (zh) item.titleZh else item.titleEn} — ${item.detail}",
                            style = T.micro,
                            color = if (item.passed) skin.ok else skin.sub
                        )
                    }
                }
            }

            // Shizuku-Free Dual-Track Card (Zero-ADB Accessibility+Visual OR Built-in Wireless Debugging 6-digit pairing)
            WarmCard {
                val pairStat = WirelessAdbPairingEngine.currentStatus()
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val mpReady = PhoneUseMediaProjection.isReady()
                Txt(
                    value = if (zh) "免 Shizuku 双轨方案" else "Shizuku-Free Dual-Track",
                    style = T.capBold,
                    color = skin.ink
                )
                Spacer(Modifier.height(4.dp))
                Txt(
                    value = if (zh) "轨道 1（开箱即用）：纯无障碍 UI 树 + 42 项 Intent 直达${if (mpReady) " + MediaProjection 视觉兜底已就绪" else "（可选授权截屏给网页/画布 App 兜底）"}。\n轨道 2（进阶后台小窗）：内置无线调试通知栏 6 位码直连（无需装 Shizuku App）。"
                    else "Track 1 (Default): Accessibility UI tree + 42 Intents${if (mpReady) " + MediaProjection active" else " (optional visual fallback)"}.\nTrack 2 (Advanced): Built-in Wireless Debugging 6-digit notification pairing (no Shizuku app).",
                    style = T.nano,
                    color = skin.sub
                )
                if (pairStat.lastMessage.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Txt(pairStat.lastMessage, style = T.nano, color = if (pairStat.paired) skin.ok else skin.sub)
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(
                        text = if (zh) "开启无障碍" else "Accessibility",
                        bg = if (DraAccessibilityService.current() != null) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (DraAccessibilityService.current() != null) skin.ok else skin.ink
                    ) { IntentActionHub.dispatch(ctx, "accessibility_settings", "") }
                    Pill(
                        text = if (zh) "通知栏 6 位码配对" else "6-Digit Pair",
                        bg = skin.btn,
                        fg = skin.on
                    ) {
                        WirelessAdbPairingEngine.startPairingSession(ctx)
                        st.showToast(if (zh) "请打开系统「无线调试 → 使用配对码配对设备」，并在通知栏直接输入 6 位码" else "Open Wireless Debugging > Pair with code, then reply in notification")
                        IntentActionHub.dispatch(ctx, "wireless_debug", "")
                    }
                    if (mpReady) {
                        Pill(text = if (zh) "停用截屏兜底" else "Stop Capture", bg = skin.card2, fg = skin.bad) {
                            PhoneUseMediaProjection.release()
                            st.phoneUseRevision++
                        }
                    }
                }
            }

            // Quick Intent Hub Demo Strip (zero-permission real shortcuts)
            WarmCard {
                Txt(
                    value = if (zh) "零权限 Intent / DeepLink 直达 (${IntentActionHub.CATALOG.size} 项)" else "Intent / DeepLink Hub (${IntentActionHub.CATALOG.size})",
                    style = T.capBold,
                    color = skin.ink
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        "downloads_folder" to (if (zh) "打开 Download/Drawork" else "Open Downloads"),
                        "wireless_debug" to (if (zh) "无线调试设置" else "Wireless Debug"),
                        "wechat_scan" to (if (zh) "微信扫一扫" else "WeChat Scan"),
                        "alipay_scan" to (if (zh) "支付宝扫码" else "Alipay Scan"),
                        "bilibili_search" to (if (zh) "B站搜教程" else "Bilibili")
                    ).forEach { (actId, lbl) ->
                        Pill(text = lbl, bg = skin.card2, fg = skin.ink2) {
                            val (ok, msg) = IntentActionHub.dispatch(st.app, actId, if (actId == "bilibili_search") "Drawork" else "")
                            st.showToast(if (ok) msg else (if (zh) "未安装目标应用或系统限制：$msg" else msg))
                        }
                    }
                }
            }

            // Virtual Preview Controls + Pause/Stop/Handoff
            WarmCard {
                Txt(
                    value = if (zh) "实时控制（暂停 / 停止 / 接管恢复）" else "Live Runtime Controls (Pause / Stop / Handoff)",
                    style = T.bodyBold,
                    color = skin.ink
                )
                Spacer(Modifier.height(6.dp))
                Txt(
                    value = if (engine.handoffPendingReason.isNotBlank()) {
                        if (zh) "等待人工接管：${engine.handoffPendingReason}" else "Handoff waiting: ${engine.handoffPendingReason}"
                    } else if (engine.paused) {
                        if (zh) "已暂停：后台虚拟屏动作已冻结。" else "Paused: background virtual actions frozen."
                    } else {
                        if (zh) "活跃虚拟屏 ID: ${st.app.phoneUseVirtualDisplay.activeDisplayId} · 轨迹条目: ${engine.recentTraceSnapshot().size}"
                        else "Virtual Display ID: ${st.app.phoneUseVirtualDisplay.activeDisplayId} · Trace entries: ${engine.recentTraceSnapshot().size}"
                    },
                    style = T.micro,
                    color = if (engine.handoffPendingReason.isNotBlank()) skin.warn else skin.sub
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(
                        text = if (engine.paused) (if (zh) "继续执行" else "Resume") else (if (zh) "暂停" else "Pause"),
                        modifier = Modifier.weight(1f),
                        height = 36.dp
                    ) { st.togglePhoneUsePause() }
                    OutlineBtn(
                        text = if (zh) "恢复接管" else "Resume Handoff",
                        modifier = Modifier.weight(1f),
                        height = 36.dp
                    ) { st.resumePhoneUseHandoff() }
                    OutlineBtn(
                        text = if (zh) "关闭虚拟屏" else "Stop & Release",
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                        fg = skin.bad
                    ) { st.stopAndReleasePhoneUse() }
                }
            }

            // BYOK Locator Model Routing & Per-App Policies
            WarmCard {
                Txt(
                    value = if (zh) "BYOK 定位模型路由" else "BYOK Locator Model Routing",
                    style = T.bodyBold,
                    color = skin.ink
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        PhoneUseModelRouting.MODE_PRIMARY to (if (zh) "仅主模型" else "Primary Only"),
                        PhoneUseModelRouting.MODE_PRIMARY_PLUS_LOCATOR to (if (zh) "主+定位模型" else "Primary + Locator"),
                        PhoneUseModelRouting.MODE_LOCAL_FIRST to (if (zh) "本地定位优先" else "Local First"),
                        PhoneUseModelRouting.MODE_CLOUD_FIRST to (if (zh) "云端定位优先" else "Cloud First")
                    ).forEach { (k, lbl) ->
                        Pill(
                            text = lbl,
                            bg = if (routingDraft == k) skin.btn else skin.card2,
                            fg = if (routingDraft == k) skin.on else skin.ink2
                        ) { routingDraft = k }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    WarmInput(
                        value = locatorDraft,
                        onValueChange = { locatorDraft = it },
                        placeholder = if (zh) "可选专用定位模型 ID（留空则沿用主模型）" else "Optional locator model ID (blank = active model)",
                        modifier = Modifier.weight(1f)
                    )
                    SolidBtn(if (zh) "保存" else "Save", height = 40.dp) {
                        st.setPhoneUseRouting(routingDraft, locatorDraft)
                    }
                }

                Spacer(Modifier.height(12.dp))
                Txt(
                    value = if (zh) "每应用自动化策略（支付/安全包默认锁定禁止）" else "Per-App Policy (Finance & Security Blocked by Default)",
                    style = T.capBold,
                    color = skin.ink
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WarmInput(
                        value = customPkgDraft,
                        onValueChange = { customPkgDraft = it },
                        placeholder = "com.example.app",
                        modifier = Modifier.weight(1f)
                    )
                    Pill(
                        text = if (zh) selectedPkgPolicy.labelZh else selectedPkgPolicy.labelEn,
                        bg = skin.card2,
                        fg = skin.accent
                    ) {
                        val all = PhoneUseAppPolicy.entries
                        selectedPkgPolicy = all[(all.indexOf(selectedPkgPolicy) + 1) % all.size]
                    }
                    SolidBtn(if (zh) "应用" else "Apply", height = 40.dp) {
                        if (customPkgDraft.isNotBlank()) {
                            st.setPhoneUseAppPolicy(customPkgDraft, selectedPkgPolicy)
                            customPkgDraft = ""
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                cfg.allAppPolicies().entries.take(8).forEach { (pkg, pol) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(value = pkg, style = T.micro, color = skin.ink2, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Pill(
                            text = if (zh) pol.labelZh else pol.labelEn,
                            bg = if (pol == PhoneUseAppPolicy.BLOCKED) skin.bad.copy(0.12f) else skin.card2,
                            fg = if (pol == PhoneUseAppPolicy.BLOCKED) skin.bad else skin.ink2
                        )
                    }
                }
            }

            // 30 Phone-Use P0+P1 Benchmarks + Trace-to-Skill
            val benchRep = st.phoneUseBenchReport
            WarmCard(accentBorder = benchRep?.allPassed == true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "5 大类别 · 30 项 Phone-use v2 基准校验" else "30 Phone-use v2 Benchmarks (5 Categories)",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Txt(
                            value = benchRep?.let {
                                if (zh) "通过 ${it.passed}/${it.total} · 总耗时 ${it.totalMs}ms"
                                else "Passed ${it.passed}/${it.total} · ${it.totalMs}ms total"
                            } ?: (if (zh) "覆盖虚屏截图/XML 树 / 4 角色严谨模式 / App 能力表 / 安全停下接管"
                            else "Covers screencap/XML, 4-role pipeline, AppCapabilityRegistry & Safety handoff"),
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    SolidBtn(
                        text = if (st.phoneUseBenchBusy) (if (zh) "运行中…" else "Running…") else (if (zh) "运行 30 项" else "Run 30 Tests"),
                        height = 36.dp
                    ) { st.runPhoneUse10Benchmarks() }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(
                        text = if (zh) "动作记录存为 Skill" else "Trace -> Skill",
                        modifier = Modifier.weight(1f),
                        height = 34.dp
                    ) { st.savePhoneUseTraceAsSkill() }
                    OutlineBtn(
                        text = if (zh) "已内置 ${AppCapabilityRegistry.all().size} 应用档案" else "${AppCapabilityRegistry.all().size} App Profiles",
                        modifier = Modifier.weight(1f),
                        height = 34.dp
                    ) {
                        st.showToast(AppCapabilityRegistry.all().take(5).joinToString(" · ") { if (zh) it.labelZh else it.labelEn })
                    }
                }
                if (benchRep != null) {
                    Spacer(Modifier.height(8.dp))
                    benchRep.cases.forEach { c ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Txt(
                                value = if (c.passed) "${c.id} · OK" else "${c.id} · --",
                                style = T.microBold,
                                color = if (c.passed) skin.ok else skin.bad
                            )
                            Spacer(Modifier.width(6.dp))
                            Txt(
                                value = "[${c.category}] ${if (zh) c.titleZh else c.titleEn}",
                                style = T.micro,
                                color = skin.ink2,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Txt(value = "${c.elapsedMs}ms", style = T.micro, color = skin.faint)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardStepRow(
    stepNum: Int,
    done: Boolean,
    title: String,
    detail: String,
    actionLabel: String,
    onAction: () -> Unit
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(skin.card2)
            .border(0.75.dp, if (done) skin.ok.copy(alpha = 0.35f) else skin.hair, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Txt(value = title, style = T.capBold, color = if (done) skin.ok else skin.ink)
            Txt(value = detail, style = T.micro, color = skin.sub)
        }
        Pill(
            text = actionLabel,
            bg = if (done) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
            fg = if (done) skin.ok else skin.accent
        ) { onAction() }
    }
}
