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

@Composable
internal fun SubtleTurnAction(label: String, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Txt(
        value = label,
        style = T.microBold,
        color = skin.faint,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 3.dp)
    )
}

internal val URL_EXTRACT_REGEX = Regex("""https?://[^\s\)\]>\"'<>`]+""")

internal fun extractMessageUrls(text: String): List<String> =
    URL_EXTRACT_REGEX.findAll(text)
        .map { it.value.trimEnd('.', ',', ';', ':', '!') }
        .distinct()
        .take(3)
        .toList()

internal fun classifyOutputFileKind(path: String): String {
    val ext = path.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "png", "jpg", "jpeg", "webp", "gif" -> "image"
        "mp4", "mov", "mkv", "webm", "m4v", "3gp", "avi" -> "video"
        "html", "htm", "svg" -> "web"
        "csv", "tsv", "xlsx", "xls" -> "table"
        "md", "pdf", "docx", "doc", "txt" -> "doc"
        else -> "code"
    }
}

@Composable
internal fun TurnFileChangesCard(
    st: AppState,
    changes: List<TurnFileChange>,
    zh: Boolean,
    defaultExpanded: Boolean,
    canRollback: Boolean = false,
    rolledBack: Boolean = false,
    onRollback: (() -> Unit)? = null,
    onPreview: (TurnFileChange) -> Unit,
    onOpenAppFolder: (TurnFileChange) -> Unit,
    onOpenSystemFolder: (TurnFileChange) -> Unit
) {
    val skin = LocalSkin.current
    var expanded by remember(changes) { mutableStateOf(defaultExpanded) }
    var expandedDiffPath by remember(changes) { mutableStateOf<String?>(null) }
    var confirmRollback by remember(changes) { mutableStateOf(false) }

    val imageFiles = remember(changes) { changes.filter { it.op != "delete" && classifyOutputFileKind(it.path) == "image" } }
    val otherFiles = remember(changes) { changes.filter { it.op == "delete" || classifyOutputFileKind(it.path) != "image" } }

    val creates = changes.count { it.op == "create" }
    val edits = changes.count { it.op == "modify" }
    val deletes = changes.count { it.op == "delete" }
    val summaryParts = buildList {
        if (creates > 0) add(if (zh) "+$creates 新增" else "+$creates added")
        if (edits > 0) add(if (zh) "~$edits 修改" else "~$edits modified")
        if (deletes > 0) add(if (zh) "-$deletes 删除" else "-$deletes deleted")
    }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(skin.card)
            .border(0.8.dp, skin.hair, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(Lu.FileCode, contentDescription = null, tint = skin.accent, modifier = Modifier.size(16.dp))
            Txt(
                value = if (zh) "本轮产出文件 (${changes.size})" else "Turn outputs (${changes.size})",
                style = T.capBold,
                color = skin.ink,
                modifier = Modifier.weight(1f)
            )
            if (rolledBack) {
                Pill(
                    text = if (zh) "已回滚" else "Reverted",
                    bg = skin.card2,
                    fg = skin.faint
                )
            } else if (canRollback && onRollback != null) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(99.dp))
                        .background(skin.bad.copy(alpha = 0.10f))
                        .border(0.7.dp, skin.bad.copy(alpha = 0.28f), RoundedCornerShape(99.dp))
                        .clickable { confirmRollback = true }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(Lu.RotateCcw, contentDescription = "Rollback", tint = skin.bad, modifier = Modifier.size(11.dp))
                    Txt(
                        value = if (zh) "回滚本轮" else "Rollback",
                        style = T.microBold,
                        color = skin.bad
                    )
                }
            } else if (summaryParts.isNotBlank()) {
                Txt(value = summaryParts, style = T.micro, color = skin.sub)
            }
            Icon(
                imageVector = if (expanded) Lu.ChevronDown else Lu.ChevronRight,
                contentDescription = null,
                tint = skin.faint,
                modifier = Modifier.size(14.dp)
            )
        }

        if (confirmRollback && onRollback != null) {
            DraAlertDialog(
                onDismissRequest = { confirmRollback = false },
                containerColor = skin.sheetBg,
                title = { Txt(value = if (zh) "回滚本轮文件改动？" else "Rollback Turn File Changes?", style = T.h3, color = skin.ink) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Txt(
                            value = if (zh) "以下 ${changes.size} 个文件将恢复为本轮执行前的状态（本轮新建的文件将被移除）："
                            else "${changes.size} file(s) will be restored to their pre-turn state:",
                            style = T.cap,
                            color = skin.sub
                        )
                        changes.take(8).forEach { fc ->
                            val tag = when (fc.op) {
                                "create" -> if (zh) "删除新建" else "Delete"
                                "delete" -> if (zh) "恢复已删" else "Restore"
                                else -> if (zh) "还原内容" else "Revert"
                            }
                            Txt(value = "• [$tag] ${fc.path}", style = T.mono, color = skin.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                confirmButton = {
                    SolidBtn(if (zh) "确认回滚" else "Rollback") {
                        confirmRollback = false
                        onRollback()
                    }
                },
                dismissButton = {
                    OutlineBtn(if (zh) "取消" else "Cancel") { confirmRollback = false }
                }
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 1. Visual Image Gallery for produced images
                if (imageFiles.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        imageFiles.forEach { img ->
                            Column(
                                modifier = Modifier
                                    .width(126.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(skin.card2)
                                    .border(0.7.dp, skin.hair, RoundedCornerShape(12.dp))
                                    .clickable { st.imagePreviewPath = img.path },
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                WorkspaceImageThumbnail(
                                    st = st,
                                    relPath = img.path,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(88.dp)
                                        .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                ) { st.imagePreviewPath = img.path }
                                Txt(
                                    value = img.path.substringAfterLast('/'),
                                    style = T.micro,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // 2. Differentiated cards for Web / Video / Table / Doc / Code files
                otherFiles.forEach { fc ->
                    val kind = classifyOutputFileKind(fc.path)
                    val ext = fc.path.substringAfterLast('.', "FILE").uppercase().take(4)
                    val (typeLabel, typeColor) = when (kind) {
                        "web" -> (if (zh) "网页" else "WEB") to skin.accent
                        "video" -> (if (zh) "视频" else "VID") to (if (skin.dark) Color(0xFFA78BFA) else Color(0xFF8B5CF6))
                        "table" -> (if (zh) "表格" else "TBL") to skin.ok
                        "doc" -> (if (zh) "文档" else "DOC") to (if (skin.dark) Color(0xFF60A5FA) else Color(0xFF2563EB))
                        else -> ext to skin.sub
                    }
                    val showDiff = expandedDiffPath == fc.path

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(skin.paper)
                            .border(0.75.dp, skin.hair, RoundedCornerShape(11.dp))
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(typeColor.copy(alpha = 0.14f))
                                    .padding(horizontal = 6.dp, vertical = 3.dp)
                            ) {
                                Txt(
                                    value = typeLabel,
                                    style = T.microBold.copy(fontSize = 10.sp),
                                    color = typeColor
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Txt(
                                    value = fc.path.substringAfterLast('/'),
                                    style = T.capBold,
                                    color = skin.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (fc.path.contains('/')) {
                                        Txt(
                                            value = fc.path.substringBeforeLast('/'),
                                            style = T.micro,
                                            color = skin.faint,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (fc.adds > 0) {
                                        Txt(value = "+${fc.adds}", style = T.mono, color = skin.ok)
                                    }
                                    if (fc.dels > 0) {
                                        Txt(value = "-${fc.dels}", style = T.mono, color = skin.bad)
                                    }
                                }
                            }
                            if (fc.op != "delete") {
                                Surface(
                                    onClick = { onPreview(fc) },
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (kind == "web") skin.accent else skin.btn
                                ) {
                                    Txt(
                                        value = when (kind) {
                                            "web" -> if (zh) "小窗/选改" else "Live Edit"
                                            else -> if (zh) "预览" else "Preview"
                                        },
                                        style = T.microBold,
                                        color = skin.on,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }

                        // Native first-frame preview strip for Video files
                        if (kind == "video" && fc.op != "delete") {
                            val vidPreview by produceState<Pair<androidx.compose.ui.graphics.ImageBitmap?, com.dra.app.harness.VideoMetaInfo?>>(
                                initialValue = null to null,
                                fc.path
                            ) {
                                value = withContext(Dispatchers.IO) {
                                    val bmp = st.app.videoFrames.extractThumbnailBitmap(fc.path, 360)?.asImageBitmap()
                                    val meta = st.app.videoFrames.probeLocalVideoMeta(fc.path)
                                    bmp to meta
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(skin.card2)
                                    .padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val bmp = vidPreview.first
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "Video thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .width(84.dp)
                                            .height(54.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    val m = vidPreview.second
                                    val durStr = if (m != null && m.durationMs > 0) st.app.videoFrames.formatTimeLabel(m.durationMs / 1000.0) else ""
                                    val dimStr = if (m != null && m.width > 0) "${m.width}×${m.height}" else ""
                                    Txt(
                                        value = listOf(durStr, dimStr).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { if (zh) "本地视频文件" else "Local video" },
                                        style = T.microBold,
                                        color = skin.ink
                                    )
                                    Txt(
                                        value = if (zh) "支持原生抽帧与多模态画面拆解" else "Supports native keyframe analysis",
                                        style = T.micro,
                                        color = skin.sub
                                    )
                                }
                            }
                        }

                        // Lightweight table / markdown snippet preview for Table & Doc files
                        if ((kind == "table" || kind == "doc") && fc.op != "delete" && !showDiff) {
                            var previewLines by remember(fc.path) { mutableStateOf<String?>(null) }
                            LaunchedEffect(fc.path) {
                                previewLines = withContext(Dispatchers.IO) {
                                    val txt = st.app.workspaces.nodeFor(fc.path)?.text()?.trim().orEmpty()
                                    if (txt.isBlank()) null
                                    else txt.lines().filter { it.isNotBlank() }.take(3).joinToString("\n").take(200)
                                }
                            }
                            previewLines?.let { snip ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(skin.card2)
                                        .padding(horizontal = 9.dp, vertical = 6.dp)
                                ) {
                                    Txt(
                                        value = snip,
                                        style = if (kind == "table") T.mono else T.micro,
                                        color = skin.sub,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Compact secondary action strip (Browser / Diff / Workspace / Open With)
                        val fcExt = fc.path.substringAfterLast('.', "").lowercase()
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (fc.op != "delete" && (kind == "web" || kind == "image" || fcExt == "pdf" || fcExt == "svg")) {
                                Txt(
                                    value = if (zh) "在浏览器打开" else "Browser",
                                    style = T.microBold,
                                    color = skin.ink,
                                    modifier = Modifier.clickable { st.openInUserBrowser(fc.path) }
                                )
                            }
                            Txt(
                                value = if (showDiff) (if (zh) "收起 Diff" else "Hide Diff") else (if (zh) "查看 Diff" else "Diff"),
                                style = T.microBold,
                                color = if (showDiff) skin.accent else skin.sub,
                                modifier = Modifier.clickable { expandedDiffPath = if (showDiff) null else fc.path }
                            )
                            Txt(
                                value = if (zh) "工作区目录" else "Workspace",
                                style = T.micro,
                                color = skin.faint,
                                modifier = Modifier.clickable { onOpenAppFolder(fc) }
                            )
                            Txt(
                                value = if (zh) "其他应用" else "Open With",
                                style = T.micro,
                                color = skin.faint,
                                modifier = Modifier.clickable { onOpenSystemFolder(fc) }
                            )
                        }

                        if (showDiff) {
                            var resolvedDiff by remember(fc.path, fc.diffText) {
                                mutableStateOf(
                                    fc.diffText.ifBlank {
                                        st.fileChanges.firstOrNull {
                                            it.path == fc.path || it.path.endsWith("/" + fc.path) || fc.path.endsWith("/" + it.path)
                                        }?.diffText.orEmpty()
                                    }
                                )
                            }
                            LaunchedEffect(showDiff, fc.path, fc.diffText) {
                                if (resolvedDiff.isBlank()) {
                                    val fallback = withContext(Dispatchers.IO) {
                                        if (fc.op == "delete") {
                                            "--- a/${fc.path}\n+++ /dev/null\n" + (if (zh) "-（文件已删除）" else "-(file deleted)")
                                        } else {
                                            if (fc.op == "create") {
                                                val txt = st.app.workspaces.nodeFor(fc.path)?.text()
                                                if (txt != null && txt.isNotEmpty()) {
                                                    WorkspaceManager.computeUnifiedDiff(
                                                        fc.path.substringAfterLast('/'),
                                                        "",
                                                        txt.take(16_000)
                                                    ).third
                                                } else {
                                                    "--- /dev/null\n+++ b/${fc.path}\n" + (if (zh) "（新建空文件或快照不可用）" else "(new empty file or snapshot unavailable)")
                                                }
                                            } else {
                                                "--- a/${fc.path}\n+++ b/${fc.path}\n" + (if (zh) "（暂无此轮修改前后的 Diff 快照，已跳过全量伪造对比）" else "(diff snapshot unavailable for this edit)")
                                            }
                                        }
                                    }
                                    resolvedDiff = fallback
                                }
                            }
                            val diffTextToShow = resolvedDiff.ifBlank {
                                if (zh) "正在生成 Diff…" else "Loading diff..."
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(skin.card2)
                                    .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                                    .padding(6.dp)
                            ) {
                                DiffLinesViewer(diffText = diffTextToShow, maxLines = 180, maxHeight = 260.dp, zh = zh)
                            }
                        }
                    }
                }
            }
        }
    }
}
