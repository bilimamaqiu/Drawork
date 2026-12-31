package com.dra.app.harness

import com.dra.app.DraApp
import com.dra.app.vm.DruleMcpTurnCollector
import com.dra.app.vm.addOrUpdateDruleWatcher
import com.dra.app.vm.executeDruleAction
import com.dra.app.vm.formatAllQuotasSummary
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Authenticated loopback Streamable HTTP MCP bridge (`http://127.0.0.1:<ephemeral>/mcp`)
 * exposing Drawork's native Kotlin kernel tools (GitHub connector, BM25 memory graph,
 * Excel/DOCX/PDF parsing & export, web/video breakdown, native Python/Node runtimes,
 * Drule inbox/quotas/watchers/routines, and external MCP pass-through) directly to
 * official CLI backends (OpenAI Codex, DeepSeek DSH, Google Antigravity).
 *
 * Security invariants:
 * - Binds strictly to `127.0.0.1` (never `0.0.0.0`).
 * - Requires a 128-bit random bearer token verified with constant-time `MessageDigest.isEqual`.
 * - Enforces active `SandboxMode` (`READ_ONLY` denies mutating/device/external-write tools fail-closed).
 */
object DraworkKernelMcpServer {
    private const val MAX_REQ_BYTES = 2 * 1024 * 1024
    private const val PROTOCOL_VERSION = "2025-03-26"
    private const val TOML_BEGIN = "# drawork-kernel-mcp-begin"
    private const val TOML_END = "# drawork-kernel-mcp-end"
    private const val YAML_BEGIN = "# drawork-kernel-mcp-begin"
    private const val YAML_END = "# drawork-kernel-mcp-end"

    private val lock = Any()
    private val running = AtomicBoolean(false)
    private val executor = Executors.newCachedThreadPool { r ->
        Thread(r, "dra-kernel-mcp").apply { isDaemon = true }
    }

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var boundPort: Int = 0
    @Volatile private var bearerToken: String = ""
    @Volatile private var appRef: DraApp? = null

    data class TurnContext(
        val sessionId: String,
        val workspaceId: String,
        val sandboxMode: SandboxMode,
        val druleBridgeAuthorized: Boolean = false,
        val approvalCb: ((PendingApproval) -> ApprovalOutcome)? = null
    )

    /** Per-session context map plus fallback default so concurrent group/chat turns never stomp each other. */
    private val configWriteLock = Any()
    private val turnContexts = java.util.concurrent.ConcurrentHashMap<String, TurnContext>()
    private val activeSessionOrder = java.util.concurrent.CopyOnWriteArrayList<String>()
    private val activeWorkspaceId = AtomicReference("default")
    private val activeSandboxMode = AtomicReference(SandboxMode.WORKSPACE_WRITE)
    private val activeApprovalCb = AtomicReference<((PendingApproval) -> ApprovalOutcome)?>(null)

    fun setTurnContext(
        workspaceId: String,
        sandboxMode: SandboxMode,
        approvalCb: ((PendingApproval) -> ApprovalOutcome)? = null,
        sessionId: String = "",
        druleBridgeAuthorized: Boolean = false
    ) {
        if (sessionId.isNotBlank()) {
            turnContexts[sessionId] = TurnContext(sessionId, workspaceId.ifBlank { "default" }, sandboxMode, druleBridgeAuthorized, approvalCb)
            activeSessionOrder.remove(sessionId)
            activeSessionOrder.add(sessionId)
        }
        if (workspaceId.isNotBlank()) activeWorkspaceId.set(workspaceId)
        activeSandboxMode.set(sandboxMode)
        activeApprovalCb.set(approvalCb)
    }

    fun clearTurnContext(sessionId: String) {
        if (sessionId.isNotBlank()) {
            turnContexts.remove(sessionId)
            activeSessionOrder.remove(sessionId)
        }
        val latest = activeSessionOrder.lastOrNull()?.let { turnContexts[it] }
        if (latest != null) {
            activeWorkspaceId.set(latest.workspaceId)
            activeSandboxMode.set(latest.sandboxMode)
            activeApprovalCb.set(latest.approvalCb)
        } else {
            activeApprovalCb.set(null)
        }
    }

    private fun resolveTurnContext(requestedSessionHeader: String? = null): TurnContext {
        if (!requestedSessionHeader.isNullOrBlank()) {
            turnContexts[requestedSessionHeader]?.let { return it }
        }
        activeSessionOrder.lastOrNull()?.let { turnContexts[it] }?.let { return it }
        return TurnContext(
            sessionId = "",
            workspaceId = activeWorkspaceId.get(),
            sandboxMode = activeSandboxMode.get(),
            druleBridgeAuthorized = false,
            approvalCb = activeApprovalCb.get()
        )
    }

    private fun writeTextAtomic(file: File, content: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(content, Charsets.UTF_8)
            tmp.setReadable(false, false); tmp.setReadable(true, true)
            tmp.setWritable(false, false); tmp.setWritable(true, true)
            if (!tmp.renameTo(file)) {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
            file.setReadable(false, false); file.setReadable(true, true)
            file.setWritable(false, false); file.setWritable(true, true)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    fun currentUrl(): String? = if (running.get() && boundPort > 0) "http://127.0.0.1:$boundPort/mcp" else null

    fun currentToken(): String = bearerToken

    /** Starts the loopback MCP server if not running, returning `(url, token)`. */
    fun ensureStarted(app: DraApp): Pair<String, String>? {
        appRef = app
        return runCatching {
            synchronized(lock) {
                val existing = serverSocket
                if (running.get() && existing != null && !existing.isClosed && boundPort > 0 && bearerToken.isNotBlank()) {
                    return@synchronized "http://127.0.0.1:$boundPort/mcp" to bearerToken
                }
                val ss = ServerSocket(0, 24, InetAddress.getByName("127.0.0.1"))
                ss.soTimeout = 0
                val rnd = ByteArray(16)
                SecureRandom().nextBytes(rnd)
                val tok = rnd.joinToString("") { "%02x".format(it) }
                serverSocket = ss
                boundPort = ss.localPort
                bearerToken = tok
                running.set(true)
                executor.submit { acceptLoop(ss) }
                runCatching { android.util.Log.i("DraworkMcp", "started port=$boundPort") }
                "http://127.0.0.1:$boundPort/mcp" to tok
            }
        }.getOrNull()
    }

    fun stop() {
        synchronized(lock) {
            running.set(false)
            runCatching { serverSocket?.close() }
            serverSocket = null
            boundPort = 0
        }
    }

    /** Synchronizes MCP config entries into Codex, Antigravity, and DSH (when plugin present). */
    fun syncConfigsForBackend(linux: LinuxContainerEngine, id: OfficialBackendId, url: String, token: String) {
        if (url.isBlank() || token.isBlank() || !linux.isRootfsReady()) return
        runCatching {
            when (id) {
                OfficialBackendId.CODEX -> {
                    val cfg = File(linux.hostBackendHome(OfficialBackendId.CODEX), ".codex/config.toml")
                    cfg.parentFile?.mkdirs()
                    val existing = if (cfg.isFile) cfg.readText(Charsets.UTF_8) else ""
                    val next = upsertMarkedBlock(
                        existing = existing,
                        begin = TOML_BEGIN,
                        end = TOML_END,
                        block = """
                            $TOML_BEGIN
                            [mcp_servers.drawork]
                            url = "$url"
                            bearer_token_env_var = "DRAWORK_MCP_TOKEN"
                            enabled = true
                            startup_timeout_sec = 15
                            $TOML_END
                        """.trimIndent()
                    )
                    if (next != existing) synchronized(configWriteLock) { writeTextAtomic(cfg, next) }
                    runCatching { android.util.Log.i("DraworkMcp", "synced codex config.toml -> $url") }
                }
                OfficialBackendId.ANTIGRAVITY -> {
                    val cfg = File(linux.hostBackendHome(OfficialBackendId.ANTIGRAVITY), ".gemini/config/mcp_config.json")
                    cfg.parentFile?.mkdirs()
                    val existingRaw = if (cfg.isFile) cfg.readText(Charsets.UTF_8) else ""
                    val existingMap = if (existingRaw.isNotBlank()) {
                        (JsonCodec.parseOrNull(existingRaw) as? Map<*, *>)?.toMutableMap() ?: LinkedHashMap()
                    } else LinkedHashMap<Any?, Any?>()
                    val servers = ((existingMap["mcpServers"] as? Map<*, *>)?.toMutableMap() ?: LinkedHashMap<Any?, Any?>())
                    servers["drawork"] = linkedMapOf(
                        "serverUrl" to url,
                        "headers" to linkedMapOf("Authorization" to "Bearer $token"),
                        "timeoutSeconds" to 60
                    )
                    existingMap["mcpServers"] = servers
                    val nextJson = JsonCodec.write(existingMap)
                    if (nextJson != existingRaw) synchronized(configWriteLock) { writeTextAtomic(cfg, nextJson) }
                }
                OfficialBackendId.DSH -> {
                    // Only inject @deepseek-ai/dsh-mcp-client when actually bundled in rootfs (never break DSH boot!).
                    val root = linux.rootfsDir
                    val hasMcpPlugin = listOf(
                        File(root, "usr/local/lib/drawork_dsh/node_modules/@deepseek-ai/dsh-mcp-client"),
                        File(root, "usr/local/lib/node_modules/@deepseek-ai/dsh/node_modules/@deepseek-ai/dsh-mcp-client"),
                        File(root, "usr/local/lib/node_modules/@deepseek-ai/dsh-mcp-client")
                    ).any { it.isDirectory }
                    if (!hasMcpPlugin) return@runCatching
                    val patchFile = File(linux.hostBackendHome(OfficialBackendId.DSH), ".dsh/profiles/sdk/cordis.patch.yml")
                    if (!patchFile.isFile) return@runCatching
                    synchronized(configWriteLock) {
                        val existing = patchFile.readText(Charsets.UTF_8)
                        val next = upsertMarkedBlock(
                            existing = existing,
                            begin = YAML_BEGIN,
                            end = YAML_END,
                            block = """
                                $YAML_BEGIN
                                - insert:
                                    - id: mcp-drawork-kernel
                                      name: '@deepseek-ai/dsh-mcp-client'
                                      config:
                                        serverName: drawork
                                        transport: streamable-http
                                        url: $url
                                        headers:
                                          Authorization: !!js '`Bearer ${'$'}{process.env.DRAWORK_MCP_TOKEN}`'
                                $YAML_END
                            """.trimIndent()
                        )
                        if (next != existing) writeTextAtomic(patchFile, next)
                    }
                    runCatching { android.util.Log.i("DraworkMcp", "synced dsh cordis.patch.yml -> $url") }
                }
                OfficialBackendId.DRAWORK -> Unit
            }
        }
    }

    internal fun upsertMarkedBlock(existing: String, begin: String, end: String, block: String): String {
        val startIdx = existing.indexOf(begin)
        val endIdx = existing.indexOf(end)
        return if (startIdx >= 0 && endIdx > startIdx) {
            val afterEnd = endIdx + end.length
            val prefix = existing.substring(0, startIdx).trimEnd()
            val suffix = existing.substring(afterEnd).trimStart('\n', '\r')
            buildString {
                if (prefix.isNotEmpty()) append(prefix).append("\n\n")
                append(block).append("\n")
                if (suffix.isNotEmpty()) append("\n").append(suffix)
            }
        } else {
            val trimmed = existing.trimEnd()
            if (trimmed.isEmpty()) "$block\n" else "$trimmed\n\n$block\n"
        }
    }

    internal fun isTokenAuthorized(authHeader: String?, expectedToken: String): Boolean {
        if (expectedToken.isBlank() || authHeader.isNullOrBlank()) return false
        val trimmed = authHeader.trim()
        if (!trimmed.startsWith("Bearer ", ignoreCase = true)) return false
        val supplied = trimmed.substring(7).trim()
        if (supplied.isEmpty()) return false
        return MessageDigest.isEqual(
            supplied.toByteArray(Charsets.UTF_8),
            expectedToken.toByteArray(Charsets.UTF_8)
        )
    }

    private fun acceptLoop(ss: ServerSocket) {
        while (running.get() && !ss.isClosed) {
            val sock = try {
                ss.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: Throwable) {
                break
            }
            executor.submit { handleClient(sock) }
        }
    }

    private fun handleClient(sock: Socket) {
        sock.use { s ->
            runCatching {
                s.soTimeout = 30_000
                val inp = BufferedInputStream(s.getInputStream())
                val out = BufferedOutputStream(s.getOutputStream())
                val reqLine = readAsciiLine(inp) ?: return
                val parts = reqLine.split(' ')
                if (parts.size < 2) {
                    sendHttp(out, 400, "Bad Request", "application/json", """{"error":"bad_request"}""")
                    return
                }
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')
                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val ln = readAsciiLine(inp) ?: break
                    if (ln.isEmpty()) break
                    val idx = ln.indexOf(':')
                    if (idx > 0) headers[ln.substring(0, idx).trim().lowercase()] = ln.substring(idx + 1).trim()
                }
                if (path != "/mcp") {
                    sendHttp(out, 404, "Not Found", "application/json", """{"error":"not_found"}""")
                    return
                }
                val hostHdr = headers["host"].orEmpty().substringBefore(':').lowercase()
                if (hostHdr.isNotBlank() && hostHdr != "127.0.0.1" && hostHdr != "localhost" && hostHdr != "[::1]") {
                    sendHttp(out, 403, "Forbidden", "application/json", """{"error":"bad_host"}""")
                    return
                }
                val originHdr = headers["origin"].orEmpty().lowercase()
                if (originHdr.isNotBlank() && !originHdr.startsWith("http://127.0.0.1") && !originHdr.startsWith("http://localhost")) {
                    sendHttp(out, 403, "Forbidden", "application/json", """{"error":"bad_origin"}""")
                    return
                }
                val authorized = isTokenAuthorized(headers["authorization"], bearerToken)
                runCatching { android.util.Log.i("DraworkMcp", "http $method $path auth=$authorized") }
                if (!authorized) {
                    sendHttp(out, 401, "Unauthorized", "application/json", """{"error":"unauthorized"}""")
                    return
                }
                when (method) {
                    "GET" -> sendHttp(out, 405, "Method Not Allowed", "application/json", """{"error":"use_post"}""")
                    "DELETE" -> sendHttp(out, 204, "No Content", "text/plain", "")
                    "POST" -> {
                        val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                        val bodyBytes = if (isChunked) {
                            readChunkedBody(inp, MAX_REQ_BYTES)
                        } else {
                            val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                            if (contentLen < 0 || contentLen > MAX_REQ_BYTES) {
                                sendHttp(out, 413, "Payload Too Large", "application/json", """{"error":"payload_too_large"}""")
                                return
                            }
                            if (contentLen > 0) readExact(inp, contentLen) else ByteArray(0)
                        }
                        if (bodyBytes == null) {
                            sendHttp(out, 413, "Payload Too Large", "application/json", """{"error":"payload_too_large"}""")
                            return
                        }
                        val bodyText = String(bodyBytes, Charsets.UTF_8)
                        val respJson = handleRpcRequest(bodyText, headers["x-drawork-session"])
                        if (respJson == null) {
                            sendHttp(out, 202, "Accepted", "application/json", "")
                        } else {
                            sendHttp(out, 200, "OK", "application/json", respJson)
                        }
                    }
                    else -> sendHttp(out, 405, "Method Not Allowed", "application/json", """{"error":"method_not_allowed"}""")
                }
            }
        }
    }

    internal fun handleRpcRequest(rawJson: String, sessionHeader: String? = null): String? {
        val doc = JsonCodec.parseOrNull(rawJson) as? Map<*, *>
            ?: return JsonCodec.write(rpcError(null, -32700, "Parse error"))
        val id = doc["id"]
        val method = HarnessCore.mapStr(doc, "method")
        val params = (doc["params"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
        if (method.startsWith("notifications/")) return null
        runCatching { android.util.Log.i("DraworkMcp", "rpc method=$method") }
        return when (method) {
            "initialize" -> JsonCodec.write(
                linkedMapOf(
                    "jsonrpc" to "2.0",
                    "id" to id,
                    "result" to linkedMapOf(
                        "protocolVersion" to PROTOCOL_VERSION,
                        "capabilities" to linkedMapOf("tools" to linkedMapOf("listChanged" to false)),
                        "serverInfo" to linkedMapOf("name" to "drawork-kernel", "version" to "1.3.0")
                    )
                )
            )
            "ping" -> JsonCodec.write(linkedMapOf("jsonrpc" to "2.0", "id" to id, "result" to emptyMap<String, Any>()))
            "resources/list" -> JsonCodec.write(linkedMapOf("jsonrpc" to "2.0", "id" to id, "result" to linkedMapOf("resources" to emptyList<Any>())))
            "resources/templates/list" -> JsonCodec.write(linkedMapOf("jsonrpc" to "2.0", "id" to id, "result" to linkedMapOf("resourceTemplates" to emptyList<Any>())))
            "prompts/list" -> JsonCodec.write(linkedMapOf("jsonrpc" to "2.0", "id" to id, "result" to linkedMapOf("prompts" to emptyList<Any>())))
            "tools/list" -> JsonCodec.write(
                linkedMapOf("jsonrpc" to "2.0", "id" to id, "result" to linkedMapOf("tools" to buildToolList()))
            )
            "tools/call" -> {
                val name = HarnessCore.mapStr(params, "name")
                val rawArgs = (params["arguments"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                val args = LinkedHashMap<String, Any?>().apply {
                    rawArgs.forEach { (k, v) -> if (k != null) put(k.toString(), v) }
                }
                val (isErr, text) = executeKernelTool(name, args, sessionHeader)
                JsonCodec.write(
                    linkedMapOf(
                        "jsonrpc" to "2.0",
                        "id" to id,
                        "result" to linkedMapOf(
                            "content" to listOf(linkedMapOf("type" to "text", "text" to text)),
                            "isError" to isErr
                        )
                    )
                )
            }
            else -> JsonCodec.write(rpcError(id, -32601, "Method not found: $method"))
        }
    }

    private fun rpcError(id: Any?, code: Int, message: String): Map<String, Any?> = linkedMapOf(
        "jsonrpc" to "2.0",
        "id" to id,
        "error" to linkedMapOf("code" to code, "message" to message)
    )

    private fun toolEntry(name: String, desc: String, props: Map<String, Any> = emptyMap(), required: List<String> = emptyList()): Map<String, Any> =
        linkedMapOf(
            "name" to name,
            "description" to desc,
            "inputSchema" to linkedMapOf(
                "type" to "object",
                "properties" to props,
                "required" to required
            )
        )

    internal fun buildToolList(): List<Map<String, Any>> {
        val base = listOf(
        toolEntry("github_repo", "Inspect a GitHub repo (stars, forks, issues, PRs, license, latest push). Works zero-config on public repos.", mapOf("repo" to mapOf("type" to "string"))),
        toolEntry("github_issues", "List real GitHub issues (excluding PRs) for owner/repo.", mapOf("repo" to mapOf("type" to "string"), "state" to mapOf("type" to "string"), "limit" to mapOf("type" to "integer"))),
        toolEntry("github_prs", "List real GitHub pull requests for owner/repo.", mapOf("repo" to mapOf("type" to "string"), "state" to mapOf("type" to "string"), "limit" to mapOf("type" to "integer"))),
        toolEntry("github_releases", "List GitHub releases with asset & download counts.", mapOf("repo" to mapOf("type" to "string"), "limit" to mapOf("type" to "integer"))),
        toolEntry("github_ci", "List recent GitHub Actions workflow runs and conclusions.", mapOf("repo" to mapOf("type" to "string"), "limit" to mapOf("type" to "integer"))),
        toolEntry("github_read_file", "Read a UTF-8 file from a GitHub repository.", mapOf("repo" to mapOf("type" to "string"), "path" to mapOf("type" to "string"), "ref" to mapOf("type" to "string")), listOf("path")),
        toolEntry("github_search", "Search GitHub repositories, issues, or code (code requires optional PAT).", mapOf("query" to mapOf("type" to "string"), "type" to mapOf("type" to "string"), "limit" to mapOf("type" to "integer")), listOf("query")),
        toolEntry("github_notifications", "List unread GitHub notifications (requires optional PAT).", mapOf("limit" to mapOf("type" to "integer"))),
        toolEntry("memory_list", "List Drawork long-term BM25 memories.", mapOf("limit" to mapOf("type" to "integer"))),
        toolEntry("memory_get", "Search/retrieve Drawork long-term BM25 memories.", mapOf("query" to mapOf("type" to "string")), listOf("query")),
        toolEntry("memory_save", "Save a fact/preference to Drawork long-term memory.", mapOf("title" to mapOf("type" to "string"), "content" to mapOf("type" to "string"), "tags" to mapOf("type" to "string")), listOf("content")),
        toolEntry("memory_delete", "Delete a Drawork memory entry by id.", mapOf("id" to mapOf("type" to "string")), listOf("id")),
        toolEntry("score_options", "Structure a weighted multi-option decision matrix.", mapOf("topic" to mapOf("type" to "string"), "options" to mapOf("type" to "string")), listOf("topic")),
        toolEntry("expert_panel", "Run a multi-perspective expert review frame for a topic.", mapOf("topic" to mapOf("type" to "string")), listOf("topic")),
        toolEntry("phone_use", "Operate/inspect Android apps via Drawork Dual Phone-use (guarded by Sentinel/approval).", mapOf("action" to mapOf("type" to "string"), "text" to mapOf("type" to "string"), "target" to mapOf("type" to "string")), listOf("action")),
        toolEntry("browser_control", "Control Drawork's built-in MiniBrowser (navigate/inspect/screenshot).", mapOf("action" to mapOf("type" to "string"), "url" to mapOf("type" to "string")), listOf("action")),
        toolEntry("web_search", "Search the web via Drawork's direct-from-device proxy-aware transport.", mapOf("query" to mapOf("type" to "string"), "max_results" to mapOf("type" to "integer")), listOf("query")),
        toolEntry("web_fetch", "Fetch a webpage/JSON URL cleanly through Drawork's transport.", mapOf("url" to mapOf("type" to "string")), listOf("url")),
        toolEntry("tech_hot", "Fetch trending tech stories from Hacker News & GitHub.", mapOf("source" to mapOf("type" to "string"), "limit" to mapOf("type" to "integer"))),
        toolEntry("video_analyze", "Analyze a video URL (YouTube, Bilibili, Douyin, TikTok) into structured breakdown.", mapOf("url" to mapOf("type" to "string")), listOf("url")),
        toolEntry("read_table", "Read CSV/TSV/XLSX table in active Drawork workspace.", mapOf("path" to mapOf("type" to "string")), listOf("path")),
        toolEntry("export_file", "Export structured CSV/XLSX/DOCX/PDF/MD file into active workspace.", mapOf("path" to mapOf("type" to "string"), "format" to mapOf("type" to "string"), "content" to mapOf("type" to "string")), listOf("path", "content")),
        toolEntry("run_python", "Run code in Drawork's embedded CPython 3.13 JNI runtime.", mapOf("code" to mapOf("type" to "string")), listOf("code")),
        toolEntry("run_js", "Run JavaScript in Drawork's embedded Node.js 26 (Javet V8) runtime.", mapOf("code" to mapOf("type" to "string")), listOf("code")),
        toolEntry("drule_rename_self", "Update Drule assistant name, userCallName, tone (calm/crisp/warm), or customPersona. Persists and returns read-back OK:.", mapOf("name" to mapOf("type" to "string"), "callName" to mapOf("type" to "string"), "tone" to mapOf("type" to "string"), "persona" to mapOf("type" to "string"))),
        toolEntry("drule_read_notifications", "Read recent filtered OS notifications from Drule's local inbox.", mapOf("limit" to mapOf("type" to "integer"), "includeSummarized" to mapOf("type" to "boolean"))),
        toolEntry("drule_summarize_notifications", "Classify captured notifications into a structured notif_summary card.", emptyMap()),
        toolEntry("drule_check_quotas", "Check live quota windows across Codex, DSH, Antigravity & BYOK.", emptyMap()),
        toolEntry("drule_list_watchers", "List configured Drule GitHub/web/price watchers.", emptyMap()),
        toolEntry("drule_add_watcher", "Add a proactive watcher (github://owner/repo/releases|ci|issues|prs or HTTPS URL).", mapOf("title" to mapOf("type" to "string"), "url" to mapOf("type" to "string"), "keyword" to mapOf("type" to "string"), "intervalMinutes" to mapOf("type" to "integer")), listOf("url")),
        toolEntry("drule_delete_watcher", "Delete a Drule watcher by id (Sentinel approval required).", mapOf("id" to mapOf("type" to "string")), listOf("id")),
        toolEntry("drule_list_routines", "List scheduled Drule routines.", emptyMap()),
        toolEntry("drule_add_routine", "Create a recurring or one-shot Drule reminder/routine.", mapOf("title" to mapOf("type" to "string"), "prompt" to mapOf("type" to "string"), "hour" to mapOf("type" to "integer"), "minute" to mapOf("type" to "integer"), "intervalMinutes" to mapOf("type" to "integer"), "oneShot" to mapOf("type" to "boolean"), "triggerAtMs" to mapOf("type" to "integer")), listOf("title")),
        toolEntry("drule_toggle_routine", "Enable or disable a scheduled Drule routine by id.", mapOf("id" to mapOf("type" to "string"), "enabled" to mapOf("type" to "boolean")), listOf("id")),
        toolEntry("drule_delete_routine", "Delete a scheduled Drule routine by id (Sentinel approval required).", mapOf("id" to mapOf("type" to "string")), listOf("id")),
        toolEntry("drule_list_memories", "List Drule local memories (with ids).", emptyMap()),
        toolEntry("drule_save_memory", "Save a Drule goal/preference/fact/profile memory (respects draft review & conflict queue).", mapOf("kind" to mapOf("type" to "string"), "title" to mapOf("type" to "string"), "detail" to mapOf("type" to "string"), "pinned" to mapOf("type" to "boolean"), "tags" to mapOf("type" to "string")), listOf("detail")),
        toolEntry("drule_delete_memory", "Delete a Drule memory item by id (Sentinel approval required).", mapOf("id" to mapOf("type" to "string")), listOf("id")),
        toolEntry("drule_delegate_to_group", "Forward a topic/card to an authorized group chat (Sentinel approval required).", mapOf("title" to mapOf("type" to "string"), "message" to mapOf("type" to "string")), listOf("title", "message")),
        toolEntry("mcp_call", "Call a tool on an external MCP server configured in Drawork.", mapOf("server" to mapOf("type" to "string"), "tool" to mapOf("type" to "string"), "arguments" to mapOf("type" to "object")), listOf("server", "tool"))
    )
        val sdkEntries = appRef?.harness?.skillSdk?.activeToolSchemas().orEmpty().mapNotNull { schema ->
            val fn = schema["function"] as? Map<*, *> ?: return@mapNotNull null
            val fnName = HarnessCore.mapStr(fn, "name")
            if (fnName.isBlank()) return@mapNotNull null
            val fnDesc = HarnessCore.mapStr(fn, "description")
            val params = fn["parameters"] ?: linkedMapOf("type" to "object", "properties" to emptyMap<String, Any>())
            linkedMapOf<String, Any>("name" to fnName, "description" to fnDesc, "inputSchema" to params)
        }
        return base + sdkEntries
    }

    private val DRULE_PRIVACY_OR_MUTATION_TOOLS = setOf(
        "drule_rename_self", "drule_read_notifications", "drule_summarize_notifications",
        "drule_add_watcher", "drule_delete_watcher",
        "drule_add_routine", "drule_toggle_routine", "drule_delete_routine",
        "drule_list_memories", "drule_save_memory", "drule_delete_memory",
        "drule_delegate_to_group"
    )
    private val MUTATING_OR_DEVICE_TOOLS = setOf(
        "memory_save", "memory_delete", "export_file", "run_python", "run_js",
        "drule_rename_self", "drule_summarize_notifications",
        "drule_add_watcher", "drule_delete_watcher",
        "drule_add_routine", "drule_toggle_routine", "drule_delete_routine",
        "drule_save_memory", "drule_delete_memory", "drule_delegate_to_group",
        "mcp_call", "phone_use", "browser_control"
    )
    private val APPROVAL_GATED_TOOLS = setOf("phone_use", "memory_delete")

    private fun executeKernelTool(name: String, args: Map<String, Any?>, sessionHeader: String? = null): Pair<Boolean, String> {
        val app = appRef ?: return true to "Drawork app context unavailable"
        if (EmergencyStopOverlay.emergencyFlag.get()) {
            return true to "Emergency stop is active; MCP kernel tool '$name' halted."
        }
        val tCtx = resolveTurnContext(sessionHeader)
        val tier = tCtx.sandboxMode
        val wsId = tCtx.workspaceId
        val baseSid = tCtx.sessionId.substringBefore(':')
        val isDruleChatSession = baseSid == "drule_chat"
        if (tier == SandboxMode.READ_ONLY && name in MUTATING_OR_DEVICE_TOOLS && !(isDruleChatSession && name in DRULE_PRIVACY_OR_MUTATION_TOOLS)) {
            return true to "Blocked in READ_ONLY access tier. Switch session access tier to Guarded (workspace_write) to run $name."
        }
        // Run unified SandboxPolicy evaluation for MCP-bridged kernel tools too.
        val wsRoot = runCatching { app.workspaces.dirForWorkspace(wsId) }.getOrNull()
        val actForPolicy = when {
            name in APPROVAL_GATED_TOOLS || name == "mcp_call" -> AccessTier.ACT_SYSTEM
            name in MUTATING_OR_DEVICE_TOOLS -> AccessTier.ACT_FS_WRITE
            else -> AccessTier.ACT_FS_READ
        }
        if (!(isDruleChatSession && name in DRULE_PRIVACY_OR_MUTATION_TOOLS)) {
            val sb = SandboxPolicy.evaluateToolCall(tier, name, actForPolicy, args, wsRoot)
            SandboxPolicy.audit(tCtx.sessionId.ifBlank { "mcp_bridge" }, "mcp:$name", tier, sb.allowed, HarnessCore.mapStr(args, "path"), if (sb.allowed) "Allowed" else sb.reasonEn)
            if (!sb.allowed) return true to sb.reasonEn
        }

        // Privacy bridge enforcement: identity/memory/routine/deletion mutations are strictly drule_chat-only.
        if (name in DRULE_PRIVACY_OR_MUTATION_TOOLS) {
            val druleChatOnly = name in setOf(
                "drule_rename_self", "drule_summarize_notifications",
                "drule_add_routine", "drule_toggle_routine", "drule_delete_routine",
                "drule_list_memories", "drule_save_memory", "drule_delete_memory",
                "drule_delete_watcher", "drule_delegate_to_group"
            )
            val session = if (baseSid.isNotBlank()) app.sessions.get(baseSid) else null
            val isGroup = session?.mode == "group"
            val allowedByBridge = isDruleChatSession || (!druleChatOnly && (
                tCtx.druleBridgeAuthorized ||
                    (!isGroup && name == "drule_read_notifications" && app.drule.snapshot().config.sourceNotifEnabled)
                ))
            if (!allowedByBridge) {
                return true to "Blocked: Drule tool '$name' requires Drule chat (or authorized bridge for read/watch tools)."
            }
        }

        // For drule_chat turns, delegate all Drule tools directly into executeDruleAction (single source of truth
        // for Sentinel v2 hard gates, read-back verification, receipts, and undo payloads — no double-prompting).
        val druleHandledDirectly = isDruleChatSession && name in DRULE_PRIVACY_OR_MUTATION_TOOLS
        if (!druleHandledDirectly && (name in APPROVAL_GATED_TOOLS || name in setOf("run_python", "run_js", "mcp_call", "drule_add_watcher")) && tier != SandboxMode.FULL_ACCESS) {
            val cb = tCtx.approvalCb
                ?: return true to "Blocked: $name requires interactive user approval (available inside chat turns or Full Access)."
            val decision = cb.invoke(
                PendingApproval(
                    id = "mcp_${System.currentTimeMillis().toString(36)}",
                    tool = name,
                    act = if (name == "memory_delete") "memory.delete" else "device.control",
                    title = "MCP: $name",
                    detail = JsonCodec.write(args).take(220),
                    paths = emptyList(),
                    riskClass = if (name == "memory_delete") RiskClass.IRREVERSIBLE else RiskClass.MUTATING
                )
            )
            if (decision == ApprovalOutcome.DENY) {
                return true to "User denied $name via Sentinel/approval gate."
            }
        }
        fun argStr(k: String) = args[k]?.toString()?.trim().orEmpty()
        fun argInt(k: String, d: Int) = (args[k] as? Number)?.toInt() ?: argStr(k).toIntOrNull() ?: d
        return runCatching {
            app.workspaces.withScope(wsId) {
                when (name) {
                    "github_repo" -> GitHubConnectorEngine.repoInfo(app, argStr("repo")).let { it.startsWith("ERROR:") to it }
                    "github_issues" -> GitHubConnectorEngine.listIssues(app, argStr("repo"), argStr("state").ifBlank { "open" }, argInt("limit", 10)).let { it.startsWith("ERROR:") to it }
                    "github_prs" -> GitHubConnectorEngine.listPrs(app, argStr("repo"), argStr("state").ifBlank { "open" }, argInt("limit", 10)).let { it.startsWith("ERROR:") to it }
                    "github_releases" -> GitHubConnectorEngine.listReleases(app, argStr("repo"), argInt("limit", 6)).let { it.startsWith("ERROR:") to it }
                    "github_ci" -> GitHubConnectorEngine.listCiRuns(app, argStr("repo"), argInt("limit", 8)).let { it.startsWith("ERROR:") to it }
                    "github_read_file" -> GitHubConnectorEngine.readFile(app, argStr("repo"), argStr("path"), argStr("ref")).let { it.startsWith("ERROR:") to it }
                    "github_search" -> GitHubConnectorEngine.search(app, argStr("query"), argStr("type").ifBlank { "repositories" }, argInt("limit", 8)).let { it.startsWith("ERROR:") to it }
                    "github_notifications" -> GitHubConnectorEngine.notifications(app, argInt("limit", 10)).let { it.startsWith("ERROR:") to it }
                    "memory_list" -> {
                        val list = app.harness.memory.all().take(argInt("limit", 20))
                        false to if (list.isEmpty()) "No saved memories." else list.joinToString("\n") { "- [${it.id}] ${it.title}: ${it.content.take(140)}" }
                    }
                    "memory_get" -> {
                        val hits = app.harness.memory.searchBm25(argStr("query"), argInt("limit", 8), workspaceId = wsId)
                        false to if (hits.isEmpty()) "No matching memories." else hits.joinToString("\n") { (m, _) -> "- ${m.title}: ${m.content.take(220)}" }
                    }
                    "memory_save" -> {
                        val title = argStr("title").ifBlank { argStr("content").take(32) }
                        val tagsList = argStr("tags").split(',', ' ').map { it.trim() }.filter { it.isNotBlank() }
                        val saved = app.harness.memory.saveMemory(title, argStr("content"), tagsList, workspaceId = wsId)
                        false to "Saved memory id=${saved.id} title=${saved.title}"
                    }
                    "memory_delete" -> {
                        val ok = app.harness.memory.deleteMemory(argStr("id"))
                        !ok to if (ok) "Deleted memory ${argStr("id")}" else "Memory not found: ${argStr("id")}"
                    }
                    "score_options" -> false to "Decision matrix initialized for topic: ${argStr("topic")}"
                    "expert_panel" -> false to "Expert review frame prepared for: ${argStr("topic")}"
                    "phone_use" -> {
                        val pu = app.harness.phoneUse ?: return@withScope true to "PhoneUseEngine unavailable"
                        pu.executeToolCall(args, sessionId = "mcp_bridge").let { !it.ok to it.body }
                    }
                    "browser_control" -> {
                        val pc = app.harness.phoneControl ?: return@withScope true to "PhoneControlEngine unavailable"
                        pc.executeBrowserControl(args).let { !it.ok to it.body }
                    }
                    "web_search" -> app.harness.net.webSearch(args).let { !it.ok to it.body }
                    "web_fetch" -> {
                        val url = argStr("url")
                        val r = PhoneHttp.call(url, method = "GET", maxBytes = 256_000L, connectTimeoutMs = 10_000, readTimeoutMs = 15_000, cancelTag = "mcp_fetch")
                        !r.ok to if (r.ok) r.text.take(24_000) else "HTTP ${r.code} ${r.err}"
                    }
                    "tech_hot" -> app.harness.net.techHot(args).let { !it.ok to it.body }
                    "video_analyze" -> app.harness.net.videoAnalyzeTool(args = args, lang = if (app.appState.isZh()) "zh" else "en", cancelTag = "mcp_video").let { !it.ok to it.body }
                    "read_table" -> app.harness.fs.readTable(args).let { !it.ok to it.body }
                    "export_file" -> app.harness.fs.exportFile(args).let { !it.ok to it.body }
                    "run_python" -> app.harness.runtimes.runPython(args).let { !it.ok to it.body }
                    "run_js" -> app.harness.runtimes.runJs(args).let { !it.ok to it.body }
                    "drule_check_quotas" -> false to app.appState.formatAllQuotasSummary(app.appState.isZh())
                    "drule_list_watchers" -> {
                        val list = app.drule.snapshot().watchers
                        false to if (list.isEmpty()) "No watchers." else list.joinToString("\n") { "- ${it.id}: ${it.title} (${it.url}) enabled=${it.enabled}" }
                    }
                    "drule_list_routines" -> {
                        val list = app.drule.snapshot().routines
                        false to if (list.isEmpty()) "No custom routines yet." else list.joinToString("\n") { "- id=${it.id} title=${it.title} enabled=${it.enabled} time=${if (it.intervalMinutes > 0) "${it.intervalMinutes}m" else DruleSchedulePlanner.formatHm(it.hour, it.minute)}" }
                    }
                    in DRULE_PRIVACY_OR_MUTATION_TOOLS -> {
                        val actCall = DruleActionCall(name.removePrefix("drule_"), args)
                        val bucket = DruleMcpTurnCollector.get(baseSid)
                        val fcOut = ArrayList<com.dra.app.data.local.TurnFileChange>()
                        val cardOut = ArrayList<DruleCard>()
                        val rcOut = ArrayList<DruleActionReceipt>()
                        val resText = app.appState.executeDruleAction(
                            act = actCall,
                            wsId = bucket?.workspaceId ?: wsId,
                            zh = app.appState.isZh(),
                            fileChangesOut = fcOut,
                            cardsOut = cardOut,
                            receiptsOut = rcOut
                        )
                        if (bucket != null) {
                            bucket.fileChanges.addAll(fcOut)
                            bucket.cards.addAll(cardOut)
                            bucket.receipts.addAll(rcOut)
                            bucket.executed.add(actCall to resText)
                        }
                        resText.startsWith("ERROR:") to resText
                    }
                    "mcp_call" -> {
                        val srv = argStr("server")
                        val tool = argStr("tool")
                        val subArgs = (args["arguments"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }.orEmpty()
                        app.harness.mcp.callTool(srv, tool, subArgs).let { !it.ok to it.body }
                    }
                    else -> {
                        if (name.startsWith("skill__")) {
                            if (tier == SandboxMode.READ_ONLY) {
                                return@withScope true to "Blocked in READ_ONLY tier: skill tool $name requires Guarded mode."
                            }
                            val sdk = app.harness.skillSdk ?: return@withScope true to "SkillSdkEngine unavailable"
                            sdk.executeSkillTool(name, args, app.harness.runtimes, if (app.appState.isZh()) "zh" else "en").let { !it.ok to it.body }
                        } else {
                            true to "Unknown kernel tool: $name"
                        }
                    }
                }
            }
        }.getOrElse { true to "Tool error ($name): ${it.message}" }
    }

    private fun readAsciiLine(inp: BufferedInputStream): String? {
        val bos = ByteArrayOutputStream(128)
        var any = false
        while (true) {
            val b = inp.read()
            if (b == -1) break
            any = true
            if (b == '\n'.code) break
            if (b != '\r'.code) bos.write(b)
            if (bos.size() > 16_384) break
        }
        return if (!any && bos.size() == 0) null else String(bos.toByteArray(), Charsets.ISO_8859_1)
    }

    private fun readExact(inp: BufferedInputStream, len: Int): ByteArray {
        val buf = ByteArray(len)
        var off = 0
        while (off < len) {
            val n = inp.read(buf, off, len - off)
            if (n <= 0) break
            off += n
        }
        return if (off == len) buf else buf.copyOf(off)
    }

    internal fun readChunkedBody(inp: BufferedInputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        while (true) {
            val sizeLine = readAsciiLine(inp) ?: break
            val chunkSize = sizeLine.substringBefore(';').trim().toIntOrNull(16) ?: return null
            if (chunkSize == 0) {
                // Consume trailing headers/CRLF
                while (true) {
                    val tr = readAsciiLine(inp) ?: break
                    if (tr.isEmpty()) break
                }
                break
            }
            if (chunkSize < 0 || out.size() + chunkSize > maxBytes) return null
            val part = readExact(inp, chunkSize)
            out.write(part)
            readAsciiLine(inp) // consume CRLF after chunk payload
        }
        return out.toByteArray()
    }

    private fun sendHttp(out: BufferedOutputStream, code: Int, reason: String, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val hdr = buildString {
            append("HTTP/1.1 $code $reason\r\n")
            append("Content-Type: $contentType; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Mcp-Session-Id: drawork-kernel-session\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.ISO_8859_1)
        out.write(hdr)
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }
}
