package com.dra.app.harness

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

// ── Skills (`SKILL.md` storage + toggle + discover) ────────────────────────────
data class SkillEntry(
    val id: String,
    val name: String,
    val description: String,
    val source: String, // "builtin", "local", "market", "sdk"
    val enabled: Boolean,
    val body: String,
    val nameEn: String = "",
    val descriptionEn: String = ""
) {
    fun displayName(zh: Boolean): String = if (zh) name else nameEn.ifBlank { name }
    fun displayDescription(zh: Boolean): String = if (zh) description else descriptionEn.ifBlank { description }
}

class SkillStore(private val ctx: Context) {
    internal val appFilesDir: File get() = ctx.filesDir
    private val prefs = ctx.getSharedPreferences("dra_skills", Context.MODE_PRIVATE)
    private val skillsDir = File(ctx.filesDir, "skills").apply { if (!isDirectory) mkdirs() }

    private val builtins = listOf(
        SkillEntry(
            id = "video-deconstruct",
            name = "短视频结构拆解",
            description = "将视频字幕与时间轴按 Hook / 结构 / 节奏 / 复刻要点输出为 Markdown 报告。",
            source = "builtin",
            enabled = true,
            body = "Focus on 3-second hook, pacing per beat, retention peaks, and actionable replication bullets.",
            nameEn = "Video Structure Deconstruction",
            descriptionEn = "Break down video transcripts and timelines into Hook, Beat Structure, Pacing, and Replication reports."
        ),
        SkillEntry(
            id = "excel-data-audit",
            name = "表格与数据审计",
            description = "读取 CSV/XLSX 表格，用本地 Python 3.13 或 Node 进行聚合、去重与异常核查。",
            source = "builtin",
            enabled = true,
            body = "Use read_table first to inspect schema, then run_python / run_js for exact calculations rather than mental math.",
            nameEn = "Spreadsheet & Data Audit",
            descriptionEn = "Parse CSV/XLSX tables and compute exact aggregations, deduplication, and anomaly audits via local Python 3.13 / Node."
        ),
        SkillEntry(
            id = "code-review-strict",
            name = "代码变更审校",
            description = "基于 diff 检查边界条件、重复逻辑、空值处理与安全性，并给出清晰改法。",
            source = "builtin",
            enabled = false,
            body = "Review diffs line-by-line, verify edge cases, never invent unverified APIs.",
            nameEn = "Strict Diff Code Review",
            descriptionEn = "Audit code diffs line-by-line for edge cases, duplicated logic, null safety, and security."
        ),
        SkillEntry(
            id = "kb-research-notes",
            name = "知识库双链整理",
            description = "将读取到的文档提炼为带 [[wikilink]] 标签的长期记忆卡片。",
            source = "builtin",
            enabled = true,
            body = "Extract key facts, entities, and cross-link concepts using [[Concept]] notation.",
            nameEn = "Knowledge Base [[Wikilinks]]",
            descriptionEn = "Distill analyzed documents and artifacts into connected [[wikilink]] long-term memory cards."
        )
    )

    fun list(): List<SkillEntry> {
        val out = ArrayList<SkillEntry>()
        for (b in builtins) {
            val en = prefs.getBoolean("en_${b.id}", b.enabled)
            out.add(b.copy(enabled = en))
        }
        skillsDir.listFiles()?.filter { it.isFile && (it.name.endsWith(".md") || it.name.endsWith(".json")) }
            ?.sortedBy { it.name }
            ?.forEach { f ->
                val raw = runCatching { f.readText() }.getOrDefault("")
                val (meta, body) = parseFrontmatter(raw)
                val id = f.nameWithoutExtension
                val name = meta["name"]?.ifBlank { id } ?: id
                val desc = meta["description"] ?: body.lines().firstOrNull { it.isNotBlank() }.orEmpty().take(100)
                val en = prefs.getBoolean("en_$id", true)
                out.add(SkillEntry(id, name, desc, "local", en, body))
            }
        return out
    }

    fun setEnabled(id: String, enabled: Boolean) {
        prefs.edit().putBoolean("en_$id", enabled).apply()
    }

    fun saveSkill(idRaw: String, name: String, description: String, body: String): SkillEntry {
        val id = HarnessCore.safeName(idRaw.lowercase().replace(' ', '-'), "skill_${System.currentTimeMillis().toString(36)}")
        val md = buildString {
            append("---\n")
            append("name: ").append(name.trim()).append('\n')
            append("description: ").append(description.trim()).append('\n')
            append("---\n\n")
            append(body.trim()).append('\n')
        }
        File(skillsDir, "$id.md").writeText(md, Charsets.UTF_8)
        prefs.edit().putBoolean("en_$id", true).apply()
        return SkillEntry(id, name, description, "local", true, body)
    }

    fun deleteSkill(id: String): Boolean {
        val clean = id.trim()
        if (clean.isBlank() || clean.contains('/') || clean.contains('\\') || clean.contains("..")) return false
        val f = File(skillsDir, "$clean.md")
        val rootCanon = runCatching { skillsDir.canonicalPath }.getOrNull() ?: return false
        val fCanon = runCatching { f.canonicalPath }.getOrNull() ?: return false
        if (!fCanon.startsWith(rootCanon + File.separator)) return false
        return if (f.isFile) {
            prefs.edit().remove("en_$clean").apply()
            f.delete()
        } else false
    }

    fun activePromptSection(): String {
        val active = list().filter { it.enabled }
        if (active.isEmpty()) return ""
        return buildString {
            append("\nActive Skills:\n")
            for (s in active) {
                append("- ").append(s.name).append(" (").append(s.id).append("): ").append(s.description)
                if (s.body.isNotBlank()) append("\n  Guidance: ").append(s.body.take(400))
                append('\n')
            }
        }
    }

    companion object {
        fun parseFrontmatter(md: String): Pair<Map<String, String>, String> {
            val trimmed = md.trimStart()
            if (!trimmed.startsWith("---")) return emptyMap<String, String>() to md
            val endIdx = trimmed.indexOf("\n---", 3)
            if (endIdx < 0) return emptyMap<String, String>() to md
            val fm = trimmed.substring(3, endIdx).lines()
            val meta = LinkedHashMap<String, String>()
            for (l in fm) {
                val idx = l.indexOf(':')
                if (idx > 0) meta[l.substring(0, idx).trim().lowercase()] = l.substring(idx + 1).trim().trim('"', '\'')
            }
            val body = trimmed.substring(endIdx + 4).trim()
            return meta to body
        }
    }
}

// ── Plugin Market (curated Skills/MCP/JS catalog + GitHub / URL / marketplace.json importer) ──
data class MarketEntry(
    val id: String,
    val title: String,
    val kind: String, // "runtime", "tool", "skill", "mcp"
    val category: String,
    val description: String,
    val version: String,
    val pkg: String = "",
    val bundled: Boolean = false,
    val mobileCompatible: Boolean = true,
    val compatNote: String = "",
    val defaultUrl: String = "",
    val author: String = "Drawork",
    val sourceUrl: String = "",
    val provides: List<String> = emptyList(),
    val skillBody: String = "",
    val featured: Boolean = false,
    val custom: Boolean = false,
    val titleEn: String = "",
    val categoryEn: String = "",
    val descriptionEn: String = "",
    val providesEn: List<String> = emptyList()
) {
    fun displayTitle(zh: Boolean): String = if (zh) title else titleEn.ifBlank { title }
    fun displayDescription(zh: Boolean): String = if (zh) description else descriptionEn.ifBlank { description }
    fun displayProvides(zh: Boolean): List<String> = if (zh || providesEn.isEmpty()) provides else providesEn
    fun displayCategory(zh: Boolean): String {
        if (zh) return category
        if (categoryEn.isNotBlank()) return categoryEn
        return when (category) {
            "开发" -> "Dev"
            "效率" -> "Productivity"
            "设计" -> "Design"
            "办公" -> "Office"
            "联网" -> "Web"
            "自动化" -> "Automation"
            "文档" -> "Docs"
            "知识" -> "Knowledge"
            "协作" -> "Collab"
            "数据" -> "Data"
            "业务" -> "Business"
            "模型" -> "Models"
            "表格" -> "Tables"
            "识别" -> "OCR"
            "社区" -> "Community"
            else -> category
        }
    }
}

class PluginMarket(
    private val runtimes: EngineRuntimes,
    private val skills: SkillStore,
    private val mcp: McpManager
) {
    private val customFile = File(skills.appFilesDir, "custom_market.json")

    private val catalog = listOf(
        // Featured Skills (workflow plugins)
        MarketEntry(
            id = "skill-code-review",
            title = "多维代码审校 (Code Review)",
            kind = "skill",
            category = "开发",
            description = "像资深 Reviewer 一样按正确性、边界条件、重复逻辑、性能与安全维度审查变更 Diff。",
            version = "1.2.0",
            author = "Drawork",
            provides = listOf("Diff 逐行审校", "阻塞/建议分级", "防脆弱修改清单"),
            skillBody = "Conduct multi-axis code review before finishing edits: check correctness, edge cases, duplicated logic, type safety, and error handling. Verify claims against actual edited files.",
            featured = true,
            titleEn = "Multi-Axis Code Review",
            descriptionEn = "Audit code diffs across correctness, edge cases, duplication, performance, and security like a staff reviewer.",
            providesEn = listOf("Line-by-Line Diff Audit", "Blocker / Advice Tiers", "Anti-Fragile Checklist")
        ),
        MarketEntry(
            id = "skill-tdd-loop",
            title = "TDD 红绿重构开发流",
            kind = "skill",
            category = "开发",
            description = "修 Bug 或实现逻辑前先写可复现的失败单测，再最小改动变绿并精简重构。",
            version = "1.1.0",
            author = "Drawork",
            provides = listOf("Red-Green-Refactor", "禁止无证据断言通过", "回归单测"),
            skillBody = "Follow red-green-refactor: write or run a failing test reproducing the requirement first, implement the minimal clean fix, and confirm the full suite passes after final edits.",
            featured = true,
            titleEn = "TDD Red-Green-Refactor Workflow",
            descriptionEn = "Write a failing reproduction test before fixing bugs or adding logic, then implement cleanly and refactor.",
            providesEn = listOf("Red-Green-Refactor", "Evidence-Only Pass", "Regression Tests")
        ),
        MarketEntry(
            id = "skill-systematic-debug",
            title = "系统化根因排障",
            kind = "skill",
            category = "效率",
            description = "遇到测试失败、构建报错或异常行为时，通过假设验证与精准采样锁定根因，杜绝盲猜。",
            version = "1.0.4",
            author = "Drawork",
            provides = listOf("复现定位", "假设验证", "最小影响修复"),
            skillBody = "Debug systematically: inspect exact logs/stacktraces, isolate variables, verify the root cause mechanism with real output before editing, never guess fixes blindly.",
            featured = true,
            titleEn = "Systematic Root-Cause Debugging",
            descriptionEn = "Isolate root causes using hypothesis testing and log sampling instead of guessing blind fixes.",
            providesEn = listOf("Repro Isolation", "Hypothesis Testing", "Minimal Patch")
        ),
        MarketEntry(
            id = "skill-spec-architect",
            title = "Spec 规格先行架构",
            kind = "skill",
            category = "效率",
            description = "复杂需求先拆解模块边界、数据结构与验收清单，再分阶段稳定落地。",
            version = "1.0.2",
            author = "Drawork",
            provides = listOf("需求拆解", "契约优先", "验收 Checklist"),
            skillBody = "Before writing complex multi-file code, define explicit scope, interfaces, data models, and acceptance criteria.",
            featured = false,
            titleEn = "Spec-Driven Architecture",
            descriptionEn = "Define module boundaries, data contracts, and acceptance checklists before implementing complex tasks.",
            providesEn = listOf("Scope Decomposition", "Contract First", "Acceptance Checklist")
        ),
        MarketEntry(
            id = "skill-frontend-polish",
            title = "现代移动端 UI 审校",
            kind = "skill",
            category = "设计",
            description = "针对纯白极简与深色高对比界面的字体层级、间距节奏、WCAG 对比度与动效微交互规范。",
            version = "1.1.0",
            author = "Drawork UI",
            provides = listOf("排版节奏", "语义色彩令牌", "交互状态反馈"),
            skillBody = "Design clean interfaces with clear typographic hierarchy, consistent spacing tokens, high-contrast WCAG AA text, and responsive touch targets.",
            featured = true,
            titleEn = "Modern Mobile UI Polish",
            descriptionEn = "Refine typography hierarchy, spacing rhythm, WCAG AA contrast, and tactile micro-interactions.",
            providesEn = listOf("Type Hierarchy", "Semantic Color Tokens", "Interactive Feedback")
        ),
        MarketEntry(
            id = "skill-weekly-report",
            title = "周报自动汇总 Skill",
            kind = "skill",
            category = "办公",
            description = "把每日 Todo 与 Git 提交记录自动提炼为结构化周报与下周计划。",
            version = "1.0.0",
            author = "drawork",
            provides = listOf("Git 日志提炼", "Todo 汇总", "下周计划"),
            skillBody = "Summarize commits, completed tasks, and next week's milestones concisely with concrete deliverables.",
            titleEn = "Automated Weekly Report",
            descriptionEn = "Synthesize daily todos and Git commits into structured weekly status reports and next-week milestones.",
            providesEn = listOf("Git Commit Digest", "Todo Summary", "Next Week Plan")
        ),

        // MCP Plugins (One-click install & live tool discovery)
        MarketEntry(
            id = "mcp-context7",
            title = "Context7 官方文档 MCP",
            kind = "mcp",
            category = "联网",
            description = "实时检索开源库与框架最新官方 API 文档与代码示例，避免过时用法。",
            version = "1.3.0",
            author = "Upstash",
            sourceUrl = "https://github.com/upstash/context7",
            provides = listOf("resolve-library-id", "get-library-docs"),
            defaultUrl = "https://mcp.context7.com/mcp",
            featured = true,
            titleEn = "Context7 Live Docs MCP",
            descriptionEn = "Fetch up-to-date official API docs and code examples for open-source frameworks in real time."
        ),
        MarketEntry(
            id = "mcp-deepwiki",
            title = "DeepWiki 开源仓库解读 MCP",
            kind = "mcp",
            category = "联网",
            description = "直接向任意 GitHub 开源仓库提问架构设计与模块源码关系。",
            version = "1.0.0",
            author = "Devin / Cognition",
            sourceUrl = "https://deepwiki.com",
            provides = listOf("read_wiki_structure", "read_wiki_contents", "ask_question"),
            defaultUrl = "https://mcp.deepwiki.com/mcp",
            featured = true,
            titleEn = "DeepWiki Repo Explorer MCP",
            descriptionEn = "Inspect architecture and ask targeted questions directly against public GitHub repositories."
        ),
        MarketEntry(
            id = "mcp-fetch",
            title = "Web Fetch 网页抓取 MCP",
            kind = "mcp",
            category = "联网",
            description = "远程 HTTP MCP 网页正文抓取与结构化提取服务。",
            version = "1.0.0",
            author = "MCP Official",
            provides = listOf("fetch"),
            defaultUrl = "https://remote.mcpservers.org/fetch/mcp",
            titleEn = "Web Fetch MCP",
            descriptionEn = "Remote HTTP MCP server for clean webpage content extraction."
        ),
        MarketEntry(
            id = "mcp-exa",
            title = "Exa AI 全网深度搜索 MCP",
            kind = "mcp",
            category = "联网",
            description = "语义级全网网页搜索、代码检索与公司研究。",
            version = "1.0.0",
            author = "Exa Labs",
            sourceUrl = "https://exa.ai",
            provides = listOf("web_search_exa", "get_code_context_exa"),
            defaultUrl = "https://mcp.exa.ai/mcp",
            featured = true,
            titleEn = "Exa AI Semantic Search MCP",
            descriptionEn = "Neural semantic web search, code context lookup, and company research."
        ),
        MarketEntry(
            id = "mcp-github",
            title = "GitHub 官方仓库协作 MCP",
            kind = "mcp",
            category = "开发",
            description = "读取 Issue / PR / 代码文件 / 提交历史并创建分支审查（需在请求头填入 PAT）。",
            version = "1.0.0",
            author = "GitHub",
            sourceUrl = "https://github.com/github/github-mcp-server",
            provides = listOf("get_issue", "list_pull_requests", "search_code"),
            defaultUrl = "https://api.githubcopilot.com/mcp/",
            featured = true,
            titleEn = "GitHub Official MCP",
            descriptionEn = "Query issues, pull requests, repository code, and commits via GitHub PAT."
        ),
        MarketEntry(
            id = "mcp-seq-thinking",
            title = "Sequential Thinking 逻辑推演 MCP",
            kind = "mcp",
            category = "效率",
            description = "分步反思、分支假设与长链路推理辅助服务。",
            version = "1.0.0",
            author = "MCP Reference",
            provides = listOf("sequentialthinking"),
            defaultUrl = "https://remote.mcpservers.org/sequentialthinking/mcp",
            titleEn = "Sequential Thinking MCP",
            descriptionEn = "Step-by-step reflection, branching hypotheses, and structured multi-hop reasoning."
        ),
        MarketEntry(
            id = "mcp-playwright",
            title = "Playwright 远程浏览器自动化 MCP",
            kind = "mcp",
            category = "自动化",
            description = "驱动无头浏览器执行页面快照、点击、表单与前端验证。",
            version = "1.0.0",
            author = "Microsoft",
            provides = listOf("browser_navigate", "browser_snapshot", "browser_click"),
            defaultUrl = "https://remote.mcpservers.org/playwright/mcp",
            titleEn = "Playwright Browser MCP",
            descriptionEn = "Drive headless browser snapshots, clicks, form inputs, and UI checks remotely."
        ),
        MarketEntry(
            id = "mcp-cloudflare-docs",
            title = "Cloudflare 官方文档检索 MCP",
            kind = "mcp",
            category = "文档",
            description = "免鉴权直连 Cloudflare Workers / R2 / Pages 官方最新开发文档。",
            version = "1.0.0",
            author = "Cloudflare",
            sourceUrl = "https://developers.cloudflare.com",
            provides = listOf("search_cloudflare_documentation"),
            defaultUrl = "https://docs.mcp.cloudflare.com/mcp",
            titleEn = "Cloudflare Docs MCP",
            descriptionEn = "Unauthenticated search across Cloudflare Workers, R2, and Pages official docs."
        ),
        MarketEntry(
            id = "mcp-tavily",
            title = "Tavily 实时搜索与抽取 MCP",
            kind = "mcp",
            category = "联网",
            description = "针对 AI Agent 优化的实时新闻、网页检索与全文提取（附 API Key）。",
            version = "1.0.0",
            author = "Tavily",
            sourceUrl = "https://tavily.com",
            provides = listOf("tavily-search", "tavily-extract"),
            defaultUrl = "https://mcp.tavily.com/mcp/",
            titleEn = "Tavily Search & Extract MCP",
            descriptionEn = "Agent-optimized live news search and full-text extraction (requires Tavily API key)."
        ),
        MarketEntry(
            id = "mcp-notion",
            title = "Notion 知识库读写 MCP",
            kind = "mcp",
            category = "知识",
            description = "搜索、创建与更新 Notion 页面与数据库条目（OAuth/Bearer）。",
            version = "1.0.0",
            author = "Notion",
            sourceUrl = "https://developers.notion.com",
            provides = listOf("notion-search", "notion-fetch", "notion-create-pages"),
            defaultUrl = "https://mcp.notion.com/mcp",
            titleEn = "Notion Workspace MCP",
            descriptionEn = "Search, read, create, and update Notion pages and databases (OAuth / Bearer)."
        ),
        MarketEntry(
            id = "mcp-linear",
            title = "Linear 项目与需求追踪 MCP",
            kind = "mcp",
            category = "协作",
            description = "查询与指派团队研发 Issue、Cycle 与项目状态。",
            version = "1.0.0",
            author = "Linear",
            sourceUrl = "https://linear.app",
            provides = listOf("list_issues", "create_issue", "update_issue"),
            defaultUrl = "https://mcp.linear.app/mcp",
            titleEn = "Linear Issue Tracking MCP",
            descriptionEn = "Query and manage engineering issues, cycles, and team roadmaps."
        ),
        MarketEntry(
            id = "mcp-supabase",
            title = "Supabase 数据库与 SQL MCP",
            kind = "mcp",
            category = "数据",
            description = "远程查看表结构、执行只读 SQL 诊断与 Edge Functions 状态。",
            version = "1.0.0",
            author = "Supabase",
            sourceUrl = "https://supabase.com",
            provides = listOf("execute_sql", "list_tables", "get_logs"),
            defaultUrl = "https://mcp.supabase.com/mcp",
            titleEn = "Supabase SQL & Edge MCP",
            descriptionEn = "Inspect schemas, run read-only SQL diagnostics, and check Edge Function logs."
        ),
        MarketEntry(
            id = "mcp-neon",
            title = "Neon Serverless Postgres MCP",
            kind = "mcp",
            category = "数据",
            description = "管理 Postgres 分支数据库并安全执行迁移检查。",
            version = "1.0.0",
            author = "Neon",
            provides = listOf("run_sql", "describe_table_schema"),
            defaultUrl = "https://mcp.neon.tech/mcp",
            titleEn = "Neon Serverless Postgres MCP",
            descriptionEn = "Manage serverless Postgres branches and inspect table schemas safely."
        ),
        MarketEntry(
            id = "mcp-stripe",
            title = "Stripe 支付与账单分析 MCP",
            kind = "mcp",
            category = "业务",
            description = "检索订阅账单、支付流水与客户发票详情（Bearer Key）。",
            version = "1.0.0",
            author = "Stripe",
            provides = listOf("list_customers", "list_invoices", "retrieve_balance"),
            defaultUrl = "https://mcp.stripe.com",
            titleEn = "Stripe Billing & Payments MCP",
            descriptionEn = "Inspect subscriptions, customer invoices, and balances using a Bearer key."
        ),
        MarketEntry(
            id = "mcp-hf",
            title = "HuggingFace 模型与论文检索 MCP",
            kind = "mcp",
            category = "模型",
            description = "搜索开源权重、数据集与每日 arXiv 论文摘要。",
            version = "1.0.0",
            author = "HuggingFace",
            provides = listOf("model_search", "dataset_search", "paper_search"),
            defaultUrl = "https://huggingface.co/mcp",
            titleEn = "HuggingFace Hub & Papers MCP",
            descriptionEn = "Search open-source weights, datasets, and daily arXiv research papers."
        ),
        MarketEntry(
            id = "mcp-sentry",
            title = "Sentry 线上崩溃与性能诊断 MCP",
            kind = "mcp",
            category = "开发",
            description = "拉取应用线上 Exception Stacktrace 与用户影响面分析。",
            version = "1.0.0",
            author = "Sentry",
            provides = listOf("find_issues", "get_issue_details"),
            defaultUrl = "https://mcp.sentry.dev/mcp",
            titleEn = "Sentry Crash & Trace MCP",
            descriptionEn = "Pull production exception stacktraces and user-impact summaries."
        ),
        MarketEntry(
            id = "mcp-figma",
            title = "Figma 设计稿规范读取 MCP",
            kind = "mcp",
            category = "设计",
            description = "读取 Figma 图层树、设计 Token 颜色间距与导出切图说明。",
            version = "1.0.0",
            author = "Figma",
            provides = listOf("get_design_context", "get_variable_defs"),
            defaultUrl = "https://mcp.figma.com/mcp",
            titleEn = "Figma Design Specs MCP",
            descriptionEn = "Inspect Figma layer hierarchies, variable tokens, and layout specs."
        ),

        // Core Bundled Runtimes
        MarketEntry("cpython", "Python 3.13", "runtime", "开发", "内嵌 CPython 3.13 解释器，本地运行数据统计与 JSON 处理。", "3.13.9", bundled = true, author = "Chaquo / CPython", provides = listOf("run_python", "std-lib", "数据分析"), titleEn = "Python 3.13 (Embedded)", descriptionEn = "Bundled CPython 3.13 interpreter for offline stats, Excel/PDF audits, and JSON workflows.", providesEn = listOf("run_python", "std-lib", "Data Analytics")),
        MarketEntry("javet-node", "Node.js (Javet)", "runtime", "开发", "内嵌 V8 + Node.js v26 引擎，支持纯 JS 库与脚本。", "26.10.0", bundled = true, author = "Javet V8", provides = listOf("run_js", "npm 纯 JS 包"), titleEn = "Node.js v26 (Javet V8)", descriptionEn = "Embedded V8 + Node.js v26 engine executing pure-JS scripts and npm utilities locally.", providesEn = listOf("run_js", "Pure-JS npm")),
        MarketEntry("jgit", "Git (JGit)", "runtime", "开发", "纯 JVM Git 引擎，本地查看状态、差异、提交历史与快照。", "5.13.5", bundled = true, author = "Eclipse JGit", provides = listOf("git_ops", "status / diff / log"), titleEn = "Git (Eclipse JGit)", descriptionEn = "Pure JVM Git engine for on-device status, diffs, commits, branches, and workspace snapshots."),

        // Pure-JS npm Tool Plugins
        MarketEntry("lodash-js", "Lodash 集合引擎", "tool", "数据", "纯 JS 数据与集合处理实用库，可用于 run_js。", "4.17.21", pkg = "lodash", author = "npm / lodash", sourceUrl = "https://www.npmjs.com/package/lodash", provides = listOf("require('lodash')"), titleEn = "Lodash Collection Utils", descriptionEn = "Pure-JS array, object, and collection utility library for run_js."),
        MarketEntry("marked-js", "Marked Markdown 解析", "tool", "文档", "轻量高速 Markdown 解析与转换纯 JS 库。", "15.0.0", pkg = "marked", author = "npm / marked", sourceUrl = "https://www.npmjs.com/package/marked", provides = listOf("require('marked')"), titleEn = "Marked Markdown Parser", descriptionEn = "Lightweight high-speed pure-JS Markdown parser and compiler."),
        MarketEntry("papaparse-js", "PapaParse CSV 解析", "tool", "表格", "高速 CSV 流式解析与反序列化纯 JS 库。", "5.4.1", pkg = "papaparse", author = "npm / papaparse", sourceUrl = "https://www.npmjs.com/package/papaparse", provides = listOf("require('papaparse')"), titleEn = "PapaParse CSV Parser", descriptionEn = "Fast pure-JS streaming CSV parser and serializer."),
        MarketEntry("tesseract", "Tesseract.js OCR", "tool", "识别", "纯 WASM OCR 文字识别库（需在首次识别时拉取语言数据）。", "7.0.0", pkg = "tesseract.js", author = "naptha", provides = listOf("require('tesseract.js')"), titleEn = "Tesseract.js WASM OCR", descriptionEn = "Pure-WASM optical character recognition package (downloads tessdata on first use)."),

        // Desktop W^X reference entries
        MarketEntry("pandoc", "Pandoc", "tool", "文档", "多格式文档互转。Android W^X 禁止执行独立原生二进制。", "0.2.0", pkg = "pandoc-bin", mobileCompatible = false, compatNote = "Native CLI bin cannot execute under Android W^X; use built-in export_file for docx/xlsx/pdf.", descriptionEn = "Document format converter. Blocked on Android W^X; use built-in export_file instead."),
        MarketEntry("ripgrep", "ripgrep", "tool", "开发", "高速全文搜索二进制；手机端已由内建 search_text 提供。", "13.0.0", pkg = "ripgrep-bin", mobileCompatible = false, compatNote = "Native CLI bin blocked by W^X; search_text is built-in.", descriptionEn = "Fast CLI text search binary; replaced natively by built-in search_text on Android.")
    )

    private fun loadCustom(): MutableList<MarketEntry> {
        if (!customFile.isFile) return ArrayList()
        val arr = JsonCodec.parseList(runCatching { customFile.readText(Charsets.UTF_8) }.getOrDefault("[]"))
        val out = ArrayList<MarketEntry>()
        for (raw in arr) {
            val m = raw as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) continue
            @Suppress("UNCHECKED_CAST")
            val provides = (m["provides"] as? List<*>)?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } } ?: emptyList()
            out.add(
                MarketEntry(
                    id = id,
                    title = HarnessCore.mapStr(m, "title", id),
                    kind = HarnessCore.mapStr(m, "kind", "skill"),
                    category = HarnessCore.mapStr(m, "category", "社区"),
                    description = HarnessCore.mapStr(m, "description"),
                    version = HarnessCore.mapStr(m, "version", "1.0.0"),
                    pkg = HarnessCore.mapStr(m, "pkg"),
                    bundled = false,
                    mobileCompatible = HarnessCore.mapBool(m, "mobileCompatible", true),
                    compatNote = HarnessCore.mapStr(m, "compatNote"),
                    defaultUrl = HarnessCore.mapStr(m, "defaultUrl"),
                    author = HarnessCore.mapStr(m, "author", "GitHub / URL"),
                    sourceUrl = HarnessCore.mapStr(m, "sourceUrl"),
                    provides = provides,
                    skillBody = HarnessCore.mapStr(m, "skillBody"),
                    featured = HarnessCore.mapBool(m, "featured", false),
                    custom = true
                )
            )
        }
        return out
    }

    private fun saveCustom(entries: List<MarketEntry>) {
        val raw = entries.map { e ->
            linkedMapOf<String, Any?>(
                "id" to e.id,
                "title" to e.title,
                "kind" to e.kind,
                "category" to e.category,
                "description" to e.description,
                "version" to e.version,
                "pkg" to e.pkg,
                "mobileCompatible" to e.mobileCompatible,
                "compatNote" to e.compatNote,
                "defaultUrl" to e.defaultUrl,
                "author" to e.author,
                "sourceUrl" to e.sourceUrl,
                "provides" to e.provides,
                "skillBody" to e.skillBody,
                "featured" to e.featured
            )
        }
        customFile.writeText(JsonCodec.write(raw), Charsets.UTF_8)
    }

    fun list(filterKind: String = "all"): List<MarketEntry> {
        val all = catalog + loadCustom()
        return when (filterKind) {
            "all" -> all
            "featured" -> all.filter { it.featured }
            "installed" -> all.filter { isInstalled(it) }
            else -> all.filter { it.kind == filterKind }
        }
    }

    fun isInstalled(e: MarketEntry): Boolean = when {
        e.bundled -> true
        e.kind == "tool" && e.pkg.isNotBlank() -> runtimes.listInstalledPackages().any {
            it["pkg"]?.toString()?.equals(e.pkg, ignoreCase = true) == true
        }
        e.kind == "skill" -> skills.list().any { it.id == e.id }
        e.kind == "mcp" -> mcp.list().any { it.id == e.id }
        else -> false
    }

    fun install(e: MarketEntry): ToolOutput = installWithProgress(e) { _, _, _ -> }

    fun installWithProgress(
        e: MarketEntry,
        onProgress: (phase: String, progress: Float, note: String) -> Unit
    ): ToolOutput = when {
        e.bundled -> {
            onProgress("done", 1f, "${e.title} 已内置")
            ToolOutput(true, "Already bundled", "${e.title} is built into this app.")
        }
        !e.mobileCompatible -> {
            onProgress("error", 0f, e.compatNote.ifBlank { "当前平台不支持" })
            ToolOutput(false, "Incompatible on Android", e.compatNote)
        }
        e.kind == "tool" -> {
            runtimes.installTool(mapOf("pkg" to e.pkg), onProgress)
        }
        e.kind == "skill" -> {
            onProgress("resolve", 0.30f, "正在校验 Skill 规范…")
            val body = e.skillBody.ifBlank { e.description }
            onProgress("extract", 0.78f, "正在写入 SKILL.md…")
            skills.saveSkill(e.id, e.title, e.description, body)
            onProgress("done", 1f, "已安装技能 ${e.title}")
            ToolOutput(true, "已安装技能 ${e.title}", "Saved skill '${e.title}' to SKILL.md.")
        }
        e.kind == "mcp" -> {
            onProgress("resolve", 0.22f, "正在注册 MCP 服务…")
            mcp.addServer(McpServerConfig(id = e.id, name = e.title, transport = "http", url = e.defaultUrl, enabled = true))
            onProgress("download", 0.62f, "正在握手探测工具列表…")
            val probed = mcp.connectAndDiscover(e.id)
            if (probed.status == "ready") {
                onProgress("done", 1f, "已安装并连接（${probed.tools.size} 工具）")
                ToolOutput(true, "已安装并连接 ${e.title} (${probed.tools.size} 工具)", "Added & probed ${e.title}.")
            } else {
                val hint = probed.error.ifBlank { "待配置鉴权或网络离线" }.take(48)
                onProgress("done", 1f, "已添加 MCP ${e.title}（$hint）")
                ToolOutput(true, "已添加 MCP ${e.title}", "Added MCP server '${e.title}' ($hint).")
            }
        }
        else -> {
            onProgress("error", 0f, "不支持的插件类型：${e.kind}")
            ToolOutput(false, "Unknown market item", "Unsupported item kind: ${e.kind}")
        }
    }

    fun uninstall(e: MarketEntry): ToolOutput = when {
        e.bundled -> ToolOutput(false, "Built-in runtime", "${e.title} is a core bundled runtime.")
        e.kind == "tool" -> runtimes.removeTool(mapOf("pkg" to e.pkg))
        e.kind == "skill" -> {
            skills.deleteSkill(e.id)
            ToolOutput(true, "已卸载技能 ${e.title}", "Removed skill ${e.title}.")
        }
        e.kind == "mcp" -> {
            mcp.removeServer(e.id)
            ToolOutput(true, "已移除 MCP ${e.title}", "Removed MCP server ${e.title}.")
        }
        else -> ToolOutput(false, "Cannot uninstall", "Cannot uninstall ${e.title}.")
    }

    fun removeCustomEntry(id: String): Boolean {
        val list = loadCustom()
        val removed = list.removeAll { it.id == id }
        if (removed) saveCustom(list)
        return removed
    }

    /**
     * Online plugin importer:
     * Accepts GitHub `owner/repo` / URL, `marketplace.json`, `plugin.json`, `.mcp.json`, `SKILL.md`, or remote MCP URL.
     */
    fun importFromUrlOrRepo(rawInput: String): ToolOutput {
        val input = rawInput.trim()
        if (input.isBlank()) return ToolOutput(false, "请输入仓库或插件地址", "Empty plugin source.")

        val candidates = ArrayList<String>()
        val ghRepoRegex = Regex("""^(?:https?://github\.com/)?([A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+?)(?:\.git|/tree/[^/]+/?|/blob/[^/]+/(.+))?$""")
        val ghMatch = ghRepoRegex.matchEntire(input)
        val repoName = ghMatch?.groupValues?.getOrNull(1).orEmpty()
        val blobPath = ghMatch?.groupValues?.getOrNull(2).orEmpty()

        if (ghMatch != null && !input.contains("raw.githubusercontent.com")) {
            val baseBranches = listOf("main", "master")
            if (blobPath.isNotBlank()) {
                baseBranches.forEach { br -> candidates.add("https://raw.githubusercontent.com/$repoName/$br/$blobPath") }
            } else {
                listOf(".claude-plugin/marketplace.json", "marketplace.json", ".claude-plugin/plugin.json", "plugin.json", ".mcp.json", "SKILL.md", "README.md").forEach { path ->
                    candidates.add("https://raw.githubusercontent.com/$repoName/main/$path")
                }
                candidates.add("https://raw.githubusercontent.com/$repoName/master/SKILL.md")
                candidates.add("https://raw.githubusercontent.com/$repoName/master/README.md")
            }
        } else {
            candidates.add(input)
        }

        val added = ArrayList<MarketEntry>()
        for (url in candidates) {
            val res = PhoneHttp.call(url)
            if (!res.ok || res.text.isBlank()) continue
            val txt = res.text.trim()
            if (txt.startsWith("{") || txt.startsWith("[")) {
                val parsed = parseManifestEntries(txt, url, repoName.ifBlank { url })
                if (parsed.isNotEmpty()) {
                    added.addAll(parsed)
                    break
                }
            }
            if (url.endsWith(".md", true) || txt.startsWith("---")) {
                val (meta, body) = SkillStore.parseFrontmatter(txt)
                val title = meta["name"]?.ifBlank { null } ?: repoName.substringAfterLast('/').ifBlank { "Imported Skill" }
                val desc = meta["description"]?.ifBlank { null }
                    ?: body.lines().firstOrNull { it.isNotBlank() && !it.startsWith("#") }?.take(140).orEmpty()
                val slug = HarnessCore.safeName("skill_${title.lowercase().replace(' ', '-')}", "skill_${System.currentTimeMillis().toString(36)}")
                added.add(
                    MarketEntry(
                        id = slug,
                        title = title,
                        kind = "skill",
                        category = "社区",
                        description = desc.ifBlank { "从 $input 导入的 Skill 插件。" },
                        version = meta["version"]?.ifBlank { "1.0.0" } ?: "1.0.0",
                        author = meta["author"] ?: repoName.substringBefore('/').ifBlank { "GitHub" },
                        sourceUrl = if (repoName.isNotBlank()) "https://github.com/$repoName" else url,
                        provides = listOf("SKILL.md"),
                        skillBody = body.ifBlank { txt }.take(2400),
                        custom = true
                    )
                )
                break
            }
        }

        // Fallback for direct HTTP MCP endpoint URL
        if (added.isEmpty() && (input.startsWith("http://") || input.startsWith("https://")) && !input.contains("github.com")) {
            val host = runCatching { java.net.URI(input).host.orEmpty() }.getOrDefault("")
            val slug = HarnessCore.safeName("mcp_${host.replace('.', '_')}", "mcp_${System.currentTimeMillis().toString(36)}")
            added.add(
                MarketEntry(
                    id = slug,
                    title = host.ifBlank { "Custom MCP" },
                    kind = "mcp",
                    category = "联网",
                    description = "自定义远程 HTTP/SSE MCP 服务：$input",
                    version = "1.0.0",
                    author = host.ifBlank { "Custom" },
                    sourceUrl = input,
                    defaultUrl = input,
                    provides = listOf("tools/list", "tools/call"),
                    custom = true
                )
            )
        }

        if (added.isEmpty()) {
            return ToolOutput(false, "未解析到插件清单或 SKILL.md", "Could not detect marketplace.json / plugin.json / SKILL.md at '$input'.")
        }

        val current = loadCustom()
        for (entry in added) {
            current.removeAll { it.id == entry.id }
            current.add(0, entry)
        }
        saveCustom(current)
        if (added.size == 1) {
            val instOut = install(added.first())
            if (!instOut.ok) {
                return ToolOutput(false, "已导入插件但安装失败：${instOut.step}", instOut.body)
            }
        }
        return ToolOutput(true, "已导入 ${added.size} 个插件", added.joinToString(", ") { it.title })
    }

    internal fun parseManifestEntries(jsonText: String, sourceUrl: String, fallbackSource: String): List<MarketEntry> {
        val doc = JsonCodec.parseOrNull(jsonText) as? Map<*, *> ?: return emptyList()
        val out = ArrayList<MarketEntry>()
        val authorGlobal = (doc["owner"] as? Map<*, *>)?.let { HarnessCore.mapStr(it, "name") }
            ?: HarnessCore.mapStr(doc, "author", fallbackSource.substringBefore('/').ifBlank { "Community" })

        val mcpServers = doc["mcpServers"] as? Map<*, *>
        if (mcpServers != null) {
            for ((k, v) in mcpServers) {
                val vm = v as? Map<*, *> ?: continue
                val url = HarnessCore.mapStr(vm, "url")
                if (url.isBlank()) continue
                val name = k.toString()
                out.add(
                    MarketEntry(
                        id = HarnessCore.safeName("mcp_$name", "mcp_${out.size}"),
                        title = "$name MCP",
                        kind = "mcp",
                        category = "联网",
                        description = HarnessCore.mapStr(vm, "description", "Imported MCP server ($url)"),
                        version = "1.0.0",
                        author = authorGlobal,
                        sourceUrl = sourceUrl,
                        defaultUrl = url,
                        provides = listOf("MCP Tools"),
                        custom = true
                    )
                )
            }
        }

        val plugins = doc["plugins"] as? List<*>
        if (plugins != null) {
            for (p in plugins) {
                val pm = p as? Map<*, *> ?: continue
                val name = HarnessCore.mapStr(pm, "name")
                if (name.isBlank()) continue
                val desc = HarnessCore.mapStr(pm, "description", "Plugin from $fallbackSource")
                val ver = HarnessCore.mapStr(pm, "version", "1.0.0")
                val src = HarnessCore.mapStr(pm, "source", sourceUrl)
                out.add(
                    MarketEntry(
                        id = HarnessCore.safeName("skill_$name", "skill_${out.size}"),
                        title = name,
                        kind = "skill",
                        category = HarnessCore.mapStr(pm, "category", "社区"),
                        description = desc,
                        version = ver,
                        author = HarnessCore.mapStr(pm, "author", authorGlobal),
                        sourceUrl = if (src.startsWith("http")) src else sourceUrl,
                        provides = listOf("Plugin", name),
                        skillBody = "$desc\nSource: $src",
                        custom = true
                    )
                )
            }
        }

        if (out.isEmpty() && HarnessCore.mapStr(doc, "name").isNotBlank()) {
            val name = HarnessCore.mapStr(doc, "name")
            val desc = HarnessCore.mapStr(doc, "description", "Plugin from $fallbackSource")
            out.add(
                MarketEntry(
                    id = HarnessCore.safeName("skill_$name", "skill_custom"),
                    title = name,
                    kind = "skill",
                    category = HarnessCore.mapStr(doc, "category", "社区"),
                    description = desc,
                    version = HarnessCore.mapStr(doc, "version", "1.0.0"),
                    author = authorGlobal,
                    sourceUrl = sourceUrl,
                    provides = listOf("Plugin"),
                    skillBody = desc,
                    custom = true
                )
            )
        }
        return out
    }
}

// ── MCP Client Manager (JSON-RPC 2.0 over HTTP/SSE or Local Node worker) ───────
data class McpServerConfig(
    val id: String,
    val name: String,
    val transport: String = "http", // "http" | "node"
    val url: String = "",
    val headers: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
)

data class McpToolDef(
    val serverId: String,
    val serverName: String,
    val name: String,
    val description: String,
    val inputSchema: Map<String, Any?>
)

data class McpServerState(
    val config: McpServerConfig,
    val status: String = "idle", // idle, connecting, ready, error
    val error: String = "",
    val tools: List<McpToolDef> = emptyList()
)

class McpManager(
    private val ctx: Context,
    private val workspaces: WorkspaceManager? = null,
    private val phoneControl: PhoneControlEngine? = null
) {
    private val file = File(ctx.filesDir, "mcp_servers.json")
    private val memFile = File(ctx.filesDir, "mcp_memory.json")
    private val metaSp = ctx.getSharedPreferences("dra_mcp_meta", Context.MODE_PRIVATE)
    private val states = ConcurrentHashMap<String, McpServerState>()
    private val sessionHeaders = ConcurrentHashMap<String, String>()
    private val thinkNotes = ConcurrentHashMap<String, String>()
    private val rpcId = AtomicInteger(1)

    companion object {
        val OFFLINE_PRESETS = listOf(
            McpServerConfig(
                id = "offline_fs",
                name = "工作区文件系统 (Offline FS)",
                transport = "local",
                url = "local://offline-fs",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_time",
                name = "时钟与时区 (Offline Time)",
                transport = "local",
                url = "local://offline-time",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_think",
                name = "结构化推演 (Offline Think)",
                transport = "local",
                url = "local://offline-think",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_json",
                name = "JSON / CSV 结构洞察 (Offline Data)",
                transport = "local",
                url = "local://offline-json",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_memory",
                name = "持久化备忘知识图 (Offline Memory)",
                transport = "local",
                url = "local://offline-memory",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_web",
                name = "免配置网页正文抽取 (Offline Web)",
                transport = "local",
                url = "local://offline-web",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_git",
                name = "工作区版本与变更概览 (Offline Git)",
                transport = "local",
                url = "local://offline-git",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_device",
                name = "设备环境与存储诊断 (Offline Device)",
                transport = "local",
                url = "local://offline-device",
                enabled = true
            ),
            McpServerConfig(
                id = "offline_android_api",
                name = "Android 原生协议与系统 API (Native MCP)",
                transport = "local",
                url = "local://offline-android-api",
                enabled = true
            )
        )

        val REMOTE_QUICK_PRESETS = listOf(
            McpServerConfig("mcp_context7", "Context7 实时框架文档", "http", "https://mcp.context7.com/mcp", enabled = false),
            McpServerConfig("mcp_deepwiki", "DeepWiki 开源仓库解读", "http", "https://mcp.deepwiki.com/mcp", enabled = false),
            McpServerConfig("mcp_fetch", "Web Fetch 网页抓取", "http", "https://remote.mcpservers.org/fetch/mcp", enabled = false),
            McpServerConfig("mcp_exa", "Exa AI 全网语义搜索", "http", "https://mcp.exa.ai/mcp", enabled = false),
            McpServerConfig("mcp_cloudflare", "Cloudflare 官方开发文档", "http", "https://docs.mcp.cloudflare.com/mcp", enabled = false),
            McpServerConfig("mcp_seq", "Sequential Thinking 推演", "http", "https://remote.mcpservers.org/sequentialthinking/mcp", enabled = false),
            McpServerConfig("mcp_hf", "HuggingFace 模型与论文", "http", "https://huggingface.co/mcp", enabled = false)
        )
    }

    private val mcpKeyLock = Any()
    @Volatile private var mcpVaultKey: javax.crypto.SecretKey? = null
    private val rawEncryptedHeaders = ConcurrentHashMap<String, Map<String, String>>()

    init {
        loadMemory()
        load()
    }

    private fun loadMemory() {
        if (!memFile.isFile) return
        val raw = runCatching { memFile.readText(Charsets.UTF_8) }.getOrDefault("{}")
        val map = JsonCodec.parseMap(raw)
        map.forEach { (k, v) -> if (k.isNotBlank() && v != null) thinkNotes[k] = v.toString() }
    }

    private fun getOrCreateMcpVaultKey(): javax.crypto.SecretKey? {
        mcpVaultKey?.let { return it }
        return synchronized(mcpKeyLock) {
            mcpVaultKey?.let { return@synchronized it }
            runCatching {
                val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val existing = ks.getKey("dra_mcp_hdr_key", null) as? javax.crypto.SecretKey
                val resolved = existing ?: javax.crypto.KeyGenerator.getInstance(
                    android.security.keystore.KeyProperties.KEY_ALGORITHM_AES,
                    "AndroidKeyStore"
                ).let { gen ->
                    gen.init(
                        android.security.keystore.KeyGenParameterSpec.Builder(
                            "dra_mcp_hdr_key",
                            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT
                        )
                            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build()
                    )
                    gen.generateKey()
                }
                mcpVaultKey = resolved
                resolved
            }.getOrNull()
        }
    }

    private fun encryptHeadersForStorage(serverId: String, headers: Map<String, String>): Map<String, String> {
        val sk = getOrCreateMcpVaultKey()
        if (headers.isEmpty()) {
            if (sk == null) {
                val preserved = rawEncryptedHeaders[serverId]
                if (!preserved.isNullOrEmpty()) return preserved
            } else {
                rawEncryptedHeaders.remove(serverId)
            }
            return emptyMap()
        }
        if (sk == null) return rawEncryptedHeaders[serverId].orEmpty()
        val out = LinkedHashMap<String, String>()
        headers.forEach { (k, v) ->
            val enc = runCatching { ByokVaultCrypto.encrypt(sk, v) }.getOrNull()
            if (enc != null) out[k] = enc
        }
        if (out.isNotEmpty()) rawEncryptedHeaders[serverId] = out
        return out
    }

    private fun decryptHeadersFromStorage(raw: Map<String, String>): Map<String, String> {
        if (raw.isEmpty()) return emptyMap()
        val sk = getOrCreateMcpVaultKey()
        val out = LinkedHashMap<String, String>()
        raw.forEach { (k, v) ->
            if (v.startsWith("v1:") && sk != null) {
                runCatching { ByokVaultCrypto.decrypt(sk, v) }.getOrNull()?.let { out[k] = it }
            } else if (!v.startsWith("v1:")) {
                out[k] = v
            }
        }
        return out
    }

    private fun saveMemory() {
        runCatching { HarnessCore.writeTextAtomic(memFile, JsonCodec.write(thinkNotes.toMap())) }
    }

    private fun load() {
        if (!file.isFile) {
            saveDefaults()
            return
        }
        val list = JsonCodec.parseList(runCatching { HarnessCore.readTextWithBackup(file) }.getOrDefault("[]"))
        if (list.isEmpty()) {
            saveDefaults()
            return
        }
        var hadPlaintextHeaders = false
        for (raw in list) {
            val m = raw as? Map<*, *> ?: continue
            val id = HarnessCore.mapStr(m, "id")
            val name = HarnessCore.mapStr(m, "name")
            val url = HarnessCore.mapStr(m, "url")
            val transport = HarnessCore.mapStr(m, "transport", "http")
            val enabled = HarnessCore.mapBool(m, "enabled", true)
            val rawHdrs = (m["headers"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value.toString() } ?: emptyMap()
            val encOnly = rawHdrs.filterValues { it.startsWith("v1:") }
            if (id.isNotBlank() && encOnly.isNotEmpty()) rawEncryptedHeaders[id] = encOnly
            if (rawHdrs.values.any { !it.startsWith("v1:") && it.isNotBlank() }) hadPlaintextHeaders = true
            val hdrs = decryptHeadersFromStorage(rawHdrs)
            if (id.isNotBlank()) {
                val cfg = McpServerConfig(id, name.ifBlank { id }, transport, url, hdrs, enabled)
                states[id] = McpServerState(cfg)
            }
        }
        if (hadPlaintextHeaders && getOrCreateMcpVaultKey() != null) save()
        val seededVer = metaSp.getInt("local_preset_ver", 0)
        if (seededVer < 3) {
            var added = false
            for (preset in OFFLINE_PRESETS) {
                if (!states.containsKey(preset.id)) {
                    states[preset.id] = McpServerState(preset)
                    added = true
                }
            }
            if (added) save()
            metaSp.edit().putInt("local_preset_ver", 3).apply()
        }
        connectLocalEnabled()
    }

    private fun saveDefaults() {
        for (preset in OFFLINE_PRESETS) {
            states[preset.id] = McpServerState(preset)
        }
        save()
        connectLocalEnabled()
    }

    private fun connectLocalEnabled() {
        for (st in states.values) {
            if (st.config.enabled && st.config.transport == "local") {
                connectAndDiscover(st.config.id)
            }
        }
    }

    fun connectEnabledServers(): List<McpServerState> {
        for (st in states.values.toList()) {
            if (st.config.enabled && st.status != "ready") {
                connectAndDiscover(st.config.id)
            }
        }
        return allStates()
    }

    fun addPreset(presetId: String): McpServerState? {
        val cfg = (OFFLINE_PRESETS + REMOTE_QUICK_PRESETS).firstOrNull { it.id == presetId } ?: return null
        addServer(cfg.copy(enabled = true))
        return connectAndDiscover(cfg.id)
    }

    private fun save() {
        val list = states.values.map { s ->
            linkedMapOf(
                "id" to s.config.id,
                "name" to s.config.name,
                "transport" to s.config.transport,
                "url" to s.config.url,
                "headers" to encryptHeadersForStorage(s.config.id, s.config.headers),
                "enabled" to s.config.enabled
            )
        }
        HarnessCore.writeTextAtomic(file, JsonCodec.write(list))
        runCatching {
            file.setReadable(false, false); file.setReadable(true, true)
            file.setWritable(false, false); file.setWritable(true, true)
        }
    }

    fun list(): List<McpServerConfig> = states.values.map { it.config }.sortedBy { it.name.lowercase() }
    fun allStates(): List<McpServerState> = states.values.sortedBy { it.config.name.lowercase() }

    fun addServer(cfg: McpServerConfig) {
        val id = cfg.id.ifBlank { "mcp_" + System.currentTimeMillis().toString(36) }
        states[id] = McpServerState(cfg.copy(id = id))
        save()
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val cur = states[id] ?: return
        states[id] = cur.copy(config = cur.config.copy(enabled = enabled), status = if (!enabled) "idle" else cur.status)
        save()
    }

    fun removeServer(id: String) {
        states.remove(id)
        rawEncryptedHeaders.remove(id)
        save()
    }

    fun connectAndDiscover(id: String): McpServerState {
        val cur = states[id] ?: return McpServerState(McpServerConfig(id, id), "error", "Server not found")
        if (!cur.config.enabled) return cur
        if (cur.config.transport == "local") {
            val localTools = localToolsFor(cur.config)
            val ready = cur.copy(status = "ready", error = "", tools = localTools)
            states[id] = ready
            return ready
        }
        if (cur.config.transport == "http" && !cur.config.url.startsWith("http")) {
            val bad = cur.copy(status = "error", error = "URL must start with http:// or https://")
            states[id] = bad
            return bad
        }
        states[id] = cur.copy(status = "connecting", error = "")
        return try {
            val initReq = JsonCodec.write(mapOf(
                "jsonrpc" to "2.0",
                "id" to rpcId.getAndIncrement(),
                "method" to "initialize",
                "params" to mapOf(
                    "protocolVersion" to "2024-11-05",
                    "capabilities" to emptyMap<String, Any>(),
                    "clientInfo" to mapOf("name" to "Drawork-Mobile", "version" to "0.1.3")
                )
            ))
            val initResp = postRpc(cur.config, initReq)
            if (initResp.err.isNotBlank()) throw IllegalStateException(initResp.err)

            // Best-effort MCP notifications/initialized per Streamable-HTTP spec
            val notifReq = JsonCodec.write(mapOf(
                "jsonrpc" to "2.0",
                "method" to "notifications/initialized"
            ))
            runCatching { postRpc(cur.config, notifReq, expectBody = false) }

            val listReq = JsonCodec.write(mapOf(
                "jsonrpc" to "2.0",
                "id" to rpcId.getAndIncrement(),
                "method" to "tools/list",
                "params" to emptyMap<String, Any>()
            ))
            val listResp = postRpc(cur.config, listReq)
            if (listResp.err.isNotBlank()) throw IllegalStateException(listResp.err)

            val resultMap = listResp.result as? Map<*, *> ?: emptyMap<Any, Any>()
            val rawTools = resultMap["tools"] as? List<*> ?: emptyList<Any>()
            val parsedTools = rawTools.mapNotNull { t ->
                val tm = t as? Map<*, *> ?: return@mapNotNull null
                val tName = HarnessCore.mapStr(tm, "name")
                if (tName.isBlank()) return@mapNotNull null
                @Suppress("UNCHECKED_CAST")
                val schema = (tm["inputSchema"] as? Map<String, Any?>) ?: mapOf("type" to "object", "properties" to emptyMap<String, Any>())
                McpToolDef(id, cur.config.name, tName, HarnessCore.mapStr(tm, "description"), schema)
            }
            val ready = cur.copy(status = "ready", error = "", tools = parsedTools)
            states[id] = ready
            ready
        } catch (e: Exception) {
            val fail = cur.copy(status = "error", error = e.message ?: e.javaClass.simpleName)
            states[id] = fail
            fail
        }
    }

    fun activeTools(): List<McpToolDef> = states.values
        .filter { it.config.enabled && it.status == "ready" }
        .flatMap { it.tools }

    fun resolveDynamicToolName(wireName: String): Pair<String, String>? {
        val hit = activeTools().firstOrNull { mt ->
            ToolsCatalog.mcpWireToolName(mt.serverId, mt.name) == wireName ||
                "mcp__${mt.serverId}__${mt.name}" == wireName
        }
        return hit?.let { it.serverId to it.name }
    }

    fun callTool(serverId: String, toolName: String, args: Map<String, Any?>): ToolOutput {
        val st = states[serverId] ?: return ToolOutput(false, "mcp missing server", "MCP server not found: $serverId")
        if (!st.config.enabled) {
            return ToolOutput(false, "mcp server disabled", "MCP server '${st.config.name}' is disabled.")
        }
        if (st.config.transport == "local") {
            return callLocalTool(st.config, toolName, args)
        }
        val reqId = rpcId.getAndIncrement()
        val req = JsonCodec.write(mapOf(
            "jsonrpc" to "2.0",
            "id" to reqId,
            "method" to "tools/call",
            "params" to mapOf("name" to toolName, "arguments" to args)
        ))
        val res = postRpc(st.config, req, expectedReqId = reqId)
        if (res.err.isNotBlank()) return ToolOutput(false, "mcp $toolName error", res.err)
        val r = res.result as? Map<*, *> ?: return ToolOutput(true, "mcp $toolName", "(empty MCP response)")
        val isErr = HarnessCore.mapBool(r, "isError", false)
        val content = (r["content"] as? List<*>)?.joinToString("\n") { c ->
            val cm = c as? Map<*, *> ?: return@joinToString c.toString()
            when (HarnessCore.mapStr(cm, "type")) {
                "text" -> HarnessCore.mapStr(cm, "text")
                "image" -> "[image ${HarnessCore.mapStr(cm, "mimeType")}]"
                else -> JsonCodec.write(cm)
            }
        }.orEmpty()
        return ToolOutput(!isErr, "mcp:$toolName", content.ifBlank { JsonCodec.write(r) })
    }

    private fun localToolsFor(cfg: McpServerConfig): List<McpToolDef> {
        fun schema(props: Map<String, Any>, req: List<String> = emptyList()): Map<String, Any?> =
            linkedMapOf("type" to "object", "properties" to props, "required" to req)
        return when (cfg.id) {
            "offline_fs" -> listOf(
                McpToolDef(cfg.id, cfg.name, "fs_list", "List files in the active workspace.", schema(mapOf("path" to mapOf("type" to "string")))),
                McpToolDef(cfg.id, cfg.name, "fs_read", "Read lines from a file inside the active workspace.", schema(mapOf("path" to mapOf("type" to "string"), "maxLines" to mapOf("type" to "integer")), listOf("path"))),
                McpToolDef(cfg.id, cfg.name, "fs_search", "Search workspace files for a keyword.", schema(mapOf("query" to mapOf("type" to "string")), listOf("query")))
            )
            "offline_time" -> listOf(
                McpToolDef(cfg.id, cfg.name, "time_now", "Get current time, date, weekday and timezone.", schema(mapOf("tz" to mapOf("type" to "string")))),
                McpToolDef(cfg.id, cfg.name, "time_convert", "Convert an ISO/epoch timestamp into a target timezone.", schema(mapOf("value" to mapOf("type" to "string"), "toTz" to mapOf("type" to "string")), listOf("value", "toTz")))
            )
            "offline_think" -> listOf(
                McpToolDef(cfg.id, cfg.name, "think_steps", "Record structured step-by-step reasoning checkpoints.", schema(mapOf("goal" to mapOf("type" to "string"), "steps" to mapOf("type" to "string")), listOf("goal"))),
                McpToolDef(cfg.id, cfg.name, "think_recall", "Read or write structured session notes in memory.", schema(mapOf("key" to mapOf("type" to "string"), "value" to mapOf("type" to "string")), listOf("key")))
            )
            "offline_json" -> listOf(
                McpToolDef(cfg.id, cfg.name, "json_query", "Query or summarize a JSON file or inline JSON payload via dot/index path.", schema(mapOf("path" to mapOf("type" to "string"), "json" to mapOf("type" to "string"), "query" to mapOf("type" to "string")))),
                McpToolDef(cfg.id, cfg.name, "csv_summary", "Inspect CSV headers, row count and sample rows in active workspace.", schema(mapOf("path" to mapOf("type" to "string")), listOf("path")))
            )
            "offline_memory" -> listOf(
                McpToolDef(cfg.id, cfg.name, "mem_put", "Persist a durable key/value preference or fact across sessions.", schema(mapOf("key" to mapOf("type" to "string"), "value" to mapOf("type" to "string")), listOf("key", "value"))),
                McpToolDef(cfg.id, cfg.name, "mem_get", "Read one saved memory note by key, or list all notes if key is blank.", schema(mapOf("key" to mapOf("type" to "string")))),
                McpToolDef(cfg.id, cfg.name, "mem_delete", "Delete a saved persistent memory key.", schema(mapOf("key" to mapOf("type" to "string")), listOf("key")))
            )
            "offline_web" -> listOf(
                McpToolDef(cfg.id, cfg.name, "web_fetch_clean", "Fetch a web page directly and return clean readable text.", schema(mapOf("url" to mapOf("type" to "string"), "maxChars" to mapOf("type" to "integer")), listOf("url"))),
                McpToolDef(cfg.id, cfg.name, "web_extract_links", "Extract title and hyperlinks from a web page.", schema(mapOf("url" to mapOf("type" to "string")), listOf("url")))
            )
            "offline_git" -> listOf(
                McpToolDef(cfg.id, cfg.name, "git_summary", "Inspect active workspace .git branch, recent commits and file count.", schema(emptyMap()))
            )
            "offline_device" -> listOf(
                McpToolDef(cfg.id, cfg.name, "device_env", "Report Android OS version, ABI, locale, and active workspace free space.", schema(emptyMap()))
            )
            "offline_android_api" -> listOf(
                McpToolDef(
                    cfg.id, cfg.name, "app_deeplink",
                    "Launch popular apps (douyin/bilibili/xiaohongshu/taobao/jd/pinduoduo/wechat/alipay/amap/baidumap/meituan/zhihu/weibo/netease_music/tel/sms) or custom URL scheme directly via Intent DeepLink in small-window / web fallback without blind screen clicking.",
                    schema(
                        mapOf(
                            "app" to mapOf("type" to "string", "description" to "App key/name (e.g. bilibili, douyin, xiaohongshu, taobao, amap) or scheme URI"),
                            "query" to mapOf("type" to "string", "description" to "Optional search keyword or target parameter"),
                            "uri" to mapOf("type" to "string", "description" to "Optional direct URL Scheme or https:// URL"),
                            "window" to mapOf("type" to "string", "description" to "'freeform' (default) or 'full'")
                        )
                    )
                ),
                McpToolDef(
                    cfg.id, cfg.name, "system_api",
                    "Invoke native Android OS APIs directly: create calendar event, set alarm/timer, share text, open Wi-Fi/Bluetooth/Location settings, read clipboard or GPS location.",
                    schema(
                        mapOf(
                            "action" to mapOf("type" to "string", "description" to "calendar | alarm | timer | share | settings | clip | setclip | location | apps | device_status"),
                            "title" to mapOf("type" to "string", "description" to "Event/alarm title or share subject"),
                            "detail" to mapOf("type" to "string", "description" to "Description, share text, clipboard text, or setting target"),
                            "hour" to mapOf("type" to "integer", "description" to "Alarm hour 0-23"),
                            "minute" to mapOf("type" to "integer", "description" to "Alarm minute 0-59"),
                            "seconds" to mapOf("type" to "integer", "description" to "Timer duration in seconds")
                        ),
                        listOf("action")
                    )
                ),
                McpToolDef(
                    cfg.id, cfg.name, "device_status",
                    "Read real-time phone hardware/OS metrics: OEM brand/ROM adapter, Android SDK, battery percentage & charging, network type, free storage GB, and granted permission readiness.",
                    schema(emptyMap())
                ),
                McpToolDef(
                    cfg.id, cfg.name, "permission_pipeline",
                    "Inspect missing Drawork phone permissions or launch exact OS/OEM native permission screen ('battery'|'overlay'|'all_files'|'notifications'|'accessibility'|'autostart'|'developer') without Accessibility screen tapping.",
                    schema(
                        mapOf(
                            "mode" to mapOf("type" to "string", "description" to "'check' (default) or 'open'"),
                            "step" to mapOf("type" to "string", "description" to "Optional target step key when mode='open'")
                        )
                    )
                )
            )
            else -> emptyList()
        }
    }

    private fun callLocalTool(cfg: McpServerConfig, toolName: String, args: Map<String, Any?>): ToolOutput {
        return when (toolName) {
            "fs_list" -> {
                val mgr = workspaces ?: return ToolOutput(false, "mcp fs unavailable", "WorkspaceManager not bound.")
                val rel = HarnessCore.mapStr(args, "path", "")
                val root = mgr.rootNode(rel).first
                val items = if (root.exists() && root.isDir()) root.kids() else emptyList()
                val out = if (items.isEmpty()) "(empty directory)"
                else items.joinToString("\n") { "${if (it.isDir()) "[DIR] " else "[FILE]"} ${it.label} (${it.size()}B)" }
                ToolOutput(true, "mcp:fs_list (${items.size})", out)
            }
            "fs_read" -> {
                val mgr = workspaces ?: return ToolOutput(false, "mcp fs unavailable", "WorkspaceManager not bound.")
                val rel = HarnessCore.mapStr(args, "path")
                if (rel.isBlank()) return ToolOutput(false, "mcp:fs_read missing path", "Error: 'path' is required.")
                val node = mgr.nodeFor(rel) ?: return ToolOutput(false, "mcp:fs_read denied", "Access denied or invalid path outside active workspace: $rel")
                val maxL = HarnessCore.mapInt(args, "maxLines", 200).coerceIn(1, 800)
                val txt = node.text() ?: return ToolOutput(false, "mcp:fs_read missing", "File not found or unreadable: $rel")
                val sliced = txt.lines().take(maxL).joinToString("\n")
                ToolOutput(true, "mcp:fs_read $rel", sliced)
            }
            "fs_search" -> {
                val mgr = workspaces ?: return ToolOutput(false, "mcp fs unavailable", "WorkspaceManager not bound.")
                val q = HarnessCore.mapStr(args, "query")
                if (q.isBlank()) return ToolOutput(false, "mcp:fs_search missing query", "Error: 'query' is required.")
                val all = mgr.rootNode(HarnessCore.mapStr(args, "path", "")).first.walkFiles().filter { it.size() in 0L..512_000L }
                val hits = ArrayList<String>()
                for (f in all) {
                    val txt = f.text() ?: continue
                    txt.lines().forEachIndexed { idx, line ->
                        if (line.contains(q, ignoreCase = true) && hits.size < 40) {
                            hits.add("${f.label}:${idx + 1}: ${line.trim().take(120)}")
                        }
                    }
                }
                ToolOutput(true, "mcp:fs_search '$q' (${hits.size})", if (hits.isEmpty()) "(no matches)" else hits.joinToString("\n"))
            }
            "time_now" -> {
                val tzId = HarnessCore.mapStr(args, "tz", TimeZone.getDefault().id)
                val tz = TimeZone.getTimeZone(tzId)
                val now = Date()
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z (EEE)", Locale.US).apply { timeZone = tz }
                ToolOutput(true, "mcp:time_now", "${fmt.format(now)} | epochMs=${now.time}")
            }
            "time_convert" -> {
                val raw = HarnessCore.mapStr(args, "value")
                val toTz = TimeZone.getTimeZone(HarnessCore.mapStr(args, "toTz", "UTC"))
                val ms = raw.toLongOrNull()?.let { if (it < 10_000_000_000L) it * 1000L else it }
                    ?: runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrNull()
                    ?: System.currentTimeMillis()
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US).apply { timeZone = toTz }
                ToolOutput(true, "mcp:time_convert", fmt.format(Date(ms)))
            }
            "think_steps" -> {
                val goal = HarnessCore.mapStr(args, "goal")
                val steps = HarnessCore.mapStr(args, "steps")
                ToolOutput(true, "mcp:think_steps", "Goal: $goal\n$steps")
            }
            "think_recall" -> {
                val k = HarnessCore.mapStr(args, "key")
                val v = HarnessCore.mapStr(args, "value")
                if (k.isBlank()) return ToolOutput(true, "mcp:think_recall", thinkNotes.entries.joinToString("\n") { "${it.key}: ${it.value}" }.ifBlank { "(empty)" })
                if (v.isNotBlank()) {
                    thinkNotes[k] = v
                    saveMemory()
                }
                ToolOutput(true, "mcp:think_recall $k", thinkNotes[k] ?: "(not found)")
            }
            "json_query" -> {
                val raw = HarnessCore.mapStr(args, "json").ifBlank {
                    val rel = HarnessCore.mapStr(args, "path")
                    if (rel.isBlank()) "" else workspaces?.nodeFor(rel)?.text().orEmpty()
                }
                if (raw.isBlank()) return ToolOutput(false, "mcp:json_query missing input", "Provide either 'json' string or workspace 'path'.")
                val parsed = JsonCodec.parseOrNull(raw) ?: return ToolOutput(false, "mcp:json_query parse error", "Invalid JSON input.")
                val q = HarnessCore.mapStr(args, "query").trim()
                val res = queryJsonNode(parsed, q)
                val out = when (res) {
                    is Map<*, *>, is List<*> -> JsonCodec.write(res)
                    null -> "(null)"
                    else -> res.toString()
                }
                ToolOutput(true, "mcp:json_query", out.take(6000))
            }
            "csv_summary" -> {
                val rel = HarnessCore.mapStr(args, "path")
                val txt = workspaces?.nodeFor(rel)?.text()
                    ?: return ToolOutput(false, "mcp:csv_summary missing", "File not found in active workspace: $rel")
                val lines = txt.lineSequence().filter { it.isNotBlank() }.toList()
                if (lines.isEmpty()) return ToolOutput(true, "mcp:csv_summary", "(empty CSV)")
                val headers = lines.first().split(",").map { it.trim().trim('"') }
                val sample = lines.drop(1).take(5).joinToString("\n")
                ToolOutput(true, "mcp:csv_summary $rel", "Columns (${headers.size}): ${headers.joinToString(", ")}\nRows: ${lines.size - 1}\nSample:\n$sample")
            }
            "mem_put" -> {
                val k = HarnessCore.mapStr(args, "key")
                val v = HarnessCore.mapStr(args, "value")
                if (k.isBlank()) return ToolOutput(false, "mcp:mem_put", "'key' is required.")
                thinkNotes[k] = v
                saveMemory()
                ToolOutput(true, "mcp:mem_put", "Saved '$k' (${thinkNotes.size} keys total)")
            }
            "mem_get" -> {
                val k = HarnessCore.mapStr(args, "key")
                if (k.isBlank()) {
                    val all = thinkNotes.entries.sortedBy { it.key }.joinToString("\n") { "${it.key}: ${it.value}" }
                    return ToolOutput(true, "mcp:mem_get (${thinkNotes.size})", all.ifBlank { "(empty memory)" })
                }
                ToolOutput(true, "mcp:mem_get $k", thinkNotes[k] ?: "(not found)")
            }
            "mem_delete" -> {
                val k = HarnessCore.mapStr(args, "key")
                val removed = thinkNotes.remove(k)
                if (removed != null) saveMemory()
                ToolOutput(true, "mcp:mem_delete", if (removed != null) "Deleted '$k'" else "Key '$k' not found")
            }
            "web_fetch_clean" -> {
                val url = HarnessCore.mapStr(args, "url")
                val maxChars = HarnessCore.mapInt(args, "maxChars", 4500).coerceIn(300, 16000)
                if (url.isBlank()) return ToolOutput(false, "mcp:web_fetch_clean", "'url' is required.")
                val r = PhoneHttp.call(url)
                if (!r.ok) return ToolOutput(false, "mcp:web_fetch_clean failed", r.err.ifBlank { "HTTP ${r.code}" })
                val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(r.text)?.groupValues?.get(1)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                val cleaned = r.text
                    .replace(Regex("<script[\\s\\S]*?</script>", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE), " ")
                    .replace(Regex("<[^>]+>"), "\n")
                    .replace(Regex("[ \t]+"), " ")
                    .replace(Regex("\n{3,}"), "\n\n")
                    .trim()
                ToolOutput(true, "mcp:web_fetch_clean", buildString {
                    if (title.isNotBlank()) append("Title: $title\n\n")
                    append(cleaned.take(maxChars))
                })
            }
            "web_extract_links" -> {
                val url = HarnessCore.mapStr(args, "url")
                if (url.isBlank()) return ToolOutput(false, "mcp:web_extract_links", "'url' is required.")
                val r = PhoneHttp.call(url)
                if (!r.ok) return ToolOutput(false, "mcp:web_extract_links failed", r.err.ifBlank { "HTTP ${r.code}" })
                val matches = Regex("<a[^>]+href=[\"']([^\"'#]+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .findAll(r.text)
                    .map { m ->
                        val href = m.groupValues[1].trim()
                        val label = m.groupValues[2].replace(Regex("<[^>]+>"), "").replace(Regex("\\s+"), " ").trim()
                        "${label.ifBlank { "(link)" }} -> $href"
                    }
                    .distinct()
                    .take(40)
                    .toList()
                ToolOutput(true, "mcp:web_extract_links (${matches.size})", if (matches.isEmpty()) "(no links found)" else matches.joinToString("\n"))
            }
            "git_summary" -> {
                val mgr = workspaces ?: return ToolOutput(false, "mcp:git_summary", "WorkspaceManager not bound.")
                val head = mgr.nodeFor(".git/HEAD")?.text()?.trim()
                val branch = head?.removePrefix("ref: refs/heads/") ?: "(no .git repo)"
                val logs = mgr.nodeFor(".git/logs/HEAD")?.text()?.lines()?.filter { it.isNotBlank() }?.takeLast(5).orEmpty()
                val fileCount = mgr.rootNode("").first.walkFiles().take(500).count()
                ToolOutput(true, "mcp:git_summary", buildString {
                    append("Workspace: ${mgr.activeInfo().name}\nBranch/HEAD: $branch\nIndexed files: $fileCount\n")
                    if (logs.isNotEmpty()) {
                        append("Recent reflog:\n")
                        logs.forEach { append("- ${it.take(120)}\n") }
                    }
                }.trimEnd())
            }
            "device_env" -> {
                val dir = ctx.filesDir
                val freeMb = dir.usableSpace / (1024L * 1024L)
                val wsName = workspaces?.activeInfo()?.name ?: "default"
                ToolOutput(
                    true,
                    "mcp:device_env",
                    "Android SDK: ${android.os.Build.VERSION.SDK_INT} (${android.os.Build.VERSION.RELEASE.orEmpty()})\n" +
                        "Device: ${android.os.Build.MANUFACTURER.orEmpty()} ${android.os.Build.MODEL.orEmpty()}\n" +
                        "ABI: ${android.os.Build.SUPPORTED_ABIS?.joinToString().orEmpty()}\n" +
                        "Locale: ${Locale.getDefault().toLanguageTag()}\n" +
                        "Active workspace: $wsName\n" +
                        "App storage free: ${freeMb}MB"
                )
            }
            "app_deeplink" -> (phoneControl ?: PhoneControlEngine(ctx)).executeAppDeepLink(args)
            "system_api" -> (phoneControl ?: PhoneControlEngine(ctx)).executeSystemApiAction(args)
            "device_status" -> (phoneControl ?: PhoneControlEngine(ctx)).readDeviceStatus(args)
            "permission_pipeline" -> {
                val pce = phoneControl ?: PhoneControlEngine(ctx)
                val mode = HarnessCore.mapStr(args, "mode", "check").trim().lowercase()
                val stepKey = HarnessCore.mapStr(args, "step").trim().lowercase()
                val steps = pce.permissionPipelineSteps()
                if (mode == "open") {
                    val targetKey = stepKey.ifBlank { steps.firstOrNull { !it.granted && it.key != "runtime" }?.key ?: "" }
                    if (targetKey.isBlank()) {
                        ToolOutput(true, "mcp:permission_pipeline", "所有核心系统权限均已就绪 (${steps.count { it.granted }}/${steps.size})。")
                    } else {
                        val launched = pce.openPermissionStep(targetKey)
                        ToolOutput(launched, "mcp:permission_pipeline ($targetKey)", if (launched) "已通过原生系统/品牌 Intent 打开权限页: $targetKey" else "未能打开权限页: $targetKey")
                    }
                } else {
                    val summary = steps.joinToString("\n") { s ->
                        "${if (s.granted) "[OK]" else "[MISSING]"} ${s.key}: ${s.titleZh} - ${s.descZh}"
                    }
                    ToolOutput(true, "mcp:permission_pipeline (${steps.count { it.granted }}/${steps.size})", summary)
                }
            }
            else -> ToolOutput(false, "mcp unknown local tool", "Unknown local tool '$toolName'")
        }
    }

    private fun queryJsonNode(root: Any?, path: String): Any? {
        if (path.isBlank()) return root
        var cur: Any? = root
        val tokens = path.replace("[", ".").replace("]", "").split('.').filter { it.isNotBlank() }
        for (tok in tokens) {
            cur = when (cur) {
                is Map<*, *> -> cur[tok]
                is List<*> -> tok.toIntOrNull()?.let { cur.getOrNull(it) }
                else -> return null
            }
            if (cur == null) return null
        }
        return cur
    }

    private data class RpcParsed(val result: Any? = null, val err: String = "")

    private fun postRpc(cfg: McpServerConfig, jsonBody: String, expectBody: Boolean = true, expectedReqId: Int? = null): RpcParsed {
        val hdrs = LinkedHashMap<String, String>(cfg.headers)
        hdrs["Accept"] = "application/json, text/event-stream"
        sessionHeaders[cfg.id]?.takeIf { it.isNotBlank() }?.let { hdrs["Mcp-Session-Id"] = it }
        val r = PhoneHttp.call(
            rawUrl = cfg.url,
            method = "POST",
            body = jsonBody.toByteArray(Charsets.UTF_8),
            contentType = "application/json",
            extraHeaders = hdrs
        )
        r.header("mcp-session-id").takeIf { it.isNotBlank() }?.let { sessionHeaders[cfg.id] = it }
        if (!r.ok) return RpcParsed(err = r.err.ifBlank { "HTTP ${r.code}: ${r.text.take(200)}" })
        val txt = r.text.trim()
        if (!expectBody && txt.isBlank()) return RpcParsed(result = emptyMap<String, Any>())
        val ct = r.header("content-type").lowercase()
        val doc: Map<*, *>? = if ("event-stream" in ct || txt.startsWith("event:") || txt.startsWith("data:")) {
            val frames = txt.lines()
                .filter { it.startsWith("data:") }
                .map { it.removePrefix("data:").trim() }
                .filter { it.startsWith("{") }
                .mapNotNull { JsonCodec.parseOrNull(it) as? Map<*, *> }
            val matched = if (expectedReqId != null) {
                frames.firstOrNull { (it["id"] as? Number)?.toInt() == expectedReqId }
            } else null
            matched ?: frames.lastOrNull { it.containsKey("result") || it.containsKey("error") } ?: frames.lastOrNull()
        } else {
            JsonCodec.parseOrNull(txt) as? Map<*, *>
        }
        if (doc == null) return RpcParsed(err = "Invalid JSON-RPC response from ${cfg.url}")
        val errObj = doc["error"] as? Map<*, *>
        if (errObj != null) return RpcParsed(err = HarnessCore.mapStr(errObj, "message", "MCP RPC Error"))
        return RpcParsed(result = doc["result"])
    }
}
