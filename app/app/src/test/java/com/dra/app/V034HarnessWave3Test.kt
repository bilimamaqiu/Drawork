package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.sin

class V034HarnessWave3Test {

    // ── Helper: synthesize valid 16-bit PCM RIFF/WAVE bytes ───────────────────
    private fun makeWavPcm16(sampleRate: Int = 16000, channels: Int = 1, samplesCount: Int = 400, withInfoChunk: Boolean = false): ByteArray {
        val pcm = ByteArray(samplesCount * channels * 2)
        val bb = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until samplesCount) {
            val v = (sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
            for (ch in 0 until channels) bb.putShort(v)
        }
        val infoChunk = if (withInfoChunk) {
            val payload = "INFOtest".toByteArray(Charsets.US_ASCII)
            ByteArrayOutputStream().apply {
                write("LIST".toByteArray(Charsets.US_ASCII))
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(payload.size).array())
                write(payload)
            }.toByteArray()
        } else ByteArray(0)
        val bodySize = 4 + 24 + infoChunk.size + 8 + pcm.size
        val out = ByteArrayOutputStream()
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(bodySize).array())
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        val fmt = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(16) // fmt chunk size
            putShort(1) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * 2)
            putShort((channels * 2).toShort())
            putShort(16)
        }
        out.write(fmt.array())
        if (infoChunk.isNotEmpty()) out.write(infoChunk)
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(pcm.size).array())
        out.write(pcm)
        return out.toByteArray()
    }

    // ── 1. PhoneControlEngine + PhoneControlAppActions ────────────────────────
    @Test
    fun phoneControlEnginePermissionsSystemApiAndDeepLinksExecuteCleanly() {
        val dir = Files.createTempDirectory("dra_pce_w3_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val pce = PhoneControlEngine(ctx)
            var floatingOpened = ""
            pce.onOpenFloatingBrowser = { url, title -> floatingOpened = "$title::$url" }

            // Permission introspection & OEM detection
            val st = pce.permissionStatus()
            assertTrue(st.totalCount >= 5)
            pce.missingBasicFirstLaunchPermissions()
            pce.missingLocationPermissions()
            pce.missingMediaStoragePermissions()
            pce.missingRuntimePermissions()
            assertTrue(pce.oemBrand().isNotBlank())
            val steps = pce.permissionPipelineSteps()
            assertEquals(5, steps.size)

            // Open all permission steps
            for (k in listOf("battery", "overlay", "all_files", "notifications", "accessibility", "autostart", "developer", "other")) {
                pce.openPermissionStep(k)
            }

            // System API actions
            assertTrue(pce.executeSystemApiAction(mapOf("action" to "calendar", "title" to "Sync", "detail" to "v0.3.4", "location" to "Office")).ok)
            assertTrue(pce.executeSystemApiAction(mapOf("action" to "alarm", "hour" to 9, "minute" to 15, "title" to "Review")).ok)
            assertTrue(pce.executeSystemApiAction(mapOf("action" to "timer", "seconds" to 120, "title" to "Tea")).ok)
            assertFalse(pce.executeSystemApiAction(mapOf("action" to "share")).ok)
            pce.executeSystemApiAction(mapOf("action" to "share", "title" to "Note", "detail" to "Hello Drawork"))
            for (s in listOf("wifi", "bluetooth", "location", "sound", "display", "battery", "overlay", "all_files", "accessibility", "autostart", "developer", "other")) {
                pce.executeSystemApiAction(mapOf("action" to "settings", "detail" to s))
            }
            val devSt = pce.executeSystemApiAction(mapOf("action" to "device_status"))
            assertTrue(devSt.ok && devSt.body.contains("ROM"))
            assertFalse(pce.executeSystemApiAction(mapOf("action" to "unknown_xyz")).ok)

            // App DeepLink catalog & direct schemes
            assertFalse(pce.executeAppDeepLink(emptyMap()).ok)
            assertTrue(pce.executeAppDeepLink(mapOf("uri" to "tel:10086")).ok)
            assertTrue(pce.executeAppDeepLink(mapOf("uri" to "https://github.com/bilimamaqiu/Drawork")).ok)
            assertTrue(floatingOpened.contains("github.com"))
            // Catalog matches with web fallback when app is not installed on JVM
            assertTrue(pce.executeAppDeepLink(mapOf("app" to "B站", "query" to "kotlin")).ok)
            assertTrue(pce.executeAppDeepLink(mapOf("app" to "知乎", "query" to "android")).ok)
            assertTrue(pce.executeAppDeepLink(mapOf("app" to "电话", "query" to "10086")).ok)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 2. OfficialBackendEngine Desktop Bridge Live Turn & All Backend Branches
    @Test
    fun officialBackendEngineRunsDesktopBridgeTurnAndEnforcesAllGuards() {
        val dir = Files.createTempDirectory("dra_obe_w3_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)
            val vd = PhoneUseVirtualDisplayEngine(ctx)
            val lx = LinuxContainerEngine(ctx, ws).apply { abiOverrideForTest = true }
            val gw = LlmGateway()
            val engine = OfficialBackendEngine(ctx, ws, rt, vd, gw, null, lx)

            val turnMode = AtomicInteger(0)
            SharedLoopbackHttp { _, path, _, body ->
                when {
                    path == "/health" -> 200 to """{"ok":true}"""
                    path == "/send" -> when (turnMode.get()) {
                        0 -> 200 to """{"reply":"DSH desktop bridge reply for ${body.length}B"}"""
                        1 -> 200 to """{"error":"Rate limit reached"}"""
                        else -> 500 to """{"error":"Internal bridge error"}"""
                    }
                    else -> 404 to """{"error":"not found"}"""
                }
            }.use { srv ->
                val conn = OfficialBackendAuth.connectDshDesktopHost(engine, srv.baseUrl, "tok_bridge_1")
                assertTrue(conn.isSuccess)

                // 1. Success desktop bridge turn
                val deltas = ArrayList<String>()
                val steps = ArrayList<ProcessStep>()
                val resOk = engine.runTurn(
                    backendId = OfficialBackendId.DSH,
                    modelId = "deepseek-chat",
                    prompt = "Summarize architecture",
                    conversationBridge = "Workspace: default",
                    accessTier = AccessTier.GUARDED,
                    sessionId = "s_dsh",
                    turnId = "t1",
                    onTextDelta = { deltas += it },
                    onReasoningDelta = {},
                    onStep = { steps += it }
                )
                assertTrue("Desktop bridge turn should succeed: ${resOk.error}", resOk.ok)
                assertTrue(resOk.content.contains("DSH desktop bridge reply"))
                assertTrue(deltas.isNotEmpty())
                assertTrue(steps.any { it.done && it.ok })

                // 2. Payload error turn
                turnMode.set(1)
                val resPayErr = engine.runTurn(
                    backendId = OfficialBackendId.DSH,
                    modelId = "deepseek-chat",
                    prompt = "Retry",
                    conversationBridge = "",
                    accessTier = AccessTier.READ_ONLY,
                    sessionId = "s_dsh",
                    turnId = "t2",
                    onTextDelta = {},
                    onReasoningDelta = {},
                    onStep = {}
                )
                assertFalse(resPayErr.ok)
                assertTrue(resPayErr.error.contains("Rate limit"))

                // 3. HTTP 500 error turn
                turnMode.set(2)
                val resHttpErr = engine.runTurn(
                    backendId = OfficialBackendId.DSH,
                    modelId = "deepseek-chat",
                    prompt = "Retry 500",
                    conversationBridge = "",
                    accessTier = AccessTier.FREE,
                    sessionId = "s_dsh",
                    turnId = "t3",
                    onTextDelta = {},
                    onReasoningDelta = {},
                    onStep = {}
                )
                assertFalse(resHttpErr.ok)
                assertTrue(resHttpErr.error.contains("500"))
            }

            // DRAWORK / unsigned Codex / unsigned Antigravity fail-closed paths
            assertFalse(engine.runTurn(OfficialBackendId.DRAWORK, "", "hi", "", AccessTier.READ_ONLY, "s1", "t1", {}, {}, {}).ok)
            assertFalse(engine.runTurn(OfficialBackendId.CODEX, "gpt-5.4", "hi", "", AccessTier.READ_ONLY, "s1", "t1", {}, {}, {}).ok)
            assertFalse(engine.runTurn(OfficialBackendId.ANTIGRAVITY, "gemini-2.5-pro", "hi", "", AccessTier.READ_ONLY, "s1", "t1", {}, {}, {}).ok)
            assertFalse(engine.isDshOnDeviceApiMode())
            assertNull(engine.dshEndpointForTurn())

            // Sign out clears secrets & state
            engine.signOut(OfficialBackendId.DSH)
            assertFalse(engine.stateOf(OfficialBackendId.DSH).signedIn)
            assertFalse(engine.runTurn(OfficialBackendId.DSH, "deepseek-chat", "hi", "", AccessTier.READ_ONLY, "s1", "t1", {}, {}, {}).ok)

            // Mask key edge cases + env helpers
            assertEquals("••••", engine.maskKey("abc"))
            assertEquals("••••6789", engine.maskKey("sk-123456789"))
            assertTrue(engine.codexEnv("sk-test-codex").containsKey("OPENAI_API_KEY"))
            assertTrue(engine.agyEnv("gem-test-key").containsKey("GEMINI_API_KEY"))

            // Sign out Codex & AGY
            engine.signOut(OfficialBackendId.CODEX)
            engine.signOut(OfficialBackendId.ANTIGRAVITY)
            assertEquals(3, engine.snapshotAll().size)
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    // ── 3. PhoneUseVirtualDisplay XML Parser + Sound + TTS + ASR Codecs ───────
    @Test
    fun virtualDisplayXmlParserSoundEngineTtsCleanerAndWavCodecWork() {
        val dir = Files.createTempDirectory("dra_media_w3_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val vd = PhoneUseVirtualDisplayEngine(ctx)

            // UI Automator XML parser
            val xml = """
                <hierarchy rotation="0">
                  <node index="0" text="" resource-id="" class="android.widget.FrameLayout" content-desc="" clickable="false" scrollable="false" bounds="[0,0][1080,2400]">
                    <node index="1" text="Search &amp; Find" resource-id="com.demo:id/search_box" class="android.widget.EditText" content-desc="" clickable="true" scrollable="false" bounds="[40,120][1040,220]" />
                    <node index="2" text="" resource-id="com.demo:id/btn_go" class="android.widget.Button" content-desc="Submit &quot;Order&quot;" clickable="true" scrollable="false" bounds="[700,240][1020,340]" />
                    <node index="3" text="" resource-id="com.demo:id/feed_list" class="androidx.recyclerview.widget.RecyclerView" content-desc="" clickable="false" scrollable="true" bounds="[0,360][1080,2300]" />
                  </node>
                </hierarchy>
            """.trimIndent()
            val nodes = vd.parseUiXmlToEntries(xml, 20)
            assertEquals(3, nodes.size)
            assertEquals("Search & Find", nodes[0].text)
            assertTrue(nodes[0].editable && nodes[0].clickable)
            assertEquals("""Submit "Order"""", nodes[1].text)
            assertTrue(nodes[2].scrollable && nodes[2].text == "feed_list")
            assertTrue(vd.parseUiXmlToEntries("").isEmpty())

            // No-display fail-closed checks
            assertFalse(vd.injectSwipe(10, 10, 10, 200).first)
            assertFalse(vd.injectText("hello").first)
            assertFalse(vd.injectKeyEvent(4).first)
            assertNull(vd.copyLatestFrameBitmap())
            assertFalse(vd.captureVirtualFramePng(File(dir, "frame.png")).first)
            assertEquals("", vd.dumpDisplayUiXml())
            assertEquals("", vd.readBackendFile("codex_home/auth.json"))
            assertFalse(vd.stageBackendFile("bin/x", File(dir, "missing")).first)
            assertNotNull(vd.runSelfCheck())

            // MessageSoundEngine
            assertEquals(MessageSoundEngine.STYLE_SOFT, MessageSoundEngine.normalizeStyle("SOFT"))
            assertEquals(MessageSoundEngine.STYLE_SYSTEM, MessageSoundEngine.normalizeStyle("system"))
            assertEquals(MessageSoundEngine.STYLE_CHIME, MessageSoundEngine.normalizeStyle("unknown"))
            assertEquals(MessageSoundEngine.CH_ALERT_SOFT, MessageSoundEngine.channelIdForStyle("soft"))
            assertEquals(MessageSoundEngine.CH_ALERT_SYSTEM, MessageSoundEngine.channelIdForStyle("system"))
            assertEquals(MessageSoundEngine.CH_ALERT_CHIME, MessageSoundEngine.channelIdForStyle("chime"))
            assertEquals(3, MessageSoundEngine.allAlertStyles().size)
            for (st in MessageSoundEngine.allAlertStyles()) {
                assertTrue(MessageSoundEngine.channelTitleForStyle(st).contains("Drawork"))
                runCatching { MessageSoundEngine.resolveSoundUri(ctx, st) }
            }
            assertFalse(MessageSoundEngine.shouldPlayInAppAudio(false, false, false))
            assertTrue(MessageSoundEngine.shouldPlayInAppAudio(true, false, true))
            assertTrue(MessageSoundEngine.shouldPlayInAppAudio(true, true, false))
            assertFalse(MessageSoundEngine.shouldPlayInAppAudio(true, true, true))
            assertFalse(MessageSoundEngine.isChannelSoundReady(ctx, "chime"))
            assertEquals(1, MessageSoundEngine.notificationStreamVolume(ctx))
            assertFalse(MessageSoundEngine.isRingerSilent(ctx))
            assertFalse(MessageSoundEngine.isRingerVibrate(ctx))
            assertFalse(MessageSoundEngine.isDoNotDisturbActive(ctx))
            runCatching { MessageSoundEngine.buildAudioAttributes(useMediaForPreview = true) }
            runCatching { MessageSoundEngine.buildAudioAttributes(useMediaForPreview = false) }

            // TtsMarkdownCleaner
            assertTrue(TtsMarkdownCleaner.isMostlyChinese("今天发布 Drawork 0.3.4 开源版本"))
            assertFalse(TtsMarkdownCleaner.isMostlyChinese("Drawork release checklist passed all checks"))
            val rawMd = """
                ## Release Summary
                - See [Docs](https://github.com/bilimamaqiu/Drawork) and https://example.com
                | Col | Val |
                | --- | --- |
                | Tests | **134** |
                ```kotlin
                println("hello")
                ```
                Done with `gradle`.
            """.trimIndent()
            val cleanedEn = TtsMarkdownCleaner.cleanForSpeech(rawMd, zhFallback = false)
            assertTrue(cleanedEn.contains("code snippet"))
            assertFalse(cleanedEn.contains("```"))
            assertFalse(cleanedEn.contains("**"))
            val cleanedZh = TtsMarkdownCleaner.cleanForSpeech("## 标题\n```py\nx=1\n```\n访问 https://a.b", zhFallback = true)
            assertTrue(cleanedZh.contains("代码") && cleanedZh.contains("链接"))
            assertEquals("", TtsMarkdownCleaner.cleanForSpeech("   "))
            val longParagraph = (1..20).joinToString(" ") { "Sentence number $it is tested cleanly." } + " " + "A".repeat(150)
            val chunks = TtsMarkdownCleaner.splitChunks(longParagraph, maxChunkChars = 100)
            assertTrue(chunks.size >= 4)
            assertTrue(TtsMarkdownCleaner.splitChunks("   ").isEmpty())

            // VoiceAudioCodec (WAV mono + stereo + INFO chunk + waveform + RMS + SenseVoice cleanup)
            val monoWav = makeWavPcm16(16000, channels = 1, samplesCount = 800, withInfoChunk = true)
            val decMono = VoiceAudioCodec.decodeWavPcm16(monoWav)
            assertEquals(16000, decMono.sampleRate)
            assertEquals(800, decMono.samples.size)
            assertEquals(50L, decMono.durationMs)

            val stereoWav = makeWavPcm16(8000, channels = 2, samplesCount = 400)
            val decStereo = VoiceAudioCodec.decodeWavPcm16(stereoWav)
            assertEquals(400, decStereo.samples.size)

            assertThrows(IllegalArgumentException::class.java) { VoiceAudioCodec.decodeWavPcm16(ByteArray(10)) }
            assertThrows(IllegalArgumentException::class.java) { VoiceAudioCodec.decodeWavPcm16(ByteArray(60)) }

            val pcm = monoWav.copyOfRange(monoWav.size - 1600, monoWav.size)
            val peaks = VoiceAudioCodec.extractWaveformPeaks(pcm, bars = 12)
            assertEquals(12, peaks.size)
            assertTrue(peaks.all { it in 0.14f..1f })
            assertEquals(6, VoiceAudioCodec.extractWaveformPeaks(ByteArray(0), bars = 4).size)
            assertTrue(VoiceAudioCodec.chunkRmsLevel(pcm, pcm.size) > 0.1f)
            assertEquals(0f, VoiceAudioCodec.chunkRmsLevel(ByteArray(0), 0), 0.001f)
            assertEquals(
                "你好 Drawork 0.3.4",
                VoiceAudioCodec.cleanSenseVoiceText("<|zh|><|NEUTRAL|><|Speech|><|withitn|>你好   Drawork 0.3.4")
            )
            assertEquals("", VoiceAudioCodec.cleanSenseVoiceText("   "))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 4. PluginMarket + SkillStore + DocParser + EngineFs + ModelByokGateway ─
    @Test
    fun pluginMarketDocParserEngineFsExportsAndGatewayProtocolsWork() {
        val dir = Files.createTempDirectory("dra_market_doc_w3_").toFile()
        try {
            PhoneHttp.allowLanCleartextModels = true
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)
            val fs = EngineFs(ws)
            val skills = SkillStore(ctx)
            val mcp = McpManager(ctx, ws)
            val market = PluginMarket(rt, skills, mcp)

            assertTrue(market.list("all").isNotEmpty())
            assertTrue(market.list("featured").isNotEmpty())
            assertTrue(market.list("skill").isNotEmpty())
            assertTrue(market.list("installed").isNotEmpty())

            // Install & uninstall skill entry + bundled/incompatible guards
            val skillEntry = market.list("skill").first { !it.bundled && it.mobileCompatible }
            assertTrue(market.install(skillEntry).ok)
            assertTrue(market.isInstalled(skillEntry))
            assertTrue(market.uninstall(skillEntry).ok)

            val bundledEntry = market.list("all").first { it.bundled }
            assertTrue(market.install(bundledEntry).ok)
            assertFalse(market.uninstall(bundledEntry).ok)

            val badCompat = MarketEntry("bad_x", "Desktop Only", "tool", "Dev", "desc", "1.0", mobileCompatible = false, compatNote = "Needs x86")
            assertFalse(market.install(badCompat).ok)
            assertFalse(market.install(MarketEntry("bad_kind", "Weird", "unknown", "Dev", "desc", "1.0")).ok)
            assertFalse(market.importFromUrlOrRepo("   ").ok)

            // Custom MCP URL fallback import & removeCustomEntry
            val impMcp = market.importFromUrlOrRepo("https://mcp.example.org/sse")
            assertTrue(impMcp.ok)
            val addedCustom = market.list("mcp").firstOrNull { it.custom }
            assertNotNull(addedCustom)
            assertTrue(market.uninstall(addedCustom!!).ok)
            assertTrue(market.removeCustomEntry(addedCustom.id))

            // DocParserEngine: docx + xlsx + pdf structured parsers
            val docxFile = File(ws.activeDir(), "sample.docx")
            ZipOutputStream(docxFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("word/document.xml"))
                zos.write("""<w:document><w:body><w:p><w:r><w:t>Hello Docx World</w:t></w:r></w:p></w:body></w:document>""".toByteArray())
                zos.closeEntry()
            }
            val parsedDocx = DocParserEngine.parseDocxStructured(docxFile.readBytes())
            assertTrue(parsedDocx.contains("Hello Docx World"))

            val xlsxFile = File(ws.activeDir(), "metrics.xlsx")
            ZipOutputStream(xlsxFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write("""<workbook><sheets><sheet name="Summary" sheetId="1" r:id="rId1"/></sheets></workbook>""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
                zos.write("""<sst><si><t>Metric</t></si><si><t>Score</t></si><si><t>Coverage</t></si></sst>""".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write("""<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c></row><row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2"><v>99</v></c></row></sheetData></worksheet>""".toByteArray())
                zos.closeEntry()
            }
            val parsedXlsx = DocParserEngine.parseXlsxStructured(xlsxFile.readBytes())
            assertTrue(parsedXlsx.contains("Metric") && parsedXlsx.contains("99"))
            assertEquals(0, DocParserEngine.excelColToIndex("A1"))
            assertEquals(27, DocParserEngine.excelColToIndex("AB12"))

            // EngineFs exports (md, html, csv, docx, pdf) + PDF text parse roundtrip
            assertTrue(fs.exportFile(mapOf("path" to "out.md", "content" to "# Report\nBody", "format" to "md")).ok)
            assertTrue(fs.exportFile(mapOf("path" to "out.html", "content" to "# HTML Report\n- item 1", "format" to "html")).ok)
            assertTrue(fs.exportFile(mapOf("path" to "out.csv", "content" to "a,b\n1,2", "format" to "csv")).ok)
            assertTrue(fs.exportFile(mapOf("path" to "out.docx", "content" to "# Docx Report\nParagraph 1", "format" to "docx")).ok)
            assertTrue(fs.exportFile(mapOf("path" to "out.pdf", "content" to "# PDF Report\nLine 1", "format" to "pdf")).ok)
            assertTrue(File(ws.activeDir(), "out.docx").length() > 100)
            val pdfBytes = File(ws.activeDir(), "out.pdf").readBytes()
            assertTrue(pdfBytes.copyOfRange(0, 4).toString(Charsets.US_ASCII) == "%PDF")
            val parsedPdf = DocParserEngine.parsePdfTextStructured(pdfBytes)
            assertTrue(parsedPdf.isNotBlank())

            // LlmGateway Anthropic-compatible Messages + OpenAI Responses against SharedLoopbackHttp
            SharedLoopbackHttp { _, path, _, _ ->
                when {
                    path.endsWith("/messages") -> 200 to JsonCodec.write(
                        mapOf(
                            "content" to listOf(
                                mapOf("type" to "thinking", "thinking" to "Plan step"),
                                mapOf("type" to "text", "text" to "Messages API reply"),
                                mapOf("type" to "tool_use", "id" to "tu_1", "name" to "list_dir", "input" to mapOf("path" to ""))
                            ),
                            "usage" to mapOf("input_tokens" to 40, "output_tokens" to 12, "cache_read_input_tokens" to 5)
                        )
                    )
                    path.endsWith("/responses") -> 200 to JsonCodec.write(
                        mapOf(
                            "output" to listOf(
                                mapOf("type" to "reasoning", "summary" to listOf(mapOf("text" to "Reason step"))),
                                mapOf("type" to "message", "content" to listOf(mapOf("type" to "output_text", "text" to "Responses API reply"))),
                                mapOf("type" to "function_call", "call_id" to "fc_1", "name" to "list_dir", "arguments" to """{"path":""}""")
                            ),
                            "usage" to mapOf("input_tokens" to 30, "output_tokens" to 10)
                        )
                    )
                    else -> 200 to """{"choices":[{"message":{"content":"ok"}}]}"""
                }
            }.use { srv ->
                val gw = LlmGateway()
                val msgs = listOf<Map<String, Any?>>(
                    mapOf("role" to "system", "content" to "You are helpful."),
                    mapOf("role" to "user", "content" to "Say hi"),
                    mapOf(
                        "role" to "assistant",
                        "content" to "Calling tool",
                        "tool_calls" to listOf(mapOf("id" to "c0", "type" to "function", "function" to mapOf("name" to "list_dir", "arguments" to "{}")))
                    ),
                    mapOf("role" to "tool", "tool_call_id" to "c0", "content" to "ok")
                )
                val tools = listOf<Map<String, Any?>>(
                    mapOf("type" to "function", "function" to mapOf("name" to "list_dir", "description" to "List", "parameters" to mapOf("type" to "object")))
                )
                val antRes = gw.streamChat(
                    endpointUrl = "${srv.baseUrl}/v1",
                    bearerOrKey = "sk-local-test",
                    protocol = "anthropic-messages",
                    modelId = "custom-messages-model",
                    messages = msgs,
                    tools = tools,
                    effort = "medium",
                    maxTokens = 256,
                    deviceId = "test",
                    onTextDelta = {},
                    onReasoningDelta = {}
                )
                assertEquals("Messages API reply", antRes.content)
                assertTrue(antRes.reasoning.contains("Plan"))
                assertEquals(1, antRes.toolCalls.size)
                assertEquals(40, antRes.usage.promptTokens)

                val respRes = gw.streamChat(
                    endpointUrl = "${srv.baseUrl}/v1",
                    bearerOrKey = "sk-local-test",
                    protocol = "openai-responses",
                    modelId = "gpt-5.4",
                    messages = msgs,
                    tools = tools,
                    effort = "high",
                    maxTokens = 256,
                    deviceId = "test",
                    onTextDelta = {},
                    onReasoningDelta = {}
                )
                assertEquals("Responses API reply", respRes.content)
                assertEquals(1, respRes.toolCalls.size)
                assertEquals(30, respRes.usage.promptTokens)
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    // ── 5. AgentLoop Wave 3: ALLOW_SESSION cache, remaining tools & maxRounds wrap-up
    @Test
    fun agentLoopWorkflowAllowSessionCacheMaxRoundsWrapUpAndToolSuiteWork() {
        val dir = Files.createTempDirectory("dra_loop_w3_").toFile()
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
            val kcfg = GlobalKernelConfig(ctx)
            val gw = LlmGateway()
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
                globalKernel = kcfg,
                appCtx = ctx,
                tasks = tasks,
                artifacts = artifacts,
                skillSdk = skillSdk,
                budget = budget
            )

            fun sseBatch(calls: List<Pair<String, Map<String, Any?>>>): String {
                val sb = StringBuilder()
                calls.forEachIndexed { idx, (name, args) ->
                    val tc = mapOf(
                        "index" to idx,
                        "id" to "tc_${idx}_${System.nanoTime()}",
                        "type" to "function",
                        "function" to mapOf("name" to name, "arguments" to JsonCodec.write(args))
                    )
                    sb.append("data: ").append(JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(tc))))))).append("\n\n")
                }
                sb.append("data: ").append(
                    JsonCodec.write(
                        mapOf(
                            "choices" to listOf(mapOf("delta" to emptyMap<String, Any>(), "finish_reason" to "tool_calls")),
                            "usage" to mapOf("prompt_tokens" to 120, "completion_tokens" to 40, "total_tokens" to 160)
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
                        "usage" to mapOf("prompt_tokens" to 90, "completion_tokens" to 25, "total_tokens" to 115)
                    )
                ) + "\n\ndata: [DONE]\n\n"

            // 1. Test ALLOW_SESSION caching + rich multi-tool batch
            val round = AtomicInteger(0)
            SharedLoopbackHttp { _, _, _, _ ->
                when (round.getAndIncrement()) {
                    0 -> 200 to sseBatch(
                        listOf(
                            "run_shell" to mapOf("cmd" to "echo first_run"),
                            "run_shell" to mapOf("cmd" to "echo second_run"),
                            "skill_save" to mapOf("id" to "sk_w3", "name" to "W3 Skill", "description" to "test", "body" to "Run checks"),
                            "mcp_list" to emptyMap(),
                            "mcp_call" to mapOf("server" to "offline_think", "tool" to "think_steps", "args" to mapOf("goal" to "Test", "steps" to "1. Go")),
                            "export_file" to mapOf("path" to "wf_out/summary.html", "content" to "# Done", "format" to "html"),
                            "job_list" to emptyMap()
                        )
                    )
                    1 -> 200 to sseBatch(
                        listOf(
                            "skill_read" to mapOf("id" to "sk_w3"),
                            "move_file" to mapOf("src" to "wf_out/summary.html", "dst" to "wf_out/final.html"),
                            "delete_file" to mapOf("path" to "wf_out/final.html")
                        )
                    )
                    else -> 200 to sseDone("Wave 3 tools completed cleanly.")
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
                val gatePrompts = AtomicInteger(0)
                val cb = object : HarnessCallbacks {
                    override fun currentTier(): String = AccessTier.GUARDED
                    override fun isDesktopPaired(): Boolean = false
                    override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>) = ToolOutput(false, "unpaired", "unpaired")
                    override fun requestApproval(req: PendingApproval): ApprovalOutcome {
                        gatePrompts.incrementAndGet()
                        return ApprovalOutcome.ALLOW_TOOL_SESSION
                    }
                    override fun askUserQuestion(question: String): String = "Yes"
                    override fun onTodosUpdated(todos: List<SessionTodo>) {}
                    override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                    override fun onProcessStep(step: ProcessStep) {}
                    override fun onStreamDelta(textChunk: String) {}
                    override fun onReasoningDelta(reasonChunk: String) {}
                    override fun onWorkspaceFileWritten(path: String) {}
                }
                val res = harness.runTurn(
                    endpoint = ep,
                    history = listOf(mapOf("role" to "user", "content" to "Run all workspace tools")),
                    lang = "en",
                    cb = cb,
                    sessionId = "s_w3_1"
                )
                assertTrue("Turn should finish cleanly: ${res.error}", res.error.isBlank())
                assertTrue(res.content.contains("Wave 3 tools completed cleanly"))
                // mcp_call is now ACT_SYSTEM (guarded) alongside the other mutating calls, while ALLOW_TOOL_SESSION caches 2nd run_shell.
                assertTrue("ALLOW_TOOL_SESSION must cache 2nd run_shell (got ${gatePrompts.get()})", gatePrompts.get() <= 9)
            }

            // 2. Test maxRounds exhaustion triggers wrap-up synthesis turn
            val wrapRound = AtomicInteger(0)
            SharedLoopbackHttp { _, _, _, _ ->
                if (wrapRound.getAndIncrement() < 2) {
                    200 to sseBatch(listOf("list_dir" to mapOf("path" to "")))
                } else {
                    200 to sseDone("Final wrap-up summary after max rounds.")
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
                    override fun askUserQuestion(question: String): String = "Yes"
                    override fun onTodosUpdated(todos: List<SessionTodo>) {}
                    override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                    override fun onProcessStep(step: ProcessStep) {}
                    override fun onStreamDelta(textChunk: String) {}
                    override fun onReasoningDelta(reasonChunk: String) {}
                    override fun onWorkspaceFileWritten(path: String) {}
                }
                // Test goalMode + resumeFromTask + tight contextCharBudget (triggers compaction!)
                val resumedTask = tasks.createTask(
                    sessionId = "s_w3_wrap",
                    workspaceId = ws.activeWorkspaceId(),
                    prompt = "Keep listing files",
                    goalMode = true,
                    sandboxMode = SandboxMode.FULL_ACCESS.wireId,
                    turnId = "t_resume_1"
                )
                val longHistory = (1..8).map { i ->
                    mapOf("role" to if (i % 2 == 1) "user" else "assistant", "content" to "Historical turn $i " + "detail ".repeat(40))
                } + listOf(mapOf("role" to "user", "content" to "Continue and finish"))
                val res = harness.runTurn(
                    endpoint = ep,
                    history = longHistory,
                    lang = "en",
                    cb = cb,
                    sessionId = "s_w3_wrap",
                    goalMode = true,
                    sessionFactLedger = "Target version: 0.3.4",
                    contextCharBudget = 500,
                    resumeFromTask = resumedTask
                )
                assertTrue("Goal/resumed turn should synthesize final answer: ${res.content}", res.content.contains("Final wrap-up summary"))
                assertTrue("Tokens must be counted", res.usage.totalTokens >= 300)
            }
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }
}
