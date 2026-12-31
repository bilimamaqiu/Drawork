package com.dra.app.harness

import java.io.File

/**
 * Headless OAuth, live API key verification (fail-closed), Desktop Bridge connection,
 * account/model synchronization, and credential sign-out for [OfficialBackendEngine].
 */
internal object OfficialBackendAuth {
    private val NEGATIVE_AUTH_RX = Regex(
        """\b(not\s+logged\s+in|not\s+signed\s+in|logged\s+out|signed\s+out|unauthenticated|unauthorized|no\s+credentials|login\s+required|sign\s+in\s+required|token\s+expired|session\s+expired)\b""",
        RegexOption.IGNORE_CASE
    )
    private val CODEX_POSITIVE_AUTH_RX = Regex(
        """\blogged\s+in\b(?:\s+using\s+|\s+as\s+|\s+with\s+|\s*$|[^a-z])""",
        RegexOption.IGNORE_CASE
    )
    private val AGY_POSITIVE_AUTH_RX = Regex(
        """(?:\b(signed\s+in|logged\s+in|authenticated)\b(?:\s+as\s+|\s+with\s+|\s*$|[:\s])|^\s*(?:active\s+account|current\s+account|account|email|user)\s*:\s*\S+|"(?:signedIn|loggedIn|authenticated|signed_in|logged_in)"\s*:\s*true\b)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE)
    )

    internal fun isCodexLoginStatusSignedIn(rc: Int, rawOutput: String): Boolean {
        if (rc != 0) return false
        val clean = OfficialBackendModels.stripAnsi(rawOutput).trim()
        if (clean.isEmpty()) return false
        val lines = clean.lines().map { it.trim() }.filter {
            it.isNotEmpty() && !it.startsWith("WARNING:", true) && !it.startsWith("ERROR:", true)
        }
        val body = lines.joinToString("\n")
        if (body.isEmpty() || NEGATIVE_AUTH_RX.containsMatchIn(body)) return false
        return CODEX_POSITIVE_AUTH_RX.containsMatchIn(body)
    }

    internal fun isAgyLoginStatusSignedIn(rc: Int, rawOutput: String): Boolean {
        if (rc != 0) return false
        val clean = OfficialBackendModels.stripAnsi(rawOutput).trim()
        if (clean.isEmpty()) return false
        val lines = clean.lines().map { it.trim() }.filter {
            it.isNotEmpty() &&
                !it.startsWith("WARNING:", true) &&
                !it.startsWith("ERROR:", true) &&
                !Regex("""^[IWEF]\d{4}\s+\d{2}:\d{2}:\d{2}\.""").containsMatchIn(it)
        }
        val body = lines.joinToString("\n")
        if (body.isEmpty() || NEGATIVE_AUTH_RX.containsMatchIn(body)) return false
        return AGY_POSITIVE_AUTH_RX.containsMatchIn(body)
    }

    fun linuxLaunchLoginCommand(id: OfficialBackendId): String = when (id) {
        OfficialBackendId.CODEX -> "codex login"
        OfficialBackendId.DSH -> "dsh web --host 127.0.0.1 --port ${LinuxContainerEngine.DSH_LOCAL_PORT} --no-open"
        OfficialBackendId.ANTIGRAVITY -> "agy login --no-browser"
        OfficialBackendId.DRAWORK -> "bash"
    }

    fun formatApiKeyVerifyFailure(providerName: String, probe: ModelProbeOutcome): String = when {
        probe.httpCode == 401 || probe.httpCode == 403 ->
            "$providerName API Key 无效或无权限 (HTTP ${probe.httpCode})，请检查 Key 是否填写正确。"
        probe.httpCode == 400 ->
            "$providerName API Key 格式被官方拒绝 (HTTP 400): ${probe.error.take(160)}"
        probe.httpCode > 0 ->
            "$providerName 鉴权校验失败 (HTTP ${probe.httpCode}): ${probe.error.take(160)}"
        else ->
            "无法连接 $providerName 官方接口完成验真，请检查网络或代理设置 (${probe.error.take(160)})。"
    }

    fun startHeadlessAuth(engine: OfficialBackendEngine, id: OfficialBackendId): Result<HeadlessAuthSession> {
        val lx = engine.linuxRef ?: return Result.failure(IllegalStateException("Linux runtime unavailable"))
        if (!lx.isArm64Device()) {
            return Result.failure(IllegalStateException("当前架构不支持 Linux PRoot 官方登录（仅支持 arm64-v8a 真机）。"))
        }
        if (!lx.isRootfsReady()) return Result.failure(IllegalStateException("请先启用内置 Debian Linux 运行环境"))
        lx.linkPackagedFullBackendsIntoLinux()

        if (id == OfficialBackendId.DSH) {
            lx.ensureDshWebEs2024Compat()
            lx.ensureDshHeadlessAuthPatch()
            val existing = lx.getBackgroundSlot(OfficialBackendId.DSH)
            if (existing != null && existing.isAlive && existing.detectedUrl.isNotBlank()) {
                val probe = PhoneHttp.call(
                    rawUrl = "http://127.0.0.1:${LinuxContainerEngine.DSH_LOCAL_PORT}/",
                    maxBytes = 4096L,
                    connectTimeoutMs = 800,
                    readTimeoutMs = 1000,
                    allowLoopbackPort = LinuxContainerEngine.DSH_LOCAL_PORT
                )
                if (probe.code in 200..499 && probe.code != 0) {
                    return Result.success(
                        HeadlessAuthSession(
                            backendId = OfficialBackendId.DSH,
                            authUrl = existing.detectedUrl,
                            preferMiniBrowser = true,
                            acceptsPasteCode = false,
                            statusText = "官方 DeepSeek DSH 本地服务已就绪，请在小窗或浏览器中登录账号"
                        )
                    )
                }
            }
        }

        val cmd = linuxLaunchLoginCommand(id)
        val preferMini = (id == OfficialBackendId.DSH)
        val acceptsCode = (id == OfficialBackendId.ANTIGRAVITY)
        val port = when (id) {
            OfficialBackendId.DSH -> LinuxContainerEngine.DSH_LOCAL_PORT
            OfficialBackendId.CODEX -> 1455
            else -> 0
        }
        val kind = if (id == OfficialBackendId.DSH) "daemon" else "auth"

        val outBuf = StringBuilder()
        val foundLatch = java.util.concurrent.CountDownLatch(1)
        val urlBox = OfficialBackendEngine.AtomicStringBox()
        val codeBox = OfficialBackendEngine.AtomicStringBox()
        val alreadyBox = java.util.concurrent.atomic.AtomicBoolean(false)

        val extraEnv = when (id) {
            OfficialBackendId.CODEX -> engine.codexEnv(includeApiKey = false)
            OfficialBackendId.ANTIGRAVITY -> engine.agyEnv(includeApiKey = false)
            else -> emptyMap()
        }.filterKeys { it != "HOME" && it != "CODEX_HOME" && it != "TERM" && it != "PATH" }

        val tokenLatch = java.util.concurrent.CountDownLatch(1)
        val started = lx.startIsolatedBackgroundProcess(
            id = id,
            kind = kind,
            bashScript = cmd,
            port = port,
            extraEnv = extraEnv,
            onLine = { line ->
                synchronized(outBuf) { outBuf.append(line).append('\n') }
                val clean = OfficialBackendModels.stripAnsi(line)
                if (clean.contains("Already logged in", true) || clean.contains("already signed in", true)) {
                    alreadyBox.set(true)
                    foundLatch.countDown()
                    tokenLatch.countDown()
                }
                val pickedUrl = LinuxContainerEngine.pickBackendAuthUrl(id, clean)
                if (pickedUrl.isNotBlank()) {
                    val cur = urlBox.value
                    if (cur.isBlank() || (id == OfficialBackendId.DSH && pickedUrl.contains("token=", true) && !cur.contains("token=", true))) {
                        urlBox.value = pickedUrl
                    }
                    if (id == OfficialBackendId.DSH && pickedUrl.contains("token=", true)) {
                        tokenLatch.countDown()
                    }
                }
                val devCode = LinuxContainerEngine.extractDeviceCode(clean)
                if (devCode.isNotBlank() && codeBox.value.isBlank()) {
                    codeBox.value = devCode
                }
                if (urlBox.value.isNotBlank()) foundLatch.countDown()
            },
            onExit = { _ ->
                foundLatch.countDown()
                tokenLatch.countDown()
            }
        )
        if (started.isFailure) return Result.failure(started.exceptionOrNull()!!)

        val waitSec = when (id) {
            OfficialBackendId.DSH -> 55L
            OfficialBackendId.ANTIGRAVITY -> 35L
            else -> 30L
        }
        val deadline = System.currentTimeMillis() + waitSec * 1000L
        while (System.currentTimeMillis() < deadline) {
            if (foundLatch.await(450, java.util.concurrent.TimeUnit.MILLISECONDS)) break
            if (lx.getBackgroundSlot(id) == null) break
        }
        // For DSH, if a bare loopback URL appeared before the `?token=` URL line, wait briefly for `?token=`.
        if (id == OfficialBackendId.DSH && urlBox.value.isNotBlank() && !urlBox.value.contains("token=", true)) {
            tokenLatch.await(2000, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
        if (id == OfficialBackendId.DSH && urlBox.value.isBlank()) {
            val probe = PhoneHttp.call(
                rawUrl = "http://127.0.0.1:${LinuxContainerEngine.DSH_LOCAL_PORT}/",
                maxBytes = 4096L,
                connectTimeoutMs = 800,
                readTimeoutMs = 1000,
                allowLoopbackPort = LinuxContainerEngine.DSH_LOCAL_PORT
            )
            if (probe.code in 200..499 && probe.code != 0) {
                urlBox.value = "http://127.0.0.1:${LinuxContainerEngine.DSH_LOCAL_PORT}"
            }
        }

        if (alreadyBox.get()) {
            engine.shutdownWarmBackend(id)
            engine.refreshBackendById(id, preferAccount = true)
            return Result.success(
                HeadlessAuthSession(
                    backendId = id,
                    alreadySignedIn = true,
                    statusText = "Already signed in"
                )
            )
        }

        val rawAll = synchronized(outBuf) { outBuf.toString() }
        if (id == OfficialBackendId.CODEX && (urlBox.value.isBlank() || codeBox.value.isBlank())) {
            OfficialBackendModels.parseCodexDeviceAuth(rawAll)?.let { (u, c) ->
                if (urlBox.value.isBlank()) urlBox.value = u
                if (codeBox.value.isBlank()) codeBox.value = c
            }
        }
        if (id == OfficialBackendId.ANTIGRAVITY && urlBox.value.isBlank()) {
            val u = OfficialBackendModels.parseAntigravityAuthUrl(rawAll)
            if (u.isNotBlank()) urlBox.value = u
        }
        if (urlBox.value.isBlank()) {
            val strictPicked = LinuxContainerEngine.pickBackendAuthUrl(id, rawAll)
            if (strictPicked.isNotBlank()) urlBox.value = strictPicked
        }
        if (urlBox.value.isBlank()) {
            LinuxContainerEngine.extractOAuthUrls(rawAll).firstOrNull()?.let { urlBox.value = it }
        }
        if (urlBox.value.isBlank()) {
            lx.stopBackgroundSlot(id)
            return Result.failure(
                IllegalStateException("未能捕获 ${id.titleEn} 登录链接：${OfficialBackendModels.stripAnsi(rawAll).takeLast(240).ifBlank { "进程未输出登录地址" }}")
            )
        }

        engine.updateState(id) { cur ->
            cur.copy(
                installed = true,
                deviceAuthUrl = urlBox.value,
                deviceAuthCode = codeBox.value,
                lastError = ""
            )
        }

        return Result.success(
            HeadlessAuthSession(
                backendId = id,
                authUrl = urlBox.value,
                deviceCode = codeBox.value,
                preferMiniBrowser = preferMini,
                acceptsPasteCode = acceptsCode,
                statusText = when (id) {
                    OfficialBackendId.DSH -> "官方 DeepSeek DSH 本地服务已启动，请在小窗或浏览器中登录账号"
                    OfficialBackendId.CODEX -> "已在本地 1455 端口启动 OpenAI 授权回调，请在浏览器登录 ChatGPT 账号"
                    OfficialBackendId.ANTIGRAVITY -> "请在系统浏览器完成 Google 授权，并将授权码/回调链接粘贴回下方"
                    else -> ""
                }
            )
        )
    }

    fun startCodexDeviceLogin(engine: OfficialBackendEngine): Result<Pair<String, String>> {
        val bin = engine.detectCodexBinPath(true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Install Official Codex CLI or use Full Edition first."))
        // Keep the login polling process alive up to 10 minutes instead of killing it at 25s,
        // while streaming out the device URL & code as soon as the CLI prints them.
        val codeReady = java.util.concurrent.CountDownLatch(1)
        val outBuf = StringBuilder()
        var streamParsed: Pair<String, String>? = null
        var finalRc = -1
        var finalOut = ""
        val cancelKey = "codex_device_login"
        engine.clearAbort(cancelKey)
        Thread({
            val (rc, out) = engine.runCommandAcrossRunners(
                cmd = listOf(bin, "login", "--device-auth"),
                env = engine.codexEnv(),
                timeoutSec = 600,
                backendId = OfficialBackendId.CODEX,
                cancelKey = cancelKey,
                onLine = { ln ->
                    val hit = synchronized(outBuf) {
                        outBuf.append(ln).append('\n')
                        if (streamParsed == null) OfficialBackendModels.parseCodexDeviceAuth(outBuf.toString()) else null
                    }
                    if (hit != null) {
                        streamParsed = hit
                        engine.updateState(OfficialBackendId.CODEX) { cur ->
                            cur.copy(installed = true, binOrPkgPath = bin, deviceAuthUrl = hit.first, deviceAuthCode = hit.second, lastError = "")
                        }
                        codeReady.countDown()
                    }
                }
            )
            finalRc = rc
            finalOut = out
            codeReady.countDown()
            if (rc == 0 || isCodexLoginStatusSignedIn(rc, out)) {
                runCatching { engine.refreshCodexAccountAndModels() }
            }
        }, "dra-codex-device-auth").apply { isDaemon = true; start() }

        codeReady.await(25L, java.util.concurrent.TimeUnit.SECONDS)
        val parsed = synchronized(outBuf) { streamParsed ?: OfficialBackendModels.parseCodexDeviceAuth(outBuf.toString()) }
        if (parsed != null) {
            engine.updateState(OfficialBackendId.CODEX) { cur ->
                cur.copy(
                    installed = true,
                    binOrPkgPath = bin,
                    deviceAuthUrl = parsed.first,
                    deviceAuthCode = parsed.second,
                    lastError = ""
                )
            }
            return Result.success(parsed)
        }
        val combined = synchronized(outBuf) { outBuf.toString().ifBlank { finalOut } }
        return if (isCodexLoginStatusSignedIn(finalRc, combined)) {
            engine.refreshCodexAccountAndModels()
            Result.success(OfficialBackendModels.CODEX_DEVICE_URL to "ALREADY_LOGGED_IN")
        } else {
            Result.failure(IllegalStateException("Unable to read Codex device code: ${OfficialBackendModels.stripAnsi(combined).take(220)}"))
        }
    }

    fun loginCodexWithApiKey(engine: OfficialBackendEngine, apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("API Key is required."))
        val probe = probeOpenAiModelsLive(clean)
        if (!probe.ok) {
            return Result.failure(IllegalStateException(formatApiKeyVerifyFailure("OpenAI", probe)))
        }
        val models = probe.models
        engine.setSecret("openai_api_key", clean)
        val bin = engine.detectCodexBinPath()
        if (bin.isNotBlank()) {
            engine.runCommandAcrossRunners(
                cmd = listOf(bin, "login", "--with-api-key"),
                env = engine.codexEnv(clean),
                stdinText = "$clean\n",
                timeoutSec = 20,
                backendId = OfficialBackendId.CODEX
            )
        }
        engine.shutdownWarmBackend(OfficialBackendId.CODEX)
        val st = engine.updateState(OfficialBackendId.CODEX) { cur ->
            cur.copy(
                authMode = "api_key",
                signedIn = true,
                accountLabel = "API Key (${engine.maskKey(clean)})",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
        }
        return Result.success(st)
    }

    fun refreshCodexAccountAndModels(engine: OfficialBackendEngine, preferAccount: Boolean = false): BackendClientState {
        val prevState = engine.stateOf(OfficialBackendId.CODEX)
        val bin = engine.detectCodexBinPath(true)
        var signedIn = false
        var transientFailure = false
        var authMode = prevState.authMode
        var acctLabel = prevState.accountLabel
        var codexQuota = prevState.quotaSummary
        var codexQuotaSnap: BackendQuotaSnapshot? = null
        val models = ArrayList<BackendModelInfo>()

        var modelSyncErr = ""
        val apiKey = engine.getSecret("openai_api_key")
        val preferApiKey = !preferAccount && prevState.authMode == "api_key" && apiKey.isNotBlank()
        if (bin.isNotBlank() && !preferApiKey) {
            val (rc, statusOut) = engine.runCommandAcrossRunners(
                cmd = listOf(bin, "login", "status"),
                env = engine.codexEnv(includeApiKey = false),
                timeoutSec = 15,
                backendId = OfficialBackendId.CODEX
            )
            val clean = OfficialBackendModels.stripAnsi(statusOut).trim()
            if (isCodexLoginStatusSignedIn(rc, clean)) {
                signedIn = true
                authMode = if (clean.contains("ChatGPT", true)) "account" else if (authMode == "api_key") "api_key" else "account"
                acctLabel = clean.lines().lastOrNull { !it.startsWith("WARNING:") && it.isNotBlank() }?.take(64) ?: "ChatGPT Account"
            } else if (rc == -2 || rc == -3) {
                transientFailure = true
            }
            if (signedIn) {
                // 1. Live query via persistent `codex app-server` `model/list` (real account-unlocked models)
                val rpcModels = runCatching {
                    engine.warmPool.listCodexAccountModels(engine.activeWorkspaceDir())
                }.getOrDefault(emptyList())
                rpcModels.forEach { rm -> if (models.none { it.id == rm.id }) models += rm }
                val liveSnap = runCatching {
                    engine.warmPool.readCodexRateLimitSnapshot(engine.activeWorkspaceDir())
                }.getOrNull() ?: probeCodexWhamUsage(engine)
                if (liveSnap != null) {
                    codexQuotaSnap = liveSnap
                    codexQuota = liveSnap.formattedSummary()
                }
            }
            // 2. Fallback to Codex CLI's own account-synced `models_cache.json`
            val isoCodexCache = engine.linuxRef?.let { File(it.hostBackendHome(OfficialBackendId.CODEX), ".codex/models_cache.json") }
            val cacheFile = listOfNotNull(isoCodexCache, File(engine.codexHomeDirPath(), "models_cache.json"))
                .firstOrNull { it.isFile }
            val cacheJson = if (cacheFile != null) runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrDefault("")
            else engine.virtualDisplayRef?.readBackendFile("${OfficialBackendEngine.CODEX_HOME_REL}/models_cache.json").orEmpty()
            if (cacheJson.isNotBlank()) {
                OfficialBackendModels.parseCodexModelsCache(cacheJson).forEach { cm ->
                    if (models.none { it.id == cm.id }) models += cm
                }
            }
        }

        if (apiKey.isNotBlank() && (preferApiKey || !signedIn)) {
            val probe = probeOpenAiModelsLive(apiKey)
            if (probe.models.isNotEmpty()) {
                signedIn = true
                authMode = "api_key"
                if (acctLabel.isBlank() || preferApiKey) acctLabel = "API Key (${engine.maskKey(apiKey)})"
                probe.models.forEach { lm -> if (models.none { it.id == lm.id }) models += lm }
            } else {
                val isTransient = probe.httpCode == 0 || probe.httpCode >= 500 || probe.httpCode == 429
                if (isTransient) {
                    transientFailure = true
                    if (prevState.signedIn && prevState.authMode == "api_key") {
                        signedIn = true
                        authMode = "api_key"
                    }
                }
                if (probe.error.isNotBlank()) modelSyncErr = probe.error
            }
        }

        if (!signedIn && transientFailure && prevState.signedIn) {
            signedIn = true
            authMode = prevState.authMode
            acctLabel = prevState.accountLabel
        }

        return engine.updateState(OfficialBackendId.CODEX) { cur ->
            val desktopOk = cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank()
            val effectiveSignedIn = signedIn || desktopOk
            val prevReal = cur.models.filter { it.source != "official_catalog" }
            val mergedModels = if (effectiveSignedIn) models.ifEmpty { prevReal } else emptyList()
            val nextSel = if (effectiveSignedIn) {
                cur.selectedModelId.takeIf { id -> mergedModels.any { it.id == id } }
                    ?: mergedModels.firstOrNull()?.id.orEmpty()
            } else ""
            cur.copy(
                installed = bin.isNotBlank() || desktopOk,
                binOrPkgPath = bin.ifBlank { if (desktopOk) cur.binOrPkgPath else "" },
                authMode = if (signedIn) authMode else if (desktopOk) "desktop_host" else "none",
                signedIn = effectiveSignedIn,
                accountLabel = if (signedIn) acctLabel else if (desktopOk) cur.accountLabel else "",
                quotaSummary = if (effectiveSignedIn) codexQuota else "",
                quotaPlan = if (effectiveSignedIn) (codexQuotaSnap?.plan ?: cur.quotaPlan) else "",
                quota5hLeftPct = if (effectiveSignedIn) (codexQuotaSnap?.fiveHourLeftPct ?: cur.quota5hLeftPct) else -1,
                quota5hReset = if (effectiveSignedIn) (codexQuotaSnap?.fiveHourResetText ?: cur.quota5hReset) else "",
                quota7dLeftPct = if (effectiveSignedIn) (codexQuotaSnap?.weeklyLeftPct ?: cur.quota7dLeftPct) else -1,
                quota7dReset = if (effectiveSignedIn) (codexQuotaSnap?.weeklyResetText ?: cur.quota7dReset) else "",
                models = mergedModels,
                selectedModelId = nextSel,
                deviceAuthCode = if (effectiveSignedIn) "" else cur.deviceAuthCode,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = if (mergedModels.isNotEmpty() && !transientFailure) "" else modelSyncErr
            )
        }
    }

    fun probeOpenAiModelsLive(apiKey: String): ModelProbeOutcome {
        val resp = PhoneHttp.call(
            rawUrl = "https://api.openai.com/v1/models",
            extraHeaders = mapOf("Authorization" to "Bearer $apiKey"),
            maxBytes = 2_000_000L,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 20_000
        )
        if (!resp.ok) {
            val errTxt = OfficialBackendModels.extractBridgePayloadError(JsonCodec.parseOrNull(resp.text) as? Map<*, *>)
                ?: resp.err.ifBlank { resp.text.take(180) }
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = errTxt)
        }
        val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Invalid JSON response")
        val payloadErr = OfficialBackendModels.extractBridgePayloadError(doc)
        if (payloadErr != null) {
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = payloadErr)
        }
        val data = doc["data"] as? List<*>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Missing models array")
        val list = data.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) return@mapNotNull null
            val low = id.lowercase()
            if (low.contains("gpt") || low.contains("codex") || low.startsWith("o1") || low.startsWith("o3") || low.startsWith("o4")) {
                BackendModelInfo(
                    id = id,
                    displayName = id,
                    contextWindow = if (low.contains("codex") || low.contains("gpt-5") || low.contains("o3") || low.contains("o4")) 200_000 else 128_000,
                    supportsReasoning = !low.endsWith("-none") && !low.endsWith("_none"),
                    source = "account_live"
                )
            } else null
        }.sortedWith(compareByDescending<BackendModelInfo> { it.id.contains("codex") || it.id.contains("gpt-5") }.thenBy { it.id })
        return if (list.isEmpty()) {
            ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Account returned 0 eligible OpenAI models")
        } else {
            ModelProbeOutcome(ok = true, httpCode = resp.code, models = list)
        }
    }

    fun connectDshWithApiKey(engine: OfficialBackendEngine, apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("DeepSeek API Key is required."))
        val (models, quota, err) = fetchDeepSeekModelsAndBalance(clean, useAccountHeader = false)
        if (models.isEmpty() || err.isNotBlank()) {
            return Result.failure(IllegalStateException("DeepSeek 鉴权校验失败: ${err.ifBlank { "未返回可用模型列表，请检查 Key 或网络" }}"))
        }
        engine.setSecret("deepseek_api_key", clean)
        engine.shutdownWarmBackend(OfficialBackendId.DSH)
        val linuxDshBin = engine.detectLinuxGuestBin(OfficialBackendId.DSH)
        val st = engine.updateState(OfficialBackendId.DSH) { cur ->
            val nextSel = cur.selectedModelId.takeIf { id -> models.any { it.id == id } }
                ?: models.firstOrNull()?.id ?: "deepseek-chat"
            cur.copy(
                installed = linuxDshBin.isNotBlank() || cur.installed,
                version = PinnedBackendLock.DSH_VERSION,
                binOrPkgPath = linuxDshBin.ifBlank { cur.binOrPkgPath },
                authMode = "api_key",
                signedIn = true,
                accountLabel = "DeepSeek API (${engine.maskKey(clean)})",
                quotaSummary = quota,
                models = models,
                selectedModelId = nextSel,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
        }
        return Result.success(st)
    }

    fun connectDshDesktopHost(engine: OfficialBackendEngine, hostUrl: String, token: String): Result<BackendClientState> {
        val base = hostUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Host URL must start with http:// or https://"))
        }
        val headers = if (token.isNotBlank()) mapOf("Authorization" to "Bearer ${token.trim()}") else emptyMap()
        val resp = PhoneHttp.call(
            rawUrl = "$base/health",
            extraHeaders = headers,
            maxBytes = 256_000L,
            connectTimeoutMs = 6_000,
            readTimeoutMs = 8_000,
            allowPrivateLan = true
        )
        if (!resp.ok) {
            return Result.failure(IllegalStateException("Cannot reach Official DSH Host at $base: HTTP ${resp.code} ${resp.err}"))
        }
        if (token.isNotBlank()) engine.setSecret("dsh_desktop_token", token.trim())
        engine.shutdownWarmBackend(OfficialBackendId.DSH)
        val models = listOf(
            BackendModelInfo("deepseek-chat", "DeepSeek V3 (DSH Host)", 128_000, false, "account_live"),
            BackendModelInfo("deepseek-reasoner", "DeepSeek R1 (DSH Host)", 128_000, true, "account_live")
        )
        val st = engine.updateState(OfficialBackendId.DSH) { cur ->
            cur.copy(
                installed = true,
                authMode = "desktop_host",
                signedIn = true,
                accountLabel = "DSH Host (${base.removePrefix("http://").removePrefix("https://")})",
                quotaSummary = "Official Desktop DSH Connected",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: "deepseek-chat",
                desktopHostUrl = base,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
        }
        return Result.success(st)
    }

    fun extractDshAccountTokenFromIsolatedHome(engine: OfficialBackendEngine): String {
        val lx = engine.linuxRef ?: return ""
        if (!lx.isRootfsReady()) return ""
        val candidates = listOf(
            File(lx.hostBackendHome(OfficialBackendId.DSH), ".dsh/.credentials.yaml"),
            File(lx.rootfsDir, "root/.dsh/.credentials.yaml")
        )
        for (f in candidates) {
            if (!f.isFile) continue
            val text = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("")
            if (text.isBlank()) continue
            val idx = text.indexOf("deepseek-account-platform/default")
            if (idx >= 0) {
                val section = text.substring(idx, minOf(text.length, idx + 800))
                val tok = Regex("""(?m)^\s*token\s*:\s*['"]?([A-Za-z0-9._~+/=-]{12,})['"]?""")
                    .find(section)?.groupValues?.getOrNull(1).orEmpty()
                if (tok.isNotBlank()) return tok
            }
            val fallbackTok = Regex("""(?i)(?:auth_token|account_token)\s*:\s*['"]?([A-Za-z0-9._~+/=-]{16,})['"]?""")
                .find(text)?.groupValues?.getOrNull(1).orEmpty()
            if (fallbackTok.isNotBlank()) return fallbackTok
        }
        return ""
    }

    fun refreshDshAccountAndModels(engine: OfficialBackendEngine, preferAccount: Boolean = false): BackendClientState {
        val cur = engine.stateOf(OfficialBackendId.DSH)
        val linuxDshBin = engine.detectLinuxGuestBin(OfficialBackendId.DSH)
        val dshAccountToken = extractDshAccountTokenFromIsolatedHome(engine)
        val linuxDshSignedIn = dshAccountToken.isNotBlank()
        val key = engine.getSecret("deepseek_api_key")
        val preferApiKey = !preferAccount && cur.authMode == "api_key" && key.isNotBlank()
        var lastFetchErr = ""
        var transientFailure = false

        fun isTransientErr(err: String): Boolean {
            val e = err.lowercase()
            return e.startsWith("http 0") || e.startsWith("http 5") || e.startsWith("http 429") ||
                e.contains("timeout") || e.contains("unable to resolve") || e.contains("connect")
        }

        if (preferApiKey) {
            val (models, quota, err) = fetchDeepSeekModelsAndBalance(key, useAccountHeader = false)
            if (models.isNotEmpty()) {
                return engine.updateState(OfficialBackendId.DSH) { st ->
                    st.copy(
                        installed = linuxDshBin.isNotBlank() || st.installed,
                        version = PinnedBackendLock.DSH_VERSION,
                        binOrPkgPath = linuxDshBin.ifBlank { st.binOrPkgPath },
                        authMode = "api_key",
                        signedIn = true,
                        accountLabel = "DeepSeek API (${engine.maskKey(key)})",
                        quotaSummary = quota,
                        models = models,
                        selectedModelId = st.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                        lastSyncedAt = System.currentTimeMillis(),
                        lastError = err
                    )
                }
            }
            if (err.isNotBlank()) {
                lastFetchErr = err
                if (isTransientErr(err)) transientFailure = true
            }
        }
        if (dshAccountToken.isNotBlank() && !preferApiKey) {
            engine.linuxRef?.ensureDshHeadlessAuthPatch()
            val (acctModels, acctQuota, acctErr) = fetchDeepSeekModelsAndBalance(dshAccountToken, useAccountHeader = true)
            if (acctModels.isNotEmpty()) {
                return engine.updateState(OfficialBackendId.DSH) { st ->
                    st.copy(
                        installed = linuxDshBin.isNotBlank() || st.installed,
                        version = PinnedBackendLock.DSH_VERSION,
                        binOrPkgPath = linuxDshBin.ifBlank { st.binOrPkgPath },
                        authMode = "account",
                        signedIn = true,
                        accountLabel = "DeepSeek Account (DSH CLI)",
                        quotaSummary = acctQuota,
                        models = acctModels,
                        selectedModelId = st.selectedModelId.takeIf { id -> acctModels.any { it.id == id } } ?: acctModels.first().id,
                        lastSyncedAt = System.currentTimeMillis(),
                        lastError = ""
                    )
                }
            }
            if (acctErr.isNotBlank()) {
                lastFetchErr = acctErr
                if (isTransientErr(acctErr)) transientFailure = true
            }
        }
        if (key.isNotBlank() && !preferApiKey) {
            val (models, quota, err) = fetchDeepSeekModelsAndBalance(key, useAccountHeader = false)
            if (models.isNotEmpty()) {
                return engine.updateState(OfficialBackendId.DSH) { st ->
                    st.copy(
                        installed = linuxDshBin.isNotBlank() || st.installed,
                        version = PinnedBackendLock.DSH_VERSION,
                        binOrPkgPath = linuxDshBin.ifBlank { st.binOrPkgPath },
                        authMode = "api_key",
                        signedIn = true,
                        accountLabel = "DeepSeek API (${engine.maskKey(key)})",
                        quotaSummary = quota,
                        models = models,
                        selectedModelId = st.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                        lastSyncedAt = System.currentTimeMillis(),
                        lastError = err
                    )
                }
            }
            if (err.isNotBlank()) {
                lastFetchErr = err
                if (isTransientErr(err)) transientFailure = true
            }
        }
        return engine.updateState(OfficialBackendId.DSH) { st ->
            val desktopOk = st.authMode == "desktop_host" && st.desktopHostUrl.isNotBlank()
            val preserveApiKeyOnOffline = transientFailure && preferApiKey && st.signedIn
            val effectiveSignedIn = preserveApiKeyOnOffline || linuxDshSignedIn || desktopOk
            val prevReal = st.models.filter { it.source != "official_catalog" }
            val mergedModels = if (effectiveSignedIn) prevReal else emptyList()
            st.copy(
                installed = linuxDshBin.isNotBlank() || desktopOk,
                version = if (linuxDshBin.isNotBlank()) PinnedBackendLock.DSH_VERSION else st.version,
                binOrPkgPath = linuxDshBin.ifBlank { if (desktopOk) st.binOrPkgPath else "" },
                authMode = when {
                    preserveApiKeyOnOffline -> "api_key"
                    linuxDshSignedIn -> "account"
                    desktopOk -> "desktop_host"
                    else -> "none"
                },
                signedIn = effectiveSignedIn,
                accountLabel = when {
                    preserveApiKeyOnOffline -> st.accountLabel.ifBlank { "DeepSeek API (${engine.maskKey(key)})" }
                    linuxDshSignedIn -> st.accountLabel.ifBlank { "DeepSeek Account (DSH CLI)" }
                    desktopOk -> st.accountLabel
                    else -> ""
                },
                quotaSummary = if (effectiveSignedIn) st.quotaSummary else "",
                models = mergedModels,
                selectedModelId = if (effectiveSignedIn) {
                    st.selectedModelId.takeIf { id -> mergedModels.any { it.id == id } } ?: mergedModels.firstOrNull()?.id.orEmpty()
                } else "",
                lastSyncedAt = System.currentTimeMillis(),
                lastError = if (mergedModels.isNotEmpty() && !transientFailure) "" else lastFetchErr
            )
        }
    }

    fun fetchDeepSeekModelsAndBalance(
        tokenOrKey: String,
        useAccountHeader: Boolean
    ): Triple<List<BackendModelInfo>, String, String> {
        val hdrs = if (useAccountHeader) mapOf("x-dsh-auth-token" to tokenOrKey)
        else mapOf("Authorization" to "Bearer $tokenOrKey")
        val mResp = PhoneHttp.call(
            rawUrl = "https://api.deepseek.com/models",
            extraHeaders = hdrs,
            maxBytes = 512_000L,
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000
        )
        if (!mResp.ok) {
            return Triple(emptyList(), "", "HTTP ${mResp.code} ${mResp.err}".trim())
        }
        val doc = JsonCodec.parseOrNull(mResp.text) as? Map<*, *> ?: return Triple(emptyList(), "", "Invalid response")
        val data = doc["data"] as? List<*> ?: emptyList<Any>()
        val models = data.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "id")
            if (id.isBlank()) return@mapNotNull null
            val lowId = id.lowercase()
            val explicitOff = lowId.endsWith("-none") || lowId.endsWith("_none")
            val supportsReason = !explicitOff
            BackendModelInfo(
                id = id,
                displayName = id,
                contextWindow = 128_000,
                supportsReasoning = supportsReason,
                source = "account_live"
            )
        }

        var quotaText = ""
        val bResp = PhoneHttp.call(
            rawUrl = "https://api.deepseek.com/user/balance",
            extraHeaders = hdrs,
            maxBytes = 64_000L,
            connectTimeoutMs = 8_000,
            readTimeoutMs = 10_000
        )
        if (bResp.ok) {
            val bDoc = JsonCodec.parseOrNull(bResp.text) as? Map<*, *>
            val infos = bDoc?.get("balance_infos") as? List<*>
            val first = infos?.firstOrNull() as? Map<*, *>
            if (first != null) {
                val cur = HarnessCore.mapStr(first, "currency", "CNY")
                val tot = HarnessCore.mapStr(first, "total_balance")
                if (tot.isNotBlank()) quotaText = "$tot $cur"
            }
        }
        return Triple(models, quotaText, "")
    }

    fun startAntigravityWebLogin(engine: OfficialBackendEngine): Result<String> {
        val lx = engine.linuxRef
        if (lx != null && lx.isRootfsReady()) {
            // Keep the `agy login --no-browser` process alive in the isolated background slot so PKCE `code_verifier`
            // stays valid when the user pastes back the OAuth authorization code.
            val res = startHeadlessAuth(engine, OfficialBackendId.ANTIGRAVITY)
            return res.map { sess -> if (sess.alreadySignedIn) "ALREADY_SIGNED_IN" else sess.authUrl }
        }
        val bin = engine.detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so", true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Install Antigravity CLI or use Full Edition first."))
        val (rc, out) = engine.runCommandAcrossRunners(
            cmd = listOf(bin, "login", "--no-browser"),
            env = engine.agyEnv(includeApiKey = false),
            stdinText = "\n",
            timeoutSec = 20,
            backendId = OfficialBackendId.ANTIGRAVITY
        )
        val url = OfficialBackendModels.parseAntigravityAuthUrl(out)
        if (url.isNotBlank()) {
            engine.updateState(OfficialBackendId.ANTIGRAVITY) { cur ->
                cur.copy(installed = true, binOrPkgPath = bin, deviceAuthUrl = url, lastError = "")
            }
            return Result.success(url)
        }
        val (stRc, stOut) = engine.runCommandAcrossRunners(
            cmd = listOf(bin, "login", "--status"),
            env = engine.agyEnv(includeApiKey = false),
            timeoutSec = 10,
            backendId = OfficialBackendId.ANTIGRAVITY
        )
        if (isAgyLoginStatusSignedIn(stRc, stOut)) {
            engine.refreshAntigravityAccountAndModels()
            return Result.success("ALREADY_SIGNED_IN")
        }
        return Result.failure(IllegalStateException("Unable to read Antigravity OAuth URL: ${OfficialBackendModels.stripAnsi(out).take(220)}"))
    }

    fun completeAntigravityWebCode(engine: OfficialBackendEngine, codeOrUrl: String): Result<BackendClientState> {
        val clean = codeOrUrl.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Authorization code is required."))
        val lx = engine.linuxRef
        if (lx != null && lx.isRootfsReady()) {
            val slot = lx.getBackgroundSlot(OfficialBackendId.ANTIGRAVITY)
            if (slot != null && slot.sendLine(clean)) {
                val waitUntil = System.currentTimeMillis() + 30_000L
                while (System.currentTimeMillis() < waitUntil) {
                    Thread.sleep(500L)
                    if (!slot.isAlive) break
                }
                engine.shutdownWarmBackend(OfficialBackendId.ANTIGRAVITY)
                val st = engine.refreshAntigravityAccountAndModels(preferAccount = true)
                return if (st.signedIn) Result.success(st)
                else {
                    val tailErr = lx.snapshotBackendLogs(OfficialBackendId.ANTIGRAVITY)
                        .lastOrNull { it.isNotBlank() && !it.startsWith("[AgyStream]") }
                        ?.take(160).orEmpty()
                    val reason = st.lastError.ifBlank { tailErr }
                    Result.failure(
                        IllegalStateException(
                            if (reason.isNotBlank()) "Antigravity 校验失败：$reason"
                            else "Antigravity OAuth verification failed; please retry sign-in."
                        )
                    )
                }
            }
            return Result.failure(IllegalStateException("Antigravity 登录会话已过期（PKCE 状态失效），请重新点击登录获取新链接。"))
        }
        val bin = engine.detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so", true)
        if (bin.isBlank()) return Result.failure(IllegalStateException("Antigravity CLI not installed."))
        val (rc, out) = engine.runCommandAcrossRunners(
            cmd = listOf(bin, "login", "--no-browser"),
            env = engine.agyEnv(includeApiKey = false),
            stdinText = "$clean\n",
            timeoutSec = 25,
            backendId = OfficialBackendId.ANTIGRAVITY
        )
        engine.shutdownWarmBackend(OfficialBackendId.ANTIGRAVITY)
        val st = engine.refreshAntigravityAccountAndModels(preferAccount = true)
        return if (st.signedIn) {
            Result.success(st)
        } else {
            Result.failure(IllegalStateException("Antigravity OAuth verification failed (rc=$rc): ${OfficialBackendModels.stripAnsi(out).take(220)}"))
        }
    }

    fun loginAntigravityWithApiKey(engine: OfficialBackendEngine, apiKey: String): Result<BackendClientState> {
        val clean = apiKey.trim()
        if (clean.isBlank()) return Result.failure(IllegalArgumentException("Gemini API Key is required."))
        val probe = probeGeminiModelsLive(clean)
        if (!probe.ok) {
            return Result.failure(IllegalStateException(formatApiKeyVerifyFailure("Google Gemini", probe)))
        }
        val models = probe.models
        engine.setSecret("gemini_api_key", clean)
        engine.shutdownWarmBackend(OfficialBackendId.ANTIGRAVITY)
        val bin = engine.detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so")
        val st = engine.updateState(OfficialBackendId.ANTIGRAVITY) { cur ->
            cur.copy(
                installed = bin.isNotBlank() || cur.installed,
                binOrPkgPath = bin.ifBlank { cur.binOrPkgPath },
                authMode = "api_key",
                signedIn = true,
                accountLabel = "Gemini Key (${engine.maskKey(clean)})",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { id -> models.any { it.id == id } } ?: models.first().id,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
        }
        return Result.success(st)
    }

    fun refreshAntigravityAccountAndModels(engine: OfficialBackendEngine, preferAccount: Boolean = false): BackendClientState {
        val prevState = engine.stateOf(OfficialBackendId.ANTIGRAVITY)
        val bin = engine.detectBackendBinPath(OfficialBackendId.ANTIGRAVITY, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so", true)
        var signedIn = false
        var transientFailure = false
        var authMode = prevState.authMode
        var acct = prevState.accountLabel
        var quota = prevState.quotaSummary
        var agyQuotaSnap: BackendQuotaSnapshot? = null
        val models = ArrayList<BackendModelInfo>()

        var modelSyncErr = ""
        val key = engine.getSecret("gemini_api_key")
        val preferApiKey = !preferAccount && prevState.authMode == "api_key" && key.isNotBlank()
        if (bin.isNotBlank() && !preferApiKey) {
            val (rc, stOut) = engine.runCommandAcrossRunners(
                cmd = listOf(bin, "login", "--status"),
                env = engine.agyEnv(includeApiKey = false),
                timeoutSec = 30,
                backendId = OfficialBackendId.ANTIGRAVITY
            )
            val cleanSt = OfficialBackendModels.stripAnsi(stOut).trim()
            val statusLooksSignedIn = isAgyLoginStatusSignedIn(rc, cleanSt)
            val hasNegAuth = NEGATIVE_AUTH_RX.containsMatchIn(cleanSt)
            var usageProbedSnap: BackendQuotaSnapshot? = null
            if (!statusLooksSignedIn && !hasNegAuth) {
                // Fallback for newer `agy` CLI builds or ambiguous `--status` output
                val (ujRc, ujOut) = engine.runCommandAcrossRunners(listOf(bin, "usage", "--json"), env = engine.agyEnv(includeApiKey = false), timeoutSec = 22, backendId = OfficialBackendId.ANTIGRAVITY)
                if (ujRc == 0) {
                    val snap = OfficialBackendModels.parseAgyUsageOutput(ujOut)
                    if (snap != null && snap.hasWindows) usageProbedSnap = snap
                }
            }
            if (statusLooksSignedIn || usageProbedSnap != null) {
                signedIn = true
                authMode = "account"
                acct = cleanSt.lines().lastOrNull { it.isNotBlank() && !it.startsWith("ERROR:") && !Regex("""^[IWEF]\d{4}\s+""").containsMatchIn(it) }?.take(64) ?: "Google Account"
                // Give `agy models` up to 45s on Android PRoot so the 268 MB Go Language Server can boot & fetch real account models cleanly.
                val (mrc, mOut) = engine.runCommandAcrossRunners(listOf(bin, "models"), env = engine.agyEnv(includeApiKey = false), timeoutSec = 45, backendId = OfficialBackendId.ANTIGRAVITY)
                if (mrc == 0) {
                    models += OfficialBackendModels.parseAntigravityModelsOutput(mOut)
                } else {
                    modelSyncErr = OfficialBackendModels.stripAnsi(mOut).lines()
                        .lastOrNull { it.isNotBlank() && !it.startsWith("ERROR: logging before") }
                        ?.take(120)
                        ?: "agy models exited with rc=$mrc"
                }
                val qSnap = usageProbedSnap ?: run {
                    val (ujRc, ujOut) = engine.runCommandAcrossRunners(listOf(bin, "usage", "--json"), env = engine.agyEnv(includeApiKey = false), timeoutSec = 18, backendId = OfficialBackendId.ANTIGRAVITY)
                    val parsedJson = if (ujRc == 0) OfficialBackendModels.parseAgyUsageOutput(ujOut) else null
                    if (parsedJson != null && parsedJson.hasWindows) parsedJson
                    else {
                        val (urc, uOut) = engine.runCommandAcrossRunners(listOf(bin, "usage"), env = engine.agyEnv(includeApiKey = false), timeoutSec = 18, backendId = OfficialBackendId.ANTIGRAVITY)
                        if (urc == 0) OfficialBackendModels.parseAgyUsageOutput(uOut) else null
                    }
                }
                if (qSnap != null) {
                    agyQuotaSnap = qSnap
                    quota = qSnap.formattedSummary()
                }
            } else if (!hasNegAuth && prevState.signedIn && prevState.authMode == "account") {
                // Never silently log out an active account session on ambiguous output, timeouts,
                // lock contention with a warm agy worker, or transient PRoot/network failures.
                transientFailure = true
                if (rc != 0) {
                    modelSyncErr = cleanSt.lines().lastOrNull { it.isNotBlank() }?.take(120) ?: "agy status check rc=$rc"
                }
            } else if (rc == -2 || rc == -3) {
                transientFailure = true
            }
        }
        if (key.isNotBlank() && (preferApiKey || !signedIn)) {
            val probe = probeGeminiModelsLive(key)
            if (probe.models.isNotEmpty()) {
                signedIn = true
                authMode = "api_key"
                if (acct.isBlank() || preferApiKey) acct = "Gemini Key (${engine.maskKey(key)})"
                probe.models.forEach { lm -> if (models.none { it.id == lm.id }) models += lm }
            } else {
                val isTransient = probe.httpCode == 0 || probe.httpCode >= 500 || probe.httpCode == 429
                if (isTransient) {
                    transientFailure = true
                    if (prevState.signedIn && prevState.authMode == "api_key") {
                        signedIn = true
                        authMode = "api_key"
                    }
                }
                if (probe.error.isNotBlank()) modelSyncErr = probe.error
            }
        }
        if (!signedIn && transientFailure && prevState.signedIn) {
            signedIn = true
            authMode = prevState.authMode
            acct = prevState.accountLabel
            quota = prevState.quotaSummary
        }
        val nativeDir = engine.nativeLibDirPath()
        return engine.updateState(OfficialBackendId.ANTIGRAVITY) { cur ->
            val desktopOk = cur.authMode == "desktop_host" && cur.desktopHostUrl.isNotBlank()
            val effectiveSignedIn = signedIn || desktopOk
            val prevReal = cur.models.filter { it.source != "official_catalog" }
            val merged = if (effectiveSignedIn) models.ifEmpty { prevReal } else emptyList()
            cur.copy(
                installed = bin.isNotBlank() || desktopOk,
                binOrPkgPath = bin.ifBlank { if (desktopOk) cur.binOrPkgPath else "" },
                packagedBuiltin = (nativeDir.isNotBlank() && bin.startsWith(nativeDir)) || File(nativeDir, "libagy_cli.so").isFile,
                authMode = if (signedIn) authMode else if (desktopOk) "desktop_host" else "none",
                signedIn = effectiveSignedIn,
                accountLabel = if (signedIn) acct else if (desktopOk) cur.accountLabel else "",
                quotaSummary = if (effectiveSignedIn) quota else "",
                quotaPlan = if (effectiveSignedIn) (agyQuotaSnap?.plan ?: cur.quotaPlan) else "",
                quota5hLeftPct = if (effectiveSignedIn) (agyQuotaSnap?.fiveHourLeftPct ?: cur.quota5hLeftPct) else -1,
                quota5hReset = if (effectiveSignedIn) (agyQuotaSnap?.fiveHourResetText ?: cur.quota5hReset) else "",
                quota7dLeftPct = if (effectiveSignedIn) (agyQuotaSnap?.weeklyLeftPct ?: cur.quota7dLeftPct) else -1,
                quota7dReset = if (effectiveSignedIn) (agyQuotaSnap?.weeklyResetText ?: cur.quota7dReset) else "",
                models = merged,
                selectedModelId = if (effectiveSignedIn) {
                    cur.selectedModelId.takeIf { id -> merged.any { it.id == id } } ?: merged.firstOrNull()?.id.orEmpty()
                } else "",
                lastSyncedAt = System.currentTimeMillis(),
                lastError = if (merged.isNotEmpty() && !transientFailure) "" else modelSyncErr
            )
        }
    }

    fun defaultAntigravityCatalog(): List<BackendModelInfo> = listOf(
        BackendModelInfo("gemini-4-neon", "Gemini 4 Neon", 1_000_000, true, "official_catalog"),
        BackendModelInfo("gemini-4-carbon", "Gemini 4 Carbon", 1_000_000, true, "official_catalog"),
        BackendModelInfo("gemini-4-hydrogen", "Gemini 4 Hydrogen", 1_000_000, false, "official_catalog")
    )

    fun probeGeminiModelsLive(apiKey: String): ModelProbeOutcome {
        val resp = PhoneHttp.call(
            rawUrl = "https://generativelanguage.googleapis.com/v1beta/models",
            extraHeaders = mapOf("x-goog-api-key" to apiKey),
            maxBytes = 1_500_000L,
            connectTimeoutMs = 12_000,
            readTimeoutMs = 18_000
        )
        if (!resp.ok) {
            val errTxt = OfficialBackendModels.extractBridgePayloadError(JsonCodec.parseOrNull(resp.text) as? Map<*, *>)
                ?: resp.err.ifBlank { resp.text.take(180) }
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = errTxt)
        }
        val doc = JsonCodec.parseOrNull(resp.text) as? Map<*, *>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Invalid JSON response")
        val payloadErr = OfficialBackendModels.extractBridgePayloadError(doc)
        if (payloadErr != null) {
            return ModelProbeOutcome(ok = false, httpCode = resp.code, error = payloadErr)
        }
        val arr = doc["models"] as? List<*>
            ?: return ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Missing models array")
        val list = arr.mapNotNull { raw ->
            val m = raw as? Map<*, *> ?: return@mapNotNull null
            val id = HarnessCore.mapStr(m, "name").removePrefix("models/")
            if (id.isBlank() || !id.contains("gemini", true)) return@mapNotNull null
            val dn = HarnessCore.mapStr(m, "displayName").ifBlank { id }
            val inLimit = HarnessCore.mapInt(m, "inputTokenLimit", 1_000_000)
            BackendModelInfo(id, dn, inLimit, id.contains("pro", true) || id.contains("think", true), "account_live")
        }.distinctBy { it.id }
        return if (list.isEmpty()) {
            ModelProbeOutcome(ok = false, httpCode = resp.code, error = "Account returned 0 Gemini models")
        } else {
            ModelProbeOutcome(ok = true, httpCode = resp.code, models = list)
        }
    }

    fun connectBackendDesktopBridge(
        engine: OfficialBackendEngine,
        id: OfficialBackendId,
        hostUrl: String,
        token: String
    ): Result<BackendClientState> {
        if (id == OfficialBackendId.DSH) return connectDshDesktopHost(engine, hostUrl, token)
        val base = hostUrl.trim().trimEnd('/')
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            return Result.failure(IllegalArgumentException("Host URL must start with http:// or https://"))
        }
        val headers = if (token.isNotBlank()) mapOf("Authorization" to "Bearer ${token.trim()}") else emptyMap()
        val resp = PhoneHttp.call(
            rawUrl = "$base/health",
            extraHeaders = headers,
            maxBytes = 256_000L,
            connectTimeoutMs = 6_000,
            readTimeoutMs = 8_000,
            allowPrivateLan = true
        )
        if (!resp.ok) {
            return Result.failure(IllegalStateException("Cannot reach Desktop Bridge at $base: HTTP ${resp.code} ${resp.err}"))
        }
        if (token.isNotBlank()) engine.setSecret("bridge_token_${id.wireId}", token.trim())
        engine.shutdownWarmBackend(id)
        val defaultModels = when (id) {
            OfficialBackendId.ANTIGRAVITY -> defaultAntigravityCatalog()
            OfficialBackendId.CODEX -> listOf(
                BackendModelInfo("gpt-5.4", "GPT-5.4 (Bridge)", 400_000, true, "official_catalog"),
                BackendModelInfo("gpt-5.3-codex", "GPT-5.3 Codex (Bridge)", 256_000, true, "official_catalog")
            )
            else -> emptyList()
        }
        val st = engine.updateState(id) { cur ->
            val models = cur.models.ifEmpty { defaultModels }
            cur.copy(
                installed = true,
                authMode = "desktop_host",
                signedIn = true,
                accountLabel = "PC Bridge (${base.removePrefix("http://").removePrefix("https://")})",
                quotaSummary = "Official Software Bridge Connected",
                models = models,
                selectedModelId = cur.selectedModelId.takeIf { sel -> models.any { it.id == sel } } ?: models.firstOrNull()?.id.orEmpty(),
                desktopHostUrl = base,
                lastSyncedAt = System.currentTimeMillis(),
                lastError = ""
            )
        }
        return Result.success(st)
    }

    fun signOut(engine: OfficialBackendEngine, id: OfficialBackendId) {
        engine.shutdownWarmBackend(id)
        engine.linuxRef?.stopBackgroundSlot(id)
        when (id) {
            OfficialBackendId.CODEX -> {
                val binPath = engine.detectCodexBinPath(false).ifBlank { engine.stateOf(id).binOrPkgPath }
                engine.setSecret("openai_api_key", "")
                engine.setSecret("bridge_token_${id.wireId}", "")
                if (binPath.isNotBlank() && engine.isAnyShellRunnerReady()) {
                    runCatching { engine.runCommandAcrossRunners(listOf(binPath, "logout"), env = engine.codexEnv(includeApiKey = false), timeoutSec = 10, backendId = id) }
                }
                engine.linuxRef?.let { lx -> runCatching { File(lx.hostBackendHome(id), ".codex/auth.json").delete() } }
                runCatching { File(engine.codexHomeDirPath(), "auth.json").delete() }
            }
            OfficialBackendId.DSH -> {
                engine.setSecret("deepseek_api_key", "")
                engine.setSecret("dsh_desktop_token", "")
                engine.linuxRef?.let { lx ->
                    runCatching { File(lx.hostBackendHome(id), ".dsh/.credentials.yaml").delete() }
                    runCatching { File(lx.rootfsDir, "root/.dsh").deleteRecursively() }
                }
            }
            OfficialBackendId.ANTIGRAVITY -> {
                val binPath = engine.detectBackendBinPath(id, OfficialBackendEngine.AGY_BIN_REL, "libagy_cli.so", false)
                    .ifBlank { engine.stateOf(id).binOrPkgPath }
                engine.setSecret("gemini_api_key", "")
                engine.setSecret("bridge_token_${id.wireId}", "")
                if (binPath.isNotBlank()) {
                    runCatching { engine.runCommandAcrossRunners(listOf(binPath, "logout"), env = engine.agyEnv(includeApiKey = false), timeoutSec = 20, backendId = id) }
                }
                engine.linuxRef?.let { lx ->
                    val agyHome = lx.hostBackendHome(id)
                    runCatching { File(agyHome, ".agy").deleteRecursively() }
                    runCatching { File(agyHome, ".config/antigravity").deleteRecursively() }
                    runCatching { File(agyHome, ".local/share/antigravity").deleteRecursively() }
                }
            }
            OfficialBackendId.DRAWORK -> Unit
        }
        engine.updateState(id) { cur ->
            cur.copy(
                authMode = "none",
                signedIn = false,
                accountLabel = "",
                quotaSummary = "",
                quotaPlan = "",
                quota5hLeftPct = -1,
                quota5hReset = "",
                quota7dLeftPct = -1,
                quota7dReset = "",
                models = emptyList(),
                selectedModelId = "",
                desktopHostUrl = "",
                deviceAuthCode = "",
                deviceAuthUrl = "",
                lastError = ""
            )
        }
        engine.shutdownWarmBackend(id)
    }

    /**
     * Fallback live usage probe via Codex's own `chatgpt.com/backend-api/wham/usage` endpoint
     * using the local CLI auth file strictly in memory (zero logging, zero token persistence).
     */
    private fun probeCodexWhamUsage(engine: OfficialBackendEngine): BackendQuotaSnapshot? {
        return runCatching {
            val isoAuth = engine.linuxRef?.let { File(it.hostBackendHome(OfficialBackendId.CODEX), ".codex/auth.json") }
            val authFile = listOfNotNull(isoAuth, File(engine.codexHomeDirPath(), "auth.json"))
                .firstOrNull { it.isFile } ?: return@runCatching null
            val doc = JsonCodec.parseOrNull(authFile.readText(Charsets.UTF_8)) as? Map<*, *> ?: return@runCatching null
            val tokens = doc["tokens"] as? Map<*, *> ?: doc
            val accessToken = HarnessCore.mapStr(tokens, "access_token")
                .ifBlank { HarnessCore.mapStr(tokens, "accessToken") }
            if (accessToken.isBlank()) return@runCatching null
            val accountId = HarnessCore.mapStr(tokens, "account_id")
                .ifBlank { HarnessCore.mapStr(tokens, "accountId") }
            val headers = LinkedHashMap<String, String>()
            headers["Authorization"] = "Bearer $accessToken"
            if (accountId.isNotBlank()) headers["ChatGPT-Account-Id"] = accountId
            val resp = PhoneHttp.call(
                rawUrl = "https://chatgpt.com/backend-api/wham/usage",
                extraHeaders = headers,
                maxBytes = 256_000L,
                connectTimeoutMs = 8_000,
                readTimeoutMs = 10_000
            )
            if (!resp.ok) return@runCatching null
            val payload = JsonCodec.parseOrNull(resp.text) as? Map<*, *> ?: return@runCatching null
            OfficialBackendModels.parseCodexRateLimitsMap(payload)
        }.getOrNull()
    }
}
