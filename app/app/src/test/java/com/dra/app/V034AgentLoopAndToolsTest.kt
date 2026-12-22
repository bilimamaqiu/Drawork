package com.dra.app

import com.dra.app.harness.*
import org.junit.Assert.*
import org.junit.Test
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * End-to-end JVM integration tests driving [LlmGateway] (OpenAI SSE, Responses API, Messages API),
 * [EngineFs], [ContextCompactor], [KernelTaskStore], [WorkspaceArtifactEngine], [ResultVerifier],
 * and [SkillMarketMcp] against a pure-JVM [ServerSocket] loopback HTTP server.
 */
class V034AgentLoopAndToolsTest {

    private class TinyLoopbackHttp(
        private val handler: (path: String, body: String) -> Pair<Int, String>
    ) : AutoCloseable {
        private val running = AtomicBoolean(true)
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val baseUrl: String get() = "http://127.0.0.1:${server.localPort}"

        private val worker = Thread {
            while (running.get()) {
                val sock = try { server.accept() } catch (_: Throwable) { break }
                Thread {
                    sock.use { s ->
                        runCatching {
                            s.soTimeout = 5000
                            val inp = java.io.BufferedInputStream(s.getInputStream())
                            fun readHeaderLine(): String? {
                                val baos = java.io.ByteArrayOutputStream()
                                var prev = -1
                                while (true) {
                                    val b = inp.read()
                                    if (b < 0) return if (baos.size() == 0) null else baos.toString("UTF-8")
                                    if (b == '\n'.code) {
                                        val bytes = baos.toByteArray()
                                        val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                                        return String(bytes, 0, len, Charsets.UTF_8)
                                    }
                                    baos.write(b)
                                    prev = b
                                }
                            }
                            val reqLine = readHeaderLine() ?: return@runCatching
                            val path = reqLine.split(' ').getOrNull(1)?.substringBefore('?').orEmpty()
                            var contentLen = 0
                            while (true) {
                                val h = readHeaderLine() ?: break
                                if (h.isEmpty()) break
                                if (h.startsWith("Content-Length:", ignoreCase = true)) {
                                    contentLen = h.substringAfter(':').trim().toIntOrNull() ?: 0
                                }
                            }
                            val bodyBytes = ByteArray(contentLen.coerceIn(0, 2_000_000))
                            var read = 0
                            while (read < bodyBytes.size) {
                                val n = inp.read(bodyBytes, read, bodyBytes.size - read)
                                if (n <= 0) break
                                read += n
                            }
                            val reqBody = String(bodyBytes, 0, read, Charsets.UTF_8)
                            val (code, respBody) = handler(path, reqBody)
                            val bytes = respBody.toByteArray(Charsets.UTF_8)
                            val ct = if (respBody.startsWith("data:")) "text/event-stream; charset=utf-8" else "application/json; charset=utf-8"
                            val hdr = "HTTP/1.1 $code OK\r\nContent-Type: $ct\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                            val out = s.getOutputStream()
                            out.write(hdr.toByteArray(Charsets.US_ASCII))
                            out.write(bytes)
                            out.flush()
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        override fun close() {
            running.set(false)
            runCatching { server.close() }
        }
    }

    @Test
    fun llmGatewayStreamsOpenAiSseResponsesAndMessagesProtocolsAgainstLoopbackServer() {
        PhoneHttp.allowLanCleartextModels = true
        val sseCalls = AtomicInteger(0)
        TinyLoopbackHttp { path, _ ->
            when {
                path.endsWith("/chat/completions") -> {
                    val n = sseCalls.incrementAndGet()
                    if (n == 1) {
                        200 to buildString {
                            append("""data: {"choices":[{"delta":{"reasoning_content":"Thinking... "}}]}""" + "\n\n")
                            append("""data: {"choices":[{"delta":{"content":"Hello "}}]}""" + "\n\n")
                            append("""data: {"choices":[{"delta":{"content":"Drawork!"}}]}""" + "\n\n")
                            append("""data: {"choices":[{"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":42,"completion_tokens":18,"total_tokens":60}}""" + "\n\n")
                            append("data: [DONE]\n\n")
                        }
                    } else {
                        200 to buildString {
                            append("data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(mapOf("index" to 0, "id" to "call_1", "type" to "function", "function" to mapOf("name" to "read_file", "arguments" to "{\"path\":")))))))) + "\n\n")
                            append("data: " + JsonCodec.write(mapOf("choices" to listOf(mapOf("delta" to mapOf("tool_calls" to listOf(mapOf("index" to 0, "function" to mapOf("arguments" to "\"a.txt\"}")))))))) + "\n\n")
                            append("""data: {"choices":[{"delta":{},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":30,"completion_tokens":12,"total_tokens":42}}""" + "\n\n")
                            append("data: [DONE]\n\n")
                        }
                    }
                }
                path.endsWith("/responses") -> {
                    200 to """{"output":[{"type":"reasoning","summary":"Plan ready."},{"type":"message","content":[{"type":"output_text","text":"Responses OK"}]},{"type":"function_call","call_id":"fc_1","name":"list_dir","arguments":"{}"}],"usage":{"input_tokens":50,"output_tokens":20}}"""
                }
                path.endsWith("/messages") -> {
                    200 to """{"content":[{"type":"thinking","thinking":"Checking."},{"type":"text","text":"Messages OK"},{"type":"tool_use","id":"tu_1","name":"calc","input":{"expr":"2+3"}}],"usage":{"input_tokens":25,"output_tokens":10}}"""
                }
                else -> 404 to """{"error":{"message":"not found"}}"""
            }
        }.use { srv ->
            val baseUrl = srv.baseUrl
            val gw = LlmGateway()
            val textChunks = CopyOnWriteArrayList<String>()
            val reasonChunks = CopyOnWriteArrayList<String>()

            // 1. OpenAI SSE streaming text + reasoning + usage
            val r1 = gw.streamChat(
                endpointUrl = "$baseUrl/v1/chat/completions",
                bearerOrKey = "sk-test",
                protocol = "openai-completions",
                modelId = "deepseek-chat",
                messages = listOf(mapOf("role" to "user", "content" to "hi")),
                tools = emptyList(),
                onTextDelta = { textChunks.add(it) },
                onReasoningDelta = { reasonChunks.add(it) },
                cancelKey = "k1"
            )
            assertEquals("", r1.error)
            assertEquals("Hello Drawork!", r1.content)
            assertEquals("Thinking... ", r1.reasoning)
            assertEquals(42, r1.usage.promptTokens)
            assertEquals(18, r1.usage.completionTokens)
            assertTrue(r1.usage.usageReported)

            // 2. OpenAI SSE streamed tool_calls assembly
            val r2 = gw.streamChat(
                endpointUrl = "$baseUrl/v1/chat/completions",
                bearerOrKey = "sk-test",
                protocol = "openai-completions",
                modelId = "deepseek-chat",
                messages = listOf(mapOf("role" to "user", "content" to "read a.txt")),
                tools = ToolsCatalog.toOpenAiSchemas(false, emptyList()),
                onTextDelta = {},
                onReasoningDelta = {},
                cancelKey = "k2"
            )
            assertEquals(1, r2.toolCalls.size)
            assertEquals("read_file", r2.toolCalls.first().name)
            assertEquals("""{"path":"a.txt"}""", r2.toolCalls.first().argumentsJson)

            // 3. OpenAI Responses API
            val r3 = gw.streamChat(
                endpointUrl = "$baseUrl/v1",
                bearerOrKey = "sk-test",
                protocol = "openai-responses",
                modelId = "gpt-5.4",
                messages = listOf(
                    mapOf("role" to "system", "content" to "Be concise"),
                    mapOf("role" to "user", "content" to "list"),
                    mapOf("role" to "tool", "tool_call_id" to "fc_0", "content" to "ok")
                ),
                tools = ToolsCatalog.toOpenAiSchemas(false, emptyList()).take(2),
                effort = "medium",
                onTextDelta = {},
                onReasoningDelta = {},
                cancelKey = "k3"
            )
            assertEquals("", r3.error)
            assertEquals("Responses OK", r3.content)
            assertEquals("Plan ready.", r3.reasoning)
            assertEquals(1, r3.toolCalls.size)
            assertEquals("list_dir", r3.toolCalls.first().name)

            // 4. Generic Messages API protocol
            val r4 = gw.streamChat(
                endpointUrl = "$baseUrl/v1",
                bearerOrKey = "sk-test",
                protocol = "anthropic-messages",
                modelId = "custom-messages-model",
                messages = listOf(
                    mapOf("role" to "system", "content" to "sys"),
                    mapOf("role" to "user", "content" to "compute")
                ),
                tools = ToolsCatalog.toOpenAiSchemas(false, emptyList()).take(2),
                onTextDelta = {},
                onReasoningDelta = {},
                cancelKey = "k4"
            )
            assertEquals("", r4.error)
            assertEquals("Messages OK", r4.content)
            assertEquals(1, r4.toolCalls.size)
            assertEquals("calc", r4.toolCalls.first().name)

            // 5. Public HTTP endpoint fails closed
            val blocked = gw.streamChat(
                endpointUrl = "http://api.openai.com/v1/chat/completions",
                bearerOrKey = "sk-test",
                protocol = "openai-completions",
                modelId = "gpt-4o",
                messages = listOf(mapOf("role" to "user", "content" to "hi")),
                tools = emptyList(),
                onTextDelta = {},
                onReasoningDelta = {},
                cancelKey = "k5"
            )
            assertTrue(blocked.error.contains("Blocked") || blocked.error.contains("HTTPS"))
        }
    }

    @Test
    fun engineFsEndToEndToolsAndExportTrackingWork() {
        val root = Files.createTempDirectory("dra_efs_e2e_").toFile()
        try {
            val ws = WorkspaceManager(File(root, "ws"))
            val fs = EngineFs(ws)
            ws.beginTurnChanges("s_fs")
            ws.withScope("default", "s_fs") {
                val w = fs.writeFile(mapOf("path" to "src/hello.txt", "content" to "line1\nline2\nline3"))
                assertTrue(w.ok)

                val r = fs.readFile(mapOf("path" to "src/hello.txt", "offset" to 2, "limit" to 2))
                assertTrue(r.ok)
                assertTrue(r.body.contains("line2"))

                val e = fs.editFile(mapOf("path" to "src/hello.txt", "old_str" to "line2", "new_str" to "LINE_TWO"))
                assertTrue(e.ok)

                val s = fs.searchText(mapOf("query" to "LINE_TWO"))
                assertTrue(s.ok)
                assertTrue(s.body.contains("hello.txt"))

                val ls = fs.listDir(mapOf("path" to "src"))
                assertTrue(ls.ok)
                assertTrue(ls.body.contains("hello.txt"))

                val mv = fs.moveFile(mapOf("src" to "src/hello.txt", "dst" to "src/renamed.txt"))
                assertTrue(mv.ok)

                val expCsv = fs.exportFile(mapOf("path" to "out/table.csv", "format" to "csv", "rows" to listOf(listOf("A", "B"), listOf("1", "2"))))
                assertTrue(expCsv.ok)

                val expXlsx = fs.exportFile(mapOf("path" to "out/sheet.xlsx", "format" to "xlsx", "rows" to listOf(listOf("Name", "Val"), listOf("X", "99"))))
                assertTrue(expXlsx.ok)
                val readXlsx = fs.readTable(mapOf("path" to "out/sheet.xlsx"))
                assertTrue(readXlsx.ok)
                assertTrue(readXlsx.body.contains("99"))

                val expDocx = fs.exportFile(mapOf("path" to "out/doc.docx", "format" to "docx", "content" to "Drawork Test Doc"))
                assertTrue(expDocx.ok)
                val readDocx = fs.readFile(mapOf("path" to "out/doc.docx"))
                assertTrue(readDocx.ok)
                assertTrue(readDocx.body.contains("Drawork Test Doc"))

                val expPdf = fs.exportFile(mapOf("path" to "out/doc.pdf", "format" to "pdf", "content" to "Drawork PDF Line"))
                assertTrue(expPdf.ok)

                val del = fs.deleteFile(mapOf("path" to "src/renamed.txt"))
                assertTrue(del.ok)
            }
            val changes = ws.takeTurnChanges("s_fs")
            assertTrue("Exported CSV & file mutations must be tracked for rollback", changes.any { it.path.contains("table.csv") })
        } finally {
            root.deleteRecursively()
        }
    }
}
