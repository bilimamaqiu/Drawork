package com.dra.app

import com.dra.app.harness.*
import com.dra.app.ui.L
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files


class VideoSearchAndAutomationTest {

    @Test
    fun videoUrlExtractionAndPlatformDetection() {
        val sample = "帮我解析一下这两个视频：https://www.bilibili.com/video/BV1GJ411x7h7，还有 https://v.douyin.com/iABC123/！"
        val urls = HarnessCore.extractVideoUrls(sample)
        assertEquals(listOf("https://www.bilibili.com/video/BV1GJ411x7h7", "https://v.douyin.com/iABC123/"), urls)
        assertEquals("Bilibili", HarnessCore.detectVideoPlatform(urls[0]))
        assertEquals("Douyin", HarnessCore.detectVideoPlatform(urls[1]))
        assertEquals("YouTube", HarnessCore.detectVideoPlatform("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("Xiaohongshu", HarnessCore.detectVideoPlatform("https://xhslink.com/o/abc123"))
        assertTrue(HarnessCore.extractVideoUrls("今天天气不错").isEmpty())
    }

    @Test
    fun overseasParsersAndProxyRoutingHelpers() {
        assertEquals("dQw4w9WgXcQ", EngineNet.extractYoutubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&t=5s"))
        assertEquals("dQw4w9WgXcQ", EngineNet.extractYoutubeVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("abc_123-XYZ", EngineNet.extractYoutubeVideoId("https://www.youtube.com/shorts/abc_123-XYZ"))
        assertEquals("", EngineNet.extractYoutubeVideoId("https://www.tiktok.com/@user/video/123"))

        val ig = EngineNet.parseInstagramOgCounts("""12.5K likes, 348 comments - creator_id on May 1, 2026: "Morning espresso routine"""")
        assertEquals(12_500L, ig.likes)
        assertEquals(348L, ig.comments)
        assertEquals("creator_id", ig.author)
        assertEquals("Morning espresso routine", ig.caption)

        assertTrue(PhoneHttp.isOverseasUrl("https://www.tiktok.com/@tiktok/video/7106594312292453675"))
        assertTrue(PhoneHttp.isOverseasUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertTrue(PhoneHttp.isOverseasUrl("https://www.instagram.com/reel/ABC123/"))
        assertTrue(PhoneHttp.isOverseasUrl("https://x.com/user/status/123456"))
        assertFalse(PhoneHttp.isOverseasUrl("https://www.bilibili.com/video/BV1GJ411x7h7"))

        val overseasSample = "Check https://vt.tiktok.com/ZSabc123/ and https://www.instagram.com/reel/XYZ987/ plus https://x.com/a/status/99"
        val extracted = HarnessCore.extractVideoUrls(overseasSample)
        assertEquals(3, extracted.size)
        assertEquals("TikTok", HarnessCore.detectVideoPlatform(extracted[0]))
        assertEquals("Instagram", HarnessCore.detectVideoPlatform(extracted[1]))
        assertEquals("X/Twitter", HarnessCore.detectVideoPlatform(extracted[2]))
    }

    @Test
    fun localVideoDeconEngineExtractsVttAndFlagsMissingTranscriptHonestly() {
        val rawVtt = """
            WEBVTT
            Kind: captions
            Language: en

            00:00:00.500 --> 00:00:02.000
            Why do 90% of AI agents fail?
            00:00:02.100 --> 00:00:04.500
            Why do 90% of AI agents fail? First let's benchmark local latency.
            00:00:04.600 --> 00:00:08.000
            <c>Second, add MCP tool schemas safely.</c>
        """.trimIndent()
        val parsed = VideoDeconEngine.vttToText(rawVtt)
        assertTrue(parsed.contains("Why do 90% of AI agents fail?"))
        assertTrue(parsed.contains("benchmark local latency"))
        assertFalse(parsed.contains("WEBVTT"))
        assertFalse(parsed.contains("<c>"))

        val xmlCap = """<?xml version="1.0" encoding="utf-8" ?><transcript><text start="0" dur="2.1">Hello &amp; welcome</text><text start="2.2" dur="2">Let&#39;s build fast.</text></transcript>"""
        val parsedXml = VideoDeconEngine.vttToText(xmlCap)
        assertEquals("Hello & welcome Let's build fast.", parsedXml)

        val meta = VideoAnalysisResult(
            ok = true,
            platform = "YouTube",
            title = "Why 90% of AI Agents Fail in Production",
            channel = "DevLab",
            durationText = "3:20",
            views = 120_000L,
            likes = 6_400L,
            comments = 310L,
            source = "youtube+piped",
            ms = 420L,
            isFastLook = true
        )
        val withSub = VideoDeconEngine.buildLocalDeconstruction(meta, 200L, "Tutorial demo", parsed, listOf("#AI"), depth = "deep")
        assertFalse(withSub.isFastLook)
        assertEquals(4, withSub.timelineCount)
        assertEquals("痛点/悬念提问", withSub.hookType)
        assertTrue(withSub.reportMarkdown.contains("youtube+piped+local-decon"))
        assertFalse("原声字幕轨" in withSub.missing)

        val withoutSub = VideoDeconEngine.buildLocalDeconstruction(meta, 200L, "Short demo clip", "", emptyList(), depth = "quick")
        assertEquals(4, withoutSub.timelineCount)
        assertTrue("原声字幕轨" in withoutSub.missing)
        assertTrue(withoutSub.reportMarkdown.contains("未编造口播原话"))
    }

    @Test
    fun offlineMcpPresetsAndMultiWorkspaceSessionSorting() {
        val presetIds = McpManager.OFFLINE_PRESETS.map { it.id }
        assertTrue(presetIds.containsAll(listOf("offline_fs", "offline_time", "offline_think")))
        assertTrue(McpManager.OFFLINE_PRESETS.all { it.transport == "local" && it.enabled })

        val s1 = com.dra.app.data.local.SessionEntry("s1", "Alpha", workspaceId = "ws_a", pinned = false, updatedAt = 100L)
        val s2 = com.dra.app.data.local.SessionEntry("s2", "Beta", workspaceId = "ws_b", pinned = true, updatedAt = 50L)
        val s3 = com.dra.app.data.local.SessionEntry("s3", "Gamma", workspaceId = "ws_a", pinned = false, updatedAt = 200L)
        val wsASessions = listOf(s1, s2, s3).filter { it.workspaceId == "ws_a" }.sortedByDescending { it.updatedAt }
        assertEquals(listOf("s3", "s1"), wsASessions.map { it.id })
    }

    @Test
    fun subagentAndBgJobSessionScoping() {
        val defaultJob = EngineRuntimes.BgJob(id = "job_0", cmd = "echo hi", startedAt = 1L)
        val scopedJob = EngineRuntimes.BgJob(id = "job_1", cmd = "python app.py", startedAt = 2L, sessionId = "sess_a")
        assertEquals("main", defaultJob.sessionId)
        assertEquals("sess_a", scopedJob.sessionId)

        val defaultSub = SubagentRecord(id = "sub_0", role = "worker", prompt = "scan", status = "running", createdAt = 1L)
        val scopedSub = SubagentRecord(id = "sub_1", role = "reviewer", prompt = "audit", status = "done", createdAt = 2L, sessionId = "sess_b")
        assertEquals("main", defaultSub.sessionId)
        assertEquals("sess_b", scopedSub.sessionId)
    }

    @Test
    fun adaptiveEnvComputesProfilesByDeviceHardware() {
        val highDev = EngineRuntimes.DeviceProfile(
            manufacturer = "Xiaomi", model = "14 Pro", brand = "Xiaomi",
            androidRelease = "14", sdkInt = 34, abi = "aarch64", is64Bit = true,
            cpuCores = 8, totalRamMb = 12288L, availRamMb = 5000L,
            storageMode = "App", availableBinaries = mapOf("sh" to true, "toybox" to true, "curl" to false)
        )
        val highProf = EngineRuntimes.computeAdaptiveEnvProfile(highDev)
        assertEquals("high", highProf.tier)
        assertEquals(5, highProf.recommendedConcurrency)
        assertEquals(25_000L, highProf.shellTimeoutMs)
        assertTrue(highProf.preferBuiltinTools)

        val compactDev = highDev.copy(cpuCores = 4, totalRamMb = 3072L)
        val compactProf = EngineRuntimes.computeAdaptiveEnvProfile(compactDev)
        assertEquals("compact", compactProf.tier)
        assertEquals(2, compactProf.recommendedConcurrency)
        assertEquals(15_000L, compactProf.shellTimeoutMs)
    }

    @Test
    fun offlineAndroidApiMcpAndTaskBoardWorkCleanly() {
        val nativePreset = McpManager.OFFLINE_PRESETS.firstOrNull { it.id == "offline_android_api" }
        assertNotNull(nativePreset)
        assertEquals(true, nativePreset?.enabled)
        assertEquals("local", nativePreset?.transport)

        val deepIds = PhoneControlEngine.DEEP_LINK_CATALOG.map { it.id }.toSet()
        assertTrue("bilibili" in deepIds)
        assertTrue("douyin" in deepIds)
        assertTrue("xiaohongshu" in deepIds)
        assertTrue("taobao" in deepIds)
        assertTrue("amap" in deepIds)

        val sess = com.dra.app.data.local.SessionEntry(
            id = "sess_board_1",
            title = "测试看板会话",
            todos = listOf(
                SessionTodo("t1", "抽取视频关键帧", "done"),
                SessionTodo("t2", "输出拆解报告", "doing")
            ),
            steps = listOf(
                ProcessStep(
                    id = "st1",
                    title = "直达 B站搜索",
                    detail = "app=bilibili query=Compose",
                    toolName = "mcp__offline_android_api__app_deeplink",
                    done = true,
                    ok = true,
                    turnId = "turn_1"
                ),
                ProcessStep(id = "st2", title = "搜索资讯", detail = "q=1", toolName = "web_search", done = true, ok = true, turnId = "turn_2")
            )
        )
        val live = com.dra.app.vm.SessionLiveState(
            running = true,
            currentTurnId = "turn_2",
            currentTurnSteps = listOf(
                ProcessStep(id = "st2", title = "搜索资讯", detail = "q=1", toolName = "web_search", done = false, ok = true, turnId = "turn_2")
            )
        )
        val summary = com.dra.app.ui.screens.buildTaskBoardSummary(
            sess = sess,
            live = live,
            fileChanges = emptyList(),
            subagents = listOf(SubagentRecord("sub_1", "分析", "prompt", "running", sessionId = "sess_board_1")),
            jobs = emptyList()
        )
        assertEquals(1, summary.todosDone)
        assertEquals(2, summary.todosTotal)
        assertEquals(1, summary.currentTurnStepCount)
        assertEquals(1, summary.activeBgCount)
        assertFalse(summary.hasPendingApproval)
    }

    @Test
    fun videoFrameSamplingSelectionAnchoringAndSemanticNodesWorkCleanly() {
        // 1. Native video frame tool is registered in ToolsCatalog
        val vfSpec = ToolsCatalog.find("video_extract_frames")
        assertNotNull(vfSpec)
        assertTrue(vfSpec!!.descEn.contains("MediaMetadataRetriever"))

        // 2. Evenly spaced sampling timestamps for short & long videos
        val ts8 = VideoFrameEngine.buildSampleTimestamps(40.0, 8)
        assertEquals(8, ts8.size)
        assertTrue(ts8.first() >= 0.0 && ts8.first() <= 2.0)
        assertTrue(ts8.last() < 40.0 && ts8.last() > 35.0)
        for (i in 1 until ts8.size) {
            assertTrue("timestamps should strictly increase", ts8[i] > ts8[i - 1])
        }

        // 3. Semantic UiNodeSnap preserves windowId, treePath & windowState for resize-safe small-window clicks
        val snap = UiNodeSnap(
            index = 3,
            text = "搜索",
            desc = "",
            hint = "",
            viewId = "search_btn",
            cls = "ImageView",
            pkg = "com.example.app",
            bounds = intArrayOf(10, 20, 60, 70),
            clickable = true,
            scrollable = false,
            editable = false,
            focused = false,
            checked = false,
            windowKind = "freeform",
            windowId = 42,
            treePath = "0.1.2.3",
            windowState = "mini"
        )
        assertEquals(42, snap.windowId)
        assertEquals("0.1.2.3", snap.treePath)
        assertEquals("mini", snap.windowState)

        // 4. FloatingMiniBrowser selection payload parses DOM anchor box cleanly
        val raw = """{"kind":"box","selector":".hero > h1","tag":"region","originalText":"Hello","htmlSnippet":"<h1>Hello</h1>","summary":"框选 1 个元素","leftRatio":0.1,"topRatio":0.25,"rightRatio":0.8,"bottomRatio":0.45,"domAnchored":true}"""
        val parsed = com.dra.app.ui.kit.parsePickedPayload(raw)
        assertNotNull(parsed)
        assertTrue(parsed!!.domAnchored)
        assertNotNull(parsed.anchorBox)
        assertEquals(0.25f, parsed.anchorBox!!.topRatio, 0.001f)
    }

    @Test
    fun v013MultiSearchParsersWork() {
        // Bing redirect b64u decoder + Bing/360/GoogleRss parsers + Baidu captcha rejection
        val encodedUrl = "https://www.bing.com/ck/a?!&&p=123&u=a1aHR0cHM6Ly93d3cucnVub29iLmNvbS9rb3RsaW4va290bGluLXR1dG9yaWFsLmh0bWw&ntb=1"
        assertEquals("https://www.runoob.com/kotlin/kotlin-tutorial.html", EngineNet.decodeBingRedirect(encodedUrl))

        val bingHtml = """
            <li class="b_algo"><h2><a href="$encodedUrl"><b>Kotlin</b> 中文教程</a></h2>
            <div class="b_caption"><p class="b_lineclamp2">菜鸟教程 <strong>Kotlin</strong> 文档</p></div></li>
        """.trimIndent()
        val bingHits = EngineNet.parseBingHtml(bingHtml, 5, "必应国内")
        assertEquals(1, bingHits.size)
        assertEquals("Kotlin 中文教程", bingHits[0].title)
        assertEquals("https://www.runoob.com/kotlin/kotlin-tutorial.html", bingHits[0].url)

        val soHtml = """
            <li class="res-list"><h3 class="res-title"><a href="https://www.so.com/link?m=xyz" data-mdurl="https://developer.android.com/kotlin"><em>Kotlin</em> Android 指南</a></h3>
            <p class="res-desc"><span data-result-summary>官方文档摘要</span></p></li>
        """.trimIndent()
        val soHits = EngineNet.parseSo360Html(soHtml, 5)
        assertEquals(1, soHits.size)
        assertEquals("https://developer.android.com/kotlin", soHits[0].url)

        val baiduCaptchaHtml = "<html><title>百度安全验证</title></html>"
        assertTrue(EngineNet.parseBaiduHtml(baiduCaptchaHtml, 5).isEmpty())

        val rssXml = "<rss><channel><item><title><![CDATA[Google Search OK]]></title><link>https://example.org/news</link></item></channel></rss>"
        val rssHits = EngineNet.parseGoogleRssXml(rssXml, 5)
        assertEquals(1, rssHits.size)
        assertEquals("Google Search OK", rssHits[0].title)
    }

    @Test
    fun offlineVoiceCodecWaveformAndBubbleFormattingWork() {
        // 1. Build 16kHz 16-bit mono PCM sine tone (1 second = 32000 bytes) and wrap as WAV
        val sr = 16_000
        val pcm = ByteArray(sr * 2)
        val bb = java.nio.ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until sr) {
            val s = (kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sr) * 16000.0).toInt().toShort()
            bb.putShort(i * 2, s)
        }
        val wav = com.dra.app.ui.kit.pcm16ToWavBytes(pcm, sr, 1)
        val decoded = VoiceAudioCodec.decodeWavPcm16(wav)
        assertEquals(sr, decoded.sampleRate)
        assertEquals(sr, decoded.samples.size)
        assertEquals(1000L, decoded.durationMs)
        assertTrue(decoded.samples.maxOf { kotlin.math.abs(it) } > 0.4f)

        // 2. WAV with extra LIST/INFO metadata chunk before data chunk parses identically
        val listPayload = "INFOISFT".toByteArray(Charsets.US_ASCII)
        val wavWithList = java.io.ByteArrayOutputStream().apply {
            val totalSize = 36 + 8 + listPayload.size + pcm.size
            val hdr = java.nio.ByteBuffer.allocate(44 + 8 + listPayload.size).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalSize)
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1)
                putShort(1)
                putInt(sr)
                putInt(sr * 2)
                putShort(2)
                putShort(16)
                put("LIST".toByteArray(Charsets.US_ASCII))
                putInt(listPayload.size)
                put(listPayload)
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(pcm.size)
            }.array()
            write(hdr)
            write(pcm)
        }.toByteArray()
        val decodedList = VoiceAudioCodec.decodeWavPcm16(wavWithList)
        assertEquals(sr, decodedList.samples.size)
        assertEquals(1000L, decodedList.durationMs)

        // 3. Waveform peaks & live RMS level
        val peaks = VoiceAudioCodec.extractWaveformPeaks(pcm, bars = 18)
        assertEquals(18, peaks.size)
        assertTrue(peaks.all { it in 0.16f..1.0f })
        assertEquals(0f, VoiceAudioCodec.chunkRmsLevel(ByteArray(320), 320), 0.0001f)
        assertTrue(VoiceAudioCodec.chunkRmsLevel(pcm, 640) > 0.5f)

        // 4. SenseVoice tag stripping & bubble width scaling
        assertEquals(
            "帮我看看今天北京天气怎么样？",
            VoiceAudioCodec.cleanSenseVoiceText("<|zh|><|NEUTRAL|><|Speech|><|withitn|>帮我看看今天北京天气怎么样？")
        )
        assertTrue(VoiceAudioCodec.voiceBubbleWidthDp(15) > VoiceAudioCodec.voiceBubbleWidthDp(3))
        assertEquals(264f, VoiceAudioCodec.voiceBubbleWidthDp(60), 0.1f)

        // 5. SessionEntry.lastLine formats voice messages cleanly in both ZH and EN locales
        val voiceMsg = com.dra.app.data.local.ChatMessage(
            id = "mv_1",
            role = "user",
            content = "你好世界",
            audioPath = "voice/v_test.wav",
            audioDurationSec = 5,
            audioTranscript = "你好世界",
            audioStatus = "ready"
        )
        val s1 = com.dra.app.data.local.SessionEntry("s1", "测试", messages = listOf(voiceMsg))
        val s2 = com.dra.app.data.local.SessionEntry("s2", "测试", messages = listOf(voiceMsg.copy(audioTranscript = "")))
        assertTrue(voiceMsg.isVoiceMessage)
        val prevLocale = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.SIMPLIFIED_CHINESE)
            assertEquals("[语音 5″] 你好世界", s1.lastLine)
            assertEquals("[语音消息 5″]", s2.lastLine)

            java.util.Locale.setDefault(java.util.Locale.US)
            assertEquals("[Voice 5s] 你好世界", s1.lastLine)
            assertEquals("[Voice message 5s]", s2.lastLine)
        } finally {
            java.util.Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun backgroundAutomationScheduleDedupAndNotificationIdsWork() {
        val now = 1_760_000_000_000L
        val taskNew = ScheduledTask(id = "auto_1", title = "每日早报", intervalMinutes = 60, lastRunAt = 0L)
        assertEquals(now + 60L * 60_000L, AutomationScheduler.computeNextTriggerAtMs(taskNew, now))
        assertEquals("auto_chat_auto_1", taskNew.effectiveSessionId())

        // Duplicate trigger guard prevents AlarmManager + WorkManager double-firing within half interval
        assertTrue(AutomationScheduler.shouldSkipDuplicateRun(lastRunAt = now - 10 * 60_000L, intervalMinutes = 60, nowMs = now))
        assertFalse(AutomationScheduler.shouldSkipDuplicateRun(lastRunAt = now - 35 * 60_000L, intervalMinutes = 60, nowMs = now))
        assertFalse(AutomationScheduler.shouldSkipDuplicateRun(lastRunAt = 0L, intervalMinutes = 60, nowMs = now))

        // Web watch notification rules
        assertTrue(AutomationScheduler.shouldNotifyWebWatch(changed = true, isFirst = false, notifyAlways = false))
        assertFalse(AutomationScheduler.shouldNotifyWebWatch(changed = false, isFirst = true, notifyAlways = false))
        assertTrue(AutomationScheduler.shouldNotifyWebWatch(changed = false, isFirst = true, notifyAlways = true))

        // Distinct notification IDs prevent multiple auto/chat tasks from overwriting each other
        val idA = DynamicIslandBridge.resolveEventNotificationId("auto_1", "auto_chat_auto_1")
        val idB = DynamicIslandBridge.resolveEventNotificationId("auto_2", "auto_chat_auto_2")
        val idChat = DynamicIslandBridge.resolveEventNotificationId("chat_sess_99", "sess_99")
        assertTrue(idA >= 2000 && idB >= 2000 && idChat >= 2000)
        assertNotEquals(idA, idB)
        assertNotEquals(idA, idChat)
        assertEquals(idA, DynamicIslandBridge.resolveEventNotificationId("auto_1", "auto_chat_auto_1"))
    }

    @Test
    fun messageSoundEngineStyleChannelAndFallbackContract() {
        assertEquals(MessageSoundEngine.STYLE_CHIME, MessageSoundEngine.normalizeStyle(null))
        assertEquals(MessageSoundEngine.STYLE_CHIME, MessageSoundEngine.normalizeStyle("unknown"))
        assertEquals(MessageSoundEngine.STYLE_SOFT, MessageSoundEngine.normalizeStyle(" SOFT "))
        assertEquals(MessageSoundEngine.STYLE_SYSTEM, MessageSoundEngine.normalizeStyle("system"))

        // Each tone style must map to its own versioned Android O+ channel (never legacy muted channel)
        val chChime = MessageSoundEngine.channelIdForStyle(MessageSoundEngine.STYLE_CHIME)
        val chSoft = MessageSoundEngine.channelIdForStyle(MessageSoundEngine.STYLE_SOFT)
        val chSys = MessageSoundEngine.channelIdForStyle(MessageSoundEngine.STYLE_SYSTEM)
        assertEquals(setOf(chChime, chSoft, chSys).size, 3)
        assertNotEquals(MessageSoundEngine.LEGACY_CH_ALERT, chChime)
        assertEquals(chChime, DynamicIslandBridge.CH_ALERT)

        // In-app fallback playback rules (prevents double beep when OS channel plays, guarantees sound otherwise)
        assertFalse(MessageSoundEngine.shouldPlayInAppAudio(soundEnabled = false, notifPosted = false, channelSoundReady = false))
        assertTrue(MessageSoundEngine.shouldPlayInAppAudio(soundEnabled = true, notifPosted = false, channelSoundReady = true))
        assertFalse(MessageSoundEngine.shouldPlayInAppAudio(soundEnabled = true, notifPosted = true, channelSoundReady = true))
        assertTrue(MessageSoundEngine.shouldPlayInAppAudio(soundEnabled = true, notifPosted = true, channelSoundReady = false))
    }

    @Test
    fun phoneHttp_detectsSystemProxyVpnAndOverseasDomains() {
        val prevCfg = PhoneHttp.proxyConfigProvider
        val prevSys = PhoneHttp.systemProxyResolver
        val prevVpn = PhoneHttp.vpnStateResolver
        val prevProbe = PhoneHttp.localPortProbe
        try {
            PhoneHttp.localPortProbe = { _, _, _ -> false }
            // Overseas domain coverage vs mainland & LAN direct bypass
            assertTrue(PhoneHttp.isOverseasUrl("https://api.github.com/repos/bilimamaqiu/Drawork/releases"))
            assertTrue(PhoneHttp.isOverseasUrl("https://huggingface.co/csukuangfj/sherpa-onnx"))
            assertTrue(PhoneHttp.isOverseasUrl("https://api.openai.com/v1/chat/completions"))
            assertTrue(PhoneHttp.isOverseasUrl("https://generativelanguage.googleapis.com/v1beta/openai"))
            assertTrue(PhoneHttp.isOverseasUrl("https://arxiv.org/abs/2501.00001"))
            assertTrue(PhoneHttp.isOverseasUrl("https://html.duckduckgo.com/html/?q=drawork"))

            assertFalse(PhoneHttp.isOverseasUrl("https://hf-mirror.com/model"))
            assertFalse(PhoneHttp.isOverseasUrl("https://cn.bing.com/search?q=drawork"))
            assertFalse(PhoneHttp.isOverseasUrl("https://api.deepseek.com/v1/chat/completions"))
            assertFalse(PhoneHttp.isOverseasUrl("http://127.0.0.1:11434/v1/chat/completions"))
            assertFalse(PhoneHttp.isOverseasUrl("http://192.168.1.50:1234/v1/models"))

            // System proxy resolver takes priority in auto mode
            PhoneHttp.proxyConfigProvider = { PhoneProxyConfig(mode = "auto") }
            PhoneHttp.systemProxyResolver = { _ ->
                java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("10.0.2.2", 7890)) to "10.0.2.2:7890 (System)"
            }
            PhoneHttp.vpnStateResolver = { false }
            PhoneHttp.invalidateProxyCache()

            val resolved = PhoneHttp.resolveProxyConfig("https://github.com")
            assertNotNull(resolved)
            assertEquals("10.0.2.2:7890 (System)", resolved!!.second)
            assertTrue(PhoneHttp.hasOverseasRouting())

            // Direct mode ignores system proxy
            PhoneHttp.proxyConfigProvider = { PhoneProxyConfig(mode = "direct") }
            assertNull(PhoneHttp.resolveProxyConfig("https://github.com"))

            // Android VPN TUN mode sets label & enables overseas search routing without localhost proxy
            PhoneHttp.proxyConfigProvider = { PhoneProxyConfig(mode = "auto") }
            PhoneHttp.systemProxyResolver = { null }
            PhoneHttp.vpnStateResolver = { true }
            PhoneHttp.invalidateProxyCache()
            assertTrue(PhoneHttp.hasOverseasRouting())
            assertEquals("Android VPN", PhoneHttp.detectedProxyLabel())

            // Localhost port probe discovers HTTP or SOCKS5 proxy when system proxy absent
            PhoneHttp.vpnStateResolver = { false }
            PhoneHttp.localPortProbe = { host, port, _ -> host == "127.0.0.1" && port == 7897 }
            PhoneHttp.invalidateProxyCache()
            assertEquals("127.0.0.1:7897", PhoneHttp.detectedProxyLabel())
        } finally {
            PhoneHttp.proxyConfigProvider = prevCfg
            PhoneHttp.systemProxyResolver = prevSys
            PhoneHttp.vpnStateResolver = prevVpn
            PhoneHttp.localPortProbe = prevProbe
            PhoneHttp.invalidateProxyCache()
        }
    }

}
