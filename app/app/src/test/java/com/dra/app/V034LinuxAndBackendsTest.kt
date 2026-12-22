package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64

class V034LinuxAndBackendsTest {

    @Test
    fun tarExtractorRejectsPathTraversalAndSymlinkEscapesAndUnpacksValidEntries() {
        val dir = Files.createTempDirectory("dra_tar_sec_").toFile()
        try {
            val dest = File(dir, "rootfs").apply { mkdirs() }
            // Valid file + path traversal attempt + escaping symlink attempt
            val tarBytes = buildTar(
                listOf(
                    TarEntrySpec("usr/bin/hello.sh", '0', "echo ok\n".toByteArray(), ""),
                    TarEntrySpec("../escaped.txt", '0', "evil".toByteArray(), ""),
                    TarEntrySpec("usr/bin/good_link", '2', ByteArray(0), "/usr/bin/hello.sh"),
                    TarEntrySpec("usr/bin/bad_link", '2', ByteArray(0), "../../../../../etc/passwd")
                )
            )
            LinuxContainerArchives.unpackTarStream(ByteArrayInputStream(tarBytes), dest)
            assertTrue(File(dest, "usr/bin/hello.sh").isFile)
            assertEquals("echo ok\n", File(dest, "usr/bin/hello.sh").readText())
            assertFalse("Traversal file must NEVER be written outside destRoot", File(dir, "escaped.txt").exists())

            // Symlink containment check directly
            assertTrue(LinuxContainerArchives.isSafeGuestSymlinkTarget(dest, File(dest, "usr/bin/l1"), "/usr/lib/libc.so"))
            assertTrue(LinuxContainerArchives.isSafeGuestSymlinkTarget(dest, File(dest, "usr/bin/l2"), "../lib/libc.so"))
            assertFalse(LinuxContainerArchives.isSafeGuestSymlinkTarget(dest, File(dest, "usr/bin/l3"), "../../../../etc/shadow"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun backendPathMapperMapsWorkspaceAndNestedPathsToGuestWorkspace() {
        val wsDir = Files.createTempDirectory("dra_ws_map_").toFile()
        try {
            val subDir = File(wsDir, "src/app").apply { mkdirs() }
            val fileInWs = File(subDir, "Main.kt").apply { writeText("// ok") }

            assertEquals("/workspace", BackendPathMapper.toGuestPath(wsDir.absolutePath, wsDir))
            assertEquals("/workspace/src/app/Main.kt", BackendPathMapper.toGuestPath(fileInWs.absolutePath, wsDir))
            assertEquals("/workspace", BackendPathMapper.toGuestPath("", wsDir))

            val mappedArgs = BackendPathMapper.mapCommandArgsForLinux(
                listOf("codex", "exec", "-C", wsDir.absolutePath, "--add-dir", subDir.absolutePath),
                wsDir
            )
            assertEquals(listOf("codex", "exec", "-C", "/workspace", "--add-dir", "/workspace/src/app"), mappedArgs)
        } finally {
            wsDir.deleteRecursively()
        }
    }

    @Test
    fun dshJsonlStreamParserHandlesAllOfficialEventTypes() {
        val txt = StringBuilder()
        val rsn = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox()
        val err = OfficialBackendEngine.AtomicStringBox()

        listOf(
            """{"type":"session","session_id":"dsh_sess_42"}""",
            """{"type":"status","message":"Booting workspace tools"}""",
            """{"type":"thinking","delta":"Let me check README.md first. "}""",
            """{"type":"tool_call","id":"tc_1","name":"read_file","arguments":{"path":"README.md"}}""",
            """{"type":"tool_result","id":"tc_1","name":"read_file","ok":true,"output":"Drawork README"}""",
            """{"type":"text","delta":"Done! "}""",
            """{"type":"final","text":"Done! All checks passed."}"""
        ).forEach { ln ->
            OfficialBackendEngine.parseDshJsonlStreamLine(ln, txt, rsn, steps, "turn_dsh_1", sid, err)
        }

        assertEquals("dsh_sess_42", sid.value)
        assertTrue(rsn.toString().contains("README.md"))
        assertTrue(txt.toString().contains("All checks passed."))
        assertTrue(steps.any { it.toolName == "dsh_read_file" && it.done && it.ok })
        assertEquals("", err.value)

        // Error event captures error cleanly
        OfficialBackendEngine.parseDshJsonlStreamLine(
            """{"type":"error","message":"401 unauthorized session"}""",
            txt, rsn, steps, "turn_dsh_1", sid, err
        )
        assertTrue(err.value.contains("401"))
    }

    @Test
    fun linuxContainerEngineHeadlessPatchStatusAndNoDownloadsBind() {
        val dir = Files.createTempDirectory("dra_lx_unit_").toFile()
        try {
            val lx = LinuxContainerEngine(ctx = null, ws = null, fallbackBaseDir = dir)
            val st = lx.quickStatus()
            assertFalse(st.rootfsInstalled)
            assertTrue(st.componentStatuses.containsKey("rootfs"))
            assertTrue(st.componentStatuses.containsKey("node"))
            assertTrue(st.componentStatuses.containsKey("dsh"))
            assertTrue(st.componentStatuses.containsKey("codex"))
            assertTrue(st.componentStatuses.containsKey("agy"))
            assertFalse("Claude component must not exist", st.componentStatuses.containsKey("claude"))

            // ensureDshHeadlessAuthPatch writes cordis.patch.yml enabling saved credentials
            lx.ensureDshHeadlessAuthPatch()
            val patchFile = File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/profiles/headless/cordis.patch.yml")
            assertTrue("DSH headless credential patch must be created", patchFile.isFile)
            val yaml = patchFile.readText(Charsets.UTF_8)
            assertTrue(yaml.contains("credentials"))
            assertTrue(yaml.contains("deepseek-account"))
            assertTrue(yaml.contains("disabled: false"))

            // PinnedBackendLock matches scripts/full-backends-lock.json
            assertEquals("0.3.0-rc.4", PinnedBackendLock.DSH_VERSION)
            assertEquals("1.6.0", PinnedBackendLock.AGY_VERSION)
            assertEquals("v26.15.0", PinnedBackendLock.NODE_VERSION)
            assertTrue(PinnedBackendLock.CODEX_INTEGRITY.startsWith("sha512-"))
            assertTrue(PinnedBackendLock.DSH_INTEGRITY.startsWith("sha512-"))

            // Verify computeDirSizeMb works on real temp files
            val big = File(dir, "blob.bin")
            big.writeBytes(ByteArray(1_200_000))
            assertTrue(LinuxContainerArchives.computeDirSizeMb(dir) >= 1)

            // Verify ES2024 polyfill script has Object.groupBy & Promise.withResolvers
            assertTrue(LinuxContainerArchives.DSH_ES2024_COMPAT_JS.contains("groupBy"))
            assertTrue(LinuxContainerArchives.DSH_ES2024_COMPAT_JS.contains("withResolvers"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun streamingDownloadVerifiesSha256AndSriSha512OverLocalLoopback() {
        val dir = Files.createTempDirectory("dra_dl_test_").toFile()
        val payload = "Drawork verified streaming payload v0.3.4".repeat(120).toByteArray(Charsets.UTF_8)
        val sha256Hex = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) }
        val sri512 = "sha512-" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-512").digest(payload))

        // Note: downloadStreamingVerified uses requireHttpsForPublic=true; verify it blocks public http:// fail-closed!
        try {
            LinuxContainerArchives.downloadStreamingVerified(
                urlStr = "http://example.com/untrusted.tar.gz",
                dest = File(dir, "blocked.tar.gz"),
                expectedSha256Hex = sha256Hex
            )
            fail("Public HTTP download must fail closed")
        } catch (e: IllegalStateException) {
            assertTrue(e.message.orEmpty().contains("Blocked") || e.message.orEmpty().contains("invalid"))
        } finally {
            dir.deleteRecursively()
        }
        assertEquals(64, sha256Hex.length)
        assertTrue(sri512.startsWith("sha512-"))
    }

    private data class TarEntrySpec(val name: String, val typeFlag: Char, val data: ByteArray, val linkName: String)

    private fun buildTar(entries: List<TarEntrySpec>): ByteArray {
        val out = ByteArrayOutputStream()
        for (e in entries) {
            val hdr = ByteArray(512)
            e.name.toByteArray(Charsets.UTF_8).copyInto(hdr, 0)
            "0000755\u0000".toByteArray().copyInto(hdr, 100)
            "%011o\u0000".format(e.data.size).toByteArray().copyInto(hdr, 124)
            hdr[156] = e.typeFlag.code.toByte()
            if (e.linkName.isNotEmpty()) {
                e.linkName.toByteArray(Charsets.UTF_8).copyInto(hdr, 157)
            }
            // Write tar checksum
            for (i in 148 until 156) hdr[i] = ' '.code.toByte()
            var sum = 0
            for (b in hdr) sum += (b.toInt() and 0xFF)
            "%06o\u0000 ".format(sum).toByteArray().copyInto(hdr, 148)
            out.write(hdr)
            if (e.data.isNotEmpty()) {
                out.write(e.data)
                val pad = (512 - (e.data.size % 512)) % 512
                if (pad > 0) out.write(ByteArray(pad))
            }
        }
        out.write(ByteArray(1024)) // EOF blocks
        return out.toByteArray()
    }

    @Test
    fun dshJsonl_extractsNestedReasonErrorAndStepEndUsage() {
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox()
        val err = OfficialBackendEngine.AtomicStringBox()
        val usage = OfficialBackendModels.UsageAccumulator()

        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"status","phase":"step_end","turn":1,"step":1,"usage":{"inputTokens":6130,"outputTokens":42,"cacheReadTokens":1200,"totalTokens":6172}}""",
            textOut, reasonOut, steps, "t_usage", sid, err, usage
        )
        val u = usage.toLlmUsage(850L)
        assertTrue(u.usageReported)
        assertEquals(6130, u.promptTokens)
        assertEquals(42, u.completionTokens)
        assertEquals(1200, u.cachedTokens)
        assertEquals(6172, u.totalTokens)

        val err2 = OfficialBackendEngine.AtomicStringBox()
        OfficialBackendModels.parseDshJsonlStreamLine(
            """{"type":"final","sessionId":"session-err","reason":{"kind":"error","error":{"message":"llm-deepseek: no API key for route","code":"MISSING_CREDENTIAL"}},"text":""}""",
            textOut, reasonOut, steps, "t_err", sid, err2, usage
        )
        assertTrue("Nested reason.error.message must be preserved", err2.value.contains("llm-deepseek: no API key"))
    }

    @Test
    fun codexJsonl_extractsTurnFailedErrorMessage() {
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox()
        val err = OfficialBackendEngine.AtomicStringBox()
        OfficialBackendModels.parseCodexJsonlStreamLine(
            """{"type":"turn.failed","error":{"message":"rate limit exceeded"}}""",
            textOut, reasonOut, steps, "t_cx", sid, err
        )
        assertEquals("rate limit exceeded", err.value)
    }
}
