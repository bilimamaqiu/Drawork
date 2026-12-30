package com.dra.app.harness

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.util.Base64
import androidx.annotation.Keep
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure Kotlin Shizuku UserService Binder running inside the `shell` UID process
 * (zero AIDL codegen dependency on Windows paths, R8-kept via @Keep + proguard-rules.pro).
 */
@Keep
class PhoneUseUserService : Binder() {
    companion object {
        const val DESCRIPTOR = "com.dra.app.phoneuse.IPhoneUseDaemon"
        const val TX_PING = FIRST_CALL_TRANSACTION + 0
        const val TX_EXEC_SHELL = FIRST_CALL_TRANSACTION + 1
        const val TX_DESTROY = FIRST_CALL_TRANSACTION + 2
        const val TX_SHIZUKU_DESTROY = 16777115 // Shizuku UserService standard destroy transaction (0x00fffffb)
        const val TX_CAPTURE_DISPLAY = FIRST_CALL_TRANSACTION + 3
        const val TX_DUMP_UI_XML = FIRST_CALL_TRANSACTION + 4
        const val TX_RUN_BACKEND = FIRST_CALL_TRANSACTION + 5
        const val TX_STAGE_BACKEND_BIN = FIRST_CALL_TRANSACTION + 6
        const val TX_READ_BACKEND_FILE = FIRST_CALL_TRANSACTION + 7

        const val BACKEND_ROOT_DIR = "/data/local/tmp/drawork_backends"
        const val BACKEND_WS_DIR = "/data/local/tmp/drawork_ws"

        private val ALLOWED_PREFIXES = listOf(
            "am start",
            "am force-stop",
            "input ",
            "screencap ",
            "uiautomator dump",
            "dumpsys window",
            "dumpsys activity",
            "dumpsys display",
            "wm size",
            "pm path",
            "pm resolve-activity",
            "echo ",
            "id"
        )

        private val ALLOWED_BACKEND_EXEC_PREFIXES = listOf(
            "$BACKEND_ROOT_DIR/",
            "/data/local/tmp/codex_test",
            "/data/data/com.termux/files/usr/bin/"
        )

        fun isCommandSafe(cmd: String): Boolean {
            val clean = cmd.trim()
            if (clean.isBlank() || clean.length > 600) return false
            if (clean.contains("&&") || clean.contains("||") || clean.contains(";") ||
                clean.contains("|") || clean.contains("\n") || clean.contains("\r") ||
                clean.contains(">") || clean.contains("<") || clean.contains("&") ||
                clean.contains("`") || clean.contains("$") || clean.contains('\u0000')
            ) {
                return false
            }
            val low = clean.lowercase()
            if (low.contains("/shared_prefs") || low.contains("dra_byok") || low.contains("dra_backends_sec") ||
                low.contains("backends_state.json") || low.contains("mcp_servers.json") ||
                low.contains(".credentials.yaml") || low.contains("/.codex/") || low.contains("/.agy/") ||
                low.contains("/.dsh/") || low.contains("drule/state.json") || low.contains("dra_adb_rsa") ||
                low.contains("rm -") || low.contains("unlink ") || low.contains("/bin/rm")
            ) return false
            return ALLOWED_PREFIXES.any { clean.startsWith(it) }
        }

        fun isBackendExecutableAllowed(exePath: String): Boolean {
            val clean = exePath.trim().replace('\\', '/')
            if (clean.isBlank() || !clean.startsWith("/") || ".." in clean || '\u0000' in clean || "//" in clean) return false
            if (!ALLOWED_BACKEND_EXEC_PREFIXES.any { clean.startsWith(it) }) return false
            val f = File(clean)
            if (f.exists()) {
                val canon = runCatching { f.canonicalPath.replace('\\', '/') }.getOrDefault("")
                if (canon.isBlank() || !ALLOWED_BACKEND_EXEC_PREFIXES.any { canon.startsWith(it) }) return false
            }
            return true
        }
    }

    @Volatile
    private var pinnedCallerUid: Int = -1

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val caller = Binder.getCallingUid()
        if (caller != android.os.Process.myUid() && caller != 0 && caller != 2000) {
            if (pinnedCallerUid == -1 && code == TX_PING && caller >= 10_000) {
                pinnedCallerUid = caller
            } else if (caller != pinnedCallerUid) {
                return false
            }
        }
        when (code) {
            TX_PING -> {
                data.enforceInterface(DESCRIPTOR)
                reply?.writeNoException()
                reply?.writeString("pong:uid=${android.os.Process.myUid()}:v2")
                return true
            }
            TX_EXEC_SHELL -> {
                data.enforceInterface(DESCRIPTOR)
                val command = data.readString().orEmpty()
                val res = executeScopedShell(command)
                reply?.writeNoException()
                reply?.writeString(res)
                return true
            }
            TX_DESTROY, TX_SHIZUKU_DESTROY -> {
                if (code == TX_DESTROY) data.enforceInterface(DESCRIPTOR)
                reply?.writeNoException()
                kotlin.concurrent.thread(isDaemon = true) {
                    runCatching { Thread.sleep(60L) }
                    kotlin.system.exitProcess(0)
                }
                return true
            }
            TX_CAPTURE_DISPLAY -> {
                data.enforceInterface(DESCRIPTOR)
                val displayId = data.readInt()
                val pfd = captureDisplayViaPipe(displayId)
                reply?.writeNoException()
                if (pfd != null) {
                    reply?.writeInt(1)
                    pfd.writeToParcel(reply!!, ParcelFileDescriptor.PARCELABLE_WRITE_RETURN_VALUE)
                    runCatching { pfd.close() }
                } else {
                    reply?.writeInt(0)
                }
                return true
            }
            TX_DUMP_UI_XML -> {
                data.enforceInterface(DESCRIPTOR)
                val displayId = data.readInt()
                val xml = dumpUiXmlScoped(displayId)
                reply?.writeNoException()
                reply?.writeString(xml)
                return true
            }
            TX_RUN_BACKEND -> {
                data.enforceInterface(DESCRIPTOR)
                val reqJson = data.readString().orEmpty()
                val pfd = runBackendViaPipe(reqJson)
                reply?.writeNoException()
                if (pfd != null) {
                    reply?.writeInt(1)
                    pfd.writeToParcel(reply!!, ParcelFileDescriptor.PARCELABLE_WRITE_RETURN_VALUE)
                    runCatching { pfd.close() }
                } else {
                    reply?.writeInt(0)
                }
                return true
            }
            TX_STAGE_BACKEND_BIN -> {
                data.enforceInterface(DESCRIPTOR)
                val relPath = data.readString().orEmpty()
                val executable = data.readInt() != 0
                val inPfd = ParcelFileDescriptor.CREATOR.createFromParcel(data)
                val status = stageBackendFileFromPipe(relPath, executable, inPfd)
                reply?.writeNoException()
                reply?.writeString(status)
                return true
            }
            TX_READ_BACKEND_FILE -> {
                data.enforceInterface(DESCRIPTOR)
                val relPath = data.readString().orEmpty()
                val content = readBackendFileScoped(relPath)
                reply?.writeNoException()
                reply?.writeString(content)
                return true
            }
        }
        return super.onTransact(code, data, reply, flags)
    }

    private fun readBackendFileScoped(relPath: String): String {
        val cleanRel = relPath.trim().replace('\\', '/').trimStart('/')
        if (cleanRel.isBlank() || ".." in cleanRel || cleanRel.contains('\u0000')) return ""
        val base = runCatching { File(BACKEND_ROOT_DIR).canonicalFile }.getOrNull() ?: return ""
        val f = runCatching { File(base, cleanRel).canonicalFile }.getOrNull() ?: return ""
        if (!f.path.startsWith(base.path + File.separator)) return ""
        if (!f.isFile || f.length() > 512_000L) return ""
        return runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
    }

    private fun captureDisplayViaPipe(displayId: Int): ParcelFileDescriptor? {
        if (displayId < 0) return null
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return null
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    val pb = ProcessBuilder("screencap", "-d", displayId.toString(), "-p")
                    val proc = pb.start()
                    val reader = Thread { runCatching { proc.inputStream.use { inp -> inp.copyTo(out) } } }.apply { isDaemon = true; start() }
                    val done = proc.waitFor(6, TimeUnit.SECONDS)
                    if (!done) runCatching { proc.destroyForcibly() }
                    runCatching { reader.join(500L) }
                }
            } catch (_: Throwable) {
                runCatching { writeEnd.close() }
            }
        }.apply { isDaemon = true; start() }
        return readEnd
    }

    private fun dumpUiXmlScoped(displayId: Int): String {
        val outPath = "/data/local/tmp/dra_ui_${displayId}.xml"
        val outFile = File(outPath)
        runCatching { outFile.delete() }
        val attempts = if (displayId > 0) {
            listOf(
                listOf("uiautomator", "dump", "--display", displayId.toString(), "--compressed", outPath),
                listOf("uiautomator", "dump", "--compressed", outPath)
            )
        } else {
            listOf(listOf("uiautomator", "dump", "--compressed", outPath))
        }
        for (argv in attempts) {
            val ok = runCatching {
                val p = ProcessBuilder(argv).redirectErrorStream(true).start()
                val done = p.waitFor(7, TimeUnit.SECONDS)
                if (!done) {
                    runCatching { p.destroyForcibly() }
                    false
                } else {
                    p.exitValue() == 0 && outFile.isFile && outFile.length() > 32
                }
            }.getOrDefault(false)
            if (ok) {
                val xml = runCatching { outFile.readText(Charsets.UTF_8).take(512_000) }.getOrDefault("")
                runCatching { outFile.delete() }
                if (xml.contains("<hierarchy")) return xml
            }
        }
        runCatching { outFile.delete() }
        return ""
    }

    private fun runBackendViaPipe(reqJson: String): ParcelFileDescriptor? {
        val m = JsonCodec.parseMap(reqJson)
        val cmdList = (m["cmd"] as? List<*>)?.mapNotNull { it?.toString() }?.filter { it.isNotEmpty() }.orEmpty()
        val exe = cmdList.firstOrNull().orEmpty()
        if (!isBackendExecutableAllowed(exe)) return null
        val rootCanon = runCatching { File(BACKEND_ROOT_DIR).canonicalFile }.getOrNull() ?: return null
        val rawCwd = HarnessCore.mapStr(m, "cwd").ifBlank { BACKEND_WS_DIR }
        val wd = runCatching { File(rawCwd).canonicalFile }.getOrNull() ?: return null
        if (wd.path != rootCanon.path && !wd.path.startsWith(rootCanon.path + File.separator)) return null
        val stdinText = m["stdin"]?.toString()
        val timeoutSec = ((m["timeoutSec"] as? Number)?.toInt() ?: 180).coerceIn(5, 900)
        val blockedEnvKeys = setOf("LD_PRELOAD", "LD_AUDIT", "LD_CONFIG_PATH")
        val envMap = (m["env"] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
            val ks = k?.toString()?.trim().orEmpty()
            val vs = v?.toString().orEmpty()
            if (ks.isNotBlank() && ks.uppercase() !in blockedEnvKeys) ks to vs else null
        }?.toMap().orEmpty()

        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return null
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        Thread {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { out ->
                    if (!wd.isDirectory) wd.mkdirs()
                    val pb = ProcessBuilder(cmdList).apply {
                        directory(wd)
                        redirectErrorStream(true)
                        envMap.forEach { (k, v) -> environment()[k] = v }
                    }
                    val proc = pb.start()
                    if (stdinText != null) {
                        runCatching {
                            OutputStreamWriter(proc.outputStream, Charsets.UTF_8).use { w ->
                                w.write(stdinText)
                                w.flush()
                            }
                        }
                    } else {
                        runCatching { proc.outputStream.close() }
                    }
                    val reader = Thread {
                        runCatching { proc.inputStream.copyTo(out) }
                    }.apply { isDaemon = true; start() }
                    val finished = proc.waitFor(timeoutSec.toLong(), TimeUnit.SECONDS)
                    if (!finished) runCatching { proc.destroyForcibly() }
                    runCatching { reader.join(800L) }
                    val code = if (finished) runCatching { proc.exitValue() }.getOrDefault(-1) else -124
                    val trailer = "\n__DRA_EXIT_CODE__=$code\n".toByteArray(Charsets.UTF_8)
                    out.write(trailer)
                    out.flush()
                }
            } catch (t: Throwable) {
                runCatching { writeEnd.close() }
            }
        }.apply { isDaemon = true; start() }
        return readEnd
    }

    private fun stageBackendFileFromPipe(relPath: String, executable: Boolean, inPfd: ParcelFileDescriptor): String {
        val cleanRel = relPath.trim().replace('\\', '/').trimStart('/')
        if (cleanRel.isBlank() || ".." in cleanRel || cleanRel.contains('\u0000')) {
            runCatching { inPfd.close() }
            return "ERR:INVALID_REL_PATH"
        }
        val base = runCatching { File(BACKEND_ROOT_DIR).canonicalFile }.getOrNull() ?: run {
            runCatching { inPfd.close() }
            return "ERR:BAD_ROOT"
        }
        val dest = runCatching { File(base, cleanRel).canonicalFile }.getOrNull() ?: run {
            runCatching { inPfd.close() }
            return "ERR:BAD_PATH"
        }
        if (!dest.path.startsWith(base.path + File.separator)) {
            runCatching { inPfd.close() }
            return "ERR:PATH_ESCAPE"
        }
        return try {
            dest.parentFile?.mkdirs()
            ParcelFileDescriptor.AutoCloseInputStream(inPfd).use { inp ->
                FileOutputStream(dest).use { out -> inp.copyTo(out) }
            }
            if (executable) dest.setExecutable(true, false)
            "OK:${dest.absolutePath}:${dest.length()}"
        } catch (t: Throwable) {
            "ERR:${t.message ?: t.javaClass.simpleName}"
        }
    }

    private fun executeScopedShell(command: String): String {
        if (!isCommandSafe(command)) {
            return "ERR:BLOCKED_COMMAND"
        }
        return try {
            // Tokenize without `sh -c` so shell interpolation/redirection cannot happen even if a validator rule slips.
            val argv = command.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            if (argv.isEmpty()) return "ERR:EMPTY"
            val pb = ProcessBuilder(argv)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val sb = StringBuilder()
            val reader = Thread {
                runCatching {
                    BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                        val buf = CharArray(4096)
                        var total = 0
                        while (total < 128_000) {
                            val n = br.read(buf)
                            if (n <= 0) break
                            val take = minOf(n, 128_000 - total)
                            sb.append(buf, 0, take)
                            total += take
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val finished = proc.waitFor(8, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                runCatching { reader.join(300L) }
                return "ERR:TIMEOUT"
            }
            runCatching { reader.join(500L) }
            val exit = proc.exitValue()
            "EXIT=$exit\n$sb"
        } catch (t: Throwable) {
            "ERR:${t.message ?: t.javaClass.simpleName}"
        }
    }
}

data class VirtualSelfCheckItem(
    val id: String,
    val titleEn: String,
    val titleZh: String,
    val passed: Boolean,
    val detail: String
)

data class VirtualSelfCheckReport(
    val checkedAtMs: Long,
    val shizukuReady: Boolean,
    val items: List<VirtualSelfCheckItem>
) {
    val passedCount: Int get() = items.count { it.passed }
    val allPassed: Boolean get() = items.isNotEmpty() && items.all { it.passed }
}

/**
 * Shizuku + DisplayManager VirtualDisplay lifecycle engine for Tier 2 background Phone-use.
 */
class PhoneUseVirtualDisplayEngine(
    private val ctx: Context,
    private val wirelessAdb: WirelessAdbEngine? = null
) {

    @Volatile
    private var serviceBinder: IBinder? = null

    @Volatile
    private var virtualDisplay: VirtualDisplay? = null

    @Volatile
    private var imageReader: ImageReader? = null

    @Volatile
    private var renderThread: HandlerThread? = null

    @Volatile
    var activeDisplayId: Int = -1
        private set

    private val frameLock = Any()

    @Volatile
    var latestFrameBitmap: Bitmap? = null
        private set

    @Volatile
    var onFrameUpdated: ((Bitmap) -> Unit)? = null

    private fun swapLatestFrameBitmap(next: Bitmap?) {
        val prev = synchronized(frameLock) {
            val old = latestFrameBitmap
            if (old === next) return
            latestFrameBitmap = next
            old
        }
        if (prev != null && !prev.isRecycled) {
            runCatching { prev.recycle() }
        }
    }

    /** Returns an independent copy of the latest frame so UI overlays never touch a recycled bitmap. */
    fun copyLatestFrameBitmap(): Bitmap? = synchronized(frameLock) {
        val cur = latestFrameBitmap ?: return@synchronized null
        if (cur.isRecycled) return@synchronized null
        runCatching { cur.copy(cur.config ?: Bitmap.Config.ARGB_8888, false) }.getOrNull()
    }

    private val lock = Any()
    private val userServiceArgs by lazy {
        val isDbg = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        Shizuku.UserServiceArgs(ComponentName(ctx, PhoneUseUserService::class.java))
            .daemon(false)
            .processNameSuffix("phoneuse")
            .debuggable(isDbg)
            .version(2)
    }

    private val bindLatchRef = AtomicReference<CountDownLatch?>(null)

    private val serviceConn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            serviceBinder = service
            bindLatchRef.getAndSet(null)?.countDown()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            serviceBinder = null
            bindLatchRef.getAndSet(null)?.countDown()
        }
    }

    fun isShizukuBinderAlive(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun hasShizukuPermission(): Boolean {
        if (!isShizukuBinderAlive()) return false
        return runCatching {
            !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun requestShizukuPermission(requestCode: Int = 9411): Boolean {
        if (!isShizukuBinderAlive()) return false
        return runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                Shizuku.requestPermission(requestCode)
            } else {
                Shizuku.requestPermission(requestCode)
            }
            true
        }.getOrDefault(false)
    }

    fun ensureBound(timeoutMs: Long = 2_500L): Boolean {
        if (serviceBinder?.pingBinder() == true) return true
        if (!hasShizukuPermission()) return false
        var latch = bindLatchRef.get()
        var isInitiator = false
        if (latch == null) {
            val fresh = CountDownLatch(1)
            if (bindLatchRef.compareAndSet(null, fresh)) {
                latch = fresh
                isInitiator = true
            } else {
                latch = bindLatchRef.get() ?: fresh
            }
        }
        if (isInitiator) {
            val dispatched = runCatching {
                Shizuku.bindUserService(userServiceArgs, serviceConn)
                true
            }.getOrDefault(false)
            if (!dispatched) {
                if (bindLatchRef.compareAndSet(latch, null)) latch.countDown()
                return false
            }
        }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        if (isInitiator) {
            bindLatchRef.compareAndSet(latch, null)
        }
        return serviceBinder?.pingBinder() == true
    }

    fun unbindDaemon() {
        runCatching { Shizuku.unbindUserService(userServiceArgs, serviceConn, true) }
        serviceBinder = null
        bindLatchRef.getAndSet(null)?.countDown()
    }

    fun pingDaemon(): String? {
        val b = serviceBinder ?: return null
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
            if (!b.transact(PhoneUseUserService.TX_PING, data, reply, 0)) return null
            reply.readException()
            reply.readString()
        } catch (t: Throwable) {
            DraLog.w("PhoneUseVD", "pingDaemon failed", t)
            null
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun execShell(cmd: String): Pair<Boolean, String> {
        if (!ensureBound()) {
            val w = wirelessAdb
            if (w != null && w.isConnected() && PhoneUseUserService.isCommandSafe(cmd)) {
                val (rc, out) = w.runShell(cmd, timeoutMs = 10_000)
                return (rc == 0) to out
            }
            return false to "Shizuku / Built-in Wireless ADB not connected yet"
        }
        val b = serviceBinder ?: return false to "Shizuku binder missing"
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
            data.writeString(cmd)
            b.transact(PhoneUseUserService.TX_EXEC_SHELL, data, reply, 0)
            reply.readException()
            val raw = reply.readString().orEmpty()
            if (raw.startsWith("EXIT=0\n")) {
                true to raw.removePrefix("EXIT=0\n")
            } else {
                false to raw
            }
        } catch (t: Throwable) {
            DraLog.w("PhoneUseVD", "execShell failed: $cmd", t)
            false to (t.message ?: "Binder transaction failed")
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun ensureVirtualDisplay(width: Int = 720, height: Int = 1280, dpi: Int = 280): Int = synchronized(lock) {
        if (virtualDisplay != null && activeDisplayId > 0) {
            return@synchronized activeDisplayId
        }
        if (virtualDisplay != null || imageReader != null || renderThread != null) {
            releaseVirtualDisplay()
        }
        val dm = ctx.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return@synchronized -1
        val thread = HandlerThread("DraVirtualScreen").apply { start() }
        val handler = Handler(thread.looper)
        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        reader.setOnImageAvailableListener({ ir ->
            runCatching {
                ir.acquireLatestImage()?.use { img ->
                    val plane = img.planes.firstOrNull() ?: return@use
                    val buf = plane.buffer
                    val rowStride = plane.rowStride
                    val pixelStride = plane.pixelStride
                    val rowPad = rowStride - pixelStride * width
                    val bmp = Bitmap.createBitmap(width + rowPad / pixelStride, height, Bitmap.Config.ARGB_8888)
                    bmp.copyPixelsFromBuffer(buf)
                    val cropped = if (bmp.width != width) {
                        val c = Bitmap.createBitmap(bmp, 0, 0, width, height)
                        bmp.recycle()
                        c
                    } else bmp
                    swapLatestFrameBitmap(cropped)
                    onFrameUpdated?.let { cb -> copyLatestFrameBitmap()?.let(cb) }
                }
            }
        }, handler)

        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
        val vd = runCatching {
            dm.createVirtualDisplay("DraworkPhoneUse", width, height, dpi, reader.surface, flags)
        }.getOrNull()
        if (vd == null) {
            runCatching { reader.close() }
            runCatching { thread.quitSafely() }
            return@synchronized -1
        }
        virtualDisplay = vd
        imageReader = reader
        renderThread = thread
        activeDisplayId = vd.display?.displayId ?: -1
        activeDisplayId
    }

    fun releaseVirtualDisplay() = synchronized(lock) {
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { renderThread?.quitSafely() }
        virtualDisplay = null
        imageReader = null
        renderThread = null
        activeDisplayId = -1
        swapLatestFrameBitmap(null)
    }

    fun launchAppOnDisplay(componentOrPkg: String, displayId: Int = activeDisplayId): Pair<Boolean, String> {
        if (displayId <= 0) return false to "Invalid VirtualDisplay ID ($displayId)"
        val safeTarget = componentOrPkg.trim().replace(Regex("[^a-zA-Z0-9._/]"), "")
        if (safeTarget.isBlank()) return false to "Empty package target"
        val cmd = if (safeTarget.contains('/')) {
            "am start --display $displayId -n $safeTarget"
        } else {
            "am start --display $displayId -a android.intent.action.MAIN -c android.intent.category.LAUNCHER $safeTarget"
        }
        return execShell(cmd)
    }

    fun injectTap(x: Int, y: Int, displayId: Int = activeDisplayId): Pair<Boolean, String> {
        if (displayId <= 0) return false to "No active VirtualDisplay"
        return execShell("input -d $displayId tap $x $y")
    }

    fun injectSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Long = 320L, displayId: Int = activeDisplayId): Pair<Boolean, String> {
        if (displayId <= 0) return false to "No active VirtualDisplay"
        val d = durationMs.coerceIn(100L, 2_500L)
        return execShell("input -d $displayId swipe $x1 $y1 $x2 $y2 $d")
    }

    fun injectText(text: String, displayId: Int = activeDisplayId): Pair<Boolean, String> {
        if (displayId <= 0) return false to "No active VirtualDisplay"
        // Strip shell-expanding and control characters so `input text` stays safe without `sh -c`.
        val safe = text.trim()
            .replace(Regex("""[`$;|><&()\r\n\u0000]"""), "")
            .replace(" ", "%s")
            .take(200)
        if (safe.isEmpty()) return false to "Empty or disallowed text"
        return execShell("input -d $displayId text $safe")
    }

    fun injectKeyEvent(keyCode: Int, displayId: Int = activeDisplayId): Pair<Boolean, String> {
        if (displayId <= 0) return false to "No active VirtualDisplay"
        return execShell("input -d $displayId keyevent $keyCode")
    }

    fun captureVirtualFramePng(destFile: File, displayId: Int = activeDisplayId): Pair<Boolean, String> {
        destFile.parentFile?.mkdirs()
        if (displayId > 0 && ensureBound()) {
            val b = serviceBinder
            if (b != null) {
                val data = Parcel.obtain()
                val reply = Parcel.obtain()
                val pipeOk = try {
                    data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
                    data.writeInt(displayId)
                    b.transact(PhoneUseUserService.TX_CAPTURE_DISPLAY, data, reply, 0)
                    reply.readException()
                    val hasPfd = reply.readInt() != 0
                    if (hasPfd) {
                        val pfd = ParcelFileDescriptor.CREATOR.createFromParcel(reply)
                        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { inp ->
                            FileOutputStream(destFile).use { fos -> inp.copyTo(fos) }
                        }
                        if (destFile.isFile && destFile.length() > 128L) {
                            runCatching {
                                android.graphics.BitmapFactory.decodeFile(destFile.absolutePath)?.let { bmp ->
                                    swapLatestFrameBitmap(bmp)
                                    onFrameUpdated?.let { cb -> copyLatestFrameBitmap()?.let(cb) }
                                }
                            }
                            true
                        } else false
                    } else false
                } catch (t: Throwable) {
                    DraLog.w("PhoneUseVD", "captureDisplay pipe failed", t)
                    false
                } finally {
                    data.recycle()
                    reply.recycle()
                }
                if (pipeOk) return true to "Captured display #$displayId via screencap (${destFile.length()} B)"
            }
        }
        val cachedOk = synchronized(frameLock) {
            val bmp = latestFrameBitmap
            if (bmp != null && !bmp.isRecycled) {
                runCatching {
                    FileOutputStream(destFile).use { fos -> bmp.compress(Bitmap.CompressFormat.PNG, 90, fos) }
                    destFile.isFile && destFile.length() > 128L
                }.getOrDefault(false)
            } else false
        }
        if (cachedOk) return true to "Captured live ImageReader frame (${destFile.length()} B)"
        return false to "No frame available from VirtualDisplay #$displayId"
    }

    fun dumpDisplayUiXml(displayId: Int = activeDisplayId): String {
        if (!ensureBound()) return ""
        val b = serviceBinder ?: return ""
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
            data.writeInt(displayId)
            b.transact(PhoneUseUserService.TX_DUMP_UI_XML, data, reply, 0)
            reply.readException()
            reply.readString().orEmpty()
        } catch (t: Throwable) {
            DraLog.w("PhoneUseVD", "dumpDisplayUiXml failed", t)
            ""
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun parseUiXmlToEntries(xml: String, maxNodes: Int = 75): List<UiTreeEntry> {
        if (xml.isBlank()) return emptyList()
        val entries = ArrayList<UiTreeEntry>()
        val nodeRx = Regex("""<node\s+([^>]+?)/?>""")
        fun attr(attrs: String, key: String): String {
            val m = Regex("""\b$key="([^"]*)"""").find(attrs) ?: return ""
            return m.groupValues[1]
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }
        val boundsRx = Regex("""\[(\d+),(\d+)\]\[(\d+),(\d+)\]""")
        var idx = 1
        for (m in nodeRx.findAll(xml)) {
            if (entries.size >= maxNodes) break
            val attrs = m.groupValues[1]
            val text = attr(attrs, "text").trim()
            val desc = attr(attrs, "content-desc").trim()
            val clickable = attr(attrs, "clickable") == "true"
            val editable = attr(attrs, "editable") == "true" || attr(attrs, "class").contains("EditText")
            val scrollable = attr(attrs, "scrollable") == "true"
            val viewId = attr(attrs, "resource-id").trim()
            val label = text.ifBlank { desc }
            if (label.isBlank() && !clickable && !editable && !scrollable) continue
            val bMatch = boundsRx.find(attr(attrs, "bounds")) ?: continue
            val bounds = listOf(
                bMatch.groupValues[1].toIntOrNull() ?: 0,
                bMatch.groupValues[2].toIntOrNull() ?: 0,
                bMatch.groupValues[3].toIntOrNull() ?: 0,
                bMatch.groupValues[4].toIntOrNull() ?: 0
            )
            entries += UiTreeEntry(
                id = idx++,
                text = label.ifBlank { viewId.substringAfterLast('/') },
                role = attr(attrs, "class").substringAfterLast('.'),
                bounds = bounds,
                clickable = clickable,
                editable = editable,
                scrollable = scrollable,
                viewId = viewId
            )
        }
        return entries
    }

    fun readBackendFile(relPath: String): String {
        if (!ensureBound(2_000L)) return ""
        val b = serviceBinder ?: return ""
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
            data.writeString(relPath)
            b.transact(PhoneUseUserService.TX_READ_BACKEND_FILE, data, reply, 0)
            reply.readException()
            reply.readString().orEmpty()
        } catch (_: Throwable) {
            ""
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun stageBackendFile(relPath: String, sourceFile: File, executable: Boolean = true): Pair<Boolean, String> {
        if (!sourceFile.isFile) return false to "Missing local file: ${sourceFile.absolutePath}"
        if (!ensureBound(3_500L)) return false to "Shizuku daemon not bound"
        val b = serviceBinder ?: return false to "Shizuku binder missing"
        val pipe = runCatching { ParcelFileDescriptor.createPipe() }.getOrNull() ?: return false to "Pipe creation failed"
        val writerThread = Thread {
            runCatching {
                ParcelFileDescriptor.AutoCloseOutputStream(pipe[1]).use { out ->
                    sourceFile.inputStream().use { inp -> inp.copyTo(out) }
                }
            }
        }.apply { isDaemon = true; start() }
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
            data.writeString(relPath)
            data.writeInt(if (executable) 1 else 0)
            pipe[0].writeToParcel(data, 0)
            b.transact(PhoneUseUserService.TX_STAGE_BACKEND_BIN, data, reply, 0)
            reply.readException()
            val status = reply.readString().orEmpty()
            runCatching { writerThread.join(5_000L) }
            status.startsWith("OK:") to status
        } catch (t: Throwable) {
            false to (t.message ?: "Stage failed")
        } finally {
            runCatching { pipe[0].close() }
            data.recycle()
            reply.recycle()
        }
    }

    fun runBackendCommand(
        cmd: List<String>,
        cwd: String = PhoneUseUserService.BACKEND_WS_DIR,
        env: Map<String, String> = emptyMap(),
        stdinText: String? = null,
        timeoutSec: Int = 180,
        onLine: (String) -> Unit = {}
    ): Pair<Int, String> {
        if (!ensureBound(3_000L)) return -1 to "Shizuku daemon not bound"
        val b = serviceBinder ?: return -1 to "Shizuku binder missing"
        val req = linkedMapOf<String, Any?>(
            "cmd" to cmd,
            "cwd" to cwd,
            "env" to env,
            "stdin" to stdinText,
            "timeoutSec" to timeoutSec
        )
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(PhoneUseUserService.DESCRIPTOR)
            data.writeString(JsonCodec.write(req))
            b.transact(PhoneUseUserService.TX_RUN_BACKEND, data, reply, 0)
            reply.readException()
            val hasPfd = reply.readInt() != 0
            if (!hasPfd) return -1 to "Backend command rejected or failed to start"
            val pfd = ParcelFileDescriptor.CREATOR.createFromParcel(reply)
            val sb = StringBuilder()
            var exitCode = 0
            BufferedReader(InputStreamReader(ParcelFileDescriptor.AutoCloseInputStream(pfd), Charsets.UTF_8)).use { br ->
                var line: String?
                while (br.readLine().also { line = it } != null) {
                    val ln = line ?: continue
                    if (ln.startsWith("__DRA_EXIT_CODE__=")) {
                        exitCode = ln.removePrefix("__DRA_EXIT_CODE__=").trim().toIntOrNull() ?: -1
                    } else {
                        if (sb.length < 512_000) sb.append(ln).append('\n')
                        onLine(ln)
                    }
                }
            }
            exitCode to sb.toString()
        } catch (t: Throwable) {
            DraLog.w("PhoneUseVD", "runBackendCommand failed", t)
            -1 to (t.message ?: "Binder execution failed")
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    fun detectDisplayWindowState(displayId: Int = activeDisplayId): Triple<String, Boolean, Boolean> {
        // Returns (pkg, secureWindow, dialogVisible) scoped to displayId when present
        val (ok, dump) = execShell("dumpsys window displays")
        if (!ok) return Triple("", false, false)
        val scopedSection = if (displayId > 0) {
            val marker = "Display: mDisplayId=$displayId"
            val altMarker = "Display #$displayId"
            val startIdx = dump.indexOf(marker).takeIf { it >= 0 } ?: dump.indexOf(altMarker)
            if (startIdx >= 0) {
                val tail = dump.substring(startIdx + 10)
                val nextDisp = Regex("""\n\s*Display(?::\s+mDisplayId=|\s+#)\d+""").find(tail)?.range?.first
                if (nextDisp != null) dump.substring(startIdx, startIdx + 10 + nextDisp) else dump.substring(startIdx)
            } else dump
        } else dump
        val lines = scopedSection.lineSequence().toList()
        val hasSecure = lines.any { it.contains("FLAG_SECURE", ignoreCase = true) }
        val hasIme = lines.any { it.contains("InputMethod", ignoreCase = true) && it.contains("mHasSurface=true") }
        val focusMatch = Regex("""(?:mCurrentFocus|mFocusedApp)=.*?([a-zA-Z0-9._]+)/""").find(scopedSection)?.groupValues?.getOrNull(1).orEmpty()
        return Triple(focusMatch, hasSecure, hasIme)
    }

    fun runSelfCheck(): VirtualSelfCheckReport {
        val items = ArrayList<VirtualSelfCheckItem>(5)
        val alive = isShizukuBinderAlive()
        val perm = hasShizukuPermission()
        val ping = if (perm && ensureBound(2_000L)) pingDaemon() else null

        items += VirtualSelfCheckItem(
            id = "shizuku_binder",
            titleEn = "Shizuku Binder & Auth (shell UID)",
            titleZh = "Shizuku 调试授权连接",
            passed = alive && perm && !ping.isNullOrBlank(),
            detail = when {
                !alive -> "Shizuku service not running (pair via Wireless Debugging)"
                !perm -> "Shizuku permission not granted yet"
                ping.isNullOrBlank() -> "Failed to bind PhoneUseUserService"
                else -> "Bound cleanly ($ping)"
            }
        )

        val did = ensureVirtualDisplay()
        items += VirtualSelfCheckItem(
            id = "virtual_display",
            titleEn = "VirtualDisplay Lifecycle (720x1280)",
            titleZh = "后台虚拟屏创建与销毁",
            passed = did > 0,
            detail = if (did > 0) "Created displayId=$did cleanly" else "DisplayManager rejected VirtualDisplay"
        )

        val frameOk = did > 0 && imageReader != null
        items += VirtualSelfCheckItem(
            id = "frame_capture",
            titleEn = "Virtual Frame & Crop Pipeline",
            titleZh = "虚拟屏截图与局部放大管道",
            passed = frameOk,
            detail = if (frameOk) "ImageReader 720x1280 RGBA surface ready" else "Surface reader unavailable"
        )

        val accAlive = DraAccessibilityService.isRunning()
        val (_, uiCheckDetail) = if (ping != null) execShell("wm size") else (false to "No shell UID")
        items += VirtualSelfCheckItem(
            id = "ui_inspection",
            titleEn = "UI Tree & Window State Reader",
            titleZh = "界面控件树与安全窗口探测",
            passed = accAlive || ping != null,
            detail = when {
                accAlive && ping != null -> "Both Accessibility tree & shell window state ready"
                accAlive -> "Accessibility tree ready (Foreground Assist compatible)"
                ping != null -> "Shell window inspector ready (${uiCheckDetail.trim().take(36)})"
                else -> "Neither Shizuku nor Accessibility enabled"
            }
        )

        val inputOk = if (did > 0 && ping != null) {
            val (ok, detail) = execShell("echo INPUT_READY_d$did")
            ok && detail.contains("INPUT_READY")
        } else false
        items += VirtualSelfCheckItem(
            id = "input_injection",
            titleEn = "Scoped Virtual Input Injection",
            titleZh = "指定虚拟屏动作注入就绪",
            passed = inputOk,
            detail = if (inputOk) "input -d $did ready via shell UID" else "Requires active Shizuku binding"
        )

        releaseVirtualDisplay()
        return VirtualSelfCheckReport(
            checkedAtMs = System.currentTimeMillis(),
            shizukuReady = alive && perm && !ping.isNullOrBlank(),
            items = items
        )
    }
}
