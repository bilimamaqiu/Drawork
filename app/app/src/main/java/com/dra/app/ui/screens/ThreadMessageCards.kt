package com.dra.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.core.content.FileProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.ApprovalOutcome
import com.dra.app.harness.ModelCap
import com.dra.app.harness.RiskClass
import com.dra.app.harness.WorkspaceManager
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.content.Context
import androidx.compose.ui.platform.ClipboardManager
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionEntry
import com.dra.app.vm.SessionLiveState
import kotlinx.coroutines.CoroutineScope

@Composable
internal fun ThreadUserMessageBubble(
    st: AppState,
    sess: SessionEntry,
    idx: Int,
    m: ChatMessage,
    ctx: Context,
    clip: ClipboardManager,
    zh: Boolean
) {
    val skin = LocalSkin.current
                        val parsedUser = remember(m.id, m.content) { parseUserPromptParts(m.content) }
                        val imageAttaches = remember(parsedUser.attachedFiles) {
                            parsedUser.attachedFiles.filter { st.isImageAttachment(it) }
                        }
                        val videoAttaches = remember(parsedUser.attachedFiles) {
                            parsedUser.attachedFiles.filter { st.isVideoAttachment(it) }
                        }
                        val docAttaches = remember(parsedUser.attachedFiles) {
                            parsedUser.attachedFiles.filter { !st.isImageAttachment(it) && !st.isVideoAttachment(it) }
                        }
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (imageAttaches.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val thumbSize = if (imageAttaches.size == 1) 156.dp else 94.dp
                                    imageAttaches.forEach { imgPath ->
                                        WorkspaceImageThumbnail(
                                            st = st,
                                            relPath = imgPath,
                                            modifier = Modifier
                                                .size(thumbSize)
                                                .clip(RoundedCornerShape(16.dp))
                                                .border(0.8.dp, skin.hair, RoundedCornerShape(16.dp))
                                        ) { st.imagePreviewPath = imgPath }
                                    }
                                }
                            }
                            if (videoAttaches.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    videoAttaches.forEach { vidPath ->
                                        val vidName = remember(vidPath) { st.attachmentDisplayName(vidPath) }
                                        val vidSz by produceState(initialValue = "", vidPath, st.activeWorkspace.id) {
                                            value = withContext(Dispatchers.IO) {
                                                formatFileSizeLabel(st.attachmentSizeBytes(vidPath))
                                            }
                                        }
                                        Column(
                                            modifier = Modifier
                                                .width(172.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(skin.card)
                                                .border(0.8.dp, skin.hair, RoundedCornerShape(14.dp))
                                                .clickable {
                                                    runCatching {
                                                        val playUri = when {
                                                            vidPath.startsWith("content://", true) -> Uri.parse(vidPath)
                                                            else -> {
                                                                val node = st.app.workspaces.nodeFor(vidPath)
                                                                val f = (node as? com.dra.app.harness.FileNode)?.rawFile()
                                                                    ?: com.dra.app.harness.HarnessCore.inside(st.app.workspaces.activeDir(), vidPath)
                                                                    ?: java.io.File(vidPath).takeIf { it.isFile }
                                                                    ?: throw IllegalStateException("File not found")
                                                                FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
                                                            }
                                                        }
                                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                                            setDataAndType(playUri, "video/*")
                                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                        }
                                                        ctx.startActivity(intent)
                                                    }.onFailure {
                                                        st.showToast(if (zh) "无法打开本地视频播放器" else "Unable to open video player")
                                                    }
                                                }
                                        ) {
                                            WorkspaceVideoThumbnail(
                                                st = st,
                                                pathOrUri = vidPath,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(100.dp)
                                            )
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Txt(
                                                    value = vidName,
                                                    style = T.microBold,
                                                    color = skin.ink,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                                if (vidSz.isNotBlank()) {
                                                    Txt(value = vidSz, style = T.nano, color = skin.faint)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (m.isVoiceMessage) {
                                VoiceMessageBubble(
                                    durationSec = m.audioDurationSec,
                                    waveform = m.audioWaveform,
                                    transcript = m.audioTranscript,
                                    audioStatus = m.audioStatus,
                                    isPlaying = st.playingVoiceMsgId == m.id,
                                    playProgress = if (st.playingVoiceMsgId == m.id) st.playingVoiceProgress else 0f,
                                    asrDownloading = st.asrDownloading,
                                    asrDownloadFraction = st.asrDownloadFraction,
                                    zh = zh,
                                    onTogglePlay = { st.togglePlayVoiceMessage(m.id, m.audioPath) },
                                    onCopyTranscript = {
                                        val txt = m.audioTranscript.ifBlank { parsedUser.body.ifBlank { m.content } }
                                        clip.setText(AnnotatedString(txt))
                                        st.showToast(if (zh) "已复制语音转写文字" else "Transcript copied")
                                    },
                                    onRetranscribe = { st.retranscribeVoiceMessage(sess.id, m.id) },
                                    onDownloadAsr = { st.retranscribeVoiceMessage(sess.id, m.id) },
                                    onRecallEdit = if (m.audioTranscript.isNotBlank()) ({ st.recallAndEditUserMessage(sess.id, idx) }) else null
                                )
                            } else if (parsedUser.body.isNotBlank() || docAttaches.isNotEmpty() || parsedUser.reserves.isNotEmpty()) {
                                Surface(
                                    modifier = Modifier.widthIn(max = 310.dp),
                                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                                    color = skin.userBubble,
                                    shadowElevation = if (skin.dark) 8.dp else 6.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (parsedUser.body.isNotBlank()) {
                                            Txt(
                                                value = parsedUser.body,
                                                style = T.body.copy(lineHeight = 20.5.sp),
                                                color = skin.userInk
                                            )
                                        }
                                        if (docAttaches.isNotEmpty()) {
                                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                docAttaches.forEach { docPath ->
                                                    val docName = remember(docPath) { st.attachmentDisplayName(docPath) }
                                                    val ext = docName.substringAfterLast('.', "FILE").uppercase().take(4)
                                                    val sz by produceState(initialValue = "", docPath, st.activeWorkspace.id) {
                                                        value = withContext(Dispatchers.IO) {
                                                            formatFileSizeLabel(st.attachmentSizeBytes(docPath))
                                                        }
                                                    }
                                                    Row(
                                                        modifier = Modifier
                                                            .widthIn(min = 170.dp, max = 280.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(skin.card)
                                                            .border(0.65.dp, skin.hair, RoundedCornerShape(10.dp))
                                                            .clickable { st.openWorkspaceFilePreview(docPath) }
                                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .clip(RoundedCornerShape(5.dp))
                                                                .background(skin.accentSoft)
                                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                                        ) {
                                                            Txt(value = ext, style = T.nano.copy(fontWeight = FontWeight.Bold), color = skin.accent)
                                                        }
                                                        Spacer(Modifier.width(7.dp))
                                                        Txt(
                                                            value = docName,
                                                            style = T.microBold,
                                                            color = skin.ink,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.weight(1f, fill = false)
                                                        )
                                                        if (sz.isNotBlank()) {
                                                            Spacer(Modifier.width(6.dp))
                                                            Txt(value = sz, style = T.micro, color = skin.faint)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (parsedUser.reserves.isNotEmpty()) {
                                            Row(
                                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                parsedUser.reserves.forEach { res ->
                                                    Pill(
                                                        text = "📌 ${res.substringAfterLast('/')}",
                                                        bg = skin.card,
                                                        fg = skin.sub,
                                                        border = skin.hair
                                                    )
                                                }
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.align(Alignment.End),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .clickable { st.recallAndEditUserMessage(sess.id, idx) }
                                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Lu.Pencil, contentDescription = "Edit", tint = skin.userInk.copy(alpha = 0.65f), modifier = Modifier.size(11.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Txt(value = if (zh) "撤回重编" else "Edit", style = T.micro.copy(fontSize = 10.sp), color = skin.userInk.copy(alpha = 0.65f))
                                            }
                                            Row(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(99.dp))
                                                    .clickable {
                                                        clip.setText(AnnotatedString(parsedUser.body.ifBlank { m.content }))
                                                        st.showToast(if (zh) "已复制问题" else "Question copied")
                                                    }
                                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Lu.Copy, contentDescription = "Copy", tint = skin.userInk.copy(alpha = 0.65f), modifier = Modifier.size(11.dp))
                                                Spacer(Modifier.width(3.dp))
                                                Txt(value = if (zh) "复制" else "Copy", style = T.micro.copy(fontSize = 10.sp), color = skin.userInk.copy(alpha = 0.65f))
                                            }
                                        }
                                    }
                                }
                            }
                        }
}

@Composable
internal fun ThreadAssistantMessageBubble(
    st: AppState,
    sess: SessionEntry,
    idx: Int,
    m: ChatMessage,
    liveRunning: Boolean,
    livePausedByStop: Boolean,
    ctx: Context,
    scope: CoroutineScope,
    clip: ClipboardManager,
    zh: Boolean
) {
    val skin = LocalSkin.current
                        var showTurnProcess by remember(m.id, st.showThinkingInline) {
                            mutableStateOf(st.showThinkingInline && m.reasoning.isNotBlank())
                        }
                        val isLastAssistant = idx == sess.messages.lastIndex && !liveRunning && !livePausedByStop
                        val quickOpts = remember(m.id, isLastAssistant) {
                            if (isLastAssistant) extractQuickOptions(m.content) else emptyList()
                        }

                        Column(Modifier.fillMaxWidth()) {
                            // Per-message frozen backend brand header (never mutates when switching active session backend)
                            val (msgBackend, msgModel) = remember(m.id, m.backendId, m.modelLabel, m.steps.size) {
                                com.dra.app.harness.OfficialBackendModels.resolveMessageBackendAndModel(
                                    backendId = m.backendId,
                                    modelLabel = m.modelLabel,
                                    steps = m.steps,
                                    msgId = m.id,
                                    content = m.content
                                )
                            }
                            Row(
                                modifier = Modifier.padding(bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BackendBrandLogo(id = msgBackend, size = 18.dp)
                                val titleTxt = if (msgBackend == com.dra.app.harness.OfficialBackendId.DRAWORK) "Drawork" else msgBackend.titleEn
                                Txt(
                                    value = titleTxt,
                                    style = T.microBold,
                                    color = skin.ink
                                )
                                if (msgModel.isNotBlank() && msgModel != titleTxt) {
                                    Txt(
                                        value = "· $msgModel",
                                        style = T.micro,
                                        color = skin.faint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            // Dedicated per-turn process card (strictly scoped to THIS turn only — never accumulated across turns)
                            if (m.reasoning.isNotBlank() || m.steps.isNotEmpty()) {
                                val stepErrs = m.steps.count { it.done && !it.ok }
                                val headerTitle = buildString {
                                    if (m.steps.isNotEmpty()) {
                                        append(if (zh) "本轮过程 · ${m.steps.size} 步" else "Turn process · ${m.steps.size} steps")
                                    }
                                    if (m.reasoning.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(if (zh) "思考 ${m.reasoning.length} 字" else "Thought ${m.reasoning.length}")
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(skin.card)
                                        .border(0.7.dp, skin.hair, RoundedCornerShape(12.dp))
                                        .clickable { showTurnProcess = !showTurnProcess }
                                        .padding(horizontal = 11.dp, vertical = 8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        DraPulseDot(
                                            color = if (stepErrs > 0) skin.warn else skin.ok,
                                            size = 6.5.dp,
                                            active = false
                                        )
                                        Txt(
                                            value = headerTitle,
                                            style = T.microBold,
                                            color = skin.sub,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = if (showTurnProcess) Lu.ChevronDown else Lu.ChevronRight,
                                            contentDescription = null,
                                            tint = skin.faint,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    AnimatedVisibility(visible = showTurnProcess) {
                                        Column(
                                            modifier = Modifier.padding(top = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (m.reasoning.isNotBlank()) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(skin.card2)
                                                        .padding(horizontal = 9.dp, vertical = 7.dp)
                                                ) {
                                                    Txt(value = m.reasoning, style = T.micro, color = skin.sub)
                                                }
                                            }
                                            if (m.steps.isNotEmpty()) {
                                                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                    m.steps.forEach { step ->
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            DraPulseDot(
                                                                color = if (!step.done) skin.accent else if (step.ok) skin.ok else skin.bad,
                                                                size = 5.5.dp,
                                                                active = !step.done
                                                            )
                                                            Spacer(Modifier.width(7.dp))
                                                            Txt(
                                                                value = step.title,
                                                                style = T.microBold,
                                                                color = skin.ink,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.weight(1f)
                                                            )
                                                            if (step.toolName.isNotBlank()) {
                                                                Txt(
                                                                    value = step.toolName.substringAfterLast("__"),
                                                                    style = T.micro.copy(fontSize = 10.sp),
                                                                    color = skin.faint
                                                                )
                                                            }
                                                        }
                                                        if (step.detail.isNotBlank()) {
                                                            Txt(
                                                                value = step.detail.take(180),
                                                                style = T.micro,
                                                                color = skin.sub,
                                                                maxLines = 2,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.padding(start = 13.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                            }

                            MarkdownBody(
                                text = m.content,
                                stylePreset = st.replyStylePreset,
                                onCopied = { st.showToast(if (zh) "已复制" else "Copied") },
                                onOpenUrl = { url -> st.openMiniBrowser(url) },
                                onOpenCodePreview = { lang, code ->
                                    val ext = if (lang == "svg") "svg" else "html"
                                    val previewFile = ".dra_preview/snippet_${System.currentTimeMillis() % 10000}.$ext"
                                    scope.launch(Dispatchers.IO) {
                                        val content = when (lang) {
                                            "mermaid" -> buildOfflineMermaidPreviewHtml(code, skin.dark)
                                            "chart", "echarts", "plot" -> buildOfflineChartPreviewHtml(code, skin.dark, zh)
                                            else -> code
                                        }
                                        st.app.workspaces.nodeFor(previewFile)?.put(content, append = false)
                                        withContext(Dispatchers.Main) {
                                            st.openMiniBrowser(previewFile, if (zh) "代码预览.$ext" else "Preview.$ext")
                                        }
                                    }
                                }
                            )

                            val urlsInReply = remember(m.id, m.content) { extractMessageUrls(m.content) }
                            if (urlsInReply.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    urlsInReply.forEach { link ->
                                        Pill(
                                            text = "🌐 ${link.removePrefix("https://").removePrefix("http://").take(28)}",
                                            bg = skin.card2,
                                            fg = skin.ink,
                                            border = skin.hair
                                        ) {
                                            st.openMiniBrowser(link)
                                        }
                                    }
                                }
                            }

                            if (m.fileChanges.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                val canRollbackTurn by produceState(
                                    initialValue = false,
                                    m.checkpointId,
                                    m.checkpointRolledBack,
                                    st.fileChanges.size
                                ) {
                                    value = if (m.checkpointId.isNotBlank() && !m.checkpointRolledBack) {
                                        withContext(Dispatchers.IO) { st.hasTurnCheckpoint(m.checkpointId) }
                                    } else false
                                }
                                TurnFileChangesCard(
                                    st = st,
                                    changes = m.fileChanges,
                                    zh = zh,
                                    defaultExpanded = isLastAssistant,
                                    canRollback = canRollbackTurn,
                                    rolledBack = m.checkpointRolledBack,
                                    onRollback = {
                                        st.rollbackTurnCheckpoint(sess.id, m.id, m.checkpointId)
                                    },
                                    onPreview = { fc -> st.openMiniBrowser(fc.path, fc.path.substringAfterLast('/')) },
                                    onOpenAppFolder = { fc -> st.openFolderInApp(fc.path) },
                                    onOpenSystemFolder = { fc -> st.openFolderInSystem(fc.path) }
                                )
                            }

                            Spacer(Modifier.height(8.dp))
                            val isSpeakingThis = st.speakingMsgId == m.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(end = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(if (isSpeakingThis) skin.accentSoft else Color.Transparent)
                                        .clickable { st.toggleSpeakMessage(m.id, m.content, zh) }
                                        .padding(horizontal = if (isSpeakingThis) 7.dp else 2.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isSpeakingThis) Lu.Square else Lu.Volume2,
                                        contentDescription = if (isSpeakingThis) "Stop reading" else "Read aloud",
                                        tint = if (isSpeakingThis) skin.accent else skin.sub,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Txt(
                                        value = if (isSpeakingThis) (if (zh) "停读" else "Stop") else (if (zh) "朗读" else "Speak"),
                                        style = T.microBold,
                                        color = if (isSpeakingThis) skin.accent else skin.sub
                                    )
                                }
                                SubtleTurnAction(if (zh) "复制" else "Copy") {
                                    clip.setText(AnnotatedString(m.content))
                                    st.showToast(if (zh) "已复制回复" else "Copied reply")
                                }
                                SubtleTurnAction(if (zh) "导长图" else "Image") {
                                    scope.launch(Dispatchers.IO) {
                                        val res = ShareExportEngine.exportReplyLongImageAndShare(ctx, sess.title, m.content, st.replyStylePreset, skin.dark)
                                        withContext(Dispatchers.Main) {
                                            res.onSuccess { st.showToast(if (zh) "已保存相册并打开分享" else "Saved & sharing image") }
                                                .onFailure { st.showToast(it.message ?: if (zh) "导出失败" else "Export failed") }
                                        }
                                    }
                                }
                                SubtleTurnAction(if (zh) "导 PDF" else "PDF") {
                                    scope.launch(Dispatchers.IO) {
                                        val res = ShareExportEngine.exportReplyPdfAndShare(ctx, sess.title, m.content)
                                        withContext(Dispatchers.Main) {
                                            res.onFailure { st.showToast(it.message ?: if (zh) "PDF 导出失败" else "PDF export failed") }
                                        }
                                    }
                                }
                                val isInterrupted = m.content.contains("输出因网络波动中断") ||
                                    m.content.contains("任务中断（") ||
                                    m.content.contains("未返回有效正文") ||
                                    m.content.contains("未输出正文") ||
                                    m.content.contains("未补充最终文字总结") ||
                                    m.content.contains("Stream interrupted (") ||
                                    m.content.contains("Task interrupted (") ||
                                    m.content.contains("empty reply") ||
                                    m.content.contains("reasoning without a final answer") ||
                                    m.content.startsWith("Error:")
                                if (isInterrupted && !liveRunning) {
                                    Pill(
                                        text = if (zh) "继续执行" else "Continue",
                                        bg = skin.accentSoft,
                                        fg = skin.accent
                                    ) {
                                        st.sendMessage(
                                            sess.id,
                                            if (zh) "请紧接上一轮已完成的内容继续执行并补全剩余结果，不要重复已经输出的部分。"
                                            else "Please continue seamlessly from where the previous response was interrupted without repeating completed parts."
                                        )
                                    }
                                }
                                SubtleTurnAction(tr("retry")) {
                                    st.retryFromMessage(sess.id, idx)
                                }
                                SubtleTurnAction(tr("fork")) {
                                    st.forkAtMessage(sess.id, idx)
                                }
                                SubtleTurnAction(tr("save_memory")) {
                                    st.saveMemory(sess.title, m.content.take(500), pinned = false)
                                    st.showToast(if (zh) "已存入记忆" else "Saved to memory")
                                }
                            }

                            if (quickOpts.isNotEmpty()) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    quickOpts.forEach { opt ->
                                        Pill(
                                            text = opt,
                                            bg = skin.accentSoft,
                                            fg = skin.accent,
                                            border = skin.accent.copy(0.28f)
                                        ) { st.sendMessage(sess.id, opt) }
                                    }
                                }
                            }
                        }
}