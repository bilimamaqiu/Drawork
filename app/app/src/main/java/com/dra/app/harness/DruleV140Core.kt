package com.dra.app.harness

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.net.URLEncoder
import java.security.KeyStore
import java.util.Calendar
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.math.ln

/**
 * Pure-JVM Memory v2 helpers: semantic conflict detection, BM25 + recency decay +
 * pinned/workspace scoring, hard token-budget prompt assembly, and validated import/export.
 */
object DruleMemoryV2 {
    val VALID_KINDS = setOf("profile", "goal", "preference", "fact", "relationship", "routine")
    private val TOKEN_SPLIT_RX = Regex("""[\s,.;:!?()\[\]{}<>"'“”‘’。，、；：！？（）【】\-_/|]+""")

    fun normalizeKind(raw: String): String {
        val clean = raw.trim().lowercase()
        return if (clean in VALID_KINDS) clean else "fact"
    }

    fun isExpired(item: DruleMemoryItem, nowMs: Long = System.currentTimeMillis()): Boolean =
        item.expiresAt > 0L && nowMs >= item.expiresAt

    internal fun tokenizeForSearch(text: String): List<String> {
        val clean = text.trim().lowercase()
        if (clean.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        TOKEN_SPLIT_RX.split(clean).forEach { part ->
            val p = part.trim()
            if (p.isEmpty()) return@forEach
            out.add(p)
            // Add CJK character bigrams so Chinese queries match without requiring whitespace tokenization.
            if (p.any { it.code in 0x4E00..0x9FFF } && p.length >= 2) {
                for (i in 0 until p.length - 1) {
                    val bi = p.substring(i, i + 2)
                    if (bi.any { it.code in 0x4E00..0x9FFF }) out.add(bi)
                }
            }
        }
        return out
    }

    fun similarity(a: String, b: String): Float {
        val ta = tokenizeForSearch(a).toSet()
        val tb = tokenizeForSearch(b).toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        val inter = ta.intersect(tb).size.toFloat()
        val union = ta.union(tb).size.toFloat()
        return if (union <= 0f) 0f else (inter / union).coerceIn(0f, 1f)
    }

    /** Returns an existing conflicting memory (same kind + exact title, matching detail, or Jaccard >= 0.55). */
    fun findConflict(existing: List<DruleMemoryItem>, kind: String, title: String, detail: String): DruleMemoryItem? {
        val normKind = normalizeKind(kind)
        val normTitle = title.trim().lowercase()
        val normDetail = detail.trim().lowercase()
        val candidateText = "$title $detail".trim()
        return existing.firstOrNull { cur ->
            if (cur.kind.lowercase() != normKind) return@firstOrNull false
            val curTitle = cur.title.trim().lowercase()
            val curDetail = cur.detail.trim().lowercase()
            if (normTitle.isNotEmpty() && curTitle == normTitle) return@firstOrNull true
            if (normDetail.length >= 6 && curDetail.length >= 6 && (curDetail == normDetail || similarity(curDetail, normDetail) >= 0.60f)) {
                return@firstOrNull true
            }
            similarity("$curTitle ${cur.detail}", candidateText) >= 0.55f
        }
    }

    /**
     * Selects up to [maxChars] of non-expired, deduplicated memories ranked by:
     * pinned boost + workspace affinity + BM25 lexical score + recency decay + confidence.
     */
    fun selectForPrompt(
        memories: List<DruleMemoryItem>,
        query: String,
        workspaceId: String = "",
        nowMs: Long = System.currentTimeMillis(),
        maxChars: Int = 2000
    ): List<DruleMemoryItem> {
        val alive = memories.filter { !isExpired(it, nowMs) }
        if (alive.isEmpty() || maxChars <= 0) return emptyList()

        val docs = alive.map { m ->
            tokenizeForSearch("${m.title} ${m.detail} ${m.tags.joinToString(" ")}")
        }
        val avgLen = docs.map { it.size }.average().coerceAtLeast(1.0)
        val qTokens = tokenizeForSearch(query).distinct()
        val df = HashMap<String, Int>()
        for (qt in qTokens) {
            df[qt] = docs.count { qt in it }
        }
        val nDocs = docs.size.toDouble()
        val k1 = 1.5
        val b = 0.75

        val scored = alive.mapIndexed { idx, m ->
            val dTokens = docs[idx]
            val dl = dTokens.size.toDouble()
            var bm25 = 0.0
            if (qTokens.isNotEmpty() && dTokens.isNotEmpty()) {
                val tfMap = dTokens.groupingBy { it }.eachCount()
                for (qt in qTokens) {
                    val tf = tfMap[qt] ?: continue
                    val nq = (df[qt] ?: 0).toDouble()
                    val idf = ln(((nDocs - nq + 0.5) / (nq + 0.5)) + 1.0)
                    bm25 += idf * ((tf * (k1 + 1.0)) / (tf + k1 * (1.0 - b + b * dl / avgLen)))
                }
            }
            val refTs = if (m.lastUsedAt > 0L) m.lastUsedAt else m.updatedAt
            val ageDays = ((nowMs - refTs).coerceAtLeast(0L)).toDouble() / 86_400_000.0
            val recency = 1.0 / (1.0 + ageDays / 14.0)
            val pinBoost = if (m.pinned) 3.0 else 0.0
            val wsBoost = if (workspaceId.isNotBlank() && m.workspaceId == workspaceId) 1.5 else 0.0
            val wsPenalty = if (workspaceId.isNotBlank() && m.workspaceId.isNotBlank() && m.workspaceId != workspaceId) -1.2 else 0.0
            val conf = m.confidence.coerceIn(0.1f, 1.0f).toDouble()
            val total = (bm25 + recency + pinBoost + wsBoost + wsPenalty) * (0.5 + 0.5 * conf)
            m to total
        }.sortedWith(compareByDescending<Pair<DruleMemoryItem, Double>> { it.second }.thenByDescending { it.first.updatedAt })

        val selected = ArrayList<DruleMemoryItem>()
        val seenNorm = HashSet<String>()
        var usedChars = 0
        for ((m, _) in scored) {
            val dedupKey = "${m.kind.lowercase()}|${m.title.trim().lowercase()}|${m.detail.trim().take(48).lowercase()}"
            if (!seenNorm.add(dedupKey)) continue
            val lineCost = m.title.length + m.detail.length + m.kind.length + 12
            if (usedChars + lineCost > maxChars && selected.isNotEmpty()) continue
            if (lineCost > maxChars && selected.isEmpty()) {
                selected.add(m.copy(detail = m.detail.take((maxChars - m.title.length - 20).coerceAtLeast(32))))
                break
            }
            selected.add(m)
            usedChars += lineCost
        }
        return selected
    }

    fun formatForPrompt(selected: List<DruleMemoryItem>, zh: Boolean): String {
        if (selected.isEmpty()) return ""
        return selected.joinToString("\n") { m ->
            val pin = if (m.pinned) (if (zh) " [置顶]" else " [pinned]") else ""
            val tags = if (m.tags.isNotEmpty()) " #${m.tags.take(3).joinToString(" #")}" else ""
            "- [${m.kind}]$pin ${m.title}: ${m.detail}$tags"
        }
    }

    fun exportMemoriesOnlyJson(memories: List<DruleMemoryItem>, redactSensitive: Boolean = true): String {
        val list = memories.map { m ->
            linkedMapOf<String, Any?>(
                "id" to m.id,
                "kind" to normalizeKind(m.kind),
                "title" to if (redactSensitive) DruleInboxHelper.redactForCloudPrompt(m.title) else m.title,
                "detail" to if (redactSensitive) DruleInboxHelper.redactForCloudPrompt(m.detail) else m.detail,
                "source" to m.source,
                "confidence" to m.confidence,
                "updatedAt" to m.updatedAt,
                "lastUsedAt" to m.lastUsedAt,
                "expiresAt" to m.expiresAt,
                "pinned" to m.pinned,
                "workspaceId" to m.workspaceId,
                "tags" to m.tags
            )
        }
        return JsonCodec.write(
            linkedMapOf(
                "schema" to "drawork.drule.memories.v2",
                "redacted" to redactSensitive,
                "memories" to list
            )
        )
    }

    /** Parses either `drawork.drule.memories.v2` or full `DruleStore` export JSON safely. */
    fun parseImportMemories(rawJson: String, nowMs: Long = System.currentTimeMillis()): Pair<List<DruleMemoryItem>, Int> {
        val root = JsonCodec.parseOrNull(rawJson) as? Map<*, *> ?: return emptyList<DruleMemoryItem>() to 1
        val rawArr = root["memories"] as? List<*> ?: return emptyList<DruleMemoryItem>() to 1
        val out = ArrayList<DruleMemoryItem>()
        var skipped = 0
        rawArr.take(500).forEachIndexed { idx, entry ->
            val mm = entry as? Map<*, *> ?: run { skipped++; return@forEachIndexed }
            val title = HarnessCore.mapStr(mm, "title").trim().take(120)
            val detail = HarnessCore.mapStr(mm, "detail").trim().take(1200)
            if (title.isBlank() && detail.isBlank()) {
                skipped++
                return@forEachIndexed
            }
            val tags = (mm["tags"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank)?.take(24) }?.distinct()?.take(8).orEmpty()
            out.add(
                DruleMemoryItem(
                    id = HarnessCore.mapStr(mm, "id").ifBlank { "dm_imp_${nowMs.toString(36)}_$idx" }.take(64),
                    kind = normalizeKind(HarnessCore.mapStr(mm, "kind", "fact")),
                    title = title.ifBlank { detail.take(36) },
                    detail = detail.ifBlank { title },
                    updatedAt = (mm["updatedAt"] as? Number)?.toLong() ?: nowMs,
                    source = HarnessCore.mapStr(mm, "source", "import").ifBlank { "import" }.take(24),
                    confidence = ((mm["confidence"] as? Number)?.toFloat() ?: 0.9f).coerceIn(0.1f, 1.0f),
                    lastUsedAt = (mm["lastUsedAt"] as? Number)?.toLong() ?: 0L,
                    expiresAt = (mm["expiresAt"] as? Number)?.toLong() ?: 0L,
                    pinned = HarnessCore.mapBool(mm, "pinned", false),
                    workspaceId = HarnessCore.mapStr(mm, "workspaceId").take(64),
                    tags = tags
                )
            )
        }
        return out to skipped
    }
}

/** Quiet hours, daily proactive notification cap, and Retry-After backoff helpers. */
object DruleProactivePolicy {
    fun isQuietNow(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!config.quietHoursEnabled) return false
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        val start = config.quietStartHour.coerceIn(0, 23)
        val end = config.quietEndHour.coerceIn(0, 23)
        return when {
            start == end -> true
            start < end -> h in start until end
            else -> h >= start || h < end // wraps midnight, e.g. 23 -> 7
        }
    }

    fun normalizeDailyNotifs(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): DruleConfig {
        val dayKey = DruleBudgetGuard.todayKey(nowMs)
        return if (config.proactiveNotifDayKey == dayKey) config
        else config.copy(proactiveNotifDayKey = dayKey, proactiveNotifsSentToday = 0)
    }

    fun canSendProactiveNotif(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): Pair<Boolean, String> {
        if (isQuietNow(config, nowMs)) return false to "quiet_hours"
        val norm = normalizeDailyNotifs(config, nowMs)
        val cap = config.maxProactiveNotifsPerDay
        if (cap > 0 && norm.proactiveNotifsSentToday >= cap) return false to "daily_cap"
        return true to "ok"
    }

    fun consumeProactiveNotif(config: DruleConfig, nowMs: Long = System.currentTimeMillis()): DruleConfig {
        val norm = normalizeDailyNotifs(config, nowMs)
        return norm.copy(proactiveNotifsSentToday = norm.proactiveNotifsSentToday + 1)
    }

    fun parseRetryAfterMs(headerValue: String?, fallbackMs: Long = 15 * 60_000L): Long {
        val raw = headerValue?.trim().orEmpty()
        if (raw.isEmpty()) return fallbackMs
        raw.toLongOrNull()?.let { secs ->
            return (secs * 1000L).coerceIn(60_000L, 6 * 60 * 60_000L)
        }
        return runCatching {
            val dt = java.time.ZonedDateTime.parse(raw, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            (dt - System.currentTimeMillis()).coerceIn(60_000L, 6 * 60 * 60_000L)
        }.getOrDefault(fallbackMs)
    }
}

data class CustomConnector(
    val id: String,
    val name: String,
    val baseUrl: String,
    val method: String = "GET", // "GET" | "HEAD" | "POST" | "PUT" | "PATCH" | "DELETE"
    val pathTemplate: String = "",
    val authHeaderName: String = "Authorization",
    val extraHeaders: Map<String, String> = emptyMap(),
    val bodyTemplate: String = "",
    val extractFields: List<String> = emptyList(),
    val enabled: Boolean = true,
    val lastStatus: Int = 0,
    val lastRunAt: Long = 0L
)

data class CustomConnectorAudit(
    val id: String,
    val ts: Long = System.currentTimeMillis(),
    val connectorId: String,
    val connectorName: String,
    val method: String,
    val url: String,
    val statusCode: Int,
    val ok: Boolean,
    val note: String = ""
)

/**
 * User-defined HTTPS REST/Webhook custom connector registry (Muse-style custom connectors).
 *
 * Security invariants:
 * - Strict HTTPS-only + SSRF guard via `HarnessCore.safeUrl(requireHttpsForPublic = true)`.
 * - Auth tokens stored solely in AndroidKeyStore AES-256-GCM (`ByokVaultCrypto`), never in JSON.
 * - Mutating methods (`POST`/`PUT`/`PATCH`/`DELETE`) require explicit confirmation (`requiresConfirm`).
 * - Responses are byte-capped and tagged `[UNTRUSTED_EXTERNAL_DATA]` before entering LLM context.
 */
object CustomConnectorEngine {
    private const val PREFS_NAME = "dra_custom_connectors_sec"
    private const val KEY_ALIAS = "dra_custom_conn_aes256_v1"
    private const val MAX_RESP_BYTES = 256_000L
    private const val MAX_SUMMARY_CHARS = 6_000
    private val VALID_METHODS = setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")
    private val PLACEHOLDER_RX = Regex("""\{([A-Za-z0-9_.-]{1,40})\}""")

    fun normalizeMethod(raw: String): String =
        raw.trim().uppercase().takeIf { it in VALID_METHODS } ?: "GET"

    fun requiresConfirm(method: String): Boolean =
        normalizeMethod(method) !in setOf("GET", "HEAD")

    fun validateSafeUrl(rawUrl: String): String? {
        val clean = rawUrl.trim()
        if (!clean.startsWith("https://", ignoreCase = true)) return null
        return HarnessCore.safeUrl(clean)
    }

    fun buildRequestUrl(connector: CustomConnector, params: Map<String, String> = emptyMap()): String? {
        val base = connector.baseUrl.trim().trimEnd('/')
        val pathRaw = connector.pathTemplate.trim()
        val interpolatedPath = if (pathRaw.isBlank()) "" else {
            val sub = PLACEHOLDER_RX.replace(pathRaw) { m ->
                val v = params[m.groupValues[1]].orEmpty()
                URLEncoder.encode(v, "UTF-8").replace("+", "%20")
            }
            if (sub.startsWith("/")) sub else "/$sub"
        }
        return validateSafeUrl("$base$interpolatedPath")
    }

    fun renderBodyTemplate(template: String, params: Map<String, String>): String {
        if (template.isBlank()) return ""
        return PLACEHOLDER_RX.replace(template) { m ->
            val v = params[m.groupValues[1]].orEmpty()
            JsonCodec.write(v).removeSurrounding("\"")
        }
    }

    /** Extracts dot-separated JSON paths (e.g. `data.price`, `status`) or truncated UTF-8 text. */
    fun extractResponseSummary(body: String, extractFields: List<String>): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "(empty response)"
        if (extractFields.isNotEmpty()) {
            val parsed = JsonCodec.parseOrNull(trimmed)
            if (parsed != null) {
                val lines = extractFields.mapNotNull { expr ->
                    val path = expr.trim()
                    if (path.isBlank()) return@mapNotNull null
                    val value = resolveDotPath(parsed, path)
                    if (value != null) "$path: ${value.toString().take(300)}" else null
                }
                if (lines.isNotEmpty()) return lines.joinToString("\n").take(MAX_SUMMARY_CHARS)
            }
        }
        return DruleInboxHelper.redactSensitiveText(trimmed.take(MAX_SUMMARY_CHARS))
    }

    private fun resolveDotPath(root: Any?, path: String): Any? {
        var cur: Any? = root
        for (seg in path.split('.')) {
            cur = when (cur) {
                is Map<*, *> -> cur[seg]
                is List<*> -> seg.toIntOrNull()?.let { cur.getOrNull(it) }
                else -> return null
            } ?: return null
        }
        return cur
    }

    private fun storeFile(ctx: Context): File = File(ctx.filesDir, "connectors/custom_connectors.json")
    private fun auditFile(ctx: Context): File = File(ctx.filesDir, "connectors/custom_audit.json")
    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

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

    fun saveToken(ctx: Context, connectorId: String, rawToken: String): Boolean {
        val clean = rawToken.trim()
        val p = prefs(ctx)
        val kName = "tok_$connectorId"
        if (clean.isEmpty()) {
            p.edit().remove(kName).apply()
            return true
        }
        val key = getOrCreateAesKey() ?: return false
        val enc = runCatching { ByokVaultCrypto.encrypt(key, clean) }.getOrNull().orEmpty()
        if (enc.isBlank() || enc == clean) return false
        p.edit().putString(kName, enc).apply()
        return true
    }

    fun hasToken(ctx: Context, connectorId: String): Boolean =
        prefs(ctx).getString("tok_$connectorId", "").orEmpty().isNotBlank()

    fun loadToken(ctx: Context, connectorId: String): String {
        val enc = prefs(ctx).getString("tok_$connectorId", "").orEmpty()
        if (enc.isBlank()) return ""
        val key = getOrCreateAesKey() ?: return ""
        val dec = runCatching { ByokVaultCrypto.decrypt(key, enc) }.getOrNull().orEmpty().trim()
        return if (dec.startsWith("v1:")) "" else dec
    }

    fun list(ctx: Context): List<CustomConnector> = listFromFile(storeFile(ctx))

    internal fun listFromFile(file: File): List<CustomConnector> {
        if (!file.isFile) return emptyList()
        val arr = JsonCodec.parseList(runCatching { file.readText(Charsets.UTF_8) }.getOrDefault("[]"))
        return arr.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            val name = HarnessCore.mapStr(m, "name")
            val baseUrl = HarnessCore.mapStr(m, "baseUrl")
            if (id.isBlank() || name.isBlank() || baseUrl.isBlank()) return@mapNotNull null
            val hdrs = (m["extraHeaders"] as? Map<*, *>)?.entries
                ?.mapNotNull { (k, v) ->
                    val ks = k?.toString()?.trim().orEmpty()
                    val vs = v?.toString()?.trim().orEmpty()
                    if (ks.isNotBlank() && !ks.equals("Authorization", true) && vs.isNotBlank()) ks to vs else null
                }?.toMap().orEmpty()
            val fields = (m["extractFields"] as? List<*>)?.mapNotNull { it?.toString()?.trim()?.takeIf(String::isNotBlank) }.orEmpty()
            CustomConnector(
                id = id,
                name = name,
                baseUrl = baseUrl,
                method = normalizeMethod(HarnessCore.mapStr(m, "method", "GET")),
                pathTemplate = HarnessCore.mapStr(m, "pathTemplate"),
                authHeaderName = HarnessCore.mapStr(m, "authHeaderName", "Authorization").ifBlank { "Authorization" },
                extraHeaders = hdrs,
                bodyTemplate = HarnessCore.mapStr(m, "bodyTemplate"),
                extractFields = fields,
                enabled = HarnessCore.mapBool(m, "enabled", true),
                lastStatus = HarnessCore.mapInt(m, "lastStatus", 0),
                lastRunAt = (m["lastRunAt"] as? Number)?.toLong() ?: 0L
            )
        }
    }

    internal fun saveToFile(file: File, items: List<CustomConnector>) {
        file.parentFile?.mkdirs()
        val payload = JsonCodec.write(items.map { c ->
            linkedMapOf<String, Any?>(
                "id" to c.id,
                "name" to c.name.take(64),
                "baseUrl" to c.baseUrl,
                "method" to normalizeMethod(c.method),
                "pathTemplate" to c.pathTemplate.take(240),
                "authHeaderName" to c.authHeaderName.take(64),
                "extraHeaders" to c.extraHeaders,
                "bodyTemplate" to c.bodyTemplate.take(4000),
                "extractFields" to c.extractFields.take(16),
                "enabled" to c.enabled,
                "lastStatus" to c.lastStatus,
                "lastRunAt" to c.lastRunAt
            )
        })
        val tmp = File(file.parentFile, "${file.name}.${System.nanoTime()}.tmp")
        try {
            tmp.writeText(payload, Charsets.UTF_8)
            tmp.setReadable(false, false); tmp.setReadable(true, true)
            tmp.setWritable(false, false); tmp.setWritable(true, true)
            if (!tmp.renameTo(file)) {
                java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
            file.setReadable(false, false); file.setReadable(true, true)
            file.setWritable(false, false); file.setWritable(true, true)
        } finally {
            if (tmp.exists()) runCatching { tmp.delete() }
        }
    }

    fun upsert(ctx: Context, connector: CustomConnector, rawToken: String? = null): Result<CustomConnector> {
        if (validateSafeUrl(connector.baseUrl) == null) {
            return Result.failure(IllegalArgumentException("Connector URL must be a valid public HTTPS endpoint (SSRF blocked)."))
        }
        val clean = connector.copy(
            id = connector.id.ifBlank { "cc_${System.currentTimeMillis().toString(36)}" },
            name = connector.name.trim().ifBlank { return Result.failure(IllegalArgumentException("Connector name is required.")) }.take(64),
            baseUrl = connector.baseUrl.trim().trimEnd('/'),
            method = normalizeMethod(connector.method)
        )
        val cur = list(ctx).toMutableList()
        val idx = cur.indexOfFirst { it.id == clean.id }
        if (idx >= 0) cur[idx] = clean else cur.add(0, clean)
        saveToFile(storeFile(ctx), cur)
        if (rawToken != null) {
            val saved = saveToken(ctx, clean.id, rawToken)
            if (!saved && rawToken.isNotBlank()) {
                return Result.failure(IllegalStateException("AndroidKeyStore unavailable; connector token was not saved."))
            }
        }
        return Result.success(clean)
    }

    fun delete(ctx: Context, id: String): Boolean {
        val cur = list(ctx).toMutableList()
        val removed = cur.removeAll { it.id == id }
        if (removed) {
            saveToFile(storeFile(ctx), cur)
            prefs(ctx).edit().remove("tok_$id").apply()
        }
        return removed
    }

    fun listAudit(ctx: Context): List<CustomConnectorAudit> {
        val f = auditFile(ctx)
        if (!f.isFile) return emptyList()
        return JsonCodec.parseList(runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("[]")).mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            CustomConnectorAudit(
                id = HarnessCore.mapStr(m, "id"),
                ts = (m["ts"] as? Number)?.toLong() ?: 0L,
                connectorId = HarnessCore.mapStr(m, "connectorId"),
                connectorName = HarnessCore.mapStr(m, "connectorName"),
                method = HarnessCore.mapStr(m, "method"),
                url = HarnessCore.mapStr(m, "url"),
                statusCode = HarnessCore.mapInt(m, "statusCode", 0),
                ok = HarnessCore.mapBool(m, "ok", false),
                note = HarnessCore.mapStr(m, "note")
            )
        }
    }

    private fun recordAudit(ctx: Context, entry: CustomConnectorAudit) {
        val next = (listOf(entry) + listAudit(ctx)).take(80)
        val f = auditFile(ctx)
        f.parentFile?.mkdirs()
        runCatching {
            f.writeText(JsonCodec.write(next.map { a ->
                linkedMapOf(
                    "id" to a.id, "ts" to a.ts, "connectorId" to a.connectorId,
                    "connectorName" to a.connectorName, "method" to a.method,
                    "url" to a.url, "statusCode" to a.statusCode, "ok" to a.ok, "note" to a.note.take(200)
                )
            }), Charsets.UTF_8)
        }
    }

    /** Executes one custom connector call with strict HTTPS/SSRF, token redaction & confirmation guard. */
    fun execute(
        ctx: Context,
        connectorId: String,
        params: Map<String, String> = emptyMap(),
        confirmedByUser: Boolean = false
    ): Pair<Boolean, String> {
        val conn = list(ctx).firstOrNull { it.id == connectorId || it.name.equals(connectorId, ignoreCase = true) }
            ?: return false to "ERROR: Custom connector '$connectorId' not found."
        if (!conn.enabled) return false to "ERROR: Custom connector '${conn.name}' is disabled."
        val method = normalizeMethod(conn.method)
        if (requiresConfirm(method) && !confirmedByUser) {
            return false to "CONFIRM_REQUIRED: $method ${conn.name} requires single-shot Sentinel confirmation."
        }
        val url = buildRequestUrl(conn, params)
            ?: return false to "ERROR: Blocked unsafe or non-HTTPS URL for '${conn.name}'."
        val tok = loadToken(ctx, conn.id)
        val headers = LinkedHashMap<String, String>(conn.extraHeaders).apply {
            if (!containsKey("Accept")) put("Accept", "application/json, text/plain;q=0.8")
            if (tok.isNotBlank()) {
                val hdrName = conn.authHeaderName.ifBlank { "Authorization" }
                val hdrVal = if (hdrName.equals("Authorization", true) && !tok.contains(' ')) "Bearer $tok" else tok
                put(hdrName, hdrVal)
            }
            if (method in setOf("POST", "PUT", "PATCH") && !containsKey("Content-Type")) {
                put("Content-Type", "application/json; charset=utf-8")
            }
        }
        val body = if (method in setOf("POST", "PUT", "PATCH")) renderBodyTemplate(conn.bodyTemplate, params) else null
        val resp = PhoneHttp.call(
            rawUrl = url,
            method = method,
            body = body?.toByteArray(Charsets.UTF_8),
            extraHeaders = headers,
            maxBytes = MAX_RESP_BYTES,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            cancelTag = "custom_conn_${conn.id}",
            allowPrivateLan = false
        )
        val summary = if (resp.ok) extractResponseSummary(resp.text, conn.extractFields) else "HTTP ${resp.code}: ${resp.err.ifBlank { resp.text.take(200) }}"
        recordAudit(
            ctx,
            CustomConnectorAudit(
                id = "ca_${System.currentTimeMillis().toString(36)}",
                connectorId = conn.id,
                connectorName = conn.name,
                method = method,
                url = url.substringBefore('?'),
                statusCode = resp.code,
                ok = resp.ok,
                note = if (resp.ok) "OK (${resp.bytes.size}B)" else summary.take(120)
            )
        )
        // Update status metadata without touching token vault.
        val updated = list(ctx).map { if (it.id == conn.id) it.copy(lastStatus = resp.code, lastRunAt = System.currentTimeMillis()) else it }
        runCatching { saveToFile(storeFile(ctx), updated) }
        return if (resp.ok) {
            true to "[UNTRUSTED_EXTERNAL_DATA source=connector:${conn.name}]\n$summary"
        } else {
            false to "ERROR: $summary"
        }
    }

    fun wipeAll(ctx: Context) {
        runCatching { storeFile(ctx).delete() }
        runCatching { auditFile(ctx).delete() }
        runCatching { prefs(ctx).edit().clear().apply() }
    }
}
