package com.dra.app.harness

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec



class LlmGateway {
    private val activeConns = ConcurrentHashMap<String, HttpURLConnection>()
    private val activeStreams = ConcurrentHashMap<String, java.io.Closeable>()
    private val manuallyCancelledKeys = ConcurrentHashMap.newKeySet<String>()

    companion object {
        fun openaiChatUrl(rawBase: String): String {
            val b = rawBase.trim().trimEnd('/')
            return when {
                b.endsWith("/chat/completions", ignoreCase = true) -> b
                b.endsWith("/api/v1", ignoreCase = true) || b.endsWith("/v1", ignoreCase = true) -> "$b/chat/completions"
                else -> "$b/api/v1/chat/completions"
            }
        }

        fun mergeStreamUsageChunk(prev: LlmUsage, doc: Map<*, *>): LlmUsage {
            val u = doc["usage"] as? Map<*, *> ?: return prev
            val pt = HarnessCore.mapInt(u, "prompt_tokens", HarnessCore.mapInt(u, "input_tokens", 0))
            val ct = HarnessCore.mapInt(u, "completion_tokens", HarnessCore.mapInt(u, "output_tokens", 0))
            val pd = (u["prompt_tokens_details"] as? Map<*, *>) ?: (u["input_tokens_details"] as? Map<*, *>)
            val cached = HarnessCore.mapInt(pd, "cached_tokens", HarnessCore.mapInt(u, "cache_read_input_tokens", 0))
            val totRaw = HarnessCore.mapInt(u, "total_tokens", 0)
            if (pt <= 0 && ct <= 0 && totRaw <= 0 && cached <= 0) return prev
            val nextPt = if (pt > 0) pt else prev.promptTokens
            val nextCt = if (ct > 0) ct else prev.completionTokens
            val nextCached = if (cached > 0) cached else prev.cachedTokens
            val nextTot = maxOf(totRaw, nextPt + nextCt)
            val nextCtxPt = if (pt > 0) pt else prev.contextPromptTokens
            return prev.copy(
                promptTokens = nextPt,
                completionTokens = nextCt,
                cachedTokens = nextCached,
                totalTokens = nextTot,
                contextPromptTokens = nextCtxPt,
                usageReported = true
            )
        }

        fun estimateTokens(text: String): Int {
            if (text.isBlank()) return 0
            var cjk = 0
            var nonCjk = 0
            for (ch in text) {
                val code = ch.code
                if ((code in 0x4E00..0x9FFF) || (code in 0x3400..0x4DBF) || (code in 0x3000..0x303F) || (code in 0xFF00..0xFFEF)) {
                    cjk++
                } else if (!ch.isWhitespace()) {
                    nonCjk++
                }
            }
            // CJK ≈ 0.65 tok/char，英文/代码 ≈ 0.27 tok/char
            return kotlin.math.ceil(cjk * 0.65 + nonCjk * 0.27).toInt().coerceAtLeast(1)
        }

        fun resolveEffortParam(effort: String, customMap: Map<String, String> = emptyMap()): String {
            val e = effort.trim()
            if (e.isEmpty()) return ""
            if (customMap.containsKey(e)) return customMap[e]?.trim().orEmpty()
            return if (e == "off") "" else e
        }

        internal fun shouldRetryStreamAttempt(
            attempt: Int,
            hasPartialContent: Boolean,
            hasToolCalls: Boolean,
            error: String,
            manuallyCancelled: Boolean
        ): Boolean {
            if (manuallyCancelled || error.isBlank() || hasToolCalls) return false
            if (!isTransientStreamError(error)) return false
            // Before any token arrives, cap retries to 1 so an unreachable/hung upstream never traps the UI
            // silently on "正在思考…" for 2–4 minutes; mid-stream drops get up to 2 resume attempts.
            val allowedRetries = if (hasPartialContent) 2 else 1
            return attempt < allowedRetries
        }

        internal fun isTransientStreamError(err: String): Boolean {
            if (err.isBlank()) return false
            val low = err.lowercase()
            if (low.startsWith("http 400") || low.startsWith("http 401") || low.startsWith("http 403") || low.startsWith("http 404") || low.startsWith("http 405") || low.startsWith("http 422")) {
                return false
            }
            return low.startsWith("http 5") ||
                low.startsWith("http 429") ||
                low.contains("timeout") ||
                low.contains("timed out") ||
                low.contains("stalled") ||
                low.contains("premature") ||
                low.contains("truncated") ||
                low.contains("interrupted") ||
                low.contains("unexpected end") ||
                low.contains("aborted") ||
                low.contains("reset") ||
                low.contains("econnreset") ||
                low.contains("enetunreach") ||
                low.contains("ehostunreach") ||
                low.contains("recvfrom") ||
                low.contains("ssl") ||
                low.contains("handshake") ||
                low.contains("protocol") ||
                low.contains("eof") ||
                low.contains("broken pipe") ||
                low.contains("unable to resolve host") ||
                low.contains("network") ||
                low.contains("socket") ||
                low.contains("closed") ||
                low.contains("connect") ||
                low.contains("上游流中断") ||
                low.contains("上游连接失败") ||
                low.contains("流中断") ||
                low.contains("连接断开") ||
                low.contains("超时")
        }
    }

    private fun closeAsync(conn: HttpURLConnection?, stream: java.io.Closeable? = null) {
        if (conn == null && stream == null) return
        Thread {
            runCatching { stream?.close() }
            runCatching { conn?.disconnect() }
        }.apply {
            name = "dra-conn-close"
            isDaemon = true
            start()
        }
    }

    fun cancelSession(cancelKey: String) {
        if (cancelKey.isBlank()) return
        manuallyCancelledKeys.add(cancelKey)
        val conn = activeConns.remove(cancelKey)
        val st = activeStreams.remove(cancelKey)
        closeAsync(conn, st)
    }

    fun cancelPrefix(prefix: String) {
        if (prefix.isBlank()) return
        val matchedKeys = (activeConns.keys + activeStreams.keys).filter { it.startsWith(prefix) }.distinct()
        for (k in matchedKeys) {
            cancelSession(k)
        }
    }

    fun cancelActive() {
        val keys = activeConns.keys.toList()
        val conns = activeConns.values.toList()
        val streams = activeStreams.values.toList()
        manuallyCancelledKeys.addAll(keys)
        activeConns.clear()
        activeStreams.clear()
        for (st in streams) closeAsync(null, st)
        for (c in conns) closeAsync(c, null)
    }

    fun streamChat(
        endpointUrl: String,
        bearerOrKey: String,
        protocol: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        effort: String = "",
        maxTokens: Int = 0,
        deviceId: String = "",
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        fallbackUrl: String = "",
        reasoningEffortMap: Map<String, String> = emptyMap(),
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val cKey = cancelKey.ifBlank { "default" }
        manuallyCancelledKeys.remove(cKey)
        val mappedEffort = resolveEffortParam(effort, reasoningEffortMap)

        val mergedContent = StringBuilder()
        val mergedReasoning = StringBuilder()
        var mergedPromptTok = 0
        var lastContextPromptTok = 0
        var mergedCompTok = 0
        var mergedCachedTok = 0
        var anyUsageReported = false
        var firstTtft = 0L
        var totalElapsed = 0L
        var totalGenMs = 0L

        fun runWithFallback(
            reqMsgs: List<Map<String, Any?>>,
            textSink: (String) -> Unit,
            reasonSink: (String) -> Unit
        ): LlmTurnResponse {
            val first = streamChatOnce(
                endpointUrl, bearerOrKey, protocol, modelId, reqMsgs, tools,
                mappedEffort, maxTokens, deviceId, textSink, reasonSink, cKey
            )
            val fb = fallbackUrl.trim()
            val canFallback = fb.isNotBlank() && fb != endpointUrl.trim() &&
                first.content.isBlank() && first.toolCalls.isEmpty() && first.error.isNotBlank() &&
                (first.error.startsWith("HTTP 404") || first.error.startsWith("HTTP 405") || !first.error.startsWith("HTTP "))
            if (!canFallback) return first
            val second = streamChatOnce(
                fb, bearerOrKey, protocol, modelId, reqMsgs, tools,
                mappedEffort, maxTokens, deviceId, textSink, reasonSink, cKey
            )
            val firstWasHttp404Or405 = first.error.startsWith("HTTP 404") || first.error.startsWith("HTTP 405")
            val secondIs404Or405 = second.error.startsWith("HTTP 404") || second.error.startsWith("HTTP 405")
            return if (!firstWasHttp404Or405 && second.content.isBlank() && second.toolCalls.isEmpty() && secondIs404Or405) {
                first
            } else {
                second
            }
        }

        // Stream with automatic network-switch (Wi-Fi <-> 5G) / background-drop resume up to 2 retries
        val maxRetries = 2
        var curMsgs = messages
        var lastResp = LlmTurnResponse("", "", emptyList())
        for (attempt in 0..maxRetries) {
            if (cKey in manuallyCancelledKeys) break
            val turnBuf = StringBuilder()
            val resp = runWithFallback(
                reqMsgs = curMsgs,
                textSink = { chunk ->
                    turnBuf.append(chunk)
                    onTextDelta(chunk)
                },
                reasonSink = { rChunk ->
                    mergedReasoning.append(rChunk)
                    onReasoningDelta(rChunk)
                }
            )
            val addedText = if (resp.content.isNotEmpty()) resp.content else turnBuf.toString()
            if (addedText.isNotEmpty()) mergedContent.append(addedText)
            if (resp.reasoning.isNotEmpty() && mergedReasoning.isEmpty()) mergedReasoning.append(resp.reasoning)
            mergedPromptTok += resp.usage.promptTokens
            if (resp.usage.contextPromptTokens > 0) lastContextPromptTok = resp.usage.contextPromptTokens
            mergedCompTok += resp.usage.completionTokens
            mergedCachedTok += resp.usage.cachedTokens
            if (resp.usage.usageReported) anyUsageReported = true
            if (firstTtft == 0L && resp.usage.ttftMs > 0L) firstTtft = resp.usage.ttftMs
            totalElapsed += resp.usage.elapsedMs
            totalGenMs += if (resp.usage.genMs > 0L) resp.usage.genMs else (resp.usage.elapsedMs - resp.usage.ttftMs).coerceAtLeast(0L)
            lastResp = resp

            val needsResume = shouldRetryStreamAttempt(
                attempt = attempt,
                hasPartialContent = mergedContent.isNotBlank(),
                hasToolCalls = resp.toolCalls.isNotEmpty(),
                error = resp.error,
                manuallyCancelled = cKey in manuallyCancelledKeys
            )
            if (!needsResume) break

            runCatching { Thread.sleep(1000L * (attempt + 1)) }
            if (cKey in manuallyCancelledKeys) break
            if (mergedContent.isNotBlank()) {
                // Mid-stream network disconnect: preserve streamed prefix and ask model to continue seamlessly
                curMsgs = messages + listOf(
                    mapOf("role" to "assistant", "content" to mergedContent.toString()),
                    mapOf("role" to "user", "content" to "刚才网络切换导致输出中断，请紧接上面最后一字继续输出剩余内容，严禁重复已写部分。")
                )
            }
        }

        return LlmTurnResponse(
            content = mergedContent.toString(),
            reasoning = mergedReasoning.toString(),
            toolCalls = lastResp.toolCalls,
            error = if (cKey in manuallyCancelledKeys) "" else lastResp.error,
            usage = LlmUsage(
                promptTokens = mergedPromptTok,
                completionTokens = mergedCompTok,
                cachedTokens = mergedCachedTok,
                totalTokens = mergedPromptTok + mergedCompTok,
                ttftMs = firstTtft,
                elapsedMs = totalElapsed,
                genMs = totalGenMs.coerceAtLeast(if (mergedCompTok > 0) 1L else 0L),
                contextPromptTokens = lastContextPromptTok.takeIf { it > 0 } ?: mergedPromptTok,
                usageReported = anyUsageReported
            )
        )
    }

    private fun streamChatOnce(
        endpointUrl: String,
        bearerOrKey: String,
        protocol: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        effort: String,
        maxTokens: Int,
        deviceId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val url = endpointUrl.trim()
        if (url.isBlank()) return LlmTurnResponse("", "", emptyList(), "Missing LLM endpoint URL.")
        val safeEndpoint = HarnessCore.safeUrlWithPolicy(
            raw = url,
            allowLoopbackPort = -1,
            allowPrivateLan = PhoneHttp.allowLanCleartextModels,
            requireHttpsForPublic = true
        ) ?: return LlmTurnResponse(
            "",
            "",
            emptyList(),
            "Blocked insecure or invalid LLM endpoint URL (public endpoints require HTTPS; private LAN HTTP requires LAN Cleartext toggle)."
        )

        if (protocol == "anthropic-messages") {
            return streamAnthropic(safeEndpoint, bearerOrKey, modelId, messages, tools, maxTokens, onTextDelta, onReasoningDelta, cancelKey)
        }
        if (protocol == "openai-responses") {
            return callOpenAiResponses(safeEndpoint, bearerOrKey, modelId, messages, tools, effort, maxTokens, onTextDelta, onReasoningDelta, cancelKey)
        }

        val t0 = System.currentTimeMillis()
        var firstTokAt = 0L
        val payload = LinkedHashMap<String, Any?>()
        payload["model"] = modelId.ifBlank { "auto" }
        payload["messages"] = messages
        payload["stream"] = true
        payload["stream_options"] = mapOf("include_usage" to true)
        if (tools.isNotEmpty()) payload["tools"] = tools
        if (maxTokens > 0) payload["max_tokens"] = maxTokens
        if (effort.isNotBlank() && effort != "off") payload["reasoning_effort"] = effort

        var conn: HttpURLConnection? = null
        val activeStreamRef = AtomicReference<java.io.Closeable?>(null)
        val contentSb = StringBuilder()
        val reasonSb = StringBuilder()
        val lastDataAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val sawAnyToken = java.util.concurrent.atomic.AtomicBoolean(false)
        val streamFinished = java.util.concurrent.atomic.AtomicBoolean(false)
        val stalledByWatchdog = java.util.concurrent.atomic.AtomicBoolean(false)
        val cKey = cancelKey.ifBlank { "default" }
        return try {
            conn = PhoneHttp.openConnection(safeEndpoint)
            val activeConn = conn
            activeConn.instanceFollowRedirects = false
            activeConns[cKey] = activeConn
            if (manuallyCancelledKeys.contains(cKey)) {
                runCatching { activeConn.disconnect() }
                return LlmTurnResponse("", "", emptyList(), "Cancelled")
            }
            activeConn.requestMethod = "POST"
            activeConn.connectTimeout = 25_000
            activeConn.readTimeout = 95_000
            activeConn.doOutput = true
            activeConn.setRequestProperty("Content-Type", "application/json")
            activeConn.setRequestProperty("Accept", "text/event-stream, application/json")
            if (bearerOrKey.isNotBlank()) {
                if (protocol == "dsh-account") {
                    activeConn.setRequestProperty("x-dsh-auth-token", bearerOrKey.trim())
                } else {
                    activeConn.setRequestProperty("Authorization", "Bearer ${bearerOrKey.trim()}")
                }
            }
            if (deviceId.isNotBlank()) {
                activeConn.setRequestProperty("x-dw-device", deviceId)
                if (deviceId.startsWith("and_", ignoreCase = true)) {
                    activeConn.setRequestProperty("x-dw-client", "mobile")
                }
            }

            // Start active idle watchdog BEFORE sending/awaiting responseCode so even a stalled
            // pre-header handshake or empty keepalive SSE loop can NEVER hang "正在思考…" forever:
            // 90s limit before first token (accommodates deep reasoning / large prompts), 45s mid-stream.
            lastDataAt.set(System.currentTimeMillis())
            Thread {
                while (!streamFinished.get()) {
                    try { Thread.sleep(2_000L) } catch (_: InterruptedException) { break }
                    if (streamFinished.get()) break
                    val idleMs = System.currentTimeMillis() - lastDataAt.get()
                    val limitMs = if (sawAnyToken.get()) 45_000L else 90_000L
                    if (idleMs >= limitMs) {
                        stalledByWatchdog.set(true)
                        runCatching { activeStreamRef.get()?.close() }
                        runCatching { activeConn.disconnect() }
                        break
                    }
                }
            }.apply {
                name = "dra-stream-watchdog"
                isDaemon = true
                start()
            }

            activeConn.outputStream.use { it.write(JsonCodec.write(payload).toByteArray(Charsets.UTF_8)) }

            val code = activeConn.responseCode
            val stream = if (code in 200..299) activeConn.inputStream else activeConn.errorStream
            if (stream != null) {
                activeStreamRef.set(stream)
                activeStreams[cKey] = stream
            }
            if (code !in 200..299) {
                val errBody = stream?.bufferedReader(Charsets.UTF_8)?.use { br ->
                    val buf = CharArray(8192)
                    val sb = StringBuilder()
                    while (sb.length < 65_536) {
                        val n = br.read(buf)
                        if (n <= 0) break
                        sb.append(buf, 0, minOf(n, 65_536 - sb.length))
                    }
                    sb.toString()
                }.orEmpty()
                val msg = JsonCodec.parseMap(errBody).let { m ->
                    val nested = (m["detail"] as? Map<*, *>)?.let { d -> HarnessCore.mapStr(d, "message") }.orEmpty()
                    nested
                        .ifBlank { HarnessCore.mapStr(m, "detail") }
                        .ifBlank { HarnessCore.mapStr(m["error"] as? Map<*, *>, "message") }
                        .ifBlank { errBody.take(300) }
                }
                return LlmTurnResponse("", "", emptyList(), "HTTP $code: $msg")
            }
            if (stream == null) {
                return LlmTurnResponse("", "", emptyList(), "Empty HTTP response stream (HTTP $code)")
            }

            val rawNonSse = StringBuilder()
            var sawSse = false
            var sawDone = false
            var finishReason = ""
            val tcAccum = LinkedHashMap<Int, Triple<StringBuilder, StringBuilder, StringBuilder>>() // idx -> (id, name, args)
            var streamErr = ""
            var usageOut = LlmUsage()
            var streamChunkCount = 0

            fun extractUsage(doc: Map<*, *>) {
                val merged = mergeStreamUsageChunk(usageOut, doc)
                if (merged !== usageOut) {
                    lastDataAt.set(System.currentTimeMillis())
                    usageOut = merged
                }
            }

            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                var line: String?
                while (br.readLine().also { line = it } != null) {
                    val l = line!!.trim()
                    if (!l.startsWith("data:")) {
                        if (!sawSse && l.isNotEmpty() && rawNonSse.length < 262_144) rawNonSse.append(l).append('\n')
                        continue
                    }
                    sawSse = true
                    val data = l.removePrefix("data:").trim()
                    if (data == "[DONE]") {
                        lastDataAt.set(System.currentTimeMillis())
                        sawDone = true
                        break
                    }
                    val doc = JsonCodec.parseOrNull(data) as? Map<*, *> ?: continue
                    val err = doc["error"] as? Map<*, *>
                    if (err != null) {
                        lastDataAt.set(System.currentTimeMillis())
                        streamErr = HarnessCore.mapStr(err, "message", data)
                        continue
                    }
                    extractUsage(doc)
                    val choices = doc["choices"] as? List<*> ?: continue
                    val c0 = choices.firstOrNull() as? Map<*, *> ?: continue
                    val fr = HarnessCore.mapStr(c0, "finish_reason")
                    if (fr.isNotBlank()) {
                        lastDataAt.set(System.currentTimeMillis())
                        finishReason = fr
                    }
                    val delta = (c0["delta"] as? Map<*, *>) ?: (c0["message"] as? Map<*, *>) ?: continue

                    val rChunk = HarnessCore.mapStr(delta, "reasoning_content").ifEmpty { HarnessCore.mapStr(delta, "reasoning") }
                    if (rChunk.isNotEmpty()) {
                        val nowTok = System.currentTimeMillis()
                        if (firstTokAt == 0L) firstTokAt = nowTok
                        streamChunkCount++
                        lastDataAt.set(nowTok)
                        sawAnyToken.set(true)
                        reasonSb.append(rChunk)
                        onReasoningDelta(rChunk)
                    }
                    val cChunk = HarnessCore.mapStr(delta, "content")
                    if (cChunk.isNotEmpty()) {
                        val nowTok = System.currentTimeMillis()
                        if (firstTokAt == 0L) firstTokAt = nowTok
                        streamChunkCount++
                        lastDataAt.set(nowTok)
                        sawAnyToken.set(true)
                        contentSb.append(cChunk)
                        onTextDelta(cChunk)
                    }
                    val tcs = delta["tool_calls"] as? List<*>
                    if (tcs != null && tcs.isNotEmpty()) {
                        val nowTok = System.currentTimeMillis()
                        if (firstTokAt == 0L) firstTokAt = nowTok
                        streamChunkCount++
                        lastDataAt.set(nowTok)
                        sawAnyToken.set(true)
                        for ((posIdx, rawTc) in tcs.withIndex()) {
                            val tm = rawTc as? Map<*, *> ?: continue
                            val idx = if (tm.containsKey("index")) HarnessCore.mapInt(tm, "index", posIdx) else posIdx
                            val entry = tcAccum.getOrPut(idx) { Triple(StringBuilder(), StringBuilder(), StringBuilder()) }
                            val id = HarnessCore.mapStr(tm, "id")
                            if (id.isNotEmpty() && entry.first.isEmpty()) entry.first.append(id)
                            val fn = tm["function"] as? Map<*, *>
                            if (fn != null) {
                                val nm = HarnessCore.mapStr(fn, "name")
                                if (nm.isNotEmpty() && entry.second.toString() != nm) {
                                    if (entry.second.isEmpty() || !nm.startsWith(entry.second.toString())) {
                                        entry.second.append(nm)
                                    } else {
                                        entry.second.clear()
                                        entry.second.append(nm)
                                    }
                                }
                                val arg = HarnessCore.mapStr(fn, "arguments")
                                if (arg.isNotEmpty()) entry.third.append(arg)
                            }
                        }
                    }
                }
            }
            if (!sawSse && rawNonSse.isNotEmpty()) {
                val doc = JsonCodec.parseOrNull(rawNonSse.toString().trim()) as? Map<*, *>
                if (doc != null) {
                    val err = doc["error"] as? Map<*, *>
                    if (err != null) streamErr = HarnessCore.mapStr(err, "message", rawNonSse.toString().take(300))
                    extractUsage(doc)
                    val c0 = (doc["choices"] as? List<*>)?.firstOrNull() as? Map<*, *>
                    val msg = (c0?.get("message") as? Map<*, *>) ?: (c0?.get("delta") as? Map<*, *>)
                    if (msg != null) {
                        val rc = HarnessCore.mapStr(msg, "reasoning_content").ifEmpty { HarnessCore.mapStr(msg, "reasoning") }
                        if (rc.isNotEmpty()) { reasonSb.append(rc); onReasoningDelta(rc) }
                        val cc = HarnessCore.mapStr(msg, "content")
                        if (cc.isNotEmpty()) { contentSb.append(cc); onTextDelta(cc) }
                        val tcs = msg["tool_calls"] as? List<*>
                        if (tcs != null) {
                            tcs.forEachIndexed { idx, rawTc ->
                                val tm = rawTc as? Map<*, *> ?: return@forEachIndexed
                                val entry = tcAccum.getOrPut(idx) { Triple(StringBuilder(), StringBuilder(), StringBuilder()) }
                                entry.first.append(HarnessCore.mapStr(tm, "id"))
                                val fn = tm["function"] as? Map<*, *>
                                if (fn != null) {
                                    entry.second.append(HarnessCore.mapStr(fn, "name"))
                                    entry.third.append(HarnessCore.mapStr(fn, "arguments"))
                                }
                            }
                        }
                    }
                }
            }
            val now = System.currentTimeMillis()
            val ttftCalc = if (firstTokAt > 0L) (firstTokAt - t0).coerceAtLeast(1L) else (now - t0).coerceAtLeast(1L)
            val elapsedCalc = (now - t0).coerceAtLeast(1L)
            val genCalc = if (sawSse && streamChunkCount > 1 && firstTokAt > 0L) {
                (now - firstTokAt).coerceAtLeast(1L)
            } else elapsedCalc
            val finalUsage = usageOut.copy(
                ttftMs = ttftCalc,
                elapsedMs = elapsedCalc,
                genMs = genCalc
            )
            // Detect premature mid-stream EOF (including truncated tool_calls or empty role-only streams)
            if (stalledByWatchdog.get() && streamErr.isBlank()) {
                streamErr = if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            } else if (sawSse && !sawDone && finishReason.isBlank() && streamErr.isBlank()) {
                streamErr = "Stream ended prematurely before [DONE]"
            }
            var hadTruncatedToolCall = false
            val parsedCalls = tcAccum.entries.sortedBy { it.key }.mapIndexedNotNull { i, e ->
                val rawArgs = e.value.third.toString().ifBlank { "{}" }
                val tcName = e.value.second.toString().trim()
                val argsValid = JsonCodec.parseOrNull(rawArgs) is Map<*, *>
                if (tcName.isBlank() || !argsValid) {
                    hadTruncatedToolCall = true
                    return@mapIndexedNotNull null
                }
                ToolCallPart(
                    id = e.value.first.toString().ifBlank { "call_$i" },
                    name = tcName,
                    argumentsJson = rawArgs
                )
            }
            if (hadTruncatedToolCall || (finishReason == "tool_calls" && parsedCalls.isEmpty())) {
                if (streamErr.isBlank()) streamErr = "Tool call arguments truncated mid-stream"
                // Never execute partial sibling tool calls when another tool call in the same turn was truncated
                return LlmTurnResponse(contentSb.toString(), reasonSb.toString(), emptyList(), streamErr, finalUsage)
            }
            if (streamErr.isNotBlank() && contentSb.isEmpty() && parsedCalls.isEmpty()) {
                return LlmTurnResponse("", reasonSb.toString(), emptyList(), streamErr, finalUsage)
            }
            LlmTurnResponse(contentSb.toString(), reasonSb.toString(), parsedCalls, streamErr, finalUsage)
        } catch (e: Exception) {
            val errMsg = if (stalledByWatchdog.get()) {
                if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            } else {
                e.message ?: e.javaClass.simpleName
            }
            LlmTurnResponse(contentSb.toString(), reasonSb.toString(), emptyList(), errMsg)
        } finally {
            streamFinished.set(true)
            activeStreamRef.getAndSet(null)?.let { st ->
                activeStreams.remove(cKey, st)
                runCatching { st.close() }
            }
            if (conn != null) activeConns.remove(cKey, conn)
            runCatching { conn?.disconnect() }
        }
    }

    private fun callOpenAiResponses(
        endpointUrl: String,
        apiKey: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        effort: String,
        maxTokens: Int,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val url = ByokStore.normBase(endpointUrl) + "/responses"
        val sys = messages.filter { it["role"] == "system" }.joinToString("\n\n") { ModelCap.extractPlainTextContent(it["content"]) }
        val inputMsgs = ArrayList<Map<String, Any?>>()
        for (m in messages) {
            val rawRole = m["role"]?.toString().orEmpty()
            if (rawRole == "system") continue
            if (rawRole == "tool") {
                inputMsgs.add(mapOf(
                    "type" to "function_call_output",
                    "call_id" to HarnessCore.mapStr(m, "tool_call_id", "call_0"),
                    "output" to ModelCap.extractPlainTextContent(m["content"])
                ))
                continue
            }
            val role = if (rawRole == "assistant") "assistant" else "user"
            val tcs = m["tool_calls"] as? List<*>
            val contentVal = ModelCap.toResponsesContent(m["content"], role)
            if (contentVal !is String || contentVal.isNotBlank()) {
                inputMsgs.add(mapOf("role" to role, "content" to contentVal))
            }
            if (role == "assistant" && !tcs.isNullOrEmpty()) {
                for (rawTc in tcs) {
                    val tm = rawTc as? Map<*, *> ?: continue
                    val fn = tm["function"] as? Map<*, *> ?: continue
                    inputMsgs.add(mapOf(
                        "type" to "function_call",
                        "call_id" to HarnessCore.mapStr(tm, "id", "call_0"),
                        "name" to HarnessCore.mapStr(fn, "name"),
                        "arguments" to HarnessCore.mapStr(fn, "arguments", "{}")
                    ))
                }
            }
        }
        val payload = LinkedHashMap<String, Any?>()
        payload["model"] = modelId
        payload["input"] = inputMsgs
        payload["stream"] = true
        if (sys.isNotBlank()) payload["instructions"] = sys
        if (maxTokens > 0) payload["max_output_tokens"] = maxTokens
        if (effort.isNotBlank() && effort != "off") payload["reasoning"] = mapOf("effort" to effort)
        val respTools = tools.mapNotNull { t ->
            val fn = t["function"] as? Map<*, *> ?: return@mapNotNull null
            mapOf("type" to "function", "name" to fn["name"], "description" to fn["description"], "parameters" to fn["parameters"])
        }
        if (respTools.isNotEmpty()) payload["tools"] = respTools
        val t0 = System.currentTimeMillis()
        var firstTokAt = 0L
        var conn: HttpURLConnection? = null
        val activeStreamRef = AtomicReference<java.io.Closeable?>(null)
        val outSb = StringBuilder()
        val reasonSb = StringBuilder()
        val tcs = ArrayList<ToolCallPart>()
        val callIdByItemId = LinkedHashMap<String, Triple<String, String, StringBuilder>>()
        val lastDataAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val sawAnyToken = java.util.concurrent.atomic.AtomicBoolean(false)
        val streamFinished = java.util.concurrent.atomic.AtomicBoolean(false)
        val stalledByWatchdog = java.util.concurrent.atomic.AtomicBoolean(false)
        val cKey = cancelKey.ifBlank { "default" }
        return try {
            val safeUrl = HarnessCore.safeUrlWithPolicy(
                raw = url,
                allowLoopbackPort = -1,
                allowPrivateLan = PhoneHttp.allowLanCleartextModels,
                requireHttpsForPublic = true
            ) ?: return LlmTurnResponse("", "", emptyList(), "Blocked insecure or invalid Responses endpoint URL.")
            conn = PhoneHttp.openConnection(safeUrl)
            val activeConn = conn
            activeConn.instanceFollowRedirects = false
            activeConns[cKey] = activeConn
            if (manuallyCancelledKeys.contains(cKey)) {
                runCatching { activeConn.disconnect() }
                return LlmTurnResponse("", "", emptyList(), "Cancelled")
            }
            activeConn.requestMethod = "POST"
            activeConn.connectTimeout = 25_000
            activeConn.readTimeout = 95_000
            activeConn.doOutput = true
            activeConn.setRequestProperty("Content-Type", "application/json")
            activeConn.setRequestProperty("Accept", "text/event-stream, application/json")
            if (apiKey.isNotBlank()) activeConn.setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            lastDataAt.set(System.currentTimeMillis())
            Thread {
                while (!streamFinished.get()) {
                    try { Thread.sleep(2_000L) } catch (_: InterruptedException) { break }
                    if (streamFinished.get()) break
                    val idleMs = System.currentTimeMillis() - lastDataAt.get()
                    val limitMs = if (sawAnyToken.get()) 45_000L else 90_000L
                    if (idleMs >= limitMs) {
                        stalledByWatchdog.set(true)
                        runCatching { activeStreamRef.get()?.close() }
                        runCatching { activeConn.disconnect() }
                        break
                    }
                }
            }.apply { name = "dra-responses-watchdog"; isDaemon = true; start() }
            activeConn.outputStream.use { it.write(JsonCodec.write(payload).toByteArray(Charsets.UTF_8)) }
            val code = activeConn.responseCode
            val stream = if (code in 200..299) activeConn.inputStream else activeConn.errorStream
            if (stream != null) {
                activeStreamRef.set(stream)
                activeStreams[cKey] = stream
            }
            if (code !in 200..299) {
                val errBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(400) }.orEmpty()
                return LlmTurnResponse("", "", emptyList(), "HTTP $code: $errBody")
            }
            if (stream == null) return LlmTurnResponse("", "", emptyList(), "Empty HTTP response stream (HTTP $code)")
            var sawSse = false
            var sawMessageStop = false
            var streamErr = ""
            var pt = 0
            var ct = 0
            var cached = 0
            var streamChunkCount = 0
            val rawNonSse = StringBuilder()

            fun parseFinalResponseDoc(doc: Map<*, *>) {
                val outputs = doc["output"] as? List<*> ?: emptyList<Any>()
                for (item in outputs) {
                    val om = item as? Map<*, *> ?: continue
                    when (HarnessCore.mapStr(om, "type")) {
                        "reasoning" -> if (reasonSb.isEmpty()) {
                            val rawSum = om["summary"]
                            val s = when (rawSum) {
                                is String -> rawSum
                                is List<*> -> rawSum.mapNotNull { part ->
                                    when (part) {
                                        is String -> part.takeIf { it.isNotBlank() }
                                        is Map<*, *> -> HarnessCore.mapStr(part, "text").ifBlank { HarnessCore.mapStr(part, "summary") }.takeIf { it.isNotBlank() }
                                        else -> null
                                    }
                                }.joinToString("\n")
                                is Map<*, *> -> HarnessCore.mapStr(rawSum, "text").ifBlank { HarnessCore.mapStr(rawSum, "summary") }
                                else -> ""
                            }
                            if (s.isNotBlank()) { reasonSb.append(s); onReasoningDelta(s) }
                        }
                        "message" -> if (outSb.isEmpty()) {
                            val parts = om["content"] as? List<*> ?: emptyList<Any>()
                            for (p in parts) {
                                val pm = p as? Map<*, *> ?: continue
                                val txt = HarnessCore.mapStr(pm, "text")
                                if (txt.isNotEmpty()) { outSb.append(txt); onTextDelta(txt) }
                            }
                        }
                        "function_call" -> if (tcs.isEmpty() && callIdByItemId.isEmpty()) {
                            tcs.add(ToolCallPart(
                                id = HarnessCore.mapStr(om, "call_id", HarnessCore.mapStr(om, "id", "call_${tcs.size}")),
                                name = HarnessCore.mapStr(om, "name"),
                                argumentsJson = HarnessCore.mapStr(om, "arguments", "{}")
                            ))
                        }
                    }
                }
                val u = doc["usage"] as? Map<*, *>
                if (u != null) {
                    pt = HarnessCore.mapInt(u, "input_tokens", pt)
                    ct = HarnessCore.mapInt(u, "output_tokens", ct)
                    val pd = u["input_tokens_details"] as? Map<*, *>
                    cached = HarnessCore.mapInt(pd, "cached_tokens", cached)
                }
            }

            var sawCompleted = false
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                var line: String?
                while (br.readLine().also { line = it } != null) {
                    val l = line!!.trim()
                    if (!l.startsWith("data:")) {
                        if (!sawSse && !l.startsWith("event:") && l.isNotEmpty() && rawNonSse.length < 262_144) rawNonSse.append(l).append('\n')
                        continue
                    }
                    sawSse = true
                    val data = l.removePrefix("data:").trim()
                    if (data == "[DONE]") {
                        lastDataAt.set(System.currentTimeMillis())
                        sawCompleted = true
                        break
                    }
                    val doc = JsonCodec.parseOrNull(data) as? Map<*, *> ?: continue
                    lastDataAt.set(System.currentTimeMillis())
                    val evType = HarnessCore.mapStr(doc, "type").lowercase()
                    when (evType) {
                        "response.output_text.delta" -> {
                            val d = HarnessCore.mapStr(doc, "delta")
                            if (d.isNotEmpty()) {
                                val nowTok = System.currentTimeMillis()
                                if (firstTokAt == 0L) firstTokAt = nowTok
                                streamChunkCount++
                                sawAnyToken.set(true)
                                outSb.append(d)
                                onTextDelta(d)
                            }
                        }
                        "response.reasoning_summary_text.delta", "response.reasoning_text.delta" -> {
                            val d = HarnessCore.mapStr(doc, "delta")
                            if (d.isNotEmpty()) {
                                val nowTok = System.currentTimeMillis()
                                if (firstTokAt == 0L) firstTokAt = nowTok
                                streamChunkCount++
                                sawAnyToken.set(true)
                                reasonSb.append(d)
                                onReasoningDelta(d)
                            }
                        }
                        "response.output_item.added" -> {
                            val item = doc["item"] as? Map<*, *> ?: continue
                            if (HarnessCore.mapStr(item, "type") == "function_call") {
                                val itemId = HarnessCore.mapStr(item, "id").ifBlank { "fc_${callIdByItemId.size}" }
                                val cid = HarnessCore.mapStr(item, "call_id", itemId)
                                val name = HarnessCore.mapStr(item, "name")
                                val argsBuf = StringBuilder(HarnessCore.mapStr(item, "arguments"))
                                callIdByItemId[itemId] = Triple(cid, name, argsBuf)
                            }
                        }
                        "response.function_call_arguments.delta" -> {
                            val itemId = HarnessCore.mapStr(doc, "item_id")
                            val d = HarnessCore.mapStr(doc, "delta")
                            if (d.isNotEmpty()) {
                                sawAnyToken.set(true)
                                callIdByItemId[itemId]?.third?.append(d)
                            }
                        }
                        "response.output_item.done" -> {
                            val item = doc["item"] as? Map<*, *> ?: continue
                            if (HarnessCore.mapStr(item, "type") == "function_call") {
                                val itemId = HarnessCore.mapStr(item, "id")
                                val cid = HarnessCore.mapStr(item, "call_id", itemId.ifBlank { "call_${callIdByItemId.size}" })
                                val name = HarnessCore.mapStr(item, "name")
                                val args = HarnessCore.mapStr(item, "arguments")
                                val prev = callIdByItemId[itemId]
                                if (prev == null) {
                                    callIdByItemId[itemId.ifBlank { cid }] = Triple(cid, name, StringBuilder(args))
                                } else if (args.isNotBlank() && prev.third.isEmpty()) {
                                    prev.third.append(args)
                                }
                            }
                        }
                        "response.completed" -> {
                            sawCompleted = true
                            val respObj = doc["response"] as? Map<*, *> ?: continue
                            parseFinalResponseDoc(respObj)
                        }
                        "response.failed", "error" -> {
                            val errObj = (doc["response"] as? Map<*, *>)?.get("error") ?: doc["error"]
                            streamErr = (errObj as? Map<*, *>)?.let { HarnessCore.mapStr(it, "message") }
                                .orEmpty()
                                .ifBlank { HarnessCore.mapStr(doc, "message") }
                                .ifBlank { "Responses stream error" }
                        }
                    }
                }
            }
            if (!sawSse && rawNonSse.isNotEmpty()) {
                val doc = JsonCodec.parseOrNull(rawNonSse.toString().trim()) as? Map<*, *>
                if (doc != null) parseFinalResponseDoc(doc)
            }
            var hadBadRespTool = false
            if (callIdByItemId.isNotEmpty() && tcs.isEmpty()) {
                for ((cid, name, argsSb) in callIdByItemId.values) {
                    val rawArgs = argsSb.toString().ifBlank { "{}" }
                    if (name.isBlank() || JsonCodec.parseOrNull(rawArgs) !is Map<*, *>) {
                        hadBadRespTool = true
                    } else {
                        tcs.add(ToolCallPart(cid, name, rawArgs))
                    }
                }
            }
            if (hadBadRespTool) {
                tcs.clear()
                if (streamErr.isBlank()) streamErr = "Responses tool call arguments truncated mid-stream"
            }
            if (stalledByWatchdog.get() && streamErr.isBlank()) {
                streamErr = if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            }
            if (sawSse && !sawCompleted && streamErr.isBlank()) {
                streamErr = "Responses stream ended prematurely before response.completed"
            }
            val now = System.currentTimeMillis()
            val ttft = if (firstTokAt > 0L) (firstTokAt - t0).coerceAtLeast(1L) else (now - t0).coerceAtLeast(1L)
            val elapsed = (now - t0).coerceAtLeast(1L)
            val genMs = if (sawSse && streamChunkCount > 1 && firstTokAt > 0L) (now - firstTokAt).coerceAtLeast(1L) else elapsed
            LlmTurnResponse(
                outSb.toString(),
                reasonSb.toString(),
                tcs,
                error = streamErr,
                usage = LlmUsage(pt, ct, cached, pt + ct, ttft, elapsed, genMs, contextPromptTokens = pt, usageReported = (pt > 0 || ct > 0))
            )
        } catch (e: Exception) {
            val errMsg = if (stalledByWatchdog.get()) {
                if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            } else e.message ?: e.javaClass.simpleName
            LlmTurnResponse(outSb.toString(), reasonSb.toString(), emptyList(), errMsg)
        } finally {
            streamFinished.set(true)
            activeStreamRef.getAndSet(null)?.let { st ->
                activeStreams.remove(cKey, st)
                runCatching { st.close() }
            }
            if (conn != null) activeConns.remove(cKey, conn)
            runCatching { conn?.disconnect() }
        }
    }

    private fun toAnthropicBlocks(content: Any?): List<Map<String, Any?>> = when (content) {
        is List<*> -> content.mapNotNull { it as? Map<String, Any?> }
        is String -> if (content.isNotBlank()) listOf(mapOf("type" to "text", "text" to content)) else emptyList()
        else -> emptyList()
    }

    private fun streamAnthropic(
        baseUrl: String,
        apiKey: String,
        modelId: String,
        messages: List<Map<String, Any?>>,
        tools: List<Map<String, Any?>>,
        maxTokens: Int,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        cancelKey: String = "default"
    ): LlmTurnResponse {
        val t0 = System.currentTimeMillis()
        var firstTokAt = 0L
        val url = ByokStore.normBase(baseUrl) + "/messages"
        val sysMsgs = messages.filter { it["role"] == "system" }.joinToString("\n\n") { ModelCap.extractPlainTextContent(it["content"]) }
        val nonSys = ArrayList<Map<String, Any?>>()
        for (m in messages) {
            val rawRole = m["role"]?.toString().orEmpty()
            if (rawRole == "system") continue
            val role: String
            val blocks = ArrayList<Map<String, Any?>>()
            if (rawRole == "tool") {
                role = "user"
                blocks.add(mapOf(
                    "type" to "tool_result",
                    "tool_use_id" to HarnessCore.mapStr(m, "tool_call_id", "call_0"),
                    "content" to ModelCap.extractPlainTextContent(m["content"])
                ))
            } else if (rawRole == "assistant") {
                role = "assistant"
                blocks.addAll(toAnthropicBlocks(ModelCap.toAnthropicContent(m["content"])))
                val tcs = m["tool_calls"] as? List<*>
                if (!tcs.isNullOrEmpty()) {
                    for (rawTc in tcs) {
                        val tm = rawTc as? Map<*, *> ?: continue
                        val fn = tm["function"] as? Map<*, *> ?: continue
                        val parsedInput = JsonCodec.parseMap(HarnessCore.mapStr(fn, "arguments", "{}"))
                        blocks.add(mapOf(
                            "type" to "tool_use",
                            "id" to HarnessCore.mapStr(tm, "id", "call_0"),
                            "name" to HarnessCore.mapStr(fn, "name"),
                            "input" to parsedInput
                        ))
                    }
                }
            } else {
                role = "user"
                blocks.addAll(toAnthropicBlocks(ModelCap.toAnthropicContent(m["content"])))
            }
            if (blocks.isEmpty()) continue
            val prev = nonSys.lastOrNull()
            if (prev != null && prev["role"] == role) {
                val merged = ArrayList<Map<String, Any?>>()
                merged.addAll(toAnthropicBlocks(prev["content"]))
                merged.addAll(blocks)
                nonSys[nonSys.lastIndex] = mapOf("role" to role, "content" to merged)
            } else {
                nonSys.add(mapOf("role" to role, "content" to blocks))
            }
        }
        val anthTools = tools.mapNotNull { t ->
            val fn = t["function"] as? Map<*, *> ?: return@mapNotNull null
            mapOf("name" to fn["name"], "description" to fn["description"], "input_schema" to fn["parameters"])
        }
        val payload = LinkedHashMap<String, Any?>()
        payload["model"] = modelId
        payload["max_tokens"] = if (maxTokens > 0) maxTokens else 4096
        payload["stream"] = true
        if (sysMsgs.isNotBlank()) payload["system"] = sysMsgs
        payload["messages"] = nonSys
        if (anthTools.isNotEmpty()) payload["tools"] = anthTools

        var conn: HttpURLConnection? = null
        val activeStreamRef = AtomicReference<java.io.Closeable?>(null)
        val contentSb = StringBuilder()
        val reasonSb = StringBuilder()
        val tcs = ArrayList<ToolCallPart>()
        val toolBlocks = LinkedHashMap<Int, Triple<String, String, StringBuilder>>()
        val lastDataAt = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val sawAnyToken = java.util.concurrent.atomic.AtomicBoolean(false)
        val streamFinished = java.util.concurrent.atomic.AtomicBoolean(false)
        val stalledByWatchdog = java.util.concurrent.atomic.AtomicBoolean(false)
        val cKey = cancelKey.ifBlank { "default" }
        return try {
            val safeUrl = HarnessCore.safeUrlWithPolicy(
                raw = url,
                allowLoopbackPort = -1,
                allowPrivateLan = PhoneHttp.allowLanCleartextModels,
                requireHttpsForPublic = true
            ) ?: return LlmTurnResponse("", "", emptyList(), "Blocked insecure or invalid Messages endpoint URL.")
            conn = PhoneHttp.openConnection(safeUrl)
            val activeConn = conn
            activeConn.instanceFollowRedirects = false
            activeConns[cKey] = activeConn
            if (manuallyCancelledKeys.contains(cKey)) {
                runCatching { activeConn.disconnect() }
                return LlmTurnResponse("", "", emptyList(), "Cancelled")
            }
            activeConn.requestMethod = "POST"
            activeConn.connectTimeout = 25_000
            activeConn.readTimeout = 95_000
            activeConn.doOutput = true
            activeConn.setRequestProperty("Content-Type", "application/json")
            activeConn.setRequestProperty("Accept", "text/event-stream, application/json")
            activeConn.setRequestProperty("x-api-key", apiKey.trim())
            activeConn.setRequestProperty("anthropic-version", "2023-06-01")
            lastDataAt.set(System.currentTimeMillis())
            Thread {
                while (!streamFinished.get()) {
                    try { Thread.sleep(2_000L) } catch (_: InterruptedException) { break }
                    if (streamFinished.get()) break
                    val idleMs = System.currentTimeMillis() - lastDataAt.get()
                    val limitMs = if (sawAnyToken.get()) 45_000L else 90_000L
                    if (idleMs >= limitMs) {
                        stalledByWatchdog.set(true)
                        runCatching { activeStreamRef.get()?.close() }
                        runCatching { activeConn.disconnect() }
                        break
                    }
                }
            }.apply { name = "dra-messages-watchdog"; isDaemon = true; start() }
            activeConn.outputStream.use { it.write(JsonCodec.write(payload).toByteArray(Charsets.UTF_8)) }
            val code = activeConn.responseCode
            val stream = if (code in 200..299) activeConn.inputStream else activeConn.errorStream
            if (stream != null) {
                activeStreamRef.set(stream)
                activeStreams[cKey] = stream
            }
            if (code !in 200..299) {
                val errBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText().take(400) }.orEmpty()
                return LlmTurnResponse("", "", emptyList(), "HTTP $code: $errBody")
            }
            if (stream == null) return LlmTurnResponse("", "", emptyList(), "Empty HTTP response stream (HTTP $code)")
            var sawSse = false
            var sawMessageStop = false
            var streamErr = ""
            var pt = 0
            var ct = 0
            var cached = 0
            var streamChunkCount = 0
            val rawNonSse = StringBuilder()
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { br ->
                var line: String?
                while (br.readLine().also { line = it } != null) {
                    val l = line!!.trim()
                    if (!l.startsWith("data:")) {
                        if (!sawSse && !l.startsWith("event:") && l.isNotEmpty() && rawNonSse.length < 262_144) rawNonSse.append(l).append('\n')
                        continue
                    }
                    sawSse = true
                    val data = l.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val doc = JsonCodec.parseOrNull(data) as? Map<*, *> ?: continue
                    lastDataAt.set(System.currentTimeMillis())
                    when (HarnessCore.mapStr(doc, "type").lowercase()) {
                        "message_start" -> {
                            val u = (doc["message"] as? Map<*, *>)?.get("usage") as? Map<*, *>
                            if (u != null) {
                                pt = HarnessCore.mapInt(u, "input_tokens", pt)
                                cached = HarnessCore.mapInt(u, "cache_read_input_tokens", cached)
                            }
                        }
                        "content_block_start" -> {
                            val idx = HarnessCore.mapInt(doc, "index", toolBlocks.size)
                            val blk = doc["content_block"] as? Map<*, *> ?: continue
                            when (HarnessCore.mapStr(blk, "type").lowercase()) {
                                "tool_use" -> {
                                    val id = HarnessCore.mapStr(blk, "id", "call_$idx")
                                    val name = HarnessCore.mapStr(blk, "name")
                                    toolBlocks[idx] = Triple(id, name, StringBuilder())
                                }
                                "text" -> {
                                    val t = HarnessCore.mapStr(blk, "text")
                                    if (t.isNotEmpty()) {
                                        if (firstTokAt == 0L) firstTokAt = System.currentTimeMillis()
                                        sawAnyToken.set(true)
                                        contentSb.append(t)
                                        onTextDelta(t)
                                    }
                                }
                                "thinking" -> {
                                    val t = HarnessCore.mapStr(blk, "thinking")
                                    if (t.isNotEmpty()) {
                                        if (firstTokAt == 0L) firstTokAt = System.currentTimeMillis()
                                        sawAnyToken.set(true)
                                        reasonSb.append(t)
                                        onReasoningDelta(t)
                                    }
                                }
                            }
                        }
                        "content_block_delta" -> {
                            val idx = HarnessCore.mapInt(doc, "index", 0)
                            val delta = doc["delta"] as? Map<*, *> ?: continue
                            when (HarnessCore.mapStr(delta, "type").lowercase()) {
                                "text_delta" -> {
                                    val t = HarnessCore.mapStr(delta, "text")
                                    if (t.isNotEmpty()) {
                                        val nowTok = System.currentTimeMillis()
                                        if (firstTokAt == 0L) firstTokAt = nowTok
                                        streamChunkCount++
                                        sawAnyToken.set(true)
                                        contentSb.append(t)
                                        onTextDelta(t)
                                    }
                                }
                                "thinking_delta" -> {
                                    val t = HarnessCore.mapStr(delta, "thinking")
                                    if (t.isNotEmpty()) {
                                        val nowTok = System.currentTimeMillis()
                                        if (firstTokAt == 0L) firstTokAt = nowTok
                                        streamChunkCount++
                                        sawAnyToken.set(true)
                                        reasonSb.append(t)
                                        onReasoningDelta(t)
                                    }
                                }
                                "input_json_delta" -> {
                                    val part = HarnessCore.mapStr(delta, "partial_json")
                                    if (part.isNotEmpty()) {
                                        sawAnyToken.set(true)
                                        toolBlocks[idx]?.third?.append(part)
                                    }
                                }
                            }
                        }
                        "message_delta" -> {
                            val u = doc["usage"] as? Map<*, *>
                            if (u != null) ct = HarnessCore.mapInt(u, "output_tokens", ct)
                        }
                        "message_stop" -> {
                            sawMessageStop = true
                        }
                        "error" -> {
                            val errObj = doc["error"] as? Map<*, *>
                            streamErr = HarnessCore.mapStr(errObj, "message", "Messages stream error")
                        }
                    }
                }
            }
            if (!sawSse && rawNonSse.isNotEmpty()) {
                val doc = JsonCodec.parseOrNull(rawNonSse.toString().trim()) as? Map<*, *>
                if (doc != null) {
                    val blocks = doc["content"] as? List<*> ?: emptyList<Any>()
                    for (b in blocks) {
                        val bm = b as? Map<*, *> ?: continue
                        when (HarnessCore.mapStr(bm, "type")) {
                            "thinking" -> {
                                val t = HarnessCore.mapStr(bm, "thinking")
                                reasonSb.append(t); onReasoningDelta(t)
                            }
                            "text" -> {
                                val t = HarnessCore.mapStr(bm, "text")
                                contentSb.append(t); onTextDelta(t)
                            }
                            "tool_use" -> tcs.add(ToolCallPart(
                                id = HarnessCore.mapStr(bm, "id", "call_${tcs.size}"),
                                name = HarnessCore.mapStr(bm, "name"),
                                argumentsJson = JsonCodec.write(bm["input"] ?: emptyMap<String, Any>())
                            ))
                        }
                    }
                    val u = doc["usage"] as? Map<*, *>
                    pt = HarnessCore.mapInt(u, "input_tokens", pt)
                    ct = HarnessCore.mapInt(u, "output_tokens", ct)
                    cached = HarnessCore.mapInt(u, "cache_read_input_tokens", cached)
                } else if (streamErr.isBlank()) {
                    streamErr = "Invalid non-SSE Messages JSON response"
                }
            }
            var hadBadAnthTool = false
            if (toolBlocks.isNotEmpty() && tcs.isEmpty()) {
                for ((id, name, argsSb) in toolBlocks.values) {
                    val rawArgs = argsSb.toString().ifBlank { "{}" }
                    if (name.isBlank() || JsonCodec.parseOrNull(rawArgs) !is Map<*, *>) {
                        hadBadAnthTool = true
                    } else {
                        tcs.add(ToolCallPart(id, name, rawArgs))
                    }
                }
            }
            if (hadBadAnthTool) {
                tcs.clear()
                if (streamErr.isBlank()) streamErr = "Messages tool call arguments truncated mid-stream"
            }
            if (stalledByWatchdog.get() && streamErr.isBlank()) {
                streamErr = if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            }
            if (sawSse && !sawMessageStop && streamErr.isBlank()) {
                streamErr = "Messages stream ended prematurely before message_stop"
            }
            val now = System.currentTimeMillis()
            val ttft = if (firstTokAt > 0L) (firstTokAt - t0).coerceAtLeast(1L) else (now - t0).coerceAtLeast(1L)
            val elapsed = (now - t0).coerceAtLeast(1L)
            val genMs = if (sawSse && streamChunkCount > 1 && firstTokAt > 0L) (now - firstTokAt).coerceAtLeast(1L) else elapsed
            LlmTurnResponse(
                contentSb.toString(),
                reasonSb.toString(),
                tcs,
                error = streamErr,
                usage = LlmUsage(pt, ct, cached, pt + ct, ttft, elapsed, genMs, contextPromptTokens = pt, usageReported = (pt > 0 || ct > 0))
            )
        } catch (e: Exception) {
            val errMsg = if (stalledByWatchdog.get()) {
                if (sawAnyToken.get()) "Stream stalled (no data for 45s)" else "Stream stalled (no first token for 90s)"
            } else e.message ?: e.javaClass.simpleName
            LlmTurnResponse(contentSb.toString(), reasonSb.toString(), emptyList(), errMsg)
        } finally {
            streamFinished.set(true)
            activeStreamRef.getAndSet(null)?.let { st ->
                activeStreams.remove(cKey, st)
                runCatching { st.close() }
            }
            if (conn != null) activeConns.remove(cKey, conn)
            runCatching { conn?.disconnect() }
        }
    }
}
