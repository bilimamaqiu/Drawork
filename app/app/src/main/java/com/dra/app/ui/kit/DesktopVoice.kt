package com.dra.app.ui.kit

import java.util.Calendar
import kotlin.math.abs

/**
 * Time-aware, human-sounding greetings ported from Drawork desktop (`utils/voice.js`).
 * Picks from the pool matching the user's current hour so it never says "Good afternoon" at 3 AM,
 * and hashes an optional session salt so each new session gets a fresh yet stable line.
 */
object DesktopVoice {
    private val LATE_NIGHT_ZH = listOf(
        "这么晚了还在。键盘声音放轻点，我陪你把这段弄完。",
        "凌晨的风光只剩屏幕亮着——今天哪块骨头最难啃，先交给我。",
        "夜深最适合静下来搞定一件大事，你说开头我接着。",
        "还没睡？那就不废话了，直接挑最要紧的那件推完收工。"
    )
    private val EARLY_MORNING_ZH = listOf(
        "早。咖啡刚醒还是先写第一行？今天想先动哪件？",
        "起得真早！趁脑子还是满电状态，挑一件硬活解决掉？",
        "早安，桌面都给你擦干净了。昨天留的尾巴要接着看吗？",
        "新的一天开机顺利，想做什么直接丢过来就行。"
    )
    private val MORNING_ZH = listOf(
        "上午好，脑袋正清亮。有什么要办的，直接说。",
        "今天灵感还算配合吗？有硬骨头的话先扔给我试试。",
        "早高峰过了，我们把最有成就感的那一件事推上正轨吧。",
        "随时待命。想查资料、写代码还是整理思路？"
    )
    private val NOON_ZH = listOf(
        "中午了，胃比屏幕更值得优先照顾——不急的话先吃口热饭？",
        "午休档口还在冲？先让我替你把繁琐活扛一半吧。",
        "这个点最适合丢给我一个长任务，你去歇十分钟回来直接收成品。"
    )
    private val AFTERNOON_ZH = listOf(
        "下午好。刚从午后犯困里缓过来吗？我们先从顺手的件开始。",
        "效率黄金档开张了，说说下午想拿下的那一件事。",
        "要接着上一轮继续收尾，还是换个干净脑洞重新开始？",
        "外面光线正好，难找的 bug 或长文档放着我来捋。"
    )
    private val EVENING_ZH = listOf(
        "傍晚好，辛苦一天了。今天还剩哪一两件打算收个漂亮尾巴？",
        "晚上好。不着急的话，把琐碎步骤交代给我，我来按顺序办。",
        "这个点还在推进，是追求完美还是刚好灵感来了？我陪你。",
        "夜幕降了，想查点轻松的还是继续冲项目？说一声就好。"
    )
    private val NIGHT_ZH = listOf(
        "晚上好，这么晚了还在工作吗？不急的活明天也跑不掉。",
        "十点以后别跟细枝末节死磕，难的脏活扔给我就行。",
        "夜猫子时间到。能早点收工的话，我尽量一次替你做利索。"
    )

    private val LATE_NIGHT_EN = listOf(
        "Still up? Keep it light — let me help you wrap this up.",
        "Only the screen is glowing at this hour. Hand me the hardest part first.",
        "Quiet hours are good for finishing one real thing. Start and I will follow.",
        "Skip the small talk — point me at the one thing that matters tonight."
    )
    private val EARLY_MORNING_EN = listOf(
        "Morning. Coffee first, or straight into the first task?",
        "Early start. While your head is fresh, want to knock out the tough one?",
        "Good morning. Everything is clean and ready — picking up from yesterday?",
        "Fresh day, fresh slate. Drop whatever you want done."
    )
    private val MORNING_EN = listOf(
        "Good morning. Tell me what you want to move forward today.",
        "Give me the stubborn problem first if you want a head start.",
        "Let's push one genuinely satisfying thing across the line.",
        "Ready whenever you are — research, code, files, or quick notes."
    )
    private val NOON_EN = listOf(
        "Lunchtime. Eat first if it can wait — I will hold the screen.",
        "Still pushing through midday? Pass me the tedious half.",
        "Good time to hand off a longer task while you take ten minutes."
    )
    private val AFTERNOON_EN = listOf(
        "Good afternoon. Ready to start with the easiest win first?",
        "Pick the one thing you want off your plate this afternoon.",
        "Continue where we left off, or start with a clean idea?",
        "Leave the messy docs or stubborn bugs to me."
    )
    private val EVENING_EN = listOf(
        "Good evening. Which one or two loose ends are worth wrapping up?",
        "Hand me the repetitive steps and I will take them in order.",
        "Still going at this hour — polishing details or chasing an idea?",
        "Winding down or still building? Either way, just say the word."
    )
    private val NIGHT_EN = listOf(
        "Late evening already. Anything non-urgent can wait until tomorrow.",
        "Past ten is no time to wrestle details — let me do the heavy lifting.",
        "Night-owl hour. I will try to get it right in one clean pass."
    )

    fun greetNow(
        zh: Boolean,
        salt: String = "",
        hourOverride: Int? = null,
        daySeedOverride: Int? = null
    ): String {
        val cal = Calendar.getInstance()
        val h = hourOverride ?: cal.get(Calendar.HOUR_OF_DAY)
        val pool = if (zh) {
            when {
                h < 5 -> LATE_NIGHT_ZH
                h < 9 -> EARLY_MORNING_ZH
                h < 12 -> MORNING_ZH
                h < 14 -> NOON_ZH
                h < 18 -> AFTERNOON_ZH
                h < 22 -> EVENING_ZH
                else -> NIGHT_ZH
            }
        } else {
            when {
                h < 5 -> LATE_NIGHT_EN
                h < 9 -> EARLY_MORNING_EN
                h < 12 -> MORNING_EN
                h < 14 -> NOON_EN
                h < 18 -> AFTERNOON_EN
                h < 22 -> EVENING_EN
                else -> NIGHT_EN
            }
        }
        var hash = 0L
        for (ch in salt) hash = hash * 31L + ch.code.toLong()
        val daySeed = (daySeedOverride ?: (cal.get(Calendar.YEAR) * 10000 + (cal.get(Calendar.MONTH) + 1) * 100 + cal.get(Calendar.DAY_OF_MONTH))).toLong()
        val raw = daySeed * 100L + h.toLong() + kotlin.math.abs(hash % 100_000L)
        val idx = ((raw % pool.size.toLong()) + pool.size.toLong()).toInt() % pool.size
        return pool[idx]
    }
}
