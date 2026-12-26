package com.dra.app.harness

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dra.app.DraApp
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionEntry
import com.dra.app.vm.refreshSessions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class ScheduledTask(
    val id: String,
    val title: String,
    val kind: String = "daily_briefing", // "daily_briefing" | "web_watch" | "custom"
    val prompt: String = "",
    val watchUrl: String = "",
    val intervalMinutes: Int = 720, // min 15 for Android WorkManager
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
    val lastHash: String = "",
    val lastSummary: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val notifyAlways: Boolean = false,
    val sessionId: String = ""
) {
    fun effectiveSessionId(): String = sessionId.ifBlank { "auto_chat_$id" }
}

/**
 * Persistent background automation scheduler backed by dual triggers:
 * 1. `AlarmManager` (`setExactAndAllowWhileIdle` / `setAndAllowWhileIdle`) to pierce Doze/OEM standby
 *    and reliably wake the app even after the user exits to background or swipes the app away;
 * 2. `WorkManager` (`PeriodicWorkRequest` + expedited `OneTimeWorkRequest` with ForegroundInfo + WakeLock)
 *    for reliable network/AI execution, chat persistence, and high-priority notification delivery.
 */
class AutomationScheduler(private val ctx: Context) {
    private val file = File(ctx.filesDir, "automation/tasks.json").apply { parentFile?.mkdirs() }
    private val lock = Any()
    private val tasks = ArrayList<ScheduledTask>()

    init { load() }

    private fun load() = synchronized(lock) {
        tasks.clear()
        if (!file.isFile) return
        val arr = JsonCodec.parseList(runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("[]"))
        for (raw in arr) {
            val m = raw as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) continue
            tasks.add(
                ScheduledTask(
                    id = id,
                    title = HarnessCore.mapStr(m, "title", "定时任务"),
                    kind = HarnessCore.mapStr(m, "kind", "custom"),
                    prompt = HarnessCore.mapStr(m, "prompt"),
                    watchUrl = HarnessCore.mapStr(m, "watchUrl"),
                    intervalMinutes = HarnessCore.mapInt(m, "intervalMinutes", 720).coerceIn(15, 10080),
                    enabled = HarnessCore.mapBool(m, "enabled", true),
                    lastRunAt = (m["lastRunAt"] as? Number)?.toLong() ?: 0L,
                    lastHash = HarnessCore.mapStr(m, "lastHash"),
                    lastSummary = HarnessCore.mapStr(m, "lastSummary"),
                    createdAt = (m["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis(),
                    notifyAlways = HarnessCore.mapBool(m, "notifyAlways", false),
                    sessionId = HarnessCore.mapStr(m, "sessionId")
                )
            )
        }
    }

    private fun save() {
        val out = tasks.map { t ->
            linkedMapOf(
                "id" to t.id,
                "title" to t.title,
                "kind" to t.kind,
                "prompt" to t.prompt,
                "watchUrl" to t.watchUrl,
                "intervalMinutes" to t.intervalMinutes,
                "enabled" to t.enabled,
                "lastRunAt" to t.lastRunAt,
                "lastHash" to t.lastHash,
                "lastSummary" to t.lastSummary,
                "createdAt" to t.createdAt,
                "notifyAlways" to t.notifyAlways,
                "sessionId" to t.effectiveSessionId()
            )
        }
        file.writeText(JsonCodec.write(out), Charsets.UTF_8)
    }

    fun list(): List<ScheduledTask> = synchronized(lock) {
        tasks.sortedByDescending { it.createdAt }
    }

    fun get(id: String): ScheduledTask? = synchronized(lock) { tasks.firstOrNull { it.id == id } }

    fun addOrUpdate(
        title: String,
        kind: String,
        prompt: String,
        watchUrl: String = "",
        intervalMinutes: Int = 720,
        id: String? = null,
        notifyAlways: Boolean = false
    ): ScheduledTask {
        val cleanInterval = intervalMinutes.coerceIn(15, 10080)
        val item = synchronized(lock) {
            val idx = if (!id.isNullOrBlank()) tasks.indexOfFirst { it.id == id } else -1
            if (idx >= 0) {
                val updated = tasks[idx].copy(
                    title = title.trim().ifBlank { tasks[idx].title },
                    kind = kind.ifBlank { "custom" },
                    prompt = prompt.trim(),
                    watchUrl = watchUrl.trim(),
                    intervalMinutes = cleanInterval,
                    notifyAlways = notifyAlways
                )
                tasks[idx] = updated
                save()
                updated
            } else {
                val newId = "auto_${System.currentTimeMillis().toString(36)}_${tasks.size + 1}"
                val created = ScheduledTask(
                    id = newId,
                    title = title.trim().ifBlank { "定时任务 ${tasks.size + 1}" },
                    kind = kind.ifBlank { "custom" },
                    prompt = prompt.trim(),
                    watchUrl = watchUrl.trim(),
                    intervalMinutes = cleanInterval,
                    enabled = true,
                    notifyAlways = notifyAlways,
                    sessionId = "auto_chat_$newId"
                )
                tasks.add(created)
                save()
                created
            }
        }
        syncSchedule(item)
        return item
    }

    fun toggle(id: String, enabled: Boolean): ScheduledTask? {
        val updated = synchronized(lock) {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx < 0) return null
            val next = tasks[idx].copy(enabled = enabled)
            tasks[idx] = next
            save()
            next
        }
        syncSchedule(updated)
        return updated
    }

    fun delete(id: String): Boolean {
        val removed = synchronized(lock) {
            val ok = tasks.removeAll { it.id == id }
            if (ok) save()
            ok
        }
        if (removed) {
            runCatching { WorkManager.getInstance(ctx).cancelUniqueWork("dra_auto_$id") }
            runCatching { WorkManager.getInstance(ctx).cancelUniqueWork("dra_auto_now_$id") }
            cancelAlarm(id)
        }
        return removed
    }

    fun recordRunResult(id: String, summary: String, newHash: String? = null) {
        synchronized(lock) {
            val idx = tasks.indexOfFirst { it.id == id }
            if (idx < 0) return
            val old = tasks[idx]
            tasks[idx] = old.copy(
                lastRunAt = System.currentTimeMillis(),
                lastHash = newHash ?: old.lastHash,
                lastSummary = summary.take(1200)
            )
            save()
        }
    }

    fun syncAllWorkManager() {
        list().forEach { syncSchedule(it) }
    }

    private fun syncSchedule(task: ScheduledTask) {
        syncWorkManager(task)
        if (task.enabled) scheduleNextAlarm(task) else cancelAlarm(task.id)
    }

    private fun syncWorkManager(task: ScheduledTask) {
        runCatching {
            val wm = WorkManager.getInstance(ctx)
            val uniqueName = "dra_auto_${task.id}"
            if (!task.enabled) {
                wm.cancelUniqueWork(uniqueName)
                return
            }
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<DraAutomationWorker>(
                task.intervalMinutes.toLong().coerceAtLeast(15L),
                TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setInputData(
                    Data.Builder()
                        .putString("task_id", task.id)
                        .putString("source", "periodic")
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(uniqueName, ExistingPeriodicWorkPolicy.UPDATE, req)
        }
    }

    private fun alarmPendingIntent(taskId: String): PendingIntent {
        val intent = Intent(ctx, AutomationAlarmReceiver::class.java).apply {
            action = ACTION_RUN_SCHEDULED_TASK
            putExtra(EXTRA_TASK_ID, taskId)
        }
        val reqCode = 4000 + (taskId.hashCode() and 0x7FFF)
        return PendingIntent.getBroadcast(
            ctx,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun scheduleNextAlarm(task: ScheduledTask, nowMs: Long = System.currentTimeMillis()) {
        if (!task.enabled) {
            cancelAlarm(task.id)
            return
        }
        runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val triggerAt = computeNextTriggerAtMs(task, nowMs)
            val pi = alarmPendingIntent(task.id)
            val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
            } else true
            when {
                canExact && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                else ->
                    am.setExact(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
    }

    fun cancelAlarm(taskId: String) {
        runCatching {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            am.cancel(alarmPendingIntent(taskId))
        }
    }

    fun triggerImmediateBackgroundWork(taskId: String, source: String = "alarm") {
        runCatching {
            val wm = WorkManager.getInstance(ctx)
            val req = OneTimeWorkRequestBuilder<DraAutomationWorker>()
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(
                    Data.Builder()
                        .putString("task_id", taskId)
                        .putString("source", source)
                        .build()
                )
                .build()
            wm.enqueueUniqueWork("dra_auto_now_$taskId", ExistingWorkPolicy.REPLACE, req)
        }
    }

    private fun resolveBackgroundLlmEndpoint(app: DraApp): LlmEndpointConfig? {
        val providers = app.byok.listProviders().filter { it.hasKey || it.isLocalNoKey }
        val (pid, mid) = app.byok.activeSelection()
        val p = providers.firstOrNull { it.id == pid } ?: providers.firstOrNull() ?: return null
        val model = mid.takeIf { it.isNotBlank() && (p.id == pid || p.models.contains(it)) }
            ?: p.models.firstOrNull().orEmpty()
        if (model.isBlank()) return null
        val url = ByokStore.normBase(p.baseUrl) + when (p.apiProtocol) {
            "anthropic-messages", "openai-responses" -> ""
            else -> "/chat/completions"
        }
        val cfg = p.configFor(model)
        val (_, effMax) = p.effectiveLimits(model)
        return LlmEndpointConfig(
            url = url,
            fallbackUrl = "",
            apiKeyOrBearer = p.apiKey,
            protocol = p.apiProtocol,
            modelId = model,
            effort = app.byok.effortLevel(),
            maxTokens = if (effMax < 0) 0 else effMax,
            deviceId = "open",
            reasoningEffortMap = if (cfg.reasoningOn) cfg.reasoningEfforts else emptyMap()
        )
    }

    private fun synthesizeWithLlm(
        app: DraApp,
        task: ScheduledTask,
        groundingContext: String
    ): String? {
        val ep = resolveBackgroundLlmEndpoint(app) ?: return null
        val nowFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date())
        val sys = "你是 Drawork 手机端后台定时任务助手。请基于提供的最新资料与任务要求，直接输出精炼、重点清晰、可直接阅读的中文简报或结论，不要寒暄废话。"
        val userPrompt = buildString {
            append("【定时任务】").append(task.title).append('\n')
            append("【触发时间】").append(nowFmt).append('\n')
            if (task.prompt.isNotBlank()) append("【任务要求】").append(task.prompt).append('\n')
            if (task.watchUrl.isNotBlank()) append("【目标网页】").append(task.watchUrl).append('\n')
            if (groundingContext.isNotBlank()) {
                append("\n【最新抓取参考资料】\n").append(groundingContext.take(6000))
            }
        }
        val messages = listOf<Map<String, Any?>>(
            mapOf("role" to "system", "content" to sys),
            mapOf("role" to "user", "content" to userPrompt)
        )
        val res = runCatching {
            app.gateway.streamChat(
                endpointUrl = ep.url,
                bearerOrKey = ep.apiKeyOrBearer,
                protocol = ep.protocol,
                modelId = ep.modelId,
                messages = messages,
                tools = emptyList(),
                effort = ep.effort,
                maxTokens = ep.maxTokens,
                deviceId = ep.deviceId,
                onTextDelta = {},
                onReasoningDelta = {},
                fallbackUrl = ep.fallbackUrl,
                reasoningEffortMap = ep.reasoningEffortMap,
                cancelKey = "auto_sched_${task.id}"
            )
        }.getOrNull() ?: return null
        return res.content.trim().takeIf { it.isNotBlank() }
    }

    private fun appendResultToChatSession(app: DraApp, task: ScheduledTask, messageBody: String): String {
        val sid = task.effectiveSessionId()
        val nowFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date())
        val existing = app.sessions.get(sid)
        val newMsg = ChatMessage(
            id = "auto_msg_${System.currentTimeMillis()}",
            role = "assistant",
            content = "### ⏰ ${task.title}（$nowFmt）\n\n$messageBody"
        )
        if (existing == null) {
            app.sessions.upsertExternal(
                SessionEntry(
                    id = sid,
                    title = "定时 · ${task.title}",
                    mode = "local",
                    workspaceId = app.workspaces.activeWorkspaceId(),
                    messages = listOf(newMsg),
                    updatedAt = System.currentTimeMillis()
                )
            )
        } else {
            app.sessions.update(sid) { cur ->
                cur.copy(
                    title = "定时 · ${task.title}",
                    messages = cur.messages + newMsg,
                    updatedAt = System.currentTimeMillis()
                )
            }
        }
        app.sessions.flushNow()
        runCatching {
            Handler(Looper.getMainLooper()).post {
                runCatching {
                    app.appState.refreshSessions()
                    app.appState.scheduledTasks = list()
                }
            }
        }
        return sid
    }

    private fun postTaskNotification(app: DraApp, task: ScheduledTask, title: String, body: String, sessionId: String) {
        val withSound = runCatching { app.avatarStore.soundEnabled() }.getOrDefault(true)
        val soundStyle = runCatching { app.avatarStore.soundStyle() }.getOrDefault(MessageSoundEngine.STYLE_CHIME)
        val withBadge = runCatching { app.avatarStore.badgeEnabled() }.getOrDefault(true)
        val badgeCount = runCatching {
            if (withBadge && !app.appState.appInForeground) {
                app.appState.incrementUnreadBadgeSafe()
            } else 1
        }.getOrDefault(1)
        DynamicIslandBridge.notifyEventWithSound(
            ctx = ctx,
            title = title,
            body = body.replace('\n', ' ').trim().take(120),
            sessionId = sessionId,
            badgeCount = badgeCount,
            withSound = withSound,
            withBadge = withBadge,
            openTaskPanel = false,
            notificationKey = "auto_${task.id}",
            soundStyle = soundStyle
        )
    }

    /**
     * Executes a single scheduled task synchronously on IO (called by AlarmManager->WorkManager,
     * Periodic WorkManager, and the "Run Now" button).
     */
    fun executeTaskSync(taskId: String, manual: Boolean = false): Pair<Boolean, String> {
        val task = get(taskId) ?: return false to "未找到定时任务: $taskId"
        val app = runCatching { DraApp.instance }.getOrNull() ?: return false to "应用引擎未初始化"
        // P1-17: Atomic in-flight guard prevents duplicate concurrent runs when AlarmManager and WorkManager fire together
        if (!inFlightTaskIds.add(taskId)) {
            return true to (task.lastSummary.ifBlank { "该定时任务正在执行中，已跳过并发重复触发" })
        }
        if (!manual && shouldSkipDuplicateRun(task.lastRunAt, task.intervalMinutes, System.currentTimeMillis())) {
            inFlightTaskIds.remove(taskId)
            scheduleNextAlarm(task)
            return true to (task.lastSummary.ifBlank { "本周期内已执行过，已跳过重复触发" })
        }
        val wl = runCatching {
            (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "drawork:AutoTask_${task.id}")
                ?.apply { setReferenceCounted(false); acquire(5L * 60L * 1000L) }
        }.getOrNull()
        return try {
            when (task.kind) {
                "web_watch" -> {
                    val targetUrl = task.watchUrl.ifBlank { task.prompt }
                    val fetched = app.net.webFetch(mapOf("url" to targetUrl))
                    if (!fetched.ok) {
                        val msg = "网页监控抓取失败（$targetUrl）：${fetched.body.take(180)}"
                        recordRunResult(task.id, msg)
                        val sid = appendResultToChatSession(app, task, msg)
                        postTaskNotification(app, task, "网页监控异常 · ${task.title}", msg, sid)
                        false to msg
                    } else {
                        // Strip volatile spill footer (contains System.currentTimeMillis() filename) before hashing
                        val stripped = fetched.body
                            .replace(Regex("""\n*\[Full output \(\d+ chars\) saved to workspace file:[^\]]*]"""), "")
                            .replace(Regex("""\n*\[Output truncated[^\]]*]"""), "")
                        val normalized = stripped.replace(Regex("\\s+"), " ").trim().take(24_000)
                        val hash = sha256Short(normalized)
                        val changed = task.lastHash.isNotBlank() && task.lastHash != hash
                        val isFirst = task.lastHash.isBlank()
                        val shouldNotify = shouldNotifyWebWatch(changed = changed, isFirst = isFirst, notifyAlways = task.notifyAlways || manual)
                        val aiDigest = if (changed || task.notifyAlways || manual) {
                            synthesizeWithLlm(app, task, "网页 URL: $targetUrl\n是否检测到变动: $changed\n最新正文摘录:\n${normalized.take(4500)}")
                        } else null
                        val fullReport = when {
                            aiDigest != null -> aiDigest
                            changed -> "检测到网页内容变动（指纹 `$hash`）：\n${normalized.take(360)}"
                            isFirst -> "已完成首次基线抓取（指纹 `$hash`）：\n${normalized.take(260)}"
                            else -> "网页内容暂无变化（指纹 `$hash`）。"
                        }
                        recordRunResult(task.id, fullReport, hash)
                        if (shouldNotify) {
                            val sid = appendResultToChatSession(app, task, fullReport)
                            val nTitle = if (changed) "网页变动提醒 · ${task.title}" else "网页巡检完成 · ${task.title}"
                            postTaskNotification(app, task, nTitle, fullReport, sid)
                        }
                        true to fullReport
                    }
                }
                else -> {
                    val query = task.prompt.ifBlank { task.title }
                    val searchRes = runCatching { app.net.webSearch(mapOf("query" to query, "limit" to 5)) }.getOrNull()
                    val grounding = if (searchRes != null && searchRes.ok) searchRes.body else ""
                    val aiReply = synthesizeWithLlm(app, task, grounding)
                    val fullReport = aiReply ?: if (grounding.isNotBlank()) {
                        grounding.lines().filter { it.isNotBlank() }.take(10).joinToString("\n").take(900)
                    } else {
                        "已按计划触发定时任务「${task.title}」，当前离线或未配置模型，请打开应用查看。"
                    }
                    recordRunResult(task.id, fullReport)
                    val sid = appendResultToChatSession(app, task, fullReport)
                    postTaskNotification(app, task, "Drawork 定时提醒 · ${task.title}", fullReport, sid)
                    true to fullReport
                }
            }
        } catch (e: Exception) {
            val err = "定时任务执行异常：${e.message ?: e.javaClass.simpleName}"
            recordRunResult(task.id, err)
            val sid = runCatching { appendResultToChatSession(app, task, err) }.getOrDefault(task.effectiveSessionId())
            runCatching { postTaskNotification(app, task, "定时任务异常 · ${task.title}", err, sid) }
            false to err
        } finally {
            inFlightTaskIds.remove(taskId)
            runCatching { wl?.let { if (it.isHeld) it.release() } }
            get(taskId)?.let { latest -> if (latest.enabled) scheduleNextAlarm(latest) }
        }
    }

    companion object {
        internal val inFlightTaskIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        const val ACTION_RUN_SCHEDULED_TASK = "com.dra.app.open.ACTION_RUN_SCHEDULED_TASK"
        const val EXTRA_TASK_ID = "task_id"

        internal fun sha256Short(text: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            return digest.take(6).joinToString("") { "%02x".format(it) }
        }

        internal fun computeNextTriggerAtMs(task: ScheduledTask, nowMs: Long): Long {
            val intervalMs = task.intervalMinutes.coerceIn(15, 10080).toLong() * 60_000L
            return if (task.lastRunAt <= 0L) {
                nowMs + intervalMs
            } else {
                val candidate = task.lastRunAt + intervalMs
                if (candidate > nowMs + 30_000L) candidate else nowMs + intervalMs
            }
        }

        internal fun shouldSkipDuplicateRun(lastRunAt: Long, intervalMinutes: Int, nowMs: Long): Boolean {
            if (lastRunAt <= 0L) return false
            val minGapMs = (intervalMinutes.coerceIn(15, 10080).toLong() * 60_000L) / 2L
            return (nowMs - lastRunAt) in 0L until minGapMs
        }

        internal fun shouldNotifyWebWatch(changed: Boolean, isFirst: Boolean, notifyAlways: Boolean): Boolean =
            changed || notifyAlways || (isFirst && notifyAlways)
    }
}

class AutomationAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val act = intent?.action.orEmpty()
        val app = runCatching { DraApp.instance }.getOrNull() ?: return
        when (act) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                app.scheduler.syncAllWorkManager()
            }
            AutomationScheduler.ACTION_RUN_SCHEDULED_TASK -> {
                val taskId = intent?.getStringExtra(AutomationScheduler.EXTRA_TASK_ID).orEmpty()
                if (taskId.isNotBlank()) {
                    app.scheduler.triggerImmediateBackgroundWork(taskId, source = "alarm")
                }
            }
        }
    }
}

class DraAutomationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private fun buildForegroundInfo(title: String): ForegroundInfo {
        val notif = DynamicIslandBridge.buildLiveIslandNotification(
            ctx = applicationContext,
            title = "Drawork · 自动任务执行中",
            body = title.ifBlank { "正在执行后台定时任务…" },
            done = 0,
            total = 1
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                DynamicIslandBridge.NOTIF_AUTO_WORK_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(DynamicIslandBridge.NOTIF_AUTO_WORK_ID, notif)
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val taskId = inputData.getString("task_id").orEmpty()
        val title = runCatching { DraApp.instance.scheduler.get(taskId)?.title }.getOrNull().orEmpty()
        return buildForegroundInfo(title)
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val taskId = inputData.getString("task_id").orEmpty()
        if (taskId.isBlank()) return@withContext Result.success()
        val app = runCatching { DraApp.instance }.getOrNull()
            ?: return@withContext if (runAttemptCount < 3) Result.retry() else Result.failure()
        val task = app.scheduler.get(taskId) ?: return@withContext Result.success()
        if (!task.enabled) return@withContext Result.success()
        val canPromoteFgs = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            runCatching {
                val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(applicationContext.packageName) == true
            }.getOrDefault(false) ||
            app.appState.appInForeground
        if (canPromoteFgs) {
            runCatching { setForeground(buildForegroundInfo(task.title)) }
        }
        val (ok, _) = app.scheduler.executeTaskSync(taskId, manual = false)
        if (ok) Result.success() else if (runAttemptCount < 2) Result.retry() else Result.failure()
    }
}
