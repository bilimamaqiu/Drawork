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
            val enabled = st?.let { HarnessCore.mapBool(it, "enabled", false) } ?: false
            val reviewed = st?.let { HarnessCore.mapBool(it, "reviewed", false) } ?: false
            InstalledSdkSkill(finalManifest, enabled = enabled && reviewed, permissionsReviewed = reviewed, dirPath = dir.absolutePath)
        }
    }

    fun setPackageEnabled(skillId: String, enabled: Boolean, reviewed: Boolean? = null) = synchronized(lock) {
        val stateMap = loadStateLocked().toMutableMap()
        val cur = (stateMap[skillId] as? Map<*, *>)?.toMutableMap() ?: mutableMapOf<Any?, Any?>()
        val prevReviewed = HarnessCore.mapBool(cur, "reviewed", false)
        val effectiveReviewed = reviewed ?: prevReviewed
        cur["reviewed"] = effectiveReviewed
        // Security (C-04): unreviewed packages cannot be silently enabled without explicit review approval.
        cur["enabled"] = if (enabled && !effectiveReviewed) false else enabled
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
        requireReviewPrompt: Boolean = true
    ): Result<InstalledSdkSkill> = synchronized(lock) {
        val manifest = parseManifest(manifestJson)
            ?: return Result.failure(IllegalArgumentException("Invalid drawork-skill.json manifest (missing id, name, or valid schema)."))

        // Validate declared tool runtimes & permission boundaries upfront
        val declaredPerms = manifest.permissions.map { it.trim().lowercase() }.toSet()
        for (tool in manifest.tools) {
            if (tool.runtime !in setOf("python", "js")) {
                return Result.failure(IllegalArgumentException("Unsupported runtime '${tool.runtime}' on tool '${tool.name}' (must be 'python' or 'js')."))
            }
            if (tool.act !in AccessTier.ALL_ACTS) {
                return Result.failure(IllegalArgumentException("Tool '${tool.name}' declares unknown action '${tool.act}'."))
            }
            if (tool.act !in declaredPerms) {
                return Result.failure(IllegalArgumentException("Tool '${tool.name}' requires '${tool.act}' which is not declared in manifest permissions."))
            }
            if (tool.scriptPath.isNotBlank() && !isValidRelativeScriptPath(tool.scriptPath)) {
                return Result.failure(IllegalArgumentException("Invalid scriptPath '${tool.scriptPath}' on tool '${tool.name}' (must stay inside skill directory)."))
            }
        }

        // Security & Durability (C-11): stage into a temporary sibling directory first, then swap atomically
        // so a failed or interrupted install never wipes an existing working skill package.
        val safePkgId = safeId(manifest.id)
        val targetDir = File(rootDir, safePkgId)
        val stageDir = File(rootDir, "_stage_${safePkgId}_${System.nanoTime()}")
        val backupDir = File(rootDir, "_bak_${safePkgId}_${System.nanoTime()}")
        try {
            if (stageDir.exists()) stageDir.deleteRecursively()
            if (!stageDir.mkdirs()) {
                return Result.failure(IllegalStateException("Failed creating staging directory for skill '${manifest.id}'."))
            }
            val canonStage = stageDir.canonicalFile

            File(stageDir, "drawork-skill.json").writeText(manifestJson, Charsets.UTF_8)
            for ((relPath, bytes) in attachments) {
                val clean = normalizeZipEntryPath(relPath) ?: continue
                val dest = File(stageDir, clean)
                val canonDest = dest.canonicalFile
                if (!isWithinDir(canonStage, canonDest)) continue
                dest.parentFile?.mkdirs()
                dest.writeBytes(bytes)
            }

            var movedOldToBackup = false
            if (targetDir.exists()) {
                if (!targetDir.renameTo(backupDir)) {
                    throw IllegalStateException("Failed moving existing skill directory to backup.")
                }
                movedOldToBackup = true
            }
            if (!stageDir.renameTo(targetDir)) {
                if (movedOldToBackup && backupDir.exists()) {
                    backupDir.renameTo(targetDir)
                }
                throw IllegalStateException("Failed promoting staged skill directory into place.")
            }
            if (backupDir.exists()) {
                backupDir.deleteRecursively()
            }
        } catch (t: Throwable) {
            runCatching { stageDir.deleteRecursively() }
            if (!targetDir.exists() && backupDir.exists()) {
                runCatching { backupDir.renameTo(targetDir) }
            }
            return Result.failure(t)
        }

        setPackageEnabled(manifest.id, enabled = !requireReviewPrompt, reviewed = !requireReviewPrompt)
        val installed = listPackages().firstOrNull { it.manifest.id == manifest.id }
            ?: return Result.failure(IllegalStateException("Failed reloading installed SDK skill."))
        Result.success(installed)
    }

    fun installFromZipBytes(zipBytes: ByteArray, requireReviewPrompt: Boolean = true): Result<InstalledSdkSkill> {
        if (zipBytes.size > MAX_SKILL_ZIP_BYTES) {
            return Result.failure(IllegalArgumentException("Skill ZIP exceeds ${MAX_SKILL_ZIP_BYTES / (1024 * 1024)} MB safety cap."))
        }
        val entries = LinkedHashMap<String, ByteArray>()
        var manifestJson = ""
        val seenNormalizedPaths = HashSet<String>()
        var entryCount = 0
        var totalBytes = 0L
        val maxTotalUncompressed = minOf(
            MAX_SKILL_TOTAL_UNCOMPRESSED_BYTES,
            maxOf(MAX_SKILL_ENTRY_BYTES, zipBytes.size.toLong() * MAX_SKILL_COMPRESSION_RATIO)
        )
        val buffer = ByteArray(8192)

        val rawEntries = LinkedHashMap<String, ByteArray>()
        var manifestEntryPath = ""
        try {
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    entryCount += 1
                    if (entryCount > MAX_SKILL_ZIP_ENTRIES) {
                        return Result.failure(IllegalArgumentException("Skill ZIP exceeds $MAX_SKILL_ZIP_ENTRIES entries safety cap."))
                    }
                    if (!entry.isDirectory) {
                        val norm = normalizeZipEntryPath(entry.name)
                            ?: return Result.failure(IllegalArgumentException("Unsafe path entry in Skill ZIP: ${entry.name}"))
                        if (!seenNormalizedPaths.add(norm.lowercase())) {
                            return Result.failure(IllegalArgumentException("Duplicate path entry in Skill ZIP: $norm"))
                        }
                        val out = ByteArrayOutputStream()
                        var entryBytes = 0L
                        while (true) {
                            val n = zis.read(buffer)
                            if (n <= 0) break
                            entryBytes += n
                            totalBytes += n
                            if (entryBytes > MAX_SKILL_ENTRY_BYTES) {
                                return Result.failure(IllegalArgumentException("Skill ZIP entry '$norm' exceeds ${MAX_SKILL_ENTRY_BYTES / (1024 * 1024)} MB safety cap."))
                            }
                            if (totalBytes > maxTotalUncompressed) {
                                return Result.failure(IllegalArgumentException("Skill ZIP exceeds uncompressed size/ratio safety cap."))
                            }
                            out.write(buffer, 0, n)
                        }
                        val buf = out.toByteArray()
                        if (norm.equals("drawork-skill.json", true) || norm.endsWith("/drawork-skill.json", true)) {
                            if (manifestJson.isNotBlank()) {
                                return Result.failure(IllegalArgumentException("Skill ZIP contains multiple drawork-skill.json manifests."))
                            }
                            manifestJson = String(buf, Charsets.UTF_8)
                            manifestEntryPath = norm
                        } else {
                            rawEntries[norm] = buf
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (t: Throwable) {
            return Result.failure(IllegalArgumentException("Invalid or corrupted Skill ZIP: ${t.message ?: t.javaClass.simpleName}"))
        }
        if (manifestJson.isBlank()) {
            return Result.failure(IllegalArgumentException("ZIP package is missing drawork-skill.json at root or top folder."))
        }
        // Only strip a top-level wrapper directory when drawork-skill.json itself resides inside that wrapper directory
        val wrapperPrefix = if (manifestEntryPath.contains('/')) manifestEntryPath.substringBeforeLast('/') + "/" else ""
        for ((norm, buf) in rawEntries) {
            val stripped = if (wrapperPrefix.isNotEmpty() && norm.startsWith(wrapperPrefix)) {
                norm.removePrefix(wrapperPrefix)
            } else {
                norm
            }
            val cleanStripped = normalizeZipEntryPath(stripped)
            if (cleanStripped != null) {
                if (entries.containsKey(cleanStripped)) {
                    return Result.failure(IllegalArgumentException("Duplicate flattened entry in Skill ZIP: $cleanStripped"))
                }
                entries[cleanStripped] = buf
            }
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
        if (tool.scriptPath.isNotBlank() && !isValidRelativeScriptPath(tool.scriptPath)) return null
        return pkg to tool
    }

    fun activeToolSchemas(): List<Map<String, Any>> {
        val schemas = ArrayList<Map<String, Any>>()
        for (pkg in listPackages()) {
            if (!pkg.enabled || !pkg.permissionsReviewed) continue
            for (tool in pkg.manifest.tools) {
                if (tool.scriptPath.isNotBlank() && !isValidRelativeScriptPath(tool.scriptPath)) continue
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
                if (!isValidRelativeScriptPath(tool.scriptPath)) {
                    return ToolOutput(false, "invalid skill script path", "Blocked unsafe scriptPath: ${tool.scriptPath}")
                }
                val pkgRoot = File(pkg.dirPath).canonicalFile
                val sf = File(pkgRoot, tool.scriptPath).canonicalFile
                if (!isWithinDir(pkgRoot, sf)) {
                    return ToolOutput(false, "invalid skill script path", "Script escapes skill directory: ${tool.scriptPath}")
                }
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
                    (trimmed.startsWith("{") || trimmed.startsWith("[")) && JsonCodec.parseOrNull(trimmed) != null
                }
                "expect_file" -> {
                    val fName = HarnessCore.mapStr(args, "path").ifBlank { HarnessCore.mapStr(args, "output") }.trim()
                    if (fName.isBlank()) false
                    else runCatching {
                        val base = runtimes.ws.activeDir().canonicalFile
                        val cand = if (File(fName).isAbsolute) File(fName).canonicalFile else File(base, fName).canonicalFile
                        isWithinDir(base, cand) && cand.isFile
                    }.getOrDefault(false)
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
        raw.trim().lowercase().replace(Regex("""[^a-z0-9_-]"""), "-").trim('-')

    private fun isValidRelativeScriptPath(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains('\u0000')) return false
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) return false
        if (trimmed.contains('\\')) return false
        if (Regex("""^[A-Za-z]:""").containsMatchIn(trimmed)) return false
        val segs = trimmed.split('/')
        if (segs.any { it.isEmpty() || it == "." || it == ".." }) return false
        return true
    }

    private fun normalizeZipEntryPath(raw: String): String? {
        val cleaned = raw.trim().replace('\\', '/')
        if (cleaned.isEmpty() || cleaned.contains('\u0000')) return null
        if (cleaned.startsWith("/") || Regex("""^[A-Za-z]:""").containsMatchIn(cleaned)) return null
        val segs = cleaned.split('/').filter { it.isNotEmpty() }
        if (segs.isEmpty() || segs.any { it == "." || it == ".." }) return null
        return segs.joinToString("/")
    }

    private fun isWithinDir(baseCanonical: File, candidateCanonical: File): Boolean {
        val basePath = baseCanonical.path.trimEnd(File.separatorChar)
        val candPath = candidateCanonical.path
        return candPath == basePath || candPath.startsWith(basePath + File.separatorChar)
    }

    companion object {
        private const val MAX_SKILL_ZIP_BYTES = 4 * 1024 * 1024
        private const val MAX_SKILL_ZIP_ENTRIES = 200
        private const val MAX_SKILL_ENTRY_BYTES = 2L * 1024L * 1024L
        private const val MAX_SKILL_TOTAL_UNCOMPRESSED_BYTES = 4L * 1024L * 1024L
        private const val MAX_SKILL_COMPRESSION_RATIO = 50L
    }

    private fun loadStateLocked(): Map<String, Any?> {
        if (!stateFile.isFile) return emptyMap()
        val parsed = JsonCodec.parseOrNull(runCatching { stateFile.readText(Charsets.UTF_8) }.getOrNull())
        return (parsed as? Map<*, *>)?.entries
            ?.mapNotNull { (k, v) -> (k as? String)?.let { it to v } }
            ?.toMap()
            ?: emptyMap()
    }

    private fun saveStateLocked(map: Map<String, Any?>) {
        runCatching { HarnessCore.writeTextAtomic(stateFile, JsonCodec.write(map)) }
    }

    private fun parseManifest(raw: String): SkillPackageManifest? {
        if (raw.isBlank()) return null
        val m = JsonCodec.parseMap(raw)
        val rawId = HarnessCore.mapStr(m, "id")
        val id = safeId(rawId)
        val name = HarnessCore.mapStr(m, "name").ifBlank { HarnessCore.mapStr(m, "nameEn") }
        if (rawId.isBlank() || id.isBlank() || name.isBlank()) return null

        val perms = (m["permissions"] as? List<*>)
            ?.mapNotNull { it?.toString()?.trim()?.lowercase()?.takeIf { s -> s in AccessTier.ALL_ACTS } }
            .orEmpty()
            .ifEmpty { listOf(AccessTier.ACT_SYSTEM) }

        val rawTools = (m["tools"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
        val parsedTools = rawTools.mapNotNull { tm ->
            val tName = HarnessCore.mapStr(tm, "name").trim().replace(Regex("""[^A-Za-z0-9_-]"""), "_")
            if (tName.isBlank()) return@mapNotNull null
            @Suppress("UNCHECKED_CAST")
            val params = (tm["parameters"] as? Map<String, Any>) ?: mapOf("type" to "object", "properties" to emptyMap<String, Any>())
            val rawScriptPath = HarnessCore.mapStr(tm, "scriptPath").trim()
            SkillToolDef(
                name = tName,
                titleZh = HarnessCore.mapStr(tm, "titleZh", tName),
                titleEn = HarnessCore.mapStr(tm, "titleEn", tName),
                descriptionZh = HarnessCore.mapStr(tm, "descriptionZh"),
                descriptionEn = HarnessCore.mapStr(tm, "descriptionEn"),
                runtime = HarnessCore.mapStr(tm, "runtime", "python").lowercase(),
                act = HarnessCore.mapStr(tm, "act", AccessTier.ACT_SYSTEM).lowercase(),
                scriptPath = rawScriptPath,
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
