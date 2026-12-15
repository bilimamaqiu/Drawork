package com.dra.app.vm

import com.dra.app.data.local.LocalRunService
import com.dra.app.harness.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

fun AppState.refreshKernelTasks() {
    kernelTasksList = app.kernelTasks.listAll()
    budgetRevision++
}

fun AppState.raiseTaskBudgetAndResume(taskId: String, bonusUsd: Double = 0.50) {
    app.budget.grantTaskBonus(taskId, bonusUsd)
    app.kernelTasks.transition(taskId, KernelTaskState.PAUSED, error = "")
    refreshKernelTasks()
    resumeKernelTask(taskId)
}

fun AppState.resumeTaskBypassBudgetOnce(taskId: String) {
    app.budget.clearTaskCapOnce(taskId)
    app.kernelTasks.transition(taskId, KernelTaskState.PAUSED, error = "")
    refreshKernelTasks()
    resumeKernelTask(taskId)
}

fun AppState.updateBudgetCaps(perTaskUsd: Double, monthlyUsd: Double) {
    app.budget.setBudgets(perTaskUsd, monthlyUsd)
    budgetRevision++
}

fun AppState.updateModelPricingRate(modelId: String, rate: com.dra.app.harness.ModelPricingRate) {
    app.budget.setCustomRate(modelId, rate)
    budgetRevision++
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

fun AppState.updateWorkspaceGoal(wsId: String, goal: String) {
    app.workspaces.setWorkspaceGoal(wsId, goal)
    goalRevision++
    showToast(if (isZh()) "已更新项目空间目标" else "Project space goal updated")
}

fun AppState.runConnectionHealthCheck(onDone: ((ConnectionHealthReport) -> Unit)? = null) {
    if (connHealthBusy) return
    connHealthBusy = true
    scope.launch {
        val report = withContext(Dispatchers.IO) {
            ConnectionHealthEngine.runCheck(ctx = ctx, byok = app.byok)
        }
        connHealthReport = report
        connHealthBusy = false
        onDone?.invoke(report)
    }
}

fun AppState.runStandardBenchmarks20(onDone: ((BenchmarkSuiteReport) -> Unit)? = null) {
    if (benchmarksBusy) return
    benchmarksBusy = true
    scope.launch {
        val report = withContext(Dispatchers.IO) {
            StandardBenchmarks.runAll()
        }
        benchmarksReport = report
        benchmarksBusy = false
        showToast(
            if (isZh()) "20 项标准内核基准完成：${report.passed}/${report.total}（${report.totalMs}ms）"
            else "20 Kernel Benchmarks: ${report.passed}/${report.total} passed (${report.totalMs}ms)"
        )
        onDone?.invoke(report)
    }
}
