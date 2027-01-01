package com.dra.app.harness

import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionStore
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.Calendar

class V140MemorySpacesConnectorsTest {

    @Test
    fun memoryV2ConflictScoringBudgetAndImportExportRoundTrip() {
        val now = 1_767_100_000_000L
        assertEquals("fact", DruleMemoryV2.normalizeKind("unknown_kind"))
        assertEquals("preference", DruleMemoryV2.normalizeKind("Preference"))
        assertTrue(DruleMemoryV2.isExpired(DruleMemoryItem("e", "fact", "t", "d", expiresAt = now - 1), now))
        assertFalse(DruleMemoryV2.isExpired(DruleMemoryItem("a", "fact", "t", "d", expiresAt = 0L), now))

        val mOld = DruleMemoryItem("m1", "preference", "Drink tea", "Prefers green tea daily", updatedAt = now - 60L * 86_400_000L, workspaceId = "ws1")
        val mPinned = DruleMemoryItem("m2", "goal", "Ship v1.4", "Finish Memory v2 and custom connectors", updatedAt = now - 10L * 86_400_000L, pinned = true, workspaceId = "ws1", tags = listOf("release"))
        val mOtherWs = DruleMemoryItem("m3", "fact", "Other project", "Unrelated note about baking bread", updatedAt = now, workspaceId = "ws2")
        val mExpired = DruleMemoryItem("m4", "fact", "Expired", "Old temp note", updatedAt = now, expiresAt = now - 5000L)
        val mDup = DruleMemoryItem("m5", "goal", "Ship v1.4", "Finish Memory v2 and custom connectors", updatedAt = now, workspaceId = "ws1")

        // Conflict detection (exact title + Chinese similarity)
        assertNotNull(DruleMemoryV2.findConflict(listOf(mPinned), "goal", "ship v1.4", "different text"))
        val zhMem = DruleMemoryItem("z1", "preference", "早上喝咖啡", "喜欢美式咖啡不加糖", updatedAt = now)
        assertNotNull(DruleMemoryV2.findConflict(listOf(zhMem), "preference", "晨间饮品", "喜欢美式咖啡不加糖"))
        assertNull(DruleMemoryV2.findConflict(listOf(zhMem), "goal", "跑步", "每天五公里"))

        val selected = DruleMemoryV2.selectForPrompt(
            listOf(mOld, mPinned, mOtherWs, mExpired, mDup),
            query = "Memory v2 release",
            workspaceId = "ws1",
            nowMs = now,
            maxChars = 200
        )
        assertFalse(selected.any { it.id == "m4" })
        assertEquals("m2", selected.first().id)
        assertEquals(1, selected.count { it.title == "Ship v1.4" })
        assertTrue(DruleMemoryV2.formatForPrompt(selected, zh = true).contains("[置顶]"))

        // Export & import round-trip with redaction check
        val secretMem = DruleMemoryItem("ms", "fact", "Token note", "Use sk-abcdefghijklmnopqrstuvwxyz123456 and ¥1,299.00", updatedAt = now, pinned = true, tags = listOf("ops"))
        val redactedJson = DruleMemoryV2.exportMemoriesOnlyJson(listOf(mPinned, secretMem), redactSensitive = true)
        assertFalse(redactedJson.contains("sk-abcdefghijklmnopqrstuvwxyz123456"))
        assertFalse(redactedJson.contains("1,299.00"))
        val (imported, skipped) = DruleMemoryV2.parseImportMemories(redactedJson, now)
        assertEquals(2, imported.size)
        assertEquals(0, skipped)
        assertTrue(imported.first().pinned)
        assertEquals(listOf("release"), imported.first().tags)

        val (badImp, badSkip) = DruleMemoryV2.parseImportMemories("""{"memories":[{"title":"","detail":""},"bad"]}""", now)
        assertTrue(badImp.isEmpty())
        assertEquals(2, badSkip)
    }

    @Test
    fun proactivePolicyQuietHoursDailyCapAndRetryAfter() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 31, 23, 30, 0)
        }
        val lateMs = cal.timeInMillis
        cal.set(Calendar.HOUR_OF_DAY, 10)
        val dayMs = cal.timeInMillis

        val quietCfg = DruleConfig(quietHoursEnabled = true, quietStartHour = 23, quietEndHour = 7, maxProactiveNotifsPerDay = 2)
        assertTrue(DruleProactivePolicy.isQuietNow(quietCfg, lateMs))
        assertFalse(DruleProactivePolicy.isQuietNow(quietCfg, dayMs))
        assertEquals(false to "quiet_hours", DruleProactivePolicy.canSendProactiveNotif(quietCfg, lateMs))
        assertEquals(true to "ok", DruleProactivePolicy.canSendProactiveNotif(quietCfg, dayMs))

        val dayCfg = DruleConfig(quietHoursEnabled = true, quietStartHour = 9, quietEndHour = 12)
        assertTrue(DruleProactivePolicy.isQuietNow(dayCfg, dayMs))
        val fullDayCfg = DruleConfig(quietHoursEnabled = true, quietStartHour = 8, quietEndHour = 8)
        assertTrue(DruleProactivePolicy.isQuietNow(fullDayCfg, dayMs))

        val after1 = DruleProactivePolicy.consumeProactiveNotif(quietCfg, dayMs)
        val after2 = DruleProactivePolicy.consumeProactiveNotif(after1, dayMs)
        assertEquals(false to "daily_cap", DruleProactivePolicy.canSendProactiveNotif(after2, dayMs))
        val nextDay = dayMs + 86_400_000L
        assertEquals(true to "ok", DruleProactivePolicy.canSendProactiveNotif(after2, nextDay))

        assertEquals(120_000L, DruleProactivePolicy.parseRetryAfterMs("120"))
        assertEquals(60_000L, DruleProactivePolicy.parseRetryAfterMs("5"))
        assertEquals(6 * 60 * 60_000L, DruleProactivePolicy.parseRetryAfterMs("99999"))
        assertEquals(900_000L, DruleProactivePolicy.parseRetryAfterMs("invalid"))
    }

    @Test
    fun customConnectorSsrfValidationTemplatingAndFileRoundTrip() {
        assertFalse(CustomConnectorEngine.requiresConfirm("GET"))
        assertFalse(CustomConnectorEngine.requiresConfirm("HEAD"))
        assertTrue(CustomConnectorEngine.requiresConfirm("POST"))
        assertTrue(CustomConnectorEngine.requiresConfirm("DELETE"))
        assertEquals("GET", CustomConnectorEngine.normalizeMethod("TRACE"))

        assertNull(CustomConnectorEngine.validateSafeUrl("http://8.8.8.8/api"))
        assertNull(CustomConnectorEngine.validateSafeUrl("https://127.0.0.1/api"))
        assertNull(CustomConnectorEngine.validateSafeUrl("https://192.168.1.5/api"))
        assertNull(CustomConnectorEngine.validateSafeUrl("https://169.254.169.254/latest"))
        assertNotNull(CustomConnectorEngine.validateSafeUrl("https://8.8.8.8/dns-query"))

        val conn = CustomConnector(
            id = "c1",
            name = "Public Status",
            baseUrl = "https://8.8.8.8",
            method = "GET",
            pathTemplate = "/resolve/{name}",
            extractFields = listOf("data.status", "items.0.id")
        )
        assertEquals("https://8.8.8.8/resolve/a%20b", CustomConnectorEngine.buildRequestUrl(conn, mapOf("name" to "a b")))
        assertEquals("""{"msg":"hi \"x\""}""", CustomConnectorEngine.renderBodyTemplate("""{"msg":"{m}"}""", mapOf("m" to """hi "x"""")))
        val summary = CustomConnectorEngine.extractResponseSummary("""{"data":{"status":"ok"},"items":[{"id":7}]}""", conn.extractFields)
        assertTrue(summary.contains("data.status: ok") && summary.contains("items.0.id: 7"))

        val dir = Files.createTempDirectory("dra_conn_v140_").toFile()
        try {
            val f = File(dir, "custom_connectors.json")
            CustomConnectorEngine.saveToFile(f, listOf(conn.copy(extraHeaders = mapOf("Authorization" to "strip", "X-Env" to "prod"))))
            val loaded = CustomConnectorEngine.listFromFile(f)
            assertEquals(1, loaded.size)
            assertFalse(loaded[0].extraHeaders.containsKey("Authorization"))
            assertEquals("prod", loaded[0].extraHeaders["X-Env"])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun druleStoreAndGroupChatPersistAllV140Fields() {
        val dir = Files.createTempDirectory("dra_v140_store_").toFile()
        try {
            val store = DruleStore(File(dir, "state.json"))
            store.update {
                it.copy(
                    config = it.config.copy(
                        activeSpaceId = "space_q1",
                        memoryDraftReviewEnabled = true,
                        watcherLlmSummaryEnabled = true,
                        localOnlyNoCloudNotif = true,
                        quietHoursEnabled = true,
                        quietStartHour = 22,
                        quietEndHour = 6,
                        maxProactiveNotifsPerDay = 8
                    ),
                    watchers = listOf(DruleWatcher("w1", "gh", "github", "github://a/b/releases", retryAfterAtMs = 123456L)),
                    memories = listOf(DruleMemoryItem("m1", "profile", "Role", "Android engineer", source = "user_chat", confidence = 0.9f, pinned = true, workspaceId = "ws1", tags = listOf("bio"))),
                    memoryDrafts = listOf(DruleMemoryDraft("d1", "goal", "Draft goal", "Ship", conflictId = "m1", conflictTitle = "Role")),
                    sideChats = listOf(DruleSideChat("sc1", "board", "b1", "Board Chat", listOf(DruleSideChatMessage("sm1", "user", "Explain chart")))),
                    savedBoards = listOf(DruleSavedBoard("b1", "KPI Board", "html", "<div>ok</div>", spaceId = "space_q1"))
                )
            }
            val reloaded = DruleStore(File(dir, "state.json")).snapshot()
            assertEquals("space_q1", reloaded.config.activeSpaceId)
            assertTrue(reloaded.config.memoryDraftReviewEnabled)
            assertTrue(reloaded.config.watcherLlmSummaryEnabled)
            assertTrue(reloaded.config.localOnlyNoCloudNotif)
            assertTrue(reloaded.config.quietHoursEnabled)
            assertEquals(22, reloaded.config.quietStartHour)
            assertEquals(8, reloaded.config.maxProactiveNotifsPerDay)
            assertEquals(123456L, reloaded.watchers.single().retryAfterAtMs)
            assertTrue(reloaded.memories.single().pinned)
            assertEquals(listOf("bio"), reloaded.memories.single().tags)
            assertTrue(reloaded.memoryDrafts.isEmpty()) // retired pending-draft queue clears stale drafts on load
            assertEquals("Explain chart", reloaded.sideChats.single().messages.single().text)
            assertEquals("KPI Board", reloaded.savedBoards.single().title)
            assertFalse(DruleConfig().sourceShareEnabled)

            // Side-chat cards & receipts round-trip + heartbeat language/anti-slop guards
            assertTrue(DruleProactiveScheduler.isRoboticCompanionGreeting("How can I help you today?"))
            assertTrue(DruleProactiveScheduler.isRoboticCompanionGreeting("有什么可以帮您？"))
            assertFalse(DruleProactiveScheduler.isRoboticCompanionGreeting("刚看见你京东那单发货了，记得留意取件码"))
            val zhFeed = DruleState(feed = listOf(DruleFeedItem("u1", role = "user", leadText = "帮我查一下快递")))
            assertTrue(DruleProactiveScheduler.resolveCompanionIsZh(zhFeed, fallbackZh = false))
            val enFeed = DruleState(feed = listOf(DruleFeedItem("u2", role = "user", leadText = "Check my build status")))
            assertFalse(DruleProactiveScheduler.resolveCompanionIsZh(enFeed, fallbackZh = true))
        } finally {
            dir.deleteRecursively()
        }

        val gs = GroupChatState(
            druleBackendId = "codex",
            druleModelId = "gpt-5",
            members = listOf(GroupMemberSlot("drule"))
        )
        val restored = GroupContextSynchronizer.fromMap(GroupContextSynchronizer.toMap(gs))!!
        assertEquals("codex", restored.druleBackendId)
        assertEquals("gpt-5", restored.druleModelId)
    }

    @Test
    fun sessionStoreOptionalEncryptionMigratesAndFailsClosed() {
        val dir = Files.createTempDirectory("dra_sess_enc_").toFile()
        var encEnabled = false
        var allowDecrypt = true
        val enc: (String) -> String? = { plain -> "v1:" + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8)) }
        val dec: (String) -> String? = { raw ->
            if (!allowDecrypt) null
            else runCatching { String(Base64.getDecoder().decode(raw.removePrefix("v1:")), Charsets.UTF_8) }.getOrNull()
        }
        try {
            val s1 = SessionStore(dir, debounceMs = 0L, encryptFn = enc, decryptFn = dec, encryptionEnabledProvider = { encEnabled })
            val created = s1.create("Secret Chat")
            s1.update(created.id) { it.copy(messages = listOf(ChatMessage("u1", "user", "top-secret-phrase"))) }
            val file = File(dir, "s_${created.id}.json")
            assertTrue(file.readText(Charsets.UTF_8).contains("top-secret-phrase"))

            // Migrate plaintext -> encrypted
            encEnabled = true
            val (okEnc, failEnc) = s1.migrateEncryption(true)
            assertTrue(okEnc >= 1 && failEnc == 0)
            val diskEnc = file.readText(Charsets.UTF_8)
            assertTrue(diskEnc.startsWith("v1:"))
            assertFalse(diskEnc.contains("top-secret-phrase"))

            // Reload encrypted session transparently
            val s2 = SessionStore(dir, debounceMs = 0L, encryptFn = enc, decryptFn = dec, encryptionEnabledProvider = { true })
            assertEquals("top-secret-phrase", s2.get(created.id)?.messages?.single()?.content)

            // Fail-closed when decryption fails: preserve ciphertext on disk!
            allowDecrypt = false
            val s3 = SessionStore(dir, debounceMs = 0L, encryptFn = enc, decryptFn = dec, encryptionEnabledProvider = { true })
            assertTrue(s3.unreadableEncryptedCount >= 1)
            assertTrue(file.readText(Charsets.UTF_8).startsWith("v1:"))

            // Migrate encrypted -> plaintext cleanly
            allowDecrypt = true
            val (okDec, failDec) = s2.migrateEncryption(false)
            assertTrue(okDec >= 1 && failDec == 0)
            assertTrue(file.readText(Charsets.UTF_8).contains("top-secret-phrase"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun druleActionParserHandlesFlexibleFencesAndObjects() {
        val (c1, a1) = DruleCardCodec.extractActions("好的\n```drule-action\n{\"tool\":\"rename_self\",\"name\":\"Drule\",}\n```")
        assertEquals("好的", c1)
        assertEquals(1, a1.size)
        assertEquals("rename_self", a1.single().tool)
        assertEquals("Drule", a1.single().args["name"])

        val (_, a2) = DruleCardCodec.extractActions("```json\n{\"action\":\"drule_save_memory\",\"args\":{\"title\":\"k\",\"detail\":\"v\"}}\n```")
        assertEquals(1, a2.size)
        assertEquals("save_memory", a2.single().tool)
        assertEquals("v", a2.single().args["detail"])

        val (_, a3) = DruleCardCodec.extractActions("```drule-actions\n[{\"tool\":\"rename_self\",\"new_name\":\"奶龙\"}]\n```")
        assertEquals(1, a3.size)
        assertEquals("奶龙", a3.single().args["new_name"])
    }

    @Test
    fun detectUnverifiedMutationCatchesHallucinatedClaims() {
        val warnRename = com.dra.app.vm.detectUnverifiedDruleMutation(
            userText = "你以后叫Drule",
            assistantText = "好，奶蛙。以后我叫 Drule。",
            executedTools = emptySet(),
            zh = true
        )
        assertNotNull(warnRename)

        val okRename = com.dra.app.vm.detectUnverifiedDruleMutation(
            userText = "你以后叫Drule",
            assistantText = "好，奶蛙。以后我叫 Drule。",
            executedTools = setOf("drule_rename_self"),
            zh = true
        )
        assertNull(okRename)

        val okHonest = com.dra.app.vm.detectUnverifiedDruleMutation(
            userText = "你以后叫Drule",
            assistantText = "抱歉，我暂时无法修改名称。",
            executedTools = emptySet(),
            zh = true
        )
        assertNull(okHonest)

        assertNotNull(com.dra.app.vm.detectUnverifiedDruleMutation("记住我喜欢美式", "记住啦，已存进记忆。", emptySet(), true))
        assertNull(com.dra.app.vm.detectUnverifiedDruleMutation("记住我喜欢美式", "记住啦，已存进记忆。", setOf("save_memory"), true))
        assertNotNull(com.dra.app.vm.detectUnverifiedDruleMutation("每天早上8点提醒我喝水", "已创建提醒，每天 08:00。", emptySet(), true))
        assertNotNull(com.dra.app.vm.detectUnverifiedDruleMutation("帮我盯防 Drawork 新版本", "已添加盯防。", emptySet(), true))
        assertNotNull(com.dra.app.vm.detectUnverifiedDruleMutation("转发到群聊", "已转发到群里。", emptySet(), true))
    }
}
