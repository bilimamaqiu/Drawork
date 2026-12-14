package com.dra.app.harness

import android.os.Build

data class ReleaseAssetInfo(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class ReleaseLogEntry(
    val tagName: String,
    val version: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val prerelease: Boolean,
    val assets: List<ReleaseAssetInfo>
)

data class UpdateCheckResult(
    val currentVersion: String,
    val checkedAtMs: Long,
    val hasUpdate: Boolean = false,
    val latestRelease: ReleaseLogEntry? = null,
    val recentReleases: List<ReleaseLogEntry> = emptyList(),
    val preferredAsset: ReleaseAssetInfo? = null,
    val preferredSha256: String = "",
    val error: String = ""
)

/**
 * Direct-from-device GitHub Releases update & changelog engine for `bilimamaqiu/Drawork`.
 * Zero proprietary backend, zero telemetry, zero silent installs (`ACTION_VIEW` on verified URL).
 */
object AppUpdateEngine {
    const val REPO_OWNER = "bilimamaqiu"
    const val REPO_NAME = "Drawork"
    const val RELEASES_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=5"
    const val UPDATE_JSON_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest/download/update.json"
    const val RELEASES_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"

    /**
     * Bundled fallback changelogs for recent retained versions so offline users or rate-limited
     * shared IPs still inspect localized release notes cleanly.
     */
    fun bundledFallbackReleases(): List<ReleaseLogEntry> = listOf(
        ReleaseLogEntry(
            tagName = "v0.2.5",
            version = "0.2.5",
            name = "Drawork v0.2.5",
            publishedAt = "2026-12-14",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.2.5",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Persistent KernelTask State Machine: atomically persists ReAct turns under `<filesDir>/tasks/` with Pause, Resume, Retry, Cancel, and cold-boot OS-kill recovery.
                - 3-Tier Execution Sandbox (`READ_ONLY`, `WORKSPACE_WRITE`, `FULL_ACCESS`) & deterministic ResultVerifier validating exports and stripping secret env vars.
                - GUI Kernel Control Center (`KernelControlBar`), interactive sandbox switcher, audit drawer, and recoverable task cards.
                - Workspace Artifact Registry + `[[wikilink]]` knowledge links + `app_flow` accessibility UI recipes.
                - Declarative Skill SDK Engine (`SkillSdkEngine.kt`) with pre-activation permission review + full 51-tool English parity (`74 / 74` tests passing).

                ### 中文更新日志
                - 持久化 KernelTask 任务状态机：在 `<filesDir>/tasks/` 原子持久化 ReAct 轮次与轨迹，支持暂停、无损恢复、重试、取消及杀后台重启恢复。
                - 三档执行沙箱（`READ_ONLY` / `WORKSPACE_WRITE` / `FULL_ACCESS`）与确定性结果校验器：防越权写入、子进程自动脱敏环境变量并二次校验导出文档。
                - GUI 执行控制中心（`KernelControlBar`）：实时沙箱切换器、审计日志流与断点恢复卡片。
                - 工作区产物注册表、`[[wikilink]]` 知识图谱与确定性 `app_flow` 无障碍微流程。
                - 声明式 Skill SDK 扩展引擎：支持 `.zip` / `drawork-skill.json` 安装与权限预审，全部 51 项工具全量英文化对齐（74/74 单测通过）。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.2.4",
            version = "0.2.4",
            name = "Drawork v0.2.4",
            publishedAt = "2026-12-12",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.2.4",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Added on-device Compose UI `androidTest` smoke suite (`DraworkSmokeAndroidTest`) & CI APK assembly check.
                - Modularized all remaining >1,500-line engine files into <=800-line components and eliminated all 9 empty `catch` blocks.
                - Added English live on-device demos, fixed `deepseek-v4-pro` preset reasoning options, and aligned `@Subagent` templates.

                ### 中文更新日志
                - 新增真机 Compose UI `androidTest` 冒烟测试套与 CI 编译校验，覆盖零前置敏感权限、语言切换与 `AndroidKeyStore` 真机加密闭环。
                - 拆解全部剩余 5 个超 1,500 行核心文件至 800 行以内，并消除全部 9 处空 `catch` 吞异常块。
                - 补齐英文版真机实拍动图与图库，修复 `deepseek-v4-pro` 预设推理档位并统一 `@Subagent` 模板双语。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.2.3",
            version = "0.2.3",
            name = "Drawork v0.2.3",
            publishedAt = "2026-12-12",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.2.3",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Added In-App GitHub Release Updater & Changelog Viewer with ABI-matched APK selection and `SHA256SUMS` verification.
                - Added Auto / 中文 / English system-following bilingual switcher and full UI parity.
                - Fixed embedded Node.js 26 `run_js` (`V8Runtime.allowEval(true)`) concurrent execution alongside CPython 3.13.9.

                ### 中文更新日志
                - 新增应用内 GitHub Release 检测更新与发行日志查看器，自动匹配设备 ABI 并支持 `SHA256SUMS` 一键校验。
                - 新增跟随系统 (`Auto`) / 中文 / English 语言切换档位并补齐全局弹窗与面板翻译。
                - 修复内嵌 Node.js 26 (`run_js`) 评估异常，实现与 CPython 3.13.9 真机并行执行。
            """.trimIndent()
        )
    )

    private fun composeBilingualBody(notesEn: String, notesZh: String): String {
        val sb = StringBuilder()
        if (notesEn.isNotBlank()) {
            sb.append("### English Changelog\n").append(notesEn.trim())
        }
        if (notesZh.isNotBlank()) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("### 中文更新日志\n").append(notesZh.trim())
        }
        return sb.toString()
    }

    /** Extracts clean single-language changelog notes from bilingual GitHub Release bodies. */
    fun extractLocalizedNotes(body: String, zh: Boolean): String {
        val normalized = body.replace("\r\n", "\n").trim()
        if (normalized.isBlank()) return ""

        val enHeader = Regex("""(?im)^#{2,4}\s*(English Changelog|English Release Notes|English)\s*$""")
        val zhHeader = Regex("""(?im)^#{2,4}\s*(中文更新日志|中文说明|中文)\s*$""")
        val footerHeader = Regex("""(?im)^#{2,4}\s*(Downloads & Integrity|Downloads|下载与校验)\s*$""")

        val enMatch = enHeader.find(normalized)
        val zhMatch = zhHeader.find(normalized)
        val footerMatch = footerHeader.find(normalized)

        fun sliceAfter(startMatch: MatchResult, allMarkers: List<Int>): String {
            val startIdx = startMatch.range.last + 1
            val endIdx = allMarkers.filter { it > startMatch.range.first }.minOrNull() ?: normalized.length
            return if (startIdx <= endIdx) normalized.substring(startIdx, endIdx).trim() else ""
        }

        val markers = listOfNotNull(enMatch?.range?.first, zhMatch?.range?.first, footerMatch?.range?.first)
        var picked = when {
            enMatch != null && zhMatch != null ->
                if (zh) sliceAfter(zhMatch, markers) else sliceAfter(enMatch, markers)
            enMatch != null -> sliceAfter(enMatch, markers)
            zhMatch != null -> sliceAfter(zhMatch, markers)
            else -> if (footerMatch != null) normalized.substring(0, footerMatch.range.first).trim() else normalized
        }
        if (picked.isBlank() && (enMatch != null || zhMatch != null)) {
            picked = if (enMatch != null) sliceAfter(enMatch, markers) else sliceAfter(zhMatch!!, markers)
        }
        return picked
            .replace(Regex("(?m)^#{1,4}\\s+"), "")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun enrichEntriesWithFallback(entries: List<ReleaseLogEntry>, appendMissing: Boolean = false): List<ReleaseLogEntry> {
        val fallbackByVer = bundledFallbackReleases().associateBy { parseSemverParts(it.version).joinToString(".") }
        val enriched = entries.map { e ->
            val key = parseSemverParts(e.version).joinToString(".")
            val fb = fallbackByVer[key]
            val lacksRealChangelog = e.body.isBlank() || (
                e.body.contains("Recommended Phone Download", ignoreCase = true) &&
                    !e.body.contains("English Changelog", ignoreCase = true)
            )
            if (lacksRealChangelog && fb != null) e.copy(body = fb.body) else e
        }
        if (!appendMissing) return enriched
        val existingKeys = enriched.map { parseSemverParts(it.version).joinToString(".") }.toSet()
        val combined = enriched + bundledFallbackReleases().filter {
            parseSemverParts(it.version).joinToString(".") !in existingKeys
        }
        return combined.take(3)
    }

    /** Fallback parser for `releases/latest/download/update.json` (bypasses api.github.com rate limits). */
    fun parseUpdateJsonManifest(
        jsonStr: String,
        currentVersion: String,
        abi: String = primaryAbi(),
        nowMs: Long = System.currentTimeMillis()
    ): UpdateCheckResult {
        val root = JsonCodec.parseMap(jsonStr)
        val ver = HarnessCore.mapStr(root, "version").removePrefix("v").removePrefix("V").trim()
        if (ver.isBlank()) {
            return UpdateCheckResult(
                currentVersion = currentVersion,
                checkedAtMs = nowMs,
                recentReleases = bundledFallbackReleases(),
                error = "Invalid update.json manifest."
            )
        }
        val tag = HarnessCore.mapStr(root, "tag").ifBlank { "v$ver" }
        val title = HarnessCore.mapStr(root, "title").ifBlank { "Drawork v$ver" }
        val publishedAt = HarnessCore.mapStr(root, "publishedAt").take(10)
        val page = HarnessCore.mapStr(root, "page").ifBlank { "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tag" }
        val notesEn = HarnessCore.mapStr(root, "notesEn").trim()
        val notesZh = HarnessCore.mapStr(root, "notesZh").trim()

        val assetList = ArrayList<ReleaseAssetInfo>()
        val shaMap = HashMap<String, String>()
        val rawAssets = root["assets"] as? Map<*, *>
        rawAssets?.values?.forEach { aRaw ->
            val am = aRaw as? Map<*, *> ?: return@forEach
            val name = HarnessCore.mapStr(am, "name").trim()
            val size = (am["size"] as? Number)?.toLong() ?: 0L
            val sha = HarnessCore.mapStr(am, "sha256").trim().lowercase()
            if (name.isNotBlank()) {
                val dl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$tag/$name"
                assetList += ReleaseAssetInfo(name = name, downloadUrl = dl, sizeBytes = size)
                if (sha.length == 64) shaMap[name] = sha
            }
        }

        val bodyFromManifest = composeBilingualBody(notesEn, notesZh)
        val latest = ReleaseLogEntry(
            tagName = tag,
            version = ver,
            name = title,
            body = bodyFromManifest,
            htmlUrl = page,
            publishedAt = publishedAt,
            prerelease = ver.contains('-'),
            assets = assetList
        )

        val recent = ArrayList<ReleaseLogEntry>()
        (root["recent"] as? List<*>)?.forEach { rRaw ->
            val rm = rRaw as? Map<*, *> ?: return@forEach
            val rv = HarnessCore.mapStr(rm, "version").removePrefix("v").trim()
            if (rv.isBlank()) return@forEach
            val rTag = HarnessCore.mapStr(rm, "tag").ifBlank { "v$rv" }
            val rBody = composeBilingualBody(
                HarnessCore.mapStr(rm, "notesEn"),
                HarnessCore.mapStr(rm, "notesZh")
            )
            recent += ReleaseLogEntry(
                tagName = rTag,
                version = rv,
                name = "Drawork v$rv",
                body = rBody,
                htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$rTag",
                publishedAt = HarnessCore.mapStr(rm, "date").take(10),
                prerelease = rv.contains('-'),
                assets = if (rv == ver) assetList else emptyList()
            )
        }
        val mergedRecent = enrichEntriesWithFallback(
            if (recent.isNotEmpty()) recent else listOf(latest),
            appendMissing = recent.isEmpty()
        )
        val effectiveLatest = if (latest.body.isBlank()) {
            mergedRecent.firstOrNull { it.version == ver } ?: latest
        } else latest

        val pref = selectPreferredApkAsset(assetList, abi)
        val prefSha = if (pref != null) shaMap[pref.name].orEmpty() else ""
        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            hasUpdate = compareSemver(ver, currentVersion) > 0,
            latestRelease = effectiveLatest,
            recentReleases = mergedRecent,
            preferredAsset = pref,
            preferredSha256 = prefSha
        )
    }

    fun primaryAbi(): String = runCatching {
        Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
    }.getOrDefault("").ifBlank { System.getProperty("os.arch").orEmpty() }

    /** Normalizes tag/version strings like `v0.2.3-stable` -> `[0, 2, 3]`. */
    fun parseSemverParts(raw: String): List<Int> {
        val core = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (core.isBlank()) return listOf(0, 0, 0)
        return core.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    /** Returns >0 when [latest] is strictly newer than [current]. */
    fun compareSemver(latest: String, current: String): Int {
        val a = parseSemverParts(latest)
        val b = parseSemverParts(current)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun selectPreferredApkAsset(
        assets: List<ReleaseAssetInfo>,
        abi: String = primaryAbi()
    ): ReleaseAssetInfo? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        val lowAbi = abi.lowercase()
        return when {
            lowAbi.contains("x86_64") || lowAbi.contains("amd64") ->
                apks.firstOrNull { it.name.contains("x86_64", ignoreCase = true) }
                    ?: apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                    ?: apks.first()
            lowAbi.contains("arm64") || lowAbi.contains("aarch64") ->
                apks.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
                    ?: apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                    ?: apks.first()
            else ->
                apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                    ?: apks.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
                    ?: apks.first()
        }
    }

    fun parseSha256Sums(rawText: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in rawText.lineSequence()) {
            val t = line.trim()
            if (t.isBlank()) continue
            val m = Regex("""^([A-Fa-f0-9]{64})\s+\*?(.+)$""").find(t) ?: continue
            val hash = m.groupValues[1].lowercase()
            val fname = m.groupValues[2].trim().substringAfterLast('/')
            if (fname.isNotBlank()) map[fname] = hash
        }
        return map
    }

    fun parseReleasesJson(
        jsonArrayStr: String,
        currentVersion: String,
        abi: String = primaryAbi(),
        shaSumsText: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): UpdateCheckResult {
        val list = JsonCodec.parseList(jsonArrayStr)
        val entries = ArrayList<ReleaseLogEntry>()
        for (item in list) {
            val m = item as? Map<*, *> ?: continue
            if (HarnessCore.mapBool(m, "draft", false)) continue
            val tag = HarnessCore.mapStr(m, "tag_name").trim()
            if (tag.isBlank()) continue
            val ver = tag.removePrefix("v").removePrefix("V")
            val assetList = ArrayList<ReleaseAssetInfo>()
            (m["assets"] as? List<*>)?.forEach { aRaw ->
                val am = aRaw as? Map<*, *> ?: return@forEach
                val name = HarnessCore.mapStr(am, "name").trim()
                val url = HarnessCore.mapStr(am, "browser_download_url").trim()
                val size = (am["size"] as? Number)?.toLong() ?: 0L
                if (name.isNotBlank() && url.isNotBlank()) {
                    assetList += ReleaseAssetInfo(name = name, downloadUrl = url, sizeBytes = size)
                }
            }
            entries += ReleaseLogEntry(
                tagName = tag,
                version = ver,
                name = HarnessCore.mapStr(m, "name").ifBlank { tag },
                body = HarnessCore.mapStr(m, "body").trim(),
                htmlUrl = HarnessCore.mapStr(m, "html_url").ifBlank { RELEASES_WEB_URL },
                publishedAt = HarnessCore.mapStr(m, "published_at").take(10),
                prerelease = HarnessCore.mapBool(m, "prerelease", false),
                assets = assetList
            )
        }
        if (entries.isEmpty()) {
            return UpdateCheckResult(
                currentVersion = currentVersion,
                checkedAtMs = nowMs,
                recentReleases = bundledFallbackReleases(),
                error = "No published releases found."
            )
        }
        val enriched = enrichEntriesWithFallback(entries)
        val latest = enriched.firstOrNull { !it.prerelease } ?: enriched.first()
        val hasUpdate = compareSemver(latest.version, currentVersion) > 0
        val pref = selectPreferredApkAsset(latest.assets, abi)
        val sums = parseSha256Sums(shaSumsText)
        val prefSha = if (pref != null) sums[pref.name].orEmpty() else ""
        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            hasUpdate = hasUpdate,
            latestRelease = latest,
            recentReleases = enriched,
            preferredAsset = pref,
            preferredSha256 = prefSha
        )
    }

    fun fetchUpdates(currentVersion: String, abi: String = primaryAbi()): UpdateCheckResult {
        val nowMs = System.currentTimeMillis()
        var primaryError = ""
        val resp = PhoneHttp.call(
            rawUrl = RELEASES_API_URL,
            extraHeaders = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Drawork-Android/$currentVersion"
            ),
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            maxBytes = 512_000L
        )
        if (resp.ok && resp.text.isNotBlank()) {
            val parsed = runCatching {
                parseReleasesJson(resp.text, currentVersion = currentVersion, abi = abi, nowMs = nowMs)
            }.getOrNull()
            if (parsed != null && parsed.error.isBlank() && parsed.latestRelease != null) {
                val shaAsset = parsed.latestRelease.assets.firstOrNull {
                    it.name.equals("SHA256SUMS", ignoreCase = true) || it.name.equals("SHA256SUMS.txt", ignoreCase = true)
                }
                if (shaAsset == null) return parsed
                val shaResp = runCatching {
                    PhoneHttp.call(
                        rawUrl = shaAsset.downloadUrl,
                        extraHeaders = mapOf("User-Agent" to "Drawork-Android/$currentVersion"),
                        connectTimeoutMs = 8_000,
                        readTimeoutMs = 10_000,
                        maxBytes = 64_000L
                    )
                }.getOrNull()
                if (shaResp?.ok != true || shaResp.text.isBlank()) return parsed
                val sums = parseSha256Sums(shaResp.text)
                val sha = parsed.preferredAsset?.let { sums[it.name].orEmpty() }.orEmpty()
                return parsed.copy(preferredSha256 = sha)
            }
            primaryError = parsed?.error ?: "Parse error"
        } else {
            primaryError = resp.err.ifBlank { "HTTP ${resp.code}" }
        }

        // Fallback via GitHub release static download (`update.json`), avoiding api.github.com shared-IP 403 rate limits.
        val manifestResp = runCatching {
            PhoneHttp.call(
                rawUrl = UPDATE_JSON_URL,
                extraHeaders = mapOf("User-Agent" to "Drawork-Android/$currentVersion"),
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000,
                maxBytes = 256_000L
            )
        }.getOrNull()
        if (manifestResp?.ok == true && manifestResp.text.isNotBlank()) {
            val manifestParsed = runCatching {
                parseUpdateJsonManifest(manifestResp.text, currentVersion = currentVersion, abi = abi, nowMs = nowMs)
            }.getOrNull()
            if (manifestParsed != null && manifestParsed.error.isBlank() && manifestParsed.latestRelease != null) {
                return manifestParsed
            }
        }

        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            recentReleases = bundledFallbackReleases(),
            error = primaryError.ifBlank { "Update check failed." }
        )
    }
}
