package com.dra.app.harness

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock

/**
 * Persistent warm stdio runtime pool for Drawork's 3 official CLI backends:
 * - **DeepSeek DSH**: `dsh --profile sdk` (official stdio JSON-RPC 2.0 runtime; cuts turn latency from ~8.7s to ~1.05s)
 * - **OpenAI Codex**: `codex app-server` (official stdio JSON-RPC 2.0 server with live `item/agentMessage/delta` streaming)
 * - **Antigravity (agy)**: `agy --input-format stream-json --output-format stream-json -p=""` (keeps the 268MB Go Language Server warm)
 *
 * Workers are lazily started or pre-warmed in the background on backend switch, auto-reaped after 5 minutes idle,
 * cleanly killed on cancel/sign-out, and always fall back transparently to one-shot CLI if a warm worker cannot boot.
 */
internal class OfficialBackendWarmPool(
    private val engine: OfficialBackendEngine
) {
    companion object {
        private const val IDLE_TTL_MS = 15 * 60 * 1000L
        private const val EOF_SENTINEL = "\u0000__DRA_WARM_EOF__"

        @Volatile var backgroundSinceMs: Long = 0L

        internal fun isControlLine(line: String): Boolean {
            if (line.contains("session.stream") || line.contains("agentMessage/delta") || line.contains("reasoning/delta")) {
                return false
            }
            return line.contains("\"result\"") || line.contains("\"error\"") || line.contains("session.status") || line.contains("turn/completed") || line.contains("\"event\":\"done\"")
        }

        fun normalizeEffortForCodex(raw: String): String = when (raw.trim().lowercase()) {
            "none", "off" -> "none"
            "minimal" -> "minimal"
            "low" -> "low"
            "medium", "med" -> "medium"
            "high" -> "high"
            "xhigh", "max" -> "xhigh"
            else -> ""
        }

        fun normalizeEffortForDsh(raw: String): String = when (raw.trim().lowercase()) {
            "low", "minimal" -> "low"
            "medium", "med" -> "medium"
            "high", "xhigh", "max" -> "high"
            else -> ""
        }

        fun normalizeEffortForAgy(raw: String): String = when (raw.trim().lowercase()) {
            "none", "off" -> "none"
            "low", "minimal" -> "low"
            "medium", "med" -> "medium"
            "high" -> "high"
            "xhigh" -> "xhigh"
            "max" -> "max"
            else -> ""
        }

        fun buildAgyStreamInputLine(promptText: String): String = JsonCodec.write(
            linkedMapOf(
                "event" to "user",
                "message" to linkedMapOf(
                    "role" to "user",
                    "content" to promptText
                )
            )
        )

        internal fun isUnsupportedEffortError(errMsg: String): Boolean {
            if (errMsg.isBlank()) return false
            val low = errMsg.lowercase()
            val mentionsEffort = low.contains("effort") || low.contains("reasoning")
            return mentionsEffort && (
                low.contains("unsupported") ||
                    low.contains("not supported") ||
                    low.contains("does not support") ||
                    low.contains("invalid") ||
                    low.contains("unknown") ||
                    low.contains("unrecognized") ||
                    low.contains("not allowed") ||
                    low.contains("expected one of")
                )
        }

        internal fun resolveSupportedEffort(
            state: BackendClientState,
            modelId: String,
            requestedEffort: String,
            normalizer: (String) -> String
        ): String {
            val rawNorm = normalizer(requestedEffort)
            if (rawNorm.isBlank()) return ""
            val bm = state.models.firstOrNull { it.id == modelId }
                ?: return rawNorm
            if (!bm.supportsReasoning) return ""
            if (bm.supportedEfforts.isNotEmpty()) {
                val allowed = bm.supportedEfforts.map { normalizer(it) }.filter { it.isNotBlank() }.toSet()
                if (rawNorm !in allowed) return ""
            }
            return rawNorm
        }

        internal fun isDshSessionConflictError(errMsg: String): Boolean {
            if (errMsg.isBlank()) return false
            val low = errMsg.lowercase()
            return low.contains("already exists") ||
                low.contains("already open") ||
                low.contains("already opening") ||
                low.contains("session.lock") ||
                low.contains("locked") ||
                low.contains("corrupt") ||
                low.contains("unknown sdk session")
        }

        internal fun isAgyStreamInputProtocolError(errMsg: String): Boolean {
            if (errMsg.isBlank()) return false
            val low = errMsg.lowercase()
            return low.contains("stream input") ||
                low.contains("input-format") ||
                low.contains("stream-json") ||
                low.contains("missing the \"event\" field") ||
                low.contains("unsupported stream input") ||
                low.contains("unknown flag") ||
                low.contains("invalid flag") ||
                low.contains("unsupported flag") ||
                low.contains("unmarshal") ||
                low.contains("already exists") ||
                low.contains("conversation")
        }

        /**
         * Tracks whether live `session.stream` chunks have already been emitted for the current
         * assistant step so the subsequent settled `assistant/message` event never duplicates text.
         */
        class DshStreamState {
            var currentStepTextStreamed: Boolean = false
            var currentStepReasonStreamed: Boolean = false
            var needsTextStepBreak: Boolean = false
            var needsReasonStepBreak: Boolean = false
        }

        /**
         * Parses a single JSON-RPC 2.0 notification line from `dsh --profile sdk`.
         * Handles live `session.stream` token deltas (patched `agent/assistant-stream` forwarder)
         * as well as durable `session.event` commits without duplicating already-streamed text.
         */
        fun parseDshSdkNotification(
            doc: Map<*, *>,
            targetSessionId: String,
            textOut: StringBuilder,
            reasoningOut: StringBuilder,
            steps: MutableList<ProcessStep>,
            turnId: String,
            errorOut: OfficialBackendEngine.AtomicStringBox,
            usageOut: OfficialBackendModels.UsageAccumulator,
            streamState: DshStreamState? = null
        ): Pair<String?, Boolean> {
            val method = HarnessCore.mapStr(doc, "method")
            val params = doc["params"] as? Map<*, *> ?: return null to false
            val sid = HarnessCore.mapStr(params, "sessionId")
            if (sid.isNotBlank() && sid != targetSessionId) return null to false

            if (method == "session.status") {
                val st = HarnessCore.mapStr(params, "status").lowercase()
                return null to (st == "idle")
            }
            if (method == "session.stream") {
                val chunkType = HarnessCore.mapStr(params, "chunkType").lowercase()
                val text = HarnessCore.mapStr(params, "text")
                if (text.isEmpty()) return null to false
                return when (chunkType) {
                    "text-delta" -> {
                        val deltaSb = StringBuilder()
                        if (streamState != null && streamState.needsTextStepBreak && textOut.isNotEmpty() && !textOut.endsWith("\n")) {
                            textOut.append("\n\n")
                            deltaSb.append("\n\n")
                        }
                        streamState?.needsTextStepBreak = false
                        streamState?.currentStepTextStreamed = true
                        textOut.append(text)
                        deltaSb.append(text)
                        deltaSb.toString() to false
                    }
                    "reasoning-delta" -> {
                        if (streamState != null && streamState.needsReasonStepBreak && reasoningOut.isNotEmpty() && !reasoningOut.endsWith("\n")) {
                            reasoningOut.append("\n")
                        }
                        streamState?.needsReasonStepBreak = false
                        streamState?.currentStepReasonStreamed = true
                        reasoningOut.append(text)
                        null to false
                    }
                    else -> null to false
                }
            }
            if (method != "session.event") return null to false
            val ev = params["event"] as? Map<*, *> ?: return null to false
            val evType = HarnessCore.mapStr(ev, "type").lowercase()
            val data = ev["data"] as? Map<*, *> ?: emptyMap<String, Any?>()

            return when (evType) {
                "assistant/attempt" -> {
                    val stream = data["stream"] as? Map<*, *>
                    (stream?.get("usage") as? Map<*, *>)?.let { usageOut.addFromMap(it) }
                    streamState?.currentStepTextStreamed = false
                    streamState?.currentStepReasonStreamed = false
                    null to false
                }
                "assistant/message" -> {
                    (data["usage"] as? Map<*, *>)?.let { usageOut.addFromMap(it) }
                    val msg = data["message"] as? Map<*, *>
                    val blocks = msg?.get("content") as? List<*> ?: emptyList<Any?>()
                    val skipReason = streamState?.currentStepReasonStreamed == true
                    val skipText = streamState?.currentStepTextStreamed == true
                    val deltaSb = StringBuilder()
                    for (blk in blocks) {
                        val bm = blk as? Map<*, *> ?: continue
                        val bt = HarnessCore.mapStr(bm, "type").lowercase()
                        when (bt) {
                            "reasoning", "thinking" -> {
                                if (!skipReason) {
                                    val r = HarnessCore.mapStr(bm, "text").ifBlank { HarnessCore.mapStr(bm, "thinking") }
                                    if (r.isNotBlank()) {
                                        if (reasoningOut.isNotEmpty()) reasoningOut.append("\n")
                                        reasoningOut.append(r)
                                    }
                                }
                            }
                            "text" -> {
                                if (!skipText) {
                                    val t = HarnessCore.mapStr(bm, "text")
                                    if (t.isNotBlank()) {
                                        if (textOut.isNotEmpty() && !textOut.endsWith("\n")) {
                                            textOut.append("\n")
                                            deltaSb.append("\n")
                                        }
                                        textOut.append(t)
                                        deltaSb.append(t)
                                    }
                                }
                            }
                        }
                    }
                    if (streamState != null) {
                        streamState.currentStepTextStreamed = false
                        streamState.currentStepReasonStreamed = false
                        streamState.needsTextStepBreak = textOut.isNotEmpty()
                        streamState.needsReasonStepBreak = reasoningOut.isNotEmpty()
                    }
                    (if (deltaSb.isNotEmpty()) deltaSb.toString() else null) to false
                }
                "tool/call" -> {
                    val callId = HarnessCore.mapStr(data, "callId").ifBlank { "tc_${steps.size + 1}" }
                    val name = HarnessCore.mapStr(data, "name", "tool")
                    val args = HarnessCore.mapStr(data, "arguments").take(160)
                    upsertStep(
                        steps,
                        ProcessStep(
                            id = "dsh_$callId",
                            title = "DSH: $name",
                            detail = args,
                            toolName = "dsh_$name",
                            done = false,
                            ok = true,
                            turnId = turnId
                        )
                    )
                    null to false
                }
                "tool/result" -> {
                    val msg = data["message"] as? Map<*, *>
                    val callId = HarnessCore.mapStr(msg, "toolCallId").ifBlank { HarnessCore.mapStr(data, "callId") }
                    val isErr = HarnessCore.mapBool(msg, "isError", false) || data["error"] != null
                    val key = if (callId.isNotBlank()) "dsh_$callId" else (steps.lastOrNull { !it.done }?.id ?: "dsh_tr_${steps.size + 1}")
                    val existing = steps.firstOrNull { it.id == key }
                    val detailTxt = when (val c = msg?.get("content")) {
                        is String -> c
                        is List<*> -> c.mapNotNull { (it as? Map<*, *>)?.get("text")?.toString() }.joinToString(" ")
                        else -> OfficialBackendModels.extractNestedErrorMessage(data["error"])
                    }.ifBlank { existing?.detail.orEmpty() }.take(160)
                    upsertStep(
                        steps,
                        ProcessStep(
                            id = key,
                            title = existing?.title ?: "DSH: tool",
                            detail = detailTxt,
                            toolName = existing?.toolName ?: "dsh_tool",
                            done = true,
                            ok = !isErr,
                            turnId = turnId
                        )
                    )
                    null to false
                }
                "turn/end" -> {
                    val reason = data["reason"] as? Map<*, *>
                    val kind = HarnessCore.mapStr(reason, "kind").lowercase()
                    if (kind.isNotBlank() && kind != "completed" && errorOut.value.isBlank()) {
                        val rMsg = OfficialBackendModels.extractNestedErrorMessage(reason?.get("error"))
                            .ifBlank { HarnessCore.mapStr(reason, "message") }
                            .ifBlank { "DSH turn ended: $kind" }
                        errorOut.value = rMsg
                    }
                    steps.replaceAll { if (!it.done) it.copy(done = true, ok = errorOut.value.isBlank()) else it }
                    null to true
                }
                else -> null to false
            }
        }

        /**
         * Parses a single JSON-RPC 2.0 notification line from `codex app-server`.
         * Streams token deltas live via `item/agentMessage/delta` and `item/reasoning/...Delta`.
         */
        fun parseCodexAppServerNotification(
            doc: Map<*, *>,
            targetThreadId: String,
            textOut: StringBuilder,
            reasoningOut: StringBuilder,
            steps: MutableList<ProcessStep>,
            turnId: String,
            errorOut: OfficialBackendEngine.AtomicStringBox,
            usageOut: OfficialBackendModels.UsageAccumulator,
            sawAgentDeltaBox: OfficialBackendEngine.AtomicBooleanBox,
            seenDeltaItemIds: MutableSet<String>? = null,
            targetTurnId: String = ""
        ): Pair<String?, Boolean> {
            val method = HarnessCore.mapStr(doc, "method")
            val params = doc["params"] as? Map<*, *> ?: return null to false
            val tid = HarnessCore.mapStr(params, "threadId")
            if (targetThreadId.isNotBlank() && tid.isNotBlank() && tid != targetThreadId) return null to false

            return when (method) {
                "item/agentMessage/delta" -> {
                    val delta = HarnessCore.mapStr(params, "delta")
                    if (delta.isNotEmpty()) {
                        val itemId = HarnessCore.mapStr(params, "itemId")
                            .ifBlank { HarnessCore.mapStr(params, "item_id") }
                            .ifBlank { HarnessCore.mapStr(params, "id") }
                        val isNewItem = itemId.isNotBlank() && seenDeltaItemIds != null && seenDeltaItemIds.add(itemId)
                        var emitted = delta
                        if (isNewItem && textOut.isNotEmpty() && !textOut.endsWith("\n\n")) {
                            val sep = if (textOut.endsWith("\n")) "\n" else "\n\n"
                            textOut.append(sep)
                            emitted = sep + delta
                        }
                        sawAgentDeltaBox.value = true
                        textOut.append(delta)
                        emitted to false
                    } else null to false
                }
                "item/reasoning/summaryTextDelta", "item/reasoning/textDelta" -> {
                    val delta = HarnessCore.mapStr(params, "delta")
                    if (delta.isNotEmpty()) reasoningOut.append(delta)
                    null to false
                }
                "item/reasoning/summaryPartAdded" -> {
                    if (reasoningOut.isNotEmpty() && !reasoningOut.endsWith("\n")) reasoningOut.append("\n")
                    null to false
                }
                "thread/tokenUsage/updated" -> {
                    val tu = params["tokenUsage"] as? Map<*, *>
                    val last = (tu?.get("last") as? Map<*, *>) ?: (tu?.get("total") as? Map<*, *>)
                    if (last != null) {
                        val inp = HarnessCore.mapInt(last, "inputTokens", 0)
                        val out = HarnessCore.mapInt(last, "outputTokens", 0)
                        val cached = HarnessCore.mapInt(last, "cachedInputTokens", 0)
                        val tot = HarnessCore.mapInt(last, "totalTokens", inp + out)
                        if (inp > 0 || out > 0 || tot > 0) {
                            usageOut.promptTokens = inp
                            usageOut.completionTokens = out
                            usageOut.cachedTokens = cached
                            usageOut.totalTokens = if (tot > 0) tot else (inp + out)
                            usageOut.reported = true
                        }
                    }
                    null to false
                }
                "item/started", "item/completed" -> {
                    val item = params["item"] as? Map<*, *> ?: return null to false
                    val done = method == "item/completed"
                    val itType = HarnessCore.mapStr(item, "type").lowercase()
                    val rawItemId = HarnessCore.mapStr(item, "id").ifBlank { HarnessCore.mapStr(item, "itemId") }
                    val itId = rawItemId.ifBlank { "cx_${steps.size + 1}" }
                    when (itType) {
                        "agentmessage", "agent_message" -> {
                            val txt = HarnessCore.mapStr(item, "text")
                            val alreadyStreamed = if (seenDeltaItemIds != null && seenDeltaItemIds.isNotEmpty() && rawItemId.isNotBlank()) {
                                seenDeltaItemIds.contains(rawItemId)
                            } else {
                                sawAgentDeltaBox.value
                            }
                            if (done && txt.isNotBlank() && !alreadyStreamed) {
                                var emitted = txt
                                if (textOut.isNotEmpty() && !textOut.endsWith("\n\n")) {
                                    val sep = if (textOut.endsWith("\n")) "\n" else "\n\n"
                                    textOut.append(sep)
                                    emitted = sep + txt
                                }
                                textOut.append(txt)
                                emitted to false
                            } else null to false
                        }
                        "commandexecution", "command_execution" -> {
                            val cmd = HarnessCore.mapStr(item, "command")
                            val exit = (item["exitCode"] as? Number)?.toInt() ?: (item["exit_code"] as? Number)?.toInt() ?: 0
                            val agg = HarnessCore.mapStr(item, "aggregatedOutput").ifBlank { HarnessCore.mapStr(item, "aggregated_output") }.take(160)
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_$itId",
                                    title = "Codex shell: ${cmd.take(40)}",
                                    detail = agg.ifBlank { cmd },
                                    toolName = "codex_shell",
                                    done = done,
                                    ok = !done || exit == 0,
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        "filechange", "file_change" -> {
                            val changes = (item["changes"] as? List<*>)?.mapNotNull { c ->
                                (c as? Map<*, *>)?.let { cm -> HarnessCore.mapStr(cm, "path") }
                            }.orEmpty()
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_fc_$itId",
                                    title = "Codex files: ${changes.size}",
                                    detail = changes.joinToString(", ").take(160),
                                    toolName = "codex_files",
                                    done = done,
                                    ok = true,
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        "mcptoolcall", "mcp_tool_call" -> {
                            val t = HarnessCore.mapStr(item, "tool").ifBlank { HarnessCore.mapStr(item, "name") }
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_mcp_$itId",
                                    title = "Codex MCP: $t",
                                    detail = t,
                                    toolName = "codex_mcp",
                                    done = done,
                                    ok = !done || HarnessCore.mapStr(item, "status") != "failed",
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        "dynamictoolcall", "dynamic_tool_call" -> {
                            val t = HarnessCore.mapStr(item, "tool").ifBlank { HarnessCore.mapStr(item, "name", "code_mode") }
                            val status = HarnessCore.mapStr(item, "status").lowercase()
                            val success = (item["success"] as? Boolean) ?: (status != "failed" && status != "error")
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_dyn_$itId",
                                    title = "Codex tool: ${t.take(40)}",
                                    detail = HarnessCore.mapStr(item, "arguments").ifBlank { t }.take(160),
                                    toolName = "codex_tool",
                                    done = done,
                                    ok = !done || success,
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        "websearch", "web_search" -> {
                            val q = HarnessCore.mapStr(item, "query").ifBlank { HarnessCore.mapStr(item, "action") }
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_web_$itId",
                                    title = "Codex web: ${q.take(40).ifBlank { "search" }}",
                                    detail = q.take(160),
                                    toolName = "codex_web",
                                    done = done,
                                    ok = true,
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        "collabagenttoolcall", "collab_agent_tool_call", "subagentactivity", "sub_agent_activity" -> {
                            val promptTxt = HarnessCore.mapStr(item, "prompt").ifBlank { HarnessCore.mapStr(item, "tool", "subagent") }
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_sub_$itId",
                                    title = "Codex agent: ${promptTxt.take(36)}",
                                    detail = promptTxt.take(160),
                                    toolName = "codex_agent",
                                    done = done,
                                    ok = !done || HarnessCore.mapStr(item, "status").lowercase() != "failed",
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        "imagegeneration", "image_generation", "imageview", "image_view" -> {
                            val label = HarnessCore.mapStr(item, "path").ifBlank { HarnessCore.mapStr(item, "prompt", itType) }
                            upsertStep(
                                steps,
                                ProcessStep(
                                    id = "codex_img_$itId",
                                    title = "Codex image: ${label.take(36)}",
                                    detail = label.take(160),
                                    toolName = "codex_image",
                                    done = done,
                                    ok = true,
                                    turnId = turnId
                                )
                            )
                            null to false
                        }
                        else -> null to false
                    }
                }
                "turn/completed" -> {
                    val turn = params["turn"] as? Map<*, *>
                    val completedTurnId = HarnessCore.mapStr(turn, "id")
                        .ifBlank { HarnessCore.mapStr(params, "turnId") }
                        .ifBlank { HarnessCore.mapStr(params, "turn_id") }
                    // Ignore late turn/completed notifications from an earlier turn on the same Codex thread.
                    if (targetTurnId.isNotBlank() && completedTurnId.isNotBlank() && completedTurnId != targetTurnId) {
                        return null to false
                    }
                    val status = HarnessCore.mapStr(turn, "status").lowercase()
                    val errMsg = OfficialBackendModels.extractNestedErrorMessage(turn?.get("error"))
                    if (status == "failed" || errMsg.isNotBlank()) {
                        errorOut.value = errMsg.ifBlank { "Codex turn $status" }
                    } else if (status == "interrupted") {
                        errorOut.value = "Cancelled"
                    } else {
                        errorOut.value = ""
                    }
                    steps.replaceAll { if (!it.done) it.copy(done = true, ok = errorOut.value.isBlank()) else it }
                    null to true
                }
                else -> null to false
            }
        }

        private fun upsertStep(list: MutableList<ProcessStep>, st: ProcessStep) {
            val idx = list.indexOfFirst { it.id == st.id }
            if (idx >= 0) list[idx] = st else list.add(st)
        }
    }

    private class WarmWorker(
        val id: OfficialBackendId,
        val configKey: String,
        val proc: Process,
        val writer: BufferedWriter,
        val lines: LinkedBlockingQueue<String>,
        @Volatile var lastUsedAt: Long = System.currentTimeMillis(),
        val rpcSeq: AtomicInteger = AtomicInteger(1),
        val codexThreads: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
        val dshSessionAliases: ConcurrentHashMap<String, String> = ConcurrentHashMap(),
        val warmedSessions: MutableSet<String> = ConcurrentHashMap.newKeySet(),
        @Volatile var stdoutClosed: Boolean = false,
        @Volatile var readerThread: Thread? = null,
        @Volatile var stderrThread: Thread? = null
    ) {
        fun isAlive(): Boolean = !stdoutClosed && runCatching { proc.isAlive }.getOrDefault(false)

        fun pollLine(timeoutMs: Long): String? {
            if (stdoutClosed && lines.isEmpty()) return EOF_SENTINEL
            val ln = lines.poll(timeoutMs, TimeUnit.MILLISECONDS)
            return ln ?: if (stdoutClosed && lines.isEmpty()) EOF_SENTINEL else null
        }

        fun sendLine(jsonLine: String): Boolean = runCatching {
            synchronized(writer) {
                writer.write(jsonLine)
                writer.newLine()
                writer.flush()
            }
            true
        }.getOrDefault(false)

        fun destroy() {
            stdoutClosed = true
            runCatching { writer.close() }
            runCatching { proc.inputStream.close() }
            runCatching { proc.errorStream.close() }
            LinuxContainerArchives.killProcessTree(proc)
            runCatching { readerThread?.interrupt() }
            runCatching { stderrThread?.interrupt() }
            lines.clear()
            lines.offer(EOF_SENTINEL)
        }
    }

    private val backendLocks = mapOf(
        OfficialBackendId.CODEX to ReentrantLock(),
        OfficialBackendId.DSH to ReentrantLock(),
        OfficialBackendId.ANTIGRAVITY to ReentrantLock()
    )
    private val fallbackLock = ReentrantLock()
    private val generationByBackend = mapOf(
        OfficialBackendId.CODEX to AtomicLong(0L),
        OfficialBackendId.DSH to AtomicLong(0L),
        OfficialBackendId.ANTIGRAVITY to AtomicLong(0L)
    )
    private val workers = ConcurrentHashMap<OfficialBackendId, WarmWorker>()
    private val bootingProcesses = ConcurrentHashMap<OfficialBackendId, Process>()
    private val activeCancelKeyByBackend = ConcurrentHashMap<OfficialBackendId, String>()
    @Volatile private var lastCodexSelfHealAttemptAtMs: Long = 0L

    internal var processSpawnerForTest: ((OfficialBackendId, String, List<String>) -> Process?)? = null
    @Volatile var onWarmupStateChanged: ((BackendWarmupState) -> Unit)? = null

    fun isWarmReady(id: OfficialBackendId): Boolean = workers[id]?.isAlive() == true
    fun isBusy(id: OfficialBackendId): Boolean = lockFor(id).isLocked || activeCancelKeyByBackend.containsKey(id)

    private fun emitWarmup(state: BackendWarmupState) {
        runCatching { onWarmupStateChanged?.invoke(state) }
    }

    private fun lockFor(id: OfficialBackendId): ReentrantLock = backendLocks[id] ?: fallbackLock
    private fun generationOf(id: OfficialBackendId): Long = generationByBackend[id]?.get() ?: 0L

    private fun acquireBackendLockCancellable(id: OfficialBackendId, cancelKey: String): ReentrantLock? {
        val lock = lockFor(id)
        while (!lock.tryLock(150L, TimeUnit.MILLISECONDS)) {
            if (cancelKey.isNotBlank() && engine.isCancelKeyActive(cancelKey)) return null
        }
        return lock
    }

    fun shutdown(id: OfficialBackendId) {
        generationByBackend[id]?.incrementAndGet()
        bootingProcesses.remove(id)?.let { LinuxContainerArchives.killProcessTree(it) }
        workers.remove(id)?.destroy()
    }

    fun shutdownAll() {
        for (id in listOf(OfficialBackendId.CODEX, OfficialBackendId.DSH, OfficialBackendId.ANTIGRAVITY)) {
            shutdown(id)
        }
    }

    fun collectActiveCancelKeys(sessionIdOrCancelKey: String): List<String> {
        if (sessionIdOrCancelKey.isBlank()) return emptyList()
        return activeCancelKeyByBackend.values.filter { activeKey ->
            activeKey == sessionIdOrCancelKey || activeKey.startsWith("$sessionIdOrCancelKey::")
        }.distinct()
    }

    fun abortIfMatching(sessionIdOrCancelKey: String) {
        if (sessionIdOrCancelKey.isBlank()) return
        for ((bid, activeKey) in activeCancelKeyByBackend.entries.toList()) {
            if (activeKey == sessionIdOrCancelKey || activeKey.startsWith("$sessionIdOrCancelKey::")) {
                generationByBackend[bid]?.incrementAndGet()
                bootingProcesses.remove(bid)?.let { LinuxContainerArchives.killProcessTree(it) }
                workers.remove(bid)?.destroy()
            }
        }
    }

    fun reapIdleWorkers(forceAllIdle: Boolean = false) {
        val now = System.currentTimeMillis()
        val bgElapsed = backgroundSinceMs.let { if (it > 0L) now - it else 0L }
        val allowIdleEvict = forceAllIdle || bgElapsed >= IDLE_TTL_MS
        for ((id, w) in workers.entries.toList()) {
            val lk = lockFor(id)
            if (!lk.tryLock()) continue
            try {
                if (activeCancelKeyByBackend.containsKey(id)) continue
                val shouldKill = !w.isAlive() || forceAllIdle || (allowIdleEvict && (now - w.lastUsedAt) > IDLE_TTL_MS)
                if (shouldKill && workers.remove(id, w)) w.destroy()
            } finally {
                lk.unlock()
            }
        }
    }

    /**
     * Proactively boots and handshakes the warm stdio server for [backendId] in the background
     * (e.g. when the user switches to Codex/DSH/Antigravity) so the very first message has ~0ms cold start.
     */
    fun prewarm(
        backendId: OfficialBackendId,
        modelId: String,
        effortLevel: String,
        sandboxMode: SandboxMode,
        wsDir: File
    ) {
        if (backendId == OfficialBackendId.DRAWORK) return
        reapIdleWorkers()
        val st = engine.stateOf(backendId)
        if (!st.signedIn || st.authMode == "desktop_host") return
        val draApp = engine.ctxRef() as? com.dra.app.DraApp
        val lxRef = engine.linuxRef
        if (draApp != null && lxRef != null) {
            DraworkKernelMcpServer.ensureStarted(draApp)?.let { (mcpUrl, mcpTok) ->
                DraworkKernelMcpServer.syncConfigsForBackend(lxRef, backendId, mcpUrl, mcpTok)
            }
        }
        val lock = lockFor(backendId)
        if (!lock.tryLock()) return
        try {
            when (backendId) {
                OfficialBackendId.DSH -> ensureDshSdkWorkerLocked(modelId, effortLevel, sandboxMode, wsDir)
                OfficialBackendId.CODEX -> ensureCodexAppServerLocked(wsDir)
                OfficialBackendId.ANTIGRAVITY -> ensureAgyWarmWorkerLocked(modelId, effortLevel, sandboxMode, wsDir, sessionKey = "")
                OfficialBackendId.DRAWORK -> Unit
            }
        } finally {
            lock.unlock()
        }
    }

    private fun spawnWarmProcess(
        id: OfficialBackendId,
        bin: String,
        args: List<String>,
        wsDir: File,
        extraEnv: Map<String, String>
    ): Process? {
        processSpawnerForTest?.let { return it.invoke(id, bin, args) }
        val lx = engine.linuxRef
        val nativeDir = engine.nativeLibDirPath()
        val isPackagedLib = nativeDir.isNotBlank() && bin.startsWith(nativeDir) && File(bin).isFile
        if (lx != null && lx.isRootfsReady() && (bin.startsWith("linux:") || isPackagedLib)) {
            val guestExe = when {
                bin.startsWith("linux:") -> bin.removePrefix("linux:")
                isPackagedLib -> "/dra_libs/${File(bin).name}"
                else -> bin
            }
            val mappedArgs = BackendPathMapper.mapCommandArgsForLinux(args, wsDir)
            val guestEnv = LinkedHashMap<String, String>()
            extraEnv.forEach { (k, v) ->
                if (k != "HOME" && k != "CODEX_HOME" && k != "TERM" && k != "PATH" && k != "LD_LIBRARY_PATH") {
                    guestEnv[k] = v
                }
            }
            DraworkKernelMcpServer.currentToken().takeIf { it.isNotBlank() }?.let {
                guestEnv["DRAWORK_MCP_TOKEN"] = it
                guestEnv["NO_PROXY"] = "127.0.0.1,localhost,::1"
                guestEnv["no_proxy"] = "127.0.0.1,localhost,::1"
            }
            return lx.spawnBackendProcess(
                id = id,
                guestCmd = listOf(guestExe) + mappedArgs,
                guestWorkDir = BackendPathMapper.GUEST_WORKSPACE,
                hostWorkspaceDir = wsDir,
                extraEnv = guestEnv
            ).getOrNull()
        }
        if (isPackagedLib) {
            return runCatching {
                val pb = ProcessBuilder(listOf(bin) + args)
                if (wsDir.isDirectory) pb.directory(wsDir)
                pb.redirectErrorStream(false)
                val pe = pb.environment()
                extraEnv.forEach { (k, v) -> pe[k] = v }
                pb.start()
            }.getOrNull()
        }
        return null
    }

    private fun wrapProcess(id: OfficialBackendId, configKey: String, proc: Process): WarmWorker {
        val lines = LinkedBlockingQueue<String>(2048)
        val writer = BufferedWriter(OutputStreamWriter(proc.outputStream, Charsets.UTF_8))
        val worker = WarmWorker(id, configKey, proc, writer, lines)
        val outThread = Thread({
            try {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).useLines { seq ->
                    for (ln in seq) {
                        if (worker.stdoutClosed) break
                        if (!lines.offer(ln)) {
                            // Prefer evicting streaming delta lines over JSON-RPC control/completion frames.
                            val dropControl = isControlLine(ln)
                            val evicted = if (dropControl) {
                                lines.firstOrNull { !isControlLine(it) }?.let { victim -> lines.remove(victim) } == true
                            } else false
                            if (!evicted && dropControl) {
                                lines.poll()
                                lines.offer(ln)
                            } else if (evicted) {
                                lines.offer(ln)
                            }
                            // Drop noisy delta chunk if queue is saturated purely by control frames.
                        }
                    }
                }
            } catch (_: Throwable) {
                // stream closed on shutdown
            } finally {
                worker.stdoutClosed = true
                while (!lines.offer(EOF_SENTINEL)) {
                    lines.poll()
                }
            }
        }, "dra-warm-out-${id.wireId}").apply { isDaemon = true; start() }
        val errThread = Thread({
            runCatching {
                BufferedReader(InputStreamReader(proc.errorStream, Charsets.UTF_8)).useLines { seq ->
                    seq.forEach { ln -> engine.linuxRef?.appendBackendLog(id, ln) }
                }
            }
        }, "dra-warm-err-${id.wireId}").apply { isDaemon = true; start() }
        worker.readerThread = outThread
        worker.stderrThread = errThread
        return worker
    }

    private fun ensureDshSdkWorkerLocked(
        modelId: String,
        effortLevel: String,
        sandboxMode: SandboxMode,
        wsDir: File,
        cancelKey: String = ""
    ): WarmWorker? {
        val genStart = generationOf(OfficialBackendId.DSH)
        if (cancelKey.isNotBlank() && engine.isCancelKeyActive(cancelKey)) return null
        val dshBin = if (processSpawnerForTest != null) {
            "linux:/usr/local/bin/dsh"
        } else {
            val lx = engine.linuxRef ?: return null
            val bin = engine.detectLinuxGuestBin(OfficialBackendId.DSH)
            if (!lx.isRootfsReady() || bin.isBlank()) return null
            lx.ensureDshHeadlessAuthPatch()
            bin
        }

        val st = engine.stateOf(OfficialBackendId.DSH)
        val effectiveModel = modelId.ifBlank { st.selectedModelId }.ifBlank { "deepseek-flash" }
        val dshEffort = resolveSupportedEffort(st, effectiveModel, effortLevel, ::normalizeEffortForDsh)
        val apiKey = engine.getSecret("deepseek_api_key")
        val hasAccountToken = OfficialBackendAuth.extractDshAccountTokenFromIsolatedHome(engine).isNotBlank()
        val dshProvider = when {
            st.authMode == "api_key" && apiKey.isNotBlank() -> "deepseek-official"
            hasAccountToken || st.authMode == "account" -> "deepseek-account"
            apiKey.isNotBlank() -> "deepseek-official"
            else -> "deepseek-account"
        }
        val dshPermMode = when (sandboxMode) {
            SandboxMode.READ_ONLY -> "read-only"
            SandboxMode.WORKSPACE_WRITE, SandboxMode.FULL_ACCESS -> "danger-full-access"
        }
        val credFp = engine.credentialFingerprint(OfficialBackendId.DSH)
        val mcpKey = "${DraworkKernelMcpServer.currentUrl().orEmpty()}|${DraworkKernelMcpServer.currentToken().take(6)}"
        val key = "$dshProvider|$effectiveModel|$dshEffort|${wsDir.absolutePath}|$dshPermMode|$credFp|$mcpKey"
        val existing = workers[OfficialBackendId.DSH]
        if (existing != null && existing.isAlive() && existing.configKey == key) {
            existing.lastUsedAt = System.currentTimeMillis()
            return existing
        }
        existing?.destroy()
        workers.remove(OfficialBackendId.DSH)

        val bootStart = System.currentTimeMillis()
        emitWarmup(
            BackendWarmupState(
                backendId = OfficialBackendId.DSH,
                phase = BackendWarmupPhase.BOOTING_RUNTIME,
                progress = 0.28f,
                messageZh = "正在启动 Linux 环境与 DeepSeek DSH 引擎（Node + 插件加载）…",
                messageEn = "Starting Linux PRoot & DeepSeek DSH runtime…",
                startedAtMs = bootStart
            )
        )

        val extraEnv = LinkedHashMap<String, String>()
        extraEnv["DSH_PERMISSION_MODE"] = dshPermMode
        if (dshProvider == "deepseek-official" && apiKey.isNotBlank()) {
            extraEnv["DEEPSEEK_API_KEY"] = apiKey
        }
        val proc = spawnWarmProcess(
            id = OfficialBackendId.DSH,
            bin = dshBin,
            args = listOf("--profile", "sdk"),
            wsDir = wsDir,
            extraEnv = extraEnv
        ) ?: run {
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.DSH,
                    phase = BackendWarmupPhase.FAILED,
                    startedAtMs = bootStart,
                    elapsedMs = System.currentTimeMillis() - bootStart,
                    error = "Failed to spawn DSH process"
                )
            )
            return null
        }

        bootingProcesses[OfficialBackendId.DSH] = proc
        val worker = wrapProcess(OfficialBackendId.DSH, key, proc)
        try {
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.DSH,
                    phase = BackendWarmupPhase.HANDSHAKING,
                    progress = 0.65f,
                    messageZh = "正在与 DeepSeek DSH 建立常驻协议握手与工作区挂载…",
                    messageEn = "Handshaking DeepSeek DSH SDK runtime & workspace…",
                    startedAtMs = bootStart
                )
            )
            val initId = worker.rpcSeq.getAndIncrement()
            val initParams = linkedMapOf<String, Any?>(
                "cwd" to BackendPathMapper.GUEST_WORKSPACE,
                "provider" to dshProvider,
                "model" to effectiveModel,
                "approvalRequests" to true
            )
            if (dshEffort.isNotBlank()) initParams["reasoningEffort"] = dshEffort
            val initReq = JsonCodec.write(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to initId,
                    "method" to "initialize",
                    "params" to initParams
                )
            )
            if (!worker.sendLine(initReq)) {
                worker.destroy()
                emitWarmup(
                    BackendWarmupState(
                        backendId = OfficialBackendId.DSH,
                        phase = BackendWarmupPhase.FAILED,
                        startedAtMs = bootStart,
                        elapsedMs = System.currentTimeMillis() - bootStart,
                        error = "DSH stdin closed during handshake"
                    )
                )
                return null
            }
            val deadline = System.currentTimeMillis() + 35_000L
            while (System.currentTimeMillis() < deadline) {
                if ((cancelKey.isNotBlank() && engine.isCancelKeyActive(cancelKey)) || generationOf(OfficialBackendId.DSH) != genStart) {
                    worker.destroy()
                    emitWarmup(BackendWarmupState(backendId = OfficialBackendId.DSH, phase = BackendWarmupPhase.IDLE))
                    return null
                }
                val ln = worker.pollLine(150) ?: continue
                if (ln == EOF_SENTINEL) {
                    worker.destroy()
                    emitWarmup(
                        BackendWarmupState(
                            backendId = OfficialBackendId.DSH,
                            phase = BackendWarmupPhase.FAILED,
                            startedAtMs = bootStart,
                            elapsedMs = System.currentTimeMillis() - bootStart,
                            error = "DSH exited during initialization"
                        )
                    )
                    return null
                }
                val t = ln.trim()
                if (!t.startsWith("{")) continue
                val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                val respId = (doc["id"] as? Number)?.toInt()
                if (respId == initId) {
                    if (doc["error"] != null) {
                        val errTxt = OfficialBackendModels.extractNestedErrorMessage(doc["error"]).ifBlank { "DSH initialize error" }
                        worker.destroy()
                        emitWarmup(
                            BackendWarmupState(
                                backendId = OfficialBackendId.DSH,
                                phase = BackendWarmupPhase.FAILED,
                                startedAtMs = bootStart,
                                elapsedMs = System.currentTimeMillis() - bootStart,
                                error = errTxt
                            )
                        )
                        return null
                    }
                    if (generationOf(OfficialBackendId.DSH) != genStart || (processSpawnerForTest == null && !engine.stateOf(OfficialBackendId.DSH).signedIn)) {
                        worker.destroy()
                        emitWarmup(BackendWarmupState(backendId = OfficialBackendId.DSH, phase = BackendWarmupPhase.IDLE))
                        return null
                    }
                    val now = System.currentTimeMillis()
                    worker.lastUsedAt = now
                    workers[OfficialBackendId.DSH] = worker
                    emitWarmup(
                        BackendWarmupState(
                            backendId = OfficialBackendId.DSH,
                            phase = BackendWarmupPhase.READY,
                            progress = 1f,
                            messageZh = "DeepSeek DSH 常驻环境已就绪 · 对话秒级响应",
                            messageEn = "DeepSeek DSH warm runtime ready · Instant replies",
                            startedAtMs = bootStart,
                            readyAtMs = now,
                            elapsedMs = (now - bootStart).coerceAtLeast(1L)
                        )
                    )
                    return worker
                }
            }
            worker.destroy()
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.DSH,
                    phase = BackendWarmupPhase.FAILED,
                    startedAtMs = bootStart,
                    elapsedMs = System.currentTimeMillis() - bootStart,
                    error = "DSH initialization timed out"
                )
            )
            return null
        } finally {
            bootingProcesses.remove(OfficialBackendId.DSH, proc)
        }
    }

    fun tryRunDshTurn(
        modelId: String,
        effortLevel: String = "",
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        sessionId: String,
        turnId: String,
        cancelKey: String,
        wsDir: File,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null,
        onApprovalRequest: ((PendingApproval) -> ApprovalOutcome)? = null
    ): BackendTurnResult? {
        val t0 = System.currentTimeMillis()
        val lock = acquireBackendLockCancellable(OfficialBackendId.DSH, cancelKey) ?: return BackendTurnResult(
            false,
            "",
            error = "Cancelled",
            elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
            cancelled = true
        )
        try {
            activeCancelKeyByBackend[OfficialBackendId.DSH] = cancelKey
            val worker = ensureDshSdkWorkerLocked(modelId, effortLevel, sandboxMode, wsDir, cancelKey)
                ?: if (effortLevel.isNotBlank() && !engine.isCancelKeyActive(cancelKey)) {
                    // Retry boot once without reasoningEffort in case the selected DSH model rejects effort
                    ensureDshSdkWorkerLocked(modelId, "", sandboxMode, wsDir, cancelKey)
                } else null
            if (worker == null) {
                if (engine.isCancelKeyActive(cancelKey)) {
                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                }
                return null
            }
            val st = engine.stateOf(OfficialBackendId.DSH)
            val effectiveModel = modelId.ifBlank { st.selectedModelId }.ifBlank { "deepseek-flash" }
            val sidClean = sessionId.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(28).ifBlank { "default" }
            val sidHash = java.security.MessageDigest.getInstance("SHA-256")
                .digest(sessionId.toByteArray(Charsets.UTF_8))
                .take(5).joinToString("") { "%02x".format(it) }
            val baseSdkSid = "dra_${sidClean}_$sidHash"
            var activeSdkSid = worker.dshSessionAliases[baseSdkSid] ?: baseSdkSid
            val isFirstTurnInWarmSession = worker.warmedSessions.add(activeSdkSid)
            // Drain any trailing post-turn notifications from a previous turn before dispatching.
            worker.lines.clear()

            var resumedExisting = false
            if (isFirstTurnInWarmSession) {
                val resumeReqId = worker.rpcSeq.getAndIncrement()
                val resumeReq = JsonCodec.write(
                    linkedMapOf(
                        "jsonrpc" to "2.0",
                        "id" to resumeReqId,
                        "method" to "session/resume",
                        "params" to linkedMapOf("sessionId" to activeSdkSid)
                    )
                )
                if (!worker.sendLine(resumeReq)) {
                    worker.warmedSessions.remove(activeSdkSid)
                    shutdown(OfficialBackendId.DSH)
                    return null
                }
                val rDeadline = System.currentTimeMillis() + 18_000L
                while (System.currentTimeMillis() < rDeadline) {
                    if (engine.isCancelKeyActive(cancelKey)) {
                        worker.warmedSessions.remove(activeSdkSid)
                        shutdown(OfficialBackendId.DSH)
                        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                    }
                    val ln = worker.pollLine(120) ?: continue
                    if (ln == EOF_SENTINEL) {
                        worker.warmedSessions.remove(activeSdkSid)
                        shutdown(OfficialBackendId.DSH)
                        return null
                    }
                    val t = ln.trim()
                    if (!t.startsWith("{")) continue
                    val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                    if ((doc["id"] as? Number)?.toInt() == resumeReqId) {
                        if (doc["error"] == null) {
                            resumedExisting = true
                        }
                        break
                    }
                }
            }

            val promptBody = buildString {
                if (isFirstTurnInWarmSession && !resumedExisting && bridge.isNotBlank()) append(bridge).append("\n\n")
                append(prompt)
            }
            val freshPromptBody = buildString {
                if (bridge.isNotBlank()) append(bridge).append("\n\n")
                append(prompt)
            }
            onStep(ProcessStep("dsh_cli_$turnId", "DeepSeek DSH CLI ($effectiveModel)", "dsh sdk warm ($effectiveModel)", "backend:dsh", false, true, turnId = turnId))

            var promptReqId = worker.rpcSeq.getAndIncrement()
            fun sendPromptReq(targetSid: String, textToSend: String): Boolean {
                return worker.sendLine(
                    JsonCodec.write(
                        linkedMapOf(
                            "jsonrpc" to "2.0",
                            "id" to promptReqId,
                            "method" to "session/prompt",
                            "params" to linkedMapOf(
                                "sessionId" to targetSid,
                                "contentBlocks" to listOf(linkedMapOf("type" to "text", "text" to textToSend))
                            )
                        )
                    )
                )
            }
            if (!sendPromptReq(activeSdkSid, promptBody)) {
                if (isFirstTurnInWarmSession) worker.warmedSessions.remove(activeSdkSid)
                shutdown(OfficialBackendId.DSH)
                return null
            }

            val textSb = StringBuilder()
            val reasonSb = StringBuilder()
            val steps = ArrayList<ProcessStep>()
            val errBox = OfficialBackendEngine.AtomicStringBox()
            val usageAcc = OfficialBackendModels.UsageAccumulator().apply { markTurnStart(t0) }
            val dshStreamState = DshStreamState()
            var prevReasonLen = 0
            val emittedSteps = HashMap<String, ProcessStep>()
            var promptAccepted = false
            var retriedWithFreshSid = false
            var sawRunning = false
            var turnDone = false

            var deadline = System.currentTimeMillis() + 240_000L
            val hardCapDeadline = System.currentTimeMillis() + 600_000L
            while (!turnDone && System.currentTimeMillis() < deadline) {
                if (engine.isCancelKeyActive(cancelKey)) {
                    shutdown(OfficialBackendId.DSH)
                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                }
                val ln = worker.pollLine(150)
                if (ln == null) {
                    if (DraworkKernelMcpServer.hasActiveToolCall()) {
                        deadline = minOf(hardCapDeadline, maxOf(deadline, System.currentTimeMillis() + 60_000L))
                    }
                    continue
                }
                if (ln == EOF_SENTINEL) {
                    shutdown(OfficialBackendId.DSH)
                    if (engine.isCancelKeyActive(cancelKey)) {
                        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                    }
                    if (textSb.isEmpty() && errBox.value.isBlank()) return null
                    break
                }
                val t = ln.trim()
                if (!t.startsWith("{")) continue
                val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                val msgId = doc["id"]
                val method = HarnessCore.mapStr(doc, "method")

                // Server->client interactive user question request
                if (msgId != null && (method.contains("question", true) || method.contains("userInput", true) || method.contains("ask_user", true))) {
                    val waitStart = System.currentTimeMillis()
                    val qReq = UserQuestionCodec.fromDshRpcParams(doc["params"] as? Map<*, *>)
                    val qResp = onAskUserQuestion?.invoke(qReq) ?: UserQuestionResponse(cancelled = true)
                    deadline += (System.currentTimeMillis() - waitStart).coerceAtLeast(0L)
                    worker.sendLine(
                        JsonCodec.write(
                            linkedMapOf(
                                "jsonrpc" to "2.0",
                                "id" to msgId,
                                "result" to linkedMapOf(
                                    "answers" to qResp.answersById,
                                    "answer" to qResp.plainSummary,
                                    "cancelled" to qResp.cancelled
                                )
                            )
                        )
                    )
                    continue
                }
                // Server->client approval request (enforce all 3 sandbox modes truthfully!)
                if (msgId != null && method == "approval/request") {
                    val outcome = when (sandboxMode) {
                        SandboxMode.READ_ONLY -> "rejected"
                        SandboxMode.FULL_ACCESS -> "allowed-once"
                        SandboxMode.WORKSPACE_WRITE -> {
                            val waitStart = System.currentTimeMillis()
                            val pMap = doc["params"] as? Map<*, *>
                            val toolName = HarnessCore.mapStr(pMap, "toolName")
                                .ifBlank { HarnessCore.mapStr(pMap, "tool") }
                                .ifBlank { HarnessCore.mapStr(pMap, "name", "dsh_action") }
                            val detailTxt = HarnessCore.mapStr(pMap, "command")
                                .ifBlank { HarnessCore.mapStr(pMap, "description") }
                                .ifBlank { HarnessCore.mapStr(pMap, "summary") }
                                .ifBlank { JsonCodec.write(pMap ?: emptyMap<String, Any?>()).take(220) }
                            val appr = onApprovalRequest?.invoke(
                                PendingApproval(
                                    id = "dsh_appr_${System.currentTimeMillis()}",
                                    tool = "dsh:$toolName",
                                    act = "execute",
                                    title = "DeepSeek DSH: $toolName",
                                    detail = detailTxt.take(260),
                                    riskClass = RiskClass.MUTATING,
                                    allowSessionBypass = true
                                )
                            ) ?: ApprovalOutcome.DENY
                            deadline += (System.currentTimeMillis() - waitStart).coerceAtLeast(0L)
                            if (appr == ApprovalOutcome.ALLOW_ONCE || appr == ApprovalOutcome.ALLOW_TOOL_SESSION) "allowed-once" else "rejected"
                        }
                    }
                    worker.sendLine(
                        JsonCodec.write(
                            linkedMapOf(
                                "jsonrpc" to "2.0",
                                "id" to msgId,
                                "result" to linkedMapOf("outcome" to outcome)
                            )
                        )
                    )
                    continue
                }
                if (msgId != null && method.isBlank()) {
                    val numId = (msgId as? Number)?.toInt()
                    if (numId == promptReqId) {
                        if (doc["error"] != null) {
                            val rpcErr = OfficialBackendModels.extractNestedErrorMessage(doc["error"])
                                .ifBlank { "DSH session/prompt failed" }
                            if (!retriedWithFreshSid && isDshSessionConflictError(rpcErr)) {
                                retriedWithFreshSid = true
                                worker.warmedSessions.remove(activeSdkSid)
                                activeSdkSid = "${baseSdkSid}_${System.currentTimeMillis().toString(36)}"
                                worker.dshSessionAliases[baseSdkSid] = activeSdkSid
                                worker.warmedSessions.add(activeSdkSid)
                                promptReqId = worker.rpcSeq.getAndIncrement()
                                if (!sendPromptReq(activeSdkSid, freshPromptBody)) {
                                    worker.warmedSessions.remove(activeSdkSid)
                                    worker.dshSessionAliases.remove(baseSdkSid, activeSdkSid)
                                    shutdown(OfficialBackendId.DSH)
                                    return null
                                }
                                continue
                            }
                            if (textSb.isEmpty()) {
                                // Any pre-output warm SDK RPC error -> transparently fall back to one-shot `dsh --profile headless`
                                worker.warmedSessions.remove(activeSdkSid)
                                worker.dshSessionAliases.remove(baseSdkSid, activeSdkSid)
                                shutdown(OfficialBackendId.DSH)
                                return null
                            }
                            errBox.value = rpcErr
                            turnDone = true
                        } else {
                            promptAccepted = true
                        }
                    }
                    continue
                }
                if (method == "session.status") {
                    val p = doc["params"] as? Map<*, *>
                    if (HarnessCore.mapStr(p, "sessionId") == activeSdkSid) {
                        val stVal = HarnessCore.mapStr(p, "status").lowercase()
                        if (stVal == "running") sawRunning = true
                        if (stVal == "idle" && sawRunning) {
                            turnDone = true
                        }
                    }
                    continue
                }
                val (chunk, ended) = parseDshSdkNotification(doc, activeSdkSid, textSb, reasonSb, steps, turnId, errBox, usageAcc, dshStreamState)
                for (stItem in steps) {
                    if (emittedSteps[stItem.id] != stItem) {
                        emittedSteps[stItem.id] = stItem
                        onStep(stItem)
                    }
                }
                if (chunk != null) {
                    if (chunk.isNotEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                    onTextDelta(chunk)
                }
                val nextReasonLen = OfficialBackendModels.emitReasoningIncrement(reasonSb, prevReasonLen, onReasoningDelta)
                if (nextReasonLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                prevReasonLen = nextReasonLen
                if (ended) turnDone = true
            }

            if (engine.isCancelKeyActive(cancelKey)) {
                shutdown(OfficialBackendId.DSH)
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
            }
            worker.lastUsedAt = System.currentTimeMillis()
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val ok = errBox.value.isBlank() && turnDone
            if (!ok && isFirstTurnInWarmSession) {
                worker.warmedSessions.remove(activeSdkSid)
                worker.dshSessionAliases.remove(baseSdkSid, activeSdkSid)
            }
            if (!ok && textSb.isEmpty() && (!turnDone || isDshSessionConflictError(errBox.value))) {
                shutdown(OfficialBackendId.DSH)
                return null
            }
            if (!turnDone) shutdown(OfficialBackendId.DSH)
            onStep(
                ProcessStep(
                    id = "dsh_cli_$turnId",
                    title = "DeepSeek DSH CLI ($effectiveModel)",
                    detail = if (ok) "Completed (${elapsed}ms · warm)" else errBox.value.ifBlank { "Timeout" }.take(96),
                    toolName = "backend:dsh",
                    done = true,
                    ok = ok,
                    turnId = turnId
                )
            )
            if (!turnDone && textSb.isEmpty() && errBox.value.isBlank()) {
                return null
            }
            return OfficialBackendModels.finalizeCliTurnResult(
                backendLabel = "DeepSeek DSH CLI",
                rc = if (ok) 0 else 1,
                parsedText = textSb.toString(),
                rawOut = "",
                reasoning = reasonSb.toString(),
                steps = steps,
                changedPublic = emptyList(),
                elapsedMs = elapsed,
                sessionIdHint = activeSdkSid,
                explicitError = errBox.value,
                usage = usageAcc.toLlmUsage(elapsed),
                protocolCompletedCleanly = ok
            )
        } finally {
            activeCancelKeyByBackend.remove(OfficialBackendId.DSH, cancelKey)
            lock.unlock()
        }
    }

    private fun ensureCodexAppServerLocked(
        wsDir: File,
        cancelKey: String = "",
        requireSignedIn: Boolean = true
    ): WarmWorker? {
        val genStart = generationOf(OfficialBackendId.CODEX)
        if (cancelKey.isNotBlank() && engine.isCancelKeyActive(cancelKey)) return null
        val lx = engine.linuxRef
        // Self-heal legacy Lite Codex installs from v1.0.0/v1.0.1 (with 5-min cooldown to avoid offline loops).
        val nowAttempt = System.currentTimeMillis()
        if (
            processSpawnerForTest == null &&
            lx != null &&
            lx.isRootfsReady() &&
            !lx.hasPackagedFullCodex() &&
            !lx.isCodexCodeModeHostReady() &&
            (nowAttempt - lastCodexSelfHealAttemptAtMs) > 5 * 60_000L
        ) {
            lastCodexSelfHealAttemptAtMs = nowAttempt
            val healStart = System.currentTimeMillis()
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.CODEX,
                    phase = BackendWarmupPhase.BOOTING_RUNTIME,
                    progress = 0.22f,
                    messageZh = "正在自动补齐 Codex GPT-6 代码执行宿主 (codex-code-mode-host)…",
                    messageEn = "Auto-installing Codex GPT-6 code-mode host…",
                    startedAtMs = healStart
                )
            )
            runCatching { lx.installBackendInLinux(OfficialBackendId.CODEX) }
            engine.clearResolvedBinCache(OfficialBackendId.CODEX)
        }
        val bin = if (processSpawnerForTest != null) "linux:/usr/local/bin/codex" else engine.detectCodexBinPath(false)
        if (bin.isBlank()) return null
        val credFp = engine.credentialFingerprint(OfficialBackendId.CODEX)
        val mcpKey = "${DraworkKernelMcpServer.currentUrl().orEmpty()}|${DraworkKernelMcpServer.currentToken().take(6)}"
        val key = "$bin|${wsDir.absolutePath}|$credFp|$mcpKey"
        val existing = workers[OfficialBackendId.CODEX]
        if (existing != null && existing.isAlive() && existing.configKey == key) {
            existing.lastUsedAt = System.currentTimeMillis()
            return existing
        }
        existing?.destroy()
        workers.remove(OfficialBackendId.CODEX)

        val bootStart = System.currentTimeMillis()
        emitWarmup(
            BackendWarmupState(
                backendId = OfficialBackendId.CODEX,
                phase = BackendWarmupPhase.BOOTING_RUNTIME,
                progress = 0.32f,
                messageZh = "正在启动 Linux 环境与 Codex 常驻引擎…",
                messageEn = "Starting Linux PRoot & Codex app-server…",
                startedAtMs = bootStart
            )
        )

        val proc = spawnWarmProcess(
            id = OfficialBackendId.CODEX,
            bin = bin,
            args = listOf("app-server"),
            wsDir = wsDir,
            extraEnv = engine.codexEnv()
        ) ?: run {
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.CODEX,
                    phase = BackendWarmupPhase.FAILED,
                    startedAtMs = bootStart,
                    elapsedMs = System.currentTimeMillis() - bootStart,
                    error = "Failed to spawn Codex app-server"
                )
            )
            return null
        }

        bootingProcesses[OfficialBackendId.CODEX] = proc
        val worker = wrapProcess(OfficialBackendId.CODEX, key, proc)
        try {
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.CODEX,
                    phase = BackendWarmupPhase.HANDSHAKING,
                    progress = 0.72f,
                    messageZh = "正在与 Codex 建立协议握手与代码执行宿主连接…",
                    messageEn = "Handshaking Codex JSON-RPC & code-mode runtime…",
                    startedAtMs = bootStart
                )
            )
            val initId = worker.rpcSeq.getAndIncrement()
            val appVer = runCatching { com.dra.app.BuildConfig.VERSION_NAME }.getOrDefault("1.0.3")
            val initReq = JsonCodec.write(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to initId,
                    "method" to "initialize",
                    "params" to linkedMapOf(
                        "clientInfo" to linkedMapOf("name" to "drawork", "version" to appVer)
                    )
                )
            )
            if (!worker.sendLine(initReq)) {
                worker.destroy()
                emitWarmup(
                    BackendWarmupState(
                        backendId = OfficialBackendId.CODEX,
                        phase = BackendWarmupPhase.FAILED,
                        startedAtMs = bootStart,
                        elapsedMs = System.currentTimeMillis() - bootStart,
                        error = "Codex stdin closed during handshake"
                    )
                )
                return null
            }
            val deadline = System.currentTimeMillis() + 25_000L
            while (System.currentTimeMillis() < deadline) {
                if ((cancelKey.isNotBlank() && engine.isCancelKeyActive(cancelKey)) || generationOf(OfficialBackendId.CODEX) != genStart) {
                    worker.destroy()
                    emitWarmup(BackendWarmupState(backendId = OfficialBackendId.CODEX, phase = BackendWarmupPhase.IDLE))
                    return null
                }
                val ln = worker.pollLine(150) ?: continue
                if (ln == EOF_SENTINEL) {
                    worker.destroy()
                    emitWarmup(
                        BackendWarmupState(
                            backendId = OfficialBackendId.CODEX,
                            phase = BackendWarmupPhase.FAILED,
                            startedAtMs = bootStart,
                            elapsedMs = System.currentTimeMillis() - bootStart,
                            error = "Codex exited during initialization"
                        )
                    )
                    return null
                }
                val t = ln.trim()
                if (!t.startsWith("{")) continue
                val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                val respId = (doc["id"] as? Number)?.toInt()
                if (respId == initId) {
                    if (doc["error"] != null) {
                        val errTxt = OfficialBackendModels.extractNestedErrorMessage(doc["error"]).ifBlank { "Codex initialize failed" }
                        worker.destroy()
                        emitWarmup(
                            BackendWarmupState(
                                backendId = OfficialBackendId.CODEX,
                                phase = BackendWarmupPhase.FAILED,
                                startedAtMs = bootStart,
                                elapsedMs = System.currentTimeMillis() - bootStart,
                                error = errTxt
                            )
                        )
                        return null
                    }
                    if (generationOf(OfficialBackendId.CODEX) != genStart || (requireSignedIn && processSpawnerForTest == null && !engine.stateOf(OfficialBackendId.CODEX).signedIn)) {
                        worker.destroy()
                        emitWarmup(BackendWarmupState(backendId = OfficialBackendId.CODEX, phase = BackendWarmupPhase.IDLE))
                        return null
                    }
                    worker.sendLine("""{"jsonrpc":"2.0","method":"initialized"}""")
                    val now = System.currentTimeMillis()
                    worker.lastUsedAt = now
                    workers[OfficialBackendId.CODEX] = worker
                    emitWarmup(
                        BackendWarmupState(
                            backendId = OfficialBackendId.CODEX,
                            phase = BackendWarmupPhase.READY,
                            progress = 1f,
                            messageZh = "Codex 常驻引擎与代码执行宿主已就绪",
                            messageEn = "Codex warm engine & code-mode host ready",
                            startedAtMs = bootStart,
                            readyAtMs = now,
                            elapsedMs = (now - bootStart).coerceAtLeast(1L)
                        )
                    )
                    return worker
                }
            }
            worker.destroy()
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.CODEX,
                    phase = BackendWarmupPhase.FAILED,
                    startedAtMs = bootStart,
                    elapsedMs = System.currentTimeMillis() - bootStart,
                    error = "Codex initialization timed out"
                )
            )
            return null
        } finally {
            bootingProcesses.remove(OfficialBackendId.CODEX, proc)
        }
    }

    /**
     * Queries the signed-in ChatGPT / OpenAI Codex account's real available models via
     * `codex app-server` JSON-RPC `model/list`, reusing any alive warm server without tearing down active workspaces.
     */
    fun listCodexAccountModels(wsDir: File): List<BackendModelInfo> {
        val lock = lockFor(OfficialBackendId.CODEX)
        if (!lock.tryLock(3L, TimeUnit.SECONDS)) return emptyList()
        try {
            val worker = workers[OfficialBackendId.CODEX]?.takeIf { it.isAlive() }
                ?: ensureCodexAppServerLocked(wsDir, requireSignedIn = false)
                ?: return emptyList()
            worker.lines.clear()
            val reqId = worker.rpcSeq.getAndIncrement()
            val req = JsonCodec.write(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to reqId,
                    "method" to "model/list",
                    "params" to linkedMapOf("includeHidden" to false)
                )
            )
            if (!worker.sendLine(req)) {
                shutdown(OfficialBackendId.CODEX)
                return emptyList()
            }
            val deadline = System.currentTimeMillis() + 15_000L
            while (System.currentTimeMillis() < deadline) {
                val ln = worker.pollLine(150) ?: continue
                if (ln == EOF_SENTINEL) {
                    shutdown(OfficialBackendId.CODEX)
                    return emptyList()
                }
                val t = ln.trim()
                if (!t.startsWith("{")) continue
                val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                val respId = (doc["id"] as? Number)?.toInt() ?: continue
                if (respId != reqId) continue
                worker.lastUsedAt = System.currentTimeMillis()
                if (doc["error"] != null) return emptyList()
                val result = doc["result"] as? Map<*, *> ?: return emptyList()
                return OfficialBackendModels.parseCodexModelListResult(result)
            }
            return emptyList()
        } finally {
            lock.unlock()
        }
    }

    /**
     * Reads live ChatGPT / OpenAI Codex account rate-limit windows via `codex app-server`
     * JSON-RPC `account/rateLimits/read`, cold-starting the worker if needed.
     */
    fun readCodexRateLimitSnapshot(wsDir: File): BackendQuotaSnapshot? {
        val lock = lockFor(OfficialBackendId.CODEX)
        if (!lock.tryLock(6L, TimeUnit.SECONDS)) return null
        try {
            val worker = workers[OfficialBackendId.CODEX]?.takeIf { it.isAlive() }
                ?: ensureCodexAppServerLocked(wsDir, requireSignedIn = false)
                ?: return null
            val reqId = worker.rpcSeq.getAndIncrement()
            val req = JsonCodec.write(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to reqId,
                    "method" to "account/rateLimits/read",
                    "params" to linkedMapOf<String, Any?>()
                )
            )
            if (!worker.sendLine(req)) return null
            val deadline = System.currentTimeMillis() + 8_000L
            while (System.currentTimeMillis() < deadline) {
                val ln = worker.pollLine(120) ?: continue
                if (ln == EOF_SENTINEL) return null
                val t = ln.trim()
                if (!t.startsWith("{")) continue
                val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                val respId = (doc["id"] as? Number)?.toInt() ?: continue
                if (respId != reqId) continue
                if (doc["error"] != null) return null
                val res = doc["result"] as? Map<*, *> ?: return null
                return OfficialBackendModels.parseCodexRateLimitsMap(res)
            }
            return null
        } finally {
            lock.unlock()
        }
    }

    fun readCodexRateLimits(wsDir: File): String = readCodexRateLimitSnapshot(wsDir)?.formattedSummary().orEmpty()

    fun tryRunCodexTurn(
        modelId: String,
        effortLevel: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        sessionId: String,
        turnId: String,
        cancelKey: String,
        wsDir: File,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null,
        onApprovalRequest: ((PendingApproval) -> ApprovalOutcome)? = null
    ): BackendTurnResult? {
        val t0 = System.currentTimeMillis()
        val lock = acquireBackendLockCancellable(OfficialBackendId.CODEX, cancelKey) ?: return BackendTurnResult(
            false,
            "",
            error = "Cancelled",
            elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
            cancelled = true
        )
        try {
            activeCancelKeyByBackend[OfficialBackendId.CODEX] = cancelKey
            val worker = ensureCodexAppServerLocked(wsDir, cancelKey) ?: run {
                if (engine.isCancelKeyActive(cancelKey)) {
                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                }
                return null
            }
            val st = engine.stateOf(OfficialBackendId.CODEX)
            val effectiveModel = modelId.ifBlank { st.selectedModelId }
            var effort = resolveSupportedEffort(st, effectiveModel, effortLevel, ::normalizeEffortForCodex)
            val runsInLinux = engine.linuxRef?.isRootfsReady() == true
            val visibleWsPath = if (runsInLinux) BackendPathMapper.GUEST_WORKSPACE else wsDir.absolutePath
            val sandboxFlag = when {
                runsInLinux || sandboxMode == SandboxMode.FULL_ACCESS -> "danger-full-access"
                sandboxMode == SandboxMode.READ_ONLY -> "read-only"
                else -> "workspace-write"
            }
            val approvalPolicy = when (sandboxMode) {
                SandboxMode.READ_ONLY -> "untrusted"
                SandboxMode.WORKSPACE_WRITE -> "on-request"
                SandboxMode.FULL_ACCESS -> "never"
            }

            val threadKey = "$sessionId|${sandboxMode.wireId}|$sandboxFlag"
            var threadId = worker.codexThreads[threadKey].orEmpty()
            var isNewThread = false
            worker.lines.clear()
            if (threadId.isBlank()) {
                isNewThread = true
                val startThreadReqId = worker.rpcSeq.getAndIncrement()
                val startParams = linkedMapOf<String, Any?>(
                    "cwd" to visibleWsPath,
                    "approvalPolicy" to approvalPolicy,
                    "sandbox" to sandboxFlag
                )
                if (effectiveModel.isNotBlank()) startParams["model"] = effectiveModel
                val sent = worker.sendLine(
                    JsonCodec.write(
                        linkedMapOf(
                            "jsonrpc" to "2.0",
                            "id" to startThreadReqId,
                            "method" to "thread/start",
                            "params" to startParams
                        )
                    )
                )
                if (!sent) {
                    shutdown(OfficialBackendId.CODEX)
                    return null
                }
                val tDeadline = System.currentTimeMillis() + 20_000L
                while (System.currentTimeMillis() < tDeadline) {
                    if (engine.isCancelKeyActive(cancelKey)) {
                        shutdown(OfficialBackendId.CODEX)
                        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                    }
                    val ln = worker.pollLine(150) ?: continue
                    if (ln == EOF_SENTINEL) {
                        shutdown(OfficialBackendId.CODEX)
                        if (engine.isCancelKeyActive(cancelKey)) {
                            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                            return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                        }
                        return null
                    }
                    val doc = JsonCodec.parseOrNull(ln.trim()) as? Map<*, *> ?: continue
                    if ((doc["id"] as? Number)?.toInt() == startThreadReqId) {
                        if (doc["error"] != null) {
                            shutdown(OfficialBackendId.CODEX)
                            return null
                        }
                        val res = doc["result"] as? Map<*, *>
                        val th = res?.get("thread") as? Map<*, *>
                        threadId = HarnessCore.mapStr(th, "id")
                            .ifBlank { HarnessCore.mapStr(res, "threadId") }
                            .ifBlank { HarnessCore.mapStr(res, "id") }
                        break
                    }
                }
                if (threadId.isBlank()) {
                    shutdown(OfficialBackendId.CODEX)
                    return null
                }
                worker.codexThreads[threadKey] = threadId
            }

            onStep(
                ProcessStep(
                    "codex_boot_$turnId",
                    "Codex CLI (${effectiveModel.ifBlank { "default" }})",
                    "codex app-server warm" + if (effort.isNotBlank()) " · effort=$effort" else "",
                    "backend:codex",
                    false,
                    true,
                    turnId = turnId
                )
            )

            val turnText = buildString {
                if (isNewThread && bridge.isNotBlank()) append(bridge).append("\n\n")
                if (sandboxMode == SandboxMode.READ_ONLY) {
                    append("[Drawork READ-ONLY mode: inspect only; do NOT modify files or execute mutating commands.]\n")
                }
                append(prompt)
            }
            var turnReqId = worker.rpcSeq.getAndIncrement()
            var activeCodexTurnId = ""
            var retriedCodexNoEffort = false
            fun buildAndSendCodexTurnStart(withEffort: String): Boolean {
                val tp = linkedMapOf<String, Any?>(
                    "threadId" to threadId,
                    "input" to listOf(linkedMapOf("type" to "text", "text" to turnText)),
                    "approvalPolicy" to approvalPolicy
                )
                if (effectiveModel.isNotBlank()) tp["model"] = effectiveModel
                if (withEffort.isNotBlank()) tp["effort"] = withEffort
                return worker.sendLine(
                    JsonCodec.write(
                        linkedMapOf(
                            "jsonrpc" to "2.0",
                            "id" to turnReqId,
                            "method" to "turn/start",
                            "params" to tp
                        )
                    )
                )
            }
            if (!buildAndSendCodexTurnStart(effort)) {
                shutdown(OfficialBackendId.CODEX)
                return null
            }

            val textSb = StringBuilder()
            val reasonSb = StringBuilder()
            val steps = ArrayList<ProcessStep>()
            val errBox = OfficialBackendEngine.AtomicStringBox()
            val usageAcc = OfficialBackendModels.UsageAccumulator().apply { markTurnStart(t0) }
            val sawAgentDelta = OfficialBackendEngine.AtomicBooleanBox()
            val seenDeltaItemIds = HashSet<String>()
            var prevReasonLen = 0
            val emittedSteps = HashMap<String, ProcessStep>()
            var turnDone = false

            var deadline = System.currentTimeMillis() + 240_000L
            val hardCapDeadline = System.currentTimeMillis() + 600_000L
            while (!turnDone && System.currentTimeMillis() < deadline) {
                if (engine.isCancelKeyActive(cancelKey)) {
                    shutdown(OfficialBackendId.CODEX)
                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                }
                val ln = worker.pollLine(150)
                if (ln == null) {
                    if (DraworkKernelMcpServer.hasActiveToolCall()) {
                        deadline = minOf(hardCapDeadline, maxOf(deadline, System.currentTimeMillis() + 60_000L))
                    }
                    continue
                }
                if (ln == EOF_SENTINEL) {
                    shutdown(OfficialBackendId.CODEX)
                    if (engine.isCancelKeyActive(cancelKey)) {
                        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                    }
                    if (textSb.isEmpty() && errBox.value.isBlank()) return null
                    break
                }
                val t = ln.trim()
                if (!t.startsWith("{")) continue
                val doc = JsonCodec.parseOrNull(t) as? Map<*, *> ?: continue
                val msgId = doc["id"]
                val method = HarnessCore.mapStr(doc, "method")

                // Handle server->client user-question requests (`item/tool/requestUserInput`) interactively
                if (msgId != null && method.isNotBlank()) {
                    if (method.contains("requestUserInput", true) || method.contains("askUser", true) || method.contains("userInput", true)) {
                        val waitStart = System.currentTimeMillis()
                        val qReq = UserQuestionCodec.fromCodexRpcParams(doc["params"] as? Map<*, *>)
                        val qResp = onAskUserQuestion?.invoke(qReq) ?: UserQuestionResponse(cancelled = true)
                        deadline += (System.currentTimeMillis() - waitStart).coerceAtLeast(0L)
                        worker.sendLine(
                            JsonCodec.write(
                                linkedMapOf(
                                    "jsonrpc" to "2.0",
                                    "id" to msgId,
                                    "result" to UserQuestionCodec.toCodexRpcResult(qReq, qResp)
                                )
                            )
                        )
                    } else {
                        val decision = when (sandboxMode) {
                            SandboxMode.READ_ONLY -> "decline"
                            SandboxMode.FULL_ACCESS -> "accept"
                            SandboxMode.WORKSPACE_WRITE -> {
                                val waitStart = System.currentTimeMillis()
                                val pMap = doc["params"] as? Map<*, *>
                                val cmdLabel = HarnessCore.mapStr(pMap, "command")
                                    .ifBlank { HarnessCore.mapStr(pMap, "reason") }
                                    .ifBlank { method }
                                val appr = onApprovalRequest?.invoke(
                                    PendingApproval(
                                        id = "codex_appr_${System.currentTimeMillis()}",
                                        tool = "codex:$method",
                                        act = "execute",
                                        title = "OpenAI Codex: ${method.substringAfterLast('/')}",
                                        detail = cmdLabel.take(260),
                                        riskClass = RiskClass.MUTATING,
                                        allowSessionBypass = true
                                    )
                                ) ?: ApprovalOutcome.DENY
                                deadline += (System.currentTimeMillis() - waitStart).coerceAtLeast(0L)
                                if (appr == ApprovalOutcome.ALLOW_ONCE || appr == ApprovalOutcome.ALLOW_TOOL_SESSION) "accept" else "decline"
                            }
                        }
                        worker.sendLine(
                            JsonCodec.write(
                                linkedMapOf(
                                    "jsonrpc" to "2.0",
                                    "id" to msgId,
                                    "result" to linkedMapOf("decision" to decision)
                                )
                            )
                        )
                    }
                    continue
                }
                if (msgId != null && method.isBlank()) {
                    if ((msgId as? Number)?.toInt() == turnReqId) {
                        if (doc["error"] != null) {
                            val rpcErr = OfficialBackendModels.extractNestedErrorMessage(doc["error"])
                            if (!retriedCodexNoEffort && effort.isNotBlank() && isUnsupportedEffortError(rpcErr)) {
                                retriedCodexNoEffort = true
                                effort = ""
                                turnReqId = worker.rpcSeq.getAndIncrement()
                                if (!buildAndSendCodexTurnStart("")) {
                                    shutdown(OfficialBackendId.CODEX)
                                    return null
                                }
                                continue
                            }
                            if (textSb.isEmpty()) {
                                // Clear stale thread binding & fall back cleanly to one-shot `codex exec`
                                worker.codexThreads.remove(threadKey)
                                shutdown(OfficialBackendId.CODEX)
                                return null
                            }
                            errBox.value = rpcErr
                            turnDone = true
                        } else {
                            val res = doc["result"] as? Map<*, *>
                            val tObj = res?.get("turn") as? Map<*, *>
                            activeCodexTurnId = HarnessCore.mapStr(tObj, "id")
                                .ifBlank { HarnessCore.mapStr(res, "turnId") }
                                .ifBlank { HarnessCore.mapStr(res, "turn_id") }
                        }
                    }
                    continue
                }
                val (chunk, ended) = parseCodexAppServerNotification(
                    doc, threadId, textSb, reasonSb, steps, turnId, errBox, usageAcc, sawAgentDelta, seenDeltaItemIds, activeCodexTurnId
                )
                for (stItem in steps) {
                    if (emittedSteps[stItem.id] != stItem) {
                        emittedSteps[stItem.id] = stItem
                        onStep(stItem)
                    }
                }
                if (chunk != null) {
                    if (chunk.isNotEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                    onTextDelta(chunk)
                }
                val nextReasonLen = OfficialBackendModels.emitReasoningIncrement(reasonSb, prevReasonLen, onReasoningDelta)
                if (nextReasonLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                prevReasonLen = nextReasonLen
                if (ended) turnDone = true
            }

            if (engine.isCancelKeyActive(cancelKey)) {
                shutdown(OfficialBackendId.CODEX)
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
            }
            worker.lastUsedAt = System.currentTimeMillis()
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val ok = errBox.value.isBlank() && turnDone
            if (!turnDone) shutdown(OfficialBackendId.CODEX)
            onStep(
                ProcessStep(
                    id = "codex_boot_$turnId",
                    title = "Codex CLI (${effectiveModel.ifBlank { "default" }})",
                    detail = if (ok) "Completed in ${elapsed}ms · warm" else errBox.value.ifBlank { "Timeout" }.take(96),
                    toolName = "backend:codex",
                    done = true,
                    ok = ok,
                    turnId = turnId
                )
            )
            if (!turnDone && textSb.isEmpty() && errBox.value.isBlank()) {
                return null
            }
            return OfficialBackendModels.finalizeCliTurnResult(
                backendLabel = "Codex",
                rc = if (ok) 0 else 1,
                parsedText = textSb.toString(),
                rawOut = "",
                reasoning = reasonSb.toString(),
                steps = steps,
                changedPublic = emptyList(),
                elapsedMs = elapsed,
                sessionIdHint = threadId,
                explicitError = errBox.value,
                usage = usageAcc.toLlmUsage(elapsed),
                protocolCompletedCleanly = ok
            )
        } finally {
            activeCancelKeyByBackend.remove(OfficialBackendId.CODEX, cancelKey)
            lock.unlock()
        }
    }

    private fun ensureAgyWarmWorkerLocked(
        modelId: String,
        effortLevel: String,
        sandboxMode: SandboxMode,
        wsDir: File,
        sessionKey: String,
        cancelKey: String = ""
    ): WarmWorker? {
        val genStart = generationOf(OfficialBackendId.ANTIGRAVITY)
        if (cancelKey.isNotBlank() && engine.isCancelKeyActive(cancelKey)) return null
        val bin = if (processSpawnerForTest != null) {
            "linux:/usr/local/bin/agy"
        } else {
            engine.detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so", false)
        }
        if (bin.isBlank()) return null
        val st = engine.stateOf(OfficialBackendId.ANTIGRAVITY)
        val (effectiveModel, resolvedEffort) = OfficialBackendModels.resolveEffectiveModelAndEffort(st, modelId, effortLevel)
        val effort = if (resolvedEffort.isNotBlank()) normalizeEffortForAgy(resolvedEffort) else ""
        val runsInLinux = engine.linuxRef?.isRootfsReady() == true && (bin.startsWith("linux:") || bin.endsWith(".so"))
        val visibleWsPath = if (runsInLinux) BackendPathMapper.GUEST_WORKSPACE else wsDir.absolutePath
        val credFp = engine.credentialFingerprint(OfficialBackendId.ANTIGRAVITY)
        val mcpKey = "${DraworkKernelMcpServer.currentUrl().orEmpty()}|${DraworkKernelMcpServer.currentToken().take(6)}"
        val baseKey = "$bin|$effectiveModel|$effort|${sandboxMode.wireId}|${wsDir.absolutePath}|$credFp|$mcpKey"
        val existing = workers[OfficialBackendId.ANTIGRAVITY]
        if (existing != null && existing.isAlive()) {
            // Reuse if pre-warmed (no session bound yet) or bound to the same Drawork session
            val sameBase = existing.configKey == baseKey
            val sameOrUnboundSession = sessionKey.isBlank() || existing.warmedSessions.isEmpty() || existing.warmedSessions.contains(sessionKey)
            if (sameBase && sameOrUnboundSession) {
                existing.lastUsedAt = System.currentTimeMillis()
                return existing
            }
        }
        existing?.destroy()
        workers.remove(OfficialBackendId.ANTIGRAVITY)

        val bootStart = System.currentTimeMillis()
        emitWarmup(
            BackendWarmupState(
                backendId = OfficialBackendId.ANTIGRAVITY,
                phase = BackendWarmupPhase.BOOTING_RUNTIME,
                progress = 0.40f,
                messageZh = "正在启动 Linux 环境与 Antigravity 语言服务…",
                messageEn = "Starting Linux PRoot & Antigravity runtime…",
                startedAtMs = bootStart
            )
        )

        val args = ArrayList<String>().apply {
            add("--input-format"); add("stream-json")
            add("--output-format"); add("stream-json")
            add("--disable-slash-commands")
            add("--add-dir"); add(visibleWsPath)
            if (effectiveModel.isNotBlank()) { add("--model"); add(effectiveModel) }
            if (effort.isNotBlank()) { add("--effort"); add(effort) }
            when (sandboxMode) {
                SandboxMode.READ_ONLY -> { add("--mode"); add("plan") }
                SandboxMode.WORKSPACE_WRITE -> {
                    add("--mode"); add("accept-edits")
                    if (runsInLinux) add("--dangerously-skip-permissions")
                }
                SandboxMode.FULL_ACCESS -> {
                    add("--mode"); add("accept-edits")
                    add("--dangerously-skip-permissions")
                }
            }
            add("-p=")
        }
        val proc = spawnWarmProcess(
            id = OfficialBackendId.ANTIGRAVITY,
            bin = bin,
            args = args,
            wsDir = wsDir,
            extraEnv = engine.agyEnv()
        ) ?: run {
            emitWarmup(
                BackendWarmupState(
                    backendId = OfficialBackendId.ANTIGRAVITY,
                    phase = BackendWarmupPhase.FAILED,
                    startedAtMs = bootStart,
                    elapsedMs = System.currentTimeMillis() - bootStart,
                    error = "Failed to spawn Antigravity process"
                )
            )
            return null
        }

        val worker = wrapProcess(OfficialBackendId.ANTIGRAVITY, baseKey, proc)
        if (generationOf(OfficialBackendId.ANTIGRAVITY) != genStart || (processSpawnerForTest == null && !engine.stateOf(OfficialBackendId.ANTIGRAVITY).signedIn)) {
            worker.destroy()
            emitWarmup(BackendWarmupState(backendId = OfficialBackendId.ANTIGRAVITY, phase = BackendWarmupPhase.IDLE))
            return null
        }
        workers[OfficialBackendId.ANTIGRAVITY] = worker
        val now = System.currentTimeMillis()
        emitWarmup(
            BackendWarmupState(
                backendId = OfficialBackendId.ANTIGRAVITY,
                phase = BackendWarmupPhase.READY,
                progress = 1f,
                messageZh = "Antigravity 常驻运行环境已就绪",
                messageEn = "Antigravity warm runtime ready",
                startedAtMs = bootStart,
                readyAtMs = now,
                elapsedMs = (now - bootStart).coerceAtLeast(1L)
            )
        )
        return worker
    }

    fun tryRunAgyTurn(
        modelId: String,
        effortLevel: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        sessionId: String,
        turnId: String,
        cancelKey: String,
        wsDir: File,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null
    ): BackendTurnResult? {
        val t0 = System.currentTimeMillis()
        val lock = acquireBackendLockCancellable(OfficialBackendId.ANTIGRAVITY, cancelKey) ?: return BackendTurnResult(
            false,
            "",
            error = "Cancelled",
            elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L),
            cancelled = true
        )
        try {
            activeCancelKeyByBackend[OfficialBackendId.ANTIGRAVITY] = cancelKey
            val worker = ensureAgyWarmWorkerLocked(modelId, effortLevel, sandboxMode, wsDir, sessionId, cancelKey) ?: run {
                if (engine.isCancelKeyActive(cancelKey)) {
                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                }
                return null
            }
            val st = engine.stateOf(OfficialBackendId.ANTIGRAVITY)
            val (effectiveModel, resolvedEffort) = OfficialBackendModels.resolveEffectiveModelAndEffort(st, modelId, effortLevel)
            val effort = if (resolvedEffort.isNotBlank()) normalizeEffortForAgy(resolvedEffort) else ""
            val runsInLinux = engine.linuxRef?.isRootfsReady() == true
            val visibleWsPath = if (runsInLinux) BackendPathMapper.GUEST_WORKSPACE else wsDir.absolutePath
            val isFirstTurnInWarmSession = worker.warmedSessions.add(sessionId)
            worker.lines.clear()
            val fullPrompt = buildString {
                if (isFirstTurnInWarmSession && bridge.isNotBlank()) append(bridge).append("\n\n")
                if (isFirstTurnInWarmSession) append("[Drawork Workspace: ").append(visibleWsPath).append("]\n")
                append(prompt)
            }
            onStep(
                ProcessStep(
                    "agy_boot_$turnId",
                    "Antigravity (${effectiveModel.ifBlank { "auto" }})",
                    "agy stream-json warm" + if (effort.isNotBlank()) " · effort=$effort" else "",
                    "backend:agy",
                    false,
                    true,
                    turnId = turnId
                )
            )
            if (!worker.sendLine(buildAgyStreamInputLine(fullPrompt))) {
                if (isFirstTurnInWarmSession) worker.warmedSessions.remove(sessionId)
                shutdown(OfficialBackendId.ANTIGRAVITY)
                return null
            }

            val textSb = StringBuilder()
            val reasonSb = StringBuilder()
            val steps = ArrayList<ProcessStep>()
            val sidBox = OfficialBackendEngine.AtomicStringBox()
            val errBox = OfficialBackendEngine.AtomicStringBox()
            val usageAcc = OfficialBackendModels.UsageAccumulator().apply { markTurnStart(t0) }
            val agyState = OfficialBackendModels.AgyStreamState()
            var prevReasonLen = 0
            val emittedSteps = HashMap<String, ProcessStep>()
            var turnDone = false
            var diagEventsLogged = 0

            var deadline = System.currentTimeMillis() + 240_000L
            val hardCapDeadline = System.currentTimeMillis() + 600_000L
            while (!turnDone && System.currentTimeMillis() < deadline) {
                if (engine.isCancelKeyActive(cancelKey)) {
                    shutdown(OfficialBackendId.ANTIGRAVITY)
                    val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                    return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                }
                val ln = worker.pollLine(150)
                if (ln == null) {
                    if (DraworkKernelMcpServer.hasActiveToolCall()) {
                        deadline = minOf(hardCapDeadline, maxOf(deadline, System.currentTimeMillis() + 60_000L))
                    }
                    continue
                }
                if (ln == EOF_SENTINEL) {
                    shutdown(OfficialBackendId.ANTIGRAVITY)
                    if (engine.isCancelKeyActive(cancelKey)) {
                        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                        return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
                    }
                    if (textSb.isEmpty() && errBox.value.isBlank()) return null
                    break
                }
                val trimmed = ln.trim()
                if (trimmed.startsWith("{")) {
                    val doc = JsonCodec.parseOrNull(trimmed) as? Map<*, *>
                    val ev = HarnessCore.mapStr(doc, "event").ifBlank { HarnessCore.mapStr(doc, "type") }.lowercase()
                    if (ev == "ask_user_question" || ev == "question" || ev == "user_input_request") {
                        val waitStart = System.currentTimeMillis()
                        val payloadMap = (doc?.get(ev) as? Map<*, *>) ?: doc
                        val argMap = LinkedHashMap<String, Any?>().apply {
                            payloadMap?.forEach { (k, v) -> if (k != null) put(k.toString(), v) }
                        }
                        val qReq = UserQuestionCodec.fromToolArgs(argMap, sourceBackend = "agy")
                        val qResp = onAskUserQuestion?.invoke(qReq) ?: UserQuestionResponse(cancelled = true)
                        deadline += (System.currentTimeMillis() - waitStart).coerceAtLeast(0L)
                        val replyText = if (qResp.cancelled) "Cancelled" else qResp.plainSummary.ifBlank { "OK" }
                        worker.sendLine(buildAgyStreamInputLine(replyText))
                        continue
                    }
                    val chunk = OfficialBackendModels.parseUnifiedStreamJsonLine(
                        ln, textSb, reasonSb, steps, turnId, "agy", sidBox, errBox, usageAcc, agyState
                    )
                    if (diagEventsLogged < 16) {
                        diagEventsLogged++
                        val keyList = doc?.keys?.joinToString(",")?.take(80).orEmpty()
                        val suKeys = (doc?.get("step_update") as? Map<*, *>)?.keys?.joinToString(",")?.take(80).orEmpty()
                        val dtMs = System.currentTimeMillis() - t0
                        val cLen = chunk?.length ?: 0
                        val msg = "warm=true ev=$ev dt=${dtMs}ms cLen=$cLen keys=[$keyList]" + if (suKeys.isNotBlank()) " su=[$suKeys]" else ""
                        runCatching { android.util.Log.i("AgyStream", msg) }
                        engine.linuxRef?.appendBackendLog(OfficialBackendId.ANTIGRAVITY, "[AgyStream] $msg")
                    }
                    for (stItem in steps) {
                        if (emittedSteps[stItem.id] != stItem) {
                            emittedSteps[stItem.id] = stItem
                            onStep(stItem)
                        }
                    }
                    if (chunk != null) {
                        if (chunk.isNotEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                        onTextDelta(chunk)
                    }
                    val nextReasonLen = OfficialBackendModels.emitReasoningIncrement(reasonSb, prevReasonLen, onReasoningDelta)
                    if (nextReasonLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                    prevReasonLen = nextReasonLen
                    if (ev == "result" || ev == "final" || ev == "error") turnDone = true
                }
            }

            if (engine.isCancelKeyActive(cancelKey)) {
                shutdown(OfficialBackendId.ANTIGRAVITY)
                val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
                return BackendTurnResult(false, textSb.toString(), reasonSb.toString(), steps, error = "Cancelled", elapsedMs = elapsed, cancelled = true)
            }
            worker.lastUsedAt = System.currentTimeMillis()
            val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            val ok = errBox.value.isBlank() && (agyState.completedCleanly || (turnDone && textSb.isNotBlank()))
            if (!ok && isFirstTurnInWarmSession) worker.warmedSessions.remove(sessionId)
            if (!turnDone) shutdown(OfficialBackendId.ANTIGRAVITY)
            // If warm stream-json hits an input-protocol mismatch or exits before emitting any reply,
            // shut down the warm worker and return null so `OfficialBackendEngine` transparently falls
            // back to one-shot `agy -p -` instead of failing the user's turn.
            if (!ok && textSb.isEmpty()) {
                shutdown(OfficialBackendId.ANTIGRAVITY)
                return null
            }
            onStep(
                ProcessStep(
                    "agy_boot_$turnId",
                    "Antigravity (${effectiveModel.ifBlank { "auto" }})",
                    if (ok) "Completed (${elapsed}ms · warm)" else errBox.value.ifBlank { "Failed" }.take(96),
                    "backend:agy",
                    true,
                    ok,
                    turnId = turnId
                )
            )
            return OfficialBackendModels.finalizeCliTurnResult(
                backendLabel = "Antigravity",
                rc = if (ok) 0 else 1,
                parsedText = textSb.toString(),
                rawOut = "",
                reasoning = reasonSb.toString(),
                steps = steps,
                changedPublic = emptyList(),
                elapsedMs = elapsed,
                sessionIdHint = sidBox.value,
                explicitError = errBox.value,
                usage = usageAcc.toLlmUsage(elapsed),
                protocolCompletedCleanly = agyState.completedCleanly
            )
        } finally {
            activeCancelKeyByBackend.remove(OfficialBackendId.ANTIGRAVITY, cancelKey)
            lock.unlock()
        }
    }
}
