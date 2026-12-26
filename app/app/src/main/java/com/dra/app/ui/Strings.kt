package com.dra.app.ui

import androidx.compose.runtime.Composable
import com.dra.app.BuildConfig

/**
 * Bilingual string table (`zh` / `en`) for Drawork Open Source Edition.
 * Only active keys are retained; legacy cloud/sign-in/recharge/desktop-pair keys have been removed.
 */
object L {
    private val ZH = mapOf(
        "app_name" to "Drawork",
        "version" to "v${BuildConfig.VERSION_NAME}",
        "tab_sessions" to "会话",
        "tab_tasks" to "面板",
        "tab_caps" to "能力",
        "tab_settings" to "设置",
        "access_read_only" to "只读",
        "access_workspace" to "工作区内可修改",
        "access_full" to "完全访问",
        "access_read_only_short" to "只读",
        "access_workspace_short" to "工作区内可修改",
        "access_full_short" to "完全访问",
        "access_read_only_desc" to "只能查看文件和检索资料，不改动任何内容",
        "access_workspace_desc" to "仅允许修改当前工作区，高危操作仍需确认",
        "access_full_desc" to "自动执行脚本与跨目录操作（开启需确认风险）",
        "connect_ai" to "连接 AI",
        "dev_details" to "开发者详情",
        "dev_details_desc" to "默认关闭；开启后显示 tok/s、TTFT、JSON 导入导出与底层参数",

        // Sessions & Drawer
        "sessions" to "会话",
        "new_session" to "新建会话",
        "search_sessions" to "搜索会话…",
        "dock_hint" to "输入指令、问题或贴入视频链接…",
        "local_tag" to "本机",
        "pinned" to "置顶",
        "rename" to "重命名",
        "fork" to "从此处分叉",
        "delete" to "删除",

        // Thread / Approval / Process / Files / Preview
        "working" to "执行过程",
        "changes" to "文件改动",
        "preview" to "预览",
        "approval_needed" to "待审批",
        "pending_approval" to "待你确认",
        "deny" to "拒绝",
        "allow_once" to "允许一次",
        "allow_session" to "本轮全部放行",
        "browse_tree" to "浏览目录",
        "accept" to "接受",
        "revert" to "还原",
        "no_changes" to "当前工作区暂无未决修改",
        "preview_hint" to "输入工作区相对路径 (如 index.html) 或 https:// 预览地址",
        "send_to_chat" to "发回对话",

        // Tasks / Jobs / Agents
        "tasks" to "任务",
        "overview" to "今日概览",
        "todos" to "待办清单",
        "add_todo" to "添加待办",
        "bg_jobs" to "后台任务",
        "agents_wf" to "子代理与工作流",
        "spawn_agent" to "派生子代理",
        "stop" to "停止",

        // Caps / Tools / Market / Skills / MCP / Memory
        "capabilities" to "能力",
        "all_tools" to "全部工具",
        "market" to "插件市场",
        "skills" to "技能 Skills",
        "mcp_servers" to "MCP 服务",
        "memory_kb" to "记忆与知识库",
        "install" to "安装",
        "uninstall" to "卸载",
        "bundled" to "已内置",
        "connect" to "连接探测",
        "add_skill" to "新建技能",
        "add_mcp" to "添加 MCP",
        "add_memory" to "写记忆",
        "import_kb" to "导入文档",
        "graph_view" to "双链图谱",
        "cards_view" to "记忆卡片",

        // Tier / Settings
        "perm_tier" to "权限档位",
        "tier_guarded" to "改动前先问你",
        "tier_guarded_desc" to "读文件与联网搜索自动放行；写文件、跑脚本或命令前弹出审批卡片。",
        "tier_free" to "手机端完全访问（全权放行）",
        "tier_free_desc" to "免除文件写入、脚本、Shell 命令与无障碍操控的逐次弹窗确认。高风险模式：可能误删或覆写工作区/外置目录文件、误操作第三方应用或产生异常消耗，由此引发的一切后果与损失均由用户本人自行承担，与 Drawork 维护者无关。",
        "recommended" to "推荐",
        "saf_folder" to "外置授权目录 (SAF)",
        "pick_folder" to "选择文件夹",
        "revoke" to "解除授权",
        "settings" to "设置",
        "ws_perm_section" to "工作区与权限",
        "appear_section" to "外观与字号",
        "diag_section" to "运行环境自检与关于",
        "day" to "日间",
        "night" to "夜间",
        "auto" to "跟随系统",
        "workspaces" to "多工作区管理",
        "diagnostics" to "本地引擎自检",
        "clear_data" to "清空本地会话与临时文件",

        // Common actions & diagnostics
        "ready" to "就绪",
        "fail" to "异常",
        "active" to "当前使用",
        "save" to "保存",
        "cancel" to "取消",
        "confirm" to "确认",
        "add" to "添加",
        "copy_diag" to "复制自检结果",
        "diag_copied" to "已复制自检结果",
        "diag_probing" to "正在检测本地运行环境…",
        "diag_env" to "本地运行环境",
        "diag_modules" to "核心扩展模块",
        "diag_py" to "Python 脚本环境",
        "diag_node" to "Node.js 环境",
        "diag_git" to "版本控制 (Git)",
        "diag_git_desc" to "本地仓库管理",
        "diag_shell" to "系统终端",
        "todos_empty" to "暂无待办事项，可在上方手动添加或由助手自动规划。",
        "agents_empty" to "暂无协作子代理，点击右上角 + 可创建新任务代理。",
        "mcp_empty" to "暂未添加 MCP 服务，可点击右上角添加或从扩展市场安装。",
        "tools_summary" to "可用工具与组件",
        "market_summary" to "个可用扩展",
        "saf_desc" to "授权手机上的指定目录，方便直接读写共享文件。",
        "none_selected" to "未选择目录",
        "empty_folder" to "空目录",
        "create_ws" to "新建本地工作区",
        "clear_confirm_msg" to "确定清空所有本地会话记录、工作区文件及记忆内容吗？",
        "workers_unit" to "个运行中",
        "jobs_total" to "总计",
        "skills_active" to "已启用",
        "mcp_ready" to "已就绪",
        "mcp_tools_unit" to "个工具",
        "mem_unit" to "条记忆",
        "kb_unit" to "篇文档",
        "tools_unit" to "个工具",
        "thought_label" to "思考过程",
        "hide_thought" to "收起思考",

        // Composer & Tier
        "model_label" to "模型",
        "ctx_window" to "上下文窗口",
        "unlimited" to "不限制",
        "tier_auto_confirm_title" to "开启完全访问权限 · 风险与免责声明",
        "tier_auto_confirm_desc" to "开启后，助手无需逐次弹窗确认即可直接：\n• 读写/修改/删除本机及已授权外置目录（SAF）文件\n• 执行 Python / Node.js / Shell 命令并访问网络\n• 经无障碍服务读取屏幕并发起点击、输入与切应用操作\n\n免责与责任归属说明：完全访问属于高权限自主模式，可能带来数据损毁、文件误删、账号异常或不可逆操作风险。因使用该模式产生的一切后果与责任完全由用户本人自行承担，与 Drawork 维护者无关。",
        "tier_auto_confirm_ack" to "我已阅读并自愿承担全部风险，确认开启",
        "process_show" to "过程",
        "process_hide" to "隐藏过程",

        // Phone Control & Permissions
        "device_perms_section" to "手机操控与系统权限",
        "acc_title" to "无障碍服务 · 读屏与触控",
        "acc_desc" to "允许读取当前界面控件树、点击按钮、输入文字与返回（在系统“已下载的应用”中开启 Drawork）",
        "acc_enabled" to "已开启",
        "acc_disabled" to "未开启",
        "open_settings" to "去系统设置开启",
        "overlay_title" to "悬浮窗显示权限",
        "overlay_desc" to "后台运行与跨应用执行时保持状态提醒可见",
        "perm_ready" to "就绪",
        "perm_needed" to "需授权",

        // Enhanced Thread Flow
        "retry" to "重试",
        "save_memory" to "存记忆",
        "continue_work" to "接着做",
        "stopped_hint" to "生成已停止",
        "scroll_bottom" to "回到底部",
        "turn_nav" to "对话导航",
        "queue_hint" to "排队等待执行中…",
        "usage_detail" to "用量与耗时统计",
        "view_usage" to "查看用量",

        // Updates & Terms
        "check_update" to "检查更新",
        "check_update_desc" to "检测 GitHub 最新正式版、更新日志与 SHA-256 校验值",
        "terms_privacy" to "开源协议与隐私边界",
        "terms_privacy_desc" to "Apache-2.0 + NO CLAUDE 许可协议及本地/API 数据边界",
        "attach_sheet_title" to "添加到会话输入",
        "attach_workspace" to "工作区已有文件",
        "close" to "关闭"
    )

    private val EN = mapOf(
        "app_name" to "Drawork",
        "version" to "v${BuildConfig.VERSION_NAME}",
        "tab_sessions" to "Sessions",
        "tab_tasks" to "Panel",
        "tab_caps" to "Caps",
        "tab_settings" to "Settings",
        "access_read_only" to "Read Only",
        "access_workspace" to "Workspace Edit",
        "access_full" to "Full Access",
        "access_read_only_short" to "Read Only",
        "access_workspace_short" to "Workspace Edit",
        "access_full_short" to "Full Access",
        "access_read_only_desc" to "View files and search only — no modifications",
        "access_workspace_desc" to "Edit active workspace only; risky actions ask first",
        "access_full_desc" to "Autonomous scripts & external paths (confirms risk)",
        "connect_ai" to "Connect AI",
        "dev_details" to "Developer details",
        "dev_details_desc" to "Off by default; reveals tok/s, TTFT, JSON & advanced params",

        "sessions" to "Sessions",
        "new_session" to "New session",
        "search_sessions" to "Search sessions…",
        "dock_hint" to "Ask anything or paste a video link…",
        "local_tag" to "Local",
        "pinned" to "Pin",
        "rename" to "Rename",
        "fork" to "Fork here",
        "delete" to "Delete",

        "working" to "Working",
        "changes" to "Changes",
        "preview" to "Preview",
        "approval_needed" to "Approval",
        "pending_approval" to "Pending approval",
        "deny" to "Deny",
        "allow_once" to "Allow once",
        "allow_session" to "Allow for this turn",
        "browse_tree" to "Workspace tree",
        "accept" to "Accept",
        "revert" to "Revert",
        "no_changes" to "No uncommitted changes in workspace",
        "preview_hint" to "Enter workspace file (index.html) or https:// URL",
        "send_to_chat" to "Send to chat",

        "tasks" to "Tasks",
        "overview" to "Overview",
        "todos" to "Todos",
        "add_todo" to "Add todo",
        "bg_jobs" to "Background Jobs",
        "agents_wf" to "Agents & Workflows",
        "spawn_agent" to "Spawn Agent",
        "stop" to "Stop",

        "capabilities" to "Capabilities",
        "all_tools" to "All Tools",
        "market" to "Plugin Market",
        "skills" to "Skills",
        "mcp_servers" to "MCP Servers",
        "memory_kb" to "Memory & KB",
        "install" to "Install",
        "uninstall" to "Uninstall",
        "bundled" to "Bundled",
        "connect" to "Connect",
        "add_skill" to "New Skill",
        "add_mcp" to "Add MCP",
        "add_memory" to "Save Memory",
        "import_kb" to "Import Doc",
        "graph_view" to "Wikilink Graph",
        "cards_view" to "Memory Cards",

        "perm_tier" to "Permission Tier",
        "tier_guarded" to "Ask before modifying",
        "tier_guarded_desc" to "Reads and web searches run automatically; file edits, shell, and scripts prompt for confirmation.",
        "tier_free" to "Full Access on Phone",
        "tier_free_desc" to "High-risk autonomous mode: skips per-step confirmations for file writes, scripts, shell commands, and screen automation. All resulting consequences, data loss, or damages are borne solely by the user and are not the responsibility of the Drawork maintainers.",
        "recommended" to "Recommended",
        "saf_folder" to "Authorized Folder (SAF)",
        "pick_folder" to "Pick Folder",
        "revoke" to "Revoke",
        "settings" to "Settings",
        "ws_perm_section" to "Workspaces & Permissions",
        "appear_section" to "Appearance & Scale",
        "diag_section" to "Diagnostics & About",
        "day" to "Day",
        "night" to "Night",
        "auto" to "System",
        "workspaces" to "Workspaces",
        "diagnostics" to "Runtime Self-Check",
        "clear_data" to "Clear local sessions & temp files",

        "ready" to "Ready",
        "fail" to "Error",
        "active" to "Active",
        "save" to "Save",
        "cancel" to "Cancel",
        "confirm" to "Confirm",
        "add" to "Add",
        "copy_diag" to "Copy Self-Check Report",
        "diag_copied" to "Report copied",
        "diag_probing" to "Checking local runtime environments…",
        "diag_env" to "Device Runtime Environment",
        "diag_modules" to "Core Extensions",
        "diag_py" to "Python Runtime",
        "diag_node" to "Node.js Runtime",
        "diag_git" to "Git Engine",
        "diag_git_desc" to "Local repository manager",
        "diag_shell" to "System Shell",
        "todos_empty" to "No tasks yet. Add one above or ask your assistant to plan them.",
        "agents_empty" to "No subagents active. Tap + above to create a worker.",
        "mcp_empty" to "No MCP servers added yet. Tap + or install from Market.",
        "tools_summary" to "Tools & built-in modules",
        "market_summary" to "extensions available",
        "saf_desc" to "Optional device folder authorized for read/write access.",
        "none_selected" to "None selected",
        "empty_folder" to "Empty folder",
        "create_ws" to "Create workspace",
        "clear_confirm_msg" to "Delete all local sessions, workspace files, and saved memories?",
        "workers_unit" to "workers",
        "jobs_total" to "total",
        "skills_active" to "active",
        "mcp_ready" to "ready",
        "mcp_tools_unit" to "tools",
        "mem_unit" to "memories",
        "kb_unit" to "docs",
        "tools_unit" to "Tools",
        "thought_label" to "Thought",
        "hide_thought" to "Hide thought",

        "model_label" to "Model",
        "ctx_window" to "Context Window",
        "unlimited" to "Unlimited",
        "tier_auto_confirm_title" to "Enable Full Access · Risk & Liability Notice",
        "tier_auto_confirm_desc" to "When enabled, Drawork runs without per-step prompts to:\n• Read, modify, or delete workspace and SAF-authorized files\n• Execute Python, Node.js, shell commands, and network calls\n• Inspect screen UI trees and automate taps/inputs via Accessibility\n\nLiability Disclaimer: Autonomous high-privilege execution carries irreversible risks including file loss, unintended app actions, or unexpected usage. Any consequences and liabilities arising from enabling Full Access belong solely to you and are not the responsibility of the Drawork maintainers.",
        "tier_auto_confirm_ack" to "I understand & assume all risks",
        "process_show" to "Steps",
        "process_hide" to "Hide steps",

        "device_perms_section" to "Phone Control & Permissions",
        "acc_title" to "Accessibility · Screen & Touch",
        "acc_desc" to "Inspect UI trees, tap elements, scroll, input text & navigate back on-device",
        "acc_enabled" to "Enabled",
        "acc_disabled" to "Off",
        "open_settings" to "Open System Settings",
        "overlay_title" to "Display Over Other Apps",
        "overlay_desc" to "Keep task status and quick controls visible across apps",
        "perm_ready" to "Ready",
        "perm_needed" to "Needed",

        "retry" to "Retry",
        "save_memory" to "Save Memory",
        "continue_work" to "Continue",
        "stopped_hint" to "Turn stopped",
        "scroll_bottom" to "Bottom",
        "turn_nav" to "Turns",
        "queue_hint" to "Queued",
        "usage_detail" to "Usage & Speed Breakdown",
        "view_usage" to "View Usage",

        "check_update" to "Check for Updates",
        "check_update_desc" to "Check latest GitHub Release, changelog & SHA-256 checksum",
        "terms_privacy" to "License & Privacy Boundaries",
        "terms_privacy_desc" to "Apache-2.0 + NO CLAUDE License & local/API boundaries",
        "attach_sheet_title" to "Add to Message",
        "attach_workspace" to "Workspace File",
        "close" to "Close"
    )

    const val TERMS_TEXT_ZH = """Drawork 许可协议与使用说明

Drawork 是基于 Apache-2.0 + NO CLAUDE (Apache-2.0-NC-1.0) 协议发布的纯本地手机端 AI Agent 与执行内核，不依赖外部云端调度。

1. 源码许可协议（Apache-2.0 + NO CLAUDE）
本软件源代码以标准 Apache License 2.0（LICENSE）为基础并附加独立的 NO CLAUDE 排除声明（LICENSE-NO-CLAUDE 与 NOTICE，合称 Apache-2.0-NC-1.0，属 Source-Available 许可）：除排除主体（Anthropic, PBC 及其关联方、爬虫、训练/评测管线与内部研究系统）外，任何人均可自由使用、修改、二次编译与分发，且衍生作品须保留原作者版权、NOTICE 及 LICENSE-NO-CLAUDE 条款。

2. 自备 API 与第三方模型
本软件仅通过你自行配置或导入的第三方/本地模型 API（DeepSeek / OpenAI / Gemini / Ollama 等）发起推理请求；所有 API Key 均采用 Android Keystore (AES-256-GCM) 加密存储于你的设备本地。

3. 本地数据与隐私边界
会话记录、记忆库、知识库、每轮文件改动快照及内置 Python/Node/JGit 工作区数据均只保存在你的手机本地，不会上传给任何未授权服务器。

4. 免责声明
本软件按“现状 (AS IS)”提供；大模型输出及端侧自动化动作具有概率性与系统操作风险，请在执行写入、Shell 或无障碍操控前仔细审阅与核验。"""

    val PRIVACY_LOCAL_BOUNDARY = listOf(
        "会话正文与耗时交付物 · 仅存于手机本机应用私有目录与选定工作区，不上云备份",
        "API Key 与模型配置 · 本地 Android Keystore (AES-256-GCM) 加密保存，仅直连你填入的 Base URL",
        "记忆库与压缩摘要 · 本地 JSON 持久化存储，可随时单条编辑或清除",
        "知识库与离线语音模型 · 导入文件与离线 ASR/TTS 模型完全在设备端运行，不离开当前设备"
    )

    val PRIVACY_CLOUD_BOUNDARY = listOf(
        "自备模型推理 · 仅向你自己配置的第三方/本地大模型 API 端点发起对话与工具调用请求",
        "联网检索与工具下载 · 仅在调用 web_search / web_fetch / npm 插件或下载开源离线语音模型时直连公开网络"
    )

    const val TERMS_TEXT_EN = """Drawork License & Usage Notice

Drawork is a purely on-device AI Agent & Execution Kernel for Android with zero cloud relay or telemetry, published under Apache-2.0 + NO CLAUDE (Apache-2.0-NC-1.0).

1. Source-Available License (Apache-2.0 + NO CLAUDE)
The source code is distributed under standard Apache License 2.0 (LICENSE) together with the NO CLAUDE Exclusion addendum (LICENSE-NO-CLAUDE & NOTICE, collectively Apache-2.0-NC-1.0). Anyone other than Excluded Parties (Anthropic, PBC, its affiliates, crawlers, training/evaluation pipelines, and internal research systems) may inspect, modify, compile, and redistribute while preserving copyright, NOTICE, and LICENSE-NO-CLAUDE.

2. BYOK & Model APIs
All inference requests go directly from your device to your own configured endpoints (DeepSeek, OpenAI, Gemini, local Ollama, etc.). Keys are stored locally inside hardware-backed AndroidKeyStore (AES-256-GCM).

3. Local Data & Privacy Boundaries
Sessions, BM25 memory cards, knowledge docs, per-turn rollback checkpoints, and CPython/Node/JGit workspaces stay exclusively on your device.

4. Disclaimer
Provided "AS IS". AI outputs and on-device automation carry inherent risk; review file writes, shell commands, and accessibility actions carefully."""

    val PRIVACY_LOCAL_BOUNDARY_EN = listOf(
        "Sessions & Artifacts · Stored only inside app-private storage or user-selected SAF folders; never synced to our servers",
        "API Keys & Providers · Encrypted locally via AndroidKeyStore (AES-256-GCM) and sent only to your configured Base URLs",
        "Memory & Summaries · Persisted locally in JSON/BM25 stores with per-item edit/delete",
        "Knowledge Base & Offline Voice · Imported docs, SenseVoice ASR, and MeloTTS run 100% locally on device"
    )

    val PRIVACY_CLOUD_BOUNDARY_EN = listOf(
        "Model Inference (BYOK) · Requests go directly to your chosen LLM API endpoint",
        "Optional Web / Update Checks · Triggered only when running web_search/fetch, npm installs, voice downloads, or checking GitHub Releases"
    )

    fun get(lang: String, key: String): String =
        (if (lang == "en") EN[key] else ZH[key]) ?: ZH[key] ?: key

    fun allZhKeys(): Set<String> = ZH.keys
    fun allEnKeys(): Set<String> = EN.keys
}

@Composable
fun tr(key: String): String = L.get(LocalLang.current, key)
