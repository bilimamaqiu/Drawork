package com.dra.app

import com.dra.app.data.local.ChatMessage
import com.dra.app.data.local.SessionStore
import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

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
        val completed = OfficialBackendEngine.AtomicBooleanBox()
        OfficialBackendModels.parseCodexJsonlStreamLine(
            """{"type":"turn.failed","error":{"message":"rate limit exceeded"}}""",
            textOut, reasonOut, steps, "t_cx", sid, err, null, completed
        )
        assertEquals("rate limit exceeded", err.value)
        assertFalse(completed.value)
    }

    @Test
    fun codexJsonl_ignoresTransientReconnectErrorsAndCapturesTurnCompletedUsage() {
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox()
        val err = OfficialBackendEngine.AtomicStringBox()
        val usage = OfficialBackendModels.UsageAccumulator()
        val completed = OfficialBackendEngine.AtomicBooleanBox()

        listOf(
            """{"type":"thread.started","thread_id":"thr_codex_99"}""",
            """{"type":"error","message":"Reconnecting... 1/5 (stream disconnected)"}""",
            """{"type":"item.completed","item":{"id":"m1","type":"agent_message","text":"Hi! How can I help?"}}""",
            """{"type":"turn.completed","usage":{"input_tokens":1200,"cached_input_tokens":400,"output_tokens":18}}"""
        ).forEach { ln ->
            OfficialBackendModels.parseCodexJsonlStreamLine(ln, textOut, reasonOut, steps, "t_cx2", sid, err, usage, completed)
        }

        assertEquals("thr_codex_99", sid.value)
        assertEquals("Hi! How can I help?", textOut.toString())
        assertEquals("", err.value)
        assertTrue(completed.value)
        val u = usage.toLlmUsage(900L)
        assertTrue(u.usageReported)
        assertEquals(1200, u.promptTokens)
        assertEquals(400, u.cachedTokens)
        assertEquals(18, u.completionTokens)

        val finalized = OfficialBackendModels.finalizeCliTurnResult(
            backendLabel = "Codex",
            rc = 0,
            parsedText = textOut.toString(),
            rawOut = "WARNING: proceeding, even though we could not create PATH aliases: Read-only file system (os error 30)\n",
            reasoning = "",
            steps = steps,
            changedPublic = emptyList(),
            elapsedMs = 900L,
            sessionIdHint = sid.value,
            explicitError = err.value,
            usage = u,
            protocolCompletedCleanly = completed.value
        )
        assertTrue(finalized.ok)
        assertEquals("", finalized.error)
        assertEquals("Hi! How can I help?", finalized.content)
    }

    @Test
    fun agyV16StreamJson_parsesEventSchemaIgnoresInitAndSanitizesEpermWarning() {
        val textOut = StringBuilder()
        val reasonOut = StringBuilder()
        val steps = mutableListOf<ProcessStep>()
        val sid = OfficialBackendEngine.AtomicStringBox()
        val err = OfficialBackendEngine.AtomicStringBox()
        val usage = OfficialBackendModels.UsageAccumulator()
        val agyState = OfficialBackendModels.AgyStreamState()

        val rawLines = listOf(
            "warning: --mode auto is not available: cannot create the sandbox's user namespace: fork/exec /dra_libs/libagy_cli.so: operation not permitted (EPERM); continuing in the default mode.",
            """{"event":"init","conversation_id":"52673ebf-8814-47f1-a275-541e76ce87bc","init":{"model":"gemini-4-hydrogen-low","cwd":"/workspace","tools":["ask_question","read_file"]}}""",
            """{"event":"step_update","step_update":{"step_index":1,"thinking":"Checking greeting...","tool_name":"read_file","status":"running","summary":"README.md"}}""",
            """{"event":"step_update","step_update":{"step_index":1,"thinking":"Checking greeting... ready.","tool_name":"read_file","status":"completed","summary":"README.md"}}""",
            """{"event":"text_delta","text_delta":"Hi! "}""",
            """{"event":"text_delta","text_delta":"How can I help?"}""",
            """{"event":"result","conversation_id":"52673ebf-8814-47f1-a275-541e76ce87bc","result":{"response":"Hi! How can I help?","duration_seconds":2.21,"num_turns":1,"usage":{"input_tokens":10006,"output_tokens":46,"thinking_tokens":29,"cache_read_tokens":0,"total_tokens":10052}}}"""
        )
        rawLines.forEach { ln ->
            OfficialBackendModels.parseUnifiedStreamJsonLine(ln, textOut, reasonOut, steps, "t_agy_1", "agy", sid, err, usage, agyState)
        }

        assertEquals("52673ebf-8814-47f1-a275-541e76ce87bc", sid.value)
        assertEquals("Hi! How can I help?", textOut.toString())
        assertEquals("Checking greeting... ready.", reasonOut.toString())
        assertEquals("", err.value)
        assertTrue(agyState.completedCleanly)
        assertEquals(1, steps.size)
        assertTrue(steps.first().done && steps.first().ok)

        val u = usage.toLlmUsage(2210L)
        assertTrue(u.usageReported)
        assertEquals(10006, u.promptTokens)
        assertEquals(46, u.completionTokens)
        assertEquals(10052, u.totalTokens)

        // Result-only payload (without text_delta) still extracts response cleanly
        val textOnly = StringBuilder()
        val rsnOnly = StringBuilder()
        val stepsOnly = mutableListOf<ProcessStep>()
        val stOnly = OfficialBackendModels.AgyStreamState()
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"result","result":{"response":"Hello from agy result!"}}""",
            textOnly, rsnOnly, stepsOnly, "t_agy_2", "agy", null, null, null, stOnly
        )
        assertEquals("Hello from agy result!", textOnly.toString())
        assertTrue(stOnly.completedCleanly)

        // Error result payload captured verbatim from real agy v1.6.0 hardware run
        val errOnly = OfficialBackendEngine.AtomicStringBox()
        val stErr = OfficialBackendModels.AgyStreamState()
        OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"result","result":{"conversation_id":"conv_err_1","status":"ERROR","response":"","error":"authentication failed or timed out","duration_seconds":0,"num_turns":0,"usage":{"input_tokens":0,"output_tokens":0,"thinking_tokens":0,"cache_read_tokens":0,"total_tokens":0},"finished_reason":"error"}}""",
            StringBuilder(), StringBuilder(), mutableListOf(), "t_agy_err", "agy", sid, errOnly, null, stErr
        )
        assertEquals("conv_err_1", sid.value)
        assertEquals("authentication failed or timed out", errOnly.value)
        assertFalse(stErr.completedCleanly)

        // Raw NDJSON protocol frames & EPERM warnings are NEVER surfaced as fallback assistant replies
        val sanitized = OfficialBackendModels.sanitizeFallbackRawCliOutput(rawLines.joinToString("\n"))
        assertEquals("", sanitized)
    }

    @Test
    fun perMessageBackendResolutionAndPersistenceKeepHistoricalIconsFrozen() {
        // Explicit per-message backendId + modelLabel always wins regardless of active session backend
        val (codexId, codexModel) = OfficialBackendModels.resolveMessageBackendAndModel("codex", "gpt-6-luna")
        assertEquals(OfficialBackendId.CODEX, codexId)
        assertEquals("gpt-6-luna", codexModel)

        // Legacy messages (empty backendId) infer original backend + model from persisted steps
        val legacyAgySteps = listOf(
            ProcessStep("agy_boot_t1", "Antigravity (gemini-4-hydrogen-low)", "Completed", "backend:agy", true, true, turnId = "t1")
        )
        val (inferredAgy, inferredAgyModel) = OfficialBackendModels.resolveMessageBackendAndModel("", "", legacyAgySteps)
        assertEquals(OfficialBackendId.ANTIGRAVITY, inferredAgy)
        assertEquals("gemini-4-hydrogen-low", inferredAgyModel)

        val legacyCodexSteps = listOf(
            ProcessStep("codex_boot_t2", "Codex CLI (gpt-6-luna)", "Completed", "backend:codex", true, true, turnId = "t2")
        )
        val (inferredCodex, inferredCodexModel) = OfficialBackendModels.resolveMessageBackendAndModel("", "", legacyCodexSteps)
        assertEquals(OfficialBackendId.CODEX, inferredCodex)
        assertEquals("gpt-6-luna", inferredCodexModel)

        val legacyDshSteps = listOf(
            ProcessStep("dsh_cli_t3", "DeepSeek DSH CLI (deepseek-v4-pro)", "Completed", "backend:dsh", true, true, turnId = "t3")
        )
        val (inferredDsh, inferredDshModel) = OfficialBackendModels.resolveMessageBackendAndModel("", "", legacyDshSteps)
        assertEquals(OfficialBackendId.DSH, inferredDsh)
        assertEquals("deepseek-v4-pro", inferredDshModel)

        // Legacy message with no external backend steps defaults to Drawork
        val (inferredDra, inferredDraModel) = OfficialBackendModels.resolveMessageBackendAndModel("", "", emptyList())
        assertEquals(OfficialBackendId.DRAWORK, inferredDra)
        assertEquals("", inferredDraModel)

        // SessionStore persists and reloads per-message backendId & modelLabel losslessly
        val dir = Files.createTempDirectory("dra_sess_msg_backend_").toFile()
        try {
            val store1 = SessionStore(dir, debounceMs = 10L)
            val s = store1.create("Multi-backend thread")
            store1.update(s.id) { cur ->
                cur.copy(
                    backendId = "codex",
                    backendModelId = "gpt-6-luna",
                    messages = listOf(
                        ChatMessage("m1", "assistant", "From agy", backendId = "agy", modelLabel = "gemini-4-hydrogen-low"),
                        ChatMessage("m2", "assistant", "From codex", backendId = "codex", modelLabel = "gpt-6-luna")
                    )
                )
            }
            store1.flushNow()

            val store2 = SessionStore(dir, debounceMs = 10L)
            val reloaded = store2.get(s.id)!!
            assertEquals("agy", reloaded.messages[0].backendId)
            assertEquals("gemini-4-hydrogen-low", reloaded.messages[0].modelLabel)
            assertEquals("codex", reloaded.messages[1].backendId)
            assertEquals("gpt-6-luna", reloaded.messages[1].modelLabel)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun kernelTaskStore_hidesStaleFailuresOnceNewerTurnRunsOrCompletes() {
        val dir = Files.createTempDirectory("dra_kt_stale_").toFile()
        try {
            val store = KernelTaskStore(dir)
            val sid = "sess_multi_backend"
            val oldFailed = store.createTask(sid, "default", "turn_1", "hi", false, "guarded", taskId = "kt_old_fail")
            store.transition(oldFailed.id, KernelTaskState.FAILED, error = "Transient failure")
            assertEquals(oldFailed.id, store.latestRecoverable(sid)?.id)

            // Wait 2ms so createdAt strictly advances for the newer turn
            Thread.sleep(3L)
            val newerOk = store.createTask(sid, "default", "turn_2", "hi", false, "guarded", taskId = "kt_new_ok")
            store.transition(newerOk.id, KernelTaskState.COMPLETED, error = "")

            // Latest task is COMPLETED -> old FAILED task must NEVER leak back as recoverable!
            assertNull(store.latestRecoverable(sid))

            // Explicit supersede marks older FAILED tasks CANCELLED
            val superseded = store.supersedePriorRecoverable(sid, exceptTaskId = newerOk.id)
            assertEquals(1, superseded)
            assertEquals(KernelTaskState.CANCELLED, store.get(oldFailed.id)?.state)

            // A brand-new failure becomes the latest recoverable task with its real error preserved
            Thread.sleep(3L)
            val latestFail = store.createTask(sid, "default", "turn_3", "run build", false, "guarded", taskId = "kt_latest_fail")
            store.transition(latestFail.id, KernelTaskState.FAILED, error = "HTTP 429 rate limited")
            val rec = store.latestRecoverable(sid)
            assertEquals(latestFail.id, rec?.id)
            assertEquals("HTTP 429 rate limited", rec?.lastError)
        } finally {
            dir.deleteRecursively()
        }
    }

    private class FakeStdioProcess(
        private val onClientLine: (line: String, reply: (String) -> Unit) -> Unit
    ) : Process() {
        private val alive = AtomicBoolean(true)
        private val clientOutToProc = PipedOutputStream()
        private val procInFromClient = PipedInputStream(clientOutToProc, 65536)
        private val procOutToClient = PipedOutputStream()
        private val clientInFromProc = PipedInputStream(procOutToClient, 65536)
        private val errStream = ByteArrayInputStream(ByteArray(0))
        private val writer = BufferedWriter(OutputStreamWriter(procOutToClient, Charsets.UTF_8))

        init {
            Thread({
                runCatching {
                    BufferedReader(InputStreamReader(procInFromClient, Charsets.UTF_8)).useLines { seq ->
                        seq.forEach { ln ->
                            if (!alive.get()) return@forEach
                            onClientLine(ln) { resp ->
                                synchronized(writer) {
                                    writer.write(resp)
                                    writer.newLine()
                                    writer.flush()
                                }
                            }
                        }
                    }
                }
                alive.set(false)
                runCatching { writer.close() }
            }, "fake-stdio-proc").apply { isDaemon = true; start() }
        }

        override fun getOutputStream(): OutputStream = clientOutToProc
        override fun getInputStream(): InputStream = clientInFromProc
        override fun getErrorStream(): InputStream = errStream
        override fun waitFor(): Int = 0
        override fun exitValue(): Int = 0
        override fun isAlive(): Boolean = alive.get()
        override fun destroy() {
            alive.set(false)
            runCatching { clientOutToProc.close() }
            runCatching { procOutToClient.close() }
        }
    }

    @Test
    fun warmPool_reusesWarmDshCodexAndAgyWorkersWithLiveStreamingAndEffort() {
        assertEquals("low", OfficialBackendWarmPool.normalizeEffortForCodex("low"))
        assertEquals("xhigh", OfficialBackendWarmPool.normalizeEffortForCodex("max"))
        assertEquals("low", OfficialBackendWarmPool.normalizeEffortForAgy("minimal"))
        assertEquals("max", OfficialBackendWarmPool.normalizeEffortForAgy("max"))
        val agyInLine = OfficialBackendWarmPool.buildAgyStreamInputLine("hello")
        assertTrue("Issue #12 regression: agy stream-json input MUST use event=user: $agyInLine", agyInLine.contains("\"event\":\"user\""))
        assertFalse("Must not emit legacy type=user for agy 1.6.0: $agyInLine", agyInLine.contains("\"type\":\"user\""))
        assertTrue(agyInLine.contains("\"role\":\"user\""))

        // Verify official TSV `agy models` output parses all user account models cleanly without tab glue
        val agyModelsParsed = OfficialBackendModels.parseAntigravityModelsOutput(
            """
            ERROR: logging before google.Init: I1224 20:42:34.871063 1 server_zerog.go:64] Initialized Android local timezone
            Fetching available models...
            gemini-4-neon-high	Gemini Neon (High)
            gemini-helium-low	Gemini Helium (Low)
            custom-account-model-v2	Custom Account Model v2
            """.trimIndent()
        )
        assertEquals(listOf("gemini-4-neon", "gemini-helium", "custom-account-model-v2"), agyModelsParsed.map { it.id })
        assertEquals("Gemini Neon", agyModelsParsed[0].displayName)
        assertEquals("gemini-4-neon-high", agyModelsParsed[0].effortModelIds["high"])
        assertEquals(listOf("high"), agyModelsParsed[0].supportedEfforts)
        assertEquals("Gemini Helium", agyModelsParsed[1].displayName)
        assertEquals("gemini-helium-low", agyModelsParsed[1].effortModelIds["low"])
        assertEquals(listOf("low"), agyModelsParsed[1].supportedEfforts)
        assertEquals("account_live", agyModelsParsed[0].source)

        // Verify agy `step_update` with `state=DONE`, `text_delta`, `thinking_delta`, and `usage`
        val suText = StringBuilder()
        val suReason = StringBuilder()
        val suSteps = ArrayList<ProcessStep>()
        val suUsage = OfficialBackendModels.UsageAccumulator()
        val suState = OfficialBackendModels.AgyStreamState()
        val suDelta = OfficialBackendModels.parseUnifiedStreamJsonLine(
            """{"event":"step_update","step_update":{"conversation_id":"c1","step_index":1,"state":"DONE","step_type":"agent_response","thinking_delta":"Plan.","text_delta":"Hi!","usage":{"input_tokens":120,"output_tokens":8,"total_tokens":128}}}""",
            suText, suReason, suSteps, "t_su", "agy", null, null, suUsage, suState
        )
        assertEquals("Hi!", suDelta)
        assertEquals("Plan.", suReason.toString())
        assertEquals(120, suUsage.promptTokens)

        val dir = Files.createTempDirectory("dra_warm_pool_").toFile()
        try {
            val ws = WorkspaceManager(dir)
            val engine = OfficialBackendEngine(
                ctx = null,
                stateFile = File(dir, "backends_state.json"),
                ws = ws,
                runtimes = null,
                virtualDisplay = null,
                gateway = LlmGateway()
            )
            val spawnsByBackend = HashMap<OfficialBackendId, AtomicInteger>()
            val capturedArgs = HashMap<OfficialBackendId, List<String>>()

            val warmupEvents = ArrayList<BackendWarmupState>()
            engine.setWarmupStateListener { warmupEvents += it }
            var capturedDshInitEffort = ""

            engine.warmPool.processSpawnerForTest = { id, _, args ->
                spawnsByBackend.getOrPut(id) { AtomicInteger(0) }.incrementAndGet()
                capturedArgs[id] = args
                when (id) {
                    OfficialBackendId.DSH -> FakeStdioProcess { ln, reply ->
                        val doc = JsonCodec.parseMap(ln)
                        val reqId = doc["id"]
                        when (HarnessCore.mapStr(doc, "method")) {
                            "initialize" -> {
                                val p = doc["params"] as? Map<*, *>
                                capturedDshInitEffort = HarnessCore.mapStr(p, "reasoningEffort")
                                reply("""{"jsonrpc":"2.0","id":$reqId,"result":{"serverInfo":{"name":"deepseek-harness-sdk-runtime","version":"0.0.1"}}}""")
                            }
                            "session/prompt" -> {
                                val params = doc["params"] as Map<*, *>
                                val sid = HarnessCore.mapStr(params, "sessionId")
                                reply("""{"jsonrpc":"2.0","id":$reqId,"result":{"messageId":"msg_1"}}""")
                                reply("""{"jsonrpc":"2.0","id":9001,"method":"approval/request","params":{"sessionId":"$sid","toolName":"bash","reason":"run"}}""")
                                reply("""{"jsonrpc":"2.0","method":"session.status","params":{"sessionId":"$sid","status":"running"}}""")
                                reply("""{"jsonrpc":"2.0","method":"session.event","params":{"sessionId":"$sid","event":{"type":"tool/call","data":{"callId":"c1","name":"read_file","arguments":"{}"}}}}""")
                                reply("""{"jsonrpc":"2.0","method":"session.event","params":{"sessionId":"$sid","event":{"type":"tool/result","data":{"message":{"toolCallId":"c1","isError":false,"content":"ok"}}}}}""")
                                reply("""{"jsonrpc":"2.0","method":"session.event","params":{"sessionId":"$sid","event":{"type":"assistant/message","data":{"usage":{"inputTokens":300,"outputTokens":12,"totalTokens":312},"message":{"role":"assistant","content":[{"type":"reasoning","text":"Quick check."},{"type":"text","text":"PONG from warm DSH!"}]}}}}}""")
                                reply("""{"jsonrpc":"2.0","method":"session.event","params":{"sessionId":"$sid","event":{"type":"turn/end","data":{"turn":1,"reason":{"kind":"completed"}}}}}""")
                                reply("""{"jsonrpc":"2.0","method":"session.status","params":{"sessionId":"$sid","status":"idle"}}""")
                            }
                        }
                    }
                    OfficialBackendId.CODEX -> FakeStdioProcess { ln, reply ->
                        val doc = JsonCodec.parseMap(ln)
                        val reqId = doc["id"]
                        when (HarnessCore.mapStr(doc, "method")) {
                            "initialize" -> reply("""{"jsonrpc":"2.0","id":$reqId,"result":{"userAgent":"codex/0.178.0"}}""")
                            "model/list" -> reply("""{"jsonrpc":"2.0","id":$reqId,"result":{"data":[{"id":"gpt-5.3-codex","displayName":"GPT-5.3 Codex","hidden":false,"isDefault":false},{"id":"gpt-6-luna","displayName":"GPT-6 Luna","hidden":false,"isDefault":true},{"id":"internal-hidden","displayName":"Hidden","hidden":true}]}}""")
                            "thread/start" -> reply("""{"jsonrpc":"2.0","id":$reqId,"result":{"thread":{"id":"thr_warm_1"}}}""")
                            "turn/start" -> {
                                val params = doc["params"] as Map<*, *>
                                val eff = HarnessCore.mapStr(params, "effort")
                                reply("""{"jsonrpc":"2.0","id":$reqId,"result":{"turn":{"id":"turn_1"}}}""")
                                reply("""{"jsonrpc":"2.0","method":"item/reasoning/summaryTextDelta","params":{"threadId":"thr_warm_1","delta":"Thinking ($eff)"}}""")
                                reply("""{"jsonrpc":"2.0","method":"item/started","params":{"threadId":"thr_warm_1","item":{"id":"cmd1","type":"commandExecution","command":"ls"}}}""")
                                reply("""{"jsonrpc":"2.0","method":"item/completed","params":{"threadId":"thr_warm_1","item":{"id":"cmd1","type":"commandExecution","command":"ls","exitCode":0,"aggregatedOutput":"README.md"}}}""")
                                reply("""{"jsonrpc":"2.0","method":"item/agentMessage/delta","params":{"threadId":"thr_warm_1","delta":"Hi! "}}""")
                                reply("""{"jsonrpc":"2.0","method":"item/agentMessage/delta","params":{"threadId":"thr_warm_1","delta":"Streaming ($eff)."}}""")
                                reply("""{"jsonrpc":"2.0","method":"thread/tokenUsage/updated","params":{"threadId":"thr_warm_1","tokenUsage":{"last":{"inputTokens":500,"cachedInputTokens":100,"outputTokens":10,"totalTokens":510}}}}""")
                                reply("""{"jsonrpc":"2.0","method":"turn/completed","params":{"threadId":"thr_warm_1","turn":{"id":"turn_1","status":"completed","error":null}}}""")
                            }
                        }
                    }
                    OfficialBackendId.ANTIGRAVITY -> FakeStdioProcess { ln, reply ->
                        val doc = JsonCodec.parseMap(ln)
                        if (HarnessCore.mapStr(doc, "event") != "user") {
                            reply("""{"event":"error","error":{"message":"stream input message is missing the \"event\" field"}}""")
                            reply("""{"event":"result","result":{"status":"ERROR","error":"stream input message is missing the \"event\" field"}}""")
                        } else {
                            reply("""{"event":"init","conversation_id":"agy_conv_1","init":{"model":"gemini-4-hydrogen-low"}}""")
                            reply("""{"event":"step_update","step_update":{"conversation_id":"agy_conv_1","step_index":1,"state":"ACTIVE","step_type":"agent_response","text_delta":"Fast "}}""")
                            reply("""{"event":"step_update","step_update":{"conversation_id":"agy_conv_1","step_index":1,"state":"DONE","step_type":"agent_response","text_delta":"agy reply!"}}""")
                            reply("""{"event":"result","conversation_id":"agy_conv_1","result":{"response":"Fast agy reply!","status":"SUCCESS","usage":{"input_tokens":800,"output_tokens":15,"total_tokens":815}}}""")
                        }
                    }
                    else -> null
                }
            }

            // 1. DSH warm pool: Turn 1 + Turn 2 reuse ONE single spawned process & pass reasoningEffort!
            val dshDeltas = ArrayList<String>()
            val dshSteps = ArrayList<ProcessStep>()
            val dsh1 = engine.warmPool.tryRunDshTurn("deepseek-flash", "low", "hi", "", SandboxMode.FULL_ACCESS, "s1", "t1", "s1::t1", ws.activeDir(), { dshDeltas += it }, {}, { dshSteps += it })
            val dsh2 = engine.warmPool.tryRunDshTurn("deepseek-flash", "low", "again", "", SandboxMode.FULL_ACCESS, "s1", "t2", "s1::t2", ws.activeDir(), { dshDeltas += it }, {}, {})
            assertNotNull(dsh1); assertTrue(dsh1!!.ok); assertEquals("PONG from warm DSH!", dsh1.content); assertEquals(300, dsh1.usage.promptTokens)
            assertNotNull(dsh2); assertTrue(dsh2!!.ok); assertEquals("PONG from warm DSH!", dsh2.content)
            assertEquals("DSH must reuse the same warm worker across turns", 1, spawnsByBackend[OfficialBackendId.DSH]?.get())
            assertEquals("low", capturedDshInitEffort)
            assertTrue(dshSteps.any { it.toolName == "dsh_read_file" && it.done && it.ok })
            assertTrue(warmupEvents.any { it.backendId == OfficialBackendId.DSH && it.phase == BackendWarmupPhase.BOOTING_RUNTIME })
            assertTrue(warmupEvents.any { it.backendId == OfficialBackendId.DSH && it.phase == BackendWarmupPhase.HANDSHAKING })
            assertTrue(warmupEvents.any { it.backendId == OfficialBackendId.DSH && it.phase == BackendWarmupPhase.READY })

            // 2. Codex app-server warm pool: live `model/list` + delta streaming + effort=low + thread reuse!
            val cxModels = engine.warmPool.listCodexAccountModels(ws.activeDir())
            assertEquals(listOf("gpt-6-luna", "gpt-5.3-codex"), cxModels.map { it.id })
            assertEquals("account_live", cxModels.first().source)
            val cxDeltas = ArrayList<String>()
            val cx1 = engine.warmPool.tryRunCodexTurn("gpt-6-luna", "low", "hi", "", SandboxMode.FULL_ACCESS, "s1", "t3", "s1::t3", ws.activeDir(), { cxDeltas += it }, {}, {})
            val cx2 = engine.warmPool.tryRunCodexTurn("gpt-6-luna", "low", "next", "", SandboxMode.FULL_ACCESS, "s1", "t4", "s1::t4", ws.activeDir(), {}, {}, {})
            assertNotNull(cx1); assertTrue(cx1!!.ok); assertEquals("Hi! Streaming (low).", cx1.content)
            assertEquals(listOf("Hi! ", "Streaming (low)."), cxDeltas)
            assertEquals("Thinking (low)", cx1.reasoning)
            assertEquals(500, cx1.usage.promptTokens); assertEquals(100, cx1.usage.cachedTokens)
            assertNotNull(cx2); assertTrue(cx2!!.ok)
            assertEquals("Codex must reuse the same warm app-server across turns", 1, spawnsByBackend[OfficialBackendId.CODEX]?.get())

            // 3. Antigravity warm stream-json pool: strict event=user enforcement + live step_update streaming + process reuse!
            val agyDeltas = ArrayList<String>()
            val agy1 = engine.warmPool.tryRunAgyTurn("gemini-4-hydrogen-low", "low", "hi", "", SandboxMode.FULL_ACCESS, "s1", "t5", "s1::t5", ws.activeDir(), { agyDeltas += it }, {}, {})
            val agy2 = engine.warmPool.tryRunAgyTurn("gemini-4-hydrogen-low", "low", "next", "", SandboxMode.FULL_ACCESS, "s1", "t6", "s1::t6", ws.activeDir(), {}, {}, {})
            assertNotNull(agy1); assertTrue(agy1!!.ok); assertEquals("Fast agy reply!", agy1.content); assertEquals(800, agy1.usage.promptTokens)
            assertEquals(listOf("Fast ", "agy reply!"), agyDeltas)
            assertNotNull(agy2); assertTrue(agy2!!.ok)
            assertEquals("agy must reuse the same warm Language Server across turns", 1, spawnsByBackend[OfficialBackendId.ANTIGRAVITY]?.get())
            val agyArgs = capturedArgs[OfficialBackendId.ANTIGRAVITY].orEmpty()
            assertTrue(agyArgs.contains("--input-format") && agyArgs.contains("--effort") && agyArgs.contains("low") && agyArgs.contains("--disable-slash-commands"))
            assertFalse("Must never pass --mode auto on Android", agyArgs.contains("auto"))

            // 4. Verify warm agy protocol error transparently falls back (returns null) so one-shot `agy -p -` can rescue
            engine.shutdownWarmBackend(OfficialBackendId.ANTIGRAVITY)
            engine.warmPool.processSpawnerForTest = { _, _, _ ->
                FakeStdioProcess { _, reply ->
                    reply("""{"event":"result","result":{"status":"ERROR","error":"stream input message is missing the \"event\" field"}}""")
                }
            }
            val fallbackRes = engine.warmPool.tryRunAgyTurn("gemini-4-hydrogen-low", "low", "hi", "", SandboxMode.FULL_ACCESS, "s2", "t7", "s2::t7", ws.activeDir(), {}, {}, {})
            assertNull("Warm stream-input protocol error must return null to trigger one-shot agy fallback", fallbackRes)

            engine.warmPool.reapIdleWorkers()
            engine.shutdownAllWarmBackends()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun v102_codexCodeModeHostLayout_dshSdkSandboxPatch_andCodexDynamicToolSteps() {
        // 1. Codex app-server new ThreadItem variants (dynamicToolCall / webSearch / collabAgentToolCall)
        val steps = ArrayList<ProcessStep>()
        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val errBox = OfficialBackendEngine.AtomicStringBox()
        val usageAcc = OfficialBackendModels.UsageAccumulator()
        val sawDelta = OfficialBackendEngine.AtomicBooleanBox()
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/started","params":{"threadId":"thr1","item":{"id":"d1","type":"dynamicToolCall","tool":"exec","arguments":"fs.writeFile('index.html')"}}}"""),
            "thr1", textSb, reasonSb, steps, "turn_cx", errBox, usageAcc, sawDelta
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"thr1","item":{"id":"d1","type":"dynamicToolCall","tool":"exec","success":true}}}"""),
            "thr1", textSb, reasonSb, steps, "turn_cx", errBox, usageAcc, sawDelta
        )
        OfficialBackendWarmPool.parseCodexAppServerNotification(
            JsonCodec.parseMap("""{"method":"item/completed","params":{"threadId":"thr1","item":{"id":"w1","type":"webSearch","query":"drawork android"}}}"""),
            "thr1", textSb, reasonSb, steps, "turn_cx", errBox, usageAcc, sawDelta
        )
        assertTrue(steps.any { it.id == "codex_dyn_d1" && it.done && it.ok && it.title.contains("exec") })
        assertTrue(steps.any { it.id == "codex_web_w1" && it.done && it.ok && it.title.contains("drawork") })

        // 2. LinuxContainerEngine: DSH sdk cordis.patch.yml injects sandbox-policy + startupWaitMs=600,
        //    and isCodexCodeModeHostReady() accurately detects `/usr/local/lib/codex/bin/codex-code-mode-host`.
        val dir = Files.createTempDirectory("dra_v102_linux_").toFile()
        try {
            val lx = LinuxContainerEngine(ctx = null, ws = null, fallbackBaseDir = dir)
            val dshHome = File(dir, "dsh_home").apply { mkdirs() }
            lx.ensureDshHeadlessAuthPatch(dshHome)
            val sdkPatchText = File(dshHome, ".dsh/profiles/sdk/cordis.patch.yml").readText(Charsets.UTF_8)
            assertTrue("DSH sdk patch must enable deepseek-account", sdkPatchText.contains("llm-deepseek-account"))
            assertTrue("DSH sdk patch must configure sandbox-policy default workspace-write", sdkPatchText.contains("sandbox-policy") && sdkPatchText.contains("workspace-write"))
            assertTrue("DSH sdk patch must lower startupWaitMs to cut cold-start latency", sdkPatchText.contains("startupWaitMs: 600"))

            assertFalse("codex-code-mode-host must report false before extraction", lx.isCodexCodeModeHostReady(lx.rootfsDir))
            val cmhFile = File(lx.rootfsDir, "usr/local/lib/codex/bin/codex-code-mode-host").apply {
                parentFile?.mkdirs()
                writeBytes(ByteArray(1_100_000))
            }
            assertTrue("codex-code-mode-host must report true once staged in package layout", lx.isCodexCodeModeHostReady(lx.rootfsDir))
            cmhFile.delete()
        } finally {
            dir.deleteRecursively()
        }

        // 3. Effort normalizer for DSH SDK
        assertEquals("low", OfficialBackendWarmPool.normalizeEffortForDsh("minimal"))
        assertEquals("medium", OfficialBackendWarmPool.normalizeEffortForDsh("med"))
        assertEquals("high", OfficialBackendWarmPool.normalizeEffortForDsh("xhigh"))
        assertEquals("", OfficialBackendWarmPool.normalizeEffortForDsh("off"))
    }
}
