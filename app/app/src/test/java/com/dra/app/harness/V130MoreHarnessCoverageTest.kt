package com.dra.app.harness

import org.junit.Assert.*
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream

class V130MoreHarnessCoverageTest {

    @Test
    fun mcpServerRpcContextAuthAndChunkedReaderCoverAllCorePaths() {
        DraworkKernelMcpServer.setTurnContext(
            workspaceId = "ws_a",
            sandboxMode = SandboxMode.READ_ONLY,
            sessionId = "s1",
            druleBridgeAuthorized = false
        )
        DraworkKernelMcpServer.setTurnContext(
            workspaceId = "ws_b",
            sandboxMode = SandboxMode.WORKSPACE_WRITE,
            sessionId = "s2",
            druleBridgeAuthorized = true
        )
        DraworkKernelMcpServer.clearTurnContext("s2")
        DraworkKernelMcpServer.clearTurnContext("s1")
        DraworkKernelMcpServer.stop()

        val initResp = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":1,"method":"initialize"}""")!!
        assertTrue(initResp.contains("drawork-kernel"))
        assertTrue(initResp.contains("1.3.0"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":2,"method":"ping"}""")!!.contains("result"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":3,"method":"resources/list"}""")!!.contains("resources"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":4,"method":"resources/templates/list"}""")!!.contains("resourceTemplates"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":5,"method":"prompts/list"}""")!!.contains("prompts"))
        assertNull(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","method":"notifications/initialized"}"""))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("{bad json")!!.contains("-32700"))
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":6,"method":"unknown/op"}""")!!.contains("-32601"))
        val callResp = DraworkKernelMcpServer.handleRpcRequest(
            """{"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"github_repo","arguments":{"repo":"owner/repo"}}}""",
            sessionHeader = "s1"
        )!!
        assertTrue(callResp.contains("isError"))

        assertTrue(DraworkKernelMcpServer.isTokenAuthorized("Bearer abc123", "abc123"))
        assertTrue(DraworkKernelMcpServer.isTokenAuthorized("bearer abc123", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Basic abc123", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Bearer wrong", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Bearer ", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Bearer abc123", ""))

        val inserted = DraworkKernelMcpServer.upsertMarkedBlock("top = 1\n", "# begin", "# end", "# begin\nval = 2\n# end")
        assertTrue(inserted.contains("top = 1") && inserted.contains("val = 2"))
        val replaced = DraworkKernelMcpServer.upsertMarkedBlock(inserted + "\ntail = 3\n", "# begin", "# end", "# begin\nval = 9\n# end")
        assertTrue(replaced.contains("val = 9") && replaced.contains("tail = 3"))
        assertFalse(replaced.contains("val = 2"))

        val chunkedRaw = "5\r\nhello\r\n6;ext=1\r\n world\r\n0\r\nX-Trailer: ok\r\n\r\n"
        val body = DraworkKernelMcpServer.readChunkedBody(BufferedInputStream(ByteArrayInputStream(chunkedRaw.toByteArray())), 1024)
        assertEquals("hello world", String(body!!, Charsets.UTF_8))
        val badChunk = "ZZ\r\nhello\r\n"
        assertNull(DraworkKernelMcpServer.readChunkedBody(BufferedInputStream(ByteArrayInputStream(badChunk.toByteArray())), 1024))
        val tooBig = "10\r\n0123456789abcdef\r\n0\r\n\r\n"
        assertNull(DraworkKernelMcpServer.readChunkedBody(BufferedInputStream(ByteArrayInputStream(tooBig.toByteArray())), 8))

        val tools = DraworkKernelMcpServer.buildToolList()
        assertTrue(tools.size >= 29)
    }

    @Test
    fun githubConnectorParsersAndFailClosedGuardsCoverCoreBranches() {
        assertEquals("owner/repo", GitHubConnectorEngine.parseRepoSlug("owner/repo"))
        assertEquals("owner/repo", GitHubConnectorEngine.parseRepoSlug("github://owner/repo/releases"))
        assertEquals("owner/repo", GitHubConnectorEngine.parseRepoSlug("https://github.com/owner/repo.git"))
        assertEquals("owner/repo", GitHubConnectorEngine.parseRepoSlug("https://github.com/owner/repo/issues/12"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("invalid"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("owner/../evil"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("github://onlyone"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("https://github.com/"))

        assertEquals("owner/repo" to "releases", GitHubConnectorEngine.parseWatcherTarget("github://owner/repo/releases"))
        assertEquals("owner/repo" to "ci", GitHubConnectorEngine.parseWatcherTarget("github://owner/repo/actions"))
        assertEquals("owner/repo" to "issues", GitHubConnectorEngine.parseWatcherTarget("https://github.com/owner/repo/issues"))
        assertEquals("owner/repo" to "prs", GitHubConnectorEngine.parseWatcherTarget("github://owner/repo/pulls"))
        assertEquals("owner/repo" to "repo", GitHubConnectorEngine.parseWatcherTarget("github://owner/repo"))
        assertNull(GitHubConnectorEngine.parseWatcherTarget("https://example.com/feed"))

        val atomXml = """
            <feed>
              <entry><title>v1.3.0</title><updated>2026-12-31T10:00:00Z</updated><link href="https://github.com/a/b/releases/tag/v1.3.0"/></entry>
            </feed>
        """.trimIndent()
        val atomSummary = GitHubConnectorEngine.parseReleasesAtomSummary("a/b", atomXml, 3)
        assertTrue(atomSummary.contains("v1.3.0") && atomSummary.contains("2026-12-31"))
        assertTrue(GitHubConnectorEngine.parseReleasesAtomSummary("a/b", "<feed/>", 3).contains("No releases"))

        assertTrue(GitHubConnectorEngine.repoInfo(null, "bad").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listIssues(null, "bad").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listPrs(null, "bad").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listReleases(null, "bad").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listCiRuns(null, "bad").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.readFile(null, "bad", "README.md").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.readFile(null, "owner/repo", "../secret").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.readFile(null, "owner/repo", "  ").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.search(null, "  ").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.search(null, "Drawork", type = "code").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.notifications(null).startsWith("ERROR:"))
        assertEquals("", GitHubConnectorEngine.fetchWatcherSnapshot(null, "https://example.com"))
    }

    @Test
    fun localWorkspaceHttpServerHelpersCoverPathsAndMimeTypes() {
        assertNull(LocalWorkspaceHttpServer.currentBaseOrigin())
        assertFalse(LocalWorkspaceHttpServer.isOwnPreviewUrl("http://127.0.0.1:8080/x"))
        assertFalse(LocalWorkspaceHttpServer.isOwnPreviewUrl(null))
        assertEquals("a/b.html", LocalWorkspaceHttpServer.sanitizeRelPath("/a/./b.html"))
        assertEquals("a/b c.txt", LocalWorkspaceHttpServer.sanitizeRelPath("a\\b c.txt"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath("../etc/passwd"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath("a/b\u0000.txt"))
        assertNull(LocalWorkspaceHttpServer.sanitizeRelPath("  /  "))

        assertTrue(LocalWorkspaceHttpServer.mimeTypeFor("index.html").startsWith("text/html"))
        assertTrue(LocalWorkspaceHttpServer.mimeTypeFor("app.css").startsWith("text/css"))
        assertTrue(LocalWorkspaceHttpServer.mimeTypeFor("a.mjs").startsWith("text/javascript"))
        assertTrue(LocalWorkspaceHttpServer.mimeTypeFor("a.json").startsWith("application/json"))
        assertEquals("image/svg+xml", LocalWorkspaceHttpServer.mimeTypeFor("a.svg"))
        assertEquals("image/png", LocalWorkspaceHttpServer.mimeTypeFor("a.png"))
        assertEquals("image/jpeg", LocalWorkspaceHttpServer.mimeTypeFor("a.jpg"))
        assertEquals("image/webp", LocalWorkspaceHttpServer.mimeTypeFor("a.webp"))
        assertEquals("image/gif", LocalWorkspaceHttpServer.mimeTypeFor("a.gif"))
        assertEquals("font/woff2", LocalWorkspaceHttpServer.mimeTypeFor("a.woff2"))
        assertEquals("application/pdf", LocalWorkspaceHttpServer.mimeTypeFor("a.pdf"))
        assertTrue(LocalWorkspaceHttpServer.mimeTypeFor("note.md").startsWith("text/plain"))
        assertEquals("application/octet-stream", LocalWorkspaceHttpServer.mimeTypeFor("blob.bin"))
        LocalWorkspaceHttpServer.stop()
    }

    @Test
    fun officialBackendStreamEdgeCasesAndFinalizerCoverMoreBranches() {
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox("")
        val err = OfficialBackendEngine.AtomicStringBox("")
        val usage = OfficialBackendModels.UsageAccumulator()
        usage.markTurnStart(1000L)
        usage.markFirstVisible(isReasoning = true, nowMs = 1200L)
        usage.markVisibleActivity(1500L)
        usage.addFromMap(mapOf("inputTokens" to 12, "outputTokens" to 8, "cacheReadTokens" to 4))
        val llmUsage = usage.toLlmUsage(600L)
        assertEquals(200L, llmUsage.ttftMs)
        assertEquals(300L, llmUsage.genMs)
        assertEquals(4, llmUsage.cachedTokens)

        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"thread.started","thread_id":"th1"}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"error","message":"Reconnecting..."}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        assertEquals("", err.value)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"error","error":{"message":"quota hit"}}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        assertEquals("quota hit", err.value)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"item.completed","item":{"type":"reasoning","id":"r1","text":"plan"}}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"item.completed","item":{"type":"command_execution","id":"c1","command":"ls","exit_code":0,"aggregated_output":"ok"}}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"item.completed","item":{"type":"file_change","id":"f1","changes":[{"path":"a.kt"}]}}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"item.completed","item":{"type":"mcp_tool_call","id":"m1","tool":"github_repo","status":"completed"}}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"item.completed","item":{"type":"agent_message","id":"a1","text":"done"}}""", textOut, reasonOut, steps, "t1", sid, err, usage)
        val completed = OfficialBackendEngine.AtomicBooleanBox(false)
        OfficialBackendModels.parseCodexJsonlStreamLine("""{"type":"turn.completed","usage":{"input_tokens":5,"output_tokens":3}}""", textOut, reasonOut, steps, "t1", sid, err, usage, completed)
        assertTrue(completed.value)
        assertEquals("", err.value)

        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"type":"assistant","message":{"content":[{"type":"thinking","thinking":"t"},{"type":"text","text":"hi"},{"type":"tool_use","id":"tu1","name":"ls","input":{}}]}}""",
            textOut, reasonOut, steps, "t2", "agy", sid, err, usage
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"type":"content_block_delta","delta":{"type":"text_delta","text":"!","thinking":"more"}}""",
            textOut, reasonOut, steps, "t2", "agy", sid, err, usage
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"error","error":{"message":"boom"}}""",
            textOut, reasonOut, steps, "t2", "agy", sid, err, usage
        )
        assertEquals("boom", err.value)

        val cancelled = OfficialBackendModels.finalizeCliTurnResult("Codex", -3, "partial", "", "", steps, emptyList(), 100L)
        assertTrue(cancelled.cancelled && !cancelled.ok)
        val failed = OfficialBackendModels.finalizeCliTurnResult("Codex", 1, "partial", "raw err", "", steps, emptyList(), 100L, explicitError = "bad")
        assertFalse(failed.ok)
        assertTrue(failed.error.contains("bad"))
        val okRes = OfficialBackendModels.finalizeCliTurnResult("Codex", 0, "", "clean output", "", steps, emptyList(), 100L)
        assertTrue(okRes.ok)
        assertEquals("clean output", okRes.content)

        val (bId, bMod) = OfficialBackendModels.resolveMessageBackendAndModel("", "", listOf(ProcessStep("codex_1", "Codex (gpt-5)", "", "codex_shell", true, true)))
        assertEquals(OfficialBackendId.CODEX, bId)
        assertEquals("gpt-5", bMod)
        assertEquals(OfficialBackendId.DSH, OfficialBackendModels.resolveMessageBackendAndModel("", "", emptyList(), msgId = "auth_1", content = "Sign in to DeepSeek DSH").first)
        assertEquals(OfficialBackendId.ANTIGRAVITY, OfficialBackendModels.resolveMessageBackendAndModel("", "", emptyList(), msgId = "auth_2", content = "Sign in to Antigravity").first)
        assertEquals(OfficialBackendId.DRAWORK, OfficialBackendModels.resolveMessageBackendAndModel("", "").first)

        assertEquals("bad", OfficialBackendModels.extractBridgePayloadError(mapOf("ok" to false, "message" to "bad")))
        assertEquals("err", OfficialBackendModels.extractBridgePayloadError(mapOf("error" to mapOf("message" to "err"))))
        assertNull(OfficialBackendModels.extractBridgePayloadError(mapOf("ok" to true)))

        var emittedReason = ""
        val nextLen = OfficialBackendModels.emitReasoningIncrement(StringBuilder("abcde"), 2) { emittedReason = it }
        assertEquals(5, nextLen)
        assertEquals("cde", emittedReason)

        assertEquals(OfficialBackendId.CODEX, OfficialBackendId.fromWireId("CODEX"))
        assertEquals(OfficialBackendId.DRAWORK, OfficialBackendId.fromWireId("unknown"))
        assertEquals("/workspace/sub/a.txt", BackendPathMapper.toGuestPath("/data/ws/sub/a.txt", java.io.File("/data/ws")))
        assertEquals(listOf("/workspace"), BackendPathMapper.mapCommandArgsForLinux(listOf("/data/ws"), java.io.File("/data/ws")))
    }

    @Test
    fun druleProactivePureHelpersAndWarmPoolControlLines() {
        val w = DruleWatcher("w1", "gh", "github", "github://bilimamaqiu/Drawork/releases", enabled = true)
        assertTrue(w.url.startsWith("github://"))

        // Exercise OfficialBackendWarmPool control frame prioritization helper
        assertTrue(OfficialBackendWarmPool.isControlLine("""{"id":1,"result":{}}"""))
        assertTrue(OfficialBackendWarmPool.isControlLine("""{"method":"turn/completed","params":{}}"""))
        assertTrue(OfficialBackendWarmPool.isControlLine("""{"error":{"message":"x"}}"""))
        assertFalse(OfficialBackendWarmPool.isControlLine("""{"method":"session.stream","delta":"hi"}"""))
        assertFalse(OfficialBackendWarmPool.isControlLine("""{"type":"text","delta":"hi"}"""))

        // Exercise DruleCardCodec & DruleInboxHelper more thoroughly
        val (_, parsedCards) = DruleCardCodec.extractActions("""```drule-actions
[{"tool":"drule_rename_self","name":"Nova"}]
```""")
        assertEquals(1, parsedCards.size)
        assertEquals("rename_self", parsedCards[0].tool)
        assertEquals("Nova", parsedCards[0].args["name"])

        val redacted = DruleInboxHelper.redactForCloudPrompt("Your verification code is 482910 and amount ¥1,234.56 sk-abcdefghijklmnopqrstuvwxyz123456")
        assertFalse(redacted.contains("482910"))
        assertFalse(redacted.contains("1,234.56"))
        assertFalse(redacted.contains("sk-abcdefghijklmnopqrstuvwxyz123456"))

        assertTrue(DruleInboxHelper.isLikelyUrgent("航班延误", "MU123 改签登机口"))
        assertFalse(DruleInboxHelper.isLikelyUrgent("验证码", "你的验证码是 123456"))
        assertFalse(
            DruleInboxHelper.shouldIgnoreNotification(
                pkg = "com.airline.app",
                selfPkg = "com.dra.app.open",
                title = "航班延误",
                text = "登机口已变更",
                isOngoing = true,
                category = "transport"
            )
        )
        assertTrue(
            DruleInboxHelper.shouldIgnoreNotification(
                pkg = "com.chat.app",
                selfPkg = "com.dra.app.open",
                title = "Security Alert",
                text = "Your OTP is 482910"
            )
        )
        assertEquals("研发与工作", DruleInboxHelper.classifyFallback("GitHub", "CI Build", "PR #12 failed", true))
        assertEquals("Messages & Mail", DruleInboxHelper.classifyFallback("Slack", "Ping", "new message", false))
        val digest = DruleInboxHelper.buildFallbackSummaryCard(
            listOf(DruleNotificationItem(id = "n1", ts = 1000L, packageName = "com.github", appLabel = "GitHub", title = "Release", text = "v1.3.0 shipped")),
            zh = false
        )
        assertEquals(1, digest.totalCount)
        assertTrue(digest.categories.isNotEmpty())
        assertTrue(DruleBudgetGuard.canWake(DruleConfig()))
        assertEquals(1, DruleBudgetGuard.consumeWake(DruleConfig(wakesUsedToday = 0)).wakesUsedToday)
    }

    @Test
    fun warmPoolDshAndCodexNotificationParsersCoverAllEvents() {
        assertEquals("xhigh", OfficialBackendWarmPool.normalizeEffortForCodex("max"))
        assertEquals("low", OfficialBackendWarmPool.normalizeEffortForDsh("minimal"))
        assertEquals("medium", OfficialBackendWarmPool.normalizeEffortForAgy("med"))
        assertTrue(OfficialBackendWarmPool.buildAgyStreamInputLine("hello").contains("\"event\":\"user\""))
        assertTrue(OfficialBackendWarmPool.isUnsupportedEffortError("reasoning effort is not supported"))
        assertFalse(OfficialBackendWarmPool.isUnsupportedEffortError("network timeout"))
        assertTrue(OfficialBackendWarmPool.isDshSessionConflictError("session.lock already exists"))
        assertTrue(OfficialBackendWarmPool.isAgyStreamInputProtocolError("missing the \"event\" field"))

        val cxState = BackendClientState(
            OfficialBackendId.CODEX,
            models = listOf(BackendModelInfo("gpt-5", "GPT-5", supportedEfforts = listOf("low", "high")))
        )
        assertEquals("high", OfficialBackendWarmPool.resolveSupportedEffort(cxState, "gpt-5", "high", OfficialBackendWarmPool::normalizeEffortForCodex))
        assertEquals("", OfficialBackendWarmPool.resolveSupportedEffort(cxState, "gpt-5", "minimal", OfficialBackendWarmPool::normalizeEffortForCodex))

        // DSH SDK notifications
        val dshTxt = StringBuilder()
        val dshRsn = StringBuilder()
        val dshSteps = mutableListOf<ProcessStep>()
        val dshErr = OfficialBackendEngine.AtomicStringBox("")
        val dshUsage = OfficialBackendModels.UsageAccumulator()
        val dshStream = OfficialBackendWarmPool.Companion.DshStreamState()
        OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.event","params":{"sessionId":"s1","event":{"type":"assistant/attempt","data":{"stream":{"usage":{"input_tokens":4,"output_tokens":2}}}}}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.stream","params":{"sessionId":"s1","chunkType":"reasoning-delta","text":"plan"}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        val (d1, _) = OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.stream","params":{"sessionId":"s1","chunkType":"text-delta","text":"Hello"}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        assertEquals("Hello", d1)
        // Duplicate text inside committed assistant/message must be skipped
        val (dup, _) = OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.event","params":{"sessionId":"s1","event":{"type":"assistant/message","data":{"usage":{"input_tokens":2,"output_tokens":3},"message":{"content":[{"type":"reasoning","text":"plan"},{"type":"text","text":"Hello"}]}}}}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        assertNull(dup)
        // Non-streamed message appends cleanly
        val (unstreamed, _) = OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.event","params":{"sessionId":"s1","event":{"type":"assistant/message","data":{"message":{"content":[{"type":"reasoning","text":"step2"},{"type":"text","text":"World"}]}}}}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        assertTrue(unstreamed!!.contains("World"))
        OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.event","params":{"sessionId":"s1","event":{"type":"tool/call","data":{"callId":"c1","name":"read","arguments":"{}"}}}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.event","params":{"sessionId":"s1","event":{"type":"tool/result","data":{"callId":"c1","message":{"toolCallId":"c1","content":[{"type":"text","text":"ok"}],"isError":false}}}}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        val (_, dshDone) = OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.event","params":{"sessionId":"s1","event":{"type":"turn/end","data":{"reason":{"kind":"completed"}}}}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        assertTrue(dshDone)
        assertTrue(dshSteps.single().done && dshSteps.single().ok)

        val (_, idleDone) = OfficialBackendWarmPool.parseDshSdkNotification(
            JsonCodec.parseMap("""{"method":"session.status","params":{"sessionId":"s1","status":"idle"}}"""),
            "s1", dshTxt, dshRsn, dshSteps, "t1", dshErr, dshUsage, dshStream
        )
        assertTrue(idleDone)

        // Codex App Server notifications
        val cxTxt = StringBuilder()
        val cxRsn = StringBuilder()
        val cxSteps = mutableListOf<ProcessStep>()
        val cxErr = OfficialBackendEngine.AtomicStringBox("")
        val cxUsage = OfficialBackendModels.UsageAccumulator()
        val sawDelta = OfficialBackendEngine.AtomicBooleanBox(false)
        val seenIds = mutableSetOf<String>()
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/reasoning/summaryTextDelta","params":{"threadId":"th1","delta":"think"}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/reasoning/summaryPartAdded","params":{"threadId":"th1"}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/agentMessage/delta","params":{"threadId":"th1","itemId":"i1","delta":"Hi"}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"thread/tokenUsage/updated","params":{"threadId":"th1","tokenUsage":{"last":{"inputTokens":10,"outputTokens":5,"cachedInputTokens":2,"totalTokens":15}}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        // Non-streamed second agentMessage appends cleanly
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"th1","item":{"type":"agentMessage","id":"i2","text":"Done"}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"th1","item":{"type":"commandExecution","id":"c1","command":"ls","exitCode":0,"aggregatedOutput":"ok"}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"th1","item":{"type":"fileChange","id":"f1","changes":[{"path":"a.kt"}]}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"th1","item":{"type":"mcpToolCall","id":"m1","tool":"github_repo","status":"completed"}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"th1","item":{"type":"dynamicToolCall","id":"d1","tool":"code_mode","status":"completed","success":true}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"th1","item":{"type":"webSearch","id":"w1","query":"drawork"}}}"""),
            "th1", cxTxt, cxRsn, cxSteps, "t2", cxErr, cxUsage, sawDelta, seenIds
        )
        assertTrue(cxTxt.toString().contains("Hi") && cxTxt.toString().contains("Done"))
        assertEquals(15, cxUsage.totalTokens)
        assertEquals(5, cxSteps.size)
        assertTrue(cxSteps.all { it.done && it.ok })

        // AutomationScheduler pure helpers
        assertEquals(12, AutomationScheduler.sha256Short("hello").length)
        val task = ScheduledTask(id = "st1", title = "Daily", kind = "agent", prompt = "hi", intervalMinutes = 60, lastRunAt = 0L)
        val now = 1_767_000_000_000L
        assertEquals(now + 3_600_000L, AutomationScheduler.computeNextTriggerAtMs(task, now))
        assertEquals(now + 1_800_000L, AutomationScheduler.computeNextTriggerAtMs(task.copy(lastRunAt = now - 1_800_000L), now))
        assertTrue(AutomationScheduler.shouldSkipDuplicateRun(now - 60_000L, 60, now))
        assertFalse(AutomationScheduler.shouldSkipDuplicateRun(0L, 60, now))
        assertTrue(AutomationScheduler.shouldNotifyWebWatch(changed = true, isFirst = false, notifyAlways = false))
        assertFalse(AutomationScheduler.shouldNotifyWebWatch(changed = false, isFirst = true, notifyAlways = false))
    }
}
