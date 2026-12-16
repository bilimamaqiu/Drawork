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
            // Master Opt-In Toggle + Effective Mode
            WarmCard(accentBorder = isEnabled) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "Phone-use 观察-动作闭环" else "Phone-use Observation-Action Engine",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Txt(
                            value = if (zh) "默认关闭。需本人手动开通，金融/支付/验证码/发送/删除永远停下等待确认。"
                            else "Off by default. Payment, messaging, deletions, CAPTCHAs & login forms always pause for manual confirmation.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Switch(
                        checked = isEnabled,
                        onCheckedChange = { on ->
                            val target = if (!on) PhoneUseTier.TIER_0_DISABLED
                            else if (shizukuAlive && shizukuPerm) PhoneUseTier.TIER_2_VIRTUAL_DISPLAY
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
                if (isEnabled && configuredTier.level >= 2 && effectiveTier == PhoneUseTier.TIER_1_FOREGROUND_ASSIST) {
                    Spacer(Modifier.height(8.dp))
                    QuoteCard {
                        Txt(
                            value = if (zh) "当前降级为「档位 1 · 前台辅助（非虚拟屏）」：未检测到运行中并已授权的 Shizuku，无法后台独立运行虚拟屏。"
                            else "Degraded to 'Foreground Assist (Non-Virtual)': active Shizuku authorization is missing, so background virtual display is unavailable.",
                            style = T.micro,
                            color = skin.warn
                        )
                    }
                }
            }

            // 5-Step Onboarding Wizard
            WarmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(
                        value = if (zh) "五步安全开通向导 (${wizardDone.size}/5)" else "5-Step Safe Onboarding (${wizardDone.size}/5)",
                        style = T.bodyBold,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                    Pill(
                        text = if (wizardDone.size == 5) (if (zh) "已就绪" else "Complete") else "${wizardDone.size}/5",
                        bg = if (wizardDone.size == 5) skin.ok.copy(0.14f) else skin.accentSoft,
                        fg = if (wizardDone.size == 5) skin.ok else skin.accent
                    )
                }
                Spacer(Modifier.height(8.dp))

                // Step 1: Explain
                WizardStepRow(
                    stepNum = 1,
                    done = 1 in wizardDone,
                    title = if (zh) "1. 边界说明（数据不出手机）" else "1. Data & Safety Boundaries",
                    detail = if (zh) "截图与控件树仅保存在本地 trace/ 与您自备 BYOK 视觉模型会话中；绝不绕过验证码、风控或密码窗。"
                    else "Screenshots stay local under trace/ and go only to your BYOK model; never bypasses CAPTCHA, login, or payment screens.",
                    actionLabel = if (1 in wizardDone) (if (zh) "已确认" else "Ack ✓") else (if (zh) "我已了解" else "Acknowledge")
                ) { st.markPhoneUseWizardStep(1, true) }

                // Step 2: Shizuku Debugging Authorization
                WizardStepRow(
                    stepNum = 2,
                    done = shizukuAlive && shizukuPerm,
                    title = if (zh) "2. 调试授权（Shizuku 免 Root）" else "2. Debugging Auth (Shizuku No-Root)",
                    detail = when {
                        shizukuAlive && shizukuPerm -> if (zh) "Shizuku 已运行且授权生效，可创建后台虚拟屏。" else "Shizuku service running & authorized for background VirtualDisplay."
                        shizukuAlive -> if (zh) "检测到 Shizuku 服务运行中，点击下方授权 Drawork。" else "Shizuku service running; tap to grant Drawork permission."
                        else -> if (zh) "未检测到 Shizuku（Android 11–17 请在「开发者选项 -> 无线调试」启动 Shizuku）；无 Shizuku 时仅可使用 Tier 1 前台辅助。"
                        else "Shizuku not running (pair via Wireless Debugging on Android 11-17). Tier 1 Foreground Assist remains usable without it."
                    },
                    actionLabel = if (shizukuAlive && shizukuPerm) (if (zh) "已授权✓" else "Granted ✓")
                    else if (shizukuAlive) (if (zh) "请求授权" else "Authorize")
                    else (if (zh) "重试检测" else "Re-check")
                ) { st.requestPhoneUseShizukuAuth() }

                // Step 3: 5-Probe Self-Check
                WizardStepRow(
                    stepNum = 3,
                    done = st.phoneUseSelfCheckReport?.allPassed == true || 3 in wizardDone,
                    title = if (zh) "3. 五项能力自检（虚拟屏/截图/树/注入）" else "3. 5-Probe VirtualDisplay Self-Check",
                    detail = st.phoneUseSelfCheckReport?.let { rep ->
                        if (zh) "上次结果：${rep.passedCount}/${rep.items.size} 通过"
                        else "Last check: ${rep.passedCount}/${rep.items.size} passed"
                    } ?: (if (zh) "校验绑定状态、DisplayManager 虚拟屏、帧缓冲抓取、界面读数与输入注入" else "Verify Shizuku binder, DisplayManager virtual screen, capture & input"),
                    actionLabel = if (st.phoneUseSelfCheckBusy) (if (zh) "检测中…" else "Running…") else (if (zh) "运行自检" else "Self-Check")
                ) { st.runPhoneUseSelfCheck() }

                st.phoneUseSelfCheckReport?.let { rep ->
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        rep.items.forEach { item ->
                            Txt(
                                value = "${if (item.passed) "✓" else "✗"} ${if (zh) item.titleZh else item.titleEn} — ${item.detail}",
                                style = T.micro,
                                color = if (item.passed) skin.ok else skin.sub
                            )
                        }
                    }
                }

                // Step 4: Dry Run
                WizardStepRow(
                    stepNum = 4,
                    done = 4 in wizardDone,
                    title = if (zh) "4. 无风险试跑" else "4. Risk-Free Dry Run",
                    detail = if (zh) "执行只读规则检查与协议校验试跑，不触动敏感应用。" else "Runs read-only protocol & safety checks without touching sensitive apps.",
                    actionLabel = if (zh) "一键试跑" else "Dry Run"
                ) { st.runPhoneUseDryRun() }

                // Step 5: Policy & Routing
                WizardStepRow(
                    stepNum = 5,
                    done = 5 in wizardDone,
                    title = if (zh) "5. 定位模型与每应用策略" else "5. Model Routing & Per-App Policies",
                    detail = if (zh) "在下方选择定位路由并保存每应用自动化边界。" else "Choose your BYOK locator routing & per-app policy below.",
                    actionLabel = if (zh) "标记完成" else "Mark Done"
                ) { st.markPhoneUseWizardStep(5, true) }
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
                        st.showToast(AppCapabilityRegistry.all().take(5).joinToString(" · ") { it.labelZh })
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
                                value = "${if (c.passed) "✓" else "✗"} ${c.id}",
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
