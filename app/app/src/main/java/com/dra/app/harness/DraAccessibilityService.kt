package com.dra.app.harness

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

data class UiNodeSnap(
    val index: Int,
    val text: String,
    val desc: String,
    val hint: String,
    val viewId: String,
    val cls: String,
    val pkg: String,
    val bounds: IntArray, // [l, t, r, b]
    val clickable: Boolean,
    val scrollable: Boolean,
    val editable: Boolean,
    val focused: Boolean,
    val checked: Boolean,
    val windowKind: String = "app",
    val windowId: Int = -1,
    val treePath: String = "",
    val windowState: String = "normal" // "normal" | "freeform" | "mini"
) {
    val cx: Int get() = (bounds[0] + bounds[2]) / 2
    val cy: Int get() = (bounds[1] + bounds[3]) / 2
    val label: String get() = text.ifBlank { desc }.ifBlank { hint }
}

data class NodeActionResult(
    val ok: Boolean,
    val viaAction: Boolean,
    val label: String,
    val cx: Int,
    val cy: Int,
    val reason: String = ""
)

/**
 * Native Android AccessibilityService giving Drawork real-time multi-window UI tree inspection,
 * native semantic node clicking (`ACTION_CLICK` / ancestor traversal / `ACTION_SET_TEXT` / `ACTION_SCROLL_*`),
 * and OEM small-window detection + Recents freeform assist.
 */
class DraAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastSnaps: List<UiNodeSnap> = emptyList()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
        runCatching { onConnectionChanged?.invoke() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (instanceRef.get() !== this) {
            instanceRef = WeakReference(this)
            runCatching { onConnectionChanged?.invoke() }
        }
        event?.packageName?.toString()?.takeIf { it.isNotBlank() }?.let { lastPkg = it }
    }

    override fun onInterrupt() {}

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        // Keep accessibility binding untouched when user swipes the main app from recents.
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instanceRef.clear()
        runCatching { onConnectionChanged?.invoke() }
        return false
    }

    override fun onDestroy() {
        instanceRef.clear()
        runCatching { onConnectionChanged?.invoke() }
        super.onDestroy()
    }

    private data class WindowRootInfo(
        val root: AccessibilityNodeInfo,
        val kind: String, // "freeform" | "app" | "ime" | "system"
        val state: String, // "normal" | "freeform" | "mini"
        val pkg: String,
        val windowId: Int,
        val isActive: Boolean,
        val bounds: Rect,
        val area: Long
    )

    fun activePackage(): String {
        val pinned = pinnedTargetPkg.takeIf { it.isNotBlank() && hasWindowForPackage(it) }
        if (pinned != null) return pinned
        return foregroundPackageForGuard()
    }

    /**
     * 安全护栏专用：始终返回当前真实聚焦/顶层系统窗口包名，绝不因 pinnedTargetPkg 忽略前台弹窗（如安装器/系统设置/权限框）。
     */
    fun foregroundPackageForGuard(): String {
        val root = runCatching { rootInActiveWindow }.getOrNull()
        val activePkg = try {
            root?.packageName?.toString().orEmpty()
        } finally {
            @Suppress("DEPRECATION")
            runCatching { root?.recycle() }
        }
        if (activePkg.isNotBlank()) return activePkg
        return lastPkg
    }

    private fun hasWindowForPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        return runCatching {
            windows?.any { w ->
                val r = w.root ?: return@any false
                val p = r.packageName?.toString().orEmpty()
                @Suppress("DEPRECATION")
                runCatching { r.recycle() }
                p.equals(pkg, ignoreCase = true)
            } == true
        }.getOrDefault(false)
    }

    fun describeWindowsSummary(preferPkg: String = pinnedTargetPkg): String {
        val roots = collectRootInfos(preferPkg)
        if (roots.isEmpty()) return "windows=0"
        return try {
            roots.joinToString("; ") { w ->
                "${w.pkg}[${w.kind}/${w.state},id=${w.windowId},${w.bounds.width()}x${w.bounds.height()}${if (w.isActive) ",active" else ""}]"
            }
        } finally {
            releaseRootInfos(roots)
        }
    }

    private fun collectRootInfos(preferPkg: String = pinnedTargetPkg): List<WindowRootInfo> {
        val entries = ArrayList<WindowRootInfo>()
        val seenIds = HashSet<Int>()
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(720)
        val sh = dm.heightPixels.coerceAtLeast(1280)

        runCatching {
            val winList = windows
            if (!winList.isNullOrEmpty()) {
                for (w in winList) {
                    val t = w.type
                    if (t == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                    val root = w.root ?: continue
                    val pkg = root.packageName?.toString().orEmpty()
                    val bounds = Rect()
                    w.getBoundsInScreen(bounds)
                    if (pkg == "com.android.systemui" && t == AccessibilityWindowInfo.TYPE_SYSTEM) {
                        if (bounds.height() < sh / 4 && bounds.width() >= sw - 20) {
                            @Suppress("DEPRECATION")
                            runCatching { root.recycle() }
                            continue
                        }
                    }
                    val isSmallWindow = t == AccessibilityWindowInfo.TYPE_APPLICATION &&
                        bounds.width() > 32 && bounds.height() > 32 &&
                        (bounds.width() < (sw * 0.96f).toInt() || bounds.height() < (sh * 0.88f).toInt() ||
                            bounds.left > 16 || (bounds.top > 120 && bounds.bottom < sh - 120))
                    val isMiniSuspended = isSmallWindow && (
                        bounds.width() < (sw * 0.28f).toInt() || bounds.height() < (sh * 0.18f).toInt()
                    )
                    val kind = when {
                        isSmallWindow -> "freeform"
                        t == AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "ime"
                        t == AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
                        else -> "app"
                    }
                    val state = when {
                        isMiniSuspended -> "mini"
                        isSmallWindow -> "freeform"
                        else -> "normal"
                    }
                    val area = bounds.width().toLong().coerceAtLeast(1) * bounds.height().toLong().coerceAtLeast(1)
                    val hash = System.identityHashCode(root)
                    if (seenIds.add(hash)) {
                        entries.add(WindowRootInfo(root, kind, state, pkg, w.id, w.isActive, bounds, area))
                    } else {
                        @Suppress("DEPRECATION")
                        runCatching { root.recycle() }
                    }
                }
            }
        }

        val active = rootInActiveWindow
        if (active != null) {
            val activePkg = active.packageName?.toString().orEmpty()
            val alreadyHasPkg = entries.any { it.pkg == activePkg }
            if (!alreadyHasPkg) {
                entries.add(
                    WindowRootInfo(
                        active,
                        "app",
                        "normal",
                        activePkg,
                        active.windowId,
                        true,
                        Rect(0, 0, sw, sh),
                        sw.toLong() * sh.toLong()
                    )
                )
            } else {
                @Suppress("DEPRECATION")
                runCatching { active.recycle() }
            }
        }

        // If any external freeform or pinned third-party app window is present, drop Drawork's own background
        // full-screen window so stale Drawork controls never steal clicks behind a floating small window.
        val hasExternalInteractive = entries.any {
            it.pkg != packageName && (it.kind == "freeform" || it.kind == "app")
        }
        val kept = ArrayList<WindowRootInfo>(entries.size)
        for (e in entries) {
            if (hasExternalInteractive && e.pkg == packageName && e.kind == "app") {
                @Suppress("DEPRECATION")
                runCatching { e.root.recycle() }
            } else {
                kept.add(e)
            }
        }

        val targetPkgClean = preferPkg.trim()
        fun priorityOf(e: WindowRootInfo): Int = when {
            targetPkgClean.isNotBlank() && e.pkg.equals(targetPkgClean, true) && e.kind == "freeform" -> 0
            targetPkgClean.isNotBlank() && e.pkg.equals(targetPkgClean, true) -> 1
            e.kind == "freeform" && e.pkg != packageName -> 2
            e.kind == "freeform" && e.pkg == packageName -> 3
            e.kind == "app" && e.pkg != packageName -> 4
            e.kind == "app" && e.pkg == packageName -> 5
            e.kind == "ime" -> 6
            else -> 7
        }

        kept.sortWith(
            compareBy<WindowRootInfo> { priorityOf(it) }
                .thenByDescending { it.isActive }
                .thenBy { it.area }
        )
        return kept
    }

    private fun releaseRootInfos(roots: List<WindowRootInfo>) {
        for (r in roots) {
            @Suppress("DEPRECATION")
            runCatching { r.root.recycle() }
        }
    }

    private fun isCoordinateGestureSafe(win: WindowRootInfo?, allRoots: List<WindowRootInfo>): Boolean {
        if (win == null) return false
        if (win.state == "mini") return false
        // If user switched to another active fullscreen app while our target freeform window is unfocused,
        // coordinate gestures risk stealing focus or mis-tapping the user's current foreground app.
        val otherActiveApp = allRoots.any { it.windowId != win.windowId && it.isActive && it.kind == "app" }
        if (otherActiveApp && !win.isActive) return false
        val dm = resources.displayMetrics
        val minW = (dm.widthPixels * 0.28f).toInt().coerceAtLeast(180)
        val minH = (dm.heightPixels * 0.18f).toInt().coerceAtLeast(220)
        return win.bounds.width() >= minW && win.bounds.height() >= minH
    }

    fun dumpNodes(maxNodes: Int = 95, preferPkg: String = pinnedTargetPkg): List<UiNodeSnap> {
        val roots = collectRootInfos(preferPkg)
        if (roots.isEmpty()) return emptyList()
        val out = ArrayList<UiNodeSnap>(maxNodes)
        try {
            for (win in roots) {
                if (out.size >= maxNodes) break
                traverse(win.root, win, "0", out, depth = 0, maxDepth = 20, maxNodes = maxNodes)
            }
            lastSnaps = out.toList()
            return out
        } finally {
            releaseRootInfos(roots)
        }
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        win: WindowRootInfo,
        treePath: String,
        out: MutableList<UiNodeSnap>,
        depth: Int,
        maxDepth: Int,
        maxNodes: Int
    ) {
        if (node == null || depth > maxDepth || out.size >= maxNodes) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        val txt = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim().orEmpty() else ""
        val vid = node.viewIdResourceName?.substringAfterLast('/')?.orEmpty().orEmpty()
        val isUseful = node.isClickable || node.isLongClickable || node.isEditable || node.isScrollable ||
            txt.isNotEmpty() || desc.isNotEmpty() || hint.isNotEmpty()
        // In semantic tree mode, even shrunk freeform windows may report tiny bounds; keep useful semantic nodes!
        val hasBoundsOrSemantic = (rect.width() > 2 && rect.height() > 2) ||
            (win.kind == "freeform" && (txt.isNotEmpty() || desc.isNotEmpty() || vid.isNotEmpty()))
        if (isUseful && hasBoundsOrSemantic) {
            out.add(
                UiNodeSnap(
                    index = out.size,
                    text = txt.take(120),
                    desc = desc.take(120),
                    hint = hint.take(80),
                    viewId = vid.take(60),
                    cls = node.className?.toString()?.substringAfterLast('.').orEmpty(),
                    pkg = node.packageName?.toString().orEmpty().ifBlank { win.pkg },
                    bounds = intArrayOf(rect.left, rect.top, rect.right, rect.bottom),
                    clickable = node.isClickable || node.isLongClickable,
                    scrollable = node.isScrollable,
                    editable = node.isEditable,
                    focused = node.isFocused,
                    checked = node.isChecked,
                    windowKind = win.kind,
                    windowId = win.windowId,
                    treePath = treePath,
                    windowState = win.state
                )
            )
        }
        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= maxNodes) break
            val ch = node.getChild(i) ?: continue
            try {
                traverse(ch, win, "$treePath.$i", out, depth + 1, maxDepth, maxNodes)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { ch.recycle() }
            }
        }
    }

    /**
     * Pure semantic Accessibility-node-first click: resolves target by `#index` (via windowId + treePath + viewId/label,
     * completely independent of resized/moved bounds), exact text/desc/viewId, or substring across windows.
     * Invokes `ACTION_CLICK` / `ACTION_LONG_CLICK` directly on the node hierarchy so it works even on resized or
     * unfocused freeform small windows. Refuses coordinate gesture fallback when the small window is shrunk/mini or
     * unfocused to prevent hijacking the user's foreground app.
     */
    fun clickNodeByQuery(query: String, longClick: Boolean = false, preferPkg: String = pinnedTargetPkg): NodeActionResult {
        val q = query.trim()
        if (q.isBlank()) return NodeActionResult(false, false, "", 0, 0, "Empty target")

        val idxMatch = Regex("^(?:#|node:)(\\d+)$", RegexOption.IGNORE_CASE).matchEntire(q)
        if (idxMatch != null) {
            val idx = idxMatch.groupValues[1].toIntOrNull()
            val snaps = lastSnaps.ifEmpty { dumpNodes(95, preferPkg) }
            val snap = idx?.let { snaps.getOrNull(it) }
            if (snap != null) {
                val exactRes = clickSnapSemanticFirst(snap, longClick, "#$idx")
                if (exactRes.ok || exactRes.reason.contains("迷你") || exactRes.reason.contains("禁止坐标")) {
                    return exactRes
                }
                val res = clickAtScreenPointSemanticFirst(
                    snap.cx,
                    snap.cy,
                    longClick,
                    snap.label.ifBlank { "#$idx" },
                    preferWindowKind = snap.windowKind,
                    preferPkg = snap.pkg
                )
                if (res.ok) return res
            }
        }

        val roots = collectRootInfos(preferPkg)
        if (roots.isEmpty()) return NodeActionResult(false, false, q, 0, 0, "No active accessibility window")
        try {
            var bestNode: AccessibilityNodeInfo? = null
            var bestWin: WindowRootInfo? = null
            var bestScore = -1
            for (win in roots) {
                val pkgBonus = if (preferPkg.isNotBlank() && win.pkg.equals(preferPkg, true)) 25 else 0
                findBestMatchingNode(win.root, q, depth = 0, maxDepth = 20) { node, score ->
                    val total = score + pkgBonus
                    if (total > bestScore) {
                        @Suppress("DEPRECATION")
                        bestNode?.let { runCatching { it.recycle() } }
                        bestNode = node
                        bestWin = win
                        bestScore = total
                    } else {
                        @Suppress("DEPRECATION")
                        runCatching { node.recycle() }
                    }
                }
            }
            val matched = bestNode
                ?: return NodeActionResult(false, false, q, 0, 0, "No UI node matched '$q'")
            try {
                val rect = Rect()
                matched.getBoundsInScreen(rect)
                val cx = rect.centerX().coerceAtLeast(1)
                val cy = rect.centerY().coerceAtLeast(1)
                val label = matched.text?.toString()?.takeIf { it.isNotBlank() }
                    ?: matched.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                    ?: matched.viewIdResourceName?.substringAfterLast('/')
                    ?: q

                if (performSemanticClickWithAncestors(matched, longClick)) {
                    return NodeActionResult(true, true, label, cx, cy)
                }
                if (!isCoordinateGestureSafe(bestWin, roots)) {
                    return NodeActionResult(
                        false,
                        false,
                        label,
                        cx,
                        cy,
                        "控件拒绝语义 ACTION_CLICK，且目标小窗处于迷你挂起/非焦点态，已禁止坐标盲点避免误触当前前台应用。请改用内置无头浏览器/API/DeepLink，或展开该小窗后重试。"
                    )
                }
                val gestureOk = tap(cx.toFloat(), cy.toFloat(), if (longClick) 650L else 60L)
                return NodeActionResult(gestureOk, false, label, cx, cy, if (gestureOk) "" else "Gesture tap cancelled")
            } finally {
                @Suppress("DEPRECATION")
                runCatching { matched.recycle() }
            }
        } finally {
            releaseRootInfos(roots)
        }
    }

    private fun clickSnapSemanticFirst(
        snap: UiNodeSnap,
        longClick: Boolean,
        fallbackLabel: String
    ): NodeActionResult {
        val roots = collectRootInfos(snap.pkg.ifBlank { pinnedTargetPkg })
        if (roots.isEmpty()) return NodeActionResult(false, false, fallbackLabel, snap.cx, snap.cy, "No roots")
        val orderedRoots = roots.sortedByDescending { win ->
            (if (win.windowId == snap.windowId && snap.windowId >= 0) 8 else 0) +
                (if (win.pkg == snap.pkg && snap.pkg.isNotBlank()) 4 else 0) +
                (if (win.kind == snap.windowKind) 2 else 0)
        }
        var bestNode: AccessibilityNodeInfo? = null
        var bestWin: WindowRootInfo? = null
        try {
            // 1. Resolve by live treePath (immune to window resize, shrink, or drag!)
            if (snap.treePath.isNotBlank()) {
                for (win in orderedRoots) {
                    val candidate = resolveNodeByTreePath(win.root, snap.treePath)
                    if (candidate != null) {
                        val cVid = candidate.viewIdResourceName?.substringAfterLast('/').orEmpty()
                        val cLbl = candidate.text?.toString()?.trim().orEmpty()
                            .ifBlank { candidate.contentDescription?.toString()?.trim().orEmpty() }
                        val semOk = (snap.viewId.isNotBlank() && cVid == snap.viewId) ||
                            (snap.label.isNotBlank() && cLbl == snap.label) ||
                            (snap.viewId.isBlank() && snap.label.isBlank())
                        if (semOk) {
                            bestNode = candidate
                            bestWin = win
                            break
                        } else {
                            @Suppress("DEPRECATION")
                            runCatching { candidate.recycle() }
                        }
                    }
                }
            }
            // 2. Fallback: match by viewId or exact label within the same package window (still resize-safe!)
            if (bestNode == null && (snap.viewId.isNotBlank() || snap.label.isNotBlank())) {
                val query = snap.label.ifBlank { snap.viewId }
                var bestSc = -1
                for (win in orderedRoots) {
                    if (snap.pkg.isNotBlank() && !win.pkg.equals(snap.pkg, true)) continue
                    findBestMatchingNode(win.root, query, 0, 20) { node, sc ->
                        val vidBoost = if (snap.viewId.isNotBlank() && node.viewIdResourceName?.endsWith("/${snap.viewId}") == true) 40 else 0
                        val total = sc + vidBoost
                        if (total > bestSc) {
                            @Suppress("DEPRECATION")
                            bestNode?.let { runCatching { it.recycle() } }
                            bestNode = node
                            bestWin = win
                            bestSc = total
                        } else {
                            @Suppress("DEPRECATION")
                            runCatching { node.recycle() }
                        }
                    }
                    if (bestNode != null) break
                }
            }
            // 3. Last resort: exact bounds match
            if (bestNode == null) {
                for (win in orderedRoots) {
                    val hit = findNodeByExactBounds(win.root, snap.bounds, snap.pkg, 0, 20)
                    if (hit != null) {
                        bestNode = hit
                        bestWin = win
                        break
                    }
                }
            }

            val matched = bestNode ?: return NodeActionResult(false, false, fallbackLabel, snap.cx, snap.cy, "节点已变更，请重新检查窗口")
            val r = Rect()
            matched.getBoundsInScreen(r)
            val cx = r.centerX().coerceAtLeast(1)
            val cy = r.centerY().coerceAtLeast(1)
            val lbl = matched.text?.toString()?.takeIf { it.isNotBlank() }
                ?: matched.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                ?: snap.label.ifBlank { fallbackLabel }
            if (performSemanticClickWithAncestors(matched, longClick)) {
                return NodeActionResult(true, true, lbl, cx, cy)
            }
            if (!isCoordinateGestureSafe(bestWin, roots)) {
                return NodeActionResult(
                    false,
                    false,
                    lbl,
                    cx,
                    cy,
                    "控件拒绝语义 ACTION_CLICK，且目标小窗当前处于迷你挂起/非焦点态，已禁止坐标点击防止干扰前台操作。"
                )
            }
            val gestureOk = tap(cx.toFloat(), cy.toFloat(), if (longClick) 650L else 60L)
            return NodeActionResult(gestureOk, false, lbl, cx, cy, if (gestureOk) "" else "Gesture tap cancelled")
        } finally {
            @Suppress("DEPRECATION")
            bestNode?.let { runCatching { it.recycle() } }
            releaseRootInfos(roots)
        }
    }

    private fun resolveNodeByTreePath(root: AccessibilityNodeInfo, treePath: String): AccessibilityNodeInfo? {
        val parts = treePath.split('.')
        if (parts.isEmpty() || parts[0] != "0") return null
        var cur: AccessibilityNodeInfo = AccessibilityNodeInfo.obtain(root)
        for (i in 1 until parts.size) {
            val idx = parts[i].toIntOrNull()
            if (idx == null || idx < 0 || idx >= cur.childCount) {
                @Suppress("DEPRECATION")
                runCatching { cur.recycle() }
                return null
            }
            val next = cur.getChild(idx)
            @Suppress("DEPRECATION")
            runCatching { cur.recycle() }
            if (next == null) return null
            cur = next
        }
        return cur
    }

    private fun findNodeByExactBounds(
        node: AccessibilityNodeInfo?,
        targetBounds: IntArray,
        targetPkg: String,
        depth: Int,
        maxDepth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > maxDepth) return null
        val r = Rect()
        node.getBoundsInScreen(r)
        val pkgOk = targetPkg.isBlank() || node.packageName?.toString().orEmpty() == targetPkg
        if (pkgOk &&
            kotlin.math.abs(r.left - targetBounds[0]) <= 8 &&
            kotlin.math.abs(r.top - targetBounds[1]) <= 8 &&
            kotlin.math.abs(r.right - targetBounds[2]) <= 8 &&
            kotlin.math.abs(r.bottom - targetBounds[3]) <= 8
        ) {
            return AccessibilityNodeInfo.obtain(node)
        }
        for (i in 0 until node.childCount) {
            val ch = node.getChild(i) ?: continue
            val hit = try {
                findNodeByExactBounds(ch, targetBounds, targetPkg, depth + 1, maxDepth)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { ch.recycle() }
            }
            if (hit != null) return hit
        }
        return null
    }

    fun clickAtScreenPointSemanticFirst(
        x: Int,
        y: Int,
        longClick: Boolean = false,
        labelHint: String = "",
        preferWindowKind: String = "",
        preferPkg: String = ""
    ): NodeActionResult {
        val roots = collectRootInfos(preferPkg.ifBlank { pinnedTargetPkg })
        val orderedRoots = if (preferPkg.isNotBlank() || preferWindowKind.isNotBlank()) {
            roots.sortedByDescending { win ->
                (if (win.pkg == preferPkg && preferPkg.isNotBlank()) 4 else 0) +
                    (if (win.kind == preferWindowKind && preferWindowKind.isNotBlank()) 2 else 0)
            }
        } else roots
        var best: AccessibilityNodeInfo? = null
        var bestWin: WindowRootInfo? = null
        var bestArea = Long.MAX_VALUE
        try {
            for (win in orderedRoots) {
                findSmallestNodeContaining(win.root, x, y, depth = 0, maxDepth = 20) { node, area ->
                    if (area < bestArea) {
                        @Suppress("DEPRECATION")
                        best?.let { runCatching { it.recycle() } }
                        best = node
                        bestWin = win
                        bestArea = area
                    } else {
                        @Suppress("DEPRECATION")
                        runCatching { node.recycle() }
                    }
                }
                if (best != null && (preferPkg.isNotBlank() || preferWindowKind.isNotBlank())) break
            }
            val hit = best
            if (hit != null) {
                try {
                    if (performSemanticClickWithAncestors(hit, longClick)) {
                        val lbl = hit.text?.toString()?.takeIf { it.isNotBlank() }
                            ?: hit.contentDescription?.toString()?.takeIf { it.isNotBlank() }
                            ?: labelHint.ifBlank { "($x,$y)" }
                        return NodeActionResult(true, true, lbl, x, y)
                    }
                } finally {
                    @Suppress("DEPRECATION")
                    runCatching { hit.recycle() }
                }
            }
            if (!isCoordinateGestureSafe(bestWin ?: orderedRoots.firstOrNull(), roots)) {
                return NodeActionResult(
                    false,
                    false,
                    labelHint.ifBlank { "($x,$y)" },
                    x,
                    y,
                    "目标窗口处于迷你/非焦点态，已拦截坐标点击。请使用语义元素文本/viewId 或切换无头网页/API 方案。"
                )
            }
        } finally {
            releaseRootInfos(roots)
        }
        val ok = tap(x.toFloat(), y.toFloat(), if (longClick) 650L else 60L)
        return NodeActionResult(ok, false, labelHint.ifBlank { "($x,$y)" }, x, y, if (ok) "" else "Gesture tap cancelled")
    }

    private fun performSemanticClickWithAncestors(node: AccessibilityNodeInfo, longClick: Boolean): Boolean {
        val action = if (longClick) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
        val clickableCheck: (AccessibilityNodeInfo) -> Boolean = if (longClick) {
            { it.isLongClickable }
        } else {
            { it.isClickable }
        }
        if (clickableCheck(node) && node.performAction(action)) return true
        var cur: AccessibilityNodeInfo? = node.parent
        var hops = 0
        while (cur != null && hops < 6) {
            val next = cur.parent
            val ok = clickableCheck(cur) && cur.performAction(action)
            @Suppress("DEPRECATION")
            runCatching { cur.recycle() }
            if (ok) {
                @Suppress("DEPRECATION")
                next?.let { runCatching { it.recycle() } }
                return true
            }
            cur = next
            hops++
        }
        @Suppress("DEPRECATION")
        cur?.let { runCatching { it.recycle() } }
        return false
    }

    private fun findBestMatchingNode(
        node: AccessibilityNodeInfo?,
        query: String,
        depth: Int,
        maxDepth: Int,
        onCandidate: (AccessibilityNodeInfo, Int) -> Unit
    ) {
        if (node == null || depth > maxDepth) return
        val txt = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim().orEmpty() else ""
        val vid = node.viewIdResourceName?.substringAfterLast('/').orEmpty()
        var score = -1
        when {
            txt.equals(query, ignoreCase = true) || desc.equals(query, ignoreCase = true) -> score = 100
            vid.equals(query, ignoreCase = true) -> score = 90
            txt.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true) -> score = 70
            hint.contains(query, ignoreCase = true) -> score = 60
            vid.contains(query, ignoreCase = true) -> score = 50
        }
        if (score >= 0) {
            if (node.isClickable || node.isEditable) score += 15
            val r = Rect()
            node.getBoundsInScreen(r)
            if (r.width() > 2 && r.height() > 2) {
                val copy = AccessibilityNodeInfo.obtain(node)
                onCandidate(copy, score)
            }
        }
        for (i in 0 until node.childCount) {
            val ch = node.getChild(i) ?: continue
            try {
                findBestMatchingNode(ch, query, depth + 1, maxDepth, onCandidate)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { ch.recycle() }
            }
        }
    }

    private fun findSmallestNodeContaining(
        node: AccessibilityNodeInfo?,
        x: Int,
        y: Int,
        depth: Int,
        maxDepth: Int,
        onCandidate: (AccessibilityNodeInfo, Long) -> Unit
    ) {
        if (node == null || depth > maxDepth) return
        val r = Rect()
        node.getBoundsInScreen(r)
        if (!r.contains(x, y)) return
        if (node.isClickable || node.isLongClickable) {
            val area = r.width().toLong().coerceAtLeast(1) * r.height().toLong().coerceAtLeast(1)
            onCandidate(AccessibilityNodeInfo.obtain(node), area)
        }
        for (i in 0 until node.childCount) {
            val ch = node.getChild(i) ?: continue
            try {
                findSmallestNodeContaining(ch, x, y, depth + 1, maxDepth, onCandidate)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { ch.recycle() }
            }
        }
    }

    fun scrollNodeByDirection(direction: String, preferPkg: String = pinnedTargetPkg): Boolean {
        val dir = direction.trim().lowercase()
        val action = when (dir) {
            "down", "forward", "next" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            "up", "backward", "prev" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> return false
        }
        val roots = collectRootInfos(preferPkg)
        if (roots.isEmpty()) return false
        try {
            for (win in roots) {
                if (performScrollOnFirstScrollable(win.root, action, 0, 18)) return true
            }
            return false
        } finally {
            releaseRootInfos(roots)
        }
    }

    private fun performScrollOnFirstScrollable(
        node: AccessibilityNodeInfo?,
        action: Int,
        depth: Int,
        maxDepth: Int
    ): Boolean {
        if (node == null || depth > maxDepth) return false
        if (node.isScrollable && node.performAction(action)) return true
        for (i in 0 until node.childCount) {
            val ch = node.getChild(i) ?: continue
            val ok = try {
                performScrollOnFirstScrollable(ch, action, depth + 1, maxDepth)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { ch.recycle() }
            }
            if (ok) return true
        }
        return false
    }

    fun tap(x: Float, y: Float, holdMs: Long = 60L): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, holdMs.coerceIn(30L, 1800L))
        return dispatchSync(GestureDescription.Builder().addStroke(stroke).build())
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 320L): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 2500L))
        return dispatchSync(GestureDescription.Builder().addStroke(stroke).build())
    }

    private fun dispatchSync(gesture: GestureDescription): Boolean {
        val latch = CountDownLatch(1)
        val ok = java.util.concurrent.atomic.AtomicBoolean(false)
        val started = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                ok.set(true)
                latch.countDown()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                ok.set(false)
                latch.countDown()
            }
        }, null)
        if (!started) return false
        runCatching { latch.await(3000L, TimeUnit.MILLISECONDS) }
        return ok.get()
    }

    fun setText(text: String, matchLabel: String = "", preferPkg: String = pinnedTargetPkg): Boolean {
        val roots = collectRootInfos(preferPkg)
        if (roots.isEmpty()) return false
        try {
            val cleanMatch = matchLabel.trim()
            for (win in roots) {
                val target = findEditableNode(win.root, cleanMatch) ?: continue
                return try {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                    }
                    target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                    target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                } finally {
                    @Suppress("DEPRECATION")
                    runCatching { target.recycle() }
                }
            }
            return false
        } finally {
            releaseRootInfos(roots)
        }
    }

    private fun findEditableNode(
        node: AccessibilityNodeInfo?,
        matchLabel: String,
        depth: Int = 0,
        maxDepth: Int = 20
    ): AccessibilityNodeInfo? {
        if (node == null || depth > maxDepth) return null
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString().orEmpty() else ""
        if (node.isEditable && (matchLabel.isEmpty() ||
                node.text?.toString()?.contains(matchLabel, true) == true ||
                hint.contains(matchLabel, true) ||
                node.contentDescription?.toString()?.contains(matchLabel, true) == true ||
                node.viewIdResourceName?.contains(matchLabel, true) == true ||
                node.isFocused)
        ) {
            return AccessibilityNodeInfo.obtain(node)
        }
        for (i in 0 until node.childCount) {
            val ch = node.getChild(i) ?: continue
            val hit = try {
                findEditableNode(ch, matchLabel, depth + 1, maxDepth)
            } finally {
                @Suppress("DEPRECATION")
                runCatching { ch.recycle() }
            }
            if (hit != null) return hit
        }
        return null
    }

    /**
     * Checks whether the target package currently has an active application window narrower or shorter
     * than full screen (i.e. genuine OEM freeform / floating small window).
     */
    fun isAppWindowSmallFreeform(pkg: String): Boolean {
        val dm = resources.displayMetrics
        val sw = dm.widthPixels.coerceAtLeast(720)
        val sh = dm.heightPixels.coerceAtLeast(1280)
        return runCatching {
            windows?.any { w ->
                val r = w.root ?: return@any false
                val wPkg = r.packageName?.toString().orEmpty()
                @Suppress("DEPRECATION")
                runCatching { r.recycle() }
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
                if (pkg.isNotBlank() && !wPkg.equals(pkg, ignoreCase = true)) return@any false
                val b = Rect()
                w.getBoundsInScreen(b)
                b.width() > 100 && b.height() > 100 &&
                    (b.width() < (sw * 0.92f).toInt() || b.height() < (sh * 0.85f).toInt())
            } == true
        }.getOrDefault(false)
    }

    /**
     * When OEM ROMs (MIUI / HyperOS / ColorOS / OriginOS / MagicOS / OneUI) strip third-party
     * `windowingMode = 5` and launch an app fullscreen, uses system Recents small-window entry
     * if available to convert the newly launched task into an OS floating window.
     */
    fun tryTriggerRecentsFreeformViaAccessibility(appLabel: String, pkg: String): Boolean {
        if (!performGlobalAction(GLOBAL_ACTION_RECENTS)) return false
        runCatching { Thread.sleep(560) }
        val smallWinTokens = listOf(
            "小窗应用", "小窗打开", "小窗模式", "小窗", "自由窗口", "悬浮窗", "浮窗",
            "迷你窗", "原子小窗", "弹出视图", "Pop-up view", "Mini window", "Floating window", "Freeform"
        )
        // Pass empty preferPkg so we search the active Recents / Launcher UI rather than the pinned app
        for (tok in smallWinTokens) {
            val hit = clickNodeByQuery(tok, longClick = false, preferPkg = "")
            if (hit.ok) {
                runCatching { Thread.sleep(450) }
                // On MIUI/HyperOS Recents, clicking "小窗应用" opens an app picker drawer
                val afterNodes = dumpNodes(60, preferPkg = "")
                if (afterNodes.any {
                        it.text.contains("选择", true) || it.text.contains("小窗", true) ||
                            it.pkg.contains("launcher", true) || it.pkg.contains("miui.home", true)
                    }
                ) {
                    if (appLabel.isNotBlank()) {
                        val appHit = clickNodeByQuery(appLabel, longClick = false, preferPkg = "")
                        if (appHit.ok) {
                            runCatching { Thread.sleep(480) }
                            return isAppWindowSmallFreeform(pkg)
                        }
                    }
                }
                if (isAppWindowSmallFreeform(pkg)) return true
            }
        }
        // Fallback for HyperOS/MIUI task card: long-press the recent task card to reveal the floating window button
        if (appLabel.isNotBlank()) {
            val lp = clickNodeByQuery(appLabel, longClick = true, preferPkg = "")
            if (lp.ok) {
                runCatching { Thread.sleep(420) }
                for (tok in listOf("小窗", "小窗模式", "自由窗口", "悬浮窗", "Floating window", "Pop-up view")) {
                    val h2 = clickNodeByQuery(tok, longClick = false, preferPkg = "")
                    if (h2.ok) {
                        runCatching { Thread.sleep(480) }
                        if (isAppWindowSmallFreeform(pkg)) return true
                    }
                }
            }
        }
        performGlobalAction(GLOBAL_ACTION_BACK)
        return false
    }

    companion object {
        @Volatile
        private var instanceRef = WeakReference<DraAccessibilityService?>(null)

        @Volatile
        var lastPkg: String = ""
            private set

        @Volatile
        var pinnedTargetPkg: String = ""
            private set

        @Volatile
        var onConnectionChanged: (() -> Unit)? = null

        fun pinTargetPackage(pkg: String) {
            pinnedTargetPkg = pkg.trim()
        }

        fun current(): DraAccessibilityService? = instanceRef.get()
        fun isRunning(): Boolean = instanceRef.get() != null
    }
}
