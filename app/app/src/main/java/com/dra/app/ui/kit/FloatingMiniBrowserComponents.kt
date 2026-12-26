package com.dra.app.ui.kit

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dra.app.DraApp
import com.dra.app.harness.HarnessCore
import com.dra.app.harness.JsonCodec
import com.dra.app.ui.LocalLang
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.tr

@Composable
internal fun MiniBrowserConsoleDrawer(
    visible: Boolean,
    consoleLogs: MutableList<String>,
    zh: Boolean
) {
    val skin = LocalSkin.current
    AnimatedVisibility(visible = visible) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 128.dp)
                .background(skin.band)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Txt(
                    value = "Console (${consoleLogs.size})",
                    style = T.microBold,
                    color = skin.bandInk,
                    modifier = Modifier.weight(1f)
                )
                Txt(
                    value = if (zh) "清空" else "Clear",
                    style = T.micro,
                    color = skin.bandInk.copy(0.75f),
                    modifier = Modifier.clickable { consoleLogs.clear() }
                )
            }
            Spacer(Modifier.height(4.dp))
            if (consoleLogs.isEmpty()) {
                Txt(
                    value = if (zh) "暂无前端 console 输出" else "No console output yet",
                    style = T.micro,
                    color = skin.bandInk.copy(0.65f)
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 90.dp)) {
                    items(consoleLogs) { logLine ->
                        Txt(
                            value = logLine,
                            style = T.mono,
                            color = skin.bandInk.copy(0.88f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MiniModeChip(label: String, active: Boolean, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) skin.accent else skin.card)
            .border(0.75.dp, if (active) skin.accent else skin.hair, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Txt(value = label, style = T.microBold, color = if (active) skin.on else skin.ink)
    }
}

@Composable
internal fun MiniBrowserSelectionDrawer(
    sel: MiniPickedPayload,
    zh: Boolean,
    activeTab: String,
    onTabChange: (String) -> Unit,
    editText: String,
    onEditTextChange: (String) -> Unit,
    editColorHex: String,
    onColorChange: (String) -> Unit,
    editBgHex: String,
    onBgChange: (String) -> Unit,
    editFontPx: Int,
    onFontPxChange: (Int) -> Unit,
    editHidden: Boolean,
    onHiddenToggle: () -> Unit,
    aiInstruction: String,
    onAiInstructionChange: (String) -> Unit,
    onPreviewDom: () -> Unit,
    onSaveToSource: () -> Unit,
    onSendToAi: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val skin = LocalSkin.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(skin.card)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Txt(
                value = sel.summary.ifBlank { sel.selector },
                style = T.microBold,
                color = skin.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (sel.kind == "element") {
                MiniModeChip(label = if (zh) "直改" else "Edit", active = activeTab == "direct") { onTabChange("direct") }
            }
            MiniModeChip(label = if (zh) "让 AI 改" else "Ask AI", active = activeTab == "ai") { onTabChange("ai") }
            Icon(Lu.X, contentDescription = "Clear", tint = skin.sub, modifier = Modifier.size(15.dp).clickable(onClick = onDismiss))
        }

        if (activeTab == "direct" && sel.kind == "element") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(skin.paper)
                        .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    BasicTextField(
                        value = editText,
                        onValueChange = {
                            onEditTextChange(it)
                            onPreviewDom()
                        },
                        singleLine = true,
                        textStyle = T.micro.copy(color = skin.ink),
                        cursorBrush = SolidColor(skin.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                MiniModeChip(
                    label = if (editHidden) (if (zh) "已隐藏" else "Hidden") else (if (zh) "隐藏" else "Hide"),
                    active = editHidden
                ) {
                    onHiddenToggle()
                    onPreviewDom()
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Txt(value = if (zh) "字号:${editFontPx}px" else "Size:${editFontPx}px", style = T.micro, color = skin.sub)
                MiniModeChip(label = "A-", active = false) { onFontPxChange(editFontPx - 2); onPreviewDom() }
                MiniModeChip(label = "A+", active = false) { onFontPxChange(editFontPx + 2); onPreviewDom() }
                listOf("#18181B", "#E05A47", "#2563EB", "#16A34A", "#FFFFFF").forEach { hex ->
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color(android.graphics.Color.parseColor(hex)))
                            .border(if (editColorHex == hex) 2.dp else 1.dp, if (editColorHex == hex) skin.accent else skin.hair, CircleShape)
                            .clickable { onColorChange(hex); onPreviewDom() }
                    )
                }
                MiniModeChip(label = if (zh) "蓝底" else "Blue", active = editBgHex == "#DBEAFE") {
                    onBgChange(if (editBgHex == "#DBEAFE") "" else "#DBEAFE"); onPreviewDom()
                }
                Spacer(Modifier.width(4.dp))
                Surface(onClick = onSaveToSource, shape = RoundedCornerShape(8.dp), color = skin.btn) {
                    Txt(value = if (zh) "写入源码" else "Write Code", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                val quickList = if (zh) {
                    listOf("修改这里文案", "优化排版与配色", "改成更醒目的按钮/卡片", "删掉这一块")
                } else {
                    listOf("Update copy here", "Refine layout & colors", "Highlight as CTA card", "Remove block")
                }
                quickList.forEach { quick ->
                    MiniModeChip(label = quick, active = false) {
                        onAiInstructionChange(quick)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(skin.paper)
                        .border(0.75.dp, skin.hair, RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    if (aiInstruction.isEmpty()) {
                        Txt(value = if (zh) "输入希望 AI 如何修改此处…" else "Tell AI what to change here...", style = T.micro, color = skin.faint)
                    }
                    BasicTextField(
                        value = aiInstruction,
                        onValueChange = onAiInstructionChange,
                        singleLine = true,
                        textStyle = T.micro.copy(color = skin.ink),
                        cursorBrush = SolidColor(skin.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Surface(
                    onClick = {
                        val fallback = if (zh) "请根据上下文优化此处内容与样式" else "Refine the content and styling of this selected region"
                        onSendToAi(aiInstruction.ifBlank { fallback })
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = skin.btn
                ) {
                    Txt(
                        value = if (zh) "发给 AI" else "Send AI",
                        style = T.microBold,
                        color = skin.on,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                    )
                }
            }
        }
    }
}

@Composable
internal fun MiniHeaderBtn(label: String, active: Boolean = false, onClick: () -> Unit) {
    val skin = LocalSkin.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(7.dp))
            .background(if (active) skin.bandInk.copy(0.24f) else skin.bandInk.copy(0.13f))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp)
    ) {
        Txt(value = label, style = T.microBold, color = skin.bandInk)
    }
}

@Composable
internal fun MiniBrowserAddressAndModeBars(
    zh: Boolean,
    urlInput: String,
    onUrlInputChange: (String) -> Unit,
    activeTarget: String,
    webViewRef: WebView?,
    onNavigate: (String) -> Unit,
    onReload: () -> Unit,
    onPopout: () -> Unit,
    onOpenInBrowser: () -> Unit = {},
    interactMode: String,
    onSetBrowse: () -> Unit,
    onSetPickEdit: () -> Unit,
    onSetBoxSelect: () -> Unit,
    canUndoLocal: Boolean,
    onUndo: () -> Unit,
    consoleCount: Int,
    showConsole: Boolean,
    onToggleConsole: () -> Unit
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(skin.card2)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            Lu.ArrowLeft,
            contentDescription = "Back",
            tint = skin.ink,
            modifier = Modifier.size(16.dp).clickable { webViewRef?.takeIf { it.canGoBack() }?.goBack() }
        )
        Icon(
            Lu.RefreshCw,
            contentDescription = "Reload",
            tint = skin.ink,
            modifier = Modifier.size(15.dp).clickable {
                if (activeTarget.startsWith("http", true)) webViewRef?.reload() else onReload()
            }
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(9.dp))
                .background(skin.paper)
                .border(0.75.dp, skin.hair, RoundedCornerShape(9.dp))
                .padding(horizontal = 8.dp, vertical = 5.dp)
        ) {
            BasicTextField(
                value = urlInput,
                onValueChange = onUrlInputChange,
                singleLine = true,
                textStyle = T.micro.copy(color = skin.ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { onNavigate(urlInput.trim()) }),
                cursorBrush = SolidColor(skin.btn),
                modifier = Modifier.fillMaxWidth()
            )
        }
        Surface(
            onClick = { onNavigate(urlInput.trim()) },
            shape = RoundedCornerShape(8.dp),
            color = skin.btn
        ) {
            Txt(value = "Go", style = T.microBold, color = skin.on, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
        }
        Icon(
            Lu.ExternalLink,
            contentDescription = "Popout",
            tint = skin.sub,
            modifier = Modifier.size(15.dp).clickable(onClick = onPopout)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(skin.card2)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MiniModeChip(label = if (zh) "浏览" else "Browse", active = interactMode == "browse", onClick = onSetBrowse)
        MiniModeChip(label = if (zh) "点选编辑" else "Pick Edit", active = interactMode == "click", onClick = onSetPickEdit)
        MiniModeChip(label = if (zh) "自由框选" else "Box Select", active = interactMode == "box", onClick = onSetBoxSelect)
        if (canUndoLocal) {
            MiniModeChip(label = if (zh) "↶ 撤销修改" else "↶ Undo", active = false, onClick = onUndo)
        }
        MiniModeChip(label = "Console($consoleCount)", active = showConsole, onClick = onToggleConsole)
        MiniModeChip(label = if (zh) "浏览器" else "Browser", active = false, onClick = onOpenInBrowser)
    }
}

@Composable
internal fun BoxScope.MiniBrowserMinimizedPill(
    zh: Boolean,
    aiEditingNow: Boolean,
    pageTitle: String,
    onExpand: () -> Unit,
    onClose: () -> Unit
) {
    val skin = LocalSkin.current
    Surface(
        onClick = onExpand,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 16.dp, bottom = 152.dp)
            .pressDetent(targetScale = 0.94f),
        shape = RoundedCornerShape(999.dp),
        color = skin.band,
        border = BorderStroke(1.dp, if (aiEditingNow) skin.accent else skin.hair2),
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            if (aiEditingNow) {
                DraSpinRing(size = 13.dp, color = skin.accent, strokeWidth = 1.8.dp)
            } else {
                Icon(Lu.Globe, contentDescription = null, tint = skin.bandInk, modifier = Modifier.size(15.dp))
            }
            Txt(
                value = if (aiEditingNow) {
                    if (zh) "小窗后台执行中" else "Running in bg"
                } else {
                    pageTitle.take(18).ifBlank { if (zh) "调试小窗" else "Browser" }
                },
                style = T.microBold,
                color = skin.bandInk
            )
            Icon(Lu.X, contentDescription = "Close", tint = skin.bandInk.copy(0.75f), modifier = Modifier.size(14.dp).clickable(onClick = onClose))
        }
    }
}
