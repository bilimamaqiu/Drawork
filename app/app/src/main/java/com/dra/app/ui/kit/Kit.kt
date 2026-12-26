package com.dra.app.ui.kit

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import com.dra.app.ui.tr

/**
 * Shared Warm Paper UI primitives matching `mockups/v5/base.css` 1:1.
 */
@Composable
fun TopBar(
    title: String,
    leftIcon: ImageVector? = null,
    onLeft: (() -> Unit)? = null,
    rightIcon: ImageVector? = null,
    rightSolid: Boolean = false,
    onRight: (() -> Unit)? = null,
    rightBadge: String? = null,
    onTitleClick: (() -> Unit)? = null,
    secondRightIcon: ImageVector? = null,
    onSecondRight: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    val zh = com.dra.app.ui.LocalLang.current != "en"
    val leftDesc = when (leftIcon) {
        Lu.ArrowLeft -> if (zh) "返回" else "Back"
        Lu.Menu -> if (zh) "打开菜单" else "Open menu"
        else -> if (zh) "返回" else "Navigate"
    }
    val rightDesc = when (rightIcon) {
        Lu.Ellipsis -> if (zh) "更多选项" else "More options"
        Lu.Settings -> if (zh) "设置" else "Settings"
        Lu.RefreshCw -> if (zh) "刷新" else "Refresh"
        Lu.Plus -> if (zh) "新建" else "Add"
        Lu.Upload -> if (zh) "导入" else "Import"
        else -> if (zh) "操作" else "Action"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leftIcon != null && onLeft != null) {
            CircleBtn(icon = leftIcon, contentDescription = leftDesc, onClick = onLeft)
        } else {
            Spacer(Modifier.size(36.dp))
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .let { m -> if (onTitleClick != null) m.clickable(onClick = onTitleClick) else m },
            contentAlignment = Alignment.Center
        ) {
            Txt(
                value = title,
                style = T.h2,
                color = skin.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (secondRightIcon != null && onSecondRight != null) {
                CircleBtn(
                    icon = secondRightIcon,
                    contentDescription = if (zh) "新建会话" else "New session",
                    onClick = onSecondRight
                )
            }
            when {
                !rightBadge.isNullOrBlank() -> Pill(
                    text = rightBadge,
                    bg = skin.card2,
                    fg = skin.sub,
                    onClick = onRight
                )
                rightIcon != null && onRight != null -> CircleBtn(
                    icon = rightIcon,
                    solid = rightSolid,
                    contentDescription = rightDesc,
                    onClick = onRight
                )
                else -> if (secondRightIcon == null) Spacer(Modifier.size(36.dp))
            }
        }
    }
}

@Composable
fun CircleBtn(
    icon: ImageVector,
    solid: Boolean = false,
    size: Dp = 36.dp,
    contentDescription: String? = null,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    val resolvedDesc = contentDescription ?: if (com.dra.app.ui.LocalLang.current != "en") "操作" else "Action"
    val bg = if (solid) skin.btn else skin.surfaceSolid
    val fg = if (solid) skin.on else skin.ink
    val shape = RoundedCornerShape(com.dra.app.ui.DraRadii.icon)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Surface(
        onClick = onClick,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(size)
            .pressDetent(targetScale = 0.92f, haptic = true)
            .shadow(
                elevation = if (skin.dark) 3.dp else 3.dp,
                shape = shape,
                ambientColor = skin.shadowTint,
                spotColor = skin.shadowTint
            ),
        shape = shape,
        color = bg,
        border = if (solid) null else BorderStroke(0.9.dp, rim)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = resolvedDesc, tint = fg, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
fun WarmCard(
    modifier: Modifier = Modifier,
    radius: Dp = com.dra.app.ui.DraRadii.card,
    accentBorder: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(radius)
    val bgColor = if (accentBorder) skin.activeRow else skin.surfaceSolid
    val rimBrush = if (accentBorder) {
        Brush.verticalGradient(listOf(skin.fold.copy(alpha = 0.55f), skin.fold.copy(alpha = 0.22f)))
    } else {
        Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    }
    val shadowAmt = if (skin.dark) 3.dp else 4.dp
    val shadowTint = skin.shadowTint
    val m = modifier
        .fillMaxWidth()
        .pressDetent(enabled = onClick != null, targetScale = 0.975f)
        .shadow(shadowAmt, shape, ambientColor = shadowTint, spotColor = shadowTint)
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = m,
            shape = shape,
            color = bgColor,
            border = BorderStroke(if (accentBorder) 1.dp else 0.9.dp, rimBrush)
        ) {
            Column(modifier = Modifier.padding(14.dp), content = content)
        }
    } else {
        Surface(
            modifier = m,
            shape = shape,
            color = bgColor,
            border = BorderStroke(if (accentBorder) 1.dp else 0.9.dp, rimBrush)
        ) {
            Column(modifier = Modifier.padding(14.dp), content = content)
        }
    }
}

/**
 * Borderless frosted-glass grouped island matching v3 Settings screen 1:1.
 */
@Composable
fun GroupedCard(
    modifier: Modifier = Modifier,
    radius: Dp = com.dra.app.ui.DraRadii.card,
    content: @Composable ColumnScope.() -> Unit
) {
    val skin = LocalSkin.current
    val shape = RoundedCornerShape(radius)
    val rimBrush = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    val shadowTint = skin.shadowTint
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .shadow(if (skin.dark) 3.dp else 4.dp, shape, ambientColor = shadowTint, spotColor = shadowTint),
        shape = shape,
        color = skin.surfaceSolid,
        border = BorderStroke(0.9.dp, rimBrush)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), content = content)
    }
}

@Composable
fun GroupDivider() {
    // Borderless v3 glass layout uses gentle vertical rhythm instead of harsh horizontal lines.
    Spacer(Modifier.height(2.dp))
}

@Composable
fun GroupedRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    iconTint: Color? = null,
    iconBg: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(RoundedCornerShape(15.dp))
            .pressDetent(enabled = onClick != null, targetScale = 0.985f)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(iconBg ?: skin.glassInset),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint ?: skin.ink, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Txt(
                value = title,
                style = T.bodyBold,
                color = skin.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                Txt(
                    value = subtitle,
                    style = T.micro,
                    color = skin.sub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        if (trailing != null) {
            trailing()
        } else if (onClick != null) {
            Icon(Lu.ChevronRight, contentDescription = null, tint = skin.faint, modifier = Modifier.size(15.dp))
        }
    }
}

@Composable
fun QuoteCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val skin = LocalSkin.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(skin.quote)
            .padding(12.dp)
    ) {
        Column(content = content)
    }
}

@Composable
fun HeroBand(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    val skin = LocalSkin.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(skin.band)
            .padding(16.dp)
    ) {
        Column(content = content)
    }
}

@Composable
fun Pill(
    text: String,
    bg: Color,
    fg: Color,
    border: Color? = null,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(com.dra.app.ui.DraRadii.pill)
    val m = Modifier
        .height(25.dp)
        .pressDetent(enabled = onClick != null, targetScale = 0.94f)
        .clip(shape)
        .background(bg)
        .let { if (border != null) it.border(0.75.dp, border, shape) else it }
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .padding(horizontal = 9.dp)
    Box(modifier = m, contentAlignment = Alignment.Center) {
        Txt(value = text, style = T.nano, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SolidBtn(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 45.dp,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    val fg = if (enabled) skin.on else skin.faint
    val shape = RoundedCornerShape(com.dra.app.ui.DraRadii.btn)
    val bgBrush = if (enabled) {
        Brush.linearGradient(listOf(skin.ctaStart, skin.ctaEnd))
    } else {
        Brush.linearGradient(listOf(skin.glassInset, skin.glassInset))
    }
    Box(
        modifier = modifier
            .height(height)
            .pressDetent(enabled = enabled, targetScale = 0.94f, haptic = true)
            .shadow(
                elevation = if (!enabled) 0.dp else if (skin.dark) 12.dp else 10.dp,
                shape = shape,
                ambientColor = if (skin.dark) Color(0x55000000) else Color(0x2E0F1319),
                spotColor = if (skin.dark) Color(0x55000000) else Color(0x2E0F1319)
            )
            .clip(shape)
            .background(bgBrush)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Txt(value = text, style = T.bodyBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun OutlineBtn(
    text: String,
    modifier: Modifier = Modifier,
    fg: Color? = null,
    height: Dp = 38.dp,
    onClick: () -> Unit
) {
    val skin = LocalSkin.current
    val c = fg ?: skin.ink
    val shape = RoundedCornerShape(com.dra.app.ui.DraRadii.btn)
    val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    Box(
        modifier = modifier
            .height(height)
            .pressDetent(targetScale = 0.95f)
            .shadow(
                elevation = if (skin.dark) 4.dp else 4.dp,
                shape = shape,
                ambientColor = if (skin.dark) Color(0x33000000) else Color(0x120F1319),
                spotColor = if (skin.dark) Color(0x33000000) else Color(0x120F1319)
            )
            .clip(shape)
            .background(skin.activeRow)
            .border(0.85.dp, rim, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Txt(value = text, style = T.capBold, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun WarmInput(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    trailing: (@Composable () -> Unit)? = null
) {
    val skin = LocalSkin.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 42.dp)
            .clip(RoundedCornerShape(com.dra.app.ui.DraRadii.input))
            .background(skin.glassInset)
            .padding(horizontal = 13.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) {
                Txt(value = placeholder, style = T.body, color = skin.faint, maxLines = 1)
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = T.body.copy(color = skin.ink),
                cursorBrush = SolidColor(skin.accent),
                visualTransformation = visualTransformation,
                keyboardOptions = keyboardOptions,
                keyboardActions = keyboardActions,
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/**
 * Capsule `InputDock` pinned to the bottom of Sessions and Thread screens, matching v5 `base.css`.
 */
@Composable
fun InputDock(
    text: String,
    onTextChange: (String) -> Unit,
    placeholder: String,
    running: Boolean,
    onAttach: () -> Unit,
    onSendOrStop: () -> Unit,
    attachCount: Int = 0,
    extraCanSend: Boolean = false,
    selectionIndex: Int? = null,
    onCursorChange: ((Int) -> Unit)? = null,
    voiceMode: Boolean = false,
    voiceRecording: Boolean = false,
    voiceCancelZone: Boolean = false,
    voiceElapsedSec: Int = 0,
    onVoiceModeToggle: (() -> Unit)? = null,
    onVoiceHoldStart: (() -> Unit)? = null,
    onVoiceCancelZoneChange: ((Boolean) -> Unit)? = null,
    onVoiceHoldRelease: ((cancelled: Boolean) -> Unit)? = null,
    onVoiceHoldCancel: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    val zh = com.dra.app.ui.LocalLang.current != "en"
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val cancelThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    val latestHoldStart by rememberUpdatedState(onVoiceHoldStart)
    val latestCancelZone by rememberUpdatedState(onVoiceCancelZoneChange)
    val latestHoldRelease by rememberUpdatedState(onVoiceHoldRelease)
    val latestHoldCancel by rememberUpdatedState(onVoiceHoldCancel)

    var focused by remember { mutableStateOf(false) }
    var lastEmittedText by remember { mutableStateOf(text) }
    var tfvState by remember {
        val initSel = (selectionIndex ?: text.length).coerceIn(0, text.length)
        mutableStateOf(TextFieldValue(text = text, selection = TextRange(initSel)))
    }
    // Only sync externally-driven text mutations (e.g. Send clear, slash/at insert, voice dictation)
    // outside of composition to avoid snapshot mutations during composition.
    LaunchedEffect(text, selectionIndex) {
        if (text != lastEmittedText) {
            lastEmittedText = text
            val targetSel = (selectionIndex ?: text.length).coerceIn(0, text.length)
            tfvState = TextFieldValue(text = text, selection = TextRange(targetSel))
        }
    }
    val rimBrush = when {
        voiceRecording && voiceCancelZone -> Brush.verticalGradient(listOf(skin.bad.copy(0.75f), skin.bad.copy(0.45f)))
        voiceRecording || focused -> Brush.verticalGradient(listOf(skin.fold.copy(0.65f), skin.fold.copy(0.25f)))
        else -> Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
    }
    val canSend = running || (!voiceMode && text.isNotBlank()) || attachCount > 0 || extraCanSend
    val sendBgBrush = when {
        running -> Brush.linearGradient(listOf(skin.bad, skin.bad))
        canSend -> Brush.linearGradient(listOf(skin.sendStart, skin.sendEnd))
        else -> Brush.linearGradient(listOf(skin.glassInset, skin.glassInset))
    }
    val sendTint by animateColorAsState(
        targetValue = when {
            running -> Color.White
            canSend -> skin.on
            else -> skin.sub
        },
        animationSpec = tween(180),
        label = "send_tint"
    )
    val sendHaptic = LocalHapticFeedback.current
    val dockShape = RoundedCornerShape(com.dra.app.ui.DraRadii.dock)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = if (skin.dark) 6.dp else 6.dp,
                    shape = dockShape,
                    ambientColor = skin.shadowTint,
                    spotColor = skin.shadowTint
                ),
            shape = dockShape,
            color = skin.surfaceSolid,
            border = BorderStroke(0.95.dp, rimBrush)
        ) {
            Row(
                modifier = Modifier
                    .defaultMinSize(minHeight = 50.dp)
                    .padding(start = 8.dp, end = 7.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .pressDetent(targetScale = 0.90f)
                            .clip(CircleShape)
                            .background(if (attachCount > 0) skin.foldSoft else skin.glassInset)
                            .clickable(onClick = onAttach),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (attachCount > 0) Lu.Paperclip else Lu.Plus,
                            contentDescription = if (zh) "添加附件" else "Attach",
                            tint = if (attachCount > 0) skin.foldInk else skin.ink2,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (attachCount > 0) {
                        val badgeLabel = if (attachCount > 9) "9+" else attachCount.toString()
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .defaultMinSize(minWidth = 15.dp, minHeight = 15.dp)
                                .clip(CircleShape)
                                .background(skin.fold)
                                .padding(horizontal = if (attachCount > 9) 3.dp else 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = badgeLabel,
                                color = skin.on,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                style = T.nano.copy(
                                    lineHeight = T.nano.fontSize * 1.08f,
                                    fontWeight = FontWeight.Bold,
                                    platformStyle = PlatformTextStyle(includeFontPadding = false)
                                )
                            )
                        }
                    }
                }
                Spacer(Modifier.width(9.dp))
                if (voiceMode && onVoiceHoldStart != null) {
                    val holdBg by animateColorAsState(
                        targetValue = when {
                            voiceRecording && voiceCancelZone -> skin.bad.copy(alpha = 0.16f)
                            voiceRecording -> skin.accentSoft
                            else -> skin.card2
                        },
                        animationSpec = tween(140),
                        label = "voice_hold_bg"
                    )
                    val holdTextCol by animateColorAsState(
                        targetValue = when {
                            voiceRecording && voiceCancelZone -> skin.bad
                            voiceRecording -> skin.accent
                            else -> skin.ink
                        },
                        animationSpec = tween(140),
                        label = "voice_hold_fg"
                    )
                    val holdLabel = when {
                        voiceRecording && voiceCancelZone -> if (zh) "松开 取消" else "Release to Cancel"
                        voiceRecording -> if (zh) "松开 发送 · ${voiceElapsedSec}″" else "Release · ${voiceElapsedSec}s"
                        else -> if (zh) "按住 说话" else "Hold to Talk"
                    }
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(holdBg)
                            .border(
                                width = if (voiceRecording) 1.dp else 0.7.dp,
                                color = when {
                                    voiceRecording && voiceCancelZone -> skin.bad.copy(alpha = 0.45f)
                                    voiceRecording -> skin.accent.copy(alpha = 0.45f)
                                    else -> skin.hair
                                },
                                shape = RoundedCornerShape(18.dp)
                            )
                            .pointerInput(cancelThresholdPx) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestHoldStart?.invoke()
                                    val startY = down.position.y
                                    var inCancel = false
                                    var finished = false
                                    try {
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                            if (change == null) {
                                                finished = true
                                                latestHoldCancel?.invoke()
                                                break
                                            }
                                            if (!change.pressed) {
                                                change.consume()
                                                finished = true
                                                latestHoldRelease?.invoke(inCancel)
                                                break
                                            }
                                            val dy = change.position.y - startY
                                            val nextCancel = dy < -cancelThresholdPx
                                            if (nextCancel != inCancel) {
                                                inCancel = nextCancel
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                latestCancelZone?.invoke(inCancel)
                                            }
                                            change.consume()
                                        }
                                    } finally {
                                        if (!finished) {
                                            latestHoldCancel?.invoke()
                                        }
                                    }
                                }
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (voiceRecording && voiceCancelZone) Lu.X else Lu.AudioLines,
                            contentDescription = null,
                            tint = holdTextCol,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Txt(
                            value = holdLabel,
                            style = T.capBold,
                            color = holdTextCol,
                            maxLines = 1
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier.weight(1f).padding(vertical = 2.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (text.isEmpty()) {
                            Txt(value = placeholder, style = T.body, color = skin.faint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        BasicTextField(
                            value = tfvState,
                            onValueChange = { next ->
                                val textChanged = next.text != tfvState.text
                                val selChanged = next.selection.end != tfvState.selection.end
                                tfvState = next
                                lastEmittedText = next.text
                                if (selChanged || textChanged) {
                                    onCursorChange?.invoke(next.selection.end)
                                }
                                if (textChanged) {
                                    onTextChange(next.text)
                                }
                            },
                            maxLines = 5,
                            textStyle = T.body.copy(color = skin.ink),
                            cursorBrush = SolidColor(skin.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { focused = it.isFocused }
                        )
                    }
                }
                if (onVoiceModeToggle != null) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (voiceMode) skin.accentSoft else Color.Transparent)
                            .clickable {
                                if (!voiceMode) focusManager.clearFocus()
                                onVoiceModeToggle()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (voiceMode) Lu.Keyboard else Lu.Mic,
                            contentDescription = if (voiceMode) "Switch to Keyboard" else "Switch to Voice Input",
                            tint = if (voiceMode) skin.accent else skin.sub,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .pressDetent(enabled = canSend, targetScale = 0.90f)
                        .shadow(if (skin.dark || !canSend) 0.dp else 6.dp, CircleShape, ambientColor = skin.shadowTint, spotColor = skin.shadowTint)
                        .clip(CircleShape)
                        .background(sendBgBrush)
                        .clickable(enabled = canSend) {
                            sendHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSendOrStop()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (running) Lu.Square else Lu.ArrowUp,
                        contentDescription = if (running) "Stop" else "Send",
                        tint = sendTint,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Apple-style floating frosted-glass capsule bottom dock:
 * - Layered translucent glass surface + top specular hairline highlight + soft ambient drop shadow
 * - Spring-gliding active indicator pill + subtle haptic bounce.
 */
@Composable
fun TabBar(
    currentTab: Int,
    onSelect: (Int) -> Unit
) {
    val skin = LocalSkin.current
    val haptic = LocalHapticFeedback.current
    val items = listOf(
        Triple(0, Lu.MessageCircleQuestion, tr("tab_sessions")),
        Triple(1, Lu.SquareCheck, tr("tab_tasks")),
        Triple(2, Lu.Blocks, tr("tab_caps")),
        Triple(3, Lu.User, tr("tab_settings"))
    )
    val glassBg = if (skin.dark) Color(0xFF1A1B1F).copy(alpha = 0.84f) else Color.White.copy(alpha = 0.88f)
    val glassSheen = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (skin.dark) 0.12f else 0.72f),
            Color.Transparent
        )
    )
    val glassRim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (skin.dark) 0.24f else 0.95f),
            skin.hair.copy(alpha = if (skin.dark) 0.65f else 0.72f)
        )
    )
    val activePillFill = if (skin.dark) Color.White.copy(alpha = 0.11f) else Color(0xFF111111).copy(alpha = 0.08f)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars.exclude(WindowInsets.ime))
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(30.dp),
            color = glassBg,
            shadowElevation = if (skin.dark) 12.dp else 18.dp,
            border = BorderStroke(1.dp, glassRim)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(glassSheen)
                    .padding(horizontal = 5.dp, vertical = 5.dp)
            ) {
                val tabWidth = maxWidth / items.size.toFloat()
                val indicatorOffset by animateDpAsState(
                    targetValue = tabWidth * currentTab.coerceIn(0, items.lastIndex),
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 430f),
                    label = "capsule_pill_x"
                )
                // Sliding Apple glass active pill (uses lambda offset overload to skip relayout)
                Box(
                    modifier = Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(indicatorOffset.roundToPx(), 0) }
                        .width(tabWidth)
                        .height(50.dp)
                        .padding(horizontal = 2.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(activePillFill)
                        .border(0.6.dp, Color.White.copy(alpha = if (skin.dark) 0.10f else 0.65f), RoundedCornerShape(24.dp))
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items.forEach { (idx, icon, label) ->
                        val active = currentTab == idx
                        val tint by animateColorAsState(if (active) skin.ink else skin.faint, tween(180), label = "tab_tint")
                        val iconScale by animateFloatAsState(
                            if (active) 1.12f else 0.96f,
                            spring(stiffness = 480f, dampingRatio = 0.65f),
                            label = "tab_scale"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .pressDetent(targetScale = 0.93f)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    if (currentTab != idx) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelect(idx)
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                icon,
                                contentDescription = label,
                                tint = tint,
                                modifier = Modifier.size(19.dp).scale(iconScale)
                            )
                            Spacer(Modifier.height(2.dp))
                            Txt(
                                value = label,
                                style = T.micro.copy(
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = tint,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    trailing: String = "",
    onTrailingClick: (() -> Unit)? = null
) {
    val skin = LocalSkin.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 6.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Txt(value = title, style = T.capBold, color = skin.sub, modifier = Modifier.weight(1f))
        if (trailing.isNotBlank()) {
            Txt(
                value = trailing,
                style = if (onTrailingClick != null) T.microBold else T.micro,
                color = if (onTrailingClick != null) skin.accent else skin.faint,
                modifier = if (onTrailingClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onTrailingClick)
                        .padding(horizontal = 4.dp, vertical = 2.dp)
                } else Modifier
            )
        }
    }
}
