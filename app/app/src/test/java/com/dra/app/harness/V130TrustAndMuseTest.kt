package com.dra.app.harness

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class V130TrustAndMuseTest {

    @Test
    fun priceRegexHandlesFourDigitAndGroupedPricesAccurately() {
        assertEquals(1234.56, DruleDiffEngine.extractFirstPrice("特惠价 ¥1234.56 起")!!, 0.001)
        assertEquals(12345.0, DruleDiffEngine.extractFirstPrice("售价 ¥12,345.00")!!, 0.001)
        assertEquals(99.9, DruleDiffEngine.extractFirstPrice("CNY 99.9")!!, 0.001)
        assertEquals(2999.0, DruleDiffEngine.extractFirstPrice("$2999")!!, 0.001)
        assertNull(DruleDiffEngine.extractFirstPrice("暂无价格信息"))

        val w = DruleWatcher(id = "w_kw", title = "stock", kind = "web", url = "https://example.com", keyword = "有货")
        val first = DruleDiffEngine.evaluate(w, "目前缺货")
        assertFalse(first.shouldWake)
        assertEquals("baseline_keyword_absent", first.reason)
        assertTrue(first.newHash.isNotBlank())

        val second = DruleDiffEngine.evaluate(w.copy(lastHash = first.newHash), "现已有货啦")
        assertTrue(second.shouldWake)
        assertEquals("content_changed", second.reason)
    }

    @Test
    fun sentinelV2EnforcesHardGateAcrossAllTiersAndRejectsUnknownActions() {
        val hardTools = listOf(
            "delete_workspace_file", "delete_file", "drule_delete_memory",
            "delete_routine", "delete_watcher", "delegate_to_group"
        )
        for (tier in listOf(SandboxMode.READ_ONLY.wireId, SandboxMode.WORKSPACE_WRITE.wireId, SandboxMode.FULL_ACCESS.wireId)) {
            for (t in hardTools) {
                assertTrue("Expected hard gate for $t in $tier", DruleSentinelGate.shouldFreezeForTier(t, tier))
            }
        }
        assertFalse(DruleSentinelGate.shouldFreezeForTier("rename_self", SandboxMode.WORKSPACE_WRITE.wireId))
        assertTrue(DruleSentinelGate.shouldFreezeForTier("rename_self", SandboxMode.READ_ONLY.wireId))
        assertTrue(DruleSentinelGate.isKnownExecutableAction("drule_rename_self"))
        assertFalse(DruleSentinelGate.isKnownExecutableAction("totally_unknown_tool"))
        assertFalse(DruleSentinelGate.isKnownExecutableAction(""))
    }

    @Test
    fun oneShotRoutineNeverRefiresAfterSuccess() {
        val now = 1_760_000_000_000L
        val r = DruleRoutine(
            id = "rt_once",
            title = "once",
            prompt = "ping",
            oneShot = true,
            triggerAtMs = now - 10_000L,
            enabled = true,
            lastRunAt = now - 5_000L
        )
        assertFalse(DruleSchedulePlanner.isRoutineDue(r, now))
        val pending = r.copy(lastRunAt = 0L)
        assertTrue(DruleSchedulePlanner.isRoutineDue(pending, now))
    }

    @Test
    fun extractActionsSupportsJsonFenceAndPrefixNormalizationAndCardLimits() {
        val txt = """
            好的，我这就改名：
            ```json
            [{"tool":"drule_rename_self","name":"小满"}]
            ```
        """.trimIndent()
        val (clean, acts) = DruleCardCodec.extractActions(txt)
        assertFalse(clean.contains("drule_rename_self"))
        assertEquals(1, acts.size)
        assertEquals("rename_self", acts[0].tool)
        assertEquals("小满", acts[0].args["name"])

        val evilCard = DruleCardCodec.fromMap(
            mapOf(
                "type" to "sparkline",
                "id" to "c1",
                "title" to "x",
                "primaryUrl" to "javascript:alert(1)",
                "points" to List(500) { it.toDouble() }
            )
        ) as DruleCard.SparklineCard
        assertEquals("", evilCard.primaryUrl)
        assertEquals(200, evilCard.points.size)
    }

    @Test
    fun druleStoreRedactsExportRecoversBackupAndPersistsReceipts() {
        val tmpDir = Files.createTempDirectory("drule_v130_test").toFile()
        try {
            val stateFile = File(tmpDir, "state.json")
            val store = DruleStore(stateFile)
            store.update { cur ->
                cur.copy(
                    config = cur.config.copy(
                        assistantName = "小满",
                        remoteNodeUrl = "https://user:secretpass@node.example.com",
                        remoteNodeToken = "tok_123456"
                    ),
                    inboxNotifications = listOf(
                        DruleNotificationItem(id = "n1", packageName = "com.msg", appLabel = "Msg", title = "Secret Title", text = "Balance ¥9999.00")
                    ),
                    memories = listOf(
                        DruleMemoryItem(id = "m1", kind = "fact", title = "Code", detail = "Your OTP is 482910 and cost ¥123.45")
                    ),
                    feed = listOf(
                        DruleFeedItem(
                            id = "f1",
                            leadText = "Done",
                            receipts = listOf(
                                DruleActionReceipt(
                                    id = "rc1", tool = "rename_self", target = "小满",
                                    before = "Drule", after = "小满", ok = true, undoKind = "rename",
                                    undoPayloadJson = """{"name":"Drule"}"""
                                )
                            )
                        )
                    )
                )
            }
            val exported = store.exportJson(redactSensitive = true)
            assertFalse(exported.contains("tok_123456"))
            assertFalse(exported.contains("secretpass"))
            assertFalse(exported.contains("Secret Title"))
            assertFalse(exported.contains("482910"))
            assertTrue(exported.contains("[REDACTED]"))

            // Corrupt main file and confirm recovery rewrites healthy main file without clobbering .bak
            stateFile.writeText("{broken json", Charsets.UTF_8)
            val recovered = DruleStore(stateFile)
            assertEquals("小满", recovered.snapshot().config.assistantName)
            assertEquals("小满", recovered.snapshot().feed.first().receipts.first().after)
            assertTrue(stateFile.readText(Charsets.UTF_8).contains("小满"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun inboxHelperFiltersEnglishOtpAllowsUrgentTransportAndUsesWordBoundaries() {
        assertTrue(
            DruleInboxHelper.shouldIgnoreNotification(
                pkg = "com.auth", selfPkg = "com.dra.app.open",
                title = "Login", text = "Your code is 482910", visibility = 1
            )
        )
        assertFalse(
            DruleInboxHelper.shouldIgnoreNotification(
                pkg = "com.airline", selfPkg = "com.dra.app.open",
                title = "航班延误提醒", text = "MU5101 延误 45 分钟", visibility = 1, category = "transport"
            )
        )
        val cloudText = DruleInboxHelper.redactForCloudPrompt("验证码 918273，消费 ¥1234.56，卡号 4111 2222 3333 4444")
        assertFalse(cloudText.contains("918273"))
        assertFalse(cloudText.contains("1234.56"))
        assertFalse(cloudText.contains("4111"))
        assertEquals("其他动态", DruleInboxHelper.classifyFallback("Shop", "Great price today", "discount", zh = true))
    }

    @Test
    fun notificationRangesAreStrictlyDisjoint() {
        for (i in 0 until 500) {
            val evId = DynamicIslandBridge.resolveEventNotificationId("session_$i")
            val druleId = DynamicIslandBridge.resolveEventNotificationId("drule_proactive_$i")
            val sentId = DynamicIslandBridge.resolveSentinelNotificationId("sent_$i")
            assertTrue("Event ID out of range: $evId", evId in 2000..18383)
            assertTrue("Drule proactive ID out of range: $druleId", druleId in 19000..27191)
            assertTrue("Sentinel ID out of range: $sentId", sentId in 30000..46383)
        }
    }

    @Test
    fun groupChatNeverSilentlyAuthorizesDruleAndMatchesCustomName() {
        val seeded = GroupContextSynchronizer.seedFromLegacyMessages(
            existingMessages = listOf("user" to "hi"),
            memberIds = listOf("codex", "drule"),
            writerId = "codex",
            modelLookup = { "m" }
        )
        assertFalse(seeded.druleBridgeAuthorized)
        assertTrue(seeded.members.any { it.backendId == "drule" })

        val authed = seeded.copy(druleBridgeAuthorized = true)
        val targets = GroupContextSynchronizer.resolveTargets(authed, "@小满 帮我看看", druleName = "小满")
        assertEquals(listOf("drule"), targets)
    }

    @Test
    fun networkPolicyMcpTaintAndWarmPoolControlLines() {
        assertNull(HarnessCore.safeUrl("http://8.8.8.8/data"))
        assertNotNull(HarnessCore.safeUrl("https://8.8.8.8/data"))
        assertTrue(HarnessCore.isBlockedHost("nonexistent.invalid.drawork.test"))
        assertEquals(AccessTier.ACT_SYSTEM, ToolsCatalog.find("mcp_call")?.act)
        assertEquals("mcp_call", AccessTier.untrustedSourceTag("mcp_call"))

        val scriptCheck = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.WORKSPACE_WRITE,
            toolName = "run_python",
            act = AccessTier.ACT_SHELL,
            args = mapOf("code" to "open('/shared_' + 'prefs/dra_byok.xml').read()"),
            workspaceRoot = File("/tmp/ws")
        )
        assertFalse(scriptCheck.allowed)

        assertTrue(OfficialBackendWarmPool.isControlLine("""{"jsonrpc":"2.0","id":1,"result":{}}"""))
        assertFalse(OfficialBackendWarmPool.isControlLine("""{"method":"session.stream","params":{"chunkType":"text-delta","text":"hi"}}"""))
    }
}
