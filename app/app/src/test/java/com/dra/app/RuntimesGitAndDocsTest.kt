package com.dra.app

import com.dra.app.harness.*
import com.dra.app.ui.L
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files


class RuntimesGitAndDocsTest {

    @Test
    fun canonicalFileFenceAndUnifiedDiffWork() {
        val dir = Files.createTempDirectory("dra_test_ws").toFile()
        try {
            assertNotNull(HarnessCore.inside(dir, "docs/hello.txt"))
            assertNull(HarnessCore.inside(dir, "../escape.txt"))
            assertNull(HarnessCore.inside(dir, "a/../../escape.txt"))

            val node = FileNode(dir, "note.txt", "workshop")
            assertTrue(node.put("alpha\nbeta\ngamma", append = false))
            assertEquals("alpha\nbeta\ngamma", node.text())

            val (adds, dels, diff) = WorkspaceManager.computeUnifiedDiff("workshop/note.txt", "alpha\nbeta", "alpha\nbeta2\ngamma")
            assertEquals(2, adds)
            assertEquals(1, dels)
            assertTrue(diff.contains("-beta"))
            assertTrue(diff.contains("+beta2"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun memoryBm25AndWikilinkGraphSearch() {
        val dir = Files.createTempDirectory("dra_test_mem").toFile()
        try {
            val mem = MemoryStore(dir)
            mem.saveMemory("Drawork Harness", "Runs local Python 3.13 and Node 26 using [[Architecture Spec]].", pinned = true)
            mem.saveMemory("Architecture Spec", "Warm Paper UI with 21 screens and E2EE relay.")
            mem.saveMemory("Grocery", "Buy coffee beans and oat milk.")

            val hits = mem.searchBm25("Python Node architecture", limit = 5)
            assertTrue(hits.isNotEmpty())
            assertEquals("Drawork Harness", hits.first().first.title)

            val edges = mem.graphEdges()
            assertEquals(1, edges.size)
            assertEquals("Drawork Harness", edges[0].first)
            assertEquals("Architecture Spec", edges[0].second)
            assertEquals("linked", edges[0].third)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun xlsxCsvAndOoxmlExportRoundTrip() {
        val rows = listOf(listOf("Item", "Price"), listOf("Book", "42"), listOf("Pen", "5.5"))
        val docxBytes = EngineFs.writeDocxBytes("Hello Drawork DOCX")
        val extractedDocx = EngineFs.extractOoxml("docx", docxBytes)
        assertTrue(extractedDocx.contains("Hello Drawork DOCX"))

        val pdfBytes = EngineFs.writeSimplePdfBytes("Drawork PDF Export Line")
        assertTrue(String(pdfBytes, Charsets.ISO_8859_1).startsWith("%PDF-1.4"))
        assertTrue(EngineFs.extractPdfText(pdfBytes).contains("Drawork PDF Export Line"))

        val xlsxBytes = EngineFs.writeXlsxBytes(rows)
        assertTrue(xlsxBytes.isNotEmpty())
        val parsedCsv = EngineFs.parseCsvRows("a,b\n\"c,d\",12\n")
        assertEquals(2, parsedCsv.size)
        assertEquals("c,d", parsedCsv[1][0])
    }

    @Test
    fun embeddedGitAndJavaShellRoutingWorks() {
        val dir = Files.createTempDirectory("dra_test_git_shell").toFile()
        try {
            val vGit = EngineRuntimes.runBuiltinShellOrProcess("git --version", dir)
            assertTrue(vGit.ok)
            assertTrue(vGit.body.contains("JGit"))

            val wGit = EngineRuntimes.runBuiltinShellOrProcess("which git", dir)
            assertTrue(wGit.ok)
            assertTrue(wGit.body.contains("jgit"))

            val vJava = EngineRuntimes.runBuiltinShellOrProcess("java -version", dir)
            assertTrue(vJava.ok)
            assertTrue(vJava.body.contains("java version"))

            val wJava = EngineRuntimes.runBuiltinShellOrProcess("which java", dir)
            assertTrue(wJava.ok)
            assertTrue(wJava.body.contains("JVM") || wJava.body.contains("app_process"))

            File(dir, "hello.txt").writeText("hi")
            val chain = EngineRuntimes.runBuiltinShellOrProcess(
                "git init && git add . && git commit -m \"init commit\" && git log -n 1",
                dir
            )
            assertTrue(chain.body, chain.ok)
            assertTrue(File(dir, ".git").isDirectory)
            assertTrue(chain.body.contains("init commit"))

            val multi = EngineRuntimes.runBuiltinShellOrProcess(
                "git --version 2>&1\necho ---\njava -version 2>&1\necho ---\ngit status 2>&1",
                dir
            )
            assertTrue(multi.body, multi.ok)
            assertTrue(multi.body.contains("embedded JGit"))
            assertTrue(multi.body.contains("java version"))
            assertTrue(multi.body.contains("working tree clean"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sessionScopedGitSnapshotDistinguishesRepos() {
        val root = Files.createTempDirectory("dra-git-mgr-test").toFile()
        try {
            val repoA = File(root, "ws_alpha").apply { mkdirs() }
            val repoB = File(root, "ws_beta").apply { mkdirs() }

            assertFalse(EngineRuntimes.inspectGitRepo(repoA).isRepo)
            assertTrue(EngineRuntimes.initGitRepo(repoA).ok)
            File(repoA, "alpha.txt").writeText("v1\n")
            assertTrue(EngineRuntimes.commitGitRepo(repoA, "init alpha").ok)
            assertTrue(EngineRuntimes.checkoutGitBranch(repoA, "feature/alpha", create = true).ok)
            File(repoA, "dirty.log").writeText("pending\n")

            assertTrue(EngineRuntimes.initGitRepo(repoB).ok)
            File(repoB, "beta.kt").writeText("fun beta() = 1\n")
            assertTrue(EngineRuntimes.commitGitRepo(repoB, "init beta").ok)

            val snapA = EngineRuntimes.inspectGitRepo(repoA)
            val snapB = EngineRuntimes.inspectGitRepo(repoB)

            assertTrue(snapA.isRepo)
            assertEquals("feature/alpha", snapA.branch)
            assertTrue(snapA.branches.contains("feature/alpha"))
            assertTrue(snapA.untracked.contains("dirty.log"))
            assertEquals("init alpha", snapA.commits.firstOrNull()?.message)

            assertTrue(snapB.isRepo)
            assertNotEquals("feature/alpha", snapB.branch)
            assertEquals(0, snapB.dirtyCount)
            assertEquals("init beta", snapB.commits.firstOrNull()?.message)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun shellBuiltinHandlesRuntimeVersionsAndPaths() {
        val dir = Files.createTempDirectory("dra-shell-ver").toFile()
        try {
            val pyOut = EngineRuntimes.runBuiltinShellOrProcess("python3 --version", dir)
            assertTrue(pyOut.ok)
            assertTrue(pyOut.body.contains("3.13"))

            val nodeOut = EngineRuntimes.runBuiltinShellOrProcess("node -v && npm -v", dir)
            assertTrue(nodeOut.ok)
            assertTrue(nodeOut.body.contains("v26"))
            assertTrue(nodeOut.body.contains("10."))

            val whichOut = EngineRuntimes.runBuiltinShellOrProcess("which python node git", dir)
            assertTrue(whichOut.ok)
            assertTrue(whichOut.body.contains("cpython"))
            assertTrue(whichOut.body.contains("javet-node"))
            assertTrue(whichOut.body.contains("jgit"))

            val chainedExec = EngineRuntimes.runBuiltinShellOrProcess(
                cmd = "python3 -c \"print(42)\"",
                rootDir = dir,
                pyInlineExec = { code -> ToolOutput(true, "py", "ran:$code") }
            )
            assertTrue(chainedExec.ok)
            assertEquals("ran:print(42)", chainedExec.body)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun jsWrapperHandlesTrailingCommentAndSafeSerializer() {
        val script = EngineRuntimes.buildWrappedJsScript(
            code = "const a = 1 + 2;\na // trailing comment",
            modsDir = "/tmp/mods",
            wsPath = "/tmp/ws",
            textArg = "hello",
            rowsArg = listOf(mapOf("k" to 1))
        )
        assertTrue(script.contains("__safeStr"))
        assertTrue(script.contains("AsyncFunction"))
        assertTrue(script.contains("a // trailing comment"))
        assertTrue(script.contains("__draLastJsDone"))
        assertTrue(script.contains("delete globalThis.result"))
        assertTrue(script.contains("typeof result !== \"undefined\""))
    }

    @Test
    fun npmInstallerHelpersHandleMirrorExportsAndSemverRanges() {
        val execJs = EngineRuntimes.buildDraInstallExecJs("/data/files/node/drawork-install.js", """{"pkg":"lodash"}""")
        assertTrue(execJs.contains(".install(JSON.parse("))

        val mirrorUrls = EngineRuntimes.resolveNpmMetaUrls("lodash", "", preferMirror = true)
        assertTrue(mirrorUrls.first().startsWith("https://registry.npmmirror.com/lodash/latest"))
        assertTrue(mirrorUrls.any { it == "https://registry.npmjs.org/lodash/latest" })

        val scopedUrls = EngineRuntimes.resolveNpmMetaUrls("@scope/pkg", "^1.2.3", preferMirror = false)
        assertEquals("https://registry.npmjs.org/@scope%2fpkg", scopedUrls.first())
        assertTrue(scopedUrls.any { it == "https://registry.npmmirror.com/@scope/pkg" })

        assertTrue(EngineRuntimes.isTrustedNpmTarball("https://registry.npmmirror.com/lodash/-/lodash-4.18.1.tgz"))
        assertTrue(EngineRuntimes.isTrustedNpmTarball("https://cdn.npmmirror.com/packages/marked/18.2.0/marked-18.2.0.tgz"))
        assertFalse(EngineRuntimes.isTrustedNpmTarball("https://evil.example.com/pkg.tgz"))

        val singleDoc = mapOf(
            "version" to "18.2.0",
            "dist" to mapOf("tarball" to "https://registry.npmmirror.com/marked/-/marked-18.2.0.tgz")
        )
        val pickedSingle = EngineRuntimes.extractNpmVersionObject(singleDoc, "")
        assertEquals("18.2.0", pickedSingle?.first)

        val packument = mapOf(
            "dist-tags" to mapOf("latest" to "2.1.0"),
            "versions" to mapOf(
                "1.0.2" to mapOf("version" to "1.0.2", "dist" to mapOf("tarball" to "https://registry.npmjs.org/a-1.0.2.tgz")),
                "1.4.0" to mapOf("version" to "1.4.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/a-1.4.0.tgz")),
                "2.1.0" to mapOf("version" to "2.1.0", "dist" to mapOf("tarball" to "https://registry.npmjs.org/a-2.1.0.tgz"))
            )
        )
        assertEquals("1.4.0", EngineRuntimes.extractNpmVersionObject(packument, "^1.0.0")?.first)
        assertEquals("1.0.2", EngineRuntimes.extractNpmVersionObject(packument, "~1.0.0")?.first)
        assertEquals("2.1.0", EngineRuntimes.extractNpmVersionObject(packument, ">= 1.5.0")?.first)
    }

    @Test
    fun gitInspectProducesDiffForStagedUntrackedAndCommits() {
        val dir = kotlin.io.path.createTempDirectory("dra_git_diff_test").toFile()
        try {
            assertTrue(EngineRuntimes.initGitRepo(dir).ok)
            val a = java.io.File(dir, "hello.txt").apply { writeText("line1\nline2\n") }
            val snapUntracked = EngineRuntimes.inspectGitRepo(dir)
            assertTrue(snapUntracked.isRepo)
            assertTrue(snapUntracked.untracked.contains("hello.txt"))
            assertTrue(snapUntracked.diffText.contains("+line1"))

            org.eclipse.jgit.api.Git.open(dir).use { g ->
                g.add().addFilepattern("hello.txt").call()
                val snapStaged = EngineRuntimes.inspectGitRepo(dir)
                assertTrue(snapStaged.diffText.contains("Staged"))
                assertTrue(snapStaged.diffText.contains("+line1"))

                g.commit().setMessage("init hello").setAuthor("Test", "t@drawork.local").call()
                a.writeText("line1\nline2-edited\n")
                val snapUnstaged = EngineRuntimes.inspectGitRepo(dir)
                assertTrue(snapUnstaged.diffText.contains("Unstaged"))
                assertTrue(snapUnstaged.diffText.contains("+line2-edited"))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun docParserEngineExtractsDocxTablesXlsxSparseColsAndFlatePdf() {
        assertEquals(0, DocParserEngine.excelColToIndex("A"))
        assertEquals(2, DocParserEngine.excelColToIndex("C"))
        assertEquals(26, DocParserEngine.excelColToIndex("AA"))

        // 1. DOCX with Heading1 + Word table
        val docxXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>季度营收报告</w:t></w:r></w:p>
                <w:tbl>
                  <w:tr><w:tc><w:p><w:r><w:t>项目</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>金额</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:p><w:r><w:t>订阅收入</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>128万</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
              </w:body>
            </w:document>
        """.trimIndent()
        val docxBytes = java.io.ByteArrayOutputStream().use { bos ->
            java.util.zip.ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("word/document.xml"))
                zos.write(docxXml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            bos.toByteArray()
        }
        val docxMd = DocParserEngine.parseDocxStructured(docxBytes)
        assertTrue(docxMd.contains("# 季度营收报告"))
        assertTrue(docxMd.contains("| 项目 | 金额 |"))
        assertTrue(docxMd.contains("| 订阅收入 | 128万 |"))

        // 2. XLSX with workbook sheet name, sharedStrings, and sparse columns (A1 + C1)
        val workbookXml = """<workbook><sheets><sheet name="销售明细" sheetId="1"/></sheets></workbook>"""
        val sharedXml = """<sst><si><t>商品</t></si><si><t>备注</t></si><si><t>咖啡机</t></si></sst>"""
        val sheet1Xml = """
            <worksheet><sheetData>
              <row r="1"><c r="A1" t="s"><v>0</v></c><c r="C1" t="s"><v>1</v></c></row>
              <row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2"><v>999</v></c><c r="C2" t="inlineStr"><is><t>热销</t></is></c></row>
            </sheetData></worksheet>
        """.trimIndent()
        val xlsxBytes = java.io.ByteArrayOutputStream().use { bos ->
            java.util.zip.ZipOutputStream(bos).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("xl/workbook.xml"))
                zos.write(workbookXml.toByteArray(Charsets.UTF_8)); zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("xl/sharedStrings.xml"))
                zos.write(sharedXml.toByteArray(Charsets.UTF_8)); zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write(sheet1Xml.toByteArray(Charsets.UTF_8)); zos.closeEntry()
            }
            bos.toByteArray()
        }
        val xlsxMd = DocParserEngine.parseXlsxStructured(xlsxBytes)
        assertTrue(xlsxMd.contains("## 工作表：销售明细"))
        assertTrue(xlsxMd.contains("| 商品 | Col2 | 备注 |"))
        assertTrue(xlsxMd.contains("| 咖啡机 | 999 | 热销 |"))

        // 3. FlateDecode compressed PDF stream with TJ array
        val contentStream = "BT /F1 12 Tf [(Drawork ) -20 (FlateDecode PDF)] TJ ET"
        val deflater = java.util.zip.Deflater()
        deflater.setInput(contentStream.toByteArray(Charsets.ISO_8859_1))
        deflater.finish()
        val compBuf = ByteArray(1024)
        val compLen = deflater.deflate(compBuf)
        deflater.end()
        val pdfBytes = java.io.ByteArrayOutputStream().use { bos ->
            bos.write("%PDF-1.4\n1 0 obj << /Filter /FlateDecode /Length $compLen >>\nstream\n".toByteArray(Charsets.ISO_8859_1))
            bos.write(compBuf, 0, compLen)
            bos.write("\nendstream\nendobj\n%%EOF".toByteArray(Charsets.ISO_8859_1))
            bos.toByteArray()
        }
        val pdfText = DocParserEngine.parsePdfTextStructured(pdfBytes)
        assertTrue("Expected inflated PDF text, got: $pdfText", pdfText.contains("Drawork FlateDecode PDF"))
    }

    @Test
    fun csvExportLatexUnicodeAndStreamRetryClassifierWork() {
        val csv = com.dra.app.ui.kit.ShareExportEngine.buildCsvContent(
            headers = listOf("产品", "**价格,元**"),
            rows = listOf(listOf("手机 \"Pro\"", "3,999"))
        )
        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("产品,\"价格,元\""))
        assertTrue(csv.contains("\"手机 \"\"Pro\"\"\",\"3,999\""))

        val math = com.dra.app.ui.kit.formatLatexToUnicode("""E = \frac{m c^2}{\sqrt{1 - \beta^2}} + \sum_{i=1}^{n} \alpha_i""")
        assertTrue(math.contains("c²"))
        assertTrue(math.contains("√(1 - β²)"))
        assertTrue(math.contains("∑"))
        assertTrue(math.contains("αᵢ"))

        assertTrue(LlmGateway.isTransientStreamError("HTTP 502 Bad Gateway"))
        assertTrue(LlmGateway.isTransientStreamError("HTTP 429 rate limited"))
        assertTrue(LlmGateway.isTransientStreamError("java.net.SocketException: Connection reset"))
        assertTrue(LlmGateway.isTransientStreamError("java.io.EOFException: unexpected end of stream"))
        assertTrue(LlmGateway.isTransientStreamError("Stream stalled (no data for 20s)"))
        assertTrue(LlmGateway.isTransientStreamError("Stream ended prematurely before [DONE]"))
        assertTrue(LlmGateway.isTransientStreamError("上游流中断：连接意外关闭"))
        assertFalse(LlmGateway.isTransientStreamError("HTTP 401 Unauthorized"))
        assertFalse(LlmGateway.isTransientStreamError("HTTP 404 Not Found"))
        assertFalse(LlmGateway.isTransientStreamError(""))

        // Verify built-in WAV header encoding for domestic Android voice recording
        val pcm = ByteArray(3200) { (it and 0xFF).toByte() }
        val wav = com.dra.app.ui.kit.pcm16ToWavBytes(pcm, sampleRate = 16_000, channels = 1)
        assertEquals(44 + pcm.size, wav.size)
        assertEquals("RIFF", String(wav, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wav, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wav, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wav, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun memoryDistillerLocalScriptsCrashGuardAndNewToolsWork() {
        // MemoryAutoDistiller & SubagentTemplateStore built-ins
        val memDir = Files.createTempDirectory("dra_test_distill").toFile()
        try {
            val mem = MemoryStore(memDir)
            val saved = MemoryAutoDistiller.distillTurn(
                memory = mem,
                userText = "记住以后都用 Kotlin 写简洁代码，并默认使用中文注释",
                assistantReply = "好的，已完成核心引擎改造并对齐表格渲染。",
                changedFiles = listOf("app/Main.kt", "app/MarkdownView.kt"),
                workspaceName = "DraMobile"
            )
            assertEquals(2, saved)
            val block = MemoryAutoDistiller.buildCrossSessionProfileBlock(mem)
            assertTrue(block.contains("Kotlin"))
            assertTrue(block.contains("DraMobile"))
        } finally {
            memDir.deleteRecursively()
        }
        assertTrue(SubagentTemplateStore.BUILTIN_TEMPLATES.size >= 5)

        // CrashGuard formatting
        val snap = com.dra.app.data.local.CrashGuard.formatSnapshot(
            versionName = "0.1.5",
            versionCode = 105L,
            device = "Xiaomi M2012K11AC",
            androidRelease = "13",
            threadName = "main",
            throwable = IllegalStateException("Test crash boom"),
            ts = 1_760_000_000_000L
        )
        assertTrue(snap.exceptionSummary.contains("IllegalStateException: Test crash boom"))
        assertTrue(snap.stackTrace.contains("IllegalStateException"))

        // LocalAppScripts deep links & settings resolver
        val bili = LocalAppScripts.buildAppSearchDeepLink("B站", "Drawork 评测")
        assertNotNull(bili)
        assertTrue(bili!!.second.startsWith("bilibili://search?keyword="))
        val amap = LocalAppScripts.buildAppSearchDeepLink("高德", "天安门")
        assertNotNull(amap)
        assertTrue(amap!!.second.startsWith("amapuri://poi?keywords="))
        assertEquals("android.settings.WIFI_SETTINGS", LocalAppScripts.resolveSettingsAction("打开wifi").second)
        assertEquals("android.settings.BLUETOOTH_SETTINGS", LocalAppScripts.resolveSettingsAction("蓝牙设置").second)

        // AutomationScheduler hash & new ToolsCatalog registrations
        val h1 = AutomationScheduler.sha256Short("hello drawork")
        val h2 = AutomationScheduler.sha256Short("hello drawork")
        val h3 = AutomationScheduler.sha256Short("hello drawork 2")
        assertEquals(12, h1.length)
        assertEquals(h1, h2)
        assertNotEquals(h1, h3)

        for (toolName in listOf("schedule_task", "list_scheduled_tasks", "quick_app_action")) {
            val t = ToolsCatalog.find(toolName)
            assertNotNull("Missing tool $toolName", t)
            assertFalse(t!!.desktopOnly)
        }
    }

    @Test
    fun v020MemoryWithPercentSignsNeverThrowsUnknownFormatConversion() {
        val dir = Files.createTempDirectory("dra_mem_pct").toFile()
        try {
            val mem = MemoryStore(dir)
            mem.saveMemory("Q4营销预算渠道对比", "会场和信息流两项已占 62% 的预算，争取 3% 到 5% 的折扣，100%达成。")
            val hits = mem.searchBm25("预算 62% 折扣", 4)
            assertTrue(hits.isNotEmpty())
            val formatted = hits.joinToString("\n") { (m, sc) ->
                "- [relevance=${"%.2f".format(java.util.Locale.US, sc)}] ${m.title}: ${m.content.take(200)}"
            }
            assertTrue(formatted.contains("62%"))
            assertTrue(formatted.contains("3%"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun ttsCleanerSha256UpdaterPerSessionStoreCheckpointsFuzzyFilesAnd7DayTrendWork() {
        // 1. TTS Markdown sanitization & sentence chunking
        val md = """
            ### 结论总览
            **重点结论**：查看 [官网](https://api.example.com) 详情。
            ```kotlin
            val x = 42
            ```
            | 项目 | 状态 |
            | --- | --- |
            | 语音 | 已完成 |
        """.trimIndent()
        val spoken = TtsMarkdownCleaner.cleanForSpeech(md, zhFallback = true)
        assertTrue(spoken.contains("结论总览"))
        assertTrue(spoken.contains("官网"))
        assertFalse(spoken.contains("**"))
        assertFalse(spoken.contains("###"))
        assertFalse(spoken.contains("```"))
        assertFalse(spoken.contains("https://"))
        assertTrue(TtsMarkdownCleaner.isMostlyChinese(spoken))
        val chunks = TtsMarkdownCleaner.splitChunks("第一句话。".repeat(40), maxChunkChars = 90)
        assertTrue(chunks.size >= 2)
        assertTrue(chunks.all { it.length <= 95 })

        // 2. Local SHA-256 computation works deterministically
        val shaFile = java.io.File.createTempFile("dra-sha-", ".bin")
        try {
            shaFile.writeBytes("drawork-open-sha256-test".toByteArray())
            val digest = com.dra.app.vm.computeFileSha256(shaFile)
            assertEquals(64, digest.length)
            assertEquals(digest, com.dra.app.vm.computeFileSha256(shaFile))
        } finally {
            shaFile.delete()
        }

        // 3. Per-session async storage + lossless legacy sessions.json migration
        val tmpRoot = Files.createTempDirectory("dra-sess-mig").toFile()
        try {
            val sessDir = java.io.File(tmpRoot, "sessions").apply { mkdirs() }
            val legacyJson = JsonCodec.write(
                listOf(
                    mapOf(
                        "id" to "sess_old_1",
                        "title" to "旧版会话",
                        "messages" to listOf(
                            mapOf("id" to "m1", "role" to "user", "content" to "hello", "ts" to 1000L)
                        )
                    )
                )
            )
            java.io.File(sessDir, "sessions.json").writeText(legacyJson)
            val store = com.dra.app.data.local.SessionStore(sessDir, debounceMs = 0L)
            assertEquals("旧版会话", store.get("sess_old_1")?.title)
            assertTrue(java.io.File(sessDir, "index.json").isFile)
            assertTrue(java.io.File(sessDir, "s_sess_old_1.json").isFile)
            assertTrue(java.io.File(sessDir, "sessions.legacy.bak").isFile)

            val created = store.create("新分片会话")
            store.update(created.id) { cur ->
                cur.copy(messages = listOf(com.dra.app.data.local.ChatMessage("a1", "assistant", "ok", checkpointId = "turn_cp_1")))
            }
            store.flushNow()
            val reloaded = com.dra.app.data.local.SessionStore(sessDir, debounceMs = 0L)
            assertEquals("turn_cp_1", reloaded.get(created.id)?.messages?.firstOrNull()?.checkpointId)
            reloaded.deleteIds(setOf(created.id))
            assertFalse(java.io.File(sessDir, "s_${created.id}.json").exists())

            // 4. TurnCheckpointStore save & persistence roundtrip
            val cpStore = TurnCheckpointStore(java.io.File(tmpRoot, "checkpoints"))
            val savedCp = cpStore.saveFromTrackedChanges(
                turnId = "turn_42",
                sessionId = "sess_old_1",
                workspaceId = "default",
                tracked = listOf(
                    TrackedFileChange("app.kt", "M", 2, 1, "", beforeContent = "old code", afterContent = "new code"),
                    TrackedFileChange("added.txt", "A", 1, 0, "", beforeContent = null, afterContent = "fresh")
                )
            )
            assertNotNull(savedCp)
            assertTrue(cpStore.hasActive("turn_42"))
            val loadedCp = cpStore.get("turn_42")
            assertEquals(2, loadedCp?.files?.size)
            assertEquals("old code", loadedCp?.files?.first { it.path == "app.kt" }?.beforeContent)
            assertFalse(loadedCp?.files?.first { it.path == "added.txt" }?.existedBefore ?: true)

            // 5. Fuzzy workspace file search ranking
            val files = listOf("src/ui/Thread.kt", "README.md", "src/vm/AppState.kt", "docs/readme-old.md", "src/utils/thread_pool.py")
            val hits = WorkspaceManager.fuzzyFilterFiles(files, "thr", limit = 5)
            assertEquals("src/ui/Thread.kt", hits.first())
            assertTrue(hits.contains("src/utils/thread_pool.py"))
            val subseqHits = WorkspaceManager.fuzzyFilterFiles(files, "as.kt", limit = 5)
            assertTrue(subseqHits.contains("src/vm/AppState.kt"))

            // 6. 7-day relative activity trend ledger (always 7 consecutive bars normalized 0..100)
            TurnsLedger.open(tmpRoot)
            val now = System.currentTimeMillis()
            TurnsLedger.recordDailyUsage(turnsDelta = 2, weightUnits = 6, nowMs = now)
            TurnsLedger.recordDailyUsage(turnsDelta = 1, weightUnits = 3, nowMs = now - 86_400_000L)
            val bars = TurnsLedger.last7DaysActivity(nowMs = now)
            assertEquals(7, bars.size)
            assertEquals(100, bars.last().activityPct)
            assertEquals(2, bars.last().turns)
            assertEquals(50, bars[5].activityPct)
            assertEquals(0, bars[0].turns)
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

    @Test
    fun appUpdateEngineParsesReleasesChangelogAndAbiAssets() {
        assertTrue(AppUpdateEngine.compareSemver("v0.2.3", "0.2.2") > 0)
        assertEquals(0, AppUpdateEngine.compareSemver("0.2.3", "v0.2.3-stable"))
        assertTrue(AppUpdateEngine.compareSemver("0.2.2", "0.2.3") < 0)

        val shaSums = """
            aaaaaaaa11111111222222223333333344444444555555556666666677777777  Drawork-0.2.3-arm64-stable.apk
            bbbbbbbb11111111222222223333333344444444555555556666666677777777  Drawork-0.2.3-x86_64-stable.apk
        """.trimIndent()
        val parsedSums = AppUpdateEngine.parseSha256Sums(shaSums)
        assertEquals(
            "aaaaaaaa11111111222222223333333344444444555555556666666677777777",
            parsedSums["Drawork-0.2.3-arm64-stable.apk"]
        )

        val mockReleasesJson = """
            [
              {
                "tag_name": "v0.2.3",
                "name": "Drawork v0.2.3",
                "published_at": "2026-12-12T06:40:00Z",
                "prerelease": false,
                "draft": false,
                "html_url": "https://github.com/bilimamaqiu/Drawork/releases/tag/v0.2.3",
                "body": "- Fixed run_js allowEval\n- Added built-in updater and bilingual localization",
                "assets": [
                  {"name": "Drawork-0.2.3-x86_64-stable.apk", "size": 70000000, "browser_download_url": "https://example.com/x86_64.apk"},
                  {"name": "Drawork-0.2.3-arm64-stable.apk", "size": 67000000, "browser_download_url": "https://example.com/arm64.apk"}
                ]
              },
              {
                "tag_name": "v0.2.2",
                "name": "Drawork v0.2.2",
                "published_at": "2026-12-12T05:00:00Z",
                "prerelease": false,
                "draft": false,
                "html_url": "https://github.com/bilimamaqiu/Drawork/releases/tag/v0.2.2",
                "body": "Initial signed ABI splits",
                "assets": []
              }
            ]
        """.trimIndent()

        val resArm = AppUpdateEngine.parseReleasesJson(
            jsonArrayStr = mockReleasesJson,
            currentVersion = "0.2.2",
            abi = "arm64-v8a",
            shaSumsText = shaSums
        )
        assertTrue(resArm.hasUpdate)
        assertEquals("v0.2.3", resArm.latestRelease?.tagName)
        assertEquals(2, resArm.recentReleases.size)
        assertEquals("Drawork-0.2.3-arm64-stable.apk", resArm.preferredAsset?.name)
        assertEquals(
            "aaaaaaaa11111111222222223333333344444444555555556666666677777777",
            resArm.preferredSha256
        )

        val resSame = AppUpdateEngine.parseReleasesJson(
            jsonArrayStr = mockReleasesJson,
            currentVersion = "0.2.3",
            abi = "x86_64",
            shaSumsText = shaSums
        )
        assertFalse(resSame.hasUpdate)
        assertEquals("Drawork-0.2.3-x86_64-stable.apk", resSame.preferredAsset?.name)
    }

    @Test
    fun appUpdateEngine_extractsLocalizedNotesAndParsesUpdateJsonManifestFallback() {
        val bilingualBody = """
            ## Drawork v0.2.5

            ### English Changelog
            - Added **KernelTask** recovery and `SandboxPolicy`.

            ### 中文更新日志
            - 新增 **KernelTask** 恢复与 `SandboxPolicy` 沙箱。

            ### Downloads & Integrity
            - `Drawork-0.2.5-arm64-stable.apk`
        """.trimIndent()

        val enNotes = AppUpdateEngine.extractLocalizedNotes(bilingualBody, zh = false)
        assertTrue(enNotes.contains("KernelTask recovery"))
        assertFalse(enNotes.contains("新增"))
        assertFalse(enNotes.contains("Drawork-0.2.5-arm64-stable.apk"))

        val zhNotes = AppUpdateEngine.extractLocalizedNotes(bilingualBody, zh = true)
        assertTrue(zhNotes.contains("新增 KernelTask 恢复"))
        assertFalse(zhNotes.contains("recovery and"))

        val manifestJson = """
            {
              "schema": 2,
              "version": "0.2.5",
              "tag": "v0.2.5",
              "title": "Drawork v0.2.5",
              "publishedAt": "2026-12-14T10:00:00Z",
              "page": "https://github.com/bilimamaqiu/Drawork/releases/tag/v0.2.5",
              "notesEn": "- Persistent KernelTask state machine",
              "notesZh": "- 持久化 KernelTask 状态机",
              "recent": [
                {
                  "version": "0.2.5",
                  "tag": "v0.2.5",
                  "date": "2026-12-14",
                  "notesEn": "- Persistent KernelTask state machine",
                  "notesZh": "- 持久化 KernelTask 状态机"
                }
              ],
              "assets": {
                "arm64-v8a": {
                  "name": "Drawork-0.2.5-arm64-stable.apk",
                  "size": 100000000,
                  "sha256": "deadbeef00000000111111112222222233333333444444445555555566666666"
                }
              }
            }
        """.trimIndent()

        val parsedManifest = AppUpdateEngine.parseUpdateJsonManifest(
            jsonStr = manifestJson,
            currentVersion = "0.2.4",
            abi = "arm64-v8a"
        )
        assertTrue(parsedManifest.hasUpdate)
        assertEquals("Drawork-0.2.5-arm64-stable.apk", parsedManifest.preferredAsset?.name)
        assertEquals(
            "deadbeef00000000111111112222222233333333444444445555555566666666",
            parsedManifest.preferredSha256
        )
        assertTrue(
            AppUpdateEngine.extractLocalizedNotes(parsedManifest.recentReleases.first().body, zh = false)
                .contains("Persistent KernelTask state machine")
        )
        assertTrue(
            AppUpdateEngine.extractLocalizedNotes(parsedManifest.recentReleases.first().body, zh = true)
                .contains("持久化 KernelTask 状态机")
        )
        assertTrue(AppUpdateEngine.bundledFallbackReleases().size >= 3)
    }

}
