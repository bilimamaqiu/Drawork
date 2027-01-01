package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.R
import com.dra.app.data.local.SessionEntry
import com.dra.app.ui.DraRadii
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * v3 Floating Frosted Glass Drawer matching studio Screen ⑤ 1:1:
 * - Inset floating rounded island (`margin 10dp`, `28.dp` radius, `width 84%`) over blurred home screen.
 * - Inset rounded active session pill (`margin 4.dp`, `14.dp` radius) — ZERO flush edge stripe!
 * - Floating `设置` pill footer — ZERO bottom horizontal divider line!
 */
@Composable
fun DrawerPanel(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val localVer = remember { st.localVersionName() }
    var search by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<SessionEntry?>(null) }
    var renameTarget by remember { mutableStateOf<SessionEntry?>(null) }
    var renameText by remember { mutableStateOf("") }

    fun findMatchSnippet(s: SessionEntry, query: String): String? {
        if (query.isBlank()) return null
        if (s.title.contains(query, ignoreCase = true)) return null
        for (m in s.messages.asReversed()) {
            val fileHit = m.fileChanges.firstOrNull { it.path.contains(query, ignoreCase = true) }
            if (fileHit != null) return fileHit.path
        }
        for (m in s.messages.asReversed()) {
            val idx = m.content.indexOf(query, ignoreCase = true)
            if (idx >= 0) {
                val start = (idx - 16).coerceAtLeast(0)
                val end = (idx + query.length + 38).coerceAtMost(m.content.length)
                val raw = m.content.substring(start, end).replace('\n', ' ').trim()
                return (if (start > 0) "…" else "") + raw + (if (end < m.content.length) "…" else "")
            }
        }
        val subHit = s.subagents.firstOrNull {
            it.displayName.contains(query, true) || it.output.contains(query, true)
        }
        if (subHit != null) return subHit.displayName
        return null
    }

    val runningIds by remember {
        derivedStateOf {
            st.liveStates.filterValues { it.running }.keys +
                st.groupRunningMembers.filterValues { it.isNotEmpty() }.keys
        }
    }
    val wsLookup = remember(st.workspaces) { st.workspaces.associateBy { it.id } }
    val filteredPairs = remember(st.sessions, runningIds, search) {
        val base = st.sessions
            .filter { !it.archived && it.mode != "muse" }
            .sortedWith(
                compareByDescending<SessionEntry> { it.id in runningIds }
                    .thenByDescending { it.pinned }
                    .thenByDescending { it.updatedAt }
            )
        val q = search.trim()
        if (q.isBlank()) base.map { it to null as String? }
        else base.mapNotNull { s ->
            val titleMatch = s.title.contains(q, ignoreCase = true)
            val snip = findMatchSnippet(s, q)
            if (titleMatch || snip != null) s to snip else null
        }
    }
    val pinnedList = remember(filteredPairs) { filteredPairs.filter { it.first.pinned } }
    val workspaceGroups = remember(filteredPairs, wsLookup, st.activeWorkspace.id) {
        val unpinned = filteredPairs.filter { !it.first.pinned }
        val grouped = LinkedHashMap<String, MutableList<Pair<SessionEntry, String?>>>()
        for (pair in unpinned) {
            val wid = pair.first.workspaceId.ifBlank { st.activeWorkspace.id }
            grouped.getOrPut(wid) { ArrayList() }.add(pair)
        }
        grouped.entries.sortedWith(
            compareByDescending<Map.Entry<String, MutableList<Pair<SessionEntry, String?>>>> { it.key == st.activeWorkspace.id }
                .thenByDescending { e -> e.value.maxOfOrNull { it.first.updatedAt } ?: 0L }
        ).map { e -> e.key to e.value }
    }
    val collapsedWorkspaces = remember { mutableStateMapOf<String, Boolean>() }

    val drawerShape = RoundedCornerShape(DraRadii.drawer)
    val rimBrush = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    val shadowTint = skin.shadowTint

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.scrim)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                st.drawerOpen = false
            }
    ) {
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.84f)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(start = 10.dp, top = 10.dp, bottom = 12.dp)
                .shadow(22.dp, drawerShape, ambientColor = shadowTint, spotColor = shadowTint)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            shape = drawerShape,
            color = skin.sheetBg,
            border = BorderStroke(0.95.dp, rimBrush)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                // Brand row — authentic bare brand.png
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, top = 2.dp, bottom = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(Color(0xFF050608))
                            .let {
                                if (skin.dark) it.border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(7.dp)) else it
                            }
                    ) {
                        Image(
                            painter = painterResource(R.drawable.brand),
                            contentDescription = "Drawork",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Txt(value = tr("app_name"), style = T.h2, color = skin.ink, modifier = Modifier.weight(1f))
                }

                // v1.2 Dual quick-switch pills: accurately reflects current primary space (Chat vs Drule) + New Group
                val onDruleNow = st.currentRoute is Route.Drule
                val assistantLabel = st.druleState.config.assistantName.ifBlank { "Drule" }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        onClick = {
                            st.drawerOpen = false
                            if (onDruleNow) {
                                val fallbackNormal = st.sessions.firstOrNull { it.mode != "group" && !it.archived }
                                if (fallbackNormal != null) st.openSession(fallbackNormal.id)
                                else st.createNewSession(openThread = true)
                            } else {
                                st.navigate(Route.Drule)
                            }
                        },
                        modifier = Modifier.weight(1f).height(38.dp).pressDetent(targetScale = 0.96f),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.activeRow,
                        border = BorderStroke(0.8.dp, rimBrush)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            if (!onDruleNow) {
                                DruleBreathingWave(barColor = skin.ink, height = 11.dp, calm = true)
                            } else {
                                Icon(Lu.MessageCircleQuestion, contentDescription = null, tint = skin.ink, modifier = Modifier.size(14.dp))
                            }
                            Txt(
                                value = if (onDruleNow) (if (zh) "普通对话" else "Chat") else assistantLabel,
                                style = T.microBold,
                                color = skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (!onDruleNow) {
                                BetaTag()
                            }
                        }
                    }
                    Surface(
                        onClick = {
                            st.drawerOpen = false
                            st.groupUpgradeSourceId = null
                            st.showNewGroupSheet = true
                        },
                        modifier = Modifier.weight(1f).height(38.dp).pressDetent(targetScale = 0.96f),
                        shape = RoundedCornerShape(13.dp),
                        color = skin.glassInset
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Lu.Layers, contentDescription = null, tint = skin.ink, modifier = Modifier.size(13.dp))
                            Txt(
                                value = if (zh) "群聊" else "Group",
                                style = T.microBold,
                                color = skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            BetaTag()
                        }
                    }
                }

                // Search inset + obsidian/porcelain rounded new-session button
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp).padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(Modifier.weight(1f)) {
                        WarmInput(
                            value = search,
                            onValueChange = { search = it },
                            placeholder = if (zh) "搜索对话…" else tr("search_sessions")
                        )
                    }
                    val newShape = RoundedCornerShape(13.dp)
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .pressDetent(targetScale = 0.92f, haptic = true)
                            .shadow(
                                elevation = if (skin.dark) 8.dp else 6.dp,
                                shape = newShape,
                                ambientColor = skin.shadowTint,
                                spotColor = skin.shadowTint
                            )
                            .clip(newShape)
                            .background(skin.btn)
                            .clickable { st.createNewSession(openThread = true) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Lu.Plus,
                            contentDescription = tr("new_session"),
                            tint = skin.on,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 8.dp)
                ) {
                    if (filteredPairs.isEmpty()) {
                        item("drawer_empty") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(DraRadii.item))
                                    .clickable { st.createNewSession(openThread = true) }
                                    .padding(horizontal = 12.dp, vertical = 14.dp)
                            ) {
                                Txt(
                                    value = if (search.isNotBlank()) (if (zh) "未找到匹配对话" else "No matches")
                                    else (if (zh) "新建第一个对话" else "Start a new chat"),
                                    style = T.body,
                                    color = skin.sub
                                )
                            }
                        }
                    }

                    if (pinnedList.isNotEmpty()) {
                        item("hdr_pinned") {
                            DrawerGroupHeader(
                                title = if (zh) "置顶" else "Pinned",
                                count = pinnedList.size,
                                dotColor = skin.ink,
                                collapsed = false
                            )
                        }
                        itemsIndexed(pinnedList, key = { _, it -> "pin_${it.first.id}" }) { idx, (s, snippet) ->
                            DrawerSessionItem(
                                s = s,
                                active = st.currentRoute !is Route.Drule && s.id == st.currentSessionId,
                                running = s.id in runningIds,
                                matchSnippet = snippet,
                                modifier = Modifier.staggeredEntrance(idx, maxStagger = 4),
                                onClick = { st.openGroupOrSession(s) },
                                onMore = { menuFor = s }
                            )
                        }
                    }

                    workspaceGroups.forEachIndexed { gIdx, (wsId, itemsInWs) ->
                        val wsObj = wsLookup[wsId]
                        val wsTitle = wsObj?.name ?: if (wsId == st.activeWorkspace.id) st.activeWorkspace.name else (if (zh) "默认文件夹" else "Default")
                        val dotColor = if (gIdx % 2 == 0) skin.ink else skin.sub
                        val isCollapsed = collapsedWorkspaces[wsId] == true
                        item("hdr_ws_$wsId") {
                            DrawerGroupHeader(
                                title = wsTitle,
                                count = itemsInWs.size,
                                dotColor = dotColor,
                                collapsed = isCollapsed,
                                onToggle = { collapsedWorkspaces[wsId] = !isCollapsed }
                            )
                        }
                        if (!isCollapsed) {
                            itemsIndexed(itemsInWs, key = { _, it -> "ws_${wsId}_${it.first.id}" }) { idx, (s, snippet) ->
                                DrawerSessionItem(
                                    s = s,
                                    active = st.currentRoute !is Route.Drule && s.id == st.currentSessionId,
                                    running = s.id in runningIds,
                                    matchSnippet = snippet,
                                    modifier = Modifier.staggeredEntrance(idx, maxStagger = 5),
                                    onClick = {
                                        val switchedWs = s.workspaceId.isNotBlank() && s.workspaceId != st.activeWorkspace.id
                                        st.openGroupOrSession(s)
                                        if (switchedWs) {
                                            val targetName = wsLookup[s.workspaceId]?.name ?: s.workspaceId
                                            st.showToast(if (zh) "已切换至工作区：$targetName" else "Switched workspace: $targetName")
                                        }
                                    },
                                    onMore = { menuFor = s }
                                )
                            }
                        }
                    }
                }

                // Floating Settings pill footer — ZERO bottom horizontal divider line!
                val footShape = RoundedCornerShape(17.dp)
                val footRim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
                Surface(
                    onClick = {
                        st.drawerOpen = false
                        st.navigate(Route.Settings)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                        .pressDetent(targetScale = 0.97f)
                        .shadow(
                            elevation = if (skin.dark) 8.dp else 7.dp,
                            shape = footShape,
                            ambientColor = skin.shadowTint,
                            spotColor = skin.shadowTint
                        ),
                    shape = footShape,
                    color = skin.activeRow,
                    border = BorderStroke(0.85.dp, footRim)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 15.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Icon(Lu.Settings, contentDescription = null, tint = skin.ink, modifier = Modifier.size(17.dp))
                        Txt(value = tr("settings"), style = T.bodyBold, color = skin.ink, modifier = Modifier.weight(1f))
                        Txt(value = "v$localVer", style = T.micro, color = skin.faint)
                    }
                }
            }
        }
    }

    menuFor?.let { s ->
        DraAlertDialog(
            onDismissRequest = { menuFor = null },
            containerColor = skin.sheetBg,
            shape = RoundedCornerShape(24.dp),
            title = { Txt(value = s.title, style = T.h2, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlineBtn(
                        text = if (s.pinned) (if (zh) "取消置顶" else "Unpin") else tr("pinned"),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        st.togglePinSession(s.id); menuFor = null
                    }
                    OutlineBtn(tr("rename"), Modifier.fillMaxWidth()) {
                        renameText = s.title; renameTarget = s; menuFor = null
                    }
                    OutlineBtn(tr("fork"), Modifier.fillMaxWidth()) {
                        st.forkSession(s.id); menuFor = null
                    }
                    OutlineBtn(tr("delete"), Modifier.fillMaxWidth(), fg = skin.bad) {
                        st.deleteSession(s.id); menuFor = null
                    }
                }
            },
            confirmButton = { OutlineBtn(tr("cancel")) { menuFor = null } }
        )
    }

    renameTarget?.let { s ->
        DraAlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = skin.sheetBg,
            shape = RoundedCornerShape(24.dp),
            title = { Txt(value = tr("rename"), style = T.h2, color = skin.ink) },
            text = {
                WarmInput(value = renameText, onValueChange = { renameText = it }, placeholder = if (zh) "输入会话标题" else "Title")
            },
            confirmButton = {
                SolidBtn(tr("save")) { st.renameSession(s.id, renameText); renameTarget = null }
            },
            dismissButton = {
                OutlineBtn(tr("cancel")) { renameTarget = null }
            }
        )
    }
}

@Composable
private fun DrawerGroupHeader(
    title: String,
    count: Int,
    dotColor: Color,
    collapsed: Boolean,
    onToggle: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .let { if (onToggle != null) it.clickable(onClick = onToggle) else it }
            .padding(start = 10.dp, end = 8.dp, top = 12.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        Txt(
            value = title,
            style = T.microBold,
            color = skin.sub,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Txt(value = "$count", style = T.micro, color = skin.faint)
        if (onToggle != null) {
            Icon(
                imageVector = if (collapsed) Lu.ChevronRight else Lu.ChevronDown,
                contentDescription = null,
                tint = skin.faint,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun DrawerSessionItem(
    s: SessionEntry,
    active: Boolean,
    running: Boolean,
    matchSnippet: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val skin = LocalSkin.current
    val rowShape = RoundedCornerShape(DraRadii.item)
    val rowShadow = if (active) (if (skin.dark) 2.dp else 3.dp) else 0.dp
    val shadowTint = skin.shadowTint
    val rim = if (active) Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom)) else null
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .pressDetent(targetScale = 0.98f)
            .shadow(rowShadow, rowShape, ambientColor = shadowTint, spotColor = shadowTint),
        shape = rowShape,
        color = if (active) skin.activeRow else Color.Transparent,
        border = rim?.let { BorderStroke(0.8.dp, it) }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (running) {
                DraPulseDot(color = skin.fold, size = 6.dp, active = true)
                Spacer(Modifier.width(7.dp))
            } else if (s.mode == "group" && s.groupState != null) {
                GroupAvatarStack(members = s.groupState.members, size = 14.dp)
                Spacer(Modifier.width(6.dp))
            }
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Txt(
                        value = s.title.ifBlank { tr("new_session") },
                        style = if (active) T.capBold else T.cap,
                        color = if (active) skin.ink else skin.ink2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (s.mode == "group") {
                        BetaTag()
                    }
                }
                if (!matchSnippet.isNullOrBlank()) {
                    Txt(
                        value = matchSnippet,
                        style = T.micro,
                        color = skin.sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            Txt(
                value = formatRelTime(s.updatedAt),
                style = T.nano,
                color = skin.faint
            )
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onMore),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Lu.Ellipsis,
                    contentDescription = "Session actions",
                    tint = skin.faint,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

private fun formatRelTime(ts: Long): String = try {
    val calNow = Calendar.getInstance()
    val calTs = Calendar.getInstance().apply { timeInMillis = ts }
    val sameDay = calNow.get(Calendar.YEAR) == calTs.get(Calendar.YEAR) &&
        calNow.get(Calendar.DAY_OF_YEAR) == calTs.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm" else "MM-dd"
    SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ts))
} catch (_: Exception) { "" }
