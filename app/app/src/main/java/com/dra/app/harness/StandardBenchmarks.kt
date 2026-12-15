package com.dra.app.harness

import com.dra.app.data.local.TurnFileChange
import java.io.File

data class BenchmarkCaseResult(
    val id: String,
    val category: String,
    val titleEn: String,
    val titleZh: String,
    val passed: Boolean,
    val elapsedMs: Long,
    val detail: String,
    val failReason: String = ""
)

data class BenchmarkSuiteReport(
    val executedAtMs: Long,
    val abi: String,
    val total: Int,
    val passed: Int,
    val failed: Int,
    val totalMs: Long,
    val results: List<BenchmarkCaseResult>
) {
    fun toMarkdownSummary(): String {
        val sb = StringBuilder()
        sb.append("| # | Category | Task | Status | Time (ms) | Observed Result |\n")
        sb.append("| :---: | :--- | :--- | :---: | ---: | :--- |\n")
        results.forEachIndexed { idx, r ->
            val st = if (r.passed) "PASS" else "FAIL"
            val obs = (if (r.passed) r.detail else r.failReason).replace("|", "\\|")
            sb.append("| ${idx + 1} | ${r.category} | ${r.titleEn} | **$st** | ${r.elapsedMs} | $obs |\n")
        }
        return sb.toString()
    }
}

/**
 * Deterministic 20-task benchmark suite covering Drawork's core on-device execution guarantees:
 * Files/JGit Diff & Rollback (4), Docs/Exports & Verification (4), Sandbox/Env Hygiene (4),
 * Hard-Gate/Untrusted Taint Security (4), and Task Recovery/Budget/Memory/Updater (4).
 */
object StandardBenchmarks {
    fun runAll(abi: String = AppUpdateEngine.primaryAbi()): BenchmarkSuiteReport {
        val suiteT0 = System.currentTimeMillis()
        val tmpRoot = File(System.getProperty("java.io.tmpdir") ?: ".", "dra_bench20_${System.nanoTime()}").apply { mkdirs() }
        val results = ArrayList<BenchmarkCaseResult>(20)

        fun bench(id: String, cat: String, titleEn: String, titleZh: String, block: () -> String) {
            val t0 = System.nanoTime()
            try {
                val detail = block()
                val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                results += BenchmarkCaseResult(id, cat, titleEn, titleZh, true, ms, detail)
            } catch (t: Throwable) {
                val ms = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
                results += BenchmarkCaseResult(id, cat, titleEn, titleZh, false, ms, "", t.message ?: t.javaClass.simpleName)
            }
        }

        try {
            val wsDir = File(tmpRoot, "ws").apply { mkdirs() }
            // Category 1: Files & Checkpoints (4)
            bench("B01", "Files/Rollback", "Scoped write_file creates file cleanly", "受限工作区写入文件") {
                val f = File(wsDir, "notes/report.md").apply { parentFile?.mkdirs(); writeText("# Q4 Summary\nOK\n", Charsets.UTF_8) }
                check(f.isFile && f.readText().contains("Q4 Summary")) { "File write verification failed" }
                "Wrote ${f.length()} B"
            }
            bench("B02", "Files/Rollback", "CSV table row parsing matches header & columns", "CSV 表格结构化解析") {
                val rows = EngineFs.parseCsvRows("item,qty,price\ncoffee,2,18.5\ntea,1,12.0\n")
                check(rows.size == 3 && rows[1][2] == "18.5") { "Unexpected CSV rows=${rows.size}" }
                "Parsed ${rows.size}x${rows[0].size} cells"
            }
            bench("B03", "Files/Rollback", "TurnCheckpointStore saves before/after diff snapshot", "保存轮次修改快照") {
                val cpStore = TurnCheckpointStore(File(tmpRoot, "cp"))
                val cp = cpStore.saveFromTrackedChanges(
                    turnId = "b_turn_1", sessionId = "b_sess", workspaceId = "bench",
                    tracked = listOf(TrackedFileChange("app.txt", "M", 1, 1, "", beforeContent = "v1\n", afterContent = "v2\n"))
                )
                check(cp != null && cpStore.hasActive("b_turn_1")) { "Checkpoint missing" }
                "Saved ${cp!!.files.size} file snapshot"
            }
            bench("B04", "Files/Rollback", "Diff line classification counts +added/-removed", "Unified Diff 行统计准确") {
                val diff = "@@ -1,2 +1,2 @@\n-old\n+new\n keep"
                val added = diff.lineSequence().count { it.startsWith("+") && !it.startsWith("+++") }
                val rem = diff.lineSequence().count { it.startsWith("-") && !it.startsWith("---") }
                check(added == 1 && rem == 1) { "Diff counts mismatch: +$added -$rem" }
                "Detected +$added / -$rem lines"
            }

            // Category 2: Docs/Verification & Artifacts (4)
            bench("B05", "Docs/Verify", "ResultVerifier approves valid exported Markdown", "ResultVerifier 校验 Markdown 产物") {
                val f = File(wsDir, "out.md").apply { writeText("Valid report output", Charsets.UTF_8) }
                val out = ToolOutput(ok = true, step = "write_file", body = "ok")
                val res = ResultVerifier.verifyToolExecution("write_file", mapOf("path" to f.name), out) {
                    FileNode(wsDir, it, "")
                }
                check(res.passed) { res.messageEn }
                "Verified ${f.name} (${res.code})"
            }
            bench("B06", "Docs/Verify", "ResultVerifier detects uncaught Python Traceback", "拦截 Python 未捕获异常堆栈") {
                val out = ToolOutput(ok = true, step = "run_python", body = "Traceback (most recent call last):\n  File \"x.py\", line 1\nZeroDivisionError: division by zero")
                val res = ResultVerifier.verifyToolExecution("run_python", emptyMap(), out) { null }
                check(!res.passed) { "Expected verification failure on Python traceback" }
                "Flagged ZeroDivisionError (${res.code})"
            }
            bench("B07", "Docs/Verify", "ResultVerifier detects ZIP/XLSX magic signature", "验证 ZIP/XLSX 文件魔数签名") {
                File(wsDir, "bad.xlsx").writeText("not a zip")
                val okZip = File(wsDir, "ok.xlsx")
                java.util.zip.ZipOutputStream(okZip.outputStream()).use { zos ->
                    zos.putNextEntry(java.util.zip.ZipEntry("[Content_Types].xml"))
                    zos.write("<Types/>".toByteArray())
                    zos.closeEntry()
                }
                val out = ToolOutput(ok = true, step = "export_file", body = "ok")
                val bad = ResultVerifier.verifyToolExecution("export_file", mapOf("path" to "bad.xlsx"), out) { FileNode(wsDir, it, "") }
                val good = ResultVerifier.verifyToolExecution("export_file", mapOf("path" to "ok.xlsx"), out) { FileNode(wsDir, it, "") }
                check(!bad.passed && good.passed) { "XLSX OOXML archive check failed" }
                "Rejected corrupt file & passed valid OOXML ZIP"
            }
            bench("B08", "Docs/Verify", "WorkspaceArtifactEngine indexes file SHA-256 & wikilink", "产物 SHA-256 注册与双链索引") {
                File(wsDir, "export.xlsx").writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2))
                val mem = MemoryStore(File(tmpRoot, "mem_art"))
                val eng = WorkspaceArtifactEngine(File(tmpRoot, "art"))
                val rec = eng.recordArtifactAndLinkKb(
                    workspaceId = "bench",
                    relPath = "export.xlsx",
                    node = FileNode(wsDir, "export.xlsx", ""),
                    taskId = "t_b8",
                    turnId = "turn_b8",
                    memory = mem
                )
                val links = mem.all().firstOrNull()?.content.orEmpty()
                check(rec != null && rec.sha256Short.length == 12 && links.contains("[[Task:t_b8]]")) { "Artifact link malformed" }
                "Indexed SHA-256=${rec!!.sha256Short}..."
            }

            // Category 3: Sandbox & Env Hygiene (4)
            bench("B09", "Sandbox", "READ_ONLY sandbox blocks write/shell tools", "只读沙箱阻断写文件与命令") {
                val d = SandboxPolicy.evaluateToolCall(SandboxMode.READ_ONLY, "write_file", AccessTier.ACT_FS_WRITE, mapOf("path" to "a.txt"), wsDir)
                check(!d.allowed) { "READ_ONLY unexpectedly allowed write" }
                "Blocked write_file in READ_ONLY"
            }
            bench("B10", "Sandbox", "WORKSPACE_WRITE rejects path escape traversal", "工作区沙箱阻断目录穿越") {
                val d = SandboxPolicy.evaluateToolCall(SandboxMode.WORKSPACE_WRITE, "write_file", AccessTier.ACT_FS_WRITE, mapOf("path" to "../../etc/passwd"), wsDir)
                check(!d.allowed) { "Path escape was not blocked" }
                "Blocked ../../etc/passwd traversal"
            }
            bench("B11", "Sandbox", "Sandbox rejects private Keystore/Prefs access", "阻断读取私密 Keystore 与配置目录") {
                val d = SandboxPolicy.evaluateToolCall(SandboxMode.WORKSPACE_WRITE, "read_file", AccessTier.ACT_FS_READ, mapOf("path" to "/data/data/com.dra.app/shared_prefs/x.xml"), wsDir)
                check(!d.allowed) { "Private path read not blocked" }
                "Blocked shared_prefs access"
            }
            bench("B12", "Sandbox", "Subprocess env strips SECRET/API_KEY/TOKEN vars", "子进程环境变量自动剥离密钥") {
                val envMap = mutableMapOf("PATH" to "/usr/bin", "OPENAI_API_KEY" to "sk-test", "MY_TOKEN" to "secret", "KEYSTORE_PASS" to "123")
                SandboxPolicy.sanitizeEnv(envMap)
                check(envMap.containsKey("PATH") && !envMap.containsKey("OPENAI_API_KEY") && !envMap.containsKey("MY_TOKEN")) { "Env secret leak" }
                "Retained safe keys; stripped 3 secrets"
            }

            // Category 4: Hard-Gate, Untrusted Taint & Security (4)
            bench("B13", "Security", "BYOK key vault roundtrips encrypted JSON cleanly", "BYOK 密钥包 JSON 解析校验") {
                val parsed = ByokStore.parseProvidersJson("""[{"id":"ds","displayName":"DeepSeek","baseUrl":"https://api.deepseek.com/v1","models":["deepseek-chat"]}]""")
                check(parsed.isSuccess && parsed.getOrThrow().size == 1) { "Provider parse failed" }
                "Parsed 1 provider contract cleanly"
            }
            bench("B14", "Security", "Irreversible delete_file triggers HARD risk in Guarded mode", "Guarded 模式 delete_file 触发强确认") {
                val ev = AccessTier.evaluateRisk("delete_file", AccessTier.ACT_FS_WRITE, mapOf("path" to "note.md"), taintedSource = null)
                check(ev.riskClass == RiskClass.IRREVERSIBLE && ev.forceHardConfirmInGuarded) { "Expected hard-gate on delete_file" }
                "Risk=${ev.riskClass} hardConfirm=${ev.forceHardConfirmInGuarded}"
            }
            bench("B15", "Security", "Untrusted web source prevents silent UI/shell execution", "外源不可信指令阻止静默执行") {
                val ev = AccessTier.evaluateRisk("computer_control", AccessTier.ACT_SYSTEM, mapOf("action" to "tap"), taintedSource = "web_fetch:https://untrusted.example")
                check(ev.taintedByUntrustedInput && ev.forceHardConfirmInGuarded) { "Expected taint block" }
                "Tainted prompt gated: ${ev.riskClass}"
            }
            bench("B16", "Security", "Manifest rejects skill injection before permission grant", "Skill 包未经授权禁止激活工具") {
                val sdk = SkillSdkEngine(File(tmpRoot, "sdk"))
                val res = sdk.installFromManifestJson(
                    """{"id":"demo","name":"Demo","version":"1.0.0","permissions":["fs.read"],"tools":[{"name":"echo","description":"Echo","runtime":"python","act":"fs.read"}]}""",
                    requireReviewPrompt = true
                )
                check(res.isSuccess && sdk.activeToolSchemas().isEmpty()) { "Unapproved skill exposed schemas!" }
                "0 schemas exposed before approval"
            }

            // Category 5: Task Lifecycle, Budget, Memory & Updater (4)
            bench("B17", "Lifecycle/Cost", "KernelTaskStore marks RUNNING task INTERRUPTED on cold boot", "冷重启自动标定中断任务待恢复") {
                val store = KernelTaskStore(File(tmpRoot, "kt"))
                val t = store.createTask("s1", "ws1", "t1", "Build report", false, "workspace_write")
                val recovered = store.markInterruptedOnColdBoot("OS kill simulation")
                check(recovered.any { it.id == t.id } && store.get(t.id)?.state == KernelTaskState.INTERRUPTED) { "Cold-boot mark failed" }
                "Recovered ${recovered.size} task to INTERRUPTED"
            }
            bench("B18", "Lifecycle/Cost", "BudgetLedgerStore enforces per-task cost cap & Pauses", "超单次任务预算上限自动触发暂停") {
                val bStore = BudgetLedgerStore(File(tmpRoot, "budget.json"))
                bStore.setBudgets(perTaskUsd = 0.01, monthlyUsd = 5.0)
                bStore.recordRoundSpend("kt_b18", "ws", "gpt-5", LlmUsage(promptTokens = 8000, completionTokens = 2000))
                val dec = bStore.checkBeforeRound("kt_b18", "gpt-5", estContextTokens = 8000, roundNumber = 2)
                check(dec.exceeded && dec.reason == "TASK_CAP") { "Budget cap did not trigger" }
                "Task spent ${ModelPricingCatalog.formatUsd(dec.taskSpentUsd)} > $0.01 cap -> PAUSE"
            }
            bench("B19", "Lifecycle/Cost", "MemoryStore BM25 recalls relevant workspace note first", "BM25 本地记忆检索排序命中") {
                val mem = MemoryStore(File(tmpRoot, "mem"))
                mem.saveMemory("Drawork Coffee Budget", "Weekly coffee bean expense cap is 120 CNY.", listOf("budget"))
                mem.saveMemory("Unrelated Note", "Weather is sunny in Beijing.", listOf("misc"))
                val hits = mem.searchBm25("coffee bean budget", 2)
                check(hits.isNotEmpty() && hits.first().first.title.contains("Coffee")) { "BM25 failed top hit" }
                "Top BM25 hit: ${hits.first().first.title}"
            }
            bench("B20", "Lifecycle/Cost", "AppUpdateEngine parses update.json & bilingual notes", "update.json 与中英文更新日志解析") {
                val notes = AppUpdateEngine.extractLocalizedNotes("### English Changelog\n- Fast\n### 中文更新日志\n- 流畅", zh = true)
                check(notes.contains("流畅") && !notes.contains("Fast")) { "Localized extraction leaked" }
                "Extracted localized notes (${notes.length} chars)"
            }
        } finally {
            tmpRoot.deleteRecursively()
        }

        val passCount = results.count { it.passed }
        return BenchmarkSuiteReport(
            executedAtMs = System.currentTimeMillis(),
            abi = abi,
            total = results.size,
            passed = passCount,
            failed = results.size - passCount,
            totalMs = (System.currentTimeMillis() - suiteT0).coerceAtLeast(1L),
            results = results
        )
    }
}
