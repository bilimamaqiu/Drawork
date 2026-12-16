package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class OfficialBackendsAndFullAccessTest {

    @Test
    fun fullAccess_neverBlocksOwnWorkshopOrExternalPaths() {
        val ownWs = File("/data/user/0/com.dra.app.open/files/workshop")

        // Bug #1 fix: Own workspace inside /data/user/0/com.dra.app.open/files/workshop MUST NEVER trigger private keystore block
        val wsWriteInGuarded = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.WORKSPACE_WRITE,
            toolName = "shell",
            act = AccessTier.ACT_SHELL,
            args = mapOf("command" to "ls -la /data/user/0/com.dra.app.open/files/workshop/out.txt"),
            workspaceRoot = ownWs
        )
        assertTrue("Own workshop must be allowed: ${wsWriteInGuarded.reasonEn}", wsWriteInGuarded.allowed)

        // Bug #1 fix: FULL_ACCESS passes /sdcard, shell, python, computer_control, etc. with ZERO block
        val fullSdcard = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.FULL_ACCESS,
            toolName = "write_file",
            act = AccessTier.ACT_FS_WRITE,
            args = mapOf("path" to "/sdcard/Download/report.xlsx"),
            workspaceRoot = ownWs
        )
        assertTrue("FULL_ACCESS must allow /sdcard writes", fullSdcard.allowed)

        val fullShell = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.FULL_ACCESS,
            toolName = "shell",
            act = AccessTier.ACT_SHELL,
            args = mapOf("command" to "ls -la /sdcard/Download && echo ok"),
            workspaceRoot = ownWs
        )
        assertTrue("FULL_ACCESS must allow external shell paths", fullShell.allowed)

        // Shell sandbox helper allows own workspace & /sdcard in fullAccess while protecting keystores
        assertNull(EngineRuntimes.checkShellSandbox("python3 /data/user/0/com.dra.app.open/files/workshop/run.py", fullAccess = false, workspaceRoot = ownWs))
        assertNull(EngineRuntimes.checkShellSandbox("ls /sdcard/Download", fullAccess = true, workspaceRoot = ownWs))
        assertNotNull(EngineRuntimes.checkShellSandbox("cat /data/user/0/com.dra.app.open/shared_prefs/dra_byok.xml", fullAccess = true, workspaceRoot = ownWs))

        // Keystore files remain protected from accidental deletion or leaking even in FULL_ACCESS
        val rmKeystore = SandboxPolicy.evaluateToolCall(
            mode = SandboxMode.FULL_ACCESS,
            toolName = "delete_file",
            act = AccessTier.ACT_FS_WRITE,
            args = mapOf("path" to "/data/user/0/com.dra.app.open/shared_prefs/dra_byok.xml"),
            workspaceRoot = ownWs
        )
        assertFalse("Keystore protection must hold even in FULL_ACCESS", rmKeystore.allowed)

        // PhoneControlGuard respects fullAccess = true
        assertNull(PhoneControlGuard.checkAllowed("com.android.settings", "click", fullAccess = true))
        assertNotNull(PhoneControlGuard.checkAllowed("com.android.settings", "click", fullAccess = false))
    }

    @Test
    fun officialBackendEngine_parsesCodexDeviceAuthModelsAndJsonlStream() {
        // 1. Device-code parser (including ANSI escape noise)
        val rawDeviceOut = "\u001B[32mOpen this URL:\u001B[0m https://auth.openai.com/codex/device\nEnter code: \u001B[1mZXCV-9876\u001B[0m\n"
        val parsedAuth = OfficialBackendEngine.parseCodexDeviceAuth(rawDeviceOut)
        assertNotNull(parsedAuth)
        assertEquals("https://auth.openai.com/codex/device", parsedAuth!!.first)
        assertEquals("ZXCV-9876", parsedAuth.second)

        // 2. Account models_cache.json parser
        val cacheJson = """
            {
              "models": [
                {"slug": "gpt-5.4", "display_name": "GPT-5.4", "context_window": 400000, "visibility": "list", "supported_reasoning_levels": [{"effort":"high"}]},
                {"slug": "gpt-5.3-codex", "display_name": "GPT-5.3 Codex", "context_window": 256000, "visibility": "list"},
                {"slug": "internal-hidden", "display_name": "Hidden", "visibility": "hide"}
              ]
            }
        """.trimIndent()
        val models = OfficialBackendEngine.parseCodexModelsCache(cacheJson)
        assertEquals(2, models.size)
        assertEquals("gpt-5.4", models[0].id)
        assertEquals(400000, models[0].contextWindow)
        assertEquals("gpt-5.3-codex", models[1].id)

        // 3. Codex exec --json JSONL stream parser
        val textSb = StringBuilder()
        val rsnSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        val sidBox = OfficialBackendEngine.AtomicStringBox()
        val lines = listOf(
            """{"type":"thread.started","thread_id":"thr_abc123"}""",
            """{"type":"item.started","item":{"id":"cmd_1","type":"command_execution","command":"ls -la"}}""",
            """{"type":"item.completed","item":{"id":"cmd_1","type":"command_execution","command":"ls -la","exit_code":0,"aggregated_output":"ok.txt"}}""",
            """{"type":"item.completed","item":{"id":"fc_1","type":"file_change","changes":[{"path":"report.md"}]}}""",
            """{"type":"item.completed","item":{"id":"rs_1","type":"reasoning","text":"Checking workspace files."}}""",
            """{"type":"item.completed","item":{"id":"msg_1","type":"agent_message","text":"Created report.md successfully."}}"""
        )
        lines.forEach { ln ->
            OfficialBackendEngine.parseCodexJsonlStreamLine(ln, textSb, rsnSb, steps, "turn_x", sidBox)
        }
        assertEquals("thr_abc123", sidBox.value)
        assertTrue(textSb.toString().contains("Created report.md successfully."))
        assertTrue(rsnSb.toString().contains("Checking workspace files."))
        assertEquals(2, steps.size)
        assertTrue(steps.all { it.done && it.ok })
    }

    @Test
    fun officialBackendEngine_extractsTarGzMemberAndValidatesShizukuPaths() {
        val dir = Files.createTempDirectory("dra_tar_test").toFile()
        try {
            val tgz = File(dir, "sample.tar.gz")
            val payload = "ELF_CODEX_MOCK_BINARY_PAYLOAD_12345".toByteArray()
            writeSingleEntryTarGz(tgz, "package/vendor/aarch64-unknown-linux-musl/bin/codex", payload)

            val outBin = File(dir, "extracted_codex")
            val hit = OfficialBackendEngine.extractTarGzMembers(
                tgz,
                mapOf("vendor/aarch64-unknown-linux-musl/bin/codex" to outBin)
            )
            assertEquals(1, hit.size)
            assertTrue(outBin.isFile)
            assertArrayEquals(payload, outBin.readBytes())

            // Shizuku backend executable allowlist validation
            assertTrue(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/drawork_backends/codex/bin/codex"))
            assertTrue(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/drawork_backends/agy/bin/agy"))
            assertTrue(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/drawork_backends/claude/bin/claude"))
            assertTrue(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/codex_test"))
            assertFalse(PhoneUseUserService.isBackendExecutableAllowed("/data/local/tmp/drawork_backends/../bin/sh"))
            assertFalse(PhoneUseUserService.isBackendExecutableAllowed("/sdcard/evil.sh"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun antigravityClaudeWirelessAdbAndIntentHubWork() {
        // 1. OfficialBackendId 5-brand coverage
        assertEquals(OfficialBackendId.ANTIGRAVITY, OfficialBackendId.fromWireId("agy"))
        assertEquals(OfficialBackendId.CLAUDE_CODE, OfficialBackendId.fromWireId("claude"))
        assertTrue(OfficialBackendId.entries.all { it.implemented })

        // 2. Antigravity login --no-browser URL & models output parsing
        val authOut = "\u001B[36mVisit URL:\u001B[0m https://accounts.google.com/o/oauth2/v2/auth?client_id=abc&scope=openid\n"
        assertTrue(OfficialBackendEngine.parseAntigravityAuthUrl(authOut).startsWith("https://accounts.google.com/"))
        val agyModels = OfficialBackendEngine.parseAntigravityModelsOutput(
            "Available models:\n  - gemini-4-neon  (Reasoning)\n  - gemini-4-carbon\n  - orchestrator\n"
        )
        assertEquals(3, agyModels.size)

        // 3. Unified stream-json NDJSON parser (Antigravity + Claude Code)
        val txt = StringBuilder()
        val rsn = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        listOf(
            """{"type":"assistant","message":{"content":[{"type":"thinking","thinking":"Inspecting workspace."},{"type":"tool_use","id":"tu1","name":"read_file","input":{"path":"a.txt"}},{"type":"text","text":"File ready."}]}}""",
            """{"type":"result","is_error":false,"result":"File ready."}"""
        ).forEach { ln ->
            OfficialBackendEngine.parseUnifiedStreamJsonLine(ln, txt, rsn, steps, "turn_z", "agy")
        }
        assertTrue(txt.toString().contains("File ready."))
        assertTrue(rsn.toString().contains("Inspecting workspace."))
        assertEquals(1, steps.size)
        assertTrue(steps.first().done && steps.first().ok)

        // 4. Wireless ADB packet builder & IntentActionHub catalog
        val pkt = WirelessAdbEngine.buildPacket(0x4e584e43, 1, 262144, "host::\u0000".toByteArray())
        assertEquals(31, pkt.size)
        assertTrue(IntentActionHub.CATALOG.size >= 40)
    }

    private fun writeSingleEntryTarGz(destTgz: File, entryName: String, data: ByteArray) {
        GZIPOutputStream(BufferedOutputStream(FileOutputStream(destTgz))).use { gz ->
            val hdr = ByteArray(512)
            val nameBytes = entryName.toByteArray(Charsets.UTF_8)
            System.arraycopy(nameBytes, 0, hdr, 0, minOf(nameBytes.size, 100))
            // mode "0000755\0"
            "0000755\u0000".toByteArray().copyInto(hdr, 100)
            // size in 12-byte octal
            val sizeStr = "%011o\u0000".format(data.size)
            sizeStr.toByteArray().copyInto(hdr, 124)
            // typeflag '0'
            hdr[156] = '0'.code.toByte()
            gz.write(hdr)
            gz.write(data)
            val pad = (512 - (data.size % 512)) % 512
            if (pad > 0) gz.write(ByteArray(pad))
            gz.write(ByteArray(1024)) // EOF blocks
        }
    }
}
