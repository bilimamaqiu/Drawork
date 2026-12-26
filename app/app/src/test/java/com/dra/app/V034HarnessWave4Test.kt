package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

class V034HarnessWave4Test {

    // ── 1. PhoneControlEngine computer_control / browser_control / settings ───
    @Test
    fun phoneControlComputerBrowserAndFreeformPathsExecuteCleanly() {
        val dir = Files.createTempDirectory("dra_pce_w4_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val pce = PhoneControlEngine(ctx)

            // Computer control router across all actions (degrades cleanly when Accessibility is inactive)
            for (act in listOf("tap", "long_press", "scroll", "type", "back", "home", "recents", "dump_ui", "clip", "setclip", "apps", "location", "gps", "unknown_act")) {
                val res = pce.executeComputerControl(mapOf("action" to act, "detail" to "demo"))
                assertNotNull(res.step)
            }
            // Browser control: MiniBrowserActivity fallback (freeform & full), external, missing URL, headless DOM ops
            assertFalse(pce.executeBrowserControl(mapOf("action" to "open")).ok)
            assertTrue(pce.executeBrowserControl(mapOf("action" to "open", "url" to "example.com", "window" to "freeform")).ok)
            assertTrue(pce.executeBrowserControl(mapOf("action" to "open", "url" to "https://example.org", "window" to "full")).ok)
            assertTrue(pce.executeBrowserControl(mapOf("action" to "open", "url" to "https://example.org", "external" to true)).ok)
            for (domAct in listOf("click", "type", "eval", "extract", "scroll", "back", "bogus")) {
                val r = pce.executeBrowserControl(mapOf("action" to domAct, "selector" to "#q", "text" to "hi"))
                assertNotNull(r.step)
            }
            // Settings & freeform helper
            pce.openAllFilesAccessSettings()
            pce.openOverlaySettings()
            pce.openAutoStartSettings()
            pce.openBatteryOptimizationSettings()
            val (launched, _) = pce.launchIntentInFreeform(android.content.Intent("android.intent.action.VIEW"), "com.demo", "Demo")
            assertTrue(launched)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 2. LinuxContainer + OfficialBackendEngine deep recovery & subprocesses ─
    @Test
    fun linuxContainerWrappersSubprocessLifecycleAndBackendRecoveryWork() {
        val dir = Files.createTempDirectory("dra_lx_obe_w4_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)
            val vd = PhoneUseVirtualDisplayEngine(ctx)
            val lx = LinuxContainerEngine(ctx, ws).apply { abiOverrideForTest = true }

            // Start interactive / background before rootfs ready fails closed
            assertTrue(lx.startInteractiveSession(onChunk = {}, onExit = {}).isFailure)
            assertTrue(lx.startIsolatedBackgroundProcess(OfficialBackendId.CODEX, "auth", "echo hi").isFailure)

            // Provision dummy >1MB libcodex_cli.so & libagy_cli.so -> linkPackagedFullBackendsIntoLinux creates wrappers
            File(ctx.nativeLibsDir, "libproot.so").writeBytes(ByteArray(64))
            File(ctx.nativeLibsDir, "libproot_loader.so").writeBytes(ByteArray(64))
            File(ctx.nativeLibsDir, "libproot_talloc.so").writeBytes(ByteArray(64))
            File(ctx.nativeLibsDir, "libcodex_cli.so").writeBytes(ByteArray(1_100_000))
            File(ctx.nativeLibsDir, "libagy_cli.so").writeBytes(ByteArray(1_100_000))
            File(lx.rootfsDir, "usr/bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(lx.rootfsDir, "usr/local/bin/node").apply { parentFile?.mkdirs(); writeBytes(ByteArray(10_500_000)) }
            File(lx.rootfsDir, "usr/local/bin/dsh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(lx.rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js").apply { parentFile?.mkdirs(); writeText("1") }
            File(ctx.filesDir, "linux_container/.debian_ready_v2").writeText("""{"schema":2}""")

            lx.linkPackagedFullBackendsIntoLinux()
            assertTrue(File(lx.rootfsDir, "usr/local/bin/codex").isFile)
            assertTrue(File(lx.rootfsDir, "usr/local/bin/agy").isFile)
            assertTrue(lx.installNodeIntoLinux())
            assertTrue(lx.unpackBundledDshCliIntoLinux())
            assertTrue(lx.installBackendInLinux(OfficialBackendId.DRAWORK).isSuccess)

            // Non-arm64 installBackendInLinux fails closed
            lx.abiOverrideForTest = false
            assertTrue(lx.installBackendInLinux(OfficialBackendId.CODEX).isFailure)
            lx.abiOverrideForTest = true

            // Real JVM subprocess lifecycle for BackgroundBackendProcess & LinuxInteractiveSession
            val procCmd = if (System.getProperty("os.name").lowercase().contains("win")) {
                listOf("cmd", "/c", "echo", "alive")
            } else {
                listOf("sh", "-c", "echo alive")
            }
            val p1 = ProcessBuilder(procCmd).start()
            val bg = BackgroundBackendProcess(p1, OfficialBackendId.DSH, "daemon", "/home/dsh", 17391)
            bg.touch()
            bg.sendLine("ping")
            bg.close()
            assertFalse(bg.isAlive)

            val p2 = ProcessBuilder(procCmd).start()
            val tty = LinuxInteractiveSession(p2, "Debian", OfficialBackendId.CODEX)
            tty.writeInput("ls")
            tty.sendLine("pwd")
            tty.sendCtrlC()
            tty.sendCtrlD()
            tty.close()
            assertFalse(tty.isAlive)

            // OfficialBackendEngine: corrupt primary state file recovers from .bak + cleans legacy auth fields
            val stateFile = File(ctx.filesDir, "backends_state.json")
            val bakFile = File(ctx.filesDir, "backends_state.json.bak")
            stateFile.writeText("{corrupt json!!!", Charsets.UTF_8)
            bakFile.writeText(
                JsonCodec.write(
                    mapOf(
                        "codex" to mapOf(
                            "installed" to true,
                            "signedIn" to true,
                            "authMode" to "account",
                            "accountLabel" to "Recovered User",
                            "selectedModelId" to "gpt-5.4",
                            "deviceAuthUrl" to "https://stale.example/device",
                            "deviceAuthCode" to "OLD-1234"
                        )
                    )
                ),
                Charsets.UTF_8
            )
            val engine = OfficialBackendEngine(ctx, ws, rt, vd, LlmGateway(), null, lx)
            assertEquals("Recovered User", engine.stateOf(OfficialBackendId.CODEX).accountLabel)

            // Refresh Codex with models_cache.json + Refresh DSH + Refresh AGY
            val codexCache = File(lx.hostBackendHome(OfficialBackendId.CODEX), ".codex/models_cache.json").apply { parentFile?.mkdirs() }
            codexCache.writeText("""{"models":[{"slug":"gpt-5.4","display_name":"GPT-5.4","context_window":400000}]}""", Charsets.UTF_8)
            val dshCred = File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/.credentials.yaml").apply { parentFile?.mkdirs() }
            dshCred.writeText("auth_token: fallback_dsh_token_9876543210\n", Charsets.UTF_8)
            assertEquals("fallback_dsh_token_9876543210", OfficialBackendAuth.extractDshAccountTokenFromIsolatedHome(engine))

            // Start headless auth fails cleanly when non-arm64
            lx.abiOverrideForTest = false
            assertTrue(engine.startHeadlessAuth(OfficialBackendId.CODEX).isFailure)
            lx.abiOverrideForTest = true

            // Signed-in Codex / DSH / AGY turn paths with immediate cancellation
            for (bid in listOf(OfficialBackendId.CODEX, OfficialBackendId.DSH, OfficialBackendId.ANTIGRAVITY)) {
                engine.updateState(bid) { it.copy(installed = true, signedIn = true, authMode = "account", selectedModelId = "m1") }
                engine.abortTurn("s_c_$bid")
                val tr = engine.runTurn(
                    backendId = bid,
                    modelId = "m1",
                    prompt = "Run check",
                    conversationBridge = "bridge",
                    accessTier = AccessTier.GUARDED,
                    sessionId = "s_c_$bid",
                    turnId = "t1",
                    onTextDelta = {},
                    onReasoningDelta = {},
                    onStep = {}
                )
                assertFalse(tr.ok)
                engine.clearAbort("s_c_$bid")
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 3. ByokStore + ModelCap + PhoneHttp + AppUpdateEngine ─────────────────
    @Test
    fun byokStoreModelCapPhoneHttpAndAppUpdateEngineCoverAllBranches() {
        val dir = Files.createTempDirectory("dra_core_w4_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)

            // ByokStore full CRUD & helpers
            val byok = ByokStore(ctx)
            val custom = ByokProvider(
                id = "local_vllm",
                displayName = "Local vLLM",
                baseUrl = "http://127.0.0.1:8000/v1",
                apiKey = "sk-local-1",
                apiProtocol = "openai-completions",
                models = listOf("qwen3-8b", "deepseek-r1")
            )
            byok.upsertProvider(custom)
            assertTrue(byok.listProviders().any { it.id == "local_vllm" })
            byok.setActiveSelection("local_vllm", "qwen3-8b")
            assertEquals("local_vllm" to "qwen3-8b", byok.activeSelection())
            byok.setEffortLevel("high")
            assertEquals("high", byok.effortLevel())
            byok.setMaxTokensOverride(4096)
            assertEquals(4096, byok.maxTokensOverride())
            byok.setMaxContextOverride(131072)
            assertEquals(131072, byok.maxContextOverride())
            byok.setServerCap("qwen3-8b", ServerModelCap(contextWindow = 131072, maxTokens = 8192))
            assertEquals(131072, byok.serverCaps()["qwen3-8b"]?.contextWindow)
            byok.setServerCap("qwen3-8b", null)
            assertNull(byok.serverCaps()["qwen3-8b"])
            assertEquals("https://api.example.com/v1", ByokStore.normBase("https://api.example.com/v1/chat/completions"))
            assertEquals("anthropic-messages", ByokStore.normalizeProtocol("messages"))
            assertEquals("openai-responses", ByokStore.normalizeProtocol("responses"))
            assertEquals("openai-completions", ByokStore.normalizeProtocol("openai"))
            assertEquals("myprov", ByokStore.sanitizeProviderId("My Prov!!"))
            assertTrue(ByokStore.parseProvidersJson("""[{"id":"p1","name":"P1","baseUrl":"https://api.openai.com/v1","models":["gpt-5.4"]}]""").isSuccess)
            assertTrue(ByokStore.parseProvidersJson("not json").isFailure)
            byok.deleteProvider("local_vllm")
            assertFalse(byok.listProviders().any { it.id == "local_vllm" })

            // ModelCap helpers
            assertEquals(131_072, ModelCap.parseCapacity("128k"))
            assertEquals(1_048_576, ModelCap.parseCapacity("1M"))
            assertEquals(8192, ModelCap.parseCapacity("8192"))
            assertTrue(ModelCap.capPretty(131_072).contains("K"))
            assertTrue(ModelCap.capPretty(1_048_576).contains("M"))
            assertTrue(ModelCap.computeGenTps(200, 2000L) > 50.0)
            assertTrue(ModelCap.formatTok(1_500_000).contains("M"))
            assertTrue(ModelCap.formatTok(12_500).contains("K"))
            assertTrue(ModelCap.ratePretty(1.5).contains("1.5"))
            assertTrue(ModelCap.inferVisionSupport("gpt-4o"))
            assertTrue(ModelCap.inferVisionSupport("gemini-2.5-pro"))
            assertFalse(ModelCap.inferVisionSupport("deepseek-reasoner"))
            val multiContent = listOf(
                mapOf("type" to "text", "text" to "Look at this"),
                mapOf("type" to "image_url", "image_url" to mapOf("url" to "data:image/png;base64,iVBORw0KGgo="))
            )
            assertTrue(ModelCap.extractPlainTextContent(multiContent).contains("Look at this"))
            assertTrue(ModelCap.hasImageContent(listOf(mapOf("role" to "user", "content" to multiContent))))
            assertTrue((ModelCap.toAnthropicContent(multiContent) as List<*>).size == 2)
            assertTrue((ModelCap.toResponsesContent(multiContent, "user") as List<*>).size == 2)

            // PhoneHttp live loopback & routing helpers
            PhoneHttp.bindContext(ctx)
            PhoneHttp.invalidateProxyCache()
            PhoneHttp.isVpnActive()
            PhoneHttp.detectedProxyLabel()
            PhoneHttp.resolveProxyEnvMap()
            PhoneHttp.hasOverseasRouting()
            assertFalse(PhoneHttp.isOverseasUrl("https://api.deepseek.com/v1"))
            assertTrue(PhoneHttp.isOverseasUrl("https://api.openai.com/v1"))
            SharedLoopbackHttp { method, path, _, body ->
                when (path) {
                    "/echo" -> 200 to """{"method":"$method","len":${body.length}}"""
                    "/err" -> 503 to """{"error":"busy"}"""
                    else -> 404 to """{"error":"nf"}"""
                }
            }.use { srv ->
                val r1 = PhoneHttp.call("${srv.baseUrl}/echo", method = "POST", body = "hello".toByteArray(), allowPrivateLan = true, cancelTag = "tag::1")
                assertTrue(r1.ok && r1.text.contains("POST"))
                assertTrue(r1.header("content-type").contains("json"))
                assertEquals(Charsets.UTF_8, r1.charsetOf())
                val r2 = PhoneHttp.call("${srv.baseUrl}/err", allowPrivateLan = true)
                assertFalse(r2.ok)
                assertEquals(503, r2.code)
                val probed = byok.probeModels("${srv.baseUrl}/echo", "sk-1")
                assertNotNull(probed)
            }
            PhoneHttp.cancelTagPrefix("tag::")
            PhoneHttp.cancelTag("tag::1")
            PhoneHttp.cancelAll()

            // AppUpdateEngine pure parsers & selectors
            assertTrue(AppUpdateEngine.bundledFallbackReleases().isNotEmpty())
            val biNotes = "## 中文\n修复了崩溃。\n## English\nFixed crash."
            assertTrue(AppUpdateEngine.extractLocalizedNotes(biNotes, zh = true).contains("修复"))
            assertTrue(AppUpdateEngine.extractLocalizedNotes(biNotes, zh = false).contains("Fixed"))
            assertTrue(AppUpdateEngine.compareSemver("0.3.4", "0.3.3") > 0)
            assertEquals(0, AppUpdateEngine.compareSemver("v0.3.4", "0.3.4"))
            assertEquals(listOf(0, 3, 4), AppUpdateEngine.parseSemverParts("v0.3.4-beta"))
            val assetInfos = listOf(
                ReleaseAssetInfo("drawork-lite-arm64-v8a-0.3.4.apk", "https://github.com/a/lite-arm64.apk", 50_000_000L),
                ReleaseAssetInfo("drawork-full-arm64-v8a-0.3.4.apk", "https://github.com/a/full-arm64.apk", 250_000_000L),
                ReleaseAssetInfo("drawork-lite-universal-0.3.4.apk", "https://github.com/a/uni.apk", 70_000_000L)
            )
            val chosen = AppUpdateEngine.selectPreferredApkAsset(assetInfos, abi = "arm64-v8a")
            assertTrue(chosen?.name?.contains("arm64") == true)
            val sums = AppUpdateEngine.parseSha256Sums("a".repeat(64) + "  drawork-lite-arm64-v8a-0.3.4.apk\n")
            assertEquals("a".repeat(64), sums["drawork-lite-arm64-v8a-0.3.4.apk"])
            val assets = listOf(
                mapOf("name" to "drawork-lite-arm64-v8a-0.3.4.apk", "browser_download_url" to "https://github.com/a/lite-arm64.apk", "size" to 50_000_000L)
            )
            val relJson = JsonCodec.write(
                listOf(
                    mapOf(
                        "tag_name" to "v0.3.4",
                        "name" to "Drawork v0.3.4",
                        "published_at" to "2026-12-21T00:00:00Z",
                        "html_url" to "https://github.com/bilimamaqiu/Drawork/releases/tag/v0.3.4",
                        "body" to biNotes,
                        "assets" to assets
                    )
                )
            )
            val parsedRel = AppUpdateEngine.parseReleasesJson(relJson, currentVersion = "0.3.3", abi = "arm64-v8a")
            assertTrue(parsedRel.hasUpdate)
            assertEquals("0.3.4", parsedRel.latestRelease?.version)

            val updManifest = JsonCodec.write(
                mapOf(
                    "version" to "0.3.5",
                    "tag" to "v0.3.5",
                    "page" to "https://github.com/bilimamaqiu/Drawork/releases/tag/v0.3.5",
                    "notesZh" to "新特性",
                    "notesEn" to "New features",
                    "assets" to mapOf(
                        "arm64-v8a" to mapOf(
                            "name" to "Drawork-0.3.5-lite-arm64-stable.apk",
                            "sha256" to "b".repeat(64),
                            "size" to 52_000_000L
                        )
                    )
                )
            )
            val parsedUpd = AppUpdateEngine.parseUpdateJsonManifest(updManifest, currentVersion = "0.3.4", abi = "arm64-v8a")
            assertNotNull(parsedUpd)
            assertTrue(parsedUpd.hasUpdate)
            assertEquals("https://github.com/bilimamaqiu/Drawork/releases/tag/v0.3.5", parsedUpd.latestRelease?.htmlUrl)
            assertEquals("Drawork-0.3.5-lite-arm64-stable.apk", parsedUpd.preferredAsset?.name)
            assertEquals("b".repeat(64), parsedUpd.preferredSha256)
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    // ── 4. GlobalKernelConfig + SubagentTemplates + MemoryStore + SkillSdk + Git ─
    @Test
    fun kernelConfigMemoryStoreSkillSdkAndGitOperationsWorkEndToEnd() {
        val dir = Files.createTempDirectory("dra_kmem_w4_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val fs = EngineFs(ws)
            val rt = EngineRuntimes(ctx, ws)

            // GlobalKernelConfig & context compaction / distillation
            val kcfg = GlobalKernelConfig(ctx)
            for (st in listOf("concise", "balanced", "detailed", "executive", "weird")) {
                kcfg.setReplyStylePreset(st)
                assertTrue(kcfg.buildKernelPromptBlock("zh", isSubagent = false).isNotBlank())
                assertTrue(kcfg.buildKernelPromptBlock("en", isSubagent = true).isNotBlank())
            }
            kcfg.setConciseActionFirst(true)
            kcfg.setCustomGlobalDirective("Always verify outputs before finishing.")
            assertTrue(kcfg.buildKernelPromptBlock("en").contains("Always verify outputs"))

            val ledger = ContextCompactor.buildSessionFactLedger(
                messages = listOf(
                    com.dra.app.data.local.ChatMessage(id = "u1", role = "user", content = "Release Drawork v0.3.4 with 60% coverage"),
                    com.dra.app.data.local.ChatMessage(id = "a1", role = "assistant", content = "Updated LICENSE and passed 140 tests.")
                ),
                fileChanges = listOf(TrackedFileChange("LICENSE", "M", 10, 2, "", "a", "b")),
                todos = listOf(SessionTodo("t1", "Run CI", "done")),
                subagents = listOf(SubagentRecord("sub1", "Auditor", "Check diff", "done", "All green"))
            )
            assertTrue(ledger.contains("LICENSE"))
            val rawHist = (1..16).map { i ->
                mutableMapOf<String, Any?>("role" to if (i % 2 == 1) "user" else "assistant", "content" to "Msg $i " + "x".repeat(120))
            }
            val compacted = ContextCompactor.compactHistoryMessages(rawHist, maxCharsBudget = 400, keepRecentCount = 4)
            assertTrue(compacted.size < rawHist.size)
            val toolHist = mutableListOf<Map<String, Any?>>(
                mapOf("role" to "user", "content" to "Check"),
                mapOf("role" to "tool", "tool_call_id" to "t1", "content" to "A".repeat(4000)),
                mapOf("role" to "tool", "tool_call_id" to "t2", "content" to "B".repeat(4000)),
                mapOf("role" to "tool", "tool_call_id" to "t3", "content" to "C".repeat(4000)),
                mapOf("role" to "assistant", "content" to "Done")
            )
            ContextCompactor.pruneStaleToolMessagesInPlace(toolHist, keepLastToolMessages = 1)
            assertTrue(toolHist[1]["content"].toString().length < 4000)

            val mem = MemoryStore(ctx)
            MemoryAutoDistiller.distillTurn(
                memory = mem,
                userText = "请记住我以后都偏好使用 Kotlin 编写 Android 测试代码",
                assistantReply = "好的，后续将优先用 Kotlin。",
                changedFiles = listOf("README.md"),
                workspaceName = "workshop",
                workspaceId = "ws_1",
                sessionId = "s_1"
            )
            val profileBlock = MemoryAutoDistiller.buildCrossSessionProfileBlock(mem, workspaceId = "ws_1")
            assertNotNull(profileBlock)

            // SubagentTemplateStore
            val templates = SubagentTemplateStore(ctx)
            assertTrue(templates.list().isNotEmpty())
            assertTrue(templates.list().first().displayName(true).isNotBlank())
            assertTrue(templates.list().first().displayName(false).isNotBlank())
            assertTrue(templates.list().first().displayRole(false).isNotBlank())
            assertTrue(templates.list().first().displayPrompt(false).isNotBlank())
            val customTpl = templates.addCustom("QA Auditor", "Quality Lead", "Check every diff line.")
            assertTrue(templates.list().any { it.id == customTpl.id })
            templates.deleteCustom(customTpl.id)
            assertFalse(templates.list().any { it.id == customTpl.id })

            // MemoryStore BM25, graph edges, pin, KB ingest, delete
            val m1 = mem.saveMemory("Kotlin Style", "Prefer immutable data classes and coroutines", tags = listOf("kotlin", "android"), workspaceId = "ws_1")
            val m2 = mem.saveMemory("Gradle Build", "See [[Kotlin Style]] for kotlin dsl and jacoco coverage", tags = listOf("kotlin", "android"), workspaceId = "ws_1")
            assertTrue(mem.togglePin(m1.id))
            mem.graphEdges()
            val hits = mem.searchBm25("kotlin coroutines", limit = 5, workspaceId = "ws_1")
            assertTrue(hits.isNotEmpty())
            val kb = mem.ingestDocument("spec.md", "Drawork v0.3.4 local agent specification\nNo Claude clause.", workspaceId = "ws_1")
            assertTrue(mem.allKbDocs().any { it.id == kb.id })
            assertTrue(mem.deleteMemory(m2.id))
            assertTrue(MemoryStore.tokenize("Drawork 手机端 v0.3.4").isNotEmpty())
            mem.clearAll()
            assertTrue(mem.all().isEmpty())

            // SkillSdkEngine sample zip install -> enable -> prompt -> schemas -> execute -> delete
            val sdk = SkillSdkEngine(ctx)
            val sampleZip = sdk.buildSampleSdkZip("word-freq-pro")
            val instRes = sdk.installFromZipBytes(sampleZip, requireReviewPrompt = false)
            assertTrue("Sample SDK zip should install: ${instRes.exceptionOrNull()}", instRes.isSuccess)
            val pkg = instRes.getOrThrow()
            assertTrue(pkg.displayName(true).isNotBlank())
            assertTrue(pkg.displayDescription(false).isNotBlank())
            sdk.setPackageEnabled(pkg.manifest.id, enabled = true, reviewed = true)
            assertTrue(sdk.activePromptSection("en").contains("word-freq-pro"))
            val schemas = sdk.activeToolSchemas()
            assertTrue(schemas.isNotEmpty())
            val toolName = pkg.manifest.tools.first().fullToolName(pkg.manifest.id)
            assertNotNull(sdk.findTool(toolName))
            val execOut = sdk.executeSkillTool(toolName, mapOf("text" to "drawork drawork android"), rt, "en")
            assertNotNull(execOut.body)
            assertTrue(sdk.deletePackage(pkg.manifest.id))

            // EngineFs edit/read/table/search edge cases + EngineGitShell parseShellTokens & git ops
            File(ws.activeDir(), "data.csv").writeText("name,val\nalpha,10\nbeta,20\n", Charsets.UTF_8)
            assertTrue(fs.readTable(mapOf("path" to "data.csv")).body.contains("alpha"))
            assertTrue(fs.readFile(mapOf("path" to "data.csv", "start_line" to 1, "end_line" to 2)).ok)
            assertFalse(fs.readFile(mapOf("path" to "missing.txt")).ok)
            assertFalse(fs.editFile(mapOf("path" to "data.csv", "old_str" to "nonexistent", "new_str" to "x")).ok)
            assertTrue(fs.editFile(mapOf("path" to "data.csv", "old_str" to "alpha", "new_str" to "ALPHA")).ok)

            val toks = EngineRuntimes.parseShellTokens("""echo "hello world" 'single' tail""")
            assertEquals(4, toks.size)
            assertTrue(EngineRuntimes.initGitRepo(ws.activeDir()).ok)
            assertTrue(EngineRuntimes.commitGitRepo(ws.activeDir(), "Commit 1").ok)
            assertTrue(EngineRuntimes.executeGitOp(ws.activeDir(), "git_status", emptyMap()).ok)
            assertTrue(EngineRuntimes.executeGitOp(ws.activeDir(), "git_log", emptyMap()).ok)
            assertTrue(EngineRuntimes.executeGitOp(ws.activeDir(), "git_diff", emptyMap()).ok)
            assertFalse(EngineRuntimes.executeGitOp(ws.activeDir(), "git_unknown_sub", emptyMap()).ok)
            assertTrue(rt.jobListTool("main").ok)
            assertFalse(rt.jobOutputTool(mapOf("id" to "missing"), "main").ok)
            assertFalse(rt.jobKillTool(mapOf("id" to "missing"), "main").ok)
            rt.pythonAvailableShallow()
            rt.nodeAvailableShallow()
            rt.is64Bit()
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 5. AgentLoop Wave 4: Dispatch ALL remaining tools through AgentHarness ─
    @Test
    fun agentLoopDispatchesRemainingToolsAndSubagentMessagingCleanly() {
        val dir = Files.createTempDirectory("dra_loop_w4_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val fs = EngineFs(ws)
            val net = EngineNet(ws, fs, { "" })
            val rt = EngineRuntimes(ctx, ws)
            val mem = MemoryStore(ctx)
            val skills = SkillStore(ctx)
            val mcp = McpManager(ctx, ws)
            val market = PluginMarket(rt, skills, mcp)
            val gw = LlmGateway()
            val pce = PhoneControlEngine(ctx)
            val sched = AutomationScheduler(ctx)
            val kcfg = GlobalKernelConfig(ctx)
            val tasks = KernelTaskStore(ctx)
            val artifacts = WorkspaceArtifactEngine(ctx)
            val skillSdk = SkillSdkEngine(ctx)
            val budget = BudgetLedgerStore(ctx)
            val harness = AgentHarness(
                ws = ws,
                fs = fs,
                net = net,
                runtimes = rt,
                memory = mem,
                skills = skills,
                mcp = mcp,
                market = market,
                gateway = gw,
                phoneControl = pce,
                scheduler = sched,
                globalKernel = kcfg,
                appCtx = ctx,
                tasks = tasks,
                artifacts = artifacts,
                skillSdk = skillSdk,
                budget = budget
            )

            File(ws.activeDir(), "metrics.csv").writeText("k,v\npass,140\n", Charsets.UTF_8)
            val savedMem = mem.saveMemory("Temp Mem", "Delete me later")

            fun sseBatch(calls: List<Pair<String, Map<String, Any?>>>): String {
                val sb = StringBuilder()
                calls.forEachIndexed { idx, (name, args) ->
                    val tc = mapOf(
                        "index" to idx,
                        "id" to "w4_${idx}_${System.nanoTime()}",
                        "type" to "function",
                        "function" to mapOf("name" to name, "arguments" to JsonCodec.write(args))
                    )
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc))))))).append("\n\n")
                }
                sb.append("data: ").append(
                    JsonCodec.write(
                        mapOf(
                            "choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls")),
                            "usage" to mapOf("prompt_tokens" to 100, "completion_tokens" to 30, "total_tokens" to 130)
                        )
                    )
                ).append("\n\ndata: [DONE]\n\n")
                return sb.toString()
            }

            fun sseDone(text: String): String =
                "data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("content" to text))))) + "\n\n" +
                    "data: " + JsonCodec.write(
                    mapOf(
                        "choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "stop")),
                        "usage" to mapOf("prompt_tokens" to 80, "completion_tokens" to 20, "total_tokens" to 100)
                    )
                ) + "\n\ndata: [DONE]\n\n"

            val round = AtomicInteger(0)
            SharedLoopbackHttp { _, _, _, body ->
                if (body.contains("focused subagent")) {
                    return@SharedLoopbackHttp 200 to sseDone("Subagent wave 4 reply.")
                }
                when (round.getAndIncrement()) {
                    0 -> 200 to sseBatch(
                        listOf(
                            "shell" to mapOf("cmd" to "echo wave4_shell"),
                            "now" to emptyMap(),
                            "read_table" to mapOf("path" to "metrics.csv"),
                            "memory_list" to emptyMap(),
                            "memory_get" to mapOf("query" to "Temp Mem"),
                            "memory_delete" to mapOf("id" to savedMem.id),
                            "score_options" to mapOf("topic" to "Release v0.3.4"),
                            "expert_panel" to mapOf("topic" to "Security Review"),
                            "schedule_task" to mapOf("title" to "Nightly Check", "kind" to "custom", "prompt" to "Check status", "interval_minutes" to 60),
                            "list_scheduled_tasks" to emptyMap()
                        )
                    )
                    1 -> 200 to sseBatch(
                        listOf(
                            "diff" to emptyMap(),
                            "git_diff" to emptyMap(),
                            "git_log" to emptyMap(),
                            "git_commit" to mapOf("message" to "Wave 4 commit"),
                            "browser_control" to mapOf("action" to "open", "url" to "https://example.com"),
                            "computer_control" to mapOf("action" to "dump_ui"),
                            "subagent_start" to mapOf("role" to "Verifier", "prompt" to "Verify metrics.csv"),
                            "subagent_list" to emptyMap(),
                            "job_output" to mapOf("id" to "none"),
                            "job_kill" to mapOf("id" to "none"),
                            "fs_list" to mapOf("path" to "")
                        )
                    )
                    else -> 200 to sseDone("All Wave 4 tools executed.")
                }
            }.use { srv ->
                val ep = LlmEndpointConfig(
                    url = "${srv.baseUrl}/v1/chat/completions",
                    apiKeyOrBearer = "sk-test",
                    protocol = "openai-completions",
                    modelId = "qwen3-8b",
                    effort = "medium",
                    maxTokens = 1024,
                    deviceId = "test"
                )
                val cb = object : HarnessCallbacks {
                    override fun currentTier(): String = AccessTier.FREE
                    override fun isDesktopPaired(): Boolean = false
                    override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "unpaired", "unpaired")
                    override fun requestApproval(req: PendingApproval): ApprovalOutcome = ApprovalOutcome.ALLOW_ONCE
                    override fun askUserQuestion(question: String): String = "Proceed"
                    override fun onTodosUpdated(todos: List<SessionTodo>) {}
                    override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                    override fun onProcessStep(step: ProcessStep) {}
                    override fun onStreamDelta(textChunk: String) {}
                    override fun onReasoningDelta(reasonChunk: String) {}
                    override fun onWorkspaceFileWritten(path: String) {}
                }
                val res = harness.runTurn(
                    endpoint = ep,
                    history = listOf(mapOf("role" to "user", "content" to "Run full wave 4 verification")),
                    lang = "zh",
                    cb = cb,
                    sessionId = "s_w4"
                )
                assertTrue("Wave 4 turn should succeed: ${res.error}", res.error.isBlank())
                assertTrue(res.content.contains("All Wave 4 tools executed"))
                assertTrue(sched.list().any { it.title == "Nightly Check" })
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }
}
