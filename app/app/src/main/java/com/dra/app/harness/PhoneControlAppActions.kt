package com.dra.app.harness

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import com.dra.app.MiniBrowserActivity
import com.dra.app.data.local.LocalRunService
import com.dra.app.ui.kit.FloatingBrowserBridge
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference


internal fun PhoneControlEngine.isPackageInstalledImpl(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ctx.packageManager.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                ctx.packageManager.getPackageInfo(pkg, 0)
            }
            true
        }.getOrDefault(false)
    }

internal fun PhoneControlEngine.executeAppDeepLinkImpl(args: Map<String, Any?>): ToolOutput {
        val rawUri = HarnessCore.mapStr(args, "uri").ifBlank { HarnessCore.mapStr(args, "url") }.trim()
        val appKey = HarnessCore.mapStr(args, "app")
            .ifBlank { HarnessCore.mapStr(args, "scheme") }
            .ifBlank { HarnessCore.mapStr(args, "detail") }
            .ifBlank { HarnessCore.mapStr(args, "target") }
            .trim()
        val query = HarnessCore.mapStr(args, "query")
            .ifBlank { HarnessCore.mapStr(args, "keyword") }
            .ifBlank { HarnessCore.mapStr(args, "q") }
            .trim()
        val windowPref = HarnessCore.mapStr(args, "window")
            .ifBlank { HarnessCore.mapStr(args, "window_mode") }
            .trim().lowercase()
        val useFreeform = windowPref != "full" && windowPref != "全屏"

        // 1. Direct URL Scheme / URI (`tel:`, `smsto:`, `mailto:`, `bilibili://...`, `https://...`)
        if (rawUri.isNotBlank() || appKey.contains("://") || appKey.startsWith("tel:", true) ||
            appKey.startsWith("smsto:", true) || appKey.startsWith("mailto:", true)
        ) {
            val targetUri = rawUri.ifBlank { appKey }
            if (targetUri.startsWith("http://", true) || targetUri.startsWith("https://", true)) {
                return executeBrowserControl(linkedMapOf("action" to "open", "url" to targetUri, "window" to if (useFreeform) "freeform" else "full"))
            }
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUri)).apply {
                addFlags(PhoneControlCatalog.buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = false))
            }
            val res = startIntentSmart(viewIntent, "", targetUri.substringBefore("://"), useFreeform)
            return if (res.launched) {
                ToolOutput(
                    true,
                    "deeplink $targetUri",
                    "已通过系统协议直接拉起: $targetUri (${if (res.verifiedFreeform) "系统小窗" else "原生页面"})"
                )
            } else {
                ToolOutput(false, "deeplink unavailable", "没有可处理协议 '$targetUri' 的已安装应用")
            }
        }

        if (appKey.isBlank()) {
            val supported = PhoneControlCatalog.DEEP_LINK_CATALOG.joinToString("、") { "${it.labelZh}(${it.id})" }
            return ToolOutput(false, "app_deeplink missing app", "请提供 'app' 或 'uri'。内置协议目录: $supported")
        }

        val spec = PhoneControlCatalog.DEEP_LINK_CATALOG.firstOrNull { d ->
            d.id.equals(appKey, true) || d.labelZh.equals(appKey, true) || d.aliases.any { it.equals(appKey, true) }
        } ?: PhoneControlCatalog.DEEP_LINK_CATALOG.firstOrNull { d ->
            d.labelZh.contains(appKey, true) || d.aliases.any { it.contains(appKey, true) }
        }

        if (spec == null) {
            // Fall back to regular package lookup without Accessibility blind clicking
            return launchApp(appKey, if (useFreeform) "freeform" else "full")
        }

        val encodedQ = Uri.encode(query) ?: java.net.URLEncoder.encode(query, "UTF-8")
        val schemeUri = when {
            query.isNotBlank() && spec.searchUriTemplate.isNotBlank() -> spec.searchUriTemplate.replace("{q}", encodedQ)
            else -> spec.homeUri
        }

        // Direct system action URI (tel: / smsto:)
        if (spec.pkg.isBlank()) {
            val sysIntent = Intent(Intent.ACTION_VIEW, Uri.parse(schemeUri)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val launched = startFirstResolvableIntent(listOf(sysIntent))
            return if (launched) ToolOutput(true, "deeplink ${spec.labelZh}", "已通过原生系统协议直达 ${spec.labelZh}: $schemeUri")
            else ToolOutput(false, "deeplink failed", "无法拉起系统协议: $schemeUri")
        }

        if (isPackageInstalledImpl(spec.pkg)) {
            val schemeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(schemeUri)).apply {
                setPackage(spec.pkg)
                addFlags(PhoneControlCatalog.buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = false))
            }
            val schemeRes = startIntentSmart(schemeIntent, spec.pkg, spec.labelZh, useFreeform)
            if (schemeRes.launched) {
                DraAccessibilityService.pinTargetPackage(spec.pkg)
                val hint = if (schemeRes.verifiedFreeform) "系统小窗直达" else "原生协议直达"
                return ToolOutput(true, "deeplink ${spec.labelZh}", "已通过 URL Scheme ($hint) 打开 ${spec.labelZh} ($schemeUri)")
            }
            // If specific search scheme failed, try launching main app package or web fallback in floating small window
            if (useFreeform && spec.webFallbackTemplate.isNotBlank() && onOpenFloatingBrowser != null) {
                val webUrl = spec.webFallbackTemplate.replace("{q}", encodedQ)
                onOpenFloatingBrowser?.invoke(webUrl, "${spec.labelZh} 小窗")
                return ToolOutput(true, "floating web ${spec.labelZh}", "系统限制外部 App 强小窗，已改为在内置悬浮小窗中打开 ${spec.labelZh}: $webUrl")
            }
            return launchApp(spec.pkg, if (useFreeform) "freeform" else "full")
        }

        // Target native app not installed: seamlessly fall back to built-in floating small-window web viewer
        if (spec.webFallbackTemplate.isNotBlank()) {
            val webUrl = spec.webFallbackTemplate.replace("{q}", encodedQ)
            return executeBrowserControl(linkedMapOf("action" to "open", "url" to webUrl, "window" to if (useFreeform) "freeform" else "full"))
        }
        return ToolOutput(false, "app not installed", "未检测到安装「${spec.labelZh}」(${spec.pkg}) 且无网页回退地址。")
    }

internal fun PhoneControlEngine.executeSystemApiActionImpl(args: Map<String, Any?>): ToolOutput {
        val action = HarnessCore.mapStr(args, "action", HarnessCore.mapStr(args, "kind", "device_status")).trim().lowercase()
        val title = HarnessCore.mapStr(args, "title").ifBlank { HarnessCore.mapStr(args, "summary") }.trim()
        val detail = HarnessCore.mapStr(args, "detail").ifBlank { HarnessCore.mapStr(args, "text") }.trim()
        return when (action) {
            "calendar", "event" -> {
                val beginMs = (args["begin_ms"] as? Number)?.toLong() ?: (System.currentTimeMillis() + 300_000L)
                val endMs = (args["end_ms"] as? Number)?.toLong() ?: (beginMs + 3_600_000L)
                val intent = Intent(Intent.ACTION_INSERT).apply {
                    data = CalendarContract.Events.CONTENT_URI
                    putExtra(CalendarContract.Events.TITLE, title.ifBlank { "Drawork 日程提醒" })
                    if (detail.isNotBlank()) putExtra(CalendarContract.Events.DESCRIPTION, detail)
                    val loc = HarnessCore.mapStr(args, "location")
                    if (loc.isNotBlank()) putExtra(CalendarContract.Events.EVENT_LOCATION, loc)
                    putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, beginMs)
                    putExtra(CalendarContract.EXTRA_EVENT_END_TIME, endMs)
                }
                if (startFirstResolvableIntent(listOf(intent))) {
                    ToolOutput(true, "calendar event", "已调用系统日历 API 预填日程：${title.ifBlank { "Drawork 日程提醒" }}")
                } else {
                    ToolOutput(false, "calendar unavailable", "设备缺少兼容的系统日历应用")
                }
            }
            "alarm" -> {
                val hour = HarnessCore.mapInt(args, "hour", 8).coerceIn(0, 23)
                val minute = HarnessCore.mapInt(args, "minute", 0).coerceIn(0, 59)
                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, title.ifBlank { detail }.ifBlank { "Drawork 闹钟" })
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                }
                if (startFirstResolvableIntent(listOf(intent))) {
                    ToolOutput(true, "set alarm $hour:${"%02d".format(minute)}", "已调用系统 AlarmClock API 拉起 %02d:%02d 闹钟设置".format(hour, minute))
                } else {
                    ToolOutput(false, "alarm unavailable", "无法调用系统闹钟 API")
                }
            }
            "timer" -> {
                val secs = HarnessCore.mapInt(args, "seconds", HarnessCore.mapInt(args, "length", 300)).coerceIn(1, 86400)
                val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, secs)
                    putExtra(AlarmClock.EXTRA_MESSAGE, title.ifBlank { detail }.ifBlank { "Drawork 计时器" })
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                }
                if (startFirstResolvableIntent(listOf(intent))) {
                    ToolOutput(true, "set timer ${secs}s", "已调用系统 AlarmClock API 创建 ${secs} 秒倒计时")
                } else {
                    ToolOutput(false, "timer unavailable", "无法调用系统倒计时 API")
                }
            }
            "share" -> {
                val body = detail.ifBlank { title }
                if (body.isBlank()) return ToolOutput(false, "share empty", "请提供需要分享的 'detail' 文本内容")
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    if (title.isNotBlank()) putExtra(Intent.EXTRA_SUBJECT, title)
                    putExtra(Intent.EXTRA_TEXT, body)
                }
                val chooser = Intent.createChooser(send, title.ifBlank { "分享内容" })?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                val ok = chooser != null && runCatching { ctx.startActivity(chooser); true }.getOrDefault(false)
                if (ok) ToolOutput(true, "system share", "已拉起系统原生分享面板 (${body.length} 字符)")
                else ToolOutput(false, "share failed", "无法打开系统分享面板")
            }
            "settings" -> {
                val targetSetting = detail.ifBlank { title }.trim().lowercase()
                val ok = when (targetSetting) {
                    "wifi", "wlan" -> startFirstResolvableIntent(listOf(Intent(Settings.ACTION_WIFI_SETTINGS)))
                    "bluetooth", "bt" -> startFirstResolvableIntent(listOf(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)))
                    "location", "gps" -> startFirstResolvableIntent(listOf(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)))
                    "sound", "volume" -> startFirstResolvableIntent(listOf(Intent(Settings.ACTION_SOUND_SETTINGS)))
                    "display", "screen" -> startFirstResolvableIntent(listOf(Intent(Settings.ACTION_DISPLAY_SETTINGS)))
                    "battery" -> openBatteryOptimizationSettings()
                    "overlay" -> openOverlaySettings()
                    "all_files", "storage" -> openAllFilesAccessSettings()
                    "accessibility" -> openAccessibilitySettings()
                    "autostart" -> openAutoStartSettings()
                    "developer", "freeform" -> openDeveloperFreeformSettings()
                    else -> openAppDetailsSettings()
                }
                if (ok) ToolOutput(true, "settings:$targetSetting", "已通过系统 Intent API 打开设置页: $targetSetting")
                else ToolOutput(false, "settings failed", "无法打开设置页: $targetSetting")
            }
            "clip", "setclip", "apps", "location", "gps" -> {
                executeComputerControl(linkedMapOf("action" to action, "detail" to detail))
            }
            "device_status", "status" -> readDeviceStatus(args)
            else -> ToolOutput(false, "unknown system_api action", "支持 action: calendar | alarm | timer | share | settings | clip | setclip | apps | location | device_status")
        }
    }

internal fun PhoneControlEngine.readDeviceStatusImpl(args: Map<String, Any?> = emptyMap()): ToolOutput {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val pct = runCatching { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 }.getOrDefault(-1)
        val batIntent = runCatching { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        val plugged = batIntent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val charging = plugged != 0
        val netType = runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
            when {
                caps == null -> "离线"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝网络"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "已连接"
            }
        }.getOrDefault("未知")
        val stat = runCatching { StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val freeGb = if (stat != null) stat.availableBytes / (1024.0 * 1024.0 * 1024.0) else 0.0
        val totalGb = if (stat != null) stat.totalBytes / (1024.0 * 1024.0 * 1024.0) else 0.0
        val perms = permissionStatus()
        val body = buildString {
            append("设备品牌: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (ROM适配: ").append(oemBrand()).append(")\n")
            append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            if (pct >= 0) append("电量: ").append(pct).append("%").append(if (charging) " (充电中)" else "").append('\n')
            append("网络: ").append(netType).append('\n')
            append("存储可用: ").append("%.1f".format(freeGb)).append(" GB / ").append("%.1f".format(totalGb)).append(" GB\n")
            append("核心权限就绪: ").append(perms.grantedCount).append('/').append(perms.totalCount)
            append(" [通知=${perms.notificationsReady}, 文件=${perms.allFilesReady}, 悬浮窗=${perms.overlayReady}, 电池无限制=${perms.batteryUnrestrictedReady}, 定位=${perms.locationReady}, 无障碍兜底=${perms.accessibilityReady}]")
        }
        return ToolOutput(true, "device_status (${oemBrand()})", body)
    }

internal fun PhoneControlEngine.launchAppImpl(query: String, windowMode: String = "freeform"): ToolOutput {
        val useFreeform = windowMode != "full"
        val pm = ctx.packageManager
        val direct = pm.getLaunchIntentForPackage(query)
        if (direct != null) {
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(query, 0)).toString() }.getOrDefault(query)
            direct.addFlags(PhoneControlCatalog.buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = useFreeform))
            val result = startIntentSmart(direct, query, label, useFreeform)
            return if (result.launched) {
                DraAccessibilityService.pinTargetPackage(query)
                val desc = when {
                    useFreeform && result.verifiedFreeform -> "已以系统小窗模式打开 $label ($query) [${oemBrand()}]"
                    useFreeform -> "已打开 $label ($query)。[${oemBrand()}] 当前系统策略未放行第三方强制小窗（可在「开发者选项」打开「启用可自由调整大小的窗口」或从控制面板打开内置悬浮小窗）。"
                    else -> "已打开 $label ($query)"
                }
                ToolOutput(true, "launched $label (${if (result.verifiedFreeform) "freeform" else "full"})", desc)
            } else {
                ToolOutput(false, "launch failed", "Failed to start $query")
            }
        }
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val candidates = pm.queryIntentActivities(main, 0)
        val match = candidates.firstOrNull { ri ->
            val lbl = ri.loadLabel(pm)?.toString().orEmpty()
            lbl.equals(query, ignoreCase = true) || ri.activityInfo.packageName.equals(query, ignoreCase = true)
        } ?: candidates.firstOrNull { ri ->
            val lbl = ri.loadLabel(pm)?.toString().orEmpty()
            lbl.contains(query, ignoreCase = true) || ri.activityInfo.packageName.contains(query, ignoreCase = true)
        } ?: return ToolOutput(false, "app not found", "No launchable app matching '$query'.")
        val pkg = match.activityInfo.packageName
        val label = match.loadLabel(pm)?.toString()?.ifBlank { pkg } ?: pkg
        val intent = pm.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(PhoneControlCatalog.buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = useFreeform))
        } ?: return ToolOutput(false, "launch failed", "No launcher intent for $pkg.")
        val result = startIntentSmart(intent, pkg, label, useFreeform)
        return if (result.launched) {
            DraAccessibilityService.pinTargetPackage(pkg)
            val desc = when {
                useFreeform && result.verifiedFreeform -> "已以系统小窗模式打开 $label ($pkg) [${oemBrand()}]"
                useFreeform -> "已打开 $label ($pkg)。[${oemBrand()}] 当前系统策略未放行第三方强制小窗（可在「开发者选项」打开「启用可自由调整大小的窗口」或从控制面板打开内置悬浮小窗）。"
                else -> "已打开 $label ($pkg)"
            }
            ToolOutput(true, "launched $label (${if (result.verifiedFreeform) "freeform" else "full"})", desc)
        } else {
            ToolOutput(false, "launch failed", "Could not start $pkg")
        }
    }

internal fun PhoneControlEngine.launchIntentInFreeformImpl(intent: Intent, pkg: String, appLabel: String): Pair<Boolean, Boolean> {
        val r = startIntentSmart(intent, pkg, appLabel, useFreeform = true)
        return r.launched to r.verifiedFreeform
    }

    internal data class LaunchResult(val launched: Boolean, val verifiedFreeform: Boolean)

internal fun PhoneControlEngine.startIntentSmart(intent: Intent, pkg: String, appLabel: String, useFreeform: Boolean): LaunchResult {
        var started = false
        val brand = oemBrand()
        if (useFreeform) {
            injectOemFreeformIntentExtras(intent, brand)

            // 1. Xiaomi MIUI 13–14 / HyperOS 1–2 native MultiWindow API reflection
            if (brand == "xiaomi") {
                val miuiBundle = buildMiuiFreeformBundle(pkg)
                if (miuiBundle != null) {
                    started = runCatching {
                        ctx.startActivity(intent, miuiBundle)
                        true
                    }.onFailure {
                        Log.w("DraPhoneControl", "MIUI/HyperOS freeform bundle failed for $pkg: ${it.message}")
                    }.getOrDefault(false)
                }
            }

            // 2. OPPO / OnePlus / Realme ColorOS 13–16 ZoomWindow reflection
            if (!started && brand == "oplus") {
                started = tryLaunchOplusZoomWindow(intent)
            }

            // 3. Huawei HarmonyOS / Honor MagicOS 8–9 ActivityOptionsEx reflection
            if (!started && (brand == "huawei" || brand == "honor")) {
                val hwBundle = buildHuaweiHonorFreeformBundle(brand)
                if (hwBundle != null) {
                    started = runCatching {
                        ctx.startActivity(intent, hwBundle)
                        true
                    }.getOrDefault(false)
                }
            }

            // 4. Standard Android 7–16 ActivityOptions (windowingMode=5 / OEM mode hints) + LaunchBounds
            if (!started) {
                val optsBundle = buildFreeformOptionsBundle(includeWindowingMode = true, brand = brand)
                if (optsBundle != null) {
                    started = runCatching {
                        ctx.startActivity(intent, optsBundle)
                        true
                    }.onFailure {
                        Log.w("DraPhoneControl", "Freeform windowingMode bundle failed for $pkg: ${it.message}")
                    }.getOrDefault(false)
                }
            }

            // 5. Bounds-only freeform hint
            if (!started) {
                val boundsOnly = buildFreeformOptionsBundle(includeWindowingMode = false, brand = brand)
                if (boundsOnly != null) {
                    started = runCatching {
                        ctx.startActivity(intent, boundsOnly)
                        true
                    }.getOrDefault(false)
                }
            }
        }

        val ok = if (started) true else runCatching {
            ctx.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!ok) return LaunchResult(launched = false, verifiedFreeform = false)

        // Verify actual window state via Accessibility; if OEM (MIUI/HyperOS/ColorOS/etc.) forced fullscreen,
        // automatically invoke semantic Accessibility Recents freeform assist to pull the app into a real small window.
        var verifiedFreeform = pkg == ctx.packageName
        if (useFreeform && !verifiedFreeform && pkg.isNotBlank()) {
            val svc = DraAccessibilityService.current()
            if (svc != null) {
                runCatching { Thread.sleep(360) }
                verifiedFreeform = svc.isAppWindowSmallFreeform(pkg)
                if (!verifiedFreeform) {
                    verifiedFreeform = svc.tryTriggerRecentsFreeformViaAccessibility(appLabel, pkg)
                }
            }
        }

        notifyAppLaunchStatus(appLabel, useFreeform && verifiedFreeform)
        return LaunchResult(launched = true, verifiedFreeform = verifiedFreeform)
    }

private fun PhoneControlEngine.injectOemFreeformIntentExtras(intent: Intent, brand: String) {
        when (brand) {
            "xiaomi" -> {
                intent.putExtra("miui.intent.extra.WINDOW_MODE", PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                intent.putExtra("android.activity.windowingMode", PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                intent.putExtra("is_small_window", true)
            }
            "oplus" -> {
                intent.putExtra("oplus_window_mode", 100)
                intent.putExtra("oplus_zoom_window_mode", 1)
            }
            "vivo" -> {
                intent.putExtra("vivo_freeform_mode", true)
                intent.putExtra("smartwindow_launch_mode", 1)
                intent.putExtra("vivo.intent.extra.FREEFORM", true)
            }
            "huawei", "honor" -> {
                intent.putExtra("hwMultiWindowMode", 102)
            }
            "samsung" -> {
                intent.putExtra("samsung.activity.windowingMode", PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
            }
        }
    }

private fun PhoneControlEngine.tryLaunchOplusZoomWindow(intent: Intent): Boolean {
        return runCatching {
            val mgrCls = Class.forName("com.oplus.zoomwindow.OplusZoomWindowManager")
            val mgr = mgrCls.getMethod("getInstance").invoke(null) ?: return false
            val b = buildFreeformOptionsBundle(includeWindowingMode = true, brand = "oplus") ?: Bundle()
            b.putInt("extra_window_mode", 100)
            val m = mgrCls.methods.firstOrNull { it.name == "startZoomWindow" && it.parameterTypes.size == 4 }
            if (m != null) {
                val res = m.invoke(mgr, intent, b, 0, ctx.packageName)
                (res as? Int ?: -1) >= 0
            } else {
                false
            }
        }.getOrDefault(false)
    }

private fun PhoneControlEngine.buildHuaweiHonorFreeformBundle(brand: String): Bundle? {
        val bounds = freeformLaunchRect()
        val opts = ActivityOptions.makeBasic()
        runCatching { opts.setLaunchBounds(bounds) }
        val mode = 102
        val clsName = if (brand == "honor") "com.hihonor.android.app.ActivityOptionsEx" else "com.huawei.android.app.ActivityOptionsEx"
        val applied = runCatching {
            val cls = Class.forName(clsName)
            cls.getMethod("setLaunchWindowingMode", ActivityOptions::class.java, Int::class.javaPrimitiveType)
                .invoke(null, opts, mode)
            true
        }.getOrDefault(false)
        if (!applied) applyWindowingMode(opts, mode)
        return runCatching {
            opts.toBundle()?.apply {
                putInt("hwMultiWindowMode", mode)
                putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, mode)
            }
        }.getOrNull()
    }

internal fun PhoneControlEngine.notifyAppLaunchStatus(appLabel: String, useFreeform: Boolean) {
        LocalRunService.updateProgress(
            ctx = ctx,
            title = "Drawork · 操控中",
            body = if (useFreeform) "正在以系统小窗操控 $appLabel" else "正在运行 $appLabel",
            controllingApp = appLabel
        )
    }

private fun PhoneControlEngine.freeformLaunchRect(): Rect {
        val dm = ctx.resources.displayMetrics
        val w = (dm.widthPixels * 0.80f).toInt().coerceAtLeast(560)
        val h = (dm.heightPixels * 0.56f).toInt().coerceAtLeast(680)
        val left = ((dm.widthPixels - w) / 2).coerceAtLeast(24)
        val top = ((dm.heightPixels - h) / 2).coerceAtLeast(110)
        return Rect(left, top, left + w, top + h)
    }

private fun PhoneControlEngine.buildMiuiFreeformBundle(pkg: String): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val cls = runCatching { Class.forName("android.util.MiuiMultiWindowUtils") }.getOrNull() ?: return null
        val miuiRect = runCatching {
            cls.getMethod("getFreeformRect", Context::class.java).invoke(null, ctx) as? Rect
        }.getOrNull() ?: freeformLaunchRect()

        val opts: ActivityOptions = runCatching {
            runCatching {
                cls.getMethod(
                    "getActivityOptions",
                    Context::class.java,
                    String::class.java,
                    Boolean::class.javaPrimitiveType,
                    Boolean::class.javaPrimitiveType
                ).invoke(null, ctx, pkg, true, false) as? ActivityOptions
            }.getOrNull() ?: runCatching {
                cls.getMethod(
                    "getActivityOptions",
                    Context::class.java,
                    String::class.java,
                    Boolean::class.javaPrimitiveType
                ).invoke(null, ctx, pkg, true) as? ActivityOptions
            }.getOrNull() ?: runCatching {
                cls.getMethod("getActivityOptions", Context::class.java, String::class.java)
                    .invoke(null, ctx, pkg) as? ActivityOptions
            }.getOrNull()
        }.getOrNull() ?: return null

        runCatching { opts.setLaunchBounds(miuiRect) }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }
        }
        return runCatching {
            opts.toBundle()?.apply {
                putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                putInt("miui.intent.extra.WINDOW_MODE", PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                putBoolean("miui.freeform", true)
            }
        }.getOrNull()
    }

private fun PhoneControlEngine.buildFreeformOptionsBundle(includeWindowingMode: Boolean = true, brand: String = oemBrand()): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val bounds = freeformLaunchRect()
        val opts = ActivityOptions.makeBasic()
        runCatching { opts.setLaunchBounds(bounds) }
        if (includeWindowingMode) {
            val modeId = when (brand) {
                "oplus" -> 100
                "vivo" -> 106
                "huawei", "honor" -> 102
                else -> PhoneControlCatalog.WINDOWING_MODE_FREEFORM
            }
            applyWindowingMode(opts, modeId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            runCatching {
                opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }
        }
        return runCatching {
            opts.toBundle()?.apply {
                if (includeWindowingMode) {
                    when (brand) {
                        "xiaomi" -> {
                            putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                            putInt("miui.intent.extra.WINDOW_MODE", PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                            putBoolean("miui.freeform", true)
                        }
                        "oplus" -> {
                            putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, 100)
                            putInt("oplus_window_mode", 100)
                            putInt("oplus.window.mode", 100)
                            putInt("oplus_zoom_window_mode", 1)
                        }
                        "vivo" -> {
                            putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, 106)
                            putBoolean("vivo_freeform_mode", true)
                            putInt("smartwindow_launch_mode", 1)
                        }
                        "huawei", "honor" -> {
                            putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, 102)
                            putInt("hwMultiWindowMode", 102)
                        }
                        "samsung" -> {
                            putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                            putInt("samsung.activity.windowingMode", PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                        }
                        else -> {
                            putInt(PhoneControlCatalog.KEY_LAUNCH_WINDOWING_MODE, PhoneControlCatalog.WINDOWING_MODE_FREEFORM)
                        }
                    }
                }
            }
        }.getOrNull()
    }

private fun PhoneControlEngine.applyWindowingMode(opts: ActivityOptions, mode: Int) {
        runCatching {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(opts, mode)
        }
    }

    @Suppress("DEPRECATION")
internal fun PhoneControlEngine.readCurrentLocationImpl(): ToolOutput {
        val fineOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fineOk && !coarseOk) {
            return ToolOutput(
                false,
                "location permission needed",
                "定位权限未开启。请授权精准或大致定位权限后重试。"
            )
        }
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return ToolOutput(false, "location unavailable", "Device LocationManager unavailable.")
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).filter { p -> runCatching { lm.isProviderEnabled(p) }.getOrDefault(false) || lm.allProviders.contains(p) }
        var best: Location? = null
        for (p in providers) {
            val candidate = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || candidate.time > best.time) best = candidate
        }
        if (best == null || (System.currentTimeMillis() - best.time) > 120_000L) {
            // Try NETWORK_PROVIDER first for fast indoor Wi-Fi/cell fixes, then GPS_PROVIDER as fallback.
            val orderedActive = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
                .filter { it in providers }
                .ifEmpty { listOf(LocationManager.NETWORK_PROVIDER) }
            for (activeProv in orderedActive) {
                val latch = CountDownLatch(1)
                val freshRef = AtomicReference<Location?>(null)
                val cancel = CancellationSignal()
                val exec = Executors.newSingleThreadExecutor()
                try {
                    LocationManagerCompat.getCurrentLocation(lm, activeProv, cancel, exec) { loc ->
                        freshRef.set(loc)
                        latch.countDown()
                    }
                    val waitMs = if (activeProv == LocationManager.NETWORK_PROVIDER) 2500L else 3500L
                    latch.await(waitMs, TimeUnit.MILLISECONDS)
                    cancel.cancel()
                } catch (e: Throwable) {
                    DraLog.w("PhoneControlEngine", "Location fetch ($activeProv) interrupted or failed", e)
                } finally {
                    exec.shutdownNow()
                }
                val got = freshRef.get()
                if (got != null) {
                    best = got
                    break
                }
            }
        }
        val loc = best ?: return ToolOutput(
            false,
            "location unavailable",
            "无法获取当前位置，请确认手机系统定位开关（GPS）已打开。"
        )
        val addrText = runCatching {
            val geo = Geocoder(ctx, Locale.getDefault())
            val list = geo.getFromLocation(loc.latitude, loc.longitude, 1).orEmpty()
            list.firstOrNull()?.let { a ->
                listOfNotNull(a.adminArea, a.locality, a.subLocality, a.thoroughfare, a.featureName)
                    .distinct()
                    .joinToString("")
            }.orEmpty()
        }.getOrDefault("")
        val body = buildString {
            append("lat=").append(loc.latitude).append(", lon=").append(loc.longitude).append('\n')
            append("accuracy_m=").append(loc.accuracy.toInt()).append(", provider=").append(loc.provider.orEmpty())
            if (addrText.isNotBlank()) append('\n').append("address=").append(addrText)
        }
        return ToolOutput(true, "location (${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)})", body)
    }
