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

data class DevicePermissionStatus(
    val accessibilityReady: Boolean,
    val overlayReady: Boolean,
    val cameraReady: Boolean,
    val notificationsReady: Boolean,
    val allFilesReady: Boolean = false,
    val locationReady: Boolean = false,
    val batteryUnrestrictedReady: Boolean = false,
    val accessibilityStalled: Boolean = false
) {
    val grantedCount: Int
        get() = listOf(
            accessibilityReady,
            overlayReady,
            cameraReady,
            notificationsReady,
            allFilesReady,
            locationReady,
            batteryUnrestrictedReady
        ).count { it }
    val totalCount: Int get() = 7
}

/**
 * Pure Kotlin foreground safety guard mirroring Desktop's `guardForeground` rule:
 * prevents automated clicking/typing inside Android security installers, lockscreen,
 * or system settings mutation windows.
 */
object PhoneControlGuard {
    private val BLOCKED_MUTATING_PACKAGES = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.securitycenter",
        "com.lbe.security.miui",
        "com.android.keyguard",
        "com.android.settings"
    )

    private val READ_ONLY_ACTIONS = setOf(
        "screen", "info", "ground", "apps", "clip", "back", "home", "recents", "notifications", "recover"
    )

    fun checkAllowed(foregroundPkg: String, action: String): String? {
        val act = action.trim().lowercase()
        if (act in READ_ONLY_ACTIONS) return null
        val pkg = foregroundPkg.trim().lowercase()
        if (pkg in BLOCKED_MUTATING_PACKAGES) {
            return "Blocked mutating action '$act' inside protected system package '$pkg'. Ask user to adjust system dialogs directly."
        }
        return null
    }
}

/**
 * On-device Android automation bridge powered by `DraAccessibilityService` + Android Intents.
 */
class PhoneControlEngine(private val ctx: Context) {

    @Volatile
    var onOpenFloatingBrowser: ((url: String, title: String) -> Unit)? = null

    fun permissionStatus(): DevicePermissionStatus {
        val cn = ComponentName(ctx, DraAccessibilityService::class.java)
        val expectedFull = cn.flattenToString().lowercase()
        val expectedShort = cn.flattenToShortString().lowercase()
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

    private fun startFirstResolvableIntent(candidates: List<Intent>): Boolean {
        for (raw in candidates) {
            val intent = Intent(raw).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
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
            candidates.add(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
        }
        candidates.add(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
        return startFirstResolvableIntent(candidates)
    }

    fun openAccessibilitySettings(): Boolean {
        val cn = ComponentName(ctx, DraAccessibilityService::class.java).flattenToString()
        val argsBundle = Bundle().apply { putString(":settings:fragment_args_key", cn) }
        val candidates = listOf(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(":settings:fragment_args_key", cn)
                .putExtra(":settings:show_fragment_args", argsBundle),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.Settings\$AccessibilitySettingsActivity")),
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
                val pm = ctx.packageManager
                val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = pm.queryIntentActivities(main, 0).take(45).map { ri ->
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
                return readCurrentLocation()
            }
        }

        val svc = DraAccessibilityService.current()
            ?: return ToolOutput(
                false,
                "无障碍未开启",
                "Phone Accessibility Service is not enabled yet. Ask the user to enable Drawork in Settings -> Permission Tier / Accessibility Settings."
            )

        // 安全护栏同时校验真实焦点窗口与目标窗口，防止 pinnedTargetPkg 绕过安装器/系统设置拦截
        PhoneControlGuard.checkAllowed(svc.foregroundPackageForGuard(), action)?.let { blockedMsg ->
            return ToolOutput(false, "safety blocked", blockedMsg)
        }
        PhoneControlGuard.checkAllowed(svc.activePackage(), action)?.let { blockedMsg ->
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
                val xy = if (rawTarget.startsWith("#") || rawTarget.startsWith("node:", true)) null else parsePairXY(rawTarget, args)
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
            val pageTitle = Uri.parse(u).host ?: "Drawork 小窗浏览器"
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
            val resolved = pm.resolveActivity(extIntent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
                ?: pm.queryIntentActivities(extIntent, PackageManager.MATCH_DEFAULT_ONLY).firstOrNull()?.activityInfo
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

    data class DeepLinkSpec(
        val id: String,
        val aliases: List<String>,
        val labelZh: String,
        val pkg: String,
        val homeUri: String,
        val searchUriTemplate: String,
        val webFallbackTemplate: String
    )

    fun isPackageInstalled(pkg: String): Boolean {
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

    fun executeAppDeepLink(args: Map<String, Any?>): ToolOutput {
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
                addFlags(buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = false))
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
            val supported = DEEP_LINK_CATALOG.joinToString("、") { "${it.labelZh}(${it.id})" }
            return ToolOutput(false, "app_deeplink missing app", "请提供 'app' 或 'uri'。内置协议目录: $supported")
        }

        val spec = DEEP_LINK_CATALOG.firstOrNull { d ->
            d.id.equals(appKey, true) || d.labelZh.equals(appKey, true) || d.aliases.any { it.equals(appKey, true) }
        } ?: DEEP_LINK_CATALOG.firstOrNull { d ->
            d.labelZh.contains(appKey, true) || d.aliases.any { it.contains(appKey, true) }
        }

        if (spec == null) {
            // Fall back to regular package lookup without Accessibility blind clicking
            return launchApp(appKey, if (useFreeform) "freeform" else "full")
        }

        val encodedQ = Uri.encode(query)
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

        if (isPackageInstalled(spec.pkg)) {
            val schemeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(schemeUri)).apply {
                setPackage(spec.pkg)
                addFlags(buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = false))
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

    fun executeSystemApiAction(args: Map<String, Any?>): ToolOutput {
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
                val chooser = Intent.createChooser(send, title.ifBlank { "分享内容" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val ok = runCatching { ctx.startActivity(chooser); true }.getOrDefault(false)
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

    fun readDeviceStatus(args: Map<String, Any?> = emptyMap()): ToolOutput {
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

    fun launchApp(query: String, windowMode: String = "freeform"): ToolOutput {
        val useFreeform = windowMode != "full"
        val pm = ctx.packageManager
        val direct = pm.getLaunchIntentForPackage(query)
        if (direct != null) {
            val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(query, 0)).toString() }.getOrDefault(query)
            direct.addFlags(buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = useFreeform))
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
            addFlags(buildWindowLaunchFlags(useFreeform = useFreeform, multipleTask = useFreeform))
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

    fun launchIntentInFreeform(intent: Intent, pkg: String, appLabel: String): Pair<Boolean, Boolean> {
        val r = startIntentSmart(intent, pkg, appLabel, useFreeform = true)
        return r.launched to r.verifiedFreeform
    }

    private data class LaunchResult(val launched: Boolean, val verifiedFreeform: Boolean)

    private fun startIntentSmart(intent: Intent, pkg: String, appLabel: String, useFreeform: Boolean): LaunchResult {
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

    private fun injectOemFreeformIntentExtras(intent: Intent, brand: String) {
        when (brand) {
            "xiaomi" -> {
                intent.putExtra("miui.intent.extra.WINDOW_MODE", WINDOWING_MODE_FREEFORM)
                intent.putExtra("android.activity.windowingMode", WINDOWING_MODE_FREEFORM)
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
                intent.putExtra("samsung.activity.windowingMode", WINDOWING_MODE_FREEFORM)
            }
        }
    }

    private fun tryLaunchOplusZoomWindow(intent: Intent): Boolean {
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

    private fun buildHuaweiHonorFreeformBundle(brand: String): Bundle? {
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
                putInt(KEY_LAUNCH_WINDOWING_MODE, mode)
            }
        }.getOrNull()
    }

    private fun notifyAppLaunchStatus(appLabel: String, useFreeform: Boolean) {
        LocalRunService.updateProgress(
            ctx = ctx,
            title = "Drawork · 操控中",
            body = if (useFreeform) "正在以系统小窗操控 $appLabel" else "正在运行 $appLabel",
            controllingApp = appLabel
        )
    }

    private fun freeformLaunchRect(): Rect {
        val dm = ctx.resources.displayMetrics
        val w = (dm.widthPixels * 0.80f).toInt().coerceAtLeast(560)
        val h = (dm.heightPixels * 0.56f).toInt().coerceAtLeast(680)
        val left = ((dm.widthPixels - w) / 2).coerceAtLeast(24)
        val top = ((dm.heightPixels - h) / 2).coerceAtLeast(110)
        return Rect(left, top, left + w, top + h)
    }

    private fun buildMiuiFreeformBundle(pkg: String): Bundle? {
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
                putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
                putInt("miui.intent.extra.WINDOW_MODE", WINDOWING_MODE_FREEFORM)
                putBoolean("miui.freeform", true)
            }
        }.getOrNull()
    }

    private fun buildFreeformOptionsBundle(includeWindowingMode: Boolean = true, brand: String = oemBrand()): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val bounds = freeformLaunchRect()
        val opts = ActivityOptions.makeBasic()
        runCatching { opts.setLaunchBounds(bounds) }
        if (includeWindowingMode) {
            val modeId = when (brand) {
                "oplus" -> 100
                "vivo" -> 106
                "huawei", "honor" -> 102
                else -> WINDOWING_MODE_FREEFORM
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
                            putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
                            putInt("miui.intent.extra.WINDOW_MODE", WINDOWING_MODE_FREEFORM)
                            putBoolean("miui.freeform", true)
                        }
                        "oplus" -> {
                            putInt(KEY_LAUNCH_WINDOWING_MODE, 100)
                            putInt("oplus_window_mode", 100)
                            putInt("oplus.window.mode", 100)
                            putInt("oplus_zoom_window_mode", 1)
                        }
                        "vivo" -> {
                            putInt(KEY_LAUNCH_WINDOWING_MODE, 106)
                            putBoolean("vivo_freeform_mode", true)
                            putInt("smartwindow_launch_mode", 1)
                        }
                        "huawei", "honor" -> {
                            putInt(KEY_LAUNCH_WINDOWING_MODE, 102)
                            putInt("hwMultiWindowMode", 102)
                        }
                        "samsung" -> {
                            putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
                            putInt("samsung.activity.windowingMode", WINDOWING_MODE_FREEFORM)
                        }
                        else -> {
                            putInt(KEY_LAUNCH_WINDOWING_MODE, WINDOWING_MODE_FREEFORM)
                        }
                    }
                }
            }
        }.getOrNull()
    }

    private fun applyWindowingMode(opts: ActivityOptions, mode: Int) {
        runCatching {
            ActivityOptions::class.java
                .getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType)
                .invoke(opts, mode)
        }
    }

    companion object {
        private const val WINDOWING_MODE_FREEFORM = 5
        private const val KEY_LAUNCH_WINDOWING_MODE = "android.activity.windowingMode"

        val DEEP_LINK_CATALOG: List<DeepLinkSpec> = listOf(
            DeepLinkSpec(
                id = "douyin",
                aliases = listOf("dy", "tiktok_cn"),
                labelZh = "抖音",
                pkg = "com.ss.android.ugc.aweme",
                homeUri = "snssdk1128://feed",
                searchUriTemplate = "snssdk1128://search/result?keyword={q}",
                webFallbackTemplate = "https://www.douyin.com/search/{q}"
            ),
            DeepLinkSpec(
                id = "bilibili",
                aliases = listOf("b站", "bili", "哔哩哔哩"),
                labelZh = "B站",
                pkg = "tv.danmaku.bili",
                homeUri = "bilibili://home",
                searchUriTemplate = "bilibili://search?keyword={q}",
                webFallbackTemplate = "https://m.bilibili.com/search?keyword={q}"
            ),
            DeepLinkSpec(
                id = "xiaohongshu",
                aliases = listOf("xhs", "rednote", "小红书"),
                labelZh = "小红书",
                pkg = "com.xingin.xhs",
                homeUri = "xhsdiscover://home",
                searchUriTemplate = "xhsdiscover://search/result?keyword={q}",
                webFallbackTemplate = "https://www.xiaohongshu.com/search_result?keyword={q}"
            ),
            DeepLinkSpec(
                id = "taobao",
                aliases = listOf("tb", "淘宝"),
                labelZh = "淘宝",
                pkg = "com.taobao.taobao",
                homeUri = "taobao://",
                searchUriTemplate = "taobao://s.m.taobao.com/h5?q={q}",
                webFallbackTemplate = "https://main.m.taobao.com/search/index.html?q={q}"
            ),
            DeepLinkSpec(
                id = "jd",
                aliases = listOf("jingdong", "京东"),
                labelZh = "京东",
                pkg = "com.jingdong.app.mall",
                homeUri = "openapp.jdmobile://",
                searchUriTemplate = "openapp.jdmobile://virtual?params={\"category\":\"jump\",\"des\":\"search\",\"keyWord\":\"{q}\"}",
                webFallbackTemplate = "https://so.m.jd.com/ware/search.action?keyword={q}"
            ),
            DeepLinkSpec(
                id = "pinduoduo",
                aliases = listOf("pdd", "拼多多"),
                labelZh = "拼多多",
                pkg = "com.xunmeng.pinduoduo",
                homeUri = "pinduoduo://",
                searchUriTemplate = "pinduoduo://com.xunmeng.pinduoduo/search_result.html?search_key={q}",
                webFallbackTemplate = "https://mobile.yangkeduo.com/"
            ),
            DeepLinkSpec(
                id = "wechat",
                aliases = listOf("wx", "weixin", "微信"),
                labelZh = "微信",
                pkg = "com.tencent.mm",
                homeUri = "weixin://",
                searchUriTemplate = "weixin://",
                webFallbackTemplate = ""
            ),
            DeepLinkSpec(
                id = "alipay",
                aliases = listOf("zfb", "支付宝"),
                labelZh = "支付宝",
                pkg = "com.eg.android.AlipayGphone",
                homeUri = "alipays://",
                searchUriTemplate = "alipays://platformapi/startapp?appId=20001003",
                webFallbackTemplate = ""
            ),
            DeepLinkSpec(
                id = "amap",
                aliases = listOf("gaode", "高德", "高德地图"),
                labelZh = "高德地图",
                pkg = "com.autonavi.minimap",
                homeUri = "androidamap://openFeature?featureName=OpenMap",
                searchUriTemplate = "androidamap://poi?sourceApplication=Drawork&keywords={q}",
                webFallbackTemplate = "https://uri.amap.com/search?keyword={q}"
            ),
            DeepLinkSpec(
                id = "baidumap",
                aliases = listOf("百度地图"),
                labelZh = "百度地图",
                pkg = "com.baidu.BaiduMap",
                homeUri = "baidumap://map/show",
                searchUriTemplate = "baidumap://map/place/search?query={q}&src=drawork",
                webFallbackTemplate = "https://map.baidu.com/mobile/webapp/search/search/qt=s&wd={q}"
            ),
            DeepLinkSpec(
                id = "meituan",
                aliases = listOf("mt", "美团"),
                labelZh = "美团",
                pkg = "com.sankuai.meituan",
                homeUri = "imeituan://",
                searchUriTemplate = "imeituan://www.meituan.com/search?q={q}",
                webFallbackTemplate = "https://i.meituan.com/"
            ),
            DeepLinkSpec(
                id = "zhihu",
                aliases = listOf("知乎"),
                labelZh = "知乎",
                pkg = "com.zhihu.android",
                homeUri = "zhihu://",
                searchUriTemplate = "zhihu://search?q={q}",
                webFallbackTemplate = "https://www.zhihu.com/search?type=content&q={q}"
            ),
            DeepLinkSpec(
                id = "weibo",
                aliases = listOf("wb", "微博"),
                labelZh = "微博",
                pkg = "com.sina.weibo",
                homeUri = "sinaweibo://",
                searchUriTemplate = "sinaweibo://searchall?q={q}",
                webFallbackTemplate = "https://m.weibo.cn/search?containerid=100103type%3D1%26q%3D{q}"
            ),
            DeepLinkSpec(
                id = "netease_music",
                aliases = listOf("网易云", "网易云音乐"),
                labelZh = "网易云音乐",
                pkg = "com.netease.cloudmusic",
                homeUri = "orpheus://",
                searchUriTemplate = "orpheus://search?keyword={q}",
                webFallbackTemplate = "https://music.163.com/"
            ),
            DeepLinkSpec(
                id = "tel",
                aliases = listOf("phone", "call", "电话", "拨号"),
                labelZh = "系统拨号",
                pkg = "",
                homeUri = "tel:",
                searchUriTemplate = "tel:{q}",
                webFallbackTemplate = ""
            ),
            DeepLinkSpec(
                id = "sms",
                aliases = listOf("message", "短信"),
                labelZh = "系统短信",
                pkg = "",
                homeUri = "smsto:",
                searchUriTemplate = "smsto:{q}",
                webFallbackTemplate = ""
            )
        )

        /**
         * Build launch flags for freeform/small-window vs fullscreen launches.
         * Never includes Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT, which triggers Android/MIUI split-screen.
         */
        @JvmStatic
        fun buildWindowLaunchFlags(useFreeform: Boolean, multipleTask: Boolean = false): Int {
            var flags = Intent.FLAG_ACTIVITY_NEW_TASK
            if (useFreeform && multipleTask) {
                flags = flags or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            }
            return flags
        }
    }

    private fun parsePairXY(detail: String, args: Map<String, Any?>): Pair<Float, Float>? {
        val ax = (args["x"] as? Number)?.toFloat()
        val ay = (args["y"] as? Number)?.toFloat()
        if (ax != null && ay != null) return ax to ay
        val nums = Regex("-?\\d+(?:\\.\\d+)?").findAll(detail).map { it.value.toFloat() }.toList()
        return if (nums.size >= 2) nums[0] to nums[1] else null
    }

    @Suppress("DEPRECATION")
    private fun readCurrentLocation(): ToolOutput {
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
            val activeProv = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER }
                ?: LocationManager.NETWORK_PROVIDER
            val latch = CountDownLatch(1)
            val freshRef = AtomicReference<Location?>(null)
            val cancel = CancellationSignal()
            val exec = Executors.newSingleThreadExecutor()
            try {
                LocationManagerCompat.getCurrentLocation(lm, activeProv, cancel, exec) { loc ->
                    freshRef.set(loc)
                    latch.countDown()
                }
                latch.await(4500L, TimeUnit.MILLISECONDS)
                cancel.cancel()
            } catch (_: Throwable) {
            } finally {
                exec.shutdownNow()
            }
            freshRef.get()?.let { best = it }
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
}
