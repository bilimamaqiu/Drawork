package com.dra.app.harness

import com.dra.app.DraApp
import com.dra.app.vm.DruleMcpTurnCollector
import com.dra.app.vm.askUserQuestionRequestSync
import com.dra.app.vm.executeDruleAction
import com.dra.app.vm.recordDruleTurnToolStep
import com.dra.app.vm.formatAllQuotasSummary
import com.dra.app.vm.refreshDrule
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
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
    private val inFlightToolCalls = java.util.concurrent.atomic.AtomicInteger(0)
    @Volatile private var lastToolActivityAtMs: Long = 0L

    /** True while any MCP `tools/call` is actively executing (prevents CLI WarmPool premature Timeout!). */
    fun hasActiveToolCall(): Boolean = inFlightToolCalls.get() > 0

    fun lastToolActivityMs(): Long = lastToolActivityAtMs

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

    /** Synchronizes MCP config entries into Codex, Antigravity, DSH (when plugin present), and the `drawork-ctl` CLI shim. */
    fun syncConfigsForBackend(linux: LinuxContainerEngine, id: OfficialBackendId, url: String, token: String) {
        if (url.isBlank() || token.isBlank() || !linux.isRootfsReady()) return
        syncDraworkCtlShim(linux, url, token)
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
                            tool_timeout_sec = 120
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
                        "timeoutSeconds" to 120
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

    /**
     * Installs an executable 0755 POSIX `sh` shim at `usr/local/bin/drawork-ctl` inside `linux.rootfsDir`
     * so CLI agents can call the lightweight one-shot `/ctl` endpoint using `$DRAWORK_MCP_TOKEN`
     * without embedding the raw bearer token on disk.
     */
    fun syncDraworkCtlShim(linux: LinuxContainerEngine, url: String, token: String) {
        if (url.isBlank() || token.isBlank() || !linux.isRootfsReady()) return
        val cleanBase = url.trim().trimEnd('/').removeSuffix("/mcp").trimEnd('/')
        if (!cleanBase.startsWith("http://127.0.0.1:") && !cleanBase.startsWith("http://localhost:")) return
        if (cleanBase.contains('\'') || cleanBase.contains('\n') || cleanBase.contains('\r')) return
        val ctlUrl = "$cleanBase/ctl"
        val script = buildString {
            appendLine("#!/bin/sh")
            appendLine("set -eu")
            appendLine("CTL_URL='$ctlUrl'")
            appendLine("TOK=\"\${DRAWORK_MCP_TOKEN:-}\"")
            appendLine("if [ -z \"\$TOK\" ]; then")
            appendLine("  echo '{\"ok\":false,\"error\":\"DRAWORK_MCP_TOKEN not set\"}' >&2")
            appendLine("  exit 1")
            appendLine("fi")
            appendLine("CMD=\"\${1:-list}\"")
            appendLine("shift 2>/dev/null || true")
            appendLine("if [ \"\$CMD\" = \"list\" ]; then")
            appendLine("  PAYLOAD='{\"action\":\"list\"}'")
            appendLine("elif [ \"\$CMD\" = \"call\" ]; then")
            appendLine("  TOOL=\"\${1:-}\"")
            appendLine("  ARGS=\"\${2:-{}}\"")
            appendLine("  if [ -z \"\$TOOL\" ]; then")
            appendLine("    echo '{\"ok\":false,\"error\":\"Usage: drawork-ctl call <tool> [json]\"}' >&2")
            appendLine("    exit 2")
            appendLine("  fi")
            appendLine("  if command -v python3 >/dev/null 2>&1; then")
            appendLine("    PAYLOAD=\$(python3 -c 'import json,sys; print(json.dumps({\"tool\":sys.argv[1],\"arguments\":json.loads(sys.argv[2]),\"session\":sys.argv[3]}))' \"\$TOOL\" \"\$ARGS\" \"\${DRAWORK_SESSION_ID:-}\")")
            appendLine("  else")
            appendLine("    ESC_TOOL=\$(printf '%s' \"\$TOOL\" | sed 's/\\\\/\\\\\\\\/g; s/\"/\\\\\"/g')")
            appendLine("    ESC_SID=\$(printf '%s' \"\${DRAWORK_SESSION_ID:-}\" | sed 's/\\\\/\\\\\\\\/g; s/\"/\\\\\"/g')")
            appendLine("    PAYLOAD=\"{\\\"tool\\\":\\\"\$ESC_TOOL\\\",\\\"arguments\\\":\$ARGS,\\\"session\\\":\\\"\$ESC_SID\\\"}\"")
            appendLine("  fi")
            appendLine("else")
            appendLine("  echo '{\"ok\":false,\"error\":\"Usage: drawork-ctl list | call <tool> [json]\"}' >&2")
            appendLine("  exit 2")
            appendLine("fi")
            appendLine("if command -v curl >/dev/null 2>&1; then")
            appendLine("  exec curl -sS --max-time 300 -X POST -H \"Authorization: Bearer \$TOK\" -H \"Content-Type: application/json\" --data-binary \"\$PAYLOAD\" \"\$CTL_URL\"")
            appendLine("elif command -v python3 >/dev/null 2>&1; then")
            appendLine("  exec python3 -c 'import os,sys,urllib.request,urllib.error; req=urllib.request.Request(sys.argv[1], data=sys.argv[2].encode(\"utf-8\"), headers={\"Authorization\":\"Bearer \"+os.environ[\"DRAWORK_MCP_TOKEN\"],\"Content-Type\":\"application/json\"}, method=\"POST\"); exec(\"try:\\n r=urllib.request.urlopen(req, timeout=300)\\n sys.stdout.write(r.read().decode(\\\"utf-8\\\",\\\"replace\\\"))\\nexcept urllib.error.HTTPError as e:\\n sys.stdout.write(e.read().decode(\\\"utf-8\\\",\\\"replace\\\"))\\n sys.exit(1)\")' \"\$CTL_URL\" \"\$PAYLOAD\"")
            appendLine("else")
            appendLine("  echo '{\"ok\":false,\"error\":\"Neither curl nor python3 available\"}' >&2")
            appendLine("  exit 127")
            appendLine("fi")
        }
        runCatching {
            synchronized(configWriteLock) {
                val shim = File(linux.rootfsDir, "usr/local/bin/drawork-ctl")
                shim.parentFile?.mkdirs()
                val existing = if (shim.isFile) runCatching { shim.readText(Charsets.UTF_8) }.getOrNull() else null
                if (existing != script) {
                    writeTextAtomic(shim, script)
                }
                runCatching {
                    java.nio.file.Files.setPosixFilePermissions(
                        shim.toPath(),
                        java.nio.file.attribute.PosixFilePermissions.fromString("rwxr-xr-x")
                    )
                }.onFailure {
                    shim.setReadable(true, false)
                    shim.setExecutable(true, false)
                    shim.setWritable(false, false)
                    shim.setWritable(true, true)
                }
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
                if (path != "/mcp" && path != "/ctl") {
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
                if (path == "/ctl") {
                    handleCtlRequest(s, inp, out, method, headers)
                    return
                }
                when (method) {
                    "GET" -> {
                        // Streamable HTTP SSE keep-alive endpoint so clients opening GET /mcp don't hit 405 or 30s drops.
                        s.soTimeout = 0
                        val header = "HTTP/1.1 200 OK\r\n" +
                            "Content-Type: text/event-stream; charset=utf-8\r\n" +
                            "Cache-Control: no-cache\r\n" +
                            "Connection: keep-alive\r\n" +
                            "X-Accel-Buffering: no\r\n\r\n"
                        out.write(header.toByteArray(Charsets.ISO_8859_1))
                        out.write(": drawork-mcp-ready\n\n".toByteArray(Charsets.UTF_8))
                        out.flush()
                        var ticks = 0
                        while (running.get() && !s.isClosed && ticks < 24) {
                            Thread.sleep(15_000L)
                            out.write(": ping\n\n".toByteArray(Charsets.UTF_8))
                            out.flush()
                            ticks++
                        }
                    }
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
                        // Raise socket timeout during tool execution / interactive approvals so long tools never drop silently at 30s!
                        s.soTimeout = 300_000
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

    private fun handleCtlRequest(
        s: Socket,
        inp: BufferedInputStream,
        out: BufferedOutputStream,
        method: String,
        headers: Map<String, String>
    ) {
        when (method) {
            "GET" -> sendHttp(out, 200, "OK", "application/json", KernelCapabilityRegistry.toCtlManifest())
            "POST" -> {
                val isChunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
                val bodyBytes = if (isChunked) {
                    readChunkedBody(inp, MAX_REQ_BYTES)
                } else {
                    val contentLen = headers["content-length"]?.toIntOrNull() ?: 0
                    if (contentLen < 0 || contentLen > MAX_REQ_BYTES) {
                        sendHttp(out, 413, "Payload Too Large", "application/json", """{"ok":false,"error":"payload_too_large"}""")
                        return
                    }
                    if (contentLen > 0) readExact(inp, contentLen) else ByteArray(0)
                }
                if (bodyBytes == null) {
                    sendHttp(out, 413, "Payload Too Large", "application/json", """{"ok":false,"error":"payload_too_large"}""")
                    return
                }
                s.soTimeout = 300_000
                val doc = JsonCodec.parseOrNull(String(bodyBytes, Charsets.UTF_8)) as? Map<*, *>
                if (doc == null) {
                    sendHttp(out, 400, "Bad Request", "application/json", """{"ok":false,"error":"invalid_json"}""")
                    return
                }
                val action = HarnessCore.mapStr(doc, "action").lowercase()
                val tool = HarnessCore.mapStr(doc, "tool")
                if (action == "list" || (tool.equals("list", ignoreCase = true) && !doc.containsKey("arguments"))) {
                    sendHttp(out, 200, "OK", "application/json", KernelCapabilityRegistry.toCtlManifest())
                    return
                }
                if (tool.isBlank()) {
                    sendHttp(out, 400, "Bad Request", "application/json", """{"ok":false,"error":"missing_tool"}""")
                    return
                }
                val rawArgs = (doc["arguments"] as? Map<*, *>) ?: emptyMap<Any?, Any?>()
                val args = LinkedHashMap<String, Any?>().apply {
                    rawArgs.forEach { (k, v) -> if (k != null) put(k.toString(), v) }
                }
                val sessionHdr = HarnessCore.mapStr(doc, "session").ifBlank { headers["x-drawork-session"].orEmpty() }.ifBlank { null }
                inFlightToolCalls.incrementAndGet()
                lastToolActivityAtMs = System.currentTimeMillis()
                val (isErr, text) = try {
                    executeKernelTool(tool, args, sessionHdr)
                } finally {
                    lastToolActivityAtMs = System.currentTimeMillis()
                    inFlightToolCalls.decrementAndGet()
                }
                val resp = JsonCodec.write(
                    linkedMapOf(
                        "ok" to !isErr,
                        "isError" to isErr,
                        "tool" to tool,
                        "result" to text
                    )
                )
                sendHttp(out, 200, "OK", "application/json", resp)
            }
            else -> sendHttp(out, 405, "Method Not Allowed", "application/json", """{"ok":false,"error":"method_not_allowed"}""")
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
                        "serverInfo" to linkedMapOf("name" to "drawork-kernel", "version" to KernelCapabilityRegistry.VERSION)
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
                inFlightToolCalls.incrementAndGet()
                lastToolActivityAtMs = System.currentTimeMillis()
                val (isErr, text) = try {
                    executeKernelTool(name, args, sessionHeader)
                } finally {
                    lastToolActivityAtMs = System.currentTimeMillis()
                    inFlightToolCalls.decrementAndGet()
                }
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

    internal fun buildToolList(): List<Map<String, Any>> {
        val base = KernelCapabilityRegistry.toMcpToolList(zh = false)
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

    private val DRULE_DELEGATED_TOOLS = setOf(
        "drule_rename_self", "drule_read_notifications", "drule_summarize_notifications",
        "drule_add_watcher", "drule_delete_watcher",
        "drule_add_routine", "drule_toggle_routine", "drule_delete_routine",
        "drule_list_memories", "drule_save_memory", "drule_delete_memory",
        "drule_delegate_to_group",
        "drule_list_docs", "drule_read_doc", "drule_update_doc", "drule_append_journal"
    )
    private val INTERACTIVE_APPROVAL_TOOLS = setOf(
        "phone_use", "memory_delete", "delete_file", "run_python", "run_js",
        "shell", "mcp_call", "drule_add_watcher", "calendar_create"
    )

    private fun refreshDruleOnMain(app: DraApp) {
        runCatching {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                runCatching { app.appState.refreshDrule() }
            }
        }
    }

    private fun executeKernelTool(name: String, args: Map<String, Any?>, sessionHeader: String? = null): Pair<Boolean, String> {
        val app = appRef ?: return true to "Drawork app context unavailable"
        val emergencyActive = EmergencyStopOverlay.emergencyFlag.get()
        if (emergencyActive) {
            return true to "紧急停止已激活，MCP 内核工具 '$name' 已中止。 / Emergency stop is active; MCP kernel tool '$name' halted."
        }
        val tCtx = resolveTurnContext(sessionHeader)
        val tier = tCtx.sandboxMode
        val wsId = tCtx.workspaceId
        val baseSid = tCtx.sessionId.substringBefore(':')
        val isDruleChatSession = baseSid == "drule_chat" || baseSid.startsWith("drule_side_")
        val cap = KernelCapabilityRegistry.find(name)
        val canonicalName = cap?.name ?: name.trim().lowercase()

        if (cap == null) {
            if (name.startsWith("skill__")) {
                if (tier == SandboxMode.READ_ONLY) {
                    return true to "Blocked in READ_ONLY tier: skill tool $name requires Guarded mode."
                }
                val sdk = app.harness.skillSdk ?: return true to "SkillSdkEngine unavailable"
                return app.workspaces.withScope(wsId) {
                    sdk.executeSkillTool(name, args, app.harness.runtimes, if (app.appState.isZh()) "zh" else "en").let { !it.ok to it.body }
                }
            }
            return true to "Unknown kernel tool: $name"
        }

        val druleHandledDirectly = isDruleChatSession && canonicalName in DRULE_DELEGATED_TOOLS
        val (policyAllowed, policyMsg) = KernelDispatcher.evaluatePolicy(
            cap = cap,
            tier = tier,
            isDruleChat = isDruleChatSession,
            druleBridgeAuthorized = tCtx.druleBridgeAuthorized,
            emergencyActive = emergencyActive
        )
        val needsSentinelGate = !policyAllowed && policyMsg.startsWith("SENTINEL_REQUIRED:")
        if (!policyAllowed && !needsSentinelGate && !druleHandledDirectly) {
            return true to policyMsg
        }

        // Preserve non-group notification inbox access privacy invariant.
        if (canonicalName == "drule_read_notifications" && !isDruleChatSession) {
            val session = if (baseSid.isNotBlank()) app.sessions.get(baseSid) else null
            val isGroup = session?.mode == "group"
            val allowedNotif = tCtx.druleBridgeAuthorized || (!isGroup && app.drule.snapshot().config.sourceNotifEnabled)
            if (!allowedNotif) {
                return true to "Blocked: Drule tool '$canonicalName' requires Drule chat (or authorized bridge for non-group notification source)."
            }
        }

        // Run unified SandboxPolicy evaluation (keystore/traversal/script protection) for non-drule_chat calls.
        val wsRoot = runCatching { app.workspaces.dirForWorkspace(wsId) }.getOrNull()
        val actForPolicy = when {
            cap.readOnlySafe -> AccessTier.ACT_FS_READ
            cap.riskClass == RiskClass.IRREVERSIBLE || canonicalName in INTERACTIVE_APPROVAL_TOOLS -> AccessTier.ACT_SYSTEM
            else -> AccessTier.ACT_FS_WRITE
        }
        if (!druleHandledDirectly) {
            val sb = SandboxPolicy.evaluateToolCall(tier, canonicalName, actForPolicy, args, wsRoot)
            SandboxPolicy.audit(
                tCtx.sessionId.ifBlank { "mcp_bridge" },
                "mcp:$canonicalName",
                tier,
                sb.allowed,
                HarnessCore.mapStr(args, "path"),
                if (sb.allowed) "Allowed" else sb.reasonEn
            )
            if (!sb.allowed) return true to sb.reasonEn
        }

        // Sentinel / interactive approval: irreversible actions require approval across ALL tiers;
        // other mutating device/script/calendar tools prompt outside FULL_ACCESS unless drule_chat handles Sentinel v2.
        val mustPromptConnector = canonicalName == "connector_run" && run {
            val targetId = args["id"]?.toString()?.trim().orEmpty().ifBlank { args["connectorId"]?.toString()?.trim().orEmpty() }
            val conn = CustomConnectorEngine.list(app).firstOrNull { it.id == targetId || it.name.equals(targetId, ignoreCase = true) }
            conn != null && CustomConnectorEngine.requiresConfirm(conn.method)
        }
        var connectorConfirmed = false
        val requiresPrompt = !druleHandledDirectly && (
            needsSentinelGate ||
                mustPromptConnector ||
                canonicalName == "calendar_create" ||
                (canonicalName in INTERACTIVE_APPROVAL_TOOLS && tier != SandboxMode.FULL_ACCESS)
            )
        if (requiresPrompt) {
            val cb = tCtx.approvalCb
                ?: return true to "Blocked: $canonicalName requires interactive Sentinel approval (available inside chat turns)."
            val decision = cb.invoke(
                PendingApproval(
                    id = "mcp_${System.currentTimeMillis().toString(36)}",
                    tool = canonicalName,
                    act = if (cap.riskClass == RiskClass.IRREVERSIBLE) "sentinel.irreversible" else actForPolicy,
                    title = "MCP: $canonicalName",
                    detail = JsonCodec.write(args).take(220),
                    paths = emptyList(),
                    riskClass = cap.riskClass
                )
            )
            if (decision == ApprovalOutcome.DENY) {
                return true to "User denied $canonicalName via Sentinel/approval gate."
            }
            if (mustPromptConnector) connectorConfirmed = true
        }

        fun argStr(k: String) = args[k]?.toString()?.trim().orEmpty()
        fun argInt(k: String, d: Int) = (args[k] as? Number)?.toInt() ?: argStr(k).toIntOrNull() ?: d
        fun argLong(k: String, d: Long) = (args[k] as? Number)?.toLong() ?: argStr(k).toLongOrNull() ?: d
        return runCatching {
            val toolOutcome = app.workspaces.withScope(wsId) {
                when (canonicalName) {
                    "read_file" -> app.harness.fs.readFile(args).let { !it.ok to it.body }
                    "write_file" -> app.harness.fs.writeFile(args).let { !it.ok to it.body }
                    "edit_file" -> app.harness.fs.editFile(args).let { !it.ok to it.body }
                    "delete_file" -> app.harness.fs.deleteFile(args).let { !it.ok to it.body }
                    "move_file" -> app.harness.fs.moveFile(args).let { !it.ok to it.body }
                    "list_dir" -> app.harness.fs.listDir(args).let { !it.ok to it.body }
                    "search_text" -> app.harness.fs.searchText(args).let { !it.ok to it.body }
                    "diff" -> app.harness.fs.diffChanges(args).let { !it.ok to it.body }
                    "git_status" -> app.harness.runtimes.runGit("status", args).let { !it.ok to it.body }
                    "git_diff" -> app.harness.runtimes.runGit("diff", args).let { !it.ok to it.body }
                    "git_log" -> app.harness.runtimes.runGit("log", args).let { !it.ok to it.body }
                    "shell" -> app.harness.runtimes.runShell(args).let { !it.ok to it.body }
                    "now" -> {
                        val tz = TimeZone.getDefault()
                        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss EEEE", Locale.US).apply { timeZone = tz }
                        val now = Date()
                        false to "${fmt.format(now)} | TZ=${tz.id} | epoch=${now.time}"
                    }
                    "calc" -> {
                        val expr = argStr("expr").ifEmpty { argStr("expression") }
                        HarnessCore.evalCalc(expr).fold(
                            onSuccess = { v -> false to "$expr = ${if (v % 1.0 == 0.0 && kotlin.math.abs(v) < 1e15) v.toLong() else v}" },
                            onFailure = { e -> true to "Calc error: ${e.message}" }
                        )
                    }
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
                    "get_location" -> {
                        val pc = app.harness.phoneControl ?: return@withScope true to "PhoneControlEngine unavailable"
                        pc.readCurrentLocationImpl().let { !it.ok to it.body }
                    }
                    "phone_use" -> {
                        val actLower = argStr("action").lowercase()
                        if (actLower in setOf("location", "gps")) {
                            val pc = app.harness.phoneControl ?: return@withScope true to "PhoneControlEngine unavailable"
                            pc.readCurrentLocationImpl().let { !it.ok to it.body }
                        } else {
                            val pu = app.harness.phoneUse ?: return@withScope true to "PhoneUseEngine unavailable"
                            pu.executeToolCall(args, sessionId = baseSid).let { !it.ok to it.body }
                        }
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
                    "video_fastlook" -> {
                        val vr = app.harness.net.fastLookVideo(argStr("url"))
                        if (!vr.ok) true to "ERROR: ${vr.error.ifBlank { "fastlook failed" }}"
                        else false to buildString {
                            appendLine("${vr.platform}: ${vr.title}")
                            if (vr.channel.isNotBlank()) appendLine("Channel: ${vr.channel}")
                            if (vr.durationText.isNotBlank()) appendLine("Duration: ${vr.durationText}")
                            appendLine("Views=${vr.views} Likes=${vr.likes} Comments=${vr.comments}")
                            if (vr.verdict.isNotBlank()) appendLine("Verdict: ${vr.verdict}")
                        }.trim()
                    }
                    "read_table" -> app.harness.fs.readTable(args).let { !it.ok to it.body }
                    "export_file" -> app.harness.fs.exportFile(args).let { !it.ok to it.body }
                    "run_python" -> app.harness.runtimes.runPython(args).let { !it.ok to it.body }
                    "run_js" -> app.harness.runtimes.runJs(args).let { !it.ok to it.body }
                    "calendar_list" -> {
                        if (!DruleCalendarReader.hasPermission(app)) {
                            false to "READ_CALENDAR permission is not granted. Enable calendar access in Settings to read upcoming events."
                        } else {
                            val hours = argInt("hoursAhead", 24).coerceIn(1, 336)
                            val events = DruleCalendarReader.upcomingEvents(app, hours)
                            if (events.isEmpty()) {
                                false to "No upcoming calendar events in the next ${hours}h."
                            } else {
                                val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                                val overlap = DruleCalendarReader.detectFirstOverlap(events)
                                false to buildString {
                                    events.forEach { ev ->
                                        appendLine("- ${ev.title} (${fmt.format(Date(ev.startMs))} - ${fmt.format(Date(ev.endMs))})")
                                    }
                                    if (overlap != null) {
                                        appendLine("Overlap detected: '${overlap.first.title}' overlaps '${overlap.second.title}'")
                                    }
                                }.trim()
                            }
                        }
                    }
                    "calendar_create" -> {
                        val title = argStr("title")
                        if (title.isBlank()) return@withScope true to "ERROR: 'title' is required."
                        val startMs = argLong("startMs", 0L)
                        if (startMs <= 0L) return@withScope true to "ERROR: 'startMs' (epoch ms) is required."
                        val endMs = argLong("endMs", startMs + 3600_000L)
                        val res = DruleCalendarWriter.insertEvent(app, title, argStr("description"), startMs, endMs)
                        res.fold(
                            onSuccess = { id -> false to "OK: created calendar event id=$id title=$title" },
                            onFailure = { e -> true to "ERROR: ${e.message}" }
                        )
                    }
                    "space_list" -> {
                        val spaces = app.spaces.list()
                        false to if (spaces.isEmpty()) "No Agent Spaces yet." else spaces.joinToString("\n") { sp ->
                            val openCount = sp.items.count { !it.done }
                            val itemLines = sp.items.take(8).joinToString("\n") { item ->
                                "  - [${if (item.done) "x" else " "}] (${item.id}) ${item.title}"
                            }
                            buildString {
                                append("- [${sp.id}] ${sp.title} (${sp.kind}, open=$openCount/${sp.items.size}): ${sp.subtitle}")
                                if (itemLines.isNotBlank()) append("\n").append(itemLines)
                            }
                        }
                    }
                    "space_create" -> {
                        val title = argStr("title")
                        if (title.isBlank()) return@withScope true to "ERROR: 'title' is required."
                        val items = when (val rawItems = args["items"]) {
                            is List<*> -> rawItems.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }
                            is String -> rawItems.split('\n', ',', '，').map { it.trim() }.filter { it.isNotBlank() }
                            else -> emptyList()
                        }
                        val sp = app.spaces.create(
                            title = title,
                            subtitle = argStr("subtitle"),
                            kind = argStr("kind").ifBlank { "tracker" },
                            badge = argStr("badge").ifBlank { "看板" },
                            itemTitles = items,
                            linkedSessionId = baseSid
                        )
                        false to "OK: created space id=${sp.id} title=${sp.title} items=${sp.items.size}"
                    }
                    "space_toggle_item" -> {
                        val spaceId = argStr("spaceId")
                        val itemId = argStr("itemId")
                        if (spaceId.isBlank() || itemId.isBlank()) return@withScope true to "ERROR: 'spaceId' and 'itemId' are required."
                        val before = app.spaces.list().firstOrNull { it.id == spaceId }?.items?.firstOrNull { it.id == itemId }
                            ?: return@withScope true to "ERROR: Space item not found ($spaceId / $itemId)."
                        val updated = app.spaces.toggleItem(spaceId, itemId)
                        val after = updated.firstOrNull { it.id == spaceId }?.items?.firstOrNull { it.id == itemId }
                        false to "OK: toggled item ${itemId} (${before.title}) -> done=${after?.done}"
                    }
                    "connector_list" -> {
                        val items = CustomConnectorEngine.list(app)
                        false to if (items.isEmpty()) "No custom connectors configured." else items.joinToString("\n") { c ->
                            "- [${c.id}] ${c.name} (${c.method} ${c.baseUrl}${c.pathTemplate}) enabled=${c.enabled} hasToken=${CustomConnectorEngine.hasToken(app, c.id)} lastStatus=${c.lastStatus}"
                        }
                    }
                    "connector_run" -> {
                        val targetId = argStr("id").ifBlank { argStr("connectorId") }
                        if (targetId.isBlank()) return@withScope true to "ERROR: 'id' is required."
                        val params = (args["params"] as? Map<*, *>)?.entries
                            ?.mapNotNull { (k, v) -> if (k != null && v != null) k.toString() to v.toString() else null }
                            ?.toMap().orEmpty()
                        val (ok, msg) = CustomConnectorEngine.execute(app, targetId, params, confirmedByUser = connectorConfirmed)
                        !ok to msg
                    }
                    "drule_check_quotas" -> false to app.appState.formatAllQuotasSummary(app.appState.isZh())
                    "drule_watcher_list" -> {
                        val list = app.drule.snapshot().watchers
                        false to if (list.isEmpty()) "No watchers." else list.joinToString("\n") { "- ${it.id}: ${it.title} (${it.url}) enabled=${it.enabled}" }
                    }
                    "drule_routine_list" -> {
                        val list = app.drule.snapshot().routines
                        false to if (list.isEmpty()) "No custom routines yet." else list.joinToString("\n") { "- id=${it.id} title=${it.title} enabled=${it.enabled} time=${if (it.intervalMinutes > 0) "${it.intervalMinutes}m" else DruleSchedulePlanner.formatHm(it.hour, it.minute)}" }
                    }
                    "drule_side_chat_create" -> {
                        val title = argStr("title").ifBlank { "Side chat" }.take(80)
                        val targetKind = argStr("targetKind").ifBlank { "card" }
                        val targetId = argStr("targetId").ifBlank { "standalone_${System.currentTimeMillis().toString(36)}" }
                        val created = DruleSideChat(
                            id = "sc_${System.currentTimeMillis().toString(36)}",
                            targetKind = targetKind,
                            targetId = targetId,
                            title = title
                        )
                        app.drule.update { cur -> cur.copy(sideChats = (listOf(created) + cur.sideChats).take(40)) }
                        refreshDruleOnMain(app)
                        false to "OK: created side chat id=${created.id} title=${created.title}"
                    }
                    "drule_side_chat_post_summary" -> {
                        val chatId = argStr("chatId").ifBlank { argStr("id") }
                        val sc = app.drule.snapshot().sideChats.firstOrNull { it.id == chatId }
                            ?: return@withScope true to "ERROR: Side chat not found: $chatId"
                        val summary = argStr("summary").ifBlank { sc.messages.lastOrNull { it.role == "drule" }?.text.orEmpty() }
                        if (summary.isBlank()) return@withScope true to "ERROR: Side chat has no assistant summary to post."
                        val zh = app.appState.isZh()
                        val item = DruleFeedItem(
                            id = "df_sc_${System.currentTimeMillis().toString(36)}",
                            source = DruleSourceType.USER_CHAT,
                            leadText = if (zh) "来自支线对话「${sc.title}」的结论：\n\n$summary" else "Summary from side chat \"${sc.title}\":\n\n$summary"
                        )
                        app.drule.update { cur -> cur.copy(feed = cur.feed + item) }
                        refreshDruleOnMain(app)
                        false to "OK: posted summary from side chat ${sc.id} to main feed (${item.id})"
                    }
                    in DRULE_DELEGATED_TOOLS -> {
                        val actCall = DruleActionCall(canonicalName.removePrefix("drule_"), args)
                        // Avoid attributing MCP receipts/cards to the wrong session when multiple turns run concurrently without X-Drawork-Session.
                        val bucket = if (!sessionHeader.isNullOrBlank() || activeSessionOrder.size <= 1) {
                            DruleMcpTurnCollector.get(baseSid)
                        } else null
                        val fcOut = ArrayList<com.dra.app.data.local.TurnFileChange>()
                        val cardOut = ArrayList<DruleCard>()
                        val rcOut = ArrayList<DruleActionReceipt>()
                        val resText = app.appState.executeDruleAction(
                            act = actCall,
                            wsId = bucket?.workspaceId ?: wsId,
                            zh = app.appState.isZh(),
                            fileChangesOut = fcOut,
                            cardsOut = cardOut,
                            receiptsOut = rcOut,
                            invokedFromMcp = true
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
                        // Single source of truth: delegate all remaining ToolsCatalog tools directly to AgentLoop.dispatchTool.
                        if (ToolsCatalog.find(canonicalName) != null) {
                            val mcpCb = object : HarnessCallbacks {
                                override fun currentTier(): String = when (tier) {
                                    SandboxMode.READ_ONLY -> AccessTier.READ_ONLY
                                    SandboxMode.FULL_ACCESS -> AccessTier.FREE
                                    else -> AccessTier.GUARDED
                                }
                                override fun isDesktopPaired(): Boolean = false
                                override fun forwardDesktopTool(toolName: String, args: Map<String, Any?>): ToolOutput =
                                    ToolOutput(false, "desktop unavailable", "Desktop bridge is not paired in MCP context.")
                                override fun requestApproval(req: PendingApproval): ApprovalOutcome =
                                    tCtx.approvalCb?.invoke(req) ?: ApprovalOutcome.DENY
                                override fun askUserQuestion(question: String): String =
                                    askUserQuestionRequest(UserQuestionCodec.fromLegacyString(question, sourceBackend = "mcp")).plainSummary
                                override fun askUserQuestionRequest(req: UserQuestionRequest): UserQuestionResponse =
                                    runCatching { app.appState.askUserQuestionRequestSync(baseSid, req) }
                                        .getOrDefault(UserQuestionResponse(cancelled = true, plainSummary = "Cancelled"))
                                override fun onTodosUpdated(todos: List<SessionTodo>) {}
                                override fun onSubagentUpdated(records: List<SubagentRecord>) {}
                                override fun onProcessStep(step: ProcessStep) {}
                                override fun onStreamDelta(textChunk: String) {}
                                override fun onReasoningDelta(reasonChunk: String) {}
                            }
                            val res = app.harness.dispatchTool(
                                rawName = canonicalName,
                                args = args,
                                endpoint = null,
                                lang = if (app.appState.isZh()) "zh" else "en",
                                cb = mcpCb,
                                sessionId = baseSid,
                                turnId = "mcp_${System.currentTimeMillis()}",
                                disableOverlay = false
                            )
                            !res.ok to res.body
                        } else {
                            true to "Unhandled kernel tool: $canonicalName"
                        }
                    }
                }
            }
            if (isDruleChatSession && canonicalName !in DRULE_DELEGATED_TOOLS) {
                val hintArg = listOf("repo", "url", "query", "path", "title", "id")
                    .firstNotNullOfOrNull { k -> argStr(k).takeIf { it.isNotBlank() } }
                    .orEmpty()
                runCatching {
                    app.appState.recordDruleTurnToolStep(
                        sessionId = baseSid,
                        toolName = canonicalName,
                        detail = hintArg,
                        status = if (toolOutcome.first) "error" else "done"
                    )
                }
            }
            toolOutcome
        }.getOrElse { true to "Tool error ($canonicalName): ${it.message}" }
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
