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


class PhoneControlEngine(internal val ctx: Context) {

    @Volatile
    var onOpenFloatingBrowser: ((url: String, title: String) -> Unit)? = null

    fun permissionStatus(): DevicePermissionStatus {
        val cn = ComponentName(ctx, DraAccessibilityService::class.java)
        val expectedFull = cn.flattenToString()?.lowercase().orEmpty()
        val expectedShort = cn.flattenToShortString()?.lowercase().orEmpty()
        val myPkgPrefix = "${ctx.packageName.lowercase()}/"
        val accSetting = runCatching {
            val enabled = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            enabled.split(':').any { token ->
                val t = token.trim().lowercase()
                t == expectedFull || t == expectedShort
            }
        }.getOrDefault(false)
        val binderConnected = runCatching {
            val am = ctx.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    val id = info.id.orEmpty().trim().lowercase()
                    id == expectedFull || id == expectedShort ||
                        (id.startsWith(myPkgPrefix) && id.contains(DraAccessibilityService::class.java.simpleName, ignoreCase = true))
                } == true
        }.getOrDefault(false)
        val serviceAlive = DraAccessibilityService.isRunning()
        val accReady = serviceAlive || binderConnected || accSetting
        val accStalled = accSetting && !serviceAlive && !binderConnected
        val overlayOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true
        val camOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val notifOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
        val filesOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
        val locOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val batteryOk = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
                pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
            }.getOrDefault(false)
        } else true
        return DevicePermissionStatus(
            accessibilityReady = if (accStalled) false else accReady,
            overlayReady = overlayOk,
            cameraReady = camOk,
            notificationsReady = notifOk,
            allFilesReady = filesOk,
            locationReady = locOk,
            batteryUnrestrictedReady = batteryOk,
            accessibilityStalled = accStalled
        )
    }

    /** First-launch minimal runtime permissions ONLY (Notifications on Android 13+; zero sensitive upfront prompts). */
    fun missingBasicFirstLaunchPermissions(): List<String> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return listOf(Manifest.permission.POST_NOTIFICATIONS)
        }
        return emptyList()
    }

    fun missingLocationPermissions(): List<String> {
        val fineGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        return if (!fineGranted && !coarseGranted) {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        } else emptyList()
    }

    fun missingMediaStoragePermissions(): List<String> {
        val out = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                out.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                out.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            out.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            out.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        return out
    }

    fun missingRuntimePermissions(): List<String> {
        val out = ArrayList<String>()
        out.addAll(missingBasicFirstLaunchPermissions())
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            out.add(Manifest.permission.CAMERA)
        }
        out.addAll(missingLocationPermissions())
        out.addAll(missingMediaStoragePermissions())
        return out.distinct()
    }

    fun oemBrand(): String {
        val m = "${Build.MANUFACTURER} ${Build.BRAND}".lowercase()
        return when {
            m.contains("xiaomi") || m.contains("redmi") || m.contains("poco") -> "xiaomi"
            m.contains("oppo") || m.contains("oneplus") || m.contains("realme") -> "oplus"
            m.contains("vivo") || m.contains("iqoo") -> "vivo"
            m.contains("honor") -> "honor"
            m.contains("huawei") -> "huawei"
            m.contains("samsung") -> "samsung"
            m.contains("meizu") -> "meizu"
            else -> "android"
        }
    }

    data class PermissionStepSpec(
        val key: String,
        val titleZh: String,
        val titleEn: String,
        val descZh: String,
        val descEn: String,
        val granted: Boolean
    )

    fun permissionPipelineSteps(): List<PermissionStepSpec> {
        val st = permissionStatus()
        val runtimeMissing = missingRuntimePermissions().isNotEmpty()
        return listOf(
            PermissionStepSpec(
                key = "runtime",
                titleZh = "基础运行时权限（通知/相机/定位）",
                titleEn = "Runtime Permissions (Notif / Camera / GPS)",
                descZh = "一次性原生系统弹窗批量授予",
                descEn = "Batch OS dialog for runtime permissions",
                granted = !runtimeMissing
            ),
            PermissionStepSpec(
                key = "battery",
                titleZh = "后台保活（电池无限制）",
                titleEn = "Unrestricted Battery",
                descZh = "弹出系统单选框，防止后台中断 Agent 执行",
                descEn = "Direct OS battery whitelist prompt",
                granted = st.batteryUnrestrictedReady
            ),
            PermissionStepSpec(
                key = "overlay",
                titleZh = "悬浮窗与小窗权限",
                titleEn = "Display Over Other Apps",
                descZh = "直达当前应用开关，支持悬浮小窗浏览器",
                descEn = "Required for floating mini-browser & HUD",
                granted = st.overlayReady
            ),
            PermissionStepSpec(
                key = "all_files",
                titleZh = "所有文件管理权限",
                titleEn = "All Files Storage Access",
                descZh = "直达当前应用文件开关，本地直接读写文档与代码",
                descEn = "Required for local workspace R/W access",
                granted = st.allFilesReady
            ),
            PermissionStepSpec(
                key = "accessibility",
                titleZh = "无障碍辅控（按需兜底）",
                titleEn = "Accessibility Bridge (Fallback)",
                descZh = "优先使用 API/MCP 直达；仅无接口时用于界面兜底",
                descEn = "Fallback UI tree bridge when no API/DeepLink exists",
                granted = st.accessibilityReady
            )
        )
    }

    fun openPermissionStep(key: String): Boolean = when (key) {
        "battery" -> openBatteryOptimizationSettings()
        "overlay" -> openOverlaySettings()
        "all_files", "storage" -> openAllFilesAccessSettings()
        "notifications" -> openNotificationSettings()
        "accessibility" -> openAccessibilitySettings()
        "autostart" -> openAutoStartSettings()
        "developer" -> openDeveloperFreeformSettings()
        else -> openAppDetailsSettings()
    }

    fun openDeveloperFreeformSettings(): Boolean {
        return startFirstResolvableIntent(
            listOf(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            )
        )
    }

    internal fun startFirstResolvableIntent(candidates: List<Intent>): Boolean {
        for (raw in candidates) {
            val intent = Intent(raw).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            val ok = runCatching {
                ctx.startActivity(intent)
                true
            }.getOrDefault(false)
            if (ok) return true
        }
        return false
    }

    fun openBatteryOptimizationSettings(): Boolean {
        val candidates = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            candidates.add(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
        }
        when (oemBrand()) {
            "xiaomi" -> candidates.add(
                Intent().setComponent(ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                    .putExtra("package_name", ctx.packageName)
                    .putExtra("package_label", "Drawork")
            )
            "oplus" -> {
                candidates.add(Intent().setComponent(ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerControlActivity")))
                candidates.add(Intent().setComponent(ComponentName("com.coloros.oppoguardelf", "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity")))
            }
            "vivo" -> candidates.add(Intent().setComponent(ComponentName("com.iqoo.powersaving", "com.iqoo.powersaving.PowerSavingManagerActivity")))
            "huawei" -> candidates.add(Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")))
            "honor" -> candidates.add(Intent().setComponent(ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.optimize.process.ProtectActivity")))
            "samsung" -> candidates.add(Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            candidates.add(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        return startFirstResolvableIntent(candidates)
    }

    fun openAutoStartSettings(): Boolean {
        val brandSpecific = when (oemBrand()) {
            "xiaomi" -> listOf(
                Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")),
                Intent().setComponent(ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"))
                    .putExtra("package_name", ctx.packageName)
                    .putExtra("package_label", "Drawork")
            )
            "oplus" -> listOf(
                Intent().setComponent(ComponentName("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity")),
                Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")),
                Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"))
            )
            "vivo" -> listOf(
                Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")),
                Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"))
            )
            "huawei" -> listOf(
                Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
                Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"))
            )
            "honor" -> listOf(
                Intent().setComponent(ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity")),
                Intent().setComponent(ComponentName("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"))
            )
            "samsung" -> listOf(
                Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")),
                Intent().setComponent(ComponentName("com.samsung.android.sm_cn", "com.samsung.android.sm.ui.ram.AutoRunActivity"))
            )
            "meizu" -> listOf(
                Intent().setComponent(ComponentName("com.meizu.safe", "com.meizu.safe.permission.SmartBGActivity"))
            )
            else -> emptyList()
        }
        return startFirstResolvableIntent(
            brandSpecific + listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
            )
        )
    }

    fun openAllFilesAccessSettings(): Boolean {
        val candidates = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            candidates.add(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            candidates.add(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        return startFirstResolvableIntent(candidates)
    }

    fun openNotificationSettings(): Boolean {
        val candidates = ArrayList<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            candidates.add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply { putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName) })
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        return startFirstResolvableIntent(candidates)
    }

    fun openAccessibilitySettings(): Boolean {
        val cn = ComponentName(ctx, DraAccessibilityService::class.java).flattenToString().orEmpty()
        val argsBundle = Bundle().apply { putString(":settings:fragment_args_key", cn) }
        val candidates = listOf(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                putExtra(":settings:fragment_args_key", cn)
                putExtra(":settings:show_fragment_args", argsBundle)
            },
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent().apply { setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$AccessibilitySettingsActivity")) },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
            Intent(Settings.ACTION_SETTINGS)
        )
        return startFirstResolvableIntent(candidates)
    }

    fun openOverlaySettings(): Boolean {
        val candidates = ArrayList<Intent>()
        when (oemBrand()) {
            "xiaomi" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }
                candidates.add(
                    Intent("miui.intent.action.APP_PERM_EDITOR")
                        .setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
                        .putExtra("extra_pkgname", ctx.packageName)
                )
            }
            "oplus" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }
                candidates.add(Intent().setComponent(ComponentName("com.oplus.safecenter", "com.oplus.safecenter.sysfloatwindow.FloatWindowListActivity")))
                candidates.add(Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.sysfloatwindow.FloatWindowListActivity")))
            }
            "vivo" -> {
                candidates.add(
                    Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity"))
                        .putExtra("packagename", ctx.packageName)
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }
            }
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            candidates.add(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        return startFirstResolvableIntent(candidates)
    }

    fun openAppDetailsSettings(): Boolean {
        return startFirstResolvableIntent(
            listOf(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
                Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
                Intent(Settings.ACTION_SETTINGS)
            )
        )
    }

    fun executeComputerControl(args: Map<String, Any?>): ToolOutput {
        val action = HarnessCore.mapStr(args, "action", "screen").trim().lowercase()
        val detail = HarnessCore.mapStr(args, "detail")

        when (action) {
            "clip" -> {
                val text = runCatching {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = cm?.primaryClip
                    if (clip != null && clip.itemCount > 0) clip.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty() else ""
                }.getOrDefault("")
                return ToolOutput(true, "clipboard", text.ifBlank { "(clipboard empty)" })
            }
            "setclip" -> {
                val ok = runCatching {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("drawork", detail))
                    cm != null
                }.getOrDefault(false)
                return if (ok) ToolOutput(true, "set clipboard", "Copied ${detail.length} chars to clipboard.")
                else ToolOutput(false, "set clipboard failed", "Unable to write system clipboard from background.")
            }
            "apps" -> {
                val pm = ctx.packageManager ?: return ToolOutput(true, "installed apps (0)", "")
                val main = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) }
                val apps = pm.queryIntentActivities(main, 0).orEmpty().take(45).map { ri ->
                    val label = ri.loadLabel(pm)?.toString().orEmpty()
                    "$label (${ri.activityInfo.packageName})"
                }.distinct().sorted()
                return ToolOutput(true, "installed apps (${apps.size})", apps.joinToString("\n"))
            }
            "open_app", "launch" -> {
                val query = detail.ifBlank { HarnessCore.mapStr(args, "target") }.ifBlank { HarnessCore.mapStr(args, "app") }.trim()
                if (query.isBlank()) return ToolOutput(false, "open_app missing name", "Provide 'detail' with app name or package ID.")
                val windowPref = HarnessCore.mapStr(args, "window")
                    .ifBlank { HarnessCore.mapStr(args, "window_mode") }
                    .ifBlank { HarnessCore.mapStr(args, "mode") }
                    .trim().lowercase()
                val windowMode = if (windowPref in setOf("full", "fullscreen", "全屏")) "full" else "freeform"
                return launchApp(query, windowMode)
            }
            "location", "gps" -> {
                return readCurrentLocationImpl()
            }
        }

        val svc = DraAccessibilityService.current()
            ?: return ToolOutput(
                false,
                "无障碍未开启",
                "Phone Accessibility Service is not enabled yet. Ask the user to enable Drawork in Settings -> Permission Tier / Accessibility Settings."
            )

        // 全权模式下直通；否则同时校验真实焦点窗口与目标窗口，防止绕过安装器/系统设置拦截
        val isFullAccess = SandboxPolicy.isCurrentThreadFullAccess()
        PhoneControlGuard.checkAllowed(svc.foregroundPackageForGuard(), action, fullAccess = isFullAccess)?.let { blockedMsg ->
            return ToolOutput(false, "safety blocked", blockedMsg)
        }
        PhoneControlGuard.checkAllowed(svc.activePackage(), action, fullAccess = isFullAccess)?.let { blockedMsg ->
            return ToolOutput(false, "safety blocked", blockedMsg)
        }

        val metrics = ctx.resources.displayMetrics
        val w = metrics.widthPixels.toFloat().coerceAtLeast(720f)
        val h = metrics.heightPixels.toFloat().coerceAtLeast(1280f)
        val preferPkg = HarnessCore.mapStr(args, "pkg")
            .ifBlank { HarnessCore.mapStr(args, "package") }
            .ifBlank { DraAccessibilityService.pinnedTargetPkg }

        return when (action) {
            "screen", "info", "windows" -> {
                val nodes = svc.dumpNodes(95, preferPkg)
                val pkg = svc.activePackage()
                val winSummary = svc.describeWindowsSummary(preferPkg)
                val hasMini = nodes.any { it.windowState == "mini" } || winSummary.contains("/mini")
                val body = buildString {
                    append("target_pkg=").append(pkg).append(" screen=").append(w.toInt()).append('x').append(h.toInt())
                    append(" nodes=").append(nodes.size).append('\n')
                    append("windows: ").append(winSummary).append('\n')
                    if (hasMini) {
                        append("NOTICE: Small window is currently shrunk/mini! Use pure semantic Accessibility click (`#index` / text / viewId) or switch to `browser_control` (headless DOM) / `app_deeplink` — DO NOT use raw x,y coordinates.\n")
                    } else {
                        append("(Use click with detail='#index' or node text/viewId for resize-safe Accessibility ACTION_CLICK; never guess image coordinates)\n")
                    }
                    nodes.forEach { n ->
                        val lbl = n.label.ifBlank { "(${n.cls} ${n.viewId})" }
                        val flags = buildList {
                            if (n.clickable) add("click")
                            if (n.editable) add("edit")
                            if (n.scrollable) add("scroll")
                            if (n.checked) add("checked")
                            if (n.windowKind == "freeform") add(if (n.windowState == "mini") "freeform:mini" else "freeform")
                        }.joinToString(",")
                        append("[#${n.index}] \"$lbl\"")
                        if (n.viewId.isNotBlank()) append(" id=${n.viewId}")
                        if (flags.isNotBlank()) append(" [$flags]")
                        append('\n')
                    }
                }
                ToolOutput(true, "screen $pkg (${nodes.size})", body)
            }
            "back" -> ToolOutput(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK), "back", "Pressed system Back.")
            "home" -> ToolOutput(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME), "home", "Returned to Home screen.")
            "recents" -> ToolOutput(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS), "recents", "Opened Recents.")
            "notifications" -> ToolOutput(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS), "notifications", "Opened notification shade.")
            "click", "tap", "long_press" -> {
                val longClick = action == "long_press"
                val rawTarget = detail.ifBlank { HarnessCore.mapStr(args, "target") }.trim()
                val xy = if (rawTarget.startsWith("#") || rawTarget.startsWith("node:", true)) null else PhoneControlCatalog.parsePairXY(rawTarget, args)
                if (xy != null) {
                    val res = svc.clickAtScreenPointSemanticFirst(xy.first.toInt(), xy.second.toInt(), longClick, preferPkg = preferPkg)
                    val mode = if (res.viaAction) "node ACTION_CLICK" else "gesture"
                    ToolOutput(res.ok, "$action (${res.label})", if (res.ok) "Clicked '${res.label}' via $mode." else "Click blocked/failed: ${res.reason}")
                } else if (rawTarget.isNotBlank()) {
                    val res = svc.clickNodeByQuery(rawTarget, longClick, preferPkg = preferPkg)
                    val mode = if (res.viaAction) "Accessibility ACTION_CLICK (resize-safe)" else "node-center gesture"
                    ToolOutput(
                        res.ok,
                        "$action '${res.label.ifBlank { rawTarget }}'",
                        if (res.ok) "Clicked '${res.label}' via $mode."
                        else "${res.reason}. Run computer_control(action='screen') first or switch to browser_control/app_deeplink."
                    )
                } else {
                    ToolOutput(false, "$action missing target", "Provide element text, viewId, or '#index' from screen tree.")
                }
            }
            "scroll", "swipe", "drag" -> {
                val coords = Regex("-?\\d+(?:\\.\\d+)?").findAll(detail).map { it.value.toFloat() }.toList()
                val ok = if (coords.size >= 4) {
                    svc.swipe(coords[0], coords[1], coords[2], coords[3], 340L)
                } else {
                    val semanticFirst = svc.scrollNodeByDirection(detail, preferPkg)
                    if (semanticFirst) true else when (detail.trim().lowercase()) {
                        "down" -> svc.swipe(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f)
                        "up" -> svc.swipe(w * 0.5f, h * 0.30f, w * 0.5f, h * 0.74f)
                        "left" -> svc.swipe(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f)
                        "right" -> svc.swipe(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f)
                        else -> svc.swipe(w * 0.5f, h * 0.70f, w * 0.5f, h * 0.30f)
                    }
                }
                ToolOutput(ok, "$action $detail", if (ok) "Scrolled $detail." else "Scroll/swipe failed.")
            }
            "type" -> {
                val text = HarnessCore.mapStr(args, "text").ifBlank { detail }
                val target = HarnessCore.mapStr(args, "target")
                val ok = svc.setText(text, target, preferPkg)
                ToolOutput(ok, if (ok) "typed text" else "type failed", if (ok) "Entered text via Accessibility ACTION_SET_TEXT." else "No editable field focused or matching '$target'.")
            }
            "key" -> when (detail.trim().lowercase()) {
                "back", "escape" -> ToolOutput(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK), "key back", "Pressed Back.")
                "home" -> ToolOutput(svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME), "key home", "Pressed Home.")
                else -> ToolOutput(false, "unsupported key", "Phone key action supports 'back' or 'home'.")
            }
            else -> ToolOutput(false, "unknown action", "Supported actions: screen, click, long_press, swipe, scroll, type, back, home, recents, open_app, apps, clip, setclip.")
        }
    }

    fun executeBrowserControl(args: Map<String, Any?>): ToolOutput {
        val rawUrl = HarnessCore.mapStr(args, "url").ifBlank { HarnessCore.mapStr(args, "detail") }.trim()
        val action = HarnessCore.mapStr(args, "action", "open").trim().lowercase()
        val windowPref = HarnessCore.mapStr(args, "window")
            .ifBlank { HarnessCore.mapStr(args, "window_mode") }
            .trim().lowercase()
        val useExternal = HarnessCore.mapStr(args, "external").lowercase() == "true"

        val domActions = setOf("inspect", "dom", "snapshot", "click", "tap", "type", "fill", "input", "scroll", "eval", "js")
        if (action in domActions) {
            if (!FloatingBrowserBridge.hasActiveWebView()) {
                if (rawUrl.isNotBlank() && !useExternal) {
                    val u = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
                    if (onOpenFloatingBrowser != null) {
                        val title = Uri.parse(u).host ?: "Drawork 小窗浏览器"
                        onOpenFloatingBrowser?.invoke(u, title)
                        Thread.sleep(750)
                    } else {
                        HeadlessWebBridge.loadUrlSync(u)
                    }
                }
            }
            val floatingReady = FloatingBrowserBridge.hasActiveWebView()
            val headlessReady = !floatingReady && HeadlessWebBridge.hasSession()
            if (!floatingReady && !headlessReady) {
                return ToolOutput(
                    false,
                    "browser_$action unavailable",
                    "当前没有活跃的网页会话。请先用 browser_control(action='open', url='...') 打开目标网页小窗（缩小后也会在后台保活继续运行）。"
                )
            }
            val target = HarnessCore.mapStr(args, "target")
                .ifBlank { HarnessCore.mapStr(args, "selector") }
                .ifBlank { HarnessCore.mapStr(args, "label") }
                .ifBlank { HarnessCore.mapStr(args, "detail") }
                .trim()
            val text = HarnessCore.mapStr(args, "text").ifBlank { HarnessCore.mapStr(args, "value") }
            val submit = HarnessCore.mapStr(args, "submit").equals("true", ignoreCase = true)
            val json = if (floatingReady) {
                when (action) {
                    "inspect", "dom", "snapshot" -> FloatingBrowserBridge.inspectDom(HarnessCore.mapInt(args, "limit", 55))
                    "click", "tap" -> FloatingBrowserBridge.clickElement(target)
                    "type", "fill", "input" -> FloatingBrowserBridge.typeElement(target, text, submit)
                    "scroll" -> FloatingBrowserBridge.scrollPage(
                        HarnessCore.mapStr(args, "direction").ifBlank { HarnessCore.mapStr(args, "dir") }.ifBlank { "down" },
                        HarnessCore.mapInt(args, "px", 480)
                    )
                    "eval", "js" -> FloatingBrowserBridge.evalCustomJs(
                        HarnessCore.mapStr(args, "script").ifBlank { HarnessCore.mapStr(args, "js") }.ifBlank { HarnessCore.mapStr(args, "code") }
                    )
                    else -> """{"ok":false,"error":"Unsupported browser DOM action: $action"}"""
                }
            } else {
                when (action) {
                    "inspect", "dom", "snapshot" -> HeadlessWebBridge.inspectDom(HarnessCore.mapInt(args, "limit", 55))
                    "click", "tap" -> HeadlessWebBridge.clickElement(target)
                    "type", "fill", "input" -> HeadlessWebBridge.typeElement(target, text, submit)
                    "scroll" -> HeadlessWebBridge.scrollPage(
                        HarnessCore.mapStr(args, "direction").ifBlank { HarnessCore.mapStr(args, "dir") }.ifBlank { "down" },
                        HarnessCore.mapInt(args, "px", 480)
                    )
                    "eval", "js" -> HeadlessWebBridge.evalSync(
                        "(function(){try{var __r=(function(){ ${HarnessCore.mapStr(args, "script").ifBlank { HarnessCore.mapStr(args, "js") }.ifBlank { HarnessCore.mapStr(args, "code") }} })();return JSON.stringify({ok:true,headless:true,result:__r===undefined?null:__r});}catch(e){return JSON.stringify({ok:false,error:String(e)});}})();"
                    )
                    else -> """{"ok":false,"error":"Unsupported headless DOM action: $action"}"""
                }
            }
            val ok = !json.contains("\"ok\":false")
            return ToolOutput(ok, "browser_$action${if (headlessReady) "(headless)" else ""}", json)
        }

        if (action == "open" || rawUrl.isNotBlank()) {
            val u = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) rawUrl else "https://$rawUrl"
            if (u == "https://") return ToolOutput(false, "browser_control missing url", "Provide a target 'url' to open.")
            val useFreeform = windowPref !in setOf("full", "fullscreen", "全屏")
            val pageTitle = Uri.parse(u)?.host ?: runCatching { java.net.URI(u).host }.getOrNull() ?: "Drawork 小窗浏览器"
            if (!useExternal && useFreeform) {
                val floatingHandler = onOpenFloatingBrowser
                if (floatingHandler != null) {
                    floatingHandler.invoke(u, pageTitle)
                    notifyAppLaunchStatus(pageTitle, useFreeform = true)
                    return ToolOutput(true, "opened $u (悬浮小窗)", "已直接打开内置悬浮小窗浏览器: $u")
                }
            }
            if (!useExternal) {
                val intent = Intent(ctx, MiniBrowserActivity::class.java).apply {
                    putExtra("target", u)
                    putExtra("title", pageTitle)
                    addFlags(buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = useFreeform))
                }
                return startIntentSmart(intent, ctx.packageName, "小窗浏览器", useFreeform).let { res ->
                    if (res.launched) ToolOutput(true, "opened $u (小窗)", "已直接以${if (useFreeform) "小窗" else "全屏"}内置浏览器打开: $u")
                    else ToolOutput(false, "browser open failed", "Could not open MiniBrowser for $u")
                }
            }
            val pm = ctx.packageManager
            val extIntent = Intent(Intent.ACTION_VIEW, Uri.parse(u)).apply {
                addFlags(buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = false))
            }
            // Pin default/first concrete browser package so Android never pops up an "Open with" chooser prompt.
            val resolved = pm?.resolveActivity(extIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
                ?: pm?.queryIntentActivities(extIntent, PackageManager.MATCH_DEFAULT_ONLY)?.firstOrNull()?.activityInfo
            if (resolved != null && resolved.packageName != "android") {
                extIntent.setClassName(resolved.packageName, resolved.name)
            }
            val pkg = resolved?.packageName ?: ctx.packageName
            return if (startIntentSmart(extIntent, pkg, "浏览器", useFreeform).launched) {
                ToolOutput(true, "opened $u", "已直接打开外部浏览器: $u")
            } else {
                ToolOutput(false, "browser open failed", "Could not open URL $u")
            }
        }
        return ToolOutput(false, "browser_control", "Provide 'url' to launch on phone browser.")
    }

    fun executeGround(args: Map<String, Any?>): ToolOutput {
        val svc = DraAccessibilityService.current()
            ?: return ToolOutput(false, "无障碍未开启", "Accessibility Service not enabled. Cannot inspect screen.")
        val target = HarnessCore.mapStr(args, "target").ifBlank { HarnessCore.mapStr(args, "detail") }.trim()
        val nodes = svc.dumpNodes(90)
        val matches = if (target.isBlank()) nodes.take(20) else nodes.filter {
            it.label.contains(target, true) || it.viewId.contains(target, true) || it.cls.contains(target, true)
        }
        if (matches.isEmpty()) return ToolOutput(false, "ground '$target' (0)", "No UI elements matched '$target' on screen (${svc.activePackage()}).")
        val summary = matches.take(15).joinToString("\n") { n ->
            "[#${n.index}] \"${n.label.ifBlank { n.viewId }}\" (${n.cls}) id=${n.viewId} center=(${n.cx},${n.cy}) clickable=${n.clickable} win=${n.windowKind}"
        }
        return ToolOutput(true, "ground '$target' (${matches.size})", summary)
    }

    fun executeRecover(): ToolOutput {
        val svc = DraAccessibilityService.current()
            ?: return ToolOutput(false, "无障碍未开启", "Accessibility Service not enabled.")
        val ok = svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return ToolOutput(ok, "recover focus", if (ok) "Sent Back to dismiss foreground dialog/recover focus." else "Could not perform Back action.")
    }


    fun isPackageInstalled(pkg: String): Boolean = isPackageInstalledImpl(pkg)
    fun executeAppDeepLink(args: Map<String, Any?>): ToolOutput = executeAppDeepLinkImpl(args)
    fun executeSystemApiAction(args: Map<String, Any?>): ToolOutput = executeSystemApiActionImpl(args)
    fun readDeviceStatus(args: Map<String, Any?> = emptyMap()): ToolOutput = readDeviceStatusImpl(args)
    fun launchApp(query: String, windowMode: String = "freeform"): ToolOutput = launchAppImpl(query, windowMode)
    fun launchIntentInFreeform(intent: Intent, pkg: String, appLabel: String): Pair<Boolean, Boolean> =
        launchIntentInFreeformImpl(intent, pkg, appLabel)

    companion object {
        val DEEP_LINK_CATALOG: List<DeepLinkSpec> get() = PhoneControlCatalog.DEEP_LINK_CATALOG

        @JvmStatic
        fun buildWindowLaunchFlags(useFreeform: Boolean, multipleTask: Boolean = false): Int =
            PhoneControlCatalog.buildWindowLaunchFlags(useFreeform, multipleTask)
    }
}
