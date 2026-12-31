package com.dra.app

import com.dra.app.harness.*
import com.dra.app.ui.L
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files


class AccessTierAndSafetyTest {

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
    fun fullAccessLiabilityTextIncludesUserResponsibility() {
        val zhDesc = L.get("zh", "tier_free_desc")
        val zhModal = L.get("zh", "tier_auto_confirm_desc")
        val zhAck = L.get("zh", "tier_auto_confirm_ack")
        assertTrue(zhDesc.contains("用户本人自行承担"))
        assertTrue(zhDesc.contains("与 Drawork 维护者无关"))
        assertTrue(zhModal.contains("由用户本人自行承担"))
        assertTrue(zhModal.contains("与 Drawork 维护者无关"))
        assertTrue(zhAck.contains("自愿承担"))

        val enDesc = L.get("en", "tier_free_desc")
        val enModal = L.get("en", "tier_auto_confirm_desc")
        assertTrue(enDesc.contains("solely by the user"))
        assertTrue(enDesc.contains("not the responsibility of the Drawork maintainers"))
        assertTrue(enModal.contains("belong solely to you"))
        assertTrue(enModal.contains("not the responsibility of the Drawork maintainers"))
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
    fun v020SecuritySsrfAndWorkspaceBoundaryChecks() {
        // CGNAT 100.64.0.0/10, IPv6 ULA, loopback, and cloud metadata blocked
        assertTrue(HarnessCore.isBlockedHost("100.64.0.1"))
        assertTrue(HarnessCore.isBlockedHost("100.127.255.254"))
        assertTrue(HarnessCore.isBlockedHost("169.254.169.254"))
        assertTrue(HarnessCore.isBlockedHost("127.0.0.1"))
        assertTrue(HarnessCore.isBlockedHost("fc00::1"))
        assertTrue(HarnessCore.isBlockedHost("fd12:3456::1"))
        assertFalse(HarnessCore.isBlockedHost("8.8.8.8"))
        assertFalse(HarnessCore.isBlockedHost("1.1.1.1"))
        // DNS resolution failures fail closed to prevent SSRF bypasses.
        assertTrue(HarnessCore.isBlockedHost("unresolvable.invalid.drawork.test"))

        // safeUrl rejects private/blocked hosts, cleartext public HTTP, and non-http schemes
        assertNull(HarnessCore.safeUrl("http://100.64.1.2/secret"))
        assertNull(HarnessCore.safeUrl("http://8.8.8.8/cleartext"))
        assertNull(HarnessCore.safeUrl("file:///etc/passwd"))
        assertNotNull(HarnessCore.safeUrl("https://8.8.8.8/v1/models"))
    }

    @Test
    fun irreversibleAndUntrustedSourceRiskGuardWorks() {
        // Untrusted input sources
        assertEquals("web_fetch", AccessTier.untrustedSourceTag("web_fetch", mapOf("url" to "https://example.com")))
        assertEquals("video_analyze", AccessTier.untrustedSourceTag("video_analyze", mapOf("url" to "https://b23.tv/x")))
        assertNull(AccessTier.untrustedSourceTag("read_file", mapOf("path" to "src/Main.kt")))
        assertNotNull(AccessTier.untrustedSourceTag("read_file", mapOf("path" to "/sdcard/Download/invoice.pdf")))

        // Read-only screen observation stays SAFE even under taint
        val ro = AccessTier.evaluateRisk(
            toolName = "computer_control",
            act = AccessTier.ACT_SYSTEM,
            args = mapOf("action" to "screen"),
            taintedSource = "web_fetch"
        )
        assertEquals(RiskClass.SAFE, ro.riskClass)
        assertFalse(ro.forceHardConfirmInGuarded)

        // Prompt-injected web page driving shell or phone click triggers taint + hard confirm
        val taintedShell = AccessTier.evaluateRisk(
            toolName = "shell",
            act = AccessTier.ACT_SHELL,
            args = mapOf("cmd" to "ls -la"),
            taintedSource = "web_fetch"
        )
        assertTrue(taintedShell.taintedByUntrustedInput)
        assertTrue(taintedShell.forceHardConfirmInGuarded)

        // Irreversible UI payment & file deletion trigger IRREVERSIBLE + hard confirm
        val uiPay = AccessTier.evaluateRisk(
            toolName = "computer_control",
            act = AccessTier.ACT_SYSTEM,
            args = mapOf("action" to "click", "text" to "确认付款 99元"),
            taintedSource = null
        )
        assertEquals(RiskClass.IRREVERSIBLE, uiPay.riskClass)
        assertTrue(uiPay.forceHardConfirmInGuarded)

        val delFile = AccessTier.evaluateRisk(
            toolName = "delete_file",
            act = AccessTier.ACT_FS_WRITE,
            args = mapOf("path" to "report.xlsx"),
            taintedSource = null
        )
        assertEquals(RiskClass.IRREVERSIBLE, delFile.riskClass)
        assertTrue(delFile.forceHardConfirmInGuarded)
    }

    @Test
    fun preActionCheckpointSnapshotCapturesWorkspaceFiles() {
        val tmpRoot = Files.createTempDirectory("dra_cp_test").toFile()
        try {
            val cpDir = File(tmpRoot, "checkpoints")
            val wsDir = File(tmpRoot, "workspace").apply { mkdirs() }
            File(wsDir, "notes.txt").writeText("important user data v1", Charsets.UTF_8)
            File(wsDir, "sub").mkdirs()
            File(wsDir, "sub/budget.csv").writeText("a,b\n1,2\n", Charsets.UTF_8)

            val store = TurnCheckpointStore(cpDir)
            val saved = store.savePreActionWorkspaceSnapshot("pre_test_1", "s1", "default", wsDir)
            assertNotNull(saved)
            assertTrue(store.hasActive("pre_test_1"))
            val loaded = store.get("pre_test_1")!!
            assertEquals(2, loaded.files.size)
            assertEquals("important user data v1", loaded.files.first { it.path == "notes.txt" }.beforeContent)
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

    @Test
    fun crashDiagnosticsRedactsSecretsAndPaths() {
        val raw = "Error calling https://api.example.com with Authorization: Bearer sk-live-secret1234567890abcdef and ghp_AbCdEfGhIjKlMnOpQrStUvWxYz123456 in /data/user/0/com.dra.app.open/files/secret.json"
        val clean = com.dra.app.data.local.CrashGuard.sanitizeDiagnosticText(raw)
        assertFalse(clean.contains("sk-live-secret1234567890abcdef"))
        assertFalse(clean.contains("ghp_AbCdEfGhIjKlMnOpQrStUvWxYz123456"))
        assertFalse(clean.contains("/data/user/0/com.dra.app.open"))
        assertTrue(clean.contains("[REDACTED"))
        assertTrue(clean.contains("<app-data>"))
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
    fun auditLedgerRecordsRiskAndNotes() {
        val tmpRoot = Files.createTempDirectory("dra_audit_test").toFile()
        try {
            TurnsLedger.open(tmpRoot)
            TurnsLedger.recordGate(
                tool = "computer_control",
                act = AccessTier.ACT_SYSTEM,
                tier = AccessTier.GUARDED,
                asked = true,
                ok = false,
                risk = "irreversible",
                note = "Irreversible UI/app action"
            )
            TurnsLedger.recordCall("s1", "web_fetch", "Fetched URL")
            val entries = TurnsLedger.recentGates(5)
            assertTrue(entries.isNotEmpty())
            val latest = entries.first()
            assertEquals("computer_control", latest.tool)
            assertFalse(latest.ok)
            assertEquals("irreversible", latest.risk)
            assertTrue(latest.note.contains("Irreversible"))
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

}
