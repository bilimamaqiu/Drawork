package com.dra.app.harness

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V130ExtraCoverageTest {

    @Test
    fun officialBackendAuthHelpersCoverAllStatusAndErrorBranches() {
        assertTrue(OfficialBackendAuth.isCodexLoginStatusSignedIn(0, "Logged in using ChatGPT"))
        assertFalse(OfficialBackendAuth.isCodexLoginStatusSignedIn(0, "Not logged in"))
        assertFalse(OfficialBackendAuth.isCodexLoginStatusSignedIn(1, "Logged in using ChatGPT"))
        assertFalse(OfficialBackendAuth.isCodexLoginStatusSignedIn(0, "WARNING: foo\nERROR: bar"))

        assertTrue(OfficialBackendAuth.isAgyLoginStatusSignedIn(0, "Signed in as dev@example.com"))
        assertFalse(OfficialBackendAuth.isAgyLoginStatusSignedIn(0, "I1230 12:00:00.000 log line\nNot signed in"))
        assertFalse(OfficialBackendAuth.isAgyLoginStatusSignedIn(1, "Signed in"))

        assertEquals("codex login", OfficialBackendAuth.linuxLaunchLoginCommand(OfficialBackendId.CODEX))
        assertTrue(OfficialBackendAuth.linuxLaunchLoginCommand(OfficialBackendId.DSH).contains("dsh web"))
        assertTrue(OfficialBackendAuth.linuxLaunchLoginCommand(OfficialBackendId.ANTIGRAVITY).contains("agy login"))
        assertEquals("bash", OfficialBackendAuth.linuxLaunchLoginCommand(OfficialBackendId.DRAWORK))

        assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(false, httpCode = 401)).contains("401"))
        assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(false, httpCode = 400, error = "bad")).contains("400"))
        assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(false, httpCode = 500, error = "err")).contains("500"))
        assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(false, httpCode = 0, error = "timeout")).contains("timeout"))
    }

    @Test
    fun videoNetHelpersParsersAndProsConsHandleRealFormats() {
        assertEquals("dQw4w9WgXcQ", VideoNetHelpers.extractYoutubeVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", VideoNetHelpers.extractYoutubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5"))
        assertEquals("dQw4w9WgXcQ", VideoNetHelpers.extractYoutubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("", VideoNetHelpers.extractYoutubeVideoId("https://example.com/no-video"))

        assertEquals(1_500_000L, VideoNetHelpers.parseCompactMetric("1.5M"))
        assertEquals(12_300L, VideoNetHelpers.parseCompactMetric("12.3K"))
        assertEquals(2_000_000_000L, VideoNetHelpers.parseCompactMetric("2B"))
        assertEquals(420L, VideoNetHelpers.parseCompactMetric("420"))
        assertEquals(0L, VideoNetHelpers.parseCompactMetric("none"))

        val ig = VideoNetHelpers.parseInstagramOgCounts("""12.4K likes, 345 comments - creator_name on Instagram: "Hello world".""")
        assertEquals(12_400L, ig.likes)
        assertEquals(345L, ig.comments)
        assertEquals("creator_name", ig.author)
        assertEquals("Hello world", ig.caption)

        val html = """<html><head><title>Demo &amp; Test</title><meta property="og:title" content="OG Hello" /><meta content="Desc Val" name="description" /></head></html>"""
        assertEquals("Demo & Test", VideoNetHelpers.extractHtmlTitle(html))
        assertEquals("OG Hello", VideoNetHelpers.extractMetaTag(html, "og:title"))
        assertEquals("Desc Val", VideoNetHelpers.extractMetaTag(html, "description"))

        val (pros, cons) = VideoNetHelpers.deriveProsCons("How to build Android apps in 2026", 480L, 250_000L, 18_000L, 900L, "YouTube")
        assertTrue(pros.isNotEmpty() || cons.isNotEmpty())
        val (prosShort, consShort) = VideoNetHelpers.deriveProsCons(
            "A very long title designed specifically to exceed forty eight characters on mobile screens for testing",
            45L, 10_000L, 100L, 5L, "TikTok"
        )
        assertTrue(prosShort.isNotEmpty() && consShort.isNotEmpty())
    }

    @Test
    fun engineFsDocumentExportersAndCsvParserWorkEndToEnd() {
        val rows = EngineFs.parseCsvRows("name,note\n\"Alice, B\",\"hi \"\"there\"\"\"\nBob,ok")
        assertEquals(3, rows.size)
        assertEquals("Alice, B", rows[1][0])
        assertEquals("hi \"there\"", rows[1][1])

        val xlsxRows = listOf(listOf("Item", "Count", "Code"), listOf("Apple & <Pear>", "42", "00123"))
        val xlsx = EngineFs.writeXlsxBytes(xlsxRows)
        assertTrue(xlsx.size > 200)
        val parsedBack = EngineFs.parseXlsxRows(xlsx, "Sheet1")
        assertEquals(2, parsedBack.size)
        assertEquals("Apple & <Pear>", parsedBack[1][0])
        assertEquals("42", parsedBack[1][1])
        assertEquals("00123", parsedBack[1][2])
        assertTrue(EngineFs.extractOoxml("xlsx", xlsx).contains("Apple"))

        val docx = EngineFs.writeDocxBytes("Hello Drawork <v1.3>\u0000\u0007\nLine 2 & more")
        assertTrue(docx.size > 200)
        val docxTxt = EngineFs.extractOoxml("docx", docx)
        assertTrue(docxTxt.contains("Hello Drawork"))

        val pdf = EngineFs.writeSimplePdfBytes("Summary line one\nLine two (escaped)")
        assertTrue(String(pdf, Charsets.ISO_8859_1).startsWith("%PDF-"))

        assertEquals("A", EngineFs.excelColName(0))
        assertEquals("Z", EngineFs.excelColName(25))
        assertEquals("AA", EngineFs.excelColName(26))
        assertEquals("AG", EngineFs.excelColName(32))

        val patched = EngineFs.patchHtmlElementSource(
            """<h1 style="color: red">Old Title</h1>""",
            tag = "h1",
            oldText = "Old Title",
            newText = "New <Title> & More",
            stylePatch = mapOf("font-size" to "24px", "color" to "blue")
        )
        assertNotNull(patched)
        assertTrue(patched!!.contains("New &lt;Title&gt; &amp; More"))
        assertTrue(patched.contains("font-size: 24px"))
        assertTrue(patched.contains("color: blue"))

        val flexPatched = EngineFs.patchHtmlElementSource(
            "<p>Hello   world</p>",
            tag = "p",
            oldText = "Hello world",
            newText = "Hi there"
        )
        assertTrue(flexPatched!!.contains("Hi there"))
        assertNull(EngineFs.patchHtmlElementSource("<p>No match</p>", "div", "Missing", "X"))
    }

    @Test
    fun druleStoreBackupAndModelHelpersHandleCorruptionAndMissingFiles() {
        val dir = Files.createTempDirectory("dra_store_cov").toFile()
        try {
            val f = File(dir, "state.json")
            val s = DruleStore(f)
            assertEquals("Drule", s.snapshot().config.assistantName)
            s.update { it.copy(config = it.config.copy(assistantName = "First")) }
            s.update { it.copy(config = it.config.copy(assistantName = "Second")) }
            assertTrue(File(dir, "state.json.bak").isFile)
            assertEquals("Second", DruleStore(f).snapshot().config.assistantName)
            assertTrue(s.exportJson(redactSensitive = false).contains("Second"))

            // Corrupt main file: must recover from .bak AND rewrite main file
            f.writeText("NOT JSON", Charsets.UTF_8)
            val rec = DruleStore(f)
            assertEquals("First", rec.snapshot().config.assistantName)
            assertTrue(f.readText(Charsets.UTF_8).contains("First"))

            // Delete main file completely: still recovers from .bak
            f.delete()
            assertEquals("First", DruleStore(f).snapshot().config.assistantName)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun officialBackendModelsParseQuotasEffortsAndStreams() {
        val now = 1_767_000_000_000L
        val resetSec = (now / 1000L) + 7200L
        val codexQuota = OfficialBackendModels.parseCodexRateLimitsMap(
            mapOf(
                "plan_type" to "plus",
                "rate_limit" to mapOf(
                    "primary_window" to mapOf("used_percent" to 25, "resets_at" to resetSec, "limit_window_seconds" to 18000),
                    "secondary_window" to mapOf("used_percent" to 10, "resets_at" to resetSec + 86400, "limit_window_seconds" to 604800)
                )
            ),
            nowMs = now
        )
        assertNotNull(codexQuota)
        assertEquals(75, codexQuota!!.fiveHourLeftPct)
        assertEquals(90, codexQuota.weeklyLeftPct)
        assertTrue(codexQuota.formattedSummary().contains("5h 75%"))

        val codexProQuota = OfficialBackendModels.parseCodexRateLimitsMap(
            mapOf("rate_limit" to mapOf("primary_window" to mapOf("used_percent" to 40, "limit_window_seconds" to 604800))),
            nowMs = now
        )
        assertEquals(-1, codexProQuota!!.fiveHourLeftPct)
        assertEquals(60, codexProQuota.weeklyLeftPct)

        val agyJson = """{"plan":"Pro","windows":[{"name":"5h","remainingPercent":80,"resetIn":"2h10m"},{"name":"weekly","usedPercent":30,"resetIn":"3d5h"}]}"""
        val agySnap = OfficialBackendModels.parseAgyUsageOutput(agyJson, nowMs = now)
        assertNotNull(agySnap)
        assertEquals(80, agySnap!!.fiveHourLeftPct)
        assertEquals(70, agySnap.weeklyLeftPct)

        val agyText = "Plan: Ultra\n5-hour remaining: 65% resets in 1h30m\nWeekly used: 20% resets in 5d2h"
        val agyTextSnap = OfficialBackendModels.parseAgyUsageOutput(agyText, nowMs = now)
        assertEquals(65, agyTextSnap!!.fiveHourLeftPct)
        assertEquals(80, agyTextSnap.weeklyLeftPct)

        val agyModels = OfficialBackendModels.parseAntigravityModelsOutput(
            "I1230 10:00:00.123 log line\ngemini-2.5-pro-low\tGemini 2.5 Pro (Low)\ngemini-2.5-pro-high\tGemini 2.5 Pro (High)\n"
        )
        assertEquals(1, agyModels.size)
        assertEquals(listOf("low", "high"), agyModels[0].supportedEfforts)

        val state = BackendClientState(OfficialBackendId.ANTIGRAVITY, models = agyModels, selectedModelId = agyModels[0].id)
        val (resolvedId, effFlag) = OfficialBackendModels.resolveEffectiveModelAndEffort(state, agyModels[0].id, "high")
        assertEquals("gemini-2.5-pro-high", resolvedId)
        assertEquals("", effFlag)

        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox("")
        val err = OfficialBackendEngine.AtomicStringBox("")
        val usage = OfficialBackendModels.UsageAccumulator()
        val agyState = OfficialBackendModels.AgyStreamState()
        OfficialBackendModels.parseUnifiedStreamJsonLine("""{"event":"init","conversation_id":"c1"}""", textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState)
        OfficialBackendModels.parseUnifiedStreamJsonLine("""{"event":"thinking_delta","thinking_delta":"hmm "}""", textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState)
        OfficialBackendModels.parseUnifiedStreamJsonLine("""{"event":"step_update","step_index":1,"tool_name":"shell","status":"running","input":"ls"}""", textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState)
        OfficialBackendModels.parseUnifiedStreamJsonLine("""{"event":"step_update","step_index":1,"tool_name":"shell","status":"done","summary":"ok","response":"Hi!"}""", textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState)
        OfficialBackendModels.parseUnifiedStreamJsonLine("""{"event":"result","result":{"status":"success","response":"Hi! Done.","usage":{"input_tokens":10,"output_tokens":5}}}""", textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState)
        assertEquals("c1", sid.value)
        assertEquals("Hi! Done.", textOut.toString())
        assertEquals("hmm ", reasonOut.toString())
        assertTrue(agyState.completedCleanly)
        assertEquals(15, usage.totalTokens)
        assertTrue(steps.single().done && steps.single().ok)

        val dshText = StringBuilder()
        val dshReason = StringBuilder()
        val dshSteps = mutableListOf<ProcessStep>()
        val dshSid = OfficialBackendEngine.AtomicStringBox("")
        val dshErr = OfficialBackendEngine.AtomicStringBox("")
        OfficialBackendModels.parseDshJsonlStreamLine("""{"type":"session","sessionId":"s1"}""", dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
        OfficialBackendModels.parseDshJsonlStreamLine("""{"type":"thinking","delta":"think"}""", dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
        OfficialBackendModels.parseDshJsonlStreamLine("""{"type":"tool_call","id":"tc1","name":"read","arguments":{"p":"a"}}""", dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
        OfficialBackendModels.parseDshJsonlStreamLine("""{"type":"tool_result","id":"tc1","name":"read","status":"completed","output":"ok"}""", dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
        OfficialBackendModels.parseDshJsonlStreamLine("""{"type":"text","delta":"Hello "}""", dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
        OfficialBackendModels.parseDshJsonlStreamLine("""{"type":"final","text":"Hello world"}""", dshText, dshReason, dshSteps, "t2", dshSid, dshErr)
        assertEquals("s1", dshSid.value)
        assertEquals("Hello world", dshText.toString())
        assertEquals("think", dshReason.toString())
        assertTrue(dshSteps.single().done && dshSteps.single().ok)

        assertTrue(OfficialBackendModels.sanitizeFallbackRawCliOutput("{\"event\":\"init\"}\nwarning: --mode auto is not available\nReal output").contains("Real output"))
        assertFalse(OfficialBackendModels.sanitizeFallbackRawCliOutput("{\"event\":\"init\"}\nReal output").contains("init"))
    }

    @Test
    fun groupChatStateAndPayloadSerializationEdgeCases() {
        assertNull(GroupContextSynchronizer.fromMap(null))
        val gs = GroupChatState(
            mode = GroupMode.MENTION,
            druleBridgeAuthorized = false,
            members = listOf(
                GroupMemberSlot("codex", "m1", role = GroupMemberRole.WRITER),
                GroupMemberSlot("drule", "m2", role = GroupMemberRole.REVIEWER)
            )
        )
        assertEquals(listOf("codex"), GroupContextSynchronizer.resolveTargets(gs, "hello without mention"))
        assertEquals(listOf("codex"), GroupContextSynchronizer.resolveTargets(gs, "@all hi"))
        assertTrue(GroupContextSynchronizer.parseMentions("contact a@b.com `code @codex`", gs.members, false).isEmpty())
        val slept = GroupContextSynchronizer.applyLruSleep(gs.members, maxActiveWarm = 1, protectedBackendIds = setOf("codex"))
        assertEquals(2, slept.size)
        val (afterFail, _) = GroupContextSynchronizer.appendEntry(gs, "user", "You", "go")
        val failedState = GroupContextSynchronizer.recordTurnOutcome(afterFail, "codex", 1, succeeded = false, error = "e1", ttftMs = 0, genMs = 0, completionTokens = 0)
        assertEquals(1, failedState.member("codex")?.consecutiveFailures)
        assertEquals(0, failedState.member("codex")?.lastDeliveredSeq)
        val cancelledState = GroupContextSynchronizer.recordTurnOutcome(failedState, "codex", 1, succeeded = false, error = "Cancelled", ttftMs = 0, genMs = 0, completionTokens = 0, cancelled = true)
        assertEquals(1, cancelledState.member("codex")?.consecutiveFailures)
        assertEquals(0, cancelledState.member("codex")?.lastDeliveredSeq)

        val roundtripMap = GroupContextSynchronizer.toMap(cancelledState)
        val restored = GroupContextSynchronizer.fromMap(roundtripMap)
        assertNotNull(restored)
        assertEquals(cancelledState.mode, restored!!.mode)
        assertEquals(2, restored.members.size)

        val ser = OfficialBackendModels.serializeStatesPayload(
            mapOf(
                OfficialBackendId.CODEX to BackendClientState(
                    id = OfficialBackendId.CODEX,
                    installed = true,
                    signedIn = true,
                    models = listOf(BackendModelInfo("gpt-5", "GPT-5", 200_000, supportedEfforts = listOf("low", "high")))
                )
            )
        )
        val parsed = OfficialBackendModels.parseStatesPayload(JsonCodec.parseMap(ser))
        assertEquals("gpt-5", parsed[OfficialBackendId.CODEX]?.models?.single()?.id)
    }

    @Test
    fun jsonCodecAndPhoneHttpHelperEdgeCases() {
        val raw = """{"a":1,"b":[true,null,"x"],"c":{"nested":"ok"}}"""
        val map = JsonCodec.parseMap(raw)
        assertEquals(1, HarnessCore.mapInt(map, "a", 0))
        assertEquals("ok", HarnessCore.mapStr(map["c"] as Map<*, *>, "nested"))
        assertTrue(JsonCodec.write(map).contains("\"nested\":\"ok\""))
        assertNull(JsonCodec.parseOrNull("{invalid"))
        assertEquals("safe_name", HarnessCore.safeName("safe/name", "fb"))
        assertTrue(HarnessCore.badName(".."))
        assertTrue(HarnessCore.badName("a/b"))
        assertFalse(HarnessCore.badName("notes.md"))
        assertNotNull(HarnessCore.safeUrlWithPolicy("http://127.0.0.1:8080/mcp", allowLoopbackPort = 8080))
        assertNotNull(HarnessCore.safeUrlWithPolicy("http://192.168.1.5:11434/v1", allowPrivateLan = true))
        assertNull(HarnessCore.safeUrlWithPolicy("http://169.254.169.254/latest", allowPrivateLan = true))
        assertTrue(OfficialBackendModels.formatResetCountdown("2h15m").contains("2h"))
        assertEquals("", OfficialBackendModels.formatResetCountdown(0L))
    }

    @Test
    fun serverSocketLoopbackHttpSecuritySmoke() {
        assertNull(DraworkKernelMcpServer.currentUrl())
        assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":9,"method":"tools/list"}""")!!.contains("run_python"))
        assertNull(HarnessCore.safeUrlWithPolicy("http://127.0.0.1:9999/mcp", allowLoopbackPort = 8080))
        assertNull(HarnessCore.safeUrlWithPolicy("http://10.0.0.5:11434/v1", allowPrivateLan = false))
        assertNull(HarnessCore.safeUrlWithPolicy("ftp://8.8.8.8/file"))
    }
}
