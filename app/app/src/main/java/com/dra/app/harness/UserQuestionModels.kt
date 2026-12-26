package com.dra.app.harness

/**
 * Structured AI-to-User interactive question models shared across:
 * - Drawork native kernel (`ask_user` tool in [AgentLoop])
 * - Official CLI backends (`codex app-server` `item/tool/requestUserInput`,
 *   DSH `question/request`, and Antigravity interactive question events)
 * - Compose UI (`AskUserQuestionCard`)
 */
data class UserQuestionOption(
    val label: String,
    val description: String = "",
    val recommended: Boolean = false
)

data class UserQuestionItem(
    val id: String = "q_1",
    val header: String = "",
    val question: String,
    val options: List<UserQuestionOption> = emptyList(),
    val multiSelect: Boolean = false,
    val allowCustomInput: Boolean = true,
    val isSecret: Boolean = false
)

data class UserQuestionRequest(
    val id: String = "ask_${System.currentTimeMillis()}",
    val title: String = "",
    val questions: List<UserQuestionItem> = emptyList(),
    val sourceBackend: String = "drawork"
) {
    val summaryText: String
        get() = title.ifBlank { questions.firstOrNull()?.question.orEmpty() }
}

data class UserQuestionResponse(
    val cancelled: Boolean = false,
    val answersById: Map<String, List<String>> = emptyMap(),
    val plainSummary: String = ""
)

object UserQuestionCodec {

    fun fromLegacyString(question: String, sourceBackend: String = "drawork"): UserQuestionRequest {
        val clean = question.trim()
        val quickOpts = HarnessCore.extractQuickOptions(clean).map { raw ->
            val rec = raw.contains("推荐", ignoreCase = true) || raw.contains("recommended", ignoreCase = true)
            UserQuestionOption(label = raw, recommended = rec)
        }
        return UserQuestionRequest(
            id = "ask_${System.currentTimeMillis()}",
            questions = listOf(
                UserQuestionItem(
                    id = "q_1",
                    question = clean,
                    options = quickOpts,
                    multiSelect = false,
                    allowCustomInput = true
                )
            ),
            sourceBackend = sourceBackend
        )
    }

    fun fromToolArgs(args: Map<String, Any?>, sourceBackend: String = "drawork"): UserQuestionRequest {
        val title = HarnessCore.mapStr(args, "title")
        val rawQuestions = args["questions"] as? List<*>
        val items = if (!rawQuestions.isNullOrEmpty()) {
            rawQuestions.mapIndexedNotNull { idx, raw ->
                parseQuestionItem(raw as? Map<*, *> ?: return@mapIndexedNotNull null, idx)
            }
        } else {
            val q = HarnessCore.mapStr(args, "question").ifBlank { HarnessCore.mapStr(args, "prompt") }
            if (q.isBlank()) emptyList()
            else {
                val parsedOpts = parseOptions(args["options"])
                val finalOpts = parsedOpts.ifEmpty {
                    HarnessCore.extractQuickOptions(q).map { raw ->
                        UserQuestionOption(
                            label = raw,
                            recommended = raw.contains("推荐", ignoreCase = true) || raw.contains("recommended", ignoreCase = true)
                        )
                    }
                }
                val multi = HarnessCore.mapBool(args, "multi_select", false) ||
                    HarnessCore.mapBool(args, "is_multi_select", false) ||
                    HarnessCore.mapBool(args, "multiSelect", false)
                val allowOther = if (args.containsKey("allow_custom_input")) {
                    HarnessCore.mapBool(args, "allow_custom_input", true)
                } else if (args.containsKey("allow_other")) {
                    HarnessCore.mapBool(args, "allow_other", true)
                } else {
                    HarnessCore.mapBool(args, "isOther", true)
                }
                listOf(
                    UserQuestionItem(
                        id = HarnessCore.mapStr(args, "id").ifBlank { "q_1" },
                        header = HarnessCore.mapStr(args, "header"),
                        question = q,
                        options = finalOpts,
                        multiSelect = multi,
                        allowCustomInput = allowOther,
                        isSecret = HarnessCore.mapBool(args, "is_secret", false) || HarnessCore.mapBool(args, "isSecret", false)
                    )
                )
            }
        }
        if (items.isEmpty()) {
            return fromLegacyString(title.ifBlank { "Please provide your input." }, sourceBackend)
        }
        return UserQuestionRequest(
            id = "ask_${System.currentTimeMillis()}",
            title = title,
            questions = items,
            sourceBackend = sourceBackend
        )
    }

    fun fromCodexRpcParams(params: Map<*, *>?): UserQuestionRequest {
        val rawQuestions = params?.get("questions") as? List<*>
        val items = rawQuestions?.mapIndexedNotNull { idx, raw ->
            parseQuestionItem(raw as? Map<*, *> ?: return@mapIndexedNotNull null, idx)
        }.orEmpty()
        if (items.isNotEmpty()) {
            return UserQuestionRequest(
                id = HarnessCore.mapStr(params, "itemId").ifBlank { "ask_codex_${System.currentTimeMillis()}" },
                title = HarnessCore.mapStr(params, "title"),
                questions = items,
                sourceBackend = "codex"
            )
        }
        val fallbackQ = HarnessCore.mapStr(params, "question")
            .ifBlank { HarnessCore.mapStr(params, "prompt") }
            .ifBlank { HarnessCore.mapStr(params, "message") }
            .ifBlank { "Codex requests your input." }
        return fromLegacyString(fallbackQ, sourceBackend = "codex")
    }

    fun toCodexRpcResult(req: UserQuestionRequest, resp: UserQuestionResponse): Map<String, Any?> {
        val answersMap = LinkedHashMap<String, Any?>()
        if (!resp.cancelled) {
            for (item in req.questions) {
                val chosen = resp.answersById[item.id].orEmpty().filter { it.isNotBlank() }
                val finalList = if (chosen.isNotEmpty()) chosen
                else if (req.questions.size == 1 && resp.plainSummary.isNotBlank()) listOf(resp.plainSummary)
                else emptyList()
                answersMap[item.id] = linkedMapOf("answers" to finalList)
            }
        }
        return linkedMapOf("answers" to answersMap)
    }

    fun fromDshRpcParams(params: Map<*, *>?): UserQuestionRequest {
        if (params == null) return fromLegacyString("DeepSeek DSH requests your input.", sourceBackend = "dsh")
        val mapped = LinkedHashMap<String, Any?>()
        params.forEach { (k, v) -> if (k != null) mapped[k.toString()] = v }
        return fromToolArgs(mapped, sourceBackend = "dsh")
    }

    fun formatPlainSummary(req: UserQuestionRequest, answersById: Map<String, List<String>>): String {
        if (req.questions.size <= 1) {
            val item = req.questions.firstOrNull() ?: return ""
            return answersById[item.id].orEmpty().filter { it.isNotBlank() }.joinToString(", ")
        }
        return req.questions.mapIndexed { idx, item ->
            val ans = answersById[item.id].orEmpty().filter { it.isNotBlank() }.joinToString(", ").ifBlank { "(skipped)" }
            val tag = item.header.ifBlank { "Q${idx + 1}" }
            "[$tag] ${item.question}: $ans"
        }.joinToString("\n")
    }

    /**
     * Produces a safe summary for tool outputs, model context, session transcripts, and logs:
     * any question flagged `isSecret = true` replaces its answer with `[REDACTED]`.
     */
    fun formatRedactedSummary(req: UserQuestionRequest, answersById: Map<String, List<String>>): String =
        formatPlainSummary(req, redactAnswersMap(req, answersById))

    fun redactAnswersMap(
        req: UserQuestionRequest,
        answersById: Map<String, List<String>>
    ): Map<String, List<String>> {
        val secretIds = req.questions.filter { it.isSecret }.map { it.id }.toHashSet()
        if (secretIds.isEmpty()) return answersById
        val out = LinkedHashMap<String, List<String>>(answersById.size)
        for ((k, v) in answersById) {
            out[k] = if (k in secretIds && v.any { it.isNotBlank() }) listOf("[REDACTED]") else v
        }
        return out
    }

    fun hasSecretQuestion(req: UserQuestionRequest): Boolean = req.questions.any { it.isSecret }

    private fun parseQuestionItem(m: Map<*, *>, idx: Int): UserQuestionItem? {
        val q = HarnessCore.mapStr(m, "question").ifBlank { HarnessCore.mapStr(m, "prompt") }
        if (q.isBlank()) return null
        val opts = parseOptions(m["options"])
        val multi = HarnessCore.mapBool(m, "multi_select", false) ||
            HarnessCore.mapBool(m, "is_multi_select", false) ||
            HarnessCore.mapBool(m, "multiSelect", false)
        val allowOther = when {
            m.containsKey("allow_custom_input") -> HarnessCore.mapBool(m, "allow_custom_input", true)
            m.containsKey("allow_other") -> HarnessCore.mapBool(m, "allow_other", true)
            m.containsKey("isOther") -> HarnessCore.mapBool(m, "isOther", true)
            else -> true
        }
        val secret = HarnessCore.mapBool(m, "is_secret", false) || HarnessCore.mapBool(m, "isSecret", false)
        return UserQuestionItem(
            id = HarnessCore.mapStr(m, "id").ifBlank { "q_${idx + 1}" },
            header = HarnessCore.mapStr(m, "header"),
            question = q,
            options = opts,
            multiSelect = multi,
            allowCustomInput = allowOther,
            isSecret = secret
        )
    }

    private fun parseOptions(raw: Any?): List<UserQuestionOption> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapNotNull { entry ->
            when (entry) {
                is String -> {
                    val s = entry.trim()
                    if (s.isBlank()) null
                    else {
                        val rec = s.startsWith("(Recommended)", ignoreCase = true) ||
                            s.startsWith("(推荐)") || s.contains("（推荐）")
                        UserQuestionOption(label = s, recommended = rec)
                    }
                }
                is Map<*, *> -> {
                    val label = HarnessCore.mapStr(entry, "label")
                        .ifBlank { HarnessCore.mapStr(entry, "text") }
                        .ifBlank { HarnessCore.mapStr(entry, "value") }
                    if (label.isBlank()) null
                    else {
                        val desc = HarnessCore.mapStr(entry, "description").ifBlank { HarnessCore.mapStr(entry, "detail") }
                        val rec = HarnessCore.mapBool(entry, "recommended", false) ||
                            label.startsWith("(Recommended)", ignoreCase = true) ||
                            label.startsWith("(推荐)") || label.contains("（推荐）")
                        UserQuestionOption(label = label, description = desc, recommended = rec)
                    }
                }
                else -> null
            }
        }
    }
}
