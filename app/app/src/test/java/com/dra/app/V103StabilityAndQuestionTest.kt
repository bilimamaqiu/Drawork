package com.dra.app

import com.dra.app.data.local.SessionStore
import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Comprehensive regression suite for v1.0.3 stability audit (115 items)
 * and the new AI-to-User Interactive Question module (AskUserQuestion).
 */
class V103StabilityAndQuestionTest {

    @Test
    fun userQuestionCodec_handlesLegacyStructuredCodexAndDshRoundTrip() {
        // 1. Legacy numbered options string
        val legacy = UserQuestionCodec.fromLegacyString(
            "Which mode should I use?\n1. Fast (Recommended)\n2. Thorough",
            sourceBackend = "drawork"
        )
        assertEquals(1, legacy.questions.size)
        assertEquals("drawork", legacy.sourceBackend)
        assertTrue(legacy.questions.first().options.size >= 2)

        // 2. Structured tool args with multi-question, multi-select, descriptions, secret
        val structured = UserQuestionCodec.fromToolArgs(
            mapOf(
                "title" to "Deploy Options",
                "questions" to listOf(
                    mapOf(
                        "id" to "env",
                        "header" to "Target",
                        "question" to "Select deployment targets",
                        "multi_select" to true,
                        "options" to listOf(
                            mapOf("label" to "Staging", "description" to "Pre-prod cluster", "recommended" to true),
                            mapOf("label" to "Production", "description" to "Live traffic")
                        )
                    ),
                    mapOf(
                        "id" to "token",
                        "header" to "Secret",
                        "question" to "Optional deploy token?",
                        "is_secret" to true,
                        "allow_custom_input" to true
                    )
                )
            ),
            sourceBackend = "drawork"
        )
        assertEquals("Deploy Options", structured.title)
        assertEquals(2, structured.questions.size)
        assertTrue(structured.questions[0].multiSelect)
        assertTrue(structured.questions[0].options[0].recommended)
        assertEquals("Pre-prod cluster", structured.questions[0].options[0].description)
        assertTrue(structured.questions[1].isSecret)

        val summary = UserQuestionCodec.formatPlainSummary(
            structured,
            mapOf("env" to listOf("Staging", "Production"), "token" to listOf("tok_123"))
        )
        assertTrue(summary.contains("[Target]"))
        assertTrue(summary.contains("Staging, Production"))
        assertTrue(summary.contains("tok_123"))

        // 3. Codex item/tool/requestUserInput round-trip
        val codexReq = UserQuestionCodec.fromCodexRpcParams(
            mapOf(
                "itemId" to "call_42",
                "questions" to listOf(
                    mapOf(
                        "id" to "q_style",
                        "header" to "Style",
                        "question" to "Choose theme",
                        "options" to listOf(
                            mapOf("label" to "Warm Paper", "description" to "Default light"),
                            mapOf("label" to "OLED Dark", "description" to "Pure black")
                        )
                    )
                )
            )
        )
        assertEquals("codex", codexReq.sourceBackend)
        assertEquals("call_42", codexReq.id)
        val codexResp = UserQuestionResponse(
            cancelled = false,
            answersById = mapOf("q_style" to listOf("Warm Paper")),
            plainSummary = "Warm Paper"
        )
        val wire = UserQuestionCodec.toCodexRpcResult(codexReq, codexResp)
        val answersMap = wire["answers"] as Map<*, *>
        val qStyleMap = answersMap["q_style"] as Map<*, *>
        assertEquals(listOf("Warm Paper"), qStyleMap["answers"])

        // Cancelled response produces empty answers map
        val cancelWire = UserQuestionCodec.toCodexRpcResult(codexReq, UserQuestionResponse(cancelled = true))
        assertTrue((cancelWire["answers"] as Map<*, *>).isEmpty())

        // 4. DSH question/request parsing
        val dshReq = UserQuestionCodec.fromDshRpcParams(
            mapOf("question" to "Proceed with migration?", "options" to listOf("(Recommended) Yes", "No"))
        )
        assertEquals("dsh", dshReq.sourceBackend)
        assertTrue(dshReq.questions.first().options.first().recommended)
    }

    @Test
    fun stopThenNextTurn_clearExactAbortPreventsPermanentSessionPoisoning() {
        val dir = Files.createTempDirectory("dra_v103_abort_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val lx = LinuxContainerEngine(ctx, ws)
            val engine = OfficialBackendEngine(
                ctx = ctx,
                stateFile = File(dir, "backends_state.json"),
                ws = ws,
                runtimes = null,
                virtualDisplay = null,
                gateway = LlmGateway(),
                linux = lx
            )

            // Simulate user pressing Stop on session "s1"
            engine.abortTurn("s1")
            assertTrue(engine.isKeyCancelled("s1"))
            assertTrue(engine.isKeyCancelled("s1::oldTurn"))

            // Next turn clears bare sessionId so future turns in the same session are NOT poisoned
            engine.clearExactAbort("s1")
            assertFalse(engine.isKeyCancelled("s1"))
            assertFalse(engine.isKeyCancelled("s1::newTurn"))

            // Direct LinuxContainerEngine exact cancel clear
            lx.cancelTurnProcesses("s2")
            assertTrue(lx.isKeyCancelled("s2::t1"))
            lx.clearExactCancelledKey("s2")
            assertFalse(lx.isKeyCancelled("s2::t2"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun streamParsersAndPathMapper_preserveWhitespaceErrorsAndBlankArgs() {
        // 1. BackendPathMapper must preserve blank argument instead of mapping to /workspace
        val mapped = BackendPathMapper.mapCommandArgsForLinux(listOf("echo", "", "/data/ws/a.txt"), File("/data/ws"))
        assertEquals(listOf("echo", "", "/workspace/a.txt"), mapped)

        // 2. DSH JSONL parser preserves whitespace-only deltas and does not inject extra \n on thinking chunks
        val dshText = StringBuilder()
        val dshReason = StringBuilder()
        val dshSteps = ArrayList<ProcessStep>()
        val dshSid = OfficialBackendEngine.AtomicStringBox()
        val dshErr = OfficialBackendEngine.AtomicStringBox()
        val dshUsage = OfficialBackendModels.UsageAccumulator()

        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"text","delta":"Hello"}""",
            dshText, dshReason, dshSteps, "t_dsh", dshSid, dshErr, dshUsage
        )
        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"text","delta":" "}""",
            dshText, dshReason, dshSteps, "t_dsh", dshSid, dshErr, dshUsage
        )
        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"text","delta":"World"}""",
            dshText, dshReason, dshSteps, "t_dsh", dshSid, dshErr, dshUsage
        )
        assertEquals("Hello World", dshText.toString())

        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"thinking","delta":"step"}""",
            dshText, dshReason, dshSteps, "t_dsh", dshSid, dshErr, dshUsage
        )
        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"thinking","delta":"1"}""",
            dshText, dshReason, dshSteps, "t_dsh", dshSid, dshErr, dshUsage
        )
        assertEquals("step1", dshReason.toString())

        // 3. Antigravity stream-json preserves whitespace delta and fails properly on legacy is_error:true
        val agyText = StringBuilder()
        val agyReason = StringBuilder()
        val agySteps = ArrayList<ProcessStep>()
        val agySid = OfficialBackendEngine.AtomicStringBox()
        val agyErr = OfficialBackendEngine.AtomicStringBox()
        val agyUsage = OfficialBackendModels.UsageAccumulator()
        val agyState = OfficialBackendModels.AgyStreamState()

        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"text_delta","text":"  "}""",
            agyText, agyReason, agySteps, "t_agy", "agy", agySid, agyErr, agyUsage, agyState
        )
        assertEquals("  ", agyText.toString())

        val agyText2 = StringBuilder()
        val agyErr2 = OfficialBackendEngine.AtomicStringBox()
        val agyState2 = OfficialBackendModels.AgyStreamState()
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"type":"result","is_error":true,"result":"Quota exceeded"}""",
            agyText2, StringBuilder(), ArrayList(), "t_agy2", "agy",
            OfficialBackendEngine.AtomicStringBox(), agyErr2, OfficialBackendModels.UsageAccumulator(), agyState2
        )
        assertEquals("", agyText2.toString())
        assertEquals("Quota exceeded", agyErr2.value)
        assertFalse(agyState2.completedCleanly)
    }

    @Test
    fun sandboxPolicy_blocksWorkshopSubstringBypassUserUidAndMoveFileEscape() {
        val dir = Files.createTempDirectory("dra_v103_sandbox_").toFile()
        try {
            val wsDir = File(dir, "files/workshop").apply { mkdirs() }

            // Substring "/files/workshop" must NOT bypass keystore check on another token
            val dec1 = SandboxPolicy.evaluateToolCall(
                SandboxMode.FULL_ACCESS,
                "shell",
                AccessTier.ACT_SHELL,
                mapOf("command" to "ls ${wsDir.absolutePath} && cat /data/data/com.dra.app.open/shared_prefs/dra_byok_v2.xml"),
                wsDir
            )
            assertFalse("Expected shared_prefs access blocked even when /files/workshop appears in cmd", dec1.allowed)

            // Multi-user /data/user/10/ path must also be blocked
            val dec2 = SandboxPolicy.evaluateToolCall(
                SandboxMode.FULL_ACCESS,
                "shell",
                AccessTier.ACT_SHELL,
                mapOf("command" to "cat /data/user/10/com.dra.app.open/shared_prefs/dra_byok_v2.xml"),
                wsDir
            )
            assertFalse("Expected /data/user/10/ shared_prefs blocked", dec2.allowed)

            // move_file src/dst traversal in WORKSPACE_WRITE must be blocked
            val dec3 = SandboxPolicy.evaluateToolCall(
                SandboxMode.WORKSPACE_WRITE,
                "move_file",
                AccessTier.ACT_FS_WRITE,
                mapOf("src" to "ok.txt", "dst" to "../../outside.txt"),
                wsDir
            )
            assertFalse("Expected move_file dst traversal blocked", dec3.allowed)

            val dec4 = SandboxPolicy.evaluateToolCall(
                SandboxMode.WORKSPACE_WRITE,
                "move_file",
                AccessTier.ACT_FS_WRITE,
                mapOf("src" to "../../outside.txt", "dst" to "ok.txt"),
                wsDir
            )
            assertFalse("Expected move_file src traversal blocked", dec4.allowed)

            // READ_ONLY blocks mutating tools
            for (t in listOf("write_file" to AccessTier.ACT_FS_WRITE, "shell" to AccessTier.ACT_SHELL, "phone_use" to AccessTier.ACT_SYSTEM)) {
                val r = SandboxPolicy.evaluateToolCall(SandboxMode.READ_ONLY, t.first, t.second, emptyMap(), wsDir)
                assertFalse("READ_ONLY must reject ${t.first}", r.allowed)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun fileNodeMoveTo_safeOnSelfMoveCaseRenameAndWalkFilesSkipsEnv() {
        val dir = Files.createTempDirectory("dra_v103_move_").toFile()
        try {
            val f = File(dir, "Report.txt").apply { writeText("important data") }
            File(dir, ".env").writeText("API_KEY=super_secret_123")
            File(dir, ".env.local").writeText("TOKEN=abc")
            File(dir, "visible.txt").writeText("hello")

            val rootNode = FileNode(dir, "", "ws")
            val srcNode = FileNode(dir, "Report.txt", "ws")

            // Self-move must keep file intact
            assertTrue(srcNode.moveTo(FileNode(dir, "Report.txt", "ws"), overwrite = true))
            assertTrue(f.exists())
            assertEquals("important data", f.readText())

            // Case-only rename must keep content intact
            val lowerFile = File(dir, "report.txt")
            assertTrue(srcNode.moveTo(FileNode(dir, "report.txt", "ws"), overwrite = true))
            assertTrue(lowerFile.exists())
            assertEquals("important data", lowerFile.readText())

            // HarnessCore.nameOf must return top-level filenames too
            assertEquals("", HarnessCore.nameOf(""))
            assertEquals("visible.txt", HarnessCore.nameOf("visible.txt"))
            assertEquals("b.txt", HarnessCore.nameOf("a/b.txt"))

            // walkFiles must never expose .env* secrets
            val walked = rootNode.walkFiles().map { it.nameOf() }
            assertFalse(".env must be excluded from walkFiles", ".env" in walked)
            assertFalse(".env.local must be excluded from walkFiles", ".env.local" in walked)
            assertTrue("visible.txt" in walked)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun turnCheckpointStore_preservesBinaryBytesExactlyOnRollback() {
        val dir = Files.createTempDirectory("dra_v103_ckpt_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val store = TurnCheckpointStore(ctx)
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0xFF.toByte(), 0xFE.toByte(), 0x80.toByte(), 0x00, 0x42
            )
            val node = ws.nodeFor("chart.png")!!
            assertTrue(node.putBytes(pngBytes, append = false))

            val ckpt = store.savePreActionWorkspaceSnapshot(
                snapshotId = "snap_bin_1",
                sessionId = "s1",
                workspaceId = ws.activeWorkspaceId(),
                workspaceRoot = ws.activeDir()
            )
            assertNotNull(ckpt)
            assertTrue(ckpt!!.files.any { it.path == "chart.png" && it.isBinaryBase64 })

            assertTrue(node.putBytes("corrupted".toByteArray(), append = false))
            val restored = store.rollback(ckpt.id, ws)
            assertTrue("Rollback failed: ${restored.exceptionOrNull()}", restored.isSuccess)
            assertArrayEquals(pngBytes, ws.nodeFor("chart.png")!!.bytes())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun kernelTaskStore_deleteAndClearRemoveBakPreventingResurrection() {
        val dir = Files.createTempDirectory("dra_v103_ktask_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val store1 = KernelTaskStore(ctx)
            val t = store1.createTask(
                sessionId = "s_del",
                workspaceId = "ws1",
                turnId = "turn_del_1",
                prompt = "test task",
                goalMode = false,
                sandboxMode = "workspace_write"
            )
            // Transition twice so atomic save creates both .json and .json.bak
            store1.transition(t.id, KernelTaskState.PAUSED)
            store1.transition(t.id, KernelTaskState.COMPLETED)

            val tasksDir = File(ctx.filesDir, "tasks")
            assertTrue(File(tasksDir, "task_${t.id}.json").exists())

            store1.deleteTask(t.id)
            assertFalse(File(tasksDir, "task_${t.id}.json").exists())
            assertFalse(File(tasksDir, "task_${t.id}.json.bak").exists())

            // Reload fresh store -> deleted task must NOT resurrect from .bak
            val store2 = KernelTaskStore(ctx)
            assertNull(store2.get(t.id))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun jsonCodecAndEvalCalc_resistDeepNestingAndFixUnaryPowerPrecedence() {
        val deepJson = "[".repeat(400) + "1" + "]".repeat(400)
        assertNull("Deeply nested JSON must fail safely without StackOverflowError", JsonCodec.parseOrNull(deepJson))

        val deepExpr = "(".repeat(180) + "1+1" + ")".repeat(180)
        assertTrue("Deeply nested calc expression should fail cleanly", HarnessCore.evalCalc(deepExpr).isFailure)

        assertEquals(-4.0, HarnessCore.evalCalc("-2^2").getOrThrow(), 1e-9)
        assertEquals(4.0, HarnessCore.evalCalc("(-2)^2").getOrThrow(), 1e-9)
        assertEquals(-8.0, HarnessCore.evalCalc("-2^3").getOrThrow(), 1e-9)
    }

    @Test
    fun memoryStore_redactsFullPemPrivateKeyBody() {
        val dir = Files.createTempDirectory("dra_v103_mem_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val mem = MemoryStore(ctx)
            val pem = """
                Keep this note:
                -----BEGIN RSA PRIVATE KEY-----
                MIIEowIBAAKCAQEA1234567890SECRETKEYBODYLINE1
                SECRETKEYBODYLINE2ABCDEF1234567890
                -----END RSA PRIVATE KEY-----
                End of note.
            """.trimIndent()
            val saved = mem.saveMemory(
                title = "deploy_key",
                content = pem,
                scope = MemoryItem.SCOPE_PROJECT,
                workspaceId = "ws1"
            )
            assertFalse("PEM body line 1 leaked!", saved.content.contains("SECRETKEYBODYLINE1"))
            assertFalse("PEM body line 2 leaked!", saved.content.contains("SECRETKEYBODYLINE2"))
            assertTrue(saved.content.contains("[REDACTED]"))
            assertTrue(saved.content.contains("End of note."))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun phoneUseProtocol_supportsIntentAndDeeplinkAsMutatingActions() {
        assertTrue("intent" in PhoneUseProtocol.SUPPORTED_ACTIONS)
        assertTrue("deeplink" in PhoneUseProtocol.SUPPORTED_ACTIONS)
        assertTrue("intent" in PhoneUseProtocol.MUTATING_ACTIONS)
        assertTrue("deeplink" in PhoneUseProtocol.MUTATING_ACTIONS)

        val obs = ObservationPacket(
            observationId = "obs_1",
            taskId = "t_1",
            display = "virtual",
            app = ObservationApp(pkg = "tv.danmaku.bili", activity = "Main", windowTitle = "Bilibili"),
            screenshot = "screen.png",
            uiTree = emptyList(),
            state = ObservationState(keyboardVisible = false, dialogVisible = false, loading = false, secureWindow = false)
        )
        val batchRes = PhoneUseProtocol.parseBatch(
            """{"observation_id":"obs_1","actions":[{"type":"deeplink","text":"bilibili://search"}]}"""
        )
        assertTrue("Expected deeplink batch parsed cleanly: ${batchRes.exceptionOrNull()}", batchRes.isSuccess)
        val validation = PhoneUseProtocol.validateBatch(batchRes.getOrThrow(), obs, PhoneUseAppPolicy.LOW_RISK_AUTO)
        assertTrue("Expected deeplink batch valid: ${validation.messageEn}", validation.allowed)
    }

    @Test
    fun appUpdateEngine_stripsVerificationFooterAndComparesPrereleaseSemver() {
        val releaseBody = """
            ### English Changelog
            - Fixed bugs.

            ### 中文更新日志
            - 修复了若干核心缺陷。

            ### Verification
            - **Signing Cert SHA-256**: `83:7F:61`
        """.trimIndent()
        val zhNotes = AppUpdateEngine.extractLocalizedNotes(releaseBody, zh = true)
        assertTrue(zhNotes.contains("修复了若干核心缺陷"))
        assertFalse("Verification footer leaked into Chinese notes: $zhNotes", zhNotes.contains("Signing Cert"))

        assertTrue(AppUpdateEngine.compareSemver("1.0.2", "1.0.2-rc1") > 0)
        assertTrue(AppUpdateEngine.compareSemver("1.0.2-rc1", "1.0.2") < 0)
        assertTrue(AppUpdateEngine.compareSemver("1.0.2-rc2", "1.0.2-rc1") > 0)
        assertTrue(AppUpdateEngine.compareSemver("1.0.2-beta.1", "1.0.2-rc.1") < 0)
        assertEquals(0, AppUpdateEngine.compareSemver("0.2.3", "v0.2.3-stable"))
    }

    @Test
    fun engineFsNetAndDocParser_preserveNewlinesPatchRegexMetaAndOrderPdfTokens() {
        // 1. EngineNet.stripHtml preserves paragraph newlines
        val stripped = EngineNet.stripHtml("<div><h1>Title</h1><p>First   paragraph</p><p>Second paragraph</p></div>")
        assertTrue("stripHtml must keep line breaks: $stripped", stripped.contains("\n"))
        assertTrue(stripped.contains("First paragraph"))
        assertTrue(stripped.contains("Second paragraph"))

        // 2. EngineFs.patchHtmlElementSource handles regex metacharacters + multi-line whitespace
        val srcHtml = "<html><body><p>Price:\n   \$100 (USD) [promo]</p></body></html>"
        val patched = EngineFs.patchHtmlElementSource(
            html = srcHtml,
            tag = "p",
            oldText = "Price: \$100 (USD) [promo]",
            newText = "Price: \$80 (Sale)",
            stylePatch = emptyMap()
        )
        assertNotNull("Expected patchHtmlElementSource to match collapsed whitespace & regex chars", patched)
        assertTrue(patched!!.contains("\$80 (Sale)"))

        // 3. DocParserEngine preserves exact document order of mixed Tj and TJ operators
        val syntheticPdf = "%PDF-1.4\nBT (Hello ) Tj [(World) -10 ( 2026)] TJ ET\n%%EOF".toByteArray(Charsets.ISO_8859_1)
        val parsed = DocParserEngine.parsePdfTextStructured(syntheticPdf)
        assertTrue("Expected in-order 'Hello World 2026', got: $parsed", parsed.contains("Hello World 2026"))
    }

    @Test
    fun agentHarness_structuredAskUserAndFiveRoundCircuitBreakerWorkEndToEnd() {
        val dir = Files.createTempDirectory("dra_v103_loop_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val fs = EngineFs(ws)
            val rt = EngineRuntimes(ctx, ws)
            val net = EngineNet(ws, fs, { "" })
            val mem = MemoryStore(ctx)
            val skills = SkillStore(ctx)
            val mcp = McpManager(ctx, ws)
            val market = PluginMarket(rt, skills, mcp)
            val harness = AgentHarness(ws, fs, net, rt, mem, skills, mcp, market, LlmGateway(), appCtx = ctx)

            // Part A: Structured ask_user callback via askUserQuestionRequest
            val capturedReq = AtomicReference<UserQuestionRequest?>(null)
            val askCb = object : HarnessCallbacks {
                override fun currentTier(): String = AccessTier.FREE
                override fun isDesktopPaired(): Boolean = false
                override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "u", "u")
                override fun requestApproval(req: PendingApproval): ApprovalOutcome = ApprovalOutcome.ALLOW_ONCE
                override fun askUserQuestion(question: String): String = "fallback"
                override fun askUserQuestionRequest(req: UserQuestionRequest): UserQuestionResponse {
                    capturedReq.set(req)
                    return UserQuestionResponse(
                        cancelled = false,
                        answersById = mapOf(req.questions.first().id to listOf("Excel")),
                        plainSummary = "Excel"
                    )
                }
                override fun onTodosUpdated(todos: List<SessionTodo>) {}
                override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                override fun onProcessStep(step: ProcessStep) {}
                override fun onStreamDelta(textChunk: String) {}
                override fun onReasoningDelta(reasonChunk: String) {}
                override fun onWorkspaceFileWritten(path: String) {}
            }

            val askCalls = AtomicInteger(0)
            SharedLoopbackHttp { _, _, _, _ ->
                if (askCalls.incrementAndGet() == 1) {
                    val argsJson = JsonCodec.write(
                        mapOf(
                            "title" to "Pick Format",
                            "question" to "Which report format?",
                            "options" to listOf(
                                mapOf("label" to "Excel", "description" to "With formulas", "recommended" to true),
                                mapOf("label" to "PDF", "description" to "Printable")
                            )
                        )
                    )
                    val tc = mapOf(
                        "index" to 0,
                        "id" to "tc_ask_1",
                        "type" to "function",
                        "function" to mapOf("name" to "ask_user", "arguments" to argsJson)
                    )
                    val sb = StringBuilder()
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc))))))).append("\n\n")
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls"))))).append("\n\ndata: [DONE]\n\n")
                    200 to sb.toString()
                } else {
                    200 to ("data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to "Great, generating Excel report."), "finish_reason" to "stop")))) + "\n\ndata: [DONE]\n\n")
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "test-model",
                    effort = "medium",
                    maxTokens = 256,
                    deviceId = "test"
                )
                val resAsk = harness.runTurn(ep, listOf(mapOf("role" to "user", "content" to "Export report")), "en", askCb, "s_ask")
                assertEquals("", resAsk.error)
                assertNotNull("Expected structured askUserQuestionRequest callback", capturedReq.get())
                assertEquals("Pick Format", capturedReq.get()!!.title)
                assertEquals(2, capturedReq.get()!!.questions.first().options.size)
                assertTrue(resAsk.content.contains("Excel"))
            }

            // Part B: 5 consecutive all-failed rounds (distinct errors) trigger smart circuit breaker + tool-less wrap-up
            val cbCalls = AtomicInteger(0)
            var sawWrapUp = false
            val distinctTools = listOf(
                "read_file" to """{"path":"alpha.txt"}""",
                "edit_file" to """{"path":"beta.txt","old":"x","new":"y"}""",
                "delete_file" to """{"path":"gamma.txt"}""",
                "move_file" to """{"src":"delta.txt","dst":"epsilon.txt"}""",
                "read_table" to """{"path":"zeta.csv"}"""
            )
            SharedLoopbackHttp { _, _, _, body ->
                val idx = cbCalls.incrementAndGet()
                if (body.contains("Stop calling tools now") || body.contains("已暂停继续调用工具")) {
                    sawWrapUp = true
                    200 to ("data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to "Wrapped up cleanly after 5 missing files."), "finish_reason" to "stop")))) + "\n\ndata: [DONE]\n\n")
                } else {
                    val (tName, tArgs) = distinctTools[(idx - 1) % distinctTools.size]
                    val tc = mapOf(
                        "index" to 0,
                        "id" to "tc_fail_$idx",
                        "type" to "function",
                        "function" to mapOf("name" to tName, "arguments" to tArgs)
                    )
                    val sb = StringBuilder()
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc))))))).append("\n\n")
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls"))))).append("\n\ndata: [DONE]\n\n")
                    200 to sb.toString()
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "test-model",
                    effort = "medium",
                    maxTokens = 256,
                    deviceId = "test"
                )
                val resCb = harness.runTurn(ep, listOf(mapOf("role" to "user", "content" to "Read 5 files")), "en", askCb, "s_cb5")
                assertTrue("Expected wrap-up after 5 consecutive all-failed rounds", sawWrapUp)
                assertTrue("Fail-closed breaker must report failure error even with wrap-up summary", resCb.error.contains("Circuit breaker", ignoreCase = true))
                assertTrue("Expected wrap-up reply preserved, got: ${resCb.content}", resCb.content.contains("Wrapped up cleanly"))
                assertEquals("Expected 5 failed tool rounds + 1 tool-less wrap-up call", 6, cbCalls.get())
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    @Test
    fun linuxContainerEngine_buildProotCommandIsolatesWorkspaceAndNeverBindsDownload() {
        val dir = Files.createTempDirectory("dra_v103_proot_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val lx = LinuxContainerEngine(ctx, ws)
            val nativeDir = File(ctx.applicationInfo.nativeLibraryDir).apply { mkdirs() }
            val fakeElf = byteArrayOf(0x7F, 0x45, 0x4C, 0x46)
            File(nativeDir, "libproot.so").apply { writeBytes(fakeElf); setExecutable(true) }
            File(nativeDir, "libproot_loader.so").apply { writeBytes(fakeElf); setExecutable(true) }
            File(nativeDir, "libproot_talloc.so").apply { writeBytes(fakeElf) }
            File(dir, "linux_debian_arm64/bin").mkdirs()
            val wsDir = File(dir, "ws").apply { mkdirs() }

            val built = lx.buildProotCommand(
                guestCmd = listOf("/bin/sh", "-c", "echo ok"),
                hostWorkspaceDir = wsDir
            )
            assertNotNull("Expected buildProotCommand to construct argv+env", built)
            val (argv, env) = built!!
            val joined = argv.joinToString(" ")
            assertTrue("Expected workspace bind mount", joined.contains("${wsDir.absolutePath}:/workspace"))
            assertFalse("Host /sdcard/Download must NEVER be bind-mounted into PRoot", joined.contains("/Download"))
            assertEquals("/bin/bash", env["SHELL"])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun codexAppServerNotification_noDuplicateWhenDeltaOmitsItemIdAndPreservesMultiMessage() {
        // Case 1: delta omits itemId, completed includes item.id -> must NOT duplicate text
        val text1 = StringBuilder()
        val seen1 = LinkedHashSet<String>()
        val sawDelta1 = OfficialBackendEngine.AtomicBooleanBox(false)
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            doc = mapOf(
                "method" to "item/agentMessage/delta",
                "params" to mapOf("threadId" to "th1", "delta" to "Hello world")
            ),
            targetThreadId = "th1",
            textOut = text1,
            reasoningOut = StringBuilder(),
            steps = ArrayList(),
            turnId = "t1",
            errorOut = OfficialBackendEngine.AtomicStringBox(),
            usageOut = OfficialBackendModels.UsageAccumulator(),
            sawAgentDeltaBox = sawDelta1,
            seenDeltaItemIds = seen1
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            doc = mapOf(
                "method" to "item/completed",
                "params" to mapOf(
                    "threadId" to "th1",
                    "item" to mapOf("id" to "msg_1", "type" to "agentMessage", "text" to "Hello world")
                )
            ),
            targetThreadId = "th1",
            textOut = text1,
            reasoningOut = StringBuilder(),
            steps = ArrayList(),
            turnId = "t1",
            errorOut = OfficialBackendEngine.AtomicStringBox(),
            usageOut = OfficialBackendModels.UsageAccumulator(),
            sawAgentDeltaBox = sawDelta1,
            seenDeltaItemIds = seen1
        )
        assertEquals("Delta without itemId must not be duplicated by item/completed", "Hello world", text1.toString())

        // Case 2: snake_case item_id tracked -> first message not duplicated, second unstreamed message appended
        val text2 = StringBuilder()
        val seen2 = LinkedHashSet<String>()
        val sawDelta2 = OfficialBackendEngine.AtomicBooleanBox(false)
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            doc = mapOf(
                "method" to "item/agentMessage/delta",
                "params" to mapOf("threadId" to "th2", "item_id" to "m_1", "delta" to "Part 1")
            ),
            targetThreadId = "th2",
            textOut = text2,
            reasoningOut = StringBuilder(),
            steps = ArrayList(),
            turnId = "t2",
            errorOut = OfficialBackendEngine.AtomicStringBox(),
            usageOut = OfficialBackendModels.UsageAccumulator(),
            sawAgentDeltaBox = sawDelta2,
            seenDeltaItemIds = seen2
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            doc = mapOf(
                "method" to "item/completed",
                "params" to mapOf(
                    "threadId" to "th2",
                    "item" to mapOf("id" to "m_1", "type" to "agentMessage", "text" to "Part 1")
                )
            ),
            targetThreadId = "th2",
            textOut = text2,
            reasoningOut = StringBuilder(),
            steps = ArrayList(),
            turnId = "t2",
            errorOut = OfficialBackendEngine.AtomicStringBox(),
            usageOut = OfficialBackendModels.UsageAccumulator(),
            sawAgentDeltaBox = sawDelta2,
            seenDeltaItemIds = seen2
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            doc = mapOf(
                "method" to "item/completed",
                "params" to mapOf(
                    "threadId" to "th2",
                    "item" to mapOf("id" to "m_2", "type" to "agentMessage", "text" to "Part 2")
                )
            ),
            targetThreadId = "th2",
            textOut = text2,
            reasoningOut = StringBuilder(),
            steps = ArrayList(),
            turnId = "t2",
            errorOut = OfficialBackendEngine.AtomicStringBox(),
            usageOut = OfficialBackendModels.UsageAccumulator(),
            sawAgentDeltaBox = sawDelta2,
            seenDeltaItemIds = seen2
        )
        assertEquals("Part 1\n\nPart 2", text2.toString())
    }

    @Test
    fun agyErrorEvent_fallsBackToDetailAndResetsCompletedCleanly() {
        val agyErr = OfficialBackendEngine.AtomicStringBox()
        val agyState = OfficialBackendModels.AgyStreamState().apply { completedCleanly = true }
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"error","detail":"upstream rate limit"}""",
            StringBuilder(), StringBuilder(), ArrayList(), "t_err", "agy",
            OfficialBackendEngine.AtomicStringBox(), agyErr, OfficialBackendModels.UsageAccumulator(), agyState
        )
        assertEquals("upstream rate limit", agyErr.value)
        assertFalse("error event must clear completedCleanly", agyState.completedCleanly)
    }

    @Test
    fun sandboxPolicy_blocksMoveFileFromToAliases() {
        val dir = Files.createTempDirectory("dra_v103_fromto_").toFile()
        try {
            val wsDir = File(dir, "files/workshop").apply { mkdirs() }
            val decWs = SandboxPolicy.evaluateToolCall(
                SandboxMode.WORKSPACE_WRITE,
                "move_file",
                AccessTier.ACT_FS_WRITE,
                mapOf("from" to "local.txt", "to" to "../../escape.txt"),
                wsDir
            )
            assertFalse("WORKSPACE_WRITE must block move_file 'to' traversal", decWs.allowed)

            val decKey = SandboxPolicy.evaluateToolCall(
                SandboxMode.FULL_ACCESS,
                "move_file",
                AccessTier.ACT_FS_WRITE,
                mapOf("from" to "/data/data/com.dra.app.open/shared_prefs/dra_byok_v2.xml", "to" to "leak.xml"),
                wsDir
            )
            assertFalse("FULL_ACCESS must block move_file 'from' targeting shared_prefs", decKey.allowed)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun budgetLedgerStore_preservesTaskBonusGrantedBeforeAnySpend() {
        val dir = Files.createTempDirectory("dra_v103_budget_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val store1 = BudgetLedgerStore(ctx)
            store1.setBudgets(perTaskUsd = 1.0, monthlyUsd = 20.0)
            store1.grantTaskBonus("task_bonus_only", 3.5)

            // Reload fresh store from disk -> bonus must survive even though taskSpentMap has no entry yet
            val store2 = BudgetLedgerStore(ctx)
            val check = store2.checkBeforeRound("task_bonus_only", "deepseek-chat", estContextTokens = 1000)
            assertEquals("Task limit must retain $1.0 base + $3.5 bonus", 4.5, check.taskLimitUsd, 1e-6)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mcpManager_preservesPersistedEncryptedHeadersWhenKeyStoreUnavailable() {
        val dir = Files.createTempDirectory("dra_v103_mcp_hdr_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val mcpFile = File(ctx.filesDir, "mcp_servers.json")
            mcpFile.writeText(
                """[{"id":"srv_sec","name":"Secure MCP","transport":"http","url":"https://example.com/mcp","headers":{"Authorization":"v1:deadbeefciphertext"},"enabled":true}]""",
                Charsets.UTF_8
            )
            val mgr = McpManager(ctx, ws)
            // Trigger save() while AndroidKeyStore is unavailable on JVM
            mgr.setEnabled("srv_sec", false)
            val savedJson = mcpFile.readText(Charsets.UTF_8)
            assertTrue(
                "Persisted v1: encrypted headers must NEVER be wiped to {} when KeyStore is unavailable: $savedJson",
                savedJson.contains("v1:deadbeefciphertext")
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionStore_concurrentUpdateAndFlushNowWithZeroDebounceNeverDeadlocks() {
        val dir = Files.createTempDirectory("dra_v103_sess_lock_").toFile()
        try {
            val store = SessionStore(dir, debounceMs = 0L)
            val s = store.create("Race Test")
            val threads = 4
            val iters = 60
            val done = CountDownLatch(threads)
            val failures = AtomicReference<Throwable?>(null)
            for (t in 0 until threads) {
                Thread {
                    try {
                        for (i in 0 until iters) {
                            if (t % 2 == 0) {
                                store.update(s.id) { cur -> cur.copy(title = "T${t}_$i") }
                            } else {
                                store.flushNow()
                                store.all()
                            }
                        }
                    } catch (e: Throwable) {
                        failures.compareAndSet(null, e)
                    } finally {
                        done.countDown()
                    }
                }.apply { isDaemon = true; start() }
            }
            assertTrue("SessionStore deadlocked under concurrent update/flushNow!", done.await(15, TimeUnit.SECONDS))
            assertNull("Unexpected exception in concurrent SessionStore test: ${failures.get()}", failures.get())
            assertNotNull(store.get(s.id))
        } finally {
            dir.deleteRecursively()
        }
    }
}
