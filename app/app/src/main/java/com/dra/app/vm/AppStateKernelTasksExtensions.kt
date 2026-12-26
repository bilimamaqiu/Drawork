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
    kernelTasksList
        .filter { it.sessionId == sessionId }
        .maxWithOrNull(compareBy<KernelTask> { it.createdAt }.thenBy { it.updatedAt })
        ?.takeIf { it.state.isRecoverable }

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
    val canResumeCheckpoint = task.currentRound > 0 && task.convoSnapshotJson != "[]"
    val updated = if (canResumeCheckpoint) {
        app.kernelTasks.incrementRetry(task.id) ?: task
    } else {
        app.kernelTasks.transition(task.id, KernelTaskState.CANCELLED, error = "Superseded by fresh retry")
        task
    }
    refreshKernelTasks()
    val sess = app.sessions.get(updated.sessionId)
    val lastUserMsg = sess?.messages?.lastOrNull { it.role == "user" }
    val promptText = lastUserMsg?.content ?: updated.prompt
    if (promptText.isBlank()) return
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

fun AppState.setPhoneUseEnabledAndTier(enabled: Boolean, tier: PhoneUseTier) {
    app.phoneUseConfig.setEnabledAndTier(enabled, tier)
    if (!enabled) app.phoneUse.release()
    phoneUseRevision++
}

fun AppState.markPhoneUseWizardStep(step: Int, done: Boolean = true) {
    app.phoneUseConfig.markWizardStep(step, done)
    phoneUseRevision++
}

fun AppState.requestPhoneUseShizukuAuth() {
    val binderUp = app.phoneUseVirtualDisplay.isShizukuBinderAlive()
    if (!binderUp) {
        showToast(if (isZh()) "未检测到运行中的 Shizuku 服务，请先在无线调试中启动 Shizuku" else "Shizuku service is not running yet; start it via Wireless Debugging first.")
        return
    }
    if (app.phoneUseVirtualDisplay.hasShizukuPermission()) {
        markPhoneUseWizardStep(2, true)
        showToast(if (isZh()) "Shizuku 授权已就绪" else "Shizuku authorization is ready")
        return
    }
    app.phoneUseVirtualDisplay.requestShizukuPermission()
    phoneUseRevision++
}

fun AppState.runPhoneUseSelfCheck(onDone: ((VirtualSelfCheckReport) -> Unit)? = null) {
    if (phoneUseSelfCheckBusy) return
    phoneUseSelfCheckBusy = true
    scope.launch {
        val rep = withContext(Dispatchers.IO) {
            app.phoneUse.runSelfCheckAndPersist()
        }
        phoneUseSelfCheckReport = rep
        phoneUseSelfCheckBusy = false
        phoneUseRevision++
        showToast(
            if (isZh()) "虚拟屏自检：${rep.passedCount}/${rep.items.size} 项通过"
            else "Virtual Display self-check: ${rep.passedCount}/${rep.items.size} passed"
        )
        onDone?.invoke(rep)
    }
}

fun AppState.runPhoneUseDryRun() {
    scope.launch {
        val pkg = withContext(Dispatchers.IO) {
            app.phoneUseConfig.markWizardStep(4, true)
            PhoneUseEngine.run30Benchmarks(app.phoneUseConfig)
        }
        phoneUseBenchReport = pkg
        phoneUseRevision++
        showToast(
            if (isZh()) "无风险试跑与安全校验完成：${pkg.passed}/${pkg.total} 通过"
            else "Dry run & policy checks: ${pkg.passed}/${pkg.total} passed"
        )
    }
}

fun AppState.setPhoneUseRouting(mode: String, locatorModelId: String) {
    app.phoneUseConfig.setModelRouting(mode, locatorModelId)
    app.phoneUseConfig.markWizardStep(5, true)
    phoneUseRevision++
    showToast(if (isZh()) "已保存手机操作定位路由" else "Saved Phone-use model routing")
}

fun AppState.setPhoneUseAppPolicy(pkg: String, policy: PhoneUseAppPolicy) {
    app.phoneUseConfig.setAppPolicy(pkg, policy)
    app.phoneUseConfig.markWizardStep(5, true)
    phoneUseRevision++
}

fun AppState.runPhoneUse10Benchmarks(onDone: ((PhoneUseBenchReport) -> Unit)? = null) {
    if (phoneUseBenchBusy) return
    phoneUseBenchBusy = true
    scope.launch {
        val rep = withContext(Dispatchers.IO) {
            PhoneUseEngine.run30Benchmarks(app.phoneUseConfig, app.phoneUse.effectiveRuntimeTier().labelEn)
        }
        phoneUseBenchReport = rep
        phoneUseBenchBusy = false
        phoneUseRevision++
        showToast(
            if (isZh()) "Phone-use 30 项基准：${rep.passed}/${rep.total} 通过（${rep.totalMs}ms）"
            else "Phone-use 30 Benchmarks: ${rep.passed}/${rep.total} passed (${rep.totalMs}ms)"
        )
        onDone?.invoke(rep)
    }
}

fun AppState.savePhoneUseTraceAsSkill() {
    val trace = app.phoneUse.recentTraceSnapshot()
    if (trace.isEmpty()) {
        showToast(if (isZh()) "暂无成功操作记录，请先运行一次观察或动作" else "No recorded Phone-use trace yet")
        return
    }
    val name = PhoneUseEngine.exportTraceAsSkillDraft(app.skills, trace)
    skills = app.skills.list()
    showToast(if (isZh()) "已沉淀为技能：$name" else "Saved trace as Skill: $name")
}

fun AppState.togglePhoneUsePause() {
    val next = !app.phoneUse.paused
    app.phoneUse.setPausedState(next)
    phoneUseRevision++
}

fun AppState.resumePhoneUseHandoff() {
    app.phoneUse.resumeAfterHandoff()
    phoneUseRevision++
    showToast(if (isZh()) "已恢复 Phone-use 执行权限" else "Resumed Phone-use after handoff")
}

fun AppState.stopAndReleasePhoneUse() {
    app.phoneUse.release()
    phoneUseRevision++
    showToast(if (isZh()) "已释放虚拟屏预览" else "Virtual display released")
}
