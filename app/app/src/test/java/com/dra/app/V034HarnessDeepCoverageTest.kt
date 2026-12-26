package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.zip.GZIPOutputStream

class V034HarnessDeepCoverageTest {

    // ── Helper: build valid POSIX/GNU/PAX tar stream in memory ────────────────
    private fun tarHeader(
        name: String,
        size: Long,
        typeFlag: Char = '0',
        linkName: String = "",
        prefix: String = ""
    ): ByteArray {
        val hdr = ByteArray(512)
        fun putStr(off: Int, maxLen: Int, s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            System.arraycopy(b, 0, hdr, off, minOf(b.size, maxLen))
        }
        fun putOctal(off: Int, len: Int, value: Long) {
            val s = java.lang.Long.toOctalString(value).padStart(len - 1, '0')
            putStr(off, len - 1, s)
            hdr[off + len - 1] = 0
        }
        putStr(0, 100, name)
        putOctal(100, 8, if (typeFlag == '5') 493L else 420L)
        putOctal(108, 8, 0L)
        putOctal(116, 8, 0L)
        putOctal(124, 12, size)
        putOctal(136, 12, System.currentTimeMillis() / 1000L)
        for (i in 148 until 156) hdr[i] = ' '.code.toByte()
        hdr[156] = typeFlag.code.toByte()
        putStr(157, 100, linkName)
        putStr(257, 6, "ustar")
        putStr(263, 2, "00")
        if (prefix.isNotBlank()) putStr(345, 155, prefix)
        var sum = 0
        for (b in hdr) sum += (b.toInt() and 0xFF)
        putOctal(148, 8, sum.toLong())
        return hdr
    }

    private fun writeTarEntry(out: ByteArrayOutputStream, name: String, data: ByteArray, typeFlag: Char = '0', linkName: String = "", prefix: String = "") {
        out.write(tarHeader(name, data.size.toLong(), typeFlag, linkName, prefix))
        if (data.isNotEmpty()) {
            out.write(data)
            val pad = (512 - (data.size % 512)) % 512
            if (pad > 0) out.write(ByteArray(pad))
        }
    }

    // ── 1. EngineNet parsers + VideoNetHelpers ────────────────────────────────
    @Test
    fun engineNetParsersAndVideoHelpersExtractStructuredDataAccurately() {
        val b64Target = Base64.getUrlEncoder().withoutPadding().encodeToString("https://example.org/docs/guide".toByteArray(Charsets.UTF_8))
        val bingHref = "https://www.bing.com/ck/a?u=a1$b64Target&amp;ntb=1"
        assertEquals("https://example.org/docs/guide", EngineNet.decodeBingRedirect(bingHref))
        assertEquals("https://plain.example.com/a", EngineNet.decodeBingRedirect("https://plain.example.com/a"))

        val bingHtml = """
            <li class="b_algo"><h2><a href="$bingHref">Drawork <b>Guide</b> &amp; Docs</a></h2>
            <div class="b_caption"><p>Run &quot;AI&quot; on Android&#39;s local runtime.</p></div></li>
        """.trimIndent()
        val bingHits = EngineNet.parseBingHtml(bingHtml, 5, "必应国内")
        assertEquals(1, bingHits.size)
        assertEquals("https://example.org/docs/guide", bingHits[0].url)
        assertTrue(bingHits[0].title.contains("Drawork Guide & Docs"))
        assertTrue(bingHits[0].snippet.contains("Android's"))

        val soHtml = """
            <li class="res-list"><h3><a data-mdurl="https://so.example.com/1" href="https://jump.so.com/x">360 Hit</a></h3>
            <p class="res-desc">Clean <em>snippet</em>&hellip;</p></li>
        """.trimIndent()
        val soHits = EngineNet.parseSo360Html(soHtml, 5)
        assertEquals(1, soHits.size)
        assertEquals("https://so.example.com/1", soHits[0].url)

        val baiduHtml = """
            <div class="result c-container"><h3><a href="https://baidu.example.com/a">Baidu Item</a></h3>
            <div class="c-abstract">Abstract text &nbsp; here</div></div>
        """.trimIndent()
        assertEquals(1, EngineNet.parseBaiduHtml(baiduHtml, 5).size)
        assertTrue(EngineNet.parseBaiduHtml("<html>百度安全验证</html>", 5).isEmpty())

        val rssXml = """
            <rss><channel>
              <item><title><![CDATA[Breaking Release 0.3.4]]></title><link>https://news.example.com/1</link></item>
              <item><title>Plain Title</title><link>https://news.example.com/2</link></item>
            </channel></rss>
        """.trimIndent()
        val rssHits = EngineNet.parseGoogleRssXml(rssXml, 5)
        assertEquals(2, rssHits.size)
        assertEquals("Breaking Release 0.3.4", rssHits[0].title)

        val ddgHtml = """
            <a class="result__a" href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fkotlinlang.org%2Fdocs">Kotlin Docs</a>
            <a class="result__snippet">Official Kotlin docs</a>
        """.trimIndent()
        val ddgHits = EngineNet.parseDdgHtml(ddgHtml, 5)
        assertEquals(1, ddgHits.size)
        assertEquals("https://kotlinlang.org/docs", ddgHits[0].second)

        val stripped = EngineNet.stripHtml("<html><script>evil()</script><style>.a{}</style><h1>Hi</h1><p>Line &amp; 2</p></html>")
        assertFalse(stripped.contains("evil"))
        assertTrue(stripped.contains("Hi") && stripped.contains("Line & 2"))

        // VideoNetHelpers
        assertEquals("dQw4w9WgXcQ", VideoNetHelpers.extractYoutubeVideoId("https://youtu.be/dQw4w9WgXcQ?t=10"))
        assertEquals("abc123456", VideoNetHelpers.extractYoutubeVideoId("https://www.youtube.com/watch?v=abc123456"))
        assertEquals("short9999", VideoNetHelpers.extractYoutubeVideoId("https://youtube.com/shorts/short9999"))
        assertEquals("", VideoNetHelpers.extractYoutubeVideoId("https://example.com/not-yt"))

        assertEquals(1_200_000L, VideoNetHelpers.parseCompactMetric("1.2M"))
        assertEquals(3_500L, VideoNetHelpers.parseCompactMetric("3.5K"))
        assertEquals(2_000_000_000L, VideoNetHelpers.parseCompactMetric("2B"))
        assertEquals(420L, VideoNetHelpers.parseCompactMetric("420"))

        val ig = VideoNetHelpers.parseInstagramOgCounts("""12.5K likes, 340 comments - creator_one on Dec 21: "Awesome demo".""")
        assertEquals(12_500L, ig.likes)
        assertEquals(340L, ig.comments)
        assertEquals("creator_one", ig.author)
        assertEquals("Awesome demo", ig.caption)

        val htmlMeta = """<html><head><title>Clip &amp; Title</title><meta property="og:title" content="OG Title"><meta content="OG Desc" name="description"></head></html>"""
        assertEquals("Clip & Title", VideoNetHelpers.extractHtmlTitle(htmlMeta))
        assertEquals("OG Title", VideoNetHelpers.extractMetaTag(htmlMeta, "og:title"))
        assertEquals("OG Desc", VideoNetHelpers.extractMetaTag(htmlMeta, "description"))

        val (pros1, cons1) = VideoNetHelpers.deriveProsCons("Crisp 18-char Title", 45L, 10_000L, 500L, 40L, "Bilibili")
        assertTrue(pros1.isNotEmpty())
        assertTrue(cons1.isEmpty())
        val (_, cons2) = VideoNetHelpers.deriveProsCons("A".repeat(60), 600L, 100_000L, 100L, 10L, "YouTube")
        assertTrue(cons2.size >= 2)

        // EngineNet validation error paths
        val dir = Files.createTempDirectory("dra_net_err_").toFile()
        try {
            val ws = WorkspaceManager(dir)
            val net = EngineNet(ws, EngineFs(ws), { "" })
            assertFalse(net.webSearch(emptyMap()).ok)
            assertFalse(net.webFetch(emptyMap()).ok)
            assertFalse(net.pageRecipes(emptyMap()).ok)
            assertFalse(net.downloadJob(emptyMap()).ok)
            assertFalse(net.fastLookVideo("   ").ok)
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 2. EngineNodeNpmHelpers & EngineRuntimes ──────────────────────────────
    @Test
    fun npmSemverResolverAdaptiveEnvAndRuntimeShellTrackingWorkEndToEnd() {
        val wrapped = EngineNodeNpmHelpers.buildWrappedJsScript("1 + 2", "/mods", "/ws", "hello", listOf(1, 2))
        assertTrue(wrapped.contains("__draLastJsDone") && wrapped.contains("1 + 2"))
        assertTrue(EngineNodeNpmHelpers.isTrustedNpmTarball("https://registry.npmjs.org/lodash/-/lodash-4.17.21.tgz"))
        assertTrue(EngineNodeNpmHelpers.isTrustedNpmTarball("https://registry.npmmirror.com/pkg/-/pkg.tgz"))
        assertFalse(EngineNodeNpmHelpers.isTrustedNpmTarball("https://evil.example.com/pkg.tgz"))
        assertTrue(EngineNodeNpmHelpers.buildDraInstallExecJs("/a.js", "{}").contains("require("))

        val urlsCn = EngineNodeNpmHelpers.resolveNpmMetaUrls("@scope/pkg", "1.2.3", preferMirror = true)
        assertTrue(urlsCn.first().startsWith("https://registry.npmmirror.com/"))
        val urlsGlobal = EngineNodeNpmHelpers.resolveNpmMetaUrls("lodash", "latest", preferMirror = false)
        assertTrue(urlsGlobal.first().startsWith("https://registry.npmjs.org/"))

        val npmDoc = mapOf(
            "dist-tags" to mapOf("latest" to "2.4.0", "next" to "3.0.0-beta.1"),
            "versions" to mapOf(
                "0.0.5" to mapOf("version" to "0.0.5", "dist" to mapOf("tarball" to "https://registry.npmjs.org/p/-/0.0.5.tgz")),
                "0.2.1" to mapOf("version" to "0.2.1", "dist" to mapOf("tarball" to "https://registry.npmjs.org/p/-/0.2.1.tgz")),
                "1.5.2" to mapOf("version" to "1.5.2", "dist" to mapOf("tarball" to "https://registry.npmjs.org/p/-/1.5.2.tgz")),
                "1.6.0" to mapOf("version" to "1.6.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/p/-/1.6.0.tgz")),
                "2.4.0" to mapOf("version" to "2.4.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/p/-/2.4.0.tgz")),
                "3.0.0-beta.1" to mapOf("version" to "3.0.0-beta.1", "dist" to mapOf("tarball" to "https://registry.npmjs.org/p/-/3.0.0-beta.1.tgz"))
            )
        )
        assertEquals("2.4.0", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "")?.first)
        assertEquals("3.0.0-beta.1", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "next")?.first)
        assertEquals("1.6.0", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "^1.5.0")?.first)
        assertEquals("1.5.2", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "~1.5.0")?.first)
        assertEquals("0.2.1", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "^0.2.0")?.first)
        assertEquals("0.0.5", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "^0.0.5")?.first)
        assertEquals("1.6.0", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, ">=1.5.0 <2.0.0")?.first)
        assertEquals("1.6.0", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "1.x")?.first)
        assertEquals("2.4.0", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "<=1.0.0 || >2.0.0")?.first)
        assertEquals("1.5.2", EngineNodeNpmHelpers.extractNpmVersionObject(npmDoc, "=1.5.2")?.first)

        val singleDoc = mapOf("version" to "1.0.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/x.tgz"))
        assertEquals("1.0.0", EngineNodeNpmHelpers.extractNpmVersionObject(singleDoc, "^1.0.0")?.first)
        assertNull(EngineNodeNpmHelpers.extractNpmVersionObject(singleDoc, "^2.0.0"))

        // Adaptive env profiles across all 3 tiers
        val highDev = EngineRuntimes.DeviceProfile("Xiaomi", "17", "Xiaomi", "16", 36, "arm64-v8a", true, 8, 12288, 6000, "private", mapOf("curl" to true, "toybox" to true))
        val balDev = highDev.copy(totalRamMb = 6144, cpuCores = 6, availableBinaries = emptyMap())
        val lowDev = highDev.copy(totalRamMb = 3072, cpuCores = 4, is64Bit = false)
        assertEquals("high", EngineRuntimes.computeAdaptiveEnvProfile(highDev).tier)
        assertEquals("balanced", EngineRuntimes.computeAdaptiveEnvProfile(balDev).tier)
        assertEquals("compact", EngineRuntimes.computeAdaptiveEnvProfile(lowDev).tier)
        EngineRuntimes.applyAdaptiveEnv(EngineRuntimes.computeAdaptiveEnvProfile(highDev))
        assertEquals(25_000L, EngineRuntimes.activeShellTimeoutMs)
        assertTrue(EngineRuntimes.javaVersionSummary().contains("java version"))

        // EngineRuntimes instance tests
        val dir = Files.createTempDirectory("dra_rt_deep_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)

            assertFalse(rt.runPython(emptyMap()).ok)
            assertFalse(rt.runJs(emptyMap()).ok)
            assertFalse(rt.runShell(emptyMap()).ok)
            assertTrue(rt.isValidNpmPkgName("lodash"))
            assertTrue(rt.isValidNpmPkgName("@scope/my-pkg"))
            assertFalse(rt.isValidNpmPkgName("../evil"))

            // Installed npm packages list + remove
            val pkgDir = File(rt.nodeModulesDir(), "demo-tool").apply { mkdirs() }
            File(pkgDir, "package.json").writeText("""{"name":"demo-tool","version":"1.2.3","description":"Demo utility"}""", Charsets.UTF_8)
            File(rt.toolsRoot(), "registry.json").writeText("""[{"name":"demo-tool","version":"1.2.3"}]""", Charsets.UTF_8)
            val installed = rt.listInstalledPackages()
            assertTrue(installed.any { it["name"] == "demo-tool" })
            assertTrue(rt.removeTool(mapOf("name" to "demo-tool")).ok)
            assertFalse(pkgDir.exists())
            assertFalse(rt.removeTool(mapOf("name" to "../bad")).ok)

            // Workspace builtin shell commands (cross-platform pure JVM) + git + mutation tracking
            assertTrue(rt.runShell(mapOf("cmd" to "pwd")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "uname -a")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "java -version")).body.contains("java version"))
            assertTrue(rt.runShell(mapOf("cmd" to "echo hello_world")).body.contains("hello_world"))
            File(ws.activeDir(), "sub/a.txt").apply { parentFile?.mkdirs(); writeText("alpha\nbeta\ngamma\n", Charsets.UTF_8) }
            assertTrue(rt.runShell(mapOf("cmd" to "git init")).ok)
            assertTrue(rt.runShell(mapOf("cmd" to "git status")).ok)
            assertNotNull(EngineRuntimes.checkShellSandbox("cat /data/user/0/com.dra.app/shared_prefs/dra_byok.xml", fullAccess = false))
            assertNotNull(EngineRuntimes.checkShellSandbox("cat /data/data/com.dra.app/databases/secrets.db", fullAccess = false))
            assertNull(EngineRuntimes.checkShellSandbox("echo safe", fullAccess = false))

            // Git ops via EngineRuntimes (repo already initialized above via `git init`)
            assertTrue(rt.commitGitRepo(ws.activeDir(), "Initial").ok)
            assertTrue(rt.runGit("git_status", emptyMap()).ok)
            assertTrue(rt.runGit("git_log", emptyMap()).body.contains("Initial"))
            assertTrue(rt.runGit("git_diff", emptyMap()).ok)
            assertTrue(rt.checkoutGitBranch(ws.activeDir(), "feat-v034", create = true).ok)
            val snap = rt.inspectGitRepo(ws.activeDir())
            assertTrue(snap.isRepo)
            assertEquals("feat-v034", snap.branch)

            // Mutation tracking snapshot diff (add + modify + delete)
            val before = rt.snapshotDirForChangeTracking(ws.activeDir())
            File(ws.activeDir(), "created_by_script.txt").writeText("new content", Charsets.UTF_8)
            File(ws.activeDir(), "sub/a.txt").delete()
            rt.recordTrackedDirMutations(ws.activeDir(), before, System.currentTimeMillis())
            val changes = ws.getChanges()
            assertTrue(changes.any { it.path.contains("created_by_script.txt") })
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 3. PhoneUseEngine (30 Benchmarks) + IntentActionHub + LocalAppScripts ──
    @Test
    fun phoneUse30BenchmarksIntentActionHubAndLocalAppScriptsPassCompletely() {
        val dir = Files.createTempDirectory("dra_phoneuse_deep_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val cfg = PhoneUseConfigStore(File(ctx.filesDir, "phoneuse_cfg.json"))
            val report = PhoneUseEngine.run30Benchmarks(cfg)
            assertEquals(30, report.total)
            assertTrue(
                "All 30 Phone-use benchmarks must pass; failed: ${report.cases.filter { !it.passed }.map { "${it.id}:${it.failReason}" }}",
                report.allPassed
            )

            // Export trace as Skill draft
            val skills = SkillStore(ctx)
            val skillName = PhoneUseEngine.exportTraceAsSkillDraft(
                skills,
                listOf(
                    PhoneUseTraceEntry(1, "obs_1", "virtual", "Opened Settings", true),
                    PhoneUseTraceEntry(2, "obs_2", "virtual", "Failed step", false),
                    PhoneUseTraceEntry(3, "obs_3", "virtual", "Verified toggle", true)
                ),
                customTitle = "Verify Wi-Fi Toggle"
            )
            assertEquals("Verify Wi-Fi Toggle", skillName)
            assertTrue(skills.list().any { it.name == "Verify Wi-Fi Toggle" })

            // PhoneUseEngine tool call lifecycle
            val vd = PhoneUseVirtualDisplayEngine(ctx)
            val pce = PhoneControlEngine(ctx)
            val engine = PhoneUseEngine(ctx, cfg, vd, pce)
            assertEquals(PhoneUseTier.TIER_0_DISABLED, engine.effectiveRuntimeTier())
            assertTrue(engine.executeToolCall(mapOf("op" to "status")).ok)
            assertFalse(engine.executeToolCall(mapOf("op" to "observe")).ok)
            assertFalse(engine.executeToolCall(mapOf("op" to "zoom")).ok)
            assertFalse(engine.executeToolCall(mapOf("op" to "batch", "batch_json" to "{}")).ok)
            assertFalse(engine.executeToolCall(mapOf("op" to "unknown_op")).ok)

            // Enable Tier 1 & Tier 2 (degrades cleanly to Tier 1 without Shizuku)
            cfg.setEnabledAndTier(true, PhoneUseTier.TIER_2_VIRTUAL_DISPLAY)
            assertEquals(PhoneUseTier.TIER_1_FOREGROUND_ASSIST, engine.effectiveRuntimeTier())
            assertFalse(engine.executeToolCall(mapOf("op" to "observe")).ok) // no Accessibility in JVM
            assertTrue(engine.executeToolCall(mapOf("op" to "handoff", "reason" to "Confirm payment")).ok)
            assertTrue(engine.paused)
            assertFalse(engine.executeToolCall(mapOf("op" to "status")).ok) // paused blocks calls
            engine.resumeAfterHandoff()
            assertFalse(engine.paused)
            assertTrue(engine.executeToolCall(mapOf("op" to "close_virtual")).ok)
            engine.setPausedState(true)
            assertTrue(engine.paused)
            engine.setPausedState(false)
            assertNotNull(engine.runSelfCheckAndPersist())

            // IntentActionHub: dispatch every action in the 42-item catalog
            assertEquals(42, IntentActionHub.CATALOG.size)
            var dispatchedOk = 0
            for (spec in IntentActionHub.CATALOG) {
                val (ok, _) = IntentActionHub.dispatch(ctx, spec.id, "drawork")
                if (ok) dispatchedOk++
            }
            // Note: on JVM stub android.jar, chained Intent.putExtra(...) returns null; all direct Intent actions succeed
            assertTrue("Expected most IntentActionHub actions to dispatch cleanly, got $dispatchedOk", dispatchedOk >= 34)
            assertTrue(IntentActionHub.dispatch(ctx, "custom_uri", "https://example.com").first)
            assertFalse(IntentActionHub.dispatch(ctx, "unknown_no_uri", "plain").first)

            // LocalAppScripts deep links, settings, and recipes
            for (app in listOf("B站", "抖音", "小红书", "淘宝", "美团", "京东", "知乎", "高德")) {
                assertNotNull("DeepLink expected for $app", LocalAppScripts.buildAppSearchDeepLink(app, "kotlin"))
            }
            assertNull(LocalAppScripts.buildAppSearchDeepLink("unknown_app", "q"))
            for (q in listOf("wifi", "蓝牙", "亮度", "电池", "定位", "音量", "other")) {
                assertTrue(LocalAppScripts.resolveSettingsAction(q).second.isNotBlank())
            }
            assertTrue(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "open_settings", "query" to "wifi")).ok)
            assertTrue(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "set_alarm", "hour" to 7, "minute" to 30, "query" to "Standup"), "en").ok)
            assertFalse(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "map_navigate")).ok)
            assertFalse(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "app_search")).ok)
            assertFalse(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "wechat_prep")).ok)
            assertFalse(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "app_flow")).ok)
            assertFalse(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "app_flow", "steps" to listOf("click:OK"))).ok)
            assertFalse(LocalAppScripts.execute(ctx, null, mapOf("recipe" to "bogus")).ok)

            EmergencyStopOverlay.emergencyFlag.set(true)
            try {
                val halted = LocalAppScripts.execute(ctx, null, mapOf("recipe" to "open_settings"), "en")
                assertFalse(halted.ok)
                assertTrue(halted.step.contains("Emergency", ignoreCase = true))
            } finally {
                EmergencyStopOverlay.emergencyFlag.set(false)
            }
        } finally {
            VirtualScreenOverlay.resetSessionFlags()
            dir.deleteRecursively()
        }
    }

    // ── 4. NodesWorkspaces deep lifecycle & FileNode ──────────────────────────
    @Test
    fun workspaceManagerScopeIsolationDiffRevertMirrorAndFuzzySearchWork() {
        val dir = Files.createTempDirectory("dra_ws_deep_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val w2 = ws.addLocalWorkspace("Alpha Project")
            assertEquals(w2.id, ws.activeWorkspaceId())
            ws.setWorkspaceGoal(w2.id, "Ship v0.3.4 cleanly")
            assertEquals("Ship v0.3.4 cleanly", ws.workspaceGoal(w2.id))

            // Bind and clear SAF workspace
            val saf = ws.bindSafFolder("content://com.android.externalstorage.documents/tree/primary%3ADocs", "Docs")
            assertTrue(saf.isSaf)
            assertTrue(ws.listWorkspaces().any { it.id == saf.id })
            ws.clearSafFolder(saf.id)
            assertFalse(ws.listWorkspaces().any { it.id == saf.id })
            ws.setActiveWorkspace(w2.id)

            // FileNode full operations
            val n1 = ws.nodeFor("notes/plan.md")!!
            assertTrue(n1.put("line1\nline2\n", append = false))
            assertTrue(n1.put("line3\n", append = true))
            assertTrue(n1.exists() && !n1.isDir() && n1.size() > 10)
            assertTrue(n1.text()!!.contains("line3"))
            val n2 = ws.nodeFor("notes/moved.md")!!
            assertTrue(n1.moveTo(n2, overwrite = true))
            assertFalse(n1.exists())
            assertTrue(n2.exists())
            assertTrue(ws.nodeFor("notes")!!.kids().any { it.label.endsWith("moved.md") })
            assertTrue(ws.nodeFor("")!!.walkFiles().any { it.label.endsWith("moved.md") })

            // Scoped session workspace isolation prevents cross-workspace ws/<other>/ escape
            ws.withScope(wsId = "default", sessionId = "s_iso", fullAccess = false) {
                assertEquals("default", ws.activeWorkspaceId())
                val attempted = ws.nodeFor("ws/${w2.id}/notes/moved.md")!!
                // Should NOT resolve to w2's moved.md because cross-workspace ws/ is ignored inside scope
                assertFalse(attempted.exists())
            }

            // Record change -> accept / revert + unified diff (small & large >2000 lines)
            ws.beginTurnChanges("s_diff")
            ws.withScope(w2.id, "s_diff") {
                ws.recordChange("notes/moved.md", "old line\nkeep", "new line\nkeep")
                val turnList = ws.takeTurnChanges("s_diff")
                assertEquals(1, turnList.size)
                assertEquals("M", turnList[0].status)
                assertTrue(ws.acceptChange("notes/moved.md"))
                assertTrue(ws.getChanges(w2.id).first().accepted)
                assertTrue(ws.revertChange("notes/moved.md"))
                assertEquals("old line\nkeep", ws.nodeFor("notes/moved.md")!!.text())
            }
            val hugeBefore = (1..1200).joinToString("\n") { "old_$it" }
            val hugeAfter = (1..1200).joinToString("\n") { "new_$it" }
            val (adds, dels, diffTxt) = WorkspaceManager.computeUnifiedDiff("big.txt", hugeBefore, hugeAfter)
            assertEquals(40, adds)
            assertEquals(40, dels)
            assertTrue(diffTxt.contains("--- a/big.txt"))

            // Fuzzy filter + listRelativeFiles
            val rels = ws.listRelativeFiles(w2.id)
            assertTrue(rels.contains("notes/moved.md"))
            val fuzzy = WorkspaceManager.fuzzyFilterFiles(listOf("src/MainActivity.kt", "docs/README.md", "notes/moved.md"), "ma")
            assertTrue(fuzzy.isNotEmpty())

            // Public mirror guards
            assertEquals("Alpha_Project", ws.publicWorkspaceFolderName(w2.id))
            assertTrue(ws.publicRelativePathFor("notes/moved.md", w2.id)!!.startsWith("Download/Drawork/Alpha_Project/"))
            assertNull(ws.publicRelativePathFor(".git/config", w2.id))
            assertTrue(WorkspaceManager.isSensitiveMirrorFileName(".env.local"))
            assertTrue(WorkspaceManager.isSensitiveMirrorFileName("id_ed25519"))
            assertTrue(WorkspaceManager.isSensitiveMirrorFileName("drawork-release.jks"))
            assertFalse(WorkspaceManager.isSensitiveMirrorFileName("report.pdf"))
            assertTrue(ws.containsSensitiveMirrorContent("out.txt", "token=sk-1234567890abcdefghij".toByteArray()))
            assertFalse(ws.containsSensitiveMirrorContent("out.txt", "clean report summary".toByteArray()))
            ws.publicMirrorEnabled = false
            assertNull(ws.mirrorBytesToPublicDownloads("notes/moved.md", "clean".toByteArray(), w2.id))
            ws.publicMirrorEnabled = true
            assertNull(ws.mirrorBytesToPublicDownloads(".env", "A=1".toByteArray(), w2.id))
            assertNull(ws.mirrorBytesToPublicDownloads("leak.txt", "sk-1234567890abcdefghij".toByteArray(), w2.id))

            ws.clearAll()
            assertTrue(ws.getChanges().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 5. LinuxContainerEngine + LinuxContainerArchives ──────────────────────
    @Test
    fun linuxContainerEngineStatusMirrorsInstallGuardsAndTarArchiveExtractorWork() {
        val dir = Files.createTempDirectory("dra_linux_deep_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val lx = LinuxContainerEngine(ctx, ws)

            // 1. Unsupported ABI fail-closed
            lx.abiOverrideForTest = false
            val stBadAbi = lx.quickStatus()
            assertFalse(stBadAbi.abiSupported)
            assertEquals("unsupported", stBadAbi.componentStatuses["rootfs"])
            val resAbi = lx.installDebianLinux()
            assertTrue(resAbi.isFailure)
            assertTrue(resAbi.exceptionOrNull()!!.message!!.contains("INSUFFICIENT_ABI"))
            assertTrue(lx.quickStatus().lastError.contains("INSUFFICIENT_ABI"))

            // 2. Supported ABI but missing PRoot libs
            lx.abiOverrideForTest = true
            val resProot = lx.installDebianLinux()
            assertTrue(resProot.isFailure)
            assertTrue(resProot.exceptionOrNull()!!.message!!.contains("PROOT_MISSING"))

            // 3. Provision fake PRoot libs + test insufficient storage guard
            File(ctx.nativeLibsDir, "libproot.so").writeBytes(ByteArray(128))
            File(ctx.nativeLibsDir, "libproot_loader.so").writeBytes(ByteArray(128))
            File(ctx.nativeLibsDir, "libproot_talloc.so").writeBytes(ByteArray(128))
            File(ctx.nativeLibsDir, "libandroid-shmem.so").writeBytes(ByteArray(128))
            lx.minFreeBytesForTest = Long.MAX_VALUE / 2
            val resDisk = lx.installDebianLinux()
            assertTrue(resDisk.isFailure)
            assertTrue(resDisk.exceptionOrNull()!!.message!!.contains("INSUFFICIENT_STORAGE"))
            lx.minFreeBytesForTest = null

            // 4. Simulate ready rootfs + components -> verify quickStatus, mirrors, proot command, DSH patches
            File(lx.rootfsDir, "usr/bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(lx.rootfsDir, "etc/debian_version").apply { parentFile?.mkdirs(); writeText("12.8\n") }
            File(lx.rootfsDir, "usr/local/bin/node").apply { parentFile?.mkdirs(); writeBytes(ByteArray(10_500_000)) }
            File(lx.rootfsDir, "usr/local/bin/codex").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(lx.rootfsDir, "usr/local/bin/dsh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(lx.rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh/lib/bin.js").apply { parentFile?.mkdirs(); writeText("console.log(1)") }
            File(lx.rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist/index.html").apply {
                parentFile?.mkdirs(); writeText("<html><head><title>DSH</title></head><body></body></html>")
            }
            File(ctx.filesDir, "linux_container/.debian_ready_v2").writeText("""{"schema":2}""")

            assertTrue(lx.isRootfsReady())
            // Without codex-code-mode-host, codex must fail-closed as "missing" so GPT-6 self-heal triggers
            assertEquals("missing", lx.quickStatus(includeDiskUsage = false).componentStatuses["codex"])
            File(lx.rootfsDir, "usr/local/lib/codex/bin/codex-code-mode-host").apply {
                parentFile?.mkdirs(); writeBytes(ByteArray(1_100_000))
            }
            val stReady = lx.quickStatus()
            assertTrue(stReady.rootfsInstalled)
            assertTrue(stReady.nodeInstalled)
            assertEquals("12.8", stReady.debianVersion)
            assertEquals("ready", stReady.componentStatuses["rootfs"])
            assertEquals("ready", stReady.componentStatuses["node"])
            assertEquals("ready", stReady.componentStatuses["dsh"])
            assertEquals("ready", stReady.componentStatuses["codex"])
            assertTrue(stReady.diskUsageMb >= 10)

            // DSH web ES2024 compat & headless auth patch
            lx.ensureDshWebEs2024Compat()
            val idxHtml = File(lx.rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-web-frontend/dist/index.html").readText()
            assertTrue(idxHtml.contains("es2024-compat.js"))

            for (id in listOf(OfficialBackendId.CODEX, OfficialBackendId.DSH, OfficialBackendId.ANTIGRAVITY)) {
                val env = lx.isolatedEnvFor(id)
                assertEquals(lx.guestBackendHome(id), env["HOME"])
                lx.appendBackendLog(id, "\u001B[32mReady $id\u001B[0m")
                assertTrue(lx.snapshotBackendLogs(id).any { it.contains("Ready $id") })
            }
            assertTrue(File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/profiles/headless/cordis.patch.yml").isFile)
            assertEquals(3, lx.snapshotAllSlotStates().size)
            lx.sweepIdleBackgroundSlots()
            lx.clearBackendLogs(OfficialBackendId.CODEX)
            assertTrue(lx.snapshotBackendLogs(OfficialBackendId.CODEX).isEmpty())

            // Mirrors CN vs Global
            lx.mirrorMode = LinuxContainerEngine.MIRROR_CN
            lx.applyMirrorsInsideRootfs()
            assertTrue(File(lx.rootfsDir, "etc/apt/sources.list").readText().contains("tuna.tsinghua"))
            lx.mirrorMode = LinuxContainerEngine.MIRROR_GLOBAL
            lx.applyMirrorsInsideRootfs()
            assertTrue(File(lx.rootfsDir, "etc/apt/sources.list").readText().contains("deb.debian.org"))

            // PRoot command security invariants (F-06a: NEVER bind Download)
            val built = lx.buildProotCommand(listOf("/bin/bash", "-c", "echo ok"))!!
            assertTrue(built.first.any { it.endsWith(":/workspace") })
            assertFalse("PRoot must NEVER bind host /Download", built.first.any { it.contains("/Download", true) })

            // Cancel keys
            lx.cancelTurnProcesses("sess_cancel_1")
            val (crc, cout) = lx.execInLinux("echo hi", cancelKey = "sess_cancel_1::turn1")
            assertEquals(-3, crc)
            assertTrue(cout.contains("Cancelled"))
            lx.clearCancelledKey("sess_cancel_1")

            // OAuth / DeviceCode / SHA256SUMS helpers
            assertEquals(
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                LinuxContainerEngine.parseDebianRootfsSha256("0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef  ./rootfs.tar.xz\n")
            )
            assertEquals("http://127.0.0.1:17391/?token=abc", LinuxContainerEngine.pickBackendAuthUrl(OfficialBackendId.DSH, "Open http://127.0.0.1:17391/?token=abc now"))
            assertEquals("https://auth.openai.com/device", LinuxContainerEngine.pickBackendAuthUrl(OfficialBackendId.CODEX, "Visit https://auth.openai.com/device code ABCD-1234"))
            assertEquals("https://accounts.google.com/o/oauth2/v2/auth?x=1", LinuxContainerEngine.pickBackendAuthUrl(OfficialBackendId.ANTIGRAVITY, "https://accounts.google.com/o/oauth2/v2/auth?x=1"))
            assertEquals("ABCD-1234", LinuxContainerEngine.extractDeviceCode("Enter code ABCD-1234"))

            // LinuxContainerArchives: tar stream with GNU 'L' longname, PAX 'x' path, prefix, traversal skip, stripComponents
            val tarOut = ByteArrayOutputStream()
            writeTarEntry(tarOut, "top/dir/", ByteArray(0), typeFlag = '5')
            writeTarEntry(tarOut, "top/dir/hello.txt", "hello tar".toByteArray(), typeFlag = '0')
            writeTarEntry(tarOut, "top/../../escape.txt", "bad".toByteArray(), typeFlag = '0')
            // GNU LongName 'L'
            val longPath = "top/very_long_dir/long_file_name.txt\u0000"
            writeTarEntry(tarOut, "././@LongLink", longPath.toByteArray(), typeFlag = 'L')
            writeTarEntry(tarOut, "truncated", "from gnu long".toByteArray(), typeFlag = '0')
            // PAX 'x' record
            val paxLine = "path=top/pax_dir/pax_file.txt\n"
            val paxRec = "${(paxLine.length + 3)} $paxLine"
            writeTarEntry(tarOut, "PaxHeader/x", paxRec.toByteArray(), typeFlag = 'x')
            writeTarEntry(tarOut, "ignored_name", "from pax".toByteArray(), typeFlag = '0')
            tarOut.write(ByteArray(1024)) // EOF blocks

            val unpackDir = File(dir, "unpacked")
            var counted = 0
            lx.unpackTarStream(ByteArrayInputStream(tarOut.toByteArray()), unpackDir, stripComponents = 1) { counted = it }
            assertTrue(counted >= 3)
            assertEquals("hello tar", File(unpackDir, "dir/hello.txt").readText())
            assertEquals("from gnu long", File(unpackDir, "very_long_dir/long_file_name.txt").readText())
            assertEquals("from pax", File(unpackDir, "pax_dir/pax_file.txt").readText())
            assertFalse("Traversal entry must be skipped", File(dir, "escape.txt").exists())

            assertTrue(LinuxContainerArchives.isSafeGuestSymlinkTarget(unpackDir, File(unpackDir, "bin/a"), "../lib/b"))
            assertTrue(LinuxContainerArchives.isSafeGuestSymlinkTarget(unpackDir, File(unpackDir, "bin/a"), "/usr/lib/b"))
            assertFalse(LinuxContainerArchives.isSafeGuestSymlinkTarget(unpackDir, File(unpackDir, "bin/a"), "../../../etc/passwd"))
            assertFalse(LinuxContainerArchives.isSafeGuestSymlinkTarget(unpackDir, File(unpackDir, "bin/a"), "bad\u0000name"))

            // downloadStreamingVerified rejects insecure public HTTP and SSRF loopback
            assertThrows(IllegalStateException::class.java) {
                LinuxContainerArchives.downloadStreamingVerified("http://example.com/file.tgz", File(dir, "x.tgz"))
            }
            assertThrows(IllegalStateException::class.java) {
                LinuxContainerArchives.downloadStreamingVerified("http://127.0.0.1:9999/file.tgz", File(dir, "y.tgz"))
            }

            // Uninstall clears rootfs and ready marker cleanly
            lx.uninstallDebianLinux()
            assertFalse(lx.isRootfsReady())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ── 6. OfficialBackendEngine + Auth + Installers ──────────────────────────
    @Test
    fun officialBackendEngineAuthDesktopBridgeAndInstallersWorkEndToEnd() {
        val dir = Files.createTempDirectory("dra_backends_deep_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val rt = EngineRuntimes(ctx, ws)
            val vd = PhoneUseVirtualDisplayEngine(ctx)
            val lx = LinuxContainerEngine(ctx, ws).apply { abiOverrideForTest = true }
            val gw = LlmGateway()
            val engine = OfficialBackendEngine(ctx, ws, rt, vd, gw, null, lx)

            // Provision fake ready Linux + DSH credentials.yaml + Codex models_cache.json
            File(ctx.nativeLibsDir, "libproot.so").writeBytes(ByteArray(64))
            File(ctx.nativeLibsDir, "libproot_loader.so").writeBytes(ByteArray(64))
            File(ctx.nativeLibsDir, "libproot_talloc.so").writeBytes(ByteArray(64))
            File(lx.rootfsDir, "usr/bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(lx.rootfsDir, "usr/local/bin/dsh").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            File(ctx.filesDir, "linux_container/.debian_ready_v2").writeText("""{"schema":2}""")

            val dshCred = File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/.credentials.yaml").apply { parentFile?.mkdirs() }
            dshCred.writeText("deepseek-account-platform/default:\n  token: 'dsh_test_account_token_123456'\n", Charsets.UTF_8)

            val probe = engine.probeEnvironment()
            assertTrue(probe.dshPkgInstalled)
            assertEquals("linux:/usr/local/bin/dsh", engine.detectLinuxGuestBin(OfficialBackendId.DSH))
            assertEquals("dsh_test_account_token_123456", OfficialBackendAuth.extractDshAccountTokenFromIsolatedHome(engine))

            // Login commands & failure formatter
            assertTrue(engine.linuxLaunchLoginCommand(OfficialBackendId.CODEX).contains("codex"))
            assertTrue(engine.linuxLaunchLoginCommand(OfficialBackendId.DSH).contains("dsh web"))
            assertTrue(engine.linuxLaunchLoginCommand(OfficialBackendId.ANTIGRAVITY).contains("agy login"))
            assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(ok = false, httpCode = 401, error = "unauth")).contains("401"))
            assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(ok = false, httpCode = 400, error = "bad")).contains("400"))
            assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(ok = false, httpCode = 502, error = "gw")).contains("502"))
            assertTrue(OfficialBackendAuth.formatApiKeyVerifyFailure("OpenAI", ModelProbeOutcome(ok = false, httpCode = 0, error = "timeout")).contains("timeout"))

            // Secrets memory fallback + selection + abort + submit blank guard
            engine.setSecret("test_tok", "secret_val_999")
            assertEquals("secret_val_999", engine.getSecret("test_tok"))
            engine.setSecret("test_tok", "")
            assertEquals("", engine.getSecret("test_tok"))
            engine.selectBackendModel(OfficialBackendId.CODEX, "gpt-5.4")
            assertEquals("gpt-5.4", engine.stateOf(OfficialBackendId.CODEX).selectedModelId)
            assertTrue(engine.submitHeadlessAuthCode(OfficialBackendId.DSH, "  ").isFailure)
            assertTrue(engine.submitHeadlessAuthCode(OfficialBackendId.CODEX, "abc").isFailure)
            engine.cancelHeadlessAuth(OfficialBackendId.CODEX)

            assertTrue(OfficialBackendAuth.loginCodexWithApiKey(engine, "  ").isFailure)
            assertTrue(OfficialBackendAuth.connectDshWithApiKey(engine, "  ").isFailure)
            assertTrue(OfficialBackendAuth.loginAntigravityWithApiKey(engine, "  ").isFailure)

            // Connect DSH Desktop Host against live SharedLoopbackHttp
            PhoneHttp.allowLanCleartextModels = true
            SharedLoopbackHttp { _, path, _, _ ->
                if (path == "/health") 200 to """{"ok":true}""" else 404 to """{"error":"nf"}"""
            }.use { srv ->
                val okRes = OfficialBackendAuth.connectDshDesktopHost(engine, srv.baseUrl, "tok-abc")
                assertTrue("Desktop DSH bridge should connect: ${okRes.exceptionOrNull()}", okRes.isSuccess)
                assertEquals("desktop_host", okRes.getOrThrow().authMode)
                assertTrue(okRes.getOrThrow().signedIn)
            }
            assertTrue(OfficialBackendAuth.connectDshDesktopHost(engine, "ftp://bad", "").isFailure)

            // Abort turn & runCommandAcrossRunners cancelled path
            engine.abortTurn("s_abort")
            val (rcCancel, outCancel) = engine.runCommandAcrossRunners(listOf("echo", "hi"), cancelKey = "s_abort::1")
            assertEquals(-3, rcCancel)
            assertTrue(outCancel.contains("Cancelled"))
            engine.clearAbort("s_abort")

            // OfficialBackendInstallers.extractTarGzMembers on real .tar.gz
            val rawTar = ByteArrayOutputStream()
            writeTarEntry(rawTar, "package/vendor/aarch64-unknown-linux-musl/bin/codex", "ELF_FAKE_CODEX".toByteArray())
            rawTar.write(ByteArray(1024))
            val tgzFile = File(dir, "codex.tgz")
            GZIPOutputStream(tgzFile.outputStream()).use { it.write(rawTar.toByteArray()) }
            val dstBin = File(dir, "extracted_codex")
            val extracted = OfficialBackendInstallers.extractTarGzMembers(
                tgzFile,
                mapOf("vendor/aarch64-unknown-linux-musl/bin/codex" to dstBin)
            )
            assertEquals(1, extracted.size)
            assertEquals("ELF_FAKE_CODEX", dstBin.readText())
        } finally {
            PhoneHttp.allowLanCleartextModels = false
            dir.deleteRecursively()
        }
    }

    // ── 7. AutomationScheduler + WirelessAdb + SkillMarketMcp HTTP/GitHub ────
    @Test
    fun automationSchedulerCrudHelpersAndWirelessAdbParsingWork() {
        val dir = Files.createTempDirectory("dra_auto_deep_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val sched = AutomationScheduler(ctx)
            val t1 = sched.addOrUpdate(
                title = "Morning AI Brief",
                kind = "daily_briefing",
                prompt = "Summarize AI releases",
                intervalMinutes = 60,
                notifyAlways = true
            )
            assertEquals(1, sched.list().size)
            assertEquals("auto_chat_${t1.id}", t1.effectiveSessionId())

            // Update existing
            val t1u = sched.addOrUpdate(
                title = "Morning Brief v2",
                kind = "web_watch",
                prompt = "Check docs",
                watchUrl = "https://example.com",
                intervalMinutes = 5, // clamped to 15
                id = t1.id
            )
            assertEquals(15, t1u.intervalMinutes)
            assertEquals("Morning Brief v2", sched.get(t1.id)?.title)

            sched.recordRunResult(t1.id, "Baseline ok", "abc123")
            assertEquals("abc123", sched.get(t1.id)?.lastHash)

            assertFalse(sched.toggle(t1.id, false)!!.enabled)
            assertTrue(sched.toggle(t1.id, true)!!.enabled)
            sched.syncAllWorkManager()
            sched.triggerImmediateBackgroundWork(t1.id)

            // Reload from disk
            val reloaded = AutomationScheduler(ctx)
            assertEquals("Morning Brief v2", reloaded.get(t1.id)?.title)

            // Pure helpers
            val h = AutomationScheduler.sha256Short("hello")
            assertEquals(12, h.length)
            val now = 1_700_000_000_000L
            assertTrue(AutomationScheduler.computeNextTriggerAtMs(t1u.copy(lastRunAt = 0L), now) == now + 15L * 60_000L)
            assertTrue(AutomationScheduler.shouldSkipDuplicateRun(now - 60_000L, 60, now))
            assertFalse(AutomationScheduler.shouldSkipDuplicateRun(now - 40L * 60_000L, 60, now))
            assertTrue(AutomationScheduler.shouldNotifyWebWatch(changed = true, isFirst = false, notifyAlways = false))
            assertFalse(AutomationScheduler.shouldNotifyWebWatch(changed = false, isFirst = true, notifyAlways = false))

            assertTrue(sched.delete(t1.id))
            assertNull(sched.get(t1.id))

            // WirelessAdbEngine packet, public key encoding, and exit marker parser
            val wadb = WirelessAdbEngine(ctx)
            assertFalse(wadb.isConnected())
            assertEquals(0, wadb.discoveredConnectPort())
            val pkt = WirelessAdbEngine.buildPacket(0x4e584e43, 0x01000000, 4096, "host::".toByteArray())
            assertTrue(pkt.size >= 24)
            val keyPair = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val rsaPub = keyPair.public as java.security.interfaces.RSAPublicKey
            val encodedKey = WirelessAdbEngine.encodeAdbPublicKey(rsaPub.modulus)
            assertTrue(encodedKey.isNotEmpty())
            val marker = "__DRA_ADB_RC_7__"
            val (code1, out1) = wadb.parseShellExitMarker("hello world\n${marker}0\n", marker, true)
            assertEquals(0, code1)
            assertEquals("hello world", out1.trim())
            val (code2, out2) = wadb.parseShellExitMarker("boom\n${marker}127\n", marker, true)
            assertEquals(127, code2)
            assertEquals("boom", out2.trim())
            val (code3, _) = wadb.parseShellExitMarker("truncated", marker, false)
            assertNotEquals(0, code3)
        } finally {
            dir.deleteRecursively()
        }
    }
}
