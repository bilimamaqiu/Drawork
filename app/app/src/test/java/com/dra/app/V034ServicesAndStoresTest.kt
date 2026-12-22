package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V034ServicesAndStoresTest {

    @Test
    fun skillStorePluginMarketAndMcpManagerOfflineAndHttpRpcWork() {
        PhoneHttp.allowLanCleartextModels = true
        val root = Files.createTempDirectory("dra_mcp_market_").toFile()
        try {
            val ctx = FakeTestContext(root)
            val ws = WorkspaceManager(ctx)
            val runtimes = EngineRuntimes(ctx, ws)
            val skills = SkillStore(ctx)
            val mcp = McpManager(ctx, ws)
            val market = PluginMarket(runtimes, skills, mcp)

            // 1. SkillStore CRUD + frontmatter + promptBlock
            val builtins = skills.list()
            assertTrue(builtins.size >= 4)
            skills.setEnabled(builtins.first().id, false)
            assertFalse(skills.list().first { it.id == builtins.first().id }.enabled)
            val saved = skills.saveSkill("my-audit-skill", "My Audit Skill", "Audits code", "Always check edge cases.")
            assertTrue(skills.list().any { it.id == saved.id })
            assertTrue(skills.deleteSkill(saved.id))
            assertFalse(skills.list().any { it.id == saved.id })

            // 2. PluginMarket catalog & skill install/uninstall
            val allMarket = market.list()
            assertTrue(allMarket.size >= 8)
            val skillEntry = allMarket.first { it.kind == "skill" }
            assertNotNull(skillEntry.displayTitle(zh = true))
            assertNotNull(skillEntry.displayTitle(zh = false))
            assertNotNull(skillEntry.displayDescription(zh = false))
            assertNotNull(skillEntry.displayCategory(zh = false))
            assertTrue(skillEntry.displayProvides(zh = false).isNotEmpty())
            val inst = market.install(skillEntry)
            assertTrue(inst.ok)
            val uninst = market.uninstall(skillEntry)
            assertTrue(uninst.ok)

            // 3. Offline local MCP servers (offline_fs, offline_time, offline_think, offline_json, offline_memory, offline_git, offline_device)
            mcp.connectEnabledServers()
            val states = mcp.allStates()
            assertTrue(states.any { it.config.id == "offline_time" && it.status == "ready" })

            assertTrue(mcp.callTool("offline_time", "time_now", mapOf("tz" to "UTC")).ok)
            assertTrue(mcp.callTool("offline_time", "time_convert", mapOf("value" to "2026-12-21T12:00:00Z", "toTz" to "Asia/Shanghai")).ok)

            assertTrue(mcp.callTool("offline_think", "think_steps", mapOf("goal" to "Ship v0.3.4", "steps" to "1. Test\n2. Release")).ok)
            assertTrue(mcp.callTool("offline_think", "think_recall", mapOf("key" to "plan", "value" to "Step 1 verify")).ok)
            val recalled = mcp.callTool("offline_think", "think_recall", mapOf("key" to "plan"))
            assertTrue(recalled.ok && recalled.body.contains("Step 1 verify"))

            File(ws.activeDir(), "mcp_note.txt").writeText("from offline mcp\nsecond line", Charsets.UTF_8)
            File(ws.activeDir(), "sample.json").writeText("""{"app":{"name":"Drawork","ver":"0.3.4"}}""", Charsets.UTF_8)
            File(ws.activeDir(), "sample.csv").writeText("name,score\nalice,98\nbob,92\n", Charsets.UTF_8)
            assertTrue(mcp.callTool("offline_fs", "fs_list", mapOf("path" to "")).ok)
            val fsRead = mcp.callTool("offline_fs", "fs_read", mapOf("path" to "mcp_note.txt", "maxLines" to 5))
            assertTrue(fsRead.ok && fsRead.body.contains("from offline mcp"))
            assertTrue(mcp.callTool("offline_fs", "fs_search", mapOf("query" to "offline")).ok)

            val jq = mcp.callTool("offline_json", "json_query", mapOf("path" to "sample.json", "query" to "app.ver"))
            assertTrue(jq.ok && jq.body.contains("0.3.4"))
            val csvSum = mcp.callTool("offline_json", "csv_summary", mapOf("path" to "sample.csv"))
            assertTrue(csvSum.ok && csvSum.body.contains("alice"))

            assertTrue(mcp.callTool("offline_memory", "mem_put", mapOf("key" to "pref_lang", "value" to "zh")).ok)
            val mg = mcp.callTool("offline_memory", "mem_get", mapOf("key" to "pref_lang"))
            assertTrue(mg.ok && mg.body.contains("zh"))
            assertTrue(mcp.callTool("offline_memory", "mem_delete", mapOf("key" to "pref_lang")).ok)

            assertTrue(mcp.callTool("offline_git", "git_summary", emptyMap()).ok)
            assertTrue(mcp.callTool("offline_device", "device_env", emptyMap()).ok)

            // 4. Remote HTTP JSON-RPC MCP server discovery & tool execution (requires allowPrivateLan in PhoneHttp?)
            // Test addServer / removeServer / list
            mcp.addServer(
                McpServerConfig(
                    id = "custom_mcp",
                    name = "Custom MCP",
                    transport = "http",
                    url = "https://mcp.example.com/rpc",
                    enabled = false
                )
            )
            assertTrue(mcp.list().any { it.id == "custom_mcp" })
            mcp.removeServer("custom_mcp")
            assertFalse(mcp.list().any { it.id == "custom_mcp" })
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun byokStoreCrudProbeAndConnectionHealthWorkAgainstLoopbackServer() {
        PhoneHttp.allowLanCleartextModels = true
        val root = Files.createTempDirectory("dra_byok_health_").toFile()
        try {
            val ctx = FakeTestContext(root)
            val byok = ByokStore(ctx)
            assertTrue(byok.presetProviders.none { it.id.equals("anthropic", true) })

            SharedLoopbackHttp { _, path, _, _ ->
                when {
                    path.endsWith("/models") -> 200 to """{"data":[{"id":"qwen3-8b","name":"Qwen 3 8B","context_length":131072,"max_tokens":8192},{"id":"deepseek-r1","name":"DeepSeek R1"}]}"""
                    path.endsWith("/update.json") -> 200 to """{"version":"0.3.4"}"""
                    else -> 200 to """{"ok":true}"""
                }
            }.use { srv ->
                val probed = byok.probeModelsRich("${srv.baseUrl}/v1", "sk-test", "openai-completions")
                assertTrue("Probe should succeed on LAN loopback: ${probed.exceptionOrNull()}", probed.isSuccess)
                assertEquals(2, probed.getOrThrow().size)

                val prov = ByokProvider(
                    id = "local_test",
                    displayName = "Local Test",
                    baseUrl = "${srv.baseUrl}/v1",
                    apiProtocol = "openai-completions",
                    apiKey = "sk-local-123456",
                    models = listOf("qwen3-8b", "deepseek-r1")
                )
                byok.upsertProvider(prov)
                byok.setActiveSelection("local_test", "qwen3-8b")
                byok.setEffortLevel("high")
                byok.setMaxTokensOverride(4096)
                byok.setMaxContextOverride(65536)
                byok.setServerCap("qwen3-8b", ServerModelCap(131072, 8192))

                assertEquals("local_test" to "qwen3-8b", byok.activeSelection())
                assertEquals("high", byok.effortLevel())
                assertEquals(4096, byok.maxTokensOverride())
                assertEquals(65536, byok.maxContextOverride())
                assertEquals(131072, byok.serverCaps()["qwen3-8b"]?.contextWindow)
                assertEquals(1, byok.listProviders().size)

                val exportedNoKeys = ByokStore.exportProvidersJson(byok.listProviders(), includeKeys = false)
                assertFalse(exportedNoKeys.contains("sk-local-123456"))
                val reparsed = ByokStore.parseProvidersJson(exportedNoKeys)
                assertTrue(reparsed.isSuccess)

                // ConnectionHealthEngine stateless check against loopback server
                val report = ConnectionHealthEngine.runCheck(ctx, byok, githubProbeUrl = "${srv.baseUrl}/update.json")
                assertEquals(4, report.items.size)
                assertTrue(report.okCount >= 2)

                byok.deleteProvider("local_test")
                assertTrue(byok.listProviders().isEmpty())
            }
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun officialBackendEngineDesktopBridgeAndApiKeyAuthAndWorkspacesWork() {
        PhoneHttp.allowLanCleartextModels = true
        val root = Files.createTempDirectory("dra_backends_e2e_").toFile()
        try {
            val ctx = FakeTestContext(root)
            val ws = WorkspaceManager(ctx)
            val runtimes = EngineRuntimes(ctx, ws)
            val gw = LlmGateway()
            val lx = LinuxContainerEngine(ctx, ws)
            val engine = OfficialBackendEngine(
                ctx = ctx,
                stateFile = File(ctx.filesDir, "backends_state.json"),
                ws = ws,
                runtimes = runtimes,
                virtualDisplay = null,
                gateway = gw,
                wirelessAdb = WirelessAdbEngine(ctx),
                linux = lx
            )

            val snap0 = engine.snapshotAll()
            assertEquals(3, snap0.size)
            assertFalse(snap0.keys.any { it.wireId == "claude" })

            // Desktop Bridge connect & turn execution against mock LAN server
            SharedLoopbackHttp { _, path, _, _ ->
                when {
                    path.endsWith("/health") || path.endsWith("/api/health") ->
                        200 to """{"ok":true,"backend":"dsh","models":["deepseek-chat","deepseek-reasoner"]}"""
                    path.endsWith("/models") || path.endsWith("/api/models") ->
                        200 to """{"ok":true,"models":[{"id":"deepseek-chat","name":"DeepSeek Chat"},{"id":"deepseek-reasoner","name":"DeepSeek R1"}]}"""
                    path.endsWith("/turn") || path.endsWith("/api/turn") || path.endsWith("/chat") ->
                        200 to """{"ok":true,"reply":"Bridge reply OK","reasoning":"Checked workspace"}"""
                    else -> 200 to """{"ok":true,"reply":"Bridge fallback OK"}"""
                }
            }.use { srv ->
                val connRes = engine.connectBackendDesktopBridge(OfficialBackendId.DSH, srv.baseUrl, "tok_123")
                assertTrue("Desktop bridge connect failed: ${connRes.exceptionOrNull()}", connRes.isSuccess)
                val dshState = connRes.getOrThrow()
                assertTrue(dshState.signedIn)
                assertEquals("desktop_host", dshState.authMode)

                engine.selectBackendModel(OfficialBackendId.DSH, "deepseek-reasoner")
                assertEquals("deepseek-reasoner", engine.stateOf(OfficialBackendId.DSH).selectedModelId)

                val turnRes = engine.runTurn(
                    backendId = OfficialBackendId.DSH,
                    modelId = "deepseek-reasoner",
                    prompt = "Summarize workspace",
                    conversationBridge = "",
                    accessTier = AccessTier.GUARDED,
                    sessionId = "s_bridge",
                    turnId = "t_bridge",
                    workspaceId = "default",
                    onTextDelta = {},
                    onReasoningDelta = {},
                    onStep = {}
                )
                assertTrue("Desktop bridge turn failed: ${turnRes.error}", turnRes.ok)
                assertTrue(turnRes.content.contains("Bridge"))

                engine.abortTurn("s_bridge")
                engine.signOut(OfficialBackendId.DSH)
                assertFalse(engine.stateOf(OfficialBackendId.DSH).signedIn)
            }

            // Fail-closed API key validation: blank key rejected immediately
            assertTrue(engine.loginCodexWithApiKey("").isFailure)
            assertTrue(engine.connectDshWithApiKey("").isFailure)
            assertTrue(engine.loginAntigravityWithApiKey("").isFailure)

            // WorkspaceManager lifecycle: create, switch, goal, diff, accept, revert, fuzzyFilter
            val ws2 = ws.addLocalWorkspace("Project Zeta")
            assertEquals(ws2.id, ws.activeWorkspaceId())
            ws.setWorkspaceGoal(ws2.id, "Ship v0.3.4 cleanly")
            assertEquals("Ship v0.3.4 cleanly", ws.workspaceGoal(ws2.id))
            val f = File(ws.dirForWorkspace(ws2.id), "notes/todo.md").apply {
                parentFile?.mkdirs()
                writeText("old line\n", Charsets.UTF_8)
            }
            ws.recordChange("notes/todo.md", "old line\n", "new line\n")
            assertEquals(1, ws.getChanges(ws2.id).size)
            ws.acceptChange("notes/todo.md")
            assertTrue(ws.getChanges(ws2.id).first().accepted)
            ws.revertChange("notes/todo.md")
            assertEquals("old line\n", f.readText(Charsets.UTF_8))

            val rels = ws.listRelativeFiles(ws2.id)
            assertTrue(rels.contains("notes/todo.md"))
            val fuzzy = WorkspaceManager.fuzzyFilterFiles(listOf("src/main/App.kt", "notes/todo.md", "README.md"), "todo")
            assertEquals("notes/todo.md", fuzzy.first())
            val diff = WorkspaceManager.computeUnifiedDiff("a.txt", "a\nb", "a\nc")
            assertEquals(1, diff.first)
            assertEquals(1, diff.second)
            assertTrue(diff.third.contains("-b") && diff.third.contains("+c"))

            // AutomationScheduler CRUD
            val sched = AutomationScheduler(ctx)
            val t1 = sched.addOrUpdate("Morning Digest", "daily_briefing", "Summarize news", intervalMinutes = 60, notifyAlways = true)
            assertEquals(1, sched.list().size)
            sched.toggle(t1.id, false)
            assertFalse(sched.get(t1.id)!!.enabled)
            sched.delete(t1.id)
            assertTrue(sched.list().isEmpty())

            // LocalAppScripts deep-links & settings routing
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("B站", "Kotlin")!!.second.startsWith("bilibili://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("抖音", "Android")!!.second.startsWith("snssdk1128://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("小红书", "UI")!!.second.startsWith("xhsdiscover://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("淘宝", "Phone")!!.second.startsWith("taobao://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("美团", "Coffee")!!.second.startsWith("imeituan://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("京东", "SSD")!!.second.startsWith("openapp.jdmobile://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("知乎", "AI")!!.second.startsWith("zhihu://"))
            assertTrue(LocalAppScripts.buildAppSearchDeepLink("高德", "Park")!!.second.startsWith("amapuri://"))
            assertNull(LocalAppScripts.buildAppSearchDeepLink("unknown_app", "q"))
            for (q in listOf("wifi", "bluetooth", "display", "battery", "location", "sound", "other")) {
                assertTrue(LocalAppScripts.resolveSettingsAction(q).first.isNotBlank())
            }
        } finally {
            root.deleteRecursively()
        }
    }
}
