package com.dra.app.vm

import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap
import com.dra.app.DraApp
import com.dra.app.data.local.AgentSpace
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.CrashGuard
import com.dra.app.data.local.CrashSnapshot
import com.dra.app.data.local.IslandOverlayService
import com.dra.app.data.local.LocalRunService
import com.dra.app.data.local.SessionEntry
import com.dra.app.data.local.SessionStats
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal fun AppState.bindActiveWorkspaceToCurrentDraftSession(wsId: String) {
    val cur = app.sessions.get(currentSessionId)
    val inThread = currentRoute is Route.Thread || backStack.any { it is Route.Thread && it.sessionId == currentSessionId }
    if (cur != null && (cur.messages.isEmpty() || inThread)) {
        app.sessions.update(cur.id) { it.copy(workspaceId = wsId) }
        refreshSessions()
    }
}

fun AppState.onSafTreeSelected(uri: Uri) {
    runCatching {
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        ctx.contentResolver.takePersistableUriPermission(uri, flags)
        val docId = DocumentsContract.getTreeDocumentId(uri)
        val name = docId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Authorized Folder" }
        val bound = app.workspaces.bindSafFolder(uri.toString(), name)
        workspaces = app.workspaces.listWorkspaces()
        activeWorkspace = app.workspaces.activeInfo()
        fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        bindActiveWorkspaceToCurrentDraftSession(bound.id)
        showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Switched to folder: $name" else "已切换并激活目录: $name")
    }.onFailure { showToast("SAF bind failed: ${it.message}") }
}

fun AppState.revokeSafFolder(id: String? = null) {
    app.workspaces.clearSafFolder(id)
    workspaces = app.workspaces.listWorkspaces()
    activeWorkspace = app.workspaces.activeInfo()
    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    bindActiveWorkspaceToCurrentDraftSession(activeWorkspace.id)
}

fun AppState.addLocalWorkspace(name: String) {
    val created = app.workspaces.addLocalWorkspace(name)
    workspaces = app.workspaces.listWorkspaces()
    activeWorkspace = created
    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    bindActiveWorkspaceToCurrentDraftSession(created.id)
    showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Workspace active: ${created.name}" else "已切换工作区: ${created.name}")
}

fun AppState.selectWorkspace(id: String) {
    app.workspaces.setActiveWorkspace(id)
    activeWorkspace = app.workspaces.activeInfo()
    fileChanges = app.workspaces.getChanges(activeWorkspace.id)
    bindActiveWorkspaceToCurrentDraftSession(activeWorkspace.id)
    showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Workspace active: ${activeWorkspace.name}" else "已切换工作区: ${activeWorkspace.name}")
}

// ── Floating Mini Browser / Small Window / Folder Open / Market Import ────
fun AppState.openMiniBrowser(target: String, title: String = "", workspaceId: String = "") {
    val clean = target.trim()
    if (clean.isBlank()) return
    miniBrowserTarget = clean
    miniBrowserWorkspaceId = workspaceId.trim()
    miniBrowserTitle = title.ifBlank {
        if (clean.startsWith("http://") || clean.startsWith("https://")) {
            runCatching { java.net.URI(clean).host.orEmpty() }.getOrDefault("").ifBlank { clean }
        } else {
            clean.substringBefore('#').substringBefore('?').substringAfterLast('/')
        }
    }
    miniBrowserMinimized = false
    miniBrowserOpen = true
    miniBrowserNonce++
}

fun AppState.closeMiniBrowser() {
    miniBrowserOpen = false
    miniBrowserMinimized = false
    miniBrowserInspectMode = false
    miniBrowserWorkspaceId = ""
}

fun AppState.updateMiniBrowserSize(widthFrac: Float, heightDp: Float, preset: String = "custom") {
    val w = widthFrac.coerceIn(0.55f, 1.0f)
    val h = heightDp.coerceIn(240f, 820f)
    miniBrowserWidthFrac = w
    miniBrowserHeightDp = h
    miniBrowserPreset = preset
    uiPrefs.edit()
        .putFloat("mini_w_frac", w)
        .putFloat("mini_h_dp", h)
        .putString("mini_preset", preset)
        .apply()
}

fun AppState.setMiniBrowserSizePreset(preset: String) {
    when (preset) {
        "compact" -> updateMiniBrowserSize(0.76f, 310f, "compact")
        "medium" -> updateMiniBrowserSize(0.94f, 440f, "medium")
        "large" -> updateMiniBrowserSize(0.98f, 600f, "large")
        "full" -> updateMiniBrowserSize(1.0f, 760f, "full")
    }
}

fun AppState.applyMiniBrowserDomEdit(
    targetPath: String,
    tag: String,
    oldText: String,
    newText: String,
    stylePatch: Map<String, String>
) {
    val clean = targetPath.trim()
    if (clean.isBlank() || clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
        showToast(if (isZh()) "当前是远程网页，已实时预览；请通过“让 AI 修改”或下载到本地后再写入源码" else "Remote page previewed live; use AI Edit or download locally to save changes")
        return
    }
    scope.launch {
        val result = withContext(Dispatchers.IO) {
            val rel = clean.removePrefix("file://").let { p ->
                val wsDir = app.workspaces.activeDir().absolutePath
                if (p.startsWith(wsDir)) p.removePrefix(wsDir).trimStart('/') else p
            }
            val node = app.workspaces.nodeFor(rel) ?: app.workspaces.nodeFor(clean)
            val zh = isZh()
            if (node == null || !node.exists() || node.isDir()) return@withContext if (zh) "未找到本地源码文件: $rel" else "Source file not found: $rel"
            val ext = node.nameOf().substringAfterLast('.', "").lowercase()
            if (ext !in setOf("html", "htm", "svg", "xml")) {
                return@withContext if (zh) "仅支持直接写入 HTML/SVG 源码文件 (${node.nameOf()})" else "Direct edit supports HTML/SVG only (${node.nameOf()})"
            }
            val src = node.text() ?: return@withContext if (zh) "无法读取 ${node.nameOf()}" else "Cannot read ${node.nameOf()}"
            val patched = EngineFs.patchHtmlElementSource(src, tag, oldText, newText, stylePatch)
                ?: return@withContext if (zh) "未能精确定位对应标签，建议使用下方“让 AI 修改”" else "Element tag ambiguous; try AI Edit below"
            pushMiniBrowserUndoSnapshot(clean)
            val ok = node.put(patched, append = false)
            if (!ok) return@withContext if (zh) "写入文件失败: ${node.nameOf()}" else "Failed writing ${node.nameOf()}"
            app.workspaces.recordChange(node.label, src, patched)
            "ok"
        }
        if (result == "ok") {
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            showToast(if (isZh()) "已将修改写入工作区源码" else "Saved changes to workspace file")
        } else {
            showToast(result)
        }
    }
}

internal fun AppState.resolveLocalMiniBrowserPath(targetPath: String): String {
    val clean = targetPath.trim()
    if (clean.isBlank() || clean.startsWith("http://", true) || clean.startsWith("https://", true)) return ""
    return clean.removePrefix("file://").let { p ->
        val wsDir = app.workspaces.activeDir().absolutePath
        if (p.startsWith(wsDir)) p.removePrefix(wsDir).trimStart('/') else p.trimStart('/')
    }
}

fun AppState.pushMiniBrowserUndoSnapshot(targetPath: String) {
    val rel = resolveLocalMiniBrowserPath(targetPath)
    if (rel.isBlank()) return
    val node = app.workspaces.nodeFor(rel) ?: app.workspaces.nodeFor(targetPath) ?: return
    if (!node.exists() || node.isDir()) return
    val src = node.text() ?: return
    var changed = false
    synchronized(undoLock) {
        val stack = miniBrowserUndoStacks.getOrPut(rel) { ArrayDeque() }
        if (stack.lastOrNull() != src) {
            stack.addLast(src)
            while (stack.size > 15) stack.removeFirst()
            changed = true
        }
    }
    if (changed) {
        scope.launch { miniBrowserUndoVersion++ }
    }
}

fun AppState.canUndoMiniBrowserEdit(targetPath: String): Boolean {
    val rel = resolveLocalMiniBrowserPath(targetPath)
    return rel.isNotBlank() && synchronized(undoLock) { !miniBrowserUndoStacks[rel].isNullOrEmpty() }
}

fun AppState.undoMiniBrowserEdit(targetPath: String) {
    val rel = resolveLocalMiniBrowserPath(targetPath)
    val prevContent = synchronized(undoLock) {
        val stack = miniBrowserUndoStacks[rel]
        if (rel.isBlank() || stack.isNullOrEmpty()) null else stack.removeLast()
    }
    if (prevContent == null) {
        showToast(if (isZh()) "暂无可撤销的上一版源码" else "No previous edit snapshot to undo")
        return
    }
    miniBrowserUndoVersion++
    scope.launch {
        val ok = withContext(Dispatchers.IO) {
            val node = app.workspaces.nodeFor(rel) ?: return@withContext false
            val before = node.text().orEmpty()
            val written = node.put(prevContent, append = false)
            if (written) app.workspaces.recordChange(node.label, before, prevContent)
            written
        }
        if (ok) {
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
            miniBrowserHotReloadNonce++
            showToast(if (isZh()) "已回退上一版源码并刷新预览" else "Reverted to previous source & refreshed preview")
        } else {
            showToast(if (isZh()) "撤销写入失败" else "Undo failed")
        }
    }
}

fun AppState.sendMiniBrowserAiInstruction(
    target: String,
    selector: String,
    selectedText: String,
    htmlSnippet: String,
    instruction: String
): String {
    val cleanInst = instruction.trim()
    val resolvedSid = currentSessionId.ifBlank { sessions.firstOrNull()?.id.orEmpty() }
    if (cleanInst.isBlank() || resolvedSid.isBlank()) {
        showToast(if (isZh()) "请先打开或新建一个会话后再发送修改指令" else "Open or create a session first")
        return resolvedSid
    }
    currentSessionId = resolvedSid
    val effectiveTarget = target.ifBlank { miniBrowserTarget }
    // Snapshot current file content before AI edits so user can one-tap undo inside the mini-browser
    pushMiniBrowserUndoSnapshot(effectiveTarget)
    miniBrowserLiveSessionId = resolvedSid
    miniBrowserLiveEditActive = true
    miniBrowserHighlightSelector = selector.substringBefore(" · ").trim()

    val zh = isZh()
    val ctxSnippet = buildString {
        append(if (zh) "[小窗选区原地实时修改]\n" else "[Mini-Browser Selection In-Place Edit]\n")
        append(if (zh) "- 目标文件/页面: " else "- Target: ").append(effectiveTarget).append('\n')
        if (selector.isNotBlank()) append(if (zh) "- 精准选区/CSS选择器: `" else "- Selector: `").append(selector).append("`\n")
        if (selectedText.isNotBlank()) append(if (zh) "- 选中内容:\n```\n" else "- Selected text:\n```\n").append(selectedText.take(600)).append("\n```\n")
        if (htmlSnippet.isNotBlank()) append(if (zh) "- 对应 HTML 片段:\n```html\n" else "- HTML snippet:\n```html\n").append(htmlSnippet.take(700)).append("\n```\n")
        append(if (zh) "- 修改要求: " else "- Instruction: ").append(cleanInst).append('\n')
        append(if (zh) "- 执行提示: 若目标是工作区本地文件，请直接使用 `edit_file` 或 `write_file` 修改原文件，保存后小窗会自动实时热刷新。" else "- Hint: If target is a local workspace file, edit it directly via `edit_file`/`write_file` to trigger live preview hot-reload.")
    }
    queueOrSendMessage(resolvedSid, ctxSnippet)
    showToast(if (zh) "AI 正在原地修改，页面将实时热更新" else "AI editing in place; preview will hot-reload")
    return resolvedSid
}

fun AppState.launchSystemSmallBrowser(target: String) {
    val clean = target.trim().ifBlank { miniBrowserTarget }.ifBlank { "about:blank" }
    val intent = Intent(ctx, com.dra.app.MiniBrowserActivity::class.java).apply {
        putExtra("target", clean)
        putExtra("title", miniBrowserTitle.ifBlank { clean.substringAfterLast('/') })
        addFlags(PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = true))
    }
    val (launched, verifiedFreeform) = app.phoneControl.launchIntentInFreeform(intent, ctx.packageName, "Drawork 小窗浏览器")
    if (!launched) {
        showToast(if (isZh()) "无法拉起系统小窗" else "Failed to launch freeform window")
    } else if (!verifiedFreeform) {
        showToast(if (isZh()) "已在前景窗口打开；若需多窗口悬浮请在系统设置开启自由窗口" else "Opened in foreground; enable freeform windows in OS settings for multi-window mode")
    }
}

fun AppState.openInUserBrowser(target: String) {
    val zh = isZh()
    val clean = target.trim()
    if (clean.isBlank() || clean == "about:blank") {
        showToast(if (zh) "当前没有可打开的页面" else "No page to open")
        return
    }
    val url = if (clean.startsWith("http://", true) || clean.startsWith("https://", true)) {
        clean
    } else {
        com.dra.app.harness.LocalWorkspaceHttpServer.urlFor(app, clean)
    }
    if (url.isNullOrBlank()) {
        // Non-web or missing file fallback to chooser
        openFolderInSystem(clean)
        return
    }
    val baseIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addCategory(Intent.CATEGORY_BROWSABLE)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val chooserTitle = if (zh) "选择浏览器打开" else "Open in browser"
    val ok = runCatching {
        ctx.startActivity(Intent.createChooser(baseIntent, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)
    if (!ok) {
        showToast(if (zh) "未找到可用浏览器" else "No browser app found")
    }
}

fun AppState.openExternalSmallWindowOrBrowser(url: String) {
    val clean = url.trim()
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(clean)).apply {
        addFlags(PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = false))
    }
    val resolved = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
    if (resolved != null && resolved.packageName != "android") {
        intent.setClassName(resolved.packageName, resolved.name)
    }
    val zh = isZh()
    val (launched, _) = app.phoneControl.launchIntentInFreeform(intent, resolved?.packageName.orEmpty(), if (zh) "外部浏览器" else "External Browser")
    if (!launched) showToast(if (zh) "没有可打开该链接的应用" else "No app installed to open this link")
}

fun AppState.launchAppOrDeepLink(appKey: String, query: String = "", windowMode: String = "freeform"): ToolOutput {
    val out = app.phoneControl.executeAppDeepLink(
        linkedMapOf(
            "app" to appKey,
            "query" to query,
            "window" to windowMode
        )
    )
    showToast(out.body.lines().firstOrNull().orEmpty().ifBlank { out.step })
    return out
}

fun AppState.distillSessionToSkill(sessionId: String = currentSessionId): SkillEntry {
    val sess = sessions.firstOrNull { it.id == sessionId } ?: currentSession()
    val zh = isZh()
    val cleanTitle = sess.title.trim().ifBlank { if (zh) "会话技能" else "Session Skill" }.take(24)
    val userGoals = sess.messages.filter { it.role == "user" }.take(3).map { it.content.replace("\n", " ").take(120) }
    val usedTools = sess.steps.filter { it.ok && it.toolName.isNotBlank() }.map { it.toolName }.distinct()
    val lastAnswer = sess.messages.lastOrNull { it.role == "assistant" }?.content?.take(320).orEmpty()
    val body = buildString {
        append("Workflow distilled from session '${cleanTitle}':\n")
        if (userGoals.isNotEmpty()) {
            append("Intent & Context:\n")
            userGoals.forEach { append("- ").append(it).append('\n') }
        }
        if (usedTools.isNotEmpty()) {
            append("Preferred Tool / API Pipeline: ").append(usedTools.joinToString(" -> ")).append('\n')
        }
        append("Execution Guidance: Prefer native Android API / MCP tools (`mcp__offline_android_api__app_deeplink`, `mcp__offline_android_api__system_api`, `browser_control`) before UI tree clicks.\n")
        if (lastAnswer.isNotBlank()) {
            append("Expected Output Pattern:\n").append(lastAnswer)
        }
    }
    val desc = if (usedTools.isNotEmpty()) {
        if (zh) "由「$cleanTitle」沉淀（${usedTools.take(3).joinToString(" · ")}）" else "Distilled from '$cleanTitle' (${usedTools.take(3).joinToString(", ")})"
    } else {
        if (zh) "由会话「$cleanTitle」沉淀的可复用 Agent 工作流" else "Reusable Agent workflow distilled from '$cleanTitle'"
    }
    val created = app.skills.saveSkill(
        idRaw = "session_${cleanTitle}_${System.currentTimeMillis().toString(36).takeLast(4)}",
        name = cleanTitle,
        description = desc,
        body = body
    )
    skills = app.skills.list()
    showToast(if (com.dra.app.ui.S.lang(ctx) == "en") "Saved session as Skill: ${created.name}" else "已将当前会话沉淀为技能: ${created.name}")
    return created
}

fun AppState.openFolderInApp(filePath: String) {
    val (_, rel) = app.workspaces.rootNode(filePath)
    val parent = rel.substringBeforeLast('/', "")
    filesInitialTab = "tree"
    filesInitialRelPath = parent
    navigate(Route.Files)
}

fun AppState.openWorkspaceFilePreview(relPath: String) {
    previewTarget = relPath
    navigate(Route.Preview)
}

fun AppState.openFolderInSystem(filePath: String) {
    val (node, rel) = app.workspaces.rootNode(filePath)
    val rawInternal = (node as? FileNode)?.rawFile()
    val extRootPath = android.os.Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/') ?: "/storage/emulated/0"
    val mirrorCandidate = if (rawInternal == null || !rawInternal.absolutePath.startsWith(extRootPath)) {
        app.workspaces.resolvePublicMirrorFile(filePath)
    } else null
    val raw = mirrorCandidate ?: rawInternal
    val dir = when {
        raw == null -> null
        raw.exists() && raw.isDirectory -> raw
        else -> raw.parentFile ?: raw
    }

    // Copy folder path first so users can paste anywhere if OEM file manager restricts deep intents
    if (dir != null) {
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("folder_path", dir.absolutePath))
        }
    }

    val pm = ctx.packageManager
    val launchWithChooser: (List<Intent>, android.content.ClipData?, String) -> Boolean = { candidates, clip, title ->
        val available = candidates.filter { it.resolveActivity(pm) != null }
        if (available.isEmpty()) {
            false
        } else {
            runCatching {
                val primary = available.first()
                val chooser = Intent.createChooser(primary, title).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (clip != null) clipData = clip
                    if (available.size > 1) {
                        putExtra(Intent.EXTRA_INITIAL_INTENTS, available.drop(1).toTypedArray())
                    }
                }
                ctx.startActivity(chooser)
                true
            }.getOrDefault(false)
        }
    }

    val candidates = ArrayList<Intent>()
    var clipForGrant: android.content.ClipData? = null
    val curWs = activeWorkspace
    if (curWs.isSaf && curWs.safUri.isNotBlank()) {
        val treeUri = runCatching { Uri.parse(curWs.safUri) }.getOrNull()
        val docUri = if (treeUri != null) {
            runCatching {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            }.getOrNull()
        } else null
        if (docUri != null) {
            candidates.add(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
            candidates.add(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(docUri, "resource/folder")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
    }

    if (dir != null && dir.exists()) {
        val extRoot = android.os.Environment.getExternalStorageDirectory()?.absolutePath?.trimEnd('/') ?: "/storage/emulated/0"
        val dirAbs = dir.absolutePath
        if (dirAbs == extRoot || dirAbs.startsWith("$extRoot/")) {
            val sub = dirAbs.removePrefix(extRoot).trimStart('/')
            val docId = if (sub.isBlank()) "primary:" else "primary:$sub"
            val docUri = runCatching {
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", docId)
            }.getOrNull()
            if (docUri != null) {
                candidates.add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
                candidates.add(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(docUri, "resource/folder")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
        }
    }

    // Always include FileProvider ACTION_VIEW / ACTION_EDIT / ACTION_SEND options when target is a file so user can choose any browser, editor, or file manager
    val targetFile = when {
        raw != null && raw.isFile -> raw
        dir != null && dir.isDirectory -> dir.listFiles()?.firstOrNull { it.isFile }
        else -> null
    }
    val fileUri = if (targetFile != null) {
        runCatching { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", targetFile) }.getOrNull()
    } else null
    if (fileUri != null && targetFile != null) {
        clipForGrant = android.content.ClipData.newRawUri("file", fileUri)
        val ext = targetFile.extension.lowercase()
        val mime = when (ext) {
            "html", "htm" -> "text/html"
            "md", "txt", "json", "kt", "java", "js", "ts", "tsx", "jsx", "py", "css", "xml", "yaml", "yml", "sh", "sql", "csv", "log" -> "text/plain"
            "png", "jpg", "jpeg", "webp", "gif" -> "image/*"
            "pdf" -> "application/pdf"
            else -> "*/*"
        }
        candidates.add(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(fileUri, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        if (mime != "*/*") {
            candidates.add(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(fileUri, "*/*")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        }
        candidates.add(Intent(Intent.ACTION_EDIT).apply {
            setDataAndType(fileUri, mime)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
        candidates.add(Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, fileUri)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        })
    }

    val chooserTitle = if (com.dra.app.ui.S.lang(ctx) == "en") "Open with another app" else "选择其他软件或文件管理器打开"
    if (launchWithChooser(candidates, clipForGrant, chooserTitle)) return

    openFolderInApp(filePath)
    val label = dir?.name ?: rel.ifBlank { activeWorkspace.name }
    showToast("已在工作区定位「$label」（路径已复制）")
}

