package com.dra.app.ui.screens

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.annotation.Keep
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dra.app.harness.FsNode
import com.dra.app.harness.HarnessCore
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.kit.*
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 06 Files (`Changes` w/ Unified Diff + `Accept`/`Revert` AND `Browse Tree` file editor)
 * + 07 Preview (`PreviewFrame` dashed border + real WebView w/ element-tap bridge)
 * + Extended `WorkspacesScreen`.
 */
@Composable
fun FilesScreen(st: AppState, onPickImport: () -> Unit) {
    val skin = LocalSkin.current
    val zh = com.dra.app.ui.LocalLang.current != "en"
    var tab by remember { mutableStateOf(st.filesInitialTab.ifBlank { "changes" }) } // "changes" | "tree"
    var relPath by remember(st.activeWorkspace.id) { mutableStateOf(st.filesInitialRelPath) }
    var viewingFile by remember { mutableStateOf<Pair<String, String>?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(st.filesInitialTab, st.filesInitialRelPath) {
        if (st.filesInitialTab.isNotBlank()) tab = st.filesInitialTab
        if (st.filesInitialRelPath.isNotBlank()) relPath = st.filesInitialRelPath
    }

    val dirItems by produceState<List<FsNode>>(
        initialValue = emptyList(),
        relPath,
        st.activeWorkspace.id,
        refreshTick
    ) {
        value = withContext(Dispatchers.IO) {
            val (node, _) = st.app.workspaces.rootNode(relPath)
            if (node.isDir()) node.kids() else emptyList()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("changes"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.Upload,
            onRight = onPickImport
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Pill(
                text = "${tr("changes")} (${st.fileChanges.size})",
                bg = if (tab == "changes") skin.btn else skin.card2,
                fg = if (tab == "changes") skin.on else skin.sub
            ) { tab = "changes" }

            Pill(
                text = tr("browse_tree"),
                bg = if (tab == "tree") skin.btn else skin.card2,
                fg = if (tab == "tree") skin.on else skin.sub
            ) { tab = "tree" }

            Pill(
                text = (if (zh) "产物" else "Artifacts") + " (${st.workspaceArtifacts.size})",
                bg = if (tab == "artifacts") skin.btn else skin.card2,
                fg = if (tab == "artifacts") skin.on else skin.sub
            ) {
                st.workspaceArtifacts = st.app.artifacts.listArtifacts(st.activeWorkspace.id)
                tab = "artifacts"
            }

            Spacer(Modifier.weight(1f))
            Pill(text = st.activeWorkspace.name, bg = skin.accentSoft, fg = skin.accent) {
                st.navigate(Route.Workspaces)
            }
        }

        if (tab == "changes") {
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (st.fileChanges.isEmpty()) {
                    item {
                        WarmCard {
                            Txt(value = tr("no_changes"), style = T.body, color = skin.sub)
                        }
                    }
                }
                items(st.fileChanges, key = { it.path }) { ch ->
                    WarmCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Pill(
                                text = ch.status,
                                bg = if (ch.status == "D") skin.bad.copy(0.15f) else skin.ok.copy(0.15f),
                                fg = if (ch.status == "D") skin.bad else skin.ok
                            )
                            Spacer(Modifier.width(8.dp))
                            Txt(value = ch.path, style = T.bodyBold, color = skin.ink, modifier = Modifier.weight(1f))
                            Txt(value = "+${ch.additions} -${ch.deletions}", style = T.mono, color = skin.sub)
                        }
                        Spacer(Modifier.height(8.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(skin.card2)
                                .border(0.75.dp, skin.hair, RoundedCornerShape(10.dp))
                                .padding(8.dp)
                        ) {
                            val diffBody = ch.diffText.ifBlank {
                                "--- a/${ch.path}\n+++ b/${ch.path}\n" + (if (zh) "（暂无详细文本差异）" else "(no diff text)")
                            }
                            DiffLinesViewer(diffText = diffBody, maxLines = 180, maxHeight = 260.dp, zh = zh)
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (ch.status != "D") {
                                OutlineBtn(if (zh) "小窗预览" else "Preview", height = 36.dp) {
                                    st.openMiniBrowser(ch.path, ch.path.substringAfterLast('/'))
                                }
                            }
                            OutlineBtn(if (zh) "打开文件夹" else "Folder", height = 36.dp) {
                                val parent = st.app.workspaces.rootNode(ch.path).second.substringBeforeLast('/', "")
                                relPath = parent
                                tab = "tree"
                            }
                            OutlineBtn(if (zh) "其他软件" else "Open With", height = 36.dp) {
                                st.openFolderInSystem(ch.path)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlineBtn(tr("revert"), Modifier.weight(1f), fg = skin.bad) {
                                st.revertFileChange(ch.path); refreshTick++
                            }
                            SolidBtn(if (ch.accepted) (if (zh) "已采纳" else "Accepted") else tr("accept"), Modifier.weight(1f), enabled = !ch.accepted) {
                                st.acceptFileChange(ch.path)
                            }
                        }
                    }
                }
            }
        } else if (tab == "artifacts") {
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (st.workspaceArtifacts.isEmpty()) {
                    item {
                        WarmCard {
                            Txt(
                                value = if (zh) "当前工作区尚未沉淀任务产物。AI 生成代码、表格或 PDF 后将自动归档并关联知识库 [[双链]]。"
                                else "No workspace artifacts recorded yet. Generated tables, PDFs, web pages, and scripts appear here with [[wikilink]] KB links.",
                                style = T.body,
                                color = skin.sub
                            )
                        }
                    }
                } else {
                    items(st.workspaceArtifacts, key = { it.id }) { art ->
                        WarmCard(onClick = { st.openMiniBrowser(art.path, art.fileName) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(art.kind.uppercase(), skin.accentSoft, skin.accent)
                                Column(Modifier.weight(1f)) {
                                    Txt(value = art.fileName, style = T.bodyBold, color = skin.ink, maxLines = 1)
                                    Txt(
                                        value = "${art.path} · ${art.sizeBytes} B · sha=${art.sha256Short}",
                                        style = T.micro,
                                        color = skin.sub,
                                        maxLines = 1
                                    )
                                }
                                Pill(if (zh) "打开" else "Open", skin.card2, skin.ink) {
                                    st.openMiniBrowser(art.path, art.fileName)
                                }
                            }
                            if (art.kbNoteTitle.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Txt(
                                    value = "KB [[${art.fileName}]]" + if (art.taskId.isNotBlank()) " · Task ${art.taskId.takeLast(6)}" else "",
                                    style = T.nano,
                                    color = skin.ok
                                )
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (relPath.isNotBlank()) {
                    item {
                        WarmCard(onClick = { relPath = relPath.substringBeforeLast('/', "") }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Lu.ArrowLeft, contentDescription = null, tint = skin.sub, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Txt(value = ".. ($relPath)", style = T.bodyBold, color = skin.sub)
                            }
                        }
                    }
                }
                if (dirItems.isEmpty()) {
                    item {
                        WarmCard {
                            Txt(value = tr("empty_folder"), style = T.body, color = skin.sub)
                        }
                    }
                }
                itemsIndexed(dirItems, key = { idx, node -> "${idx}_${node.label}" }) { _, node ->
                    val pathInWs = if (relPath.isBlank()) node.nameOf() else "$relPath/${node.nameOf()}"
                    WarmCard(onClick = {
                        if (node.isDir()) {
                            relPath = pathInWs
                        } else {
                            viewingFile = pathInWs to node.nameOf()
                        }
                    }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (node.isDir()) Lu.Folder else Lu.FileText,
                                contentDescription = null,
                                tint = if (node.isDir()) skin.accent else skin.sub,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Txt(value = node.nameOf(), style = T.bodyBold, color = skin.ink, modifier = Modifier.weight(1f))
                            if (!node.isDir()) {
                                Txt(value = "${node.size()} B", style = T.micro, color = skin.faint)
                                Spacer(Modifier.width(6.dp))
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(skin.card2)
                                    .clickable { st.openFolderInSystem(pathInWs) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Lu.ExternalLink,
                                    contentDescription = if (zh) "选择其他软件打开" else "Open with",
                                    tint = skin.sub,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    viewingFile?.let { (path, title) ->
        WorkspaceFileViewerDialog(
            st = st,
            path = path,
            title = title,
            zh = zh,
            onDismiss = { viewingFile = null },
            onSaved = {
                st.fileChanges = st.app.workspaces.getChanges(st.activeWorkspace.id)
                refreshTick++
            }
        )
    }
}

private data class DecodedFilePayload(
    val text: String,
    val byteCount: Long,
    val isBinary: Boolean,
    val truncated: Boolean,
    val encoding: String
)

private fun decodeWorkspaceFileBytes(bytes: ByteArray?, zh: Boolean = true): DecodedFilePayload {
    if (bytes == null) return DecodedFilePayload(
        if (zh) "(无法读取该文件或权限不足)" else "(Unable to read file or missing permission)",
        0L, isBinary = true, truncated = false, encoding = "none"
    )
    val total = bytes.size.toLong()
    val probeLen = minOf(bytes.size, 8192)
    var nulCount = 0
    for (i in 0 until probeLen) if (bytes[i] == 0.toByte()) nulCount++
    if (nulCount > 0) {
        return DecodedFilePayload(
            if (zh) "(二进制文件，大小 $total B，暂不支持纯文本预览，可使用下方“系统打开”。)"
            else "(Binary file, $total B — text preview unavailable, tap Open Externally below.)",
            total, isBinary = true, truncated = false, encoding = "binary"
        )
    }
    val maxBytes = 768 * 1024
    val truncated = bytes.size > maxBytes
    val slice = if (truncated) bytes.copyOf(maxBytes) else bytes
    val utf8Dec = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
    val decoded = runCatching {
        utf8Dec.decode(ByteBuffer.wrap(slice)).toString() to "UTF-8"
    }.getOrElse {
        runCatching {
            val gbk = Charset.forName("GB18030")
            String(slice, gbk) to "GB18030"
        }.getOrElse {
            String(slice, Charsets.UTF_8) to "UTF-8"
        }
    }
    return DecodedFilePayload(decoded.first, total, isBinary = false, truncated = truncated, encoding = decoded.second)
}

@Composable
private fun WorkspaceFileViewerDialog(
    st: AppState,
    path: String,
    title: String,
    zh: Boolean,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val skin = LocalSkin.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var saving by remember(path) { mutableStateOf(false) }
    var loading by remember(path) { mutableStateOf(true) }
    var payload by remember(path) { mutableStateOf<DecodedFilePayload?>(null) }
    var originalText by remember(path) { mutableStateOf("") }
    var editingContent by remember(path) { mutableStateOf("") }
    var editMode by remember(path) { mutableStateOf(false) }
    var diffMode by remember(path) { mutableStateOf(false) }
    var showSearch by remember(path) { mutableStateOf(false) }
    var searchQuery by remember(path) { mutableStateOf("") }
    var wrapLines by remember(path) { mutableStateOf(true) }

    LaunchedEffect(path) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            st.app.workspaces.pullSafToMirrorIfNeeded()
            val node = st.app.workspaces.nodeFor(path)
            val bytes = node?.bytes()
            decodeWorkspaceFileBytes(bytes, zh = zh)
        }
        payload = loaded
        originalText = loaded.text
        editingContent = loaded.text
        loading = false
    }

    val isDirty = editingContent != originalText && payload?.isBinary == false
    val lines = remember(editingContent) { editingContent.split('\n') }
    val matchIndices = remember(lines, searchQuery) {
        if (searchQuery.isBlank()) emptyList()
        else lines.mapIndexedNotNull { i, l -> if (l.contains(searchQuery, ignoreCase = true)) i else null }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        val dialogWindow = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { com.dra.app.ui.kit.configureFullBleedDialogWindow(it) }
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
            color = skin.paper
        ) {
            Column(Modifier.fillMaxSize()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(skin.card)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(skin.card2)
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.ArrowLeft, contentDescription = "Close", tint = skin.ink, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isDirty) "$title *" else title,
                            color = skin.ink,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        val infoText = payload?.let {
                            if (zh) "$path · ${lines.size} 行 · ${it.byteCount} B · ${it.encoding}"
                            else "$path · ${lines.size} lines · ${it.byteCount} B · ${it.encoding}"
                        } ?: path
                        Text(text = infoText, color = skin.sub, fontSize = 11.sp, maxLines = 1)
                    }
                    val currentPayload = payload
                    if (currentPayload != null && !currentPayload.isBinary && !currentPayload.truncated) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (diffMode) skin.accent else skin.card2)
                                .clickable {
                                    diffMode = !diffMode
                                    if (diffMode) editMode = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Txt(
                                value = "Diff",
                                color = if (diffMode) skin.on else skin.ink,
                                style = T.capBold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (editMode) skin.accent else skin.card2)
                                .clickable {
                                    editMode = !editMode
                                    if (editMode) diffMode = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Txt(
                                value = if (editMode) (if (zh) "只读" else "View") else (if (zh) "编辑" else "Edit"),
                                color = if (editMode) skin.on else skin.ink,
                                style = T.capBold
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showSearch) skin.accent.copy(alpha = 0.16f) else skin.card2)
                            .clickable { showSearch = !showSearch },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Lu.Search, contentDescription = "Find", tint = if (showSearch) skin.accent else skin.ink, modifier = Modifier.size(16.dp))
                    }
                }

                if (showSearch) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(skin.card2)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WarmInput(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = if (zh) "在文件中查找..." else "Find in file...",
                            modifier = Modifier.weight(1f)
                        )
                        if (searchQuery.isNotBlank()) {
                            Text(
                                text = if (zh) "${matchIndices.size} 处" else "${matchIndices.size} hits",
                                color = skin.sub,
                                fontSize = 11.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(skin.card)
                                .border(1.dp, skin.hair, RoundedCornerShape(8.dp))
                                .clickable { wrapLines = !wrapLines }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = if (wrapLines) (if (zh) "自动换行" else "Wrap") else (if (zh) "横向滚动" else "Scroll"),
                                color = skin.ink,
                                fontSize = 11.sp
                            )
                        }
                    }
                }

                // Content Body
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(skin.paper)
                ) {
                    when {
                        loading -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Txt(value = if (zh) "正在读取文件内容…" else "Loading file...", style = T.body, color = skin.sub)
                            }
                        }
                        payload?.isBinary == true -> {
                            val binText = payload?.text.orEmpty()
                            Column(
                                modifier = Modifier.fillMaxSize().padding(20.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Lu.FileCode, contentDescription = null, tint = skin.faint, modifier = Modifier.size(36.dp))
                                Spacer(Modifier.height(10.dp))
                                Txt(value = binText, style = T.body, color = skin.sub)
                            }
                        }
                        diffMode -> {
                            val recordedDiff = remember(path, st.fileChanges) {
                                st.fileChanges.firstOrNull {
                                    it.path == path || path.endsWith("/" + it.path) || it.path.endsWith("/" + path)
                                }?.diffText.orEmpty()
                            }
                            val effectiveDiff = remember(isDirty, originalText, editingContent, recordedDiff, title) {
                                when {
                                    isDirty -> com.dra.app.harness.WorkspaceManager
                                        .computeUnifiedDiff(title, originalText, editingContent).third
                                    recordedDiff.isNotBlank() -> recordedDiff
                                    else -> ""
                                }
                            }
                            if (effectiveDiff.isBlank()) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Txt(
                                        value = if (zh) "当前文件暂无变更 Diff（点击右上角「编辑」修改内容后即可实时对比，或在「变更」/「Git」查看记录）" else "No diff changes recorded for this file.",
                                        style = T.body,
                                        color = skin.sub
                                    )
                                }
                            } else {
                                val diffLines = remember(effectiveDiff) { effectiveDiff.lines() }
                                val hScroll = rememberScrollState()
                                SelectionContainer {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .horizontalScroll(hScroll),
                                        contentPadding = PaddingValues(12.dp)
                                    ) {
                                        itemsIndexed(diffLines) { _, line ->
                                            val isAdd = line.startsWith("+") && !line.startsWith("+++ ") && line != "+++"
                                            val isDel = line.startsWith("-") && !line.startsWith("--- ") && line != "---"
                                            val isHunk = line.startsWith("@@")
                                            val c = when {
                                                isAdd -> skin.ok
                                                isDel -> skin.bad
                                                isHunk -> skin.accent
                                                else -> skin.sub
                                            }
                                            val bg = when {
                                                isAdd -> skin.ok.copy(alpha = if (skin.dark) 0.17f else 0.12f)
                                                isDel -> skin.bad.copy(alpha = if (skin.dark) 0.17f else 0.11f)
                                                isHunk -> skin.accent.copy(alpha = 0.08f)
                                                else -> Color.Transparent
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(bg)
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = if (line.isEmpty()) " " else line,
                                                    color = c,
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    softWrap = false
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        editMode -> {
                            val vScroll = rememberScrollState()
                            val hScroll = rememberScrollState()
                            val baseMod = Modifier
                                .fillMaxSize()
                                .padding(12.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(skin.card)
                                .border(1.dp, skin.hair, RoundedCornerShape(12.dp))
                                .padding(12.dp)
                                .verticalScroll(vScroll)
                            val fieldMod = if (wrapLines) baseMod else baseMod.horizontalScroll(hScroll)
                            Box(modifier = fieldMod) {
                                BasicTextField(
                                    value = editingContent,
                                    onValueChange = { editingContent = it },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 420.dp),
                                    textStyle = TextStyle(
                                        color = skin.ink,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    cursorBrush = SolidColor(skin.accent)
                                )
                            }
                        }
                        else -> {
                            if (editingContent.isEmpty()) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Txt(value = if (zh) "该文件为空 (0 字节)，点击右上角「编辑」可输入内容。" else "(Empty file)", style = T.body, color = skin.sub)
                                }
                            } else {
                                val hScroll = rememberScrollState()
                                val numWidth = (lines.size.toString().length * 9 + 18).coerceIn(34, 62).dp
                                SelectionContainer {
                                    LazyColumn(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .let { if (wrapLines) it else it.horizontalScroll(hScroll) },
                                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 8.dp)
                                    ) {
                                        if (payload?.truncated == true) {
                                            item {
                                                Text(
                                                    text = if (zh) {
                                                        "文件超过 768KB，当前仅预览前段内容（共 ${payload?.byteCount ?: 0} B）"
                                                    } else {
                                                        "File exceeds 768KB; previewing leading bytes (total ${payload?.byteCount ?: 0} B)"
                                                    },
                                                    color = skin.accent,
                                                    fontSize = 11.sp,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                        itemsIndexed(lines) { idx, lineText ->
                                            val hit = searchQuery.isNotBlank() && lineText.contains(searchQuery, ignoreCase = true)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .background(if (hit) skin.accent.copy(alpha = 0.14f) else Color.Transparent)
                                                    .padding(vertical = 1.5.dp, horizontal = 4.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Text(
                                                    text = "${idx + 1}",
                                                    color = skin.faint,
                                                    fontSize = 11.sp,
                                                    lineHeight = 18.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    modifier = Modifier.width(numWidth)
                                                )
                                                val displayLine = if (hit) {
                                                    buildHighlightedLine(lineText, searchQuery, skin.ink, skin.accent)
                                                } else {
                                                    AnnotatedString(lineText)
                                                }
                                                Text(
                                                    text = displayLine,
                                                    color = skin.ink,
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp,
                                                    fontFamily = FontFamily.Monospace,
                                                    softWrap = wrapLines
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Bottom Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(skin.card)
                        .border(1.dp, skin.hair, RoundedCornerShape(0.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlineBtn(if (zh) "复制" else "Copy", height = 36.dp) {
                        clipboard.setText(AnnotatedString(editingContent))
                        st.showToast(if (zh) "已复制文件内容" else "Copied")
                    }
                    OutlineBtn(if (zh) "其他软件" else "Open With", height = 36.dp) {
                        st.openFolderInSystem(path)
                    }
                    OutlineBtn(if (zh) "小窗预览" else tr("preview"), height = 36.dp) {
                        onDismiss()
                        st.openMiniBrowser(path, title)
                    }
                    Spacer(Modifier.weight(1f))
                    if (editMode || isDirty) {
                        SolidBtn(if (saving) (if (zh) "保存中…" else "Saving…") else (if (zh) "保存" else "Save"), height = 36.dp, enabled = !saving) {
                            saving = true
                            val toSave = editingContent
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    st.app.fs.writeFile(mapOf("path" to path, "content" to toSave))
                                }
                                saving = false
                                if (res.ok) {
                                    originalText = toSave
                                    st.showToast(if (zh) "已保存 $title" else "Saved $title")
                                    onSaved()
                                } else {
                                    st.showToast(if (zh) "保存失败：${res.body.take(80)}" else "Save failed: ${res.body.take(80)}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildHighlightedLine(line: String, query: String, normalColor: Color, hiColor: Color): AnnotatedString =
    buildAnnotatedString {
        var idx = 0
        while (idx < line.length) {
            val found = line.indexOf(query, startIndex = idx, ignoreCase = true)
            if (found < 0) {
                withStyle(SpanStyle(color = normalColor)) { append(line.substring(idx)) }
                break
            }
            if (found > idx) {
                withStyle(SpanStyle(color = normalColor)) { append(line.substring(idx, found)) }
            }
            withStyle(SpanStyle(color = normalColor, background = hiColor.copy(alpha = 0.28f), fontWeight = FontWeight.Bold)) {
                append(line.substring(found, found + query.length))
            }
            idx = found + query.length
        }
    }

/**
 * 07 Preview — Dashed `PreviewFrame` wrapping live WebView w/ JS element tap-to-comment bridge.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PreviewScreen(st: AppState) {
    val skin = LocalSkin.current
    val zh = com.dra.app.ui.LocalLang.current != "en"
    var target by remember { mutableStateOf(st.previewTarget) }
    var activeUrl by remember { mutableStateOf(st.previewTarget) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    val htmlFiles = remember(st.activeWorkspace.id) {
        st.app.workspaces.activeDir().walkTopDown()
            .filter { it.isFile && (it.name.endsWith(".html", true) || it.name.endsWith(".htm", true)) }
            .map { it.relativeTo(st.app.workspaces.activeDir()).path.replace('\\', '/') }
            .take(8)
            .toList()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(
            title = tr("preview"),
            leftIcon = Lu.ArrowLeft,
            onLeft = { st.popBack() },
            rightIcon = Lu.RefreshCw,
            onRight = { reloadNonce++ }
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            WarmInput(
                value = target,
                onValueChange = { target = it },
                placeholder = tr("preview_hint"),
                modifier = Modifier.weight(1f)
            )
            SolidBtn("Go", height = 40.dp) {
                activeUrl = target.trim()
                st.previewTarget = activeUrl
                reloadNonce++
            }
            if (activeUrl.isNotBlank()) {
                OutlineBtn(if (zh) "小窗" else "Float", height = 40.dp) {
                    st.openMiniBrowser(activeUrl)
                    st.popBack()
                }
                OutlineBtn(if (zh) "外窗" else "Pop", height = 40.dp) {
                    st.launchSystemSmallBrowser(activeUrl)
                }
            }
        }

        if (st.previewPickedElement.isNotBlank()) {
            WarmCard(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                accentBorder = true
            ) {
                Txt(value = "Selected element: ${st.previewPickedElement}", style = T.cap, color = skin.ink)
                Spacer(Modifier.height(6.dp))
                SolidBtn(tr("send_to_chat"), height = 34.dp) {
                    val note = "Please refine element: ${st.previewPickedElement}"
                    st.previewPickedElement = ""
                    st.sendMessage(st.currentSessionId, note)
                    st.navigate(Route.Thread(st.currentSessionId))
                }
            }
        }

        // Dashed PreviewFrame matching v5 base.css `.previewFrame`
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(skin.card)
                .border(1.2.dp, skin.hair2, RoundedCornerShape(16.dp))
        ) {
            if (activeUrl.isBlank()) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Lu.Globe, contentDescription = null, tint = skin.faint, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.height(10.dp))
                    Txt(value = tr("preview_hint"), style = T.body, color = skin.sub)
                    if (htmlFiles.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        htmlFiles.forEach { hf ->
                            OutlineBtn(hf, Modifier.padding(vertical = 3.dp)) {
                                target = hf; activeUrl = hf; st.previewTarget = hf; reloadNonce++
                            }
                        }
                    }
                }
            } else {
                var webViewEpoch by remember { mutableIntStateOf(0) }
                key(webViewEpoch) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                            WebView(ctx).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.allowFileAccessFromFileURLs = false
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                                addJavascriptInterface(
                                    DraWebJsBridge(
                                        onElementPickedCb = { info ->
                                            mainHandler.post {
                                                val curUrl = this.url.orEmpty()
                                                if (curUrl.startsWith("http://127.0.0.1:", true) || curUrl.startsWith("http://localhost:", true)) {
                                                    st.previewPickedElement = info.take(240)
                                                }
                                            }
                                        }
                                    ),
                                    "DraBridge"
                                )
                                webViewClient = object : WebViewClient() {
                                    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                                        com.dra.app.harness.DraLog.w(
                                            "PreviewWebView",
                                            "WebView render process gone (didCrash=${detail?.didCrash()})"
                                        )
                                        if (view != null) {
                                            runCatching { (view.parent as? android.view.ViewGroup)?.removeView(view) }
                                            runCatching { view.removeJavascriptInterface("DraBridge") }
                                            runCatching { view.destroy() }
                                        }
                                        mainHandler.post { webViewEpoch++ }
                                        return true
                                    }

                                    override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                        val u = request?.url?.toString().orEmpty()
                                        if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                                            view?.settings?.allowFileAccess = false
                                            view?.settings?.allowFileAccessFromFileURLs = false
                                            view?.settings?.allowUniversalAccessFromFileURLs = false
                                            return false
                                        }
                                        return !u.startsWith("about:", true)
                                    }

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                        if (url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))) {
                                            view?.settings?.allowFileAccess = false
                                        }
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        view?.evaluateJavascript(
                                            """
                                            if (!window.__draPreviewClickInit) {
                                              window.__draPreviewClickInit = true;
                                              document.addEventListener('click', function(e) {
                                                var el = e.target;
                                                if (!el) return;
                                                if (window.DraBridge && window.DraBridge.onElementPicked) {
                                                  window.DraBridge.onElementPicked((el.tagName||'') + (el.id?'#'+el.id:'') + ' -> ' + (el.innerText||'').slice(0,80));
                                                }
                                              }, false);
                                            }
                                            """.trimIndent(),
                                            null
                                        )
                                    }
                                }
                            }
                        },
                        update = { wv ->
                            val curTag = wv.tag as? String
                            val key = "$activeUrl#$reloadNonce#$webViewEpoch"
                            if (curTag != key) {
                                wv.tag = key
                                loadPreviewTargetIntoWebView(wv, activeUrl, st.app)
                            }
                        },
                        onRelease = { wv ->
                            runCatching {
                                wv.stopLoading()
                                wv.removeJavascriptInterface("DraBridge")
                                wv.loadUrl("about:blank")
                                wv.destroy()
                            }
                        }
                    )
                }
            }
        }
    }
}

/**
 * Desktop-parity Workspaces management sub-screen.
 */
@Composable
fun WorkspacesScreen(st: AppState, onPickSaf: () -> Unit) {
    val skin = LocalSkin.current
    val zh = com.dra.app.ui.LocalLang.current != "en"
    var newName by remember { mutableStateOf("") }
    val curWs = st.activeWorkspace

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(skin.paper)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        TopBar(title = tr("workspaces"), leftIcon = Lu.ArrowLeft, onLeft = { st.popBack() })

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                WarmCard(accentBorder = true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "当前工作区: ${curWs.name}" else "Active Workspace: ${curWs.name}",
                                style = T.bodyBold,
                                color = skin.ink
                            )
                            Spacer(Modifier.height(2.dp))
                            Txt(
                                value = if (curWs.isSaf) {
                                    (if (zh) "手机真实目录 · " else "Phone Folder · ") +
                                        (st.app.workspaces.resolveDirectSafDir(curWs.safUri)?.absolutePath ?: curWs.pathPrefix)
                                } else {
                                    st.app.workspaces.activeDir().absolutePath
                                },
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        Pill(
                            text = if (!curWs.isSaf) (if (zh) "沙箱" else "Local") else if (st.devicePerms.allFilesReady) (if (zh) "直通" else "Direct") else "SAF",
                            bg = if (!curWs.isSaf || st.devicePerms.allFilesReady) skin.ok.copy(0.15f) else skin.accentSoft,
                            fg = if (!curWs.isSaf || st.devicePerms.allFilesReady) skin.ok else skin.accent
                        )
                    }
                    if (!st.devicePerms.allFilesReady) {
                        Spacer(Modifier.height(8.dp))
                        OutlineBtn(
                            text = if (zh) "授权所有文件权限 (读写手机外部目录)" else "Grant All-Files Access for Phone Folders",
                            modifier = Modifier.fillMaxWidth(),
                            height = 36.dp
                        ) { st.requestStorageOrAllFilesPermission() }
                    }
                }
            }

            item {
                val goalTick = st.goalRevision
                val spendTick = st.budgetRevision
                var goalDraft by remember(curWs.id, goalTick) {
                    mutableStateOf(st.app.workspaces.workspaceGoal(curWs.id))
                }
                val fileCount = remember(curWs.id, st.fileChanges.size) {
                    runCatching { st.app.workspaces.listRelativeFiles(curWs.id, maxFiles = 500).size }.getOrDefault(0)
                }
                val memCount = remember(st.memories.size, st.kbDocs.size) {
                    st.app.memory.all().size + st.app.memory.allKbDocs().size
                }
                val taskCount = remember(curWs.id, st.kernelTasksList.size) {
                    st.kernelTasksList.count { it.workspaceId == curWs.id }
                }
                val artifactCount = remember(curWs.id, st.kernelTasksList.size) {
                    runCatching { st.app.artifacts.listArtifacts(curWs.id).size }.getOrDefault(0)
                }
                val wsSpend = remember(curWs.id, spendTick) {
                    com.dra.app.harness.ModelPricingCatalog.formatUsd(st.app.budget.workspaceSpentUsd(curWs.id))
                }
                WarmCard {
                    Txt(
                        value = if (zh) "项目空间总览与目标" else "Project Space Overview & Goal",
                        style = T.bodyBold,
                        color = skin.ink
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WarmInput(
                            value = goalDraft,
                            onValueChange = { goalDraft = it },
                            placeholder = if (zh) "为当前工作区设置长期目标（可选）…" else "Set an active goal for this project space (optional)…",
                            modifier = Modifier.weight(1f)
                        )
                        SolidBtn(if (zh) "保存" else "Save", height = 40.dp) {
                            st.updateWorkspaceGoal(curWs.id, goalDraft)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Pill(
                            text = if (zh) "文件 $fileCount" else "Files $fileCount",
                            bg = skin.card2,
                            fg = skin.ink2
                        )
                        Pill(
                            text = if (zh) "记忆 $memCount" else "Memory $memCount",
                            bg = skin.card2,
                            fg = skin.ink2
                        ) { st.navigate(Route.Memory) }
                        Pill(
                            text = if (zh) "任务 $taskCount" else "Tasks $taskCount",
                            bg = skin.card2,
                            fg = skin.ink2
                        ) { st.navigate(Route.Tasks) }
                        Pill(
                            text = if (zh) "产物 $artifactCount" else "Artifacts $artifactCount",
                            bg = skin.card2,
                            fg = skin.ink2
                        )
                        Pill(
                            text = if (zh) "开销 $wsSpend" else "Spend $wsSpend",
                            bg = skin.accentSoft,
                            fg = skin.accent
                        )
                    }
                }
            }

            item {
                WarmCard {
                    Txt(value = tr("create_ws"), style = T.bodyBold, color = skin.ink)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        WarmInput(value = newName, onValueChange = { newName = it }, placeholder = "project-alpha", modifier = Modifier.weight(1f))
                        SolidBtn(tr("add"), height = 42.dp) {
                            if (newName.isNotBlank()) { st.addLocalWorkspace(newName); newName = "" }
                        }
                    }
                }
            }

            items(st.workspaces, key = { it.id }) { ws ->
                val active = ws.id == st.activeWorkspace.id
                WarmCard(accentBorder = active, onClick = { st.selectWorkspace(ws.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (ws.isSaf) Lu.FolderOpen else Lu.Folder, contentDescription = null, tint = if (active) skin.accent else skin.sub, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(value = ws.name, style = T.bodyBold, color = skin.ink)
                            Txt(value = if (ws.isSaf) "SAF · ${ws.pathPrefix}" else ws.pathPrefix, style = T.micro, color = skin.faint)
                        }
                        if (ws.isSaf) {
                            Pill(text = tr("revoke"), bg = skin.bad.copy(0.12f), fg = skin.bad) {
                                st.revokeSafFolder(ws.id)
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                        if (active) Pill(text = tr("active"), bg = skin.accentSoft, fg = skin.accent)
                    }
                }
            }

            item {
                WarmCard {
                    Txt(value = tr("saf_folder"), style = T.bodyBold, color = skin.ink)
                    Spacer(Modifier.height(4.dp))
                    Txt(value = tr("saf_desc"), style = T.cap, color = skin.sub)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SolidBtn(tr("pick_folder"), Modifier.weight(1f), onClick = onPickSaf)
                        if (st.workspaces.any { it.isSaf }) {
                            OutlineBtn(tr("revoke"), fg = skin.bad) { st.revokeSafFolder() }
                        }
                    }
                }
            }
        }
    }
}
