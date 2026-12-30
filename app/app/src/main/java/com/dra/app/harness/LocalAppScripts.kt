package com.dra.app.harness

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import java.net.URLEncoder

/**
 * Deterministic local app quick scripts that execute common Chinese Android workflows
 * via native URI deep-links, system intents, and direct Accessibility semantic actions
 * without burning slow multi-round cloud VLM screenshot loops.
 */
object LocalAppScripts {

    internal fun buildAppSearchDeepLink(appRaw: String, query: String): Pair<String, String>? {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val a = appRaw.trim().lowercase()
        return when {
            a.contains("哔哩") || a.contains("b站") || a.contains("bilibili") ->
                "B站搜索" to "bilibili://search?keyword=$q"
            a.contains("抖音") || a.contains("douyin") ->
                "抖音搜索" to "snssdk1128://search/result?keyword=$q"
            a.contains("小红书") || a.contains("xhs") ->
                "小红书搜索" to "xhsdiscover://search/result?keyword=$q"
            a.contains("淘宝") || a.contains("taobao") ->
                "淘宝搜索" to "taobao://s.m.taobao.com/h5?q=$q"
            a.contains("美团") || a.contains("meituan") ->
                "美团搜索" to "imeituan://www.meituan.com/search?q=$q"
            a.contains("京东") || a.contains("jd") ->
                "京东搜索" to "openapp.jdmobile://virtual?params=%7B%22category%22%3A%22jump%22%2C%22des%22%3A%22productList%22%2C%22keyWord%22%3A%22$q%22%7D"
            a.contains("知乎") || a.contains("zhihu") ->
                "知乎搜索" to "zhihu://search?q=$q"
            a.contains("高德") || a.contains("amap") ->
                "高德地图" to "amapuri://poi?keywords=$q"
            else -> null
        }
    }

    internal fun resolveSettingsAction(query: String): Pair<String, String> {
        val low = query.trim().lowercase()
        return when {
            low.contains("wifi") || low.contains("无线") || low.contains("网络") ->
                "Wi-Fi 设置" to Settings.ACTION_WIFI_SETTINGS
            low.contains("blue") || low.contains("蓝牙") ->
                "蓝牙设置" to Settings.ACTION_BLUETOOTH_SETTINGS
            low.contains("display") || low.contains("亮度") || low.contains("显示") || low.contains("屏幕") ->
                "显示与亮度设置" to Settings.ACTION_DISPLAY_SETTINGS
            low.contains("batt") || low.contains("电池") || low.contains("省电") ->
                "电池设置" to Settings.ACTION_BATTERY_SAVER_SETTINGS
            low.contains("loc") || low.contains("定位") || low.contains("位置") ->
                "位置信息设置" to Settings.ACTION_LOCATION_SOURCE_SETTINGS
            low.contains("sound") || low.contains("音量") || low.contains("声音") ->
                "声音与振动设置" to Settings.ACTION_SOUND_SETTINGS
            else ->
                "系统设置" to Settings.ACTION_SETTINGS
        }
    }

    fun execute(ctx: Context, phoneControl: PhoneControlEngine?, args: Map<String, Any?>, lang: String = "zh"): ToolOutput {
        val en = lang == "en"
        val recipe = HarnessCore.mapStr(args, "recipe").trim().lowercase()
        val app = HarnessCore.mapStr(args, "app").trim()
        val query = HarnessCore.mapStr(args, "query").ifBlank { HarnessCore.mapStr(args, "detail") }.trim()
        val expectText = HarnessCore.mapStr(args, "expect_text").trim()

        if (EmergencyStopOverlay.emergencyFlag.get()) {
            return ToolOutput(
                false,
                if (en) "Emergency stop triggered" else "已触发急停",
                if (en) "User tapped emergency stop overlay; local automation halted." else "用户点击了悬浮急停胶囊，已中止本地自动化脚本。"
            )
        }

        val out = when (recipe) {
            "map_navigate", "navigate" -> {
                if (query.isBlank()) return ToolOutput(false, "map_navigate missing query", "Error: 'query' (destination) is required.")
                val enc = URLEncoder.encode(query, "UTF-8")
                val candidates = listOf(
                    "高德地图" to "amapuri://route/plan/?dname=$enc&dev=0&t=0",
                    "百度地图" to "baidumap://map/direction?destination=$enc&mode=driving",
                    "系统地图" to "geo:0,0?q=$enc"
                )
                for ((label, uriStr) in candidates) {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (intent.resolveActivity(ctx.packageManager) != null) {
                        val launched = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
                        if (launched) {
                            return ToolOutput(true, "本地直达 $label 导航", "已通过本地协议直接拉起「$label」规划前往「$query」的路线（免多轮识图）。")
                        }
                    }
                }
                ToolOutput(false, "未找到地图应用", "设备上未检测到高德/百度/系统地图可响应导航协议。")
            }

            "app_search", "search" -> {
                if (app.isBlank() || query.isBlank()) {
                    return ToolOutput(false, "app_search invalid args", "Error: 'app' and 'query' are required.")
                }
                val pair = buildAppSearchDeepLink(app, query)
                if (pair != null) {
                    val (label, uriStr) = pair
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriStr)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    if (intent.resolveActivity(ctx.packageManager) != null) {
                        val ok = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
                        if (ok) {
                            return ToolOutput(true, "$label 直达：$query", "已通过原生 DeepLink 直接在「$app」中搜索「$query」。")
                        }
                    }
                }
                // Fallback: open app + semantic search node via Accessibility
                if (phoneControl != null) {
                    EmergencyStopOverlay.show(ctx, "快捷搜索 $app · 点此急停")
                    try {
                        val openRes = phoneControl.executeComputerControl(mapOf("action" to "open_app", "detail" to app, "window" to "freeform"))
                        if (openRes.ok && DraAccessibilityService.isRunning()) {
                            runCatching { Thread.sleep(1100L) }
                            val svc = DraAccessibilityService.current()
                            if (svc != null && !EmergencyStopOverlay.emergencyFlag.get()) {
                                val clicked = svc.clickNodeByQuery("搜索")
                                if (clicked.ok) {
                                    runCatching { Thread.sleep(500L) }
                                    svc.setText(query)
                                    return ToolOutput(true, "无障碍快捷搜索 $app", "已打开「$app」并自动点击搜索栏填入关键词「$query」。")
                                }
                            }
                        }
                        return openRes
                    } finally {
                        EmergencyStopOverlay.hide()
                    }
                }
                ToolOutput(false, "app_search failed", "未能直达「$app」搜索「$query」，请确认已安装对应应用。")
            }

            "wechat_prep", "wechat" -> {
                if (query.isBlank()) return ToolOutput(false, "wechat_prep missing query", "Error: 'query' (contact name) is required.")
                if (phoneControl == null) return ToolOutput(false, "phoneControl unavailable", "本地手机控制引擎未就绪。")
                EmergencyStopOverlay.show(ctx, "微信直达联系人 · 点此急停")
                try {
                    val openRes = phoneControl.executeComputerControl(mapOf("action" to "open_app", "detail" to "微信", "window" to "freeform"))
                    if (!openRes.ok) return openRes
                    if (!DraAccessibilityService.isRunning()) {
                        return ToolOutput(true, "已打开微信", "已启动微信；开启无障碍权限后可自动定位联系人「$query」。")
                    }
                    runCatching { Thread.sleep(1200L) }
                    val svc = DraAccessibilityService.current()
                    if (svc != null && !EmergencyStopOverlay.emergencyFlag.get()) {
                        val clickSearch = svc.clickNodeByQuery("搜索")
                        if (clickSearch.ok) {
                            runCatching { Thread.sleep(500L) }
                            svc.setText(query)
                            return ToolOutput(true, "微信已定位搜索「$query」", "已自动打开微信搜索栏并填入「$query」，等待确认进入聊天（未自动发送消息）。")
                        }
                    }
                    ToolOutput(true, "已启动微信", "已打开微信，当前页面未检测到顶栏搜索按钮，可由无障碍继续接管。")
                } finally {
                    EmergencyStopOverlay.hide()
                }
            }

            "open_settings", "settings" -> {
                val (label, act) = resolveSettingsAction(query)
                val ok = runCatching {
                    ctx.startActivity(Intent(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    true
                }.getOrDefault(false)
                if (ok) ToolOutput(true, "已打开$label", "已直达系统「$label」页面。")
                else ToolOutput(false, "打开设置失败", "系统未能响应设置页面：$act")
            }

            "set_alarm", "alarm" -> {
                val hour = HarnessCore.mapInt(args, "hour", 8).coerceIn(0, 23)
                val minute = HarnessCore.mapInt(args, "minute", 0).coerceIn(0, 59)
                val msg = query.ifBlank { "Drawork 提醒" }
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, msg)
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val ok = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
                val hhmm = "%02d:%02d".format(java.util.Locale.US, hour, minute)
                if (ok) {
                    ToolOutput(
                        true,
                        if (en) "Alarm set $hhmm" else "已创建闹钟 $hhmm",
                        if (en) "Scheduled Android alarm at $hhmm ($msg)." else "已调用系统闹钟设置 $hhmm（$msg）。"
                    )
                } else {
                    ToolOutput(
                        false,
                        if (en) "Set alarm failed" else "创建闹钟失败",
                        if (en) "System Clock app declined SET_ALARM intent." else "系统闹钟组件未响应 SET_ALARM。"
                    )
                }
            }

            "app_flow", "flow" -> {
                executeAppFlowRecipe(ctx, phoneControl, app, args, en)
            }

            else -> ToolOutput(
                false,
                "unknown recipe $recipe",
                if (en) "Supported recipes: map_navigate, app_search, wechat_prep, open_settings, set_alarm, app_flow."
                else "支持的快捷脚本 recipe：map_navigate, app_search, wechat_prep, open_settings, set_alarm, app_flow。"
            )
        }

        if (out.ok && expectText.isNotBlank()) {
            val svc = DraAccessibilityService.current()
            if (svc == null) {
                return ToolOutput(
                    ok = false,
                    step = if (en) "Accessibility offline" else "无障碍未开启",
                    body = "${out.body}\n\n[Assertion FAILED]: Accessibility service is unavailable, cannot verify expected UI text '$expectText'."
                )
            }
            runCatching { Thread.sleep(450L) }
                val screenDump = runCatching {
                    svc.dumpNodes(maxNodes = 45).joinToString(" ") { "${it.text} ${it.desc} ${it.hint}" }
                }.getOrDefault("")
                if (!screenDump.contains(expectText, ignoreCase = true)) {
                    return ToolOutput(
                        ok = false,
                        step = if (en) "UI assert failed" else "页面断言未通过",
                        body = "${out.body}\n\n[Assertion FAILED]: expected UI text '$expectText' was not visible on screen."
                    )
                }
                return out.copy(body = "${out.body}\n[Assertion PASSED]: confirmed '$expectText' visible on screen.")
        }
        return out
    }

    private fun executeAppFlowRecipe(
        ctx: Context,
        phoneControl: PhoneControlEngine?,
        app: String,
        args: Map<String, Any?>,
        en: Boolean
    ): ToolOutput {
        @Suppress("UNCHECKED_CAST")
        val rawSteps = (args["steps"] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotBlank() }.orEmpty()
        if (rawSteps.isEmpty()) {
            return ToolOutput(
                false,
                "app_flow missing steps",
                if (en) "Provide `steps` (e.g. ['click:Search', 'type:query', 'scroll:down'])." else "请提供 steps 动作序列（如 ['click:搜索', 'type:关键词', 'scroll:down']）。"
            )
        }
        if (phoneControl != null && app.isNotBlank()) {
            phoneControl.executeComputerControl(mapOf("action" to "open_app", "detail" to app, "window" to "freeform"))
            runCatching { Thread.sleep(850L) }
        }
        val svc = DraAccessibilityService.current()
            ?: return ToolOutput(
                false,
                if (en) "Accessibility inactive" else "无障碍服务未开启",
                if (en) "Enable Accessibility service to run multi-step app_flow actions." else "执行多步 app_flow 需先开启无障碍权限。"
            )
        val logs = ArrayList<String>()
        EmergencyStopOverlay.show(ctx, if (en) "Running flow ($app) · Tap to stop" else "执行应用流 ($app) · 点此急停")
        try {
            for (step in rawSteps.take(12)) {
                if (EmergencyStopOverlay.emergencyFlag.get()) {
                    return ToolOutput(false, if (en) "Emergency stop" else "已急停", logs.joinToString("\n") + "\nStopped by user.")
                }
                val op = step.substringBefore(':').trim().lowercase()
                val arg = step.substringAfter(':', "").trim()
                when (op) {
                    "click", "tap" -> {
                        val res = svc.clickNodeByQuery(arg)
                        logs.add("click($arg): ${if (res.ok) "ok" else res.reason}")
                        if (!res.ok) return ToolOutput(false, "app_flow click failed", logs.joinToString("\n"))
                    }
                    "type", "input" -> {
                        val ok = svc.setText(arg)
                        logs.add("type($arg): ${if (ok) "ok" else "no editable node"}")
                        if (!ok) return ToolOutput(false, "app_flow type failed", logs.joinToString("\n"))
                    }
                    "scroll" -> {
                        val dir = if (arg.equals("up", true) || arg.equals("backward", true)) "up" else "down"
                        val ok = svc.scrollNodeByDirection(dir)
                        logs.add("scroll($dir): ${if (ok) "ok" else "failed"}")
                    }
                    "wait" -> {
                        val ms = (arg.toLongOrNull() ?: 500L).coerceIn(100L, 4000L)
                        runCatching { Thread.sleep(ms) }
                        logs.add("wait(${ms}ms)")
                    }
                    else -> logs.add("skip($step)")
                }
                runCatching { Thread.sleep(320L) }
            }
        } finally {
            EmergencyStopOverlay.hide()
        }
        return ToolOutput(
            true,
            if (en) "app_flow done (${logs.size} steps)" else "app_flow 完成 (${logs.size} 步)",
            logs.joinToString("\n")
        )
    }
}
