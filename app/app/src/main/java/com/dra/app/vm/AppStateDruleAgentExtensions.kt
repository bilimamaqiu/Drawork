package com.dra.app.vm

import android.net.Uri
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Full real tool-execution engine for Drule (Muse-grade assistant) plus Muse Control Center
 * helpers (activity timeline, custom routines, live notification pull, identity & avatar).
 */
internal fun AppState.recordDruleActivity(title: String, summary: String, status: String = "running", iconKind: String = "task"): String {
    val id = "act_${System.currentTimeMillis().toString(36)}_${(Math.random() * 9999).toInt()}"
    app.drule.update { cur ->
        cur.copy(activities = (listOf(DruleActivityEntry(id, System.currentTimeMillis(), title.take(80), summary.take(280), status, iconKind)) + cur.activities).take(150))
    }
    scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
    return id
}

internal fun AppState.finishDruleActivity(id: String, summary: String, ok: Boolean = true) {
    app.drule.update { cur ->
        cur.copy(activities = cur.activities.map { if (it.id == id) it.copy(summary = summary.take(280), status = if (ok) "done" else "error") else it })
    }
    scope.launch(Dispatchers.Main.immediate) { refreshDrule() }
}

fun AppState.setDruleSandboxMode(mode: SandboxMode) {
    updateDruleConfig { it.copy(sandboxMode = mode.wireId) }
    val lbl = if (isZh()) mode.labelZh else mode.labelEn
    showToast(if (isZh()) "${druleState.config.assistantName} 权限已设为：$lbl" else "Access set to: $lbl")
}

fun AppState.updateDruleIdentity(assistantName: String? = null, userCallName: String? = null, toneStyle: String? = null, customPersona: String? = null) {
    updateDruleConfig { cfg ->
        cfg.copy(
            assistantName = assistantName?.trim()?.takeIf(String::isNotBlank) ?: cfg.assistantName,
            userCallName = userCallName?.trim() ?: cfg.userCallName,
            toneStyle = toneStyle?.takeIf { it in setOf("calm", "crisp", "warm") } ?: cfg.toneStyle,
            customPersona = customPersona?.trim() ?: cfg.customPersona
        )
    }
}

fun AppState.setDruleAvatarFromUri(uri: Uri) {
    val zh = isZh()
    scope.launch(Dispatchers.IO) {
        val dir = File(ctx.filesDir, "drule").apply { mkdirs() }
        val dst = File(dir, "avatar_${System.currentTimeMillis()}.jpg")
        val ok = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { inp ->
                dst.outputStream().use { out -> inp.copyTo(out) }
            } != null && dst.length() > 0L
        }.getOrDefault(false)
        if (ok) {
            app.drule.update { cur ->
                // Clean previous custom avatar file
                cur.config.avatarPath.takeIf { it.isNotBlank() && it != dst.absolutePath }?.let { runCatching { File(it).delete() } }
                cur.copy(config = cur.config.copy(avatarPath = dst.absolutePath))
            }
            recordDruleActivity(if (zh) "更新头像" else "Updated avatar", if (zh) "已更换助理头像" else "Custom avatar saved", "done", "persona")
            withContext(Dispatchers.Main) {
                refreshDrule()
                showToast(if (zh) "已更换头像" else "Avatar updated")
            }
        }
    }
}

fun AppState.generateCustomDruleMascot(prompt: String, referenceUri: Uri? = null) {
    if (druleAvatarGenerating) return
    val zh = isZh()
    druleAvatarGenerating = true
    scope.launch(Dispatchers.IO) {
        val res = DruleAvatarStudio.generateOrRemix(
            ctx = ctx,
            app = app,
            userPrompt = prompt,
            referenceUri = referenceUri,
            zh = zh
        )
        if (res.ok) {
            app.drule.update { cur ->
                val nextCfg = when {
                    res.mascotDir.isNotBlank() -> cur.config.copy(customMascotDir = res.mascotDir, avatarPath = "")
                    res.fallbackPhotoPath.isNotBlank() -> cur.config.copy(avatarPath = res.fallbackPhotoPath, customMascotDir = "")
                    else -> cur.config
                }
                cur.copy(config = nextCfg)
            }
            recordDruleActivity(
                title = if (zh) "定制专属形象" else "Custom companion",
                summary = res.message,
                status = "done",
                iconKind = "persona"
            )
        }
        withContext(Dispatchers.Main) {
            druleAvatarGenerating = false
            if (res.ok) {
                druleMascotRefUri = null
                showDruleAvatarStudio = false
                refreshDrule()
            }
            showToast(res.message)
        }
    }
}

fun AppState.resetOfficialLanternBot() {
    val zh = isZh()
    app.drule.update { cur ->
        cur.config.customMascotDir.takeIf { it.isNotBlank() }?.let { runCatching { File(it).deleteRecursively() } }
        cur.config.avatarPath.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
        cur.copy(config = cur.config.copy(customMascotDir = "", avatarPath = ""))
    }
    refreshDrule()
    showToast(if (zh) "已切回官方 3D 哑光陶瓷小灯灵" else "Restored official 3D Lantern-Bot")
}

/**
 * Silently pulls OS notifications into Drule's local inbox when `silent = true`
 * (zero toast spam, zero noisy activity row on every open).
 */
fun AppState.pullDruleNotificationsNow(silent: Boolean = false) {
    val zh = isZh()
    scope.launch(Dispatchers.IO) {
        if (!DruleNotificationListenerService.isAccessGranted(ctx)) {
            if (!silent) {
                val actId = recordDruleActivity(if (zh) "抓取当前通知栏" else "Fetch notifications", if (zh) "尚未开启系统通知读取权限" else "OS notification access not enabled", "error", "notif")
                finishDruleActivity(actId, if (zh) "尚未开启系统通知读取权限" else "OS notification access not enabled", false)
                withContext(Dispatchers.Main) { showToast(if (zh) "请先开启系统通知读取权限" else "Enable OS notification access first") }
            }
            return@launch
        }
        val actId = if (!silent) recordDruleActivity(if (zh) "抓取当前通知栏" else "Fetch notifications", if (zh) "正在读取系统通知…" else "Reading active shade…", "running", "notif") else ""
        val (added, total) = DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
        if (!silent) {
            finishDruleActivity(actId, if (zh) "新增 $added 条，收件箱共 $total 条" else "Added $added, total $total", true)
        } else if (added > 0) {
            recordDruleActivity(if (zh) "静默同步通知" else "Synced notifications", if (zh) "悄悄收下 $added 条新通知（共 $total 条）" else "+$added quiet ($total total)", "done", "notif")
        }
        withContext(Dispatchers.Main) {
            refreshDrule()
            if (!silent) showToast(if (zh) "已抓取通知：新增 $added 条（共 $total 条）" else "Fetched: +$added ($total total)")
        }
    }
}

/**
 * Thread-safe per-turn collector so native MCP `drule_*` calls executed during a CLI
 * `drule_chat` turn record their receipts, Sentinel cards, file changes, and action traces
 * identically to BYOK native tool calls.
 */
internal object DruleMcpTurnCollector {
    class Bucket(val workspaceId: String) {
        val fileChanges = java.util.concurrent.CopyOnWriteArrayList<TurnFileChange>()
        val cards = java.util.concurrent.CopyOnWriteArrayList<DruleCard>()
        val receipts = java.util.concurrent.CopyOnWriteArrayList<DruleActionReceipt>()
        val executed = java.util.concurrent.CopyOnWriteArrayList<Pair<DruleActionCall, String>>()
    }

    private val active = java.util.concurrent.ConcurrentHashMap<String, Bucket>()

    fun begin(sessionId: String, workspaceId: String): Bucket {
        val b = Bucket(workspaceId)
        active[sessionId] = b
        return b
    }

    fun get(sessionId: String): Bucket? = active[sessionId]

    fun end(sessionId: String): Bucket? = active.remove(sessionId)
}

fun AppState.addDruleRoutine(
    title: String,
    prompt: String,
    hour: Int,
    minute: Int,
    intervalMinutes: Int = 0,
    oneShot: Boolean = false,
    triggerAtMs: Long = 0L
) {
    addDruleRoutineReturning(title, prompt, hour, minute, intervalMinutes, oneShot, triggerAtMs)
}

internal fun AppState.addDruleRoutineReturning(
    title: String,
    prompt: String,
    hour: Int,
    minute: Int,
    intervalMinutes: Int = 0,
    oneShot: Boolean = false,
    triggerAtMs: Long = 0L
): DruleRoutine {
    val cleanTitle = title.trim().ifBlank { if (isZh()) "自定义例程" else "Custom routine" }
    val cleanPrompt = prompt.trim().ifBlank { cleanTitle }
    val now = System.currentTimeMillis()
    val hasPeriodicPhrase = Regex("""(每|daily|every|每天|每周|hourly)""", RegexOption.IGNORE_CASE).containsMatchIn("$cleanTitle $cleanPrompt")
    val inferredOneShot = oneShot || (intervalMinutes <= 0 && !hasPeriodicPhrase &&
        Regex("""(\d+\s*分钟后|\d+\s*小时后|in\s+\d+\s*(min|hour))""", RegexOption.IGNORE_CASE).containsMatchIn("$cleanTitle $cleanPrompt"))
    val computedTriggerAt = when {
        triggerAtMs > 0L -> triggerAtMs
        inferredOneShot -> {
            val c = java.util.Calendar.getInstance().apply {
                timeInMillis = now
                set(java.util.Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(java.util.Calendar.MINUTE, minute.coerceIn(0, 59))
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (timeInMillis <= now + 5_000L) add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
            c.timeInMillis
        }
        intervalMinutes > 0 -> now + intervalMinutes.coerceAtLeast(1) * 60_000L
        else -> 0L
    }
    val rt = DruleRoutine(
        id = "rt_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
        title = cleanTitle,
        prompt = cleanPrompt,
        hour = hour.coerceIn(0, 23),
        minute = minute.coerceIn(0, 59),
        intervalMinutes = intervalMinutes.coerceAtLeast(0),
        oneShot = inferredOneShot,
        triggerAtMs = computedTriggerAt,
        enabled = true,
        lastRunAt = if (intervalMinutes > 0) now else 0L
    )
    app.drule.update { cur -> cur.copy(routines = listOf(rt) + cur.routines) }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    val schedDesc = when {
        rt.intervalMinutes > 0 -> if (isZh()) "每 ${rt.intervalMinutes} 分钟" else "every ${rt.intervalMinutes}m"
        rt.oneShot -> if (isZh()) "${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)}（单次）" else "${DruleSchedulePlanner.formatHm(rt.hour, rt.minute)} (once)"
        else -> DruleSchedulePlanner.formatHm(rt.hour, rt.minute)
    }
    recordDruleActivity(if (isZh()) "创建定时例程" else "Created routine", "$cleanTitle ($schedDesc)", "done", "routine")
    refreshDrule()
    return rt
}

fun AppState.toggleDruleRoutine(id: String, enabled: Boolean): Boolean {
    val cleanId = id.trim()
    if (cleanId.isBlank()) return false
    var matched = false
    app.drule.update { cur ->
        if (cur.routines.none { it.id == cleanId }) cur
        else {
            matched = true
            cur.copy(routines = cur.routines.map { if (it.id == cleanId) it.copy(enabled = enabled) else it })
        }
    }
    if (matched) {
        runCatching { DruleProactiveScheduler.sync(ctx) }
        refreshDrule()
    }
    return matched
}

fun AppState.deleteDruleRoutine(id: String): Boolean {
    val cleanId = id.trim()
    if (cleanId.isBlank()) return false
    var matched = false
    app.drule.update { cur ->
        val next = cur.routines.filterNot { it.id == cleanId }
        if (next.size == cur.routines.size) cur
        else {
            matched = true
            cur.copy(routines = next)
        }
    }
    if (matched) {
        runCatching { DruleProactiveScheduler.sync(ctx) }
        refreshDrule()
    }
    return matched
}

fun AppState.runDruleRoutineNow(id: String) {
    val zh = isZh()
    showToast(if (zh) "正在执行例程…" else "Running routine…")
    scope.launch(Dispatchers.IO) {
        DruleProactiveScheduler.runRoutineSync(ctx, id)
        withContext(Dispatchers.Main) {
            refreshDrule()
            toastMessage = null
        }
    }
}

private fun safeWorkspaceTarget(root: File, relPath: String, allowRoot: Boolean = false): File? {
    val clean = relPath.trim().removePrefix("/workspace/").removePrefix("workspace/").trimStart('/', '\\')
    if (clean.isBlank()) return if (allowRoot) root.canonicalFile else null
    if (clean == "." || clean == "./") return if (allowRoot) root.canonicalFile else null
    val f = File(root, clean).canonicalFile
    val rootCan = root.canonicalFile
    if (f.path == rootCan.path) return if (allowRoot) f else null
    return if (f.path.startsWith(rootCan.path + File.separator)) f else null
}

internal fun AppState.freezeAndNotifySentinel(
    taskTitle: String,
    toolName: String,
    targetSummary: String,
    args: Map<String, Any?>,
    workspaceId: String,
    cardsOut: MutableList<DruleCard>
): DruleCard.SentinelGateCard {
    val card = DruleSentinelGate.freezeAction(
        taskTitle = taskTitle,
        toolName = toolName,
        targetSummary = targetSummary,
        actionTool = toolName,
        actionArgsJson = JsonCodec.write(args),
        workspaceId = workspaceId
    )
    cardsOut.add(card)
    // Also immediately surface on OS Dynamic Island / Live notification so approval works from anywhere
    DynamicIslandBridge.notifyDruleSentinelGate(
        ctx = ctx,
        sentinelId = card.id,
        taskTitle = card.taskTitle,
        toolName = card.toolName,
        targetSummary = card.targetSummary
    )
    val zh = isZh()
    recordDruleActivity(
        title = if (zh) "守卫拦截 · $toolName" else "Sentinel paused · $toolName",
        summary = targetSummary.take(120),
        status = "running",
        iconKind = "sentinel"
    )
    return card
}

private fun argFirstStr(args: Map<String, Any?>, vararg keys: String): String =
    keys.firstNotNullOfOrNull { k -> args[k]?.toString()?.trim()?.takeIf { it.isNotEmpty() } }.orEmpty()

private fun argFirstPresent(args: Map<String, Any?>, vararg keys: String): String? =
    keys.firstNotNullOfOrNull { k -> if (args.containsKey(k) && args[k] != null) args[k].toString().trim() else null }

private fun argBool(args: Map<String, Any?>, key: String, default: Boolean): Boolean =
    when (val v = args[key]) {
        is Boolean -> v
        is Number -> v.toInt() != 0
        is String -> when (v.trim().lowercase()) {
            "true", "1", "yes", "on" -> true
            "false", "0", "no", "off" -> false
            else -> default
        }
        else -> default
    }

private fun sanitizeAssistantName(raw: String): String =
    raw.replace(Regex("[\\p{Cntrl}]"), "").take(24).trim()

private fun makeReceipt(
    tool: String,
    target: String = "",
    before: String = "",
    after: String = "",
    ok: Boolean = true,
    error: String = "",
    undoKind: String = "",
    undoPayload: Map<String, Any?> = emptyMap()
): DruleActionReceipt = DruleActionReceipt(
    id = "rc_${System.currentTimeMillis().toString(36)}_${(Math.random() * 9999).toInt()}",
    tool = tool,
    target = target.take(160),
    before = before.take(160),
    after = after.take(160),
    ok = ok,
    error = error.take(200),
    undoKind = undoKind,
    undoPayloadJson = if (undoPayload.isEmpty()) "" else JsonCodec.write(undoPayload).take(16_384)
)

fun AppState.undoDruleReceipt(feedId: String, receiptId: String) {
    val zh = isZh()
    val snap = app.drule.snapshot()
    val rc = snap.feed.firstOrNull { it.id == feedId }?.receipts?.firstOrNull { it.id == receiptId } ?: return
    if (rc.undone || rc.undoKind.isBlank()) return
    val payload = runCatching {
        if (rc.undoPayloadJson.isNotBlank()) JsonCodec.parseMap(rc.undoPayloadJson) else emptyMap<String, Any?>()
    }.getOrDefault(emptyMap())
    val wsId = payload["workspaceId"]?.toString()?.ifBlank { activeWorkspace.id } ?: activeWorkspace.id
    val wsRoot = app.workspaces.dirForWorkspace(wsId)
    val ok = when (rc.undoKind) {
        "rename" -> {
            val prevName = payload["name"]?.toString().orEmpty()
            val prevCall = payload["callName"]?.toString()
            val prevTone = payload["tone"]?.toString()
            val prevPersona = payload["persona"]?.toString()
            if (prevName.isNotBlank()) {
                updateDruleIdentity(assistantName = prevName, userCallName = prevCall, toneStyle = prevTone, customPersona = prevPersona)
                app.drule.snapshot().config.assistantName == prevName
            } else false
        }
        "toggle_routine" -> {
            val id = payload["id"]?.toString().orEmpty()
            val prevEn = (payload["enabled"] as? Boolean) ?: false
            toggleDruleRoutine(id, prevEn)
        }
        "add_routine" -> deleteDruleRoutine(payload["id"]?.toString().orEmpty())
        "add_watcher" -> deleteDruleWatcher(payload["id"]?.toString().orEmpty())
        "save_memory" -> deleteDruleMemory(payload["id"]?.toString().orEmpty())
        "restore_memory" -> {
            val item = DruleMemoryItem(
                id = payload["id"]?.toString().orEmpty().ifBlank { "dm_${System.currentTimeMillis().toString(36)}" },
                kind = payload["kind"]?.toString().orEmpty().ifBlank { "fact" },
                title = payload["title"]?.toString().orEmpty(),
                detail = payload["detail"]?.toString().orEmpty()
            )
            addOrUpdateDruleMemory(item)
            true
        }
        "restore_file" -> {
            val path = payload["path"]?.toString().orEmpty()
            val existed = (payload["existed"] as? Boolean) ?: false
            val f = safeWorkspaceTarget(wsRoot, path, allowRoot = false)
            if (f == null) false
            else runCatching {
                if (existed) {
                    f.parentFile?.mkdirs()
                    f.writeText(payload["content"]?.toString().orEmpty(), Charsets.UTF_8)
                } else {
                    if (f.isFile) f.delete()
                }
                true
            }.getOrDefault(false)
        }
        else -> false
    }
    if (ok) {
        app.drule.update { cur ->
            cur.copy(
                feed = cur.feed.map { fi ->
                    if (fi.id != feedId) fi
                    else fi.copy(receipts = fi.receipts.map { if (it.id == receiptId) it.copy(undone = true) else it })
                }
            )
        }
        refreshDrule()
        showToast(if (zh) "已撤销该操作" else "Action undone")
    } else {
        showToast(if (zh) "撤销失败：原状态可能已变化或超限" else "Undo failed")
    }
}

/**
 * Executes a previously frozen Sentinel action once the user explicitly approves it (`允许一次`).
 * Strictly uses the `workspaceId` captured at freeze time (never today's switched workspace).
 */
internal fun AppState.executeApprovedDruleSentinel(card: DruleCard.SentinelGateCard): String {
    val zh = isZh()
    val tool = card.actionTool.ifBlank { card.toolName }.trim().lowercase().removePrefix("drule_")
    if (!DruleSentinelGate.isKnownExecutableAction(tool)) {
        return "ERROR: unknown Sentinel action '$tool'"
    }
    val parsedArgs = runCatching {
        if (card.actionArgsJson.isNotBlank()) JsonCodec.parseMap(card.actionArgsJson) else emptyMap<String, Any?>()
    }.getOrDefault(emptyMap())
    val targetWsId = card.workspaceId.ifBlank { activeWorkspace.id }
    val wsRoot = app.workspaces.dirForWorkspace(targetWsId)
    val out = when (tool) {
        "noop_simulate" -> {
            if (zh) "演示审批已通过（未修改或删除任何真实文件）" else "Demo approval passed (no real files touched)"
        }
        "delete_workspace_file", "delete_file" -> {
            val p = argFirstStr(parsedArgs, "path").ifBlank { card.targetSummary.trim() }
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: " + (if (zh) "路径越界或指向根目录，已中止" else "Path outside workspace or root")
            if (!f.exists()) return "ERROR: " + (if (zh) "文件已不存在：$p" else "File not found: $p")
            if (f.isDirectory) return "ERROR: " + (if (zh) "拒绝删除目录：$p" else "Refused to delete directory: $p")
            val ok = f.delete() && !f.exists()
            if (ok) {
                if (zh) "已按单次授权删除：$p" else "Deleted once: $p"
            } else {
                "ERROR: " + (if (zh) "删除失败：$p" else "Failed to delete: $p")
            }
        }
        "write_workspace_file" -> {
            val p = argFirstStr(parsedArgs, "path")
            val content = parsedArgs["content"]?.toString().orEmpty()
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: " + (if (zh) "路径越界，已中止" else "Path outside workspace")
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                if (!f.isFile) throw IllegalStateException("file missing after write")
                if (zh) "已按单次授权写入：$p (${content.length} 字符)" else "Wrote once: $p"
            }.getOrElse { "ERROR: " + (if (zh) "写入失败：${it.message}" else "Write failed: ${it.message}") }
        }
        "edit_workspace_file" -> {
            val p = argFirstStr(parsedArgs, "path")
            val target = parsedArgs["target"]?.toString().orEmpty()
            val repl = parsedArgs["replacement"]?.toString().orEmpty()
            if (target.isEmpty()) return "ERROR: " + (if (zh) "原文片段为空，已中止" else "Empty target snippet")
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: " + (if (zh) "路径越界，已中止" else "Path outside workspace")
            if (!f.isFile) return "ERROR: " + (if (zh) "文件不存在：$p" else "File not found: $p")
            runCatching {
                val raw = f.readText(Charsets.UTF_8)
                val idx = raw.indexOf(target)
                if (idx < 0) return@runCatching "ERROR: " + (if (zh) "未找到原文片段：$p" else "Target snippet not found")
                val updated = raw.substring(0, idx) + repl + raw.substring(idx + target.length)
                f.writeText(updated, Charsets.UTF_8)
                if (zh) "已按单次授权编辑：$p" else "Edited once: $p"
            }.getOrElse { "ERROR: " + (if (zh) "编辑失败：${it.message}" else "Edit failed: ${it.message}") }
        }
        "rename_self" -> {
            val rawName = argFirstStr(parsedArgs, "name", "newName", "new_name", "assistantName", "assistant_name", "to")
            val newCall = argFirstPresent(parsedArgs, "callName", "call_name", "userCallName", "user_call_name")
            val newTone = argFirstStr(parsedArgs, "tone", "toneStyle", "tone_style").lowercase().takeIf { it in setOf("calm", "crisp", "warm") }
            val newPersona = argFirstPresent(parsedArgs, "persona", "customPersona", "custom_persona")
            val clean = if (rawName.isNotBlank()) sanitizeAssistantName(rawName) else ""
            if (clean.isBlank() && newCall == null && newTone == null && newPersona == null) {
                return "ERROR: rename_self requires at least one of name, callName, tone, or persona"
            }
            val before = druleState.config.assistantName
            updateDruleIdentity(
                assistantName = clean.ifBlank { null },
                userCallName = newCall,
                toneStyle = newTone,
                customPersona = newPersona
            )
            val afterCfg = app.drule.snapshot().config
            if (clean.isNotBlank() && afterCfg.assistantName != clean) {
                return "ERROR: rename did not persist (still '${afterCfg.assistantName}')"
            }
            if (newCall != null && afterCfg.userCallName != newCall) return "ERROR: callName did not persist"
            if (newTone != null && afterCfg.toneStyle != newTone) return "ERROR: tone did not persist"
            if (newPersona != null && afterCfg.customPersona != newPersona) return "ERROR: persona did not persist"
            if (zh) "已按单次授权更新设定：$before → ${afterCfg.assistantName}" else "Updated identity once: $before -> ${afterCfg.assistantName}"
        }
        "add_routine" -> {
            val title = argFirstStr(parsedArgs, "title")
            if (title.isBlank()) return "ERROR: add_routine requires a non-empty 'title'"
            val prompt = parsedArgs["prompt"]?.toString().orEmpty().ifBlank { title }
            val h = (parsedArgs["hour"] as? Number)?.toInt() ?: parsedArgs["hour"]?.toString()?.toIntOrNull() ?: 9
            val m = (parsedArgs["minute"] as? Number)?.toInt() ?: parsedArgs["minute"]?.toString()?.toIntOrNull() ?: 0
            val iv = (parsedArgs["intervalMinutes"] as? Number)?.toInt() ?: parsedArgs["intervalMinutes"]?.toString()?.toIntOrNull() ?: 0
            val once = argBool(parsedArgs, "oneShot", false)
            val trig = (parsedArgs["triggerAtMs"] as? Number)?.toLong() ?: parsedArgs["triggerAtMs"]?.toString()?.toLongOrNull() ?: 0L
            addDruleRoutineReturning(title, prompt, h, m, iv, once, trig)
            if (zh) "已按单次授权创建例程：$title" else "Created routine once: $title"
        }
        "toggle_routine" -> {
            val id = argFirstStr(parsedArgs, "id")
            val en = argBool(parsedArgs, "enabled", true)
            val ok = toggleDruleRoutine(id, en)
            if (ok) (if (zh) "已按单次授权更新例程状态" else "Toggled routine once")
            else "ERROR: " + (if (zh) "未找到例程：$id" else "Routine not found: $id")
        }
        "delete_routine" -> {
            val id = argFirstStr(parsedArgs, "id")
            val ok = deleteDruleRoutine(id)
            if (ok) (if (zh) "已按单次授权删除例程" else "Deleted routine once")
            else "ERROR: " + (if (zh) "未找到例程：$id" else "Routine not found: $id")
        }
        "add_watcher" -> {
            val url = argFirstStr(parsedArgs, "url")
            if (url.isBlank()) return "ERROR: watcher url is required"
            val title = argFirstStr(parsedArgs, "title").ifBlank { url.take(36) }
            val kind = argFirstStr(parsedArgs, "kind").ifBlank { if (url.startsWith("github://", true) || url.contains("github.com/", true)) "github" else "web" }
            val w = DruleWatcher(
                id = "dw_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                title = title,
                kind = kind,
                url = url,
                keyword = argFirstStr(parsedArgs, "keyword"),
                intervalMinutes = ((parsedArgs["intervalMinutes"] as? Number)?.toInt() ?: parsedArgs["intervalMinutes"]?.toString()?.toIntOrNull() ?: 60).coerceIn(15, 1440),
                enabled = true
            )
            addOrUpdateDruleWatcher(w)
            if (zh) "已按单次授权新增盯防：$title" else "Added watcher once: $title"
        }
        "delete_watcher" -> {
            val id = argFirstStr(parsedArgs, "id")
            val ok = deleteDruleWatcher(id)
            if (ok) (if (zh) "已按单次授权删除盯防：$id" else "Deleted watcher once: $id")
            else "ERROR: " + (if (zh) "未找到盯防项：$id" else "Watcher not found: $id")
        }
        "save_memory" -> {
            val kind = DruleMemoryV2.normalizeKind(argFirstStr(parsedArgs, "kind").ifBlank { "fact" })
            val title = argFirstStr(parsedArgs, "title")
            val detail = argFirstStr(parsedArgs, "detail").ifBlank { title }
            if (detail.isBlank()) return "ERROR: save_memory requires non-empty 'detail' or 'title'"
            val mem = DruleMemoryItem(
                id = "dm_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                kind = kind,
                title = title.ifBlank { detail.take(24) },
                detail = detail,
                pinned = argBool(parsedArgs, "pinned", false)
            )
            addOrUpdateDruleMemory(mem)
            if (zh) "已按单次授权保存记忆" else "Saved memory once"
        }
        "delete_memory" -> {
            val id = argFirstStr(parsedArgs, "id")
            val ok = deleteDruleMemory(id)
            if (ok) (if (zh) "已按单次授权删除记忆" else "Deleted memory once")
            else "ERROR: " + (if (zh) "未找到记忆：$id" else "Memory not found: $id")
        }
        "delegate_to_group" -> {
            val t = argFirstStr(parsedArgs, "title")
            val msg = argFirstStr(parsedArgs, "message")
            val sent = delegateDruleCardToGroup(t, msg)
            if (sent) (if (zh) "已按单次授权转发群聊：$t" else "Forwarded to group once: $t")
            else "ERROR: " + (if (zh) "目标群聊正忙或未授权桥接，未发送" else "Target group busy or unauthorized")
        }
        "summarize_notifications" -> {
            val ok = DruleProactiveScheduler.summarizeNotificationsSync(ctx, force = true)
            if (ok) (if (zh) "已按单次授权汇总通知" else "Summarized notifications once")
            else (if (zh) "暂无可汇总通知" else "Inbox empty")
        }
        else -> "ERROR: unknown Sentinel action '$tool'"
    }
    recordDruleActivity(
        title = if (out.startsWith("ERROR:")) (if (zh) "单次授权失败" else "Approved action failed") else (if (zh) "单次授权已执行" else "Approved action executed"),
        summary = out,
        status = if (out.startsWith("ERROR:")) "error" else "done",
        iconKind = "sentinel"
    )
    return out
}

internal fun AppState.executeDruleAction(
    act: DruleActionCall,
    wsId: String,
    zh: Boolean,
    fileChangesOut: MutableList<TurnFileChange>,
    cardsOut: MutableList<DruleCard>,
    receiptsOut: MutableList<DruleActionReceipt>? = null
): String {
    val normTool = act.tool.trim().lowercase().removePrefix("drule_")
    val args = act.args
    val wsRoot = app.workspaces.dirForWorkspace(wsId)
    val cfg = app.drule.snapshot().config
    fun argStr(k: String): String = args[k]?.toString()?.trim().orEmpty()
    fun argInt(k: String, def: Int): Int = (args[k] as? Number)?.toInt() ?: args[k]?.toString()?.toIntOrNull() ?: def
    val liveKind = when (normTool) {
        "read_notifications", "summarize_notifications" -> "notif"
        "list_workspace_files", "read_workspace_file", "write_workspace_file", "edit_workspace_file" -> "file"
        "delete_workspace_file", "delete_file", "delete_memory", "delete_routine", "delete_watcher" -> "sentinel"
        "web_fetch" -> "web"
        "check_quotas" -> "quota"
        "add_routine", "toggle_routine", "delete_routine", "list_routines" -> "routine"
        "save_memory", "delete_memory", "list_memories" -> "memory"
        "delegate_to_group" -> "group"
        "rename_self" -> "persona"
        else -> "thinking"
    }
    scope.launch(Dispatchers.Main.immediate) { druleLiveToolKind = liveKind }
    DynamicIslandBridge.updateDruleLiveIsland(ctx, cfg.assistantName, if (zh) "正在处理：$normTool" else normTool, true)

    fun emitReceipt(r: DruleActionReceipt) {
        receiptsOut?.add(r)
    }

    return when (normTool) {
        "rename_self" -> {
            val before = cfg.assistantName
            val rawName = argFirstStr(args, "name", "newName", "new_name", "assistantName", "assistant_name", "to")
            val newCall = argFirstPresent(args, "callName", "call_name", "userCallName", "user_call_name")
            val newToneRaw = argFirstPresent(args, "tone", "toneStyle", "tone_style")?.lowercase()
            val newTone = newToneRaw?.takeIf { it in setOf("calm", "crisp", "warm") }
            val newPersona = argFirstPresent(args, "persona", "customPersona", "custom_persona")
            val clean = if (rawName.isNotBlank()) sanitizeAssistantName(rawName) else ""
            if (clean.isBlank() && newCall == null && newTone == null && newPersona == null) {
                val err = if (newToneRaw != null) {
                    "ERROR: tone must be one of calm, crisp, warm (got '$newToneRaw')"
                } else {
                    "ERROR: rename_self requires at least one of 'name', 'callName', 'tone', or 'persona'."
                }
                emitReceipt(makeReceipt("rename_self", before, before, before, ok = false, error = err))
                return err
            }
            val summaryTarget = if (clean.isNotBlank()) "$before → $clean" else "$before (profile update)"
            if (DruleSentinelGate.shouldFreezeForTier("rename_self", cfg.sandboxMode)) {
                val freezeArgs = linkedMapOf<String, Any?>().apply {
                    putAll(args)
                    if (clean.isNotBlank()) put("name", clean)
                    if (newCall != null) put("callName", newCall)
                    if (newTone != null) put("tone", newTone)
                    if (newPersona != null) put("persona", newPersona)
                }
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "修改助手设定" else "Update identity",
                    toolName = "rename_self",
                    targetSummary = summaryTarget,
                    args = freezeArgs,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused updating assistant identity ($summaryTarget)."
            }
            val actId = recordDruleActivity(if (zh) "修改自身设定" else "Update identity", summaryTarget, "running", "persona")
            updateDruleIdentity(
                assistantName = clean.ifBlank { null },
                userCallName = newCall,
                toneStyle = newTone,
                customPersona = newPersona
            )
            val actualCfg = app.drule.snapshot().config
            val actual = actualCfg.assistantName
            val persistError = when {
                clean.isNotBlank() && actual != clean -> app.drule.lastSaveError.ifBlank { "rename did not persist (still '$actual')" }
                newCall != null && actualCfg.userCallName != newCall -> app.drule.lastSaveError.ifBlank { "userCallName did not persist" }
                newTone != null && actualCfg.toneStyle != newTone -> app.drule.lastSaveError.ifBlank { "toneStyle did not persist" }
                newPersona != null && actualCfg.customPersona != newPersona -> app.drule.lastSaveError.ifBlank { "customPersona did not persist" }
                else -> ""
            }
            if (persistError.isNotBlank()) {
                finishDruleActivity(actId, if (zh) "设定未生效：$persistError" else "Identity failed: $persistError", false)
                emitReceipt(makeReceipt("rename_self", clean.ifBlank { before }, before, actual, ok = false, error = persistError))
                return "ERROR: $persistError"
            }
            finishDruleActivity(actId, if (zh) "已更新设定：$actual" else "Updated identity: $actual", true)
            emitReceipt(
                makeReceipt(
                    tool = "rename_self",
                    target = actual,
                    before = before,
                    after = actual,
                    ok = true,
                    undoKind = "rename",
                    undoPayload = linkedMapOf("name" to before, "callName" to cfg.userCallName, "tone" to cfg.toneStyle, "persona" to cfg.customPersona)
                )
            )
            "OK: assistantName '$before' -> '$actual', userCallName='${actualCfg.userCallName}', tone=${actualCfg.toneStyle}"
        }
        "read_notifications" -> {
            val actId = recordDruleActivity(if (zh) "读取当前通知" else "Read notifications", if (zh) "静默扫描通知栏与本地收件箱" else "Scanning shade & inbox", "running", "notif")
            if (!DruleNotificationListenerService.isAccessGranted(ctx)) {
                finishDruleActivity(actId, if (zh) "未开启系统通知读取权限" else "Notification access missing", false)
                return "ERROR: OS Notification Listener permission is not enabled yet. Tell the user to open Drule Control Center -> 守卫 -> enable Notification Listener."
            }
            val (added, total) = DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
            val limit = argInt("limit", 40).coerceIn(1, 200)
            val incSum = argBool(args, "includeSummarized", true)
            val list = app.drule.snapshot().inboxNotifications
                .filter { incSum || !it.summarized }
                .takeLast(limit)
                .reversed()
            finishDruleActivity(actId, if (zh) "静默同步新增 $added 条，共 $total 条" else "+$added new, $total total", true)
            if (list.isEmpty()) "OK: pulled now (+$added new), inbox currently has 0 non-noise notifications."
            else "OK (+$added newly pulled, $total total):\n" + list.joinToString("\n") { n ->
                "- [${n.appLabel}${if (n.urgent) "·URGENT" else ""}] ${n.title}: ${n.text.take(220)}"
            }
        }
        "summarize_notifications" -> {
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "汇总分类通知" else "Classify notifications",
                    toolName = "summarize_notifications",
                    targetSummary = if (zh) "将未汇总通知发送至模型分类" else "Send inbox notifications to model for digest",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused summarizing notifications."
            }
            val actId = recordDruleActivity(if (zh) "汇总分类通知" else "Classify notifications", if (zh) "静默整理中" else "Classifying", "running", "notif")
            DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
            val ok = DruleProactiveScheduler.summarizeNotificationsSync(ctx, force = true)
            finishDruleActivity(actId, if (ok) (if (zh) "已完成分类汇总" else "Digest created") else (if (zh) "暂无可汇总通知" else "Inbox empty"), ok)
            if (ok) "OK: notification category summary card created and pushed." else "EMPTY: no notifications in inbox yet."
        }
        "list_workspace_files" -> {
            val sub = argStr("subpath")
            val dir = if (sub.isBlank()) wsRoot else safeWorkspaceTarget(wsRoot, sub, allowRoot = true) ?: return "ERROR: path outside workspace"
            val actId = recordDruleActivity(if (zh) "查看工作区文件" else "List workspace", sub.ifBlank { "/" }, "running", "file")
            val files = dir.listFiles()?.sortedBy { it.name }?.take(120)?.joinToString("\n") { f ->
                "${if (f.isDirectory) "[DIR]" else "[FILE]"} ${f.name} (${f.length()}B)"
            }.orEmpty()
            finishDruleActivity(actId, if (zh) "列出 ${dir.listFiles()?.size ?: 0} 项" else "Listed", true)
            files.ifBlank { "(empty workspace)" }
        }
        "read_workspace_file" -> {
            val p = argStr("path")
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: invalid path $p"
            if (!f.isFile) return "ERROR: file not found: $p"
            val actId = recordDruleActivity(if (zh) "读取文件" else "Read file", p, "running", "file")
            val maxBytes = 256_000L
            val txt = runCatching {
                f.inputStream().use { inp ->
                    val buf = ByteArray(maxBytes.toInt())
                    val n = inp.read(buf)
                    if (n <= 0) "" else String(buf, 0, n, Charsets.UTF_8)
                }
            }.getOrDefault("")
            finishDruleActivity(actId, "$p (${f.length()}B)", true)
            if (f.length() > maxBytes) "$txt\n\n[Truncated at 256KB]" else txt
        }
        "write_workspace_file" -> {
            val p = argStr("path")
            if (DruleSentinelGate.shouldFreezeForTier("write_workspace_file", cfg.sandboxMode, p)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "写入工作区文件" else "Write workspace file",
                    toolName = "write_workspace_file",
                    targetSummary = p,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Drule is in READ_ONLY mode. Created Sentinel approval card + Dynamic Island alert for writing $p."
            }
            val content = args["content"]?.toString().orEmpty()
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: invalid path $p"
            val existed = f.isFile
            val prevContent = if (existed && f.length() <= 12_000L) runCatching { f.readText(Charsets.UTF_8) }.getOrNull() else null
            val actId = recordDruleActivity(if (existed) (if (zh) "更新文件" else "Update file") else (if (zh) "创建文件" else "Create file"), p, "running", "file")
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                val rel = f.relativeTo(wsRoot).path.replace('\\', '/')
                fileChangesOut.add(TurnFileChange(path = rel, op = if (existed) "modify" else "create", adds = content.lines().size, dels = 0))
                finishDruleActivity(actId, "$rel (${content.length} chars)", true)
                val canUndo = (!existed || prevContent != null) && content.length <= 12_000
                emitReceipt(
                    makeReceipt(
                        tool = "write_workspace_file",
                        target = rel,
                        before = if (existed) "exists" else "new",
                        after = "${content.length} chars",
                        ok = true,
                        undoKind = if (canUndo) "restore_file" else "",
                        undoPayload = if (canUndo) linkedMapOf("workspaceId" to wsId, "path" to rel, "existed" to existed, "content" to prevContent.orEmpty()) else emptyMap()
                    )
                )
                "OK: wrote $rel (${content.length} chars)"
            }.getOrElse {
                finishDruleActivity(actId, it.message.orEmpty(), false)
                emitReceipt(makeReceipt("write_workspace_file", p, ok = false, error = it.message.orEmpty()))
                "ERROR: ${it.message}"
            }
        }
        "edit_workspace_file" -> {
            val p = argStr("path")
            if (DruleSentinelGate.shouldFreezeForTier("edit_workspace_file", cfg.sandboxMode, p)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "编辑工作区文件" else "Edit workspace file",
                    toolName = "edit_workspace_file",
                    targetSummary = p,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Drule is in READ_ONLY mode. Created Sentinel approval card + Dynamic Island alert for editing $p."
            }
            val target = args["target"]?.toString().orEmpty()
            val repl = args["replacement"]?.toString().orEmpty()
            if (target.isEmpty()) return "ERROR: target snippet cannot be empty"
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return "ERROR: invalid path $p"
            if (!f.isFile) return "ERROR: file not found: $p"
            val actId = recordDruleActivity(if (zh) "编辑文件" else "Edit file", p, "running", "file")
            val raw = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
            val idx = raw.indexOf(target)
            if (idx < 0) {
                finishDruleActivity(actId, "target not found", false)
                emitReceipt(makeReceipt("edit_workspace_file", p, ok = false, error = "target not found"))
                return "ERROR: target snippet not found in $p"
            }
            val updated = raw.substring(0, idx) + repl + raw.substring(idx + target.length)
            f.writeText(updated, Charsets.UTF_8)
            val rel = f.relativeTo(wsRoot).path.replace('\\', '/')
            fileChangesOut.add(TurnFileChange(path = rel, op = "modify", adds = repl.lines().size, dels = target.lines().size))
            finishDruleActivity(actId, "$rel 已更新", true)
            val canUndo = raw.length <= 12_000
            emitReceipt(
                makeReceipt(
                    tool = "edit_workspace_file",
                    target = rel,
                    before = target.take(40),
                    after = repl.take(40),
                    ok = true,
                    undoKind = if (canUndo) "restore_file" else "",
                    undoPayload = if (canUndo) linkedMapOf("workspaceId" to wsId, "path" to rel, "existed" to true, "content" to raw) else emptyMap()
                )
            )
            "OK: edited $rel"
        }
        "delete_workspace_file", "delete_file" -> {
            val p = argStr("path")
            if (p.isBlank()) return "ERROR: delete_workspace_file requires a non-empty 'path'"
            if (safeWorkspaceTarget(wsRoot, p, allowRoot = false) == null) return "ERROR: invalid or out-of-workspace path '$p'"
            // Always require Sentinel approval for irreversible file deletion across all tiers
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除工作区文件" else "Delete file",
                toolName = "delete_workspace_file",
                targetSummary = p,
                args = args,
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card + Dynamic Island notification for deleting $p. Wait for user Deny or Allow once."
        }
        "web_fetch" -> {
            val url = argStr("url")
            val actId = recordDruleActivity(if (zh) "联网查询" else "Fetch URL", url.take(64), "running", "web")
            val resp = PhoneHttp.call(url, method = "GET", maxBytes = 256_000L, connectTimeoutMs = 10_000, readTimeoutMs = 15_000, cancelTag = "drule_fetch")
            finishDruleActivity(actId, if (resp.ok) "HTTP ${resp.code} (${resp.text.length}B)" else "HTTP ${resp.code} ${resp.err}", resp.ok)
            if (resp.ok) resp.text else "ERROR: HTTP ${resp.code} ${resp.err}"
        }
        "web_search" -> {
            val q = argStr("query")
            if (q.isBlank()) return "ERROR: empty query"
            val actId = recordDruleActivity(if (zh) "联网搜索" else "Web search", q.take(64), "running", "web")
            val out = runCatching {
                val res = app.harness.net.webSearch(mapOf("query" to q, "max_results" to argInt("limit", 6)))
                if (res.ok) res.body else "ERROR: ${res.body}"
            }.getOrElse { "ERROR: ${it.message}" }
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else (if (zh) "搜索完成" else "Search done"), !out.startsWith("ERROR:"))
            out
        }
        "tech_hot" -> {
            val actId = recordDruleActivity(if (zh) "科技热点" else "Tech trends", "HN / GitHub", "running", "web")
            val out = runCatching {
                val res = app.harness.net.techHot(mapOf("source" to argStr("source").ifBlank { "all" }, "limit" to argInt("limit", 10)))
                if (res.ok) res.body else "ERROR: ${res.body}"
            }.getOrElse { "ERROR: ${it.message}" }
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else (if (zh) "热点已拉取" else "Loaded"), !out.startsWith("ERROR:"))
            out
        }
        "git_status" -> runCatching {
            app.workspaces.withScope(wsId) { app.harness.runtimes.runGit("git_status", emptyMap()).body }
        }.getOrElse { "ERROR: ${it.message}" }
        "git_log" -> runCatching {
            app.workspaces.withScope(wsId) { app.harness.runtimes.runGit("git_log", mapOf("limit" to argInt("limit", 10))).body }
        }.getOrElse { "ERROR: ${it.message}" }
        "github_repo" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Repo", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.repoInfo(ctx, repo)
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else (if (zh) "仓库信息已读取" else "Repo fetched"), !out.startsWith("ERROR:"))
            out
        }
        "github_issues" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Issues", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listIssues(ctx, repo, argStr("state").ifBlank { "open" }, argInt("limit", 10))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Issues loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_prs" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub PRs", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listPrs(ctx, repo, argStr("state").ifBlank { "open" }, argInt("limit", 10))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "PRs loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_releases" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Releases", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listReleases(ctx, repo, argInt("limit", 6))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Releases loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_ci" -> {
            val repo = argStr("repo")
            val actId = recordDruleActivity("GitHub Actions", repo.ifBlank { GitHubConnectorEngine.defaultRepo(ctx) }, "running", "web")
            val out = GitHubConnectorEngine.listCiRuns(ctx, repo, argInt("limit", 8))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "CI runs loaded", !out.startsWith("ERROR:"))
            out
        }
        "github_read_file" -> {
            val repo = argStr("repo")
            val path = argStr("path")
            val actId = recordDruleActivity("GitHub File", "$repo:$path".take(64), "running", "file")
            val out = GitHubConnectorEngine.readFile(ctx, repo, path, argStr("ref"))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "File read", !out.startsWith("ERROR:"))
            out
        }
        "github_search" -> {
            val q = argStr("query")
            val actId = recordDruleActivity("GitHub Search", q.take(64), "running", "web")
            val out = GitHubConnectorEngine.search(ctx, q, argStr("type").ifBlank { "repositories" }, argInt("limit", 8))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Search done", !out.startsWith("ERROR:"))
            out
        }
        "github_notifications" -> {
            val actId = recordDruleActivity("GitHub Notifs", if (zh) "未读通知" else "Unread", "running", "notif")
            val out = GitHubConnectorEngine.notifications(ctx, argInt("limit", 10))
            finishDruleActivity(actId, if (out.startsWith("ERROR:")) out.take(80) else "Loaded", !out.startsWith("ERROR:"))
            out
        }
        "add_watcher" -> {
            val url = argStr("url")
            val title = argStr("title").ifBlank { url.take(36) }
            val kind = argStr("kind").ifBlank { if (url.startsWith("github://", true) || url.contains("github.com/", true)) "github" else "web" }
            if (url.isBlank()) return "ERROR: watcher url is required (e.g. github://owner/repo/releases or https://...)"
            if (DruleSentinelGate.shouldFreezeForTier("add_watcher", cfg.sandboxMode, url)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "新增盯防项" else "Add watcher",
                    toolName = "add_watcher",
                    targetSummary = "$title ($url)",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused adding watcher '$title'."
            }
            val w = DruleWatcher(
                id = "dw_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                title = title,
                kind = kind,
                url = url,
                keyword = argStr("keyword"),
                intervalMinutes = argInt("intervalMinutes", 60).coerceIn(15, 1440),
                enabled = true
            )
            addOrUpdateDruleWatcher(w)
            val saved = app.drule.snapshot().watchers.any { it.id == w.id }
            if (!saved) {
                val err = app.drule.lastSaveError.ifBlank { "watcher did not persist" }
                emitReceipt(makeReceipt("add_watcher", title, ok = false, error = err))
                return "ERROR: $err"
            }
            recordDruleActivity(if (zh) "新增盯防" else "Added watcher", title, "done", "routine")
            emitReceipt(makeReceipt("add_watcher", title, before = "", after = url, ok = true, undoKind = "add_watcher", undoPayload = mapOf("id" to w.id)))
            "OK: added watcher id=${w.id} title='$title' url=$url kind=$kind"
        }
        "list_watchers" -> {
            val list = app.drule.snapshot().watchers
            if (list.isEmpty()) "No watchers configured yet."
            else list.joinToString("\n") { "- id=${it.id} title=${it.title} kind=${it.kind} url=${it.url} enabled=${it.enabled} last=${it.lastSummary}" }
        }
        "delete_watcher" -> {
            val id = argStr("id")
            if (id.isBlank()) return "ERROR: delete_watcher requires 'id'"
            val targetWatcher = app.drule.snapshot().watchers.firstOrNull { it.id == id }
                ?: return "ERROR: watcher not found (id=$id)".also {
                    emitReceipt(makeReceipt("delete_watcher", id, ok = false, error = it))
                }
            // Irreversible deletion requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除盯防项" else "Delete watcher",
                toolName = "delete_watcher",
                targetSummary = "${targetWatcher.title} ($id)",
                args = mapOf("id" to id),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for deleting watcher '${targetWatcher.title}' ($id)."
        }
        "add_routine" -> {
            val title = argStr("title")
            if (title.isBlank()) return "ERROR: add_routine requires a non-empty 'title'"
            if (DruleSentinelGate.shouldFreezeForTier("add_routine", cfg.sandboxMode, title)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "创建定时例程" else "Create routine",
                    toolName = "add_routine",
                    targetSummary = title,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused creating routine '$title'. Waiting for user Allow once."
            }
            val prompt = argStr("prompt").ifBlank { title }
            val h = argInt("hour", 9)
            val m = argInt("minute", 0)
            val iv = argInt("intervalMinutes", 0)
            val once = argBool(args, "oneShot", false)
            val trig = (args["triggerAtMs"] as? Number)?.toLong() ?: args["triggerAtMs"]?.toString()?.toLongOrNull() ?: 0L
            val created = addDruleRoutineReturning(title, prompt, h, m, iv, once, trig)
            val added = app.drule.snapshot().routines.firstOrNull { it.id == created.id }
            if (added == null) {
                val err = app.drule.lastSaveError.ifBlank { "routine did not persist" }
                emitReceipt(makeReceipt("add_routine", title, ok = false, error = err))
                return "ERROR: $err"
            }
            emitReceipt(makeReceipt("add_routine", title, after = if (iv > 0) "every ${iv}m" else DruleSchedulePlanner.formatHm(h, m), ok = true, undoKind = "add_routine", undoPayload = mapOf("id" to added.id)))
            "OK: added routine id=${added.id} title='$title' (${if (iv > 0) "every ${iv}m" else DruleSchedulePlanner.formatHm(h, m)}${if (once) " once" else ""})"
        }
        "list_routines" -> {
            val list = app.drule.snapshot().routines
            if (list.isEmpty()) "No custom routines yet."
            else list.joinToString("\n") { "- id=${it.id} title=${it.title} enabled=${it.enabled} time=${if (it.intervalMinutes > 0) "${it.intervalMinutes}m" else DruleSchedulePlanner.formatHm(it.hour, it.minute)} last=${it.lastSummary}" }
        }
        "toggle_routine" -> {
            val id = argStr("id")
            val en = argBool(args, "enabled", true)
            val existing = app.drule.snapshot().routines.firstOrNull { it.id == id }
                ?: return "ERROR: routine not found (id=$id)".also {
                    emitReceipt(makeReceipt("toggle_routine", id, ok = false, error = it))
                }
            if (DruleSentinelGate.shouldFreezeForTier("toggle_routine", cfg.sandboxMode, id)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "开关定时例程" else "Toggle routine",
                    toolName = "toggle_routine",
                    targetSummary = "${existing.title} -> $en",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused toggling routine '$id'."
            }
            val ok = toggleDruleRoutine(id, en)
            if (!ok) {
                val err = "ERROR: routine not found or failed to save (id=$id)"
                emitReceipt(makeReceipt("toggle_routine", existing.title, ok = false, error = err))
                return err
            }
            emitReceipt(
                makeReceipt(
                    tool = "toggle_routine",
                    target = existing.title,
                    before = if (existing.enabled) "on" else "off",
                    after = if (en) "on" else "off",
                    ok = true,
                    undoKind = "toggle_routine",
                    undoPayload = mapOf("id" to id, "enabled" to existing.enabled)
                )
            )
            "OK: routine $id enabled=$en"
        }
        "delete_routine" -> {
            val id = argStr("id")
            if (id.isBlank()) return "ERROR: delete_routine requires 'id'"
            val targetRt = app.drule.snapshot().routines.firstOrNull { it.id == id }
                ?: return "ERROR: routine not found (id=$id)".also {
                    emitReceipt(makeReceipt("delete_routine", id, ok = false, error = it))
                }
            // Irreversible deletion requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除定时例程" else "Delete routine",
                toolName = "delete_routine",
                targetSummary = "${targetRt.title} ($id)",
                args = mapOf("id" to id),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for deleting routine '${targetRt.title}' ($id)."
        }
        "list_memories" -> {
            val list = app.drule.snapshot().memories
            if (list.isEmpty()) "No Drule memories saved yet."
            else list.joinToString("\n") { m ->
                "- id=${m.id} kind=${m.kind} pinned=${m.pinned} title=${m.title} detail=${m.detail.take(180)}"
            }
        }
        "save_memory" -> {
            val kind = DruleMemoryV2.normalizeKind(argStr("kind").ifBlank { "fact" })
            val title = argStr("title")
            val detail = argStr("detail").ifBlank { title }
            val pinned = argBool(args, "pinned", false)
            val tags = (args["tags"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank)?.take(24) }
                ?: argStr("tags").split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }.take(8)
            if (detail.isBlank()) return "ERROR: save_memory requires non-empty 'detail' or 'title'"
            if (DruleSentinelGate.shouldFreezeForTier("save_memory", cfg.sandboxMode, title)) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "保存个人记忆" else "Save memory",
                    toolName = "save_memory",
                    targetSummary = title.ifBlank { detail.take(48) },
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused saving memory."
            }
            val memTitle = title.ifBlank { detail.take(24) }
            val existing = app.drule.snapshot().memories
            val conflict = DruleMemoryV2.findConflict(existing, kind, memTitle, detail)
            if (cfg.memoryDraftReviewEnabled || conflict != null) {
                val draft = DruleMemoryDraft(
                    id = "dmd_${System.currentTimeMillis().toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                    kind = kind,
                    title = memTitle,
                    detail = detail,
                    source = "user_chat",
                    confidence = 0.85f,
                    conflictId = conflict?.id.orEmpty(),
                    conflictTitle = conflict?.title.orEmpty(),
                    tags = tags
                )
                app.drule.update { cur -> cur.copy(memoryDrafts = (listOf(draft) + cur.memoryDrafts).take(40)) }
                refreshDrule()
                emitReceipt(makeReceipt("save_memory", memTitle, before = conflict?.title.orEmpty(), after = if (zh) "待审核草稿" else "Pending draft", ok = true))
                return "PENDING_DRAFT: Queued memory draft '${draft.title}' (${draft.id})${if (conflict != null) " — conflicts with '${conflict.title}'" else ""}. Ask user to confirm or edit in Memory tab."
            }
            val now = System.currentTimeMillis()
            val item = DruleMemoryItem(
                id = "dm_${now.toString(36)}_${(System.nanoTime() and 0xFFFF).toString(36)}",
                kind = kind,
                title = memTitle,
                detail = detail,
                updatedAt = now,
                source = "user_chat",
                confidence = 0.95f,
                lastUsedAt = now,
                pinned = pinned,
                workspaceId = wsId,
                tags = tags
            )
            addOrUpdateDruleMemory(item)
            val saved = app.drule.snapshot().memories.any { it.id == item.id }
            if (!saved) {
                val err = app.drule.lastSaveError.ifBlank { "memory did not persist" }
                emitReceipt(makeReceipt("save_memory", item.title, ok = false, error = err))
                return "ERROR: $err"
            }
            recordDruleActivity(if (zh) "记住新信息" else "Saved memory", item.title, "done", "memory")
            emitReceipt(makeReceipt("save_memory", item.title, after = detail.take(60), ok = true, undoKind = "save_memory", undoPayload = mapOf("id" to item.id)))
            "OK: saved memory id=${item.id} title='${item.title}'"
        }
        "delete_memory" -> {
            val id = argStr("id")
            if (id.isBlank()) return "ERROR: delete_memory requires 'id'"
            val targetMem = app.drule.snapshot().memories.firstOrNull { it.id == id }
                ?: return "ERROR: memory not found (id=$id)".also {
                    emitReceipt(makeReceipt("delete_memory", id, ok = false, error = it))
                }
            // Irreversible deletion requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "删除个人记忆" else "Delete memory",
                toolName = "delete_memory",
                targetSummary = "${targetMem.title} ($id)",
                args = mapOf("id" to id),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for deleting memory '${targetMem.title}' ($id)."
        }
        "check_quotas" -> {
            val actId = recordDruleActivity(if (zh) "查询各后端额度" else "Check quotas", if (zh) "读取 DSH/Codex/Agy/API 余额" else "Probing accounts", "running", "quota")
            val q = formatAllQuotasSummary(zh)
            finishDruleActivity(actId, if (zh) "已读取最新额度" else "Quotas read", true)
            q
        }
        "delegate_to_group" -> {
            val t = argStr("title")
            val msg = argStr("message")
            if (t.isBlank() && msg.isBlank()) return "ERROR: delegate_to_group requires 'title' or 'message'"
            // External cross-chat dispatch always requires Sentinel confirmation across ALL tiers.
            freezeAndNotifySentinel(
                taskTitle = if (zh) "转发到群聊" else "Delegate to group",
                toolName = "delegate_to_group",
                targetSummary = t.ifBlank { msg.take(60) },
                args = mapOf("title" to t, "message" to msg),
                workspaceId = wsId,
                cardsOut = cardsOut
            )
            "PAUSED_SENTINEL: Created Sentinel confirmation card for forwarding '$t' to group chat."
        }
        else -> "ERROR: unknown action '$normTool'"
    }
}
