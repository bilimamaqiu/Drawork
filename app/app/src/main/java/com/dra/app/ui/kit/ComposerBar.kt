package com.dra.app.ui.kit

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.harness.AccessTier
import com.dra.app.harness.HarnessCore
import com.dra.app.harness.ModelCap
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.ComposerChip
import com.dra.app.vm.Route
import kotlinx.coroutines.launch

data class ComposerTrigger(
    val mode: String,
    val query: String,
    val startIdx: Int,
    val endIdx: Int
) {
    val open: Boolean get() = mode.isNotEmpty()
}

private val COMPOSER_TRIGGER_RE = Regex("""(^|[\s\n])([@/])([^\s@/]{0,20})$""")

fun detectComposerTrigger(text: String, cursor: Int): ComposerTrigger {
    val safeCursor = cursor.coerceIn(0, text.length)
    val prefix = text.substring(0, safeCursor)
    val m = COMPOSER_TRIGGER_RE.find(prefix) ?: return ComposerTrigger("", "", 0, safeCursor)
    val lead = m.groupValues[1]
    val mode = m.groupValues[2]
    val query = m.groupValues[3]
    val startIdx = m.range.first + lead.length
    return ComposerTrigger(mode = mode, query = query, startIdx = startIdx, endIdx = safeCursor)
}

fun replaceComposerTrigger(
    text: String,
    trigger: ComposerTrigger,
    replacement: String = ""
): Pair<String, Int> {
    if (!trigger.open) {
        if (replacement.isEmpty()) return text to text.length
        val prefix = if (text.isEmpty() || text.endsWith(" ") || text.endsWith("\n")) text else "$text "
        val next = prefix + replacement
        return next to next.length
    }
    val before = text.substring(0, trigger.startIdx.coerceIn(0, text.length))
    val after = text.substring(trigger.endIdx.coerceIn(0, text.length))
    val joinedAfter = if (replacement.isEmpty()) after.trimStart(' ') else after
    val next = before + replacement + joinedAfter
    val newCursor = before.length + replacement.length
    return next to newCursor
}

fun toggleQuickTriggerSymbol(text: String, cursor: Int, symbol: String): Pair<String, Int> {
    val curTrigger = detectComposerTrigger(text, cursor)
    if (curTrigger.open) {
        return if (curTrigger.mode == symbol && curTrigger.query.isEmpty()) {
            replaceComposerTrigger(text, curTrigger, "")
        } else if (curTrigger.mode != symbol) {
            replaceComposerTrigger(text, curTrigger, symbol)
        } else {
            replaceComposerTrigger(text, curTrigger, "")
        }
    }
    val safeCursor = cursor.coerceIn(0, text.length)
    val before = text.substring(0, safeCursor)
    val after = text.substring(safeCursor)
    val needSpace = before.isNotEmpty() && !before.last().isWhitespace()
    val insert = if (needSpace) " $symbol" else symbol
    val next = before + insert + after
    return next to (before.length + insert.length)
}

fun effortDisplayLabel(level: String, zh: Boolean): String = when (level) {
    "" -> if (zh) "自动" else "Auto"
    "off" -> if (zh) "关" else "Off"
    "minimal" -> if (zh) "极低" else "Minimal"
    "low" -> if (zh) "低" else "Low"
    "medium" -> if (zh) "中" else "Medium"
    "high" -> if (zh) "高" else "High"
    "xhigh" -> if (zh) "很高" else "XHigh"
    "max" -> "max"
    else -> level
}

/**
 * Inline composer control bar anchored directly above `InputDock` on both
 * `SessionsScreen` and `ThreadScreen`. Exposes AccessTier selector, quick workspace switcher,
 * process visibility toggle, slash-command bar, automatic Video URL detection pill,
 * and pending attachment / reserve pills.
 */
@Composable
fun ComposerControlBar(
    st: AppState,
    showProcessToggle: Boolean = false,
    sessionId: String? = null,
    draftText: String = "",
    cursorIndex: Int = draftText.length,
    onUpdateDraft: ((newText: String, newCursor: Int) -> Unit)? = null,
    onOpenAttach: (() -> Unit)? = null,
    onOpenUsage: (() -> Unit)? = null,
    onInsertSlash: (String) -> Unit
) {
    val skin = LocalSkin.current
    val lang = com.dra.app.ui.LocalLang.current
    val zh = lang != "en"

    var showModelSheet by remember { mutableStateOf(false) }
    var showAccessSheet by remember { mutableStateOf(false) }
    var showMultiPicker by remember { mutableStateOf(false) }
    var showAutoConfirm by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    fun updateDraft(nextText: String, nextCursor: Int) {
        if (onUpdateDraft != null) {
            onUpdateDraft(nextText, nextCursor.coerceIn(0, nextText.length))
        } else {
            onInsertSlash(nextText)
        }
    }

    val sess = sessionId?.let { sid -> st.sessions.firstOrNull { it.id == sid } }
    val detectedUrls = remember(draftText) { HarnessCore.extractVideoUrls(draftText) }
    val primaryVideoUrl = detectedUrls.firstOrNull()
    val videoPlatform = remember(primaryVideoUrl) { primaryVideoUrl?.let { HarnessCore.detectVideoPlatform(it) }.orEmpty() }
    val trigger = remember(draftText, cursorIndex) { detectComposerTrigger(draftText, cursorIndex) }
    val activeChips = st.composerChipsFor(sessionId)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 4.dp)
    ) {
        // Live floating "/" & "@" popup panel (Desktop-parity)
        AnimatedVisibility(
            visible = trigger.open,
            enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(),
            exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()
        ) {
            ComposerMentionPanel(
                st = st,
                trigger = trigger,
                sessionId = sessionId,
                zh = zh,
                onDismiss = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                },
                onPickAttach = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                    onOpenAttach?.invoke()
                },
                onSwitchToAt = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "@")
                    updateDraft(next, c)
                },
                onOpenMultiPicker = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                    showMultiPicker = true
                },
                onToggleChip = { chip, exclusiveToggle ->
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                    if (exclusiveToggle) {
                        st.toggleComposerChip(sessionId, chip)
                    } else {
                        st.addComposerChip(sessionId, chip)
                    }
                },
                onClearAll = {
                    updateDraft("", 0)
                    st.clearComposerChips(sessionId)
                },
                onRunWorktree = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                    st.createWorktreeBranchForComposer(sessionId)
                },
                onRunExport = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                    st.exportTurnMarkdownForComposer(sessionId)
                },
                onRunNewSession = {
                    val (next, c) = replaceComposerTrigger(draftText, trigger, "")
                    updateDraft(next, c)
                    st.createNewSession(openThread = true)
                },
                onInsertSkill = { skillName ->
                    val snippet = if (zh) "用「$skillName」技能：" else "Use skill \"$skillName\": "
                    val (next, c) = replaceComposerTrigger(draftText, trigger, snippet)
                    updateDraft(next, c)
                }
            )
        }

        // Active removable composer chips strip (/goal, /plan, /compact, /multi, @session, @turn)
        AnimatedVisibility(
            visible = activeChips.isNotEmpty(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                activeChips.forEach { chip ->
                    val isHighlight = chip.kind == "goal" || chip.kind == "models"
                    val prefix = when (chip.kind) {
                        "session" -> if (zh) "@会话 · " else "@Chat · "
                        "turn" -> if (zh) "@轮次 · " else "@Turn · "
                        else -> ""
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(99.dp))
                            .background(if (isHighlight) skin.accentSoft else skin.card)
                            .border(
                                0.85.dp,
                                if (isHighlight) skin.accent.copy(alpha = 0.45f) else skin.hair2,
                                RoundedCornerShape(99.dp)
                            )
                            .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(
                            value = prefix + chip.label,
                            style = T.microBold,
                            color = if (isHighlight) skin.accent else skin.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 170.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            Lu.X,
                            contentDescription = "Remove chip",
                            tint = if (isHighlight) skin.accent else skin.faint,
                            modifier = Modifier
                                .size(13.dp)
                                .clickable { st.removeComposerChip(sessionId, chip) }
                        )
                    }
                }
            }
        }
        // Animated Video URL detected hint bar (Desktop-parity: paste video link -> instant ready badge)
        AnimatedVisibility(
            visible = primaryVideoUrl != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(skin.accentSoft)
                    .border(0.85.dp, skin.accent.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Lu.forVideoPlatform(videoPlatform), contentDescription = null, tint = skin.accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Txt(
                    value = if (zh) {
                        "已识别${if (videoPlatform.isNotBlank()) " $videoPlatform " else ""}链接"
                    } else {
                        "${if (videoPlatform.isNotBlank()) "$videoPlatform " else ""}link ready"
                    },
                    style = T.microBold,
                    color = skin.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        // Rich multimodal pending attachments + persistent reserves strip
        val hasReserves = sess != null && sess.reserves.isNotEmpty()
        val hasAttaches = st.pendingAttachments.isNotEmpty()
        AnimatedVisibility(
            visible = hasAttaches || hasReserves,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                st.pendingAttachmentsFor(sessionId).forEach { file ->
                    val isImg = st.isImageAttachment(file)
                    val isVid = !isImg && st.isVideoAttachment(file)
                    val szLabel by produceState(initialValue = "", file, st.activeWorkspace.id) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            formatFileSizeLabel(st.attachmentSizeBytes(file))
                        }
                    }
                    if (isImg) {
                        Box(modifier = Modifier.size(62.dp)) {
                            WorkspaceImageThumbnail(
                                st = st,
                                relPath = file,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(0.8.dp, skin.hair, RoundedCornerShape(14.dp))
                            ) { st.imagePreviewPath = file }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .clickable { st.removePendingAttachment(file, sessionId) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.X, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(11.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(skin.accent.copy(alpha = 0.92f))
                                    .clickable { st.doodleImagePath = file }
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Txt(
                                    value = if (zh) "圈选" else "Draw",
                                    style = T.nano,
                                    color = skin.on
                                )
                            }
                            if (sess != null) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Black.copy(alpha = 0.56f))
                                        .clickable {
                                            st.addReserveFile(sess.id, file)
                                            st.removePendingAttachment(file, sessionId)
                                        }
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Icon(Lu.Target, contentDescription = null, tint = Color.White, modifier = Modifier.size(10.dp))
                                }
                            }
                        }
                    } else if (isVid) {
                        Box(modifier = Modifier.size(width = 84.dp, height = 62.dp)) {
                            WorkspaceVideoThumbnail(
                                st = st,
                                pathOrUri = file,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(0.8.dp, skin.hair, RoundedCornerShape(14.dp))
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.68f))
                                    .clickable { st.removePendingAttachment(file, sessionId) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Lu.X, contentDescription = "Remove video", tint = Color.White, modifier = Modifier.size(11.dp))
                            }
                            if (szLabel.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(3.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.Black.copy(alpha = 0.64f))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                ) {
                                    Txt(value = szLabel, style = T.nano, color = Color.White)
                                }
                            }
                        }
                    } else {
                        val dispName = st.attachmentDisplayName(file)
                        val ext = dispName.substringAfterLast('.', "FILE").uppercase().take(4)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = skin.card,
                            border = BorderStroke(0.8.dp, skin.accent.copy(alpha = 0.30f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(skin.accentSoft)
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Txt(
                                        value = ext,
                                        style = T.nano,
                                        color = skin.accent
                                    )
                                }
                                Spacer(Modifier.width(7.dp))
                                Column {
                                    Txt(
                                        value = dispName,
                                        style = T.microBold,
                                        color = skin.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 128.dp)
                                    )
                                    if (szLabel.isNotBlank()) {
                                        Txt(value = szLabel, style = T.nano, color = skin.faint)
                                    }
                                }
                                if (sess != null) {
                                    Spacer(Modifier.width(6.dp))
                                    Icon(
                                        Lu.Target,
                                        contentDescription = "Pin",
                                        tint = skin.accent,
                                        modifier = Modifier.size(13.dp).clickable {
                                            st.addReserveFile(sess.id, file)
                                            st.removePendingAttachment(file, sessionId)
                                        }
                                    )
                                }
                                Spacer(Modifier.width(4.dp))
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .clickable { st.removePendingAttachment(file, sessionId) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Lu.X, contentDescription = "Remove", tint = skin.sub, modifier = Modifier.size(13.dp))
                                }
                            }
                        }
                    }
                }
                sess?.reserves?.forEach { resFile ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(skin.card2)
                            .border(0.75.dp, skin.hair, RoundedCornerShape(12.dp))
                            .padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Lu.Target, contentDescription = null, tint = skin.ink2, modifier = Modifier.size(11.dp))
                        Spacer(Modifier.width(3.dp))
                        Txt(value = resFile.substringAfterLast('/'), style = T.micro, color = skin.ink2, maxLines = 1)
                        Spacer(Modifier.width(5.dp))
                        Icon(
                            Lu.X,
                            contentDescription = "Remove",
                            tint = skin.faint,
                            modifier = Modifier.size(12.dp).clickable { st.removeReserveFile(sess.id, resFile) }
                        )
                    }
                }
            }
        }

        // Minimal 2-control bar: [Engine · Model] + [Unified 3-tier Permission Shield]
        // Workspace & Show-Steps moved to `+` sheet; Thinking Effort & Usage moved to Model sheet;
        // `/` and `@` open automatically while typing; `/multi` invokes multi-model mode.
        val curSessionBackend = st.activeBackendForSession(sessionId)
        val rawModelLabel = st.activeComposerBadgeLabel(sessionId)
        val curModelName = rawModelLabel.let { if (it.length > 22) it.take(21) + "…" else it }
        val activeEffOpts = st.activeEffortOptionsFor(sessionId)
        val activeEffKey = st.effectiveCloudEffortFor(sessionId)
        val modelPillText = if (activeEffOpts.isNotEmpty() && activeEffKey.isNotBlank() && activeEffKey != "off") {
            "$curModelName · ${effortDisplayLabel(activeEffKey, zh)}"
        } else {
            curModelName
        }
        val curSandbox = st.sandboxMode
        val permLabel = when (curSandbox) {
            com.dra.app.harness.SandboxMode.READ_ONLY -> tr("access_read_only_short")
            com.dra.app.harness.SandboxMode.WORKSPACE_WRITE -> tr("access_workspace_short")
            com.dra.app.harness.SandboxMode.FULL_ACCESS -> tr("access_full_short")
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                onClick = { showModelSheet = true },
                shape = RoundedCornerShape(12.dp),
                color = skin.surfaceSolid,
                border = BorderStroke(0.85.dp, skin.hair),
                shadowElevation = if (skin.dark) 2.dp else 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(start = 7.dp, end = 11.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BackendBrandLogo(id = curSessionBackend, size = 16.dp)
                    Txt(
                        value = modelPillText,
                        style = T.microBold,
                        color = skin.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val isFullAccess = curSandbox == com.dra.app.harness.SandboxMode.FULL_ACCESS
            val shieldTint = if (isFullAccess) skin.warn else skin.ink
            Surface(
                onClick = { showAccessSheet = true },
                shape = RoundedCornerShape(12.dp),
                color = skin.surfaceSolid,
                border = BorderStroke(
                    0.85.dp,
                    if (isFullAccess) skin.warn.copy(alpha = 0.36f) else skin.hair
                ),
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Lu.ShieldCheck, contentDescription = null, tint = shieldTint, modifier = Modifier.size(13.dp))
                    Txt(
                        value = permLabel,
                        style = T.microBold,
                        color = if (isFullAccess) skin.warn else skin.ink,
                        maxLines = 1
                    )
                }
            }
        }
    }

    if (showModelSheet) {
        MobileModelEffortSheet(
            st = st,
            sessionId = sessionId,
            zh = zh,
            onOpenUsage = onOpenUsage,
            onOpenMulti = {
                showModelSheet = false
                showMultiPicker = true
            },
            onDismiss = { showModelSheet = false }
        )
    }

    if (showAccessSheet) {
        UnifiedAccessSheet(
            st = st,
            zh = zh,
            onRequestFullAccess = {
                showAccessSheet = false
                showAutoConfirm = true
            },
            onDismiss = { showAccessSheet = false }
        )
    }

    if (showMultiPicker) {
        MultiModelPickerSheet(
            st = st,
            sessionId = sessionId,
            zh = zh,
            onDismiss = { showMultiPicker = false }
        )
    }

    if (showAutoConfirm) {
        com.dra.app.ui.screens.FullAccessRiskDialog(
            onDismiss = { showAutoConfirm = false },
            onConfirm = {
                st.setSandboxMode(com.dra.app.harness.SandboxMode.FULL_ACCESS)
                showAutoConfirm = false
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UnifiedAccessSheet(
    st: AppState,
    zh: Boolean,
    onRequestFullAccess: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val cur = st.sandboxMode
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = skin.surfaceSolid,
        scrimColor = skin.scrim,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = com.dra.app.ui.DraRadii.sheet, topEnd = com.dra.app.ui.DraRadii.sheet),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(34.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(skin.glassInset)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt(
                    value = if (zh) "执行权限" else "Execution Access",
                    style = T.h2,
                    color = skin.ink,
                    modifier = Modifier.weight(1f)
                )
                Pill(text = if (zh) "实时生效" else "Live", bg = skin.foldSoft, fg = skin.foldInk)
            }
            listOf(
                Triple(com.dra.app.harness.SandboxMode.READ_ONLY, tr("access_read_only"), tr("access_read_only_desc")),
                Triple(com.dra.app.harness.SandboxMode.WORKSPACE_WRITE, tr("access_workspace"), tr("access_workspace_desc")),
                Triple(com.dra.app.harness.SandboxMode.FULL_ACCESS, tr("access_full"), tr("access_full_desc"))
            ).forEach { (mode, title, desc) ->
                val sel = cur == mode
                Surface(
                    onClick = {
                        if (mode == com.dra.app.harness.SandboxMode.FULL_ACCESS && cur != mode) {
                            onRequestFullAccess()
                        } else {
                            st.setSandboxMode(mode)
                            onDismiss()
                        }
                    },
                    shape = RoundedCornerShape(15.dp),
                    color = if (sel) skin.activeRow else skin.glassInset,
                    shadowElevation = if (sel) (if (skin.dark) 6.dp else 5.dp) else 0.dp,
                    modifier = Modifier.fillMaxWidth().pressDetent(targetScale = 0.98f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = title, style = T.bodyBold, color = skin.ink)
                            Spacer(Modifier.height(2.dp))
                            Txt(value = desc, style = T.micro, color = skin.sub)
                        }
                        DraCheckBadge(checked = sel, size = 20.dp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MobileModelEffortSheet(
    st: AppState,
    sessionId: String?,
    zh: Boolean,
    onOpenUsage: (() -> Unit)?,
    onOpenMulti: () -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val effortOpts = st.activeEffortOptionsFor(sessionId)
    val supportsEff = effortOpts.isNotEmpty()
    val curEff = st.effectiveCloudEffortFor(sessionId)
    val readyByokProviders = st.byokProviders.filter { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
    val curSessionBackend = st.activeBackendForSession(sessionId)
    var activeTab by remember(sessionId) { mutableStateOf(curSessionBackend) }
    LaunchedEffect(curSessionBackend) { activeTab = curSessionBackend }
    val codexSt = st.backendStates[com.dra.app.harness.OfficialBackendId.CODEX]
    val dshSt = st.backendStates[com.dra.app.harness.OfficialBackendId.DSH]
    val agySt = st.backendStates[com.dra.app.harness.OfficialBackendId.ANTIGRAVITY]

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = skin.surfaceSolid,
        scrimColor = skin.scrim,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = com.dra.app.ui.DraRadii.sheet, topEnd = com.dra.app.ui.DraRadii.sheet),
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 8.dp)
                    .width(34.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(99.dp))
                    .background(skin.glassInset)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Txt(
                    value = if (zh) "模型与思考强度" else "Model & Thinking",
                    style = T.h2,
                    color = skin.ink,
                    modifier = Modifier.weight(1f)
                )
                Pill(
                    text = if (zh) "管理模型" else "Manage",
                    bg = skin.card2,
                    fg = skin.ink,
                    border = skin.hair
                ) {
                    onDismiss()
                    st.navigate(Route.Models)
                }
            }

            // Client switcher tabs: API Key | Codex | DSH | Antigravity
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val tabs = listOf(
                    Triple(
                        com.dra.app.harness.OfficialBackendId.DRAWORK,
                        "API Key",
                        true
                    ),
                    Triple(
                        com.dra.app.harness.OfficialBackendId.CODEX,
                        "Codex",
                        codexSt?.signedIn == true
                    ),
                    Triple(
                        com.dra.app.harness.OfficialBackendId.DSH,
                        "DSH",
                        dshSt?.signedIn == true
                    ),
                    Triple(
                        com.dra.app.harness.OfficialBackendId.ANTIGRAVITY,
                        "Antigravity",
                        agySt?.signedIn == true
                    )
                )
                tabs.forEach { (bid, label, ready) ->
                    val sel = activeTab == bid
                    Surface(
                        onClick = {
                            activeTab = bid
                            if (bid == com.dra.app.harness.OfficialBackendId.DRAWORK) {
                                st.setSessionBackendAndModel(sessionId, bid, "")
                            } else if (ready) {
                                val firstM = st.backendStates[bid]?.selectedModelId
                                    ?: st.backendStates[bid]?.models?.firstOrNull()?.id.orEmpty()
                                st.setSessionBackendAndModel(sessionId, bid, firstM)
                            }
                        },
                        shape = RoundedCornerShape(99.dp),
                        color = if (sel) skin.accent else skin.card2,
                        border = BorderStroke(0.85.dp, if (sel) skin.accent else skin.hair)
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 6.dp, end = 9.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            BackendBrandLogo(id = bid, size = 16.dp)
                            Txt(
                                value = label,
                                style = T.microBold,
                                color = if (sel) skin.on else if (ready) skin.ink else skin.sub,
                                maxLines = 1
                            )
                            if (bid != com.dra.app.harness.OfficialBackendId.DRAWORK) {
                                Box(
                                    modifier = Modifier
                                        .size(5.5.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                ready && sel -> skin.on
                                                ready -> skin.ink
                                                sel -> skin.on.copy(alpha = 0.45f)
                                                else -> skin.faint.copy(alpha = 0.45f)
                                            }
                                        )
                                )
                            }
                        }
                    }
                }
            }

            val activeExtState = if (activeTab != com.dra.app.harness.OfficialBackendId.DRAWORK) {
                st.backendStates[activeTab] ?: st.app.backends.stateOf(activeTab)
            } else null
            val activeExtRefreshing = activeTab != com.dra.app.harness.OfficialBackendId.DRAWORK &&
                st.backendBusyId == "models_${activeTab.wireId}"
            val activeExtNeedsSync = activeExtState != null && activeExtState.signedIn && (
                activeExtState.models.isEmpty() || activeExtState.models.all { it.source == "official_catalog" }
            )
            LaunchedEffect(activeTab, activeExtState?.signedIn, activeExtNeedsSync) {
                if (activeExtNeedsSync && !activeExtRefreshing) {
                    st.refreshBackendAccountModels(activeTab, silent = true)
                }
            }
            // Crisp live account quota bar for whichever backend tab is selected
            val tabQuotaKey = when (activeTab) {
                com.dra.app.harness.OfficialBackendId.CODEX -> "codex"
                com.dra.app.harness.OfficialBackendId.DSH -> "dsh"
                com.dra.app.harness.OfficialBackendId.ANTIGRAVITY -> "agy"
                else -> "drawork"
            }
            // Dual-window quota meter card (5h & weekly bars for Codex/Agy + balance for DSH/BYOK)
            val liveQuota = st.backendQuotaLabel(tabQuotaKey, zh)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(skin.glassInset)
                    .padding(horizontal = 11.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(if (zh) "实时账户额度" else "Live quota", style = T.nano, color = skin.faint)
                    Row(
                        modifier = Modifier.clickable { st.refreshAllBackendQuotas(manual = true) }.padding(horizontal = 4.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        if (st.quotaRefreshing) DraSpinRing(size = 10.dp, color = skin.ink, strokeWidth = 1.5.dp)
                        else Icon(Lu.RefreshCw, contentDescription = null, tint = skin.sub, modifier = Modifier.size(10.dp))
                        Txt(if (st.quotaRefreshing) (if (zh) "刷新中" else "Syncing") else (if (zh) "刷新" else "Refresh"), style = T.nano, color = skin.sub)
                    }
                }
                QuotaWindowsStrip(state = activeExtState, fallbackLabel = liveQuota, zh = zh)
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (activeTab != com.dra.app.harness.OfficialBackendId.DRAWORK) {
                    val bState = activeExtState ?: (st.backendStates[activeTab] ?: st.app.backends.stateOf(activeTab))
                    val refreshingModels = activeExtRefreshing
                    item("ext_client_hdr") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Txt(
                                value = if (bState.signedIn) {
                                    val acctClean = bState.accountLabel
                                        .replace(Regex("""\s*\([^)]*\)\s*$"""), "")
                                        .trim()
                                    if (zh) "${activeTab.titleZh}${if (acctClean.isNotBlank()) " · $acctClean" else ""}"
                                    else "${activeTab.titleEn}${if (acctClean.isNotBlank()) " · $acctClean" else ""}"
                                } else {
                                    if (zh) "尚未登录 ${activeTab.titleZh} 官方账号" else "${activeTab.titleEn} not signed in"
                                },
                                style = T.microBold,
                                color = skin.sub,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (bState.signedIn) {
                                Surface(
                                    onClick = { if (!refreshingModels) st.refreshBackendAccountModels(activeTab, silent = false) },
                                    shape = RoundedCornerShape(99.dp),
                                    color = skin.card2,
                                    border = BorderStroke(0.8.dp, skin.hair)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Lu.RefreshCw, contentDescription = null, tint = skin.accent, modifier = Modifier.size(12.dp))
                                        Txt(
                                            value = if (refreshingModels) (if (zh) "同步中…" else "Syncing…")
                                            else (if (zh) "刷新模型" else "Refresh"),
                                            style = T.microBold,
                                            color = skin.accent
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (!bState.signedIn) {
                        item("ext_client_signin") {
                            WarmCard(onClick = {
                                onDismiss()
                                st.setSessionBackendAndModel(sessionId, activeTab, "")
                                st.startHeadlessBackendLogin(activeTab, sessionId, postAuthLinkInChat = true)
                            }) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    BackendBrandLogo(id = activeTab, size = 34.dp)
                                    Column(Modifier.weight(1f)) {
                                        Txt(
                                            value = if (zh) "后台无感登录 ${activeTab.titleZh}（小窗/浏览器）" else "Sign in ${activeTab.titleEn} (Browser)",
                                            style = T.capBold,
                                            color = skin.accent
                                        )
                                        Txt(
                                            value = if (zh) "不跳终端黑框，完成官方授权后自动同步你的账号模型"
                                            else "No terminal UI — auto-syncs your account models after browser sign-in",
                                            style = T.micro,
                                            color = skin.sub
                                        )
                                    }
                                    Icon(Lu.ChevronRight, contentDescription = null, tint = skin.accent, modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                    } else if (bState.models.isEmpty()) {
                        item("ext_client_nomodels") {
                            WarmCard(onClick = { if (!refreshingModels) st.refreshBackendAccountModels(activeTab, silent = false) }) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Txt(
                                        value = if (refreshingModels) {
                                            if (zh) "正在从你的 ${activeTab.titleZh} 账号实时拉取可用模型…"
                                            else "Fetching available models from your ${activeTab.titleEn} account…"
                                        } else {
                                            if (zh) "暂未拉取到账号可用模型，点此立即从当前账号同步"
                                            else "No account models synced yet. Tap to fetch from your signed-in account."
                                        },
                                        style = T.microBold,
                                        color = if (refreshingModels) skin.accent else skin.ink
                                    )
                                    if (bState.lastError.isNotBlank() && !refreshingModels) {
                                        Txt(
                                            value = bState.lastError.take(120),
                                            style = T.micro,
                                            color = skin.bad,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        itemsIndexed(bState.models, key = { idx, bm -> "ext_${activeTab.wireId}_${idx}_${bm.id}" }) { _, bm ->
                            val curM = st.activeBackendModelForSession(sessionId).ifBlank { bState.selectedModelId }
                            val selected = st.activeBackendForSession(sessionId) == activeTab && curM == bm.id
                            WarmCard(
                                accentBorder = selected,
                                onClick = {
                                    st.setSessionBackendAndModel(sessionId, activeTab, bm.id)
                                    st.showToast(if (zh) "会话已切换为 ${activeTab.wireId} · ${bm.id}" else "Switched to ${activeTab.wireId} · ${bm.id}")
                                    onDismiss()
                                }
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Txt(value = bm.displayName, style = T.bodyBold, color = if (selected) skin.ok else skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (bm.effortModelIds.isNotEmpty()) {
                                                Pill(
                                                    text = if (zh) "已折叠 ${bm.effortModelIds.size} 项" else "${bm.effortModelIds.size}→1",
                                                    bg = skin.accentSoft,
                                                    fg = skin.ink
                                                )
                                            }
                                        }
                                        val effSummary = if (bm.supportedEfforts.isNotEmpty()) {
                                            bm.supportedEfforts.joinToString(" / ") { effortDisplayLabel(it, zh) }
                                        } else if (bm.supportsReasoning) {
                                            if (zh) "自动 / 低 / 中 / 高" else "Auto / Low / Med / High"
                                        } else {
                                            ""
                                        }
                                        val metaLine = listOfNotNull(
                                            bm.id.takeIf { it != bm.displayName },
                                            com.dra.app.harness.ModelCap.capPretty(bm.contextWindow),
                                            effSummary.takeIf { it.isNotBlank() }
                                        ).joinToString(" · ")
                                        Txt(value = metaLine, style = T.micro, color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    if (selected) {
                                        DraCheckBadge(checked = true, size = 20.dp)
                                    }
                                }
                            }
                        }
                    }
                } else {
                item("byok_group_hdr") {
                    Txt(
                        value = if (zh) "我的自备模型（个人 API）" else "My Personal Models (BYOK)",
                        style = T.microBold,
                        color = skin.sub
                    )
                }
                if (readyByokProviders.isEmpty()) {
                    item("byok_empty_hint") {
                        WarmCard(onClick = {
                            onDismiss()
                            st.navigate(Route.Models)
                        }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Txt(
                                        value = if (zh) "导入个人模型列表" else "Import Personal Models",
                                        style = T.capBold,
                                        color = skin.ink
                                    )
                                    Txt(
                                        value = if (zh) "点击配置 OpenAI / DeepSeek / Gemini / 中转站或 JSON 批量导入"
                                        else "Configure personal API providers or import JSON",
                                        style = T.micro,
                                        color = skin.sub
                                    )
                                }
                                Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                } else {
                    readyByokProviders.forEach { prov ->
                        itemsIndexed(prov.models, key = { idx, mid -> "byok_${prov.id}_${idx}_$mid" }) { _, mid ->
                            val selected = st.activeBackendForSession(sessionId) == com.dra.app.harness.OfficialBackendId.DRAWORK &&
                                st.activeProviderId == prov.id && st.activeModelId == mid
                            val cfg = prov.configFor(mid)
                            val dispName = cfg.name.ifBlank { mid }
                            val (ctxCap, _) = prov.effectiveLimits(mid)
                            val hasVision = prov.supportsVision(mid)
                            WarmCard(
                                accentBorder = selected,
                                onClick = {
                                    st.setSessionBackendAndModel(sessionId, com.dra.app.harness.OfficialBackendId.DRAWORK, "")
                                    st.selectByokModel(prov.id, mid)
                                    st.showToast(if (zh) "已切换个人模型：$dispName" else "Switched to $dispName")
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Txt(
                                                value = dispName,
                                                style = T.bodyBold,
                                                color = if (selected) skin.ok else skin.ink,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(skin.ok.copy(alpha = 0.14f))
                                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                                            ) {
                                                Txt(value = prov.displayName.take(10), style = T.nano, color = skin.ok)
                                            }
                                            if (hasVision) {
                                                Box(
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(6.dp))
                                                        .background(skin.accentSoft)
                                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                                ) {
                                                    Txt(value = if (zh) "识图" else "Vision", style = T.nano, color = skin.accent)
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(2.dp))
                                        val ctxTxt = com.dra.app.harness.ModelCap.capPretty(ctxCap).ifBlank { "128K" }
                                        Txt(
                                            value = "$mid · $ctxTxt",
                                            style = T.micro,
                                            color = skin.faint,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (selected) {
                                        Icon(
                                            Lu.Check,
                                            contentDescription = "Selected",
                                            tint = skin.ok,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }

            if (supportsEff) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Txt(
                            value = if (zh) "思考强度" else "Thinking Effort",
                            style = T.capBold,
                            color = skin.ink,
                            modifier = Modifier.weight(1f)
                        )
                        Txt(
                            value = when (curEff) {
                                "off" -> if (zh) "关闭深度思考" else "Thinking off"
                                "minimal", "low" -> if (zh) "轻快省额度" else "Fast & light"
                                "high", "xhigh", "max" -> if (zh) "深度复杂推理" else "Deep reasoning"
                                else -> if (zh) "速度与深度均衡" else "Balanced"
                            },
                            style = T.micro,
                            color = skin.sub
                        )
                    }
                    DraGlidingSegmentedBar(
                        options = effortOpts.map { it to effortDisplayLabel(it, zh) },
                        selectedKey = curEff,
                        useObsidianActive = true,
                        onSelect = { st.saveEffort(it) }
                    )
                }
            }

            if (onOpenUsage != null) {
                Box(Modifier.fillMaxWidth().height(0.7.dp).background(skin.hair))
                Surface(
                    onClick = {
                        onDismiss()
                        onOpenUsage()
                    },
                    shape = RoundedCornerShape(com.dra.app.ui.DraRadii.item),
                    color = skin.card2,
                    border = BorderStroke(0.75.dp, skin.hair),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Txt(value = tr("usage_detail"), style = T.capBold, color = skin.ink)
                            Txt(
                                value = if (zh) "查看本会话 Token 与耗时" else "View tokens & latency breakdown",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Txt(value = if (zh) "查看 ›" else "View ›", style = T.microBold, color = skin.ink)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MultiModelPickerSheet(
    st: AppState,
    sessionId: String?,
    zh: Boolean,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val allCandidates = remember(st.byokProviders) {
        st.byokProviders
            .filter { (it.hasKey || it.isLocalNoKey) && it.models.isNotEmpty() }
            .flatMap { prov ->
                prov.models.map { mid ->
                    Triple(prov.id, mid, st.modelDisplayNameFor(prov.id, mid))
                }
            }
            .distinctBy { "${it.first}:${it.second}" }
    }
    var selected by remember(sessionId, st.byokProviders) {
        val existingChip = st.composerChipsFor(sessionId).firstOrNull { it.kind == "models" }
        val initSet = existingChip?.value?.split(",")?.mapNotNull { token ->
            val parts = token.split("|", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) parts[0] to parts[1] else null
        }?.toSet() ?: emptySet()
        mutableStateOf(initSet)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = skin.surfaceSolid,
        scrimColor = skin.scrim,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = com.dra.app.ui.DraRadii.sheet, topEnd = com.dra.app.ui.DraRadii.sheet)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
                .heightIn(max = 540.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Txt(
                        value = if (zh) "多模型并发对比" else "Multi-Model Compare",
                        style = T.h2,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(2.dp))
                    Txt(
                        value = if (zh) "勾选 2 个以上已导入的自备模型，发送后将并发流式回答并并排对比"
                        else "Select 2+ BYOK models to run in parallel and compare side-by-side",
                        style = T.micro,
                        color = skin.sub
                    )
                }
                Pill(
                    text = "${selected.size}",
                    bg = if (selected.size >= 2) skin.accentSoft else skin.card2,
                    fg = if (selected.size >= 2) skin.accent else skin.sub
                )
            }
            Spacer(Modifier.height(10.dp))
            if (allCandidates.size < 2) {
                QuoteCard {
                    Txt(
                        value = if (zh) "可用模型不足 2 个" else "Fewer than 2 models available",
                        style = T.bodyBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(4.dp))
                    Txt(
                        value = if (zh) "请先在「模型与 API 导入」中添加至少 2 个模型" else "Add at least 2 BYOK models in Settings -> Models first",
                        style = T.cap,
                        color = skin.sub
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlineBtn(if (zh) "去导入模型" else "Import Models") {
                        onDismiss()
                        st.navigate(Route.Models)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(allCandidates, key = { "${it.first}:${it.second}" }) { (provId, modelId, display) ->
                        val pair = provId to modelId
                        val checked = selected.contains(pair)
                        val provLabel = st.byokProviders.firstOrNull { it.id == provId }?.displayName ?: provId
                        WarmCard(
                            accentBorder = checked,
                            onClick = {
                                selected = if (checked) selected - pair else selected + pair
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Txt(value = display, style = T.bodyBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Txt(value = "$provLabel · $modelId", style = T.micro, color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (checked) {
                                    Box(
                                        modifier = Modifier.size(22.dp).clip(CircleShape).background(skin.accent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Lu.Check, contentDescription = null, tint = skin.on, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlineBtn(
                    text = tr("cancel"),
                    modifier = Modifier.weight(1f)
                ) { onDismiss() }
                SolidBtn(
                    text = if (zh) "确认并发 (${selected.size})" else "Compare (${selected.size})",
                    enabled = selected.size >= 2,
                    modifier = Modifier.weight(1f)
                ) {
                    val encoded = selected.joinToString(",") { "${it.first}|${it.second}" }
                    st.addComposerChip(
                        sessionId,
                        ComposerChip("models", if (zh) "${selected.size} 模型并发" else "${selected.size} Models", encoded)
                    )
                    onDismiss()
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private data class MentionRowItem(
    val id: String,
    val title: String,
    val sub: String,
    val meta: String = "",
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val accent: Boolean = false,
    val onClick: () -> Unit
)

@Composable
private fun ComposerMentionPanel(
    st: AppState,
    trigger: ComposerTrigger,
    sessionId: String?,
    zh: Boolean,
    onDismiss: () -> Unit,
    onPickAttach: () -> Unit,
    onSwitchToAt: () -> Unit,
    onOpenMultiPicker: () -> Unit,
    onToggleChip: (ComposerChip, Boolean) -> Unit,
    onClearAll: () -> Unit,
    onRunWorktree: () -> Unit,
    onRunExport: () -> Unit,
    onRunNewSession: () -> Unit,
    onInsertSkill: (String) -> Unit
) {
    val skin = LocalSkin.current
    val q = trigger.query.trim().lowercase()
    val goalActive = st.hasComposerChip(sessionId, "goal")

    val sections: List<Pair<String, List<MentionRowItem>>> = if (trigger.mode == "/") {
        val addItems = listOf(
            MentionRowItem(
                id = "file",
                title = if (zh) "添加文件或图片" else "Add file or image",
                sub = if (zh) "把文件加进这一条消息" else "Attach files to this message",
                meta = if (zh) "附件" else "File",
                icon = Lu.Paperclip,
                onClick = onPickAttach
            ),
            MentionRowItem(
                id = "ref",
                title = if (zh) "@ 引用对话" else "@ Reference session or turn",
                sub = if (zh) "引用一条会话或某一轮对话" else "Reference a past session or turn",
                meta = "@",
                icon = Lu.MessageCircleQuestion,
                onClick = onSwitchToAt
            )
        ).filter { q.isEmpty() || it.id.contains(q) || it.title.lowercase().contains(q) }

        val cmdItems = listOf(
            MentionRowItem(
                id = "goal",
                title = "/goal",
                sub = if (zh) "不做到完成就不停" else "Work persistently until complete",
                meta = if (goalActive) (if (zh) "已开启" else "On") else (if (zh) "模式" else "Mode"),
                icon = Lu.Target,
                accent = goalActive,
                onClick = { onToggleChip(ComposerChip("goal", if (zh) "目标模式" else "Goal"), true) }
            ),
            MentionRowItem(
                id = "multi",
                title = "/multi",
                sub = if (zh) "多模型并发回答，并排对比" else "Run multiple models concurrently to compare",
                meta = if (zh) "并发" else "Multi",
                icon = Lu.Sparkles,
                onClick = onOpenMultiPicker
            ),
            MentionRowItem(
                id = "plan",
                title = "/plan",
                sub = if (zh) "先把计划列出来再动手" else "Outline the plan before editing",
                meta = if (zh) "规划" else "Plan",
                icon = Lu.SquareCheck,
                onClick = { onToggleChip(ComposerChip("plan", if (zh) "先列计划" else "Plan First"), true) }
            ),
            MentionRowItem(
                id = "compact",
                title = "/compact",
                sub = if (zh) "压缩上下文（可指定重点）" else "Compact context with optional focus",
                meta = if (zh) "压缩" else "Compact",
                icon = Lu.Scissors,
                onClick = {
                    val valTxt = if (trigger.query.isNotBlank() && !"compact".startsWith(q)) {
                        if (zh) "压缩一下当前上下文，重点保留这些：${trigger.query.trim()}"
                        else "Compact the conversation context, preserving: ${trigger.query.trim()}"
                    } else ""
                    onToggleChip(ComposerChip("compact", if (zh) "压缩上下文" else "Compact", valTxt), false)
                }
            ),
            MentionRowItem(
                id = "worktree",
                title = "/worktree",
                sub = if (zh) "在当前仓库建一个隔离副本" else "Create an isolated git branch copy",
                meta = "Git",
                icon = Lu.Workflow,
                onClick = onRunWorktree
            ),
            MentionRowItem(
                id = "export",
                title = "/export",
                sub = if (zh) "把这一轮导出成 Markdown" else "Export latest turn as Markdown",
                meta = ".md",
                icon = Lu.Download,
                onClick = onRunExport
            ),
            MentionRowItem(
                id = "new",
                title = "/new",
                sub = if (zh) "新开会话" else "Start a new session",
                meta = if (zh) "会话" else "New",
                icon = Lu.Plus,
                onClick = onRunNewSession
            ),
            MentionRowItem(
                id = "clear",
                title = "/clear",
                sub = if (zh) "清空输入框" else "Clear input and active chips",
                meta = if (zh) "清空" else "Clear",
                icon = Lu.Eraser,
                onClick = onClearAll
            )
        ).filter { q.isEmpty() || it.id.contains(q) || it.title.lowercase().contains(q) || it.sub.lowercase().contains(q) }

        val skillItems = st.skills
            .filter { it.enabled }
            .filter {
                q.isEmpty() ||
                    it.name.lowercase().contains(q) ||
                    it.id.lowercase().contains(q) ||
                    it.description.lowercase().contains(q)
            }
            .take(12)
            .map { sk ->
                MentionRowItem(
                    id = "skill_${sk.id}",
                    title = sk.name,
                    sub = sk.description.ifBlank { if (zh) "已启用的技能模板" else "Enabled skill template" },
                    meta = if (zh) "技能" else "Skill",
                    icon = Lu.Blocks,
                    onClick = { onInsertSkill(sk.name) }
                )
            }

        buildList {
            if (addItems.isNotEmpty()) add((if (zh) "添加" else "Add") to addItems)
            if (cmdItems.isNotEmpty()) add((if (zh) "指令" else "Commands") to cmdItems)
            if (skillItems.isNotEmpty()) add((if (zh) "技能" else "Skills") to skillItems)
        }
    } else {
        val tplItems = st.subagentTemplates
            .filter {
                q.isEmpty() ||
                    it.displayName(zh).lowercase().contains(q) ||
                    it.displayRole(zh).lowercase().contains(q) ||
                    it.displayPrompt(zh).lowercase().contains(q) ||
                    it.name.lowercase().contains(q)
            }
            .take(8)
            .map { tpl ->
                val promptPreview = tpl.displayPrompt(zh)
                MentionRowItem(
                    id = "subtpl_${tpl.id}",
                    title = "@${tpl.displayName(zh)}",
                    sub = tpl.displayRole(zh) + (if (promptPreview.isNotBlank()) " · ${promptPreview.take(36)}" else ""),
                    meta = if (zh) "派子代理" else "Spawn",
                    icon = Lu.Sparkles,
                    accent = true,
                    onClick = {
                        onDismiss()
                        st.spawnTemplateSubagent(tpl, userFocus = "", sessionId = sessionId ?: st.currentSessionId)
                    }
                )
            }

        val sessionItems = st.sessions
            .filter { !it.archived && it.messages.isNotEmpty() }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) }
            .take(10)
            .map { s ->
                val turns = s.messages.count { it.role == "user" }.coerceAtLeast(1)
                MentionRowItem(
                    id = "sess_${s.id}",
                    title = s.title.ifBlank { if (zh) "未命名会话" else "Untitled" },
                    sub = s.messages.lastOrNull()?.content?.replace("\n", " ")?.take(52).orEmpty(),
                    meta = if (zh) "$turns 轮" else "$turns turns",
                    icon = Lu.MessageCircleQuestion,
                    onClick = {
                        onToggleChip(ComposerChip("session", s.title.take(20).ifBlank { if (zh) "会话" else "Session" }, s.title), false)
                    }
                )
            }

        val targetSess = sessionId?.let { sid -> st.sessions.firstOrNull { it.id == sid } } ?: st.currentSession()
        val userTurns = targetSess.messages.filter { it.role == "user" }.reversed()
        val turnItems = userTurns
            .filter { q.isEmpty() || it.content.lowercase().contains(q) }
            .take(10)
            .mapIndexed { idx, msg ->
                val preview = msg.content.replace("\n", " ").trim().take(48)
                val meta = if (idx == 0) (if (zh) "最近" else "Latest") else "-$idx"
                MentionRowItem(
                    id = "turn_${msg.id}",
                    title = preview.ifBlank { "(Empty)" },
                    sub = if (zh) "引用当前会话中的这一轮提问" else "Reference this user turn",
                    meta = meta,
                    icon = Lu.CircleDot,
                    onClick = {
                        onToggleChip(ComposerChip("turn", preview.take(22), preview), false)
                    }
                )
            }

        val wsFilePaths by produceState<List<String>>(initialValue = emptyList(), q, st.activeWorkspace.id, st.fileChanges.size) {
            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                st.fuzzySearchWorkspaceFiles(q, limit = 10)
            }
        }
        val wsFileItems = wsFilePaths.map { relPath ->
            val fileName = relPath.substringAfterLast('/')
            val parentDir = relPath.substringBeforeLast('/', "").ifBlank { st.activeWorkspace.name }
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val fileIcon = when (ext) {
                "png", "jpg", "jpeg", "webp", "gif" -> Lu.Image
                "kt", "java", "js", "ts", "tsx", "jsx", "py", "json", "xml", "html", "css", "sh", "sql", "yaml", "yml" -> Lu.FileCode
                else -> Lu.FileText
            }
            MentionRowItem(
                id = "wsfile_$relPath",
                title = fileName,
                sub = parentDir,
                meta = ext.uppercase().take(4).ifBlank { if (zh) "文件" else "File" },
                icon = fileIcon,
                onClick = {
                    onToggleChip(ComposerChip("file", fileName.take(24), relPath), false)
                }
            )
        }

        buildList {
            if (wsFileItems.isNotEmpty()) add((if (zh) "工作区文件" else "Workspace Files") to wsFileItems)
            if (tplItems.isNotEmpty()) add((if (zh) "一键派发子智能体" else "Subagent Templates") to tplItems)
            if (sessionItems.isNotEmpty()) add((if (zh) "会话" else "Sessions") to sessionItems)
            if (turnItems.isNotEmpty()) add((if (zh) "这一轮的对话" else "Turns in session") to turnItems)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(18.dp),
        color = skin.sheetBg,
        shadowElevation = if (skin.dark) 4.dp else 6.dp,
        border = BorderStroke(0.9.dp, skin.hair2)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt(
                    value = if (trigger.mode == "/") {
                        if (zh) "快捷指令与技能 · /" else "Commands & Skills · /"
                    } else {
                        if (zh) "引用文件、会话与子代理 · @" else "Reference Files, Sessions & Agents · @"
                    },
                    style = T.microBold,
                    color = skin.accent,
                    modifier = Modifier.weight(1f)
                )
                if (trigger.query.isNotEmpty()) {
                    Pill(text = trigger.query, bg = skin.card2, fg = skin.sub)
                    Spacer(Modifier.width(6.dp))
                }
                Icon(
                    Lu.X,
                    contentDescription = "Close",
                    tint = skin.faint,
                    modifier = Modifier.size(16.dp).clickable(onClick = onDismiss)
                )
            }
            if (sections.isEmpty()) {
                Txt(
                    value = if (zh) "没有匹配的条目" else "No matching items",
                    style = T.cap,
                    color = skin.sub,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    sections.forEach { (groupTitle, items) ->
                        item(key = "hdr_$groupTitle") {
                            Txt(
                                value = groupTitle,
                                style = T.microBold,
                                color = skin.faint,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                        items(items, key = { "${groupTitle}_${it.id}" }) { row ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (row.accent) skin.accentSoft else Color.Transparent)
                                    .clickable(onClick = row.onClick)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (row.accent) skin.accent.copy(alpha = 0.16f) else skin.card2),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        row.icon,
                                        contentDescription = null,
                                        tint = if (row.accent) skin.accent else skin.sub,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Txt(
                                        value = row.title,
                                        style = T.bodyBold,
                                        color = if (row.accent) skin.accent else skin.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (row.sub.isNotBlank()) {
                                        Txt(
                                            value = row.sub,
                                            style = T.micro,
                                            color = skin.sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (row.meta.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Pill(
                                        text = row.meta,
                                        bg = if (row.accent) skin.accent else skin.card2,
                                        fg = if (row.accent) skin.on else skin.sub
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
