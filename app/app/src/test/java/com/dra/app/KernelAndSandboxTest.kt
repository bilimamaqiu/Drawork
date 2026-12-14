package com.dra.app

import com.dra.app.harness.AgentHarness
import com.dra.app.harness.KernelStepSnapshot
import com.dra.app.harness.KernelTaskState
import com.dra.app.harness.KernelTaskStore
import com.dra.app.vm.AppState
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class KernelAndSandboxTest {

    @Test
    fun kernelTaskStore_checkpointAndColdBootRecovery() {
        val tmpDir = Files.createTempDirectory("dra_tasks_test").toFile()
        try {
            val store1 = KernelTaskStore(tmpDir)
            val tRunning = store1.createTask(
                sessionId = "s_1",
                workspaceId = "ws_main",
                turnId = "turn_100",
                prompt = "Analyze sales.xlsx and generate chart",
                goalMode = true,
                sandboxMode = "workspace_write"
            )
            val tPaused = store1.createTask(
                sessionId = "s_2",
                workspaceId = "ws_main",
                turnId = "turn_101",
                prompt = "Pause check task",
                goalMode = false,
                sandboxMode = "workspace_write"
            )
            store1.checkpointTurnState(
                taskId = tRunning.id,
                round = 3,
                convoMessages = listOf(
                    mapOf("role" to "system", "content" to "huge system prompt"),
                    mapOf("role" to "user", "content" to listOf(
                        mapOf("type" to "text", "text" to "Inspect image"),
                        mapOf("type" to "image_url", "image_url" to mapOf("url" to "data:image/png;base64,AAAA"))
                    )),
                    mapOf("role" to "assistant", "content" to "Calling run_python"),
                    mapOf("role" to "tool", "tool_call_id" to "tc_1", "content" to "Total=42")
                ),
                partialContent = "Partial summary ",
                partialReasoning = "Checked sheet",
                addedSteps = listOf(
                    KernelStepSnapshot(1, 3, "run_python", true, "ran analysis", "verified")
                ),
                stateOverride = KernelTaskState.RUNNING
            )
            store1.checkpointTurnState(
                taskId = tPaused.id,
                round = 2,
                convoMessages = listOf(mapOf("role" to "user", "content" to "hello")),
                partialContent = "Wait here",
                partialReasoning = "",
                stateOverride = KernelTaskState.PAUSED
            )

            // Cold boot reload in a fresh store instance
            val store2 = KernelTaskStore(tmpDir)
            val interrupted = store2.markInterruptedOnColdBoot()
            assertEquals(1, interrupted.size)
            assertEquals(tRunning.id, interrupted.first().id)

            val reloadedRun = store2.get(tRunning.id)!!
            assertEquals(KernelTaskState.INTERRUPTED, reloadedRun.state)
            assertEquals(3, reloadedRun.currentRound)
            assertEquals("Partial summary ", reloadedRun.partialContent)
            assertEquals(1, reloadedRun.steps.size)
            assertEquals("verified", reloadedRun.steps.first().verificationStatus)

            val decoded = KernelTaskStore.decodeConvoSnapshot(reloadedRun)
            assertEquals(3, decoded.size) // system message stripped; user/assistant/tool preserved
            assertFalse(reloadedRun.convoSnapshotJson.contains("data:image/png;base64"))

            val reloadedPaused = store2.get(tPaused.id)!!
            assertEquals(KernelTaskState.PAUSED, reloadedPaused.state)
            assertTrue(reloadedPaused.state.isRecoverable)
            assertNotNull(store2.latestRecoverable("s_1"))

            // Retry & terminal cancel transition
            val retried = store2.incrementRetry(reloadedRun.id)!!
            assertEquals(KernelTaskState.RETRYING, retried.state)
            assertEquals(1, retried.retryCount)
            val cancelled = store2.transition(reloadedRun.id, KernelTaskState.CANCELLED, error = "Cancelled by user")!!
            assertTrue(cancelled.state.isTerminal)
            assertFalse(cancelled.state.isRecoverable)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun pausedSentinel_formatsCleanlyInBothLanguages() {
        val zh = AppState.buildFinalReplyText("", "", AgentHarness.TURN_PAUSED_SENTINEL, wasPaused = false, steps = emptyList(), zh = true)
        val en = AppState.buildFinalReplyText("", "", AgentHarness.TURN_PAUSED_SENTINEL, wasPaused = false, steps = emptyList(), zh = false)
        assertTrue(zh.contains("暂停"))
        assertTrue(en.contains("paused"))
    }
}
