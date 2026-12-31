package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class V130TarAndEngineCoverageTest {

    private fun writeTarHeader(out: ByteArrayOutputStream, name: String, size: Long, typeFlag: Char, prefix: String = "") {
        val hdr = ByteArray(512)
        val nBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nBytes, 0, hdr, 0, minOf(nBytes.size, 100))
        val sizeStr = size.toString(8).padStart(11, '0')
        System.arraycopy(sizeStr.toByteArray(Charsets.US_ASCII), 0, hdr, 124, 11)
        hdr[156] = typeFlag.code.toByte()
        if (prefix.isNotBlank()) {
            val pBytes = prefix.toByteArray(Charsets.UTF_8)
            System.arraycopy(pBytes, 0, hdr, 345, minOf(pBytes.size, 155))
        }
        out.write(hdr)
    }

    private fun writeTarPayload(out: ByteArrayOutputStream, data: ByteArray) {
        out.write(data)
        val pad = ((512 - (data.size % 512)) % 512)
        if (pad > 0) out.write(ByteArray(pad))
    }

    @Test
    fun extractTarGzMembersHandlesGnuLongNamePaxPrefixAndSkip() {
        val dir = Files.createTempDirectory("dra_tar_cov_").toFile()
        try {
            val tar = ByteArrayOutputStream()
            // 1. GNU long name ('L') entry
            val longPath = "pkg/very/long/path/bin/tool-alpha".toByteArray(Charsets.UTF_8)
            writeTarHeader(tar, "././@LongLink", longPath.size.toLong(), 'L')
            writeTarPayload(tar, longPath)
            val alphaBytes = "alpha-bin".toByteArray(Charsets.UTF_8)
            writeTarHeader(tar, "truncated", alphaBytes.size.toLong(), '0')
            writeTarPayload(tar, alphaBytes)

            // 2. PAX extended header ('x') entry
            val paxTarget = "pkg/pax/sub/bin/tool-beta"
            val bodyKv = "path=$paxTarget\n"
            val totalLen = bodyKv.length + 3 // e.g. "34 path=...\n"
            val paxRec = "$totalLen $bodyKv".let {
                val fixedLen = it.length
                "$fixedLen $bodyKv"
            }.toByteArray(Charsets.UTF_8)
            writeTarHeader(tar, "PaxHeader/beta", paxRec.size.toLong(), 'x')
            writeTarPayload(tar, paxRec)
            val betaBytes = "beta-bin".toByteArray(Charsets.UTF_8)
            writeTarHeader(tar, "short", betaBytes.size.toLong(), '0')
            writeTarPayload(tar, betaBytes)

            // 3. ustar prefix + name entry
            val gammaBytes = "gamma-bin".toByteArray(Charsets.UTF_8)
            writeTarHeader(tar, "tool-gamma", gammaBytes.size.toLong(), '0', prefix = "pkg/pref")
            writeTarPayload(tar, gammaBytes)

            // 4. Unmatched file that must be skipped
            val skipBytes = "ignored-payload".toByteArray(Charsets.UTF_8)
            writeTarHeader(tar, "pkg/other/readme.txt", skipBytes.size.toLong(), '0')
            writeTarPayload(tar, skipBytes)

            // EOF zero blocks
            tar.write(ByteArray(1024))

            val tgz = File(dir, "bundle.tar.gz")
            GZIPOutputStream(FileOutputStream(tgz)).use { gz -> gz.write(tar.toByteArray()) }

            val outAlpha = File(dir, "out/alpha")
            val outBeta = File(dir, "out/beta")
            val outGamma = File(dir, "out/gamma")
            val extracted = OfficialBackendInstallers.extractTarGzMembers(
                tgz,
                mapOf(
                    "bin/tool-alpha" to outAlpha,
                    "bin/tool-beta" to outBeta,
                    "pkg/pref/tool-gamma" to outGamma
                )
            )
            assertEquals(3, extracted.size)
            assertEquals("alpha-bin", outAlpha.readText(Charsets.UTF_8))
            assertEquals("beta-bin", outBeta.readText(Charsets.UTF_8))
            assertEquals("gamma-bin", outGamma.readText(Charsets.UTF_8))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mcpServerSyncConfigsWritesCodexAntigravityAndDshAtomically() {
        val dir = Files.createTempDirectory("dra_mcp_sync_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val libs = File(dir, "nativeLibs").apply { mkdirs() }
            File(libs, "libproot.so").writeText("p")
            File(libs, "libproot_loader.so").writeText("l")
            File(libs, "libproot_talloc.so").writeText("t")

            val lx = LinuxContainerEngine(ctx = ctx, ws = null)
            File(dir, "files/linux_container/.debian_ready_v2").apply { parentFile?.mkdirs(); writeText("ok") }
            File(lx.rootfsDir, "usr/bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh") }
            File(lx.rootfsDir, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-mcp-client").mkdirs()
            val dshPatch = File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/profiles/sdk/cordis.patch.yml").apply {
                parentFile?.mkdirs()
                writeText("- existing: true\n")
            }
            assertTrue(lx.isRootfsReady())

            DraworkKernelMcpServer.syncConfigsForBackend(lx, OfficialBackendId.CODEX, "http://127.0.0.1:12345/mcp", "tok1")
            DraworkKernelMcpServer.syncConfigsForBackend(lx, OfficialBackendId.ANTIGRAVITY, "http://127.0.0.1:12345/mcp", "tok2")
            DraworkKernelMcpServer.syncConfigsForBackend(lx, OfficialBackendId.DSH, "http://127.0.0.1:12345/mcp", "tok3")

            val cxCfg = File(lx.hostBackendHome(OfficialBackendId.CODEX), ".codex/config.toml").readText(Charsets.UTF_8)
            assertTrue(cxCfg.contains("http://127.0.0.1:12345/mcp"))
            val agyCfg = File(lx.hostBackendHome(OfficialBackendId.ANTIGRAVITY), ".gemini/config/mcp_config.json").readText(Charsets.UTF_8)
            assertTrue(agyCfg.contains("Bearer tok2"))
            val dshYaml = dshPatch.readText(Charsets.UTF_8)
            assertTrue(dshYaml.contains("existing: true") && dshYaml.contains("mcp-drawork-kernel"))

            // Re-sync updates block cleanly without duplicating
            DraworkKernelMcpServer.syncConfigsForBackend(lx, OfficialBackendId.CODEX, "http://127.0.0.1:54321/mcp", "tok4")
            val cxCfg2 = File(lx.hostBackendHome(OfficialBackendId.CODEX), ".codex/config.toml").readText(Charsets.UTF_8)
            assertTrue(cxCfg2.contains("54321") && !cxCfg2.contains("12345"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unifiedStreamJsonExtraBranchesAndEngineFsReadExportTableCoverage() {
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox("")
        val err = OfficialBackendEngine.AtomicStringBox("")
        val usage = OfficialBackendModels.UsageAccumulator()
        val agyState = OfficialBackendModels.AgyStreamState()

        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"step_update","step_index":2,"status":"running","thinking":"step think","text_delta":{"text":"part1"},"tool_calls":[{"id":"tc2","name":"grep","arguments":{"q":"x"}}]}""",
            textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"step_update","step_index":3,"status":"done","step_type":"analysis","summary":"Analyzed files"}""",
            textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"thinking_delta","thinking_delta":{"text":"more "}}""",
            textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"message_delta","delta":{"text":" part2"}}""",
            textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"assistant","message":{"text":" part3"}}""",
            textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"result","is_error":true,"error":{"message":"doc error"}}""",
            textOut, reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        assertEquals("doc error", err.value)
        assertFalse(agyState.completedCleanly)
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"result","result":"fallback body"}""",
            StringBuilder(), reasonOut, steps, "t1", "agy", sid, err, usage, agyState
        )
        assertTrue(steps.size >= 2)

        val dir = Files.createTempDirectory("dra_fs_cov_").toFile()
        try {
            val ctx = FakeTestContext(dir)
            val ws = WorkspaceManager(ctx)
            val fs = EngineFs(ws)
            assertFalse(fs.readFile(emptyMap()).ok)
            assertFalse(fs.readFile(mapOf("path" to "missing.txt")).ok)
            assertTrue(fs.writeFile(mapOf("path" to "notes.txt", "content" to "line1\nline2\nline3\nline4")).ok)
            val sliced = fs.readFile(mapOf("path" to "notes.txt", "offset" to 2, "limit" to 2))
            assertTrue(sliced.ok && sliced.body.contains("2: line2") && sliced.body.contains("3: line3"))
            assertTrue(fs.editFile(mapOf("path" to "notes.txt", "old_str" to "line2", "new_str" to "LINE2")).ok)
            assertTrue(fs.searchText(mapOf("query" to "LINE2")).body.contains("LINE2"))
            assertTrue(fs.diffChanges(emptyMap()).body.contains("notes.txt"))
            assertTrue(fs.exportFile(mapOf("path" to "data.xlsx", "format" to "xlsx", "rows" to listOf(listOf("k", "v"), listOf("a", "1")))).ok)
            assertTrue(fs.readTable(mapOf("path" to "data.xlsx")).body.contains("a | 1"))
            assertTrue(fs.exportFile(mapOf("path" to "doc.docx", "format" to "docx", "content" to "Doc body")).ok)
            assertTrue(fs.readFile(mapOf("path" to "doc.docx")).body.contains("Doc body"))
            assertTrue(fs.exportFile(mapOf("path" to "tbl.csv", "format" to "csv", "rows" to listOf(listOf("h1", "h2"), listOf("x,y", "z")))).ok)
            assertTrue(fs.readTable(mapOf("path" to "tbl.csv")).body.contains("x,y"))
            assertTrue(fs.exportFile(mapOf("path" to "out.pdf", "format" to "pdf", "content" to "PDF hello")).ok)
            assertTrue(fs.listDir(emptyMap()).body.contains("notes.txt"))
            assertTrue(fs.moveFile(mapOf("src" to "notes.txt", "dst" to "notes2.txt")).ok)
            assertTrue(fs.deleteFile(mapOf("path" to "notes2.txt")).ok)
            // Also exercise Codex models cache parsing and non-default effort sorting
            val cxModels = OfficialBackendModels.parseCodexModelsCache(
                """{"models":[{"slug":"gpt-5-mini","display_name":"GPT-5 Mini","context_window":128000,"supported_reasoning_levels":[{"effort":"low"},{"effort":"high"}]},{"slug":"gpt-hidden","visibility":"hide"},{"slug":"gpt-5","display_name":"GPT-5","is_default":true,"context_window":200000}]}"""
            )
            assertEquals(2, cxModels.size)
            assertEquals("gpt-5", cxModels[0].id)
            assertEquals(listOf("low", "high"), cxModels[1].supportedEfforts)
        } finally {
            dir.deleteRecursively()
        }
    }
}
