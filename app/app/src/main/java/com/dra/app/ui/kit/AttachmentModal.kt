package com.dra.app.ui.kit

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.tr
import com.dra.app.vm.*
import com.dra.app.vm.Route

data class ParsedUserPrompt(
    val body: String,
    val attachedFiles: List<String>,
    val reserves: List<String>
)

private val ATTACH_LINE_REGEX = Regex("""\[Attached files:\s*([^\]]+)]""")
private val RESERVE_LINE_REGEX = Regex("""\[Working reserves in workspace:\s*([^\]]+)]""")

fun parseUserPromptParts(raw: String): ParsedUserPrompt {
    val attaches = ATTACH_LINE_REGEX.findAll(raw)
        .flatMap { it.groupValues[1].split(',') }
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()
    val reserves = RESERVE_LINE_REGEX.findAll(raw)
        .flatMap { it.groupValues[1].split(',') }
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toList()
    val cleaned = raw
        .replace(ATTACH_LINE_REGEX, "")
        .replace(RESERVE_LINE_REGEX, "")
        .trim()
    return ParsedUserPrompt(body = cleaned, attachedFiles = attaches, reserves = reserves)
}

fun formatFileSizeLabel(bytes: Long): String = when {
    bytes < 0L -> ""
    bytes < 1024L -> "${bytes}B"
    bytes < 1024L * 1024L -> "${(bytes / 1024.0).let { "%.1f".format(it).removeSuffix(".0") }}KB"
    else -> "${(bytes / (1024.0 * 1024.0)).let { "%.1f".format(it) }}MB"
}

@Composable
fun WorkspaceImageThumbnail(
    st: AppState,
    relPath: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(initialValue = null, relPath, st.activeWorkspace.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val raw = st.loadAttachmentThumbnailBytes(relPath) ?: return@withContext null
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
            val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
            val sample = (maxDim / 720).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.asImageBitmap()
        }
    }
    Box(
        modifier = modifier
            .background(skin.card2)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        contentAlignment = Alignment.Center
    ) {
        val loaded = bmp
        if (loaded != null) {
            Image(
                bitmap = loaded,
                contentDescription = relPath,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Lu.Image, contentDescription = relPath, tint = skin.faint, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun WorkspaceVideoThumbnail(
    st: AppState,
    pathOrUri: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    val loaded by produceState<Pair<androidx.compose.ui.graphics.ImageBitmap?, String>>(initialValue = null to "", pathOrUri, st.activeWorkspace.id) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val bmp = st.app.videoFrames.extractThumbnailBitmap(pathOrUri, 320)?.asImageBitmap()
            val meta = st.app.videoFrames.probeLocalVideoMeta(pathOrUri)
            val durLabel = meta?.durationMs?.takeIf { it > 0L }?.let {
                val sec = (it / 1000L).toInt()
                val m = sec / 60
                val s = sec % 60
                "%d:%02d".format(m, s)
            }.orEmpty()
            bmp to durLabel
        }
    }
    Box(
        modifier = modifier
            .background(skin.card2)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        contentAlignment = Alignment.Center
    ) {
        val bmp = loaded.first
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = st.attachmentDisplayName(pathOrUri),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f))
            )
        }
        Box(
            modifier = Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.58f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Lu.Film, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
        }
        if (loaded.second.isNotBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(3.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.68f))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Txt(value = loaded.second, style = T.microBold, color = Color.White)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentPickerModal(
    st: AppState,
    onPickPhotos: () -> Unit,
    onPickVideos: () -> Unit = {},
    onTakePhoto: () -> Unit,
    onPickFiles: () -> Unit
) {
    if (!st.showAttachmentSheet) return
    val skin = LocalSkin.current
    val zh = LocalLang.current != "en"
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val wsFiles by produceState<List<String>>(initialValue = emptyList(), st.activeWorkspace.id, st.fileChanges.size) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            st.app.workspaces.rootNode("").first.walkFiles()
                .filter { !it.label.startsWith(".git/") }
                .take(16)
                .map { it.label }
                .toList()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { st.showAttachmentSheet = false },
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
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Txt(value = tr("attach_sheet_title"), style = T.h2, color = skin.ink, modifier = Modifier.weight(1f))
                Pill(text = st.activeWorkspace.name, bg = skin.card2, fg = skin.sub)
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AttachTile(
                    icon = Lu.Image,
                    label = if (zh) "相册图片" else "Photos",
                    sub = if (zh) "多图" else "Gallery",
                    tint = skin.ink,
                    modifier = Modifier.weight(1f)
                ) {
                    st.showAttachmentSheet = false
                    onPickPhotos()
                }
                AttachTile(
                    icon = Lu.Film,
                    label = if (zh) "本地视频" else "Video",
                    sub = if (zh) "≤500MB" else "≤500MB",
                    tint = skin.ink,
                    modifier = Modifier.weight(1f)
                ) {
                    st.showAttachmentSheet = false
                    onPickVideos()
                }
                AttachTile(
                    icon = Lu.Camera,
                    label = if (zh) "拍照直传" else "Camera",
                    sub = if (zh) "拍照" else "Shoot",
                    tint = skin.ink,
                    modifier = Modifier.weight(1f)
                ) {
                    st.showAttachmentSheet = false
                    onTakePhoto()
                }
                AttachTile(
                    icon = Lu.FileText,
                    label = if (zh) "本地文件" else "Files",
                    sub = if (zh) "文档" else "Docs",
                    tint = skin.ink,
                    modifier = Modifier.weight(1f)
                ) {
                    st.showAttachmentSheet = false
                    onPickFiles()
                }
            }

            if (wsFiles.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Txt(value = tr("attach_workspace"), style = T.capBold, color = skin.sub)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        wsFiles.forEach { rel ->
                            val isImg = st.isImageAttachment(rel)
                            val already = rel in st.pendingAttachments
                            Row(
                                modifier = Modifier
                                    .pressDetent()
                                    .clip(RoundedCornerShape(com.dra.app.ui.DraRadii.item))
                                    .background(if (already) skin.accentSoft else skin.card2)
                                    .border(0.75.dp, if (already) skin.accent.copy(alpha = 0.35f) else skin.hair, RoundedCornerShape(com.dra.app.ui.DraRadii.item))
                                    .clickable {
                                        if (already) st.removePendingAttachment(rel)
                                        else st.attachWorkspaceFile(rel)
                                        st.showAttachmentSheet = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (isImg) Lu.Image else Lu.FileCode,
                                    contentDescription = null,
                                    tint = if (already) skin.accent else skin.sub,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Txt(
                                    value = rel.substringAfterLast('/'),
                                    style = T.microBold,
                                    color = if (already) skin.accent else skin.ink,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Quick controls relocated from the composer bar: Workspace switcher + Inline Process toggle
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = {
                        st.showAttachmentSheet = false
                        st.navigate(Route.Workspaces)
                    },
                    shape = RoundedCornerShape(com.dra.app.ui.DraRadii.item),
                    color = skin.card2,
                    border = BorderStroke(0.75.dp, skin.hair),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Lu.FolderOpen, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "当前工作区" else "Workspace",
                                style = T.capBold,
                                color = skin.ink
                            )
                            Txt(
                                value = st.activeWorkspace.name,
                                style = T.micro,
                                color = skin.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Txt(
                            value = if (zh) "切换 ›" else "Change ›",
                            style = T.microBold,
                            color = skin.ink
                        )
                    }
                }
                if (st.workspaces.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        st.workspaces.forEach { ws ->
                            val active = ws.id == st.activeWorkspace.id
                            Pill(
                                text = ws.name,
                                bg = if (active) skin.btn else skin.card2,
                                fg = if (active) skin.on else skin.sub
                            ) {
                                st.selectWorkspace(ws.id)
                                st.showToast(if (zh) "已切换工作区：${ws.name}" else "Workspace: ${ws.name}")
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(com.dra.app.ui.DraRadii.item),
                    color = skin.card2,
                    border = BorderStroke(0.75.dp, skin.hair),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Lu.Gauge, contentDescription = null, tint = skin.ink, modifier = Modifier.size(16.dp))
                        Column(Modifier.weight(1f)) {
                            Txt(
                                value = if (zh) "显示执行过程" else "Show tool steps",
                                style = T.capBold,
                                color = skin.ink
                            )
                            Txt(
                                value = if (zh) "在回复中展开实时工具步骤" else "Expand live tool steps inline",
                                style = T.micro,
                                color = skin.sub
                            )
                        }
                        DraSoftSwitch(
                            checked = st.showProcessInline,
                            onCheckedChange = { st.toggleProcessInline() }
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AttachTile(
    icon: ImageVector,
    label: String,
    sub: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    Surface(
        modifier = modifier.pressDetent(targetScale = 0.94f),
        shape = RoundedCornerShape(18.dp),
        color = skin.activeRow,
        shadowElevation = if (skin.dark) 6.dp else 4.dp,
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
            }
            Txt(value = label, style = T.capBold, color = skin.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Txt(value = sub, style = T.micro, color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun ImageLightboxOverlay(st: AppState) {
    val path = st.imagePreviewPath
    val zh = LocalLang.current != "en"
    BackHandler(enabled = path != null) {
        st.imagePreviewPath = null
    }
    AnimatedVisibility(
        visible = path != null,
        enter = fadeIn() + scaleIn(initialScale = 0.94f),
        exit = fadeOut() + scaleOut(targetScale = 0.94f)
    ) {
        val activePath = path ?: return@AnimatedVisibility
        val loadState by produceState<Pair<Boolean, androidx.compose.ui.graphics.ImageBitmap?>>(
            initialValue = false to null,
            activePath,
            st.activeWorkspace.id
        ) {
            value = false to null
            val bmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val raw = st.loadAttachmentThumbnailBytes(activePath) ?: return@withContext null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
                val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
                val sample = (maxDim / 2048).coerceAtLeast(1)
                BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.asImageBitmap()
            }
            value = true to bmp
        }
        val (loaded, fullBmp) = loadState
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.90f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { st.imagePreviewPath = null }
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Txt(
                        value = activePath.substringAfterLast('/'),
                        style = T.bodyBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sz by produceState(initialValue = "", activePath, st.activeWorkspace.id) {
                        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            formatFileSizeLabel(st.attachmentSizeBytes(activePath))
                        }
                    }
                    if (sz.isNotBlank()) {
                        Txt(value = "$activePath · $sz", style = T.micro, color = Color.White.copy(alpha = 0.65f))
                    }
                }
                Pill(
                    text = if (zh) "打开文件" else "Open",
                    bg = Color.White.copy(alpha = 0.16f),
                    fg = Color.White
                ) {
                    st.imagePreviewPath = null
                    st.openWorkspaceFilePreview(activePath)
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .clickable { st.imagePreviewPath = null },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Lu.X, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }

            val loadedFullBmp = fullBmp
            if (loadedFullBmp != null) {
                Image(
                    bitmap = loadedFullBmp,
                    contentDescription = activePath,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(0.76f)
                        .align(Alignment.Center)
                        .padding(horizontal = 14.dp)
                        .clip(RoundedCornerShape(16.dp))
                )
            } else if (!loaded) {
                Box(Modifier.align(Alignment.Center)) {
                    DraSpinRing(size = 24.dp, color = Color.White, strokeWidth = 2.dp)
                }
            } else {
                Box(Modifier.align(Alignment.Center)) {
                    Txt(
                        value = if (zh) "无法加载图片预览" else "Unable to load image",
                        style = T.body,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}
