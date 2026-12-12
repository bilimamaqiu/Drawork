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
    const val RELEASES_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"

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
                error = "No published releases found."
            )
        }
        val latest = entries.firstOrNull { !it.prerelease } ?: entries.first()
        val hasUpdate = compareSemver(latest.version, currentVersion) > 0
        val pref = selectPreferredApkAsset(latest.assets, abi)
        val sums = parseSha256Sums(shaSumsText)
        val prefSha = if (pref != null) sums[pref.name].orEmpty() else ""
        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            hasUpdate = hasUpdate,
            latestRelease = latest,
            recentReleases = entries,
            preferredAsset = pref,
            preferredSha256 = prefSha
        )
    }

    fun fetchUpdates(currentVersion: String, abi: String = primaryAbi()): UpdateCheckResult {
        val nowMs = System.currentTimeMillis()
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
        if (!resp.ok || resp.text.isBlank()) {
            val detail = resp.err.ifBlank { "HTTP ${resp.code}" }
            return UpdateCheckResult(
                currentVersion = currentVersion,
                checkedAtMs = nowMs,
                error = detail
            )
        }
        val parsed = runCatching {
            parseReleasesJson(resp.text, currentVersion = currentVersion, abi = abi, nowMs = nowMs)
        }.getOrElse { e ->
            return UpdateCheckResult(
                currentVersion = currentVersion,
                checkedAtMs = nowMs,
                error = e.message ?: "Parse error"
            )
        }
        val shaAsset = parsed.latestRelease?.assets?.firstOrNull {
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
}
