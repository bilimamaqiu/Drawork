package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.harness.*
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.Lu
import com.dra.app.ui.kit.Txt
import com.dra.app.ui.kit.WarmInput
import com.dra.app.vm.*

/**
 * v1.4.0 reusable UI components for Drule:
 * - Spaces / Trackers & Saved Boards panel inside Atelier Journal
 * - Custom HTTPS REST Connector manager (encrypted token, Sentinel-gated writes)
 * - Memory v2 Edit dialog
 * - Independent Side Chat bottom sheet (keeps main Drule feed clean)
 */

@Composable
internal fun DruleSpacesAndBoardsSection(st: AppState, zh: Boolean) {
    val skin = LocalSkin.current
    val ds = st.druleState
    val activeSpaceId = ds.config.activeSpaceId
    var showCreateSpace by remember { mutableStateOf(false) }
    var newSpaceTitle by rememberSaveable { mutableStateOf("") }
    var newSpaceGoal by rememberSaveable { mutableStateOf("") }
    var newTrackerItem by rememberSaveable { mutableStateOf("") }
    var pendingDeleteBoardId by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(if (zh) "空间与追踪器（${st.spaces.size}）" else "Spaces & trackers (${st.spaces.size})", style = T.h2, color = skin.ink)
            Surface(onClick = { showCreateSpace = true }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Lu.Plus, contentDescription = null, tint = skin.on, modifier = Modifier.size(12.dp))
                    Txt(if (zh) "新建空间" else "New space", style = T.nano, color = skin.on)
                }
            }
        }
        if (st.spaces.isEmpty()) {
            Txt(if (zh) "创建主题空间来归集目标、记忆与待办清单；激活后 Drule 会自动引用当前空间。" else "Create a Space to group goals and trackers; Drule injects the active Space into context.", style = T.micro, color = skin.sub)
        } else {
            st.spaces.forEach { sp ->
                val isActive = sp.id == activeSpaceId
                val doneCount = sp.items.count { it.done }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                        .background(skin.surfaceSolid)
                        .border(if (isActive) 1.2.dp else 0.75.dp, if (isActive) skin.ink else skin.hair, RoundedCornerShape(16.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Txt(sp.title, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Txt("${sp.subtitle.take(44)} · $doneCount/${sp.items.size}", style = T.nano, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Surface(
                            onClick = { st.setDruleActiveSpace(if (isActive) "" else sp.id) },
                            shape = RoundedCornerShape(99.dp),
                            color = if (isActive) skin.btn else skin.glassInset
                        ) {
                            Txt(if (isActive) (if (zh) "已关联" else "Active") else (if (zh) "关联" else "Use"), style = T.nano, color = if (isActive) skin.on else skin.ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                    sp.items.take(4).forEach { it ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp))
                                .clickable { st.app.spaces.toggleItem(sp.id, it.id); st.refreshSpaces() }
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                Modifier.size(14.dp).clip(RoundedCornerShape(4.dp))
                                    .background(if (it.done) skin.ok else Color.Transparent)
                                    .border(1.2.dp, if (it.done) skin.ok else skin.sub, RoundedCornerShape(4.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (it.done) {
                                    Icon(Lu.Check, contentDescription = null, tint = if (skin.dark) Color(0xFF14181F) else Color.White, modifier = Modifier.size(10.dp))
                                }
                            }
                            Txt(it.title, style = T.micro, color = if (it.done) skin.faint else skin.ink, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (isActive) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) {
                                WarmInput(value = newTrackerItem, onValueChange = { newTrackerItem = it }, placeholder = if (zh) "添加追踪项…" else "Add tracker item…")
                            }
                            Surface(
                                onClick = {
                                    val clean = newTrackerItem.trim()
                                    if (clean.isNotBlank()) {
                                        st.app.spaces.addItem(sp.id, clean)
                                        st.refreshSpaces()
                                        newTrackerItem = ""
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = skin.btn
                            ) {
                                Txt(if (zh) "添加" else "Add", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp))
                            }
                        }
                    }
                }
            }
        }

        if (ds.savedBoards.isNotEmpty()) {
            Txt(if (zh) "已保存看板（${ds.savedBoards.size}）" else "Saved boards (${ds.savedBoards.size})", style = T.h2, color = skin.ink)
            ds.savedBoards.forEach { b ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .background(skin.surfaceSolid)
                        .border(0.7.dp, skin.hair, RoundedCornerShape(14.dp))
                        .padding(11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Txt(b.title, style = T.microBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Txt("${b.kind.uppercase()} · ${if (zh) "AI 生成" else "AI generated"}", style = T.nano, color = skin.sub)
                    }
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { pendingDeleteBoardId = b.id }, contentAlignment = Alignment.Center) {
                        Icon(Lu.Trash2, contentDescription = if (zh) "删除看板" else "Delete board", tint = skin.faint, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }

    if (showCreateSpace) {
        AlertDialog(
            onDismissRequest = { showCreateSpace = false },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "新建主题空间" else "New Space", style = T.h2, color = skin.ink) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarmInput(value = newSpaceTitle, onValueChange = { newSpaceTitle = it }, placeholder = if (zh) "空间名称，如：Q1 产品发布" else "Space title")
                    WarmInput(value = newSpaceGoal, onValueChange = { newSpaceGoal = it }, placeholder = if (zh) "目标说明（将注入 Drule 上下文）" else "Goal / subtitle")
                }
            },
            confirmButton = {
                Surface(onClick = {
                    val t = newSpaceTitle.trim()
                    if (t.isNotBlank()) {
                        st.createSpaceFromDrule(t, newSpaceGoal.trim())
                        newSpaceTitle = ""; newSpaceGoal = ""
                        showCreateSpace = false
                    } else {
                        st.showToast(if (zh) "请填写空间名称" else "Space title required")
                    }
                }, shape = RoundedCornerShape(10.dp), color = skin.btn) {
                    Txt(if (zh) "创建" else "Create", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            },
            dismissButton = {
                Surface(onClick = { showCreateSpace = false }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                    Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        )
    }

    pendingDeleteBoardId?.let { bid ->
        AlertDialog(
            onDismissRequest = { pendingDeleteBoardId = null },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "删除已保存看板？" else "Delete saved board?", style = T.h2, color = skin.ink) },
            confirmButton = {
                Surface(onClick = { pendingDeleteBoardId = null; st.deleteSavedBoard(bid) }, shape = RoundedCornerShape(10.dp), color = skin.bad) {
                    Txt(if (zh) "删除" else "Delete", style = T.microBold, color = if (skin.dark) Color(0xFF14181F) else Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            },
            dismissButton = {
                Surface(onClick = { pendingDeleteBoardId = null }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                    Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        )
    }
}

@Composable
internal fun DruleCustomConnectorsCard(st: AppState, zh: Boolean) {
    val skin = LocalSkin.current
    val ctx = LocalContext.current
    var rev by remember { mutableIntStateOf(0) }
    val connectors = remember(rev) { CustomConnectorEngine.list(ctx) }
    var showAdd by remember { mutableStateOf(false) }
    var nameDraft by rememberSaveable { mutableStateOf("") }
    var urlDraft by rememberSaveable { mutableStateOf("https://") }
    var pathDraft by rememberSaveable { mutableStateOf("") }
    var methodDraft by rememberSaveable { mutableStateOf("GET") }
    var tokenDraft by remember { mutableStateOf("") }
    var fieldsDraft by rememberSaveable { mutableStateOf("") }
    var pendingDeleteId by remember { mutableStateOf<String?>(null) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Txt(if (zh) "自定义连接器（HTTPS）" else "Custom connectors (HTTPS)", style = T.h2, color = skin.ink)
            Surface(onClick = { showAdd = true }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                Row(Modifier.padding(horizontal = 11.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(Lu.Plus, contentDescription = null, tint = skin.on, modifier = Modifier.size(12.dp))
                    Txt(if (zh) "添加" else "Add", style = T.nano, color = skin.on)
                }
            }
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Txt(
                value = if (zh) "仅允许公网 HTTPS（防 SSRF）；令牌经 AndroidKeyStore 加密存储；写操作（POST/PUT/PATCH/DELETE）须确认。" else "HTTPS-only (SSRF guarded). Tokens encrypted in AndroidKeyStore. Mutating methods require confirmation.",
                style = T.nano,
                color = skin.sub
            )
            if (connectors.isEmpty()) {
                Txt(if (zh) "暂无自定义 REST/Webhook 连接器。" else "No custom REST/Webhook connectors yet.", style = T.micro, color = skin.faint)
            } else {
                connectors.forEach { c ->
                    val needsConfirm = CustomConnectorEngine.requiresConfirm(c.method)
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(skin.glassInset).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt("${c.method} · ${c.name}", style = T.microBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Txt("${c.baseUrl}${c.pathTemplate}${if (needsConfirm) " · ${if (zh) "写确认" else "Confirm"}" else ""}", style = T.nano, color = skin.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!needsConfirm) {
                            Surface(onClick = {
                                st.testCustomConnectorAsync(c.id) { ok, msg ->
                                    rev++
                                    st.showToast(if (ok) (if (zh) "测试成功：${c.name}" else "OK: ${c.name}") else msg.take(90))
                                }
                            }, shape = RoundedCornerShape(99.dp), color = skin.btn) {
                                Txt(if (zh) "测试" else "Test", style = T.nano, color = skin.on, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                        Box(Modifier.size(34.dp).clickable { pendingDeleteId = c.id }, contentAlignment = Alignment.Center) {
                            Icon(Lu.Trash2, contentDescription = if (zh) "删除连接器" else "Delete connector", tint = skin.faint, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "新增 HTTPS 连接器" else "Add HTTPS connector", style = T.h2, color = skin.ink) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WarmInput(value = nameDraft, onValueChange = { nameDraft = it }, placeholder = if (zh) "名称（如：天气 API）" else "Name")
                    WarmInput(value = urlDraft, onValueChange = { urlDraft = it }, placeholder = "https://api.example.com")
                    WarmInput(value = pathDraft, onValueChange = { pathDraft = it }, placeholder = if (zh) "路径模板，如：/v1/status" else "Path template, e.g. /v1/status")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("GET", "POST", "PUT", "DELETE").forEach { m ->
                            val on = methodDraft == m
                            Surface(onClick = { methodDraft = m }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                                Txt(m, style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }
                        }
                    }
                    WarmInput(value = tokenDraft, onValueChange = { tokenDraft = it }, placeholder = if (zh) "可选 Bearer Token（加密保存）" else "Optional token (encrypted)")
                    WarmInput(value = fieldsDraft, onValueChange = { fieldsDraft = it }, placeholder = if (zh) "提取字段（逗号分隔，如 data.price）" else "Extract JSON paths (comma-sep)")
                }
            },
            confirmButton = {
                Surface(onClick = {
                    val conn = CustomConnector(
                        id = "",
                        name = nameDraft,
                        baseUrl = urlDraft,
                        method = methodDraft,
                        pathTemplate = pathDraft,
                        extractFields = fieldsDraft.split(',').map { it.trim() }.filter { it.isNotBlank() }
                    )
                    val res = CustomConnectorEngine.upsert(ctx, conn, rawToken = tokenDraft.ifBlank { null })
                    res.onSuccess {
                        rev++
                        nameDraft = ""; urlDraft = "https://"; pathDraft = ""; tokenDraft = ""; fieldsDraft = ""
                        showAdd = false
                        st.showToast(if (zh) "已保存连接器：${it.name}" else "Saved connector: ${it.name}")
                    }.onFailure { err ->
                        st.showToast(err.message ?: (if (zh) "保存失败" else "Save failed"))
                    }
                }, shape = RoundedCornerShape(10.dp), color = skin.btn) {
                    Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            },
            dismissButton = {
                Surface(onClick = { showAdd = false }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                    Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        )
    }

    pendingDeleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { pendingDeleteId = null },
            containerColor = skin.sheetBg,
            title = { Txt(if (zh) "删除连接器？" else "Delete connector?", style = T.h2, color = skin.ink) },
            confirmButton = {
                Surface(onClick = { pendingDeleteId = null; CustomConnectorEngine.delete(ctx, id); rev++ }, shape = RoundedCornerShape(10.dp), color = skin.bad) {
                    Txt(if (zh) "删除" else "Delete", style = T.microBold, color = if (skin.dark) Color(0xFF14181F) else Color.White, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            },
            dismissButton = {
                Surface(onClick = { pendingDeleteId = null }, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                    Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
        )
    }
}

@Composable
internal fun DruleEditMemoryDialog(
    st: AppState,
    mem: DruleMemoryItem,
    zh: Boolean,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    var kind by remember(mem.id) { mutableStateOf(DruleMemoryV2.normalizeKind(mem.kind)) }
    var title by remember(mem.id) { mutableStateOf(mem.title) }
    var detail by remember(mem.id) { mutableStateOf(mem.detail) }
    var pinned by remember(mem.id) { mutableStateOf(mem.pinned) }
    var tags by remember(mem.id) { mutableStateOf(mem.tags.joinToString(", ")) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = skin.sheetBg,
        title = { Txt(if (zh) "编辑记忆" else "Edit memory", style = T.h2, color = skin.ink) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf("goal", "preference", "fact", "profile").forEach { k ->
                        val on = kind == k
                        Surface(onClick = { kind = k }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                            Txt(
                                value = when (k) {
                                    "goal" -> if (zh) "目标" else "Goal"
                                    "preference" -> if (zh) "偏好" else "Pref"
                                    "profile" -> if (zh) "画像" else "Profile"
                                    else -> if (zh) "事实" else "Fact"
                                },
                                style = T.nano,
                                color = if (on) skin.on else skin.sub,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "标题" else "Title")
                WarmInput(value = detail, onValueChange = { detail = it }, placeholder = if (zh) "内容" else "Detail", singleLine = false)
                WarmInput(value = tags, onValueChange = { tags = it }, placeholder = if (zh) "标签（逗号分隔）" else "Tags (comma-separated)")
                Row(Modifier.fillMaxWidth().clickable { pinned = !pinned }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(if (zh) "置顶（优先注入上下文）" else "Pin (boost in prompt)", style = T.microBold, color = skin.ink)
                    Switch(checked = pinned, onCheckedChange = { pinned = it })
                }
            }
        },
        confirmButton = {
            Surface(onClick = {
                val cleanTitle = title.trim()
                val cleanDetail = detail.trim()
                if (cleanTitle.isBlank() && cleanDetail.isBlank()) {
                    st.showToast(if (zh) "标题或内容不能为空" else "Title or detail required")
                } else {
                    st.addOrUpdateDruleMemory(
                        mem.copy(
                            kind = kind,
                            title = cleanTitle.ifBlank { cleanDetail.take(24) },
                            detail = cleanDetail.ifBlank { cleanTitle },
                            pinned = pinned,
                            tags = tags.split(',').map { it.trim() }.filter { it.isNotBlank() }.distinct().take(8),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    st.showToast(if (zh) "已更新记忆" else "Memory updated")
                    onDismiss()
                }
            }, shape = RoundedCornerShape(10.dp), color = skin.btn) {
                Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        },
        dismissButton = {
            Surface(onClick = onDismiss, shape = RoundedCornerShape(10.dp), color = skin.glassInset) {
                Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
            }
        }
    )
}

@Composable
internal fun DruleSideChatSheet(
    st: AppState,
    targetKind: String,
    targetId: String,
    title: String,
    contextText: String,
    zh: Boolean,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val sc = st.druleState.sideChats.firstOrNull { it.targetKind == targetKind && it.targetId == targetId }
    var draft by rememberSaveable(targetId) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    Box(
        Modifier.fillMaxSize().background(skin.scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = skin.sheetBg,
            shadowElevation = 24.dp
        ) {
            Column(Modifier.padding(18.dp).navigationBarsPadding().imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Column(Modifier.weight(1f)) {
                        Txt(if (zh) "支线对话 · $title" else "Side chat · $title", style = T.h2, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Txt(if (zh) "不污染主动态流，可按需把结论发回主页" else "Isolated thread — post summary back anytime", style = T.nano, color = skin.sub)
                    }
                    if (sc != null && sc.messages.any { it.role == "drule" }) {
                        Surface(onClick = { st.postSideChatSummaryToFeed(sc.id) }, shape = RoundedCornerShape(99.dp), color = skin.glassInset, border = BorderStroke(0.6.dp, skin.hair)) {
                            Txt(if (zh) "发回动态" else "Post back", style = T.nano, color = skin.ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                        }
                    }
                }
                Column(Modifier.weight(1f, fill = false).heightIn(min = 120.dp, max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val msgs = sc?.messages.orEmpty()
                    if (msgs.isEmpty()) {
                        Txt(if (zh) "针对这张卡片或任务单独追问…" else "Ask follow-ups strictly about this card…", style = T.micro, color = skin.sub)
                    } else {
                        msgs.forEach { m ->
                            val isUser = m.role == "user"
                            Box(Modifier.fillMaxWidth(), contentAlignment = if (isUser) Alignment.CenterEnd else Alignment.CenterStart) {
                                Box(
                                    Modifier.widthIn(max = 290.dp).clip(RoundedCornerShape(14.dp))
                                        .background(if (isUser) skin.btn else skin.surfaceSolid)
                                        .border(if (isUser) 0.dp else 0.7.dp, skin.hair, RoundedCornerShape(14.dp))
                                        .padding(horizontal = 11.dp, vertical = 8.dp)
                                ) {
                                    Txt(m.text, style = T.cap, color = if (isUser) skin.on else skin.ink)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        WarmInput(value = draft, onValueChange = { draft = it }, placeholder = if (zh) "输入追问…" else "Ask in side chat…")
                    }
                    Surface(
                        onClick = {
                            val txt = draft.trim()
                            if (txt.isNotBlank() && !sending) {
                                sending = true
                                draft = ""
                                st.sendSideChatMessage(targetKind, targetId, title, contextText, txt) { sending = false }
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        color = if (sending) skin.glassInset else skin.btn
                    ) {
                        Txt(if (sending) "…" else (if (zh) "发送" else "Send"), style = T.microBold, color = if (sending) skin.sub else skin.on, modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp))
                    }
                }
            }
        }
    }
}
