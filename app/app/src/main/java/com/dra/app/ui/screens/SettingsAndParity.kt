package com.dra.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import com.dra.app.ui.L
import com.dra.app.harness.AccessTier
import com.dra.app.harness.EngineRuntimes
import com.dra.app.harness.GlobalKernelSettings
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.S
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.AppState
import com.dra.app.vm.Route

/**
 * 19 Tier + 20 Settings + Profile & Sub-screens (Open Source Edition):
 * - ProfileScreen (Local Avatar + Active BYOK Overview + 2x2 Grid + Theme & About)
 * - DiagScreen (Live Python 3.13 / Node 26 / JGit / Shell self-check)
 * - GitManagerScreen (Session-scoped Git status, diff & commit history)
 */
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
                accentBorder = st.tier == AccessTier.GUARDED,
                onClick = { st.setAccessTier(AccessTier.GUARDED) }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(value = tr("tier_guarded"), style = T.h3, color = skin.ink, modifier = Modifier.weight(1f))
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Txt(value = tr("tier_free"), style = T.h3, color = skin.ink, modifier = Modifier.weight(1f))
                    if (st.tier == AccessTier.FREE) Pill(text = tr("active"), bg = skin.ok.copy(0.15f), fg = skin.ok)
                    else Pill(text = if (zh) "高风险" else "High risk", bg = skin.bad.copy(0.12f), fg = skin.bad)
                }
                Spacer(Modifier.height(6.dp))
                Txt(value = tr("tier_free_desc"), style = T.cap, color = skin.sub)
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
                        value = if (zh) "责任声明：开启后发生的文件误删、应用误触、数据丢失或账号异常等一切后果均由用户本人自行承担，与 Drawork 官方无关。" else "Disclaimer: All consequences, data loss, or unintended actions arising from Full Access are solely the user's responsibility and unrelated to Drawork official.",
                        style = T.microBold,
                        color = skin.bad
                    )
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
                            value = if (zh) "涵盖通知、相机、定位、所有文件、无障碍、电池无限制与悬浮窗。" else "Covers notifications, camera, location, all-files, accessibility, battery & overlay.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Pill(
                        text = if (perms.grantedCount == perms.totalCount) (if (zh) "已全开" else "All ready") else (if (zh) "待授权" else "Action"),
                        bg = if (perms.grantedCount == perms.totalCount) skin.ok.copy(0.15f) else skin.accentSoft,
                        fg = if (perms.grantedCount == perms.totalCount) skin.ok else skin.accent
                    )
                }
                Spacer(Modifier.height(8.dp))
                SolidBtn(
                    text = if (zh) "一键拉取并引导权限" else "Request Missing Permissions",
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
                            value = if (zh) "用于本机天气、周边检索及需要位置上下文的自动化任务。" else "Lets Drawork read device coordinates and address for local tasks.",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Pill(
                        text = if (perms.locationReady) tr("perm_ready") else tr("perm_needed"),
                        bg = if (perms.locationReady) skin.ok.copy(0.15f) else skin.bad.copy(0.15f),
                        fg = if (perms.locationReady) skin.ok else skin.bad
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SolidBtn(if (zh) "授权定位权限" else "Grant Location", Modifier.weight(1f), height = 36.dp) {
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
                            value = if (zh) "允许 AI、Python、Node.js 与 Git 直接读写你选择的手机目录。" else "Lets AI, Python, Node.js & Git read/write chosen phone folders directly.",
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
                    SolidBtn(if (zh) "授权文件访问" else "Grant Files", Modifier.weight(1f), height = 36.dp) {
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
                                if (zh) "检测到系统后台策略已将无障碍服务暂停，退出重进会失效。请先设「电池无限制 + 允许自启动」，再重新切换无障碍。"
                                else "System battery restriction paused Accessibility. Allow unrestricted battery + autostart, then re-toggle Accessibility."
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
                        text = if (perms.batteryUnrestrictedReady) (if (zh) "电池无限制 ✓" else "Battery OK ✓") else (if (zh) "关闭省电限制" else "Ignore Battery"),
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
                        text = (if (zh) "通知 " else "Notif ") + if (perms.notificationsReady) "✓" else "✕",
                        bg = if (perms.notificationsReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.notificationsReady) skin.ok else skin.sub
                    )
                    Pill(
                        text = (if (zh) "相机 " else "Cam ") + if (perms.cameraReady) "✓" else "✕",
                        bg = if (perms.cameraReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.cameraReady) skin.ok else skin.sub
                    )
                    Pill(
                        text = (if (zh) "定位 " else "Loc ") + if (perms.locationReady) "✓" else "✕",
                        bg = if (perms.locationReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.locationReady) skin.ok else skin.sub
                    )
                    Pill(
                        text = (if (zh) "电池无限制 " else "Battery ") + if (perms.batteryUnrestrictedReady) "✓" else "✕",
                        bg = if (perms.batteryUnrestrictedReady) skin.ok.copy(0.14f) else skin.card2,
                        fg = if (perms.batteryUnrestrictedReady) skin.ok else skin.sub
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(if (zh) "悬浮窗设置" else "Overlay", Modifier.weight(1f), height = 36.dp) {
                        st.openOverlaySettings()
                    }
                    SolidBtn(if (zh) "请求通知/相机" else "Request Notif/Cam", Modifier.weight(1f), height = 36.dp) {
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
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.card,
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

/**
 * 个人中心（Tab 3，开源纯本地版）：本地头像、自备 API 概览、2×2 快捷矩阵、外观与关于。
 */
@Composable
fun ProfileScreen(
    st: AppState,
    appear: String = S.appear(),
    onAppearChange: ((String) -> Unit)? = null
) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    val zh = LocalLang.current != "en"
    val localVer = remember { st.localVersionName() }
    var showTerms by remember { mutableStateOf(false) }
    val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) st.updateUserAvatar(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
    ) {
        TopBar(
            title = tr("tab_settings"),
            leftIcon = Lu.Menu,
            onLeft = { st.drawerOpen = true },
            rightBadge = "v$localVer"
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // ── 1. 本地数字名片与当前自备模型概览 ──────────────────────────
            item {
                val hasByok = st.hasReadyByokProvider()
                val provCount = st.byokProviders.size
                val modelCount = st.byokProviders.sumOf { it.models.size }
                WarmCard(accentBorder = hasByok, onClick = { st.navigate(Route.Models) }) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(modifier = Modifier.clickable { pickAvatar.launch("image/*") }) {
                            AgentAvatarView(
                                mode = st.effectiveAvatarMode,
                                customBitmap = st.avatarBitmap,
                                size = 56.dp
                            )
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Txt(
                                    value = if (zh) "Drawork Open" else "Drawork Open",
                                    style = T.h3,
                                    color = skin.ink
                                )
                                Pill(
                                    text = "OSS · Apache-2.0",
                                    bg = skin.accentSoft,
                                    fg = skin.accent
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Txt(
                                value = if (hasByok) {
                                    if (zh) "当前模型：${st.activeModelDisplayLabel()}（$provCount 家 / $modelCount 模型）"
                                    else "Active: ${st.activeModelDisplayLabel()} ($provCount providers)"
                                } else {
                                    if (zh) "点击配置或 JSON 导入你的个人 API Key" else "Tap to import your personal API key"
                                },
                                style = T.micro,
                                color = if (hasByok) skin.sub else skin.accent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // ── 2. 2×2 个性快捷矩阵 ─────────────────────────────────────────
            item {
                val hasByok = st.hasReadyByokProvider()
                val modelCount = st.byokProviders.sumOf { it.models.size }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Models) }
                        ) {
                            SoftIconBadge(
                                Lu.Brain,
                                tint = if (hasByok) skin.ok else skin.accent,
                                bg = if (hasByok) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                            )
                            Spacer(Modifier.height(10.dp))
                            Txt(value = if (zh) "模型与 API" else "Models & API", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = if (hasByok) (if (zh) "$modelCount 个自备模型" else "$modelCount BYOK models") else (if (zh) "点击导入 Key" else "Add API Key"),
                                style = T.micro,
                                color = if (hasByok) skin.ok else skin.sub,
                                maxLines = 1
                            )
                        }
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Workspaces) }
                        ) {
                            SoftIconBadge(Lu.FolderOpen, tint = skin.accent, bg = skin.accentSoft)
                            Spacer(Modifier.height(10.dp))
                            Txt(value = if (zh) "工作区目录" else "Workspaces", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = st.activeWorkspace.name,
                                style = T.micro,
                                color = skin.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Tier) }
                        ) {
                            val permReady = st.devicePerms.grantedCount == st.devicePerms.totalCount
                            SoftIconBadge(
                                Lu.ShieldCheck,
                                tint = if (permReady) skin.ok else skin.accent,
                                bg = if (permReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft
                            )
                            Spacer(Modifier.height(10.dp))
                            Txt(value = tr("perm_tier"), style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = "${st.devicePerms.grantedCount}/${st.devicePerms.totalCount} · " +
                                    if (st.tier == AccessTier.FREE) (if (zh) "全权" else "Auto") else (if (zh) "守护" else "Guard"),
                                style = T.micro,
                                color = if (permReady) skin.ok else skin.sub,
                                maxLines = 1
                            )
                        }
                        WarmCard(
                            modifier = Modifier.weight(1f),
                            onClick = { st.navigate(Route.Diag) }
                        ) {
                            SoftIconBadge(Lu.Activity, tint = skin.accent, bg = skin.accentSoft)
                            Spacer(Modifier.height(10.dp))
                            Txt(value = if (zh) "完整环境自检" else "Diagnostics", style = T.bodyBold, color = skin.ink, maxLines = 1)
                            Txt(
                                value = android.os.Build.MODEL.orEmpty().ifBlank { "Android" },
                                style = T.micro,
                                color = skin.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // ── 3. 个性外观直切 ──────────────────────────────────────────────
            item {
                WarmCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (skin.dark) Lu.Moon else Lu.Sun,
                            contentDescription = null,
                            tint = skin.ink,
                            modifier = Modifier.size(16.dp)
                        )
                        Txt(
                            value = if (zh) "界面主题" else "Theme",
                            style = T.bodyBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        listOf("day" to tr("day"), "night" to tr("night"), "auto" to tr("auto")).forEach { (mode, lbl) ->
                            val active = appear == mode
                            Pill(
                                text = lbl,
                                bg = if (active) skin.btn else skin.card2,
                                fg = if (active) skin.on else skin.sub
                            ) {
                                if (onAppearChange != null) onAppearChange(mode)
                                else S.setAppear(ctx, mode)
                            }
                        }
                    }
                }
            }

            // ── 4. 功能列表：关于 · 开源协议 · 系统设置 ──────────────────────
            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Info,
                        title = if (zh) "关于 Drawork Open" else "About Drawork Open",
                        subtitle = if (zh) "v$localVer · 纯本地开源版 · arm64 + x86_64 完整运行时" else "v$localVer · Open Source Edition",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.About) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Scale,
                        title = tr("terms_privacy"),
                        subtitle = tr("terms_privacy_desc"),
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { showTerms = true }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Settings,
                        title = tr("settings"),
                        subtitle = if (zh) "内核样式、离线语音、工作区权限、代理与灵动岛" else "Kernel style, offline voice, permissions, proxy & island",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.Settings) }
                }
            }
        }
    }

    if (showTerms) {
        TermsAndPrivacyDialog(zh = zh) { showTerms = false }
    }
}

/**
 * 关于 Drawork Open（个人 -> 关于）
 */
@Composable
fun AboutScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val localVer = remember { st.localVersionName() }
    var showTerms by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "关于 Drawork Open" else "About Drawork Open",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = "v$localVer"
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                WarmCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AgentAvatarView(
                            mode = "logo",
                            customBitmap = null,
                            size = 64.dp
                        )
                        Txt(value = "Drawork Open", style = T.h2, color = skin.ink)
                        Pill(text = "v$localVer · Apache-2.0", bg = skin.accentSoft, fg = skin.accent)
                        Txt(
                            value = if (zh) "纯本地开源 Android AI 执行引擎 —— 自备多模型并发对比、完整 Python 3.13 + Node.js v26 + JGit 工具链、离线语音与无障碍自动化。"
                            else "Open-source on-device Android AI studio with multi-model concurrency, full Python 3.13 + Node.js v26 + JGit runtimes, offline voice & Accessibility automation.",
                            style = T.cap,
                            color = skin.sub
                        )
                    }
                }
            }

            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Brain,
                        title = if (zh) "个人模型与 API 管理" else "BYOK Model Providers",
                        subtitle = if (zh) "支持 OpenAI / Anthropic / DeepSeek / Ollama 与多模型并发" else "OpenAI, Anthropic, DeepSeek, Ollama & multi-model compare",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { st.navigate(Route.Models) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Scale,
                        title = tr("terms_privacy"),
                        subtitle = tr("terms_privacy_desc"),
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { showTerms = true }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Activity,
                        title = tr("diagnostics"),
                        subtitle = if (zh) "查看 arm64/x86_64 完整运行时、Python/Node/JGit 自检" else "Hardware & full runtime diagnostics",
                        iconTint = skin.ink,
                        iconBg = skin.card2
                    ) { st.navigate(Route.Diag) }
                }
            }
        }
    }

    if (showTerms) {
        TermsAndPrivacyDialog(zh = zh) { showTerms = false }
    }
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

    AlertDialog(
        onDismissRequest = {
            st.permPipelineActive = false
            st.showPermPipelineModal = false
        },
        containerColor = skin.card,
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
                            Txt(
                                value = if (s.granted) "✓" else "${idx + 1}",
                                style = T.microBold,
                                color = if (s.granted) skin.ok else skin.accent
                            )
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
fun SettingsScreen(
    st: AppState,
    appear: String,
    scaleKey: String,
    onAppearChange: (String) -> Unit,
    onLangChange: (String) -> Unit,
    onScaleChange: (String) -> Unit
) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    LaunchedEffect(Unit) { st.refreshDevicePerms() }
    var showConfirmClear by remember { mutableStateOf(false) }
    var showTermsDialog by remember { mutableStateOf(false) }
    var showProxyDialog by remember { mutableStateOf(false) }
    var proxyInputMode by remember(st.proxyMode) { mutableStateOf(st.proxyMode) }
    var proxyInputHost by remember(st.proxyHost) { mutableStateOf(st.proxyHost) }
    var proxyInputPort by remember(st.proxyPort) { mutableStateOf(st.proxyPort.toString()) }
    var proxyTesting by remember { mutableStateOf(false) }
    var proxyTestResult by remember { mutableStateOf("") }
    var customDirDraft by remember(st.customGlobalDirective) { mutableStateOf(st.customGlobalDirective) }

    LaunchedEffect(Unit) { st.refreshProxyStatus() }

    val localVer = remember { st.localVersionName() }
    Column(
        Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("settings"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightBadge = "v$localVer"
        )

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { SectionHeader(if (zh) "全局内核与回复样式（切换模型不失效）" else "Global Kernel & Reply Style") }
            item {
                WarmCard {
                    Txt(
                        value = if (zh) "回复排版样式预设" else "Reply Layout Style",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Txt(
                        value = if (zh) "同时作用于系统提示词与端侧排版渲染，自动对齐表格并防止长文挤成一坨。" else "Controls both prompt structure and on-device Markdown layout.",
                        style = T.micro,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(8.dp))
                    val presets = listOf(
                        GlobalKernelSettings.STYLE_MAGAZINE to (if (zh) "极简杂志风" else "Magazine"),
                        GlobalKernelSettings.STYLE_ENGINEERING to (if (zh) "紧凑工程风" else "Engineering"),
                        GlobalKernelSettings.STYLE_REPORT to (if (zh) "清晰报告风" else "Report")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        presets.forEach { (key, label) ->
                            val selected = st.replyStylePreset == key
                            Surface(
                                onClick = {
                                    st.updateReplyStylePreset(key)
                                    st.showToast(if (zh) "已切换回复样式：$label" else "Style set: $label")
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) skin.accentSoft else skin.card2,
                                border = BorderStroke(if (selected) 1.dp else 0.6.dp, if (selected) skin.accent else skin.hair)
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Txt(
                                        value = label,
                                        style = T.microBold,
                                        color = if (selected) skin.accent else skin.ink,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(0.7.dp).background(skin.hair))
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                st.updateConciseActionFirst(!st.conciseActionFirst)
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "干实事少说废话（行动优先内核）" else "Action-First Concise Mode",
                                style = T.capBold,
                                color = skin.ink
                            )
                            Txt(
                                value = if (zh) "禁寒暄废话、直接调工具拿结果，对全部自备模型与子智能体生效。" else "No fluff; act directly across all BYOK models & Subagents.",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Pill(
                            text = if (st.conciseActionFirst) (if (zh) "已开启" else "ON") else (if (zh) "已关闭" else "OFF"),
                            bg = if (st.conciseActionFirst) skin.ok.copy(0.15f) else skin.card2,
                            fg = if (st.conciseActionFirst) skin.ok else skin.faint
                        ) { st.updateConciseActionFirst(!st.conciseActionFirst) }
                    }

                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(0.7.dp).background(skin.hair))
                    Spacer(Modifier.height(10.dp))

                    Txt(
                        value = if (zh) "全局附加指令（跨模型持久化注入）" else "Custom Global Directive",
                        style = T.capBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Txt(
                        value = if (zh) "填写你希望模型与子智能体长期遵守的风格或输出约定。" else "Injected into every turn across BYOK models and Subagents.",
                        style = T.micro,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(8.dp))
                    WarmInput(
                        value = customDirDraft,
                        onValueChange = { customDirDraft = it },
                        placeholder = if (zh) "例如：所有方案优先给表格对比；代码改动必须附带验证命令…" else "e.g. Prefer comparison tables and exact verification commands…",
                        singleLine = false
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(
                            text = if (zh) "保存全局指令" else "Save Directive",
                            modifier = Modifier.weight(1f),
                            height = 36.dp
                        ) {
                            st.updateCustomGlobalDirective(customDirDraft)
                            st.showToast(if (zh) "已保存全局内核指令，切换模型也会持续生效" else "Global directive saved")
                        }
                        if (customDirDraft.isNotBlank() || st.customGlobalDirective.isNotBlank()) {
                            OutlineBtn(if (zh) "清空" else "Clear", height = 36.dp) {
                                customDirDraft = ""
                                st.updateCustomGlobalDirective("")
                                st.showToast(if (zh) "已清空自定义指令" else "Cleared")
                            }
                        }
                    }
                }
            }

            item { SectionHeader(if (zh) "模型服务与个人 API（BYOK）" else "Model Providers (BYOK)") }
            item {
                val hasByok = st.hasReadyByokProvider()
                val provCount = st.byokProviders.size
                val modelCount = st.byokProviders.sumOf { it.models.size }
                GroupedCard {
                    GroupedRow(
                        icon = Lu.Brain,
                        title = if (zh) "个人模型列表与 API 导入" else "Personal Model Providers & API Import",
                        subtitle = if (provCount > 0) {
                            if (zh) "已导入 $provCount 家提供商（$modelCount 个模型） · 当前：${st.activeModelDisplayLabel()}"
                            else "$provCount provider(s) ($modelCount models) · Active: ${st.activeModelDisplayLabel()}"
                        } else {
                            if (zh) "接入 OpenAI / Anthropic / DeepSeek / Ollama 或 JSON 导入模型列表"
                            else "Add OpenAI, Anthropic, DeepSeek, Ollama, or import JSON model lists"
                        },
                        iconTint = if (hasByok) skin.ok else skin.accent,
                        iconBg = if (hasByok) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = if (hasByok) (if (zh) "已配置" else "Ready") else if (provCount > 0) "$provCount 家" else (if (zh) "去配置" else "Setup"),
                                bg = if (hasByok) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                                fg = if (hasByok) skin.ok else skin.accent
                            )
                        }
                    ) { st.navigate(Route.Models) }
                }
            }

            item { SectionHeader(if (zh) "离线语音与网络代理" else "Offline Voice & Network Proxy") }
            item {
                val proxySubtitle = when {
                    st.proxyMode == "direct" -> if (zh) "已设为直连模式" else "Direct mode (proxy disabled)"
                    st.activeProxyLabel.isNotBlank() -> if (zh) "已连代理 ${st.activeProxyLabel}" else "Proxy active ${st.activeProxyLabel}"
                    st.proxyMode == "manual" && st.proxyHost.isNotBlank() -> "${st.proxyHost}:${st.proxyPort}"
                    else -> if (zh) "自动探测本地代理 / 点击设置 IP 与端口" else "Auto local tunnel / Tap to set IP & port"
                }
                val proxyConnected = st.activeProxyLabel.isNotBlank()
                GroupedCard {
                    GroupedRow(
                        icon = Lu.AudioLines,
                        title = if (zh) "离线语音识别引擎（SenseVoice）" else "Offline Voice ASR (SenseVoice)",
                        subtitle = when {
                            st.asrDownloading -> if (zh) {
                                "正在下载 ${(st.asrDownloadFraction * 100f).toInt()}%（${String.format("%.1f", st.asrDownloadDoneMb)} / ${String.format("%.1f", st.asrDownloadTotalMb)} MB）"
                            } else {
                                "Downloading ${(st.asrDownloadFraction * 100f).toInt()}%"
                            }
                            st.asrModelReady -> if (zh) "已就绪 · 本地离线秒转文字，支持中英粤日韩混说与自动标点" else "Ready · 100% offline multilingual ASR with punctuation"
                            else -> if (zh) "点击下载 ~226 MB 离线模型，支持按住发语音自动转文字" else "Download ~226 MB offline model for voice messages"
                        },
                        iconTint = if (st.asrModelReady) skin.ok else skin.accent,
                        iconBg = if (st.asrModelReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = when {
                                    st.asrDownloading -> "${(st.asrDownloadFraction * 100f).toInt()}%"
                                    st.asrModelReady -> if (zh) "已就绪" else "Ready"
                                    else -> if (zh) "下载" else "Get"
                                },
                                bg = if (st.asrModelReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                                fg = if (st.asrModelReady) skin.ok else skin.accent
                            )
                        }
                    ) {
                        st.refreshOfflineAsrState()
                        st.showAsrDownloadDialog = true
                    }
                    GroupDivider()
                    val vs = st.voiceState
                    GroupedRow(
                        icon = Lu.Volume2,
                        title = if (zh) "离线语音朗读引擎（MeloTTS）" else "Offline Reply Speech (MeloTTS)",
                        subtitle = when {
                            vs.ttsDownloading -> if (zh) {
                                "正在下载 ${(vs.ttsDownloadFraction * 100f).toInt()}%（${String.format("%.1f", vs.ttsDownloadDoneMb)} / ${String.format("%.1f", vs.ttsDownloadTotalMb)} MB）"
                            } else {
                                "Downloading ${(vs.ttsDownloadFraction * 100f).toInt()}%"
                            }
                            vs.ttsModelReady -> if (zh) "已就绪 · 本地离线中英自然朗读 AI 回复，不依赖系统引擎" else "Ready · 100% offline bilingual neural TTS"
                            else -> if (zh) "点击下载 ~71 MB 离线模型，支持任意国内机型一键朗读回复" else "Download ~71 MB offline model to read AI replies aloud"
                        },
                        iconTint = if (vs.ttsModelReady) skin.ok else skin.accent,
                        iconBg = if (vs.ttsModelReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = when {
                                    vs.ttsDownloading -> "${(vs.ttsDownloadFraction * 100f).toInt()}%"
                                    vs.ttsModelReady -> if (zh) "已就绪" else "Ready"
                                    else -> if (zh) "下载" else "Get"
                                },
                                bg = if (vs.ttsModelReady) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                                fg = if (vs.ttsModelReady) skin.ok else skin.accent
                            )
                        }
                    ) {
                        st.refreshOfflineAsrState()
                        vs.showTtsDownloadDialog = true
                    }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.ShieldAlert,
                        title = if (zh) "崩溃日志与一键诊断包" else "Crash Logs & Diagnostics",
                        subtitle = if (zh) "自动捕获闪退堆栈，一键复制诊断信息排障" else "Auto-captured crash traces & diagnostic bundle",
                        iconTint = skin.sub,
                        iconBg = skin.card2,
                        trailing = {
                            Pill(text = if (zh) "复制诊断" else "Copy", bg = skin.card2, fg = skin.ink)
                        }
                    ) { st.copyCrashDiagnostics() }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Globe,
                        title = if (zh) "海外社媒代理 (TikTok / YouTube / IG)" else "Overseas Proxy (TikTok / YT / IG)",
                        subtitle = proxySubtitle,
                        iconTint = if (proxyConnected) skin.ok else skin.accent,
                        iconBg = if (proxyConnected) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Pill(
                                text = if (proxyConnected) (if (zh) "在线" else "Active") else (if (zh) "配置" else "Setup"),
                                bg = if (proxyConnected) skin.ok.copy(0.14f) else skin.accentSoft,
                                fg = if (proxyConnected) skin.ok else skin.accent
                            )
                        }
                    ) {
                        proxyInputMode = st.proxyMode
                        proxyInputHost = st.proxyHost
                        proxyInputPort = st.proxyPort.toString()
                        proxyTestResult = ""
                        showProxyDialog = true
                    }
                }
            }

            item { SectionHeader(tr("ws_perm_section")) }
            item {
                GroupedCard {
                    GroupedRow(
                        icon = Lu.ShieldCheck,
                        title = tr("perm_tier"),
                        subtitle = "${st.devicePerms.grantedCount}/${st.devicePerms.totalCount} " +
                            (if (zh) "项手机权限已就绪" else "phone perms ready") +
                            " · " + (if (st.devicePerms.accessibilityReady) tr("acc_enabled") else tr("acc_disabled")),
                        iconTint = if (st.devicePerms.grantedCount == st.devicePerms.totalCount) skin.ok else skin.accent,
                        iconBg = if (st.devicePerms.grantedCount == st.devicePerms.totalCount) skin.ok.copy(alpha = 0.14f) else skin.accentSoft,
                        trailing = {
                            Txt(
                                value = if (st.tier == AccessTier.FREE) tr("tier_free") else tr("tier_guarded"),
                                style = T.capBold,
                                color = skin.accent
                            )
                        }
                    ) { st.navigate(Route.Tier) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.FolderOpen,
                        title = tr("workspaces"),
                        subtitle = st.activeWorkspace.name
                    ) { st.navigate(Route.Workspaces) }
                    GroupDivider()
                    GroupedRow(
                        icon = Lu.Workflow,
                        title = if (zh) "Git 管理器（分会话）" else "Git Manager (Per Session)",
                        subtitle = if (zh) "查看各会话所属工作区的分支、改动 Diff 与提交历史" else "Inspect branch, diffs & commits per session workspace",
                        iconTint = skin.accent,
                        iconBg = skin.accentSoft
                    ) { st.navigate(Route.GitManager(st.currentSessionId)) }
                }
            }

            item { SectionHeader(tr("appear_section")) }
            item {
                val lang = LocalLang.current
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("day" to tr("day"), "night" to tr("night"), "auto" to tr("auto")).forEach { (m, label) ->
                            Pill(label, if (appear == m) skin.btn else skin.card2, if (appear == m) skin.on else skin.sub) { onAppearChange(m) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pill("中文", if (lang == "zh") skin.btn else skin.card2, if (lang == "zh") skin.on else skin.sub) { onLangChange("zh") }
                        Pill("English", if (lang == "en") skin.btn else skin.card2, if (lang == "en") skin.on else skin.sub) { onLangChange("en") }
                        Spacer(Modifier.weight(1f))
                        listOf("S", "M", "L").forEach { k ->
                            Pill(k, if (scaleKey == k) skin.accentSoft else skin.card2, if (scaleKey == k) skin.accent else skin.sub) { onScaleChange(k) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(
                            value = if (zh) "最大并发会话" else "Max concurrent turns",
                            style = T.cap,
                            color = skin.sub,
                            modifier = Modifier.weight(1f)
                        )
                        listOf(1, 2, 4, 6).forEach { cap ->
                            Pill(
                                text = "$cap",
                                bg = if (st.maxConcurrentTurns == cap) skin.btn else skin.card2,
                                fg = if (st.maxConcurrentTurns == cap) skin.on else skin.sub
                            ) { st.setMaxConcurrentTurnsLimit(cap) }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt(
                            value = if (zh) "回复思考过程" else "Thinking process",
                            style = T.capBold,
                            color = skin.sub,
                            modifier = Modifier.weight(1f)
                        )
                        Pill(
                            text = if (st.showThinkingInline) (if (zh) "默认展开" else "Expanded") else (if (zh) "默认隐藏" else "Hidden"),
                            bg = if (st.showThinkingInline) skin.btn else skin.card2,
                            fg = if (st.showThinkingInline) skin.on else skin.sub
                        ) { st.toggleThinkingInline() }
                    }
                }
            }

            item { SectionHeader(if (zh) "灵动岛、通知音与桌面角标" else "Dynamic Island, Sound & Badges") }
            item {
                WarmCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "消息通知提示音" else "Message Notification Sound", style = T.bodyBold, color = skin.ink)
                            Txt(
                                value = if (zh) "收到新消息、任务完成、定时提醒或需确认时发出提示音（前台与后台均生效）" else "Play chime when new replies, scheduled alerts, or approvals arrive (foreground & background)",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Switch(checked = st.notifSoundEnabled, onCheckedChange = { st.toggleNotifSound() })
                    }
                    if (st.notifSoundEnabled) {
                        Spacer(Modifier.height(8.dp))
                        val styleOptions = listOf(
                            com.dra.app.harness.MessageSoundEngine.STYLE_CHIME to (if (zh) "清脆双音" else "Crisp Chime"),
                            com.dra.app.harness.MessageSoundEngine.STYLE_SOFT to (if (zh) "柔和叮咚" else "Soft Bell"),
                            com.dra.app.harness.MessageSoundEngine.STYLE_SYSTEM to (if (zh) "系统默认" else "System Default")
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            styleOptions.forEach { (id, label) ->
                                val sel = st.notifSoundStyle == id
                                Pill(
                                    text = label,
                                    bg = if (sel) skin.btn else skin.card2,
                                    fg = if (sel) skin.on else skin.sub
                                ) { st.updateNotifSoundStyle(id) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Pill(
                                text = if (zh) "试听提示音" else "Test Sound",
                                bg = skin.accentSoft,
                                fg = skin.accent
                            ) { st.previewNotifSound() }
                            Pill(
                                text = if (zh) "系统通道铃声设置 →" else "Channel Sound →",
                                bg = skin.card2,
                                fg = skin.ink
                            ) { st.openNotifChannelSettings() }
                        }
                        val notifVol = st.notifStreamVolume()
                        val chReady = st.isNotifChannelSoundReady()
                        if (notifVol <= 0) {
                            Spacer(Modifier.height(6.dp))
                            Txt(
                                value = if (zh) "⚠ 当前手机「通知音量」为 0，请按音量键调大通知音量以免静音。" else "⚠ System notification volume is 0.",
                                style = T.micro,
                                color = skin.warn
                            )
                        } else if (st.devicePerms.notificationsReady && !chReady) {
                            Spacer(Modifier.height(6.dp))
                            Txt(
                                value = if (zh) "⚠ 系统通知通道当前未开启响铃，点击上方「系统通道铃声设置」开启即可。" else "⚠ OS notification channel sound is muted; tap Channel Sound to enable.",
                                style = T.micro,
                                color = skin.warn
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "桌面图标未读角标" else "Launcher Icon Badge", style = T.bodyBold, color = skin.ink)
                            Txt(value = if (zh) "适配小米/华为/荣耀/OPPO/vivo/三星桌面未读数字" else "Sync unread count badge across Android OEM launchers", style = T.micro, color = skin.sub)
                        }
                        Switch(checked = st.badgeEnabled, onCheckedChange = { st.toggleBadgeCount() })
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = if (zh) "系统实况灵动岛与步骤进度" else "System Live Island & Steps", style = T.bodyBold, color = skin.ink)
                            Txt(
                                value = if (st.devicePerms.notificationsReady) (if (zh) "调用系统灵动岛/流体云/原子岛展示实时步骤，点击即可展开任务面板" else "Uses OS native Live Updates / Focus island to show steps")
                                else (if (zh) "需先允许通知权限才能展示系统灵动岛进度" else "Allow notification permission for Live Island"),
                                style = T.micro,
                                color = if (st.devicePerms.notificationsReady) skin.sub else skin.warn
                            )
                        }
                        Switch(checked = st.floatingIslandEnabled, onCheckedChange = { st.toggleFloatingIsland() })
                    }
                    if (!st.devicePerms.notificationsReady) {
                        Spacer(Modifier.height(8.dp))
                        Pill(
                            text = if (zh) "开启系统通知权限 →" else "Grant Notifications →",
                            bg = skin.accentSoft,
                            fg = skin.accent
                        ) { st.requestBasicPhonePermissions() }
                    }
                }
            }

            item { SectionHeader(tr("diag_section")) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GroupedCard {
                        GroupedRow(
                            icon = Lu.Scale,
                            title = tr("terms_privacy"),
                            subtitle = tr("terms_privacy_desc"),
                            iconTint = skin.accent,
                            iconBg = skin.accentSoft
                        ) { showTermsDialog = true }
                        GroupDivider()
                        GroupedRow(
                            icon = Lu.Activity,
                            title = tr("diagnostics"),
                            subtitle = if (zh) "完整工具环境 (arm64 + x86_64) 与硬件自检" else "Full tool runtime & hardware self-check"
                        ) { st.navigate(Route.Diag) }
                    }
                    OutlineBtn(tr("clear_data"), Modifier.fillMaxWidth(), fg = skin.bad) { showConfirmClear = true }
                }
            }
        }
    }

    if (showProxyDialog) {
        AlertDialog(
            onDismissRequest = { showProxyDialog = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "海外社媒网络代理" else "Overseas Proxy Bridge", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Txt(
                        value = if (zh) "手机无 VPN 时可复用电脑代理：USB 线连电脑用 adb reverse，或填写电脑局域网 IP + 端口（如 7890）。"
                        else "Reuse PC proxy without a phone VPN: USB adb reverse or PC LAN IP + port (e.g. 7890).",
                        style = T.cap,
                        color = skin.sub
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "auto" to (if (zh) "自动探测" else "Auto"),
                            "manual" to (if (zh) "电脑IP" else "Manual"),
                            "direct" to (if (zh) "直连" else "Direct")
                        ).forEach { (k, label) ->
                            Pill(
                                text = label,
                                bg = if (proxyInputMode == k) skin.btn else skin.card2,
                                fg = if (proxyInputMode == k) skin.on else skin.sub
                            ) { proxyInputMode = k }
                        }
                    }
                    if (proxyInputMode == "manual") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(2f)) {
                                WarmInput(value = proxyInputHost, onValueChange = { proxyInputHost = it }, placeholder = "192.168.1.x")
                            }
                            Box(Modifier.weight(1f)) {
                                WarmInput(value = proxyInputPort, onValueChange = { proxyInputPort = it }, placeholder = "7890")
                            }
                        }
                    }
                    OutlineBtn(
                        text = if (proxyTesting) (if (zh) "探测与测试 YouTube / TikTok 中…" else "Testing YouTube / TikTok…")
                        else (if (zh) "一键测试 YouTube / TikTok 连通" else "Test YouTube & TikTok"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (!proxyTesting) {
                            st.updateProxyConfig(proxyInputMode, proxyInputHost, proxyInputPort.toIntOrNull() ?: 7890)
                            proxyTesting = true
                            st.testProxyAndOverseas { res ->
                                proxyTestResult = res
                                proxyTesting = false
                            }
                        }
                    }
                    if (proxyTestResult.isNotBlank()) {
                        QuoteCard {
                            Txt(value = proxyTestResult, style = T.micro, color = skin.ink2)
                        }
                    }
                }
            },
            confirmButton = {
                SolidBtn(tr("confirm")) {
                    st.updateProxyConfig(proxyInputMode, proxyInputHost, proxyInputPort.toIntOrNull() ?: 7890)
                    showProxyDialog = false
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showProxyDialog = false } }
        )
    }

    if (showConfirmClear) {
        AlertDialog(
            onDismissRequest = { showConfirmClear = false },
            containerColor = skin.card,
            title = { Txt(value = tr("clear_data"), style = T.h2, color = skin.ink) },
            text = { Txt(value = tr("clear_confirm_msg"), style = T.body, color = skin.sub) },
            confirmButton = {
                SolidBtn(tr("confirm")) { st.clearAllLocalData(); showConfirmClear = false }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showConfirmClear = false } }
        )
    }

    if (showTermsDialog) {
        TermsAndPrivacyDialog(zh = zh) { showTermsDialog = false }
    }
}

@Composable
private fun TermsAndPrivacyDialog(zh: Boolean, onDismiss: () -> Unit) {
    val skin = LocalSkin.current
    var tab by remember { mutableIntStateOf(0) } // 0: EULA, 1: Privacy Boundary
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.card,
        title = { Txt(value = tr("terms_privacy"), style = T.h2, color = skin.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(
                        text = if (zh) "开源协议 (Apache-2.0)" else "License (Apache-2.0)",
                        bg = if (tab == 0) skin.btn else skin.card2,
                        fg = if (tab == 0) skin.on else skin.sub
                    ) { tab = 0 }
                    Pill(
                        text = if (zh) "本地 / API 边界" else "Data Boundaries",
                        bg = if (tab == 1) skin.btn else skin.card2,
                        fg = if (tab == 1) skin.on else skin.sub
                    ) { tab = 1 }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(14.dp))
                        .background(skin.card2)
                        .padding(12.dp)
                ) {
                    if (tab == 0) {
                        Txt(value = L.TERMS_TEXT_ZH, style = T.cap, color = skin.ink)
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Txt(
                                value = if (zh) "本机设备端留存（默认不上云）" else "On-Device Local Data",
                                style = T.capBold,
                                color = skin.ok
                            )
                            L.PRIVACY_LOCAL_BOUNDARY.forEach { line ->
                                Txt(value = "• $line", style = T.cap, color = skin.ink)
                            }
                            Spacer(Modifier.height(4.dp))
                            Txt(
                                value = if (zh) "云端必要交互（经 TLS 传输）" else "Cloud Interaction (TLS)",
                                style = T.capBold,
                                color = skin.accent
                            )
                            L.PRIVACY_CLOUD_BOUNDARY.forEach { line ->
                                Txt(value = "• $line", style = T.cap, color = skin.ink)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { SolidBtn(tr("confirm"), onClick = onDismiss) }
    )
}

/**
 * Extended Desktop-Parity Subscreen: Real Live Runtime Self-Check.
 */
@Composable
fun DiagScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val clip = LocalClipboardManager.current
    LaunchedEffect(Unit) { if (st.diagReport == null) st.runSelfCheck() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("diagnostics"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.RefreshCw,
            onRight = { st.runSelfCheck() }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val d = st.diagReport
            if (st.diagBusy || d == null) {
                WarmCard { Txt(value = tr("diag_probing"), style = T.body, color = skin.sub) }
            } else {
                d.device?.let { dev ->
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Txt(
                                value = if (zh) "手机硬件与系统画像" else "Device Hardware Profile",
                                style = T.bodyBold,
                                color = skin.ink,
                                modifier = Modifier.weight(1f)
                            )
                            Pill(
                                text = if (dev.is64Bit) "64-bit" else "32-bit",
                                bg = skin.accent.copy(0.14f),
                                fg = skin.accent
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        val ramStr = if (dev.totalRamMb > 0) "${dev.availRamMb}MB 可用 / ${dev.totalRamMb}MB" else "未知"
                        Txt(value = "机型: ${dev.manufacturer} ${dev.model} (${dev.brand})", style = T.micro, color = skin.ink2)
                        Txt(value = "系统: Android ${dev.androidRelease} (SDK ${dev.sdkInt}) · ABI ${dev.abi}", style = T.micro, color = skin.ink2)
                        Txt(value = "算力: ${dev.cpuCores} 核 CPU · 内存 $ramStr", style = T.micro, color = skin.ink2)
                        Txt(value = "存储: ${dev.storageMode}", style = T.micro, color = skin.ink2)
                        val binStr = dev.availableBinaries.entries.joinToString("  ") { (k, v) -> "$k:${if (v) "✓" else "✕"}" }
                        Txt(value = "系统命令: $binStr", style = T.mono, color = skin.sub)
                    }
                }

                d.recommendedEnv?.let { rec ->
                    WarmCard(accentBorder = true) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = if (zh) "智能环境自适应 (${rec.tier.uppercase()})" else "Adaptive Environment (${rec.tier})",
                                    style = T.bodyBold,
                                    color = skin.ink
                                )
                                Txt(value = rec.summary, style = T.micro, color = skin.sub)
                            }
                            Switch(
                                checked = st.autoAdaptEnv,
                                onCheckedChange = { st.setAutoAdaptEnvEnabled(it) }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Txt(
                            value = "当前生效: 并发=${st.maxConcurrentTurns} · Shell超时=${st.adaptiveShellTimeoutSec}s · 脚本超时=${st.adaptiveScriptTimeoutSec}s",
                            style = T.microBold,
                            color = skin.accent
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlineBtn(if (zh) "应用推荐配置" else "Apply Recommended", height = 30.dp) {
                                st.applyAdaptiveRecommendation(rec)
                                st.showToast(if (zh) "已应用推荐运行环境" else "Applied recommended profile")
                            }
                            listOf(15 to 25, 20 to 35, 30 to 45).forEach { (sh, sc) ->
                                val active = st.adaptiveShellTimeoutSec == sh && st.adaptiveScriptTimeoutSec == sc
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (active) skin.accent else skin.card2)
                                        .border(1.dp, if (active) skin.accent else skin.hair, RoundedCornerShape(8.dp))
                                        .clickable {
                                            st.setAutoAdaptEnvEnabled(false)
                                            st.updateRuntimeTimeouts(sh, sc)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Txt(value = "${sh}s / ${sc}s", style = T.microBold, color = if (active) skin.on else skin.ink)
                                }
                            }
                        }
                    }
                }

                WarmCard {
                    Txt(value = "${tr("diag_env")} (${d.abi})", style = T.bodyBold, color = skin.ink)
                    Spacer(Modifier.height(6.dp))
                    DiagLine(tr("diag_py"), d.pythonReady, d.pythonVersion.ifBlank { d.pythonDetails["error"].orEmpty() }, tr("ready"), tr("fail"))
                    DiagLine(tr("diag_node"), d.nodeReady, d.nodeVersion, tr("ready"), tr("fail"))
                    DiagLine(tr("diag_git"), d.jgitReady, tr("diag_git_desc"), tr("ready"), tr("fail"))
                    DiagLine(tr("diag_shell"), d.shellReady, d.shellOutput.replace('\n', ' '), tr("ready"), tr("fail"))
                }

                WarmCard {
                    val imports = d.pythonDetails.filterKeys { it.startsWith("IMPORT:") }
                    val okCount = imports.count { it.value == "ok" }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Txt(value = tr("diag_modules"), style = T.capBold, color = skin.sub, modifier = Modifier.weight(1f))
                        if (imports.isNotEmpty()) {
                            Pill(
                                text = "$okCount/${imports.size}",
                                bg = if (okCount == imports.size) skin.ok.copy(0.15f) else skin.bad.copy(0.15f),
                                fg = if (okCount == imports.size) skin.ok else skin.bad
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    d.pythonDetails.forEach { (k, v) ->
                        val isImport = k.startsWith("IMPORT:")
                        val col = when {
                            v == "ok" -> skin.ok
                            isImport -> skin.bad
                            else -> skin.ink2
                        }
                        Txt(value = "$k: $v", style = T.mono, color = col)
                    }
                }

                val copiedToast = tr("diag_copied")
                SolidBtn(tr("copy_diag"), Modifier.fillMaxWidth()) {
                    val devLine = d.device?.let { "Device=${it.manufacturer} ${it.model} SDK=${it.sdkInt} Cores=${it.cpuCores} RAM=${it.totalRamMb}MB\n" } ?: ""
                    val txt = "${devLine}ABI=${d.abi}\nPy=${d.pythonReady} ${d.pythonVersion}\nNode=${d.nodeReady} ${d.nodeVersion}\nJGit=${d.jgitReady}\nShell=${d.shellOutput}"
                    clip.setText(AnnotatedString(txt))
                    st.showToast(copiedToast)
                }
            }
        }
    }
}

@Composable
private fun DiagLine(name: String, ok: Boolean, detail: String, readyLabel: String, failLabel: String) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(text = if (ok) readyLabel else failLabel, bg = if (ok) skin.ok.copy(0.15f) else skin.bad.copy(0.15f), fg = if (ok) skin.ok else skin.bad)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Txt(value = name, style = T.bodyBold, color = skin.ink)
            if (detail.isNotBlank()) Txt(value = detail, style = T.micro, color = skin.faint)
        }
    }
}

/**
 * Dedicated Session-Scoped Git Manager accessible from Settings and Thread menu.
 * Cleanly separates repositories, branches, diffs, and commits per session & bound workspace.
 */
@Composable
fun GitManagerScreen(st: AppState, initialSessionId: String? = null) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val scope = rememberCoroutineScope()

    val sessions = st.sessions
    var selectedSessionId by remember(initialSessionId, sessions.size) {
        mutableStateOf(
            initialSessionId?.takeIf { id -> sessions.any { it.id == id } }
                ?: st.currentSessionId.takeIf { id -> sessions.any { it.id == id } }
                ?: sessions.firstOrNull()?.id.orEmpty()
        )
    }
    val selectedSession = sessions.firstOrNull { it.id == selectedSessionId }
    val selectedWs = remember(selectedSessionId, selectedSession?.workspaceId, st.workspaces) {
        if (selectedSessionId.isNotBlank()) st.workspaceInfoForSession(selectedSessionId) else st.activeWorkspace
    }

    var snapshot by remember { mutableStateOf<EngineRuntimes.GitRepoSnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var showDiff by remember { mutableStateOf(false) }
    var showCommitDialog by remember { mutableStateOf(false) }
    var commitMsg by remember { mutableStateOf("") }
    var showBranchDialog by remember { mutableStateOf(false) }
    var newBranchName by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("") }
    var reloadJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun reload() {
        val targetSid = selectedSessionId
        if (targetSid.isBlank()) return
        reloadJob?.cancel()
        loading = true
        reloadJob = scope.launch {
            val res = st.inspectGitForSession(targetSid)
            if (targetSid == selectedSessionId) {
                snapshot = res
                loading = false
            }
        }
    }

    LaunchedEffect(selectedSessionId, selectedSession?.workspaceId) {
        showDiff = false
        statusBanner = ""
        reload()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = if (zh) "Git 管理器（分会话）" else "Git Manager",
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.RefreshCw,
            onRight = { reload() }
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SectionHeader(if (zh) "按会话切换（严格区分所属工作区）" else "Select Session Workspace")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                sessions.forEach { s ->
                    val wsInfo = st.workspaceInfoForSession(s.id)
                    val active = s.id == selectedSessionId
                    val isCurrent = s.id == st.currentSessionId
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (active) skin.btn else skin.card)
                            .border(0.8.dp, if (active) skin.btn else skin.hair, RoundedCornerShape(14.dp))
                            .clickable { selectedSessionId = s.id }
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (st.isSessionRunning(s.id)) {
                                DraPulseDot(color = if (active) skin.on else skin.accent, size = 6.dp, active = true)
                            }
                            Txt(
                                value = s.title.take(14),
                                style = T.capBold,
                                color = if (active) skin.on else skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Txt(
                            value = "${if (isCurrent) (if (zh) "当前·" else "Cur·") else ""}${wsInfo.name} · #${s.id.takeLast(4)}",
                            style = T.micro,
                            color = if (active) skin.on.copy(0.75f) else skin.sub
                        )
                    }
                }
            }

            // Selected session & bound workspace banner
            WarmCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Txt(
                            value = selectedSession?.title ?: (if (zh) "未选择会话" else "No session"),
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Txt(
                            value = if (zh) "所属工作区：${selectedWs.name} · 会话 ID：${selectedSessionId}" else "Workspace: ${selectedWs.name} · Session: ${selectedSessionId}",
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    if (selectedSession != null) {
                        Pill(
                            text = if (zh) "打开会话" else "Open",
                            bg = skin.accentSoft,
                            fg = skin.accent
                        ) { st.openSession(selectedSession.id) }
                    }
                }
                if (statusBanner.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Txt(value = statusBanner, style = T.microBold, color = skin.accent)
                }
            }

            val snap = snapshot
            when {
                loading || snap == null -> {
                    WarmCard { Txt(value = if (zh) "正在读取该会话工作区 Git 状态…" else "Inspecting Git repository…", style = T.cap, color = skin.sub) }
                }
                !snap.isRepo -> {
                    WarmCard {
                        Txt(
                            value = if (zh) "该会话工作区尚未初始化 Git 仓库" else "Git not initialized in this workspace",
                            style = T.bodyBold,
                            color = skin.ink
                        )
                        Spacer(Modifier.height(4.dp))
                        Txt(
                            value = snap.repoPath,
                            style = T.mono,
                            color = skin.faint
                        )
                        Spacer(Modifier.height(10.dp))
                        SolidBtn(if (zh) "初始化 Git 仓库" else "Initialize Git Repository", Modifier.fillMaxWidth()) {
                            scope.launch {
                                val res = st.gitInitForSession(selectedSessionId)
                                statusBanner = res.body
                                reload()
                            }
                        }
                    }
                }
                else -> {
                    if (snap.error.isNotBlank()) {
                        WarmCard {
                            Txt(value = "Git error: ${snap.error}", style = T.cap, color = skin.bad)
                        }
                    }

                    // Branch & snapshot actions
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = if (zh) "分支：${snap.branch.ifBlank { "HEAD" }}" else "Branch: ${snap.branch.ifBlank { "HEAD" }}",
                                    style = T.h3,
                                    color = skin.ink
                                )
                                Txt(
                                    value = if (snap.dirtyCount == 0) {
                                        if (zh) "工作区干净 · ${snap.commits.size} 条提交" else "Clean working tree · ${snap.commits.size} commits"
                                    } else {
                                        if (zh) "${snap.dirtyCount} 项未提交改动 · ${snap.commits.size} 条提交" else "${snap.dirtyCount} pending changes · ${snap.commits.size} commits"
                                    },
                                    style = T.micro,
                                    color = skin.sub
                                )
                            }
                            Pill(
                                text = if (snap.dirtyCount == 0) (if (zh) "干净" else "Clean") else "${snap.dirtyCount}",
                                bg = if (snap.dirtyCount == 0) skin.ok.copy(0.14f) else skin.accentSoft,
                                fg = if (snap.dirtyCount == 0) skin.ok else skin.accent
                            )
                        }
                        if (snap.branches.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                snap.branches.forEach { br ->
                                    val isCur = br == snap.branch
                                    Pill(
                                        text = if (isCur) "✓ $br" else br,
                                        bg = if (isCur) skin.btn else skin.card2,
                                        fg = if (isCur) skin.on else skin.sub
                                    ) {
                                        if (!isCur) {
                                            scope.launch {
                                                val res = st.gitCheckoutForSession(selectedSessionId, br, create = false)
                                                statusBanner = res.body
                                                reload()
                                            }
                                        }
                                    }
                                }
                                Pill(
                                    text = if (zh) "+ 新分支" else "+ Branch",
                                    bg = skin.card2,
                                    fg = skin.ink
                                ) {
                                    newBranchName = ""
                                    showBranchDialog = true
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SolidBtn(
                                text = if (zh) "提交改动快照" else "Commit Snapshot",
                                modifier = Modifier.weight(1f),
                                height = 38.dp
                            ) {
                                commitMsg = ""
                                showCommitDialog = true
                            }
                            OutlineBtn(
                                text = if (showDiff) (if (zh) "隐藏 Diff" else "Hide Diff") else (if (zh) "查看 Diff" else "View Diff"),
                                modifier = Modifier.weight(1f),
                                height = 38.dp
                            ) { showDiff = !showDiff }
                        }
                    }

                    // Changed files breakdown
                    WarmCard {
                        Txt(
                            value = if (zh) "工作区改动清单" else "Working Tree Changes",
                            style = T.capBold,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(6.dp))
                        if (snap.dirtyCount == 0) {
                            Txt(
                                value = if (zh) "当前无未提交修改。" else "No uncommitted modifications.",
                                style = T.cap,
                                color = skin.faint
                            )
                        } else {
                            @Composable
                            fun changeRow(tag: String, file: String, tint: Color) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Pill(text = tag, bg = tint.copy(0.14f), fg = tint)
                                    Spacer(Modifier.width(8.dp))
                                    Txt(value = file, style = T.mono, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            snap.modified.forEach { changeRow("M", it, skin.accent) }
                            snap.added.forEach { changeRow("A", it, skin.ok) }
                            snap.untracked.forEach { changeRow("?", it, skin.sub) }
                            snap.removed.forEach { changeRow("D", it, skin.bad) }
                        }
                        if (showDiff) {
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(skin.card2)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(10.dp))
                                    .padding(8.dp)
                            ) {
                                val rawDiff = snap.diffText.ifBlank {
                                    if (zh) "（工作区干净且暂无提交 Diff，修改或新建文件后再试）" else "(clean repo / no diff)"
                                }
                                DiffLinesViewer(diffText = rawDiff, maxLines = 240, maxHeight = 280.dp, zh = zh)
                            }
                        }
                    }

                    // Commit history
                    WarmCard {
                        Txt(
                            value = if (zh) "提交历史 (${snap.commits.size})" else "Commit History (${snap.commits.size})",
                            style = T.capBold,
                            color = skin.sub
                        )
                        Spacer(Modifier.height(6.dp))
                        if (snap.commits.isEmpty()) {
                            Txt(value = if (zh) "尚无提交记录。" else "No commits yet.", style = T.cap, color = skin.faint)
                        } else {
                            val fmt = remember { java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()) }
                            snap.commits.forEachIndexed { idx, c ->
                                if (idx > 0) GroupDivider()
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Pill(text = c.sha, bg = skin.card2, fg = skin.ink)
                                        Spacer(Modifier.width(8.dp))
                                        Txt(
                                            value = c.message,
                                            style = T.capBold,
                                            color = skin.ink,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Txt(
                                        value = "${c.author.ifBlank { "Drawork" }} · ${fmt.format(java.util.Date(c.timeMs))}",
                                        style = T.micro,
                                        color = skin.faint
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCommitDialog) {
        AlertDialog(
            onDismissRequest = { showCommitDialog = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "提交当前改动 (${selectedWs.name})" else "Commit Changes", style = T.h2, color = skin.ink) },
            text = {
                WarmInput(
                    value = commitMsg,
                    onValueChange = { commitMsg = it },
                    placeholder = if (zh) "例如：保存会话重构快照" else "Commit message"
                )
            },
            confirmButton = {
                SolidBtn(tr("confirm")) {
                    showCommitDialog = false
                    scope.launch {
                        val res = st.gitCommitForSession(selectedSessionId, commitMsg)
                        statusBanner = res.body
                        reload()
                    }
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showCommitDialog = false } }
        )
    }

    if (showBranchDialog) {
        AlertDialog(
            onDismissRequest = { showBranchDialog = false },
            containerColor = skin.card,
            title = { Txt(value = if (zh) "新建并切换分支" else "Create & Switch Branch", style = T.h2, color = skin.ink) },
            text = {
                WarmInput(
                    value = newBranchName,
                    onValueChange = { newBranchName = it },
                    placeholder = "feat/session-work"
                )
            },
            confirmButton = {
                SolidBtn(tr("confirm"), enabled = newBranchName.isNotBlank()) {
                    val b = newBranchName.trim()
                    showBranchDialog = false
                    scope.launch {
                        val res = st.gitCheckoutForSession(selectedSessionId, b, create = true)
                        statusBanner = res.body
                        reload()
                    }
                }
            },
            dismissButton = { OutlineBtn(tr("cancel")) { showBranchDialog = false } }
        )
    }
}
