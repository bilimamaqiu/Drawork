package com.dra.app.harness

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class UsageConfidence {
    REPORTED,
    ESTIMATED,
    UNKNOWN
}

data class UsageFact(
    val provider: String,
    val backend: String,
    val model: String,
    val sessionId: String,
    val workspaceId: String,
    val turnId: String,
    val inputTokens: Int,
    val outputTokens: Int,
    val cachedTokens: Int,
    val costUsd: Double?,
    val confidence: UsageConfidence,
    val kind: String = "main", // main | wrapup | subagent | multi | auto
    val ts: Long = System.currentTimeMillis()
)

data class ModelPricingRate(
    val inputUsdPer1M: Double,
    val outputUsdPer1M: Double,
    val cachedInputUsdPer1M: Double = inputUsdPer1M * 0.25,
    val known: Boolean = true
) {
    val isFreeLocal: Boolean get() = known && inputUsdPer1M <= 0.0 && outputUsdPer1M <= 0.0 && cachedInputUsdPer1M <= 0.0
}

data class BudgetDecision(
    val exceeded: Boolean,
    val reason: String,
    val taskSpentUsd: Double,
    val taskLimitUsd: Double,
    val monthlySpentUsd: Double,
    val monthlyLimitUsd: Double,
    val projectedNextRoundUsd: Double,
    val messageEn: String,
    val messageZh: String
)

/**
 * Transparent pre-round cost estimator & monthly/per-task budget ledger.
 * Persists offline to `<filesDir>/budget_ledger.json` with zero external calls.
 */
object ModelPricingCatalog {
    fun referenceRateFor(modelId: String, customRates: Map<String, ModelPricingRate> = emptyMap()): ModelPricingRate {
        val norm = modelId.trim().lowercase()
        customRates[norm]?.let { return it }
        customRates.entries.firstOrNull { norm.contains(it.key) }?.let { return it.value }
        return when {
            norm.isBlank() || norm.contains("ollama") || norm.contains("local") || norm.contains("lmstudio") ->
                ModelPricingRate(0.0, 0.0, 0.0)
            norm.contains("deepseek-reasoner") || norm.contains("deepseek-r1") ->
                ModelPricingRate(0.55, 2.19, 0.14)
            norm.contains("deepseek") ->
                ModelPricingRate(0.27, 1.10, 0.07)
            norm.contains("gpt-6") ->
                ModelPricingRate(2.00, 12.00, 0.25)
            norm.contains("gpt-5") ->
                ModelPricingRate(1.25, 10.00, 0.125)
            norm.contains("gpt-4o-mini") ->
                ModelPricingRate(0.15, 0.60, 0.075)
            norm.contains("gpt-4") ->
                ModelPricingRate(2.50, 10.00, 1.25)
            norm.contains("gemini") && norm.contains("flash") ->
                ModelPricingRate(0.10, 0.40, 0.025)
            norm.contains("gemini") ->
                ModelPricingRate(1.25, 10.00, 0.31)
            norm.contains("kimi") || norm.contains("moonshot") ->
                ModelPricingRate(0.60, 2.50, 0.15)
            norm.contains("glm") || norm.contains("zhipu") ->
                ModelPricingRate(0.50, 2.00, 0.12)
            norm.contains("qwen") ->
                ModelPricingRate(0.35, 1.40, 0.09)
            norm.contains("grok") ->
                ModelPricingRate(3.00, 15.00, 0.75)
            norm.contains("minimax") ->
                ModelPricingRate(0.30, 1.20, 0.08)
            else ->
                ModelPricingRate(0.0, 0.0, 0.0, known = false)
        }
    }

    fun evaluateUsageFact(
        provider: String,
        backend: String,
        modelId: String,
        sessionId: String,
        workspaceId: String,
        turnId: String,
        usage: LlmUsage,
        kind: String = "main",
        customRates: Map<String, ModelPricingRate> = emptyMap()
    ): UsageFact {
        val isExternalCli = backend.isNotBlank() && !backend.equals("drawork", true)
        val rate = referenceRateFor(modelId, customRates)
        val hasTokens = usage.promptTokens > 0 || usage.completionTokens > 0 || usage.totalTokens > 0
        if (isExternalCli && !usage.usageReported) {
            return UsageFact(
                provider = provider,
                backend = backend,
                model = modelId,
                sessionId = sessionId,
                workspaceId = workspaceId,
                turnId = turnId,
                inputTokens = usage.promptTokens,
                outputTokens = usage.completionTokens,
                cachedTokens = usage.cachedTokens,
                costUsd = null,
                confidence = UsageConfidence.UNKNOWN,
                kind = kind
            )
        }
        if (!rate.known) {
            return UsageFact(
                provider = provider,
                backend = backend,
                model = modelId,
                sessionId = sessionId,
                workspaceId = workspaceId,
                turnId = turnId,
                inputTokens = usage.promptTokens,
                outputTokens = usage.completionTokens,
                cachedTokens = usage.cachedTokens,
                costUsd = null,
                confidence = UsageConfidence.UNKNOWN,
                kind = kind
            )
        }
        val usd = estimateUsageCostUsd(modelId, usage, customRates)
        val conf = when {
            rate.isFreeLocal -> UsageConfidence.REPORTED
            usage.usageReported && hasTokens -> UsageConfidence.REPORTED
            hasTokens -> UsageConfidence.ESTIMATED
            else -> UsageConfidence.UNKNOWN
        }
        return UsageFact(
            provider = provider,
            backend = backend,
            model = modelId,
            sessionId = sessionId,
            workspaceId = workspaceId,
            turnId = turnId,
            inputTokens = usage.promptTokens,
            outputTokens = usage.completionTokens,
            cachedTokens = usage.cachedTokens,
            costUsd = if (conf == UsageConfidence.UNKNOWN) null else usd,
            confidence = conf,
            kind = kind
        )
    }

    fun formatUsageCostLabel(fact: UsageFact, zh: Boolean): String = when (fact.confidence) {
        UsageConfidence.REPORTED -> {
            val usd = formatUsd(fact.costUsd ?: 0.0)
            if (zh) "参考费用 $usd（基于接口返回 token）" else "Ref. $usd (reported usage)"
        }
        UsageConfidence.ESTIMATED -> {
            val usd = formatUsd(fact.costUsd ?: 0.0)
            if (zh) "本地估算 ~$usd" else "Local est. ~$usd"
        }
        UsageConfidence.UNKNOWN -> {
            if (zh) "费用未知（未返回账单或未知单价）" else "Cost unknown (no reported usage/rate)"
        }
    }

    fun estimateUsageCostUsd(
        modelId: String,
        usage: LlmUsage,
        customRates: Map<String, ModelPricingRate> = emptyMap()
    ): Double {
        val rate = referenceRateFor(modelId, customRates)
        if (!rate.known || rate.isFreeLocal) return 0.0
        val cached = usage.cachedTokens.coerceIn(0, usage.promptTokens.coerceAtLeast(0))
        val uncachedIn = (usage.promptTokens - cached).coerceAtLeast(0)
        val out = usage.completionTokens.coerceAtLeast(0)
        return (uncachedIn * rate.inputUsdPer1M +
            cached * rate.cachedInputUsdPer1M +
            out * rate.outputUsdPer1M) / 1_000_000.0
    }

    fun estimateNextRoundUsd(
        modelId: String,
        estimatedInputTokens: Int,
        estimatedOutputTokens: Int = 900,
        customRates: Map<String, ModelPricingRate> = emptyMap()
    ): Double {
        val rate = referenceRateFor(modelId, customRates)
        if (!rate.known || rate.isFreeLocal) return 0.0
        val inTok = estimatedInputTokens.coerceAtLeast(1500)
        return (inTok * rate.inputUsdPer1M + estimatedOutputTokens.coerceAtLeast(256) * rate.outputUsdPer1M) / 1_000_000.0
    }

    fun formatUsd(usd: Double): String = when {
        usd <= 0.0 -> "$0.00"
        usd < 0.001 -> String.format(Locale.US, "$%.4f", usd)
        usd < 1.0 -> String.format(Locale.US, "$%.3f", usd)
        else -> String.format(Locale.US, "$%.2f", usd)
    }
}

class BudgetLedgerStore internal constructor(private val ledgerFile: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "budget_ledger.json"))

    companion object {
        const val BUDGET_EXCEEDED_PREFIX = "BUDGET_EXCEEDED:"
        private fun currentMonthKey(): String =
            SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
    }

    private val lock = Any()
    private var monthKey: String = currentMonthKey()
    private var monthlySpentUsd: Double = 0.0
    private var perTaskBudgetUsd: Double = 0.0
    private var monthlyBudgetUsd: Double = 0.0
    private val taskSpentMap = ConcurrentHashMap<String, Double>()
    private val taskBonusMap = ConcurrentHashMap<String, Double>()
    private val workspaceSpentMap = ConcurrentHashMap<String, Double>()
    private val customRateMap = ConcurrentHashMap<String, ModelPricingRate>()

    init {
        ledgerFile.parentFile?.mkdirs()
        loadLocked()
    }

    private fun rollMonthIfNeededLocked() {
        val cur = currentMonthKey()
        if (monthKey != cur) {
            monthKey = cur
            monthlySpentUsd = 0.0
        }
    }

    fun perTaskLimitUsd(): Double = synchronized(lock) { perTaskBudgetUsd }
    fun monthlyLimitUsd(): Double = synchronized(lock) { monthlyBudgetUsd }
    fun monthlySpentUsd(): Double = synchronized(lock) { rollMonthIfNeededLocked(); monthlySpentUsd }
    fun taskSpentUsd(taskId: String): Double = synchronized(lock) { taskSpentMap[taskId] ?: 0.0 }
    fun workspaceSpentUsd(workspaceId: String): Double = synchronized(lock) {
        workspaceSpentMap[workspaceId.ifBlank { "default" }] ?: 0.0
    }

    fun customRatesSnapshot(): Map<String, ModelPricingRate> = synchronized(lock) {
        LinkedHashMap(customRateMap)
    }

    private fun finiteNonNeg(v: Double): Double = if (v.isFinite() && v > 0.0) v else 0.0

    fun setBudgets(perTaskUsd: Double, monthlyUsd: Double) = synchronized(lock) {
        perTaskBudgetUsd = finiteNonNeg(perTaskUsd)
        monthlyBudgetUsd = finiteNonNeg(monthlyUsd)
        saveLocked()
    }

    fun setCustomRate(modelId: String, rate: ModelPricingRate) = synchronized(lock) {
        val k = modelId.trim().lowercase()
        if (k.isNotBlank()) {
            customRateMap[k] = ModelPricingRate(
                finiteNonNeg(rate.inputUsdPer1M),
                finiteNonNeg(rate.outputUsdPer1M),
                finiteNonNeg(rate.cachedInputUsdPer1M)
            )
            saveLocked()
        }
    }

    private val oneShotBypassTaskIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun grantTaskBonus(taskId: String, bonusUsd: Double) = synchronized(lock) {
        if (taskId.isBlank() || !bonusUsd.isFinite() || bonusUsd <= 0.0) return@synchronized
        taskBonusMap[taskId] = finiteNonNeg(taskBonusMap[taskId] ?: 0.0) + bonusUsd
        saveLocked()
    }

    fun clearTaskCapOnce(taskId: String) = synchronized(lock) {
        if (taskId.isBlank()) return@synchronized
        oneShotBypassTaskIds.add(taskId)
    }

    fun recordRoundSpend(
        taskId: String,
        workspaceId: String,
        modelId: String,
        usage: LlmUsage
    ): Double = synchronized(lock) {
        rollMonthIfNeededLocked()
        val delta = ModelPricingCatalog.estimateUsageCostUsd(modelId, usage, customRateMap)
        if (delta > 0.0) {
            monthlySpentUsd += delta
            if (taskId.isNotBlank()) {
                taskSpentMap[taskId] = (taskSpentMap[taskId] ?: 0.0) + delta
            }
            val ws = workspaceId.ifBlank { "default" }
            workspaceSpentMap[ws] = (workspaceSpentMap[ws] ?: 0.0) + delta
            saveLocked()
        }
        delta
    }

    fun checkBeforeRound(
        taskId: String,
        modelId: String,
        estContextTokens: Int,
        roundNumber: Int = 1
    ): BudgetDecision = synchronized(lock) {
        rollMonthIfNeededLocked()
        if (taskId.isNotBlank() && oneShotBypassTaskIds.remove(taskId)) {
            return@synchronized BudgetDecision(
                exceeded = false,
                reason = "",
                taskSpentUsd = finiteNonNeg(taskSpentMap[taskId] ?: 0.0),
                taskLimitUsd = finiteNonNeg(perTaskBudgetUsd),
                monthlySpentUsd = finiteNonNeg(monthlySpentUsd),
                monthlyLimitUsd = finiteNonNeg(monthlyBudgetUsd),
                projectedNextRoundUsd = 0.0,
                messageEn = "",
                messageZh = ""
            )
        }
        val spentTask = finiteNonNeg(taskSpentMap[taskId] ?: 0.0)
        val bonus = finiteNonNeg(taskBonusMap[taskId] ?: 0.0)
        val safeTaskCap = finiteNonNeg(perTaskBudgetUsd)
        val safeMonthCap = finiteNonNeg(monthlyBudgetUsd)
        val safeMonthlySpent = finiteNonNeg(monthlySpentUsd)
        val effectiveTaskCap = if (safeTaskCap > 0.0) safeTaskCap + bonus else 0.0
        val projectedDelta = if (roundNumber <= 1) 0.0 else finiteNonNeg(ModelPricingCatalog.estimateNextRoundUsd(modelId, estContextTokens, 900, customRateMap))

        val hitTaskCap = effectiveTaskCap > 0.0 && (spentTask > effectiveTaskCap || (roundNumber > 1 && spentTask + projectedDelta > effectiveTaskCap))
        val hitMonthCap = safeMonthCap > 0.0 && (safeMonthlySpent > safeMonthCap || (roundNumber > 1 && safeMonthlySpent + projectedDelta > safeMonthCap))

        val reason = when {
            hitTaskCap -> "TASK_CAP"
            hitMonthCap -> "MONTHLY_CAP"
            else -> ""
        }
        val msgEn = when (reason) {
            "TASK_CAP" -> "Task spent ${ModelPricingCatalog.formatUsd(spentTask)} (est. next +${ModelPricingCatalog.formatUsd(projectedDelta)}), reaching task budget ${ModelPricingCatalog.formatUsd(effectiveTaskCap)}."
            "MONTHLY_CAP" -> "Monthly spend ${ModelPricingCatalog.formatUsd(monthlySpentUsd)} reached monthly budget ${ModelPricingCatalog.formatUsd(monthlyBudgetUsd)}."
            else -> ""
        }
        val msgZh = when (reason) {
            "TASK_CAP" -> "本任务已花费 ${ModelPricingCatalog.formatUsd(spentTask)}（预估下轮 +${ModelPricingCatalog.formatUsd(projectedDelta)}），已触及单次上限 ${ModelPricingCatalog.formatUsd(effectiveTaskCap)}。"
            "MONTHLY_CAP" -> "本月累计花费 ${ModelPricingCatalog.formatUsd(monthlySpentUsd)} 已触及月度上限 ${ModelPricingCatalog.formatUsd(monthlyBudgetUsd)}。"
            else -> ""
        }
        BudgetDecision(
            exceeded = hitTaskCap || hitMonthCap,
            reason = reason,
            taskSpentUsd = spentTask,
            taskLimitUsd = effectiveTaskCap,
            monthlySpentUsd = monthlySpentUsd,
            monthlyLimitUsd = monthlyBudgetUsd,
            projectedNextRoundUsd = projectedDelta,
            messageEn = msgEn,
            messageZh = msgZh
        )
    }

    private fun loadLocked() {
        val raw = HarnessCore.readTextWithBackup(ledgerFile)
        if (raw.isBlank()) return
        val m = JsonCodec.parseMap(raw).ifEmpty {
            val bak = File(ledgerFile.parentFile ?: File("."), "${ledgerFile.name}.bak")
            val bakRaw = runCatching { if (bak.isFile) bak.readText(Charsets.UTF_8) else "" }.getOrDefault("")
            if (bakRaw.isNotBlank()) JsonCodec.parseMap(bakRaw) else emptyMap()
        }
        if (m.isEmpty()) return
        monthKey = HarnessCore.mapStr(m, "monthKey", currentMonthKey())
        monthlySpentUsd = (m["monthlySpentUsd"] as? Number)?.toDouble() ?: 0.0
        perTaskBudgetUsd = (m["perTaskBudgetUsd"] as? Number)?.toDouble() ?: 0.0
        monthlyBudgetUsd = (m["monthlyBudgetUsd"] as? Number)?.toDouble() ?: 0.0
        (m["taskSpent"] as? Map<*, *>)?.forEach { (k, v) ->
            val ks = k?.toString().orEmpty()
            val vd = (v as? Number)?.toDouble() ?: 0.0
            if (ks.isNotBlank() && vd > 0.0) taskSpentMap[ks] = vd
        }
        (m["taskBonus"] as? Map<*, *>)?.forEach { (k, v) ->
            val ks = k?.toString().orEmpty()
            val vd = (v as? Number)?.toDouble() ?: 0.0
            if (ks.isNotBlank() && vd > 0.0) taskBonusMap[ks] = vd
        }
        (m["workspaceSpent"] as? Map<*, *>)?.forEach { (k, v) ->
            val ks = k?.toString().orEmpty()
            val vd = (v as? Number)?.toDouble() ?: 0.0
            if (ks.isNotBlank() && vd > 0.0) workspaceSpentMap[ks] = vd
        }
        (m["customRates"] as? Map<*, *>)?.forEach { (k, v) ->
            val ks = k?.toString()?.trim()?.lowercase().orEmpty()
            val vm = v as? Map<*, *> ?: return@forEach
            if (ks.isNotBlank()) {
                customRateMap[ks] = ModelPricingRate(
                    inputUsdPer1M = (vm["input"] as? Number)?.toDouble() ?: 0.0,
                    outputUsdPer1M = (vm["output"] as? Number)?.toDouble() ?: 0.0,
                    cachedInputUsdPer1M = (vm["cached"] as? Number)?.toDouble() ?: 0.0
                )
            }
        }
        rollMonthIfNeededLocked()
    }

    private fun saveLocked() {
        runCatching {
            val recentKeys = (taskSpentMap.keys + taskBonusMap.keys).distinct().sortedDescending().take(60).toSet()
            val trimmedTasks = taskSpentMap.filterKeys { it in recentKeys }
            val trimmedBonuses = taskBonusMap.filterKeys { it in recentKeys }
            val ratesJson = customRateMap.mapValues { (_, r) ->
                linkedMapOf("input" to r.inputUsdPer1M, "output" to r.outputUsdPer1M, "cached" to r.cachedInputUsdPer1M)
            }
            val payload = linkedMapOf<String, Any?>(
                "monthKey" to monthKey,
                "monthlySpentUsd" to monthlySpentUsd,
                "perTaskBudgetUsd" to perTaskBudgetUsd,
                "monthlyBudgetUsd" to monthlyBudgetUsd,
                "taskSpent" to trimmedTasks,
                "taskBonus" to trimmedBonuses,
                "workspaceSpent" to workspaceSpentMap.toMap(),
                "customRates" to ratesJson
            )
            HarnessCore.writeTextAtomic(ledgerFile, JsonCodec.write(payload))
        }
    }
}
