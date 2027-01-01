package com.dra.app.harness

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Multi-Backend Official Agent Engine for Drawork (v0.3.4):
 * - Runs unmodified official `Codex`, `DeepSeek DSH` (`dsh --profile headless --json`), and `Antigravity (agy)`.
 * - Credentials stored in AndroidKeyStore AES-256-GCM (`ByokVaultCrypto` `v1:`) with fail-closed memory fallback.
 * - Maps host workspace paths to guest `/workspace` inside PRoot (`BackendPathMapper`, F-05) and respects
 *   per-session workspace scopes (`F-16` / `P1-2`) and turn cancellation (`P1-3` / `P1-22`).
 */
class OfficialBackendEngine internal constructor(
    private val ctx: Context?,
    private val stateFile: File,
    private val ws: WorkspaceManager,
    private val runtimes: EngineRuntimes?,
    private val virtualDisplay: PhoneUseVirtualDisplayEngine?,
    private val gateway: LlmGateway,
    private val wirelessAdb: WirelessAdbEngine? = null,
    private val linux: LinuxContainerEngine? = null
) {
    constructor(
        ctx: Context,
        ws: WorkspaceManager,
        runtimes: EngineRuntimes,
        virtualDisplay: PhoneUseVirtualDisplayEngine,
        gateway: LlmGateway,
        wirelessAdb: WirelessAdbEngine? = null,
        linux: LinuxContainerEngine? = null
    ) : this(
        ctx = ctx,
        stateFile = File(ctx.filesDir, "backends_state.json"),
        ws = ws,
        runtimes = runtimes,
        virtualDisplay = virtualDisplay,
        gateway = gateway,
        wirelessAdb = wirelessAdb,
        linux = linux
    )

    internal val linuxRef: LinuxContainerEngine? get() = linux
    internal val virtualDisplayRef: PhoneUseVirtualDisplayEngine? get() = virtualDisplay
    internal fun cacheRootDir(): File = ctx?.cacheDir ?: ws.baseDir
    internal fun activeWorkspaceDir(): File = ws.activeDir().apply { if (!isDirectory) mkdirs() }
    internal fun nativeLibDirPath(): String = ctx?.applicationInfo?.nativeLibraryDir.orEmpty()
    internal fun isCancelKeyActive(cancelKey: String): Boolean = isKeyCancelled(cancelKey)

    private val lock = Any()
    private val keyLock = Any()
    @Volatile private var cachedSecretKey: SecretKey? = null
    private val secMem = ConcurrentHashMap<String, String>()
    private val secPrefs: SharedPreferences? = runCatching {
        ctx?.getSharedPreferences("dra_backends_sec", Context.MODE_PRIVATE)
    }.getOrNull()

    private val states = LinkedHashMap<OfficialBackendId, BackendClientState>()
    private val activeDirectProcesses = ConcurrentHashMap<String, Process>()
    private val activeRunTurnKeys = ConcurrentHashMap.newKeySet<String>()
    private val cancelledKeys = ConcurrentHashMap.newKeySet<String>()
    private val resolvedBinCache = ConcurrentHashMap<OfficialBackendId, String>()
    internal val warmPool = OfficialBackendWarmPool(this)

    companion object {
        const val CODEX_NPM_PKG = PinnedBackendLock.CODEX_PACKAGE
        const val CODEX_NPM_VER_ARM64 = PinnedBackendLock.CODEX_VERSION
        const val CODEX_HOME_REL = "codex_home"
        const val CODEX_BIN_REL = "codex/bin/codex"
        const val DSH_NPM_PKG = PinnedBackendLock.DSH_PACKAGE
        const val DSH_NPM_VER = PinnedBackendLock.DSH_VERSION
        const val AGY_MANIFEST_URL = "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json"
        const val AGY_HOME_REL = "agy_home"
        const val AGY_BIN_REL = "agy/bin/agy"
        const val CODEX_DEVICE_URL = OfficialBackendModels.CODEX_DEVICE_URL
        private const val KS_ALIAS = "dra_backend_aes_key"

        internal fun stripAnsi(raw: String): String = OfficialBackendModels.stripAnsi(raw)
        internal fun parseCodexDeviceAuth(rawOutput: String) = OfficialBackendModels.parseCodexDeviceAuth(rawOutput)
        internal fun parseCodexModelsCache(jsonText: String) = OfficialBackendModels.parseCodexModelsCache(jsonText)
        internal fun parseCodexJsonlStreamLine(
            line: String,
            textOut: StringBuilder,
            reasoningOut: StringBuilder,
            steps: MutableList<ProcessStep>,
            turnId: String,
            sessionIdOut: AtomicStringBox,
            errorOut: AtomicStringBox? = null,
            usageOut: OfficialBackendModels.UsageAccumulator? = null,
            completedOut: AtomicBooleanBox? = null
        ) = OfficialBackendModels.parseCodexJsonlStreamLine(line, textOut, reasoningOut, steps, turnId, sessionIdOut, errorOut, usageOut, completedOut)

        internal fun parseDshJsonlStreamLine(
            line: String,
            textOut: StringBuilder,
            reasoningOut: StringBuilder,
            steps: MutableList<ProcessStep>,
            turnId: String,
            sessionIdOut: AtomicStringBox,
            errorOut: AtomicStringBox,
            usageOut: OfficialBackendModels.UsageAccumulator? = null
        ) = OfficialBackendModels.parseDshJsonlStreamLine(line, textOut, reasoningOut, steps, turnId, sessionIdOut, errorOut, usageOut)

        internal fun parseAntigravityAuthUrl(rawOutput: String) = OfficialBackendModels.parseAntigravityAuthUrl(rawOutput)
        internal fun parseAntigravityModelsOutput(rawOutput: String) = OfficialBackendModels.parseAntigravityModelsOutput(rawOutput)
        internal fun parseUnifiedStreamJsonLine(
            line: String,
            textOut: StringBuilder,
            reasoningOut: StringBuilder,
            steps: MutableList<ProcessStep>,
            turnId: String,
            backendTag: String,
            sessionIdOut: AtomicStringBox? = null,
            errorOut: AtomicStringBox? = null,
            usageOut: OfficialBackendModels.UsageAccumulator? = null,
            agyState: OfficialBackendModels.AgyStreamState? = null
        ) = OfficialBackendModels.parseUnifiedStreamJsonLine(
            line, textOut, reasoningOut, steps, turnId, backendTag, sessionIdOut, errorOut, usageOut, agyState
        )

        internal fun extractBridgePayloadError(parsed: Map<*, *>?) = OfficialBackendModels.extractBridgePayloadError(parsed)
        internal fun emitReasoningIncrement(reasonSb: StringBuilder, prevLen: Int, onReasoningDelta: (String) -> Unit) =
            OfficialBackendModels.emitReasoningIncrement(reasonSb, prevLen, onReasoningDelta)

        internal fun finalizeCliTurnResult(
            backendLabel: String,
            rc: Int,
            parsedText: String,
            rawOut: String,
            reasoning: String,
            steps: List<ProcessStep>,
            changedPublic: List<String>,
            elapsedMs: Long,
            sessionIdHint: String = "",
            explicitError: String = "",
            usage: LlmUsage = LlmUsage(elapsedMs = elapsedMs),
            protocolCompletedCleanly: Boolean = false
        ) = OfficialBackendModels.finalizeCliTurnResult(
            backendLabel, rc, parsedText, rawOut, reasoning, steps, changedPublic, elapsedMs, sessionIdHint, explicitError, usage, protocolCompletedCleanly
        )

        internal fun extractTarGzMembers(tgzFile: File, targetSuffixes: Map<String, File>) =
            OfficialBackendInstallers.extractTarGzMembers(tgzFile, targetSuffixes)

        internal fun parseStatesPayload(m: Map<String, Any?>) = OfficialBackendModels.parseStatesPayload(m)
        internal fun serializeStatesPayload(states: Map<OfficialBackendId, BackendClientState>) =
            OfficialBackendModels.serializeStatesPayload(states)
    }

    class AtomicStringBox(@Volatile var value: String = "")
    class AtomicBooleanBox(@Volatile var value: Boolean = false)

    init {
        stateFile.parentFile?.mkdirs()
        for (id in listOf(
            OfficialBackendId.CODEX,
            OfficialBackendId.DSH,
            OfficialBackendId.ANTIGRAVITY
        )) {
            states[id] = BackendClientState(id = id)
        }
        loadStateLocked()
        linux?.onBeforeRootfsChange = { shutdownAllWarmBackends() }
    }

    private fun getOrCreateKey(): SecretKey? {
        cachedSecretKey?.let { return it }
        return synchronized(keyLock) {
            cachedSecretKey?.let { return@synchronized it }
            runCatching {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val existing = ks.getKey(KS_ALIAS, null) as? SecretKey
                val resolved = existing ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").let { gen ->
                    gen.init(
                        KeyGenParameterSpec.Builder(KS_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .setKeySize(256)
                            .build()
                    )
                    gen.generateKey()
                }
                cachedSecretKey = resolved
                resolved
            }.onFailure { e ->
                DraLog.w("OfficialBackends", "AndroidKeyStore unavailable; backend secrets stay memory-only", e)
            }.getOrNull()
        }
    }

    internal fun setSecret(key: String, plain: String) {
        val clean = plain.trim()
        if (clean.isEmpty()) {
            secMem.remove(key)
            secPrefs?.edit()?.remove("sec_$key")?.remove(key)?.apply()
            return
        }
        secMem[key] = clean
        val sk = getOrCreateKey()
        val prefs = secPrefs ?: return
        if (sk == null) {
            prefs.edit().remove("sec_$key").remove(key).apply()
            return
        }
        val encrypted = runCatching { ByokVaultCrypto.encrypt(sk, clean) }.getOrNull()
        if (encrypted != null) {
            prefs.edit().putString("sec_$key", encrypted).remove(key).apply()
        } else {
            DraLog.w("OfficialBackends", "Failed encrypting secret '$key'; keeping memory-only")
            prefs.edit().remove("sec_$key").remove(key).apply()
        }
    }

    internal fun getSecret(key: String): String {
        secMem[key]?.let { if (it.isNotBlank()) return it }
        val prefs = secPrefs ?: return ""
        val stored = prefs.getString("sec_$key", null) ?: return ""
        val sk = getOrCreateKey() ?: return ""
        if (stored.startsWith("v1:")) {
            val plain = ByokVaultCrypto.decrypt(sk, stored).orEmpty()
            if (plain.isNotBlank()) secMem[key] = plain
            return plain
        }
        var definitiveCorruption = false
        val migrated = try {
            val packed = Base64.getDecoder().decode(stored)
            if (packed.size < 29) {
                definitiveCorruption = true
                ""
            } else {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, sk, GCMParameterSpec(128, packed, 0, 12))
                String(cipher.doFinal(packed, 12, packed.size - 12), Charsets.UTF_8)
            }
        } catch (e: javax.crypto.AEADBadTagException) {
            definitiveCorruption = true
            ""
        } catch (e: IllegalArgumentException) {
            definitiveCorruption = true
            ""
        } catch (e: Throwable) {
            DraLog.w("OfficialBackends", "Transient error decrypting legacy secret '$key'; preserving entry", e)
            ""
        }
        if (migrated.isNotBlank()) {
            secMem[key] = migrated
            runCatching { prefs.edit().putString("sec_$key", ByokVaultCrypto.encrypt(sk, migrated)).apply() }
            return migrated
        }
        if (definitiveCorruption) {
            prefs.edit().remove("sec_$key").apply()
        }
        return ""
    }

    internal fun updateState(id: OfficialBackendId, transform: (BackendClientState) -> BackendClientState): BackendClientState =
        synchronized(lock) {
            val updated = transform(stateOf(id))
            states[id] = updated
            saveStateLocked()
            updated
        }

    fun snapshotAll(): Map<OfficialBackendId, BackendClientState> = synchronized(lock) { LinkedHashMap(states) }

    fun stateOf(id: OfficialBackendId): BackendClientState = synchronized(lock) {
        states[id] ?: BackendClientState(id = id)
    }

    fun selectBackendModel(id: OfficialBackendId, modelId: String) = synchronized(lock) {
        val cur = stateOf(id)
        if (modelId.isNotBlank()) {
            states[id] = cur.copy(selectedModelId = modelId)
            saveStateLocked()
        }
    }

    fun abortTurn(sessionIdOrCancelKey: String) {
        if (sessionIdOrCancelKey.isBlank()) return
        cancelledKeys.add(sessionIdOrCancelKey)
        for (rk in activeRunTurnKeys.toList()) {
            if (rk == sessionIdOrCancelKey || rk.startsWith("$sessionIdOrCancelKey::")) {
                cancelledKeys.add(rk)
                linux?.cancelTurnProcesses(rk)
            }
        }
        val warmKeys = warmPool.collectActiveCancelKeys(sessionIdOrCancelKey)
        for (wk in warmKeys) {
            cancelledKeys.add(wk)
            linux?.cancelTurnProcesses(wk)
        }
        warmPool.abortIfMatching(sessionIdOrCancelKey)
        linux?.cancelTurnProcesses(sessionIdOrCancelKey)
        PhoneHttp.cancelTag(sessionIdOrCancelKey)
        val matched = activeDirectProcesses.entries.filter { (k, _) ->
            k == sessionIdOrCancelKey || k.startsWith("$sessionIdOrCancelKey::")
        }
        for ((k, proc) in matched) {
            cancelledKeys.add(k)
            activeDirectProcesses.remove(k, proc)
            LinuxContainerArchives.killProcessTree(proc)
        }
    }

    fun reapIdleWarmBackends() {
        warmPool.reapIdleWorkers()
    }

    internal fun clearResolvedBinCache(id: OfficialBackendId? = null) {
        if (id == null) resolvedBinCache.clear() else resolvedBinCache.remove(id)
    }

    internal fun credentialFingerprint(id: OfficialBackendId): String {
        val st = stateOf(id)
        val raw = when (id) {
            OfficialBackendId.CODEX -> "${st.authMode}|${getSecret("openai_api_key")}|${st.accountLabel}"
            OfficialBackendId.DSH -> "${st.authMode}|${getSecret("deepseek_api_key")}|${st.accountLabel}"
            OfficialBackendId.ANTIGRAVITY -> "${st.authMode}|${getSecret("gemini_api_key")}|${st.accountLabel}"
            OfficialBackendId.DRAWORK -> "drawork"
        }
        return runCatching {
            java.security.MessageDigest.getInstance("SHA-256")
                .digest(raw.toByteArray(Charsets.UTF_8))
                .take(6)
                .joinToString("") { "%02x".format(it) }
        }.getOrDefault(st.authMode)
    }

    fun prewarmBackend(
        backendId: OfficialBackendId,
        modelId: String = "",
        effortLevel: String = "",
        accessTier: String = "guarded",
        workspaceId: String = ""
    ) {
        if (backendId == OfficialBackendId.DRAWORK) return
        val sandboxMode = SandboxMode.fromRaw(AccessTier.normalize(accessTier))
        val targetWsId = workspaceId.ifBlank { ws.activeWorkspaceId() }
        runCatching {
            ws.withScope(targetWsId, "") {
                val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
                warmPool.prewarm(backendId, modelId, effortLevel, sandboxMode, wsDir)
            }
        }
    }

    fun isBackendWarmReady(id: OfficialBackendId): Boolean =
        id == OfficialBackendId.DRAWORK || warmPool.isWarmReady(id)

    fun setWarmupStateListener(listener: ((BackendWarmupState) -> Unit)?) {
        warmPool.onWarmupStateChanged = listener
    }

    fun shutdownWarmBackend(id: OfficialBackendId) {
        resolvedBinCache.remove(id)
        warmPool.shutdown(id)
    }

    fun shutdownAllWarmBackends() {
        resolvedBinCache.clear()
        warmPool.shutdownAll()
    }

    fun clearAbort(sessionIdOrCancelKey: String) {
        if (sessionIdOrCancelKey.isBlank()) return
        cancelledKeys.remove(sessionIdOrCancelKey)
        cancelledKeys.removeIf { it.startsWith("$sessionIdOrCancelKey::") }
        linux?.clearCancelledKey(sessionIdOrCancelKey)
    }

    internal fun clearExactAbort(key: String) {
        if (key.isBlank()) return
        cancelledKeys.remove(key)
        linux?.clearExactCancelledKey(key)
    }

    internal fun isKeyCancelled(cancelKey: String): Boolean {
        if (cancelKey.isBlank()) return false
        if (cancelledKeys.contains(cancelKey)) return true
        val prefix = cancelKey.substringBefore("::")
        return prefix.isNotBlank() && cancelledKeys.contains(prefix)
    }

    fun probeEnvironment(): BackendRuntimeProbe {
        val abi = Build.SUPPORTED_ABIS?.firstOrNull().orEmpty().ifBlank { System.getProperty("os.arch") ?: "arm64-v8a" }
        val nodeReady = runtimes?.nodeAvailableShallow() == true
        val shizukuAlive = virtualDisplay?.isShizukuBinderAlive() == true
        val shizukuPerm = virtualDisplay?.hasShizukuPermission() == true
        val wirelessStatus = wirelessAdb?.probeLocalLoopback() ?: WirelessAdbEngine.WirelessAdbStatus()
        val hasShellRunner = (shizukuAlive && shizukuPerm) || wirelessStatus.connected

        val codexBin = detectBackendBinPath(OfficialBackendId.CODEX, CODEX_BIN_REL, "libcodex_cli.so", hasShellRunner)
        val agyBin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", hasShellRunner)
        val dshBin = detectLinuxGuestBin(OfficialBackendId.DSH)
        val dshPkg = dshBin.isNotBlank() || detectDshPackageDir() != null
        val proxy = PhoneHttp.detectedProxyLabel()
        val edition = runCatching { com.dra.app.BuildConfig.EDITION_NAME }.getOrDefault("lite")

        val nativeDir = ctx?.applicationInfo?.nativeLibraryDir.orEmpty()
        synchronized(lock) {
            fun markBin(id: OfficialBackendId, path: String) {
                val cur = stateOf(id)
                if (path.isBlank()) {
                    if (cur.authMode != "desktop_host") {
                        states[id] = cur.copy(installed = false, binOrPkgPath = "", packagedBuiltin = false)
                    }
                    return
                }
                val isBuiltin = (nativeDir.isNotBlank() && path.startsWith(nativeDir)) ||
                    (id == OfficialBackendId.CODEX && linux?.hasPackagedFullCodex() == true) ||
                    (id == OfficialBackendId.ANTIGRAVITY && detectNativeLibFile("libagy_cli.so") != null)
                states[id] = cur.copy(installed = true, binOrPkgPath = path, packagedBuiltin = isBuiltin)
            }
            markBin(OfficialBackendId.CODEX, codexBin)
            markBin(OfficialBackendId.ANTIGRAVITY, agyBin)
            val dsh = stateOf(OfficialBackendId.DSH)
            if (dshPkg) {
                states[OfficialBackendId.DSH] = dsh.copy(
                    installed = true,
                    version = DSH_NPM_VER,
                    binOrPkgPath = dshBin.ifBlank { detectDshPackageDir()?.absolutePath.orEmpty() },
                    packagedBuiltin = linux?.hasBundledAsset(LinuxContainerEngine.ASSET_FULL_DSH) == true
                )
            } else if (dsh.authMode != "desktop_host") {
                states[OfficialBackendId.DSH] = dsh.copy(installed = false, binOrPkgPath = "", packagedBuiltin = false)
            }
            saveStateLocked()
        }

        return BackendRuntimeProbe(
            abi = abi,
            libcType = "Android Bionic (${System.getProperty("os.arch") ?: "aarch64"})",
            targetSdk = ctx?.applicationInfo?.targetSdkVersion ?: 35,
            nodeReady = nodeReady,
            shizukuAlive = shizukuAlive,
            shizukuPerm = shizukuPerm,
            codexBinPath = codexBin,
            dshPkgInstalled = dshPkg,
            proxyLabel = proxy,
            wirelessAdbReady = wirelessStatus.connected,
            agyBinPath = agyBin,
            editionTag = edition
        )
    }

    internal fun isAnyShellRunnerReady(): Boolean {
        if (linux?.isRootfsReady() == true) return true
        val shi = virtualDisplay?.isShizukuBinderAlive() == true && virtualDisplay.hasShizukuPermission()
        if (shi) return true
        return wirelessAdb?.isConnected() == true
    }

    fun linuxLaunchLoginCommand(id: OfficialBackendId): String = OfficialBackendAuth.linuxLaunchLoginCommand(id)
    fun startHeadlessAuth(id: OfficialBackendId): Result<HeadlessAuthSession> = OfficialBackendAuth.startHeadlessAuth(this, id)

    fun submitHeadlessAuthCode(id: OfficialBackendId, codeOrUrl: String): Result<BackendClientState> {
        val clean = codeOrUrl.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("授权码不能为空"))
        val lx = linux ?: return Result.failure(IllegalStateException("Linux runtime unavailable"))
        val slot = lx.getBackgroundSlot(id)
        if (slot != null && slot.sendLine(clean)) {
            val waitUntil = System.currentTimeMillis() + 14_000L
            while (System.currentTimeMillis() < waitUntil) {
                Thread.sleep(600L)
                if (!slot.isAlive) break
            }
            shutdownWarmBackend(id)
            val st = refreshBackendById(id, preferAccount = true)
            return if (st.signedIn) Result.success(st)
            else Result.failure(IllegalStateException("已提交授权码但尚未检测到登录态，请检查网络代理或重试。"))
        }
        return if (id == OfficialBackendId.ANTIGRAVITY) {
            completeAntigravityWebCode(clean)
        } else {
            Result.failure(IllegalStateException("${id.titleEn} 后台登录会话已结束，请重新点击登录。"))
        }
    }

    fun cancelHeadlessAuth(id: OfficialBackendId) {
        linux?.stopBackgroundSlot(id)
        updateState(id) { it.copy(deviceAuthUrl = "", deviceAuthCode = "") }
    }

    fun refreshBackendById(id: OfficialBackendId, preferAccount: Boolean = false): BackendClientState = when (id) {
        OfficialBackendId.CODEX -> refreshCodexAccountAndModels(preferAccount)
        OfficialBackendId.DSH -> refreshDshAccountAndModels(preferAccount)
        OfficialBackendId.ANTIGRAVITY -> refreshAntigravityAccountAndModels(preferAccount)
        OfficialBackendId.DRAWORK -> stateOf(id)
    }

    internal fun detectLinuxGuestBin(id: OfficialBackendId): String {
        val lx = linux ?: return ""
        if (!lx.isRootfsReady()) return ""
        lx.linkPackagedFullBackendsIntoLinux()
        if (id == OfficialBackendId.CODEX) {
            val pkgCodex = File(lx.rootfsDir, "usr/local/lib/codex/bin/codex")
            val hasFullCodex = lx.hasPackagedFullCodex()
            if (hasFullCodex || (pkgCodex.isFile && pkgCodex.length() > 1_000_000L)) {
                return "linux:/usr/local/lib/codex/bin/codex"
            }
        }
        val guestName = when (id) {
            OfficialBackendId.CODEX -> "codex"
            OfficialBackendId.DSH -> "dsh"
            OfficialBackendId.ANTIGRAVITY -> "agy"
            OfficialBackendId.DRAWORK -> return ""
        }
        val f = File(lx.rootfsDir, "usr/local/bin/$guestName")
        if (!f.exists()) return ""
        if (f.isFile && f.length() < 512L) {
            val txt = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
            val soMatch = Regex("""/dra_libs/(lib[a-zA-Z0-9_]+\.so)""").find(txt)?.groupValues?.getOrNull(1)
            if (!soMatch.isNullOrBlank() && detectNativeLibFile(soMatch) == null) {
                runCatching { f.delete() }
                return ""
            }
        }
        return "linux:/usr/local/bin/$guestName"
    }

    private fun detectNativeLibFile(libFileName: String): File? {
        val nDir = ctx?.applicationInfo?.nativeLibraryDir ?: return null
        val f = File(nDir, libFileName)
        return if (f.isFile && f.length() > 1_000_000L) f else null
    }

    internal fun detectBackendBinPath(
        id: OfficialBackendId,
        relBin: String,
        nativeLibName: String,
        checkShell: Boolean = isAnyShellRunnerReady()
    ): String {
        resolvedBinCache[id]?.takeIf { cached ->
            if (cached.isBlank()) false
            else if (cached.startsWith("linux:")) {
                linux?.isRootfsReady() == true && detectLinuxGuestBin(id) == cached
            } else {
                val linuxReady = linux?.isRootfsReady() == true && detectLinuxGuestBin(id).isNotBlank()
                !linuxReady && runCatching { File(cached).isFile }.getOrDefault(false)
            }
        }?.let { return it }
        resolvedBinCache.remove(id)
        detectLinuxGuestBin(id).takeIf { it.isNotBlank() }?.let { resolvedBinCache[id] = it; return it }
        detectNativeLibFile(nativeLibName)?.let { resolvedBinCache[id] = it.absolutePath; return it.absolutePath }
        val candidates = ArrayList<String>()
        candidates += "${PhoneUseUserService.BACKEND_ROOT_DIR}/$relBin"
        if (id == OfficialBackendId.CODEX) {
            candidates += "/data/local/tmp/codex_test"
            candidates += "/data/data/com.termux/files/usr/bin/codex"
        } else if (id == OfficialBackendId.ANTIGRAVITY) {
            candidates += "/data/data/com.termux/files/usr/bin/agy"
        }
        for (p in candidates) {
            if (runCatching { File(p).isFile }.getOrDefault(false)) {
                resolvedBinCache[id] = p
                return p
            }
        }
        if (checkShell) {
            for (p in candidates) {
                val (rc, out) = runCommandAcrossRunners(listOf(p, "--version"), timeoutSec = 10, backendId = id)
                if (rc == 0 && out.isNotBlank()) {
                    resolvedBinCache[id] = p
                    return p
                }
            }
        }
        return ""
    }

    fun detectCodexBinPath(shizukuReady: Boolean = isAnyShellRunnerReady()): String =
        detectBackendBinPath(OfficialBackendId.CODEX, CODEX_BIN_REL, "libcodex_cli.so", shizukuReady)

    internal fun runCommandAcrossRunners(
        cmd: List<String>,
        cwd: String = "",
        hostWorkspaceDir: File? = null,
        env: Map<String, String> = emptyMap(),
        stdinText: String = "",
        timeoutSec: Int = 60,
        backendId: OfficialBackendId? = null,
        cancelKey: String = "",
        onLine: ((String) -> Unit)? = null
    ): Pair<Int, String> {
        if (isKeyCancelled(cancelKey)) return -3 to "[Cancelled]"
        val exe = cmd.firstOrNull().orEmpty()
        val nativeDir = ctx?.applicationInfo?.nativeLibraryDir.orEmpty()
        val isPackagedLib = nativeDir.isNotBlank() && exe.startsWith(nativeDir) && File(exe).isFile

        // 0. Rootless Debian ARM64 PRoot (maps host workspace path args to guest /workspace — F-05)
        val lx = linux
        if (lx != null && lx.isRootfsReady() && (exe.startsWith("linux:") || isPackagedLib)) {
            val guestExe = when {
                exe.startsWith("linux:") -> exe.removePrefix("linux:")
                isPackagedLib -> "/dra_libs/${File(exe).name}"
                else -> exe
            }
            val wsDir = hostWorkspaceDir ?: ws.activeDir()
            val mappedArgs = BackendPathMapper.mapCommandArgsForLinux(cmd.drop(1), wsDir)
            val guestCmd = listOf(guestExe) + mappedArgs
            val script = guestCmd.joinToString(" ") { shellSq(it) }
            val guestCwd = BackendPathMapper.GUEST_WORKSPACE
            val guestEnv = LinkedHashMap<String, String>()
            env.forEach { (k, v) ->
                if (k != "HOME" && k != "CODEX_HOME" && k != "TERM" && k != "PATH" && k != "LD_LIBRARY_PATH") {
                    guestEnv[k] = v
                }
            }
            val resolvedId = backendId ?: when {
                guestExe.contains("codex", true) -> OfficialBackendId.CODEX
                guestExe.contains("dsh", true) -> OfficialBackendId.DSH
                guestExe.contains("agy", true) -> OfficialBackendId.ANTIGRAVITY
                else -> null
            }
            return if (resolvedId != null) {
                val rawCmdLine = cmd.joinToString(" ")
                val isStatusPoll = rawCmdLine.contains("login status", true) ||
                    rawCmdLine.contains("login --status", true) ||
                    rawCmdLine.contains("auth status", true)
                lx.execForBackend(
                    id = resolvedId,
                    bashScript = script,
                    guestWorkDir = guestCwd,
                    hostWorkspaceDir = wsDir,
                    extraEnv = guestEnv,
                    stdinText = stdinText,
                    timeoutSec = timeoutSec,
                    quiet = isStatusPoll,
                    cancelKey = cancelKey,
                    onLine = onLine
                )
            } else {
                lx.execInLinux(
                    bashScript = script,
                    guestWorkDir = guestCwd,
                    hostWorkspaceDir = wsDir,
                    extraEnv = guestEnv,
                    stdinText = stdinText,
                    timeoutSec = timeoutSec,
                    cancelKey = cancelKey,
                    onLine = onLine
                )
            }
        }

        // 1. Direct execution with non-blocking reader thread + polling timeout/cancel watchdog (P1-4)
        if (isPackagedLib) {
            val direct = runCatching {
                val pb = ProcessBuilder(cmd)
                if (cwd.isNotBlank() && File(cwd).isDirectory) pb.directory(File(cwd))
                pb.redirectErrorStream(true)
                val pe = pb.environment()
                env.forEach { (k, v) -> pe[k] = v }
                val proc = pb.start()
                if (cancelKey.isNotBlank()) {
                    activeDirectProcesses[cancelKey] = proc
                    if (isKeyCancelled(cancelKey)) {
                        LinuxContainerArchives.killProcessTree(proc)
                        activeDirectProcesses.remove(cancelKey, proc)
                        return -3 to "[Cancelled]"
                    }
                }
                try {
                    val sb = StringBuilder()
                    val readerThread = Thread {
                        runCatching {
                            proc.inputStream.bufferedReader(Charsets.UTF_8).useLines { seq ->
                                seq.forEach { ln ->
                                    synchronized(sb) { sb.append(ln).append('\n') }
                                    onLine?.invoke(ln)
                                }
                            }
                        }
                    }.apply { isDaemon = true; start() }
                    if (stdinText.isNotEmpty()) {
                        Thread({
                            runCatching {
                                proc.outputStream.use { os ->
                                    os.write(stdinText.toByteArray(Charsets.UTF_8))
                                    os.flush()
                                }
                            }
                        }, "dra-direct-stdin").apply { isDaemon = true; start() }
                    } else {
                        runCatching { proc.outputStream.close() }
                    }
                    val deadlineMs = System.currentTimeMillis() + timeoutSec.toLong().coerceIn(5L, 300L) * 1000L
                    var timedOut = false
                    var cancelled = false
                    while (true) {
                        if (proc.waitFor(150L, TimeUnit.MILLISECONDS)) break
                        if (isKeyCancelled(cancelKey)) {
                            cancelled = true
                            LinuxContainerArchives.killProcessTree(proc)
                            break
                        }
                        if (System.currentTimeMillis() >= deadlineMs) {
                            timedOut = true
                            LinuxContainerArchives.killProcessTree(proc)
                            break
                        }
                    }
                    if (!cancelled && isKeyCancelled(cancelKey)) cancelled = true
                    if (cancelled || timedOut) runCatching { proc.inputStream.close() }
                    readerThread.join(1200)
                    when {
                        cancelled -> -3 to "${synchronized(sb) { sb.toString() }}\n[Cancelled]"
                        timedOut -> -2 to "${synchronized(sb) { sb.toString() }}\n[Timeout after ${timeoutSec}s]"
                        else -> proc.exitValue() to synchronized(sb) { sb.toString() }
                    }
                } finally {
                    if (cancelKey.isNotBlank()) activeDirectProcesses.remove(cancelKey, proc)
                }
            }
            if (direct.isSuccess) return direct.getOrThrow()
            val errMsg = direct.exceptionOrNull()?.message.orEmpty()
            if (!errMsg.contains("Permission denied", true) && !errMsg.contains("error=13", true)) {
                return -1 to errMsg
            }
        }

        // 2. Shizuku Binder shell UID 2000
        if (virtualDisplay != null && virtualDisplay.isShizukuBinderAlive() && virtualDisplay.hasShizukuPermission()) {
            return virtualDisplay.runBackendCommand(cmd, cwd, env, stdinText, timeoutSec, onLine ?: {})
        }

        // 3. Built-in Wireless ADB Loopback
        val wad = wirelessAdb
        if (wad != null && wad.isConnected()) {
            val baseCmd = buildString {
                if (cwd.isNotBlank()) append("cd ").append(shellSq(cwd)).append(" && ")
                env.forEach { (k, v) ->
                    if (k.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                        append(k).append('=').append(shellSq(v)).append(' ')
                    }
                }
                append(cmd.joinToString(" ") { shellSq(it) })
            }
            val shellScript = if (stdinText.isNotBlank()) {
                val b64 = Base64.getEncoder().encodeToString(stdinText.toByteArray(Charsets.UTF_8))
                "printf '%s' '$b64' | base64 -d | ($baseCmd)"
            } else baseCmd
            val (rc, out) = wad.runShell(shellScript, timeoutMs = timeoutSec * 1000)
            if (onLine != null && out.isNotBlank()) out.lines().forEach { onLine(it) }
            return rc to out
        }

        return -1 to "No active native executor (enable Debian PRoot, Full Edition, Wireless ADB, or Shizuku)."
    }

    internal fun stageBinaryAcrossRunners(relBin: String, localBin: File): Pair<Boolean, String> {
        if (virtualDisplay != null && virtualDisplay.isShizukuBinderAlive() && virtualDisplay.hasShizukuPermission()) {
            return virtualDisplay.stageBackendFile(relBin, localBin, executable = true)
        }
        val wad = wirelessAdb
        if (wad != null && wad.isConnected()) {
            val tmpPub = File("/storage/emulated/0/Download/Drawork/.stage_${localBin.name}")
            return runCatching {
                tmpPub.parentFile?.mkdirs()
                localBin.copyTo(tmpPub, overwrite = true)
                val dst = "${PhoneUseUserService.BACKEND_ROOT_DIR}/$relBin"
                val dstDir = File(dst).parentFile?.absolutePath ?: PhoneUseUserService.BACKEND_ROOT_DIR
                val cmd = "mkdir -p ${shellSq(dstDir)} && cp ${shellSq(tmpPub.absolutePath)} ${shellSq(dst)} && chmod 755 ${shellSq(dst)} && rm -f ${shellSq(tmpPub.absolutePath)}"
                val (rc, out) = wad.runShell(cmd, timeoutMs = 20_000)
                if (rc == 0) true to dst else false to "Wireless ADB stage rc=$rc: $out"
            }.getOrElse { e -> false to (e.message ?: "Wireless ADB stage failed") }
        }
        return false to "Wireless ADB / Shizuku required to stage runtime binary."
    }

    private fun shellSq(raw: String): String = "'" + raw.replace("'", "'\"'\"'") + "'"

    private fun isExternalShellRunnerReady(): Boolean {
        val shi = virtualDisplay?.isShizukuBinderAlive() == true && virtualDisplay.hasShizukuPermission()
        if (shi) return true
        return wirelessAdb?.isConnected() == true
    }

    private fun backendHomeDir(rel: String, nativeLibName: String = "libcodex_cli.so"): File {
        val shellBase = File("${PhoneUseUserService.BACKEND_ROOT_DIR}/$rel")
        return if (isExternalShellRunnerReady() && detectNativeLibFile(nativeLibName) == null) {
            shellBase
        } else {
            val localBase = File(ctx?.filesDir ?: ws.baseDir, "official_backends/$rel")
            localBase.mkdirs()
            localBase
        }
    }

    private fun detectDshPackageDir(): File? {
        val root = runtimes?.nodeModulesDir() ?: return null
        val cli = File(root, "@deepseek-ai/dsh/package.json")
        if (cli.isFile) return cli.parentFile
        val minimal = File(root, "@deepseek-ai/dsh-sdk-minimal/package.json")
        if (minimal.isFile) return minimal.parentFile
        return null
    }

    internal fun codexHomeDirPath(): String = backendHomeDir(CODEX_HOME_REL, "libcodex_cli.so").absolutePath

    internal fun ctxRef(): Context? = ctx

    internal fun codexEnv(apiKeyOverride: String = "", includeApiKey: Boolean = true): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        env["HOME"] = codexHomeDirPath()
        env["CODEX_HOME"] = codexHomeDirPath()
        env["TERM"] = "dumb"
        val shouldInclude = includeApiKey && (apiKeyOverride.isNotBlank() || stateOf(OfficialBackendId.CODEX).authMode != "account")
        if (shouldInclude) {
            val key = apiKeyOverride.ifBlank { getSecret("openai_api_key") }
            if (key.isNotBlank()) env["OPENAI_API_KEY"] = key
        }
        env.putAll(PhoneHttp.resolveProxyEnvMap())
        DraworkKernelMcpServer.currentToken().takeIf { it.isNotBlank() }?.let { env["DRAWORK_MCP_TOKEN"] = it }
        return env
    }

    internal fun agyEnv(apiKeyOverride: String = "", includeApiKey: Boolean = true): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        env["HOME"] = backendHomeDir(AGY_HOME_REL, "libagy_cli.so").absolutePath
        env["TERM"] = "dumb"
        val shouldInclude = includeApiKey && (apiKeyOverride.isNotBlank() || stateOf(OfficialBackendId.ANTIGRAVITY).authMode != "account")
        if (shouldInclude) {
            val key = apiKeyOverride.ifBlank { getSecret("gemini_api_key") }
            if (key.isNotBlank()) env["GEMINI_API_KEY"] = key
        }
        env.putAll(PhoneHttp.resolveProxyEnvMap())
        DraworkKernelMcpServer.currentToken().takeIf { it.isNotBlank() }?.let { env["DRAWORK_MCP_TOKEN"] = it }
        return env
    }

    // ── Public Delegation to Installers & Auth ───────────────────────────────
    fun installOfficialCodex(onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }) =
        OfficialBackendInstallers.installOfficialCodex(this, onProgress)
    fun installOfficialDsh(onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }) =
        OfficialBackendInstallers.installOfficialDsh(this, onProgress)
    fun installOfficialAntigravity(onProgress: (stage: String, frac: Float, msg: String) -> Unit = { _, _, _ -> }) =
        OfficialBackendInstallers.installOfficialAntigravity(this, onProgress)

    fun startCodexDeviceLogin() = OfficialBackendAuth.startCodexDeviceLogin(this)
    fun loginCodexWithApiKey(apiKey: String) = OfficialBackendAuth.loginCodexWithApiKey(this, apiKey)
    fun refreshCodexAccountAndModels(preferAccount: Boolean = false) = OfficialBackendAuth.refreshCodexAccountAndModels(this, preferAccount)
    fun connectDshWithApiKey(apiKey: String) = OfficialBackendAuth.connectDshWithApiKey(this, apiKey)
    fun connectDshDesktopHost(hostUrl: String, token: String) = OfficialBackendAuth.connectDshDesktopHost(this, hostUrl, token)
    fun refreshDshAccountAndModels(preferAccount: Boolean = false) = OfficialBackendAuth.refreshDshAccountAndModels(this, preferAccount)
    fun startAntigravityWebLogin() = OfficialBackendAuth.startAntigravityWebLogin(this)
    fun completeAntigravityWebCode(codeOrUrl: String) = OfficialBackendAuth.completeAntigravityWebCode(this, codeOrUrl)
    fun loginAntigravityWithApiKey(apiKey: String) = OfficialBackendAuth.loginAntigravityWithApiKey(this, apiKey)
    fun refreshAntigravityAccountAndModels(preferAccount: Boolean = false) = OfficialBackendAuth.refreshAntigravityAccountAndModels(this, preferAccount)
    fun connectBackendDesktopBridge(id: OfficialBackendId, hostUrl: String, token: String) =
        OfficialBackendAuth.connectBackendDesktopBridge(this, id, hostUrl, token)
    fun signOut(id: OfficialBackendId) = OfficialBackendAuth.signOut(this, id)

    /**
     * In v0.3.4, DSH executes via the genuine official `dsh --profile headless --json` CLI
     * inside PRoot (or Desktop DSH Host), rather than silently bypassing CLI to a bare API call.
     */
    fun isDshOnDeviceApiMode(): Boolean = false

    fun dshEndpointForTurn(modelOverride: String = "", effort: String = ""): LlmEndpointConfig? = null

    // ── Turn Execution (Codex CLI, Real DSH CLI, Antigravity `agy`) ──────────
    fun runTurn(
        backendId: OfficialBackendId,
        modelId: String,
        prompt: String,
        conversationBridge: String,
        accessTier: String,
        sessionId: String,
        turnId: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        workspaceId: String = "",
        effortLevel: String = "",
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null,
        onApprovalRequest: ((PendingApproval) -> ApprovalOutcome)? = null
    ): BackendTurnResult {
        val sandboxMode = SandboxMode.fromRaw(AccessTier.normalize(accessTier))
        val targetWsId = workspaceId.ifBlank { ws.activeWorkspaceId() }
        val cancelKey = "$sessionId::$turnId"
        // Clear any bare sessionId poison from a prior Stop, while preserving prior exact `sessionId::oldTurnId` keys.
        clearExactAbort(sessionId)
        clearAbort(cancelKey)
        activeRunTurnKeys.add(cancelKey)
        SandboxPolicy.audit(
            sessionId = sessionId,
            toolName = "backend:${backendId.wireId}",
            mode = sandboxMode,
            allowed = true,
            target = modelId.ifBlank { stateOf(backendId).selectedModelId },
            reason = "Official backend dispatch (${sandboxMode.wireId}, ws=$targetWsId)"
        )
        // Never let background companion heartbeats hog or queue behind an interactive user chat.
        if (backendId != OfficialBackendId.DRAWORK && cancelKey.startsWith("drule_companion") && warmPool.isBusy(backendId)) {
            return BackendTurnResult(false, "", error = "Backend busy with active chat; skipping background heartbeat.", elapsedMs = 1L)
        }
        // Expose Drawork's native kernel tools to Codex / DSH / Antigravity over loopback MCP
        val draApp = ctx as? com.dra.app.DraApp
        val lxRef = linux
        val baseSid = sessionId.substringBefore(':')
        val isAuthorizedDruleBridge = baseSid == "drule_chat" || baseSid.startsWith("drule_side_") ||
            (draApp?.sessions?.get(baseSid)?.groupState?.druleBridgeAuthorized == true)
        if (draApp != null && lxRef != null && backendId != OfficialBackendId.DRAWORK) {
            DraworkKernelMcpServer.setTurnContext(
                workspaceId = targetWsId,
                sandboxMode = sandboxMode,
                approvalCb = onApprovalRequest,
                sessionId = sessionId,
                druleBridgeAuthorized = isAuthorizedDruleBridge
            )
            DraworkKernelMcpServer.ensureStarted(draApp)?.let { (mcpUrl, mcpTok) ->
                DraworkKernelMcpServer.syncConfigsForBackend(lxRef, backendId, mcpUrl, mcpTok)
                DraworkKernelMcpServer.syncDraworkCtlShim(lxRef, mcpUrl, mcpTok)
            }
        }
        return try {
            ws.withScope(targetWsId, sessionId) {
                when (backendId) {
                    OfficialBackendId.CODEX -> if (stateOf(backendId).authMode == "desktop_host") {
                        runDesktopBridgeTurn(backendId, modelId, prompt, conversationBridge, sandboxMode, turnId, cancelKey, onTextDelta, onStep)
                    } else {
                        runCodexTurn(modelId, effortLevel, prompt, conversationBridge, sandboxMode, sessionId, turnId, cancelKey, onTextDelta, onReasoningDelta, onStep, onAskUserQuestion, onApprovalRequest)
                    }
                    OfficialBackendId.DSH -> if (stateOf(backendId).authMode == "desktop_host") {
                        runDesktopBridgeTurn(backendId, modelId, prompt, conversationBridge, sandboxMode, turnId, cancelKey, onTextDelta, onStep)
                    } else {
                        runDshCliTurn(modelId, effortLevel, prompt, conversationBridge, sandboxMode, sessionId, turnId, cancelKey, onTextDelta, onReasoningDelta, onStep, onAskUserQuestion, onApprovalRequest)
                    }
                    OfficialBackendId.ANTIGRAVITY -> if (stateOf(backendId).authMode == "desktop_host") {
                        runDesktopBridgeTurn(backendId, modelId, prompt, conversationBridge, sandboxMode, turnId, cancelKey, onTextDelta, onStep)
                    } else {
                        runAntigravityTurn(modelId, effortLevel, prompt, conversationBridge, sandboxMode, sessionId, turnId, cancelKey, onTextDelta, onReasoningDelta, onStep, onAskUserQuestion)
                    }
                    OfficialBackendId.DRAWORK -> BackendTurnResult(false, "", error = "Drawork uses the native kernel directly.")
                }
            }
        } finally {
            if (draApp != null && backendId != OfficialBackendId.DRAWORK) {
                DraworkKernelMcpServer.clearTurnContext(sessionId)
            }
            activeRunTurnKeys.remove(cancelKey)
            clearExactAbort(cancelKey)
        }
    }

    private fun snapshotWorkspaceFiles(wsDir: File): Map<String, Pair<Long, String?>> {
        val snap = LinkedHashMap<String, Pair<Long, String?>>()
        val skip = setOf(".git", ".drawork", "node_modules", "__pycache__", "build", "checkpoints")
        var totalBytesRead = 0L
        val maxPreReadBytes = 1_000_000L
        val maxPreReadFiles = 60
        fun walk(dir: File, prefix: String, depth: Int) {
            if (depth > 4) return
            for (f in dir.listFiles() ?: emptyArray()) {
                if (f.name in skip || f.name.startsWith(".")) continue
                val rel = if (prefix.isEmpty()) f.name else "$prefix/${f.name}"
                if (f.isDirectory) walk(f, rel, depth + 1)
                else if (f.isFile && f.length() <= 128_000L && totalBytesRead < maxPreReadBytes && snap.size < maxPreReadFiles) {
                    val txt = runCatching { f.readText(Charsets.UTF_8) }.getOrNull()
                    if (txt != null) totalBytesRead += f.length()
                    snap[rel] = f.lastModified() to txt
                } else if (f.isFile) {
                    snap[rel] = f.lastModified() to null
                }
            }
        }
        walk(wsDir, "", 0)
        return snap
    }

    private fun recordWorkspaceDiffs(wsDir: File, before: Map<String, Pair<Long, String?>>, t0: Long, changedOut: MutableList<String>) {
        val after = snapshotWorkspaceFiles(wsDir)
        for ((rel, pair) in after) {
            val prev = before[rel]
            // Skip checkpointing files that existed before (>128KB / past pre-read cap) with null snapshot
            // so TurnCheckpointStore never mistakes them for newly created files and deletes them on rollback.
            if (prev != null && prev.second == null) {
                ws.publicRelativePathFor(rel)?.let { changedOut += it }
                continue
            }
            if (prev == null || pair.first >= t0 - 1_000L || prev.second != pair.second) {
                ws.recordChange(ws.nodeFor(rel)?.label ?: rel, prev?.second, pair.second)
                ws.publicRelativePathFor(rel)?.let { changedOut += it }
            }
        }
        // P1-20: also detect deletions made by external CLIs
        for ((rel, prev) in before) {
            if (rel !in after) {
                ws.recordChange(ws.nodeFor(rel)?.label ?: rel, prev.second, null)
            }
        }
        changedOut += ws.syncDeliverablesToPublicSince(t0)
    }

    private fun runDesktopBridgeTurn(
        backendId: OfficialBackendId,
        modelId: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        turnId: String,
        cancelKey: String,
        onTextDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val st = stateOf(backendId)
        val base = st.desktopHostUrl
        if (base.isBlank()) return BackendTurnResult(false, "", error = "Desktop software bridge URL not set.")
        val token = if (backendId == OfficialBackendId.DSH) getSecret("dsh_desktop_token") else getSecret("bridge_token_${backendId.wireId}")
        val hdrs = if (token.isNotBlank()) mapOf("Authorization" to "Bearer $token") else emptyMap()
        val effectiveModel = modelId.ifBlank { st.selectedModelId }
        onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "Forwarding to $base", "backend:${backendId.wireId}", false, true, turnId = turnId))
        val body = JsonCodec.write(
            linkedMapOf(
                "backend" to backendId.wireId,
                "model" to effectiveModel,
                "prompt" to (if (bridge.isNotBlank()) "$bridge\n\n$prompt" else prompt),
                "workDir" to ws.activeDir().absolutePath,
                "permissionMode" to sandboxMode.wireId
            )
        )
        val resp = PhoneHttp.call(
            rawUrl = "$base/send",
            method = "POST",
            body = body.toByteArray(Charsets.UTF_8),
            extraHeaders = hdrs,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 240_000,
            cancelTag = cancelKey,
            allowPrivateLan = true
        )
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        if (isKeyCancelled(cancelKey)) {
            onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "Cancelled", "backend:${backendId.wireId}", true, false, turnId = turnId))
            return BackendTurnResult(false, "", error = "Cancelled", elapsedMs = elapsed, cancelled = true)
        }
        if (!resp.ok) {
            onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "HTTP ${resp.code} ${resp.err}", "backend:${backendId.wireId}", true, false, turnId = turnId))
            return BackendTurnResult(false, "", error = "PC Bridge error: HTTP ${resp.code} ${resp.err}", elapsedMs = elapsed)
        }
        val parsed = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
        val payloadErr = extractBridgePayloadError(parsed)
        if (payloadErr != null) {
            onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", payloadErr.take(96), "backend:${backendId.wireId}", true, false, turnId = turnId))
            return BackendTurnResult(false, "", error = "PC Bridge error: $payloadErr", elapsedMs = elapsed)
        }
        val reply = HarnessCore.mapStr(parsed, "reply").ifBlank { HarnessCore.mapStr(parsed, "text").ifBlank { resp.text } }
        onTextDelta(reply)
        onStep(ProcessStep("bridge_${backendId.wireId}_$turnId", "${backendId.titleEn} Bridge", "Done (${elapsed}ms)", "backend:${backendId.wireId}", true, true, turnId = turnId))
        return BackendTurnResult(true, reply, elapsedMs = elapsed)
    }

    /**
     * Executes official `@deepseek-ai/dsh` CLI (`dsh --profile headless --json -`) inside PRoot
     * with guest `/workspace` mounted to the active session workspace (F-17).
     */
    private fun runDshCliTurn(
        modelId: String,
        effortLevel: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        sessionId: String,
        turnId: String,
        cancelKey: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null,
        onApprovalRequest: ((PendingApproval) -> ApprovalOutcome)? = null
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val st = stateOf(OfficialBackendId.DSH)
        if (!st.signedIn) {
            return BackendTurnResult(false, "", error = "DeepSeek DSH 尚未登录，请前往「设置 → 官方账号与本地运行环境」完成官方登录或填入 API Key。")
        }
        val lx = linux
        val dshBin = detectLinuxGuestBin(OfficialBackendId.DSH)
        if (lx == null || !lx.isRootfsReady() || dshBin.isBlank()) {
            return BackendTurnResult(
                false,
                "",
                error = "官方 DeepSeek DSH CLI 未安装在 Debian PRoot 中。请前往「设置 → 官方账号与本地运行环境」完成安装，或切换至「API Key」使用自有密钥。"
            )
        }
        lx.ensureDshHeadlessAuthPatch()

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val beforeSnap = snapshotWorkspaceFiles(wsDir)
        // Fast path: persistent warm `dsh --profile sdk` JSON-RPC runtime (~1.05s vs ~19s cold start).
        // When another interactive turn holds the single warm lock (and tier isn't WORKSPACE_WRITE), spawn parallel one-shot instead of queueing.
        val warmRes = if (warmPool.isBusy(OfficialBackendId.DSH) && sandboxMode != SandboxMode.WORKSPACE_WRITE) null else warmPool.tryRunDshTurn(
            modelId = modelId,
            effortLevel = effortLevel,
            prompt = prompt,
            bridge = bridge,
            sandboxMode = sandboxMode,
            sessionId = sessionId,
            turnId = turnId,
            cancelKey = cancelKey,
            wsDir = wsDir,
            onTextDelta = onTextDelta,
            onReasoningDelta = onReasoningDelta,
            onStep = onStep,
            onAskUserQuestion = onAskUserQuestion,
            onApprovalRequest = onApprovalRequest
        )
        if (warmRes != null) {
            val changedPublic = ArrayList<String>()
            if (!warmRes.cancelled) recordWorkspaceDiffs(wsDir, beforeSnap, t0, changedPublic)
            return warmRes.copy(changedPublicPaths = changedPublic.distinct())
        }
        // Fail-closed: never silently escalate WORKSPACE_WRITE to headless `danger-full-access` + `never` approval!
        if (sandboxMode == SandboxMode.WORKSPACE_WRITE) {
            return BackendTurnResult(
                false,
                "",
                error = "DSH 常驻审批引擎当前不可用；为保护「工作区内可修改」权限边界，未自动降级为完全访问。请重试或切换为完全访问。",
                elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            )
        }
        val effectiveModel = modelId.ifBlank { st.selectedModelId }.ifBlank { "deepseek-flash" }
        val dshEffort = OfficialBackendWarmPool.resolveSupportedEffort(
            st, effectiveModel, effortLevel, OfficialBackendWarmPool::normalizeEffortForDsh
        )

        // Resolve provider route: DeepSeek Account (`deepseek-account`) vs API Key (`deepseek-official`).
        val apiKey = getSecret("deepseek_api_key")
        val hasAccountToken = OfficialBackendAuth.extractDshAccountTokenFromIsolatedHome(this).isNotBlank()
        val dshProvider = when {
            st.authMode == "api_key" && apiKey.isNotBlank() -> "deepseek-official"
            hasAccountToken || st.authMode == "account" -> "deepseek-account"
            apiKey.isNotBlank() -> "deepseek-official"
            else -> "deepseek-account"
        }

        // Write per-turn overlay patch so `dsh --profile headless` routes to the active provider, model & reasoning effort.
        val safeTurnName = turnId.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(48).ifBlank { "turn" }
        val hostTmpDir = File(lx.rootfsDir, "var/drawork/backends/dsh/tmp").apply { mkdirs() }
        val hostPatchFile = File(hostTmpDir, "dra_turn_$safeTurnName.yml")
        val guestPatchPath = "${lx.guestBackendRoot(OfficialBackendId.DSH)}/tmp/dra_turn_$safeTurnName.yml"
        val safeModelYaml = effectiveModel.replace("\"", "").replace("\n", "").replace("\r", "")
        val effortYamlLine = if (dshEffort.isNotBlank()) "    reasoningEffort: \"$dshEffort\"\n" else ""
        runCatching {
            hostPatchFile.writeText(
                "- id: agent-default-model\n  config:\n    provider: $dshProvider\n    model: \"$safeModelYaml\"\n$effortYamlLine",
                Charsets.UTF_8
            )
        }

        // Inside Android PRoot, Linux bubblewrap/Landlock user namespaces are unavailable, while
        // PRoot itself confines the mounted directory to `$wsDir:/workspace` (host /Download unbound).
        // Use `danger-full-access` for workspace-write/full-access inside PRoot so DSH's bash/fs tools
        // work cleanly inside `/workspace` instead of being refused by missing bubblewrap/Landlock.
        val permMode = when (sandboxMode) {
            SandboxMode.READ_ONLY -> "read-only"
            SandboxMode.WORKSPACE_WRITE, SandboxMode.FULL_ACCESS -> "danger-full-access"
        }
        val cmd = ArrayList<String>().apply {
            add(dshBin)
            add("--profile")
            add("headless")
            if (hostPatchFile.isFile) {
                add("--patch")
                add(guestPatchPath)
            }
            add("--json")
            add("--permission-mode")
            add(permMode)
            add("--approval-policy")
            add("never")
            add("-")
        }
        val fullPrompt = buildString {
            if (bridge.isNotBlank()) append(bridge).append("\n\n")
            append("[Drawork Workspace: /workspace | Model: ").append(effectiveModel).append(" | Mode: ").append(permMode).append("]\n")
            append(prompt)
        }
        val extraEnv = LinkedHashMap<String, String>()
        if (dshProvider == "deepseek-official" && apiKey.isNotBlank()) {
            extraEnv["DEEPSEEK_API_KEY"] = apiKey
        }
        if (effectiveModel.isNotBlank()) extraEnv["DSH_MODEL"] = effectiveModel
        DraworkKernelMcpServer.currentToken().takeIf { it.isNotBlank() }?.let { extraEnv["DRAWORK_MCP_TOKEN"] = it }

        onStep(ProcessStep("dsh_cli_$turnId", "DeepSeek DSH CLI ($effectiveModel)", "dsh --profile headless --json ($dshProvider)", "backend:dsh", false, true, turnId = turnId))

        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        val sidBox = AtomicStringBox()
        val errBox = AtomicStringBox()
        val usageAcc = OfficialBackendModels.UsageAccumulator().apply { markTurnStart(t0) }
        var prevReasonLen = 0
        val emittedSteps = HashMap<String, ProcessStep>()

        val parseLock = Any()
        val (rc, rawOut) = try {
            runCommandAcrossRunners(
                cmd = cmd,
                cwd = wsDir.absolutePath,
                hostWorkspaceDir = wsDir,
                env = extraEnv,
                stdinText = fullPrompt,
                timeoutSec = 240,
                backendId = OfficialBackendId.DSH,
                cancelKey = cancelKey,
                onLine = { ln ->
                    val (chunk, pendingSteps, reasonInc) = synchronized(parseLock) {
                        val c = parseDshJsonlStreamLine(ln, textSb, reasonSb, steps, turnId, sidBox, errBox, usageAcc)
                        val changed = ArrayList<ProcessStep>()
                        for (stItem in steps) {
                            if (emittedSteps[stItem.id] != stItem) {
                                emittedSteps[stItem.id] = stItem
                                changed += stItem
                            }
                        }
                        var rDelta: String? = null
                        val nextRLen = emitReasoningIncrement(reasonSb, prevReasonLen) { rDelta = it }
                        if (nextRLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                        prevReasonLen = nextRLen
                        if (!c.isNullOrEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                        Triple(c, changed, rDelta)
                    }
                    pendingSteps.forEach(onStep)
                    if (chunk != null) onTextDelta(chunk)
                    if (reasonInc != null) onReasoningDelta(reasonInc)
                }
            )
        } finally {
            runCatching { hostPatchFile.delete() }
        }

        val changedPublic = ArrayList<String>()
        if (rc != -3) {
            recordWorkspaceDiffs(wsDir, beforeSnap, t0, changedPublic)
        }
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        val (parsedSnap, reasonSnap, stepsSnap, usageSnap) = synchronized(parseLock) {
            listOf(textSb.toString(), reasonSb.toString(), steps.toList(), usageAcc.toLlmUsage(elapsed))
        }
        onStep(
            ProcessStep(
                id = "dsh_cli_$turnId",
                title = "DeepSeek DSH CLI ($effectiveModel)",
                detail = if (rc == 0 && errBox.value.isBlank()) "Completed (${elapsed}ms)" else if (rc == -3) "Cancelled" else "Exit $rc",
                toolName = "backend:dsh",
                done = true,
                ok = rc == 0 && errBox.value.isBlank(),
                turnId = turnId
            )
        )
        @Suppress("UNCHECKED_CAST")
        return finalizeCliTurnResult(
            backendLabel = "DeepSeek DSH CLI",
            rc = rc,
            parsedText = parsedSnap as String,
            rawOut = rawOut,
            reasoning = reasonSnap as String,
            steps = stepsSnap as List<ProcessStep>,
            changedPublic = changedPublic.distinct(),
            elapsedMs = elapsed,
            sessionIdHint = sidBox.value,
            explicitError = errBox.value,
            usage = usageSnap as LlmUsage
        )
    }

    private fun runAntigravityTurn(
        modelId: String,
        effortLevel: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        sessionId: String,
        turnId: String,
        cancelKey: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val bin = detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, AGY_BIN_REL, "libagy_cli.so", true)
        if (bin.isBlank()) return BackendTurnResult(false, "", error = "Antigravity CLI is not installed.")
        val st = stateOf(OfficialBackendId.ANTIGRAVITY)
        if (!st.signedIn) return BackendTurnResult(false, "", error = "Sign in to Antigravity with Google or Gemini API Key first.")

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val beforeSnap = snapshotWorkspaceFiles(wsDir)
        // Fast path: persistent warm `agy --input-format stream-json` process (eliminates 4–6s Go Language Server boot).
        // When another interactive turn holds the single warm worker (e.g. Main Drule + Side Chat sent together), spawn parallel one-shot instead of queueing.
        val warmRes = if (warmPool.isBusy(OfficialBackendId.ANTIGRAVITY)) null else warmPool.tryRunAgyTurn(
            modelId = modelId,
            effortLevel = effortLevel,
            prompt = prompt,
            bridge = bridge,
            sandboxMode = sandboxMode,
            sessionId = sessionId,
            turnId = turnId,
            cancelKey = cancelKey,
            wsDir = wsDir,
            onTextDelta = onTextDelta,
            onReasoningDelta = onReasoningDelta,
            onStep = onStep,
            onAskUserQuestion = onAskUserQuestion
        )
        if (warmRes != null) {
            val changedPublic = ArrayList<String>()
            if (!warmRes.cancelled) recordWorkspaceDiffs(wsDir, beforeSnap, t0, changedPublic)
            return warmRes.copy(changedPublicPaths = changedPublic.distinct())
        }
        val runsInLinux = linux?.isRootfsReady() == true && (bin.startsWith("linux:") || bin.endsWith(".so"))
        val visibleWsPath = if (runsInLinux) BackendPathMapper.GUEST_WORKSPACE else wsDir.absolutePath

        val (effectiveModel, resolvedEffort) = OfficialBackendModels.resolveEffectiveModelAndEffort(st, modelId, effortLevel)
        val agyEffort = if (resolvedEffort.isNotBlank()) OfficialBackendWarmPool.normalizeEffortForAgy(resolvedEffort) else ""
        fun buildAgyCmd(includeEffort: Boolean): List<String> = ArrayList<String>().apply {
            add(bin)
            add("-p")
            add("-")
            add("--output-format")
            add("stream-json")
            add("--disable-slash-commands")
            add("--add-dir")
            add(visibleWsPath)
            if (effectiveModel.isNotBlank()) {
                add("--model")
                add(effectiveModel)
            }
            if (includeEffort && agyEffort.isNotBlank()) {
                add("--effort")
                add(agyEffort)
            }
            // On Android (PRoot, direct native binary, Shizuku, or Wireless ADB), unprivileged Linux user namespaces
            // are unavailable (`EPERM`), so `--mode auto` and `--sandbox` always fail namespace creation and emit
            // fallback warnings. In PRoot, the mounted directory is confined to `$wsDir:/workspace`, so both
            // WORKSPACE_WRITE (Guarded) and FULL_ACCESS need `--dangerously-skip-permissions` to avoid hanging on
            // non-interactive shell command approvals.
            when (sandboxMode) {
                SandboxMode.READ_ONLY -> { add("--mode"); add("plan") }
                SandboxMode.WORKSPACE_WRITE -> {
                    add("--mode"); add("accept-edits")
                    if (runsInLinux) add("--dangerously-skip-permissions")
                }
                SandboxMode.FULL_ACCESS -> {
                    add("--mode"); add("accept-edits")
                    add("--dangerously-skip-permissions")
                }
            }
        }
        val cmd = buildAgyCmd(includeEffort = true)
        val fullPrompt = buildString {
            if (bridge.isNotBlank()) append(bridge).append("\n\n")
            append("[Drawork Workspace: ").append(visibleWsPath).append("]\n").append(prompt)
        }
        onStep(ProcessStep("agy_boot_$turnId", "Antigravity (${effectiveModel.ifBlank { "auto" }})", "agy -p --output-format stream-json", "backend:agy", false, true, turnId = turnId))

        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        val sidBox = AtomicStringBox()
        val errBox = AtomicStringBox()
        val usageAcc = OfficialBackendModels.UsageAccumulator().apply { markTurnStart(t0) }
        val agyState = OfficialBackendModels.AgyStreamState()
        var prevReasonLen = 0
        val emittedSteps = HashMap<String, ProcessStep>()
        val parseLock = Any()
        var diagEventsLogged = 0
        var (rc, rawOut) = runCommandAcrossRunners(
            cmd = cmd,
            cwd = wsDir.absolutePath,
            hostWorkspaceDir = wsDir,
            env = agyEnv(),
            stdinText = fullPrompt,
            timeoutSec = 240,
            backendId = OfficialBackendId.ANTIGRAVITY,
            cancelKey = cancelKey,
            onLine = { ln ->
                val (chunk, pendingSteps, reasonInc) = synchronized(parseLock) {
                    val c = parseUnifiedStreamJsonLine(
                        ln, textSb, reasonSb, steps, turnId, "agy", sidBox, errBox, usageAcc, agyState
                    )
                    if (diagEventsLogged < 16 && ln.trim().startsWith("{")) {
                        diagEventsLogged++
                        val doc = JsonCodec.parseOrNull(ln.trim()) as? Map<*, *>
                        val ev = HarnessCore.mapStr(doc, "event").ifBlank { HarnessCore.mapStr(doc, "type") }.lowercase()
                        val keyList = doc?.keys?.joinToString(",")?.take(80).orEmpty()
                        val suKeys = (doc?.get("step_update") as? Map<*, *>)?.keys?.joinToString(",")?.take(80).orEmpty()
                        val dtMs = System.currentTimeMillis() - t0
                        val cLen = c?.length ?: 0
                        val msg = "warm=false ev=$ev dt=${dtMs}ms cLen=$cLen keys=[$keyList]" + if (suKeys.isNotBlank()) " su=[$suKeys]" else ""
                        runCatching { android.util.Log.i("AgyStream", msg) }
                        linux?.appendBackendLog(OfficialBackendId.ANTIGRAVITY, "[AgyStream] $msg")
                    }
                    val changed = ArrayList<ProcessStep>()
                    for (stItem in steps) {
                        if (emittedSteps[stItem.id] != stItem) {
                            emittedSteps[stItem.id] = stItem
                            changed += stItem
                        }
                    }
                    var rDelta: String? = null
                    val nextRLen = emitReasoningIncrement(reasonSb, prevReasonLen) { rDelta = it }
                    if (nextRLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                    prevReasonLen = nextRLen
                    if (!c.isNullOrEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                    Triple(c, changed, rDelta)
                }
                pendingSteps.forEach(onStep)
                if (chunk != null) onTextDelta(chunk)
                if (reasonInc != null) onReasoningDelta(reasonInc)
            }
        )
        if (
            rc != 0 &&
            rc != -3 &&
            agyEffort.isNotBlank() &&
            textSb.isEmpty() &&
            (rawOut.contains("unknown flag", true) || rawOut.contains("invalid flag", true)) &&
            rawOut.contains("effort", true)
        ) {
            synchronized(parseLock) {
                errBox.value = ""
                textSb.setLength(0)
                reasonSb.setLength(0)
                steps.clear()
                emittedSteps.clear()
                prevReasonLen = 0
                agyState.resetForRetry()
            }
            val retryPair = runCommandAcrossRunners(
                cmd = buildAgyCmd(includeEffort = false),
                cwd = wsDir.absolutePath,
                hostWorkspaceDir = wsDir,
                env = agyEnv(),
                stdinText = fullPrompt,
                timeoutSec = 240,
                backendId = OfficialBackendId.ANTIGRAVITY,
                cancelKey = cancelKey,
                onLine = { ln ->
                    val (chunk, pendingSteps, reasonInc) = synchronized(parseLock) {
                        val c = parseUnifiedStreamJsonLine(
                            ln, textSb, reasonSb, steps, turnId, "agy", sidBox, errBox, usageAcc, agyState
                        )
                        val changed = ArrayList<ProcessStep>()
                        for (stItem in steps) {
                            if (emittedSteps[stItem.id] != stItem) {
                                emittedSteps[stItem.id] = stItem
                                changed += stItem
                            }
                        }
                        var rDelta: String? = null
                        val nextRLen = emitReasoningIncrement(reasonSb, prevReasonLen) { rDelta = it }
                        if (nextRLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                        prevReasonLen = nextRLen
                        if (!c.isNullOrEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                        Triple(c, changed, rDelta)
                    }
                    pendingSteps.forEach(onStep)
                    if (chunk != null) onTextDelta(chunk)
                    if (reasonInc != null) onReasoningDelta(reasonInc)
                }
            )
            rc = retryPair.first
            rawOut = retryPair.second
        }
        val changedPublic = ArrayList<String>()
        if (rc != -3) recordWorkspaceDiffs(wsDir, beforeSnap, t0, changedPublic)

        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        val (parsedSnap, reasonSnap, stepsSnap, usageSnap) = synchronized(parseLock) {
            listOf(textSb.toString(), reasonSb.toString(), steps.toList(), usageAcc.toLlmUsage(elapsed))
        }
        val agyOk = errBox.value.isBlank() && (rc == 0 || (agyState.completedCleanly && (parsedSnap as String).isNotBlank() && rc != -3 && rc != -2))
        onStep(ProcessStep("agy_boot_$turnId", "Antigravity (${effectiveModel.ifBlank { "auto" }})", if (agyOk) "Completed (${elapsed}ms)" else if (rc == -3) "Cancelled" else "Exit $rc", "backend:agy", true, agyOk, turnId = turnId))
        @Suppress("UNCHECKED_CAST")
        return finalizeCliTurnResult(
            backendLabel = "Antigravity",
            rc = rc,
            parsedText = parsedSnap as String,
            rawOut = rawOut,
            reasoning = reasonSnap as String,
            steps = stepsSnap as List<ProcessStep>,
            changedPublic = changedPublic.distinct(),
            elapsedMs = elapsed,
            sessionIdHint = sidBox.value,
            explicitError = errBox.value,
            usage = usageSnap as LlmUsage,
            protocolCompletedCleanly = agyState.completedCleanly
        )
    }

    private fun runCodexTurn(
        modelId: String,
        effortLevel: String,
        prompt: String,
        bridge: String,
        sandboxMode: SandboxMode,
        sessionId: String,
        turnId: String,
        cancelKey: String,
        onTextDelta: (String) -> Unit,
        onReasoningDelta: (String) -> Unit,
        onStep: (ProcessStep) -> Unit,
        onAskUserQuestion: ((UserQuestionRequest) -> UserQuestionResponse)? = null,
        onApprovalRequest: ((PendingApproval) -> ApprovalOutcome)? = null
    ): BackendTurnResult {
        val t0 = System.currentTimeMillis()
        val bin = detectCodexBinPath(true)
        if (bin.isBlank()) {
            return BackendTurnResult(false, "", error = "Official Codex CLI not installed. Open Settings → Official Accounts & Runtime to install Codex.")
        }
        val st = stateOf(OfficialBackendId.CODEX)
        if (!st.signedIn) {
            return BackendTurnResult(false, "", error = "Codex is not signed in. Sign in with your OpenAI account or API key first.")
        }

        val wsDir = ws.activeDir().apply { if (!isDirectory) mkdirs() }
        val beforeSnap = snapshotWorkspaceFiles(wsDir)
        // Fast path: persistent warm `codex app-server` JSON-RPC with live token-by-token `item/agentMessage/delta` streaming.
        // When another interactive turn holds the single warm lock (and tier isn't WORKSPACE_WRITE), spawn parallel one-shot instead of queueing.
        val warmRes = if (warmPool.isBusy(OfficialBackendId.CODEX) && sandboxMode != SandboxMode.WORKSPACE_WRITE) null else warmPool.tryRunCodexTurn(
            modelId = modelId,
            effortLevel = effortLevel,
            prompt = prompt,
            bridge = bridge,
            sandboxMode = sandboxMode,
            sessionId = sessionId,
            turnId = turnId,
            cancelKey = cancelKey,
            wsDir = wsDir,
            onTextDelta = onTextDelta,
            onReasoningDelta = onReasoningDelta,
            onStep = onStep,
            onAskUserQuestion = onAskUserQuestion,
            onApprovalRequest = onApprovalRequest
        )
        if (warmRes != null) {
            val changedPublic = ArrayList<String>()
            if (!warmRes.cancelled) recordWorkspaceDiffs(wsDir, beforeSnap, t0, changedPublic)
            return warmRes.copy(changedPublicPaths = changedPublic.distinct())
        }
        if (sandboxMode == SandboxMode.WORKSPACE_WRITE && linux?.isRootfsReady() == true) {
            return BackendTurnResult(
                false,
                "",
                error = "Codex 常驻审批引擎当前不可用；为保护「工作区内可修改」权限边界，未自动降级为 danger-full-access。请重试或切换为完全访问。",
                elapsedMs = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
            )
        }
        val runsInLinux = linux?.isRootfsReady() == true && (bin.startsWith("linux:") || bin.endsWith(".so"))
        val visibleWsPath = if (runsInLinux) BackendPathMapper.GUEST_WORKSPACE else wsDir.absolutePath

        // Inside Android PRoot, Landlock/bwrap user namespaces are unavailable (both `read-only` and
        // `workspace-write` invoke bundled bubblewrap and fail with socket mount isolation errors).
        // Always pass `danger-full-access` inside PRoot (which confines mounts to `/workspace`), and
        // enforce READ_ONLY via approval policy + explicit workspace constraint.
        val sandboxFlag = when {
            runsInLinux || sandboxMode == SandboxMode.FULL_ACCESS -> "danger-full-access"
            sandboxMode == SandboxMode.READ_ONLY -> "read-only"
            else -> "workspace-write"
        }
        val effectiveModel = modelId.ifBlank { st.selectedModelId }
        val codexEffort = OfficialBackendWarmPool.resolveSupportedEffort(
            st, effectiveModel, effortLevel, OfficialBackendWarmPool::normalizeEffortForCodex
        )
        val cmd = ArrayList<String>().apply {
            add(bin)
            add("exec")
            add("--json")
            add("--skip-git-repo-check")
            add("-C")
            add(visibleWsPath)
            add("-s")
            add(sandboxFlag)
            if (runsInLinux && sandboxMode == SandboxMode.READ_ONLY) {
                add("-c")
                add("approval_policy=\"untrusted\"")
            }
            if (codexEffort.isNotBlank()) {
                add("-c")
                add("model_reasoning_effort=\"$codexEffort\"")
            }
            if (effectiveModel.isNotBlank()) {
                add("-m")
                add(effectiveModel)
            }
            add("-")
        }
        val fullPrompt = buildString {
            if (bridge.isNotBlank()) append(bridge).append("\n\n")
            if (sandboxMode == SandboxMode.READ_ONLY) {
                append("[Drawork READ-ONLY mode: do NOT modify files or execute mutating commands.]\n")
            }
            append("[Drawork Workspace: ").append(visibleWsPath).append(" | Sandbox: ").append(sandboxFlag).append("]\n")
            append(prompt)
        }
        onStep(ProcessStep("codex_boot_$turnId", "Codex CLI (${effectiveModel.ifBlank { "default" }})", "codex exec --json -s $sandboxFlag", "backend:codex", false, true, turnId = turnId))

        val textSb = StringBuilder()
        val reasonSb = StringBuilder()
        val steps = ArrayList<ProcessStep>()
        val sidBox = AtomicStringBox()
        val errBox = AtomicStringBox()
        val usageAcc = OfficialBackendModels.UsageAccumulator().apply { markTurnStart(t0) }
        val completedBox = AtomicBooleanBox()
        var prevReasonLen = 0
        val emittedSteps = HashMap<String, ProcessStep>()

        val parseLock = Any()
        val (rc, rawOut) = runCommandAcrossRunners(
            cmd = cmd,
            cwd = wsDir.absolutePath,
            hostWorkspaceDir = wsDir,
            env = codexEnv(),
            stdinText = fullPrompt,
            timeoutSec = 240,
            backendId = OfficialBackendId.CODEX,
            cancelKey = cancelKey,
            onLine = { ln ->
                val (chunk, pendingSteps, reasonInc) = synchronized(parseLock) {
                    val c = parseCodexJsonlStreamLine(ln, textSb, reasonSb, steps, turnId, sidBox, errBox, usageAcc, completedBox)
                    val changed = ArrayList<ProcessStep>()
                    for (stItem in steps) {
                        if (emittedSteps[stItem.id] != stItem) {
                            emittedSteps[stItem.id] = stItem
                            changed += stItem
                        }
                    }
                    var rDelta: String? = null
                    val nextRLen = emitReasoningIncrement(reasonSb, prevReasonLen) { rDelta = it }
                    if (nextRLen > prevReasonLen) usageAcc.markFirstVisible(isReasoning = true)
                    prevReasonLen = nextRLen
                    if (!c.isNullOrEmpty()) usageAcc.markFirstVisible(isReasoning = false)
                    Triple(c, changed, rDelta)
                }
                pendingSteps.forEach(onStep)
                if (chunk != null) onTextDelta(chunk)
                if (reasonInc != null) onReasoningDelta(reasonInc)
            }
        )

        val changedPublic = ArrayList<String>()
        if (rc != -3) recordWorkspaceDiffs(wsDir, beforeSnap, t0, changedPublic)

        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)
        val (parsedSnap, reasonSnap, stepsSnap, usageSnap) = synchronized(parseLock) {
            listOf(textSb.toString(), reasonSb.toString(), steps.toList(), usageAcc.toLlmUsage(elapsed))
        }
        val codexOk = errBox.value.isBlank() && (rc == 0 || (completedBox.value && (parsedSnap as String).isNotBlank() && rc != -3 && rc != -2))
        onStep(
            ProcessStep(
                id = "codex_boot_$turnId",
                title = "Codex CLI (${effectiveModel.ifBlank { "default" }})",
                detail = if (codexOk) "Completed in ${elapsed}ms" else if (rc == -3) "Cancelled" else "Exit $rc",
                toolName = "backend:codex",
                done = true,
                ok = codexOk,
                turnId = turnId
            )
        )
        @Suppress("UNCHECKED_CAST")
        return finalizeCliTurnResult(
            backendLabel = "Codex",
            rc = rc,
            parsedText = parsedSnap as String,
            rawOut = rawOut,
            reasoning = reasonSnap as String,
            steps = stepsSnap as List<ProcessStep>,
            changedPublic = changedPublic.distinct(),
            elapsedMs = elapsed,
            sessionIdHint = sidBox.value,
            explicitError = errBox.value,
            usage = usageSnap as LlmUsage,
            protocolCompletedCleanly = completedBox.value
        )
    }

    internal fun maskKey(key: String): String {
        val t = key.trim()
        return if (t.length <= 6) "••••" else "••••${t.takeLast(4)}"
    }

    private fun loadStateLocked() {
        val raw = HarnessCore.readTextWithBackup(stateFile)
        if (raw.isBlank()) return
        val m = JsonCodec.parseMap(raw).ifEmpty {
            val bak = File(stateFile.parentFile ?: File("."), "${stateFile.name}.bak")
            val bakRaw = runCatching { if (bak.isFile) bak.readText(Charsets.UTF_8) else "" }.getOrDefault("")
            if (bakRaw.isNotBlank()) JsonCodec.parseMap(bakRaw) else emptyMap()
        }
        if (m.isEmpty()) return
        states.putAll(parseStatesPayload(m))
        val hadLegacyTokenOnDisk = m.values.any { v ->
            val bm = v as? Map<*, *> ?: return@any false
            HarnessCore.mapStr(bm, "deviceAuthUrl").isNotBlank() || HarnessCore.mapStr(bm, "deviceAuthCode").isNotBlank()
        }
        if (hadLegacyTokenOnDisk) saveStateLocked()
    }

    private fun saveStateLocked() {
        runCatching {
            HarnessCore.writeTextAtomic(stateFile, serializeStatesPayload(states))
            runCatching {
                stateFile.setReadable(false, false)
                stateFile.setReadable(true, true)
                stateFile.setWritable(false, false)
                stateFile.setWritable(true, true)
            }
        }
    }
}
