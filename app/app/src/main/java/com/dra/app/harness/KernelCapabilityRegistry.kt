package com.dra.app.harness

/**
 * Declarative descriptor for a single kernel-owned capability exposed uniformly across:
 * - Native BYOK/Drule OpenAI function schemas (`toOpenAiSchemas`)
 * - Loopback Streamable HTTP MCP server (`toMcpToolList`)
 * - One-shot CLI shim `drawork-ctl` manifest (`toCtlManifest`)
 */
data class KernelCapability(
    val name: String,
    val category: String,
    val riskClass: RiskClass,
    val minTier: SandboxMode,
    val readOnlySafe: Boolean,
    val druleChatOnly: Boolean,
    val descZh: String,
    val descEn: String,
    val inputSchema: Map<String, Any>,
    val handlerKey: String
)

/**
 * Single source of truth for Drawork's kernel capability roster (68 unique tools).
 *
 * All GitHub zero-config tools, calendar/space/connector readers, web/media readers,
 * and file/git inspection tools are explicitly marked `readOnlySafe = true` so they
 * execute cleanly under `SandboxMode.READ_ONLY`.
 */
object KernelCapabilityRegistry {
    const val VERSION = "1.4.1"

    private fun sProp(desc: String) = mapOf("type" to "string", "description" to desc)
    private fun iProp(desc: String) = mapOf("type" to "integer", "description" to desc)
    private fun bProp(desc: String) = mapOf("type" to "boolean", "description" to desc)
    private fun objProp(desc: String) = mapOf("type" to "object", "description" to desc)
    private fun arrProp(desc: String) = mapOf("type" to "array", "description" to desc)

    private fun schema(
        props: Map<String, Any> = emptyMap(),
        required: List<String> = emptyList()
    ): Map<String, Any> = linkedMapOf(
        "type" to "object",
        "properties" to props,
        "required" to required
    )

    private val CORE_ALL: List<KernelCapability> = listOf(
        // ── Files & Git (11) ─────────────────────────────────────────────────
        KernelCapability(
            name = "read_file", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取工作区文本、Word、Excel 或 PDF 文件内容。",
            descEn = "Read text, docx, xlsx, or pdf file content from the active workspace.",
            inputSchema = schema(mapOf("path" to sProp("Relative workspace path"), "offset" to iProp("Start line (1-based)"), "limit" to iProp("Line count")), listOf("path")),
            handlerKey = "fs.read_file"
        ),
        KernelCapability(
            name = "write_file", category = "file", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "新建、覆盖或追加写入工作区文件并自动记录 Diff 快照。",
            descEn = "Create, overwrite, or append to a workspace file with automatic diff tracking.",
            inputSchema = schema(mapOf("path" to sProp("Target file path"), "content" to sProp("Full content"), "append" to bProp("Append mode")), listOf("path", "content")),
            handlerKey = "fs.write_file"
        ),
        KernelCapability(
            name = "edit_file", category = "file", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "精确替换工作区文件中的指定文本片段并记录 Diff。",
            descEn = "Replace an exact text snippet inside a workspace file with diff tracking.",
            inputSchema = schema(mapOf("path" to sProp("File path"), "old_str" to sProp("Exact text to replace"), "new_str" to sProp("Replacement text")), listOf("path", "old_str", "new_str")),
            handlerKey = "fs.edit_file"
        ),
        KernelCapability(
            name = "delete_file", category = "file", riskClass = RiskClass.IRREVERSIBLE,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "删除工作区中的指定文件或目录（不可逆，需 Sentinel 审批）。",
            descEn = "Delete a file or directory in the active workspace (irreversible; requires Sentinel approval).",
            inputSchema = schema(mapOf("path" to sProp("Path to delete")), listOf("path")),
            handlerKey = "fs.delete_file"
        ),
        KernelCapability(
            name = "move_file", category = "file", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "移动或重命名工作区中的文件或目录。",
            descEn = "Move or rename a file or folder inside the active workspace.",
            inputSchema = schema(mapOf("src" to sProp("Source path"), "dst" to sProp("Destination path"), "overwrite" to bProp("Overwrite if exists")), listOf("src", "dst")),
            handlerKey = "fs.move_file"
        ),
        KernelCapability(
            name = "list_dir", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出工作区目录内的文件与子文件夹。",
            descEn = "List files and folders inside a workspace directory.",
            inputSchema = schema(mapOf("path" to sProp("Directory path (blank = root)"))),
            handlerKey = "fs.list_dir"
        ),
        KernelCapability(
            name = "search_text", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "在工作区文件中按关键字或正则进行全文检索。",
            descEn = "Search across workspace files using plain text or regex.",
            inputSchema = schema(mapOf("query" to sProp("Text or regex"), "path" to sProp("Optional subfolder")), listOf("query")),
            handlerKey = "fs.search_text"
        ),
        KernelCapability(
            name = "diff", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "查看当前会话产生的所有文件 Unified Diff。",
            descEn = "Show unified diffs for session file changes.",
            inputSchema = schema(mapOf("path" to sProp("Optional file path filter"))),
            handlerKey = "fs.diff"
        ),
        KernelCapability(
            name = "git_status", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "使用内置 JGit 查看工作区仓库变更状态。",
            descEn = "Inspect git working tree status via built-in JGit.",
            inputSchema = schema(),
            handlerKey = "git.status"
        ),
        KernelCapability(
            name = "git_diff", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "使用内置 JGit 查看工作区代码差异。",
            descEn = "Inspect git diff via built-in JGit.",
            inputSchema = schema(),
            handlerKey = "git.diff"
        ),
        KernelCapability(
            name = "git_log", category = "file", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取工作区最近若干条 Git 提交历史。",
            descEn = "Inspect recent git commit history via built-in JGit.",
            inputSchema = schema(mapOf("limit" to iProp("Number of commits"))),
            handlerKey = "git.log"
        ),

        // ── Docs & Tables (2) ────────────────────────────────────────────────
        KernelCapability(
            name = "read_table", category = "doc", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取工作区 CSV/TSV/XLSX 表格并转为结构化行列预览。",
            descEn = "Read CSV/TSV/XLSX table in the active Drawork workspace.",
            inputSchema = schema(mapOf("path" to sProp("Spreadsheet path"), "sheet" to sProp("Optional sheet filter"), "limit" to iProp("Max rows")), listOf("path")),
            handlerKey = "fs.read_table"
        ),
        KernelCapability(
            name = "export_file", category = "doc", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "导出结构化 CSV/XLSX/DOCX/PDF/Markdown 文件到当前工作区。",
            descEn = "Export structured CSV/XLSX/DOCX/PDF/MD file into the active workspace.",
            inputSchema = schema(mapOf("path" to sProp("Output file path"), "format" to sProp("csv | xlsx | docx | pdf | md"), "content" to sProp("Document text")), listOf("path", "content")),
            handlerKey = "fs.export_file"
        ),

        // ── Data & Compute (5) ───────────────────────────────────────────────
        KernelCapability(
            name = "run_python", category = "data", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "在内嵌 CPython 3.13 运行时中执行 Python 脚本。",
            descEn = "Run code in Drawork's embedded CPython 3.13 JNI runtime.",
            inputSchema = schema(mapOf("code" to sProp("Python code"), "path" to sProp("Optional CSV/JSON path"), "text" to sProp("Optional input text")), listOf("code")),
            handlerKey = "runtime.python"
        ),
        KernelCapability(
            name = "run_js", category = "data", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "在内嵌 Node.js 26（Javet V8）运行时中执行 JavaScript。",
            descEn = "Run JavaScript in Drawork's embedded Node.js 26 (Javet V8) runtime.",
            inputSchema = schema(mapOf("code" to sProp("JavaScript code"), "text" to sProp("Optional input text")), listOf("code")),
            handlerKey = "runtime.js"
        ),
        KernelCapability(
            name = "shell", category = "data", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "在受控工作区中运行 Android shell / toybox 命令。",
            descEn = "Execute a shell command inside the active workspace.",
            inputSchema = schema(mapOf("cmd" to sProp("Shell command")), listOf("cmd")),
            handlerKey = "runtime.shell"
        ),
        KernelCapability(
            name = "now", category = "data", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "获取设备当前本地时间、星期、时区与毫秒时间戳。",
            descEn = "Get current device time, weekday, timezone, and epoch milliseconds.",
            inputSchema = schema(),
            handlerKey = "util.now"
        ),
        KernelCapability(
            name = "calc", category = "data", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "精确计算四则运算、括号、幂次与百分比表达式。",
            descEn = "Evaluate an arithmetic expression accurately.",
            inputSchema = schema(mapOf("expr" to sProp("Math expression, e.g. (1280*12%)+45")), listOf("expr")),
            handlerKey = "util.calc"
        ),

        // ── Web & Media (5) ──────────────────────────────────────────────────
        KernelCapability(
            name = "web_search", category = "net", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "通过本机直连与代理感知通道检索公开网页资料。",
            descEn = "Search the web via Drawork's direct-from-device proxy-aware transport.",
            inputSchema = schema(mapOf("query" to sProp("Search query"), "max_results" to iProp("Max results")), listOf("query")),
            handlerKey = "net.web_search"
        ),
        KernelCapability(
            name = "web_fetch", category = "net", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "通过本机传输通道抓取网页正文或 JSON 接口内容。",
            descEn = "Fetch a webpage or JSON URL cleanly through Drawork's transport.",
            inputSchema = schema(mapOf("url" to sProp("HTTP(S) URL")), listOf("url")),
            handlerKey = "net.web_fetch"
        ),
        KernelCapability(
            name = "tech_hot", category = "net", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "拉取 Hacker News 与 GitHub 实时技术热榜。",
            descEn = "Fetch trending tech stories from Hacker News and GitHub.",
            inputSchema = schema(mapOf("source" to sProp("hn | github"), "limit" to iProp("Item count"))),
            handlerKey = "net.tech_hot"
        ),
        KernelCapability(
            name = "video_analyze", category = "net", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "解析 YouTube/B站/抖音/TikTok 视频链接生成结构化拆解报告。",
            descEn = "Analyze a video URL (YouTube, Bilibili, Douyin, TikTok) into a structured breakdown.",
            inputSchema = schema(mapOf("url" to sProp("Video URL"), "depth" to sProp("quick | deep | ultra")), listOf("url")),
            handlerKey = "net.video_analyze"
        ),
        KernelCapability(
            name = "video_fastlook", category = "net", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "快速预览视频标题、作者、互动数据与优缺点提示。",
            descEn = "Quickly preview video title, author, views/likes, and key pros/cons.",
            inputSchema = schema(mapOf("url" to sProp("Video URL")), listOf("url")),
            handlerKey = "net.video_fastlook"
        ),

        // ── Planning (2) ─────────────────────────────────────────────────────
        KernelCapability(
            name = "score_options", category = "plan", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "构建多方案加权评分决策矩阵。",
            descEn = "Structure a weighted multi-option decision matrix.",
            inputSchema = schema(mapOf("topic" to sProp("Decision topic"), "options" to sProp("Candidate options")), listOf("topic")),
            handlerKey = "plan.score_options"
        ),
        KernelCapability(
            name = "expert_panel", category = "plan", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "围绕指定议题组织多视角专家评审框架。",
            descEn = "Run a multi-perspective expert review frame for a topic.",
            inputSchema = schema(mapOf("topic" to sProp("Review topic")), listOf("topic")),
            handlerKey = "plan.expert_panel"
        ),

        // ── Device, Browser & External MCP (3) ───────────────────────────────
        KernelCapability(
            name = "phone_use", category = "sys", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "通过 Drawork 双模 Phone-use 操控或查看 Android 应用（受 Sentinel 保护）。",
            descEn = "Operate or inspect Android apps via Drawork Dual Phone-use (guarded by Sentinel/approval).",
            inputSchema = schema(mapOf("action" to sProp("Action or op"), "text" to sProp("Optional input text"), "target" to sProp("Optional target")), listOf("action")),
            handlerKey = "device.phone_use"
        ),
        KernelCapability(
            name = "browser_control", category = "sys", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "控制内置小窗 MiniBrowser 浏览、审查 DOM、点击或截图。",
            descEn = "Control Drawork's built-in MiniBrowser (navigate/inspect/click/type/scroll).",
            inputSchema = schema(mapOf("action" to sProp("Action"), "url" to sProp("Target URL")), listOf("action")),
            handlerKey = "device.browser_control"
        ),
        KernelCapability(
            name = "mcp_call", category = "sys", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "调用已在 Drawork 中配置的外部 MCP 服务工具。",
            descEn = "Call a tool on an external MCP server configured in Drawork.",
            inputSchema = schema(mapOf("server" to sProp("MCP server id/name"), "tool" to sProp("Tool name"), "arguments" to objProp("Tool arguments")), listOf("server", "tool")),
            handlerKey = "mcp.call"
        ),

        // ── Memory (4) ───────────────────────────────────────────────────────
        KernelCapability(
            name = "memory_list", category = "mem", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出 Drawork 长期 BM25 记忆条目。",
            descEn = "List Drawork long-term BM25 memories.",
            inputSchema = schema(mapOf("limit" to iProp("Max items"))),
            handlerKey = "memory.list"
        ),
        KernelCapability(
            name = "memory_get", category = "mem", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "按关键字检索 Drawork 长期 BM25 记忆。",
            descEn = "Search/retrieve Drawork long-term BM25 memories.",
            inputSchema = schema(mapOf("query" to sProp("Search query"), "limit" to iProp("Max results")), listOf("query")),
            handlerKey = "memory.get"
        ),
        KernelCapability(
            name = "memory_save", category = "mem", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "保存事实或偏好到 Drawork 长期记忆库。",
            descEn = "Save a fact or preference to Drawork long-term memory.",
            inputSchema = schema(mapOf("title" to sProp("Memory title"), "content" to sProp("Detailed note"), "tags" to sProp("Optional tags")), listOf("content")),
            handlerKey = "memory.save"
        ),
        KernelCapability(
            name = "memory_delete", category = "mem", riskClass = RiskClass.IRREVERSIBLE,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "按 ID 删除 Drawork 长期记忆（不可逆，需 Sentinel 审批）。",
            descEn = "Delete a Drawork memory entry by id (irreversible; requires Sentinel approval).",
            inputSchema = schema(mapOf("id" to sProp("Memory id")), listOf("id")),
            handlerKey = "memory.delete"
        ),

        // ── Brain Docs (4) ───────────────────────────────────────────────────
        KernelCapability(
            name = "drule_list_docs", category = "brain", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = true,
            descZh = "列出 Drule 跨模型共享的 Markdown 大脑文档。",
            descEn = "List Drule's model-agnostic Markdown brain docs (SOUL.md, USER.md, MEMORY.md, GOALS.md, JOURNAL.md).",
            inputSchema = schema(),
            handlerKey = "drule.list_docs"
        ),
        KernelCapability(
            name = "drule_read_doc", category = "brain", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = true,
            descZh = "读取 Drule 的一份 Markdown 大脑文档。",
            descEn = "Read one of Drule's Markdown brain docs (SOUL.md, USER.md, MEMORY.md, GOALS.md, JOURNAL.md).",
            inputSchema = schema(mapOf("name" to sProp("Document filename")), listOf("name")),
            handlerKey = "drule.read_doc"
        ),
        KernelCapability(
            name = "drule_update_doc", category = "brain", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "更新 Drule 的 Markdown 大脑文档，所有后端实时共享。",
            descEn = "Update a Drule Markdown brain doc shared across all backends.",
            inputSchema = schema(mapOf("name" to sProp("Document filename"), "content" to sProp("Full Markdown content")), listOf("name", "content")),
            handlerKey = "drule.update_doc"
        ),
        KernelCapability(
            name = "drule_append_journal", category = "brain", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "向 Drule 的滚动日志 JOURNAL.md 追加一条带时间戳记录。",
            descEn = "Append a short dated note to Drule's rolling JOURNAL.md.",
            inputSchema = schema(mapOf("tag" to sProp("Optional tag"), "text" to sProp("Journal line")), listOf("text")),
            handlerKey = "drule.append_journal"
        ),

        // ── GitHub No-API Tools (8 — all readOnlySafe = true!) ───────────────
        KernelCapability(
            name = "github_repo", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "查看 GitHub 仓库概览（Star/Fork/Issue/PR/许可证/最近推送），公开仓库免配置。",
            descEn = "Inspect a GitHub repo (stars, forks, issues, PRs, license, latest push). Works zero-config on public repos.",
            inputSchema = schema(mapOf("repo" to sProp("owner/repo or GitHub URL"))),
            handlerKey = "github.repo"
        ),
        KernelCapability(
            name = "github_issues", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出 GitHub 仓库的真实 Issues（排除 PR）。",
            descEn = "List real GitHub issues (excluding PRs) for owner/repo.",
            inputSchema = schema(mapOf("repo" to sProp("owner/repo"), "state" to sProp("open | closed | all"), "limit" to iProp("Max items"))),
            handlerKey = "github.issues"
        ),
        KernelCapability(
            name = "github_prs", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出 GitHub 仓库的 Pull Requests。",
            descEn = "List real GitHub pull requests for owner/repo.",
            inputSchema = schema(mapOf("repo" to sProp("owner/repo"), "state" to sProp("open | closed | all"), "limit" to iProp("Max items"))),
            handlerKey = "github.prs"
        ),
        KernelCapability(
            name = "github_releases", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出 GitHub Releases 版本、产物与下载量。",
            descEn = "List GitHub releases with asset and download counts.",
            inputSchema = schema(mapOf("repo" to sProp("owner/repo"), "limit" to iProp("Max items"))),
            handlerKey = "github.releases"
        ),
        KernelCapability(
            name = "github_ci", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "查看 GitHub Actions 最近工作流运行状态与结论。",
            descEn = "List recent GitHub Actions workflow runs and conclusions.",
            inputSchema = schema(mapOf("repo" to sProp("owner/repo"), "limit" to iProp("Max items"))),
            handlerKey = "github.ci"
        ),
        KernelCapability(
            name = "github_read_file", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取 GitHub 仓库中的 UTF-8 文本文件内容。",
            descEn = "Read a UTF-8 file from a GitHub repository.",
            inputSchema = schema(mapOf("repo" to sProp("owner/repo"), "path" to sProp("File path in repo"), "ref" to sProp("Optional branch/tag/sha")), listOf("path")),
            handlerKey = "github.read_file"
        ),
        KernelCapability(
            name = "github_search", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "搜索 GitHub 仓库、Issues 或代码（代码搜索需可选 PAT）。",
            descEn = "Search GitHub repositories, issues, or code (code requires optional PAT).",
            inputSchema = schema(mapOf("query" to sProp("Search query"), "type" to sProp("repositories | issues | code"), "limit" to iProp("Max items")), listOf("query")),
            handlerKey = "github.search"
        ),
        KernelCapability(
            name = "github_notifications", category = "github", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出 GitHub 未读通知（需可选 PAT）。",
            descEn = "List unread GitHub notifications (requires optional PAT).",
            inputSchema = schema(mapOf("limit" to iProp("Max items"))),
            handlerKey = "github.notifications"
        ),

        // ── Calendar & Spaces (5) ────────────────────────────────────────────
        KernelCapability(
            name = "calendar_list", category = "assistant", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取本机即将到来的系统日历日程并检测时间冲突。",
            descEn = "List upcoming local system calendar events and detect the first time overlap.",
            inputSchema = schema(mapOf("hoursAhead" to iProp("Hours ahead to query (default 24)"))),
            handlerKey = "calendar.list"
        ),
        KernelCapability(
            name = "calendar_create", category = "assistant", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "向系统日历写入新日程（需 WRITE_CALENDAR 权限与交互审批）。",
            descEn = "Create a new system calendar event (requires WRITE_CALENDAR permission and approval).",
            inputSchema = schema(mapOf("title" to sProp("Event title"), "description" to sProp("Optional description"), "startMs" to iProp("Start epoch ms"), "endMs" to iProp("End epoch ms")), listOf("title", "startMs")),
            handlerKey = "calendar.create"
        ),
        KernelCapability(
            name = "space_list", category = "assistant", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出 Drawork 交互空间（Spaces）及其子项完成状态。",
            descEn = "List Drawork Agent Spaces and their item statuses.",
            inputSchema = schema(),
            handlerKey = "space.list"
        ),
        KernelCapability(
            name = "space_create", category = "assistant", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "创建一个新的追踪/调研/工作流交互空间（Space）。",
            descEn = "Create a new tracker, research, or workflow Agent Space.",
            inputSchema = schema(mapOf("title" to sProp("Space title"), "subtitle" to sProp("Short description"), "kind" to sProp("tracker | research | workflow"), "badge" to sProp("Optional badge label"), "items" to arrProp("Optional list of item titles")), listOf("title")),
            handlerKey = "space.create"
        ),
        KernelCapability(
            name = "space_toggle_item", category = "assistant", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "切换指定 Space 内某条待办子项的完成状态。",
            descEn = "Toggle the done state of an item inside a Drawork Agent Space.",
            inputSchema = schema(mapOf("spaceId" to sProp("Space id"), "itemId" to sProp("Item id")), listOf("spaceId", "itemId")),
            handlerKey = "space.toggle_item"
        ),

        // ── Drule Everyday Assistant (17) ────────────────────────────────────
        KernelCapability(
            name = "drule_routine_list", category = "drule", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出所有已配置的 Drule 定时例程与提醒。",
            descEn = "List configured Drule scheduled routines and reminders.",
            inputSchema = schema(),
            handlerKey = "drule.routine_list"
        ),
        KernelCapability(
            name = "drule_add_routine", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "创建周期性或单次 Drule 定时例程/提醒。",
            descEn = "Create a recurring or one-shot Drule reminder/routine.",
            inputSchema = schema(mapOf("title" to sProp("Routine title"), "prompt" to sProp("Instruction"), "hour" to iProp("Hour 0-23"), "minute" to iProp("Minute 0-59"), "intervalMinutes" to iProp("Repeat interval in minutes"), "oneShot" to bProp("One-shot reminder"), "triggerAtMs" to iProp("Optional trigger epoch ms")), listOf("title")),
            handlerKey = "drule.add_routine"
        ),
        KernelCapability(
            name = "drule_toggle_routine", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "启用或暂停指定 ID 的 Drule 定时例程。",
            descEn = "Enable or disable a scheduled Drule routine by id.",
            inputSchema = schema(mapOf("id" to sProp("Routine id"), "enabled" to bProp("Target enabled state")), listOf("id")),
            handlerKey = "drule.toggle_routine"
        ),
        KernelCapability(
            name = "drule_delete_routine", category = "drule", riskClass = RiskClass.IRREVERSIBLE,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "删除指定 ID 的 Drule 定时例程（不可逆，需 Sentinel 审批）。",
            descEn = "Delete a scheduled Drule routine by id (irreversible; requires Sentinel approval).",
            inputSchema = schema(mapOf("id" to sProp("Routine id")), listOf("id")),
            handlerKey = "drule.delete_routine"
        ),
        KernelCapability(
            name = "drule_watcher_list", category = "drule", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出已配置的 Drule GitHub/网页/价格盯防任务。",
            descEn = "List configured Drule GitHub/web/price watchers.",
            inputSchema = schema(),
            handlerKey = "drule.watcher_list"
        ),
        KernelCapability(
            name = "drule_add_watcher", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "新增 Drule 主动盯防任务（github:// 或 HTTPS 链接）。",
            descEn = "Add a proactive watcher (github://owner/repo/releases|ci|issues|prs or HTTPS URL).",
            inputSchema = schema(mapOf("title" to sProp("Watcher title"), "url" to sProp("github:// or HTTPS URL"), "keyword" to sProp("Optional keyword"), "intervalMinutes" to iProp("Check interval in minutes")), listOf("url")),
            handlerKey = "drule.add_watcher"
        ),
        KernelCapability(
            name = "drule_delete_watcher", category = "drule", riskClass = RiskClass.IRREVERSIBLE,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "删除指定 ID 的 Drule 盯防任务（不可逆，需 Sentinel 审批）。",
            descEn = "Delete a Drule watcher by id (irreversible; requires Sentinel approval).",
            inputSchema = schema(mapOf("id" to sProp("Watcher id")), listOf("id")),
            handlerKey = "drule.delete_watcher"
        ),
        KernelCapability(
            name = "drule_side_chat_create", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "新建独立 Drule 支线对话（不污染主动态流）。",
            descEn = "Create a focused Drule side chat without cluttering the main feed.",
            inputSchema = schema(mapOf("title" to sProp("Side chat title"), "targetKind" to sProp("card | tracker | board"), "targetId" to sProp("Optional target id"))),
            handlerKey = "drule.side_chat_create"
        ),
        KernelCapability(
            name = "drule_side_chat_post_summary", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "将指定支线对话的最新结论回填到 Drule 主动态流。",
            descEn = "Post the latest summary from a Drule side chat back into the main feed.",
            inputSchema = schema(mapOf("chatId" to sProp("Side chat id"), "summary" to sProp("Optional explicit summary text")), listOf("chatId")),
            handlerKey = "drule.side_chat_post_summary"
        ),
        KernelCapability(
            name = "drule_list_memories", category = "drule", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = true,
            descZh = "列出 Drule 本地记忆条目及其 ID。",
            descEn = "List Drule local memories with ids.",
            inputSchema = schema(),
            handlerKey = "drule.list_memories"
        ),
        KernelCapability(
            name = "drule_save_memory", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "保存目标/偏好/事实/画像到 Drule 本地记忆（遵循草稿审核与冲突队列）。",
            descEn = "Save a Drule goal/preference/fact/profile memory (respects draft review & conflict queue).",
            inputSchema = schema(mapOf("kind" to sProp("profile | goal | preference | fact | relationship | routine"), "title" to sProp("Title"), "detail" to sProp("Detail text"), "pinned" to bProp("Pin memory"), "tags" to sProp("Optional tags")), listOf("detail")),
            handlerKey = "drule.save_memory"
        ),
        KernelCapability(
            name = "drule_delete_memory", category = "drule", riskClass = RiskClass.IRREVERSIBLE,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "删除指定 ID 的 Drule 本地记忆（不可逆，需 Sentinel 审批）。",
            descEn = "Delete a Drule memory item by id (irreversible; requires Sentinel approval).",
            inputSchema = schema(mapOf("id" to sProp("Memory id")), listOf("id")),
            handlerKey = "drule.delete_memory"
        ),
        KernelCapability(
            name = "drule_rename_self", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "更新 Drule 助手名称、用户称呼、语气（calm/crisp/warm）或个性化设定。",
            descEn = "Update Drule assistant name, userCallName, tone (calm/crisp/warm), or customPersona.",
            inputSchema = schema(mapOf("name" to sProp("New name"), "callName" to sProp("How to address user"), "tone" to sProp("calm | crisp | warm"), "persona" to sProp("Custom persona"))),
            handlerKey = "drule.rename_self"
        ),
        KernelCapability(
            name = "drule_delegate_to_group", category = "drule", riskClass = RiskClass.IRREVERSIBLE,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "将话题或摘要卡片转发到已授权群聊（需 Sentinel 审批）。",
            descEn = "Forward a topic/card to an authorized group chat (requires Sentinel approval across all tiers).",
            inputSchema = schema(mapOf("title" to sProp("Card title"), "message" to sProp("Message text")), listOf("title", "message")),
            handlerKey = "drule.delegate_to_group"
        ),
        KernelCapability(
            name = "drule_check_quotas", category = "drule", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "查询各已连接后端与 BYOK 的实时额度窗口与余额。",
            descEn = "Check live quota windows and balances across connected backends and BYOK providers.",
            inputSchema = schema(),
            handlerKey = "drule.check_quotas"
        ),
        KernelCapability(
            name = "drule_read_notifications", category = "drule", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取 Drule 本地收件箱中已过滤的近期系统通知。",
            descEn = "Read recent filtered OS notifications from Drule's local inbox.",
            inputSchema = schema(mapOf("limit" to iProp("Max items"), "includeSummarized" to bProp("Include already summarized items"))),
            handlerKey = "drule.read_notifications"
        ),
        KernelCapability(
            name = "drule_summarize_notifications", category = "drule", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = true,
            descZh = "将本地通知收件箱归类生成结构化 notif_summary 摘要卡片。",
            descEn = "Classify captured notifications into a structured notif_summary card.",
            inputSchema = schema(),
            handlerKey = "drule.summarize_notifications"
        ),

        // ── Custom Connectors (2) ────────────────────────────────────────────
        KernelCapability(
            name = "connector_list", category = "connector", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "列出用户自定义的 HTTPS 连接器（不暴露密钥）。",
            descEn = "List user-configured HTTPS custom connectors (tokens never exposed).",
            inputSchema = schema(),
            handlerKey = "connector.list"
        ),
        KernelCapability(
            name = "connector_run", category = "connector", riskClass = RiskClass.MUTATING,
            minTier = SandboxMode.WORKSPACE_WRITE, readOnlySafe = false, druleChatOnly = false,
            descZh = "执行指定的自定义 HTTPS 连接器（写请求需单次确认）。",
            descEn = "Execute a user-configured HTTPS custom connector (mutating methods require confirmation).",
            inputSchema = schema(mapOf("id" to sProp("Connector id or name"), "params" to objProp("Template placeholder parameters")), listOf("id")),
            handlerKey = "connector.run"
        ),

        // ── Device Location (read-only; lets any backend check coords/city before searching weather/nearby) ──
        KernelCapability(
            name = "get_location", category = "sys", riskClass = RiskClass.SAFE,
            minTier = SandboxMode.READ_ONLY, readOnlySafe = true, druleChatOnly = false,
            descZh = "读取手机当前定位（经纬度与省市区地址，需已授予定位权限）；查天气请拿到位置后自行调用 web_search。",
            descEn = "Read the phone's current network/GPS location (coordinates and address; requires Location permission). Use web_search with the returned city/coords for weather.",
            inputSchema = schema(),
            handlerKey = "device.location"
        )
    )

    // Single source of truth: automatically expose any remaining ToolsCatalog tools (zero schema drift).
    private val IRREVERSIBLE_CATALOG_TOOLS = setOf("remove_tool", "job_kill")
    private val ALL: List<KernelCapability> = buildList {
        addAll(CORE_ALL)
        val existing = CORE_ALL.map { it.name.lowercase() }.toHashSet()
        for (spec in ToolsCatalog.ALL) {
            if (spec.name.lowercase() in existing) continue
            val isRead = spec.act == AccessTier.ACT_FS_READ
            val isIrrev = spec.name in IRREVERSIBLE_CATALOG_TOOLS
            val risk = when {
                isIrrev -> RiskClass.IRREVERSIBLE
                isRead -> RiskClass.SAFE
                else -> RiskClass.MUTATING
            }
            add(
                KernelCapability(
                    name = spec.name,
                    category = spec.groupId,
                    riskClass = risk,
                    minTier = if (isRead) SandboxMode.READ_ONLY else SandboxMode.WORKSPACE_WRITE,
                    readOnlySafe = isRead,
                    druleChatOnly = false,
                    descZh = spec.descZh,
                    descEn = spec.descEn,
                    inputSchema = spec.parameters,
                    handlerKey = "kernel.${spec.name}"
                )
            )
            existing.add(spec.name.lowercase())
        }
    }

    private val BY_NAME: Map<String, KernelCapability> = ALL.associateBy { it.name.lowercase() }

    private val ALIASES: Map<String, String> = mapOf(
        "drule_list_routines" to "drule_routine_list",
        "drule_list_watchers" to "drule_watcher_list",
        "drule_github_repo" to "github_repo",
        "drule_github_issues" to "github_issues",
        "drule_github_prs" to "github_prs",
        "drule_github_releases" to "github_releases",
        "drule_github_ci" to "github_ci",
        "drule_github_read_file" to "github_read_file",
        "drule_github_search" to "github_search",
        "drule_github_notifications" to "github_notifications"
    )

    fun all(): List<KernelCapability> = ALL

    fun find(name: String): KernelCapability? {
        val norm = name.trim().lowercase()
        if (norm.isEmpty()) return null
        return BY_NAME[norm] ?: ALIASES[norm]?.let { BY_NAME[it] }
    }

    fun toOpenAiSchemas(
        zh: Boolean,
        filter: ((KernelCapability) -> Boolean)? = null
    ): List<Map<String, Any>> = ALL
        .filter { filter == null || filter(it) }
        .map { cap ->
            linkedMapOf(
                "type" to "function",
                "function" to linkedMapOf(
                    "name" to cap.name,
                    "description" to if (zh) cap.descZh else cap.descEn,
                    "parameters" to cap.inputSchema
                )
            )
        }

    fun toMcpToolList(zh: Boolean = false): List<Map<String, Any>> = ALL.map { cap ->
        linkedMapOf(
            "name" to cap.name,
            "description" to if (zh) cap.descZh else cap.descEn,
            "inputSchema" to cap.inputSchema
        )
    }

    fun toCtlManifest(): String = JsonCodec.write(
        linkedMapOf(
            "version" to VERSION,
            "count" to ALL.size,
            "tools" to ALL.map { cap ->
                linkedMapOf(
                    "name" to cap.name,
                    "category" to cap.category,
                    "riskClass" to cap.riskClass.name,
                    "minTier" to cap.minTier.wireId,
                    "readOnlySafe" to cap.readOnlySafe,
                    "druleChatOnly" to cap.druleChatOnly,
                    "handlerKey" to cap.handlerKey,
                    "descZh" to cap.descZh,
                    "descEn" to cap.descEn,
                    "inputSchema" to cap.inputSchema
                )
            }
        )
    )
}

/**
 * Unified policy gate evaluated by MCP, `drawork-ctl`, and native kernel tool dispatch.
 */
object KernelDispatcher {
    private val ALWAYS_SENTINEL_TOOLS = setOf("drule_delegate_to_group")

    fun evaluatePolicy(
        cap: KernelCapability,
        tier: SandboxMode,
        isDruleChat: Boolean,
        druleBridgeAuthorized: Boolean,
        emergencyActive: Boolean
    ): Pair<Boolean, String> {
        if (emergencyActive) {
            return false to "紧急停止已激活，工具 '${cap.name}' 已中止。 / Emergency stop is active; kernel tool '${cap.name}' halted."
        }
        if (cap.druleChatOnly && !isDruleChat) {
            return false to "隐私保护：'${cap.name}' 仅限 Drule 主对话调用。 / Blocked: '${cap.name}' is restricted to Drule chat."
        }
        if (cap.riskClass == RiskClass.IRREVERSIBLE || cap.name in ALWAYS_SENTINEL_TOOLS) {
            return false to "SENTINEL_REQUIRED: 不可逆或外发操作 '${cap.name}' 在所有权限级别下均需 Sentinel 审批。 / Irreversible or external action '${cap.name}' requires Sentinel approval across all tiers."
        }
        if (cap.readOnlySafe) {
            return true to "OK"
        }
        if (cap.name == "drule_add_watcher" && !isDruleChat && !druleBridgeAuthorized) {
            return false to "权限保护：'${cap.name}' 需要 Drule 主对话或已授权桥接。 / Blocked: '${cap.name}' requires Drule chat or authorized bridge."
        }
        if (tier == SandboxMode.READ_ONLY) {
            return false to "只读模式已拦截 '${cap.name}'，请切换至守护模式（工作区内可修改）。 / Blocked in READ_ONLY tier: switch to Workspace Write to run '${cap.name}'."
        }
        if (tier.ordinal < cap.minTier.ordinal) {
            return false to "权限不足：'${cap.name}' 需要 ${cap.minTier.labelZh} 模式。 / Blocked: '${cap.name}' requires ${cap.minTier.labelEn} tier."
        }
        return true to "OK"
    }
}
