package com.dra.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.harness.*
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.vm.*

/**
 * v1.6.0 reusable UI components for Drule:
 * - Spaces / Trackers & Saved Boards panel inside Atelier Journal
 * - Custom HTTPS REST Connector manager (encrypted token, Sentinel-gated writes)
 * - Spring-animated Memory v2 Edit dialog
 * - Spring-animated Standalone & Contextual Side Chat sheet (keeps main Drule feed clean)
 * - Spring-animated Brain Docs editor modal (bilingual SOUL/USER/MEMORY/GOALS/JOURNAL)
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
    var lastDeleteBoardId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingDeleteBoardId) { if (pendingDeleteBoardId != null) lastDeleteBoardId = pendingDeleteBoardId }
    val dangerOnInk = if (skin.dark) skin.paper else Color.White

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
            Txt(if (zh) "创建主题空间来归集目标、记忆与待办清单；激活后助理会自动引用当前空间。" else "Create a Space to group goals and trackers; the active Space is automatically injected into context.", style = T.micro, color = skin.sub)
        } else {
            st.spaces.forEach { sp ->
                val isActive = sp.id == activeSpaceId
                val doneCount = sp.items.count { it.done }
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                        .background(if (isActive) skin.activeRow else skin.glassInset)
                        .border(0.6.dp, skin.hair, RoundedCornerShape(18.dp))
                        .padding(13.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                    .background(if (it.done) skin.btn else Color.Transparent)
                                    .border(1.2.dp, if (it.done) skin.btn else skin.sub, RoundedCornerShape(4.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (it.done) {
                                    Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(10.dp))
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
                        Txt("${b.kind.uppercase()} · ${if (zh) "智能生成" else "Generated"}", style = T.nano, color = skin.sub)
                    }
                    Box(Modifier.size(36.dp).clip(RoundedCornerShape(9.dp)).clickable { pendingDeleteBoardId = b.id }, contentAlignment = Alignment.Center) {
                        Icon(Lu.Trash2, contentDescription = if (zh) "删除看板" else "Delete board", tint = skin.faint, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }

    DraSpringDialog(visible = showCreateSpace, onDismiss = { showCreateSpace = false }) {
        Txt(if (zh) "新建主题空间" else "New Space", style = T.h2, color = skin.ink)
        WarmInput(value = newSpaceTitle, onValueChange = { newSpaceTitle = it }, placeholder = if (zh) "空间名称，如：一季度发布" else "Space title, e.g. Q1 Launch")
        WarmInput(value = newSpaceGoal, onValueChange = { newSpaceGoal = it }, placeholder = if (zh) "目标说明（将注入上下文）" else "Goal / subtitle")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { showCreateSpace = false },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.glassInset
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) } }
            Surface(
                onClick = {
                    val t = newSpaceTitle.trim()
                    if (t.isNotBlank()) {
                        st.createSpaceFromDrule(t, newSpaceGoal.trim())
                        newSpaceTitle = ""; newSpaceGoal = ""
                        showCreateSpace = false
                    } else {
                        st.showToast(if (zh) "请填写空间名称" else "Space title required")
                    }
                },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.btn
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "创建" else "Create", style = T.microBold, color = skin.on) } }
        }
    }

    DraSpringDialog(visible = pendingDeleteBoardId != null, onDismiss = { pendingDeleteBoardId = null }) {
        Txt(if (zh) "删除已保存看板？" else "Delete saved board?", style = T.h2, color = skin.ink)
        Txt(if (zh) "删除后将无法恢复此看板内容。" else "This saved board will be permanently removed.", style = T.micro, color = skin.sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { pendingDeleteBoardId = null },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.glassInset
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) } }
            Surface(
                onClick = {
                    val bid = pendingDeleteBoardId ?: lastDeleteBoardId
                    pendingDeleteBoardId = null
                    if (!bid.isNullOrBlank()) st.deleteSavedBoard(bid)
                },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.bad
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "删除" else "Delete", style = T.microBold, color = dangerOnInk) } }
        }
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
    var lastDeleteId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingDeleteId) { if (pendingDeleteId != null) lastDeleteId = pendingDeleteId }
    val dangerOnInk = if (skin.dark) skin.paper else Color.White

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
                value = if (zh) "仅允许公网 HTTPS（防 SSRF）；令牌经系统密钥库加密存储；写操作（POST/PUT/PATCH/DELETE）须确认。" else "HTTPS-only (SSRF guarded). Tokens encrypted in AndroidKeyStore. Mutating methods require confirmation.",
                style = T.nano,
                color = skin.sub
            )
            if (connectors.isEmpty()) {
                Txt(if (zh) "暂无自定义接口或回调连接器。" else "No custom REST/Webhook connectors yet.", style = T.micro, color = skin.faint)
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

    DraSpringDialog(visible = showAdd, onDismiss = { showAdd = false }) {
        Txt(if (zh) "新增 HTTPS 连接器" else "Add HTTPS connector", style = T.h2, color = skin.ink)
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            WarmInput(value = nameDraft, onValueChange = { nameDraft = it }, placeholder = if (zh) "名称（如：天气接口）" else "Name (e.g. Weather API)")
            WarmInput(value = urlDraft, onValueChange = { urlDraft = it }, placeholder = "https://api.example.com")
            WarmInput(value = pathDraft, onValueChange = { pathDraft = it }, placeholder = if (zh) "路径模板，如：/v1/status" else "Path template, e.g. /v1/status")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("GET", "POST", "PUT", "DELETE").forEach { m ->
                    val on = methodDraft == m
                    Surface(onClick = { methodDraft = m }, shape = RoundedCornerShape(99.dp), color = if (on) skin.btn else skin.glassInset) {
                        Txt(m, style = T.nano, color = if (on) skin.on else skin.sub, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
            }
            WarmInput(value = tokenDraft, onValueChange = { tokenDraft = it }, placeholder = if (zh) "可选令牌（加密保存）" else "Optional bearer token (encrypted)")
            WarmInput(value = fieldsDraft, onValueChange = { fieldsDraft = it }, placeholder = if (zh) "提取字段（逗号分隔，如 data.price）" else "Extract JSON paths (comma-separated)")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { showAdd = false },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.glassInset
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) } }
            Surface(
                onClick = {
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
                },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.btn
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on) } }
        }
    }

    DraSpringDialog(visible = pendingDeleteId != null, onDismiss = { pendingDeleteId = null }) {
        Txt(if (zh) "删除连接器？" else "Delete connector?", style = T.h2, color = skin.ink)
        Txt(if (zh) "对应的加密令牌也将一并清除。" else "Its encrypted token will also be cleared.", style = T.micro, color = skin.sub)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                onClick = { pendingDeleteId = null },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.glassInset
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) } }
            Surface(
                onClick = {
                    val id = pendingDeleteId ?: lastDeleteId
                    pendingDeleteId = null
                    if (!id.isNullOrBlank()) {
                        CustomConnectorEngine.delete(ctx, id)
                        rev++
                    }
                },
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = skin.bad
            ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "删除" else "Delete", style = T.microBold, color = dangerOnInk) } }
        }
    }
}

@Composable
internal fun DruleEditMemoryDialog(
    st: AppState,
    mem: DruleMemoryItem?,
    zh: Boolean,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    var lastMem by remember { mutableStateOf(mem) }
    LaunchedEffect(mem) { if (mem != null) lastMem = mem }
    val active = mem ?: lastMem

    DraSpringDialog(visible = mem != null && active != null, onDismiss = onDismiss) {
        if (active != null) {
            var kind by remember(active.id) { mutableStateOf(DruleMemoryV2.normalizeKind(active.kind)) }
            var title by remember(active.id) { mutableStateOf(active.title) }
            var detail by remember(active.id) { mutableStateOf(active.detail) }
            var pinned by remember(active.id) { mutableStateOf(active.pinned) }
            var tags by remember(active.id) { mutableStateOf(active.tags.joinToString(", ")) }

            Txt(if (zh) "编辑记忆" else "Edit memory", style = T.h2, color = skin.ink)
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
                WarmInput(value = title, onValueChange = { title = it }, placeholder = if (zh) "标题" else "Title")
                WarmInput(value = detail, onValueChange = { detail = it }, placeholder = if (zh) "内容" else "Detail", singleLine = false)
                WarmInput(value = tags, onValueChange = { tags = it }, placeholder = if (zh) "标签（逗号分隔）" else "Tags (comma-separated)")
                Row(Modifier.fillMaxWidth().clickable { pinned = !pinned }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(if (zh) "置顶（优先注入上下文）" else "Pin (boost in prompt)", style = T.microBold, color = skin.ink)
                    DraSoftSwitch(checked = pinned, onCheckedChange = { pinned = it })
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = skin.glassInset
                ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.ink) } }
                Surface(
                    onClick = {
                        val cleanTitle = title.trim()
                        val cleanDetail = detail.trim()
                        if (cleanTitle.isBlank() && cleanDetail.isBlank()) {
                            st.showToast(if (zh) "标题或内容不能为空" else "Title or detail required")
                        } else {
                            st.addOrUpdateDruleMemory(
                                active.copy(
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
                    },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = skin.btn
                ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on) } }
            }
        }
    }
}

/**
 * Spring-animated Side Chat sheet supporting BOTH standalone threads (`targetKind == "standalone"`)
 * and contextual card/board/tracker threads, routed through shared Brain Docs & Kernel tools.
 */
@Composable
internal fun DruleSideChatSheet(
    visible: Boolean,
    st: AppState,
    targetKind: String,
    targetId: String,
    title: String,
    contextText: String,
    zh: Boolean,
    onDismiss: () -> Unit,
    chatId: String = ""
) {
    val skin = LocalSkin.current
    val cfg = st.druleState.config
    var lastArgs by remember { mutableStateOf(listOf(targetKind, targetId, title, contextText, chatId)) }
    LaunchedEffect(visible, targetKind, targetId, title, contextText, chatId) {
        if (visible) lastArgs = listOf(targetKind, targetId, title, contextText, chatId)
    }
    val curKind = if (visible) targetKind else lastArgs[0]
    val curTargetId = if (visible) targetId else lastArgs[1]
    val curTitle = if (visible) title else lastArgs[2]
    val curCtx = if (visible) contextText else lastArgs[3]
    val curChatId = if (visible) chatId else lastArgs[4]

    val sc = remember(st.druleState.sideChats, curChatId, curKind, curTargetId) {
        if (curChatId.isNotBlank()) st.druleState.sideChats.firstOrNull { it.id == curChatId }
        else st.druleState.sideChats.firstOrNull { it.targetKind == curKind && it.targetId == curTargetId }
    }
    val isStandalone = curKind == "standalone"
    val displayTitle = (sc?.title ?: curTitle).ifBlank { if (zh) "新支线" else "New side chat" }
    var draft by rememberSaveable(curChatId.ifBlank { curTargetId }) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }

    DraSpringSheet(
        visible = visible,
        onDismiss = onDismiss,
        title = null,
        dragToDismiss = true
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(skin.glassInset),
                contentAlignment = Alignment.Center
            ) {
                Icon(Lu.SideChat, contentDescription = null, tint = skin.ink, modifier = Modifier.size(18.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Txt(
                    value = displayTitle,
                    style = T.h2.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Bold),
                    color = skin.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Txt(
                    value = if (isStandalone) {
                        if (zh) "独立支线 · 共享人设与记忆，不占主动态流" else "Standalone thread · shared memory, isolated feed"
                    } else {
                        if (zh) "支线追问 · 可按需把结论发回主线" else "Focused side chat · post summary back anytime"
                    },
                    style = T.nano,
                    color = skin.sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (sc != null) {
                Surface(
                    onClick = { st.togglePinDruleSideChat(sc.id) },
                    shape = RoundedCornerShape(99.dp),
                    color = if (sc.pinned) skin.btn else skin.glassInset
                ) {
                    Txt(
                        value = if (sc.pinned) (if (zh) "已置顶" else "Pinned") else (if (zh) "置顶" else "Pin"),
                        style = T.nano,
                        color = if (sc.pinned) skin.on else skin.sub,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        if (sc != null && sc.messages.any { it.role == "drule" }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    onClick = { st.postDruleSideChatSummaryToMain(sc.id) },
                    shape = RoundedCornerShape(99.dp),
                    color = skin.glassInset
                ) {
                    Row(
                        Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Lu.ExportBundle, contentDescription = null, tint = skin.ink, modifier = Modifier.size(12.dp))
                        Txt(if (zh) "发回主动态" else "Post summary to main", style = T.nano, color = skin.ink)
                    }
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 160.dp, max = 330.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(skin.glassInset.copy(alpha = if (skin.dark) 0.48f else 0.68f))
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val msgs = sc?.messages.orEmpty()
            if (msgs.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DraworkLanternBot3D(
                        mood = "idle",
                        size = 44.dp,
                        seed = 0,
                        customMascotDir = cfg.customMascotDir,
                        customPhotoPath = cfg.avatarPath,
                        showShadow = false
                    )
                    Txt(
                        value = if (isStandalone) {
                            if (zh) "在这里开启一段独立小话题，主动态流会保持清爽。" else "Start a focused side conversation without cluttering the main feed."
                        } else {
                            if (zh) "针对这张卡片或任务单独追问…" else "Ask follow-ups strictly about this card…"
                        },
                        style = T.micro,
                        color = skin.sub
                    )
                }
            } else {
                msgs.forEachIndexed { idx, m ->
                    val isUser = m.role == "user"
                    DraAnimatedRowEnter(index = idx.coerceAtMost(8)) {
                        if (isUser) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                Box(
                                    Modifier.widthIn(max = 285.dp)
                                        .shadow(if (skin.dark) 3.dp else 2.dp, RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp), ambientColor = skin.shadowTint, spotColor = skin.shadowTint)
                                        .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 6.dp))
                                        .background(skin.userBubble)
                                        .padding(horizontal = 13.dp, vertical = 9.dp)
                                ) {
                                    Txt(m.text, style = T.cap, color = skin.userInk)
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                DraworkLanternBot3D(
                                    mood = "idle",
                                    size = 26.dp,
                                    seed = 0,
                                    customMascotDir = cfg.customMascotDir,
                                    customPhotoPath = cfg.avatarPath,
                                    showShadow = false,
                                    modifier = Modifier.padding(top = 2.dp)
                                )
                                val bubbleShape = RoundedCornerShape(topStart = 6.dp, topEnd = 19.dp, bottomStart = 19.dp, bottomEnd = 19.dp)
                                Surface(
                                    modifier = Modifier
                                        .weight(1f, fill = false)
                                        .widthIn(max = 290.dp)
                                        .shadow(if (skin.dark) 3.dp else 2.dp, bubbleShape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint),
                                    shape = bubbleShape,
                                    color = skin.surfaceSolid.copy(alpha = if (skin.dark) 0.96f else 0.98f),
                                    border = BorderStroke(0.7.dp, Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)))
                                ) {
                                    Box(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                                        Txt(m.text, style = T.cap, color = skin.ink)
                                    }
                                }
                            }
                        }
                    }
                }
                if (sending) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DraworkLanternBot3D(
                            mood = "idle",
                            size = 26.dp,
                            seed = 0,
                            customMascotDir = cfg.customMascotDir,
                            customPhotoPath = cfg.avatarPath,
                            showShadow = false
                        )
                        Surface(
                            shape = RoundedCornerShape(99.dp),
                            color = skin.surfaceSolid,
                            border = BorderStroke(0.6.dp, skin.hair)
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                DraSpinRing(size = 12.dp, color = skin.sub, strokeWidth = 1.6.dp)
                                Txt(if (zh) "思考中…" else "Thinking…", style = T.nano, color = skin.sub)
                            }
                        }
                    }
                }
            }
        }

        // Minimal full-pill composer matching main InputDock feel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(99.dp))
                .background(skin.glassInset)
                .border(0.6.dp, skin.hair, RoundedCornerShape(99.dp))
                .padding(start = 16.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) {
                    Txt(
                        value = if (zh) "在支线中输入消息…" else "Message in side chat…",
                        style = T.cap,
                        color = skin.faint
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    textStyle = T.cap.copy(color = skin.ink),
                    cursorBrush = SolidColor(skin.ink),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Surface(
                onClick = {
                    val txt = draft.trim()
                    if (txt.isNotBlank() && !sending) {
                        sending = true
                        draft = ""
                        val targetChat = sc ?: if (isStandalone) {
                            st.createDruleSideChat(displayTitle)
                        } else {
                            st.getOrCreateSideChat(curKind, curTargetId, displayTitle)
                        }
                        if (isStandalone || curChatId.isNotBlank() || curCtx.isBlank()) {
                            st.sendDruleSideChatMessage(targetChat.id, txt) { sending = false }
                        } else {
                            st.sendSideChatMessage(curKind, curTargetId, displayTitle, curCtx, txt) { sending = false }
                        }
                    }
                },
                modifier = Modifier.size(36.dp).pressDetent(targetScale = 0.92f),
                shape = CircleShape,
                color = if (sending || draft.isBlank()) skin.hair2.copy(alpha = 0.5f) else skin.btn
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (sending) DraSpinRing(size = 14.dp, color = skin.sub, strokeWidth = 1.8.dp)
                    else Icon(
                        Lu.ArrowUp,
                        contentDescription = if (zh) "发送" else "Send",
                        tint = if (draft.isBlank()) skin.faint else skin.on,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

/** v1.6.0 Model-agnostic Markdown Brain Docs viewer/editor (`SOUL/USER/MEMORY/GOALS/JOURNAL.md`). */
@Composable
fun DruleBrainDocsCard(st: AppState, zh: Boolean) {
    val skin = LocalSkin.current
    var editingDoc by remember { mutableStateOf<String?>(null) }
    var lastEditingDoc by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(editingDoc) { if (editingDoc != null) lastEditingDoc = editingDoc }
    var docText by remember { mutableStateOf("") }
    var docStatus by remember { mutableStateOf("") }
    val docs = remember(st.druleState.config.assistantName, st.druleState.memories.size, st.druleState.watchers.size, st.druleState.routines.size) {
        st.ensureDruleBrainDocsSeeded()
        DruleBrainDocs.listDocs(st.druleBrainDir())
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(skin.surfaceSolid).border(0.75.dp, skin.hair, RoundedCornerShape(18.dp)).padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Txt(if (zh) "专属人设与记忆文档（跨后端共享）" else "Shared Brain Docs (all backends)", style = T.capBold, color = skin.ink)
        Txt(
            if (zh) "所有模型通道实时共享同一套本地文档，切换后端不失忆，改名自动同步 SOUL.md。"
            else "All backends read and write the same local Markdown docs — switching models never loses identity or memory.",
            style = T.nano.copy(fontWeight = FontWeight.Normal),
            color = skin.sub
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            docs.forEach { (name, bytes, _) ->
                Surface(
                    onClick = {
                        val (_, body) = DruleBrainDocs.readDoc(st.druleBrainDir(), name)
                        docText = body
                        docStatus = ""
                        editingDoc = name
                    },
                    shape = RoundedCornerShape(99.dp),
                    color = skin.glassInset,
                    border = BorderStroke(0.6.dp, skin.hair)
                ) {
                    Txt("$name · ${bytes}B", style = T.nano, color = skin.ink, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
            }
        }
        if (docStatus.isNotBlank()) Txt(docStatus, style = T.nano, color = skin.sub)
    }

    val activeDoc = editingDoc ?: lastEditingDoc
    DraSpringDialog(visible = editingDoc != null && activeDoc != null, onDismiss = { editingDoc = null }) {
        if (activeDoc != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Txt(activeDoc, style = T.h2, color = skin.ink)
                Icon(
                    Lu.X,
                    contentDescription = if (zh) "关闭" else "Close",
                    tint = skin.sub,
                    modifier = Modifier.size(20.dp).clickable { editingDoc = null }
                )
            }
            BasicTextField(
                value = docText,
                onValueChange = { docText = it },
                textStyle = T.micro.copy(color = skin.ink, lineHeight = 20.sp),
                cursorBrush = SolidColor(skin.ink),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 320.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(skin.glassInset)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp)
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = { editingDoc = null },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = skin.glassInset
                ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "取消" else "Cancel", style = T.microBold, color = skin.sub) } }
                Surface(
                    onClick = {
                        val (ok, msg) = DruleBrainDocs.writeDoc(st.druleBrainDir(), activeDoc, docText)
                        if (ok && activeDoc == "SOUL.md") {
                            val nameMatch = Regex("""^- (?:名字|Name)[：:]\s*(.+)$""", RegexOption.MULTILINE).find(docText)
                            nameMatch?.groupValues?.getOrNull(1)?.trim()
                                ?.takeIf { it.isNotBlank() }?.let { nm -> st.updateDruleConfig { it.copy(assistantName = nm.take(24)) } }
                        }
                        docStatus = if (ok) (if (zh) "已保存 $activeDoc" else "Saved $activeDoc") else msg
                        editingDoc = null
                    },
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = skin.btn
                ) { Box(contentAlignment = Alignment.Center) { Txt(if (zh) "保存" else "Save", style = T.microBold, color = skin.on) } }
            }
        }
    }
}
