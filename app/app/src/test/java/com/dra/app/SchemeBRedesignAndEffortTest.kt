package com.dra.app

import com.dra.app.harness.BackendClientState
import com.dra.app.harness.BackendModelInfo
import com.dra.app.harness.OfficialBackendId
import com.dra.app.harness.OfficialBackendModels
import com.dra.app.ui.kit.DesktopVoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SchemeBRedesignAndEffortTest {

    @Test
    fun agyModelsOutput_foldsEffortVariantsIntoSingleLogicalModel() {
        val raw = """
            gemini-2.5-pro-high	Gemini 2.5 Pro (High)
            gemini-2.5-pro-low	Gemini 2.5 Pro (Low)
            gemini-2.5-pro-medium	Gemini 2.5 Pro (Medium)
            gemini-2.5-flash-none	Gemini 2.5 Flash
            qwen-max	Qwen Max
        """.trimIndent()

        val parsed = OfficialBackendModels.parseAntigravityModelsOutput(raw)
        assertEquals(3, parsed.size)

        val pro = parsed.first { it.id == "gemini-2.5-pro" }
        assertEquals("Gemini 2.5 Pro", pro.displayName)
        assertEquals(listOf("low", "medium", "high"), pro.supportedEfforts)
        assertEquals("gemini-2.5-pro-low", pro.effortModelIds["low"])
        assertEquals("gemini-2.5-pro-medium", pro.effortModelIds["medium"])
        assertEquals("gemini-2.5-pro-high", pro.effortModelIds["high"])
        assertTrue(pro.supportsReasoning)

        // Standalone model ending in -max must NOT be mangled.
        val qwen = parsed.first { it.id == "qwen-max" }
        assertEquals("Qwen Max", qwen.displayName)
        assertTrue(qwen.effortModelIds.isEmpty())
    }

    @Test
    fun resolveEffectiveModelAndEffort_mapsFoldedVariantIdAndClearsFlag() {
        val st = BackendClientState(
            id = OfficialBackendId.ANTIGRAVITY,
            signedIn = true,
            selectedModelId = "gemini-2.5-pro",
            models = listOf(
                BackendModelInfo(
                    id = "gemini-2.5-pro",
                    displayName = "Gemini 2.5 Pro",
                    supportedEfforts = listOf("low", "medium", "high"),
                    effortModelIds = mapOf(
                        "low" to "gemini-2.5-pro-low",
                        "medium" to "gemini-2.5-pro-medium",
                        "high" to "gemini-2.5-pro-high"
                    )
                ),
                BackendModelInfo(id = "plain-model", displayName = "Plain Model")
            )
        )
        assertEquals("gemini-2.5-pro-high" to "", OfficialBackendModels.resolveEffectiveModelAndEffort(st, "gemini-2.5-pro", "high"))
        assertEquals("gemini-2.5-pro-medium" to "", OfficialBackendModels.resolveEffectiveModelAndEffort(st, "gemini-2.5-pro", ""))
        assertEquals("plain-model" to "low", OfficialBackendModels.resolveEffectiveModelAndEffort(st, "plain-model", "low"))
    }

    @Test
    fun codexModelList_extractsSupportedEffortsFromObjectsAndStrings() {
        val json = """
            {
              "data": [
                {
                  "slug": "gpt-5.4",
                  "display_name": "GPT 5.4",
                  "context_window": 272000,
                  "is_default": true,
                  "supported_reasoning_levels": [
                    {"effort": "high", "description": "Deep"},
                    {"effort": "low", "description": "Fast"},
                    {"effort": "medium", "description": "Balanced"}
                  ]
                },
                {
                  "slug": "gpt-4.1-mini",
                  "display_name": "GPT 4.1 Mini",
                  "supports_reasoning": false
                }
              ]
            }
        """.trimIndent()
        val parsed = OfficialBackendModels.parseCodexModelsCache(json)
        assertEquals(2, parsed.size)
        assertEquals(listOf("low", "medium", "high"), parsed[0].supportedEfforts)
        assertTrue(parsed[0].supportsReasoning)
        assertFalse(parsed[1].supportsReasoning)
        assertTrue(parsed[1].supportedEfforts.isEmpty())
    }

    @Test
    fun statesPayload_roundTripsEffortsAndAutoFoldsLegacyAgyCache() {
        val legacy = mapOf(
            OfficialBackendId.ANTIGRAVITY to BackendClientState(
                id = OfficialBackendId.ANTIGRAVITY,
                signedIn = true,
                models = listOf(
                    BackendModelInfo(id = "gemini-neon-high", displayName = "Gemini Neon (High)"),
                    BackendModelInfo(id = "gemini-neon-low", displayName = "Gemini Neon (Low)")
                )
            )
        )
        val serialized = OfficialBackendModels.serializeStatesPayload(legacy)
        val rawMap = com.dra.app.harness.JsonCodec.parseOrNull(serialized) as? Map<*, *>
        val map = rawMap!!.entries.associate { it.key.toString() to it.value }
        val restored = OfficialBackendModels.parseStatesPayload(map)
        val agyModels = restored[OfficialBackendId.ANTIGRAVITY]!!.models
        assertEquals(1, agyModels.size)
        assertEquals("gemini-neon", agyModels[0].id)
        assertEquals(listOf("low", "high"), agyModels[0].supportedEfforts)
        assertEquals("gemini-neon-high", agyModels[0].effortModelIds["high"])
    }

    @Test
    fun desktopVoice_matchesTimeOfDayWithoutCrossTalk() {
        val lateZh = DesktopVoice.greetNow(zh = true, salt = "s1", hourOverride = 3, daySeedOverride = 20261226)
        assertFalse("3 AM must never say afternoon/morning: $lateZh", lateZh.contains("下午好") || lateZh.contains("上午好"))
        val noonEn = DesktopVoice.greetNow(zh = false, salt = "s1", hourOverride = 13, daySeedOverride = 20261226)
        assertTrue(noonEn.isNotBlank())
        val a = DesktopVoice.greetNow(zh = true, salt = "same", hourOverride = 15, daySeedOverride = 20261226)
        val b = DesktopVoice.greetNow(zh = true, salt = "same", hourOverride = 15, daySeedOverride = 20261226)
        assertEquals(a, b)
    }

    @Test
    fun backendRecoveryHelpers_classifyDshAndAgyErrorsAccurately() {
        assertTrue(com.dra.app.harness.OfficialBackendWarmPool.isDshSessionConflictError("""session "dra_sess_mxyrx249_2" already exists"""))
        assertTrue(com.dra.app.harness.OfficialBackendWarmPool.isDshSessionConflictError("SDK session is already open or opening: dra_s1"))
        assertTrue(com.dra.app.harness.OfficialBackendWarmPool.isDshSessionConflictError("failed to acquire session.lock"))
        assertFalse(com.dra.app.harness.OfficialBackendWarmPool.isDshSessionConflictError("HTTP 429 rate limit exceeded"))

        assertTrue(com.dra.app.harness.OfficialBackendWarmPool.isAgyStreamInputProtocolError("unknown flag: --effort"))
        assertTrue(com.dra.app.harness.OfficialBackendWarmPool.isAgyStreamInputProtocolError("unsupported stream-json input"))
        assertTrue(com.dra.app.harness.OfficialBackendWarmPool.isAgyStreamInputProtocolError("conversation already exists"))
        assertFalse(com.dra.app.harness.OfficialBackendWarmPool.isAgyStreamInputProtocolError("network timeout"))
    }

    @Test
    fun dshSdkLiveStreamPatch_isIdempotentAndPreservesUnknownSource() {
        val sample = "\t\tthis.disposers.push(ctx.on(\"session/event\", (session, event) => {\n" +
            "\t\t\tthis.transport.notify(\"session.event\", payload);\n" +
            "\t\t}));\n"
        val patchedOnce = com.dra.app.harness.LinuxContainerEngine.patchDshSdkServerJsSource(sample)
        assertTrue(patchedOnce != null && patchedOnce.contains("agent/assistant-stream"))
        assertTrue(patchedOnce!!.contains("session.stream"))
        val patchedTwice = com.dra.app.harness.LinuxContainerEngine.patchDshSdkServerJsSource(patchedOnce)
        assertEquals(patchedOnce, patchedTwice)
        assertEquals(null, com.dra.app.harness.LinuxContainerEngine.patchDshSdkServerJsSource("console.log('other');"))
    }

    @Test
    fun parseDshSdkNotification_streamsLiveDeltasWithoutDuplicatingSettledMessage() {
        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<com.dra.app.harness.ProcessStep>()
        val errBox = com.dra.app.harness.OfficialBackendEngine.AtomicStringBox()
        val usageAcc = OfficialBackendModels.UsageAccumulator()
        val streamState = com.dra.app.harness.OfficialBackendWarmPool.Companion.DshStreamState()

        val r1 = mapOf(
            "method" to "session.stream",
            "params" to mapOf("sessionId" to "s1", "chunkType" to "reasoning-delta", "text" to "Think ")
        )
        val r2 = mapOf(
            "method" to "session.stream",
            "params" to mapOf("sessionId" to "s1", "chunkType" to "reasoning-delta", "text" to "hard.")
        )
        val d1 = mapOf(
            "method" to "session.stream",
            "params" to mapOf("sessionId" to "s1", "chunkType" to "text-delta", "text" to "Hel")
        )
        val d2 = mapOf(
            "method" to "session.stream",
            "params" to mapOf("sessionId" to "s1", "chunkType" to "text-delta", "text" to "lo!")
        )
        assertEquals(null to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(r1, "s1", textSb, reasonSb, steps, "t1", errBox, usageAcc, streamState))
        assertEquals(null to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(r2, "s1", textSb, reasonSb, steps, "t1", errBox, usageAcc, streamState))
        assertEquals("Hel" to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(d1, "s1", textSb, reasonSb, steps, "t1", errBox, usageAcc, streamState))
        assertEquals("lo!" to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(d2, "s1", textSb, reasonSb, steps, "t1", errBox, usageAcc, streamState))

        // Settled assistant/message MUST NOT duplicate already-streamed reasoning/text
        val settled = mapOf(
            "method" to "session.event",
            "params" to mapOf(
                "sessionId" to "s1",
                "event" to mapOf(
                    "type" to "assistant/message",
                    "data" to mapOf(
                        "usage" to mapOf("inputTokens" to 10, "outputTokens" to 5),
                        "message" to mapOf(
                            "content" to listOf(
                                mapOf("type" to "reasoning", "text" to "Think hard."),
                                mapOf("type" to "text", "text" to "Hello!")
                            )
                        )
                    )
                )
            )
        )
        assertEquals(null to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(settled, "s1", textSb, reasonSb, steps, "t1", errBox, usageAcc, streamState))
        assertEquals("Hello!", textSb.toString())
        assertEquals("Think hard.", reasonSb.toString())
        assertEquals(10, usageAcc.promptTokens)
        assertEquals(5, usageAcc.completionTokens)

        // Second step after a tool call inserts a clean paragraph break
        val d3 = mapOf(
            "method" to "session.stream",
            "params" to mapOf("sessionId" to "s1", "chunkType" to "text-delta", "text" to "Done.")
        )
        assertEquals("\n\nDone." to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(d3, "s1", textSb, reasonSb, steps, "t1", errBox, usageAcc, streamState))
        assertEquals("Hello!\n\nDone.", textSb.toString())

        // Unpatched fallback (no session.stream before assistant/message) still emits settled text cleanly
        val fbText = StringBuilder()
        val fbReason = StringBuilder()
        val fbState = com.dra.app.harness.OfficialBackendWarmPool.Companion.DshStreamState()
        assertEquals("Hello!" to false, com.dra.app.harness.OfficialBackendWarmPool.parseDshSdkNotification(settled, "s1", fbText, fbReason, steps, "t2", errBox, usageAcc, fbState))
        assertEquals("Hello!", fbText.toString())
    }
}
