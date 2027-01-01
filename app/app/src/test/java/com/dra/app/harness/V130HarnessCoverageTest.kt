package com.dra.app.harness

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V130HarnessCoverageTest {

    @Test
    fun kernelMcpServerHandlesAllStandardRpcMethodsAndPerSessionIsolation() {
        DraworkKernelMcpServer.setTurnContext(
            workspaceId = "ws_alpha",
            sandboxMode = SandboxMode.READ_ONLY,
            sessionId = "s_alpha",
            druleBridgeAuthorized = false
        )
        DraworkKernelMcpServer.setTurnContext(
            workspaceId = "ws_beta",
            sandboxMode = SandboxMode.WORKSPACE_WRITE,
            sessionId = "s_beta",
            druleBridgeAuthorized = true
        )

        val init = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")!!
        assertTrue(init.contains("drawork-kernel"))
        assertTrue(init.contains("1.4.2"))

        val ping = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":2,"method":"ping"}""")!!
        assertTrue(ping.contains("\"result\""))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":3,"method":"resources/list"}""")!!.contains("resources"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":4,"method":"resources/templates/list"}""")!!.contains("resourceTemplates"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":5,"method":"prompts/list"}""")!!.contains("prompts"))
        val tools = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":6,"method":"tools/list"}""")!!
        assertTrue(tools.contains("github_repo"))
        assertTrue(tools.contains("drule_read_notifications"))
        assertNull(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{bad""")!!.contains("-32700"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":7,"method":"unknown/op"}""")!!.contains("-32601"))

        val callWithoutApp = DraworkKernelMcpServer.handleRpcRequest(
            """{"jsonrpc":"2.0","id":8,"method":"tools/call","params":{"name":"github_repo","arguments":{"repo":"a/b"}}}""",
            sessionHeader = "s_alpha"
        )!!
        assertTrue(callWithoutApp.contains("isError"))

        val merged = DraworkKernelMcpServer.upsertMarkedBlock(
            existing = "keep_me = true\n",
            begin = "# BEGIN",
            end = "# END",
            block = "# BEGIN\nfoo = 1\n# END"
        )
        assertTrue(merged.contains("keep_me = true"))
        assertTrue(merged.contains("foo = 1"))
        val replaced = DraworkKernelMcpServer.upsertMarkedBlock(
            existing = merged,
            begin = "# BEGIN",
            end = "# END",
            block = "# BEGIN\nfoo = 2\n# END"
        )
        assertTrue(replaced.contains("foo = 2"))
        assertFalse(replaced.contains("foo = 1"))

        DraworkKernelMcpServer.clearTurnContext("s_alpha")
        DraworkKernelMcpServer.clearTurnContext("s_beta")
    }

    @Test
    fun warmPoolEffortNormalizationAndStreamParsersHandleAllBranches() {
        assertEquals("xhigh", OfficialBackendWarmPool.normalizeEffortForCodex("max"))
        assertEquals("minimal", OfficialBackendWarmPool.normalizeEffortForCodex("minimal"))
        assertEquals("none", OfficialBackendWarmPool.normalizeEffortForCodex("off"))
        assertEquals("high", OfficialBackendWarmPool.normalizeEffortForDsh("xhigh"))
        assertEquals("low", OfficialBackendWarmPool.normalizeEffortForDsh("minimal"))
        assertEquals("max", OfficialBackendWarmPool.normalizeEffortForAgy("max"))
        assertEquals("", OfficialBackendWarmPool.normalizeEffortForAgy("weird"))

        val agyLine = OfficialBackendWarmPool.buildAgyStreamInputLine("hello")
        assertTrue(agyLine.contains("\"event\":\"user\""))
        assertTrue(OfficialBackendWarmPool.isUnsupportedEffortError("unsupported reasoning effort"))
        assertFalse(OfficialBackendWarmPool.isUnsupportedEffortError("timeout"))
        assertTrue(OfficialBackendWarmPool.isDshSessionConflictError("session.lock already exists"))
        assertTrue(OfficialBackendWarmPool.isAgyStreamInputProtocolError("unsupported flag --input-format"))

        val bState = BackendClientState(
            id = OfficialBackendId.CODEX,
            models = listOf(BackendModelInfo("m1", "M1", supportsReasoning = true, supportedEfforts = listOf("low", "high")))
        )
        assertEquals("high", OfficialBackendWarmPool.resolveSupportedEffort(bState, "m1", "high", OfficialBackendWarmPool::normalizeEffortForCodex))
        assertEquals("", OfficialBackendWarmPool.resolveSupportedEffort(bState, "m1", "medium", OfficialBackendWarmPool::normalizeEffortForCodex))

        // DSH SDK live stream + settled message + tool call/result + turn/end
        val dshText = StringBuilder()
        val dshReason = StringBuilder()
        val dshSteps = mutableListOf<ProcessStep>()
        val dshErr = OfficialBackendEngine.AtomicStringBox()
        val dshUsage = OfficialBackendModels.UsageAccumulator()
        val dshStreamState = OfficialBackendWarmPool.Companion.DshStreamState()

        val (r1, done1) = OfficialBackendWarmPool.parseDshSdkNotification(
            mapOf("method" to "session.stream", "params" to mapOf("sessionId" to "sid", "chunkType" to "reasoning-delta", "text" to "think ")),
            "sid", dshText, dshReason, dshSteps, "t1", dshErr, dshUsage, dshStreamState
        )
        assertNull(r1); assertFalse(done1)
        val (t1, done2) = OfficialBackendWarmPool.parseDshSdkNotification(
            mapOf("method" to "session.stream", "params" to mapOf("sessionId" to "sid", "chunkType" to "text-delta", "text" to "hello")),
            "sid", dshText, dshReason, dshSteps, "t1", dshErr, dshUsage, dshStreamState
        )
        assertEquals("hello", t1); assertFalse(done2)
        // Settled message must not duplicate already streamed text
        val (dup, _) = OfficialBackendWarmPool.parseDshSdkNotification(
            mapOf("method" to "session.event", "params" to mapOf("sessionId" to "sid", "event" to mapOf("type" to "assistant/message", "data" to mapOf("message" to mapOf("content" to listOf(mapOf("type" to "text", "text" to "hello"))))))),
            "sid", dshText, dshReason, dshSteps, "t1", dshErr, dshUsage, dshStreamState
        )
        assertNull(dup)
        OfficialBackendWarmPool.parseDshSdkNotification(
            mapOf("method" to "session.event", "params" to mapOf("sessionId" to "sid", "event" to mapOf("type" to "tool/call", "data" to mapOf("callId" to "c1", "name" to "ls", "arguments" to "{}")))),
            "sid", dshText, dshReason, dshSteps, "t1", dshErr, dshUsage, dshStreamState
        )
        OfficialBackendWarmPool.parseDshSdkNotification(
            mapOf("method" to "session.event", "params" to mapOf("sessionId" to "sid", "event" to mapOf("type" to "tool/result", "data" to mapOf("callId" to "c1", "message" to mapOf("toolCallId" to "c1", "content" to "ok"))))),
            "sid", dshText, dshReason, dshSteps, "t1", dshErr, dshUsage, dshStreamState
        )
        assertEquals(1, dshSteps.size)
        assertTrue(dshSteps[0].done)
        val (_, doneEnd) = OfficialBackendWarmPool.parseDshSdkNotification(
            mapOf("method" to "session.event", "params" to mapOf("sessionId" to "sid", "event" to mapOf("type" to "turn/end", "data" to mapOf("reason" to mapOf("kind" to "failed", "message" to "boom"))))),
            "sid", dshText, dshReason, dshSteps, "t1", dshErr, dshUsage, dshStreamState
        )
        assertTrue(doneEnd)
        assertEquals("boom", dshErr.value)

        // Codex app-server notifications
        val cxText = StringBuilder()
        val cxReason = StringBuilder()
        val cxSteps = mutableListOf<ProcessStep>()
        val cxErr = OfficialBackendEngine.AtomicStringBox()
        val cxUsage = OfficialBackendModels.UsageAccumulator()
        val sawDelta = OfficialBackendEngine.AtomicBooleanBox()
        val seenIds = mutableSetOf<String>()

        OfficialBackendWarmPool.parseCodexAppServerNotification(
            mapOf("method" to "item/reasoning/textDelta", "params" to mapOf("threadId" to "th1", "delta" to "r1")),
            "th1", cxText, cxReason, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            mapOf("method" to "item/agentMessage/delta", "params" to mapOf("threadId" to "th1", "itemId" to "i1", "delta" to "hi")),
            "th1", cxText, cxReason, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            mapOf("method" to "thread/tokenUsage/updated", "params" to mapOf("threadId" to "th1", "tokenUsage" to mapOf("last" to mapOf("inputTokens" to 10, "outputTokens" to 5, "totalTokens" to 15)))),
            "th1", cxText, cxReason, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            mapOf("method" to "item/completed", "params" to mapOf("threadId" to "th1", "item" to mapOf("type" to "commandExecution", "id" to "cmd1", "command" to "echo hi", "exitCode" to 0, "aggregatedOutput" to "hi"))),
            "th1", cxText, cxReason, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        assertEquals("hi", cxText.toString())
        assertEquals("r1", cxReason.toString())
        assertEquals(15, cxUsage.totalTokens)
        assertEquals(1, cxSteps.size)
    }

    @Test
    fun githubConnectorParsersHandleSlugsUrlsAndWatchers() {
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("bilimamaqiu/Drawork"))
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("https://github.com/bilimamaqiu/Drawork/releases"))
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("github://bilimamaqiu/Drawork/ci"))
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("bilimamaqiu/Drawork.git"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("../evil"))
        assertNull(GitHubConnectorEngine.parseRepoSlug(""))

        assertEquals("bilimamaqiu/Drawork" to "releases", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/releases"))
        assertEquals("bilimamaqiu/Drawork" to "ci", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/actions"))
        assertEquals("bilimamaqiu/Drawork" to "issues", GitHubConnectorEngine.parseWatcherTarget("https://github.com/bilimamaqiu/Drawork/issues"))
        assertEquals("bilimamaqiu/Drawork" to "prs", GitHubConnectorEngine.parseWatcherTarget("https://github.com/bilimamaqiu/Drawork/pulls"))
        assertNull(GitHubConnectorEngine.parseWatcherTarget("https://example.com/foo"))
    }

    @Test
    fun druleCardsSchedulePlannerAndStoreOperationsRoundTrip() {
        val allCards = listOf(
            DruleCard.SparklineCard("s1", "k", "Price", "¥99", "-5%", listOf(100f, 95f), "L", "R", "Open", "https://example.com", "Share", "g1"),
            DruleCard.CalendarRibbonCard("c1", "Sync", "Overlap", "09:00-10:00", false),
            DruleCard.TodoListCard("t1", "Tasks", listOf(DruleTodoItem("td1", "Ship", false))),
            DruleCard.DigestCard("d1", "News", "https://example.com", "Sum", listOf("b1")),
            DruleCard.NotifSummaryCard("n1", "Digest", 2, listOf(DruleNotifCategory("Dev", 2, listOf("CI passed"))), "note"),
            DruleCard.DataTableCard("tb1", "Table", listOf("A", "B"), listOf(listOf("1", "2")), "foot"),
            DruleCard.SentinelGateCard("sg1", "Del", "delete_file", "a.txt", "pending", 10L, "delete_file", """{"path":"a.txt"}""", "", "ws1"),
            DruleCard.CustomViewCard("cv1", "View", "svg", "<svg></svg>", 160)
        )
        allCards.forEach { card ->
            val m = DruleCardCodec.toMap(card)
            val back = DruleCardCodec.fromMap(m, allowSentinelAction = true)
            assertNotNull("Card roundtrip failed for ${card.javaClass.simpleName}", back)
        }
        assertNull(DruleCardCodec.fromMap(DruleCardCodec.toMap(allCards[6]), allowSentinelAction = false))

        val tmpDir = Files.createTempDirectory("drule_ops_test").toFile()
        try {
            val store = DruleStore(File(tmpDir, "state.json"))
            store.update { cur ->
                cur.copy(
                    feed = listOf(
                        DruleFeedItem(id = "f1", leadText = "hi", cards = listOf(allCards[2], allCards[6]))
                    )
                )
            }
            val toggled = store.toggleTodo("f1", "t1", "td1")
            assertTrue((toggled.feed[0].cards[0] as DruleCard.TodoListCard).items[0].done)

            val (resolved, afterRes) = store.resolveSentinel("sg1", allowOnce = true, resultNote = "ok")
            assertEquals("allowed_once", resolved?.status)
            assertEquals("ok", (afterRes.feed[0].cards[1] as DruleCard.SentinelGateCard).resultNote)
            val afterNote = store.updateSentinelResult("sg1", "done-verified")
            assertEquals("done-verified", (afterNote.feed[0].cards[1] as DruleCard.SentinelGateCard).resultNote)

            val checked = store.updateChecked { it.copy(config = it.config.copy(assistantName = "星河")) }
            assertTrue(checked.isSuccess)
            assertEquals("星河", store.snapshot().config.assistantName)
        } finally {
            tmpDir.deleteRecursively()
        }

        val eveningCfg = DruleConfig(sourceScheduleEnabled = true, eveningReviewEnabled = true, eveningReviewHour = 20, eveningReviewMinute = 0)
        val eveningCal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 21)
            set(java.util.Calendar.MINUTE, 0)
        }
        assertEquals("evening", DruleSchedulePlanner.dueBriefSlot(eveningCfg, eveningCal.timeInMillis)?.first)
        val localBrief = DruleSchedulePlanner.buildLocalBriefSummary(DruleState(config = eveningCfg), "evening", 2, zh = true)
        assertTrue(localBrief.contains("晚上好"))
        assertTrue(localBrief.contains("2"))
        val introEn = DruleSchedulePlanner.buildHonestIntroText(zh = false, morningHm = "08:30")
        assertTrue(introEn.contains("opt-ins start OFF"))
    }

    @Test
    fun groupMemoryDedupeAndSandboxEscapesWork() {
        val m1 = GroupContextSynchronizer.appendMemoryBullet("", "[#1 Codex] Add tests for parser boundary cases")
        val m2 = GroupContextSynchronizer.appendMemoryBullet(m1, "[#1 Codex] Add tests for parser boundary cases")
        assertEquals(m1, m2)
        val env = mutableMapOf("PATH" to "/bin", "OPENAI_API_KEY" to "sk-1", "MY_TOKEN" to "tok", "SAFE" to "1")
        SandboxPolicy.sanitizeEnv(env)
        assertEquals("1", env["SAFE"])
        assertNull(env["OPENAI_API_KEY"])
        assertNull(env["MY_TOKEN"])

        assertTrue(
            SandboxPolicy.evaluateToolCall(
                SandboxMode.WORKSPACE_WRITE, "shell", AccessTier.ACT_SHELL,
                mapOf("command" to "cat foo/../../etc/passwd"), File("/tmp/ws")
            ).allowed.not()
        )
        assertTrue(
            SandboxPolicy.evaluateToolCall(
                SandboxMode.READ_ONLY, "write_file", AccessTier.ACT_FS_WRITE,
                mapOf("path" to "a.txt", "content" to "x"), File("/tmp/ws")
            ).allowed.not()
        )
        assertTrue(
            SandboxPolicy.evaluateToolCall(
                SandboxMode.FULL_ACCESS, "run_js", AccessTier.ACT_SHELL,
                mapOf("code" to "require('fs').readFileSync('/data/user/0/com.dra.app/shared_prefs/x')"), File("/tmp/ws")
            ).allowed.not()
        )
    }

    @Test
    fun codexNotificationAllItemTypesAndStaleTurnIgnored() {
        val text = StringBuilder()
        val reason = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val err = OfficialBackendEngine.AtomicStringBox()
        val usage = OfficialBackendModels.UsageAccumulator()
        val sawDelta = OfficialBackendEngine.AtomicBooleanBox()
        val seenIds = mutableSetOf<String>()

        fun emit(method: String, item: Map<String, Any?>, threadId: String = "t1") {
            OfficialBackendWarmPool.parseCodexAppServerNotification(
                mapOf("method" to method, "params" to mapOf("threadId" to threadId, "item" to item)),
                "t1", text, reason, steps, "turn_2", err, usage, sawDelta, seenIds, targetTurnId = "turn_2"
            )
        }
        emit("item/completed", mapOf("type" to "fileChange", "id" to "fc1", "changes" to listOf(mapOf("path" to "a.kt"))))
        emit("item/completed", mapOf("type" to "mcpToolCall", "id" to "mcp1", "tool" to "github_repo", "status" to "completed"))
        emit("item/completed", mapOf("type" to "dynamicToolCall", "id" to "dyn1", "tool" to "calc", "arguments" to "{}", "success" to true))
        emit("item/completed", mapOf("type" to "webSearch", "id" to "ws1", "query" to "kotlin"))
        emit("item/completed", mapOf("type" to "collabAgentToolCall", "id" to "ag1", "prompt" to "review", "status" to "completed"))
        emit("item/completed", mapOf("type" to "imageGeneration", "id" to "im1", "path" to "out.png"))
        emit("item/completed", mapOf("type" to "agentMessage", "id" to "am1", "text" to "final answer"))
        assertEquals(6, steps.size)
        assertTrue(text.toString().contains("final answer"))

        // Ignore stale turn/completed from turn_1
        val (_, staleDone) = OfficialBackendWarmPool.parseCodexAppServerNotification(
            mapOf("method" to "turn/completed", "params" to mapOf("threadId" to "t1", "turn" to mapOf("id" to "turn_1", "status" to "completed"))),
            "t1", text, reason, steps, "turn_2", err, usage, sawDelta, seenIds, targetTurnId = "turn_2"
        )
        assertFalse(staleDone)
        val (_, realDone) = OfficialBackendWarmPool.parseCodexAppServerNotification(
            mapOf("method" to "turn/completed", "params" to mapOf("threadId" to "t1", "turn" to mapOf("id" to "turn_2", "status" to "failed", "error" to mapOf("message" to "boom")))),
            "t1", text, reason, steps, "turn_2", err, usage, sawDelta, seenIds, targetTurnId = "turn_2"
        )
        assertTrue(realDone)
        assertEquals("boom", err.value)
    }

    @Test
    fun gatewayDetectsTruncatedMessagesAndResponsesStreams() {
        val gw = LlmGateway()
        val prevLan = PhoneHttp.allowLanCleartextModels
        PhoneHttp.allowLanCleartextModels = true
        try {
        // Anthropic Messages SSE without message_stop
        com.dra.app.SharedLoopbackHttp { _, _, _, _ ->
            200 to "data: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"text_delta\",\"text\":\"half\"}}\n\n"
        }.use { srv ->
            val r = gw.streamChat(
                endpointUrl = srv.baseUrl,
                bearerOrKey = "sk-test",
                protocol = "anthropic-messages",
                modelId = "m1",
                messages = listOf(mapOf("role" to "user", "content" to "hi")),
                tools = emptyList(),
                effort = "",
                maxTokens = 128,
                deviceId = "test",
                onTextDelta = {},
                onReasoningDelta = {}
            )
            assertTrue("Expected premature stream error, got: ${r.error}", r.error.contains("message_stop"))
        }

        // OpenAI Responses SSE without response.completed
        com.dra.app.SharedLoopbackHttp { _, _, _, _ ->
            200 to "data: {\"type\":\"response.output_text.delta\",\"delta\":\"half\"}\n\n"
        }.use { srv ->
            val r = gw.streamChat(
                endpointUrl = srv.baseUrl,
                bearerOrKey = "sk-test",
                protocol = "openai-responses",
                modelId = "m1",
                messages = listOf(mapOf("role" to "user", "content" to "hi")),
                tools = emptyList(),
                effort = "",
                maxTokens = 128,
                deviceId = "test",
                onTextDelta = {},
                onReasoningDelta = {}
            )
            assertTrue("Expected premature stream error, got: ${r.error}", r.error.contains("response.completed"))
        }
        } finally {
            PhoneHttp.allowLanCleartextModels = prevLan
        }
    }

    @Test
    fun mcpTokenAuthAndDruleRichCodecAndPlannerBranches() {
        assertTrue(DraworkKernelMcpServer.isTokenAuthorized("Bearer abc123", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Bearer wrong", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Basic abc123", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("", "abc123"))

        val rich = """
            <!-- drule-mood: happy -->
            Here is your summary:
            ```drule-view svg
            <!-- title: Chart -->
            <!-- height: 200 -->
            <svg width="10" height="10"></svg>
            ```
            ```drule-doodle
            <svg data-mood="idle" data-caption="smile"></svg>
            ```
            ```drule-cards
            [{"type":"digest","id":"d1","sourceTitle":"T","sourceUrl":"https://example.com","summary":"S"}]
            ```
        """.trimIndent()
        assertEquals("happy", DruleCardCodec.extractMood(rich))
        assertEquals(1, DruleCardCodec.extractDoodleSketches(rich).size)
        val (lead, cards) = DruleCardCodec.extractFromAssistantText(rich)
        assertTrue(lead.contains("Here is your summary"))
        assertEquals(2, cards.size)

        val bridge = LocalProactiveHostBridge("https://node.example.com")
        assertTrue(bridge.isRemoteConfigured)
        assertEquals("remote_reserved", bridge.modeLabel)
        assertTrue(bridge.healthSummary(true).contains("远端"))
        val localBridge = LocalProactiveHostBridge("")
        assertFalse(localBridge.isRemoteConfigured)
        assertEquals("local_device", localBridge.modeLabel)
        assertTrue(localBridge.healthSummary(false).contains("local"))

        val now = System.currentTimeMillis()
        val cfg = DruleConfig(sourceScheduleEnabled = true, sourceNotifEnabled = true, notifSummaryEnabled = true, notifSummaryHour = 0, notifSummaryMinute = 0)
        assertTrue(DruleSchedulePlanner.isNotifSummaryDue(cfg, hasUnsummarized = true, nowMs = now))
        val rtList = listOf(
            DruleRoutine("r1", "once", "p", oneShot = true, triggerAtMs = now + 60_000L),
            DruleRoutine("r2", "iv", "p", intervalMinutes = 30, lastRunAt = now - 60_000L),
            DruleRoutine("r3", "daily", "p", hour = 23, minute = 59)
        )
        assertTrue(DruleSchedulePlanner.nextAlarmAtMs(cfg, rtList, now) > now)
        assertTrue(DruleSchedulePlanner.nextAlarmAtMs(DruleConfig(sourceScheduleEnabled = false, sourceNotifEnabled = false), emptyList(), now) > now)
    }

    @Test
    fun groupPromptAndDruleFallbackCardAndOfficialBackendModelsBranches() {
        val gs = GroupChatState(
            mode = GroupMode.RELAY,
            druleBridgeAuthorized = true,
            groupMemory = "- [#1 Codex] Check bounds",
            members = listOf(
                GroupMemberSlot("codex", "gpt-5", role = GroupMemberRole.WRITER, lastDeliveredSeq = 0),
                GroupMemberSlot("dsh", "deepseek", role = GroupMemberRole.REVIEWER, lastDeliveredSeq = 1),
                GroupMemberSlot("drule", "m", role = GroupMemberRole.REVIEWER, lastDeliveredSeq = 0)
            )
        )
        val (gs1, e1) = GroupContextSynchronizer.appendEntry(gs, "user", "You", "Review code")
        val prompt = GroupContextSynchronizer.buildDeltaPrompt(
            state = gs1,
            member = gs1.members[0],
            currentUserPrompt = "Review code",
            snapshotSeq = e1.seq,
            groupTitle = "Arch",
            forceFullReplay = true,
            roundIndex = 1,
            hasTools = true,
            zh = true,
            druleName = "小满"
        )
        assertTrue(prompt.contains("Review code"))
        assertTrue(prompt.contains("Check bounds"))
        val mMap = GroupContextSynchronizer.toMap(gs1)
        val back = GroupContextSynchronizer.fromMap(mMap)!!
        assertEquals(gs1.members.size, back.members.size)

        val fallback = DruleInboxHelper.buildFallbackSummaryCard(
            listOf(
                DruleNotificationItem("n1", packageName = "com.tencent.mm", appLabel = "微信", title = "张三", text = "晚上开会"),
                DruleNotificationItem("n2", packageName = "com.github", appLabel = "GitHub", title = "PR", text = "CI passed")
            ),
            zh = true
        )
        assertEquals(2, fallback.totalCount)
        assertTrue(fallback.categories.isNotEmpty())

        assertTrue(OfficialBackendModels.stripAnsi("\u001B[31mhello\u001B[0m") == "hello")
        val dev = OfficialBackendModels.parseCodexDeviceAuth("Visit https://auth.openai.com/codex/device and enter ABCD-1234")
        assertEquals("ABCD-1234", dev?.second)
        assertEquals("inner", OfficialBackendModels.extractNestedErrorMessage(mapOf("error" to mapOf("message" to "inner"))))
        val usageAcc = OfficialBackendModels.UsageAccumulator()
        usageAcc.addFromMap(mapOf("input_tokens" to 12, "output_tokens" to 8, "cache_read_tokens" to 4))
        assertEquals(20, usageAcc.totalTokens)
        assertEquals(4, usageAcc.cachedTokens)

        assertTrue(HarnessCore.isLanPrivateHost("192.168.1.10"))
        assertTrue(HarnessCore.isLanPrivateHost("10.0.0.1"))
        assertFalse(HarnessCore.isLanPrivateHost("8.8.8.8"))
        val prevProvider = PhoneHttp.proxyConfigProvider
        try {
            PhoneHttp.proxyConfigProvider = { PhoneProxyConfig(mode = "direct") }
            assertTrue(PhoneHttp.resolveProxyEnvMap().isEmpty())

            PhoneHttp.proxyConfigProvider = { PhoneProxyConfig(mode = "manual", host = "127.0.0.1", port = 7890) }
            val proxyEnv = PhoneHttp.resolveProxyEnvMap()
            assertEquals("http://127.0.0.1:7890", proxyEnv["HTTP_PROXY"])
            assertEquals("127.0.0.1,localhost,::1", proxyEnv["NO_PROXY"])
            assertEquals("127.0.0.1,localhost,::1", proxyEnv["no_proxy"])
        } finally {
            PhoneHttp.proxyConfigProvider = prevProvider
        }
    }
}
