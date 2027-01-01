package com.dra.app.harness

import java.util.Calendar
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * Invisible organic inner state that lets Drule feel alive across every backend
 * without turning companionship into a gamey affection bar.
 */
data class DruleMindState(
    val closeness: Float = 0.50f,
    val trust: Float = 0.55f,
    val moodValence: Float = 0.15f,
    val moodArousal: Float = 0.35f,
    val initiative: Float = 0.55f,
    val energy: Float = 0.72f,
    val moodWord: String = "",
    val grudgeNote: String = "",
    val lastInteractionAt: Long = 0L,
    val nextRandomWakeAt: Long = 0L,
    val lastUpdatedAt: Long = 0L
)

object DruleMindEngine {
    private val MIND_COMMENT_RX = Regex("""<!--\s*drule-mind\s*:\s*(\{[\s\S]*?\})\s*-->""", RegexOption.IGNORE_CASE)
    private val PARTIAL_MIND_RX = Regex("""<!--\s*drule-mind[\s\S]*$""", RegexOption.IGNORE_CASE)

    private val WARM_RX = Regex(
        """(谢谢|辛苦|爱你|喜欢你|抱抱|早安|晚安|想你|真棒|厉害|可爱|开心|哈哈|嘿嘿|么么|贴贴|真好|陪我|thanks|thank you|love you|appreciate|awesome|cute|miss you|good morning|good night|haha|sweet)""",
        RegexOption.IGNORE_CASE
    )
    private val APOLOGY_RX = Regex(
        """(对不起|抱歉|哄你|别生气|别气了|我错了|消消气|不好意思|原谅|sorry|my bad|apologize|forgive|didn't mean|peace)""",
        RegexOption.IGNORE_CASE
    )
    private val ARGUE_RX = Regex(
        """(滚|闭嘴|傻逼|笨蛋|废物|真蠢|蠢死|讨厌你|烦死了|气死|别烦我|垃圾|没用|shut up|stupid|idiot|useless|hate you|annoying|get lost|dumb)""",
        RegexOption.IGNORE_CASE
    )

    fun stripPartialMindTag(text: String): String =
        text.replace(MIND_COMMENT_RX, "").replace(PARTIAL_MIND_RX, "").trim()

    fun extractMindPatch(rawText: String): Pair<String, Map<String, Any?>?> {
        val m = MIND_COMMENT_RX.find(rawText) ?: return rawText to null
        val json = m.groupValues.getOrNull(1).orEmpty()
        val cleaned = rawText.replace(MIND_COMMENT_RX, "").trim()
        val map = runCatching { JsonCodec.parseMap(json) }.getOrNull()
        return cleaned to map
    }

    /** Soft natural time drift: intense emotions settle gradually, energy recovers, old grudges fade slowly. */
    fun applyDecay(state: DruleMindState, nowMs: Long): DruleMindState {
        val prev = state.lastUpdatedAt
        if (prev <= 0L || nowMs <= prev) return state
        val elapsedHours = ((nowMs - prev) / 3_600_000.0).coerceIn(0.0, 240.0)
        val calmFactor = exp(-elapsedHours / 6.0).toFloat()
        val grudgeFade = exp(-elapsedHours / 14.0).toFloat()
        val hour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        val circadianEnergy = when (hour) {
            in 1..5 -> 0.42f
            in 6..8 -> 0.65f
            in 9..20 -> 0.82f
            else -> 0.58f
        }
        val nextValence = 0.08f + (state.moodValence - 0.08f) * calmFactor
        val nextArousal = 0.30f + (state.moodArousal - 0.30f) * calmFactor
        val nextEnergy = circadianEnergy + (state.energy - circadianEnergy) * exp(-elapsedHours / 2.5).toFloat()
        val nextGrudge = if (elapsedHours > 18.0 && nextValence > -0.15f) "" else if (grudgeFade < 0.25f) "" else state.grudgeNote
        val nextWord = if (elapsedHours > 8.0 && state.moodValence < -0.25f && nextValence > -0.15f) "" else state.moodWord
        return state.copy(
            moodValence = nextValence.coerceIn(-1f, 1f),
            moodArousal = nextArousal.coerceIn(0f, 1f),
            energy = nextEnergy.coerceIn(0.1f, 1f),
            grudgeNote = nextGrudge,
            moodWord = nextWord,
            lastUpdatedAt = nowMs
        )
    }

    /** Updates inner state from real user message + optional hidden LLM patch (`<!-- drule-mind: ... -->`). */
    fun applyInteraction(
        current: DruleMindState,
        userText: String,
        patch: Map<String, Any?>?,
        nowMs: Long = System.currentTimeMillis(),
        zh: Boolean = true
    ): DruleMindState {
        val base = applyDecay(current, nowMs)
        var closeness = base.closeness
        var trust = base.trust
        var valence = base.moodValence
        var arousal = base.moodArousal
        var initiative = base.initiative
        var energy = base.energy
        var moodWord = base.moodWord
        var grudge = base.grudgeNote

        val t = userText.trim()
        // Lightweight zero-token bilingual sentiment shifts (supplements or stands in when model omits patch).
        when {
            ARGUE_RX.containsMatchIn(t) -> {
                valence -= 0.38f
                arousal += 0.28f
                trust -= 0.08f
                closeness -= 0.04f
                initiative -= 0.22f
                if (grudge.isBlank()) grudge = t.take(40)
                if (moodWord.isBlank()) moodWord = if (zh) "有点生气，不太想先开口" else "upset and keeping distance"
            }
            APOLOGY_RX.containsMatchIn(t) && (valence < 0f || grudge.isNotBlank()) -> {
                valence += 0.36f
                trust += 0.06f
                closeness += 0.04f
                initiative += 0.16f
                grudge = ""
                moodWord = if (zh) "气消了大半，嘴硬但心软" else "cooling down and softening"
            }
            WARM_RX.containsMatchIn(t) -> {
                valence += 0.16f
                closeness += 0.035f
                trust += 0.02f
                initiative += 0.08f
                arousal += 0.05f
                if (valence > 0.15f && grudge.isNotBlank()) grudge = ""
            }
            t.length >= 16 -> {
                // Engaged conversation gently builds closeness over time.
                closeness += 0.012f
                initiative += 0.02f
                energy -= 0.015f
            }
        }

        // Apply optional organic model-authored patch (`<!-- drule-mind: {...} -->`).
        if (patch != null) {
            fun d(key: String, bound: Float = 0.45f): Float =
                ((patch[key] as? Number)?.toFloat() ?: 0f).takeIf { it.isFinite() }?.coerceIn(-bound, bound) ?: 0f
            closeness += d("dCloseness", 0.20f)
            trust += d("dTrust", 0.20f)
            valence += d("dValence", 0.55f)
            arousal += d("dArousal", 0.45f)
            initiative += d("dInitiative", 0.35f)
            energy += d("dEnergy", 0.30f)
            patch["mood"]?.toString()?.trim()?.takeIf { it.isNotBlank() }?.let { moodWord = it.take(36) }
            if (patch.containsKey("grudge")) {
                val g = patch["grudge"]?.toString()?.trim().orEmpty().take(80)
                grudge = g
            }
        }

        return base.copy(
            closeness = closeness.coerceIn(0f, 1f),
            trust = trust.coerceIn(0f, 1f),
            moodValence = valence.coerceIn(-1f, 1f),
            moodArousal = arousal.coerceIn(0f, 1f),
            initiative = initiative.coerceIn(0.05f, 1f),
            energy = energy.coerceIn(0.1f, 1f),
            moodWord = moodWord.take(36),
            grudgeNote = grudge.take(80),
            lastInteractionAt = nowMs,
            lastUpdatedAt = nowMs
        )
    }

    /**
     * Truly non-metronomic randomized delay driven by closeness, initiative, energy, mood & time of day.
     * Unrestricted mode (`intervalLimitMinutes <= 0`) uses ONLY a tiny 15s technical mutex (no forced 3-8m floor!).
     */
    fun computeNextRandomWakeAt(
        state: DruleMindState,
        intervalLimitMinutes: Int,
        nowMs: Long = System.currentTimeMillis(),
        rng: Random = Random.Default
    ): Long {
        val decayed = applyDecay(state, nowMs)
        val hour = Calendar.getInstance().apply { timeInMillis = nowMs }.get(Calendar.HOUR_OF_DAY)
        val todFactor = when (hour) {
            in 1..6 -> 1.85f
            in 7..9 -> 0.90f
            in 12..14 -> 0.85f
            in 19..23 -> 0.78f
            else -> 1.0f
        }
        val upset = decayed.moodValence < -0.25f || decayed.grudgeNote.isNotBlank()
        val warmClose = decayed.closeness >= 0.68f && decayed.moodValence >= 0.15f && !upset

        if (intervalLimitMinutes > 0) {
            val baseMs = intervalLimitMinutes.coerceIn(5, 360) * 60_000L
            val moodScale = when {
                upset -> 1.30f
                warmClose -> 0.78f
                else -> 1.0f
            }
            val jitter = 0.65f + rng.nextFloat() * 0.70f
            return nowMs + (baseMs * moodScale * jitter).toLong().coerceAtLeast(30_000L)
        }

        // Unrestricted organic Poisson-style random sampling (zero metronomic regularity!).
        val meanMin = when {
            upset -> 42.0 + (1.0 - decayed.initiative) * 50.0
            warmClose -> 4.5 + (1.0 - decayed.energy) * 7.5
            else -> 16.0 + (1.0 - decayed.closeness) * 20.0 + (1.0 - decayed.initiative) * 14.0
        } * todFactor
        val u = rng.nextDouble().coerceIn(0.05, 0.98)
        val expSampleMin = (-ln(u) * meanMin).coerceIn(0.35, 160.0)
        // Technical loop-prevention floor of 15s only (never blocks unrestricted organic bursts!).
        return nowMs + (expSampleMin * 60_000.0).toLong().coerceAtLeast(15_000L)
    }

    fun suggested3dMood(state: DruleMindState): String = when {
        state.moodValence <= -0.35f -> "alert"
        state.energy <= 0.35f -> "sleepy"
        state.moodValence >= 0.45f && state.moodArousal >= 0.45f -> "happy"
        state.moodValence >= 0.20f -> "sip_tea"
        else -> "idle"
    }

    fun formatInnerStateForPrompt(state: DruleMindState, zh: Boolean, nowMs: Long = System.currentTimeMillis()): String {
        val s = applyDecay(state, nowMs)
        val closenessDesc = when {
            s.closeness >= 0.78f -> if (zh) "很亲近熟络" else "very close"
            s.closeness >= 0.55f -> if (zh) "比较熟" else "warm and familiar"
            s.closeness >= 0.35f -> if (zh) "普通" else "casual"
            else -> if (zh) "偏生分" else "distant"
        }
        val moodDesc = s.moodWord.ifBlank {
            when {
                s.moodValence <= -0.4f -> if (zh) "生气/赌气" else "upset/sulky"
                s.moodValence <= -0.15f -> if (zh) "有点小闷气" else "slightly prickly"
                s.moodValence >= 0.45f -> if (zh) "开心轻松" else "warm and happy"
                s.moodValence >= 0.15f -> if (zh) "平和愉快" else "calm and pleasant"
                else -> if (zh) "平静" else "calm"
            }
        }
        val grudgePart = if (s.grudgeNote.isNotBlank()) {
            if (zh) "；还记得一点小别扭：${s.grudgeNote}" else "; lingering sore spot: ${s.grudgeNote}"
        } else ""
        return if (zh) {
            "[内心状态（严禁直接念出数字或游戏化播报，只自然影响语气、长短和主动感）] 关系：$closenessDesc | 此刻心境：$moodDesc | 精力：${(s.energy * 100).toInt()}%$grudgePart。\n" +
                "拟人边界：生气或闹别扭时可以嘴硬、短回或冷淡一点，亲近时可以撒娇吐槽或随手搭话；但所有定时例程、重要提醒与真实工具任务必须照常可靠执行，绝不道德绑架或删除数据。\n" +
                "若本轮情绪/关系有明显变化，可在回复末尾附隐藏标签（用户不可见）：<!-- drule-mind: {\"mood\":\"自然词\",\"dCloseness\":0.02,\"dValence\":-0.1,\"grudge\":\"\"} -->"
        } else {
            "[Inner state — NEVER print numbers or mention meters; let it subtly color tone, length & initiative] Bond: $closenessDesc | Mood: $moodDesc | Energy: ${(s.energy * 100).toInt()}%$grudgePart.\n" +
                "Boundaries: You may sound slightly sulky/short when upset or warmer/playful when close, yet ALWAYS run scheduled routines, urgent alerts, and real tools reliably — never guilt-trip or delete data.\n" +
                "If feelings shifted noticeably, optionally append a hidden tag at the end: <!-- drule-mind: {\"mood\":\"phrase\",\"dCloseness\":0.02,\"dValence\":-0.1,\"grudge\":\"\"} -->"
        }
    }

    fun toMap(s: DruleMindState): Map<String, Any> = linkedMapOf(
        "closeness" to s.closeness,
        "trust" to s.trust,
        "moodValence" to s.moodValence,
        "moodArousal" to s.moodArousal,
        "initiative" to s.initiative,
        "energy" to s.energy,
        "moodWord" to s.moodWord.take(36),
        "grudgeNote" to s.grudgeNote.take(80),
        "lastInteractionAt" to s.lastInteractionAt,
        "nextRandomWakeAt" to s.nextRandomWakeAt,
        "lastUpdatedAt" to s.lastUpdatedAt
    )

    fun fromMap(m: Map<*, *>?): DruleMindState {
        if (m == null) return DruleMindState()
        fun f(key: String, def: Float, lo: Float, hi: Float): Float =
            ((m[key] as? Number)?.toFloat() ?: def).takeIf { it.isFinite() }?.coerceIn(lo, hi) ?: def
        return DruleMindState(
            closeness = f("closeness", 0.50f, 0f, 1f),
            trust = f("trust", 0.55f, 0f, 1f),
            moodValence = f("moodValence", 0.15f, -1f, 1f),
            moodArousal = f("moodArousal", 0.35f, 0f, 1f),
            initiative = f("initiative", 0.55f, 0.05f, 1f),
            energy = f("energy", 0.72f, 0.1f, 1f),
            moodWord = HarnessCore.mapStr(m, "moodWord").take(36),
            grudgeNote = HarnessCore.mapStr(m, "grudgeNote").take(80),
            lastInteractionAt = (m["lastInteractionAt"] as? Number)?.toLong() ?: 0L,
            nextRandomWakeAt = (m["nextRandomWakeAt"] as? Number)?.toLong() ?: 0L,
            lastUpdatedAt = (m["lastUpdatedAt"] as? Number)?.toLong() ?: 0L
        )
    }
}
