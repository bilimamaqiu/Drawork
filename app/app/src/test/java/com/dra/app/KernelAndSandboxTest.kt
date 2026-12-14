package com.dra.app

import com.dra.app.harness.AccessTier
import com.dra.app.harness.AgentHarness
import com.dra.app.harness.FileNode
import com.dra.app.harness.KernelStepSnapshot
import com.dra.app.harness.KernelTaskState
import com.dra.app.harness.KernelTaskStore
import com.dra.app.harness.ResultVerifier
import com.dra.app.harness.SandboxMode
import com.dra.app.harness.SandboxPolicy
import com.dra.app.harness.MarketEntry
import com.dra.app.harness.SkillEntry
import com.dra.app.harness.ToolOutput
import com.dra.app.harness.ToolsCatalog
import com.dra.app.vm.AppState
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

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

    @Test
    fun sandboxPolicy_threeTierIsolationAndEnvSanitization() {
        val wsDir = Files.createTempDirectory("dra_sb_ws").toFile()
        try {
            // 1. READ_ONLY allows fs.read and blocks write_file / shell / python / UI clicks
            assertTrue(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.READ_ONLY, "read_file", AccessTier.ACT_FS_READ,
                    mapOf("path" to "notes.txt"), wsDir
                ).allowed
            )
            assertFalse(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.READ_ONLY, "write_file", AccessTier.ACT_FS_WRITE,
                    mapOf("path" to "notes.txt", "content" to "x"), wsDir
                ).allowed
            )
            assertFalse(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.READ_ONLY, "shell", AccessTier.ACT_SHELL,
                    mapOf("command" to "ls"), wsDir
                ).allowed
            )

            // 2. WORKSPACE_WRITE allows inside workspace, blocks escapes & private keystores
            assertTrue(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.WORKSPACE_WRITE, "write_file", AccessTier.ACT_FS_WRITE,
                    mapOf("path" to "out/report.md", "content" to "ok"), wsDir
                ).allowed
            )
            assertFalse(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.WORKSPACE_WRITE, "read_file", AccessTier.ACT_FS_READ,
                    mapOf("path" to "../../../../etc/passwd"), wsDir
                ).allowed
            )
            assertFalse(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.WORKSPACE_WRITE, "shell", AccessTier.ACT_SHELL,
                    mapOf("command" to "cat /sdcard/secret.txt"), wsDir
                ).allowed
            )

            // 3. FULL_ACCESS permits /sdcard while STILL blocking private app keystore prefs
            assertTrue(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.FULL_ACCESS, "shell", AccessTier.ACT_SHELL,
                    mapOf("command" to "ls /sdcard/Download"), wsDir
                ).allowed
            )
            assertFalse(
                SandboxPolicy.evaluateToolCall(
                    SandboxMode.FULL_ACCESS, "read_file", AccessTier.ACT_FS_READ,
                    mapOf("path" to "/data/data/com.dra.app/shared_prefs/dra_byok.xml"), wsDir
                ).allowed
            )

            // 4. Environment sanitization removes sensitive keys/tokens
            val env = linkedMapOf(
                "PATH" to "/system/bin",
                "HOME" to "/data/local/tmp",
                "OPENAI_API_KEY" to "sk-secret",
                "DRA_AUTH_TOKEN" to "tok-123",
                "DB_PASSWORD" to "pwd"
            )
            SandboxPolicy.sanitizeEnv(env)
            assertTrue("PATH" in env && "HOME" in env)
            assertFalse("OPENAI_API_KEY" in env)
            assertFalse("DRA_AUTH_TOKEN" in env)
            assertFalse("DB_PASSWORD" in env)

            // 5. Audit ring buffer stores entries
            SandboxPolicy.clearAudits()
            SandboxPolicy.audit("s1", "write_file", SandboxMode.READ_ONLY, false, "a.txt", "blocked")
            assertEquals(1, SandboxPolicy.recentAudits(10).size)
        } finally {
            wsDir.deleteRecursively()
        }
    }

    @Test
    fun resultVerifier_validatesFilesOoxmlPdfAndRuntimeErrors() {
        val wsDir = Files.createTempDirectory("dra_rv_ws").toFile()
        try {
            val resolver: (String) -> FileNode = { rel -> FileNode(wsDir, rel, "") }

            // Missing file -> FAIL retriable
            val missing = ResultVerifier.verifyToolExecution(
                "write_file",
                mapOf("path" to "missing.txt", "content" to "hi"),
                ToolOutput(true, "wrote", "ok"),
                resolver
            )
            assertFalse(missing.passed)
            assertTrue(missing.retriable)

            // Real file -> PASS
            File(wsDir, "ok.txt").writeText("hello")
            val validWrite = ResultVerifier.verifyToolExecution(
                "write_file",
                mapOf("path" to "ok.txt", "content" to "hello"),
                ToolOutput(true, "wrote", "ok"),
                resolver
            )
            assertTrue(validWrite.passed)

            // Corrupt PDF -> FAIL; Real PDF header + >=64B -> PASS
            File(wsDir, "bad.pdf").writeText("not a pdf")
            assertFalse(
                ResultVerifier.verifyToolExecution(
                    "export_file",
                    mapOf("path" to "bad.pdf"),
                    ToolOutput(true, "exported", "ok"),
                    resolver
                ).passed
            )
            File(wsDir, "good.pdf").writeText("%PDF-1.4\n" + "x".repeat(80))
            assertTrue(
                ResultVerifier.verifyToolExecution(
                    "export_file",
                    mapOf("path" to "good.pdf"),
                    ToolOutput(true, "exported", "ok"),
                    resolver
                ).passed
            )

            // Valid XLSX zip -> PASS
            val baos = ByteArrayOutputStream()
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("[Content_Types].xml"))
                zos.write("<Types/>".toByteArray())
                zos.closeEntry()
            }
            File(wsDir, "report.xlsx").writeBytes(baos.toByteArray())
            assertTrue(
                ResultVerifier.verifyToolExecution(
                    "export_file",
                    mapOf("path" to "report.xlsx"),
                    ToolOutput(true, "exported", "ok"),
                    resolver
                ).passed
            )

            // Uncaught Python traceback in stdout -> FAIL
            assertFalse(
                ResultVerifier.verifyToolExecution(
                    "run_python",
                    mapOf("code" to "1/0"),
                    ToolOutput(true, "ran", "Traceback (most recent call last):\nZeroDivisionError: division by zero"),
                    resolver
                ).passed
            )
        } finally {
            wsDir.deleteRecursively()
        }
    }

    @Test
    fun allToolsAndMarketModels_haveEnglishLocalization() {
        assertTrue(ToolsCatalog.ALL.isNotEmpty())
        for (spec in ToolsCatalog.ALL) {
            assertTrue("Tool ${spec.name} missing titleEn", spec.titleEn.isNotBlank())
            assertTrue("Tool ${spec.name} missing descEn", spec.descEn.isNotBlank())
            assertFalse("Tool ${spec.name} titleEn contains Chinese", spec.titleEn.any { it in '\u4e00'..'\u9fff' })
            assertFalse("Tool ${spec.name} descEn contains Chinese", spec.descEn.any { it in '\u4e00'..'\u9fff' })
        }
        val m = MarketEntry(
            id = "m1",
            title = "测试",
            kind = "skill",
            category = "开发",
            description = "中文描述",
            version = "1.0.0",
            titleEn = "Test Skill",
            descriptionEn = "English description"
        )
        assertEquals("Test Skill", m.displayTitle(zh = false))
        assertEquals("Dev", m.displayCategory(zh = false))
        assertEquals("English description", m.displayDescription(zh = false))
        val sk = SkillEntry("s1", "技能", "中文", "builtin", true, "", "Skill Name", "English desc")
        assertEquals("Skill Name", sk.displayName(zh = false))
        assertEquals("English desc", sk.displayDescription(zh = false))
    }

    @Test
    fun telemetryUsageChunkMergeAndGenTpsAccuracy() {
        // Chunk 1 reports Anthropic-style input tokens; Chunk 2 reports only output tokens (must NOT clobber promptTokens to 0)
        val c1 = com.dra.app.harness.LlmGateway.mergeStreamUsageChunk(
            com.dra.app.harness.LlmUsage(),
            mapOf("usage" to mapOf("input_tokens" to 1200, "cache_read_input_tokens" to 800))
        )
        assertEquals(1200, c1.promptTokens)
        assertEquals(800, c1.cachedTokens)
        assertTrue(c1.usageReported)

        val c2 = com.dra.app.harness.LlmGateway.mergeStreamUsageChunk(
            c1,
            mapOf("usage" to mapOf("output_tokens" to 350))
        )
        assertEquals(1200, c2.promptTokens)
        assertEquals(350, c2.completionTokens)
        assertEquals(800, c2.cachedTokens)
        assertEquals(1550, c2.totalTokens)
        assertEquals(1200, c2.contextPromptTokens)

        // Single micro-burst (< 120ms) with short elapsed must not emit absurd 5000+ tok/s artifacts
        assertEquals(0.0, com.dra.app.harness.ModelCap.computeGenTps(200, 5L, 40L), 0.01)
        // Normal streaming generation duration computes accurate tok/s
        assertEquals(50.0, com.dra.app.harness.ModelCap.computeGenTps(100, 2000L, 2500L), 0.01)
    }
}
