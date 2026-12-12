package com.dra.app

import com.dra.app.harness.*
import com.dra.app.ui.L
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files


class ByokGatewayAndPresetsTest {

    @Test
    fun desktopParityModelCapAndOptionsExtraction() {
        assertEquals(-1, ModelCap.parseCapacity("-1"))
        assertEquals(-1, ModelCap.parseCapacity("不限制"))
        assertEquals("∞", ModelCap.capPretty(-1))
        assertTrue(ModelCap.EFFORT_LEVELS.contains(""))
        assertEquals(8, ModelCap.EFFORT_LEVELS.size)
        assertEquals("xhigh", LlmGateway.resolveEffortParam("high", mapOf("high" to "xhigh")))
        assertEquals("", LlmGateway.resolveEffortParam("off"))

        val opts = HarnessCore.extractQuickOptions("请选择下一步方案：\n1. 生成表格报告\n2. 直接写入文件\n3. 仅预览不保存")
        assertEquals(listOf("生成表格报告", "直接写入文件", "仅预览不保存"), opts)
    }

    @Test
    fun modelCapParsingAndCalcEvaluator() {
        assertEquals(256 * 1024, ModelCap.parseCapacity("256K"))
        assertEquals(1048576, ModelCap.parseCapacity("1M"))
        assertEquals("256K", ModelCap.capPretty(262144))

        val r1 = HarnessCore.evalCalc("(100 + 50) * 12% + 2^3")
        assertTrue(r1.isSuccess)
        assertEquals(26.0, r1.getOrThrow(), 1e-6)

        val r2 = HarnessCore.evalCalc("10 / 0")
        assertTrue(r2.isFailure)
    }

    @Test
    fun openaiChatUrlAndProtocolNormalization() {
        assertEquals("https://api.example.com/api/v1/chat/completions", LlmGateway.openaiChatUrl("https://api.example.com"))
        assertEquals("http://localhost:11434/api/v1/chat/completions", LlmGateway.openaiChatUrl("http://localhost:11434/"))
        assertEquals("https://api.openai.com/v1/chat/completions", LlmGateway.openaiChatUrl("https://api.openai.com/v1"))
        assertEquals("https://example.com/api/v1/chat/completions", LlmGateway.openaiChatUrl("https://example.com/api/v1/chat/completions"))
    }

    @Test
    fun modelCapFormatsCompactTokensWithoutDuplicateSuffix() {
        assertEquals("999", ModelCap.formatTok(999))
        assertEquals("5K", ModelCap.formatTok(5000))
        assertEquals("6.6K", ModelCap.formatTok(6570))
        assertEquals("1.2M", ModelCap.formatTok(1_200_000))
        assertEquals("0.21x", ModelCap.ratePretty(0.21))
        assertEquals("0.06x", ModelCap.ratePretty(0.06))
        assertEquals("0.5x", ModelCap.ratePretty(0.50))
        assertEquals("1x", ModelCap.ratePretty(1.0))
        assertEquals("", ModelCap.ratePretty(0.0))
    }

    @Test
    fun multimodalVisionInferenceAndPayloadConvertersWork() {
        // Explicit multimodal model IDs should infer vision support even without explicit inputTypes
        assertTrue(ModelCap.inferVisionSupport("gpt-4o"))
        assertTrue(ModelCap.inferVisionSupport("gpt-5.4"))
        assertTrue(ModelCap.inferVisionSupport("claude-sonnet-4-20250514"))
        assertTrue(ModelCap.inferVisionSupport("gemini-2.5-pro"))
        assertTrue(ModelCap.inferVisionSupport("qwen-vl-max"))
        assertTrue(ModelCap.inferVisionSupport("glm-4v-plus"))
        assertTrue(ModelCap.inferVisionSupport("doubao-1.5-vision-pro-32k"))
        assertTrue(ModelCap.inferVisionSupport("kimi-k2.5"))
        // Drawork Cloud built-in multimodal catalog IDs
        assertTrue(ModelCap.inferVisionSupport("deepseek-flash"))
        assertTrue(ModelCap.inferVisionSupport("glm-5.3"))
        assertTrue(ModelCap.inferVisionSupport("kimi-k3"))
        assertTrue(ModelCap.inferVisionSupport("claude-sonnet-5"))
        assertTrue(ModelCap.inferVisionSupport("gpt-6-astra"))
        assertTrue(ModelCap.inferVisionSupport("qwen3.8-max"))
        assertTrue(ModelCap.inferVisionSupport("hunyuan-hy4-preview"))
        assertTrue(ModelCap.inferVisionSupport("minimax-m3"))
        // Text-only / embedding models stay false unless explicitly enabled via caps
        assertFalse(ModelCap.inferVisionSupport("deepseek-chat"))
        assertFalse(ModelCap.inferVisionSupport("text-embedding-3-large"))
        assertTrue(ModelCap.inferVisionSupport("custom-internal-model", capsOrInputs = listOf("text", "image")))
        assertTrue(ModelCap.inferVisionSupport("custom-internal-model", explicitVision = true))

        val prov = ByokProvider(
            id = "p1",
            displayName = "Test",
            baseUrl = "https://api.example.com/v1",
            apiProtocol = "openai-completions",
            apiKey = "sk-test",
            models = listOf("gpt-4o", "deepseek-chat")
        )
        assertTrue(prov.supportsVision("gpt-4o"))
        assertFalse(prov.supportsVision("deepseek-chat"))

        // Multimodal content array conversion across OpenAI / Anthropic / Responses
        val openAiParts = listOf(
            mapOf("type" to "text", "text" to "Look at this screenshot"),
            mapOf("type" to "image_url", "image_url" to mapOf("url" to "data:image/jpeg;base64,AQI="))
        )
        val msgList = listOf(mapOf("role" to "user", "content" to openAiParts))
        assertTrue(ModelCap.hasImageContent(msgList))
        assertEquals("Look at this screenshot", ModelCap.extractPlainTextContent(openAiParts))

        val anthropicParts = ModelCap.toAnthropicContent(openAiParts) as List<*>
        assertEquals(2, anthropicParts.size)
        val anthImg = anthropicParts[1] as Map<*, *>
        assertEquals("image", anthImg["type"])
        val anthSrc = anthImg["source"] as Map<*, *>
        assertEquals("base64", anthSrc["type"])
        assertEquals("image/jpeg", anthSrc["media_type"])
        assertEquals("AQI=", anthSrc["data"])

        val respParts = ModelCap.toResponsesContent(openAiParts, "user") as List<*>
        assertEquals(2, respParts.size)
        assertEquals("input_text", (respParts[0] as Map<*, *>)["type"])
        assertEquals("input_image", (respParts[1] as Map<*, *>)["type"])
        assertEquals("data:image/jpeg;base64,AQI=", (respParts[1] as Map<*, *>)["image_url"])
    }

    @Test
    fun globalKernelConfigBuildsPromptAcrossModelsAndSubagents() {
        val mag = GlobalKernelConfig.buildKernelPromptFromSettings(
            cfg = GlobalKernelSettings(
                replyStylePreset = GlobalKernelSettings.STYLE_MAGAZINE,
                conciseActionFirst = true,
                customGlobalDirective = "始终使用中文表格对比关键参数"
            ),
            lang = "zh",
            isSubagent = false
        )
        assertTrue(mag.contains("干实事少说废话"))
        assertTrue(mag.contains("极简杂志风"))
        assertTrue(mag.contains("始终使用中文表格对比关键参数"))

        val engSub = GlobalKernelConfig.buildKernelPromptFromSettings(
            cfg = GlobalKernelSettings(
                replyStylePreset = GlobalKernelSettings.STYLE_ENGINEERING,
                conciseActionFirst = true,
                customGlobalDirective = "禁止编造文件路径"
            ),
            lang = "zh",
            isSubagent = true
        )
        assertTrue(engSub.contains("紧凑工程风"))
        assertTrue(!engSub.contains("主动并行调度子智能体"))
        assertTrue(engSub.contains("禁止编造文件路径"))

        assertEquals(GlobalKernelSettings.STYLE_MAGAZINE, GlobalKernelSettings.normalizeStyle("unknown_style"))
        assertEquals(GlobalKernelSettings.STYLE_REPORT, GlobalKernelSettings.normalizeStyle("REPORT"))
    }

    @Test
    fun contextCompactorPreservesFactLedgerCompactsHistoryAndPrunesStaleTools() {
        val msgs = listOf(
            com.dra.app.data.local.ChatMessage("u1", "user", "帮我做一个落地页并对比3个竞品"),
            com.dra.app.data.local.ChatMessage(
                id = "a1",
                role = "assistant",
                content = "已完成落地页初版",
                steps = listOf(ProcessStep("s1", "写入 index.html", "write_file", done = true, ok = true))
            )
        )
        val changes = listOf(
            TrackedFileChange(
                path = "index.html",
                status = "A",
                additions = 42,
                deletions = 0,
                diffText = "+<h1>Hello</h1>",
                beforeContent = "",
                afterContent = "<h1>Hello</h1>"
            )
        )
        val todos = listOf(SessionTodo("t1", "完成竞品对比表", "doing"))
        val subs = listOf(
            SubagentRecord(
                id = "sub_1",
                name = "竞品调研员",
                role = "Researcher",
                prompt = "对比3个竞品",
                status = "done",
                output = "已完成3个竞品价格与核心功能对比"
            )
        )
        val ledger = ContextCompactor.buildSessionFactLedger(msgs, changes, todos, subs)
        assertTrue(ledger.contains("index.html"))
        assertTrue(ledger.contains("完成竞品对比表"))
        assertTrue(ledger.contains("竞品调研员"))
        assertEquals("竞品调研员", subs.first().displayName)

        // Compact over-budget history
        val bigHistory = (1..20).map { i ->
            mapOf<String, Any?>(
                "role" to if (i % 2 == 1) "user" else "assistant",
                "content" to "Turn $i: " + "x".repeat(600)
            )
        }
        val compacted = ContextCompactor.compactHistoryMessages(bigHistory, maxCharsBudget = 4500, keepRecentCount = 4)
        assertTrue("expected compacted size < original", compacted.size < bigHistory.size)
        assertTrue(compacted.any { (it["content"] as? String)?.contains("早期对话滚动摘要") == true })
        assertTrue((compacted.last()["content"] as String).contains("Turn 20"))

        // Prune stale bulky tool outputs while keeping recent ones verbatim
        val loopMsgs = mutableListOf<Map<String, Any?>>(
            mapOf("role" to "system", "content" to "sys"),
            mapOf("role" to "user", "content" to "go"),
            mapOf("role" to "tool", "tool_call_id" to "c1", "content" to "OLD_DATA_" + "A".repeat(2000)),
            mapOf("role" to "assistant", "content" to "step1"),
            mapOf("role" to "tool", "tool_call_id" to "c2", "content" to "RECENT_1_" + "B".repeat(500)),
            mapOf("role" to "tool", "tool_call_id" to "c3", "content" to "RECENT_2_" + "C".repeat(500))
        )
        ContextCompactor.pruneStaleToolMessagesInPlace(loopMsgs, keepLastToolMessages = 2)
        val prunedOld = loopMsgs[2]["content"] as String
        assertTrue("expected old tool output compacted", prunedOld.length < 900 && prunedOld.contains("compacted"))
        assertEquals("RECENT_1_" + "B".repeat(500), loopMsgs[4]["content"])
        assertEquals("RECENT_2_" + "C".repeat(500), loopMsgs[5]["content"])
    }

    @Test
    fun multiTurnCompactionRetryBudgetAndDesktopGracePreventStuckTurns() {
        // 1. Real multi-turn chat histories end on "user" (odd message count); compaction must NEVER
        // produce two consecutive "assistant" messages after inserting the rolling summary.
        val oddHistory = (0 until 21).map { i ->
            mapOf<String, Any?>(
                "role" to if (i % 2 == 0) "user" else "assistant",
                "content" to "Msg #$i " + "z".repeat(450)
            )
        }
        val compactedOdd = ContextCompactor.compactHistoryMessages(oddHistory, maxCharsBudget = 3_500, keepRecentCount = 10)
        assertTrue(compactedOdd.size < oddHistory.size)
        for (i in 1 until compactedOdd.size) {
            assertNotEquals(
                "Consecutive same role at index $i: ${compactedOdd.map { it["role"] }}",
                compactedOdd[i - 1]["role"],
                compactedOdd[i]["role"]
            )
        }
        assertEquals("user", compactedOdd.last()["role"])
        assertTrue((compactedOdd.last()["content"] as String).contains("Msg #20"))

        // Assistant-first preview-seeded history must also never produce consecutive assistant roles
        val assistantFirst = listOf(mapOf<String, Any?>("role" to "assistant", "content" to "Preview " + "p".repeat(400))) + oddHistory
        val compactedPreview = ContextCompactor.compactHistoryMessages(assistantFirst, maxCharsBudget = 3_500, keepRecentCount = 10)
        for (i in 1 until compactedPreview.size) {
            assertNotEquals(
                "Consecutive same role in assistant-first history at $i",
                compactedPreview[i - 1]["role"],
                compactedPreview[i]["role"]
            )
        }

        // 2. Retry budget caps silent pre-first-token retries to 1 (prevents 3x45s stuck spinner),
        // while allowing up to 2 seamless resume attempts after tokens have already streamed.
        assertTrue(LlmGateway.shouldRetryStreamAttempt(0, hasPartialContent = false, hasToolCalls = false, error = "Stream stalled (no first token for 45s)", manuallyCancelled = false))
        assertFalse(LlmGateway.shouldRetryStreamAttempt(1, hasPartialContent = false, hasToolCalls = false, error = "Stream stalled (no first token for 45s)", manuallyCancelled = false))
        assertTrue(LlmGateway.shouldRetryStreamAttempt(1, hasPartialContent = true, hasToolCalls = false, error = "Stream stalled (no data for 20s)", manuallyCancelled = false))
        assertFalse(LlmGateway.shouldRetryStreamAttempt(2, hasPartialContent = true, hasToolCalls = false, error = "Stream stalled (no data for 20s)", manuallyCancelled = false))
        assertFalse(LlmGateway.shouldRetryStreamAttempt(0, hasPartialContent = false, hasToolCalls = false, error = "HTTP 400 Bad Request", manuallyCancelled = false))
        assertFalse(LlmGateway.shouldRetryStreamAttempt(0, hasPartialContent = true, hasToolCalls = false, error = "Stream stalled (no data for 20s)", manuallyCancelled = true))
    }

    @Test
    fun openEditionMultiModelConcurrencyTriggerAndChipParsingWork() {
        val pairs = com.dra.app.vm.AppState.parseMultiModelPairs("deepseek|deepseek-chat, openai|gpt-4o , deepseek|deepseek-chat")
        assertEquals(listOf("deepseek" to "deepseek-chat", "openai" to "gpt-4o"), pairs)

        val singleOnly = com.dra.app.vm.AppState.parseMultiModelPairs("deepseek|deepseek-chat")
        assertEquals(1, singleOnly.size)
        assertTrue(com.dra.app.vm.AppState.parseMultiModelPairs("invalid_token").isEmpty())

        // Built-in BYOK presets and full local tool groups are unlocked in Open Edition
        assertTrue(com.dra.app.harness.ToolsCatalog.ALL.isNotEmpty())
        assertTrue(com.dra.app.harness.ToolsCatalog.ALL.none { it.desktopOnly })
    }

    @Test
    fun v020TokenEstimationAndPureGenSpeedStatsMath() {
        // CJK & English estimation should be non-zero and roughly proportional
        assertEquals(0, LlmGateway.estimateTokens(""))
        val enTok = LlmGateway.estimateTokens("Hello world, this is a token estimation check for v0.2.0.")
        val zhTok = LlmGateway.estimateTokens("你好世界，这是一段用于验证中文字符和标点符号的 Token 估算测试。")
        assertTrue("English tokens should be reasonable: $enTok", enTok in 8..30)
        assertTrue("Chinese tokens should be reasonable: $zhTok", zhTok in 12..40)

        // Pure generation speed uses last-turn completion tokens / lastGenMs (never cumulative / last elapsed)
        val stats = com.dra.app.data.local.SessionStats(
            promptTokens = 4000,
            completionTokens = 1200, // cumulative across turns
            cachedTokens = 2000,
            totalTokens = 10200,
            turnsCount = 3,
            ttftMs = 900L,
            elapsedMs = 4500L, // includes TTFT + tools
            lastCompletionTokens = 200,
            lastGenMs = 2000L, // pure token generation duration
            totalPromptTokens = 9000,
            totalCachedTokens = 4500
        )
        val pureTps = stats.lastCompletionTokens * 1000.0 / stats.lastGenMs
        assertEquals(100.0, pureTps, 0.01)
        val cachePct = ((stats.totalCachedTokens * 100.0) / stats.totalPromptTokens).toInt()
        assertEquals(50, cachePct)

        // SessionStore round-trip preserves new v0.2.0 SessionStats fields
        val dir = Files.createTempDirectory("dra_stats_v020").toFile()
        try {
            val store = com.dra.app.data.local.SessionStore(dir)
            val s = store.create("Stats Check")
            store.update(s.id) { it.copy(stats = stats) }
            store.flushNow()
            val reloaded = com.dra.app.data.local.SessionStore(dir).get(s.id)
            assertNotNull(reloaded)
            assertEquals(200, reloaded!!.stats.lastCompletionTokens)
            assertEquals(2000L, reloaded.stats.lastGenMs)
            assertEquals(9000, reloaded.stats.totalPromptTokens)
            assertEquals(4500, reloaded.stats.totalCachedTokens)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun personalModelJsonImportExportParityWithDesktopWorks() {
        val desktopJson = """
            {
              "providers": [
                {
                  "id": "my-gateway",
                  "displayName": "自建中转站",
                  "baseURL": "https://relay.example.com/v1/chat/completions",
                  "api": "openai-completions",
                  "apiKey": "sk-live-9876543210",
                  "defaultContextWindow": "256K",
                  "models": [
                    {
                      "id": "gpt-5.4",
                      "name": "GPT 5.4",
                      "contextWindow": "256K",
                      "maxTokens": "32K",
                      "input": ["text", "image"],
                      "reasoningOn": true,
                      "reasoningEfforts": {"off": "", "low": "low", "high": "high"}
                    },
                    "deepseek-chat"
                  ]
                }
              ]
            }
        """.trimIndent()

        val imported = ByokStore.parseProvidersJson(desktopJson)
        assertTrue("Desktop JSON should parse: ${imported.exceptionOrNull()}", imported.isSuccess)
        val list = imported.getOrThrow()
        assertEquals(1, list.size)
        val p = list.first()
        assertEquals("my-gateway", p.id)
        assertEquals("https://relay.example.com/v1", p.baseUrl)
        assertEquals("openai-completions", p.apiProtocol)
        assertEquals(262_144, p.defaultContextWindow)
        assertEquals(listOf("gpt-5.4", "deepseek-chat"), p.models)
        val cfg = p.configFor("gpt-5.4")
        assertEquals("GPT 5.4", cfg.name)
        assertEquals(262_144, cfg.contextWindow)
        assertEquals(32_768, cfg.maxTokens)
        assertTrue(cfg.reasoningOn)
        assertEquals("high", cfg.reasoningEfforts["high"])
        assertTrue(p.supportsVision("gpt-5.4"))

        // Export redacted by default; includeKeys=true preserves key and round-trips cleanly
        val exportedSafe = ByokStore.exportProvidersJson(list, includeKeys = false)
        assertFalse(exportedSafe.contains("sk-live-9876543210"))
        val exportedFull = ByokStore.exportProvidersJson(list, includeKeys = true)
        assertTrue(exportedFull.contains("sk-live-9876543210"))
        val roundTripped = ByokStore.parseProvidersJson(exportedFull).getOrThrow()
        assertEquals(1, roundTripped.size)
        assertEquals(p.models, roundTripped.first().models)
        assertEquals("sk-live-9876543210", roundTripped.first().apiKey)

        // Open Edition BYOK selection normalizer ignores legacy cloud / desk_byok entries
        assertEquals("" to "", ByokStore.normalizeOpenSelection("cloud", "deepseek-chat"))
        assertEquals("" to "", ByokStore.normalizeOpenSelection("desk_byok:p1", "gpt-4o"))
        assertEquals("my-gateway" to "gpt-5.4", ByokStore.normalizeOpenSelection("my-gateway", "gpt-5.4"))
    }

    @Test
    fun byokVaultCryptoEncryptDecryptAndRejectsTampering() {
        val kg = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }
        val key = kg.generateKey()
        val otherKey = kg.generateKey()
        val secret = "sk-open-drawork-2026-secret-key-9911"

        val enc1 = ByokVaultCrypto.encrypt(key, secret)
        val enc2 = ByokVaultCrypto.encrypt(key, secret)
        assertTrue(enc1.startsWith("v1:"))
        assertNotEquals("Random GCM IV must produce distinct ciphertexts", enc1, enc2)
        assertEquals(secret, ByokVaultCrypto.decrypt(key, enc1))
        assertEquals(secret, ByokVaultCrypto.decrypt(key, enc2))

        // Wrong key, tampered payload, and invalid prefix must fail cleanly (return null)
        assertNull(ByokVaultCrypto.decrypt(otherKey, enc1))
        val tampered = enc1.dropLast(1) + if (enc1.last() == 'A') "B" else "A"
        assertNull(ByokVaultCrypto.decrypt(key, tampered))
        assertNull(ByokVaultCrypto.decrypt(key, "legacy-plaintext-token"))
    }

    @Test
    fun dec2026ModelPresetsAndCapabilitiesMatchOfficialIds() {
        assertTrue(ModelCap.inferVisionSupport("gpt-6.2-sol"))
        assertTrue(ModelCap.inferVisionSupport("gpt-6.3-astra"))
        assertTrue(ModelCap.inferVisionSupport("claude-sonnet-5-5"))
        assertTrue(ModelCap.inferVisionSupport("claude-opus-5-5"))
        assertTrue(ModelCap.inferVisionSupport("gemini-4-neon"))
        assertTrue(ModelCap.inferVisionSupport("gemini-4-carbon"))
        assertTrue(ModelCap.inferVisionSupport("deepseek-flash"))
        assertTrue(ModelCap.inferVisionSupport("kimi-k3.1-pro"))
        assertTrue(ModelCap.inferVisionSupport("grok-4.7"))
        assertTrue(ModelCap.inferVisionSupport("MiniMax-M4"))
        assertTrue(ModelCap.inferVisionSupport("glm-5.3"))
        assertTrue(ModelCap.inferVisionSupport("qwen3.8-max"))
        assertFalse(ModelCap.inferVisionSupport("deepseek-v4-pro"))

        val ds = ByokProvider(
            id = "deepseek",
            displayName = "DeepSeek",
            baseUrl = "https://api.deepseek.com",
            apiProtocol = "openai-completions",
            models = listOf("deepseek-flash", "deepseek-v4-pro"),
            defaultContextWindow = 1_048_576,
            defaultMaxTokens = 32_768
        )
        assertTrue(ds.supportsVision("deepseek-flash"))
        assertEquals("deepseek-flash", ds.models.first())
    }

}
