package com.dra.app.ui.kit

import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.dra.app.ui.DraRadii
import com.dra.app.ui.LocalSkin
import com.dra.app.ui.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Shared spring motion specs for fluid Porcelain & Obsidian sheets, dialogs, and tabs.
 */
object DraMotionSpec {
    val sheetSpring = spring<IntOffset>(dampingRatio = 0.86f, stiffness = 360f)
    val tabSpring = spring<Dp>(dampingRatio = 0.80f, stiffness = 420f)
    val dialogSpring = spring<Float>(dampingRatio = 0.82f, stiffness = 380f)
    val scrimFadeIn = tween<Float>(durationMillis = 200, easing = FastOutSlowInEasing)
    val scrimFadeOut = tween<Float>(durationMillis = 180, easing = FastOutSlowInEasing)
}

/**
 * Configures any Compose [Dialog] window so Android 15–17 / ColorOS never offsets it by the
 * status-bar/cutout inset (which pushes the bottom 141px / ~40dp of sheets off-screen!).
 */
@Suppress("DEPRECATION")
fun configureFullBleedDialogWindow(win: Window) {
    win.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
    win.setDimAmount(0f)
    win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
    win.addFlags(
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
    )
    win.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    win.setLayout(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT
    )
    win.setGravity(Gravity.FILL)
    WindowCompat.setDecorFitsSystemWindows(win, false)
    val lp = win.attributes
    var attrsChanged = false
    if (lp.dimAmount != 0f) {
        lp.dimAmount = 0f
        attrsChanged = true
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        if (lp.fitInsetsTypes != 0 || lp.fitInsetsSides != 0) {
            lp.fitInsetsTypes = 0
            lp.fitInsetsSides = 0
            attrsChanged = true
        }
        if (lp.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            attrsChanged = true
        }
    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        if (lp.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            attrsChanged = true
        }
    }
    if (attrsChanged) win.attributes = lp
}

/**
 * Spring-animated bottom sheet with smooth scrim fade, drag handle, vertical swipe-to-dismiss,
 * internal vertical scrolling, keyboard avoidance (`imePadding`), and zero hard cuts on enter/exit.
 */
@Composable
fun DraSpringSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String? = null,
    dragToDismiss: Boolean = true,
    spacing: Dp = 12.dp,
    maxHeightFraction: Float = 0.82f,
    headerEnd: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val transitionState = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) {
        transitionState.targetState = visible
    }
    if (!visible && !transitionState.currentState && !transitionState.targetState) return

    val skin = LocalSkin.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val dragOffsetPx = remember { Animatable(0f) }
    val dismissThresholdPx = with(density) { 108.dp.toPx() }
    val screenMaxHeight = LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction.coerceIn(0.45f, 0.92f)

    LaunchedEffect(visible) {
        if (visible) {
            dragOffsetPx.snapTo(0f)
        }
    }

    val nestedScroll = remember(dragToDismiss, scrollState, dismissThresholdPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (!dragToDismiss) return Offset.Zero
                // If sheet is already pulled down, consume upward drags first to smoothly re-seat it.
                if (available.y < 0f && dragOffsetPx.value > 0f) {
                    val consumed = available.y.coerceAtLeast(-dragOffsetPx.value)
                    scope.launch { dragOffsetPx.snapTo((dragOffsetPx.value + consumed).coerceAtLeast(0f)) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (!dragToDismiss) return Offset.Zero
                if (available.y > 0f && scrollState.value == 0) {
                    scope.launch { dragOffsetPx.snapTo((dragOffsetPx.value + available.y).coerceAtLeast(0f)) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!dragToDismiss || dragOffsetPx.value <= 0f) return Velocity.Zero
                if (dragOffsetPx.value > dismissThresholdPx || available.y > 1400f) {
                    onDismiss()
                } else {
                    dragOffsetPx.animateTo(0f, spring(dampingRatio = 0.84f, stiffness = 420f))
                }
                return available
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let(::configureFullBleedDialogWindow)
        }

        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = fadeIn(DraMotionSpec.scrimFadeIn),
                exit = fadeOut(DraMotionSpec.scrimFadeOut)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(skin.scrim)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                )
            }

            AnimatedVisibility(
                visibleState = transitionState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .imePadding(),
                enter = slideInVertically(DraMotionSpec.sheetSpring) { it },
                exit = slideOutVertically(DraMotionSpec.sheetSpring) { it }
            ) {
                val shape = RoundedCornerShape(topStart = DraRadii.sheet, topEnd = DraRadii.sheet)
                val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = screenMaxHeight)
                        .graphicsLayer { translationY = dragOffsetPx.value }
                        .shadow(
                            elevation = if (skin.dark) 18.dp else 12.dp,
                            shape = shape,
                            ambientColor = skin.shadowTint,
                            spotColor = skin.shadowTint
                        )
                        .nestedScroll(nestedScroll),
                    shape = shape,
                    color = skin.surfaceSolid,
                    border = BorderStroke(0.95.dp, rim)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .let { base ->
                                    if (!dragToDismiss) base
                                    else base.pointerInput(dismissThresholdPx) {
                                        detectVerticalDragGestures(
                                            onDragEnd = {
                                                scope.launch {
                                                    if (dragOffsetPx.value > dismissThresholdPx) {
                                                        onDismiss()
                                                    } else {
                                                        dragOffsetPx.animateTo(
                                                            0f,
                                                            spring(dampingRatio = 0.84f, stiffness = 420f)
                                                        )
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                scope.launch {
                                                    dragOffsetPx.animateTo(
                                                        0f,
                                                        spring(dampingRatio = 0.84f, stiffness = 420f)
                                                    )
                                                }
                                            },
                                            onVerticalDrag = { change, dragAmount ->
                                                val next = (dragOffsetPx.value + dragAmount).coerceAtLeast(0f)
                                                if (next > 0f || dragOffsetPx.value > 0f) {
                                                    change.consume()
                                                    scope.launch { dragOffsetPx.snapTo(next) }
                                                }
                                            }
                                        )
                                    }
                                }
                        ) {
                            if (dragToDismiss) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 10.dp, bottom = if (title != null || headerEnd != null) 6.dp else 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(38.dp)
                                            .height(4.5.dp)
                                            .clip(CircleShape)
                                            .background(skin.ink.copy(alpha = if (skin.dark) 0.24f else 0.16f))
                                    )
                                }
                            } else if (title != null || headerEnd != null) {
                                Spacer(Modifier.height(14.dp))
                            }

                            if (title != null || headerEnd != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                        .padding(bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (title != null) {
                                        Txt(
                                            value = title,
                                            style = T.h2.copy(fontWeight = FontWeight.Bold),
                                            color = skin.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                    } else {
                                        Spacer(Modifier.weight(1f))
                                    }
                                    headerEnd?.invoke()
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(scrollState)
                                .padding(horizontal = 20.dp)
                                .padding(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(spacing),
                            content = content
                        )
                    }
                }
            }
        }
    }
}

/**
 * Spring-animated centered dialog with smooth scrim fade + scale (0.93 -> 1.0) & alpha pop.
 */
@Composable
fun DraSpringDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    maxWidthFraction: Float = 0.92f,
    spacing: Dp = 12.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val transitionState = remember { MutableTransitionState(false) }
    LaunchedEffect(visible) {
        transitionState.targetState = visible
    }
    if (!visible && !transitionState.currentState && !transitionState.targetState) return

    val skin = LocalSkin.current
    val fraction = maxWidthFraction.coerceIn(0.6f, 0.98f)
    val screenMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.86f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let(::configureFullBleedDialogWindow)
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = fadeIn(DraMotionSpec.scrimFadeIn),
                exit = fadeOut(DraMotionSpec.scrimFadeOut)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(skin.scrim)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = onDismiss
                        )
                )
            }

            AnimatedVisibility(
                visibleState = transitionState,
                modifier = Modifier
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp)
                    .imePadding(),
                enter = scaleIn(
                    animationSpec = DraMotionSpec.dialogSpring,
                    initialScale = 0.93f
                ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit = scaleOut(
                    animationSpec = tween(150, easing = FastOutSlowInEasing),
                    targetScale = 0.93f
                ) + fadeOut(tween(150, easing = FastOutSlowInEasing))
            ) {
                val shape = RoundedCornerShape(26.dp)
                val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .heightIn(max = screenMaxHeight)
                        .shadow(
                            elevation = if (skin.dark) 18.dp else 12.dp,
                            shape = shape,
                            ambientColor = skin.shadowTint,
                            spotColor = skin.shadowTint
                        ),
                    shape = shape,
                    color = skin.surfaceSolid,
                    border = BorderStroke(0.95.dp, rim)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(spacing),
                        content = content
                    )
                }
            }
        }
    }
}

/**
 * Lightweight staggered fade + gentle vertical slide entrance for list rows.
 */
@Composable
fun DraAnimatedRowEnter(
    index: Int,
    content: @Composable () -> Unit
) {
    val alpha = remember { Animatable(0f) }
    val slideDp = remember { Animatable(12f) }
    val density = LocalDensity.current.density

    LaunchedEffect(Unit) {
        val staggerMs = (index.coerceIn(0, 8) * 32L)
        if (staggerMs > 0L) delay(staggerMs)
        launch { alpha.animateTo(1f, tween(220, easing = FastOutSlowInEasing)) }
        launch { slideDp.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 400f)) }
    }

    Box(
        modifier = Modifier.graphicsLayer {
            this.alpha = alpha.value
            translationY = slideDp.value * density
        }
    ) {
        content()
    }
}

/**
 * Calm, compact Porcelain & Obsidian pill toggle replacing oversized default Material3 Switch.
 */
@Composable
fun DraSoftSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val skin = LocalSkin.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) skin.btn else skin.hair2.copy(alpha = if (skin.dark) 0.58f else 0.72f),
        animationSpec = tween(180),
        label = "soft_sw_track"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = DraMotionSpec.tabSpring,
        label = "soft_sw_thumb"
    )
    Box(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .width(44.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(trackColor)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(
                    elevation = if (skin.dark) 2.dp else 3.dp,
                    shape = CircleShape,
                    ambientColor = skin.shadowTint,
                    spotColor = skin.shadowTint
                )
                .clip(CircleShape)
                .background(if (checked) skin.on else if (skin.dark) Color(0xFFE5E9F0) else Color.White)
        )
    }
}

/**
 * Drop-in full-bleed cutout-safe replacement for Material3 AlertDialog.
 * Eliminates ColorOS/Android 17 dark dialog backdrops, 141px cutout offset, and hard-cut pops.
 */
@Composable
fun DraAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    shape: RoundedCornerShape = RoundedCornerShape(26.dp),
    containerColor: Color? = null,
    titleContentColor: Color? = null,
    textContentColor: Color? = null,
    properties: DialogProperties = DialogProperties()
) {
    val skin = LocalSkin.current
    val transitionState = remember { MutableTransitionState(false) }
    LaunchedEffect(Unit) { transitionState.targetState = true }
    val screenMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.86f
    val bgColor = containerColor ?: skin.surfaceSolid
    val resolvedBg = if (bgColor == skin.sheetBg) skin.surfaceSolid else bgColor

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let(::configureFullBleedDialogWindow)
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visibleState = transitionState,
                enter = fadeIn(DraMotionSpec.scrimFadeIn),
                exit = fadeOut(DraMotionSpec.scrimFadeOut)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(skin.scrim)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { if (properties.dismissOnClickOutside) onDismissRequest() }
                        )
                )
            }

            AnimatedVisibility(
                visibleState = transitionState,
                modifier = Modifier
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(vertical = 12.dp)
                    .imePadding(),
                enter = scaleIn(
                    animationSpec = DraMotionSpec.dialogSpring,
                    initialScale = 0.93f
                ) + fadeIn(tween(180, easing = FastOutSlowInEasing)),
                exit = scaleOut(
                    animationSpec = tween(140, easing = FastOutSlowInEasing),
                    targetScale = 0.93f
                ) + fadeOut(tween(140, easing = FastOutSlowInEasing))
            ) {
                val rim = Brush.verticalGradient(listOf(skin.glassRimTop, skin.glassRimBottom))
                Surface(
                    modifier = modifier
                        .fillMaxWidth(0.92f)
                        .heightIn(max = screenMaxHeight)
                        .shadow(
                            elevation = if (skin.dark) 18.dp else 12.dp,
                            shape = shape,
                            ambientColor = skin.shadowTint,
                            spotColor = skin.shadowTint
                        ),
                    shape = shape,
                    color = resolvedBg,
                    border = BorderStroke(0.95.dp, rim)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (title != null) {
                            CompositionLocalProvider(LocalContentColor provides (titleContentColor ?: skin.ink)) {
                                title()
                            }
                        }
                        if (text != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f, fill = false)
                                    .verticalScroll(rememberScrollState())
                            ) {
                                CompositionLocalProvider(LocalContentColor provides (textContentColor ?: skin.sub)) {
                                    text()
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            dismissButton?.invoke()
                            confirmButton()
                        }
                    }
                }
            }
        }
    }
}
