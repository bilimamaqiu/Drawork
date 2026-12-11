package com.dra.app

import com.dra.app.harness.*
import com.dra.app.ui.L
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class HarnessUnitTest {

    @Test
    fun toolsRosterMatchesV5GroupsAndAutomationFlags() {
        assertEquals(8, ToolsCatalog.GROUPS.size)
        // Verify all tool names are unique and screen/browser control tools are enabled on-device
        val names = ToolsCatalog.ALL.map { it.name }
        assertEquals(names.size, names.distinct().size)
        val phoneOrDesktopTools = setOf(
            "computer_control", "browser_control", "desktop_ground", "desktop_recover",
            "video_analyze", "video_fastlook"
        )
        assertTrue(names.containsAll(phoneOrDesktopTools))
        val blockedCount = ToolsCatalog.ALL.count { it.desktopOnly }
        assertEquals(0, blockedCount)
        assertTrue(ToolsCatalog.ALL.size >= 42)
    }

    @Test
    fun phoneControlGuardBlocksMutatingSystemDialogs() {
        assertNotNull(PhoneControlGuard.checkAllowed("com.android.packageinstaller", "click"))
        assertNotNull(PhoneControlGuard.checkAllowed("com.miui.securitycenter", "tap"))
        assertNotNull(PhoneControlGuard.checkAllowed("com.android.settings", "type"))
        assertNull(PhoneControlGuard.checkAllowed("com.android.settings", "screen"))
        assertNull(PhoneControlGuard.checkAllowed("com.android.settings", "back"))
        assertNull(PhoneControlGuard.checkAllowed("com.ss.android.ugc.aweme", "click"))
    }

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
    fun accessTierFailClosedRules() {
        assertTrue(AccessTier.mustAsk("write_file", AccessTier.ACT_FS_WRITE, AccessTier.GUARDED, toolKnown = true))
        assertFalse(AccessTier.mustAsk("read_file", AccessTier.ACT_FS_READ, AccessTier.GUARDED, toolKnown = true))
        assertFalse(AccessTier.mustAsk("todo_write", AccessTier.ACT_FS_WRITE, AccessTier.GUARDED, toolKnown = true))
        assertFalse(AccessTier.mustAsk("write_file", AccessTier.ACT_FS_WRITE, AccessTier.FREE, toolKnown = true))
        // Fail closed when tool unknown, action unknown, or confirmation unanswered
        assertTrue(AccessTier.mustAsk("unknown_x", AccessTier.ACT_FS_READ, AccessTier.FREE, toolKnown = false))
        assertTrue(AccessTier.mustAsk("read_file", "unknown.act", AccessTier.FREE, toolKnown = true))
        assertFalse(AccessTier.allowed(AccessTier.GUARDED, AccessTier.ACT_FS_WRITE, asked = null))
        assertTrue(AccessTier.allowed(AccessTier.GUARDED, AccessTier.ACT_FS_WRITE, asked = true))
    }

    @Test
    fun canonicalFileFenceAndUnifiedDiffWork() {
        val dir = Files.createTempDirectory("dra_test_ws").toFile()
        try {
            assertNotNull(HarnessCore.inside(dir, "docs/hello.txt"))
            assertNull(HarnessCore.inside(dir, "../escape.txt"))
            assertNull(HarnessCore.inside(dir, "a/../../escape.txt"))

            val node = FileNode(dir, "note.txt", "workshop")
            assertTrue(node.put("alpha\nbeta\ngamma", append = false))
            assertEquals("alpha\nbeta\ngamma", node.text())

            val (adds, dels, diff) = WorkspaceManager.computeUnifiedDiff("workshop/note.txt", "alpha\nbeta", "alpha\nbeta2\ngamma")
            assertEquals(2, adds)
            assertEquals(1, dels)
            assertTrue(diff.contains("-beta"))
            assertTrue(diff.contains("+beta2"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun memoryBm25AndWikilinkGraphSearch() {
        val dir = Files.createTempDirectory("dra_test_mem").toFile()
        try {
            val mem = MemoryStore(dir)
            mem.saveMemory("Drawork Harness", "Runs local Python 3.13 and Node 26 using [[Architecture Spec]].", pinned = true)
            mem.saveMemory("Architecture Spec", "Warm Paper UI with 21 screens and E2EE relay.")
            mem.saveMemory("Grocery", "Buy coffee beans and oat milk.")

            val hits = mem.searchBm25("Python Node architecture", limit = 5)
            assertTrue(hits.isNotEmpty())
            assertEquals("Drawork Harness", hits.first().first.title)

            val edges = mem.graphEdges()
            assertEquals(1, edges.size)
            assertEquals("Drawork Harness", edges[0].first)
            assertEquals("Architecture Spec", edges[0].second)
            assertEquals("linked", edges[0].third)
        } finally {
            dir.deleteRecursively()
        }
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
    fun xlsxCsvAndOoxmlExportRoundTrip() {
        val rows = listOf(listOf("Item", "Price"), listOf("Book", "42"), listOf("Pen", "5.5"))
        val docxBytes = EngineFs.writeDocxBytes("Hello Drawork DOCX")
        val extractedDocx = EngineFs.extractOoxml("docx", docxBytes)
        assertTrue(extractedDocx.contains("Hello Drawork DOCX"))

        val pdfBytes = EngineFs.writeSimplePdfBytes("Drawork PDF Export Line")
        assertTrue(String(pdfBytes, Charsets.ISO_8859_1).startsWith("%PDF-1.4"))
        assertTrue(EngineFs.extractPdfText(pdfBytes).contains("Drawork PDF Export Line"))

        val xlsxBytes = EngineFs.writeXlsxBytes(rows)
        assertTrue(xlsxBytes.isNotEmpty())
        val parsedCsv = EngineFs.parseCsvRows("a,b\n\"c,d\",12\n")
        assertEquals(2, parsedCsv.size)
        assertEquals("c,d", parsedCsv[1][0])
    }

    @Test
    fun openaiChatUrlAndProtocolNormalization() {
        assertEquals("https://api.example.com/api/v1/chat/completions", LlmGateway.openaiChatUrl("https://api.example.com"))
        assertEquals("http://localhost:11434/api/v1/chat/completions", LlmGateway.openaiChatUrl("http://localhost:11434/"))
        assertEquals("https://api.openai.com/v1/chat/completions", LlmGateway.openaiChatUrl("https://api.openai.com/v1"))
        assertEquals("https://example.com/api/v1/chat/completions", LlmGateway.openaiChatUrl("https://example.com/api/v1/chat/completions"))
    }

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
    fun embeddedGitAndJavaShellRoutingWorks() {
        val dir = Files.createTempDirectory("dra_test_git_shell").toFile()
        try {
            val vGit = EngineRuntimes.runBuiltinShellOrProcess("git --version", dir)
            assertTrue(vGit.ok)
            assertTrue(vGit.body.contains("JGit"))

            val wGit = EngineRuntimes.runBuiltinShellOrProcess("which git", dir)
            assertTrue(wGit.ok)
            assertTrue(wGit.body.contains("jgit"))

            val vJava = EngineRuntimes.runBuiltinShellOrProcess("java -version", dir)
            assertTrue(vJava.ok)
            assertTrue(vJava.body.contains("java version"))

            val wJava = EngineRuntimes.runBuiltinShellOrProcess("which java", dir)
            assertTrue(wJava.ok)
            assertTrue(wJava.body.contains("JVM") || wJava.body.contains("app_process"))

            File(dir, "hello.txt").writeText("hi")
            val chain = EngineRuntimes.runBuiltinShellOrProcess(
                "git init && git add . && git commit -m \"init commit\" && git log -n 1",
                dir
            )
            assertTrue(chain.body, chain.ok)
            assertTrue(File(dir, ".git").isDirectory)
            assertTrue(chain.body.contains("init commit"))

            val multi = EngineRuntimes.runBuiltinShellOrProcess(
                "git --version 2>&1\necho ---\njava -version 2>&1\necho ---\ngit status 2>&1",
                dir
            )
            assertTrue(multi.body, multi.ok)
            assertTrue(multi.body.contains("embedded JGit"))
            assertTrue(multi.body.contains("java version"))
            assertTrue(multi.body.contains("working tree clean"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun devicePermissionsAndLocationToolSpec() {
        val status = DevicePermissionStatus(
            accessibilityReady = true,
            overlayReady = false,
            cameraReady = true,
            notificationsReady = true,
            allFilesReady = true,
            locationReady = true,
            batteryUnrestrictedReady = false,
            accessibilityStalled = false
        )
        assertEquals(7, status.totalCount)
        assertEquals(5, status.grantedCount)
        val spec = ToolsCatalog.find("computer_control")
        assertNotNull(spec)
        assertTrue(spec!!.descZh.contains("定位"))
        assertTrue(spec.descEn.contains("location"))
    }

    @Test
    fun turnFileChangesAndMarketModelWorkCleanly() {
        val fc = com.dra.app.data.local.TurnFileChange(
            path = "workshop/index.html",
            op = "create",
            adds = 12,
            dels = 0,
            diffText = "+<h1>Hello</h1>"
        )
        val msg = com.dra.app.data.local.ChatMessage(
            id = "a_1",
            role = "assistant",
            content = "Created index.html",
            fileChanges = listOf(fc)
        )
        assertEquals(1, msg.fileChanges.size)
        assertEquals("create", msg.fileChanges.first().op)

        val (meta, body) = SkillStore.parseFrontmatter(
            """
            ---
            name: skill-reviewer
            description: Strict code review workflow
            ---
            Check all diffs carefully.
            """.trimIndent()
        )
        assertEquals("skill-reviewer", meta["name"])
        assertEquals("Strict code review workflow", meta["description"])
        assertEquals("Check all diffs carefully.", body)

        val entry = MarketEntry(
            id = "skill-reviewer",
            title = "Code Reviewer",
            kind = "skill",
            category = "开发",
            description = "Strict review",
            version = "1.0.0",
            author = "Drawork",
            provides = listOf("Diff Review"),
            featured = true
        )
        assertTrue(entry.featured)
        assertEquals("Drawork", entry.author)
    }

    @Test
    fun userPromptPartsFormattingAndMcpPresetsWork() {
        val prompt = """
            请帮我分析这张截图和日志

            [Attached files: capture_1.jpg, crash.log]
            [Working reserves in workspace: notes.md]
        """.trimIndent()
        val parts = com.dra.app.ui.kit.parseUserPromptParts(prompt)
        assertEquals("请帮我分析这张截图和日志", parts.body)
        assertEquals(listOf("capture_1.jpg", "crash.log"), parts.attachedFiles)
        assertEquals(listOf("notes.md"), parts.reserves)
        assertEquals("512B", com.dra.app.ui.kit.formatFileSizeLabel(512))
        assertEquals("2KB", com.dra.app.ui.kit.formatFileSizeLabel(2048))

        assertTrue(McpManager.OFFLINE_PRESETS.size >= 8)
        assertTrue(McpManager.REMOTE_QUICK_PRESETS.size >= 7)
    }

    @Test
    fun sessionScopedGitSnapshotDistinguishesRepos() {
        val root = Files.createTempDirectory("dra-git-mgr-test").toFile()
        try {
            val repoA = File(root, "ws_alpha").apply { mkdirs() }
            val repoB = File(root, "ws_beta").apply { mkdirs() }

            assertFalse(EngineRuntimes.inspectGitRepo(repoA).isRepo)
            assertTrue(EngineRuntimes.initGitRepo(repoA).ok)
            File(repoA, "alpha.txt").writeText("v1\n")
            assertTrue(EngineRuntimes.commitGitRepo(repoA, "init alpha").ok)
            assertTrue(EngineRuntimes.checkoutGitBranch(repoA, "feature/alpha", create = true).ok)
            File(repoA, "dirty.log").writeText("pending\n")

            assertTrue(EngineRuntimes.initGitRepo(repoB).ok)
            File(repoB, "beta.kt").writeText("fun beta() = 1\n")
            assertTrue(EngineRuntimes.commitGitRepo(repoB, "init beta").ok)

            val snapA = EngineRuntimes.inspectGitRepo(repoA)
            val snapB = EngineRuntimes.inspectGitRepo(repoB)

            assertTrue(snapA.isRepo)
            assertEquals("feature/alpha", snapA.branch)
            assertTrue(snapA.branches.contains("feature/alpha"))
            assertTrue(snapA.untracked.contains("dirty.log"))
            assertEquals("init alpha", snapA.commits.firstOrNull()?.message)

            assertTrue(snapB.isRepo)
            assertNotEquals("feature/alpha", snapB.branch)
            assertEquals(0, snapB.dirtyCount)
            assertEquals("init beta", snapB.commits.firstOrNull()?.message)
        } finally {
            root.deleteRecursively()
        }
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
    fun fullAccessLiabilityTextIncludesUserResponsibility() {
        val zhDesc = L.get("zh", "tier_free_desc")
        val zhModal = L.get("zh", "tier_auto_confirm_desc")
        val zhAck = L.get("zh", "tier_auto_confirm_ack")
        assertTrue(zhDesc.contains("用户本人自行承担"))
        assertTrue(zhDesc.contains("与 Drawork 官方无关"))
        assertTrue(zhModal.contains("由用户本人自行承担"))
        assertTrue(zhModal.contains("与 Drawork 官方无关"))
        assertTrue(zhAck.contains("自愿承担"))

        val enDesc = L.get("en", "tier_free_desc")
        val enModal = L.get("en", "tier_auto_confirm_desc")
        assertTrue(enDesc.contains("solely by the user"))
        assertTrue(enDesc.contains("unrelated to Drawork official"))
        assertTrue(enModal.contains("belong solely to you"))
        assertTrue(enModal.contains("no relation to Drawork official"))
    }

    @Test
    fun composerTriggerDetectsAndReplacesSlashAndAt() {
        val slash = com.dra.app.ui.kit.detectComposerTrigger("/go", 3)
        assertTrue(slash.open)
        assertEquals("/", slash.mode)
        assertEquals("go", slash.query)
        val (replacedSlash, slashCursor) = com.dra.app.ui.kit.replaceComposerTrigger("/go", slash, "")
        assertEquals("", replacedSlash)
        assertEquals(0, slashCursor)

        val midAt = com.dra.app.ui.kit.detectComposerTrigger("请参考 @dev 然后修改", 8)
        assertTrue(midAt.open)
        assertEquals("@", midAt.mode)
        assertEquals("dev", midAt.query)
        val (replacedAt, atCursor) = com.dra.app.ui.kit.replaceComposerTrigger("请参考 @dev 然后修改", midAt, "")
        assertEquals("请参考 然后修改", replacedAt)
        assertEquals(4, atCursor)

        // URL path must NOT trigger slash menu
        val urlTrig = com.dra.app.ui.kit.detectComposerTrigger("https://example.com/path", 24)
        assertFalse(urlTrig.open)

        // Quick toggle inserts and removes cleanly
        val (opened, c1) = com.dra.app.ui.kit.toggleQuickTriggerSymbol("总结一下", 4, "@")
        assertEquals("总结一下 @", opened)
        assertEquals(6, c1)
        val (closed, c2) = com.dra.app.ui.kit.toggleQuickTriggerSymbol(opened, c1, "@")
        assertEquals("总结一下 ", closed)
        assertEquals(5, c2)
    }

    @Test
    fun shellBuiltinHandlesRuntimeVersionsAndPaths() {
        val dir = Files.createTempDirectory("dra-shell-ver").toFile()
        try {
            val pyOut = EngineRuntimes.runBuiltinShellOrProcess("python3 --version", dir)
            assertTrue(pyOut.ok)
            assertTrue(pyOut.body.contains("3.13"))

            val nodeOut = EngineRuntimes.runBuiltinShellOrProcess("node -v && npm -v", dir)
            assertTrue(nodeOut.ok)
            assertTrue(nodeOut.body.contains("v26"))
            assertTrue(nodeOut.body.contains("10."))

            val whichOut = EngineRuntimes.runBuiltinShellOrProcess("which python node git", dir)
            assertTrue(whichOut.ok)
            assertTrue(whichOut.body.contains("cpython"))
            assertTrue(whichOut.body.contains("javet-node"))
            assertTrue(whichOut.body.contains("jgit"))

            val chainedExec = EngineRuntimes.runBuiltinShellOrProcess(
                cmd = "python3 -c \"print(42)\"",
                rootDir = dir,
                pyInlineExec = { code -> ToolOutput(true, "py", "ran:$code") }
            )
            assertTrue(chainedExec.ok)
            assertEquals("ran:print(42)", chainedExec.body)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun jsWrapperHandlesTrailingCommentAndSafeSerializer() {
        val script = EngineRuntimes.buildWrappedJsScript(
            code = "const a = 1 + 2;\na // trailing comment",
            modsDir = "/tmp/mods",
            wsPath = "/tmp/ws",
            textArg = "hello",
            rowsArg = listOf(mapOf("k" to 1))
        )
        assertTrue(script.contains("__safeStr"))
        assertTrue(script.contains("AsyncFunction"))
        assertTrue(script.contains("a // trailing comment"))
        assertTrue(script.contains("__draLastJsDone"))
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
    fun htmlPatcherUpdatesTagTextAndInlineStyle() {
        val src = "<html><body><h1 class=\"title\">旧标题</h1><p>内容</p></body></html>"
        val updated = EngineFs.patchHtmlElementSource(
            html = src,
            tag = "h1",
            oldText = "旧标题",
            newText = "新标题 <Beta>",
            stylePatch = mapOf("color" to "#E05A47", "font-size" to "24px")
        )
        assertNotNull(updated)
        assertTrue(updated!!.contains("<h1 class=\"title\" style=\"color: #E05A47; font-size: 24px\">新标题 &lt;Beta&gt;</h1>"))
        assertTrue(updated.contains("<p>内容</p>"))
    }

    @Test
    fun perMessageProcessStepsWorkCleanly() {
        val step1 = com.dra.app.harness.ProcessStep(
            id = "st_1",
            title = "读取 package.json",
            detail = "D:/Dra/package.json",
            toolName = "read_file",
            done = true,
            ok = true,
            ts = 1_760_000_000_000L
        )
        val msg = com.dra.app.data.local.ChatMessage(
            id = "a_v2",
            role = "assistant",
            content = "已完成检查。",
            reasoning = "先读取配置文件确认脚本命令。",
            steps = listOf(step1)
        )
        assertEquals(1, msg.steps.size)
        assertEquals("read_file", msg.steps.first().toolName)
        assertEquals(1_760_000_000_000L, msg.steps.first().ts)
        assertTrue(msg.reasoning.contains("配置文件"))
    }

    @Test
    fun miniBrowserBoxSelectionNormalizesAndMergesRegions() {
        val box = com.dra.app.ui.kit.computeNormalizedBox(
            start = androidx.compose.ui.geometry.Offset(300f, 400f),
            end = androidx.compose.ui.geometry.Offset(100f, 100f),
            widthPx = 400f,
            heightPx = 800f
        )
        assertEquals(0.25f, box.leftRatio, 0.001f)
        assertEquals(0.125f, box.topRatio, 0.001f)
        assertEquals(0.75f, box.rightRatio, 0.001f)
        assertEquals(0.5f, box.bottomRatio, 0.001f)

        val fallback = com.dra.app.ui.kit.mergeBoxPayloadWithRegion("null", box)
        assertEquals("box", fallback.kind)
        assertTrue(fallback.selector.contains("25%,13%"))
        assertTrue(fallback.summary.contains("50%×38%"))

        val domJson = JsonCodec.write(
            JsonCodec.write(
                mapOf(
                    "kind" to "box",
                    "selector" to "button.cta",
                    "tag" to "region",
                    "originalText" to "立即购买",
                    "htmlSnippet" to "<button class=\"cta\">立即购买</button>",
                    "summary" to "框选 1 个元素"
                )
            )
        )
        val merged = com.dra.app.ui.kit.mergeBoxPayloadWithRegion(domJson, box)
        assertEquals("box", merged.kind)
        assertTrue(merged.selector.contains("button.cta"))
        assertTrue(merged.selector.contains("视口区域"))
        assertEquals("立即购买", merged.originalText)
        assertTrue(merged.summary.contains("框选 1 个元素"))
    }

    @Test
    fun triNodeSplashBezierConvergesAtCenter() {
        val start = androidx.compose.ui.geometry.Offset(-120f, -80f)
        val ctrl = androidx.compose.ui.geometry.Offset(-20f, -110f)
        val p0 = com.dra.app.ui.kit.triNodeQuadBezier(0f, start, ctrl)
        val pMid = com.dra.app.ui.kit.triNodeQuadBezier(0.5f, start, ctrl)
        val p1 = com.dra.app.ui.kit.triNodeQuadBezier(1f, start, ctrl)
        assertEquals(start.x, p0.x, 0.01f)
        assertEquals(start.y, p0.y, 0.01f)
        assertEquals(-40f, pMid.x, 0.01f)
        assertEquals(-75f, pMid.y, 0.01f)
        assertEquals(0f, p1.x, 0.01f)
        assertEquals(0f, p1.y, 0.01f)
    }

    @Test
    fun npmInstallerHelpersHandleMirrorExportsAndSemverRanges() {
        val execJs = EngineRuntimes.buildDraInstallExecJs("/data/files/node/drawork-install.js", """{"pkg":"lodash"}""")
        assertTrue(execJs.contains(".install(JSON.parse("))

        val mirrorUrls = EngineRuntimes.resolveNpmMetaUrls("lodash", "", preferMirror = true)
        assertTrue(mirrorUrls.first().startsWith("https://registry.npmmirror.com/lodash/latest"))
        assertTrue(mirrorUrls.any { it == "https://registry.npmjs.org/lodash/latest" })

        val scopedUrls = EngineRuntimes.resolveNpmMetaUrls("@scope/pkg", "^1.2.3", preferMirror = false)
        assertEquals("https://registry.npmjs.org/@scope%2fpkg", scopedUrls.first())
        assertTrue(scopedUrls.any { it == "https://registry.npmmirror.com/@scope/pkg" })

        assertTrue(EngineRuntimes.isTrustedNpmTarball("https://registry.npmmirror.com/lodash/-/lodash-4.18.1.tgz"))
        assertTrue(EngineRuntimes.isTrustedNpmTarball("https://cdn.npmmirror.com/packages/marked/18.2.0/marked-18.2.0.tgz"))
        assertFalse(EngineRuntimes.isTrustedNpmTarball("https://evil.example.com/pkg.tgz"))

        val singleDoc = mapOf(
            "version" to "18.2.0",
            "dist" to mapOf("tarball" to "https://registry.npmmirror.com/marked/-/marked-18.2.0.tgz")
        )
        val pickedSingle = EngineRuntimes.extractNpmVersionObject(singleDoc, "")
        assertEquals("18.2.0", pickedSingle?.first)

        val packument = mapOf(
            "dist-tags" to mapOf("latest" to "2.1.0"),
            "versions" to mapOf(
                "1.0.2" to mapOf("version" to "1.0.2", "dist" to mapOf("tarball" to "https://registry.npmjs.org/a-1.0.2.tgz")),
                "1.4.0" to mapOf("version" to "1.4.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/a-1.4.0.tgz")),
                "2.1.0" to mapOf("version" to "2.1.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/a-2.1.0.tgz"))
            )
        )
        assertEquals("1.4.0", EngineRuntimes.extractNpmVersionObject(packument, "^1.0.0")?.first)
        assertEquals("1.0.2", EngineRuntimes.extractNpmVersionObject(packument, "~1.0.0")?.first)
        assertEquals("2.1.0", EngineRuntimes.extractNpmVersionObject(packument, ">= 1.5.0")?.first)
    }

    @Test
    fun gitInspectProducesDiffForStagedUntrackedAndCommits() {
        val dir = kotlin.io.path.createTempDirectory("dra_git_diff_test").toFile()
        try {
            assertTrue(EngineRuntimes.initGitRepo(dir).ok)
            val a = java.io.File(dir, "hello.txt").apply { writeText("line1\nline2\n") }
            val snapUntracked = EngineRuntimes.inspectGitRepo(dir)
            assertTrue(snapUntracked.isRepo)
            assertTrue(snapUntracked.untracked.contains("hello.txt"))
            assertTrue(snapUntracked.diffText.contains("+line1"))

            org.eclipse.jgit.api.Git.open(dir).use { g ->
                g.add().addFilepattern("hello.txt").call()
                val snapStaged = EngineRuntimes.inspectGitRepo(dir)
                assertTrue(snapStaged.diffText.contains("Staged"))
                assertTrue(snapStaged.diffText.contains("+line1"))

                g.commit().setMessage("init hello").setAuthor("Test", "t@drawork.local").call()
                a.writeText("line1\nline2-edited\n")
                val snapUnstaged = EngineRuntimes.inspectGitRepo(dir)
                assertTrue(snapUnstaged.diffText.contains("Unstaged"))
                assertTrue(snapUnstaged.diffText.contains("+line2-edited"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun markdownDiffDetectorRecognizesUnifiedAndFencedDiffs() {
        val sample = """
            --- a/app.js
            +++ b/app.js
            @@ -1,2 +1,2 @@
            -const old = 1;
            +const next = 2;
        """.trimIndent()
        assertTrue(com.dra.app.ui.kit.looksLikeUnifiedDiff(sample))
        assertTrue(com.dra.app.ui.kit.looksLikeUnifiedDiff("-removed\n+added"))
        assertFalse(com.dra.app.ui.kit.looksLikeUnifiedDiff("console.log('hello');"))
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
    fun museSpacesPersistenceAndGateAuditWork() {
        val dir = Files.createTempDirectory("dra-spaces-test").toFile()
        try {
            val store = com.dra.app.data.local.AgentSpaceStore(dir)
            val initial = store.list()
            assertTrue(initial.isEmpty())

            val created = store.create(
                title = "出差清单",
                subtitle = "核对证件与设备",
                kind = "tracker",
                badge = "看板",
                itemTitles = listOf("护照", "充电器")
            )
            assertEquals(2, created.items.size)
            val itemId = created.items.first().id

            store.toggleItem(created.id, itemId)
            val reloaded = com.dra.app.data.local.AgentSpaceStore(dir)
            val found = reloaded.list().firstOrNull { it.id == created.id }
            assertNotNull(found)
            assertTrue(found!!.items.first().done)

            reloaded.addItem(created.id, "笔记本电脑")
            assertEquals(3, reloaded.list().first { it.id == created.id }.items.size)

            reloaded.delete(created.id)
            assertFalse(reloaded.list().any { it.id == created.id })

            TurnsLedger.open(dir)
            TurnsLedger.recordGate("write_file", AccessTier.ACT_FS_WRITE, AccessTier.GUARDED, asked = true, ok = true)
            val audits = TurnsLedger.recentGates(5)
            assertTrue(audits.any { it.tool == "write_file" && it.ok && it.asked })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun directPhoneAndBrowserControlFollowAccessTierInGuardedMode() {
        // Read-only screen/ground/page inspection remains exempt in GUARDED mode
        assertFalse(
            AccessTier.mustAsk(
                "computer_control",
                AccessTier.ACT_SYSTEM,
                AccessTier.GUARDED,
                true,
                mapOf("action" to "screen")
            )
        )
        assertFalse(
            AccessTier.mustAsk(
                "browser_control",
                AccessTier.ACT_SYSTEM,
                AccessTier.GUARDED,
                true,
                mapOf("action" to "read")
            )
        )
        assertFalse(AccessTier.mustAsk("desktop_ground", AccessTier.ACT_SYSTEM, AccessTier.GUARDED, true))

        // Write / interactive control actions MUST ask in GUARDED mode, and auto-allow in FREE mode
        assertTrue(
            AccessTier.mustAsk(
                "computer_control",
                AccessTier.ACT_SYSTEM,
                AccessTier.GUARDED,
                true,
                mapOf("action" to "click")
            )
        )
        assertTrue(
            AccessTier.mustAsk(
                "browser_control",
                AccessTier.ACT_SYSTEM,
                AccessTier.GUARDED,
                true,
                mapOf("action" to "click")
            )
        )
        assertTrue(AccessTier.mustAsk("desktop_recover", AccessTier.ACT_SYSTEM, AccessTier.GUARDED, true))
        assertFalse(
            AccessTier.mustAsk(
                "computer_control",
                AccessTier.ACT_SYSTEM,
                AccessTier.FREE,
                true,
                mapOf("action" to "click")
            )
        )

        // Workspace mutating and unknown tools remain fail-closed in GUARDED mode
        assertTrue(AccessTier.mustAsk("write_file", AccessTier.ACT_FS_WRITE, AccessTier.GUARDED, true))
        assertTrue(AccessTier.mustAsk("unknown_tool", AccessTier.ACT_SYSTEM, AccessTier.FREE, false))

        // computer_control documents freeform small-window parameter
        val compSpec = ToolsCatalog.ALL.first { it.name == "computer_control" }
        val props = (compSpec.parameters["properties"] as? Map<*, *>).orEmpty()
        assertTrue(props.containsKey("window"))
        assertTrue(DynamicIslandBridge.CH_LIVE.isNotBlank())
        assertTrue(DynamicIslandBridge.CH_ALERT.isNotBlank())
    }

    @Test
    fun museSessionsStayIsolatedFromMainChatTab() {
        val list = listOf(
            com.dra.app.data.local.SessionEntry(id = "s_local", title = "Normal Chat", mode = "local", archived = false),
            com.dra.app.data.local.SessionEntry(id = "s_desk", title = "Desktop Chat", mode = "desktop", archived = false),
            com.dra.app.data.local.SessionEntry(id = "s_muse", title = "Muse Space Chat", mode = "muse", archived = false),
            com.dra.app.data.local.SessionEntry(id = "s_arch", title = "Archived Chat", mode = "local", archived = true)
        )
        val filtered = com.dra.app.vm.AppState.filterChatTabSessions(list)
        assertEquals(listOf("s_local", "s_desk"), filtered.map { it.id })
        assertFalse(filtered.any { it.mode == "muse" })
    }

    @Test
    fun smallWindowLaunchFlagsNeverEnableSplitScreen() {
        val appFlags = PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = false)
        assertTrue((appFlags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertEquals(0, appFlags and android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)

        val multiTaskFlags = PhoneControlEngine.buildWindowLaunchFlags(useFreeform = true, multipleTask = true)
        assertTrue((multiTaskFlags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((multiTaskFlags and android.content.Intent.FLAG_ACTIVITY_MULTIPLE_TASK) != 0)
        assertEquals(0, multiTaskFlags and android.content.Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
    }

    @Test
    fun systemIslandStepModelsAndProfileRoutesExist() {
        val steps = listOf(
            IslandStepSummary("读取控件树", done = true, ok = true),
            IslandStepSummary("点击按钮", done = false, ok = true)
        )
        assertEquals(2, steps.size)
        assertTrue(steps[0].done)
        assertFalse(steps[1].done)
        assertEquals("target_tab", DynamicIslandBridge.EXTRA_TARGET_TAB)
        assertEquals("expand_panel_steps", DynamicIslandBridge.EXTRA_EXPAND_PANEL)
        assertTrue(com.dra.app.vm.Route.Settings is com.dra.app.vm.Route)
        assertTrue(com.dra.app.vm.Route.About is com.dra.app.vm.Route)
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
    fun markdownTableColumnWidthCalculationAlignsCjkAndAscii() {
        val headers = listOf("ID", "方案名称", "详细说明与对比结论")
        val rows = listOf(
            listOf("1", "极简杂志风", "留白充足、自动对齐多列数据"),
            listOf("2", "紧凑工程风", "高密度展示代码路径与接口字段")
        )
        val widths = com.dra.app.ui.kit.computeTableColumnWidthsDp(headers, rows, 3, compact = false)
        assertEquals(3, widths.size)
        assertTrue("ID col should be narrowest", widths[0] < widths[1])
        assertTrue("Desc col should be widest", widths[2] > widths[1])
        assertTrue("All widths clamped safely", widths.all { it in 78..244 })

        val spec = ToolsCatalog.find("subagent_start")
        assertNotNull(spec)
        val props = spec!!.parameters["properties"] as? Map<*, *>
        assertNotNull(props)
        assertTrue(props!!.containsKey("name"))
        assertTrue(spec.descZh.contains("命名"))
    }

    @Test
    fun docParserEngineExtractsDocxTablesXlsxSparseColsAndFlatePdf() {
        assertEquals(0, DocParserEngine.excelColToIndex("A"))
        assertEquals(2, DocParserEngine.excelColToIndex("C"))
        assertEquals(26, DocParserEngine.excelColToIndex("AA"))

        // 1. DOCX with Heading1 + Word table
        val docxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>季度营收报告</w:t></w:r></w:p>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>项目</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>金额</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>订阅收入</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>128万</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()
        val docxBytes = java.io.ByteArrayOutputStream().use { bos ->
            java.util.zip.ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
                zos.write(docxXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            bos.toByteArray()
        }
        val docxMd = DocParserEngine.parseDocxStructured(docxBytes)
        assertTrue(docxMd.contains("# 季度营收报告"))
        assertTrue(docxMd.contains("| 项目 | 金额 |"))
        assertTrue(docxMd.contains("| 订阅收入 | 128万 |"))

        // 2. XLSX with workbook sheet name, sharedStrings, and sparse columns (A1 + C1)
        val workbookXml = """<workbook><sheets><sheet name="销售明细" sheetId="1"/></sheets></workbook>"""
        val sharedXml = """<sst><si><t>商品</t></si><si><t>备注</t></si><si><t>咖啡机</t></si></sst>"""
        val sheet1Xml = """
            <worksheet><sheetData>
              <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
              <row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2"><v>999</v></c><c r="C2" t="inlineStr"><is><t>热销</t></is></c></row>
            </sheetData></worksheet>
        """.trimIndent()
        val xlsxBytes = java.io.ByteArrayOutputStream().use { bos ->
            java.util.zip.ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("xl/workbook.xml"))
                zos.write(workbookXml.toByteArray(Charsets.UTF_8)); zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("xl/sharedStrings.xml"))
                zos.write(sharedXml.toByteArray(Charsets.UTF_8)); zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(sheet1Xml.toByteArray(Charsets.UTF_8)); zos.closeEntry()
            }
            bos.toByteArray()
        }
        val xlsxMd = DocParserEngine.parseXlsxStructured(xlsxBytes)
        assertTrue(xlsxMd.contains("## 工作表：销售明细"))
        assertTrue(xlsxMd.contains("| 商品 | Col2 | 备注 |"))
        assertTrue(xlsxMd.contains("| 咖啡机 | 999 | 热销 |"))

        // 3. FlateDecode compressed PDF stream with TJ array
        val contentStream = "BT /F1 12 Tf [(Drawork ) -20 (FlateDecode PDF)] TJ ET"
        val deflater = java.util.zip.Deflater()
        deflater.setInput(contentStream.toByteArray(Charsets.ISO_8859_1))
        deflater.finish()
        val compBuf = ByteArray(1024)
        val compLen = deflater.deflate(compBuf)
        deflater.end()
        val pdfBytes = java.io.ByteArrayOutputStream().use { bos ->
            bos.write("%PDF-1.4\n1 0 obj << /Filter /FlateDecode /Length $compLen >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            bos.write(compBuf, 0, compLen)
            bos.write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))
            bos.toByteArray()
        }
        val pdfText = DocParserEngine.parsePdfTextStructured(pdfBytes)
        assertTrue("Expected inflated PDF text, got: $pdfText", pdfText.contains("Drawork FlateDecode PDF"))
    }

    @Test
    fun csvExportLatexUnicodeAndStreamRetryClassifierWork() {
        val csv = com.dra.app.ui.kit.ShareExportEngine.buildCsvContent(
            headers = listOf("产品", "**价格,元**"),
            rows = listOf(listOf("手机 \"Pro\"", "3,999"))
        )
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("产品,\"价格,元\""))
        assertTrue(csv.contains("\"手机 \"\"Pro\"\"\",\"3,999\""))

        val math = com.dra.app.ui.kit.formatLatexToUnicode("""E = \frac{m c^2}{\sqrt{1 - \beta^2}} + \sum_{i=1}^{n} \alpha_i""")
        assertTrue(math.contains("c²"))
        assertTrue(math.contains("√(1 - β²)"))
        assertTrue(math.contains("∑"))
        assertTrue(math.contains("αᵢ"))

        assertTrue(LlmGateway.isTransientStreamError("HTTP 502 Bad Gateway"))
        assertTrue(LlmGateway.isTransientStreamError("HTTP 429 rate limited"))
        assertTrue(LlmGateway.isTransientStreamError("java.net.SocketException: Connection reset"))
        assertTrue(LlmGateway.isTransientStreamError("java.io.EOFException: unexpected end of stream"))
        assertTrue(LlmGateway.isTransientStreamError("Stream stalled (no data for 20s)"))
        assertTrue(LlmGateway.isTransientStreamError("Stream ended prematurely before [DONE]"))
        assertTrue(LlmGateway.isTransientStreamError("上游流中断：连接意外关闭"))
        assertFalse(LlmGateway.isTransientStreamError("HTTP 401 Unauthorized"))
        assertFalse(LlmGateway.isTransientStreamError("HTTP 404 Not Found"))
        assertFalse(LlmGateway.isTransientStreamError(""))

        // Verify built-in WAV header encoding for domestic Android voice recording
        val pcm = ByteArray(3200) { (it and 0xFF).toByte() }
        val wav = com.dra.app.ui.kit.pcm16ToWavBytes(pcm, sampleRate = 16_000, channels = 1)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun memoryDistillerLocalScriptsCrashGuardAndNewToolsWork() {
        // MemoryAutoDistiller & SubagentTemplateStore built-ins
        val memDir = Files.createTempDirectory("dra_test_distill").toFile()
        try {
            val mem = MemoryStore(memDir)
            val saved = MemoryAutoDistiller.distillTurn(
                memory = mem,
                userText = "记住以后都用 Kotlin 写简洁代码，并默认使用中文注释",
                assistantReply = "好的，已完成核心引擎改造并对齐表格渲染。",
                changedFiles = listOf("app/Main.kt", "app/MarkdownView.kt"),
                workspaceName = "DraMobile"
            )
            assertEquals(2, saved)
            val block = MemoryAutoDistiller.buildCrossSessionProfileBlock(mem)
            assertTrue(block.contains("Kotlin"))
            assertTrue(block.contains("DraMobile"))
        } finally {
            memDir.deleteRecursively()
        }
        assertTrue(SubagentTemplateStore.BUILTIN_TEMPLATES.size >= 5)

        // CrashGuard formatting
        val snap = com.dra.app.data.local.CrashGuard.formatSnapshot(
            versionName = "0.1.5",
            versionCode = 105L,
            device = "Xiaomi M2012K11AC",
            androidRelease = "13",
            threadName = "main",
            throwable = IllegalStateException("Test crash boom"),
            ts = 1_760_000_000_000L
        )
        assertTrue(snap.exceptionSummary.contains("IllegalStateException: Test crash boom"))
        assertTrue(snap.stackTrace.contains("IllegalStateException"))

        // LocalAppScripts deep links & settings resolver
        val bili = LocalAppScripts.buildAppSearchDeepLink("B站", "Drawork 评测")
        assertNotNull(bili)
        assertTrue(bili!!.second.startsWith("bilibili://search?keyword="))
        val amap = LocalAppScripts.buildAppSearchDeepLink("高德", "天安门")
        assertNotNull(amap)
        assertTrue(amap!!.second.startsWith("amapuri://poi?keywords="))
        assertEquals("android.settings.WIFI_SETTINGS", LocalAppScripts.resolveSettingsAction("打开wifi").second)
        assertEquals("android.settings.BLUETOOTH_SETTINGS", LocalAppScripts.resolveSettingsAction("蓝牙设置").second)

        // AutomationScheduler hash & new ToolsCatalog registrations
        val h1 = AutomationScheduler.sha256Short("hello drawork")
        val h2 = AutomationScheduler.sha256Short("hello drawork")
        val h3 = AutomationScheduler.sha256Short("hello drawork 2")
        assertEquals(12, h1.length)
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)

        for (toolName in listOf("schedule_task", "list_scheduled_tasks", "quick_app_action")) {
            val t = ToolsCatalog.find(toolName)
            assertNotNull("Missing tool $toolName", t)
            assertFalse(t!!.desktopOnly)
        }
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

        // 5. SessionEntry.lastLine formats voice messages cleanly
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
        assertTrue(voiceMsg.isVoiceMessage)
        assertEquals("[语音 5″] 你好世界", s1.lastLine)
        val s2 = com.dra.app.data.local.SessionEntry("s2", "测试", messages = listOf(voiceMsg.copy(audioTranscript = "")))
        assertEquals("[语音消息 5″]", s2.lastLine)
    }

    @Test
    fun ttsCleanerSha256UpdaterPerSessionStoreCheckpointsFuzzyFilesAnd7DayTrendWork() {
        // 1. TTS Markdown sanitization & sentence chunking
        val md = """
            ### 结论总览
            **重点结论**：查看 [官网](https://api.example.com) 详情。
            ```kotlin
            val x = 42
            ```
            | 项目 | 状态 |
            | --- | --- |
            | 语音 | 已完成 |
        """.trimIndent()
        val spoken = TtsMarkdownCleaner.cleanForSpeech(md, zhFallback = true)
        assertTrue(spoken.contains("结论总览"))
        assertTrue(spoken.contains("官网"))
        assertFalse(spoken.contains("**"))
        assertFalse(spoken.contains("###"))
        assertFalse(spoken.contains("```"))
        assertFalse(spoken.contains("https://"))
        assertTrue(TtsMarkdownCleaner.isMostlyChinese(spoken))
        val chunks = TtsMarkdownCleaner.splitChunks("第一句话。".repeat(40), maxChunkChars = 90)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 95 })

        // 2. Local SHA-256 computation works deterministically
        val shaFile = java.io.File.createTempFile("dra-sha-", ".bin")
        try {
            shaFile.writeBytes("drawork-open-sha256-test".toByteArray())
            val digest = com.dra.app.vm.computeFileSha256(shaFile)
            assertEquals(64, digest.length)
            assertEquals(digest, com.dra.app.vm.computeFileSha256(shaFile))
        } finally {
            shaFile.delete()
        }

        // 3. Per-session async storage + lossless legacy sessions.json migration
        val tmpRoot = Files.createTempDirectory("dra-sess-mig").toFile()
        try {
            val sessDir = java.io.File(tmpRoot, "sessions").apply { mkdirs() }
            val legacyJson = JsonCodec.write(
                listOf(
                    mapOf(
                        "id" to "sess_old_1",
                        "title" to "旧版会话",
                        "messages" to listOf(
                            mapOf("id" to "m1", "role" to "user", "content" to "hello", "ts" to 1000L)
                        )
                    )
                )
            )
            java.io.File(sessDir, "sessions.json").writeText(legacyJson)
            val store = com.dra.app.data.local.SessionStore(sessDir, debounceMs = 0L)
            assertEquals("旧版会话", store.get("sess_old_1")?.title)
            assertTrue(java.io.File(sessDir, "index.json").isFile)
            assertTrue(java.io.File(sessDir, "s_sess_old_1.json").isFile)
            assertTrue(java.io.File(sessDir, "sessions.legacy.bak").isFile)

            val created = store.create("新分片会话")
            store.update(created.id) { cur ->
                cur.copy(messages = listOf(com.dra.app.data.local.ChatMessage("a1", "assistant", "ok", checkpointId = "turn_cp_1")))
            }
            store.flushNow()
            val reloaded = com.dra.app.data.local.SessionStore(sessDir, debounceMs = 0L)
            assertEquals("turn_cp_1", reloaded.get(created.id)?.messages?.firstOrNull()?.checkpointId)
            reloaded.deleteIds(setOf(created.id))
            assertFalse(java.io.File(sessDir, "s_${created.id}.json").exists())

            // 4. TurnCheckpointStore save & persistence roundtrip
            val cpStore = TurnCheckpointStore(java.io.File(tmpRoot, "checkpoints"))
            val savedCp = cpStore.saveFromTrackedChanges(
                turnId = "turn_42",
                sessionId = "sess_old_1",
                workspaceId = "default",
                tracked = listOf(
                    TrackedFileChange("app.kt", "M", 2, 1, "", beforeContent = "old code", afterContent = "new code"),
                    TrackedFileChange("added.txt", "A", 1, 0, "", beforeContent = null, afterContent = "fresh")
                )
            )
            assertNotNull(savedCp)
            assertTrue(cpStore.hasActive("turn_42"))
            val loadedCp = cpStore.get("turn_42")
            assertEquals(2, loadedCp?.files?.size)
            assertEquals("old code", loadedCp?.files?.first { it.path == "app.kt" }?.beforeContent)
            assertFalse(loadedCp?.files?.first { it.path == "added.txt" }?.existedBefore ?: true)

            // 5. Fuzzy workspace file search ranking
            val files = listOf("src/ui/Thread.kt", "README.md", "src/vm/AppState.kt", "docs/readme-old.md", "src/utils/thread_pool.py")
            val hits = WorkspaceManager.fuzzyFilterFiles(files, "thr", limit = 5)
            assertEquals("src/ui/Thread.kt", hits.first())
            assertTrue(hits.contains("src/utils/thread_pool.py"))
            val subseqHits = WorkspaceManager.fuzzyFilterFiles(files, "as.kt", limit = 5)
            assertTrue(subseqHits.contains("src/vm/AppState.kt"))

            // 6. 7-day relative activity trend ledger (always 7 consecutive bars normalized 0..100)
            TurnsLedger.open(tmpRoot)
            val now = System.currentTimeMillis()
            TurnsLedger.recordDailyUsage(turnsDelta = 2, weightUnits = 6, nowMs = now)
            TurnsLedger.recordDailyUsage(turnsDelta = 1, weightUnits = 3, nowMs = now - 86_400_000L)
            val bars = TurnsLedger.last7DaysActivity(nowMs = now)
            assertEquals(7, bars.size)
            assertEquals(100, bars.last().activityPct)
            assertEquals(2, bars.last().turns)
            assertEquals(50, bars[5].activityPct)
            assertEquals(0, bars[0].turns)
        } finally {
            tmpRoot.deleteRecursively()
        }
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
    fun v020SecuritySsrfAndWorkspaceBoundaryChecks() {
        // CGNAT 100.64.0.0/10, IPv6 ULA, loopback, and cloud metadata blocked
        assertTrue(HarnessCore.isBlockedHost("100.64.0.1"))
        assertTrue(HarnessCore.isBlockedHost("100.127.255.254"))
        assertTrue(HarnessCore.isBlockedHost("169.254.169.254"))
        assertTrue(HarnessCore.isBlockedHost("127.0.0.1"))
        assertTrue(HarnessCore.isBlockedHost("fc00::1"))
        assertTrue(HarnessCore.isBlockedHost("fd12:3456::1"))
        assertFalse(HarnessCore.isBlockedHost("api.example.com"))
        assertFalse(HarnessCore.isBlockedHost("8.8.8.8"))

        // safeUrl rejects private/blocked hosts and non-http schemes
        assertNull(HarnessCore.safeUrl("http://100.64.1.2/secret"))
        assertNull(HarnessCore.safeUrl("file:///etc/passwd"))
        assertNotNull(HarnessCore.safeUrl("https://api.example.com/v1/models"))
    }

    @Test
    fun v020MemoryWithPercentSignsNeverThrowsUnknownFormatConversion() {
        val dir = Files.createTempDirectory("dra_mem_pct").toFile()
        try {
            val mem = MemoryStore(dir)
            mem.saveMemory("Q4营销预算渠道对比", "会场和信息流两项已占 62% 的预算，争取 3% 到 5% 的折扣，100%达成。")
            val hits = mem.searchBm25("预算 62% 折扣", 4)
            assertTrue(hits.isNotEmpty())
            val formatted = hits.joinToString("\n") { (m, sc) ->
                "- [relevance=${"%.2f".format(java.util.Locale.US, sc)}] ${m.title}: ${m.content.take(200)}"
            }
            assertTrue(formatted.contains("62%"))
            assertTrue(formatted.contains("3%"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun taskInterruptionRecoveryAndNoBareDoneFallbackWork() {
        // Transient error classification covers truncated tool args, relaxed stall messages, and socket errors
        assertTrue(LlmGateway.isTransientStreamError("Tool call arguments truncated mid-stream"))
        assertTrue(LlmGateway.isTransientStreamError("Stream stalled (no data for 45s)"))
        assertTrue(LlmGateway.isTransientStreamError("Stream stalled (no first token for 90s)"))
        assertTrue(LlmGateway.isTransientStreamError("ECONNRESET"))
        assertTrue(LlmGateway.isTransientStreamError("SSL handshake aborted"))
        assertFalse(LlmGateway.isTransientStreamError("HTTP 401 Unauthorized"))

        // Final reply text must NEVER degrade to bare "(Done)"
        val steps = listOf(
            ProcessStep("s1", "读取配置文件", "ok", "read_file", done = true, ok = true),
            ProcessStep("s2", "分析网络日志", "ok", "search_text", done = true, ok = true)
        )
        val emptyWithSteps = com.dra.app.vm.AppState.buildFinalReplyText("", "", "", wasPaused = false, steps = steps)
        assertFalse(emptyWithSteps.contains("(Done)"))
        assertTrue(emptyWithSteps.contains("读取配置文件"))
        assertTrue(emptyWithSteps.contains("继续执行"))

        val emptyWithReason = com.dra.app.vm.AppState.buildFinalReplyText("", "思考内容", "", wasPaused = false, steps = emptyList())
        assertFalse(emptyWithReason.contains("(Done)"))
        assertTrue(emptyWithReason.contains("继续执行"))

        val emptyPlain = com.dra.app.vm.AppState.buildFinalReplyText("", "", "", wasPaused = false, steps = emptyList())
        assertFalse(emptyPlain.contains("(Done)"))
        assertTrue(emptyPlain.contains("继续执行"))

        val partialErr = com.dra.app.vm.AppState.buildFinalReplyText("已完成第一部分", "", "Stream stalled (no data for 45s)", wasPaused = false, steps = steps)
        assertTrue(partialErr.startsWith("已完成第一部分"))
        assertTrue(partialErr.contains("网络波动中断"))

        val userStopped = com.dra.app.vm.AppState.buildFinalReplyText("", "", "Stopped by user", wasPaused = true, steps = steps)
        assertTrue(userStopped.contains("已停止"))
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
}
