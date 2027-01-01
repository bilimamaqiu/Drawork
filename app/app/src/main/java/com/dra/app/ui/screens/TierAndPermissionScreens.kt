package com.dra.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.harness.AccessTier
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*

@Composable
fun TierScreen(st: AppState, onPickSaf: () -> Unit) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val safWs = st.workspaces.firstOrNull { it.isSaf }
    var showFreeConfirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { st.refreshDevicePerms() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(title = tr("perm_tier"), leftIcon = Lu.ArrowLeft, onLeft = { st.popBack() })

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WarmCard(
                accentBorder = true,
                onClick = { st.navigate(com.dra.app.vm.Route.PhoneUse) }
            ) {
                val puRev = st.phoneUseRevision
                val puOn = remember(puRev) { st.app.phoneUseConfig.isEnabled() }
                val puTier = remember(puRev) { st.app.phoneUse.effectiveRuntimeTier() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "Phone-use v2 虚拟屏控机中心" else "Phone-use v2 Virtual Display Console",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Txt(
                            value = if (puOn) (if (zh) "当前状态：${puTier.labelZh}" else "Active: ${puTier.labelEn}")
                            else (if (zh) "默认关闭 · 支持 Shizuku 后台虚拟屏、五步向导、局部放大与 30 项基准" else "Default Off · Shizuku VirtualDisplay, 5-step wizard & 30 benchmarks"),
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Pill(
                        text = if (puOn) "T${puTier.level} →" else (if (zh) "配置 →" else "Setup →"),
                        bg = skin.accentSoft,
                        fg = skin.accent
                    )
                }
            }

            WarmCard(
                accentBorder = st.tier == AccessTier.GUARDED,
                onClick = { st.setAccessTier(AccessTier.GUARDED) }
            ) {
                val guardedSelected = st.tier == AccessTier.GUARDED
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (guardedSelected) skin.accent else Color.Transparent)
                            .border(1.5.dp, if (guardedSelected) skin.accent else skin.hair2, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (guardedSelected) {
                            Icon(Lu.Check, contentDescription = tr("active"), tint = skin.on, modifier = Modifier.size(11.dp))
                        }
                    }
                    Txt(value = tr("tier_guarded"), style = T.h3, color = skin.ink, modifier = Modifier.weight(1f))
                    if (guardedSelected) Pill(text = tr("active"), bg = skin.ok.copy(0.15f), fg = skin.ok)
                    Pill(text = tr("recommended"), bg = skin.accentSoft, fg = skin.accent)
                }
                Spacer(Modifier.height(6.dp))
                Txt(value = tr("tier_guarded_desc"), style = T.cap, color = skin.sub)
            }

            WarmCard(
                accentBorder = st.tier == AccessTier.FREE,
                onClick = {
                    if (st.tier != AccessTier.FREE) showFreeConfirm = true
                }
            ) {
                val freeSelected = st.tier == AccessTier.FREE
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(if (freeSelected) skin.accent else Color.Transparent)
                            .border(1.5.dp, if (freeSelected) skin.accent else skin.hair2, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (freeSelected) {
                            Icon(Lu.Check, contentDescription = tr("active"), tint = skin.on, modifier = Modifier.size(11.dp))
                        }
                    }
                    Txt(value = tr("tier_free"), style = T.h3, color = skin.ink, modifier = Modifier.weight(1f))
                    if (freeSelected) Pill(text = tr("active"), bg = skin.ok.copy(0.15f), fg = skin.ok)
                    else Pill(text = if (zh) "高风险" else "High risk", bg = skin.bad.copy(0.12f), fg = skin.bad)
                }
                Spacer(Modifier.height(6.dp))
                Txt(
                    value = if (zh) "免除文件写入、脚本、Shell 命令与无障碍操控的逐次弹窗确认；每轮仍自动保留本地前置备份并记录审计日志。"
                    else "Skips per-step confirmations for file writes, scripts, shell commands, and screen automation. Pre-turn local checkpoints and audit logs remain active.",
                    style = T.cap,
                    color = skin.sub
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(skin.bad.copy(0.07f))
                        .border(0.75.dp, skin.bad.copy(0.28f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Txt(
                        value = if (zh) "高风险免责：因开启完全访问导致的文件误删、应用误触或数据丢失，由用户本人自行承担责任，与 Drawork 维护者无关。"
                        else "High-risk disclaimer: You assume full responsibility for any unintended edits, app actions, or data loss under Full Access; it is not the responsibility of the Drawork maintainers.",
                        style = T.microBold,
                        color = skin.bad
                    )
                }
                if (st.tier == AccessTier.FREE) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "高危/外源触发 4 秒倒计时提醒" else "4s Countdown Warning on High-Risk Ops",
                                style = T.capBold,
                                color = skin.ink
                            )
                            Txt(
                                value = if (zh) "不阻止自由模式全放行：仅在不可逆动作或网页外源触发 Shell/操控前弹窗倒计时（始终自动备份）"
                                else "Non-blocking countdown before irreversible or untrusted-tainted shell/UI actions (backups always kept)",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        DraSoftSwitch(
                            checked = st.freeRiskPromptEnabled,
                            onCheckedChange = { st.toggleFreeRiskPromptEnabled() }
                        )
                    }
                }
            }

            SectionHeader(tr("device_perms_section"))
            val perms = st.devicePerms
            WarmCard(accentBorder = perms.grantedCount < perms.totalCount) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = if (zh) "手机权限总览 (${perms.grantedCount}/${perms.totalCount})" else "Phone Permissions (${perms.grantedCount}/${perms.totalCount})",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "涵盖通知、相机、定位、所有文件、无障碍、电池无限制与悬浮窗，支持按需说明后授权。"
                            else "Notifications, camera, location, all-files, accessibility, battery & overlay — granted cleanly on demand.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Pill(
                        text = if (perms.grantedCount == perms.totalCount) (if (zh) "已全开" else "All ready") else (if (zh) "按需授权" else "Optional"),
                        bg = if (perms.grantedCount == perms.totalCount) skin.ok.copy(0.15f) else skin.accentSoft,
                        fg = if (perms.grantedCount == perms.totalCount) skin.ok else skin.accent
                    )
                }
                Spacer(Modifier.height(8.dp))
                SolidBtn(
                    text = if (zh) "分步引导未授权权限" else "Guided Permission Checklist",
                    modifier = Modifier.fillMaxWidth(),
                    height = 38.dp
                ) { st.requestAllMissingDevicePermsSmart() }
            }

            WarmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(value = if (zh) "位置信息与定位权限" else "Location Access (GPS / Network)", style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "仅在天气、周边检索等位置相关任务中按需申请。" else "Requested only when running location-aware tools.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill(
                        text = if (perms.locationReady) tr("perm_ready") else (if (zh) "可选" else "Optional"),
                        bg = if (perms.locationReady) skin.ok.copy(0.15f) else skin.card2,
                        fg = if (perms.locationReady) skin.ok else skin.sub
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn(if (zh) "说明并授权定位" else "Grant Location", Modifier.weight(1f), height = 36.dp) {
                        st.requestLocationPermission()
                    }
                    OutlineBtn(if (zh) "刷新" else "Refresh", height = 36.dp) { st.refreshDevicePerms() }
                }
            }

            WarmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(value = if (zh) "所有文件与外部目录访问" else "All-Files Storage Access", style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "允许 AI、Python、Node.js 与 Git 直接读写你选择的手机目录。" else "Lets AI, Python, Node.js & Git read/write chosen folders directly.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill(
                        text = if (perms.allFilesReady) tr("perm_ready") else tr("perm_needed"),
                        bg = if (perms.allFilesReady) skin.ok.copy(0.15f) else skin.bad.copy(0.15f),
                        fg = if (perms.allFilesReady) skin.ok else skin.bad
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn(if (zh) "说明并授权文件" else "Grant Files", Modifier.weight(1f), height = 36.dp) {
                        st.requestStorageOrAllFilesPermission()
                    }
                    OutlineBtn(if (zh) "刷新" else "Refresh", height = 36.dp) { st.refreshDevicePerms() }
                }
            }

            WarmCard(accentBorder = perms.accessibilityStalled) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(value = tr("acc_title"), style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (perms.accessibilityStalled) {
                                if (zh) "检测到系统后台策略已将无障碍服务暂停。请先设「电池无限制 + 允许自启动」，再重新切换无障碍。"
                                else "System battery restriction paused Accessibility. Allow unrestricted battery + autostart, then re-toggle."
                            } else {
                                tr("acc_desc")
                            },
                            style = T.micro,
                            color = if (perms.accessibilityStalled) skin.warn else skin.sub
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill(
                        text = when {
                            perms.accessibilityReady -> tr("acc_enabled")
                            perms.accessibilityStalled -> if (zh) "已暂停" else "Paused"
                            else -> tr("acc_disabled")
                        },
                        bg = when {
                            perms.accessibilityReady -> skin.ok.copy(0.15f)
                            perms.accessibilityStalled -> skin.warn.copy(0.16f)
                            else -> skin.bad.copy(0.15f)
                        },
                        fg = when {
                            perms.accessibilityReady -> skin.ok
                            perms.accessibilityStalled -> skin.warn
                            else -> skin.bad
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn(tr("open_settings"), Modifier.weight(1f), height = 38.dp) {
                        st.openAccessibilitySettings()
                    }
                    OutlineBtn(if (zh) "刷新状态" else "Refresh", height = 38.dp) { st.refreshDevicePerms() }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(
                        text = if (perms.batteryUnrestrictedReady) (if (zh) "电池无限制" else "Battery OK") else (if (zh) "关闭省电限制" else "Ignore Battery"),
                        modifier = Modifier.weight(1f),
                        height = 34.dp
                    ) { st.openBatteryOptimizationSettings() }
                    OutlineBtn(
                        text = if (zh) "自启动" else "AutoStart",
                        modifier = Modifier.weight(1f),
                        height = 34.dp
                    ) { st.openAutoStartSettings() }
                    OutlineBtn(
                        text = if (zh) "应用详情" else "App Info",
                        modifier = Modifier.weight(1f),
                        height = 34.dp
                    ) { st.openAppDetailsSettings() }
                }
            }

            WarmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(value = tr("overlay_title"), style = T.bodyBold, color = skin.ink)
                        Spacer(Modifier.height(2.dp))
                        Txt(value = tr("overlay_desc"), style = T.micro, color = skin.sub)
                    }
                    Pill(
                        text = if (perms.overlayReady) tr("perm_ready") else tr("perm_needed"),
                        bg = if (perms.overlayReady) skin.ok.copy(0.15f) else skin.card2,
                        fg = if (perms.overlayReady) skin.ok else skin.sub
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    Pill(
                        text = (if (zh) "通知 " else "Notif ") + if (perms.notificationsReady) (if (zh) "已开" else "On") else (if (zh) "未开" else "Off"),
                        bg = if (perms.notificationsReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.notificationsReady) skin.ok else skin.sub
                    )
                    Pill(
                        text = (if (zh) "相机 " else "Cam ") + if (perms.cameraReady) (if (zh) "已开" else "On") else (if (zh) "未开" else "Off"),
                        bg = if (perms.cameraReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.cameraReady) skin.ok else skin.sub
                    )
                    Pill(
                        text = (if (zh) "定位 " else "Loc ") + if (perms.locationReady) (if (zh) "已开" else "On") else (if (zh) "未开" else "Off"),
                        bg = if (perms.locationReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.locationReady) skin.ok else skin.sub
                    )
                    Pill(
                        text = (if (zh) "电池无限制 " else "Battery ") + if (perms.batteryUnrestrictedReady) (if (zh) "已开" else "On") else (if (zh) "未开" else "Off"),
                        bg = if (perms.batteryUnrestrictedReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.batteryUnrestrictedReady) skin.ok else skin.sub
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(if (zh) "悬浮窗设置" else "Overlay", Modifier.weight(1f), height = 36.dp) {
                        st.openOverlaySettings()
                    }
                    SolidBtn(if (zh) "请求通知/基础权限" else "Request Notif", Modifier.weight(1f), height = 36.dp) {
                        st.requestBasicPhonePermissions()
                    }
                }
            }

            SectionHeader(tr("saf_folder"))
            WarmCard {
                Txt(value = safWs?.name ?: tr("none_selected"), style = T.bodyBold, color = skin.ink)
                Spacer(Modifier.height(4.dp))
                Txt(value = tr("saf_desc"), style = T.cap, color = skin.sub)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn(tr("pick_folder"), Modifier.weight(1f), onClick = onPickSaf)
                    if (safWs != null) OutlineBtn(tr("revoke"), fg = skin.bad) { st.revokeSafFolder() }
                }
            }
        }
    }

    if (showFreeConfirm) {
        FullAccessRiskDialog(
            onDismiss = { showFreeConfirm = false },
            onConfirm = {
                st.setAccessTier(AccessTier.FREE)
                showFreeConfirm = false
            }
        )
    }
}

@Composable
fun FullAccessRiskDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val skin = LocalSkin.current
    var ack by remember { mutableStateOf(false) }
    DraAlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.sheetBg,
        title = { Txt(value = tr("tier_auto_confirm_title"), style = T.h2, color = skin.ink) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Txt(value = tr("tier_auto_confirm_desc"), style = T.cap, color = skin.sub)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(skin.bad.copy(0.07f))
                        .border(0.75.dp, skin.bad.copy(0.28f), RoundedCornerShape(10.dp))
                        .clickable { ack = !ack }
                        .padding(horizontal = 10.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (ack) skin.btn else Color.Transparent)
                            .border(1.dp, if (ack) skin.btn else skin.bad, RoundedCornerShape(4.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (ack) Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(11.dp))
                    }
                    Txt(value = tr("tier_auto_confirm_ack"), style = T.microBold, color = skin.ink, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = { SolidBtn(tr("confirm"), enabled = ack, onClick = onConfirm) },
        dismissButton = { OutlineBtn(tr("cancel"), onClick = onDismiss) }
    )
}

@Composable
fun PermissionPipelineModal(st: AppState) {
    if (!st.showPermPipelineModal) return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val steps = remember(st.devicePerms, st.showPermPipelineModal) {
        st.app.phoneControl.permissionPipelineSteps()
    }
    val brandLabel = remember {
        when (st.app.phoneControl.oemBrand()) {
            "xiaomi" -> "Xiaomi HyperOS / MIUI"
            "oplus" -> "OPPO / OnePlus ColorOS"
            "vivo" -> "vivo / iQOO OriginOS"
            "huawei" -> "Huawei HarmonyOS"
            "honor" -> "Honor MagicOS"
            "samsung" -> "Samsung OneUI"
            else -> "Android Native API"
        }
    }
    val granted = steps.count { it.granted }

    DraAlertDialog(
        onDismissRequest = {
            st.permPipelineActive = false
            st.showPermPipelineModal = false
        },
        containerColor = skin.sheetBg,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Lu.ShieldCheck, contentDescription = null, tint = skin.accent, modifier = Modifier.size(18.dp))
                    Txt(
                        value = if (zh) "原生权限流水线 ($granted/${steps.size})" else "Native Permission Pipeline ($granted/${steps.size})",
                        style = T.h2,
                        color = skin.ink,
                        modifier = Modifier.weight(1f)
                    )
                }
                Pill(text = brandLabel, bg = skin.accentSoft, fg = skin.accent)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Txt(
                    value = if (zh) "全程通过系统/厂商原生 API 精准直达开关，不依赖屏幕点击。点击任意未授权项或直接点击「一键授权下一项」。"
                    else "Opens exact OS/OEM native permission screens via Intent APIs without screen tapping.",
                    style = T.micro,
                    color = skin.sub
                )
                steps.forEachIndexed { idx, s ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (s.granted) skin.ok.copy(alpha = 0.08f) else skin.card2)
                            .border(
                                0.75.dp,
                                if (s.granted) skin.ok.copy(alpha = 0.35f) else skin.hair,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable(enabled = !s.granted) { st.executePermissionStep(s.key) }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(if (s.granted) skin.ok.copy(alpha = 0.16f) else skin.accentSoft),
                            contentAlignment = Alignment.Center
                        ) {
                            if (s.granted) {
                                Icon(Lu.Check, contentDescription = null, tint = skin.ok, modifier = Modifier.size(12.dp))
                            } else {
                                Txt(
                                    value = "${idx + 1}",
                                    style = T.microBold,
                                    color = skin.accent
                                )
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) s.titleZh else s.titleEn,
                                style = T.capBold,
                                color = skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Txt(
                                value = if (zh) s.descZh else s.descEn,
                                style = T.micro,
                                color = skin.sub,
                                maxLines = 2
                            )
                        }
                        Txt(
                            value = if (s.granted) (if (zh) "已开启" else "OK") else (if (zh) "去授权 →" else "Grant →"),
                            style = T.microBold,
                            color = if (s.granted) skin.ok else skin.accent
                        )
                    }
                }
                if (st.app.phoneControl.oemBrand() in setOf("xiaomi", "oplus", "vivo", "huawei", "honor")) {
                    OutlineBtn(
                        text = if (zh) "打开开发者自由小窗/权限辅助页" else "Developer Freeform Settings",
                        modifier = Modifier.fillMaxWidth(),
                        height = 34.dp
                    ) { st.app.phoneControl.openPermissionStep("developer") }
                }
            }
        },
        confirmButton = {
            if (granted < steps.size) {
                SolidBtn(if (zh) "一键拉起下一项" else "Grant Next") {
                    st.advancePermissionPipeline()
                }
            } else {
                SolidBtn(if (zh) "完成" else "Done") {
                    st.permPipelineActive = false
                    st.showPermPipelineModal = false
                }
            }
        },
        dismissButton = {
            OutlineBtn(tr("cancel")) {
                st.permPipelineActive = false
                st.showPermPipelineModal = false
            }
        }
    )
}

@Composable
fun PermissionRationaleModal(st: AppState) {
    val req = st.pendingPermRationale ?: return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    DraAlertDialog(
        onDismissRequest = { st.dismissPendingPermRationale() },
        containerColor = skin.sheetBg,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Lu.ShieldAlert, contentDescription = null, tint = skin.accent, modifier = Modifier.size(18.dp))
                Txt(value = if (zh) req.titleZh else req.titleEn, style = T.h3, color = skin.ink)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Txt(
                    value = if (zh) "为什么需要这项权限" else "Why this is needed",
                    style = T.microBold,
                    color = skin.accent
                )
                Txt(value = if (zh) req.whyZh else req.whyEn, style = T.cap, color = skin.ink)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(skin.card2)
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Txt(value = if (zh) req.missingZh else req.missingEn, style = T.micro, color = skin.sub)
                }
                Txt(value = if (zh) req.revocableZh else req.revocableEn, style = T.micro, color = skin.faint)
            }
        },
        confirmButton = {
            SolidBtn(if (zh) "确认前往授权" else "Continue") {
                st.confirmPendingPermRationale()
            }
        },
        dismissButton = {
            OutlineBtn(if (zh) "暂不开启" else "Not now") {
                st.dismissPendingPermRationale()
            }
        }
    )
}
