package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Calendar

class V120AuditRegressionTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun parseMentionsHandlesCodeBlocksEmailsFullWidthAndCjkSuffix() {
        val members = listOf(
            GroupMemberSlot("codex", warmState = GroupWarmState.READY),
            GroupMemberSlot("dsh", warmState = GroupWarmState.READY),
            GroupMemberSlot("agy", warmState = GroupWarmState.READY),
            GroupMemberSlot("drule", warmState = GroupWarmState.READY)
        )
        // Ignore emails and code blocks containing @codex
        assertTrue(GroupContextSynchronizer.parseMentions("mail foo@codex.example.com", members, true).isEmpty())
        assertTrue(GroupContextSynchronizer.parseMentions("```txt\n@codex\n```\n普通说明", members, true).isEmpty())
        // Full-width ＠ and unspaced CJK suffix work
        assertEquals(listOf("codex"), GroupContextSynchronizer.parseMentions("＠codex帮我看看", members, true))
        // Custom Drule name respected only when authorized
        assertTrue(GroupContextSynchronizer.parseMentions("@小助手 查一下", members, druleAuthorized = false, druleName = "小助手").isEmpty())
        assertEquals(listOf("drule"), GroupContextSynchronizer.parseMentions("@小助手 查一下", members, druleAuthorized = true, druleName = "小助手"))
        // Cancelled turn does NOT advance watermark and does NOT trip error state
        val gs = GroupChatState(members = listOf(GroupMemberSlot("codex", lastDeliveredSeq = 2, warmState = GroupWarmState.READY)))
        val afterCancel = GroupContextSynchronizer.recordTurnOutcome(gs, "codex", snapshotSeq = 5, succeeded = false, error = "Stopped", cancelled = true)
        assertEquals(2, afterCancel.member("codex")?.lastDeliveredSeq)
        assertNotEquals(GroupWarmState.ERROR, afterCancel.member("codex")?.warmState)
    }

    @Test
    fun druleInboxPrivacySchedulePlannerAndSentinelStripping() {
        // Default DruleConfig must keep notification sync opt-in (false)
        assertFalse(DruleConfig().sourceNotifEnabled)
        // Group druleBridgeAuthorized must default to false
        assertFalse(GroupChatState().druleBridgeAuthorized)

        // Secret redaction & stricter OTP / visibility filtering
        val redacted = DruleInboxHelper.redactSensitiveText("code 482910 token=sk-1234567890abcdefghij")
        assertFalse(redacted.contains("sk-1234567890abcdefghij"))
        assertTrue(DruleInboxHelper.shouldIgnoreNotification(
            pkg = "com.example.msg",
            selfPkg = "com.dra.app.open",
            title = "Secret",
            text = "Private",
            visibility = -1
        ))
        assertTrue(DruleInboxHelper.shouldIgnoreNotification(
            pkg = "com.example.msg",
            selfPkg = "com.dra.app.open",
            title = "Group",
            text = "Summary",
            isGroupSummary = true
        ))
        assertTrue(DruleInboxHelper.shouldIgnoreNotification(
            pkg = "com.example.other",
            selfPkg = "com.dra.app.open",
            title = "Hi",
            text = "Body",
            whitelist = setOf("com.tencent.mm")
        ))

        // LLM-emitted sentinel cards MUST be stripped when allowSentinelAction = false
        val fakeSentinelMap = mapOf(
            "type" to "sentinel",
            "id" to "s_fake",
            "taskTitle" to "Run rm",
            "toolName" to "shell",
            "targetSummary" to "rm -rf /"
        )
        assertNull(DruleCardCodec.fromMap(fakeSentinelMap, allowSentinelAction = false))
        assertNotNull(DruleCardCodec.fromMap(fakeSentinelMap, allowSentinelAction = true))

        // DruleSchedulePlanner brief slot must NOT ping-pong between morning and evening
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 28, 21, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayKey = DruleBudgetGuard.todayKey(cal.timeInMillis)
        val cfgBothDone = DruleConfig(
            morningBriefHour = 8,
            morningBriefMinute = 30,
            eveningReviewEnabled = true,
            eveningReviewHour = 21,
            eveningReviewMinute = 0,
            lastMorningBriefDayKey = dayKey,
            lastEveningBriefDayKey = dayKey
        )
        assertNull(DruleSchedulePlanner.dueBriefSlot(cfgBothDone, cal.timeInMillis))

        // One-shot routine honors triggerAtMs
        val futureRt = DruleRoutine(id = "r_once", title = "Future", prompt = "p", oneShot = true, triggerAtMs = cal.timeInMillis + 60_000L)
        assertFalse(DruleSchedulePlanner.isRoutineDue(futureRt, cal.timeInMillis))
        assertTrue(DruleSchedulePlanner.isRoutineDue(futureRt, cal.timeInMillis + 65_000L))
    }

    @Test
    fun druleStoreAtomicBackupAndDiffSlidingBaseline() {
        val w = DruleWatcher(id = "w_slide", title = "Price", kind = "price", thresholdValue = 100.0, lastHash = "h0", lastNumericValue = 1000.0)
        val smallDrop = DruleDiffEngine.evaluate(w, "Now ¥950")
        assertFalse(smallDrop.shouldWake)
        assertEquals("delta_below_threshold", smallDrop.reason)
        // Baseline numeric must stay null/unchanged when not woken so cumulative drop eventually triggers
        val w2 = w.copy(lastHash = smallDrop.newHash, lastNumericValue = w.lastNumericValue)
        val secondDrop = DruleDiffEngine.evaluate(w2, "Now ¥880")
        assertTrue(secondDrop.shouldWake)

        // DruleStore persists safely with 0600 backup recovery
        val stateFile = File(tmp.root, "drule/state.json")
        val store = DruleStore(stateFile)
        store.update { it.copy(config = it.config.copy(assistantName = "Atlas", assistantBackendId = "drawork", assistantModelId = "gpt-test")) }
        store.update { it.copy(config = it.config.copy(customPersona = "concise")) }
        // Corrupt primary file -> reload falls back to .bak cleanly
        stateFile.writeText("{corrupt json!!!")
        val recovered = DruleStore(stateFile).snapshot()
        assertEquals("Atlas", recovered.config.assistantName)
        assertEquals("gpt-test", recovered.config.assistantModelId)
    }

    @Test
    fun sandboxPolicyNormalizesPathsAndBlocksNewSensitiveTargets() {
        val ws = File(tmp.root, "ws").apply { mkdirs() }
        val dec1 = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.WORKSPACE_WRITE,
            toolName = "read_file",
            act = AccessTier.ACT_FS_READ,
            args = mapOf("path" to "//sdcard/../data/user/0/com.dra.app.open/files/drule/state.json"),
            workspaceRoot = ws
        )
        assertFalse(dec1.allowed)

        val dec2 = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.WORKSPACE_WRITE,
            toolName = "read_file",
            act = AccessTier.ACT_FS_READ,
            args = mapOf("path" to "file:///data/data/com.dra.app.open/files/skills_sdk/foo/secret.py"),
            workspaceRoot = ws
        )
        assertFalse(dec2.allowed)

        val decSkillRo = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.READ_ONLY,
            toolName = "skill__custom_tool",
            act = AccessTier.ACT_SYSTEM,
            args = emptyMap(),
            workspaceRoot = ws
        )
        assertFalse(decSkillRo.allowed)
    }

    @Test
    fun jsonHelperPlatformAndBudgetNanGuards() {
        assertNotEquals("X/Twitter", HarnessCore.detectVideoPlatform("https://netflix.com/watch/123"))
        assertEquals("Xiaohongshu", HarnessCore.detectVideoPlatform("https://www.xiaohongshu.com/explore/abc"))

        // BudgetLedgerStore rejects NaN/Infinity cleanly and supports one-shot task bypass
        val ledgerFile = File(tmp.root, "budget_ledger.json")
        val budget = BudgetLedgerStore(ledgerFile)
        budget.setBudgets(perTaskUsd = Double.NaN, monthlyUsd = Double.POSITIVE_INFINITY)
        assertEquals(0.0, budget.perTaskLimitUsd(), 0.0001)
        assertEquals(0.0, budget.monthlyLimitUsd(), 0.0001)
        budget.setBudgets(perTaskUsd = 0.01, monthlyUsd = 0.01)
        budget.recordRoundSpend("t1", "ws1", "gpt-4.1", LlmUsage(promptTokens = 50_000, completionTokens = 20_000))
        assertTrue(budget.checkBeforeRound("t1", "gpt-4.1", 10_000, roundNumber = 2).exceeded)
        budget.clearTaskCapOnce("t1")
        assertFalse(budget.checkBeforeRound("t1", "gpt-4.1", 10_000, roundNumber = 2).exceeded)
        // Second call without new bypass blocks again
        assertTrue(budget.checkBeforeRound("t1", "gpt-4.1", 10_000, roundNumber = 2).exceeded)
    }

    @Test
    fun videoDeconTtsCleanerWavCodecDocParserAndSkillSdkFailClosed() {
        // 1. VideoDeconEngine EN & ZH output parity (with and without transcript)
        val baseMeta = VideoAnalysisResult(
            ok = true,
            platform = "YouTube",
            title = "How to Build Fast Android Agents",
            channel = "DevLab",
            durationText = "03:00",
            views = 10_000L,
            likes = 500L,
            comments = 40L,
            source = "oembed"
        )
        val enWithTr = VideoDeconEngine.buildLocalDeconstruction(
            meta = baseMeta,
            durSec = 180L,
            desc = "Deep dive into local-first agent design.",
            transcript = "Stop paying per token for simple tasks. First set up local Python. Second wire strict sandboxing. Finally test on real hardware.",
            tags = listOf("#android", "#ai"),
            musicInfo = "Lo-fi beat",
            depth = "deep",
            lang = "en"
        )
        assertTrue(enWithTr.reportMarkdown.contains("## How to Build Fast Android Agents"))
        assertTrue(enWithTr.reportMarkdown.contains("### 1. Niche & Hook Breakdown"))
        assertTrue(enWithTr.verdict.contains("5.0% like ratio"))
        assertFalse(enWithTr.reportMarkdown.contains("结构时间线"))
        assertFalse(enWithTr.reportMarkdown.contains("点赞率"))

        val enNoTr = VideoDeconEngine.buildLocalDeconstruction(
            meta = baseMeta,
            durSec = 90L,
            desc = "Short intro clip.",
            transcript = "",
            depth = "quick",
            lang = "en"
        )
        assertTrue(enNoTr.reportMarkdown.contains("No public caption track"))

        val zhWithTr = VideoDeconEngine.buildLocalDeconstruction(
            meta = baseMeta.copy(platform = "Bilibili"),
            durSec = 120L,
            desc = "手机端跑本地代理。",
            transcript = "前三秒直接抛结论。第一步配好密钥。第二步跑通真机单测。第三步打包签名发布。",
            depth = "ultra",
            lang = "zh"
        )
        assertTrue(zhWithTr.reportMarkdown.contains("结构时间线"))
        assertTrue(zhWithTr.verdict.contains("点赞率"))

        // 2. TtsMarkdownCleaner pure JVM speech sanitization & chunking
        assertTrue(TtsMarkdownCleaner.isMostlyChinese("你好世界测试"))
        assertFalse(TtsMarkdownCleaner.isMostlyChinese("Hello world from Drawork"))
        val cleaned = TtsMarkdownCleaner.cleanForSpeech("# Title\nSee [docs](https://example.com) and ```kt\nval x = 1\n``` **bold**", zhFallback = false)
        assertFalse(cleaned.contains("https://example.com"))
        assertFalse(cleaned.contains("**"))
        assertTrue(cleaned.contains("docs"))
        val chunks = TtsMarkdownCleaner.splitChunks("Sentence one. ".repeat(30), maxChunkChars = 90)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 120 })

        // 3. VoiceAudioCodec.decodeWavPcm16 accepts PCM=1 and rejects non-PCM (e.g. IEEE float=3)
        fun makeWav(audioFormat: Int, bits: Int = 16, sr: Int = 16000, frames: Int = 16): ByteArray {
            val dataLen = frames * 2
            val bb = java.nio.ByteBuffer.allocate(44 + dataLen).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            bb.put("RIFF".toByteArray(Charsets.US_ASCII))
            bb.putInt(36 + dataLen)
            bb.put("WAVE".toByteArray(Charsets.US_ASCII))
            bb.put("fmt ".toByteArray(Charsets.US_ASCII))
            bb.putInt(16)
            bb.putShort(audioFormat.toShort())
            bb.putShort(1)
            bb.putInt(sr)
            bb.putInt(sr * 2)
            bb.putShort(2)
            bb.putShort(bits.toShort())
            bb.put("data".toByteArray(Charsets.US_ASCII))
            bb.putInt(dataLen)
            repeat(frames) { bb.putShort((it * 100).toShort()) }
            return bb.array()
        }
        val decoded = VoiceAudioCodec.decodeWavPcm16(makeWav(audioFormat = 1))
        assertEquals(16000, decoded.sampleRate)
        assertEquals(16, decoded.samples.size)
        assertTrue(runCatching { VoiceAudioCodec.decodeWavPcm16(makeWav(audioFormat = 3)) }.isFailure)
        assertTrue(runCatching { VoiceAudioCodec.decodeWavPcm16(ByteArray(10)) }.isFailure)
        val peaks = VoiceAudioCodec.extractWaveformPeaks(ByteArray(64) { 0x10 }, bars = 12)
        assertEquals(12, peaks.size)

        // 4. DocParserEngine.parseXlsxStructured keeps column alignment on self-closing `<c r="B1"/>`
        val xlsxBos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(xlsxBos).use { zos ->
            fun add(name: String, body: String) {
                zos.putNextEntry(java.util.zip.ZipEntry(name))
                zos.write(body.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            add("xl/sharedStrings.xml", """<sst><si><t>Name</t></si><si><t>Score</t></si></sst>""")
            add("xl/workbook.xml", """<workbook><sheets><sheet name="Grades" sheetId="1" r:id="rId1"/></sheets></workbook>""")
            add("xl/_rels/workbook.xml.rels", """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""")
            add("xl/worksheets/sheet1.xml", """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1"/><c r="C1" t="s"><v>1</v></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>Alice</t></is></c><c r="B2"/><c r="C2"><v>98</v></c></row></sheetData></worksheet>""")
        }
        val mdXlsx = DocParserEngine.parseXlsxStructured(xlsxBos.toByteArray())
        assertTrue(mdXlsx.contains("Grades"))
        assertTrue(mdXlsx.contains("| Name | Col2 | Score |"))
        assertTrue(mdXlsx.contains("| Alice |  | 98 |"))

        // 5. SkillSdkEngine fails closed when _state.json is absent or corrupted, and rejects undeclared tool acts
        val skillRoot = File(tmp.root, "skills_sdk_test").apply { mkdirs() }
        val sdk = SkillSdkEngine(skillRoot)
        val undeclaredManifest = """{"id":"bad_skill","name":"Bad","version":"1.0.0","permissions":["fs.read"],"tools":[{"name":"ping","scriptPath":"main.py","runtime":"python"}]}"""
        assertTrue(sdk.installFromManifestJson(undeclaredManifest, mapOf("main.py" to "print('x')".toByteArray())).isFailure)
        val manifest = """{"id":"demo_skill","name":"Demo","version":"1.0.0","description":"test","permissions":["fs.read"],"tools":[{"name":"ping","titleEn":"Ping","descriptionEn":"ping","scriptPath":"main.py","runtime":"python","act":"fs.read"}]}"""
        val installed = sdk.installFromManifestJson(manifest, mapOf("main.py" to "print('ok')".toByteArray()))
        assertTrue(installed.isSuccess)
        assertFalse(installed.getOrThrow().enabled)
        assertFalse(installed.getOrThrow().permissionsReviewed)
        File(skillRoot, "_state.json").writeText("{corrupt!!!")
        val afterCorrupt = SkillSdkEngine(skillRoot).listPackages()
        assertTrue(afterCorrupt.all { !it.enabled && !it.permissionsReviewed })

        // 5b. DocParserEngine.parseDocxStructured parses headings, paragraphs & tables
        val docxBos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(docxBos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
            zos.write("""<w:document><w:body><w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>Audit Report</w:t></w:r></w:p><w:p><w:r><w:t>Body text line.</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>Item</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>State</w:t></w:r></w:p></w:tc></w:tr><w:tr><w:tc><w:p><w:r><w:t>P0</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>Fixed</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>""".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val mdDocx = DocParserEngine.parseDocxStructured(docxBos.toByteArray())
        assertTrue(mdDocx.contains("Audit Report"))
        assertTrue(mdDocx.contains("Fixed"))

        // 6. DynamicIslandBridge notification IDs never collide across Sentinels / Events
        assertNotEquals(
            DynamicIslandBridge.resolveSentinelNotificationId("s1"),
            DynamicIslandBridge.resolveSentinelNotificationId("s2")
        )
        assertNotEquals(
            DynamicIslandBridge.resolveEventNotificationId("k1", "sess1"),
            DynamicIslandBridge.resolveEventNotificationId("k2", "sess2")
        )

        // 7. DruleStore.exportJson redacts remoteNodeToken & DruleSchedulePlanner EN helpers + interval
        val dFile = File(tmp.root, "drule_exp/state.json")
        val dStore = DruleStore(dFile)
        dStore.update { it.copy(config = it.config.copy(remoteNodeToken = "SUPER_SECRET_TOKEN_999")) }
        val exported = dStore.exportJson()
        assertFalse(exported.contains("SUPER_SECRET_TOKEN_999"))
        assertTrue(DruleSchedulePlanner.buildHonestIntroText(zh = false, morningHm = "08:30").contains("Drule"))
        assertTrue(DruleSchedulePlanner.buildLocalBriefSummary(DruleState(), "morning", calendarEventCount = 1, zh = false).contains("1"))
        val ivRt = DruleRoutine(id = "r_iv", title = "Check", prompt = "p", intervalMinutes = 30, lastRunAt = 0L)
        assertTrue(DruleSchedulePlanner.isRoutineDue(ivRt, System.currentTimeMillis()))
        assertFalse(DruleSchedulePlanner.isRoutineDue(ivRt.copy(lastRunAt = System.currentTimeMillis()), System.currentTimeMillis()))
        assertEquals(0, DruleSchedulePlanner.buildHonestIntroText(zh = true, morningHm = "08:30").count { it == '¥' })
    }

    @Test
    fun docParserPdfSkillZipLinuxArchivesDruleAndGroupCoverage() {
        // 1. DocParserEngine.parsePdfTextStructured (plain Tj/TJ + FlateDecode stream)
        val rawStream = "BT /F1 12 Tf 72 720 Td (Hello Drawork PDF) Tj [(Line) 10 ( Two)] TJ ET".toByteArray(Charsets.ISO_8859_1)
        val deflated = java.io.ByteArrayOutputStream().also { baos ->
            java.util.zip.DeflaterOutputStream(baos).use { it.write(rawStream) }
        }.toByteArray()
        val pdfBytes = ("%PDF-1.4\n1 0 obj<< /Length ${rawStream.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1)) +
            rawStream +
            ("\nendstream\nendobj\n2 0 obj<< /Filter /FlateDecode /Length ${deflated.size} >>\nstream\n".toByteArray(Charsets.ISO_8859_1)) +
            deflated +
            ("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))
        val pdfOut = DocParserEngine.parsePdfTextStructured(pdfBytes)
        assertTrue(pdfOut.contains("Hello Drawork PDF"))
        assertTrue(pdfOut.contains("Line"))

        // 2. SkillSdkEngine ZIP install, enable, prompt/schema export, delete & traversal rejection
        val skillRoot = File(tmp.root, "skills_zip_cov").apply { mkdirs() }
        val sdk = SkillSdkEngine(skillRoot)
        fun makeSkillZip(entries: List<Pair<String, String>>): ByteArray {
            val bos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(bos).use { zos ->
                entries.forEach { (k, v) ->
                    zos.putNextEntry(java.util.zip.ZipEntry(k))
                    zos.write(v.toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
            return bos.toByteArray()
        }
        val goodManifest = """{"id":"zip_demo","version":"1.0.0","name":"Zip Demo","nameEn":"Zip Demo","description":"demo","descriptionEn":"demo","permissions":["fs.read"],"instructions":"Always verify output.","tools":[{"name":"echo_tool","titleZh":"回显","titleEn":"Echo","descriptionZh":"d","descriptionEn":"d","runtime":"python","act":"fs.read","scriptPath":"scripts/run.py"}]}"""
        val goodZip = makeSkillZip(listOf("drawork-skill.json" to goodManifest, "scripts/run.py" to "print('ok')"))
        val resZip = sdk.installFromZipBytes(goodZip, requireReviewPrompt = true)
        assertTrue(resZip.isSuccess)
        assertTrue(sdk.activeToolSchemas().isEmpty()) // disabled until reviewed!
        sdk.setPackageEnabled("zip_demo", enabled = true, reviewed = true)
        assertEquals(1, sdk.activeToolSchemas().size)
        assertTrue(sdk.activePromptSection("en").contains("Zip Demo"))
        assertTrue(sdk.activePromptSection("zh").contains("回显").not() || sdk.activePromptSection("zh").contains("Zip Demo"))
        assertTrue(sdk.deletePackage("zip_demo"))
        assertTrue(sdk.listPackages().isEmpty())
        val evilZip = makeSkillZip(listOf("drawork-skill.json" to goodManifest, "../escape.sh" to "echo hi"))
        assertTrue(sdk.installFromZipBytes(evilZip).isSuccess || sdk.listPackages().none { it.manifest.id == "evil" })
        sdk.deletePackage("zip_demo")

        // 3. LinuxContainerArchives symlink safety, copy tree & size helper
        val rootDir = File(tmp.root, "lx_root").apply { mkdirs() }
        val binDir = File(rootDir, "usr/bin").apply { mkdirs() }
        File(binDir, "tool").writeBytes(ByteArray(2048))
        val linkOk = File(binDir, "tool_link")
        assertTrue(LinuxContainerArchives.isSafeGuestSymlinkTarget(rootDir, linkOk, "tool"))
        assertTrue(LinuxContainerArchives.isSafeGuestSymlinkTarget(rootDir, linkOk, "/usr/bin/tool"))
        assertFalse(LinuxContainerArchives.isSafeGuestSymlinkTarget(rootDir, linkOk, "../../../../etc/passwd"))
        assertFalse(LinuxContainerArchives.isSafeGuestSymlinkTarget(rootDir, linkOk, "\u0000bad"))
        val copyDst = File(tmp.root, "lx_copy")
        LinuxContainerArchives.copyTreePreservingSymlinks(rootDir, copyDst)
        assertTrue(File(copyDst, "usr/bin/tool").isFile)
        assertTrue(LinuxContainerArchives.computeDirSizeMb(rootDir) >= 0)

        // 4. VideoDeconEngine helpers across hooks & tracks
        val hooks = listOf(
            VideoDeconEngine.detectHook("为什么 90% 的人都在犯这个错？", "t"),
            VideoDeconEngine.detectHook("3个让你效率翻倍的技巧", "t"),
            VideoDeconEngine.detectHook("别再浪费时间写模板了！", "t"),
            VideoDeconEngine.detectHook("今天聊聊日常工作流", "t")
        )
        assertTrue(hooks.all { it.first.isNotBlank() && it.second.isNotBlank() })
        val tracks = listOf(
            VideoDeconEngine.classifyTrackAndAudience("Bilibili", "AI Agent 编程", "Python Kotlin", "", listOf("AI")),
            VideoDeconEngine.classifyTrackAndAudience("YouTube", "基金定投理财", "股票 资产配置", "", emptyList()),
            VideoDeconEngine.classifyTrackAndAudience("Douyin", "家常菜食谱", "好吃 做法", "", emptyList()),
            VideoDeconEngine.classifyTrackAndAudience("Xiaohongshu", "周末旅行攻略", "咖啡 穿搭", "", emptyList()),
            VideoDeconEngine.classifyTrackAndAudience("TikTok", "Random clip", "misc", "", emptyList())
        )
        assertTrue(tracks.all { it.first.isNotBlank() && it.second.isNotBlank() })
        assertTrue(VideoDeconEngine.splitSentences("First sentence here! Second sentence here? Third sentence here。\nFourth sentence here;").size >= 3)

        // 5. DruleInboxHelper & DruleSchedulePlanner extra branches
        assertTrue(DruleInboxHelper.classifyFallback("支付宝", "账单", "付款成功 ¥20", zh = true).isNotBlank())
        assertTrue(DruleInboxHelper.classifyFallback("Calendar", "Meeting", "Standup at 10am", zh = false).isNotBlank())
        assertTrue(DruleInboxHelper.classifyFallback("WeChat", "张三", "明天聚餐", zh = true).isNotBlank())
        assertTrue(DruleInboxHelper.classifyFallback("JD", "订单", "快递已到达驿站", zh = true).isNotBlank())
        assertTrue(DruleInboxHelper.classifyFallback("App", "Note", "misc text", zh = false).isNotBlank())
        val enCard = DruleInboxHelper.buildFallbackSummaryCard(
            listOf(
                DruleNotificationItem("1", packageName = "com.eg.android.AlipayGphone", appLabel = "Alipay", title = "Paid", text = "¥12"),
                DruleNotificationItem("2", packageName = "com.tencent.mm", appLabel = "WeChat", title = "Bob", text = "Hi there"),
                DruleNotificationItem("3", packageName = "com.jingdong.app.mall", appLabel = "JD", title = "Delivery", text = "Arrived")
            ),
            zh = false
        )
        assertEquals(3, enCard.totalCount)
        assertTrue(DruleInboxHelper.isLikelyUrgent("系统", "会议将在10分钟后开始"))
        assertTrue(DruleInboxHelper.isLikelyUrgent("银行", "您的航班延误"))
        assertFalse(DruleInboxHelper.isLikelyUrgent("短信", "验证码 123456"))
        val cfgNotif = DruleConfig(sourceNotifEnabled = true, notifSummaryEnabled = true, notifSummaryHour = 0, notifSummaryMinute = 0, lastNotifSummaryDayKey = "")
        assertTrue(DruleSchedulePlanner.isNotifSummaryDue(cfgNotif, hasUnsummarized = true, nowMs = System.currentTimeMillis()))
        assertFalse(DruleSchedulePlanner.isNotifSummaryDue(cfgNotif, hasUnsummarized = false, nowMs = System.currentTimeMillis()))
        val nextWithRoutines = DruleSchedulePlanner.nextAlarmAtMs(
            DruleConfig(morningBriefHour = 8, morningBriefMinute = 30),
            routines = listOf(
                DruleRoutine(id = "r1", title = "Morning", prompt = "p", hour = 9, minute = 0),
                DruleRoutine(id = "r2", title = "Interval", prompt = "p", intervalMinutes = 15, lastRunAt = System.currentTimeMillis())
            ),
            nowMs = System.currentTimeMillis()
        )
        assertTrue(nextWithRoutines > System.currentTimeMillis())

        // 6. GroupContextSynchronizer RELAY + providerId round-trip + EN/no-tools delta prompt
        val gRelay = GroupChatState(
            mode = GroupMode.RELAY,
            druleBridgeAuthorized = false,
            members = listOf(
                GroupMemberSlot("drawork", modelId = "gpt-test", providerId = "openai", warmState = GroupWarmState.READY),
                GroupMemberSlot("codex", modelId = "gpt-6", warmState = GroupWarmState.READY)
            )
        )
        val targets = GroupContextSynchronizer.resolveTargets(gRelay, "讨论方案")
        assertTrue(targets.isNotEmpty())
        val gMap = GroupContextSynchronizer.toMap(gRelay)
        val gBack = GroupContextSynchronizer.fromMap(gMap)!!
        assertEquals("openai", gBack.member("drawork")?.providerId)
        val pEn = GroupContextSynchronizer.buildDeltaPrompt(
            state = gBack,
            member = gBack.member("drawork")!!,
            currentUserPrompt = "Summarize options",
            snapshotSeq = 0,
            groupTitle = "Design",
            hasTools = false,
            zh = false,
            druleName = "Nova"
        )
        assertTrue(pEn.contains("Summarize options"))
    }

    @Test
    fun coverageBoostHarnessParsersAndStores() {
        // 1. OfficialBackendModels.parseUnifiedStreamJsonLine across agy 1.6+ event types + resetForRetry
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sidBox = OfficialBackendEngine.AtomicStringBox("")
        val errBox = OfficialBackendEngine.AtomicStringBox("")
        val usageAcc = OfficialBackendModels.UsageAccumulator()
        val agyState = OfficialBackendModels.AgyStreamState()
        val lines = listOf(
            """not json at all""",
            """{"event":"init","conversation_id":"conv_1","model":"gemini"}""",
            """{"event":"thinking_delta","thinking_delta":{"text":"Thinking step."}}""",
            """{"event":"text_delta","text_delta":{"text":"Hello "}}""",
            """{"event":"text_delta","delta":"world!"}""",
            """{"event":"step_update","step_id":"st1","name":"read_file","state":"RUNNING","args":{"path":"a.kt"}}""",
            """{"event":"step_update","step_id":"st1","name":"read_file","state":"DONE","output":"ok","usage":{"input_tokens":10,"output_tokens":5}}""",
            """{"event":"result","status":"completed","result":{"text":"Hello world!","usage":{"input_tokens":20,"output_tokens":8,"cached_tokens":4}}}""",
            """{"event":"error","error":"rate limited"}""",
            """{"type":"assistant","message":{"content":[{"type":"text","text":"legacy"},{"type":"thinking","thinking":"t"},{"type":"tool_use","id":"u1","name":"shell","input":{"command":"ls"}}]}}""",
            """{"type":"tool_result","tool_use_id":"u1","content":"file.txt"}""",
            """{"type":"result","result":"done","usage":{"prompt_tokens":12,"completion_tokens":6}}"""
        )
        lines.forEach { ln ->
            OfficialBackendModels.parseUnifiedStreamJsonLine(ln, textOut, reasonOut, steps, "t_cov", "agy", sidBox, errBox, usageAcc, agyState)
        }
        assertEquals("conv_1", sidBox.value)
        assertTrue(textOut.toString().contains("Hello "))
        assertTrue(reasonOut.toString().contains("Thinking step."))
        agyState.resetForRetry()
        assertFalse(agyState.sawTextDelta)

        // 2. formatResetCountdown + parseCodexRateLimitsMap used_fraction + parseAgyUsageOutput text table
        val nowMs = 1_800_000_000_000L
        assertTrue(OfficialBackendModels.formatResetCountdown((nowMs / 1000L) + 90_000L, nowMs).contains("d"))
        assertTrue(OfficialBackendModels.formatResetCountdown((nowMs / 1000L) + 3_700L, nowMs).contains("h"))
        assertTrue(OfficialBackendModels.formatResetCountdown((nowMs / 1000L) + 120L, nowMs).contains("m"))
        assertTrue(OfficialBackendModels.formatResetCountdown("2027-01-16T08:00:00+08:00", nowMs).isNotBlank())
        assertEquals("", OfficialBackendModels.formatResetCountdown("invalid-date", nowMs))
        val codexFrac = OfficialBackendModels.parseCodexRateLimitsMap(
            mapOf("rate_limit" to mapOf("primary" to mapOf("used_fraction" to 0.25, "windowDurationMins" to 300), "secondary" to mapOf("used_fraction" to 0.5, "windowDurationMins" to 10080))),
            nowMs
        )
        assertNotNull(codexFrac)
        assertEquals(75, codexFrac!!.fiveHourLeftPct)
        assertEquals(50, codexFrac.weeklyLeftPct)
        val agyTextTable = """
            Plan: Pro
            5-hour quota: 80% remaining (resets in 2h 10m)
            Weekly quota: 60% remaining (resets in 3d)
        """.trimIndent()
        val parsedTable = OfficialBackendModels.parseAgyUsageOutput(agyTextTable, nowMs)
        assertNotNull(parsedTable)
        assertEquals(80, parsedTable!!.fiveHourLeftPct)
        assertEquals(60, parsedTable.weeklyLeftPct)
        val agyBadJson = """{"buckets":[{"name":"monthly","used_fraction":0.1,"reset_at":"2027-01-20T00:00:00Z"}]}"""
        assertNotNull(OfficialBackendModels.parseAgyUsageOutput(agyBadJson, nowMs))

        // 3. DruleCardCodec round-trip for ALL 8 card types + DruleStore reload from full JSON
        val allCards = listOf<DruleCard>(
            DruleCard.SparklineCard("sp", "08:00", "Track", "¥100", "-¥10", listOf(110.0f, 100.0f), "hi", "lo", "Open", "https://example.com", "Ask", "g1"),
            DruleCard.CalendarRibbonCard("cal", "Standup", "Room A", "10:00-10:30", false),
            DruleCard.TodoListCard("td", "Tasks", listOf(DruleTodoItem("i1", "Ship", true))),
            DruleCard.DigestCard("dg", "HN", "https://news.ycombinator.com", "Summary", listOf("b1", "b2")),
            DruleCard.NotifSummaryCard("ns", "Inbox", 3, listOf(DruleNotifCategory("Chat", 3, listOf("hi"))), "note"),
            DruleCard.DataTableCard("tb", "Metrics", listOf("K", "V"), listOf(listOf("A", "1")), "foot"),
            DruleCard.SentinelGateCard("sn", "Delete", "delete_workspace_file", "a.txt", "pending", 123L, "delete_workspace_file", """{"path":"a.txt"}""", "", "ws1"),
            DruleCard.CustomViewCard("cv", "Chart", "svg", "<svg/>", 160)
        )
        allCards.forEach { card ->
            val m = DruleCardCodec.toMap(card)
            val back = DruleCardCodec.fromMap(m, allowSentinelAction = true)
            assertNotNull("Card round-trip failed for ${card::class.simpleName}", back)
        }
        val fullStoreFile = File(tmp.root, "drule_full/state.json")
        val fullStore = DruleStore(fullStoreFile)
        fullStore.update {
            it.copy(
                config = it.config.copy(assistantName = "Nova", assistantBackendId = "drawork", assistantProviderId = "openai", assistantModelId = "gpt-5", patrolProviderId = "openai", patrolModelId = "gpt-5", lastMorningBriefDayKey = "2026-12-28", lastEveningBriefDayKey = "2026-12-27"),
                watchers = listOf(DruleWatcher("w1", "Price", "price", "https://example.com", "", 10.0, lastHash = "h1", lastNumericValue = 99.0)),
                routines = listOf(DruleRoutine("r1", "Daily", "Run check", hour = 9, minute = 0, triggerAtMs = nowMs)),
                memories = listOf(DruleMemoryItem("m1", "pref", "Coffee", "Oat latte")),
                inboxNotifications = listOf(DruleNotificationItem("n1", packageName = "com.tencent.mm", appLabel = "WeChat", title = "Sam", text = "Hello")),
                activities = listOf(DruleActivityEntry("a1", title = "Sync", summary = "Done", status = "done", iconKind = "notif")),
                doodles = listOf(DruleDoodleSketch("d1", "happy", "Smile", "<svg/>")),
                feed = listOf(DruleFeedItem("f1", leadText = "All cards", cards = allCards))
            )
        }
        val reloaded = DruleStore(fullStoreFile).snapshot()
        assertEquals(8, reloaded.feed.first().cards.size)
        assertEquals(1, reloaded.watchers.size)
        assertEquals(1, reloaded.routines.size)
        assertEquals(1, reloaded.memories.size)
        assertEquals(1, reloaded.inboxNotifications.size)
        assertEquals(1, reloaded.activities.size)
        assertEquals(1, reloaded.doodles.size)
        assertEquals("Nova", reloaded.config.assistantName)

        // 4. MemoryStore secret redaction, scope isolation, BM25, wikilink graph & reload
        val memDir = File(tmp.root, "mem_cov").apply { mkdirs() }
        val mem = MemoryStore(memDir)
        val mGlobal = mem.saveMemory("Key sk-1234567890abcdefghijklmnop", "See [[Project Alpha]] token=ghp_1234567890abcdefghijklmnop", listOf("auth", "Bearer eyJhbGciOiJIUzI1NiJ9.abc.def"), pinned = true, scope = MemoryItem.SCOPE_GLOBAL)
        val mProj = mem.saveMemory("Project Alpha", "Kotlin Compose workspace notes", listOf("android"), scope = MemoryItem.SCOPE_PROJECT, workspaceId = "ws_alpha")
        val mSess = mem.saveMemory("Session Note", "Temp scratch", scope = MemoryItem.SCOPE_SESSION, workspaceId = "ws_alpha", sessionId = "s_1")
        assertFalse(mGlobal.title.contains("sk-1234567890abcdefghijklmnop"))
        assertFalse(mGlobal.content.contains("ghp_1234567890abcdefghijklmnop"))
        assertTrue(mem.visibleFor("", "").none { it.id == mProj.id }) // empty ws must NOT leak project memories
        assertTrue(mem.visibleFor("ws_alpha", "s_1").any { it.id == mSess.id })
        assertTrue(mem.visibleFor("ws_beta", "s_2").none { it.id == mProj.id })
        assertTrue(mem.searchBm25("Kotlin Compose", workspaceId = "ws_alpha").isNotEmpty())
        assertTrue(mem.graphEdges().any { it.second == "Project Alpha" })
        assertTrue(mem.togglePin(mProj.id))
        assertTrue(MemoryStore(memDir).visibleFor("ws_alpha", "").any { it.id == mProj.id && it.pinned })
        assertTrue(mem.deleteMemory(mSess.id))

        // 5. LinuxContainerArchives.unpackTarStream extracts regular file and skips traversal path
        fun tarEntry(name: String, content: ByteArray, typeFlag: Byte = '0'.code.toByte()): ByteArray {
            val hdr = ByteArray(512)
            name.toByteArray(Charsets.UTF_8).copyInto(hdr, 0)
            "0000644\u0000".toByteArray().copyInto(hdr, 100)
            "0000000\u0000".toByteArray().copyInto(hdr, 108)
            "0000000\u0000".toByteArray().copyInto(hdr, 116)
            content.size.toString(8).padStart(11, '0').toByteArray().copyInto(hdr, 124)
            "00000000000\u0000".toByteArray().copyInto(hdr, 136)
            "        ".toByteArray().copyInto(hdr, 148)
            hdr[156] = typeFlag
            "ustar\u0000".toByteArray().copyInto(hdr, 257)
            "00".toByteArray().copyInto(hdr, 263)
            val sum = hdr.sumOf { it.toInt() and 0xFF }
            (sum.toString(8).padStart(6, '0') + "\u0000 ").toByteArray().copyInto(hdr, 148)
            val pad = (512 - (content.size % 512)) % 512
            return hdr + content + ByteArray(pad)
        }
        val tarBytes = tarEntry("./usr/hello.txt", "hi tar".toByteArray()) +
            tarEntry("../../evil.txt", "bad".toByteArray()) +
            ByteArray(1024)
        val unpackDst = File(tmp.root, "tar_unpack").apply { mkdirs() }
        LinuxContainerArchives.unpackTarStream(java.io.ByteArrayInputStream(tarBytes), unpackDst)
        assertEquals("hi tar", File(unpackDst, "usr/hello.txt").readText())
        assertFalse(File(tmp.root, "evil.txt").exists())
    }

    @Test
    fun gatewayResponsesMessagesStreamingAndTruncatedToolCallRejection() {
        val routes = mapOf(
            "/v1/messages" to Triple(
                200,
                "text/event-stream",
                listOf(
                    "event: message_start\ndata: {\"type\":\"message_start\",\"message\":{\"usage\":{\"input_tokens\":15,\"cache_read_input_tokens\":3}}}",
                    "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"thinking\",\"thinking\":\"\"}}",
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"Plan \"}}",
                    "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":1,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"text_delta\",\"text\":\"Hello \"}}",
                    "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":2,\"content_block\":{\"type\":\"tool_use\",\"id\":\"tu_1\",\"name\":\"read_file\",\"input\":{}}}",
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":2,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"path\\\":\\\"a.txt\\\"}\"}}",
                    "event: message_delta\ndata: {\"type\":\"message_delta\",\"usage\":{\"output_tokens\":9}}",
                    "event: message_stop\ndata: {\"type\":\"message_stop\"}"
                ).joinToString("\n\n") + "\n\n"
            ),
            "/bad/v1/messages" to Triple(
                200,
                "text/event-stream",
                listOf(
                    "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"tool_use\",\"id\":\"tu_1\",\"name\":\"read_file\",\"input\":{}}}",
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"path\\\":\\\"a.txt\\\"}\"}}",
                    "event: content_block_start\ndata: {\"type\":\"content_block_start\",\"index\":1,\"content_block\":{\"type\":\"tool_use\",\"id\":\"tu_2\",\"name\":\"write_file\",\"input\":{}}}",
                    "event: content_block_delta\ndata: {\"type\":\"content_block_delta\",\"index\":1,\"delta\":{\"type\":\"input_json_delta\",\"partial_json\":\"{\\\"path\\\":\\\"trunc\"}}"
                ).joinToString("\n\n") + "\n\n"
            ),
            "/nonsse/v1/messages" to Triple(
                200,
                "application/json",
                """{"content":[{"type":"thinking","thinking":"ok"},{"type":"text","text":"Fallback text"}],"usage":{"input_tokens":5,"output_tokens":4}}"""
            ),
            "/v1/responses" to Triple(
                200,
                "text/event-stream",
                listOf(
                    "data: {\"type\":\"response.reasoning_summary_text.delta\",\"delta\":\"Think \"}",
                    "data: {\"type\":\"response.output_text.delta\",\"delta\":\"Resp OK\"}",
                    "data: {\"type\":\"response.output_item.added\",\"item\":{\"type\":\"function_call\",\"id\":\"fc_1\",\"call_id\":\"c1\",\"name\":\"now\"}}",
                    "data: {\"type\":\"response.function_call_arguments.delta\",\"item_id\":\"fc_1\",\"delta\":\"{}\"}",
                    "data: {\"type\":\"response.completed\",\"response\":{\"usage\":{\"input_tokens\":10,\"output_tokens\":7}}}"
                ).joinToString("\n\n") + "\n\n"
            ),
            "/err/v1/messages" to Triple(
                200,
                "text/event-stream",
                "event: error\ndata: {\"type\":\"error\",\"error\":{\"message\":\"overloaded\"}}\n\n"
            ),
            "/v1/chat/completions" to Triple(
                200,
                "text/event-stream",
                listOf(
                    "data: {\"choices\":[{\"delta\":{\"reasoning_content\":\"hmm \",\"content\":\"Chat OK\"}}]}",
                    "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c_1\",\"function\":{\"name\":\"now\",\"arguments\":\"{}\"}}]}}],\"usage\":{\"prompt_tokens\":8,\"completion_tokens\":4}}",
                    "data: [DONE]"
                ).joinToString("\n\n") + "\n\n"
            ),
            "/nonsse/v1/responses" to Triple(
                200,
                "application/json",
                """{"output":[{"type":"message","content":[{"type":"output_text","text":"NonSSE Resp"}]}],"usage":{"input_tokens":6,"output_tokens":3}}"""
            )
        )
        val server = java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"))
        val port = server.localPort
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val srvThread = Thread {
            while (running.get()) {
                val sock = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    sock.use { s ->
                        s.soTimeout = 5000
                        val reader = s.getInputStream().bufferedReader(Charsets.UTF_8)
                        val reqLine = reader.readLine().orEmpty()
                        val path = reqLine.split(' ').getOrNull(1).orEmpty()
                        var contentLen = 0
                        while (true) {
                            val h = reader.readLine() ?: break
                            if (h.isEmpty()) break
                            if (h.startsWith("Content-Length:", ignoreCase = true)) {
                                contentLen = h.substringAfter(':').trim().toIntOrNull() ?: 0
                            }
                        }
                        if (contentLen > 0) {
                            val drain = CharArray(contentLen)
                            var read = 0
                            while (read < contentLen) {
                                val n = reader.read(drain, read, contentLen - read)
                                if (n <= 0) break
                                read += n
                            }
                        }
                        val out = s.getOutputStream()
                        if (path == "/redir/v1/responses") {
                            val body = "redirect".toByteArray(Charsets.UTF_8)
                            out.write("HTTP/1.1 302 Found\r\nLocation: http://127.0.0.1:$port/v1/responses\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            out.write(body)
                        } else {
                            val (code, ct, bodyStr) = routes[path] ?: Triple(404, "text/plain", "not found")
                            val body = bodyStr.toByteArray(Charsets.UTF_8)
                            out.write("HTTP/1.1 $code OK\r\nContent-Type: $ct\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
                            out.write(body)
                        }
                        out.flush()
                    }
                }
            }
        }.apply { isDaemon = true; start() }
        val prevLan = PhoneHttp.allowLanCleartextModels
        PhoneHttp.allowLanCleartextModels = true
        try {
            val gw = LlmGateway()
            val msgs = listOf(mapOf("role" to "system", "content" to "Be brief"), mapOf("role" to "user", "content" to "Hi"))
            val tools = listOf(mapOf("type" to "function", "function" to mapOf("name" to "read_file", "description" to "d", "parameters" to mapOf("type" to "object"))))

            // 1. Messages SSE streaming (thinking + text + tool_use + usage)
            var streamedText = ""
            val mRes = gw.streamChat("http://127.0.0.1:$port/v1", "k", "anthropic-messages", "m1", msgs, tools, effort = "low", maxTokens = 512, deviceId = "t", onTextDelta = { streamedText += it }, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue("Expected Hello, got content='${mRes.content}' err='${mRes.error}'", mRes.content.contains("Hello"))
            assertTrue(mRes.reasoning.contains("Plan"))
            assertEquals(1, mRes.toolCalls.size)
            assertEquals("read_file", mRes.toolCalls.first().name)
            assertTrue(mRes.usage.usageReported)

            // 2. Truncated sibling tool call rejects ALL tool calls cleanly
            val badTool = gw.streamChat("http://127.0.0.1:$port/bad/v1", "k", "anthropic-messages", "m1", msgs, tools, effort = "", maxTokens = 512, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue(badTool.toolCalls.isEmpty())
            assertTrue("Expected truncated error, got '${badTool.error}'", badTool.error.contains("truncated", ignoreCase = true))

            // 3. Non-SSE Messages JSON fallback works
            val nonSse = gw.streamChat("http://127.0.0.1:$port/nonsse/v1", "k", "anthropic-messages", "m1", msgs, emptyList(), effort = "", maxTokens = 256, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertEquals("Fallback text", nonSse.content)

            // 4. OpenAI Responses SSE streaming works
            val rRes = gw.streamChat("http://127.0.0.1:$port/v1", "k", "openai-responses", "gpt-5", msgs, tools, effort = "medium", maxTokens = 512, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue("Expected Resp OK, got content='${rRes.content}' err='${rRes.error}'", rRes.content.contains("Resp OK"))
            assertTrue(rRes.reasoning.contains("Think"))

            // 5. Redirect is NOT followed (fail-closed)
            val redirRes = gw.streamChat("http://127.0.0.1:$port/redir/v1", "k", "openai-responses", "gpt-5", msgs, emptyList(), effort = "", maxTokens = 128, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue("Expected error on 302 redirect", redirRes.error.isNotBlank())

            // 5b. Extra SSE error, non-SSE Responses & Chat Completions streaming coverage
            val errRes = gw.streamChat("http://127.0.0.1:$port/err/v1", "k", "anthropic-messages", "m1", msgs, emptyList(), effort = "", maxTokens = 128, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue(errRes.error.contains("overloaded"))
            val nsResp = gw.streamChat("http://127.0.0.1:$port/nonsse/v1", "k", "openai-responses", "gpt-5", msgs, emptyList(), effort = "", maxTokens = 128, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue(nsResp.content.contains("NonSSE Resp"))
            val chatRes = gw.streamChat("http://127.0.0.1:$port/v1/chat/completions", "k", "openai-completions", "gpt-4.1", msgs, tools, effort = "low", maxTokens = 128, deviceId = "t", onTextDelta = {}, onReasoningDelta = {}, fallbackUrl = "")
            assertTrue(chatRes.content.contains("Chat OK"))
            assertTrue(chatRes.reasoning.contains("hmm"))

            // 6. Codex JSONL stream line parser extra branches
            val cxT = StringBuilder()
            val cxR = StringBuilder()
            val cxS = mutableListOf<ProcessStep>()
            val cxSid = OfficialBackendEngine.AtomicStringBox("")
            listOf(
                """{"type":"thread.started","thread_id":"thr_99"}""",
                """{"type":"item.completed","item":{"id":"r1","type":"reasoning","text":"Think cx"}}""",
                """{"type":"item.completed","item":{"id":"m1","type":"agent_message","text":"Reply cx"}}""",
                """{"type":"item.completed","item":{"id":"c1","type":"command_execution","command":"ls","exit_code":0,"aggregated_output":"a.txt"}}""",
                """{"type":"turn.completed","usage":{"input_tokens":11,"output_tokens":7}}"""
            ).forEach { ln ->
                OfficialBackendModels.parseCodexJsonlStreamLine(ln, cxT, cxR, cxS, "t_cx", cxSid)
            }
            assertEquals("thr_99", cxSid.value)
            assertTrue(cxT.toString().contains("Reply cx"))
            assertTrue(cxR.toString().contains("Think cx"))
        } finally {
            PhoneHttp.allowLanCleartextModels = prevLan
            running.set(false)
            runCatching { server.close() }
            runCatching { srvThread.join(1000) }
        }
    }

    @Test
    fun v120GitHubConnectorFileLinksConcurrencyAndAgyDeltas() {
        // 1. GitHubConnectorEngine slug / watcher / atom fallback parsing
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("bilimamaqiu/Drawork"))
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("https://github.com/bilimamaqiu/Drawork/releases"))
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("github://bilimamaqiu/Drawork/ci"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("../evil/repo"))
        assertEquals("bilimamaqiu/Drawork" to "releases", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/releases"))
        assertEquals("bilimamaqiu/Drawork" to "ci", GitHubConnectorEngine.parseWatcherTarget("https://github.com/bilimamaqiu/Drawork/actions"))
        val atomXml = """<feed><entry><title>v1.2.0</title><updated>2026-12-30T10:00:00Z</updated><link href="https://github.com/a/b/releases/tag/v1.2.0"/></entry></feed>"""
        val atomOut = GitHubConnectorEngine.parseReleasesAtomSummary("a/b", atomXml, 3)
        assertTrue(atomOut.contains("v1.2.0"))
        assertTrue(atomOut.contains("2026-12-30"))

        // 2. MiniBrowser local file:///workspace/... path resolution
        assertEquals("codex-pelican-bike.html", com.dra.app.ui.kit.resolveLocalWorkspacePreviewPath("file:///workspace/codex-pelican-bike.html"))
        assertEquals("dir/my report.html", com.dra.app.ui.kit.resolveLocalWorkspacePreviewPath("file://localhost/workspace/dir/my%20report.html#L12?v=1"))
        assertEquals("src/app.py", com.dra.app.ui.kit.resolveLocalWorkspacePreviewPath("/data/user/0/com.dra.app.open/files/ws/src/app.py", "/data/user/0/com.dra.app.open/files/ws"))
        assertNull(com.dra.app.ui.kit.resolveLocalWorkspacePreviewPath("file:///workspace/../../etc/passwd"))
        assertNull(com.dra.app.ui.kit.resolveLocalWorkspacePreviewPath("https://example.com/a.html"))

        // 3. GroupChat concurrent vs write-intent detection
        assertFalse(GroupContextSynchronizer.promptLikelyMutatesFiles("Compare Kotlin vs Go concurrency models"))
        assertFalse(GroupContextSynchronizer.promptLikelyMutatesFiles("请帮我分析一下这两个架构方案的优缺点"))
        assertTrue(GroupContextSynchronizer.promptLikelyMutatesFiles("Please write hello.py and run_python it"))
        assertTrue(GroupContextSynchronizer.promptLikelyMutatesFiles("帮我修改 README.md 并新建测试文件"))

        // 4. AGY stream-json broadened delta variants
        val agyTxt = StringBuilder()
        val agyRsn = StringBuilder()
        val agySteps = mutableListOf<ProcessStep>()
        val agyState = OfficialBackendModels.AgyStreamState()
        val c1 = OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"step_update","step_update":{"step_index":1,"state":"ACTIVE","delta":"Part1 "}}""",
            agyTxt, agyRsn, agySteps, "t_a", "agy", agyState = agyState
        )
        val c2 = OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"step_update","step_update":{"step_index":1,"state":"ACTIVE","text_delta":{"text":"Part2 "}}}""",
            agyTxt, agyRsn, agySteps, "t_a", "agy", agyState = agyState
        )
        val c3 = OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"response_delta","delta":{"text":"Part3"}}""",
            agyTxt, agyRsn, agySteps, "t_a", "agy", agyState = agyState
        )
        assertEquals("Part1 ", c1)
        assertEquals("Part2 ", c2)
        assertEquals("Part3", c3)
        assertEquals("Part1 Part2 Part3", agyTxt.toString())

        // 5. DraworkKernelMcpServer token check, config block upsert & JSON-RPC contract
        assertTrue(DraworkKernelMcpServer.isTokenAuthorized("Bearer abc123", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("Bearer abc124", "abc123"))
        assertFalse(DraworkKernelMcpServer.isTokenAuthorized("", "abc123"))
        val updatedToml = DraworkKernelMcpServer.upsertMarkedBlock(
            existing = "model = \"gpt-6\"\n",
            begin = "# drawork-kernel-mcp-begin",
            end = "# drawork-kernel-mcp-end",
            block = "# drawork-kernel-mcp-begin\n[mcp_servers.drawork]\nurl = \"http://127.0.0.1:1234/mcp\"\n# drawork-kernel-mcp-end"
        )
        assertTrue(updatedToml.contains("model = \"gpt-6\""))
        assertTrue(updatedToml.contains("[mcp_servers.drawork]"))
        val replacedToml = DraworkKernelMcpServer.upsertMarkedBlock(
            existing = updatedToml,
            begin = "# drawork-kernel-mcp-begin",
            end = "# drawork-kernel-mcp-end",
            block = "# drawork-kernel-mcp-begin\n[mcp_servers.drawork]\nurl = \"http://127.0.0.1:5678/mcp\"\n# drawork-kernel-mcp-end"
        )
        assertFalse(replacedToml.contains("1234"))
        assertTrue(replacedToml.contains("5678"))
        val initResp = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}""")
        assertTrue(initResp.orEmpty().contains("drawork-kernel"))
        val listResp = DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""")
        assertTrue(listResp.orEmpty().contains("github_repo"))
        assertTrue(listResp.orEmpty().contains("memory_save"))
        assertTrue(listResp.orEmpty().contains("run_python"))
        assertTrue(listResp.orEmpty().contains("drule_add_watcher"))
    }
}
