package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class V034FullReActHarnessTest {

    private fun buildTestHarness(root: File): HarnessEnv {
        val ctx = FakeTestContext(root)
        val ws = WorkspaceManager(ctx)
        val fs = EngineFs(ws)
        val net = EngineNet(ws, fs, { "" })
        val runtimes = EngineRuntimes(ctx, ws)
        val mem = MemoryStore(ctx)
        val skills = SkillStore(ctx)
        val mcp = McpManager(ctx)
        val market = PluginMarket(runtimes, skills, mcp)
        val gateway = LlmGateway()
        val globalKernel = GlobalKernelConfig(ctx)
        val tasks = KernelTaskStore(ctx)
        val artifacts = WorkspaceArtifactEngine(ctx)
        val skillSdk = SkillSdkEngine(ctx)
        val budget = BudgetLedgerStore(ctx)
        val harness = AgentHarness(
            ws = ws,
            fs = fs,
            net = net,
            runtimes = runtimes,
            memory = mem,
            skills = skills,
            mcp = mcp,
            market = market,
            gateway = gateway,
            globalKernel = globalKernel,
            appCtx = ctx,
            tasks = tasks,
            artifacts = artifacts,
            skillSdk = skillSdk,
            budget = budget
        )
        return HarnessEnv(ctx, ws, mem, skills, mcp, market, tasks, budget, artifacts, harness)
    }

    private data class HarnessEnv(
        val ctx: FakeTestContext,
        val ws: WorkspaceManager,
        val mem: MemoryStore,
        val skills: SkillStore,
        val mcp: McpManager,
        val market: PluginMarket,
        val tasks: KernelTaskStore,
        val budget: BudgetLedgerStore,
        val artifacts: WorkspaceArtifactEngine,
        val harness: AgentHarness
    )

    private fun sseToolCall(id: String, name: String, args: Map<String, Any?>, promptTok: Int = 40, compTok: Int = 15): String {
        val tc = mapOf(
            "index" to 0,
            "id" to id,
            "type" to "function",
            "function" to mapOf("name" to name, "arguments" to JsonCodec.write(args))
        )
        val chunk1 = mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc)))))
        val chunk2 = mapOf(
            "choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls")),
            "usage" to mapOf("prompt_tokens" to promptTok, "completion_tokens" to compTok, "total_tokens" to (promptTok + compTok))
        )
        return "data: ${JsonCodec.write(chunk1)}\n\ndata: ${JsonCodec.write(chunk2)}\n\ndata: [DONE]\n\n"
    }

    private fun sseFinal(text: String, reasoning: String = "", promptTok: Int = 50, compTok: Int = 25): String {
        val sb = StringBuilder()
        if (reasoning.isNotBlank()) {
            sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("reasoning_content" to reasoning)))))).append("\n\n")
        }
        sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to text)))))).append("\n\n")
        sb.append("data: ").append(
            JsonCodec.write(
                mapOf(
                    "choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "stop")),
                    "usage" to mapOf("prompt_tokens" to promptTok, "completion_tokens" to compTok, "total_tokens" to (promptTok + compTok))
                )
            )
        ).append("\n\n")
        sb.append("data: [DONE]\n\n")
        return sb.toString()
    }

    private fun makeCallbacks(
        tier: String = AccessTier.FREE,
        approvalOutcome: ApprovalOutcome = ApprovalOutcome.ALLOW_ONCE,
        stepsOut: MutableList<ProcessStep> = CopyOnWriteArrayList(),
        todosOut: MutableList<SessionTodo> = CopyOnWriteArrayList(),
        writtenOut: MutableList<String> = CopyOnWriteArrayList()
    ): HarnessCallbacks = object : HarnessCallbacks {
        override fun currentTier(): String = tier
        override fun isDesktopPaired(): Boolean = false
        override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "unpaired", "unpaired")
        override fun requestApproval(req: PendingApproval): ApprovalOutcome = approvalOutcome
        override fun askUserQuestion(question: String): String = "Proceed with option A"
        override fun onTodosUpdated(todos: List<SessionTodo>) {
            todosOut.clear(); todosOut.addAll(todos)
        }
        override fun onSubagentUpdated(records: List<SubagentRecord>) {}
        override fun onProcessStep(step: ProcessStep) { stepsOut.add(step) }
        override fun onStreamDelta(textChunk: String) {}
        override fun onReasoningDelta(reasonChunk: String) {}
        override fun onWorkspaceFileWritten(path: String) { writtenOut.add(path) }
    }

    @Test
    fun fullReActLoopExecutesFsGitMemoryTodosCalcAskUserAndSubagentTools() {
        PhoneHttp.allowLanCleartextModels = true
        val root = Files.createTempDirectory("dra_react_full_").toFile()
        val roundNum = AtomicInteger(0)
        try {
            val env = buildTestHarness(root)
            // Pre-seed scoped memories to test scoped recall inside runTurnScoped
            env.mem.saveMemory("Global Pref", "Use metric units", pinned = true, scope = MemoryItem.SCOPE_GLOBAL)
            env.mem.saveMemory("Other Project Secret", "Secret project omega", scope = MemoryItem.SCOPE_PROJECT, workspaceId = "ws_other")

            SharedLoopbackHttp { _, _, _, body ->
                // Subagent call detection
                if (body.contains("focused subagent")) {
                    return@SharedLoopbackHttp 200 to sseFinal("Subagent verified hello.txt cleanly.")
                }
                when (roundNum.incrementAndGet()) {
                    1 -> 200 to sseToolCall("c1", "write_file", mapOf("path" to "hello.txt", "content" to "hello world\nsecond line"))
                    2 -> 200 to sseToolCall("c2", "edit_file", mapOf("path" to "hello.txt", "old_str" to "hello", "new_str" to "hi"))
                    3 -> 200 to sseToolCall("c3", "read_file", mapOf("path" to "hello.txt"))
                    4 -> 200 to sseToolCall("c4", "search_text", mapOf("query" to "second"))
                    5 -> 200 to sseToolCall("c5", "list_dir", mapOf("path" to ""))
                    6 -> 200 to sseToolCall("c6", "diff_changes", emptyMap())
                    7 -> 200 to sseToolCall("c7", "calc", mapOf("expr" to "(12 + 8) * 3"))
                    8 -> 200 to sseToolCall("c8", "todo_write", mapOf("todos" to listOf(mapOf("id" to "t1", "text" to "Verify file", "status" to "done"))))
                    9 -> 200 to sseToolCall("c9", "memory_save", mapOf("title" to "Build Note", "content" to "Use JDK 17", "tags" to listOf("build")))
                    10 -> 200 to sseToolCall("c10", "memory_search", mapOf("query" to "JDK 17"))
                    11 -> 200 to sseToolCall("c11", "skill_list", emptyMap())
                    12 -> 200 to sseToolCall("c12", "git_status", emptyMap())
                    13 -> 200 to sseToolCall("c13", "git_commit", mapOf("message" to "Initial test commit"))
                    14 -> 200 to sseToolCall("c14", "git_log", mapOf("limit" to 5))
                    15 -> 200 to sseToolCall("c15", "ask_user", mapOf("question" to "Proceed?"))
                    16 -> 200 to sseToolCall("c16", "subagent_start", mapOf("name" to "Verifier", "role" to "QA", "prompt" to "Check hello.txt"))
                    else -> 200 to sseFinal("All 16 tools executed and verified!", reasoning = "Verified workspace state.")
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "deepseek-chat",
                    effort = "off",
                    maxTokens = 2048,
                    deviceId = "test"
                )
                val steps = CopyOnWriteArrayList<ProcessStep>()
                val todos = CopyOnWriteArrayList<SessionTodo>()
                val written = CopyOnWriteArrayList<String>()
                val task = env.tasks.createTask("sess_react", "default", "turn_r1", "Run full verification", goalMode = false, sandboxMode = AccessTier.FREE)
                env.ws.beginTurnChanges("sess_react")

                val resp = env.harness.runTurn(
                    endpoint = ep,
                    history = listOf(mapOf("role" to "user", "content" to "Create hello.txt, edit it, commit via git, check calc and subagent.")),
                    lang = "en",
                    cb = makeCallbacks(tier = AccessTier.FREE, stepsOut = steps, todosOut = todos, writtenOut = written),
                    sessionId = "sess_react",
                    workspaceId = "default",
                    turnId = "turn_r1",
                    taskId = task.id
                )
                assertEquals("", resp.error)
                assertTrue(resp.content.contains("All 16 tools executed"))
                assertTrue(resp.usage.promptTokens > 0)
                assertTrue(resp.usage.subagentTokens > 0)
                assertTrue("Expected written callback for hello.txt", written.any { it.contains("hello.txt") })
                assertEquals(1, todos.size)
                assertTrue(steps.size >= 14)
                assertEquals("hi world\nsecond line", File(env.ws.activeDir(), "hello.txt").readText(Charsets.UTF_8))
                assertTrue("Budget ledger should record spend", env.budget.taskSpentUsd(task.id) > 0.0)
                assertEquals(KernelTaskState.COMPLETED, env.tasks.get(task.id)?.state)
                assertEquals(1, env.harness.allSubagents().size)
                assertEquals("done", env.harness.allSubagents().first().status)
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun guardedApprovalDenyAndBudgetCapPauseAndAbortWorkCleanly() {
        PhoneHttp.allowLanCleartextModels = true
        val root = Files.createTempDirectory("dra_react_guard_").toFile()
        try {
            val env = buildTestHarness(root)
            val round = AtomicInteger(0)
            SharedLoopbackHttp { _, _, _, _ ->
                when (round.incrementAndGet()) {
                    1 -> 200 to sseToolCall("d1", "write_file", mapOf("path" to "denied.txt", "content" to "nope"))
                    else -> 200 to sseFinal("Understood, write was denied.")
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "deepseek-chat",
                    effort = "off",
                    maxTokens = 1024,
                    deviceId = "test"
                )
                // 1. Guarded mode DENY blocks write_file cleanly
                val rDeny = env.harness.runTurn(
                    endpoint = ep,
                    history = listOf(mapOf("role" to "user", "content" to "Write denied.txt")),
                    lang = "en",
                    cb = makeCallbacks(tier = AccessTier.GUARDED, approvalOutcome = ApprovalOutcome.DENY),
                    sessionId = "sess_guard"
                )
                assertFalse("Denied file must NOT be created", File(env.ws.activeDir(), "denied.txt").exists())
                assertTrue(rDeny.content.contains("denied"))

                // 2. Steering queue enqueue/drain/clear & abort session
                assertTrue(env.harness.steerSession("sess_guard", "Switch to JSON output"))
                assertEquals(listOf("Switch to JSON output"), env.harness.drainSteering("sess_guard"))
                env.harness.steerSession("sess_guard", "Temp")
                env.harness.clearSteering("sess_guard")
                assertTrue(env.harness.drainSteering("sess_guard").isEmpty())

                // 3. Budget cap triggers clean pause before LLM call
                env.budget.setBudgets(perTaskUsd = 0.0001, monthlyUsd = 10.0)
                val bTask = env.tasks.createTask("sess_budget", "default", "turn_b1", "Expensive call", goalMode = false, sandboxMode = AccessTier.FREE)
                env.budget.recordRoundSpend(bTask.id, "default", "gpt-4o", LlmUsage(promptTokens = 50_000, completionTokens = 20_000, usageReported = true))
                val rPaused = env.harness.runTurn(
                    endpoint = ep.copy(modelId = "gpt-4o"),
                    history = listOf(mapOf("role" to "user", "content" to "Do expensive work")),
                    lang = "en",
                    cb = makeCallbacks(tier = AccessTier.FREE),
                    sessionId = "sess_budget",
                    taskId = bTask.id
                )
                assertTrue(rPaused.error.startsWith(BudgetLedgerStore.BUDGET_EXCEEDED_PREFIX))
                assertEquals(KernelTaskState.PAUSED, env.tasks.get(bTask.id)?.state)

                // 4. Abort cancels session & restores subagent snapshots
                env.harness.restoreSubagents(
                    listOf(SubagentRecord("sub_9", "Worker", "p", "running", sessionId = "sess_abort"))
                )
                assertEquals("stopped", env.harness.getSubagent("sub_9")?.status)
                env.harness.abort("sess_abort")
                assertTrue(env.harness.isAborted("sess_abort"))
                env.harness.resetAbort("sess_abort")
                assertFalse(env.harness.isAborted("sess_abort"))
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
