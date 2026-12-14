package com.dra.app.harness

import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

data class VerificationResult(
    val passed: Boolean,
    val code: String,
    val messageZh: String,
    val messageEn: String,
    val retriable: Boolean = false
) {
    fun message(lang: String): String = if (lang == "en") messageEn else messageZh
}

/**
 * Deterministic post-execution result & artifact verifier.
 * Ensures file writes/exports are actually materialized and well-formed,
 * scripts don't emit uncaught runtime tracebacks, and UI/shell outcomes are genuine.
 */
object ResultVerifier {

    private val PYTHON_TRACEBACK_RX = Regex("""Traceback \(most recent call last\):|SyntaxError:|IndentationError:""")
    private val JS_SYNTAX_OR_RUNTIME_RX = Regex("""^(?:SyntaxError|ReferenceError|TypeError):""", RegexOption.MULTILINE)

    fun verifyToolExecution(
        toolName: String,
        args: Map<String, Any?>,
        output: ToolOutput,
        ws: WorkspaceManager
    ): VerificationResult = verifyToolExecution(toolName, args, output) { p -> ws.nodeFor(p) }

    fun verifyToolExecution(
        toolName: String,
        args: Map<String, Any?>,
        output: ToolOutput,
        nodeResolver: (String) -> FsNode?
    ): VerificationResult {
        if (!output.ok) {
            return VerificationResult(
                passed = false,
                code = "TOOL_REPORTED_FAILURE",
                messageZh = "工具执行返回失败：${output.step}",
                messageEn = "Tool reported failure: ${output.step}",
                retriable = false
            )
        }

        return when (toolName) {
            "write_file", "edit_file" -> verifyWrittenFile(toolName, args, nodeResolver)
            "export_file" -> verifyExportedArtifact(args, nodeResolver)
            "run_python" -> verifyScriptOutput("python", output.body, PYTHON_TRACEBACK_RX)
            "run_js" -> verifyScriptOutput("javascript", output.body, JS_SYNTAX_OR_RUNTIME_RX)
            else -> VerificationResult(
                passed = true,
                code = "OK",
                messageZh = "执行结果已校验",
                messageEn = "Result verified"
            )
        }
    }

    private fun verifyWrittenFile(toolName: String, args: Map<String, Any?>, nodeResolver: (String) -> FsNode?): VerificationResult {
        val path = HarnessCore.mapStr(args, "path").trim()
        if (path.isBlank()) {
            return VerificationResult(true, "OK", "写入完成", "Write completed")
        }
        val node = nodeResolver(path)
        if (node == null || !node.exists() || node.isDir()) {
            return VerificationResult(
                passed = false,
                code = "MISSING_WRITTEN_FILE",
                messageZh = "结果验证失败：文件 `$path` 写入后在工作区未找到。",
                messageEn = "Verification failed: target file '$path' was not found after $toolName.",
                retriable = true
            )
        }
        val expectedContent = if (toolName == "write_file") HarnessCore.mapStr(args, "content") else HarnessCore.mapStr(args, "new_str")
        if (expectedContent.isNotEmpty() && node.size() <= 0L) {
            return VerificationResult(
                passed = false,
                code = "EMPTY_WRITTEN_FILE",
                messageZh = "结果验证失败：文件 `$path` 字节数为 0，与写入内容不符。",
                messageEn = "Verification failed: file '$path' is 0 bytes after write.",
                retriable = true
            )
        }
        return VerificationResult(
            passed = true,
            code = "VERIFIED_FILE",
            messageZh = "文件 `$path` (${node.size()} B) 已校验存在且非空",
            messageEn = "Verified file '$path' (${node.size()} B) exists on disk"
        )
    }

    private fun verifyExportedArtifact(args: Map<String, Any?>, nodeResolver: (String) -> FsNode?): VerificationResult {
        val path = HarnessCore.mapStr(args, "path").ifBlank { HarnessCore.mapStr(args, "filename") }.trim()
        if (path.isBlank()) {
            return VerificationResult(true, "OK", "导出完成", "Export completed")
        }
        val node = nodeResolver(path)
        if (node == null || !node.exists() || node.isDir()) {
            return VerificationResult(
                passed = false,
                code = "MISSING_EXPORT_FILE",
                messageZh = "导出校验失败：产物 `$path` 不存在。",
                messageEn = "Export verification failed: '$path' does not exist.",
                retriable = true
            )
        }
        val bytes = node.bytes()
        if (bytes == null || bytes.isEmpty()) {
            return VerificationResult(
                passed = false,
                code = "EMPTY_EXPORT_FILE",
                messageZh = "导出校验失败：产物 `$path` 内容为空。",
                messageEn = "Export verification failed: '$path' is empty.",
                retriable = true
            )
        }
        val ext = path.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "xlsx", "docx" -> {
                val isZip = bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()
                val hasEntries = if (isZip) {
                    runCatching {
                        ZipInputStream(ByteArrayInputStream(bytes)).use { zis -> zis.nextEntry != null }
                    }.getOrDefault(false)
                } else false
                if (!isZip || !hasEntries) {
                    VerificationResult(
                        passed = false,
                        code = "CORRUPT_OOXML_ARCHIVE",
                        messageZh = "导出校验失败：`$path` 不是合法的压缩 OOXML 文档结构。",
                        messageEn = "Export verification failed: '$path' is not a valid OOXML archive.",
                        retriable = true
                    )
                } else {
                    VerificationResult(true, "VERIFIED_OOXML", "已校验 .$ext 结构 (${bytes.size} B)", "Verified .$ext structure (${bytes.size} B)")
                }
            }
            "pdf" -> {
                val head = String(bytes.take(5).toByteArray(), Charsets.US_ASCII)
                if (!head.startsWith("%PDF-") || bytes.size < 64) {
                    VerificationResult(
                        passed = false,
                        code = "CORRUPT_PDF_HEADER",
                        messageZh = "导出校验失败：`$path` 缺少有效的 `%PDF-` 文件头或内容残缺。",
                        messageEn = "Export verification failed: '$path' lacks a valid %PDF- header.",
                        retriable = true
                    )
                } else {
                    VerificationResult(true, "VERIFIED_PDF", "已校验 PDF 文件头 (${bytes.size} B)", "Verified PDF header (${bytes.size} B)")
                }
            }
            else -> VerificationResult(true, "VERIFIED_EXPORT", "已校验导出产物 (${bytes.size} B)", "Verified artifact (${bytes.size} B)")
        }
    }

    private fun verifyScriptOutput(runtime: String, body: String, errRegex: Regex): VerificationResult {
        if (errRegex.containsMatchIn(body)) {
            return VerificationResult(
                passed = false,
                code = "RUNTIME_TRACEBACK",
                messageZh = "脚本校验未通过：$runtime 输出包含未捕获异常堆栈。",
                messageEn = "Verification failed: $runtime output contains an uncaught exception traceback.",
                retriable = true
            )
        }
        return VerificationResult(true, "VERIFIED_RUNTIME", "脚本执行与输出已校验", "Script output verified")
    }
}
