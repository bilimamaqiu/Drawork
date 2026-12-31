package com.dra.app.harness

/**
 * Complete 52-tool roster across 8 groups with OpenAI JSON-Schema specs for the LLM.
 */
data class ToolSpec(
    val name: String,
    val groupId: String,
    val act: String,
    val desktopOnly: Boolean,
    val titleZh: String,
    val titleEn: String,
    val descZh: String,
    val descEn: String,
    val parameters: Map<String, Any>
)

object ToolsCatalog {
    data class GroupMeta(val id: String, val nameZh: String, val nameEn: String)

    val GROUPS = listOf(
        GroupMeta("file", "文件与 Git", "Files & Git"),
        GroupMeta("net", "联网与下载", "Web & downloads"),
        GroupMeta("data", "数据与计算", "Data & compute"),
        GroupMeta("doc", "文档与表格", "Docs & tables"),
        GroupMeta("mem", "记忆与问答", "Memory & chat"),
        GroupMeta("plan", "规划与决策", "Planning"),
        GroupMeta("agent", "协同与后台", "Agents & jobs"),
        GroupMeta("sys", "应用与扩展", "Apps & MCP")
    )

    private fun objSchema(props: Map<String, Map<String, Any>>, required: List<String> = emptyList()): Map<String, Any> =
        linkedMapOf("type" to "object", "properties" to props, "required" to required)

    private fun sProp(desc: String) = mapOf("type" to "string", "description" to desc)
    private fun iProp(desc: String) = mapOf("type" to "integer", "description" to desc)
    private fun bProp(desc: String) = mapOf("type" to "boolean", "description" to desc)

    val ALL: List<ToolSpec> = listOf(
        // 1. Files & Git (10 tools)
        ToolSpec("read_file", "file", AccessTier.ACT_FS_READ, false, "读文件", "read file",
            "读取工作区或授权目录中的文本、Word、Excel 或 PDF 内容。", "Read text, docx, xlsx, or pdf file content.",
            objSchema(mapOf("path" to sProp("Relative workspace path"), "offset" to iProp("Start line (1-based)"), "limit" to iProp("Line count")), listOf("path"))),
        ToolSpec("write_file", "file", AccessTier.ACT_FS_WRITE, false, "写文件", "write file",
            "新建或覆盖写入文件，支持追加模式并自动记录 Diff 快照。", "Create, overwrite, or append to a file.",
            objSchema(mapOf("path" to sProp("Target file path"), "content" to sProp("Full content"), "append" to bProp("Append mode")), listOf("path", "content"))),
        ToolSpec("edit_file", "file", AccessTier.ACT_FS_WRITE, false, "改片段", "edit snippet",
            "精确替换文件中的目标片段并记录 Diff。", "Replace an exact text snippet inside a file.",
            objSchema(mapOf("path" to sProp("File path"), "old_str" to sProp("Exact text to replace"), "new_str" to sProp("Replacement text")), listOf("path", "old_str", "new_str"))),
        ToolSpec("delete_file", "file", AccessTier.ACT_FS_WRITE, false, "删文件", "delete file",
            "删除工作区中的指定文件或目录。", "Delete a file or directory.",
            objSchema(mapOf("path" to sProp("Path to delete")), listOf("path"))),
        ToolSpec("move_file", "file", AccessTier.ACT_FS_WRITE, false, "移动或改名", "move or rename",
            "移动或重命名工作区文件。", "Move or rename a file.",
            objSchema(mapOf("src" to sProp("Source path"), "dst" to sProp("Destination path"), "overwrite" to bProp("Overwrite if exists")), listOf("src", "dst"))),
        ToolSpec("list_dir", "file", AccessTier.ACT_FS_READ, false, "列目录", "list folder",
            "列出目录内的文件与子文件夹。", "List files and folders inside a directory.",
            objSchema(mapOf("path" to sProp("Directory path (blank = root)")))),
        ToolSpec("search_text", "file", AccessTier.ACT_FS_READ, false, "搜内容", "search text",
            "在工作区文件中按关键字或正则全文检索。", "Search across workspace files using text or regex.",
            objSchema(mapOf("query" to sProp("Text or regex"), "path" to sProp("Optional subfolder")), listOf("query"))),
        ToolSpec("diff", "file", AccessTier.ACT_FS_READ, false, "看改了啥", "inspect diff",
            "查看当前会话产生的所有文件 Unified Diff。", "Show unified diffs for session file changes.",
            objSchema(mapOf("path" to sProp("Optional file path filter")))),
        ToolSpec("git_status", "file", AccessTier.ACT_FS_READ, false, "仓库状态", "git status",
            "使用内置 JGit 查看工作区仓库变更状态。", "Inspect git working tree status via JGit.",
            objSchema(emptyMap())),
        ToolSpec("git_diff", "file", AccessTier.ACT_FS_READ, false, "查代码改动", "git diff",
            "使用内置 JGit 查看暂存区之外的代码差异。", "Inspect git diff via JGit.",
            objSchema(emptyMap())),
        ToolSpec("git_log", "file", AccessTier.ACT_FS_READ, false, "查提交历史", "git log",
            "读取最近若干条 Git 提交记录。", "Inspect recent git commit history via JGit.",
            objSchema(mapOf("limit" to iProp("Number of commits")))),

        // 2. Web & Downloads (5 tools)
        ToolSpec("web_search", "net", AccessTier.ACT_NET, false, "全网搜索", "web search",
            "由手机本机直连搜索引擎查询实时公开资料。", "Search the public web directly from the device.",
            objSchema(mapOf("query" to sProp("Search query"), "limit" to iProp("Max results")), listOf("query"))),
        ToolSpec("web_fetch", "net", AccessTier.ACT_NET, false, "读网页", "read webpage",
            "手机直连抓取网页正文或 JSON 接口内容。", "Fetch and extract clean text from a URL.",
            objSchema(mapOf("url" to sProp("HTTP(S) URL")), listOf("url"))),
        ToolSpec("page_recipes", "net", AccessTier.ACT_NET, false, "抽网页结构", "extract structure",
            "提取网页标题、链接清单与正文结构。", "Extract page title, links, and readable content.",
            objSchema(mapOf("url" to sProp("HTTP(S) URL")), listOf("url"))),
        ToolSpec("tech_hot", "net", AccessTier.ACT_NET, false, "技术热榜", "tech trends",
            "拉取 Hacker News 与 GitHub 实时热门项目榜单。", "Fetch trending items from Hacker News or GitHub.",
            objSchema(mapOf("source" to sProp("hn | github"), "limit" to iProp("Item count")))),
        ToolSpec("download_job", "net", AccessTier.ACT_FS_WRITE, false, "后台下载", "background download",
            "将公网文件直连下载到当前工作区。", "Download a file directly into the workspace.",
            objSchema(mapOf("url" to sProp("Source URL"), "path" to sProp("Destination path")), listOf("url"))),
        ToolSpec("video_analyze", "net", AccessTier.ACT_NET, false, "视频链接深度拆解", "analyze video URL",
            "直接解析 YouTube / B站 / 抖音 / 小红书 / TikTok 等视频链接或本地视频文件，提取元信息、字幕与关键帧分镜图并生成深度拆解报告。",
            "Analyze any video URL (YouTube, Bilibili, Douyin, Xiaohongshu, TikTok, Instagram) or local video path: extracts stats, transcript, keyframe storyboard via Android MediaMetadataRetriever, hook, rhythm & Markdown report.",
            objSchema(mapOf(
                "url" to sProp("Video URL or local workspace video path to analyze"),
                "depth" to sProp("quick | deep | ultra (default deep)")
            ), listOf("url"))),
        ToolSpec("video_fastlook", "net", AccessTier.ACT_NET, false, "视频快速看", "video fast-look preview",
            "快速读取视频标题、作者、播放点赞与核心优缺点提示，不下载视频本体。",
            "Quickly inspect video title, author, views/likes, duration and rule-based pros/cons without downloading the full file.",
            objSchema(mapOf("url" to sProp("Video URL")), listOf("url"))),
        ToolSpec("video_extract_frames", "data", AccessTier.ACT_FS_READ, false, "视频原生抽帧", "extract video frames",
            "使用 Android 原生 MediaMetadataRetriever 对本地视频文件（mp4/mov/mkv/webm）或在线视频直链按等间隔/指定时间点抽帧，输出高清帧图与带时间戳的分镜宫格图并自动注入视觉分析上下文。",
            "Extract keyframes from a local workspace video file (`path`) or direct media URL (`url`) using native Android MediaMetadataRetriever, generating individual JPEGs and a timestamped storyboard contact sheet injected directly into multimodal vision context.",
            objSchema(mapOf(
                "path" to sProp("Local workspace video path (e.g. demo.mp4 or attachments/clip.mp4)"),
                "url" to sProp("Direct remote video media URL if not a local file"),
                "count" to iProp("Number of frames to sample evenly (1-16, default 8)"),
                "timestamps" to sProp("Optional comma-separated seconds (e.g. '0,3.5,8,15')")
            ))),

        // 3. Data & Compute (5 tools)
        ToolSpec("run_python", "data", AccessTier.ACT_SHELL, false, "跑 Python", "run Python",
            "在内嵌 CPython 3.13 中执行 Python 数据分析脚本，可绑定表格行 rows。", "Execute Python 3.13 script with optional table rows.",
            objSchema(mapOf("code" to sProp("Python code; set 'result' or print()"), "path" to sProp("Optional CSV/JSON path"), "text" to sProp("Optional input text")), listOf("code"))),
        ToolSpec("run_js", "data", AccessTier.ACT_SHELL, false, "跑 JavaScript", "run JavaScript",
            "在内嵌 Node.js (Javet) 中运行 JS 代码并支持已安装的纯 JS 库。", "Execute JavaScript inside bundled Node.js v26.",
            objSchema(mapOf("code" to sProp("JavaScript code"), "text" to sProp("Optional input text")), listOf("code"))),
        ToolSpec("shell", "data", AccessTier.ACT_SHELL, false, "跑命令", "run command",
            "在受控工作区中运行 Android shell / toybox 命令。", "Execute a shell command inside the active workspace.",
            objSchema(mapOf("cmd" to sProp("Shell command")), listOf("cmd"))),
        ToolSpec("now", "data", AccessTier.ACT_FS_READ, false, "看当前时间", "current time",
            "获取设备当前本地时间、星期、时区与时间戳。", "Get current device time, timezone, and epoch ms.",
            objSchema(emptyMap())),
        ToolSpec("calc", "data", AccessTier.ACT_FS_READ, false, "做数学计算", "calculate",
            "精确计算四则运算、括号、幂次与百分比表达式。", "Evaluate an arithmetic expression accurately.",
            objSchema(mapOf("expr" to sProp("Math expression, e.g. (1280*12%)+45")), listOf("expr"))),

        // 4. Docs & Tables (2 tools)
        ToolSpec("read_table", "doc", AccessTier.ACT_FS_READ, false, "读表格", "read spreadsheet",
            "读取 CSV / TSV / XLSX 表格并转为结构化行列预览。", "Parse CSV, TSV, or XLSX files into structured rows.",
            objSchema(mapOf("path" to sProp("Spreadsheet path"), "sheet" to sProp("Optional sheet filter"), "limit" to iProp("Max rows")), listOf("path"))),
        ToolSpec("export_file", "doc", AccessTier.ACT_FS_WRITE, false, "导出文件", "export file",
            "导出真实的 CSV、XLSX 表格、Word (DOCX) 或 PDF 文档。", "Export structured content to csv, xlsx, docx, pdf, or md.",
            objSchema(mapOf("path" to sProp("Output file path"), "format" to sProp("csv | xlsx | docx | pdf | md"), "content" to sProp("Document text")), listOf("path"))),

        // 5. Memory & Chat (5 tools)
        ToolSpec("memory_save", "mem", AccessTier.ACT_FS_WRITE, false, "存长期记忆", "save memory",
            "将重要偏好、结论或 [[双链]] 条目写入本地长期记忆库。", "Persist a note or [[wikilink]] fact into long-term memory.",
            objSchema(mapOf("title" to sProp("Memory title"), "content" to sProp("Detailed note"), "pinned" to bProp("Pin memory")), listOf("title", "content"))),
        ToolSpec("memory_get", "mem", AccessTier.ACT_FS_READ, false, "翻长期记忆", "search memory",
            "使用 BM25 全文检索长期记忆与知识库文档。", "Search long-term memory and KB docs with BM25.",
            objSchema(mapOf("query" to sProp("Search query"), "limit" to iProp("Max results")), listOf("query"))),
        ToolSpec("memory_list", "mem", AccessTier.ACT_FS_READ, false, "列记忆清单", "list memories",
            "列出所有长期记忆卡片标题与图谱关系。", "List stored memories and wikilink edges.",
            objSchema(emptyMap())),
        ToolSpec("memory_delete", "mem", AccessTier.ACT_FS_WRITE, false, "删记忆", "delete memory",
            "按 ID 删除指定的长期记忆条目。", "Delete a memory entry by id.",
            objSchema(mapOf("id" to sProp("Memory id")), listOf("id"))),
        ToolSpec("ask_user", "mem", AccessTier.ACT_FS_READ, false, "停下向你问", "ask user",
            "当遇到关键歧义或需人工决策时，向用户展示交互式单选/多选/自定义输入提问卡片（支持多题向导）。",
            "Pause and present an interactive question card to the user with structured options (single/multi-select, recommended badge, custom input, or multi-step questions).",
            objSchema(mapOf(
                "title" to sProp("Optional short card title"),
                "question" to sProp("Single question text (optional if `questions` array is provided)"),
                "header" to sProp("Optional short category chip for single question"),
                "options" to mapOf("type" to "array", "description" to "Optional choice list: strings or {label, description, recommended}"),
                "multi_select" to bProp("Allow selecting multiple options"),
                "allow_custom_input" to bProp("Allow free-text 'Other' answer (default true)"),
                "questions" to mapOf("type" to "array", "description" to "Optional list of {id, header, question, options, multi_select, allow_custom_input} for multi-step questionnaires")
            ))),

        // 6. Planning & Decisions (3 tools)
        ToolSpec("todo_write", "plan", AccessTier.ACT_FS_WRITE, false, "记任务清单", "update todo list",
            "创建或更新当前会话的结构化待办任务清单。", "Create or replace the structured session task list.",
            objSchema(mapOf("todos" to mapOf("type" to "array", "description" to "List of {id, text, status: pending|doing|done}")), listOf("todos"))),
        ToolSpec("score_options", "plan", AccessTier.ACT_FS_READ, false, "多方案打分", "score options",
            "按加权维度对多个候选方案进行量化评分与排序。", "Score and rank competing options across weighted criteria.",
            objSchema(mapOf("topic" to sProp("Decision topic")), listOf("topic"))),
        ToolSpec("expert_panel", "plan", AccessTier.ACT_FS_READ, false, "专家组会诊", "expert review",
            "围绕架构、风险、可行性与用户体验组织多视角评估。", "Synthesize multi-perspective expert review criteria.",
            objSchema(mapOf("topic" to sProp("Review topic")), listOf("topic"))),

        // 7. Agents, Workflows & Background Jobs (7 tools)
        ToolSpec("subagent_start", "agent", AccessTier.ACT_FS_READ, false, "派子智能体", "spawn subagent",
            "创建并启动一个带清晰命名的独立子智能体并行执行专项任务（具备读写、检索、计算与 MCP 能力）。", "Spawn and run a named independent subagent in parallel for multi-stream research, auditing, coding, or data analysis.",
            objSchema(mapOf(
                "name" to sProp("Concise display name for UI card, e.g. '竞品调研员' or '代码审校员'"),
                "role" to sProp("Subagent role / specialty"),
                "prompt" to sProp("Clear actionable task instructions and expected deliverable")
            ), listOf("role", "prompt"))),
        ToolSpec("subagent_send", "agent", AccessTier.ACT_FS_READ, false, "跟子代理沟通", "message subagent",
            "向已启动的子代理发送追加指令或获取回复。", "Send a follow-up prompt to an existing subagent.",
            objSchema(mapOf("id" to sProp("Subagent id"), "message" to sProp("Message")), listOf("id", "message"))),
        ToolSpec("subagent_list", "agent", AccessTier.ACT_FS_READ, false, "看子代理", "list subagents",
            "列出所有运行中或已完成的子代理及其摘要。", "List active and completed subagents.",
            objSchema(emptyMap())),
        ToolSpec("job_start", "agent", AccessTier.ACT_SHELL, false, "启动后台任务", "start background job",
            "在后台启动耗时命令任务而不阻塞当前对话。", "Launch a background shell job.",
            objSchema(mapOf("cmd" to sProp("Shell command")), listOf("cmd"))),
        ToolSpec("job_list", "agent", AccessTier.ACT_FS_READ, false, "查后台任务", "list jobs",
            "列出所有后台任务状态与耗时。", "List background jobs and statuses.",
            objSchema(emptyMap())),
        ToolSpec("job_output", "agent", AccessTier.ACT_FS_READ, false, "看任务输出", "read job output",
            "读取指定后台任务的最新标准输出日志。", "Read buffered output from a background job.",
            objSchema(mapOf("id" to sProp("Job id")), listOf("id"))),
        ToolSpec("job_kill", "agent", AccessTier.ACT_SHELL, false, "停掉任务", "stop job",
            "强行终止指定后台进程。", "Terminate a running background job.",
            objSchema(mapOf("id" to sProp("Job id")), listOf("id"))),
        ToolSpec("schedule_task", "agent", AccessTier.ACT_NET, false, "创建定时自动化任务", "schedule recurring task",
            "基于 Android WorkManager 创建定时简报或网页变动监控任务（最短周期 15 分钟），后台触发后自动发送系统通知。", "Create a background WorkManager recurring task (daily_briefing, web_watch, or custom prompt, min 15 min interval).",
            objSchema(mapOf(
                "title" to sProp("Task title"),
                "kind" to sProp("daily_briefing | web_watch | custom"),
                "prompt" to sProp("Search query or task instruction"),
                "watch_url" to sProp("Target webpage URL when kind=web_watch"),
                "interval_minutes" to iProp("Interval in minutes (15..10080, default 720)")
            ), listOf("title", "prompt"))),
        ToolSpec("list_scheduled_tasks", "agent", AccessTier.ACT_FS_READ, false, "查看定时任务", "list scheduled tasks",
            "列出本机所有定时简报与网页监控任务及其最近执行摘要。", "List all WorkManager scheduled tasks and their latest run summary.",
            objSchema(emptyMap())),
        ToolSpec("quick_app_action", "sys", AccessTier.ACT_SYSTEM, false, "本地常用App快捷脚本", "local deterministic app script",
            "免逐帧走视觉大模型，直接用本地确定性协议/无障碍快捷脚本执行手机操作并支持前置后置断言：map_navigate(导航)、app_search(App搜索)、wechat_prep(微信直达)、open_settings(系统设置)、set_alarm(设闹钟)、app_flow(多步无障碍微流程)。", "Run fast deterministic Android workflows with optional UI assertions: map_navigate, app_search, wechat_prep, open_settings, set_alarm, or app_flow (ordered click/type/scroll steps + expect_text verification).",
            objSchema(mapOf(
                "recipe" to sProp("map_navigate | app_search | wechat_prep | open_settings | set_alarm | app_flow"),
                "app" to sProp("Target app name, e.g. Douyin / Bilibili / Taobao / Settings"),
                "query" to sProp("Destination, search keyword, contact name, or setting key"),
                "steps" to mapOf("type" to "array", "description" to "For app_flow: e.g. ['click:Search', 'type:coffee', 'scroll:down']"),
                "expect_text" to sProp("Optional post-action UI text assertion to verify success"),
                "hour" to iProp("Alarm hour 0-23 (for set_alarm)"),
                "minute" to iProp("Alarm minute 0-59 (for set_alarm)")
            ), listOf("recipe"))),

        // 8. Apps, Packages, MCP & Device/Desktop Control (7 tools; on-device via Accessibility or forwarded when paired)
        ToolSpec("computer_control", "sys", AccessTier.ACT_SYSTEM, false, "屏幕与设备操控", "screen & device control",
            "通过无障碍控件树直接操控手机（禁止猜图点击！点击请优先用 screen 获取节点后传元素文案/viewId/#序号，由系统 ACTION_CLICK 精准触发）、小窗打开应用或读取手机定位：screen/click/swipe/scroll/type/back/home/open_app/apps/clip/location。", "Control phone via Accessibility node tree (ALWAYS inspect `screen` / `desktop_ground` first and click by element text, viewId, or `#index` using Accessibility ACTION_CLICK—never guess screenshot coordinates), launch apps in Freeform small window, or read GPS location.",
            objSchema(mapOf(
                "action" to sProp("screen | click | swipe | scroll | type | back | home | recents | open_app | apps | clip | setclip | location"),
                "detail" to sProp("Node '#index' / text / viewId (preferred for click), 'x,y', direction, text, or app name"),
                "window" to sProp("Optional 'freeform' (default small window) or 'full'"),
                "target" to sProp("Optional element label, or 'phone'/'desktop'")
            ), listOf("action"))),
        ToolSpec("phone_use", "sys", AccessTier.ACT_SYSTEM, false, "虚拟屏结构化操控 (v2)", "virtual-display phone_use v2",
            "按观察-动作闭环在后台虚拟屏（或明确降级的前台辅助）执行最多 5 步结构化动作：op=status|observe|batch|zoom|handoff|close_virtual。每批动作必须绑定最新 observation_id，遇支付/发送/删除/验证码/FLAG_SECURE 自动交由用户接管。", "Structured Observation-Action Phone-use v2 loop on Shizuku VirtualDisplay (or explicit Foreground Assist fallback): op=status|observe|batch|zoom|handoff|close_virtual. Batches (<=5 steps) must cite latest observation_id and stop on payment/send/delete/CAPTCHA/FLAG_SECURE.",
            objSchema(mapOf(
                "op" to sProp("status | observe | batch | zoom | handoff | close_virtual"),
                "task_id" to sProp("Task identifier for trace grouping"),
                "batch_json" to sProp("JSON object {observation_id, mode:'fast'|'rigorous', actions:[<=5], expected:{page_contains, no_dialog}}"),
                "bounds" to mapOf("type" to "array", "description" to "For zoom: [left, top, right, bottom] pixel crop"),
                "reason" to sProp("Handoff reason")
            ), listOf("op"))),
        ToolSpec("browser_control", "sys", AccessTier.ACT_SYSTEM, false, "小窗浏览器操控", "mini-browser DOM automation",
            "拉起内置悬浮小窗浏览器并精准执行 DOM 审查、点击、输入、滚动或 JS 求值（用户最小化小窗后自动保活继续执行）。", "Open the visible built-in floating mini-browser and run deterministic DOM inspect/click/type/scroll/eval (automatically stays alive if the user minimizes it).",
            objSchema(mapOf(
                "action" to sProp("open | inspect | click | type | scroll | eval"),
                "url" to sProp("Target URL (for open)"),
                "target" to sProp("Element '#idx', CSS selector, or visible text (for click/type)"),
                "text" to sProp("Input string (for type)"),
                "submit" to sProp("Optional 'true' to submit after typing"),
                "direction" to sProp("up | down | top | bottom (for scroll)"),
                "script" to sProp("JS expression/body (for eval)")
            ), listOf("action"))),
        ToolSpec("desktop_ground", "sys", AccessTier.ACT_SYSTEM, false, "屏幕元素定位", "screen element locator",
            "基于无障碍控件树精准定位当前屏幕按钮/输入框坐标（已配对时亦可查电脑屏幕）。", "Locate UI elements & coordinates on current screen via Accessibility tree.",
            objSchema(mapOf("target" to sProp("Element text, id, or description")), listOf("target"))),
        ToolSpec("desktop_recover", "sys", AccessTier.ACT_SYSTEM, false, "界面异常恢复", "window focus recovery",
            "关闭阻塞弹窗并返回可控前台窗口焦点。", "Recover foreground focus / dismiss blocking overlay.",
            objSchema(emptyMap())),
        ToolSpec("install_tool", "sys", AccessTier.ACT_SYSTEM, false, "装插件工具", "install plugin",
            "从 npm 白名单源校验 SHA-512 并安装纯 JS 工具包。", "Install pure JS package from npm with SHA-512 verification.",
            objSchema(mapOf("pkg" to sProp("npm package name"), "version" to sProp("Optional semver")), listOf("pkg"))),
        ToolSpec("remove_tool", "sys", AccessTier.ACT_SYSTEM, false, "卸载工具", "uninstall plugin",
            "从本机卸载已安装的扩展包。", "Remove an installed npm tool package.",
            objSchema(mapOf("pkg" to sProp("Package name")), listOf("pkg"))),
        ToolSpec("mcp_call", "sys", AccessTier.ACT_SYSTEM, false, "调用扩展服务 (MCP)", "call MCP",
            "列出或调用已接入的 MCP 外部服务工具。", "Inspect or invoke an active MCP server tool.",
            objSchema(mapOf("server_id" to sProp("MCP server id"), "tool" to sProp("Tool name")), listOf("server_id", "tool")))
    )

    fun find(name: String): ToolSpec? = ALL.firstOrNull { it.name == name }

    fun mcpWireToolName(serverId: String, toolName: String): String {
        val raw = "mcp__${serverId}__${toolName}"
        if (raw.length <= 64) return raw
        val hash = runCatching {
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .take(4)
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault(raw.hashCode().toUInt().toString(16).take(8))
        return raw.take(55) + "_" + hash
    }

    fun toOpenAiSchemas(includeDesktopTools: Boolean, mcpTools: List<McpToolDef>): List<Map<String, Any>> {
        val list = ArrayList<Map<String, Any>>()
        for (t in ALL) {
            if (t.desktopOnly && !includeDesktopTools) continue
            list.add(linkedMapOf(
                "type" to "function",
                "function" to linkedMapOf(
                    "name" to t.name,
                    "description" to "${t.titleZh} (${t.titleEn}): ${t.descEn}",
                    "parameters" to t.parameters
                )
            ))
        }
        for (mt in mcpTools) {
            list.add(linkedMapOf(
                "type" to "function",
                "function" to linkedMapOf(
                    "name" to mcpWireToolName(mt.serverId, mt.name),
                    "description" to "[MCP:${mt.serverName}] ${mt.description}",
                    "parameters" to mt.inputSchema
                )
            ))
        }
        return list
    }
}
