package com.dra.app

import com.dra.app.harness.BudgetLedgerStore
import com.dra.app.harness.LlmUsage
import com.dra.app.harness.ModelPricingCatalog
import com.dra.app.harness.ModelPricingRate
import com.dra.app.harness.StandardBenchmarks
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BudgetAndBenchmarksTest {

    @Test
    fun modelPricingCatalog_calculatesReferenceCostsAndZeroForLocalOllama() {
        val localRate = ModelPricingCatalog.referenceRateFor("ollama/qwen3:8b")
        assertTrue(localRate.isFreeLocal)
        assertEquals("$0.00", ModelPricingCatalog.formatUsd(0.0))

        val dsRate = ModelPricingCatalog.referenceRateFor("deepseek-chat")
        assertFalse(dsRate.isFreeLocal)

        val cost = ModelPricingCatalog.estimateUsageCostUsd(
            modelId = "deepseek-chat",
            usage = LlmUsage(promptTokens = 100_000, completionTokens = 50_000, cachedTokens = 20_000)
        )
        assertTrue("Expected positive DeepSeek estimate, got $cost", cost > 0.0)
    }

    @Test
    fun budgetLedgerStore_enforcesTaskAndMonthlyCapsWithPersistenceAndBonus() {
        val dir = Files.createTempDirectory("dra_budget_test").toFile()
        try {
            val file = File(dir, "budget_ledger.json")
            val store = BudgetLedgerStore(file)
            store.setBudgets(perTaskUsd = 0.05, monthlyUsd = 1.00)
            store.setCustomRate("custom-model", ModelPricingRate(inputUsdPer1M = 2.0, outputUsdPer1M = 6.0, cachedInputUsdPer1M = 0.5))

            val beforeFirst = store.checkBeforeRound(taskId = "kt_1", modelId = "custom-model", estContextTokens = 4000, roundNumber = 1)
            assertFalse(beforeFirst.exceeded)

            val delta = store.recordRoundSpend(
                taskId = "kt_1",
                workspaceId = "ws_alpha",
                modelId = "custom-model",
                usage = LlmUsage(promptTokens = 10_000, completionTokens = 6_000)
            )
            // 10k * $2/1M + 6k * $6/1M = $0.02 + $0.036 = $0.056 -> exceeds $0.05 task cap
            assertEquals(0.056, delta, 0.001)
            assertEquals(delta, store.workspaceSpentUsd("ws_alpha"), 0.001)

            val blocked = store.checkBeforeRound(taskId = "kt_1", modelId = "custom-model", estContextTokens = 4000, roundNumber = 2)
            assertTrue(blocked.exceeded)
            assertEquals("TASK_CAP", blocked.reason)

            // Reload from disk and verify persistence
            val reloaded = BudgetLedgerStore(file)
            assertEquals(0.05, reloaded.perTaskLimitUsd(), 0.0001)
            assertEquals(1.00, reloaded.monthlyLimitUsd(), 0.0001)
            assertEquals(delta, reloaded.taskSpentUsd("kt_1"), 0.001)

            // Grant +$0.50 bonus and verify task resumes cleanly
            reloaded.grantTaskBonus("kt_1", 0.50)
            val afterBonus = reloaded.checkBeforeRound(taskId = "kt_1", modelId = "custom-model", estContextTokens = 4000, roundNumber = 2)
            assertFalse("Expected bonus to lift task cap block", afterBonus.exceeded)

            // Monthly cap check when exceeded
            reloaded.setBudgets(perTaskUsd = 0.0, monthlyUsd = 0.04)
            val monthlyHit = reloaded.checkBeforeRound(taskId = "kt_other", modelId = "custom-model", estContextTokens = 1000, roundNumber = 2)
            assertTrue(monthlyHit.exceeded)
            assertEquals("MONTHLY_CAP", monthlyHit.reason)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun standardBenchmarks_all20PassDeterministically() {
        val report = StandardBenchmarks.runAll(abi = "arm64-v8a")
        assertEquals(20, report.total)
        val failures = report.results.filterNot { it.passed }.joinToString { "${it.id}:${it.failReason}" }
        assertEquals("Expected 20/20 pass, failures=[$failures]", 0, report.failed)
        assertEquals(20, report.passed)
        assertTrue(report.toMarkdownSummary().contains("**PASS**"))
        println("BENCH20_JVM_SUMMARY total=${report.totalMs}ms\n" + report.toMarkdownSummary())
    }
}
