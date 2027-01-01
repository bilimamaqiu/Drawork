package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class V110GroupChatAndDruleTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun groupLedgerKeepsSharedSeqAndNeverAdvancesOnFailure() {
        var gs = GroupChatState(
            mode = GroupMode.PARALLEL,
            writerBackendId = "codex",
            members = listOf(
                GroupMemberSlot("codex", "gpt-6-luna", GroupMemberRole.WRITER, lastDeliveredSeq = 0, warmState = GroupWarmState.READY),
                GroupMemberSlot("dsh", "deepseek-flash", GroupMemberRole.REVIEWER, lastDeliveredSeq = 0, warmState = GroupWarmState.READY),
                GroupMemberSlot("agy", "gemini", GroupMemberRole.REVIEWER, lastDeliveredSeq = 0, warmState = GroupWarmState.SLEEPING)
            )
        )
        val (s1, u1) = GroupContextSynchronizer.appendEntry(gs, "user", "我", "请检查路径穿越风险")
        gs = s1
        assertEquals(1, u1.seq)

        val (s2, c1) = GroupContextSynchronizer.appendEntry(gs, "codex", "OpenAI Codex", "建议解码后再 sanitize", snapshotSeq = 1)
        gs = GroupContextSynchronizer.recordTurnOutcome(s2, "codex", snapshotSeq = 1, succeeded = true, ttftMs = 410L, genMs = 1000L, completionTokens = 69)
        assertEquals(2, c1.seq)
        assertEquals(1, gs.member("codex")?.lastDeliveredSeq)

        // DSH fails -> lastDeliveredSeq MUST remain 0!
        gs = GroupContextSynchronizer.recordTurnOutcome(gs, "dsh", snapshotSeq = 1, succeeded = false, error = "Timeout")
        assertEquals(0, gs.member("dsh")?.lastDeliveredSeq)
        assertEquals(GroupWarmState.ERROR, gs.member("dsh")?.warmState)

        // Next prompt for DSH (default workspace_write) reflects group access tier
        val promptDsh = GroupContextSynchronizer.buildDeltaPrompt(
            state = gs,
            member = gs.member("dsh")!!,
            currentUserPrompt = "补充边界",
            snapshotSeq = 2,
            groupTitle = "架构评审群"
        )
        assertTrue(promptDsh.contains("[#1 · 我]"))
        assertTrue(promptDsh.contains("[#2 · OpenAI Codex]"))
        assertTrue(promptDsh.contains("Access tier: WORKSPACE_WRITE"))

        // Explicit READ-ONLY override locks member to READ-ONLY
        val gsRo = gs.copy(members = gs.members.map { if (it.backendId == "dsh") it.copy(accessTier = "read_only") else it })
        val promptDshRo = GroupContextSynchronizer.buildDeltaPrompt(gsRo, gsRo.member("dsh")!!, "评审", 2, "架构评审群")
        assertTrue(promptDshRo.contains("Access tier: READ-ONLY"))

        // Codex already delivered #1, receives #2
        val promptCodex = GroupContextSynchronizer.buildDeltaPrompt(
            state = gs,
            member = gs.member("codex")!!,
            currentUserPrompt = "落地补丁",
            snapshotSeq = 2,
            groupTitle = "架构评审群"
        )
        assertTrue(promptCodex.contains("Access tier: WORKSPACE_WRITE"))
        assertTrue(promptCodex.contains("[#2 · OpenAI Codex]"))
        assertFalse(promptCodex.contains("[#1 · 我]")) // already delivered!
    }

    @Test
    fun groupLruSleepPreservesDeliveredWatermarkAndMentionsRespectDruleAuth() {
        val members = listOf(
            GroupMemberSlot("codex", lastDeliveredSeq = 10, warmState = GroupWarmState.READY, lastActiveAt = 100L),
            GroupMemberSlot("dsh", lastDeliveredSeq = 10, warmState = GroupWarmState.READY, lastActiveAt = 300L),
            GroupMemberSlot("agy", lastDeliveredSeq = 8, warmState = GroupWarmState.READY, lastActiveAt = 200L),
            GroupMemberSlot("drule", lastDeliveredSeq = 0, warmState = GroupWarmState.READY, lastActiveAt = 50L)
        )
        val afterLru = GroupContextSynchronizer.applyLruSleep(members, maxActiveWarm = 2, protectedBackendIds = setOf("dsh"))
        assertEquals(GroupWarmState.SLEEPING, afterLru.first { it.backendId == "codex" }.warmState)
        assertEquals(10, afterLru.first { it.backendId == "codex" }.lastDeliveredSeq) // watermark kept!
        assertEquals(GroupWarmState.READY, afterLru.first { it.backendId == "dsh" }.warmState)
        assertEquals(GroupWarmState.READY, afterLru.first { it.backendId == "agy" }.warmState)

        // Drule mention ignored when NOT authorized, included when authorized
        assertTrue(GroupContextSynchronizer.parseMentions("@drule 总结一下", members, druleAuthorized = false).isEmpty())
        assertEquals(listOf("drule"), GroupContextSynchronizer.parseMentions("@drule 总结一下", members, druleAuthorized = true))
        assertEquals(listOf("codex", "dsh", "agy"), GroupContextSynchronizer.parseMentions("@all", members, druleAuthorized = false))
    }

    @Test
    fun druleDiffEngineBudgetGuardAndSentinelHardGate() {
        val w = DruleWatcher(id = "w1", title = "Tokyo Flight", kind = "price", thresholdValue = 100.0)
        // First check records baseline without waking LLM (0 tok!)
        val d0 = DruleDiffEngine.evaluate(w, "Round trip ¥2,820")
        assertFalse(d0.shouldWake)
        assertEquals("baseline_recorded", d0.reason)
        assertEquals(2820.0, d0.extractedNumeric!!, 0.01)

        val wBase = w.copy(lastHash = d0.newHash, lastNumericValue = d0.extractedNumeric)
        // Same text -> 0 tok skip
        val dSame = DruleDiffEngine.evaluate(wBase, "Round trip ¥2,820")
        assertFalse(dSame.shouldWake)
        assertEquals("unchanged_hash", dSame.reason)

        // Small drop below ¥100 threshold -> 0 tok skip
        val dSmall = DruleDiffEngine.evaluate(wBase, "Round trip ¥2,760")
        assertFalse(dSmall.shouldWake)
        assertEquals("delta_below_threshold", dSmall.reason)

        // Real drop ≥ ¥100 -> wake LLM!
        val dDrop = DruleDiffEngine.evaluate(wBase, "Round trip ¥2,480")
        assertTrue(dDrop.shouldWake)
        assertEquals("price_changed", dDrop.reason)
        assertEquals(-340.0, dDrop.deltaNumeric!!, 0.01)

        // Daily wake budget is unlimited per v1.1.1 spec (counter tracks activity, never blocks)
        var cfg = DruleConfig(wakesUsedToday = 0, budgetDayKey = "2026-12-25")
        val day1 = 1798200000000L
        cfg = DruleBudgetGuard.consumeWake(cfg, day1)
        cfg = DruleBudgetGuard.consumeWake(cfg, day1)
        cfg = DruleBudgetGuard.consumeWake(cfg, day1)
        assertTrue(DruleBudgetGuard.canWake(cfg, day1))
        assertEquals(3, cfg.wakesUsedToday)
        assertEquals(0, DruleBudgetGuard.normalized(cfg, day1 + 24L * 3600_000L).wakesUsedToday)

        // Drule actively joins Parallel & Relay modes when authorized
        val gWithDrule = GroupChatState(
            mode = GroupMode.PARALLEL,
            druleBridgeAuthorized = true,
            members = listOf(GroupMemberSlot("codex"), GroupMemberSlot("drule"))
        )
        assertEquals(listOf("codex", "drule"), GroupContextSynchronizer.resolveTargets(gWithDrule, "大家讨论一下"))

        // Notification Inbox helper skips OTP spam, catches urgent items, and classifies cleanly
        assertFalse(DruleInboxHelper.isLikelyUrgent("短信", "您的验证码为 123456，请勿泄露"))
        assertTrue(DruleInboxHelper.isLikelyUrgent("支付宝", "支付成功 88.00 元"))
        assertTrue(DruleInboxHelper.shouldIgnoreNotification("com.dra.app.open", "com.dra.app.open", "t", "b"))
        val card = DruleInboxHelper.buildFallbackSummaryCard(
            listOf(
                DruleNotificationItem("n1", packageName = "com.tencent.mm", appLabel = "微信", title = "张三", text = "下午开会"),
                DruleNotificationItem("n2", packageName = "com.eg.android.AlipayGphone", appLabel = "支付宝", title = "扣款", text = "支付成功 ¥42")
            ),
            zh = true
        )
        assertEquals(2, card.totalCount)
        assertTrue(card.categories.isNotEmpty())

        // Sentinel hard gate blocks mutating/irreversible tools
        assertTrue(DruleSentinelGate.requiresHardGate("delete_file", "old_draft.md"))
        assertTrue(DruleSentinelGate.requiresHardGate("shell", "rm -rf /workspace/tmp"))
        assertFalse(DruleSentinelGate.requiresHardGate("web_search", "weather"))
    }

    @Test
    fun druleCardCodecAndStorePersistTodoAndSentinelState() {
        val raw = """
            早，机票降价了。
            ```drule-cards
            [{"type":"sparkline","id":"sp1","kicker":"08:30","title":"SHA → TYO","currentValue":"¥2,480","deltaLabel":"降 ¥340","points":[2820,2700,2480],"leftCaption":"高 ¥2,820","rightCaption":"低 ¥2,480","primaryLabel":"查看时段"},{"type":"notif_summary","id":"ns1","title":"今日通知","totalCount":2,"categories":[{"name":"消息","count":2,"highlights":["hi"]}]},{"type":"table","id":"tb1","title":"对比","headers":["方案","得分"],"rows":[["A","9"],["B","8"]]}]
            ```
        """.trimIndent()
        val (lead, cards) = DruleCardCodec.extractFromAssistantText(raw)
        assertEquals("早，机票降价了。", lead)
        assertEquals(3, cards.size)
        assertTrue(cards[0] is DruleCard.SparklineCard)
        assertTrue(cards[1] is DruleCard.NotifSummaryCard)
        assertTrue(cards[2] is DruleCard.DataTableCard)

        // Malformed JSON never throws
        val (_, badCards) = DruleCardCodec.extractFromAssistantText("hi\n```drule-cards\n{broken\n```")
        assertTrue(badCards.isEmpty())

        // Streaming partial fence stripper hides raw JSON tokens mid-stream
        val midStream = "你好，已查到变化。\n```drule-cards\n[{\"type\":\"spark"
        assertEquals("你好，已查到变化。", DruleCardCodec.stripPartialCardFence(midStream))

        // Persistence round-trip via DruleStore
        val f = File(tmp.root, "drule/state.json")
        val store = DruleStore(f)
        val sent = DruleSentinelGate.freezeAction("清理", "delete_file", "old.md")
        store.update {
            it.copy(
                config = it.config.copy(launchHome = "drule"),
                feed = listOf(
                    DruleFeedItem(
                        id = "f1",
                        leadText = "hi",
                        cards = listOf(
                            DruleCard.TodoListCard("tc1", "Todo", listOf(DruleTodoItem("i1", "Check", false))),
                            sent
                        )
                    )
                )
            )
        }
        store.toggleTodo("f1", "tc1", "i1")
        store.resolveSentinel(sent.id, allowOnce = false)

        val reloaded = DruleStore(f).snapshot()
        assertEquals("drule", reloaded.config.launchHome)
        val todoCard = reloaded.feed.first().cards.filterIsInstance<DruleCard.TodoListCard>().first()
        assertTrue(todoCard.items.first().done)
        val sCard = reloaded.feed.first().cards.filterIsInstance<DruleCard.SentinelGateCard>().first()
        assertEquals("denied", sCard.status)
    }

    @Test
    fun groupChatStateRoundTripsThroughJsonMap() {
        val seeded = GroupContextSynchronizer.seedFromLegacyMessages(
            existingMessages = listOf("user" to "你好", "codex" to "我是 Codex"),
            memberIds = listOf("codex", "dsh"),
            writerId = "codex",
            modelLookup = { "m_$it" }
        )
        val map = GroupContextSynchronizer.toMap(seeded)
        val back = GroupContextSynchronizer.fromMap(map)
        assertNotNull(back)
        assertEquals(2, back!!.ledger.size)
        assertEquals(3, back.nextSeq)
        assertEquals("codex", back.activeWriterId())
        assertEquals(0, back.member("codex")?.lastDeliveredSeq) // must replay seeded history!
    }

    @Test
    fun druleSchedulePlannerHonestIntroAndPersistence() {
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 27, 7, 15, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val baseCfg = DruleConfig(morningBriefHour = 8, morningBriefMinute = 30, eveningReviewEnabled = true, eveningReviewHour = 21, eveningReviewMinute = 0, heartbeatEnabled = false)
        // Before 08:30 -> not due yet; next alarm points to today 08:30
        assertNull(DruleSchedulePlanner.dueBriefSlot(baseCfg, cal.timeInMillis))
        val nextAm = DruleSchedulePlanner.nextAlarmAtMs(baseCfg, nowMs = cal.timeInMillis)
        assertTrue(nextAm > cal.timeInMillis)
        val nextCal = java.util.Calendar.getInstance().apply { timeInMillis = nextAm }
        assertEquals(8, nextCal.get(java.util.Calendar.HOUR_OF_DAY))
        assertEquals(30, nextCal.get(java.util.Calendar.MINUTE))

        // At 09:00 -> morning brief due (graceful catch-up)
        cal.set(java.util.Calendar.HOUR_OF_DAY, 9)
        val slot = DruleSchedulePlanner.dueBriefSlot(baseCfg, cal.timeInMillis)
        assertNotNull(slot)
        assertEquals("morning", slot!!.first)

        // Deduped after sent today
        val afterSent = baseCfg.copy(lastBriefSlotKey = slot.second)
        assertNull(DruleSchedulePlanner.dueBriefSlot(afterSent, cal.timeInMillis))

        // At 21:05 -> evening recap due
        cal.set(java.util.Calendar.HOUR_OF_DAY, 21)
        cal.set(java.util.Calendar.MINUTE, 5)
        val evSlot = DruleSchedulePlanner.dueBriefSlot(afterSent, cal.timeInMillis)
        assertNotNull(evSlot)
        assertEquals("evening", evSlot!!.first)

        // Disabled schedule never fires
        assertNull(DruleSchedulePlanner.dueBriefSlot(baseCfg.copy(sourceScheduleEnabled = false), cal.timeInMillis))

        // Honest intro & brief contain ZERO fabricated flight/price strings
        val introZh = DruleSchedulePlanner.buildHonestIntroText(zh = true, morningHm = "08:30")
        assertTrue(introZh.contains("Drule"))
        assertTrue(introZh.contains("08:30"))
        assertTrue(introZh.contains("0 Token"))
        assertFalse(introZh.contains("东京"))
        assertFalse(introZh.contains("¥"))

        val briefZh = DruleSchedulePlanner.buildLocalBriefSummary(DruleState(), "morning", calendarEventCount = 0, zh = true)
        assertTrue(briefZh.contains("0"))
        assertFalse(briefZh.contains("东京"))

        // Schedule fields round-trip in DruleStore
        val f = File(tmp.root, "drule_sched/state.json")
        val s = DruleStore(f)
        s.update {
            it.copy(
                config = it.config.copy(
                    morningBriefHour = 9,
                    morningBriefMinute = 30,
                    eveningReviewEnabled = true,
                    lastPatrolAt = 123456L,
                    lastBriefSlotKey = "2026-12-27:morning",
                    introShown = true
                )
            )
        }
        val reloaded = DruleStore(f).snapshot().config
        assertEquals(9, reloaded.morningBriefHour)
        assertEquals(30, reloaded.morningBriefMinute)
        assertTrue(reloaded.eveningReviewEnabled)
        assertEquals(123456L, reloaded.lastPatrolAt)
        assertEquals("2026-12-27:morning", reloaded.lastBriefSlotKey)
        assertTrue(reloaded.introShown)
    }

    @Test
    fun druleActionsRoutinesActivitiesAndLargeGroupHtmlRoundTrip() {
        // 1. Action codec parses tool calls and strips partial fence while streaming
        val actRaw = "我先抓通知并改名。\n```drule-actions\n[{\"tool\":\"rename_self\",\"name\":\"麻麻球\"},{\"tool\":\"read_notifications\",\"limit\":20}]\n```"
        val (clean, calls) = DruleCardCodec.extractActions(actRaw)
        assertEquals("我先抓通知并改名。", clean)
        assertEquals(2, calls.size)
        assertEquals("rename_self", calls[0].tool)
        assertEquals("麻麻球", calls[0].args["name"])
        assertEquals("read_notifications", calls[1].tool)
        assertEquals("执行中", DruleCardCodec.stripPartialCardFence("执行中\n```drule-actions\n[{\"tool\":\"web"))

        // 2. Custom routine scheduling & persistence + activities & custom persona
        val rt = DruleRoutine(id = "rt1", title = "查看项目状态", prompt = "Check stars", hour = 23, minute = 0)
        val cal = java.util.Calendar.getInstance().apply {
            set(2026, java.util.Calendar.DECEMBER, 27, 23, 5, 0)
        }
        assertTrue(DruleSchedulePlanner.isRoutineDue(rt, cal.timeInMillis))
        assertFalse(DruleSchedulePlanner.isRoutineDue(rt.copy(lastRunDayKey = DruleBudgetGuard.todayKey(cal.timeInMillis)), cal.timeInMillis))

        val f = File(tmp.root, "drule_v12/state.json")
        val s = DruleStore(f)
        s.update {
            it.copy(
                config = it.config.copy(assistantName = "麻麻球", avatarPath = "/tmp/av.jpg", customPersona = "干练", sandboxMode = "full_access"),
                routines = listOf(rt),
                activities = listOf(DruleActivityEntry("a1", title = "抓取通知", summary = "新增 5 条", status = "done", iconKind = "notif"))
            )
        }
        val back = DruleStore(f).snapshot()
        assertEquals("麻麻球", back.config.assistantName)
        assertEquals("/tmp/av.jpg", back.config.avatarPath)
        assertEquals("full_access", back.config.sandboxMode)
        assertEquals(1, back.routines.size)
        assertEquals("查看项目状态", back.routines[0].title)
        assertEquals(1, back.activities.size)

        // 3. Large >20KB HTML group entry survives persistence without truncation
        val bigHtml = "<html>" + "<div>pelican</div>".repeat(1600) + "</html>"
        var gs = GroupChatState(members = listOf(GroupMemberSlot("agy", modelId = "gemini-helium")))
        gs = GroupContextSynchronizer.appendEntry(gs, "agy", "Antigravity", bigHtml).first
        val gBack = GroupContextSynchronizer.fromMap(GroupContextSynchronizer.toMap(gs))!!
        assertEquals(bigHtml.length, gBack.ledger.first().content.length)
        assertTrue(gBack.ledger.first().content.endsWith("</html>"))
    }

    @Test
    fun v13ZeroLeakCardsCustomViewDoodlesQuotasAndSentinelRoundTrip() {
        // 1. Unclosed drule-cards fence (e.g. from truncated reply) NEVER leaks raw JSON
        val leaked = "关键改动已完成。\n```drule-cards\n[\n{\"type\":\"notif_summary\",\"title\":\"通知重分类\",\"total\":36,\"kept\":3,\"dropped\":3,\"sources\":[{\"name\":\"微信\",\"count\":33,\"state\":\"保留\"}]"
        val (stripped, _) = DruleCardCodec.extractFromAssistantText(leaked)
        assertEquals("关键改动已完成。", stripped)
        assertFalse(stripped.contains("drule-cards"))
        assertFalse(stripped.contains("notif_summary"))

        // 2. Alias schema parsing for notif_summary (`total`, `kept`, `dropped`, `sources`, `state`)
        val aliasRaw = "总结：\n```drule-cards\n[{\"type\":\"notif_summary\",\"title\":\"通知重分类\",\"total\":36,\"kept\":3,\"dropped\":3,\"sources\":[{\"name\":\"微信\",\"count\":33,\"state\":\"保留\"}]}]\n```"
        val (cleanLead, cards) = DruleCardCodec.extractFromAssistantText(aliasRaw)
        assertEquals("总结：", cleanLead)
        val ns = cards.filterIsInstance<DruleCard.NotifSummaryCard>().firstOrNull()
        assertNotNull(ns)
        assertEquals(36, ns!!.totalCount)
        assertEquals(1, ns.categories.size)
        assertEquals("微信", ns.categories[0].name)

        // 3. Free-form custom view + mood tag + AI doodle sketch extraction
        val viewRaw = "<!-- drule-mood: happy -->\n看看这张图：\n```drule-view svg\n<!-- title: 心情图 -->\n<!-- height: 180 -->\n<svg viewBox='0 0 10 10'><circle cx='5' cy='5' r='4'/></svg>\n```\n```drule-doodle\n<svg data-mood=\"happy\" data-caption=\"开心\" viewBox='0 0 20 20'><circle cx='10' cy='10' r='6'/></svg>\n```"
        assertEquals("happy", DruleCardCodec.extractMood(viewRaw))
        val doodles = DruleCardCodec.extractDoodleSketches(viewRaw)
        assertEquals(1, doodles.size)
        assertEquals("开心", doodles[0].caption)
        val (vLead, vCards) = DruleCardCodec.extractFromAssistantText(viewRaw)
        assertEquals("看看这张图：", vLead)
        val cv = vCards.filterIsInstance<DruleCard.CustomViewCard>().firstOrNull()
        assertNotNull(cv)
        assertEquals("svg", cv!!.kind)
        assertEquals("心情图", cv.title)
        assertEquals(180, cv.heightDp)

        // 4. Codex 5h/7d rateLimits & agy usage JSON/text parsers
        val now = 1_800_000_000_000L
        val codexMap = mapOf(
            "rateLimits" to mapOf(
                "planType" to "plus",
                "primary" to mapOf("usedPercent" to 18, "windowDurationMins" to 300, "resetsAt" to (now / 1000L) + 7200L),
                "secondary" to mapOf("usedPercent" to 36, "windowDurationMins" to 10080, "resetsAt" to (now / 1000L) + 345600L)
            )
        )
        val cSnap = OfficialBackendModels.parseCodexRateLimitsMap(codexMap, now)
        assertNotNull(cSnap)
        assertEquals("Plus", cSnap!!.plan)
        assertEquals(82, cSnap.fiveHourLeftPct)
        assertEquals(64, cSnap.weeklyLeftPct)
        assertTrue(cSnap.fiveHourResetText.contains("h"))

        val agyJson = """{"plan":"Pro","buckets":[{"name":"gemini-5h","remainingFraction":0.74,"resetAt":${(now / 1000L) + 5400L}},{"name":"weekly","usedPercent":25}]}"""
        val aSnap = OfficialBackendModels.parseAgyUsageOutput(agyJson, now)
        assertNotNull(aSnap)
        assertEquals("Pro", aSnap!!.plan)
        assertEquals(74, aSnap.fiveHourLeftPct)
        assertEquals(75, aSnap.weeklyLeftPct)

        // 5. Widened agy login status parser accepts new formats, still rejects negative/error lines
        assertTrue(OfficialBackendAuth.isAgyLoginStatusSignedIn(0, "Active account: dev@example.com"))
        assertTrue(OfficialBackendAuth.isAgyLoginStatusSignedIn(0, """{"signedIn":true,"account":"dev@example.com"}"""))
        assertFalse(OfficialBackendAuth.isAgyLoginStatusSignedIn(0, "Not signed in (hint: user@example.com)"))
        assertFalse(OfficialBackendAuth.isAgyLoginStatusSignedIn(0, "Error contacting user@example.com"))

        // 6. Sentinel actionTool/actionArgsJson/resultNote round-trip in DruleStore
        val f = File(tmp.root, "drule_v13/state.json")
        val st = DruleStore(f)
        val sent = DruleSentinelGate.freezeAction("删文件", "delete_workspace_file", "temp.txt", "delete_workspace_file", "{\"path\":\"temp.txt\"}")
        st.update { it.copy(feed = listOf(DruleFeedItem("ff1", leadText = "paused", cards = listOf(sent))), doodles = doodles) }
        val (resCard, _) = st.resolveSentinel(sent.id, true, "已删除")
        assertNotNull(resCard)
        assertEquals("delete_workspace_file", resCard!!.actionTool)
        assertEquals("{\"path\":\"temp.txt\"}", resCard.actionArgsJson)
        val reloaded = DruleStore(f).snapshot()
        assertEquals(1, reloaded.doodles.size)
        val backSent = reloaded.feed.first().cards.filterIsInstance<DruleCard.SentinelGateCard>().first()
        assertEquals("allowed_once", backSent.status)
        assertEquals("已删除", backSent.resultNote)
        assertEquals("delete_workspace_file", backSent.actionTool)
    }
}
