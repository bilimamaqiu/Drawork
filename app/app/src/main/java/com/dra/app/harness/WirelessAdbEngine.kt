package com.dra.app.harness

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Pure-Kotlin on-device ADB loopback client + Android NsdManager wireless-debugging endpoint detector.
 * Allows running shell UID commands when local ADB TCP (127.0.0.1:5555 or Wireless Debugging port)
 * is reachable, without requiring a PC tether or external Shizuku app.
 */
class WirelessAdbEngine(private val ctx: Context?) {
    data class WirelessAdbStatus(
        val connected: Boolean = false,
        val endpointHost: String = "127.0.0.1",
        val endpointPort: Int = 5555,
        val discoveredServicePort: Int = 0,
        val deviceBanner: String = "",
        val lastError: String = ""
    )

    companion object {
        private const val A_CNXN = 0x4e584e43
        private const val A_AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_CLSE = 0x45534c43
        private const val A_WRTE = 0x45545257
        private const val A_VERSION = 0x01000001
        private const val A_MAXDATA = 256 * 1024
        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3

        internal fun buildPacket(cmd: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)): ByteArray {
            val buf = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            var sum = 0
            for (b in data) sum += (b.toInt() and 0xFF)
            buf.putInt(cmd)
            buf.putInt(arg0)
            buf.putInt(arg1)
            buf.putInt(data.size)
            buf.putInt(sum)
            buf.putInt(cmd xor -1)
            if (data.isNotEmpty()) buf.put(data)
            return buf.array()
        }

        internal fun encodeAdbPublicKey(pubModulus: java.math.BigInteger, exponent: Int = 65537): ByteArray {
            // Standard Android ADB public key format: 2048-bit (64 uint32 words) little-endian + RR + label
            val raw = ByteArray(524)
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(64)
            val two32 = java.math.BigInteger.ONE.shiftLeft(32)
            val n0inv = pubModulus.modInverse(two32).negate().toInt()
            bb.putInt(n0inv)
            var n = pubModulus
            for (i in 0 until 64) {
                bb.putInt(n.mod(two32).toLong().toInt())
                n = n.shiftRight(32)
            }
            val r2 = java.math.BigInteger.ONE.shiftLeft(4096).mod(pubModulus)
            var rr = r2
            for (i in 0 until 64) {
                bb.putInt(rr.mod(two32).toLong().toInt())
                rr = rr.shiftRight(32)
            }
            bb.putInt(exponent)
            val b64 = Base64.getEncoder().encodeToString(raw)
            return "$b64 drawork@android\u0000".toByteArray(Charsets.US_ASCII)
        }
    }

    private val discoveredPorts = ConcurrentHashMap<String, Int>()
    private val keyPairRef = AtomicReference<KeyPair?>(null)
    private val lastStatus = AtomicReference(WirelessAdbStatus())
    private val nextLocalId = AtomicInteger(10)
    private val nsdLock = Any()
    private val activeListeners = ArrayList<NsdManager.DiscoveryListener>()
    private val pendingResolves = ArrayDeque<Pair<String, NsdServiceInfo>>()
    private val resolveBusy = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun ensureRsaKey(): KeyPair = keyPairRef.get() ?: synchronized(this) {
        keyPairRef.get()?.let { return it }
        val keyDir = ctx?.filesDir
        val privFile = keyDir?.let { java.io.File(it, "dra_adb_rsa.pkcs8") }
        val pubFile = keyDir?.let { java.io.File(it, "dra_adb_rsa.x509") }
        val loaded = if (privFile != null && pubFile != null && privFile.isFile && pubFile.isFile) {
            runCatching {
                val kf = java.security.KeyFactory.getInstance("RSA")
                val priv = kf.generatePrivate(java.security.spec.PKCS8EncodedKeySpec(privFile.readBytes()))
                val pub = kf.generatePublic(java.security.spec.X509EncodedKeySpec(pubFile.readBytes()))
                KeyPair(pub, priv)
            }.getOrNull()
        } else null
        val kp = loaded ?: KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().also { created ->
            if (privFile != null && pubFile != null) {
                runCatching {
                    privFile.writeBytes(created.private.encoded)
                    pubFile.writeBytes(created.public.encoded)
                    privFile.setReadable(false, false); privFile.setReadable(true, true)
                    privFile.setWritable(false, false); privFile.setWritable(true, true)
                }
            }
        }
        keyPairRef.set(kp)
        kp
    }

    fun startDiscovery(durationMs: Long = 12_000L) {
        val c = ctx ?: return
        val nsd = c.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        synchronized(nsdLock) {
            if (activeListeners.isNotEmpty()) return
            fun drainNextResolve() {
                while (true) {
                    if (!resolveBusy.compareAndSet(false, true)) return
                    val next = synchronized(nsdLock) {
                        if (pendingResolves.isEmpty()) null else pendingResolves.removeFirst()
                    }
                    if (next == null) {
                        resolveBusy.set(false)
                        return
                    }
                    val (nextSvc, nextInfo) = next
                    @Suppress("DEPRECATION")
                    val started = runCatching {
                        nsd.resolveService(nextInfo, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(si: NsdServiceInfo, err: Int) {
                                resolveBusy.set(false)
                                drainNextResolve()
                            }
                            override fun onServiceResolved(si: NsdServiceInfo) {
                                if (si.port > 0) discoveredPorts[nextSvc] = si.port
                                resolveBusy.set(false)
                                drainNextResolve()
                            }
                        })
                        true
                    }.getOrDefault(false)
                    if (started) return
                    resolveBusy.set(false)
                }
            }
            for (svc in listOf("_adb-tls-connect._tcp.", "_adb-tls-pairing._tcp.")) {
                val listener = object : NsdManager.DiscoveryListener {
                    override fun onDiscoveryStarted(regType: String) {}
                    override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                        synchronized(nsdLock) {
                            if (pendingResolves.size < 16) {
                                pendingResolves.addLast(svc to serviceInfo)
                            }
                        }
                        drainNextResolve()
                    }
                    override fun onServiceLost(si: NsdServiceInfo) {}
                    override fun onDiscoveryStopped(svcType: String) {}
                    override fun onStartDiscoveryFailed(svcType: String, err: Int) {
                        runCatching { nsd.stopServiceDiscovery(this) }
                    }
                    override fun onStopDiscoveryFailed(svcType: String, err: Int) {}
                }
                runCatching {
                    nsd.discoverServices(svc, NsdManager.PROTOCOL_DNS_SD, listener)
                    activeListeners += listener
                }
            }
        }
        if (durationMs > 0L) {
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ stopDiscovery() }, durationMs)
        }
    }

    fun stopDiscovery() {
        val c = ctx ?: return
        val nsd = c.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val toStop = synchronized(nsdLock) {
            val copy = activeListeners.toList()
            activeListeners.clear()
            pendingResolves.clear()
            copy
        }
        for (l in toStop) {
            runCatching { nsd.stopServiceDiscovery(l) }
        }
    }

    fun discoveredConnectPort(): Int = discoveredPorts["_adb-tls-connect._tcp."] ?: 0

    fun probeLocalLoopback(customPort: Int = 0): WirelessAdbStatus {
        startDiscovery(8_000L)
        val candidates = buildList {
            if (customPort > 0) add(customPort)
            val nsdPort = discoveredConnectPort()
            if (nsdPort > 0) add(nsdPort)
            add(5555)
        }.distinct()
        var lastErr = ""
        for (port in candidates) {
            val res = runShell("echo DRAWORK_ADB_OK", port = port, timeoutMs = 3000)
            if (res.first == 0 && res.second.contains("DRAWORK_ADB_OK")) {
                val st = WirelessAdbStatus(
                    connected = true,
                    endpointHost = "127.0.0.1",
                    endpointPort = port,
                    discoveredServicePort = discoveredConnectPort(),
                    deviceBanner = "127.0.0.1:$port",
                    lastError = ""
                )
                lastStatus.set(st)
                return st
            }
            if (res.second.isNotBlank()) lastErr = res.second
        }
        val miss = WirelessAdbStatus(
            connected = false,
            endpointPort = customPort.takeIf { it > 0 } ?: 5555,
            discoveredServicePort = discoveredConnectPort(),
            lastError = lastErr
        )
        lastStatus.set(miss)
        return miss
    }

    fun status(): WirelessAdbStatus = lastStatus.get()

    fun isConnected(): Boolean = lastStatus.get().connected

    fun runShell(command: String, port: Int = lastStatus.get().endpointPort, timeoutMs: Int = 20_000): Pair<Int, String> {
        val kp = ensureRsaKey()
        return runCatching {
            Socket().use { sock ->
                sock.soTimeout = timeoutMs.coerceIn(1500, 120_000)
                sock.connect(InetSocketAddress("127.0.0.1", port), 2000)
                val dis = DataInputStream(sock.getInputStream())
                val dos = DataOutputStream(sock.getOutputStream())
                dos.write(buildPacket(A_CNXN, A_VERSION, A_MAXDATA, "host::drawork\u0000".toByteArray(Charsets.UTF_8)))
                dos.flush()

                var sentSig = false
                var connectedBanner = ""
                val startWait = System.currentTimeMillis()
                while (System.currentTimeMillis() - startWait < 6000) {
                    val (cmd, _, _, payload) = readPacket(dis)
                    when (cmd) {
                        A_AUTH -> {
                            val rsaPub = kp.public as java.security.interfaces.RSAPublicKey
                            if (!sentSig && payload.isNotEmpty()) {
                                sentSig = true
                                val sig = Signature.getInstance("NONEwithRSA").apply {
                                    initSign(kp.private)
                                    val digestInfo = byteArrayOf(
                                        0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
                                        0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
                                    ) + MessageDigest.getInstance("SHA-1").digest(payload)
                                    update(digestInfo)
                                }.sign()
                                dos.write(buildPacket(A_AUTH, AUTH_SIGNATURE, 0, sig))
                            } else {
                                val pubBytes = encodeAdbPublicKey(rsaPub.modulus)
                                dos.write(buildPacket(A_AUTH, AUTH_RSAPUBLICKEY, 0, pubBytes))
                            }
                            dos.flush()
                        }
                        A_CNXN -> {
                            connectedBanner = String(payload, Charsets.UTF_8)
                            break
                        }
                        else -> break
                    }
                }
                if (connectedBanner.isBlank()) {
                    return@runCatching -1 to "ADB handshake incomplete or authorization dialog not accepted yet"
                }

                val localId = nextLocalId.incrementAndGet()
                val marker = "__DRA_ADB_RC_${localId}__"
                val wrappedCmd = "($command); printf '\\n${marker}%d\\n' \"\$?\""
                val svc = "shell:$wrappedCmd\u0000".toByteArray(Charsets.UTF_8)
                dos.write(buildPacket(A_OPEN, localId, 0, svc))
                dos.flush()

                val out = ByteArrayOutputStream()
                var remoteId = 0
                var sawClose = false
                val shellStart = System.currentTimeMillis()
                while (System.currentTimeMillis() - shellStart < timeoutMs) {
                    val (cmd, a0, a1, data) = readPacket(dis)
                    when (cmd) {
                        A_OKAY -> if (a1 == localId && remoteId == 0) remoteId = a0
                        A_WRTE -> {
                            if (data.isNotEmpty()) out.write(data)
                            if (remoteId == 0) remoteId = a0
                            dos.write(buildPacket(A_OKAY, localId, remoteId))
                            dos.flush()
                        }
                        A_CLSE -> { sawClose = true; break }
                        else -> break
                    }
                }
                parseShellExitMarker(out.toString("UTF-8"), marker, sawClose)
            }
        }.getOrElse { e ->
            -1 to (e.message ?: e::class.java.simpleName)
        }
    }

    internal fun parseShellExitMarker(rawOut: String, marker: String, sawClose: Boolean): Pair<Int, String> {
        val idx = rawOut.lastIndexOf(marker)
        if (idx >= 0) {
            val after = rawOut.substring(idx + marker.length).trim()
            val code = after.takeWhile { it.isDigit() || it == '-' }.toIntOrNull()
            val clean = rawOut.substring(0, idx).trimEnd('\r', '\n')
            if (code != null) return code to clean
        }
        return if (sawClose) -1 to rawOut else -2 to "${rawOut}\n[ADB shell timeout]"
    }

    private data class AdbPacket(val cmd: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    private fun readPacket(dis: DataInputStream): AdbPacket {
        val hdr = ByteArray(24)
        dis.readFully(hdr)
        val bb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = bb.int
        val arg0 = bb.int
        val arg1 = bb.int
        val len = bb.int.coerceIn(0, A_MAXDATA)
        bb.int // checksum
        bb.int // magic
        val data = ByteArray(len)
        if (len > 0) dis.readFully(data)
        return AdbPacket(cmd, arg0, arg1, data)
    }
}
