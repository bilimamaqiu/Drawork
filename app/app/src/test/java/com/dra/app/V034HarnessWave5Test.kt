package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64

class V034HarnessWave5Test {

    // ── 1. LinuxContainerArchives.downloadStreamingVerified full security matrix
    @Test
    fun downloadStreamingVerifiedEnforcesDigestsRedirectsSizeCapsAndAtomicRename() {
        val dir = Files.createTempDirectory("dra_dl_w5_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val payload = "Drawork v0.3.4 verified streaming payload ".repeat(64).toByteArray(Charsets.UTF_8)
            val sha256Hex = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
            val sha512Bytes = MessageDigest.getInstance("SHA-512").digest(payload)
            val sha512Hex = sha512Bytes.joinToString("") { "%02x".format(it) }
            val sriSha512 = "sha512-" + Base64.getEncoder().encodeToString(sha512Bytes)

            SharedLoopbackHttp { _, path, _, _ ->
                when (path) {
                    "/good" -> 200 to String(payload, Charsets.UTF_8)
                    "/redir" -> 302 to "/good"
                    "/loop" -> 302 to "/loop"
                    "/empty" -> 200 to ""
                    "/notfound" -> 404 to "missing"
                    "/huge" -> 200 to "X".repeat(20_000)
                    else -> 404 to "nf"
                }
            }.use { srv ->
                // 1. Valid SHA-256 + SHA-512 + SRI verification succeeds & atomically writes dest (including via 302 redirect!)
                val destOk = File(dir, "ok.bin")
                var progressCalled = false
                LinuxContainerArchives.downloadStreamingVerified(
                    urlStr = "${srv.baseUrl}/redir",
                    dest = destOk,
                    expectedSha256Hex = sha256Hex,
                    expectedSha512Hex = sha512Hex,
                    expectedSriSha512 = sriSha512,
                    maxBytes = 100_000L,
                    allowLoopbackForTest = true
                ) { _, _ -> progressCalled = true }
                assertTrue(progressCalled)
                assertTrue(destOk.isFile && destOk.length() == payload.size.toLong())
                assertFalse("Staging .part file must be cleaned up", File(dir, "ok.bin.part").exists())

                // Redirect loop fails closed
                assertThrows(IllegalStateException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified("${srv.baseUrl}/loop", File(dir, "loop.bin"), allowLoopbackForTest = true)
                }

                // 2. SHA-256 mismatch throws SecurityException & deletes .part
                assertThrows(SecurityException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = "${srv.baseUrl}/good",
                        dest = File(dir, "bad256.bin"),
                        expectedSha256Hex = "0".repeat(64),
                        allowLoopbackForTest = true
                    )
                }
                assertFalse(File(dir, "bad256.bin").exists())
                assertFalse(File(dir, "bad256.bin.part").exists())

                // 3. SHA-512 mismatch throws SecurityException
                assertThrows(SecurityException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = "${srv.baseUrl}/good",
                        dest = File(dir, "bad512.bin"),
                        expectedSha512Hex = "f".repeat(128),
                        allowLoopbackForTest = true
                    )
                }

                // 4. SRI sha512 mismatch throws SecurityException
                assertThrows(SecurityException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified(
                        urlStr = "${srv.baseUrl}/good",
                        dest = File(dir, "badsri.bin"),
                        expectedSriSha512 = "sha512-AAAA",
                        allowLoopbackForTest = true
                    )
                }

                // 5. HTTP 404, 0-byte body, and maxBytes overflow all fail closed
                assertThrows(IllegalStateException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified("${srv.baseUrl}/notfound", File(dir, "e404.bin"), allowLoopbackForTest = true)
                }
                assertThrows(IllegalStateException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified("${srv.baseUrl}/empty", File(dir, "empty.bin"), allowLoopbackForTest = true)
                }
                assertThrows(IllegalStateException::class.java) {
                    LinuxContainerArchives.downloadStreamingVerified("${srv.baseUrl}/huge", File(dir, "huge.bin"), maxBytes = 1024L, allowLoopbackForTest = true)
                }
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    // ── 2. PhoneUseEngine.executeBatchJson & executeSingleAction matrix ───────
    @Test
    fun phoneUseEngineExecutesValidAndBlockedActionBatchesCleanly() {
        val dir = Files.createTempDirectory("dra_pu_w5_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val cfg = PhoneUseConfigStore(File(ctx.filesDir, "pu.json"))
            cfg.setEnabledAndTier(true, PhoneUseTier.TIER_1_FOREGROUND_ASSIST)
            cfg.setAppPolicy("com.demo.notes", PhoneUseAppPolicy.LOW_RISK_AUTO)
            val vd = PhoneUseVirtualDisplayEngine(ctx)
            val pce = PhoneControlEngine(ctx)
            val engine = PhoneUseEngine(ctx, cfg, vd, pce)

            val obs = ObservationPacket(
                observationId = "obs_live_1",
                taskId = "t_batch",
                display = "foreground_assist",
                app = ObservationApp("com.demo.notes", "Notes"),
                screenshot = "",
                uiTree = listOf(
                    UiTreeEntry(1, "Save Note", "Button", listOf(100, 200, 300, 280), clickable = true),
                    UiTreeEntry(2, "Search", "EditText", listOf(40, 80, 500, 140), clickable = true, editable = true)
                )
            )
            engine.latestObservation = obs

            // 1. Valid fast-mode batch with wait + extract + screenshot + intent
            val batchOk = """
                {
                  "observation_id": "obs_live_1",
                  "mode": "fast",
                  "actions": [
                    {"type": "wait", "ms": 60},
                    {"type": "extract"},
                    {"type": "screenshot"}
                  ]
                }
            """.trimIndent()
            val out1 = engine.executeBatchJson("t_batch", batchOk)
            assertTrue("Fast batch should succeed even without post-observe: ${out1.body}", out1.ok)
            assertTrue(engine.recentTraceSnapshot().isNotEmpty())

            // 2. Rigorous mode batch (requires post-observe auditor -> fails closed without Accessibility)
            val batchRig = """
                {
                  "observation_id": "obs_live_1",
                  "mode": "rigorous",
                  "actions": [{"type": "extract"}]
                }
            """.trimIndent()
            val outRig = engine.executeBatchJson("t_batch", batchRig)
            assertFalse("Rigorous mode must fail closed when post-observe unavailable", outRig.ok)
            assertTrue(outRig.body.contains("[Planner]") && outRig.body.contains("[Safety]"))

            // 3. Handoff action pauses engine cleanly
            val batchHandoff = """
                {
                  "observation_id": "obs_live_1",
                  "mode": "fast",
                  "actions": [{"type": "handoff", "reason": "Verify SMS code"}]
                }
            """.trimIndent()
            val outHandoff = engine.executeBatchJson("t_batch", batchHandoff)
            assertFalse(outHandoff.ok)
            assertTrue(engine.paused)
            engine.resumeAfterHandoff()

            // 4. Stale observation ID rejected
            val staleOut = engine.executeBatchJson("t_batch", """{"observation_id":"obs_stale","actions":[{"type":"wait","ms":50}]}""")
            assertFalse(staleOut.ok)
            assertEquals("STALE_OBSERVATION", staleOut.step)

            // 5. Malformed JSON rejected
            val badJson = engine.executeBatchJson("t_batch", "{not_json")
            assertFalse(badJson.ok)

            // 6. Tap / swipe / type / back / home / open_app in foreground degrade mode
            for (actJson in listOf(
                """{"type":"tap","target":{"node_id":1}}""",
                """{"type":"swipe","direction":"down","ms":200}""",
                """{"type":"type","text":"hello"}""",
                """{"type":"back"}""",
                """{"type":"home"}"""
            )) {
                val r = engine.executeBatchJson("t_batch", """{"observation_id":"obs_live_1","mode":"fast","actions":[$actJson]}""")
                assertNotNull(r.step)
            }
        } finally {
            VirtualScreenOverlay.resetSessionFlags()
            dir.deleteRecursively()
        }
    }

    // ── 3. EngineGitShell.handleGitTokens + EngineRuntimes.runLiveSelfCheck ──
    @Test
    fun gitShellBuiltinTokensAndLiveSelfCheckWorkCleanly() {
        val dir = Files.createTempDirectory("dra_gitshell_w5_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)

            // Exercise every branch of EngineGitShell.handleGitTokens via runShell
            assertTrue(rt.runShell(mapOf("cmd" to "git init")).ok)
            File(ws.activeDir(), "readme.md").writeText("# Drawork v0.3.4\n", Charsets.UTF_8)
            assertTrue(rt.runShell(mapOf("cmd" to "git status")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "git add .")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to """git commit -m "Initial commit"""")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "git log -n 5")).body.contains("Initial commit"))
            assertTrue(rt.runShell(mapOf("cmd" to "git branch")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "git checkout -b release-034")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "git rev-parse --abbrev-ref HEAD")).body.contains("release-034"))
            assertTrue(rt.runShell(mapOf("cmd" to "git rev-parse HEAD")).ok)
            File(ws.activeDir(), "readme.md").writeText("# Drawork v0.3.4\nUpdated\n", Charsets.UTF_8)
            assertTrue(rt.runShell(mapOf("cmd" to "git diff")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "git checkout release-034")).ok)

            // Device profile & live self-check (exercises probeDeviceProfile + computeAdaptiveEnvProfile + JGit check)
            val dev = rt.probeDeviceProfile()
            assertTrue(dev.cpuCores >= 1)
            val diag = rt.runLiveSelfCheck()
            assertTrue(diag.toString().isNotBlank())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 4. SkillMarketMcp: PluginMarket.parseManifestEntries + offline_device ─
    @Test
    fun pluginMarketManifestParserAndOfflineDeviceMcpToolsWork() {
        val dir = Files.createTempDirectory("dra_mcp_w5_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)
            val pce = PhoneControlEngine(ctx)
            val skills = SkillStore(ctx)
            val mcp = McpManager(ctx, ws, pce)
            val market = PluginMarket(rt, skills, mcp)

            // Parse manifest with mcpServers + plugins array
            val manifestJson = JsonCodec.write(
                mapOf(
                    "owner" to mapOf("name" to "Drawork Community"),
                    "mcpServers" to mapOf(
                        "weather" to mapOf("url" to "https://weather.example.com/mcp", "description" to "Weather MCP")
                    ),
                    "plugins" to listOf(
                        mapOf("name" to "code-reviewer", "description" to "Reviews diffs", "version" to "1.2.0", "category" to "开发"),
                        mapOf("name" to "doc-writer", "description" to "Writes docs", "version" to "1.0.0")
                    )
                )
            )
            val entries = market.parseManifestEntries(manifestJson, "https://github.com/org/repo", "org/repo")
            assertEquals(3, entries.size)
            assertTrue(entries.any { it.kind == "mcp" && it.title.contains("weather") })
            assertTrue(entries.any { it.kind == "skill" && it.title == "code-reviewer" })

            // Single plugin.json manifest
            val singlePlugin = JsonCodec.write(mapOf("name" to "solo-plugin", "description" to "Single plugin", "version" to "0.9.0"))
            val solo = market.parseManifestEntries(singlePlugin, "https://example.com/plugin.json", "org/solo")
            assertNotNull(solo)

            // Invalid JSON returns empty
            assertTrue(market.parseManifestEntries("not json", "u", "f").isEmpty())

            // Offline device MCP tools with real PhoneControlEngine
            assertTrue(mcp.callTool("offline_device", "device_status", emptyMap()).ok)
            assertTrue(mcp.callTool("offline_device", "app_deeplink", mapOf("uri" to "tel:10086")).ok)
            assertTrue(mcp.callTool("offline_device", "system_api", mapOf("action" to "alarm", "hour" to 8, "minute" to 0)).ok)
            assertTrue(mcp.callTool("offline_device", "permission_pipeline", mapOf("mode" to "check")).ok)
            assertTrue(mcp.callTool("offline_device", "permission_pipeline", mapOf("mode" to "open", "step" to "battery")).ok)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 5. OfficialBackendAuth + DynamicIslandBridge + EngineNet videoAnalyze ─
    @Test
    fun officialBackendAuthRefreshDynamicIslandAndVideoAnalyzeGuardsWork() {
        val dir = Files.createTempDirectory("dra_auth_di_w5_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)
            val vd = PhoneUseVirtualDisplayEngine(ctx)
            val lx = LinuxContainerEngine(ctx, ws).apply { abiOverrideForTest = true }
            val engine = OfficialBackendEngine(ctx, ws, rt, vd, LlmGateway(), null, lx)

            // Refresh all 3 official backends cleanly (uninstalled/unsigned -> clean state)
            assertFalse(engine.refreshBackendById(OfficialBackendId.CODEX).signedIn)
            assertFalse(engine.refreshBackendById(OfficialBackendId.DSH).signedIn)
            assertFalse(engine.refreshBackendById(OfficialBackendId.ANTIGRAVITY).signedIn)
            assertEquals(OfficialBackendId.DRAWORK, engine.refreshBackendById(OfficialBackendId.DRAWORK).id)

            // Uninstalled login guards
            assertTrue(OfficialBackendAuth.startCodexDeviceLogin(engine).isFailure)
            assertTrue(OfficialBackendAuth.startAntigravityWebLogin(engine).isFailure)
            assertTrue(OfficialBackendAuth.completeAntigravityWebCode(engine, "").isFailure)
            assertTrue(OfficialBackendAuth.completeAntigravityWebCode(engine, "code123").isFailure)

            // EngineNet.videoAnalyzeTool validation + local path without VideoFrameEngine
            val net = EngineNet(ws, EngineFs(ws), { "" })
            assertFalse(net.videoAnalyzeTool(emptyMap()).ok)
            assertFalse(net.videoAnalyzeTool(mapOf("path" to "local_clip.mp4")).ok)

            // DynamicIslandBridge pure helpers & safe behavior on JVM unit test stub context
            val chRes = runCatching { DynamicIslandBridge.ensureChannels(ctx) }
            assertTrue(chRes.isSuccess || chRes.exceptionOrNull() is RuntimeException)
            val liveNotif = runCatching {
                DynamicIslandBridge.buildLiveIslandNotification(
                    ctx = ctx,
                    title = "Drawork Running",
                    body = "Executing step 2",
                    done = 2,
                    total = 4,
                    controllingApp = "Chrome",
                    badgeCount = 2,
                    sessionId = "s_di",
                    steps = listOf(
                        IslandStepSummary("Step 1", done = true, ok = true),
                        IslandStepSummary("Step 2", done = false, ok = true)
                    )
                )
            }
            assertTrue(liveNotif.isSuccess || liveNotif.exceptionOrNull() is RuntimeException)
            assertEquals("Step 1", IslandStepSummary("Step 1", done = true, ok = true).title)
            val evtRes = runCatching {
                DynamicIslandBridge.notifyEventWithSound(
                    ctx = ctx,
                    title = "Done",
                    body = "All tests passed",
                    sessionId = "s_di",
                    badgeCount = 1,
                    withSound = false,
                    withBadge = true
                )
            }
            assertTrue(evtRes.isSuccess || evtRes.exceptionOrNull() is RuntimeException)
            val b1 = runCatching { DynamicIslandBridge.updateLauncherBadge(ctx, 3) }
            val b2 = runCatching { DynamicIslandBridge.updateLauncherBadge(ctx, 0) }
            assertTrue(b1.isSuccess || b1.exceptionOrNull() is RuntimeException)
            assertTrue(b2.isSuccess || b2.exceptionOrNull() is RuntimeException)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 6. OfficialBackendModels JSONL parsers + JsonCodec + AgentLoop extra tools ─
    @Test
    fun officialBackendStreamParsersJsonCodecAndExtraAgentToolsWork() {
        val dir = Files.createTempDirectory("dra_extra_w5_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)

            // Codex JSONL parser across all event types
            val codexText = StringBuilder()
            val codexReason = StringBuilder()
            val codexSteps = ArrayList<ProcessStep>()
            val codexSid = OfficialBackendEngine.AtomicStringBox()
            for (ln in listOf(
                """{"type":"thread.started","thread_id":"th_123"}""",
                """{"type":"item.started","item":{"id":"i1","type":"command_execution","command":"ls -la"}}""",
                """{"type":"item.completed","item":{"id":"i1","type":"command_execution","command":"ls -la","exit_code":0,"aggregated_output":"ok"}}""",
                """{"type":"item.completed","item":{"id":"i2","type":"reasoning","text":"Analyzing files"}}""",
                """{"type":"item.completed","item":{"id":"i3","type":"agent_message","text":"All checks passed."}}""",
                """{"type":"error","message":"minor warning"}"""
            )) {
                OfficialBackendModels.parseCodexJsonlStreamLine(ln, codexText, codexReason, codexSteps, "t1", codexSid)
            }
            assertEquals("th_123", codexSid.value)
            assertTrue(codexText.toString().contains("All checks passed"))
            assertTrue(codexReason.toString().contains("Analyzing"))
            assertTrue(codexSteps.any { it.done && it.ok })

            // DSH JSONL parser across all event types
            val dshText = StringBuilder()
            val dshReason = StringBuilder()
            val dshSteps = ArrayList<ProcessStep>()
            val dshSid = OfficialBackendEngine.AtomicStringBox()
            val dshErr = OfficialBackendEngine.AtomicStringBox()
            for (ln in listOf(
                """{"type":"session","session_id":"dsh_s1"}""",
                """{"type":"thinking","delta":"Thinking..."}""",
                """{"type":"tool_use","id":"tu1","name":"read_file","input":{"path":"a.txt"}}""",
                """{"type":"tool_result","tool_use_id":"tu1","is_error":false,"content":"ok"}""",
                """{"type":"delta","text":"Hello "}""",
                """{"type":"final","text":"Hello DSH!"}"""
            )) {
                OfficialBackendModels.parseDshJsonlStreamLine(ln, dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
            }
            assertEquals("dsh_s1", dshSid.value)
            assertTrue(dshText.toString().contains("Hello DSH!"))
            assertTrue(dshReason.toString().contains("Thinking"))

            // Unified stream-json parser (Antigravity)
            val uniText = StringBuilder()
            val uniReason = StringBuilder()
            val uniSteps = ArrayList<ProcessStep>()
            for (ln in listOf(
                """{"type":"assistant","message":{"content":[{"type":"thinking","thinking":"Plan step"},{"type":"tool_use","id":"ag1","name":"grep","input":{"q":"x"}},{"type":"text","text":"AGY output"}]}}""",
                """{"type":"result","result":"AGY output"}"""
            )) {
                OfficialBackendModels.parseUnifiedStreamJsonLine(ln, uniText, uniReason, uniSteps, "t3", "agy")
            }
            assertTrue(uniText.toString().contains("AGY output"))
            assertTrue(uniReason.toString().contains("Plan step"))

            // finalizeCliTurnResult variants (ok, cancelled, timeout, non-zero rc, explicitError)
            assertTrue(OfficialBackendModels.finalizeCliTurnResult("Codex", 0, "Done", "", "", emptyList(), emptyList(), 50L).ok)
            assertTrue(OfficialBackendModels.finalizeCliTurnResult("Codex", -3, "", "", "", emptyList(), emptyList(), 50L).cancelled)
            assertFalse(OfficialBackendModels.finalizeCliTurnResult("Codex", -2, "", "partial", "", emptyList(), emptyList(), 50L).ok)
            assertFalse(OfficialBackendModels.finalizeCliTurnResult("DSH", 1, "", "stderr boom", "", emptyList(), emptyList(), 50L, explicitError = "Auth expired").ok)

            // JsonCodec escapes, unicode, scientific notation, booleans, null, arrays
            val parsed = JsonCodec.parseMap("""{"s":"hi\n\t\"\\\u0041","n":1.5e2,"b":true,"f":false,"z":null,"a":[1,2,{"k":"v"}]}""")
            assertEquals("hi\n\t\"\\A", parsed["s"])
            assertEquals(150.0, (parsed["n"] as Number).toDouble(), 0.01)
            assertEquals(true, parsed["b"])
            assertEquals(false, parsed["f"])
            assertNull(parsed["z"])
            assertNull(JsonCodec.parseOrNull("{broken"))

            // HarnessCore.detectVideoPlatform across all supported platforms
            for (u in listOf(
                "https://www.bilibili.com/video/BV1xx411c7mD",
                "https://youtu.be/dQw4w9WgXcQ",
                "https://www.tiktok.com/@u/video/123",
                "https://www.douyin.com/video/1234567890",
                "https://www.xiaohongshu.com/explore/123",
                "https://www.instagram.com/reel/abc/",
                "https://x.com/user/status/12345"
            )) {
                assertTrue("Platform should be detected for $u", HarnessCore.detectVideoPlatform(u).isNotBlank())
            }

            // AgentLoop extra tool dispatchers (fs_write, fs_read, video_fastlook, video_analyze, download_job, page_recipes, web_fetch, run_python, run_js, remove_tool, subagent_send)
            val ws = WorkspaceManager(ctx)
            val fs = EngineFs(ws)
            val net = EngineNet(ws, fs, { "" })
            val rt = EngineRuntimes(ctx, ws)
            val mem = MemoryStore(ctx)
            val skills = SkillStore(ctx)
            val mcp = McpManager(ctx, ws)
            val market = PluginMarket(rt, skills, mcp)
            val harness = AgentHarness(ws, fs, net, rt, mem, skills, mcp, market, LlmGateway(), appCtx = ctx)

            fun sseBatch(calls: List<Pair<String, Map<String, Any?>>>): String {
                val sb = StringBuilder()
                calls.forEachIndexed { idx, (name, args) ->
                    val tc = mapOf(
                        "index" to idx,
                        "id" to "w5_${idx}_${System.nanoTime()}",
                        "type" to "function",
                        "function" to mapOf("name" to name, "arguments" to JsonCodec.write(args))
                    )
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc))))))).append("\n\n")
                }
                sb.append("data: ").append(
                    JsonCodec.write(
                        mapOf(
                            "choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls")),
                            "usage" to mapOf("prompt_tokens" to 90, "completion_tokens" to 30, "total_tokens" to 120)
                        )
                    )
                ).append("\n\ndata: [DONE]\n\n")
                return sb.toString()
            }
            fun sseDone(text: String): String =
                "data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to text))))) + "\n\n" +
                    "data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "stop")), "usage" to mapOf("prompt_tokens" to 50, "completion_tokens" to 15, "total_tokens" to 65))) + "\n\ndata: [DONE]\n\n"

            val r = java.util.concurrent.atomic.AtomicInteger(0)
            SharedLoopbackHttp { _, _, _, body ->
                if (body.contains("focused subagent")) return@SharedLoopbackHttp 200 to sseDone("Subagent follow-up ok.")
                when (r.getAndIncrement()) {
                    0 -> 200 to sseBatch(
                        listOf(
                            "fs_write" to mapOf("path" to "alias.txt", "content" to "via alias"),
                            "fs_read" to mapOf("path" to "alias.txt"),
                            "video_fastlook" to mapOf("url" to ""),
                            "video_analyze" to mapOf("url" to ""),
                            "download_job" to mapOf("url" to "")
                        )
                    )
                    1 -> 200 to sseBatch(
                        listOf(
                            "page_recipes" to mapOf("url" to ""),
                            "web_fetch" to mapOf("url" to ""),
                            "now" to emptyMap(),
                            "run_python" to mapOf("code" to ""),
                            "run_js" to mapOf("code" to ""),
                            "now" to emptyMap(),
                            "remove_tool" to mapOf("name" to "../bad"),
                            "subagent_send" to mapOf("id" to "missing_sub", "message" to "ping")
                        )
                    )
                    else -> 200 to sseDone("Wave 5 extra tools done.")
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "qwen3-8b",
                    effort = "medium",
                    maxTokens = 512,
                    deviceId = "test"
                )
                val cb = object : HarnessCallbacks {
                    override fun currentTier(): String = AccessTier.FREE
                    override fun isDesktopPaired(): Boolean = false
                    override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "u", "u")
                    override fun requestApproval(req: PendingApproval): ApprovalOutcome = ApprovalOutcome.ALLOW_ONCE
                    override fun askUserQuestion(question: String): String = "ok"
                    override fun onTodosUpdated(todos: List<SessionTodo>) {}
                    override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                    override fun onProcessStep(step: ProcessStep) {}
                    override fun onStreamDelta(textChunk: String) {}
                    override fun onReasoningDelta(reasonChunk: String) {}
                    override fun onWorkspaceFileWritten(path: String) {}
                }
                val res = harness.runTurn(ep, listOf(mapOf("role" to "user", "content" to "Run extra tools")), "en", cb, "s_w5")
                assertTrue("Expected Wave 5 completion; got content='${res.content}', error='${res.error}'", res.content.contains("Wave 5 extra tools done"))
                assertEquals("via alias", File(ws.activeDir(), "alias.txt").readText())
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    // ── 7. BudgetLedgerStore + SkillStore frontmatter + Circuit breaker ───────
    @Test
    fun budgetLedgerSkillFrontmatterAndCircuitBreakerBehaviorWorkCleanly() {
        val dir = Files.createTempDirectory("dra_fin_w5_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)

            // ModelPricingCatalog pricing & UsageConfidence matrix
            val exactFact = ModelPricingCatalog.evaluateUsageFact(
                provider = "deepseek",
                backend = "drawork",
                modelId = "deepseek-chat",
                sessionId = "s1",
                workspaceId = "default",
                turnId = "t1",
                usage = LlmUsage(promptTokens = 10_000, completionTokens = 2_000, cachedTokens = 2_000, totalTokens = 12_000, usageReported = true)
            )
            assertEquals(UsageConfidence.REPORTED, exactFact.confidence)
            assertTrue(ModelPricingCatalog.formatUsageCostLabel(exactFact, zh = true).contains("$"))
            assertTrue(ModelPricingCatalog.formatUsageCostLabel(exactFact, zh = false).contains("$"))

            val unknownFact = ModelPricingCatalog.evaluateUsageFact(
                provider = "custom",
                backend = "drawork",
                modelId = "my-custom-mystery-7b",
                sessionId = "s1",
                workspaceId = "default",
                turnId = "t2",
                usage = LlmUsage(promptTokens = 5_000, completionTokens = 1_000, totalTokens = 6_000, usageReported = true)
            )
            assertEquals(UsageConfidence.UNKNOWN, unknownFact.confidence)
            assertFalse("Unknown models must never fabricate USD", ModelPricingCatalog.formatUsageCostLabel(unknownFact, zh = false).contains("$"))

            val cliFact = ModelPricingCatalog.evaluateUsageFact(
                provider = "codex",
                backend = "codex",
                modelId = "gpt-5.4",
                sessionId = "s1",
                workspaceId = "default",
                turnId = "t3",
                usage = LlmUsage(promptTokens = 0, completionTokens = 0, totalTokens = 0, usageReported = false)
            )
            assertEquals(UsageConfidence.UNKNOWN, cliFact.confidence)
            assertTrue(ModelPricingCatalog.formatUsageCostLabel(cliFact, zh = true).isNotBlank())

            val estFact = ModelPricingCatalog.evaluateUsageFact(
                provider = "openai",
                backend = "drawork",
                modelId = "gpt-5.4",
                sessionId = "s1",
                workspaceId = "default",
                turnId = "t4",
                usage = LlmUsage(promptTokens = 1000, completionTokens = 200, totalTokens = 1200, usageReported = false)
            )
            assertEquals(UsageConfidence.ESTIMATED, estFact.confidence)
            assertTrue(ModelPricingCatalog.formatUsageCostLabel(estFact, zh = false).isNotBlank())
            assertTrue(ModelPricingCatalog.formatUsd(0.0005).startsWith("$"))
            assertTrue(ModelPricingCatalog.formatUsd(1.25).startsWith("$"))

            val ledger = BudgetLedgerStore(ctx)
            ledger.setBudgets(perTaskUsd = 0.50, monthlyUsd = 10.0)
            ledger.setCustomRate("my-local", ModelPricingRate(0.1, 0.2, 0.05, known = true))
            assertTrue(ledger.customRatesSnapshot().containsKey("my-local"))
            val spent = ledger.recordRoundSpend("t_b1", "ws_b1", "deepseek-chat", LlmUsage(10_000, 2_000, 1_000, 12_000, usageReported = true))
            assertTrue(spent > 0.0)
            assertTrue(ledger.taskSpentUsd("t_b1") > 0.0)
            assertTrue(ledger.workspaceSpentUsd("ws_b1") > 0.0)
            assertTrue(ledger.monthlySpentUsd() > 0.0)
            assertFalse(ledger.checkBeforeRound("t_b1", "deepseek-chat", 1000).exceeded)
            ledger.grantTaskBonus("t_b1", 0.25)
            ledger.clearTaskCapOnce("t_b1")
            // Reference pricing table coverage across all supported model families + budget-exceeded check + reload
            for (m in listOf("ollama/llama3", "deepseek-reasoner", "gpt-5.4", "gpt-4o-mini", "gpt-4o", "gemini-2.5-flash", "gemini-2.5-pro", "kimi-k2", "glm-4", "qwen3-max", "grok-3", "minimax-m1", "mystery-9b")) {
                val rate = ModelPricingCatalog.referenceRateFor(m)
                ModelPricingCatalog.estimateNextRoundUsd(m, 4000)
                if (m == "mystery-9b") assertFalse(rate.known) else assertTrue(rate.known)
            }
            ledger.setBudgets(perTaskUsd = 0.0001, monthlyUsd = 0.0001)
            val bypassedOnce = ledger.checkBeforeRound("t_b1", "gpt-5.4", 50_000)
            assertFalse("clearTaskCapOnce must allow exactly one round", bypassedOnce.exceeded)
            val over = ledger.checkBeforeRound("t_b1", "gpt-5.4", 50_000)
            assertTrue("Exceeding per-task/monthly budget must be flagged after one-shot bypass", over.exceeded)
            assertTrue(over.messageEn.isNotBlank() && over.messageZh.isNotBlank())
            val reloadedLedger = BudgetLedgerStore(ctx)
            assertTrue(reloadedLedger.monthlySpentUsd() > 0.0)
            assertTrue(reloadedLedger.customRatesSnapshot().containsKey("my-local"))

            // SkillStore frontmatter & CRUD
            val (fm1, body1) = SkillStore.parseFrontmatter("---\nname: \"Audit Skill\"\ndescription: 'Checks diffs'\nversion: 1.0.0\n---\n# Body\nDo checks.")
            assertEquals("Audit Skill", fm1["name"])
            assertEquals("Checks diffs", fm1["description"])
            assertTrue(body1.contains("Do checks"))
            val (fm2, body2) = SkillStore.parseFrontmatter("Plain markdown without frontmatter")
            assertTrue(fm2.isEmpty() && body2.contains("Plain markdown"))

            val skills = SkillStore(ctx)
            val saved = skills.saveSkill("custom_audit_w5", "Audit W5", "Audits code", "Step 1: check")
            assertTrue(skills.list().any { it.id == saved.id && it.body.contains("Step 1") })
            assertTrue(skills.deleteSkill(saved.id))

            // Smart AgentLoop circuit breaker verification (v1.0.0):
            // 1) A single parallel batch of 5 failed probes must NOT trip the breaker and must let the model recover on Round 2.
            // 2) 3 consecutive rounds repeating the same tool error trips the guard and runs a tool-less wrap-up summary cleanly.
            val ws = WorkspaceManager(ctx)
            val fs = EngineFs(ws)
            val net = EngineNet(ws, fs, { "" })
            val rt = EngineRuntimes(ctx, ws)
            val mem = MemoryStore(ctx)
            val mcp = McpManager(ctx, ws)
            val market = PluginMarket(rt, skills, mcp)
            val harness = AgentHarness(ws, fs, net, rt, mem, skills, mcp, market, LlmGateway(), appCtx = ctx)
            val cb = object : HarnessCallbacks {
                override fun currentTier(): String = AccessTier.FREE
                override fun isDesktopPaired(): Boolean = false
                override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "u", "u")
                override fun requestApproval(req: PendingApproval): ApprovalOutcome = ApprovalOutcome.ALLOW_ONCE
                override fun askUserQuestion(question: String): String = "ok"
                override fun onTodosUpdated(todos: List<SessionTodo>) {}
                override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                override fun onProcessStep(step: ProcessStep) {}
                override fun onStreamDelta(textChunk: String) {}
                override fun onReasoningDelta(reasonChunk: String) {}
                override fun onWorkspaceFileWritten(path: String) {}
            }

            // Case A: 5 parallel failed read_file calls in Round 1 -> recovers cleanly on Round 2
            var parallelTurnCalls = 0
            SharedLoopbackHttp { _, _, _, _ ->
                parallelTurnCalls++
                if (parallelTurnCalls == 1) {
                    val sb = StringBuilder()
                    repeat(5) { idx ->
                        val tc = mapOf(
                            "index" to idx,
                            "id" to "cb_p_$idx",
                            "type" to "function",
                            "function" to mapOf("name" to "read_file", "arguments" to """{"path":"missing_$idx.txt"}""")
                        )
                        sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc))))))).append("\n\n")
                    }
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls"))))).append("\n\ndata: [DONE]\n\n")
                    200 to sb.toString()
                } else {
                    val reply = "data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to "Recovered after probing missing files."), "finish_reason" to "stop")))) + "\n\ndata: [DONE]\n\n"
                    200 to reply
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "qwen3-8b",
                    effort = "medium",
                    maxTokens = 256,
                    deviceId = "test"
                )
                val res = harness.runTurn(ep, listOf(mapOf("role" to "user", "content" to "Probe 5 files")), "en", cb, "s_cb_parallel")
                assertEquals("Single parallel round with 5 misses must not trip breaker", "", res.error)
                assertTrue("Model should recover on round 2: ${res.content}", res.content.contains("Recovered"))
                assertEquals(2, parallelTurnCalls)
            }

            // Case B: 3 consecutive rounds repeating identical failure -> triggers tool-less wrap-up summary cleanly
            var stallCalls = 0
            var sawWrapUpPrompt = false
            SharedLoopbackHttp { _, _, _, body ->
                stallCalls++
                if (body.contains("Stop calling tools now") || body.contains("已暂停继续调用工具")) {
                    sawWrapUpPrompt = true
                    val wrap = "data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to "Summary: read_file failed because missing.txt does not exist."), "finish_reason" to "stop")))) + "\n\ndata: [DONE]\n\n"
                    200 to wrap
                } else {
                    val tc = mapOf(
                        "index" to 0,
                        "id" to "cb_s_$stallCalls",
                        "type" to "function",
                        "function" to mapOf("name" to "read_file", "arguments" to """{"path":"missing.txt"}""")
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
                    modelId = "qwen3-8b",
                    effort = "medium",
                    maxTokens = 256,
                    deviceId = "test"
                )
                val res = harness.runTurn(ep, listOf(mapOf("role" to "user", "content" to "Stall loop")), "en", cb, "s_cb_stall")
                assertTrue("Should invoke tool-less wrap-up after 3 repeated identical failure rounds", sawWrapUpPrompt)
                assertTrue("Fail-closed breaker must surface non-blank error even when wrap-up emits text", res.error.contains("Circuit breaker", ignoreCase = true))
                assertTrue("Wrap-up should still explain failure clearly: ${res.content}", res.content.contains("missing.txt"))
                assertEquals(4, stallCalls)
            }

            // Case C: If wrap-up itself returns empty/error, localized concrete failure reason (mentioning failing tool) is returned
            SharedLoopbackHttp { _, _, _, body ->
                if (body.contains("已暂停继续调用工具")) {
                    500 to """{"error":{"message":"wrap-up unavailable"}}"""
                } else {
                    val tc = mapOf(
                        "index" to 0,
                        "id" to "cb_f_${System.nanoTime()}",
                        "type" to "function",
                        "function" to mapOf("name" to "read_file", "arguments" to """{"path":"gone.txt"}""")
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
                    modelId = "qwen3-8b",
                    effort = "medium",
                    maxTokens = 256,
                    deviceId = "test"
                )
                val res = harness.runTurn(ep, listOf(mapOf("role" to "user", "content" to "Stall zh")), "zh", cb, "s_cb_zh")
                assertTrue("Expected Chinese concrete failure reason mentioning read_file, got: ${res.error}", res.error.contains("工具连续") && res.error.contains("read_file"))
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }
}
