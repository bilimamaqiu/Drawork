package com.dra.app.harness

import com.dra.app.vm.druleFriendlyStepLabel
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V160KernelMindPortabilityTest {

    @Test
    fun kernelCapabilityRegistryUniquenessPolicyAndManifest() {
        val all = KernelCapabilityRegistry.all()
        assertTrue("Expected >= 55 capabilities, got ${all.size}", all.size >= 55)

        val names = all.map { it.name.lowercase() }
        assertEquals("Duplicate capability names found", names.size, names.toSet().size)

        all.forEach { cap ->
            assertTrue("Missing descZh for ${cap.name}", cap.descZh.isNotBlank())
            assertTrue("Missing descEn for ${cap.name}", cap.descEn.isNotBlank())
        }

        // Key everyday read-only tools MUST pass READ_ONLY via KernelDispatcher.evaluatePolicy
        val readOnlyTools = listOf("github_repo", "calendar_list", "web_fetch", "space_list")
        readOnlyTools.forEach { toolName ->
            val cap = KernelCapabilityRegistry.find(toolName)
            assertNotNull("Capability missing: $toolName", cap)
            val (allowed, reason) = KernelDispatcher.evaluatePolicy(
                cap = cap!!,
                tier = SandboxMode.READ_ONLY,
                isDruleChat = true,
                druleBridgeAuthorized = false,
                emergencyActive = false
            )
            assertTrue("Expected $toolName allowed in READ_ONLY, got: $reason", allowed)
        }

        // Irreversible deletes & group delegation MUST remain gated across ALL tiers
        val gatedTools = listOf(
            "delete_file",
            "memory_delete",
            "drule_delete_routine",
            "drule_delete_watcher",
            "drule_delete_memory",
            "drule_delegate_to_group"
        )
        SandboxMode.entries.forEach { tier ->
            gatedTools.forEach { toolName ->
                val cap = KernelCapabilityRegistry.find(toolName)!!
                val (allowed, reason) = KernelDispatcher.evaluatePolicy(
                    cap = cap,
                    tier = tier,
                    isDruleChat = true,
                    druleBridgeAuthorized = true,
                    emergencyActive = false
                )
                assertFalse("Expected $toolName gated in $tier", allowed)
                assertTrue("Expected SENTINEL_REQUIRED for $toolName in $tier, got: $reason", reason.startsWith("SENTINEL_REQUIRED:"))
            }
        }

        // Emergency stop halts even readOnlySafe tools
        val ghRepo = KernelCapabilityRegistry.find("github_repo")!!
        val (emAllowed, _) = KernelDispatcher.evaluatePolicy(
            cap = ghRepo,
            tier = SandboxMode.FULL_ACCESS,
            isDruleChat = true,
            druleBridgeAuthorized = true,
            emergencyActive = true
        )
        assertFalse(emAllowed)

        // Private Drule-only tools blocked outside Drule chat
        val saveMem = KernelCapabilityRegistry.find("drule_save_memory")!!
        val (nonDruleAllowed, _) = KernelDispatcher.evaluatePolicy(
            cap = saveMem,
            tier = SandboxMode.FULL_ACCESS,
            isDruleChat = false,
            druleBridgeAuthorized = false,
            emergencyActive = false
        )
        assertFalse(nonDruleAllowed)

        // Manifest is non-empty valid JSON with matching count
        val manifest = KernelCapabilityRegistry.toCtlManifest()
        assertTrue(manifest.isNotBlank())
        val parsed = JsonCodec.parseMap(manifest)
        assertEquals("1.4.1", parsed["version"])
        val tools = parsed["tools"] as? List<*>
        assertNotNull(tools)
        assertEquals(all.size, tools!!.size)

        // Localized OpenAI schemas stay aligned
        val zhSchemas = KernelCapabilityRegistry.toOpenAiSchemas(zh = true) { it.name == "github_repo" }
        val enSchemas = KernelCapabilityRegistry.toOpenAiSchemas(zh = false) { it.name == "github_repo" }
        assertEquals(ghRepo.descZh, ((zhSchemas.single()["function"] as Map<*, *>)["description"]))
        assertEquals(ghRepo.descEn, ((enSchemas.single()["function"] as Map<*, *>)["description"]))

        // Single-source-of-truth parity guard: EVERY ToolsCatalog tool + read-only get_location must appear in KCR & MCP tools/list.
        val kcrNames = all.map { it.name }.toSet()
        val missingFromKcr = ToolsCatalog.ALL.map { it.name }.filterNot { it in kcrNames }
        assertTrue("ToolsCatalog tools missing from KernelCapabilityRegistry: $missingFromKcr", missingFromKcr.isEmpty())
        val locCap = KernelCapabilityRegistry.find("get_location")
        assertNotNull("get_location must be registered", locCap)
        assertTrue("get_location must be readOnlySafe", locCap!!.readOnlySafe)
        val mcpListResp = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":99,"method":"tools/list"}""")!!
        assertTrue("MCP tools/list missing get_location", mcpListResp.contains("\"get_location\""))
        val missingFromMcp = ToolsCatalog.ALL.map { it.name }.filterNot { mcpListResp.contains("\"$it\"") }
        assertTrue("ToolsCatalog tools missing from MCP tools/list: $missingFromMcp", missingFromMcp.isEmpty())
    }

    @Test
    fun drulePortabilityRoundTripMuseHeadingsRedactionAndConflicts() {
        val dir = Files.createTempDirectory("dra_port_").toFile()
        try {
            val state = DruleState(
                config = DruleConfig(assistantName = "Mina", userCallName = "Alex"),
                memories = listOf(
                    DruleMemoryItem("m1", "preference", "Coffee", "Prefers oat latte", pinned = true, tags = listOf("drink")),
                    DruleMemoryItem("m2", "fact", "Token", "Backup key sk-9876543210abcdef and ghp_1234567890abcdef")
                ),
                watchers = listOf(DruleWatcher("w1", "Drawork", "github", "github://bilimamaqiu/Drawork/releases")),
                routines = listOf(DruleRoutine("r1", "Morning Check", "Summarize calendar", hour = 8, minute = 30, enabled = true))
            )
            DruleBrainDocs.ensureSeeded(dir, state, zh = false)
            DruleBrainDocs.appendJournal(dir, "note", "Shipped v1.6.0 draft")

            // Markdown export & round-trip (English)
            val mdEn = DrulePortability.exportMarkdownBundle(dir, state, zh = false)
            assertFalse(mdEn.contains("sk-9876543210abcdef"))
            assertFalse(mdEn.contains("ghp_1234567890abcdef"))
            val parsedMdEn = DrulePortability.parseExternalAssistantBundle(mdEn)
            assertEquals("markdown.sections", parsedMdEn.sourceFormat)
            assertEquals("Mina", parsedMdEn.assistantName)
            assertEquals("Alex", parsedMdEn.userCallName)
            assertTrue(parsedMdEn.soulMarkdown.isNotBlank())
            assertTrue(parsedMdEn.memories.any { it.title == "Coffee" })
            assertTrue(parsedMdEn.routines.any { it.title == "Morning Check" && it.hour == 8 && it.minute == 30 })

            // Markdown export & round-trip (Chinese)
            val mdZh = DrulePortability.exportMarkdownBundle(dir, state, zh = true)
            assertTrue(mdZh.contains("# 人设"))
            assertTrue(mdZh.contains("# 记忆"))
            val parsedMdZh = DrulePortability.parseExternalAssistantBundle(mdZh)
            assertEquals("markdown.sections", parsedMdZh.sourceFormat)
            assertTrue(parsedMdZh.memories.any { it.title == "Coffee" })

            // JSON export & lossless round-trip
            val json = DrulePortability.exportJsonBundle(dir, state)
            assertFalse(json.contains("sk-9876543210abcdef"))
            assertFalse(json.contains("ghp_1234567890abcdef"))
            val parsedJson = DrulePortability.parseExternalAssistantBundle(json, existingMemories = state.memories)
            assertEquals(DrulePortability.SCHEMA_PORTABLE_V1, parsedJson.sourceFormat)
            assertEquals("Mina", parsedJson.assistantName)
            assertEquals("Alex", parsedJson.userCallName)
            assertEquals(2, parsedJson.memories.size)
            assertEquals(1, parsedJson.routines.size)
            assertTrue(parsedJson.conflictCount >= 1)

            // Muse-style Chinese headings + secret redaction + conflict count
            val museZh = """
                # 人设
                名字：小灯
                风格干练直接。

                # 用户
                称呼：老板

                # 记忆
                - [preference] 咖啡：喜欢冰美式不加糖
                - [fact] 接口令牌：sk-112233445566aabb 与 ghp_998877665544ccdd

                # 目标
                - 完成 v1.6.0 发版验收

                # 日志
                - 今天整理了能力清单

                # 例程
                - [ON] 晚间复盘 (21:00) — 总结今天进展
            """.trimIndent()
            val existing = listOf(DruleMemoryItem("e1", "preference", "咖啡", "喜欢冰美式不加糖"))
            val museParsed = DrulePortability.parseExternalAssistantBundle(museZh, existingMemories = existing)
            assertEquals("markdown.sections", museParsed.sourceFormat)
            assertEquals("小灯", museParsed.assistantName)
            assertEquals("老板", museParsed.userCallName)
            assertEquals(2, museParsed.memories.size)
            assertEquals(1, museParsed.conflictCount)
            assertTrue("Expected >= 2 redacted secrets, got ${museParsed.redactedSecrets}", museParsed.redactedSecrets >= 2)
            assertFalse(museParsed.memories.joinToString { it.detail }.contains("sk-112233445566aabb"))
            assertFalse(museParsed.memories.joinToString { it.detail }.contains("ghp_998877665544ccdd"))
            assertEquals(1, museParsed.routines.size)
            assertEquals(21, museParsed.routines.single().hour)
            assertEquals(0, museParsed.routines.single().minute)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun druleEngineV160DefaultsAndStoreRoundTrip() {
        val defaults = DruleConfig()
        assertEquals(0, defaults.maxProactiveNotifsPerDay)
        assertFalse(defaults.quietHoursEnabled)
        assertTrue(defaults.live3dEnabled)

        val dir = Files.createTempDirectory("dra_store_160_").toFile()
        try {
            val file = File(dir, "state.json")
            val store = DruleStore(file)
            val runs = (1..25).map { idx ->
                DruleRoutineRun("run_$idx", 1000L + idx, ok = idx % 2 == 0, durationMs = idx * 10L, note = "step $idx")
            }
            val approvals = (1..130).map { idx ->
                DruleApprovalRecord("apr_$idx", 2000L + idx, "Action $idx", "target-$idx sk-1234567890abcdef", scope = "once", decision = if (idx % 2 == 0) "allowed" else "denied", toolName = "delete_file", targetKey = "k$idx")
            }
            val freshTs = System.currentTimeMillis()
            val staleTs = freshTs - 10 * 60_000L
            store.update { cur ->
                cur.copy(
                    config = cur.config.copy(live3dEnabled = false),
                    activities = listOf(
                        DruleActivityEntry(
                            id = "act_fresh",
                            ts = freshTs,
                            title = "Digest",
                            summary = "Classifying",
                            status = "running",
                            iconKind = "notif",
                            steps = listOf(
                                DruleActivityStep("s1", "Read shade", "+3", "done", freshTs),
                                DruleActivityStep("s2", "Classify", "", "running", freshTs)
                            )
                        ),
                        DruleActivityEntry(
                            id = "act_stale",
                            ts = staleTs,
                            title = "Stuck Task",
                            summary = "Working",
                            status = "running",
                            iconKind = "routine",
                            steps = listOf(DruleActivityStep("s3", "Waiting", "", "running", staleTs))
                        )
                    ),
                    routines = listOf(DruleRoutine("rt1", "Digest", "Run", hour = 9, minute = 0, runHistory = runs)),
                    approvals = approvals,
                    sideChats = listOf(
                        DruleSideChat(
                            id = "sc1",
                            targetKind = "standalone",
                            targetId = "sc1",
                            title = "Research",
                            messages = listOf(DruleSideChatMessage("m1", "user", "hello")),
                            pinned = true
                        )
                    )
                )
            }

            val reloaded = DruleStore(file).snapshot()
            assertTrue("live3dEnabled should stay true after load", reloaded.config.live3dEnabled)
            val fresh = reloaded.activities.first { it.id == "act_fresh" }
            assertEquals("running", fresh.status)
            assertEquals(2, fresh.steps.size)
            assertEquals("done", fresh.steps[0].status)
            assertEquals("running", fresh.steps[1].status)
            val stale = reloaded.activities.first { it.id == "act_stale" }
            assertEquals("error", stale.status)
            assertEquals("error", stale.steps.single().status)

            val choiceCard = DruleCard.ChoiceCard(
                id = "ch1",
                prompt = "Adjust polling interval?",
                options = listOf(
                    DruleChoiceOption("15m", "Change to every 15 min", "Change notification polling to every 15 minutes"),
                    DruleChoiceOption("keep", "Keep as is", "Keep current interval")
                ),
                selectedOptionId = "15m",
                recordApproval = true
            )
            val roundTripped = DruleCardCodec.fromMap(DruleCardCodec.toMap(choiceCard)) as? DruleCard.ChoiceCard
            assertNotNull(roundTripped)
            assertEquals("15m", roundTripped!!.selectedOptionId)
            assertEquals(2, roundTripped.options.size)
            assertEquals("Change to every 15 min", roundTripped.options[0].label)

            // Organic living mind state round-trip, hidden tag strip, emotional shifts & probabilistic wakes
            val (strippedMind, patch) = DruleMindEngine.extractMindPatch(
                "Hmph, fine! <!-- drule-mind: {\"mood\":\"嘴硬但心软\",\"dCloseness\":0.05,\"dValence\":0.2,\"grudge\":\"\"} -->"
            )
            assertEquals("Hmph, fine!", strippedMind)
            assertNotNull(patch)
            val baseMind = DruleMindState()
            val afterArgue = DruleMindEngine.applyInteraction(baseMind, "你真烦死了别烦我", null, 1_000_000L, zh = true)
            assertTrue("Arguing should lower moodValence", afterArgue.moodValence < baseMind.moodValence)
            assertTrue("Arguing should record grudge", afterArgue.grudgeNote.isNotBlank())
            val afterApology = DruleMindEngine.applyInteraction(afterArgue, "对不起我错了别生气", patch, 1_060_000L, zh = true)
            assertTrue("Apology + patch should heal valence", afterApology.moodValence > afterArgue.moodValence)
            assertEquals("", afterApology.grudgeNote)
            val closeMind = afterApology.copy(closeness = 0.85f, moodValence = 0.6f, energy = 0.85f)
            val rng = kotlin.random.Random(42)
            val closeAvg = (1..40).map { DruleMindEngine.computeNextRandomWakeAt(closeMind, 0, 0L, rng) }.average()
            val upsetAvg = (1..40).map { DruleMindEngine.computeNextRandomWakeAt(afterArgue, 0, 0L, rng) }.average()
            assertTrue("Close/happy mean wake ($closeAvg) should be shorter than upset mean ($upsetAvg)", closeAvg < upsetAvg)
            assertTrue("Unrestricted wakes should never be constant", (1..10).map { DruleMindEngine.computeNextRandomWakeAt(closeMind, 0, 0L, rng) }.toSet().size >= 5)
            assertEquals(20, reloaded.routines.single().runHistory.size)
            assertEquals("run_25", reloaded.routines.single().runHistory.last().id)
            assertEquals(120, reloaded.approvals.size)
            assertEquals("apr_1", reloaded.approvals.first().id)
            assertEquals("standalone", reloaded.sideChats.single().targetKind)
            assertTrue(reloaded.sideChats.single().pinned)

            val redactedExport = store.exportJson(redactSensitive = true)
            assertFalse(redactedExport.contains("sk-1234567890abcdef"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun druleBrainDocsStrictBilingualAndMergeAndStepSanitizer() {
        val cfgZh = DruleConfig(assistantName = "小灯", userCallName = "阿明", toneStyle = "calm")
        val cfgEn = DruleConfig(assistantName = "Lantern", userCallName = "Sam", toneStyle = "crisp")
        val memsZh = listOf(DruleMemoryItem("m1", "preference", "咖啡", "美式", pinned = true))
        val memsEn = listOf(DruleMemoryItem("m1", "preference", "Coffee", "Americano", pinned = true))
        val watchersEn = listOf(DruleWatcher("w1", "Repo", "github", "github://a/b/releases"))
        val routinesEn = listOf(DruleRoutine("r1", "Check", "Summarize", hour = 9, minute = 15))

        val soulZh = DruleBrainDocs.defaultSoul(cfgZh, zh = true)
        val userZh = DruleBrainDocs.defaultUser(cfgZh, zh = true)
        val memZh = DruleBrainDocs.defaultMemory(memsZh, zh = true)
        val goalsZh = DruleBrainDocs.defaultGoals(emptyList(), emptyList(), "", zh = true)
        assertTrue(soulZh.contains("- 名字：小灯"))
        assertFalse(soulZh.contains("- Name:"))
        assertFalse(soulZh.contains("Anti-Template"))
        assertTrue(userZh.contains("- 称呼：阿明"))
        assertFalse(userZh.contains("Call name:"))
        assertTrue(memZh.contains("[置顶]"))
        assertFalse(memZh.contains("[pinned]"))
        assertTrue(goalsZh.contains("盯防目标"))
        assertFalse(goalsZh.contains("Watchers"))

        val soulEn = DruleBrainDocs.defaultSoul(cfgEn, zh = false)
        val userEn = DruleBrainDocs.defaultUser(cfgEn, zh = false)
        val memEn = DruleBrainDocs.defaultMemory(memsEn, zh = false)
        val goalsEn = DruleBrainDocs.defaultGoals(watchersEn, routinesEn, "Main Space", zh = false)
        val cjk = Regex("""[\u4E00-\u9FFF]""")
        assertTrue(soulEn.contains("- Name: Lantern"))
        assertFalse(cjk.containsMatchIn(soulEn))
        assertTrue(userEn.contains("- Call name: Sam"))
        assertFalse(cjk.containsMatchIn(userEn))
        assertTrue(memEn.contains("[pinned]"))
        assertFalse(cjk.containsMatchIn(memEn))
        assertTrue(goalsEn.contains("Active Routines"))
        assertFalse(cjk.containsMatchIn(goalsEn))

        val dir = Files.createTempDirectory("dra_brain_160_").toFile()
        try {
            DruleBrainDocs.ensureSeeded(dir, DruleState(config = cfgEn), zh = false)
            val allDocs = DruleBrainDocs.readAllDocs(dir)
            assertEquals(DruleBrainDocs.ALLOWED_DOCS.toSet(), allDocs.keys)
            val preview = PortableImportPreview(
                assistantName = "Lantern",
                userCallName = "Sam",
                soulMarkdown = "# SOUL\n- Name: Lantern\n- Custom rule: be concise",
                userMarkdown = "",
                memories = memsEn,
                goalsMarkdown = "",
                journalMarkdown = "- [01-01] imported note",
                routines = emptyList(),
                conflictCount = 0,
                redactedSecrets = 0,
                sourceFormat = "markdown.sections"
            )
            DruleBrainDocs.mergeImportedDocs(dir, preview, overwrite = false)
            assertTrue(DruleBrainDocs.readDoc(dir, "SOUL.md").second.contains("Custom rule: be concise"))
            assertTrue(DruleBrainDocs.readDoc(dir, "SOUL.md").second.contains("Anti-Template"))
            DruleBrainDocs.mergeImportedDocs(dir, preview, overwrite = true)
            assertFalse(DruleBrainDocs.readDoc(dir, "SOUL.md").second.contains("Anti-Template"))
        } finally {
            dir.deleteRecursively()
        }

        // Top status pill sanitizer MUST never leak backend/model names
        val forbidden = listOf("codex", "dsh", "antigravity", "agy", "gemini", "gpt", "deepseek", "openai", "byok")
        val noisyTitles = listOf("Codex GPT-5 thinking", "Running DSH MCP tool", "Antigravity Gemini search", "BYOK OpenAI DeepSeek read_file")
        noisyTitles.forEach { noisy ->
            val zhLabel = druleFriendlyStepLabel("", noisy, zh = true)
            val enLabel = druleFriendlyStepLabel("", noisy, zh = false)
            forbidden.forEach { word ->
                assertFalse("Leaked $word in zh label '$zhLabel'", zhLabel.lowercase().contains(word))
                assertFalse("Leaked $word in en label '$enLabel'", enLabel.lowercase().contains(word))
            }
        }
        assertEquals("查资料中", druleFriendlyStepLabel("web_search", "Gemini search", zh = true))
        assertEquals("Searching", druleFriendlyStepLabel("github_repo", "Codex", zh = false))
        assertEquals("读取文件中", druleFriendlyStepLabel("read_file", "", zh = true))
        assertEquals("Composing", druleFriendlyStepLabel("summarize_notifications", "", zh = false))
    }
}
