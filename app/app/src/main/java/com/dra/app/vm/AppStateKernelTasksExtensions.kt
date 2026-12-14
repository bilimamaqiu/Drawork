package com.dra.app.vm

import com.dra.app.data.local.LocalRunService
import com.dra.app.harness.KernelTask
import com.dra.app.harness.KernelTaskState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun AppState.refreshKernelTasks() {
    kernelTasksList = app.kernelTasks.listAll()
}

fun AppState.activeKernelTaskFor(sessionId: String): KernelTask? =
    kernelTasksList.firstOrNull { it.sessionId == sessionId && it.state.isActive }

fun AppState.recoverableKernelTaskFor(sessionId: String): KernelTask? =
    kernelTasksList.firstOrNull { it.sessionId == sessionId && it.state.isRecoverable }

fun AppState.pauseKernelTask(sessionId: String) {
    if (!isSessionRunning(sessionId)) return
    app.harness.requestPause(sessionId)
    showToast(if (isZh()) "正在当前步骤完成后安全挂起任务…" else "Pausing task safely after current step…")
}

fun AppState.resumeKernelTask(taskId: String) {
    val task = app.kernelTasks.get(taskId) ?: return
    if (isSessionRunning(task.sessionId)) {
        showToast(if (isZh()) "该会话正在执行中" else "Session is already running")
        return
    }
    val sess = app.sessions.get(task.sessionId)
    val lastUserMsg = sess?.messages?.lastOrNull { it.role == "user" }
    val promptText = lastUserMsg?.content ?: task.prompt
    if (promptText.isBlank()) return
    sendMessage(
        sessionId = task.sessionId,
        rawText = promptText,
        goalMode = task.goalMode,
        existingUserMsgId = lastUserMsg?.id,
        resumeTask = task
    )
}

fun AppState.retryKernelTask(taskId: String) {
    val task = app.kernelTasks.get(taskId) ?: return
    if (isSessionRunning(task.sessionId)) return
    val updated = app.kernelTasks.incrementRetry(task.id) ?: task
    refreshKernelTasks()
    val sess = app.sessions.get(updated.sessionId)
    val lastUserMsg = sess?.messages?.lastOrNull { it.role == "user" }
    val promptText = lastUserMsg?.content ?: updated.prompt
    if (promptText.isBlank()) return
    // If failed before any tool checkpoint, do a clean fresh retry; otherwise resume from checkpoint
    val canResumeCheckpoint = updated.currentRound > 0 && updated.convoSnapshotJson != "[]"
    sendMessage(
        sessionId = updated.sessionId,
        rawText = promptText,
        goalMode = updated.goalMode,
        existingUserMsgId = lastUserMsg?.id,
        resumeTask = if (canResumeCheckpoint) updated else null
    )
}

fun AppState.cancelKernelTask(taskId: String, rollbackFiles: Boolean = false) {
    val task = app.kernelTasks.get(taskId) ?: return
    if (isSessionRunning(task.sessionId)) {
        stopTurn(task.sessionId)
    }
    app.kernelTasks.transition(task.id, KernelTaskState.CANCELLED, error = "Cancelled by user")
    if (rollbackFiles && task.turnId.isNotBlank()) {
        scope.launch {
            withContext(Dispatchers.IO) {
                app.checkpoints.rollback(task.turnId, app.workspaces)
            }
            fileChanges = app.workspaces.getChanges(activeWorkspace.id)
        }
    }
    if (!anyRunning) LocalRunService.stop(ctx)
    refreshKernelTasks()
    showToast(if (isZh()) "任务已取消" else "Task cancelled")
}

fun AppState.dismissKernelTask(taskId: String) {
    app.kernelTasks.deleteTask(taskId)
    refreshKernelTasks()
}
