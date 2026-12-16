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

    fun checkAllowed(foregroundPkg: String, action: String, fullAccess: Boolean = false): String? {
        if (fullAccess) return null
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

data class DeepLinkSpec(
        val id: String,
        val aliases: List<String>,
        val labelZh: String,
        val pkg: String,
        val homeUri: String,
        val searchUriTemplate: String,
        val webFallbackTemplate: String
    )

object PhoneControlCatalog {
    const val WINDOWING_MODE_FREEFORM = 5
    const val KEY_LAUNCH_WINDOWING_MODE = "android.activity.windowingMode"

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

    fun parsePairXY(detail: String, args: Map<String, Any?>): Pair<Float, Float>? {
        val ax = (args["x"] as? Number)?.toFloat()
        val ay = (args["y"] as? Number)?.toFloat()
        if (ax != null && ay != null) return ax to ay
        val nums = Regex("-?\\d+(?:\\.\\d+)?").findAll(detail).map { it.value.toFloat() }.toList()
        return if (nums.size >= 2) nums[0] to nums[1] else null
    }
}
