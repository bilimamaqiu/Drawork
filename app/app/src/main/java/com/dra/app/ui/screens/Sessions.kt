package com.dra.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.R
import com.dra.app.data.local.SessionEntry
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.AppState
import com.dra.app.vm.Route
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 21 DrawerPanel — Full slide-in session list sidebar replacing the redundant fullscreen
 * SessionsScreen (home Tab 0 now opens directly into the current session's ThreadScreen).
 */
@Composable
fun DrawerPanel(st: AppState) {
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    var search by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<SessionEntry?>(null) }
    var renameTarget by remember { mutableStateOf<SessionEntry?>(null) }
    var renameText by remember { mutableStateOf("") }

    fun findMatchSnippet(s: SessionEntry, query: String): String? {
        if (query.isBlank()) return null
        if (s.title.contains(query, ignoreCase = true)) return null
        // Search across produced filenames in messages
        for (m in s.messages.asReversed()) {
            val fileHit = m.fileChanges.firstOrNull { it.path.contains(query, ignoreCase = true) }
            if (fileHit != null) return "📄 ${fileHit.path}"
        }
        // Full-text search across all message contents
        for (m in s.messages.asReversed()) {
            val idx = m.content.indexOf(query, ignoreCase = true)
            if (idx >= 0) {
                val start = (idx - 16).coerceAtLeast(0)
                val end = (idx + query.length + 38).coerceAtMost(m.content.length)
                val raw = m.content.substring(start, end).replace('\n', ' ').trim()
                return (if (start > 0) "…" else "") + raw + (if (end < m.content.length) "…" else "")
            }
        }
        // Also search subagents in this session
        val subHit = s.subagents.firstOrNull {
            it.displayName.contains(query, true) || it.output.contains(query, true)
        }
        if (subHit != null) return "🤖 ${subHit.displayName}"
        return null
    }

    val runningIds by remember {
        derivedStateOf { st.liveStates.filterValues { it.running }.keys }
    }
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
    val recentList = remember(filteredPairs) { filteredPairs.filter { !it.first.pinned } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                st.drawerOpen = false
            }
    ) {
        Surface(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.78f)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            color = skin.paper,
            shadowElevation = 12.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(16.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(R.drawable.brand),
                        contentDescription = "Drawork",
                        modifier = Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Txt(value = tr("app_name"), style = T.h2, color = skin.ink)
                        Txt(
                            value = if (zh) "共 ${filteredPairs.size} 个会话 · 全文检索就绪" else "${filteredPairs.size} sessions",
                            style = T.micro,
                            color = skin.faint
                        )
                    }
                    CircleBtn(icon = Lu.Plus, solid = true, size = 32.dp) {
                        st.createNewSession(openThread = true)
                    }
                }
                Spacer(Modifier.height(12.dp))
                WarmInput(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = if (zh) "全文搜索标题、聊天内容或文件名…" else tr("search_sessions")
                )
                Spacer(Modifier.height(8.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (filteredPairs.isEmpty()) {
                        item("drawer_empty") {
                            WarmCard(onClick = { st.createNewSession(openThread = true) }) {
                                Txt(
                                    value = if (search.isNotBlank()) (if (zh) "未搜到匹配内容" else "No matches") else (if (zh) "新建会话" else "Start a new session"),
                                    style = T.bodyBold,
                                    color = skin.ink
                                )
                                Spacer(Modifier.height(3.dp))
                                Txt(
                                    value = if (zh) "点击立即创建并进入对话" else "Tap to start a clean thread",
                                    style = T.micro,
                                    color = skin.sub
                                )
                            }
                        }
                    }

                    if (pinnedList.isNotEmpty()) {
                        item("hdr_pinned") {
                            Txt(
                                value = if (zh) "置顶" else "Pinned",
                                style = T.microBold,
                                color = skin.faint,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        items(pinnedList, key = { "pin_${it.first.id}" }) { (s, snippet) ->
                            DrawerSessionItem(
                                s = s,
                                active = s.id == st.currentSessionId,
                                running = s.id in runningIds,
                                matchSnippet = snippet,
                                onClick = { st.openSession(s.id) },
                                onMore = { menuFor = s }
                            )
                        }
                    }

                    if (recentList.isNotEmpty()) {
                        if (pinnedList.isNotEmpty()) {
                            item("hdr_recent") {
                                Txt(
                                    value = if (zh) "最近对话" else "Recent",
                                    style = T.microBold,
                                    color = skin.faint,
                                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 4.dp)
                                )
                            }
                        }
                        items(recentList, key = { "rec_${it.first.id}" }) { (s, snippet) ->
                            DrawerSessionItem(
                                s = s,
                                active = s.id == st.currentSessionId,
                                running = s.id in runningIds,
                                matchSnippet = snippet,
                                onClick = { st.openSession(s.id) },
                                onMore = { menuFor = s }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { st.navigate(Route.Workspaces) },
                        modifier = Modifier.weight(1f).height(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = skin.card2,
                        border = BorderStroke(0.6.dp, skin.hair)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Lu.FolderOpen, contentDescription = null, tint = skin.accent, modifier = Modifier.size(15.dp))
                            Txt(
                                value = st.activeWorkspace.name,
                                style = T.capBold,
                                color = skin.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    CircleBtn(icon = Lu.ShieldCheck, size = 40.dp) { st.startPermissionPipeline() }
                    CircleBtn(icon = Lu.Settings, size = 40.dp) { st.navigate(Route.Settings) }
                }
            }
        }
    }

    menuFor?.let { s ->
        AlertDialog(
            onDismissRequest = { menuFor = null },
            containerColor = skin.card,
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
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = skin.card,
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
private fun DrawerSessionItem(
    s: SessionEntry,
    active: Boolean,
    running: Boolean,
    matchSnippet: String? = null,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) skin.card2 else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (active) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(skin.accent)
            )
            Spacer(Modifier.width(8.dp))
        }
        if (running) {
            DraPulseDot(color = skin.accent, size = 6.dp, active = true)
            Spacer(Modifier.width(7.dp))
        } else if (s.pinned && !active) {
            Icon(Lu.Pin, contentDescription = null, tint = skin.accent, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.weight(1f)) {
            Txt(
                value = s.title.ifBlank { tr("new_session") },
                style = if (active) T.bodyBold else T.body,
                color = if (active) skin.ink else skin.ink2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subText = matchSnippet?.takeIf { it.isNotBlank() } ?: s.lastLine
            if (subText.isNotBlank()) {
                Txt(
                    value = subText,
                    style = T.micro,
                    color = if (!matchSnippet.isNullOrBlank()) skin.accent else skin.faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(6.dp))
        Txt(
            value = formatRelTime(s.updatedAt),
            style = T.micro,
            color = skin.faint
        )
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onMore),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Lu.Ellipsis,
                contentDescription = "Session actions",
                tint = skin.faint,
                modifier = Modifier.size(15.dp)
            )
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
