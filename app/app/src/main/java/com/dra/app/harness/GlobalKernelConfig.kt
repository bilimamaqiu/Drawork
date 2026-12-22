package com.dra.app.harness

import android.content.Context
import com.dra.app.data.local.ChatMessage

data class GlobalKernelSettings(
    val replyStylePreset: String = STYLE_MAGAZINE, // "magazine" | "engineering" | "report"
    val conciseActionFirst: Boolean = true,
    val customGlobalDirective: String = ""
) {
    companion object {
        const val STYLE_MAGAZINE = "magazine"
        const val STYLE_ENGINEERING = "engineering"
        const val STYLE_REPORT = "report"

        fun normalizeStyle(raw: String?): String = when (raw?.trim()?.lowercase()) {
            STYLE_ENGINEERING -> STYLE_ENGINEERING
            STYLE_REPORT -> STYLE_REPORT
            else -> STYLE_MAGAZINE
        }
    }
}

/**
 * Single source of truth for global kernel execution discipline, reply formatting directives,
 * and user-defined persistent system instructions.
 * Injected unconditionally inside `AgentHarness` for local BYOK providers and all Subagents
 * so switching models never drops global behavior or style rules.
 */
class GlobalKernelConfig(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("dra_kernel_v1", Context.MODE_PRIVATE)

    fun current(): GlobalKernelSettings = load()

    fun load(): GlobalKernelSettings {
        val style = prefs.getString("reply_style", GlobalKernelSettings.STYLE_MAGAZINE).orEmpty()
            .let { if (it in setOf("magazine", "engineering", "report")) it else GlobalKernelSettings.STYLE_MAGAZINE }
        val concise = prefs.getBoolean("concise_action_first", true)
        val custom = prefs.getString("custom_global_directive", "").orEmpty()
        return GlobalKernelSettings(style, concise, custom)
    }

    fun setReplyStylePreset(style: String) {
        val clean = if (style in setOf("magazine", "engineering", "report")) style else GlobalKernelSettings.STYLE_MAGAZINE
        prefs.edit().putString("reply_style", clean).apply()
    }

    fun setConciseActionFirst(enabled: Boolean) {
        prefs.edit().putBoolean("concise_action_first", enabled).apply()
    }

    fun setCustomGlobalDirective(text: String) {
        prefs.edit().putString("custom_global_directive", text.trim().take(4000)).apply()
    }

    fun buildKernelPromptBlock(lang: String, isSubagent: Boolean = false): String {
        val cfg = load()
        return buildKernelPromptFromSettings(cfg, lang, isSubagent)
    }

    companion object {
        fun buildKernelPromptFromSettings(
            cfg: GlobalKernelSettings,
            lang: String,
            isSubagent: Boolean = false
        ): String = buildString {
            append("[GLOBAL KERNEL DIRECTIVE — ACTIVE ACROSS ALL MODELS (ON-DEVICE / BYOK / SUBAGENTS)]\n")
            if (cfg.conciseActionFirst) {
                if (lang == "en") {
                    append("- ACTION-FIRST, ZERO FLUFF: Never open with greetings, apologies, filler, or repeating the user's request. Execute tools directly, solve the task end-to-end, and report concrete outcomes, numbers, and file paths concisely.\n")
                    append("- EFFICIENCY: Batch independent read/search/edit tool calls in parallel instead of slow one-by-one round trips. Verify deliverables before finishing.\n")
                } else {
                    append("- 干实事少说废话：严禁客套寒暄、空洞开场白、复述用户问题或冗长废话总结。能调工具直接干完，优先一次性并行调用独立工具提速，直接交付清晰结论、关键数据与改动文件路径。\n")
                    append("- 高准确率与闭环：先读真数据/真源码再下结论，改完立刻核验结果，不编造未验证的内容。\n")
                }
            }

            if (!isSubagent) {
                if (lang == "en") {
                    append("- PROACTIVE PARALLEL SUBAGENTS: Whenever a task has 2+ independent workstreams (e.g. comparing multiple products/topics, inspecting multiple modules/files, parallel research + coding, or deep multi-angle analysis), proactively call `subagent_start` in parallel with clear concise `name` (e.g. 'Code Auditor', 'Market Scout') and explicit scope so subagents run concurrently and return crisp findings.\n")
                } else {
                    append("- 主动并行调度子智能体：遇到包含 2 个及以上独立子目标的任务（如多对象调研对比、多模块代码排查、查资料+写代码并行、长任务分治），主动并行调用 `subagent_start` 并为每个子智能体起简洁中文名 `name`（如「竞品调研员」「代码审校员」「数据核查员」），清晰分工后汇总交付，大幅提升速度与质量。\n")
                }
            }

            // Reply style preset directive so LLM structure aligns with visual rendering
            val styleHint = when (cfg.replyStylePreset) {
                GlobalKernelSettings.STYLE_ENGINEERING ->
                    if (lang == "en") "- OUTPUT STYLE (Engineering): Compact structured layout. Use concise headings, bullet specs, exact symbol/path inline code, and tight aligned Markdown tables (short column headers, <=4 columns when possible)."
                    else "- 回复排版风格（紧凑工程风）：采用紧凑高密度技术结构——简短标题、精准要点列表、行内代码标出路径/符号，表格列数尽量控制在 4 列以内且单元格简洁，避免堆砌长段落。"
                GlobalKernelSettings.STYLE_REPORT ->
                    if (lang == "en") "- OUTPUT STYLE (Report): Executive clarity. Lead with a 1-2 line bottom-line takeaway, separate sections with clear H2 headings, highlight key takeaways in blockquotes (`>`), and use aligned tables for comparisons."
                    else "- 回复排版风格（清晰报告风）：先用 1~2 句结论前置，再用清晰二级标题分段，核心结论用引用块（`>`）突出，对比类数据用简明对齐表格，长段自动拆分留白。"
                else ->
                    if (lang == "en") "- OUTPUT STYLE (Magazine): Clean airy hierarchy. Keep paragraphs short (2-3 sentences max), separate sections with clear headings and blank lines, use concise aligned tables for structured comparisons, and never dump walls of text."
                    else "- 回复排版风格（极简杂志风）：层次通透、段落克制（每段不超过 3 句，长内容主动用小标题与要点列表分层），表格列头简短对齐，禁止把大段文字挤成一坨。"
            }
            append(styleHint).append('\n')

            if (cfg.customGlobalDirective.isNotBlank()) {
                append("- USER GLOBAL INSTRUCTION (ALWAYS FOLLOW):\n")
                append(cfg.customGlobalDirective.trim()).append('\n')
            }
        }
    }
}

/**
 * Deterministic working-memory ledger & token-budgeted rolling context compactor.
 * Prevents context forgetting on long mobile conversations and keeps multi-round tool loops fast.
 */
object ContextCompactor {

    /**
     * Synthesizes a compact session working-memory index from modified files, todos,
     * and completed subagents so earlier facts never vanish between turns.
     */
    fun buildSessionFactLedger(
        messages: List<ChatMessage>,
        fileChanges: List<TrackedFileChange>,
        todos: List<SessionTodo>,
        subagents: List<SubagentRecord>
    ): String {
        val sb = StringBuilder()

        // 1. Tracked workspace file edits + per-message file changes
        val touchedFiles = LinkedHashMap<String, String>()
        for (m in messages) {
            for (fc in m.fileChanges) {
                touchedFiles[fc.path] = "${fc.op}(+${fc.adds}/-${fc.dels})"
            }
        }
        for (fc in fileChanges) {
            touchedFiles[fc.path] = "${fc.status}(+${fc.additions}/-${fc.deletions})"
        }
        if (touchedFiles.isNotEmpty()) {
            sb.append("Modified/Produced Files: ")
            sb.append(touchedFiles.entries.toList().takeLast(16).joinToString(", ") { "${it.key}[${it.value}]" })
            sb.append('\n')
        }

        // 2. Active session todos
        if (todos.isNotEmpty()) {
            sb.append("Active Todos: ")
            sb.append(todos.take(10).joinToString(" | ") { "[${it.status}] ${it.text.take(48)}" })
            sb.append('\n')
        }

        // 3. Completed subagent outcomes
        val doneSubs = subagents.filter { it.status == "done" && it.output.isNotBlank() }.take(5)
        if (doneSubs.isNotEmpty()) {
            sb.append("Subagent Findings:\n")
            for (s in doneSubs) {
                val label = s.name.ifBlank { s.role }
                val summary = s.output.replace('\n', ' ').trim().take(180)
                sb.append("- [$label]: ").append(summary).append('\n')
            }
        }

        // 4. Recent tool executions summary from previous assistant turns (keeps factual continuity)
        val recentTurnSteps = messages.filter { it.role == "assistant" && it.steps.isNotEmpty() }
            .takeLast(4)
            .flatMap { it.steps }
            .filter { it.done && it.ok }
            .takeLast(10)
        if (recentTurnSteps.isNotEmpty()) {
            sb.append("Recent Verified Tool Actions: ")
            sb.append(recentTurnSteps.joinToString("; ") { it.title.take(42) })
            sb.append('\n')
        }

        return sb.toString().trim()
    }

    /**
     * Compacts long chat histories to fit within `maxCharsBudget` while NEVER losing
     * the original user goal or the latest `keepRecentCount` full messages.
     */
    fun compactHistoryMessages(
        history: List<Map<String, Any?>>,
        maxCharsBudget: Int = 36_000,
        keepRecentCount: Int = 10
    ): List<Map<String, Any?>> {
        if (history.size <= keepRecentCount + 2) return history
        val totalChars = history.sumOf { estimateContentChars(it["content"]) }
        if (totalChars <= maxCharsBudget) return history

        val firstMsg = history.first()
        var tailStart = (history.size - keepRecentCount).coerceAtLeast(1)
        // Align tailStart onto a "user" message whenever possible so inserting the "assistant"
        // compacted summary NEVER produces two consecutive "assistant" turns (which strict
        // Messages/DeepSeek/Gemini gateways reject).
        while (tailStart < history.size - 1 && history[tailStart]["role"] != "user") {
            tailStart++
        }
        val middle = history.subList(1, tailStart)
        val tail = history.subList(tailStart, history.size)
        if (middle.isEmpty()) return history

        val summaryLines = ArrayList<String>(middle.size)
        for (m in middle) {
            val role = m["role"]?.toString().orEmpty()
            val plain = ModelCap.extractPlainTextContent(m["content"]).replace(Regex("\\s+"), " ").trim()
            if (plain.isBlank()) continue
            val tag = if (role == "user") "U" else "A"
            val cap = if (role == "user") 180 else 220
            summaryLines.add("[$tag] ${plain.take(cap)}")
        }

        val compactedSummary = buildString {
            append("[早期对话滚动摘要 — 共压缩 ${middle.size} 条历史消息，保留关键需求、文件路径与结论]\n")
            val maxLines = 24
            val kept = if (summaryLines.size > maxLines) {
                summaryLines.take(8) + listOf("…（中间省略 ${summaryLines.size - maxLines} 条）…") + summaryLines.takeLast(maxLines - 8)
            } else summaryLines
            kept.forEach { append(it).append('\n') }
        }.trim()

        val out = ArrayList<Map<String, Any?>>(2 + tail.size)
        if (firstMsg["role"] == "assistant") {
            // Merge into a single assistant summary if history started with an assistant preview message
            val firstPlain = ModelCap.extractPlainTextContent(firstMsg["content"]).take(300)
            out.add(mapOf("role" to "assistant", "content" to "$firstPlain\n\n$compactedSummary".trim()))
        } else {
            out.add(firstMsg)
            out.add(mapOf("role" to "assistant", "content" to compactedSummary))
        }
        out.addAll(tail)
        return out
    }

    /**
     * Shrinks older tool outputs inside an active multi-round ReAct `convo` so later rounds stay fast
     * and never blow up context windows while preserving the latest round's full tool output.
     */
    fun pruneStaleToolMessagesInPlace(
        convo: MutableList<Map<String, Any?>>,
        keepLastToolMessages: Int = 4,
        staleMaxChars: Int = 750
    ) {
        val toolIndices = ArrayList<Int>()
        for (i in convo.indices) {
            if (convo[i]["role"] == "tool") toolIndices.add(i)
        }
        if (toolIndices.size <= keepLastToolMessages) return
        val pruneCount = toolIndices.size - keepLastToolMessages
        for (k in 0 until pruneCount) {
            val idx = toolIndices[k]
            val msg = convo[idx]
            val body = msg["content"]?.toString().orEmpty()
            if (body.length > staleMaxChars + 120) {
                val head = body.take(staleMaxChars - 180)
                val tail = body.takeLast(140)
                val pruned = "$head\n...[earlier tool output compacted: ${body.length} chars]...\n$tail"
                convo[idx] = LinkedHashMap(msg).apply { put("content", pruned) }
            }
        }
    }

    private fun estimateContentChars(content: Any?): Int = when (content) {
        is String -> content.length
        is List<*> -> content.sumOf { part ->
            val m = part as? Map<*, *>
            when (m?.get("type")?.toString()) {
                "text" -> m["text"]?.toString()?.length ?: 0
                "image_url" -> 600
                else -> 100
            }
        }
        else -> 0
    }
}

/**
 * Silent cross-session user preference & project memory distiller.
 * Extracts durable user preferences and active project facts at the end of substantive turns
 * so new sessions remember user habits, coding conventions, and project layout automatically.
 */
object MemoryAutoDistiller {
    private val PREF_TRIGGER_RE = Regex(
        "(以后都|记住|我习惯|默认使用|请始终|不要再|尽量用|偏好|always use|remember that|i prefer)",
        RegexOption.IGNORE_CASE
    )

    fun distillTurn(
        memory: MemoryStore,
        userText: String,
        assistantReply: String,
        changedFiles: List<String>,
        workspaceName: String,
        workspaceId: String = "",
        sessionId: String = ""
    ): Int {
        var saved = 0
        val cleanUser = userText.trim()
        if (cleanUser.length in 6..600 && PREF_TRIGGER_RE.containsMatchIn(cleanUser) && !MemoryStore.containsSensitiveSecret(cleanUser)) {
            val snippet = MemoryStore.redactSensitiveText(cleanUser.replace(Regex("\\s+"), " ").take(180))
            val keyTitle = "用户习惯偏好 · " + snippet.take(18)
            memory.saveMemory(
                title = keyTitle,
                content = snippet,
                tags = listOf("auto-profile", "preference"),
                pinned = false,
                source = "auto",
                scope = MemoryItem.SCOPE_GLOBAL
            )
            saved++
        }
        val effectiveWsId = workspaceId.ifBlank { workspaceName.trim() }
        if (changedFiles.isNotEmpty() && workspaceName.isNotBlank()) {
            val topFiles = changedFiles.distinct().take(10)
            val exts = topFiles.mapNotNull { it.substringAfterLast('.', "").lowercase().takeIf { e -> e.isNotBlank() && e.length <= 6 } }
                .distinct().take(6)
            val summary = buildString {
                append("工作区「$workspaceName」近期产出/修改文件: ").append(topFiles.joinToString(", "))
                if (exts.isNotEmpty()) append(" | 涉及技术栈后缀: ").append(exts.joinToString("/"))
                val replyHint = assistantReply.lineSequence().firstOrNull { it.trim().length >= 8 }?.trim()?.take(110).orEmpty()
                if (replyHint.isNotBlank() && !MemoryStore.containsSensitiveSecret(replyHint)) {
                    append(" | 最近进展: ").append(MemoryStore.redactSensitiveText(replyHint))
                }
            }
            memory.saveMemory(
                title = "项目画像 · $workspaceName",
                content = summary,
                tags = listOf("auto-project", "project", workspaceName.take(24)),
                pinned = false,
                source = "auto",
                scope = MemoryItem.SCOPE_PROJECT,
                workspaceId = effectiveWsId
            )
            saved++
        }
        if (sessionId.isNotBlank() && assistantReply.trim().length >= 40) {
            val summaryLine = MemoryStore.redactSensitiveText(
                assistantReply.lineSequence().firstOrNull { it.trim().length >= 12 }?.trim().orEmpty().take(160)
            )
            if (summaryLine.isNotBlank()) {
                memory.saveMemory(
                    title = "会话摘要 · ${sessionId.takeLast(8)}",
                    content = summaryLine,
                    tags = listOf("auto-session"),
                    pinned = false,
                    source = "auto",
                    scope = MemoryItem.SCOPE_SESSION,
                    workspaceId = effectiveWsId,
                    sessionId = sessionId
                )
            }
        }
        return saved
    }

    fun buildCrossSessionProfileBlock(
        memory: MemoryStore,
        workspaceId: String = "",
        sessionId: String = ""
    ): String {
        val pool = if (workspaceId.isBlank() && sessionId.isBlank()) memory.all() else memory.visibleFor(workspaceId, sessionId)
        val autoItems = pool
            .filter { it.source == "auto" || "auto-profile" in it.tags || "auto-project" in it.tags }
            .take(5)
        if (autoItems.isEmpty()) return ""
        return autoItems.joinToString("\n") { "- [${it.scope}] ${it.title}: ${it.content.take(160)}" }
    }
}

data class SubagentTemplate(
    val id: String,
    val name: String,
    val role: String,
    val defaultPrompt: String,
    val builtin: Boolean = false,
    val nameEn: String = "",
    val roleEn: String = "",
    val defaultPromptEn: String = ""
) {
    fun displayName(zh: Boolean): String = if (zh || nameEn.isBlank()) name else nameEn
    fun displayRole(zh: Boolean): String = if (zh || roleEn.isBlank()) role else roleEn
    fun displayPrompt(zh: Boolean): String = if (zh || defaultPromptEn.isBlank()) defaultPrompt else defaultPromptEn
}

/**
 * Persisted `@RoleTemplate` library for 1-tap subagent spawning across Chat Composer & Task Board.
 */
class SubagentTemplateStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("dra_subagent_tpls_v1", Context.MODE_PRIVATE)

    fun list(): List<SubagentTemplate> {
        val raw = prefs.getString("custom_list", "").orEmpty()
        val custom = if (raw.isBlank()) emptyList() else {
            JsonCodec.parseList(raw).mapNotNull { it as? Map<*, *> }.mapNotNull { m ->
                val id = HarnessCore.mapStr(m, "id")
                val name = HarnessCore.mapStr(m, "name")
                if (id.isBlank() || name.isBlank()) null
                else SubagentTemplate(
                    id = id,
                    name = name,
                    role = HarnessCore.mapStr(m, "role", name),
                    defaultPrompt = HarnessCore.mapStr(m, "defaultPrompt"),
                    builtin = false
                )
            }
        }
        return BUILTIN_TEMPLATES + custom
    }

    fun addCustom(name: String, role: String, defaultPrompt: String): SubagentTemplate {
        val cleanName = name.trim().removePrefix("@").ifBlank { "自定义助手" }
        val cleanRole = role.trim().ifBlank { cleanName }
        val item = SubagentTemplate(
            id = "tpl_${System.currentTimeMillis().toString(36)}",
            name = cleanName,
            role = cleanRole,
            defaultPrompt = defaultPrompt.trim(),
            builtin = false
        )
        val cur = list().filter { !it.builtin } + item
        saveCustom(cur)
        return item
    }

    fun deleteCustom(id: String) {
        val cur = list().filter { !it.builtin && it.id != id }
        saveCustom(cur)
    }

    private fun saveCustom(items: List<SubagentTemplate>) {
        val serialized = items.map {
            linkedMapOf("id" to it.id, "name" to it.name, "role" to it.role, "defaultPrompt" to it.defaultPrompt)
        }
        prefs.edit().putString("custom_list", JsonCodec.write(serialized)).apply()
    }

    companion object {
        val BUILTIN_TEMPLATES = listOf(
            SubagentTemplate(
                id = "tpl_code_audit",
                name = "代码审校员",
                role = "资深代码审查与安全工程师",
                defaultPrompt = "通读相关代码文件，定位潜在 Bug、边界缺陷与性能隐患，给出带文件路径和行号的精确修复清单。",
                builtin = true,
                nameEn = "CodeReviewer",
                roleEn = "Senior Code & Security Auditor",
                defaultPromptEn = "Inspect relevant source files to identify bugs, edge cases, and security risks with exact file paths, line numbers, and concrete fixes."
            ),
            SubagentTemplate(
                id = "tpl_competitor",
                name = "竞品调研员",
                role = "行业与竞品分析专家",
                defaultPrompt = "全网检索对比核心竞品的功能、定价与优劣势，输出简洁对齐的 Markdown 对比表格和可执行结论。",
                builtin = true,
                nameEn = "MarketAnalyst",
                roleEn = "Market & Competitor Researcher",
                defaultPromptEn = "Search and compare competing tools across capabilities, pricing, and tradeoffs; deliver an aligned Markdown comparison table and actionable summary."
            ),
            SubagentTemplate(
                id = "tpl_paper",
                name = "论文精读员",
                role = "科研文献精读助手",
                defaultPrompt = "提炼文档/论文的核心贡献、方法框架、关键实验指标与局限性，给出结构化速读笔记。",
                builtin = true,
                nameEn = "PaperReader",
                roleEn = "Research Literature Analyst",
                defaultPromptEn = "Extract core contributions, methodology, benchmark results, and limitations into structured study notes."
            ),
            SubagentTemplate(
                id = "tpl_web_design",
                name = "网页设计师",
                role = "前端视觉与交互专家",
                defaultPrompt = "设计并生成响应式、排版考究、移动端与桌面端均美观的现代网页代码，并检查视觉细节。",
                builtin = true,
                nameEn = "WebDesigner",
                roleEn = "Frontend UI & Visual Architect",
                defaultPromptEn = "Design and build responsive, clean modern web pages that render crisply across mobile and desktop viewports."
            ),
            SubagentTemplate(
                id = "tpl_data_check",
                name = "数据核查员",
                role = "数据分析与核验专家",
                defaultPrompt = "解析表格与原始数据，用 Python/JS 精确核验计算结果、发现异常值并汇总关键指标。",
                builtin = true,
                nameEn = "DataChecker",
                roleEn = "Data Analytics & Verification Specialist",
                defaultPromptEn = "Parse spreadsheets and raw datasets, verify calculations accurately via Python/JS, flag anomalies, and summarize key metrics."
            )
        )
    }
}

