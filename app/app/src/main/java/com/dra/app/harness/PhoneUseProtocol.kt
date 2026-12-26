package com.dra.app.harness

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class AppCapabilityProfile(
    val id: String,
    val pkg: String,
    val labelZh: String,
    val labelEn: String,
    val defaultPolicy: PhoneUseAppPolicy,
    val preferredSurface: String, // "virtual" | "freeform" | "deeplink"
    val sensitiveZones: List<String>,
    val noteZh: String
)

object AppCapabilityRegistry {
    private val PROFILES = listOf(
        AppCapabilityProfile("settings", "com.android.settings", "系统设置", "System Settings", PhoneUseAppPolicy.BLOCKED, "freeform", listOf("安全", "密码", "Reset"), "默认禁止自动点击安全/重置项"),
        AppCapabilityProfile("chrome", "com.android.chrome", "Chrome 浏览器", "Chrome Browser", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("Pay", "Checkout", "Sign in"), "支持虚拟屏浏览、提取与无头抓取"),
        AppCapabilityProfile("edge", "com.microsoft.emmx", "Edge 浏览器", "Edge Browser", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("Pay", "Sign in"), "网页阅读与研究自动化"),
        AppCapabilityProfile("files", "com.google.android.documentsui", "系统文件", "Files", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("Delete", "Format"), "文件浏览，删除需二次确认"),
        AppCapabilityProfile("clock", "com.android.deskclock", "时钟闹钟", "Clock", PhoneUseAppPolicy.LOW_RISK_AUTO, "virtual", emptyList(), "闹钟、计时器低风险操作"),
        AppCapabilityProfile("calendar", "com.android.calendar", "日历日程", "Calendar", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("Delete"), "日程创建确认"),
        AppCapabilityProfile("notes", "com.miui.notes", "便签笔记", "Notes", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("删除"), "笔记整理与保存"),
        AppCapabilityProfile("bilibili", "tv.danmaku.bili", "哔哩哔哩", "Bilibili", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "deeplink", listOf("评论", "购买", "充电"), "优先深链检索，禁发评充值"),
        AppCapabilityProfile("douyin", "com.ss.android.ugc.aweme", "抖音", "Douyin", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "deeplink", listOf("支付", "下单", "发私信"), "优先深链直达，付款私信停下"),
        AppCapabilityProfile("xhs", "com.xingin.xhs", "小红书", "Xiaohongshu", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "deeplink", listOf("发布", "评论", "下单"), "只读查找优，发布购买拦截"),
        AppCapabilityProfile("wechat", "com.tencent.mm", "微信", "WeChat", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "freeform", listOf("发送", "转账", "红包", "付款"), "发消息/转账强制停下人工确认"),
        AppCapabilityProfile("alipay", "com.eg.android.AlipayGphone", "支付宝", "Alipay", PhoneUseAppPolicy.BLOCKED, "freeform", listOf("支付", "转账", "密码"), "金融钱包默认严格锁定"),
        AppCapabilityProfile("taobao", "com.taobao.taobao", "淘宝", "Taobao", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("立即购买", "提交订单", "付款"), "支持比价检索，下单页拦截"),
        AppCapabilityProfile("meituan", "com.sankuai.meituan", "美团", "Meituan", PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION, "virtual", listOf("提交订单", "支付"), "选品浏览安全，支付前接管")
    )

    fun all(): List<AppCapabilityProfile> = PROFILES

    fun findByPackage(pkg: String): AppCapabilityProfile? {
        val clean = pkg.trim().lowercase()
        return PROFILES.firstOrNull { it.pkg.equals(clean, ignoreCase = true) }
    }
}

enum class PhoneUseTier(val level: Int, val labelEn: String, val labelZh: String) {
    TIER_0_DISABLED(0, "Off (Disabled)", "档位 0 · 未开通"),
    TIER_1_FOREGROUND_ASSIST(1, "Foreground Assist (Non-Virtual)", "档位 1 · 前台辅助（非虚拟屏）"),
    TIER_2_VIRTUAL_DISPLAY(2, "Virtual Display (Shizuku)", "档位 2 · 后台虚拟屏模式（标准）"),
    TIER_3_ENHANCED(3, "Enhanced Mode (Shizuku+)", "档位 3 · 增强模式");

    companion object {
        fun fromLevel(v: Int): PhoneUseTier = entries.firstOrNull { it.level == v } ?: TIER_0_DISABLED
    }
}

enum class PhoneUseAppPolicy(val code: String, val labelEn: String, val labelZh: String) {
    BLOCKED("blocked", "Blocked", "禁止自动操作"),
    READ_ONLY("read_only", "Read-Only", "仅只读查看"),
    CONFIRM_BEFORE_ACTION("confirm", "Confirm Before Action", "确认后操作"),
    LOW_RISK_AUTO("low_risk_auto", "Low-Risk Auto", "低风险自动");

    companion object {
        fun fromCode(raw: String?): PhoneUseAppPolicy =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: CONFIRM_BEFORE_ACTION
    }
}

object PhoneUseModelRouting {
    const val MODE_PRIMARY = "primary"
    const val MODE_PRIMARY_PLUS_LOCATOR = "primary_plus_locator"
    const val MODE_LOCAL_FIRST = "local_first"
    const val MODE_CLOUD_FIRST = "cloud_first"
}

data class UiTreeEntry(
    val id: Int,
    val text: String,
    val role: String,
    val bounds: List<Int>,
    val clickable: Boolean,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val viewId: String = ""
) {
    fun cx(): Int = if (bounds.size >= 4) (bounds[0] + bounds[2]) / 2 else 0
    fun cy(): Int = if (bounds.size >= 4) (bounds[1] + bounds[3]) / 2 else 0
}

data class OcrEntry(
    val text: String,
    val bounds: List<Int>
)

data class ObservationApp(
    val pkg: String,
    val activity: String = "",
    val windowTitle: String = ""
)

data class ObservationState(
    val keyboardVisible: Boolean = false,
    val dialogVisible: Boolean = false,
    val loading: Boolean = false,
    val secureWindow: Boolean = false
)

data class ObservationPacket(
    val observationId: String,
    val taskId: String,
    val display: String, // "virtual" | "foreground_assist"
    val app: ObservationApp,
    val screenshot: String,
    val uiTree: List<UiTreeEntry>,
    val ocr: List<OcrEntry> = emptyList(),
    val state: ObservationState = ObservationState(),
    val timestamp: String = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date())
) {
    fun toMap(): Map<String, Any?> = linkedMapOf(
        "observation_id" to observationId,
        "task_id" to taskId,
        "display" to display,
        "app" to linkedMapOf(
            "package" to app.pkg,
            "activity" to app.activity,
            "window_title" to app.windowTitle
        ),
        "screenshot" to screenshot,
        "ui_tree" to uiTree.map { n ->
            linkedMapOf(
                "id" to n.id,
                "text" to n.text,
                "role" to n.role,
                "bounds" to n.bounds,
                "clickable" to n.clickable,
                "editable" to n.editable,
                "scrollable" to n.scrollable,
                "view_id" to n.viewId
            )
        },
        "ocr" to ocr.map { linkedMapOf("text" to it.text, "bounds" to it.bounds) },
        "state" to linkedMapOf(
            "keyboard_visible" to state.keyboardVisible,
            "dialog_visible" to state.dialogVisible,
            "loading" to state.loading,
            "secure_window" to state.secureWindow
        ),
        "timestamp" to timestamp
    )

    fun toJsonString(): String = JsonCodec.write(toMap())
}

data class PhoneActionItem(
    val type: String, // open_app|tap|long_press|swipe|drag|type|paste|back|home|wait|extract|screenshot|zoom|handoff
    val nodeId: Int? = null,
    val x: Int? = null,
    val y: Int? = null,
    val x2: Int? = null,
    val y2: Int? = null,
    val text: String = "",
    val app: String = "",
    val direction: String = "",
    val ms: Long = 600L,
    val cropBounds: List<Int> = emptyList(),
    val reason: String = "",
    val confidence: Float = 1.0f
)

data class ExpectedOutcome(
    val pageContains: List<String> = emptyList(),
    val noDialog: Boolean = false
)

data class PhoneActionBatch(
    val observationId: String,
    val actions: List<PhoneActionItem>,
    val expected: ExpectedOutcome = ExpectedOutcome(),
    val mode: String = "fast" // "fast" | "rigorous"
)

data class BatchValidationResult(
    val allowed: Boolean,
    val code: String, // "OK" | "STALE_OBSERVATION" | "BATCH_TOO_LARGE" | "SECURE_WINDOW_HANDOFF" | "APP_BLOCKED" | "READ_ONLY_VIOLATION" | "HIGH_RISK_HANDOFF" | "LOW_CONFIDENCE_OR_UNGROUNDED" | "INVALID_BATCH"
    val messageEn: String,
    val messageZh: String,
    val requiresUserConfirm: Boolean = false,
    val requiresHandoff: Boolean = false
)

object PhoneUseProtocol {
    const val MAX_BATCH_SIZE = 5
    const val MIN_COORD_CONFIDENCE = 0.55f

    val SUPPORTED_ACTIONS = setOf(
        "open_app", "tap", "long_press", "swipe", "drag",
        "type", "paste", "back", "home", "wait",
        "extract", "screenshot", "zoom", "handoff",
        "intent", "deeplink"
    )

    val MUTATING_ACTIONS = setOf("tap", "long_press", "swipe", "drag", "type", "paste", "intent", "deeplink")
    val READ_ONLY_ACTIONS = setOf("extract", "screenshot", "zoom", "wait", "back", "home", "open_app", "handoff")

    val PROTECTED_PACKAGES = setOf(
        "com.eg.android.alipaygphone",
        "com.unionpay",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.securitycenter",
        "com.lbe.security.miui",
        "com.android.keyguard",
        "com.android.settings"
    )

    private val HIGH_RISK_KEYWORDS = listOf(
        "pay", "payment", "checkout", "transfer", "send", "confirm order",
        "delete", "uninstall", "publish", "submit", "password", "otp", "captcha", "verify",
        "付款", "立即支付", "确认转账", "转账", "发送", "发布", "提交订单", "删除", "卸载", "验证码", "密码", "刷脸"
    )

    fun isHighRiskTargetText(raw: String): Boolean {
        val low = raw.trim().lowercase()
        if (low.isBlank()) return false
        return HIGH_RISK_KEYWORDS.any { low.contains(it) }
    }

    @Suppress("UNCHECKED_CAST")
    fun parseBatch(rawJson: String): Result<PhoneActionBatch> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Empty action batch JSON"))
        }
        val m = runCatching { JsonCodec.parseMap(trimmed) }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Invalid action batch JSON"))
        val obsId = HarnessCore.mapStr(m, "observation_id").ifBlank { HarnessCore.mapStr(m, "observationId") }.trim()
        val mode = HarnessCore.mapStr(m, "mode", "fast").lowercase().let { if (it == "rigorous") "rigorous" else "fast" }
        val rawActions = (m["actions"] as? List<*>) ?: emptyList<Any?>()
        val actions = ArrayList<PhoneActionItem>()
        for (item in rawActions) {
            val am = item as? Map<*, *> ?: continue
            val t = HarnessCore.mapStr(am, "type").trim().lowercase()
            if (t !in SUPPORTED_ACTIONS) {
                return Result.failure(IllegalArgumentException("Unsupported phone_use action '$t'"))
            }
            val tgt = am["target"] as? Map<*, *>
            val nodeId = (tgt?.get("node_id") as? Number ?: am["node_id"] as? Number)?.toInt()
            val x = (tgt?.get("x") as? Number ?: am["x"] as? Number)?.toInt()
            val y = (tgt?.get("y") as? Number ?: am["y"] as? Number)?.toInt()
            val x2 = (am["x2"] as? Number)?.toInt()
            val y2 = (am["y2"] as? Number)?.toInt()
            val crop = ((tgt?.get("bounds") ?: am["bounds"]) as? List<*>)
                ?.mapNotNull { (it as? Number)?.toInt() }
                .orEmpty()
            val conf = (am["confidence"] as? Number ?: tgt?.get("confidence") as? Number)?.toFloat() ?: 1.0f
            actions += PhoneActionItem(
                type = t,
                nodeId = nodeId,
                x = x,
                y = y,
                x2 = x2,
                y2 = y2,
                text = HarnessCore.mapStr(am, "text"),
                app = HarnessCore.mapStr(am, "app").ifBlank { HarnessCore.mapStr(am, "package") },
                direction = HarnessCore.mapStr(am, "direction"),
                ms = (am["ms"] as? Number)?.toLong()?.coerceIn(50L, 10_000L) ?: 600L,
                cropBounds = crop,
                reason = HarnessCore.mapStr(am, "reason").ifBlank { HarnessCore.mapStr(tgt, "text") },
                confidence = conf
            )
        }
        val expMap = m["expected"] as? Map<*, *>
        val contains = (expMap?.get("page_contains") as? List<*>)
            ?.mapNotNull { it?.toString()?.takeIf { s -> s.isNotBlank() } }
            .orEmpty()
        val noDialog = expMap?.get("no_dialog") == true
        return Result.success(
            PhoneActionBatch(
                observationId = obsId,
                actions = actions,
                expected = ExpectedOutcome(contains, noDialog),
                mode = mode
            )
        )
    }

    fun validateBatch(
        batch: PhoneActionBatch,
        latestObservation: ObservationPacket,
        appPolicy: PhoneUseAppPolicy
    ): BatchValidationResult {
        if (batch.actions.isEmpty()) {
            return BatchValidationResult(false, "INVALID_BATCH", "Action batch has no actions.", "动作批次为空。")
        }
        if (batch.actions.size > MAX_BATCH_SIZE) {
            return BatchValidationResult(
                false,
                "BATCH_TOO_LARGE",
                "Action batch contains ${batch.actions.size} actions (max allowed = $MAX_BATCH_SIZE).",
                "单批动作包含 ${batch.actions.size} 步（安全上限为 $MAX_BATCH_SIZE 步）。"
            )
        }
        if (batch.observationId.isBlank() || batch.observationId != latestObservation.observationId) {
            return BatchValidationResult(
                false,
                "STALE_OBSERVATION",
                "Observation ID '${batch.observationId}' is stale (latest='${latestObservation.observationId}'). Re-observe first.",
                "观察编号 `${batch.observationId}` 已过期（最新 `${latestObservation.observationId}`），必须先重新观察。"
            )
        }
        if (latestObservation.state.secureWindow && batch.actions.any { it.type in MUTATING_ACTIONS }) {
            return BatchValidationResult(
                false,
                "SECURE_WINDOW_HANDOFF",
                "FLAG_SECURE window cannot be inspected cleanly. Hand off to user.",
                "检测到安全受保护窗口（FLAG_SECURE），禁止盲目点击，请交由用户接管。",
                requiresHandoff = true
            )
        }
        if (appPolicy == PhoneUseAppPolicy.BLOCKED && batch.actions.any { it.type != "handoff" }) {
            return BatchValidationResult(
                false,
                "APP_BLOCKED",
                "Package '${latestObservation.app.pkg}' is blocked by per-app Phone-use policy.",
                "应用 `${latestObservation.app.pkg}` 当前策略为「禁止自动操作」。",
                requiresHandoff = true
            )
        }
        if (appPolicy == PhoneUseAppPolicy.READ_ONLY && batch.actions.any { it.type in MUTATING_ACTIONS }) {
            return BatchValidationResult(
                false,
                "READ_ONLY_VIOLATION",
                "Package '${latestObservation.app.pkg}' allows read-only observation only.",
                "应用 `${latestObservation.app.pkg}` 当前策略为「仅只读」，拒绝点击或输入。"
            )
        }

        val mutating = batch.actions.filter { it.type in MUTATING_ACTIONS }
        for (act in mutating) {
            val node = act.nodeId?.let { id -> latestObservation.uiTree.firstOrNull { it.id == id } }
            val blob = listOf(act.text, act.reason, node?.text.orEmpty(), node?.viewId.orEmpty()).joinToString(" ")
            if (isHighRiskTargetText(blob)) {
                return BatchValidationResult(
                    false,
                    "HIGH_RISK_HANDOFF",
                    "Detected irreversible/sensitive action target ('$blob'). Confirmation or handoff required.",
                    "命中高风险/不可逆操作（付款、发送、删除、验证码或密码），强制暂停并等待人工确认或接管。",
                    requiresUserConfirm = true,
                    requiresHandoff = true
                )
            }
            if ((act.type == "tap" || act.type == "long_press")) {
                val hasNode = node != null
                val hasGroundedCoords = act.x != null && act.y != null && act.confidence >= MIN_COORD_CONFIDENCE &&
                    (act.reason.isNotBlank() || latestObservation.ocr.any { o -> o.text.isNotBlank() })
                if (!hasNode && !hasGroundedCoords) {
                    return BatchValidationResult(
                        false,
                        "LOW_CONFIDENCE_OR_UNGROUNDED",
                        "Tap action lacks valid node_id, OCR/text grounding, or confidence >= $MIN_COORD_CONFIDENCE; use `zoom` or re-observe.",
                        "点击缺少有效控件编号或置信度低于 $MIN_COORD_CONFIDENCE，已拦截，请先局部放大或重新定位。"
                    )
                }
            }
        }

        if (appPolicy == PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION && mutating.isNotEmpty()) {
            return BatchValidationResult(
                true,
                "OK",
                "Action batch validated (policy requires confirm gate in guarded flow).",
                "动作批次通过校验（按每应用策略需确认后执行）。",
                requiresUserConfirm = true
            )
        }
        return BatchValidationResult(true, "OK", "Action batch validated.", "动作批次通过前校验。")
    }

    fun evaluatePostCheck(before: ObservationPacket, after: ObservationPacket, expected: ExpectedOutcome): Pair<Boolean, String> {
        if (after.state.secureWindow) {
            return false to "Entered FLAG_SECURE window — handoff required."
        }
        if (expected.noDialog && after.state.dialogVisible) {
            return false to "Unexpected dialog appeared after action batch."
        }
        val corpus = (after.uiTree.map { it.text } + after.ocr.map { it.text }).joinToString(" ").lowercase()
        if (isHighRiskTargetText(corpus) && (corpus.contains("pay") || corpus.contains("支付") || corpus.contains("captcha") || corpus.contains("验证码"))) {
            return false to "Entered sensitive payment/CAPTCHA/verification page — stopping for user handoff."
        }
        for (needle in expected.pageContains) {
            if (!corpus.contains(needle.trim().lowercase())) {
                return false to "Expected text '$needle' not found on updated screen."
            }
        }
        return true to "Post-action verification passed (${after.uiTree.size} nodes on ${after.app.pkg})."
    }
}

object PhoneUseBitmapCropper {
    fun cropRegionPng(srcFile: File, bounds: List<Int>, destFile: File): File? {
        if (!srcFile.isFile || bounds.size < 4) return null
        return runCatching {
            val bmp = BitmapFactory.decodeFile(srcFile.absolutePath) ?: return null
            try {
                val l = bounds[0].coerceIn(0, bmp.width - 1)
                val t = bounds[1].coerceIn(0, bmp.height - 1)
                val r = bounds[2].coerceIn(l + 1, bmp.width)
                val b = bounds[3].coerceIn(t + 1, bmp.height)
                val cropped = Bitmap.createBitmap(bmp, l, t, r - l, b - t)
                try {
                    destFile.parentFile?.mkdirs()
                    FileOutputStream(destFile).use { fos ->
                        cropped.compress(Bitmap.CompressFormat.PNG, 92, fos)
                    }
                    destFile
                } finally {
                    if (cropped !== bmp) cropped.recycle()
                }
            } finally {
                bmp.recycle()
            }
        }.getOrNull()
    }
}

class PhoneUseConfigStore internal constructor(private val configFile: File) {
    constructor(ctx: Context) : this(File(ctx.filesDir, "phoneuse_config.json"))

    private val lock = Any()
    private var enabled: Boolean = false
    private var tier: PhoneUseTier = PhoneUseTier.TIER_0_DISABLED
    private var modelRouting: String = PhoneUseModelRouting.MODE_PRIMARY
    private var locatorModelId: String = ""
    private val wizardDone = LinkedHashSet<Int>()
    private val appPolicies = ConcurrentHashMap<String, PhoneUseAppPolicy>()

    init {
        configFile.parentFile?.mkdirs()
        PhoneUseProtocol.PROTECTED_PACKAGES.forEach { appPolicies[it] = PhoneUseAppPolicy.BLOCKED }
        loadLocked()
    }

    fun isEnabled(): Boolean = synchronized(lock) { enabled }
    fun currentTier(): PhoneUseTier = synchronized(lock) { tier }
    fun modelRoutingMode(): String = synchronized(lock) { modelRouting }
    fun locatorModelId(): String = synchronized(lock) { locatorModelId }
    fun completedWizardSteps(): Set<Int> = synchronized(lock) { wizardDone.toSet() }
    fun policyForApp(pkg: String): PhoneUseAppPolicy = synchronized(lock) {
        val k = pkg.trim().lowercase()
        appPolicies[k] ?: if (k in PhoneUseProtocol.PROTECTED_PACKAGES) PhoneUseAppPolicy.BLOCKED else PhoneUseAppPolicy.CONFIRM_BEFORE_ACTION
    }
    fun allAppPolicies(): Map<String, PhoneUseAppPolicy> = synchronized(lock) { LinkedHashMap(appPolicies) }

    fun setEnabledAndTier(on: Boolean, targetTier: PhoneUseTier) = synchronized(lock) {
        enabled = on
        tier = if (!on) PhoneUseTier.TIER_0_DISABLED else targetTier
        saveLocked()
    }

    fun markWizardStep(step: Int, complete: Boolean = true) = synchronized(lock) {
        if (step in 1..5) {
            if (complete) wizardDone.add(step) else wizardDone.remove(step)
            saveLocked()
        }
    }

    fun setModelRouting(mode: String, locatorId: String) = synchronized(lock) {
        modelRouting = mode.trim().ifBlank { PhoneUseModelRouting.MODE_PRIMARY }
        locatorModelId = locatorId.trim()
        saveLocked()
    }

    fun setAppPolicy(pkg: String, policy: PhoneUseAppPolicy) = synchronized(lock) {
        val k = pkg.trim().lowercase()
        if (k.isNotBlank()) {
            appPolicies[k] = policy
            saveLocked()
        }
    }

    private fun loadLocked() {
        val raw = runCatching { if (configFile.isFile) configFile.readText(Charsets.UTF_8) else "" }.getOrDefault("")
        if (raw.isBlank()) return
        val m = JsonCodec.parseMap(raw)
        enabled = m["enabled"] == true
        tier = PhoneUseTier.fromLevel((m["tier"] as? Number)?.toInt() ?: 0)
        modelRouting = HarnessCore.mapStr(m, "modelRouting", PhoneUseModelRouting.MODE_PRIMARY)
        locatorModelId = HarnessCore.mapStr(m, "locatorModelId")
        (m["wizardDone"] as? List<*>)?.forEach { n ->
            (n as? Number)?.toInt()?.takeIf { it in 1..5 }?.let { wizardDone.add(it) }
        }
        (m["appPolicies"] as? Map<*, *>)?.forEach { (k, v) ->
            val ks = k?.toString()?.trim()?.lowercase().orEmpty()
            if (ks.isNotBlank()) appPolicies[ks] = PhoneUseAppPolicy.fromCode(v?.toString())
        }
    }

    private fun saveLocked() {
        runCatching {
            val payload = linkedMapOf<String, Any?>(
                "enabled" to enabled,
                "tier" to tier.level,
                "modelRouting" to modelRouting,
                "locatorModelId" to locatorModelId,
                "wizardDone" to wizardDone.sorted(),
                "appPolicies" to appPolicies.mapValues { it.value.code }
            )
            val tmp = File(configFile.parentFile, "${configFile.name}.tmp")
            tmp.writeText(JsonCodec.write(payload), Charsets.UTF_8)
            if (configFile.exists()) configFile.delete()
            if (!tmp.renameTo(configFile)) {
                configFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}
