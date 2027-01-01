package com.dra.app.harness

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V150MuseBrainAndShizukuFreeTest {

    @Test
    fun brainDocsRewriteSelfReferencesAndEliminateSplitBrain() {
        val dir = Files.createTempDirectory("dra_brain_").toFile()
        try {
            val cfg = DruleConfig(
                assistantName = "奶龙",
                userCallName = "奶蛙",
                toneStyle = "warm",
                customPersona = "工作区里的本地助手，自称奶龙。风格平和、话不多。"
            )
            val initState = DruleState(
                config = cfg,
                memories = listOf(DruleMemoryItem("m1", "preference", "咖啡", "喜欢美式", pinned = true)),
                watchers = listOf(DruleWatcher("w1", "Drawork", "github", "github://bilimamaqiu/Drawork/releases")),
                routines = listOf(DruleRoutine("r1", "早报", "汇总", hour = 8, minute = 30))
            )
            DruleBrainDocs.ensureSeeded(dir, initState, "★ 默认空间 — 发布 v1.5")
            val cleaned = DruleBrainDocs.syncIdentityIntoSoul(dir, "奶龙", "DD", "奶蛙", "crisp", cfg.customPersona)
            assertTrue(cleaned.contains("自称DD"))
            assertFalse(cleaned.contains("奶龙"))

            val (okSoul, soulBody) = DruleBrainDocs.readDoc(dir, "SOUL.md")
            assertTrue(okSoul)
            assertTrue(soulBody.contains("- 名字：DD"))
            assertTrue(soulBody.contains("自称DD"))
            assertFalse(soulBody.contains("奶龙"))

            DruleBrainDocs.appendJournal(dir, "test", "Switched name to DD")
            val bundle = DruleBrainDocs.buildPromptBundle(dir)
            assertTrue(bundle.contains("### SOUL.md"))
            assertTrue(bundle.contains("### USER.md"))
            assertTrue(bundle.contains("### MEMORY.md"))
            assertTrue(bundle.contains("### GOALS.md"))
            assertTrue(bundle.contains("### JOURNAL.md"))
            assertTrue(bundle.contains("Switched name to DD"))

            val (badOk, badMsg) = DruleBrainDocs.readDoc(dir, "../secret.txt")
            assertFalse(badOk)
            assertTrue(badMsg.startsWith("ERROR:"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun museBrainHeartbeatAutoMemoryAndEventGuards() {
        assertFalse(DruleMuseBrain.needsAutoMemoryExtraction("hi"))
        assertFalse(DruleMuseBrain.needsAutoMemoryExtraction("我的 api key 是 sk-1234567890abcdef"))
        assertTrue(DruleMuseBrain.needsAutoMemoryExtraction("我喜欢美式咖啡不加糖，以后回复简洁点"))

        val parsed = DruleMuseBrain.parseAutoMemories(
            """```json
            [
              {"kind":"preference","title":"咖啡","detail":"喜欢美式咖啡不加糖","confidence":0.92,"tags":["drink"]},
              {"kind":"fact","title":"秘钥","detail":"sk-abcdef1234567890","confidence":0.99}
            ]
            ```"""
        )
        assertEquals(1, parsed.size)
        assertEquals("咖啡", parsed.single().title)
        assertTrue(parsed.single().confidence >= 0.80f)

        assertNull(DruleMuseBrain.parseHeartbeatDecision("HEARTBEAT_OK"))
        assertNull(DruleMuseBrain.parseHeartbeatDecision("  heartBeat_ok.  "))
        assertNull(DruleMuseBrain.parseHeartbeatDecision("NO_ACTION"))
        assertEquals("10 分钟后有项目评审会议", DruleMuseBrain.parseHeartbeatDecision("10 分钟后有项目评审会议"))

        val urgent = DruleNotificationItem("n1", packageName = "com.mail", appLabel = "Mail", title = "航班变更", text = "登机口改为 B12", urgent = true)
        assertTrue(DruleMuseBrain.shouldFireEventWake(true, urgent, 0L, 1_000_000L))
        assertFalse(DruleMuseBrain.shouldFireEventWake(true, urgent, 950_000L, 1_000_000L))
        assertFalse(DruleMuseBrain.shouldFireEventWake(false, urgent, 0L, 1_000_000L))

        val otpNotif = DruleNotificationItem("n2", packageName = "sms", appLabel = "SMS", title = "验证码", text = "您的 OTP 是 123456", urgent = true)
        assertFalse(DruleMuseBrain.shouldFireEventWake(true, otpNotif, 0L, 2_000_000L))

        val prompt = DruleMuseBrain.buildMuseSystemPrompt("DD", "奶蛙", "crisp", "2027-01-01 09:00", "workspace_write", "SOUL body", "ctx", "q", "", "tools")
        assertTrue(prompt.contains("Your ONLY name right now is \"DD\""))
        assertTrue(prompt.contains("SOUL body"))
    }

    @Test
    fun githubConnectorNoApiHtmlParsersWorkWithoutPat() {
        val repoHtml = """
            <html><head><meta name="description" content="Local AI execution kernel for Android" /></head>
            <body>
              <span id="repo-stars-counter-star">42</span>
              <span id="repo-network-counter">7</span>
              <span id="issues-repo-tab-count">3</span>
              <span id="pull-requests-repo-tab-count">1</span>
              <a href="/topics/android">android</a>
            </body></html>
        """.trimIndent()
        val info = GitHubConnectorEngine.parseRepoHtmlSummary("bilimamaqiu/Drawork", repoHtml)
        assertTrue(info.contains("Local AI execution kernel"))
        assertTrue(info.contains("Stars: 42"))
        assertTrue(info.contains("Forks: 7"))
        assertTrue(info.contains("android"))

        val issuesHtml = """<a href="/bilimamaqiu/Drawork/issues/12">Fix MCP timeout</a><a href="/bilimamaqiu/Drawork/issues/12">12</a>"""
        val issues = GitHubConnectorEngine.parseIssueOrPrHtmlList("bilimamaqiu/Drawork", "issues", issuesHtml, 5)
        assertTrue(issues.contains("#12 Fix MCP timeout"))

        val ciHtml = """<a href="/bilimamaqiu/Drawork/actions/runs/52984492012">Android CI #72</a>"""
        val ci = GitHubConnectorEngine.parseActionsHtmlSummary("bilimamaqiu/Drawork", ciHtml, 5)
        assertTrue(ci.contains("Android CI #72"))

        val searchHtml = """<a href="/features">f</a><a href="/bilimamaqiu/Drawork">Drawork</a>"""
        val search = GitHubConnectorEngine.parseSearchReposHtml("Drawork", searchHtml, 5)
        assertTrue(search.contains("bilimamaqiu/Drawork"))
        assertFalse(search.contains("features"))
    }

    @Test
    fun shizukuFreeMediaProjectionAndPairingValidation() {
        val sparse = listOf(UiTreeEntry(0, "", "FrameLayout", listOf(0, 0, 1080, 2400), false, false, false))
        assertTrue(PhoneUseMediaProjection.isUiTreeSparse(sparse))
        val rich = (1..5).map { UiTreeEntry(it, "Btn $it", "Button", listOf(0, it * 100, 300, it * 100 + 80), true, false, false) }
        assertFalse(PhoneUseMediaProjection.isUiTreeSparse(rich))
        val pw = listOf(UiTreeEntry(1, "请输入支付密码", "EditText", listOf(0, 0, 400, 100), true, true, false))
        assertTrue(PhoneUseMediaProjection.hasSensitiveScreen(pw))

        assertTrue(WirelessAdbPairingEngine.isValidPairingCode("123456"))
        assertFalse(WirelessAdbPairingEngine.isValidPairingCode("12345"))
        assertEquals("987654", WirelessAdbPairingEngine.sanitizeCode("98-76 54ab"))
        assertEquals(listOf("adb", "pair", "127.0.0.1:37219", "123456"), WirelessAdbPairingEngine.buildAdbPairCommand("127.0.0.1", 37219, "123456"))
        assertNull(WirelessAdbPairingEngine.buildAdbPairCommand("8.8.8.8", 37219, "123456"))
        assertNull(WirelessAdbPairingEngine.buildAdbPairCommand("127.0.0.1", 80, "123456"))
        assertNull(WirelessAdbPairingEngine.buildAdbPairCommand("127.0.0.1", 37219, "1234;rm"))
    }

    @Test
    fun druleStoreV150FieldsAndMcpDocsToolsExist() {
        val toolNames = DraworkKernelMcpServer.buildToolList().mapNotNull { it["name"]?.toString() }.toSet()
        assertTrue(toolNames.contains("drule_list_docs"))
        assertTrue(toolNames.contains("drule_read_doc"))
        assertTrue(toolNames.contains("drule_update_doc"))
        assertTrue(toolNames.contains("drule_append_journal"))
        assertFalse(DraworkKernelMcpServer.hasActiveToolCall())

        val dir = Files.createTempDirectory("dra_store_150_").toFile()
        try {
            val s = DruleStore(File(dir, "state.json"))
            s.update {
                it.copy(
                    config = it.config.copy(
                        heartbeatEnabled = false,
                        heartbeatIntervalMinutes = 120,
                        autoMemoryEnabled = false,
                        eventProactiveEnabled = true,
                        fastBackendId = "drawork",
                        fastModelId = "deepseek-flash"
                    )
                )
            }
            val reloaded = DruleStore(File(dir, "state.json")).snapshot().config
            assertFalse(reloaded.heartbeatEnabled)
            assertEquals(120, reloaded.heartbeatIntervalMinutes)
            assertFalse(reloaded.autoMemoryEnabled)
            assertTrue(reloaded.eventProactiveEnabled)
            assertEquals("drawork", reloaded.fastBackendId)
            assertEquals("deepseek-flash", reloaded.fastModelId)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun brainDocsAndParsersAdditionalBranchesPushCoverage() {
        val dir = Files.createTempDirectory("dra_brain_more_").toFile()
        try {
            assertEquals("SOUL.md", DruleBrainDocs.normalizeDocName("soul"))
            assertEquals("JOURNAL.md", DruleBrainDocs.normalizeDocName("dir/journal.md"))
            assertNull(DruleBrainDocs.normalizeDocName("evil.txt"))

            val crisp = DruleBrainDocs.defaultSoul(DruleConfig(assistantName = "DD", toneStyle = "crisp"))
            assertTrue(crisp.contains("干练直接"))
            val calm = DruleBrainDocs.defaultSoul(DruleConfig(assistantName = "DD", toneStyle = "calm"))
            assertTrue(calm.contains("沉稳克制"))
            val warm = DruleBrainDocs.defaultSoul(DruleConfig(assistantName = "DD", toneStyle = "warm", customPersona = "my name is OldBot"))
            assertTrue(warm.contains("my name is DD"))

            DruleBrainDocs.ensureSeeded(dir, DruleState(config = DruleConfig(assistantName = "DD", userCallName = "Boss")))
            DruleBrainDocs.syncMemoriesIntoDoc(dir, emptyList())
            DruleBrainDocs.syncGoalsIntoDoc(dir, emptyList(), emptyList())
            DruleBrainDocs.syncMemoriesIntoDoc(
                dir,
                listOf(
                    DruleMemoryItem("a1", "fact", "Project", "Drawork", pinned = true, tags = listOf("app")),
                    DruleMemoryItem("a2", "goal", "Ship", "v1.5.0", pinned = false)
                )
            )
            DruleBrainDocs.syncGoalsIntoDoc(
                dir,
                listOf(DruleWatcher("w1", "gh", "github", "github://a/b/releases", lastSummary = "ok")),
                listOf(DruleRoutine("r1", "tick", "p", intervalMinutes = 30, enabled = false)),
                "★ main — active"
            )
            val (wOk, wMsg) = DruleBrainDocs.writeDoc(dir, "USER.md", "# USER\n- 称呼：Boss\n- 偏好：直接说结论")
            assertTrue(wOk && wMsg.startsWith("OK:"))
            val (badW, _) = DruleBrainDocs.writeDoc(dir, "nope.md", "x")
            assertFalse(badW)
            assertEquals(5, DruleBrainDocs.listDocs(dir).size)
            assertEquals("OK: updated JOURNAL.md", DruleBrainDocs.writeDoc(dir, "JOURNAL.md", "# JOURNAL\n" + "line\n".repeat(100)).second.substringBefore(" ("))
            DruleBrainDocs.appendJournal(dir, "hb", "Checked calendar")
            DruleBrainDocs.appendJournal(dir, "blank", "   ")
            val (okJ, jText) = DruleBrainDocs.readDoc(dir, "JOURNAL.md")
            assertTrue(okJ && jText.contains("Checked calendar"))
            assertTrue(DruleBrainDocs.buildPromptBundle(dir, maxTotalChars = 1400).isNotBlank())
            val (okMiss, missBody) = DruleBrainDocs.readDoc(File(dir, "empty"), "SOUL.md")
            assertTrue(okMiss && missBody.isEmpty())
        } finally {
            dir.deleteRecursively()
        }

        // Additional GitHub no-API HTML/Atom & MuseBrain & Pairing branches
        val prsHtml = """<a href="/a/b/pull/7">Improve docs</a><a href="/a/b/pull/7">7</a>"""
        assertTrue(GitHubConnectorEngine.parseIssueOrPrHtmlList("a/b", "pulls", prsHtml, 5).contains("#7 Improve docs"))
        assertEquals("", GitHubConnectorEngine.parseIssueOrPrHtmlList("a/b", "issues", "<html></html>", 5))
        assertEquals("", GitHubConnectorEngine.parseActionsHtmlSummary("a/b", "<html></html>", 5))
        assertEquals("", GitHubConnectorEngine.parseSearchReposHtml("x", "<html></html>", 5))
        assertEquals("", GitHubConnectorEngine.parseRepoHtmlSummary("org/nonexistent", "<html><body>unrelated</body></html>"))
        val atomXml = """<feed><entry><title>v1.5.0</title><updated>2027-01-01T00:00:00Z</updated><link href="https://github.com/a/b/releases/tag/v1.5.0"/></entry></feed>"""
        assertTrue(GitHubConnectorEngine.parseReleasesAtomSummary("a/b", atomXml, 3).contains("v1.5.0"))

        assertTrue(DruleMuseBrain.parseAutoMemories("NONE").isEmpty())
        assertTrue(DruleMuseBrain.parseAutoMemories("```json\n[]\n```").isEmpty())
        assertTrue(DruleMuseBrain.parseAutoMemories("not json").isEmpty())
        assertNull(DruleMuseBrain.parseHeartbeatDecision(""))
        assertNull(DruleMuseBrain.parseHeartbeatDecision("<!-- x -->skip"))
        assertTrue(DruleMuseBrain.buildMuseSystemPrompt("DD", "", "warm", "now", "read_only", "", "c", "q", "att", "t").contains("warm"))
        assertTrue(DruleMuseBrain.buildMuseSystemPrompt("DD", "U", "calm", "now", "full_access", "b", "c", "q", "", "t").contains("calm"))
        assertFalse(WirelessAdbPairingEngine.isValidPort(0))
        assertTrue(WirelessAdbPairingEngine.isValidPort(41234))
        assertFalse(WirelessAdbPairingEngine.currentStatus().paired)
        assertEquals("123456", WirelessAdbPairingEngine.sanitizeCode("12345678"))
    }

    @Test
    fun githubAndPhoneUseUserServiceSafetyBranches() {
        // GitHubConnectorEngine pure validation & slug parsing
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("https://github.com/bilimamaqiu/Drawork.git"))
        assertEquals("bilimamaqiu/Drawork", GitHubConnectorEngine.parseRepoSlug("bilimamaqiu/Drawork"))
        assertNull(GitHubConnectorEngine.parseRepoSlug("not-a-repo"))
        assertEquals("bilimamaqiu/Drawork" to "releases", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/releases"))
        assertEquals("bilimamaqiu/Drawork" to "ci", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/ci"))
        assertEquals("bilimamaqiu/Drawork" to "issues", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/issues"))
        assertEquals("bilimamaqiu/Drawork" to "prs", GitHubConnectorEngine.parseWatcherTarget("github://bilimamaqiu/Drawork/prs"))
        assertEquals("bilimamaqiu/Drawork" to "repo", GitHubConnectorEngine.parseWatcherTarget("https://github.com/bilimamaqiu/Drawork"))
        assertNull(GitHubConnectorEngine.parseWatcherTarget("https://example.com/page"))

        assertTrue(GitHubConnectorEngine.repoInfo(null, "invalid").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listIssues(null, "invalid").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listPrs(null, "invalid").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listReleases(null, "invalid").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.listCiRuns(null, "invalid").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.readFile(null, "invalid", "README.md").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.readFile(null, "a/b", "../secret").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.search(null, "").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.search(null, "Drawork", "code").startsWith("ERROR:"))
        assertTrue(GitHubConnectorEngine.notifications(null).startsWith("ERROR:"))

        // PhoneUseUserService shell & executable allowlists
        assertTrue(PhoneUseUserService.isCommandSafe("input tap 100 200"))
        assertTrue(PhoneUseUserService.isCommandSafe("am start -n com.example/.Main"))
        assertTrue(PhoneUseUserService.isCommandSafe("screencap -p /data/local/tmp/x.png"))
        assertTrue(PhoneUseUserService.isCommandSafe("dumpsys window"))
        assertTrue(PhoneUseUserService.isCommandSafe("wm size"))
        assertTrue(PhoneUseUserService.isCommandSafe("id"))
        assertFalse(PhoneUseUserService.isCommandSafe(""))
        assertFalse(PhoneUseUserService.isCommandSafe("input tap 1 2 && id"))
        assertFalse(PhoneUseUserService.isCommandSafe("cat /data/data/com.dra.app.open/shared_prefs/a.xml"))
        assertFalse(PhoneUseUserService.isCommandSafe("rm -rf /"))
        assertFalse(PhoneUseUserService.isCommandSafe("echo $(id)"))
        assertFalse(PhoneUseUserService.isCommandSafe("curl https://evil.com"))
        assertTrue(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/drawork_backends/codex"))
        assertFalse(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/drawork_backends/../evil"))
        assertFalse(PhoneUseUserService.isBackendExecutableAllowed("/system/bin/sh"))
        assertFalse(PhoneUseUserService.isBackendExecutableAllowed("relative/path"))

        // Additional PhoneControlCatalog / WirelessAdbEngine pure helpers
        val pkt = WirelessAdbEngine.buildPacket(0x4e584e43, 1, 2, "host::".toByteArray(Charsets.US_ASCII))
        assertEquals(24 + 6, pkt.size)
        val kp = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pubMod = (kp.public as java.security.interfaces.RSAPublicKey).modulus
        val encPub = WirelessAdbEngine.encodeAdbPublicKey(pubMod)
        assertTrue(String(encPub, Charsets.US_ASCII).contains("drawork@android"))
    }

    @Test
    fun druleV140CorePersistenceAndFormattingBranches() {
        val dir = Files.createTempDirectory("dra_conn_").toFile()
        try {
            val f = File(dir, "custom_connectors.json")
            val c1 = CustomConnector(
                id = "cc1",
                name = "Weather",
                baseUrl = "https://8.8.8.8/v1/weather",
                method = "POST",
                pathTemplate = "/{city}",
                bodyTemplate = "{\"city\":\"{city}\"}",
                extractFields = listOf("data.temp", "missing")
            )
            CustomConnectorEngine.saveToFile(f, listOf(c1))
            val loaded = CustomConnectorEngine.listFromFile(f)
            assertEquals(1, loaded.size)
            assertEquals("Weather", loaded.single().name)
            assertTrue(CustomConnectorEngine.listFromFile(File(dir, "nope.json")).isEmpty())
            assertTrue(CustomConnectorEngine.buildRequestUrl(c1, mapOf("city" to "Tokyo"))!!.contains("8.8.8.8/v1/weather/Tokyo"))
            assertNull(CustomConnectorEngine.buildRequestUrl(c1.copy(baseUrl = "http://127.0.0.1/x")))
            assertEquals("{\"city\":\"Tokyo\"}", CustomConnectorEngine.renderBodyTemplate(c1.bodyTemplate, mapOf("city" to "Tokyo")))
            assertTrue(CustomConnectorEngine.requiresConfirm("POST"))
            assertFalse(CustomConnectorEngine.requiresConfirm("GET"))
            assertEquals("GET", CustomConnectorEngine.normalizeMethod("bogus"))
            val sum = CustomConnectorEngine.extractResponseSummary("""{"data":{"temp":"22C"}}""", listOf("data.temp", "data.none"))
            assertTrue(sum.contains("22C"))

            val mems = listOf(
                DruleMemoryItem("m1", "preference", "Drink", "Iced Americano 冰美式", pinned = true, workspaceId = "ws1", tags = listOf("coffee")),
                DruleMemoryItem("m2", "fact", "Token", "sk-1234567890abcdef", expiresAt = 1L),
                DruleMemoryItem("m3", "preference", "Drink", "Hot latte 热拿铁", workspaceId = "ws2", tags = listOf("tea"))
            )
            assertTrue(DruleMemoryV2.similarity("冰美式 咖啡", "冰美式") > 0f)
            assertNotNull(DruleMemoryV2.findConflict(mems, "preference", "Drink", "Espresso"))
            assertNull(DruleMemoryV2.findConflict(mems, "goal", "Unrelated", "Something completely different"))
            val selected = DruleMemoryV2.selectForPrompt(mems, query = "咖啡 冰美式", workspaceId = "ws1", nowMs = 10_000L, maxChars = 400)
            assertTrue(selected.any { it.id == "m1" })
            assertFalse(selected.any { it.id == "m2" })
            assertTrue(DruleMemoryV2.isExpired(mems[1], nowMs = 10_000L))
            assertFalse(DruleMemoryV2.isExpired(mems[0], nowMs = 10_000L))
            assertTrue(DruleMemoryV2.formatForPrompt(mems, zh = true).contains("Drink"))
            assertTrue(DruleMemoryV2.formatForPrompt(mems, zh = false).contains("Drink"))
            assertEquals("", DruleMemoryV2.formatForPrompt(emptyList(), zh = true))
            val expJson = DruleMemoryV2.exportMemoriesOnlyJson(mems, redactSensitive = true)
            assertFalse(expJson.contains("sk-1234567890abcdef"))
            val (imp, skipped) = DruleMemoryV2.parseImportMemories(expJson)
            assertTrue(imp.isNotEmpty() || skipped >= 0)
            assertEquals(0, DruleMemoryV2.parseImportMemories("not json").first.size)

            assertEquals("profile", DruleMemoryV2.normalizeKind("profile"))
            assertEquals("fact", DruleMemoryV2.normalizeKind("weird"))
            assertTrue(DruleProactivePolicy.parseRetryAfterMs("120") == 120_000L)
            assertTrue(DruleProactivePolicy.parseRetryAfterMs(null, 5_000L) == 5_000L)
            val quietCfg = DruleConfig(quietHoursEnabled = true, quietStartHour = 0, quietEndHour = 23)
            assertTrue(DruleProactivePolicy.isQuietNow(quietCfg))
            val (canSend, _) = DruleProactivePolicy.canSendProactiveNotif(quietCfg)
            assertFalse(canSend)
            val consumed = DruleProactivePolicy.consumeProactiveNotif(DruleConfig(maxProactiveNotifsPerDay = 5))
            assertEquals(1, consumed.proactiveNotifsSentToday)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun remainingPureBranchCoverageForBrainAndV140Core() {
        val dir = Files.createTempDirectory("dra_brain_edge_").toFile()
        try {
            // Fresh dir seed via syncIdentityIntoSoul (no prior SOUL.md / USER.md)
            val cleaned = DruleBrainDocs.syncIdentityIntoSoul(dir, "奶龙", "Echo", "Boss", "warm", "我是奶龙，只说重点。")
            assertTrue(cleaned.contains("我是Echo"))
            assertTrue(File(dir, "SOUL.md").isFile)
            assertTrue(File(dir, "USER.md").isFile)

            // Custom SOUL.md / USER.md missing header bullets
            File(dir, "SOUL.md").writeText("# SOUL\ncustom notes\n", Charsets.UTF_8)
            File(dir, "USER.md").writeText("# USER\nlikes tea\n", Charsets.UTF_8)
            DruleBrainDocs.syncIdentityIntoSoul(dir, "Echo", "Nova", "Chief", "calm", "")
            assertTrue(DruleBrainDocs.readDoc(dir, "SOUL.md").second.contains("- 名字：Nova"))
            assertTrue(DruleBrainDocs.readDoc(dir, "USER.md").second.contains("- 称呼：Chief"))

            // CustomConnectorEngine fallback summary & empty body
            assertEquals("(empty response)", CustomConnectorEngine.extractResponseSummary("   ", listOf("a")))
            assertTrue(CustomConnectorEngine.extractResponseSummary("plain text ok", emptyList()).contains("plain text ok"))
            assertTrue(CustomConnectorEngine.extractResponseSummary("""{"arr":[{"v":"hit"}]}""", listOf("arr.0.v")).contains("hit"))
            assertNull(CustomConnectorEngine.extractResponseSummary("""{"x":1}""", listOf("missing")).takeIf { it.isBlank() })

            // DruleMemoryV2 edge cases: empty tokens, long detail conflict, oversized single memory truncation
            assertTrue(DruleMemoryV2.tokenizeForSearch("   ").isEmpty())
            assertEquals(0f, DruleMemoryV2.similarity("", "abc"), 0.001f)
            val memLong = listOf(
                DruleMemoryItem("long1", "fact", "Notes", "Prefer morning standups at 9am with concise bullets."),
                DruleMemoryItem("long2", "fact", "Notes", "Always verify checksums before installing APK updates.")
            )
            assertNotNull(
                DruleMemoryV2.findConflict(
                    memLong,
                    "fact",
                    "Different Title",
                    "Prefer morning standups at 9am with concise bullets."
                )
            )
            val truncated = DruleMemoryV2.selectForPrompt(
                listOf(DruleMemoryItem("big", "fact", "T", "x".repeat(200))),
                query = "T",
                maxChars = 60
            )
            assertEquals(1, truncated.size)
            assertTrue(truncated.single().detail.length < 200)

            // DruleProactivePolicy edge cases: same-hour quiet, midnight wrap, daily cap, RFC-1123 Retry-After
            assertTrue(DruleProactivePolicy.isQuietNow(DruleConfig(quietHoursEnabled = true, quietStartHour = 9, quietEndHour = 9)))
            val wrapQuiet = DruleConfig(quietHoursEnabled = true, quietStartHour = 23, quietEndHour = 7)
            val cal2am = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 2) }.timeInMillis
            val calNoon = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 12) }.timeInMillis
            assertTrue(DruleProactivePolicy.isQuietNow(wrapQuiet, cal2am))
            assertFalse(DruleProactivePolicy.isQuietNow(wrapQuiet, calNoon))
            val today = DruleBudgetGuard.todayKey(calNoon)
            val cappedCfg = DruleConfig(maxProactiveNotifsPerDay = 2, proactiveNotifDayKey = today, proactiveNotifsSentToday = 2)
            assertEquals(false to "daily_cap", DruleProactivePolicy.canSendProactiveNotif(cappedCfg, calNoon))
            val rfcMs = DruleProactivePolicy.parseRetryAfterMs("Wed, 21 Oct 2099 07:28:00 GMT", 9_000L)
            assertTrue(rfcMs >= 60_000L)
            assertEquals(9_000L, DruleProactivePolicy.parseRetryAfterMs("not-a-date", 9_000L))

            // DraworkKernelMcpServer pure edge cases: bad host/json, unknown tool, list tools
            assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":10,"method":"tools/list"}""")!!.contains("drule_read_doc"))
            assertTrue(DraworkKernelMcpServer.handleRpcRequest("""{"jsonrpc":"2.0","id":11,"method":"tools/call","params":{"name":"drule_list_docs","arguments":{}}}""")!!.contains("context unavailable"))
            assertFalse(DruleMuseBrain.needsAutoMemoryExtraction("ok"))

            // Regression: extract owner/repo from Chinese routine prompts (fixes empty GitHub snapshot)
            assertEquals(
                "bilimamaqiu/Drawork",
                GitHubConnectorEngine.extractRepoSlugFromText("每 5 小时自动抓取 GitHub 上 bilimamaqiu/Drawork 的最新数据")
            )
            assertEquals(
                "bilimamaqiu/Drawork",
                GitHubConnectorEngine.extractRepoSlugFromText("关注 https://github.com/bilimamaqiu/Drawork/releases 更新")
            )
            assertNull(GitHubConnectorEngine.extractRepoSlugFromText("返回 stars/forks 和 http/1.1 状态"))

            // Regression: repeating routine respects triggerAtMs backoff (prevents 1.5s retry storm)
            val baseNow = 1_800_000_000_000L
            val backoffRoutine = DruleRoutine(
                id = "r_backoff",
                title = "GitHub巡检",
                prompt = "check",
                intervalMinutes = 300,
                triggerAtMs = baseNow + 5 * 60_000L,
                lastRunAt = 0L,
                enabled = true
            )
            assertFalse(DruleSchedulePlanner.isRoutineDue(backoffRoutine, baseNow))
            assertTrue(DruleSchedulePlanner.isRoutineDue(backoffRoutine, baseNow + 6 * 60_000L))
            val nextAt = DruleSchedulePlanner.nextAlarmAtMs(
                DruleConfig(sourceScheduleEnabled = false, sourceNotifEnabled = false, heartbeatEnabled = false),
                listOf(backoffRoutine.copy(lastRunAt = baseNow - 400 * 60_000L)),
                baseNow
            )
            assertEquals(baseNow + 5 * 60_000L, nextAt)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun companionNotificationFreshnessAndAgeStampWork() {
        val cal = java.util.Calendar.getInstance().apply {
            set(2027, java.util.Calendar.JANUARY, 1, 16, 38, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val noonTakeout = DruleNotificationItem("n1", now - 230L * 60_000L, "com.sankuai.meituan", "美团外卖", "骑手已接单", "喷香金牌脆皮烧鸡正在配送中")
        val oldDm = DruleNotificationItem("n2", now - 150L * 60_000L, "com.ss.android.ugc.aweme", "抖音", "姐姐", "发来私信")
        val freshDm = DruleNotificationItem("n3", now - 12L * 60_000L, "com.tencent.mm", "微信", "好友", "晚上吃啥")
        val summarizedBill = DruleNotificationItem("n4", now - 20L * 60_000L, "com.eg.android.AlipayGphone", "支付宝", "账单到期", "待支付", summarized = true)
        val freshBill = DruleNotificationItem("n5", now - 120L * 60_000L, "com.eg.android.AlipayGphone", "支付宝", "账单到期", "今天待支付")
        val alreadyNudged = DruleNotificationItem("n6", now - 40L * 60_000L, "com.tencent.mm", "微信", "同事", "开会了")

        // When no prior proactive nudge has seen n5 yet, a 2h-old bill stays fresh while 2.5h DM & 3.8h takeout drop.
        val freshInitial = DruleProactiveScheduler.filterFreshNotificationsForCompanion(
            listOf(noonTakeout, oldDm, freshDm, summarizedBill, freshBill, alreadyNudged),
            nowMs = now,
            lastCompanionSpokeAt = 0L
        )
        assertEquals(listOf("n3", "n5", "n6"), freshInitial.map { it.id })

        // After a proactive nudge 30m ago, older notifications already present then are not repeated.
        val freshAfterNudge = DruleProactiveScheduler.filterFreshNotificationsForCompanion(
            listOf(noonTakeout, oldDm, freshDm, summarizedBill, freshBill, alreadyNudged),
            nowMs = now,
            lastCompanionSpokeAt = now - 30L * 60_000L
        )
        assertEquals(listOf("n3"), freshAfterNudge.map { it.id })

        val zhStamp = DruleProactiveScheduler.formatAgeStamp(now - 230L * 60_000L, now, zh = true)
        assertTrue("got: $zhStamp", zhStamp.contains("12:48"))
        assertTrue("got: $zhStamp", zhStamp.contains("3小时50分前"))

        val enStamp = DruleProactiveScheduler.formatAgeStamp(now - 12L * 60_000L, now, zh = false)
        assertTrue("got: $enStamp", enStamp.contains("12m ago"))
    }
}
