package com.dra.app

import com.dra.app.data.local.AgentSpaceStore
import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionStats
import com.dra.app.data.local.SessionStore
import com.dra.app.data.local.TurnFileChange
import com.dra.app.harness.*
import com.dra.app.ui.L
import com.dra.app.ui.kit.isTrustedMiniBrowserBridgeOrigin
import com.dra.app.ui.kit.normalizeMiniBrowserUrlOrLocal
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class V034CoreReliabilityAndSecurityTest {

    @Test
    fun sessionStoreRebuildsFromOrphanSessionFilesWhenIndexMissingOrCorrupt() {
        val dir = Files.createTempDirectory("dra_ss_recover_").toFile()
        try {
            val s1 = SessionStore(dir, debounceMs = 10L)
            val a = s1.create("Alpha Task", mode = "local", workspaceId = "ws_a")
            val b = s1.create("Beta Task", mode = "local", workspaceId = "ws_b")
            s1.update(a.id) { cur ->
                cur.copy(
                    pinned = true,
                    messages = listOf(
                        ChatMessage("u1", "user", "hello alpha"),
                        ChatMessage(
                            id = "a1",
                            role = "assistant",
                            content = "done",
                            reasoning = "plan",
                            fileChanges = listOf(TurnFileChange("notes.md", "create", 2, 0, "+hi")),
                            steps = listOf(ProcessStep("st1", "write_file", "notes.md", "write_file", true, true, turnId = "t1")),
                            checkpointId = "t1"
                        )
                    ),
                    todos = listOf(SessionTodo("td1", "Verify recovery", "done")),
                    stats = SessionStats(promptTokens = 120, completionTokens = 45, totalTokens = 165, turnsCount = 1, lastUsageReported = true)
                )
            }
            s1.flushNow()

            // Case 1: index.json deleted -> must scan s_*.json and rebuild all sessions
            val idxFile = File(dir, "index.json")
            assertTrue(idxFile.isFile)
            assertTrue(idxFile.delete())

            val s2 = SessionStore(dir, debounceMs = 10L)
            val recovered = s2.all()
            assertTrue(recovered.any { it.id == a.id && it.title == "Alpha Task" && it.messages.size == 2 })
            assertTrue(recovered.any { it.id == b.id && it.title == "Beta Task" })
            val recA = s2.get(a.id)!!
            assertEquals(1, recA.messages[1].fileChanges.size)
            assertEquals("t1", recA.messages[1].checkpointId)
            assertEquals(1, recA.todos.size)

            // Case 2: index.json corrupted with invalid JSON -> still recovers from s_*.json
            idxFile.writeText("{not valid json!!!", Charsets.UTF_8)
            val s3 = SessionStore(dir, debounceMs = 10L)
            assertTrue(s3.all().any { it.id == a.id })
            assertTrue(s3.all().any { it.id == b.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionStoreDeleteTombstonePreventsResurrectionAndIdsAreMonotonic() {
        val dir = Files.createTempDirectory("dra_ss_tomb_").toFile()
        try {
            val store = SessionStore(dir, debounceMs = 20L)
            // P2-13: rapid same-ms creates must produce strictly unique IDs
            val created = (1..12).map { store.create("Session $it") }
            assertEquals(12, created.map { it.id }.distinct().size)

            // Fork & update
            val victim = created.first()
            store.update(victim.id) { it.copy(messages = listOf(ChatMessage("m1", "user", "keep me"))) }
            val forked = store.fork(victim.id)
            assertNotNull(forked)
            assertEquals(1, forked!!.messages.size)

            // P1-18: update then immediately delete before debounced flush fires -> must NOT resurrect
            store.update(victim.id) { it.copy(title = "About to be deleted") }
            store.deleteIds(setOf(victim.id))
            store.flushNow()
            Thread.sleep(60L)

            val reloaded = SessionStore(dir, debounceMs = 10L)
            assertNull("Deleted session must never resurrect after flush", reloaded.get(victim.id))
            assertNotNull(reloaded.get(forked.id))

            // Wipe clears all and creates clean welcome session
            reloaded.wipeAll()
            reloaded.flushNow()
            val afterWipe = SessionStore(dir, debounceMs = 10L)
            assertNull(afterWipe.get(forked.id))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun agentSpaceStoreCrudAndPersistenceWork() {
        val dir = Files.createTempDirectory("dra_spaces_").toFile()
        try {
            val store = AgentSpaceStore(dir)
            assertTrue(store.list().isEmpty())

            val sp = store.create(
                title = "Release v0.3.4 Board",
                subtitle = "Track audit fixes",
                kind = "tracker",
                badge = "v0.3.4",
                itemTitles = listOf("Remove Claude", "Hit 60% coverage"),
                linkedSessionId = "s_1"
            )
            assertEquals(2, sp.items.size)
            val firstItemId = sp.items.first().id
            store.toggleItem(sp.id, firstItemId)
            store.addItem(sp.id, "Run ADB smoke tests", meta = "Xiaomi")
            store.bindSession(sp.id, "s_2", "report.html")

            val reloaded = AgentSpaceStore(dir)
            val loaded = reloaded.list().firstOrNull { it.id == sp.id }
            assertNotNull(loaded)
            assertEquals(3, loaded!!.items.size)
            assertTrue(loaded.items.first { it.id == firstItemId }.done)
            assertEquals("s_2", loaded.linkedSessionId)
            assertEquals("report.html", loaded.previewPath)

            reloaded.delete(sp.id)
            assertTrue(AgentSpaceStore(dir).list().isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun turnCheckpointStoreSplitsPreActionAndTurnDirsAndReportsSkippedLargeFiles() {
        val root = Files.createTempDirectory("dra_cp_test_").toFile()
        try {
            val cpDir = File(root, "checkpoints")
            val wsDir = File(root, "ws").apply { mkdirs() }
            val store = TurnCheckpointStore(cpDir)

            // Save 1 normal turn checkpoint + 25 pre-action snapshots: pre_action eviction must NOT evict turn_cp!
            val cp = store.saveFromTrackedChanges(
                turnId = "turn_important_1",
                sessionId = "s1",
                workspaceId = "default",
                tracked = listOf(
                    TrackedFileChange("app.txt", "M", 1, 1, "-old\n+new", "old content", "new content"),
                    TrackedFileChange("created.txt", "A", 1, 0, "+brand new", null, "brand new"),
                    TrackedFileChange("huge.bin", "M", 0, 0, "", "X".repeat(600_000), "Y")
                )
            )
            assertNotNull(cp)
            assertEquals(listOf("huge.bin"), cp!!.skippedLargeFiles)

            File(wsDir, "sample.txt").writeText("hello", Charsets.UTF_8)
            for (i in 1..25) {
                store.savePreActionWorkspaceSnapshot("pre_$i", "s1", "default", wsDir)
            }
            assertTrue("turn_cp must survive pre_action pruning", store.hasActive("turn_important_1"))
            val preCount = File(cpDir, "pre_action").listFiles()?.size ?: 0
            assertTrue("pre_action should be pruned to <=20, got $preCount", preCount <= 20)

            // Apply mutations on disk and test rollback honesty when skippedLargeFiles is non-empty
            val wsMgr = WorkspaceManager(File(root, "ws_root"))
            val activeDir = wsMgr.activeDir()
            File(activeDir, "app.txt").writeText("new content", Charsets.UTF_8)
            File(activeDir, "created.txt").writeText("brand new", Charsets.UTF_8)

            val rbRes = store.rollback("turn_important_1", wsMgr)
            assertTrue("Rollback with >512KB skipped file must report partial failure", rbRes.isFailure)
            assertTrue("Message must name skipped file", rbRes.exceptionOrNull()?.message.orEmpty().contains("huge.bin"))
            assertEquals("old content", File(activeDir, "app.txt").readText(Charsets.UTF_8))
            assertFalse("Newly created file must be removed on rollback", File(activeDir, "created.txt").exists())
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun memoryStoreEnforcesThreeTierIsolationAndFiltersSecrets() {
        val dir = Files.createTempDirectory("dra_mem_iso_").toFile()
        try {
            val mem = MemoryStore(dir)
            mem.saveMemory(
                title = "Language Preference",
                content = "Prefer concise Kotlin code.",
                tags = listOf("pref"),
                pinned = true,
                scope = MemoryItem.SCOPE_GLOBAL
            )
            mem.saveMemory(
                title = "Project Alpha Rules",
                content = "Alpha uses PostgreSQL 16 and port 5432.",
                tags = listOf("project"),
                scope = MemoryItem.SCOPE_PROJECT,
                workspaceId = "ws_alpha"
            )
            mem.saveMemory(
                title = "Project Beta Rules",
                content = "Beta uses SQLite and Jetpack Compose.",
                tags = listOf("project"),
                scope = MemoryItem.SCOPE_PROJECT,
                workspaceId = "ws_beta"
            )
            mem.saveMemory(
                title = "Session 1 Scratch",
                content = "Debugging OAuth callback in session 1.",
                scope = MemoryItem.SCOPE_SESSION,
                workspaceId = "ws_alpha",
                sessionId = "sess_1"
            )

            // Secret redaction on write
            val secretItem = mem.saveMemory(
                title = "API Config",
                content = "Use key sk-1234567890abcdefghijklmnop and ghp_1234567890abcdefghij1234567890abcd",
                scope = MemoryItem.SCOPE_PROJECT,
                workspaceId = "ws_alpha"
            )
            assertFalse(secretItem.content.contains("sk-1234567890"))
            assertFalse(secretItem.content.contains("ghp_1234567890"))
            assertTrue(MemoryStore.containsSensitiveSecret("-----BEGIN RSA PRIVATE KEY-----\nabc"))

            // Project B must NEVER see Project A or Session 1 memories
            val betaVisible = mem.visibleFor(workspaceId = "ws_beta", sessionId = "sess_2")
            assertTrue(betaVisible.any { it.title == "Language Preference" })
            assertTrue(betaVisible.any { it.title == "Project Beta Rules" })
            assertFalse(betaVisible.any { it.title == "Project Alpha Rules" })
            assertFalse(betaVisible.any { it.title == "Session 1 Scratch" })

            // BM25 scoped search respects isolation
            val hitsInBeta = mem.searchBm25("PostgreSQL 5432", limit = 5, workspaceId = "ws_beta", sessionId = "sess_2")
            assertTrue("Project A secret/fact must not appear in Project B BM25 recall", hitsInBeta.none { it.first.workspaceId == "ws_alpha" })

            // Distiller blocks secret-containing user prompts from saving raw secrets
            val distilled = MemoryAutoDistiller.distillTurn(
                memory = mem,
                userText = "记住我喜欢中文输出，顺便这是我的密钥 sk-abcdef1234567890abcdef123456",
                assistantReply = "好的",
                changedFiles = listOf("Main.kt"),
                workspaceName = "Alpha",
                workspaceId = "ws_alpha",
                sessionId = "sess_1"
            )
            assertTrue(distilled >= 0)
            assertTrue(mem.all().none { it.content.contains("sk-abcdef1234567890") })

            // Deleting ws_alpha memories leaves global and ws_beta untouched
            val removed = mem.deleteWorkspaceMemories("ws_alpha")
            assertTrue(removed >= 2)
            assertTrue(mem.all().any { it.scope == MemoryItem.SCOPE_GLOBAL })
            assertTrue(mem.all().any { it.workspaceId == "ws_beta" })
            assertTrue(mem.all().none { it.workspaceId == "ws_alpha" })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun budgetEngineUsageFactDistinguishesReportedEstimatedAndUnknownModels() {
        // Known model with API-reported usage -> REPORTED
        val reported = ModelPricingCatalog.evaluateUsageFact(
            provider = "deepseek",
            backend = "drawork",
            modelId = "deepseek-chat",
            sessionId = "s1",
            workspaceId = "default",
            turnId = "t1",
            usage = LlmUsage(promptTokens = 10_000, completionTokens = 2_000, totalTokens = 12_000, usageReported = true)
        )
        assertEquals(UsageConfidence.REPORTED, reported.confidence)
        assertNotNull(reported.costUsd)
        assertTrue(reported.costUsd!! > 0.0)
        assertFalse(ModelPricingCatalog.formatUsageCostLabel(reported, zh = false).contains("Unknown"))

        // Known model with local token estimate -> ESTIMATED
        val estimated = ModelPricingCatalog.evaluateUsageFact(
            provider = "openai",
            backend = "drawork",
            modelId = "gpt-4o",
            sessionId = "s1",
            workspaceId = "default",
            turnId = "t2",
            usage = LlmUsage(promptTokens = 5_000, completionTokens = 1_000, totalTokens = 6_000, usageReported = false)
        )
        assertEquals(UsageConfidence.ESTIMATED, estimated.confidence)
        assertNotNull(estimated.costUsd)
        assertTrue(ModelPricingCatalog.formatUsageCostLabel(estimated, zh = true).contains("估算"))

        // Unknown / custom model -> UNKNOWN (NEVER fabricates $0.50/$2.00!)
        val unknownRate = ModelPricingCatalog.referenceRateFor("my-private-corp-v9")
        assertFalse(unknownRate.known)
        val unknownFact = ModelPricingCatalog.evaluateUsageFact(
            provider = "custom",
            backend = "drawork",
            modelId = "my-private-corp-v9",
            sessionId = "s1",
            workspaceId = "default",
            turnId = "t3",
            usage = LlmUsage(promptTokens = 100_000, completionTokens = 50_000, totalTokens = 150_000, usageReported = true)
        )
        assertEquals(UsageConfidence.UNKNOWN, unknownFact.confidence)
        assertNull(unknownFact.costUsd)
        assertTrue(ModelPricingCatalog.formatUsageCostLabel(unknownFact, zh = false).contains("unknown", ignoreCase = true))

        // External CLI backend without reported usage -> UNKNOWN (billed by official subscription)
        val cliFact = ModelPricingCatalog.evaluateUsageFact(
            provider = "openai",
            backend = "codex",
            modelId = "gpt-5.4",
            sessionId = "s1",
            workspaceId = "default",
            turnId = "t4",
            usage = LlmUsage(promptTokens = 0, completionTokens = 0, usageReported = false)
        )
        assertEquals(UsageConfidence.UNKNOWN, cliFact.confidence)
        assertNull(cliFact.costUsd)
    }

    @Test
    fun networkPolicyEnforcesHttpsOnPublicHostsAndAllowsScopedLanAndDshLoopback() {
        // Public HTTP fails closed when requireHttpsForPublic=true; public HTTPS succeeds
        assertNull(HarnessCore.safeUrlWithPolicy("http://api.openai.com/v1/models", requireHttpsForPublic = true))
        assertNotNull(HarnessCore.safeUrlWithPolicy("https://api.openai.com/v1/models", requireHttpsForPublic = true))

        // Private LAN HTTP allowed ONLY when allowPrivateLan=true
        assertNull(HarnessCore.safeUrlWithPolicy("http://192.168.1.50:11434/v1/models", allowPrivateLan = false, requireHttpsForPublic = true))
        assertNotNull(HarnessCore.safeUrlWithPolicy("http://192.168.1.50:11434/v1/models", allowPrivateLan = true, requireHttpsForPublic = true))
        assertNotNull(HarnessCore.safeUrlWithPolicy("http://10.0.0.8:1234/v1/chat/completions", allowPrivateLan = true, requireHttpsForPublic = true))
        // Cloud metadata link-local MUST remain blocked even with allowPrivateLan=true
        assertNull(HarnessCore.safeUrlWithPolicy("http://169.254.169.254/latest/meta-data/", allowPrivateLan = true, requireHttpsForPublic = true))

        // DSH controlled loopback port allowlist
        assertNotNull(HarnessCore.safeUrlWithPolicy("http://127.0.0.1:17391/api/models", allowLoopbackPort = 17391, requireHttpsForPublic = true))
        assertNull(HarnessCore.safeUrlWithPolicy("http://127.0.0.1:8080/admin", allowLoopbackPort = 17391, requireHttpsForPublic = true))
    }

    @Test
    fun workspaceMirrorSecretScanAndSparseXlsxAndMiniBrowserSecurityWork() {
        // 1. Public mirror content secret scanner (F-06a)
        val tmpWsRoot = Files.createTempDirectory("dra_ws_mirror_").toFile()
        try {
            val wsMgr = WorkspaceManager(tmpWsRoot)
            assertTrue(wsMgr.containsSensitiveMirrorContent("out.txt", "OPENAI_API_KEY=sk-1234567890abcdefghijklmnop".toByteArray()))
            assertTrue(wsMgr.containsSensitiveMirrorContent("id_rsa", "-----BEGIN OPENSSH PRIVATE KEY-----\nAAAA".toByteArray()))
            assertFalse(wsMgr.containsSensitiveMirrorContent("report.md", "# Quarterly Report\nRevenue grew 18%.".toByteArray()))

            // 2. Wireless ADB shell exit marker parser (P1-5)
            val adb = WirelessAdbEngine(ctx = null)
            val (rc, cleanOut) = adb.parseShellExitMarker("hello world\n__DRA_ADB_RC_99__127\n", "__DRA_ADB_RC_99__", sawClose = true)
            assertEquals(127, rc)
            assertEquals("hello world", cleanOut)
        } finally {
            tmpWsRoot.deleteRecursively()
        }

        // 3. Sparse XLSX column alignment & sheet name resolution
        val xlsxBytes = buildSparseMultiSheetXlsx()
        val rows = EngineFs.parseXlsxRows(xlsxBytes, sheetFilter = "Sales")
        assertEquals(2, rows.size)
        assertEquals(listOf("Item", "", "Amount"), rows[0])
        assertEquals(listOf("Widget", "", "42"), rows[1])

        // 4. MiniBrowser bridge origin allowlist & bare domain auto-HTTPS (U-15 / U-16; file:// blocked for P0 security)
        assertFalse(isTrustedMiniBrowserBridgeOrigin("file:///data/user/0/com.dra.app.open/files/index.html"))
        assertTrue(isTrustedMiniBrowserBridgeOrigin("http://127.0.0.1:17391/?token=abc"))
        assertTrue(isTrustedMiniBrowserBridgeOrigin("https://auth.openai.com/oauth/authorize"))
        assertFalse(isTrustedMiniBrowserBridgeOrigin("https://untrusted-phishing.example.org/page"))

        assertEquals("https://example.com/docs", normalizeMiniBrowserUrlOrLocal("example.com/docs", hasLocalWorkspaceNode = false))
        assertEquals("http://localhost:3000/app", normalizeMiniBrowserUrlOrLocal("localhost:3000/app", hasLocalWorkspaceNode = false))
        assertEquals("about:blank", normalizeMiniBrowserUrlOrLocal("javascript:alert(1)", hasLocalWorkspaceNode = false))
        assertEquals("index.html", normalizeMiniBrowserUrlOrLocal("index.html", hasLocalWorkspaceNode = true))

        // 5. Strings.kt zero-dead-key parity & NO CLAUDE / zero-Claude-preset regression guard
        assertEquals("ZH and EN string key sets must match 1:1", L.allZhKeys(), L.allEnKeys())
        assertFalse("Legacy cloud sign_in key must be deleted", "sign_in" in L.allZhKeys())
        assertFalse("Legacy points_recharge key must be deleted", "points_recharge" in L.allZhKeys())
        assertFalse("Legacy pair_section key must be deleted", "pair_section" in L.allZhKeys())
        assertTrue("License notice must include NO CLAUDE", L.TERMS_TEXT_EN.contains("NO CLAUDE"))
        assertEquals(4, OfficialBackendId.entries.size)
        assertFalse(OfficialBackendId.entries.any { it.wireId == "claude" })
    }

    private fun buildSparseMultiSheetXlsx(): ByteArray {
        val wb = """<?xml version="1.0" encoding="UTF-8"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Overview" sheetId="1" r:id="rId1"/>
    <sheet name="Sales" sheetId="2" r:id="rId2"/>
  </sheets>
</workbook>"""
        val rels = """<?xml version="1.0" encoding="UTF-8"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Target="worksheets/sheet2.xml"/>
</Relationships>"""
        val s1 = """<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Ignore</t></is></c></row></sheetData></worksheet>"""
        val s2 = """<?xml version="1.0" encoding="UTF-8"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>Item</t></is></c><c r="C1" t="inlineStr"><is><t>Amount</t></is></c></row><row r="2"><c r="A2" t="inlineStr"><is><t>Widget</t></is></c><c r="C2"><v>42</v></c></row></sheetData></worksheet>"""
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            for ((k, v) in listOf(
                "xl/workbook.xml" to wb,
                "xl/_rels/workbook.xml.rels" to rels,
                "xl/worksheets/sheet1.xml" to s1,
                "xl/worksheets/sheet2.xml" to s2
            )) {
                z.putNextEntry(ZipEntry(k))
                z.write(v.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
