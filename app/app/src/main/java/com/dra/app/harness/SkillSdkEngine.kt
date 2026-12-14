package com.dra.app.harness

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SkillToolDef(
    val name: String,
    val titleZh: String,
    val titleEn: String,
    val descriptionZh: String,
    val descriptionEn: String,
    val runtime: String, // "python" | "js"
    val act: String,     // "fs.read" | "fs.write" | "net" | "shell" | "system"
    val scriptPath: String = "",
    val inlineScript: String = "",
    val verifyRule: String = "", // "" | "non_empty" | "json_output" | "expect_file"
    val parameters: Map<String, Any> = mapOf("type" to "object", "properties" to emptyMap<String, Any>())
) {
    fun fullToolName(skillId: String): String = "skill__${skillId}__${name}"
}

data class SkillPackageManifest(
    val id: String,
    val version: String,
    val name: String,
    val nameEn: String,
    val description: String,
    val descriptionEn: String,
    val author: String = "Community",
    val permissions: List<String> = listOf(AccessTier.ACT_FS_READ),
    val instructions: String = "",
    val tools: List<SkillToolDef> = emptyList()
)

data class InstalledSdkSkill(
    val manifest: SkillPackageManifest,
    val enabled: Boolean,
    val permissionsReviewed: Boolean,
    val dirPath: String
) {
    fun displayName(zh: Boolean): String = if (zh) manifest.name else manifest.nameEn.ifBlank { manifest.name }
    fun displayDescription(zh: Boolean): String = if (zh) manifest.description else manifest.descriptionEn.ifBlank { manifest.description }
}

/**
 * Declarative Skill SDK + Plugin Ecosystem (`drawork-skill.json` + scripts + `SKILL.md`).
 * Allows importing packaged `.zip` / JSON skills with custom Python/Node tool bindings,
 * explicit permission pre-review, sandbox enforcement, and result verification rules.
 */
class SkillSdkEngine internal constructor(private val rootDir: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "skills_sdk"))

    private val stateFile = File(rootDir, "_state.json")
    private val lock = Any()

    init {
        rootDir.mkdirs()
    }

    fun listPackages(): List<InstalledSdkSkill> = synchronized(lock) {
        val stateMap = loadStateLocked()
        val dirs = rootDir.listFiles()?.filter { it.isDirectory && !it.name.startsWith("_") }?.sortedBy { it.name }.orEmpty()
        dirs.mapNotNull { dir ->
            val mf = File(dir, "drawork-skill.json")
            if (!mf.isFile) return@mapNotNull null
            val parsed = parseManifest(runCatching { mf.readText(Charsets.UTF_8) }.getOrDefault("")) ?: return@mapNotNull null
            val mdFile = File(dir, "SKILL.md")
            val finalManifest = if (parsed.instructions.isBlank() && mdFile.isFile) {
                parsed.copy(instructions = runCatching { mdFile.readText(Charsets.UTF_8) }.getOrDefault("").take(2500))
            } else parsed
            val st = stateMap[finalManifest.id] as? Map<*, *>
            val enabled = st?.let { HarnessCore.mapBool(it, "enabled", true) } ?: true
            val reviewed = st?.let { HarnessCore.mapBool(it, "reviewed", true) } ?: true
            InstalledSdkSkill(finalManifest, enabled = enabled, permissionsReviewed = reviewed, dirPath = dir.absolutePath)
        }
    }

    fun setPackageEnabled(skillId: String, enabled: Boolean, reviewed: Boolean = true) = synchronized(lock) {
        val stateMap = loadStateLocked().toMutableMap()
        val cur = (stateMap[skillId] as? Map<*, *>)?.toMutableMap() ?: mutableMapOf<Any?, Any?>()
        cur["enabled"] = enabled
        cur["reviewed"] = reviewed
        stateMap[skillId] = cur
        saveStateLocked(stateMap)
    }

    fun deletePackage(skillId: String): Boolean = synchronized(lock) {
        val dir = File(rootDir, safeId(skillId))
        val ok = dir.exists() && dir.deleteRecursively()
        val stateMap = loadStateLocked().toMutableMap()
        stateMap.remove(skillId)
        saveStateLocked(stateMap)
        ok
    }

    fun installFromManifestJson(
        manifestJson: String,
        attachments: Map<String, ByteArray> = emptyMap(),
        requireReviewPrompt: Boolean = false
    ): Result<InstalledSdkSkill> = synchronized(lock) {
        val manifest = parseManifest(manifestJson)
            ?: return Result.failure(IllegalArgumentException("Invalid drawork-skill.json manifest (missing id, name, or valid schema)."))

        // Validate declared tool runtimes & permission boundaries upfront
        val declaredPerms = manifest.permissions.map { it.trim().lowercase() }.toSet()
        for (tool in manifest.tools) {
            if (tool.runtime !in setOf("python", "js")) {
                return Result.failure(IllegalArgumentException("Unsupported runtime '${tool.runtime}' on tool '${tool.name}' (must be 'python' or 'js')."))
            }
            if (tool.act !in declaredPerms && tool.act != AccessTier.ACT_FS_READ) {
                return Result.failure(IllegalArgumentException("Tool '${tool.name}' requires '${tool.act}' which is not declared in manifest permissions."))
            }
        }

        val targetDir = File(rootDir, safeId(manifest.id))
        if (targetDir.exists()) targetDir.deleteRecursively()
        targetDir.mkdirs()

        File(targetDir, "drawork-skill.json").writeText(manifestJson, Charsets.UTF_8)
        for ((relPath, bytes) in attachments) {
            val clean = relPath.trim().trimStart('/').replace('\\', '/')
            if (clean.isBlank() || clean.contains("..")) continue
            val dest = File(targetDir, clean)
            val canonRoot = targetDir.canonicalPath
            val canonDest = dest.canonicalPath
            if (canonDest != canonRoot && !canonDest.startsWith(canonRoot + File.separator)) continue
            dest.parentFile?.mkdirs()
            dest.writeBytes(bytes)
        }

        setPackageEnabled(manifest.id, enabled = !requireReviewPrompt, reviewed = !requireReviewPrompt)
        val installed = listPackages().firstOrNull { it.manifest.id == manifest.id }
            ?: return Result.failure(IllegalStateException("Failed reloading installed SDK skill."))
        Result.success(installed)
    }

    fun installFromZipBytes(zipBytes: ByteArray, requireReviewPrompt: Boolean = true): Result<InstalledSdkSkill> {
        val entries = LinkedHashMap<String, ByteArray>()
        var manifestJson = ""
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            var totalBytes = 0L
            while (entry != null) {
                if (!entry.isDirectory) {
                    val norm = entry.name.replace('\\', '/').trimStart('/')
                    if (!norm.contains("..")) {
                        val buf = zis.readBytes()
                        totalBytes += buf.size
                        if (totalBytes > 4L * 1024L * 1024L) {
                            return Result.failure(IllegalArgumentException("Skill ZIP exceeds 4 MB safety cap."))
                        }
                        if (norm.equals("drawork-skill.json", true) || norm.endsWith("/drawork-skill.json", true)) {
                            manifestJson = String(buf, Charsets.UTF_8)
                        } else {
                            // Flatten single top-level wrapper folder if present
                            val stripped = if (norm.count { it == '/' } >= 1) norm.substringAfter('/') else norm
                            if (stripped.isNotBlank()) entries[stripped] = buf
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        if (manifestJson.isBlank()) {
            return Result.failure(IllegalArgumentException("ZIP package is missing drawork-skill.json at root or top folder."))
        }
        return installFromManifestJson(manifestJson, entries, requireReviewPrompt = requireReviewPrompt)
    }

    fun buildSampleSdkZip(skillId: String = "word-freq-pro"): ByteArray {
        val id = safeId(skillId)
        val manifest = linkedMapOf<String, Any?>(
            "id" to id,
            "version" to "1.0.0",
            "name" to "词频与文本洞察工具",
            "nameEn" to "Word Frequency & Text Insights",
            "description" to "统计文本或工作区文件的高频词汇与句子密度，返回结构化 JSON。",
            "descriptionEn" to "Compute term frequencies and readability stats on text or workspace files, returning structured JSON.",
            "author" to "Drawork SDK Template",
            "permissions" to listOf("fs.read"),
            "tools" to listOf(
                linkedMapOf(
                    "name" to "analyze_terms",
                    "titleZh" to "词频分析",
                    "titleEn" to "Analyze Terms",
                    "descriptionZh" to "分析给定文本的词频与字数统计。",
                    "descriptionEn" to "Compute top tokens and character/word statistics from text.",
                    "runtime" to "python",
                    "act" to "fs.read",
                    "scriptPath" to "analyze_terms.py",
                    "verifyRule" to "json_output",
                    "parameters" to mapOf(
                        "type" to "object",
                        "properties" to mapOf(
                            "text" to mapOf("type" to "string", "description" to "Input text to inspect"),
                            "top_n" to mapOf("type" to "integer", "description" to "Top tokens count")
                        ),
                        "required" to listOf("text")
                    )
                )
            )
        )
        val pyScript = """
            import collections, re, json
            raw = str(ARGS.get("text", ""))
            top_n = int(ARGS.get("top_n", 8) or 8)
            tokens = re.findall(r"[A-Za-z0-9_]+|[\u4e00-\u9fff]", raw.lower())
            counts = collections.Counter(tokens).most_common(max(1, min(top_n, 30)))
            result = {"chars": len(raw), "tokens": len(tokens), "top": counts}
        """.trimIndent()
        val skillMd = """
            ---
            name: Word Frequency & Text Insights
            description: Statistical token analyzer packaged via Drawork Skill SDK.
            ---
            Use `skill__${id}__analyze_terms` whenever exact token counts or top terms are requested.
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            fun addFile(path: String, data: ByteArray) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(data)
                zos.closeEntry()
            }
            addFile("drawork-skill.json", JsonCodec.write(manifest).toByteArray(Charsets.UTF_8))
            addFile("SKILL.md", skillMd.toByteArray(Charsets.UTF_8))
            addFile("analyze_terms.py", pyScript.toByteArray(Charsets.UTF_8))
        }
        return baos.toByteArray()
    }

    fun activePromptSection(lang: String = "zh"): String {
        val active = listPackages().filter { it.enabled && it.permissionsReviewed }
        if (active.isEmpty()) return ""
        return buildString {
            append("\nActive SDK Skill Packages:\n")
            for (pkg in active) {
                val m = pkg.manifest
                val title = pkg.displayName(lang != "en")
                val desc = pkg.displayDescription(lang != "en")
                append("- ").append(title).append(" (").append(m.id).append(" v").append(m.version).append("): ").append(desc)
                if (m.instructions.isNotBlank()) append("\n  Guidance: ").append(m.instructions.take(400))
                if (m.tools.isNotEmpty()) {
                    append("\n  Tools: ").append(m.tools.joinToString(", ") { it.fullToolName(m.id) })
                }
                append('\n')
            }
        }
    }

    fun findTool(fullName: String): Pair<InstalledSdkSkill, SkillToolDef>? {
        if (!fullName.startsWith("skill__")) return null
        val rest = fullName.removePrefix("skill__")
        val parts = rest.split("__", limit = 2)
        if (parts.size != 2) return null
        val (sid, tname) = parts
        val pkg = listPackages().firstOrNull { it.enabled && it.permissionsReviewed && it.manifest.id == sid } ?: return null
        val tool = pkg.manifest.tools.firstOrNull { it.name == tname } ?: return null
        return pkg to tool
    }

    fun activeToolSchemas(): List<Map<String, Any>> {
        val schemas = ArrayList<Map<String, Any>>()
        for (pkg in listPackages()) {
            if (!pkg.enabled || !pkg.permissionsReviewed) continue
            for (tool in pkg.manifest.tools) {
                schemas.add(
                    linkedMapOf(
                        "type" to "function",
                        "function" to linkedMapOf(
                            "name" to tool.fullToolName(pkg.manifest.id),
                            "description" to "[Skill SDK: ${pkg.manifest.nameEn.ifBlank { pkg.manifest.name }}] ${tool.descriptionEn.ifBlank { tool.descriptionZh }}",
                            "parameters" to tool.parameters
                        )
                    )
                )
            }
        }
        return schemas
    }

    fun executeSkillTool(
        fullName: String,
        args: Map<String, Any?>,
        runtimes: EngineRuntimes,
        lang: String
    ): ToolOutput {
        val found = findTool(fullName)
            ?: return ToolOutput(false, "skill tool unavailable", if (lang == "en") "Skill tool '$fullName' is disabled or not installed." else "技能工具 '$fullName' 未安装或未启用。")
        val (pkg, tool) = found
        val rawScript = when {
            tool.scriptPath.isNotBlank() -> {
                val sf = File(pkg.dirPath, tool.scriptPath.trimStart('/'))
                if (!sf.isFile) {
                    return ToolOutput(false, "missing skill script", "Script not found: ${tool.scriptPath}")
                }
                sf.readText(Charsets.UTF_8)
            }
            tool.inlineScript.isNotBlank() -> tool.inlineScript
            else -> return ToolOutput(false, "empty skill script", "Skill tool '${tool.name}' has no scriptPath or inlineScript.")
        }

        val argsJson = JsonCodec.write(args)
        val out = when (tool.runtime) {
            "python" -> {
                val wrapped = "import json\nARGS = json.loads(${jsonLiteral(argsJson)})\n$rawScript"
                runtimes.runPython(mapOf("code" to wrapped))
            }
            "js" -> {
                val wrapped = "globalThis.ARGS = JSON.parse(${jsonLiteral(argsJson)});\n$rawScript"
                runtimes.runJs(mapOf("code" to wrapped))
            }
            else -> ToolOutput(false, "unsupported runtime", "Unsupported runtime: ${tool.runtime}")
        }

        if (out.ok && tool.verifyRule.isNotBlank()) {
            val okRule = when (tool.verifyRule.lowercase()) {
                "non_empty" -> out.body.isNotBlank() && out.body != "(no output)"
                "json_output" -> {
                    val trimmed = out.body.trim()
                    (trimmed.startsWith("{") && trimmed.endsWith("}")) || (trimmed.startsWith("[") && trimmed.endsWith("]"))
                }
                else -> true
            }
            if (!okRule) {
                return ToolOutput(
                    ok = false,
                    step = if (lang == "en") "skill verify failed" else "Skill 校验未通过",
                    body = "${out.body}\n\n[Skill verifyRule=${tool.verifyRule} FAILED]"
                )
            }
        }
        return out
    }

    private fun jsonLiteral(s: String): String = JsonCodec.write(s)

    private fun safeId(raw: String): String =
        raw.trim().lowercase().replace(Regex("""[^a-z0-9_-]"""), "-").trim('-').ifBlank { "skill_${System.currentTimeMillis()}" }

    private fun loadStateLocked(): Map<String, Any?> {
        if (!stateFile.isFile) return emptyMap()
        return JsonCodec.parseMap(runCatching { stateFile.readText(Charsets.UTF_8) }.getOrDefault("{}"))
    }

    private fun saveStateLocked(map: Map<String, Any?>) {
        runCatching { stateFile.writeText(JsonCodec.write(map), Charsets.UTF_8) }
    }

    private fun parseManifest(raw: String): SkillPackageManifest? {
        if (raw.isBlank()) return null
        val m = JsonCodec.parseMap(raw)
        val id = safeId(HarnessCore.mapStr(m, "id"))
        val name = HarnessCore.mapStr(m, "name").ifBlank { HarnessCore.mapStr(m, "nameEn") }
        if (id.isBlank() || name.isBlank()) return null

        val perms = (m["permissions"] as? List<*>)
            ?.mapNotNull { it?.toString()?.trim()?.lowercase()?.takeIf { s -> s in AccessTier.ALL_ACTS } }
            .orEmpty()
            .ifEmpty { listOf(AccessTier.ACT_FS_READ) }

        val rawTools = (m["tools"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val parsedTools = rawTools.mapNotNull { tm ->
            val tName = HarnessCore.mapStr(tm, "name").trim().replace(Regex("""[^A-Za-z0-9_-]"""), "_")
            if (tName.isBlank()) return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val params = (tm["parameters"] as? Map<String, Any>) ?: mapOf("type" to "object", "properties" to emptyMap<String, Any>())
            SkillToolDef(
                name = tName,
                titleZh = HarnessCore.mapStr(tm, "titleZh", tName),
                titleEn = HarnessCore.mapStr(tm, "titleEn", tName),
                descriptionZh = HarnessCore.mapStr(tm, "descriptionZh"),
                descriptionEn = HarnessCore.mapStr(tm, "descriptionEn"),
                runtime = HarnessCore.mapStr(tm, "runtime", "python").lowercase(),
                act = HarnessCore.mapStr(tm, "act", AccessTier.ACT_FS_READ).lowercase(),
                scriptPath = HarnessCore.mapStr(tm, "scriptPath"),
                inlineScript = HarnessCore.mapStr(tm, "inlineScript"),
                verifyRule = HarnessCore.mapStr(tm, "verifyRule"),
                parameters = params
            )
        }

        return SkillPackageManifest(
            id = id,
            version = HarnessCore.mapStr(m, "version", "1.0.0"),
            name = name,
            nameEn = HarnessCore.mapStr(m, "nameEn", name),
            description = HarnessCore.mapStr(m, "description"),
            descriptionEn = HarnessCore.mapStr(m, "descriptionEn"),
            author = HarnessCore.mapStr(m, "author", "Community"),
            permissions = perms,
            instructions = HarnessCore.mapStr(m, "instructions"),
            tools = parsedTools
        )
    }
}
