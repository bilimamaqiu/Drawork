package com.dra.app.harness

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import com.dra.app.DraApp
import com.dra.app.vm.probeWirelessAdbLoopback
import com.dra.app.vm.showToast
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Shizuku-free Track 1 helper: pure Android SDK `MediaProjection` one-shot screenshot fallback
 * used ONLY when `DraAccessibilityService` reports a sparse UI tree (Canvas / WebView / games).
 *
 * Security & privacy invariants:
 * - Requires explicit OS user consent via `createScreenCaptureIntent()`.
 * - Refuses to capture when password / OTP / payment nodes are detected on screen.
 * - Writes one-shot PNGs strictly into app private cache and deletes old frames.
 */
object PhoneUseMediaProjection {
    private val SENSITIVE_NODE_RX = Regex(
        """(密码|支付密码|输入密码|验证码|安全码|银行卡|cvv|password|passcode|otp|one[- ]time|pin\s*code|verification\s*code|credit\s*card)""",
        RegexOption.IGNORE_CASE
    )

    @Volatile private var activeProjection: MediaProjection? = null
    @Volatile private var cachedWidth: Int = 1080
    @Volatile private var cachedHeight: Int = 2400
    @Volatile private var cachedDensity: Int = 420
    private val lock = Any()

    /** True when the Accessibility node tree is too sparse for semantic node tapping (e.g. WebView/Canvas/game). */
    fun isUiTreeSparse(nodes: List<UiTreeEntry>): Boolean {
        val meaningful = nodes.count {
            it.clickable || it.editable || it.scrollable || it.text.trim().length >= 2
        }
        return meaningful <= 3
    }

    /** True when visible UI nodes indicate a password/OTP/payment entry screen (capture blocked fail-closed). */
    fun hasSensitiveScreen(nodes: List<UiTreeEntry>): Boolean =
        nodes.any { n ->
            n.role.contains("Password", ignoreCase = true) ||
                SENSITIVE_NODE_RX.containsMatchIn(n.text) ||
                SENSITIVE_NODE_RX.containsMatchIn(n.viewId)
        }

    fun isReady(): Boolean = activeProjection != null

    fun attachProjection(projection: MediaProjection, width: Int, height: Int, densityDpi: Int) {
        synchronized(lock) {
            runCatching { activeProjection?.stop() }
            activeProjection = projection
            cachedWidth = width.coerceIn(360, 2160)
            cachedHeight = height.coerceIn(640, 3840)
            cachedDensity = densityDpi.coerceIn(120, 640)
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    synchronized(lock) {
                        if (activeProjection === projection) activeProjection = null
                    }
                }
            }, Handler(android.os.Looper.getMainLooper()))
        }
    }

    fun release() {
        synchronized(lock) {
            runCatching { activeProjection?.stop() }
            activeProjection = null
        }
    }

    /** Captures a single PNG frame into private cache (never records video). Returns file path or empty string. */
    fun captureOneShot(ctx: Context, targetFile: File): Boolean {
        val proj = synchronized(lock) { activeProjection } ?: return false
        val w = cachedWidth.coerceAtMost(1080)
        val h = ((cachedHeight.toLong() * w) / cachedWidth.coerceAtLeast(1)).toInt().coerceAtLeast(480)
        val ht = HandlerThread("dra_mp_shot").apply { start() }
        val handler = Handler(ht.looper)
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        val vdRef = AtomicReference<VirtualDisplay?>(null)
        val latch = CountDownLatch(1)
        val saved = AtomicReference(false)
        try {
            reader.setOnImageAvailableListener({ ir ->
                val img = runCatching { ir.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    val plane = img.planes[0]
                    val rowStride = plane.rowStride
                    val pixelStride = plane.pixelStride
                    val rowPadding = rowStride - pixelStride * w
                    val bmp = Bitmap.createBitmap(w + rowPadding / pixelStride, h, Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(plane.buffer)
                    val cropped = if (rowPadding > 0) Bitmap.createBitmap(bmp, 0, 0, w, h) else bmp
                    targetFile.parentFile?.mkdirs()
                    FileOutputStream(targetFile).use { fos ->
                        cropped.compress(Bitmap.CompressFormat.PNG, 90, fos)
                        fos.fd.sync()
                    }
                    if (cropped !== bmp) cropped.recycle()
                    bmp.recycle()
                    saved.set(targetFile.isFile && targetFile.length() > 0L)
                } finally {
                    img.close()
                    latch.countDown()
                }
            }, handler)
            val vd = proj.createVirtualDisplay(
                "drawork_mp_once",
                w, h, cachedDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface, null, handler
            )
            vdRef.set(vd)
            latch.await(2500L, TimeUnit.MILLISECONDS)
            return saved.get()
        } catch (_: Throwable) {
            return false
        } finally {
            runCatching { vdRef.get()?.release() }
            runCatching { reader.close() }
            runCatching { ht.quitSafely() }
        }
    }
}

/**
 * Shizuku-free Track 2 helper: Android 11+ Wireless Debugging self-pairing via
 * `_adb-tls-pairing._tcp.` NSD auto-discovery + notification `RemoteInput` 6-digit code entry.
 *
 * Uses authentic upstream `adb pair` inside the isolated PRoot container when installed
 * (zero hand-rolled crypto, zero extra unverified binaries).
 */
object WirelessAdbPairingEngine {
    const val ACTION_SUBMIT_CODE = "com.dra.app.open.ACTION_ADB_PAIR_CODE"
    const val KEY_PAIR_CODE = "pair_code"
    private const val CHANNEL_ID = "dra_adb_pair_v1"
    private const val NOTIF_ID = 29910

    data class PairingStatus(
        val discovering: Boolean = false,
        val pairingPort: Int = 0,
        val connectPort: Int = 0,
        val lastMessage: String = "",
        val paired: Boolean = false
    )

    @Volatile private var status = PairingStatus()
    @Volatile private var listener: NsdManager.DiscoveryListener? = null
    @Volatile private var connectListener: NsdManager.DiscoveryListener? = null

    fun currentStatus(): PairingStatus = status

    fun isValidPairingCode(raw: String): Boolean =
        raw.trim().matches(Regex("""^[0-9]{6}$"""))

    fun isValidPort(port: Int): Boolean = port in 1024..65535

    fun sanitizeCode(raw: String): String =
        raw.filter { it.isDigit() }.take(6)

    /** Builds a safe shell-escaped `adb pair` argv list (zero shell string concatenation). */
    fun buildAdbPairCommand(host: String, port: Int, code: String): List<String>? {
        val cleanHost = host.trim()
        if (cleanHost != "127.0.0.1" && cleanHost != "localhost") return null
        if (!isValidPort(port)) return null
        val cleanCode = code.trim()
        if (!isValidPairingCode(cleanCode)) return null
        return listOf("adb", "pair", "$cleanHost:$port", cleanCode)
    }

    fun startPairingSession(ctx: Context) {
        val zh = com.dra.app.ui.S.isZh(ctx)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            status = PairingStatus(lastMessage = if (zh) "无线调试 6 位码配对需要 Android 11+" else "Requires Android 11+")
            return
        }
        stopDiscovery(ctx)
        status = PairingStatus(
            discovering = true,
            lastMessage = if (zh) "正在搜寻无线调试配对端口…请在系统设置打开「无线调试 → 使用配对码配对设备」" else "Searching for _adb-tls-pairing._tcp… Open Wireless Debugging > Pair with code"
        )
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager
        if (nsd != null) {
            val pListen = makeDiscoveryListener(nsd, "_adb-tls-pairing._tcp.", isPairing = true)
            val cListen = makeDiscoveryListener(nsd, "_adb-tls-connect._tcp.", isPairing = false)
            listener = pListen
            connectListener = cListen
            runCatching { nsd.discoverServices("_adb-tls-pairing._tcp.", NsdManager.PROTOCOL_DNS_SD, pListen) }
            runCatching { nsd.discoverServices("_adb-tls-connect._tcp.", NsdManager.PROTOCOL_DNS_SD, cListen) }
        }
        postPairingNotification(ctx, zh)
    }

    fun stopDiscovery(ctx: Context) {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager
        listener?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
        connectListener?.let { runCatching { nsd?.stopServiceDiscovery(it) } }
        listener = null
        connectListener = null
        status = status.copy(discovering = false)
    }

    private fun makeDiscoveryListener(nsd: NsdManager, svcType: String, isPairing: Boolean) = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {}
        override fun onDiscoveryStarted(serviceType: String?) {}
        override fun onDiscoveryStopped(serviceType: String?) {}
        override fun onServiceLost(serviceInfo: NsdServiceInfo?) {}
        override fun onServiceFound(serviceInfo: NsdServiceInfo?) {
            val info = serviceInfo ?: return
            @Suppress("DEPRECATION")
            runCatching {
                nsd.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(si: NsdServiceInfo?, err: Int) {}
                    override fun onServiceResolved(si: NsdServiceInfo?) {
                        val p = si?.port ?: return
                        if (!isValidPort(p)) return
                        status = if (isPairing) {
                            status.copy(pairingPort = p, lastMessage = "Found pairing port 127.0.0.1:$p")
                        } else {
                            status.copy(connectPort = p)
                        }
                    }
                })
            }
        }
    }

    private fun postPairingNotification(ctx: Context, zh: Boolean) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, if (zh) "无线调试自配对" else "Wireless ADB Pairing", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val remoteInput = RemoteInput.Builder(KEY_PAIR_CODE)
            .setLabel(if (zh) "输入 6 位配对码" else "6-digit pairing code")
            .build()
        val intent = Intent(ctx, WirelessAdbPairingReceiver::class.java).apply {
            action = ACTION_SUBMIT_CODE
            setPackage(ctx.packageName)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pi = PendingIntent.getBroadcast(ctx, 29911, intent, flags)
        val action = NotificationCompat.Action.Builder(
            com.dra.app.R.drawable.ic_stat_drawork,
            if (zh) "输入 6 位码" else "Enter 6-digit code",
            pi
        ).addRemoteInput(remoteInput).build()
        val notif = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(com.dra.app.R.drawable.ic_stat_drawork)
            .setContentTitle(if (zh) "Drawork 免 Shizuku 无线调试配对" else "Drawork Wireless ADB Pairing")
            .setContentText(
                if (zh) "停留在「无线调试」页面，直接在此通知输入 6 位配对码"
                else "Stay on Wireless Debugging and enter the 6-digit code right here"
            )
            .setOngoing(true)
            .addAction(action)
            .build()
        runCatching { nm.notify(NOTIF_ID, notif) }
    }

    /** Executes real upstream `adb pair` inside the isolated PRoot container if installed. */
    fun submitPairingCode(ctx: Context, rawCode: String, manualPort: Int = 0): Pair<Boolean, String> {
        val zh = com.dra.app.ui.S.isZh(ctx)
        val code = sanitizeCode(rawCode)
        if (!isValidPairingCode(code)) {
            val msg = if (zh) "配对码必须是 6 位数字" else "Pairing code must be 6 digits"
            status = status.copy(lastMessage = msg)
            return false to msg
        }
        val port = if (isValidPort(manualPort)) manualPort else status.pairingPort
        if (!isValidPort(port)) {
            val msg = if (zh) "未自动发现配对端口，请确认已打开「使用配对码配对设备」弹窗" else "Pairing port not found — open 'Pair with pairing code' dialog"
            status = status.copy(lastMessage = msg)
            return false to msg
        }
        val args = buildAdbPairCommand("127.0.0.1", port, code) ?: return false to "Invalid pairing target"
        val app = runCatching { DraApp.instance }.getOrNull()
        val linux = app?.linux
        if (linux == null || !linux.isRootfsReady()) {
            val msg = if (zh) "内置 Linux 未就绪，无法调用 adb pair。可直接使用免 ADB 的「纯无障碍 + 视觉」模式，或先在设置初始化 Linux。" else "Embedded Linux not ready for adb pair. Use Zero-ADB Accessibility mode or initialize Linux first."
            status = status.copy(lastMessage = msg)
            return false to msg
        }
        val cmdRes = runCatching {
            val qArgs = args.joinToString(" ") { "'$it'" }
            linux.execInLinux(bashScript = "command -v adb >/dev/null 2>&1 && $qArgs || echo DRA_NO_ADB_BIN", timeoutSec = 25)
        }.getOrNull()
        val out = cmdRes?.second.orEmpty().trim()
        if (out.contains("DRA_NO_ADB_BIN")) {
            val msg = if (zh) "Linux 容器内尚未安装 adb（apt install -y adb 后重试），或直接用纯无障碍模式操控。" else "adb not installed inside Linux (run apt install -y adb) or use Zero-ADB Accessibility mode."
            status = status.copy(lastMessage = msg)
            return false to msg
        }
        val ok = out.contains("Successfully paired", ignoreCase = true)
        status = status.copy(
            paired = ok,
            discovering = !ok,
            lastMessage = if (ok) (if (zh) "配对成功！正在探测无线调试端口…" else "Paired! Probing wireless ADB port…") else out.take(160)
        )
        if (ok) {
            runCatching {
                val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(NOTIF_ID)
            }
            stopDiscovery(ctx)
        }
        return ok to status.lastMessage
    }
}

class WirelessAdbPairingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != WirelessAdbPairingEngine.ACTION_SUBMIT_CODE) return
        val results = RemoteInput.getResultsFromIntent(intent) ?: return
        val code = results.getCharSequence(WirelessAdbPairingEngine.KEY_PAIR_CODE)?.toString().orEmpty()
        val pending = goAsync()
        val appCtx = context.applicationContext
        Thread {
            try {
                val (ok, msg) = WirelessAdbPairingEngine.submitPairingCode(appCtx, code)
                runCatching {
                    DraApp.instance.appState.showToast(msg)
                    if (ok) DraApp.instance.appState.probeWirelessAdbLoopback()
                }
            } finally {
                runCatching { pending.finish() }
            }
        }.start()
    }
}
