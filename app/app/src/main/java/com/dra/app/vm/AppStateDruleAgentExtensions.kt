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

fun AppState.addDruleRoutine(
    title: String,
    prompt: String,
    hour: Int,
    minute: Int,
    intervalMinutes: Int = 0,
    oneShot: Boolean = false,
    triggerAtMs: Long = 0L
) {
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
        id = "rt_${now.toString(36)}",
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
}

fun AppState.toggleDruleRoutine(id: String, enabled: Boolean) {
    app.drule.update { cur -> cur.copy(routines = cur.routines.map { if (it.id == id) it.copy(enabled = enabled) else it }) }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    refreshDrule()
}

fun AppState.deleteDruleRoutine(id: String) {
    app.drule.update { cur -> cur.copy(routines = cur.routines.filterNot { it.id == id }) }
    runCatching { DruleProactiveScheduler.sync(ctx) }
    refreshDrule()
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

/**
 * Executes a previously frozen Sentinel action once the user explicitly approves it (`允许一次`).
 * Strictly uses the `workspaceId` captured at freeze time (never today's switched workspace).
 */
internal fun AppState.executeApprovedDruleSentinel(card: DruleCard.SentinelGateCard): String {
    val zh = isZh()
    val tool = card.actionTool.ifBlank { card.toolName }.trim().lowercase()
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
            val p = parsedArgs["path"]?.toString()?.trim().orEmpty().ifBlank { card.targetSummary.trim() }
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return if (zh) "路径越界或指向根目录，已中止" else "Path outside workspace or root"
            if (!f.exists()) return if (zh) "文件已不存在：$p" else "File not found: $p"
            if (f.isDirectory) return if (zh) "拒绝删除目录：$p" else "Refused to delete directory: $p"
            val ok = f.delete()
            if (ok) {
                if (zh) "已按单次授权删除：$p" else "Deleted once: $p"
            } else {
                if (zh) "删除失败：$p" else "Failed to delete: $p"
            }
        }
        "write_workspace_file" -> {
            val p = parsedArgs["path"]?.toString()?.trim().orEmpty()
            val content = parsedArgs["content"]?.toString().orEmpty()
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return if (zh) "路径越界，已中止" else "Path outside workspace"
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                if (zh) "已按单次授权写入：$p (${content.length} 字符)" else "Wrote once: $p"
            }.getOrElse { if (zh) "写入失败：${it.message}" else "Write failed: ${it.message}" }
        }
        "edit_workspace_file" -> {
            val p = parsedArgs["path"]?.toString()?.trim().orEmpty()
            val target = parsedArgs["target"]?.toString().orEmpty()
            val repl = parsedArgs["replacement"]?.toString().orEmpty()
            if (target.isEmpty()) return if (zh) "原文片段为空，已中止" else "Empty target snippet"
            val f = safeWorkspaceTarget(wsRoot, p, allowRoot = false) ?: return if (zh) "路径越界，已中止" else "Path outside workspace"
            if (!f.isFile) return if (zh) "文件不存在：$p" else "File not found: $p"
            runCatching {
                val raw = f.readText(Charsets.UTF_8)
                val idx = raw.indexOf(target)
                if (idx < 0) return@runCatching if (zh) "未找到原文片段：$p" else "Target snippet not found"
                val updated = raw.substring(0, idx) + repl + raw.substring(idx + target.length)
                f.writeText(updated, Charsets.UTF_8)
                if (zh) "已按单次授权编辑：$p" else "Edited once: $p"
            }.getOrElse { if (zh) "编辑失败：${it.message}" else "Edit failed: ${it.message}" }
        }
        "rename_self" -> {
            val newName = parsedArgs["name"]?.toString()?.trim().orEmpty().ifBlank { druleState.config.assistantName }
            updateDruleIdentity(
                assistantName = newName,
                userCallName = parsedArgs["callName"]?.toString(),
                toneStyle = parsedArgs["tone"]?.toString()?.takeIf { it in setOf("calm", "crisp", "warm") },
                customPersona = parsedArgs["persona"]?.toString()
            )
            if (zh) "已按单次授权更新名称：$newName" else "Updated identity once: $newName"
        }
        "add_routine" -> {
            val title = parsedArgs["title"]?.toString().orEmpty().ifBlank { card.taskTitle }
            val prompt = parsedArgs["prompt"]?.toString().orEmpty().ifBlank { title }
            val h = (parsedArgs["hour"] as? Number)?.toInt() ?: 9
            val m = (parsedArgs["minute"] as? Number)?.toInt() ?: 0
            val iv = (parsedArgs["intervalMinutes"] as? Number)?.toInt() ?: 0
            val once = (parsedArgs["oneShot"] as? Boolean) ?: false
            val trig = (parsedArgs["triggerAtMs"] as? Number)?.toLong() ?: 0L
            addDruleRoutine(title, prompt, h, m, iv, once, trig)
            if (zh) "已按单次授权创建例程：$title" else "Created routine once: $title"
        }
        "toggle_routine" -> {
            val id = parsedArgs["id"]?.toString().orEmpty()
            val en = (parsedArgs["enabled"] as? Boolean) ?: true
            toggleDruleRoutine(id, en)
            if (zh) "已按单次授权更新例程状态" else "Toggled routine once"
        }
        "delete_routine" -> {
            val id = parsedArgs["id"]?.toString().orEmpty()
            deleteDruleRoutine(id)
            if (zh) "已按单次授权删除例程" else "Deleted routine once"
        }
        "save_memory" -> {
            val kind = parsedArgs["kind"]?.toString().orEmpty().ifBlank { "fact" }
            val title = parsedArgs["title"]?.toString().orEmpty()
            val detail = parsedArgs["detail"]?.toString().orEmpty().ifBlank { title }
            addOrUpdateDruleMemory(DruleMemoryItem("dm_${System.currentTimeMillis().toString(36)}", kind, title.ifBlank { detail.take(24) }, detail))
            if (zh) "已按单次授权保存记忆" else "Saved memory once"
        }
        "delete_memory" -> {
            deleteDruleMemory(parsedArgs["id"]?.toString().orEmpty())
            if (zh) "已按单次授权删除记忆" else "Deleted memory once"
        }
        "delegate_to_group" -> {
            val t = parsedArgs["title"]?.toString().orEmpty()
            val msg = parsedArgs["message"]?.toString().orEmpty()
            scope.launch(Dispatchers.Main) { delegateDruleCardToGroup(t, msg) }
            if (zh) "已按单次授权转发群聊：$t" else "Forwarded to group once: $t"
        }
        "summarize_notifications" -> {
            val ok = DruleProactiveScheduler.summarizeNotificationsSync(ctx, force = true)
            if (ok) (if (zh) "已按单次授权汇总通知" else "Summarized notifications once")
            else (if (zh) "暂无可汇总通知" else "Inbox empty")
        }
        else -> if (zh) "已记录单次授权（无附加可执行参数）" else "Approved once"
    }
    recordDruleActivity(
        title = if (zh) "单次授权已执行" else "Approved action executed",
        summary = out,
        status = "done",
        iconKind = "sentinel"
    )
    return out
}

internal fun AppState.executeDruleAction(
    act: DruleActionCall,
    wsId: String,
    zh: Boolean,
    fileChangesOut: MutableList<TurnFileChange>,
    cardsOut: MutableList<DruleCard>
): String {
    val args = act.args
    val wsRoot = app.workspaces.dirForWorkspace(wsId)
    val cfg = app.drule.snapshot().config
    fun argStr(k: String): String = args[k]?.toString()?.trim().orEmpty()
    fun argInt(k: String, def: Int): Int = (args[k] as? Number)?.toInt() ?: args[k]?.toString()?.toIntOrNull() ?: def
    val liveKind = when (act.tool) {
        "read_notifications", "summarize_notifications" -> "notif"
        "list_workspace_files", "read_workspace_file", "write_workspace_file", "edit_workspace_file" -> "file"
        "delete_workspace_file" -> "sentinel"
        "web_fetch" -> "web"
        "check_quotas" -> "quota"
        "add_routine", "toggle_routine", "delete_routine", "list_routines" -> "routine"
        "save_memory", "delete_memory" -> "memory"
        "delegate_to_group" -> "group"
        "rename_self" -> "persona"
        else -> "thinking"
    }
    scope.launch(Dispatchers.Main.immediate) { druleLiveToolKind = liveKind }
    DynamicIslandBridge.updateDruleLiveIsland(ctx, cfg.assistantName, if (zh) "正在处理：${act.tool}" else act.tool, true)

    return when (act.tool) {
        "rename_self" -> {
            val newName = argStr("name").ifBlank { cfg.assistantName }
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "修改助手设定" else "Update identity",
                    toolName = "rename_self",
                    targetSummary = "${cfg.assistantName} → $newName",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused renaming assistant to '$newName'."
            }
            val newCall = args["callName"]?.toString()
            val newTone = args["tone"]?.toString()?.takeIf { it in setOf("calm", "crisp", "warm") }
            val newPersona = args["persona"]?.toString()
            val actId = recordDruleActivity(if (zh) "修改自身设定" else "Update identity", "${cfg.assistantName} → $newName", "running", "persona")
            updateDruleIdentity(assistantName = newName, userCallName = newCall, toneStyle = newTone, customPersona = newPersona)
            finishDruleActivity(actId, if (zh) "名字已改为 $newName" else "Renamed to $newName", true)
            "OK: assistantName=$newName, userCallName=${newCall ?: cfg.userCallName}, tone=${newTone ?: cfg.toneStyle}"
        }
        "read_notifications" -> {
            val actId = recordDruleActivity(if (zh) "读取当前通知" else "Read notifications", if (zh) "静默扫描通知栏与本地收件箱" else "Scanning shade & inbox", "running", "notif")
            if (!DruleNotificationListenerService.isAccessGranted(ctx)) {
                finishDruleActivity(actId, if (zh) "未开启系统通知读取权限" else "Notification access missing", false)
                return "ERROR: OS Notification Listener permission is not enabled yet. Tell the user to open Drule Control Center -> 守卫 -> enable Notification Listener."
            }
            val (added, total) = DruleNotificationListenerService.pullActiveNotificationsNow(ctx)
            val limit = argInt("limit", 40).coerceIn(1, 200)
            val incSum = (args["includeSummarized"] as? Boolean) ?: true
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
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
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
            val actId = recordDruleActivity(if (existed) (if (zh) "更新文件" else "Update file") else (if (zh) "创建文件" else "Create file"), p, "running", "file")
            runCatching {
                f.parentFile?.mkdirs()
                f.writeText(content, Charsets.UTF_8)
                val rel = f.relativeTo(wsRoot).path.replace('\\', '/')
                fileChangesOut.add(TurnFileChange(path = rel, op = if (existed) "modify" else "create", adds = content.lines().size, dels = 0))
                finishDruleActivity(actId, "$rel (${content.length} chars)", true)
                "OK: wrote $rel (${content.length} chars)"
            }.getOrElse {
                finishDruleActivity(actId, it.message.orEmpty(), false)
                "ERROR: ${it.message}"
            }
        }
        "edit_workspace_file" -> {
            val p = argStr("path")
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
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
                return "ERROR: target snippet not found in $p"
            }
            val updated = raw.substring(0, idx) + repl + raw.substring(idx + target.length)
            f.writeText(updated, Charsets.UTF_8)
            val rel = f.relativeTo(wsRoot).path.replace('\\', '/')
            fileChangesOut.add(TurnFileChange(path = rel, op = "modify", adds = repl.lines().size, dels = target.lines().size))
            finishDruleActivity(actId, "$rel 已更新", true)
            "OK: edited $rel"
        }
        "delete_workspace_file", "delete_file" -> {
            val p = argStr("path")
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
            val title = argStr("title").ifBlank { argStr("url").take(36) }
            val url = argStr("url")
            val kind = argStr("kind").ifBlank { if (url.startsWith("github://", true) || url.contains("github.com/", true)) "github" else "web" }
            if (url.isBlank()) return "ERROR: watcher url is required (e.g. github://owner/repo/releases or https://...)"
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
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
                id = "dw_${System.currentTimeMillis().toString(36)}",
                title = title,
                kind = kind,
                url = url,
                keyword = argStr("keyword"),
                intervalMinutes = argInt("intervalMinutes", 60).coerceIn(15, 1440),
                enabled = true
            )
            addOrUpdateDruleWatcher(w)
            recordDruleActivity(if (zh) "新增盯防" else "Added watcher", title, "done", "routine")
            "OK: added watcher id=${w.id} title='$title' url=$url kind=$kind"
        }
        "list_watchers" -> {
            val list = app.drule.snapshot().watchers
            if (list.isEmpty()) "No watchers configured yet."
            else list.joinToString("\n") { "- id=${it.id} title=${it.title} kind=${it.kind} url=${it.url} enabled=${it.enabled} last=${it.lastSummary}" }
        }
        "delete_watcher" -> {
            val id = argStr("id")
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "删除盯防项" else "Delete watcher",
                    toolName = "delete_watcher",
                    targetSummary = id,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused deleting watcher '$id'."
            }
            deleteDruleWatcher(id)
            "OK: deleted watcher $id"
        }
        "add_routine" -> {
            val title = argStr("title")
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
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
            val once = (args["oneShot"] as? Boolean) ?: false
            val trig = (args["triggerAtMs"] as? Number)?.toLong() ?: 0L
            addDruleRoutine(title, prompt, h, m, iv, once, trig)
            "OK: added routine '$title' (${if (iv > 0) "every ${iv}m" else DruleSchedulePlanner.formatHm(h, m)}${if (once) " once" else ""})"
        }
        "list_routines" -> {
            val list = app.drule.snapshot().routines
            if (list.isEmpty()) "No custom routines yet."
            else list.joinToString("\n") { "- id=${it.id} title=${it.title} enabled=${it.enabled} time=${if (it.intervalMinutes > 0) "${it.intervalMinutes}m" else DruleSchedulePlanner.formatHm(it.hour, it.minute)} last=${it.lastSummary}" }
        }
        "toggle_routine" -> {
            val id = argStr("id")
            val en = (args["enabled"] as? Boolean) ?: true
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "开关定时例程" else "Toggle routine",
                    toolName = "toggle_routine",
                    targetSummary = "$id -> $en",
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused toggling routine '$id'."
            }
            toggleDruleRoutine(id, en)
            "OK: routine $id enabled=$en"
        }
        "delete_routine" -> {
            val id = argStr("id")
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "删除定时例程" else "Delete routine",
                    toolName = "delete_routine",
                    targetSummary = id,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused deleting routine '$id'."
            }
            deleteDruleRoutine(id)
            "OK: deleted routine $id"
        }
        "save_memory" -> {
            val kind = argStr("kind").ifBlank { "fact" }
            val title = argStr("title")
            val detail = argStr("detail").ifBlank { title }
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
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
            addOrUpdateDruleMemory(DruleMemoryItem("dm_${System.currentTimeMillis().toString(36)}", kind, title.ifBlank { detail.take(24) }, detail))
            recordDruleActivity(if (zh) "记住新信息" else "Saved memory", title.ifBlank { detail.take(30) }, "done", "memory")
            "OK: saved memory '$title'"
        }
        "delete_memory" -> {
            val id = argStr("id")
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "删除个人记忆" else "Delete memory",
                    toolName = "delete_memory",
                    targetSummary = id,
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused deleting memory."
            }
            deleteDruleMemory(id)
            "OK: deleted memory"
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
            if (cfg.sandboxMode == SandboxMode.READ_ONLY.wireId) {
                freezeAndNotifySentinel(
                    taskTitle = if (zh) "转发到群聊" else "Delegate to group",
                    toolName = "delegate_to_group",
                    targetSummary = t.ifBlank { msg.take(60) },
                    args = args,
                    workspaceId = wsId,
                    cardsOut = cardsOut
                )
                return "PAUSED_SENTINEL: Read-only mode paused forwarding to group chat."
            }
            scope.launch(Dispatchers.Main) { delegateDruleCardToGroup(t, msg) }
            recordDruleActivity(if (zh) "转发到群聊" else "Sent to group", t, "done", "group")
            "OK: forwarded to group chat '$t'"
        }
        else -> "ERROR: unknown action '${act.tool}'"
    }
}
