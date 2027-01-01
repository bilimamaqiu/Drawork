package com.dra.app.harness

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URLEncoder
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Safe, zero-config + optional encrypted-PAT GitHub connector for Drawork & Drule.
 *
 * Security invariants:
 * - Only contacts `https://api.github.com` and `https://github.com` (never arbitrary hosts).
 * - Optional PAT is encrypted via AndroidKeyStore AES-256-GCM ([ByokVaultCrypto]) inside
 *   app-private SharedPreferences, never persisted in plaintext, and never logged.
 * - Redirects stay disabled via [PhoneHttp] (`instanceFollowRedirects = false`) where supported;
 *   responses are byte-capped and sanitized before entering model context.
 */
object GitHubConnectorEngine {
    private const val PREFS_NAME = "dra_github_connector"
    private const val KEY_PAT_ENC = "pat_enc"
    private const val KEY_DEFAULT_REPO = "default_repo"
    private const val MAX_JSON_BYTES = 512_000L
    private const val MAX_FILE_UTF8_CHARS = 32_000
    private val REPO_SLUG_RX = Regex("""^[A-Za-z0-9._-]{1,100}/[A-Za-z0-9._-]{1,100}$""")
    private val GH_URL_RX = Regex("""https?://github\.com/([A-Za-z0-9._-]{1,100}/[A-Za-z0-9._-]{1,100})""", RegexOption.IGNORE_CASE)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private const val KEY_ALIAS = "dra_github_aes256_v1"

    private fun getOrCreateAesKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return@runCatching existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        gen.generateKey()
    }.getOrNull()

    fun saveToken(ctx: Context, rawToken: String): Boolean {
        val clean = rawToken.trim()
        val p = prefs(ctx)
        if (clean.isEmpty()) {
            p.edit().remove(KEY_PAT_ENC).apply()
            return true
        }
        val key = getOrCreateAesKey() ?: return false
        val enc = runCatching { ByokVaultCrypto.encrypt(key, clean) }.getOrNull().orEmpty()
        if (enc.isBlank() || enc == clean) return false
        p.edit().putString(KEY_PAT_ENC, enc).apply()
        return true
    }

    fun clearToken(ctx: Context) {
        prefs(ctx).edit().remove(KEY_PAT_ENC).apply()
    }

    fun hasToken(ctx: Context): Boolean = prefs(ctx).getString(KEY_PAT_ENC, "").orEmpty().isNotBlank()

    fun maskedTokenHint(ctx: Context): String {
        val tok = loadToken(ctx)
        if (tok.isBlank()) return ""
        return if (tok.length <= 8) "****" else "${tok.take(4)}…${tok.takeLast(4)}"
    }

    internal fun loadToken(ctx: Context?): String {
        if (ctx == null) return ""
        val enc = runCatching { prefs(ctx).getString(KEY_PAT_ENC, "").orEmpty() }.getOrDefault("")
        if (enc.isBlank()) return ""
        val key = getOrCreateAesKey() ?: return ""
        val dec = runCatching { ByokVaultCrypto.decrypt(key, enc) }.getOrNull().orEmpty().trim()
        // Fail closed if ciphertext cannot be decrypted (never send raw ciphertext as bearer header).
        return if (dec.startsWith("v1:")) "" else dec
    }

    fun saveDefaultRepo(ctx: Context, rawRepo: String) {
        val slug = parseRepoSlug(rawRepo).orEmpty()
        prefs(ctx).edit().putString(KEY_DEFAULT_REPO, slug).apply()
    }

    fun defaultRepo(ctx: Context?): String {
        if (ctx == null) return ""
        return runCatching { prefs(ctx).getString(KEY_DEFAULT_REPO, "").orEmpty() }.getOrDefault("")
    }

    /** Accepts `owner/repo`, `github://owner/repo/...`, or `https://github.com/owner/repo/...`. */
    fun parseRepoSlug(raw: String): String? {
        val s = raw.trim()
        if (s.isBlank()) return null
        val candidate = when {
            s.startsWith("github://", ignoreCase = true) -> {
                val rest = s.removePrefix("github://").removePrefix("GITHUB://").trimStart('/')
                val parts = rest.split('/')
                if (parts.size >= 2) "${parts[0]}/${parts[1]}" else return null
            }
            s.contains("github.com/", ignoreCase = true) -> {
                GH_URL_RX.find(s)?.groupValues?.getOrNull(1) ?: return null
            }
            else -> s.removePrefix("/").substringBefore('?').substringBefore('#')
                .split('/').take(2).joinToString("/")
        }.removeSuffix(".git")
        if (candidate.contains("..")) return null
        return candidate.takeIf { REPO_SLUG_RX.matches(it) }
    }

    private val FREE_TEXT_REPO_RX = Regex("""(?<![A-Za-z0-9_.\-/])([A-Za-z0-9_.\-]{1,39}/[A-Za-z0-9_.\-]{1,100})(?![A-Za-z0-9_.\-/])""")
    private val NON_REPO_LEFT_PARTS = setOf(
        "http", "https", "github", "api", "www", "text", "application", "image",
        "audio", "video", "stars", "forks", "issues", "prs", "var", "usr", "etc",
        "data", "sdcard", "storage", "workspace", "files", "com", "org", "net"
    )

    /** Extracts a GitHub `owner/repo` slug from free-form Chinese/English prompt text (e.g. routine prompts). */
    fun extractRepoSlugFromText(raw: String): String? {
        if (raw.isBlank()) return null
        GH_URL_RX.find(raw)?.groupValues?.getOrNull(1)?.removeSuffix(".git")?.let { urlSlug ->
            parseRepoSlug(urlSlug)?.let { return it }
        }
        for (m in FREE_TEXT_REPO_RX.findAll(raw)) {
            val cand = m.groupValues[1].removeSuffix(".git").trim('.')
            val left = cand.substringBefore('/').lowercase()
            val right = cand.substringAfter('/').lowercase()
            if (left in NON_REPO_LEFT_PARTS || right in setOf("json", "xml", "html", "md", "kt", "js", "py", "txt")) continue
            if (cand.contains("..")) continue
            parseRepoSlug(cand)?.let { return it }
        }
        return null
    }

    /** Parses watcher target like `github://owner/repo/releases` -> `(slug, kind)`. */
    fun parseWatcherTarget(rawUrl: String): Pair<String, String>? {
        val s = rawUrl.trim()
        if (!s.startsWith("github://", ignoreCase = true) && !s.contains("github.com/", ignoreCase = true)) return null
        val slug = parseRepoSlug(s) ?: return null
        val low = s.lowercase()
        val kind = when {
            low.contains("/actions") || low.endsWith("/ci") || low.contains("/runs") -> "ci"
            low.contains("/issues") -> "issues"
            low.contains("/pulls") || low.contains("/prs") -> "prs"
            low.contains("/releases") -> "releases"
            else -> "repo"
        }
        return slug to kind
    }

    private fun buildHeaders(token: String): Map<String, String> = linkedMapOf<String, String>(
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28",
        "User-Agent" to "Drawork-Android/1.2"
    ).apply {
        if (token.isNotBlank()) put("Authorization", "Bearer $token")
    }

    private fun apiGet(url: String, token: String): PhoneHttp.Resp {
        if (!url.startsWith("https://api.github.com/") &&
            !url.startsWith("https://github.com/") &&
            !url.startsWith("https://raw.githubusercontent.com/")
        ) {
            return PhoneHttp.Resp(code = 0, bytes = ByteArray(0), headers = emptyMap(), finalUrl = url, err = "Blocked non-GitHub host")
        }
        return PhoneHttp.call(
            rawUrl = url,
            method = "GET",
            extraHeaders = buildHeaders(token),
            maxBytes = MAX_JSON_BYTES,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            cancelTag = "github_connector",
            allowPrivateLan = false
        )
    }

    private fun rateLimitErrorHint(resp: PhoneHttp.Resp, hasToken: Boolean): String {
        val bodyLow = resp.text.lowercase()
        return if (resp.code == 403 && (bodyLow.contains("rate limit") || resp.text.contains("API rate limit"))) {
            if (hasToken) "GitHub API rate limit reached (HTTP 403). Try again later."
            else "GitHub anonymous API rate limit reached (HTTP 403). Add an optional GitHub PAT in Drule Atelier -> Compute for 5,000 req/hr."
        } else if (resp.code == 401) {
            "GitHub authentication failed (HTTP 401). Check or clear your PAT in Drule Atelier -> Compute."
        } else if (resp.code == 404) {
            "Repository or resource not found (HTTP 404). Private repos require a PAT with repo scope."
        } else {
            "GitHub request failed (HTTP ${resp.code}): ${resp.err.ifBlank { resp.text.take(200) }}"
        }
    }

    fun testConnection(ctx: Context): Pair<Boolean, String> {
        val tok = loadToken(ctx)
        val hasTok = tok.isNotBlank()
        val url = if (hasTok) "https://api.github.com/user" else "https://api.github.com/rate_limit"
        val resp = apiGet(url, tok)
        if (!resp.ok) return false to rateLimitErrorHint(resp, hasTok)
        val map = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return false to "Invalid JSON from GitHub"
        return if (hasTok) {
            val login = HarnessCore.mapStr(map, "login").ifBlank { "authenticated" }
            val rate = apiGet("https://api.github.com/rate_limit", tok)
            val rem = extractCoreRateRemaining(rate.text)
            true to "Connected as @$login" + if (rem >= 0) " (API remaining: $rem)" else ""
        } else {
            val rem = extractCoreRateRemaining(resp.text)
            true to "Public access OK (no PAT)" + if (rem >= 0) " · anonymous remaining: $rem/hr" else ""
        }
    }

    private fun extractCoreRateRemaining(json: String): Int {
        val root = JsonCodec.parseOrNull(json) as? Map<*, *> ?: return -1
        val core = ((root["resources"] as? Map<*, *>)?.get("core") as? Map<*, *>)
            ?: (root["rate"] as? Map<*, *>)
            ?: return -1
        return (core["remaining"] as? Number)?.toInt() ?: -1
    }

    private fun htmlUnescape(s: String): String =
        s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
            .replace(Regex("""\s+"""), " ").trim()

    private fun webGet(url: String): PhoneHttp.Resp =
        PhoneHttp.call(
            rawUrl = url,
            method = "GET",
            extraHeaders = mapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 15) Drawork/1.5",
                "Accept" to "text/html,application/atom+xml,text/plain;q=0.9,*/*;q=0.8"
            ),
            maxBytes = 256_000L,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            cancelTag = "drule_github",
            allowPrivateLan = false
        )

    internal fun parseRepoHtmlSummary(slug: String, htmlText: String): String {
        val desc = Regex("""<meta[^>]+name="description"[^>]+content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(htmlText)?.groupValues?.getOrNull(1)
            ?: Regex("""<meta[^>]+property="og:description"[^>]+content="([^"]+)"""", RegexOption.IGNORE_CASE)
                .find(htmlText)?.groupValues?.getOrNull(1).orEmpty()
        val stars = Regex("""id="repo-stars-counter-star"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
            .find(htmlText)?.groupValues?.getOrNull(1)?.trim()
            ?: Regex("""([\d.,kKmM]+)\s+stars""", RegexOption.IGNORE_CASE)
                .find(htmlText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val forks = Regex("""id="repo-network-counter"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
            .find(htmlText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val issues = Regex("""id="issues-repo-tab-count"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
            .find(htmlText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val prs = Regex("""id="pull-requests-repo-tab-count"[^>]*>([^<]+)<""", RegexOption.IGNORE_CASE)
            .find(htmlText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val topics = Regex("""/topics/([a-z0-9\-]+)""", RegexOption.IGNORE_CASE)
            .findAll(htmlText).map { it.groupValues[1] }.distinct().take(8).toList()
        if (desc.isBlank() && stars.isBlank() && forks.isBlank() && !htmlText.contains(slug.substringAfter('/'), ignoreCase = true)) {
            return ""
        }
        return buildString {
            appendLine("GitHub Repository (no-API public page): $slug")
            if (desc.isNotBlank()) appendLine("Description: ${htmlUnescape(desc)}")
            val parts = listOfNotNull(
                stars.takeIf { it.isNotBlank() }?.let { "Stars: $it" },
                forks.takeIf { it.isNotBlank() }?.let { "Forks: $it" },
                issues.takeIf { it.isNotBlank() }?.let { "Open issues: $it" },
                prs.takeIf { it.isNotBlank() }?.let { "Open PRs: $it" }
            )
            if (parts.isNotEmpty()) appendLine(parts.joinToString(" · "))
            if (topics.isNotEmpty()) appendLine("Topics: ${topics.joinToString(", ")}")
            appendLine("URL: https://github.com/$slug")
        }.trim()
    }

    internal fun parseIssueOrPrHtmlList(slug: String, kind: String, htmlText: String, limit: Int): String {
        val seg = if (kind == "pulls") "pull" else "issues"
        val rx = Regex("""href="/${Regex.escape(slug)}/$seg/(\d+)"[^>]*>([^<]{2,140})</a>""", RegexOption.IGNORE_CASE)
        val seen = LinkedHashSet<String>()
        val rows = ArrayList<String>()
        for (m in rx.findAll(htmlText)) {
            val num = m.groupValues[1]
            val title = htmlUnescape(m.groupValues[2])
            if (title.isBlank() || title.matches(Regex("""^\d+$""")) || !seen.add(num)) continue
            rows.add("- #$num $title · https://github.com/$slug/$seg/$num")
            if (rows.size >= limit) break
        }
        if (rows.isEmpty()) return ""
        return "GitHub $kind in $slug (no-API public page, showing ${rows.size}):\n" + rows.joinToString("\n")
    }

    internal fun parseActionsHtmlSummary(slug: String, htmlText: String, limit: Int): String {
        val rx = Regex("""href="/${Regex.escape(slug)}/actions/runs/(\d+)"[^>]*>([^<]{2,120})</a>""", RegexOption.IGNORE_CASE)
        val seen = LinkedHashSet<String>()
        val rows = ArrayList<String>()
        for (m in rx.findAll(htmlText)) {
            val id = m.groupValues[1]
            val title = htmlUnescape(m.groupValues[2])
            if (title.isBlank() || !seen.add(id)) continue
            rows.add("- run #$id: $title · https://github.com/$slug/actions/runs/$id")
            if (rows.size >= limit) break
        }
        if (rows.isEmpty()) return ""
        return "GitHub Actions in $slug (no-API public page, showing ${rows.size}):\n" + rows.joinToString("\n")
    }

    internal fun parseSearchReposHtml(query: String, htmlText: String, limit: Int): String {
        val rx = Regex("""href="/([A-Za-z0-9_.\-]+/[A-Za-z0-9_.\-]+)"[^>]*>.*?<em|href="/([A-Za-z0-9_.\-]+/[A-Za-z0-9_.\-]+)"""" , RegexOption.IGNORE_CASE)
        val seen = LinkedHashSet<String>()
        val skipFirst = setOf("features", "topics", "marketplace", "explore", "settings", "orgs", "users", "login", "signup", "about", "pricing", "sponsors", "enterprise", "security", "search", "trending", "collections", "events", "notifications", "issues", "pulls", "codespaces")
        val rows = ArrayList<String>()
        for (m in rx.findAll(htmlText)) {
            val slug = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
            if (slug.isBlank() || slug.substringBefore('/').lowercase() in skipFirst || !seen.add(slug)) continue
            rows.add("- $slug · https://github.com/$slug")
            if (rows.size >= limit) break
        }
        if (rows.isEmpty()) return ""
        return "GitHub search for \"$query\" (no-API public page, ${rows.size}):\n" + rows.joinToString("\n")
    }

    fun repoInfo(ctx: Context?, rawRepo: String): String {
        val slug = parseRepoSlug(rawRepo.ifBlank { defaultRepo(ctx) })
            ?: return "ERROR: Invalid GitHub repo. Use owner/repo (e.g. bilimamaqiu/Drawork)."
        val tok = loadToken(ctx)
        val resp = apiGet("https://api.github.com/repos/$slug", tok)
        if (!resp.ok) {
            val page = webGet("https://github.com/$slug")
            if (page.ok) {
                val parsed = parseRepoHtmlSummary(slug, page.text)
                if (parsed.isNotBlank()) return parsed
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val m = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return "ERROR: Invalid JSON response"
        val lic = (m["license"] as? Map<*, *>)?.get("spdx_id")?.toString().orEmpty()
        val topics = (m["topics"] as? List<*>)?.mapNotNull { it?.toString() }?.take(8)?.joinToString(", ").orEmpty()
        return buildString {
            appendLine("GitHub Repository: ${HarnessCore.mapStr(m, "full_name", slug)}")
            HarnessCore.mapStr(m, "description").takeIf { it.isNotBlank() }?.let { appendLine("Description: $it") }
            appendLine("Visibility: ${if (HarnessCore.mapBool(m, "private", false)) "private" else "public"}")
            appendLine("Stars: ${HarnessCore.mapInt(m, "stargazers_count", 0)} · Forks: ${HarnessCore.mapInt(m, "forks_count", 0)} · Open issues+PRs: ${HarnessCore.mapInt(m, "open_issues_count", 0)} · Watchers: ${HarnessCore.mapInt(m, "subscribers_count", 0)}")
            appendLine("Default branch: ${HarnessCore.mapStr(m, "default_branch", "main")} · License: ${lic.ifBlank { "none" }}")
            appendLine("Language: ${HarnessCore.mapStr(m, "language", "n/a")} · Last push: ${HarnessCore.mapStr(m, "pushed_at")}")
            if (topics.isNotBlank()) appendLine("Topics: $topics")
            appendLine("URL: ${HarnessCore.mapStr(m, "html_url", "https://github.com/$slug")}")
        }.trim()
    }

    fun listIssues(ctx: Context?, rawRepo: String, state: String = "open", limit: Int = 10): String {
        val slug = parseRepoSlug(rawRepo.ifBlank { defaultRepo(ctx) })
            ?: return "ERROR: Invalid GitHub repo. Use owner/repo."
        val st = state.lowercase().takeIf { it in setOf("open", "closed", "all") } ?: "open"
        val lim = limit.coerceIn(1, 30)
        val tok = loadToken(ctx)
        val resp = apiGet("https://api.github.com/repos/$slug/issues?state=$st&per_page=${(lim * 2).coerceAtMost(60)}", tok)
        if (!resp.ok) {
            val page = webGet("https://github.com/$slug/issues?q=is%3Aissue+is%3A${if (st == "all") "open" else st}")
            if (page.ok) {
                val parsed = parseIssueOrPrHtmlList(slug, "issues", page.text, lim)
                if (parsed.isNotBlank()) return parsed
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val arr = JsonCodec.parseOrNull(resp.text) as? List<*> ?: return "ERROR: Invalid JSON array"
        val issues = arr.mapNotNull { it as? Map<*, *> }.filter { it["pull_request"] == null }.take(lim)
        if (issues.isEmpty()) return "No $st issues found in $slug."
        return buildString {
            appendLine("Issues in $slug ($st, showing ${issues.size}):")
            issues.forEach { itMap ->
                val num = HarnessCore.mapInt(itMap, "number", 0)
                val title = HarnessCore.mapStr(itMap, "title").take(120)
                val author = HarnessCore.mapStr(itMap["user"] as? Map<*, *>, "login")
                val labels = (itMap["labels"] as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.get("name")?.toString() }?.take(4)?.joinToString(",").orEmpty()
                val updated = HarnessCore.mapStr(itMap, "updated_at").take(10)
                val url = HarnessCore.mapStr(itMap, "html_url")
                appendLine("- #$num [${HarnessCore.mapStr(itMap, "state")}] $title (@$author, $updated${if (labels.isNotBlank()) ", labels: $labels" else ""}) $url")
            }
        }.trim()
    }

    fun listPrs(ctx: Context?, rawRepo: String, state: String = "open", limit: Int = 10): String {
        val slug = parseRepoSlug(rawRepo.ifBlank { defaultRepo(ctx) })
            ?: return "ERROR: Invalid GitHub repo. Use owner/repo."
        val st = state.lowercase().takeIf { it in setOf("open", "closed", "all") } ?: "open"
        val lim = limit.coerceIn(1, 30)
        val tok = loadToken(ctx)
        val resp = apiGet("https://api.github.com/repos/$slug/pulls?state=$st&per_page=$lim", tok)
        if (!resp.ok) {
            val page = webGet("https://github.com/$slug/pulls?q=is%3Apr+is%3A${if (st == "all") "open" else st}")
            if (page.ok) {
                val parsed = parseIssueOrPrHtmlList(slug, "pulls", page.text, lim)
                if (parsed.isNotBlank()) return parsed
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val arr = JsonCodec.parseOrNull(resp.text) as? List<*> ?: return "ERROR: Invalid JSON array"
        val prs = arr.mapNotNull { it as? Map<*, *> }.take(lim)
        if (prs.isEmpty()) return "No $st pull requests in $slug."
        return buildString {
            appendLine("Pull Requests in $slug ($st, showing ${prs.size}):")
            prs.forEach { pm ->
                val num = HarnessCore.mapInt(pm, "number", 0)
                val title = HarnessCore.mapStr(pm, "title").take(120)
                val draft = if (HarnessCore.mapBool(pm, "draft", false)) "draft/" else ""
                val merged = if (HarnessCore.mapStr(pm, "merged_at").isNotBlank()) "merged" else HarnessCore.mapStr(pm, "state")
                val author = HarnessCore.mapStr(pm["user"] as? Map<*, *>, "login")
                val url = HarnessCore.mapStr(pm, "html_url")
                appendLine("- #$num [$draft$merged] $title (@$author) $url")
            }
        }.trim()
    }

    fun listReleases(ctx: Context?, rawRepo: String, limit: Int = 6): String {
        val slug = parseRepoSlug(rawRepo.ifBlank { defaultRepo(ctx) })
            ?: return "ERROR: Invalid GitHub repo. Use owner/repo."
        val lim = limit.coerceIn(1, 20)
        val tok = loadToken(ctx)
        val resp = apiGet("https://api.github.com/repos/$slug/releases?per_page=$lim", tok)
        if (!resp.ok) {
            val atom = webGet("https://github.com/$slug/releases.atom")
            if (atom.ok && atom.text.contains("<entry>")) {
                return parseReleasesAtomSummary(slug, atom.text, lim)
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val arr = JsonCodec.parseOrNull(resp.text) as? List<*> ?: return "ERROR: Invalid JSON array"
        val rels = arr.mapNotNull { it as? Map<*, *> }.take(lim)
        if (rels.isEmpty()) return "No releases published in $slug."
        return buildString {
            appendLine("Releases in $slug (showing ${rels.size}):")
            rels.forEach { rm ->
                val tag = HarnessCore.mapStr(rm, "tag_name")
                val name = HarnessCore.mapStr(rm, "name", tag)
                val pub = HarnessCore.mapStr(rm, "published_at").take(10)
                val pre = if (HarnessCore.mapBool(rm, "prerelease", false)) " [prerelease]" else ""
                val assets = (rm["assets"] as? List<*>)?.mapNotNull { it as? Map<*, *> }.orEmpty()
                val totalDl = assets.sumOf { HarnessCore.mapInt(it, "download_count", 0).toLong() }
                val url = HarnessCore.mapStr(rm, "html_url")
                appendLine("- $tag ($name)$pre · $pub · ${assets.size} assets · $totalDl downloads · $url")
            }
        }.trim()
    }

    internal fun parseReleasesAtomSummary(slug: String, xml: String, limit: Int): String {
        val entries = Regex("""<entry>([\s\S]*?)</entry>""").findAll(xml).take(limit).toList()
        if (entries.isEmpty()) return "No releases found in $slug atom feed."
        return buildString {
            appendLine("Releases in $slug (via atom fallback, rate-limited API):")
            entries.forEach { m ->
                val body = m.groupValues[1]
                val title = Regex("""<title>([^<]+)</title>""").find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
                val updated = Regex("""<updated>([^<]+)</updated>""").find(body)?.groupValues?.getOrNull(1)?.take(10).orEmpty()
                val link = Regex("""<link[^>]*href="([^"]+)"""").find(body)?.groupValues?.getOrNull(1).orEmpty()
                appendLine("- $title · $updated · $link")
            }
        }.trim()
    }

    fun listCiRuns(ctx: Context?, rawRepo: String, limit: Int = 8): String {
        val slug = parseRepoSlug(rawRepo.ifBlank { defaultRepo(ctx) })
            ?: return "ERROR: Invalid GitHub repo. Use owner/repo."
        val lim = limit.coerceIn(1, 25)
        val tok = loadToken(ctx)
        val resp = apiGet("https://api.github.com/repos/$slug/actions/runs?per_page=$lim", tok)
        if (!resp.ok) {
            val page = webGet("https://github.com/$slug/actions")
            if (page.ok) {
                val parsed = parseActionsHtmlSummary(slug, page.text, lim)
                if (parsed.isNotBlank()) return parsed
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val root = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return "ERROR: Invalid JSON response"
        val runs = (root["workflow_runs"] as? List<*>)?.mapNotNull { it as? Map<*, *> }?.take(lim).orEmpty()
        if (runs.isEmpty()) return "No GitHub Actions runs found in $slug."
        return buildString {
            appendLine("GitHub Actions runs in $slug (showing ${runs.size}):")
            runs.forEach { rm ->
                val wf = HarnessCore.mapStr(rm, "name", "workflow")
                val runNum = HarnessCore.mapInt(rm, "run_number", 0)
                val status = HarnessCore.mapStr(rm, "status")
                val concl = HarnessCore.mapStr(rm, "conclusion").ifBlank { status }
                val branch = HarnessCore.mapStr(rm, "head_branch")
                val sha = HarnessCore.mapStr(rm, "head_sha").take(7)
                val title = HarnessCore.mapStr(rm, "display_title").take(80)
                val url = HarnessCore.mapStr(rm, "html_url")
                appendLine("- #$runNum [$concl] $wf ($branch@$sha) $title · $url")
            }
        }.trim()
    }

    fun readFile(ctx: Context?, rawRepo: String, path: String, ref: String = ""): String {
        val slug = parseRepoSlug(rawRepo.ifBlank { defaultRepo(ctx) })
            ?: return "ERROR: Invalid GitHub repo. Use owner/repo."
        val cleanPath = path.trim().replace('\\', '/').trimStart('/')
        if (cleanPath.isBlank() || cleanPath.contains("..")) return "ERROR: Invalid file path."
        val tok = loadToken(ctx)
        val encodedPath = cleanPath.split('/').joinToString("/") { URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val refQuery = ref.trim().takeIf { it.isNotBlank() }?.let { "?ref=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()
        val resp = apiGet("https://api.github.com/repos/$slug/contents/$encodedPath$refQuery", tok)
        if (!resp.ok) {
            val rawRef = ref.trim().ifBlank { "HEAD" }
            val rawResp = apiGet("https://raw.githubusercontent.com/$slug/${URLEncoder.encode(rawRef, "UTF-8")}/$encodedPath", "")
            if (rawResp.ok && rawResp.text.isNotBlank()) {
                val trunc = if (rawResp.text.length > MAX_FILE_UTF8_CHARS) rawResp.text.take(MAX_FILE_UTF8_CHARS) + "\n…[truncated]" else rawResp.text
                return "GitHub File $slug:$cleanPath${if (ref.isNotBlank()) "@$ref" else ""} (raw fallback)\n\n$trunc"
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val m = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return "ERROR: Path is a directory or unsupported payload."
        val enc = HarnessCore.mapStr(m, "encoding")
        val contentRaw = HarnessCore.mapStr(m, "content").replace("\n", "").replace("\r", "")
        if (enc != "base64" || contentRaw.isBlank()) {
            return "ERROR: File content unavailable or too large (size=${HarnessCore.mapInt(m, "size", 0)} bytes)."
        }
        val decoded = runCatching { String(Base64.decode(contentRaw, Base64.DEFAULT), Charsets.UTF_8) }
            .getOrElse { return "ERROR: Failed to decode base64 file content." }
        val truncated = if (decoded.length > MAX_FILE_UTF8_CHARS) decoded.take(MAX_FILE_UTF8_CHARS) + "\n…[truncated]" else decoded
        return "GitHub File $slug:$cleanPath${if (ref.isNotBlank()) "@$ref" else ""}\n\n$truncated"
    }

    fun search(ctx: Context?, query: String, type: String = "repositories", limit: Int = 8): String {
        val q = query.trim()
        if (q.isBlank()) return "ERROR: Search query is empty."
        val kind = type.lowercase().takeIf { it in setOf("repositories", "issues", "code") } ?: "repositories"
        val lim = limit.coerceIn(1, 20)
        val tok = loadToken(ctx)
        if (kind == "code" && tok.isBlank()) {
            return "ERROR: GitHub code search requires a PAT. Set one in Drule Atelier -> Compute or search repositories/issues instead."
        }
        val encodedQ = URLEncoder.encode(q, "UTF-8")
        val resp = apiGet("https://api.github.com/search/$kind?q=$encodedQ&per_page=$lim", tok)
        if (!resp.ok) {
            if (kind == "repositories") {
                val page = webGet("https://github.com/search?q=$encodedQ&type=repositories")
                if (page.ok) {
                    val parsed = parseSearchReposHtml(q, page.text, lim)
                    if (parsed.isNotBlank()) return parsed
                }
            }
            return "ERROR: ${rateLimitErrorHint(resp, tok.isNotBlank())}"
        }
        val root = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return "ERROR: Invalid JSON response"
        val items = (root["items"] as? List<*>)?.mapNotNull { it as? Map<*, *> }?.take(lim).orEmpty()
        if (items.isEmpty()) return "No GitHub $kind matched \"$q\"."
        return buildString {
            appendLine("GitHub $kind search for \"$q\" (${items.size}):")
            items.forEach { itMap ->
                when (kind) {
                    "repositories" -> {
                        val fn = HarnessCore.mapStr(itMap, "full_name")
                        val stars = HarnessCore.mapInt(itMap, "stargazers_count", 0)
                        val desc = HarnessCore.mapStr(itMap, "description").take(100)
                        appendLine("- $fn (★$stars) $desc · ${HarnessCore.mapStr(itMap, "html_url")}")
                    }
                    "issues" -> {
                        val num = HarnessCore.mapInt(itMap, "number", 0)
                        val title = HarnessCore.mapStr(itMap, "title").take(110)
                        appendLine("- #$num [${HarnessCore.mapStr(itMap, "state")}] $title · ${HarnessCore.mapStr(itMap, "html_url")}")
                    }
                    "code" -> {
                        val repo = HarnessCore.mapStr(itMap["repository"] as? Map<*, *>, "full_name")
                        val path = HarnessCore.mapStr(itMap, "path")
                        appendLine("- $repo:$path · ${HarnessCore.mapStr(itMap, "html_url")}")
                    }
                }
            }
        }.trim()
    }

    fun notifications(ctx: Context?, limit: Int = 10): String {
        val tok = loadToken(ctx)
        if (tok.isBlank()) {
            return "ERROR: GitHub notifications require a PAT with notifications scope (set in Drule Atelier -> Compute)."
        }
        val lim = limit.coerceIn(1, 25)
        val resp = apiGet("https://api.github.com/notifications?per_page=$lim", tok)
        if (!resp.ok) return "ERROR: ${rateLimitErrorHint(resp, true)}"
        val arr = JsonCodec.parseOrNull(resp.text) as? List<*> ?: return "ERROR: Invalid JSON array"
        val items = arr.mapNotNull { it as? Map<*, *> }.take(lim)
        if (items.isEmpty()) return "No unread GitHub notifications."
        return buildString {
            appendLine("Unread GitHub notifications (${items.size}):")
            items.forEach { nm ->
                val repo = HarnessCore.mapStr(nm["repository"] as? Map<*, *>, "full_name")
                val subj = nm["subject"] as? Map<*, *>
                val title = HarnessCore.mapStr(subj, "title").take(110)
                val type = HarnessCore.mapStr(subj, "type")
                val reason = HarnessCore.mapStr(nm, "reason")
                appendLine("- [$repo · $type/$reason] $title")
            }
        }.trim()
    }

    /** Produces a compact, deterministic fingerprint snapshot for Drule background watchers. */
    fun fetchWatcherSnapshot(ctx: Context?, rawUrl: String): String {
        val (slug, kind) = parseWatcherTarget(rawUrl) ?: return ""
        return when (kind) {
            "releases" -> listReleases(ctx, slug, limit = 3)
            "ci" -> listCiRuns(ctx, slug, limit = 5)
            "issues" -> listIssues(ctx, slug, state = "open", limit = 6)
            "prs" -> listPrs(ctx, slug, state = "open", limit = 6)
            else -> repoInfo(ctx, slug)
        }.takeIf { !it.startsWith("ERROR:") }.orEmpty()
    }
}
