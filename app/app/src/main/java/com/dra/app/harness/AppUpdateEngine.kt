package com.dra.app.harness

import android.os.Build

data class ReleaseAssetInfo(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long
)

data class ReleaseLogEntry(
    val tagName: String,
    val version: String,
    val name: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val prerelease: Boolean,
    val assets: List<ReleaseAssetInfo>
)

data class UpdateCheckResult(
    val currentVersion: String,
    val checkedAtMs: Long,
    val hasUpdate: Boolean = false,
    val latestRelease: ReleaseLogEntry? = null,
    val recentReleases: List<ReleaseLogEntry> = emptyList(),
    val preferredAsset: ReleaseAssetInfo? = null,
    val preferredSha256: String = "",
    val error: String = ""
)

/**
 * Direct-from-device GitHub Releases update & changelog engine for `bilimamaqiu/Drawork`.
 * Zero proprietary backend, zero telemetry, zero silent installs (`ACTION_VIEW` on verified URL).
 */
object AppUpdateEngine {
    const val REPO_OWNER = "bilimamaqiu"
    const val REPO_NAME = "Drawork"
    const val RELEASES_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=5"
    const val UPDATE_JSON_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest/download/update.json"
    const val RELEASES_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"

    /**
     * Bundled fallback changelogs for recent retained versions so offline users or rate-limited
     * shared IPs still inspect localized release notes cleanly.
     */
    fun bundledFallbackReleases(): List<ReleaseLogEntry> = listOf(
        ReleaseLogEntry(
            tagName = "v0.3.1",
            version = "0.3.1",
            name = "Drawork v0.3.1",
            publishedAt = "2026-12-16",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.3.1",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Dual Edition APK Releases (`Lite` vs `Full All-in-One`): `Drawork-0.3.1-lite-arm64-stable.apk` (~68 MB, built-in CPython 3.13 + Node 26 + JGit + DeepSeek DSH + Dual Phone-use, fetches Codex/agy/Claude online on tap) alongside `Drawork-0.3.1-full-arm64-stable.apk` (All-in-One bundle packing official `OpenAI Codex CLI` + `Antigravity (agy android_arm64)` + `Claude Code CLI` + `DeepSeek DSH`).
                - Redesigned Profile (`Me`) Tab & Brand Logo Matrix (`ProfileAndAboutScreens.kt`, `BackendBrandLogos.kt`, `BackendsScreen.kt`): Direct BYOK API Key quick setup & model switcher straight on `Me` without Settings detours, zero-prose 5-brand official logo matrix (`Drawork | Codex | DSH | agy | Claude`) with compact action sheets, and minimal breathing-room opening Home (`ThreadUsageAndDialogs.kt`).
                - Full `Antigravity (agy 1.5.32)` + `Claude Code` + Bundled `DSH`: Native Android ARM64 `agy` (`--no-browser`, `--output-format stream-json`, `models`, `usage`), `claude-code-linux-arm64-musl`, auto-unpacked `assets/node/dsh_minimal.zip` (3.26 MB), and universal Desktop Companion Bridge.
                - Built-in Wireless ADB & Dual-Engine Phone-use (`WirelessAdbEngine.kt`, `IntentActionHub`, `PhoneUseScreen.kt`): Removed the 0/5 onboarding lock; 42 zero-permission Intents/DeepLinks + Stealth WebView ready immediately, plus built-in local ADB loopback / `nativeLibraryDir` runner.

                ### 中文更新日志
                - 双版本安装包重磅发布（**重点标注 `Lite 轻量版` vs `Full 全内置版`**）：同时提供 `Drawork-0.3.1-lite-arm64-stable.apk`（约 68 MB，内置 Python 3.13 / Node 26 / JGit / **DeepSeek DSH** / 双擎 Phone-use，按需拉取原生 CLI）与 `Drawork-0.3.1-full-arm64-stable.apk`（**Full 全内置版**，APK 直接内嵌官方 **Codex CLI + Antigravity (`agy`) + Claude Code CLI + DSH**）。
                - 「个人」主页大改与多后端品牌图标裸露直达（`ProfileAndAboutScreens.kt`、`BackendBrandLogos.kt`、`BackendsScreen.kt`）：多模型、快速填 Key 与模型切换直接放在「个人」首屏；5 大后端统一绘制官方矢量品牌图标（`Drawork / Codex / DSH / agy / Claude`），去除冗长文字介绍，点图标即弹轻量登录与模型切换窗；同步极简化开屏会话首页。
                - 补全 `Antigravity (agy android_arm64)` 与 `Claude Code CLI` + 内置 `DSH`：接入原生 `agy 1.5.32`（官方 Google 授权 + `stream-json`）、`claude-code`、`assets/node/dsh_minimal.zip` 开箱即跑，并全系支持直连电脑端官方软件桥。
                - 免外装 Shizuku 本机无线调试 + 双擎 Phone-use：取消 0/5 向导锁定，开箱零权限直用 42 项系统/应用 Intent 直达与隐形 Web 视觉小窗，连接本机无线调试自动解锁后台虚拟屏。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.3.0",
            version = "0.3.0",
            name = "Drawork v0.3.0",
            publishedAt = "2026-12-16",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.3.0",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Official Multi-Backend Agent Clients (`OfficialBackendEngine.kt`, `BackendsScreen.kt`, `ComposerBar.kt`): integrates unmodified official OpenAI Codex CLI (`@openai/codex@0.178.0-linux-arm64`) via Shizuku and official DeepSeek Harness (`@deepseek-ai/dsh-sdk-minimal@0.3.0-rc.3`) inside Node.js 26 V8 (plus Desktop DSH Host bridge); supports Device-Code OAuth / official API key login, automatic account model & balance discovery, and 1-tap `Drawork Kernel | Codex CLI | DSH` session hot-switching.
                - Bug #1 — True Zero-Block Full Access (`SandboxPolicy.kt`, `EngineGitAndShell.kt`, `PhoneControlEngine.kt`): fixes `/data/user/0/com.dra.app` substring false block on `/files/workshop`, switches `FULL_ACCESS` to strict `isKeystoreTarget(...)` keystore isolation, propagates thread-local `withSandboxMode` to Shell/Python/JS/`PhoneControlGuard`, and defaults `freeRiskPromptEnabled = false`.
                - Bug #2 — Discoverable Public Output Mirror (`NodesWorkspaces.kt`, `EngineFs.kt`, `EngineNodeNpm.kt`): resolves `/sdcard/`, `/storage/emulated/0/`, `/data/local/tmp/` in `FULL_ACCESS` and automatically mirrors workspace deliverables (`write_file`, `edit_file`, `export_file`, Python/JS/Shell/Codex outputs) into `/sdcard/Download/Drawork/<workspace>/` via direct write or `MediaStore.Downloads`.
                - Phone-use v2 Complete Closure (`PhoneUseVirtualDisplay.kt`, `PhoneUseEngine.kt`, `PhoneUseV2Test.kt`): real Binder `ParcelFileDescriptor` `screencap -d` + `uiautomator dump` XML parsing in Shizuku `UserService` v2, 4-role `rigorous` trace pipeline, `AppCapabilityRegistry` (14 apps), `exportTraceAsSkillDraft`, and `30 / 30` benchmarks (`86 / 86` unit tests passing).

                ### 中文更新日志
                - 官方多后端客户端热切换（`OfficialBackendEngine.kt`、`BackendsScreen.kt`、`ComposerBar.kt`）：真机接入官方原版 OpenAI Codex CLI（`@openai/codex@0.178.0-linux-arm64`，Shizuku 执行）与 DeepSeek 官方 DSH（`@deepseek-ai/dsh-sdk-minimal@0.3.0-rc.3`，内置 Node.js 26 V8 运行并支持连接桌面 DSH Host），支持网页 Device-Code / 官方 API Key 登录自动拉取模型列表与余额，聊天输入栏一键热切换 `Drawork 核 / Codex CLI / DSH`。
                - 修复全权模式误拦截（`SandboxPolicy.kt`、`EngineGitAndShell.kt`、`PhoneControlEngine.kt`）：消除 `/data/user/0/com.dra.app` 误伤 `/files/workshop` 的历史缺陷；全权模式仅通过 `isKeystoreTarget(...)` 守住私钥与数据库不外泄/不清空，Shell/Python/JS 与操控防线统一跟随线程级 `withSandboxMode`。
                - 公开目录 `/sdcard/Download/Drawork/<workspace>/` 自动镜像（`NodesWorkspaces.kt`、`EngineFs.kt`、`EngineNodeNpm.kt`）：全权模式支持直接读写外部存储，所有工作区产物双写镜像至系统下载目录（含 Android 10–17 零权限 `MediaStore.Downloads` 兜底），点开目录直达系统下载。
                - Phone-use v2 完整闭环（`PhoneUseVirtualDisplay.kt`、`PhoneUseEngine.kt`、`PhoneUseV2Test.kt`）：Shizuku `UserService` v2 升级 Binder `ParcelFileDescriptor` 真机虚拟屏截图与 UI XML 解析，新增 `Planner -> Safety -> Executor -> Auditor` 四阶段流水线、14 款应用能力画像、轨迹导出 Skill 草案及 30 项自动化基准（`30/30` 通过，单元测试共 `86 / 86` 全绿）。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.2.7",
            version = "0.2.7",
            name = "Drawork v0.2.7",
            publishedAt = "2026-12-15",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.2.7",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Hard Cost Budget Guard & Pre-Round Pause (`BudgetEngine.kt`, `AgentLoop.kt`, `SettingsScreen.kt`): tracks per-task, monthly, and per-workspace USD estimates (free `$0.00` for local Ollama) with atomic `<filesDir>/budget_ledger.json` persistence, automatic `PAUSED` hard stop before exceeding caps, and one-tap `+$0.50` / `No Cap` / `Cancel` recovery inside task cards.
                - Stateless Connection Health Checkup (`ConnectionHealthEngine.kt`, `SettingsScreen.kt`): 0-token 4-probe health check across device transport, multi-layer proxy detection, GitHub Releases reachability, and active BYOK `/models` endpoint health.
                - Scoped Project Space Overview & Goal (`NodesWorkspaces.kt`, `WorkspaceScreens.kt`): adds an editable persistent Project Goal alongside live scoped counters (Files, Memory, Tasks, Artifacts, and Spend) for the active workspace.
                - 4-Step First-Run Onboarding & 20 Standard Kernel Benchmarks (`StandardBenchmarks.kt`, `DiagAndGitScreens.kt`): guided keyless quickstart chips (`Kernel -> Net Check -> BYOK Key -> First Task`) plus a one-tap deterministic 20-task benchmark suite covering files/rollback, OOXML verification, sandboxes, hard-gates, and budget/memory recovery (`81 / 81` unit tests).

                ### 中文更新日志
                - 硬性成本预算控制与轮前自动暂停（`BudgetEngine.kt`、`AgentLoop.kt`、`SettingsScreen.kt`）：精确追踪单任务、月度与按工作区隔离的参考美元估算（本机 Ollama 自动为 `$0.00`），原子持久化至 `<filesDir>/budget_ledger.json`，触及预算上限前自动 `PAUSED` 暂停并在任务卡内支持一键追加 `+$0.50` / 本次不限 / 取消任务。
                - 无状态 4 项连接体检（`ConnectionHealthEngine.kt`、`SettingsScreen.kt`）：消耗 `0` Token 一键检测手机网络通道、系统/本地代理端口、GitHub Releases 连通性与个人 BYOK `/models` 端点。
                - 项目空间总览与长期目标（`NodesWorkspaces.kt`、`WorkspaceScreens.kt`）：为当前工作区新增可编辑的持久项目目标，并联动展示当前空间下文件数、记忆条数、任务数、产物数与累计开销。
                - 四步首用引导与 20 项标准内核基准测试（`StandardBenchmarks.kt`、`DiagAndGitScreens.kt`）：未配置 Key 时提供「本机内核 -> 连接体检 -> 填 Key -> 首任务」快捷引导，并在自检页内置可一键真机运行的 20 项标准化测试集（`81 / 81` 单元测试通过）。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.2.6",
            version = "0.2.6",
            name = "Drawork v0.2.6",
            publishedAt = "2026-12-14",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.2.6",
            assets = emptyList(),
            body = """
                ### English Changelog
                - System-First Multi-Layer Android Auto-Proxy (`PhoneHttp.kt`): automatically cascades Android ConnectivityManager / Wi-Fi ProxyInfo, JVM ProxySelector, local HTTP/SOCKS tunnels, and direct fallback across GitHub, HuggingFace, BYOK model APIs, web search, and video extractors.
                - Accurate Multi-Round & Subagent Telemetry (`ModelCapabilities.kt`, `ModelByokGateway.kt`, `AgentLoop.kt`): accumulates prompt/output/cache tokens across multi-step tool loops and concurrent `/multi` subagents, isolates TTFT from real decoding `tok/s`, and powers `TurnsLedger` 7-day token activity trends.
                - Complete English Mode Parity + AST Guard (`S.isZh()`, `UiComponentsAndRoutesTest`): localized remaining UI/VM/harness strings so English mode has zero leaked Chinese across all navigation tabs.
                - Real GitHub Release + In-App Changelog Loop (`release-apk.yml`, `AppUpdateEngine.kt`): CI extracts exact `CHANGELOG.md` / `CHANGELOG_ZH.md` sections into `update.json` and release notes, with proxy-aware `update.json` fallback against API rate limits.
                - Live Device Verification & 1080p Showcase Video: passed `DraworkSmokeAndroidTest` and full English UI traversal on physical `Xiaomi M2012K11AC` (`173` nodes, `0` CJK leaks); added [1080p showcase video](docs/media/drawork_showcase_landscape.mp4).

                ### 中文更新日志
                - 多层安卓系统代理自动探测（`PhoneHttp.kt`）：系统/Wi-Fi `ProxyInfo` → `ProxySelector` → 本机 HTTP/SOCKS 端口 → 直连兜底，全面覆盖 GitHub、HuggingFace、各大模型 API、联网搜索及海外视频解析，支持后台 `NetworkCallback` 热感知切换。
                - 多轮与并发子代理精准 Token / 耗时监控（`ModelCapabilities.kt`、`ModelByokGateway.kt`、`AgentLoop.kt`）：精确累加主链与 `@子智能体` 多轮用量，剔除首包握手突发失真以真实还原 `TTFT` 与生成速度 `tok/s`，7 日趋势条改为真实 Token 权重统计。
                - 全局英文模式零残留修复 + 单测门禁：补齐残留悬浮窗/会话/引导/语音控制与状态文案英文翻译并新增 AST 回归断言，真机实测英文模式全 Tab `173` 节点 0 中文泄漏。
                - GitHub Release 与应用内更新日志闭环：CI 发版自动抽取 `CHANGELOG.md` / `CHANGELOG_ZH.md` 更新条目注入 `update.json` 与 Release 描述；端侧走代理 + `update.json` 兜底抗限流并内置最近 3 版双语日志。
                - 真机实测闭环与横竖双版宣传视频：`Xiaomi M2012K11AC` 真机跑通 `DraworkSmokeAndroidTest` 与全流程 UI 校验，并上线 GitHub 1080p 横屏与短视频平台竖屏演示片。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.2.5",
            version = "0.2.5",
            name = "Drawork v0.2.5",
            publishedAt = "2026-12-14",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.2.5",
            assets = emptyList(),
            body = """
                ### English Changelog
                - Persistent KernelTask State Machine: atomically persists ReAct turns under `<filesDir>/tasks/` with Pause, Resume, Retry, Cancel, and cold-boot OS-kill recovery.
                - 3-Tier Execution Sandbox (`READ_ONLY`, `WORKSPACE_WRITE`, `FULL_ACCESS`) & deterministic ResultVerifier validating exports and stripping secret env vars.
                - GUI Kernel Control Center (`KernelControlBar`), interactive sandbox switcher, audit drawer, and recoverable task cards.
                - Workspace Artifact Registry + `[[wikilink]]` knowledge links + `app_flow` accessibility UI recipes.
                - Declarative Skill SDK Engine (`SkillSdkEngine.kt`) with pre-activation permission review + full 51-tool English parity (`74 / 74` tests passing).

                ### 中文更新日志
                - 持久化 KernelTask 任务状态机：在 `<filesDir>/tasks/` 原子持久化 ReAct 轮次与轨迹，支持暂停、无损恢复、重试、取消及杀后台重启恢复。
                - 三档执行沙箱（`READ_ONLY` / `WORKSPACE_WRITE` / `FULL_ACCESS`）与确定性结果校验器：防越权写入、子进程自动脱敏环境变量并二次校验导出文档。
                - GUI 执行控制中心（`KernelControlBar`）：实时沙箱切换器、审计日志流与断点恢复卡片。
                - 工作区产物注册表、`[[wikilink]]` 知识图谱与确定性 `app_flow` 无障碍微流程。
                - 声明式 Skill SDK 扩展引擎：支持 `.zip` / `drawork-skill.json` 安装与权限预审，全部 51 项工具全量英文化对齐（74/74 单测通过）。
            """.trimIndent()
        )
    )

    private fun composeBilingualBody(notesEn: String, notesZh: String): String {
        val sb = StringBuilder()
        if (notesEn.isNotBlank()) {
            sb.append("### English Changelog\n").append(notesEn.trim())
        }
        if (notesZh.isNotBlank()) {
            if (sb.isNotEmpty()) sb.append("\n\n")
            sb.append("### 中文更新日志\n").append(notesZh.trim())
        }
        return sb.toString()
    }

    /** Extracts clean single-language changelog notes from bilingual GitHub Release bodies. */
    fun extractLocalizedNotes(body: String, zh: Boolean): String {
        val normalized = body.replace("\r\n", "\n").trim()
        if (normalized.isBlank()) return ""

        val enHeader = Regex("""(?im)^#{2,4}\s*(English Changelog|English Release Notes|English)\s*$""")
        val zhHeader = Regex("""(?im)^#{2,4}\s*(中文更新日志|中文说明|中文)\s*$""")
        val footerHeader = Regex("""(?im)^#{2,4}\s*(Downloads & Integrity|Downloads|下载与校验)\s*$""")

        val enMatch = enHeader.find(normalized)
        val zhMatch = zhHeader.find(normalized)
        val footerMatch = footerHeader.find(normalized)

        fun sliceAfter(startMatch: MatchResult, allMarkers: List<Int>): String {
            val startIdx = startMatch.range.last + 1
            val endIdx = allMarkers.filter { it > startMatch.range.first }.minOrNull() ?: normalized.length
            return if (startIdx <= endIdx) normalized.substring(startIdx, endIdx).trim() else ""
        }

        val markers = listOfNotNull(enMatch?.range?.first, zhMatch?.range?.first, footerMatch?.range?.first)
        var picked = when {
            enMatch != null && zhMatch != null ->
                if (zh) sliceAfter(zhMatch, markers) else sliceAfter(enMatch, markers)
            enMatch != null -> sliceAfter(enMatch, markers)
            zhMatch != null -> sliceAfter(zhMatch, markers)
            else -> if (footerMatch != null) normalized.substring(0, footerMatch.range.first).trim() else normalized
        }
        if (picked.isBlank() && (enMatch != null || zhMatch != null)) {
            picked = if (enMatch != null) sliceAfter(enMatch, markers) else sliceAfter(zhMatch!!, markers)
        }
        return picked
            .replace(Regex("(?m)^#{1,4}\\s+"), "")
            .replace("**", "")
            .replace("`", "")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }

    private fun enrichEntriesWithFallback(entries: List<ReleaseLogEntry>, appendMissing: Boolean = false): List<ReleaseLogEntry> {
        val fallbackByVer = bundledFallbackReleases().associateBy { parseSemverParts(it.version).joinToString(".") }
        val enriched = entries.map { e ->
            val key = parseSemverParts(e.version).joinToString(".")
            val fb = fallbackByVer[key]
            val lacksRealChangelog = e.body.isBlank() || (
                e.body.contains("Recommended Phone Download", ignoreCase = true) &&
                    !e.body.contains("English Changelog", ignoreCase = true)
            )
            if (lacksRealChangelog && fb != null) e.copy(body = fb.body) else e
        }
        if (!appendMissing) return enriched
        val existingKeys = enriched.map { parseSemverParts(it.version).joinToString(".") }.toSet()
        val combined = enriched + bundledFallbackReleases().filter {
            parseSemverParts(it.version).joinToString(".") !in existingKeys
        }
        return combined.take(3)
    }

    /** Fallback parser for `releases/latest/download/update.json` (bypasses api.github.com rate limits). */
    fun parseUpdateJsonManifest(
        jsonStr: String,
        currentVersion: String,
        abi: String = primaryAbi(),
        nowMs: Long = System.currentTimeMillis()
    ): UpdateCheckResult {
        val root = JsonCodec.parseMap(jsonStr)
        val ver = HarnessCore.mapStr(root, "version").removePrefix("v").removePrefix("V").trim()
        if (ver.isBlank()) {
            return UpdateCheckResult(
                currentVersion = currentVersion,
                checkedAtMs = nowMs,
                recentReleases = bundledFallbackReleases(),
                error = "Invalid update.json manifest."
            )
        }
        val tag = HarnessCore.mapStr(root, "tag").ifBlank { "v$ver" }
        val title = HarnessCore.mapStr(root, "title").ifBlank { "Drawork v$ver" }
        val publishedAt = HarnessCore.mapStr(root, "publishedAt").take(10)
        val page = HarnessCore.mapStr(root, "page").ifBlank { "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$tag" }
        val notesEn = HarnessCore.mapStr(root, "notesEn").trim()
        val notesZh = HarnessCore.mapStr(root, "notesZh").trim()

        val assetList = ArrayList<ReleaseAssetInfo>()
        val shaMap = HashMap<String, String>()
        val rawAssets = root["assets"] as? Map<*, *>
        rawAssets?.values?.forEach { aRaw ->
            val am = aRaw as? Map<*, *> ?: return@forEach
            val name = HarnessCore.mapStr(am, "name").trim()
            val size = (am["size"] as? Number)?.toLong() ?: 0L
            val sha = HarnessCore.mapStr(am, "sha256").trim().lowercase()
            if (name.isNotBlank()) {
                val dl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$tag/$name"
                assetList += ReleaseAssetInfo(name = name, downloadUrl = dl, sizeBytes = size)
                if (sha.length == 64) shaMap[name] = sha
            }
        }

        val bodyFromManifest = composeBilingualBody(notesEn, notesZh)
        val latest = ReleaseLogEntry(
            tagName = tag,
            version = ver,
            name = title,
            body = bodyFromManifest,
            htmlUrl = page,
            publishedAt = publishedAt,
            prerelease = ver.contains('-'),
            assets = assetList
        )

        val recent = ArrayList<ReleaseLogEntry>()
        (root["recent"] as? List<*>)?.forEach { rRaw ->
            val rm = rRaw as? Map<*, *> ?: return@forEach
            val rv = HarnessCore.mapStr(rm, "version").removePrefix("v").trim()
            if (rv.isBlank()) return@forEach
            val rTag = HarnessCore.mapStr(rm, "tag").ifBlank { "v$rv" }
            val rBody = composeBilingualBody(
                HarnessCore.mapStr(rm, "notesEn"),
                HarnessCore.mapStr(rm, "notesZh")
            )
            recent += ReleaseLogEntry(
                tagName = rTag,
                version = rv,
                name = "Drawork v$rv",
                body = rBody,
                htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/$rTag",
                publishedAt = HarnessCore.mapStr(rm, "date").take(10),
                prerelease = rv.contains('-'),
                assets = if (rv == ver) assetList else emptyList()
            )
        }
        val mergedRecent = enrichEntriesWithFallback(
            if (recent.isNotEmpty()) recent else listOf(latest),
            appendMissing = recent.isEmpty()
        )
        val effectiveLatest = if (latest.body.isBlank()) {
            mergedRecent.firstOrNull { it.version == ver } ?: latest
        } else latest

        val pref = selectPreferredApkAsset(assetList, abi)
        val prefSha = if (pref != null) shaMap[pref.name].orEmpty() else ""
        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            hasUpdate = compareSemver(ver, currentVersion) > 0,
            latestRelease = effectiveLatest,
            recentReleases = mergedRecent,
            preferredAsset = pref,
            preferredSha256 = prefSha
        )
    }

    fun primaryAbi(): String = runCatching {
        Build.SUPPORTED_ABIS?.firstOrNull().orEmpty()
    }.getOrDefault("").ifBlank { System.getProperty("os.arch").orEmpty() }

    /** Normalizes tag/version strings like `v0.2.3-stable` -> `[0, 2, 3]`. */
    fun parseSemverParts(raw: String): List<Int> {
        val core = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (core.isBlank()) return listOf(0, 0, 0)
        return core.split('.').map { seg ->
            seg.takeWhile { it.isDigit() }.toIntOrNull() ?: 0
        }
    }

    /** Returns >0 when [latest] is strictly newer than [current]. */
    fun compareSemver(latest: String, current: String): Int {
        val a = parseSemverParts(latest)
        val b = parseSemverParts(current)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        return 0
    }

    fun selectPreferredApkAsset(
        assets: List<ReleaseAssetInfo>,
        abi: String = primaryAbi()
    ): ReleaseAssetInfo? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        val lowAbi = abi.lowercase()
        val preferFull = runCatching { com.dra.app.BuildConfig.IS_FULL_EDITION }.getOrDefault(false)
        return when {
            lowAbi.contains("x86_64") || lowAbi.contains("amd64") ->
                apks.firstOrNull { it.name.contains("x86_64", ignoreCase = true) }
                    ?: apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                    ?: apks.first()
            lowAbi.contains("arm64") || lowAbi.contains("aarch64") -> {
                val edMatch = if (preferFull) {
                    apks.firstOrNull { it.name.contains("full", true) && it.name.contains("arm64", true) }
                } else {
                    apks.firstOrNull { it.name.contains("lite", true) && it.name.contains("arm64", true) }
                }
                edMatch
                    ?: apks.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
                    ?: apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                    ?: apks.first()
            }
            else ->
                apks.firstOrNull { it.name.contains("universal", ignoreCase = true) }
                    ?: apks.firstOrNull { it.name.contains("arm64", ignoreCase = true) }
                    ?: apks.first()
        }
    }

    fun parseSha256Sums(rawText: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (line in rawText.lineSequence()) {
            val t = line.trim()
            if (t.isBlank()) continue
            val m = Regex("""^([A-Fa-f0-9]{64})\s+\*?(.+)$""").find(t) ?: continue
            val hash = m.groupValues[1].lowercase()
            val fname = m.groupValues[2].trim().substringAfterLast('/')
            if (fname.isNotBlank()) map[fname] = hash
        }
        return map
    }

    fun parseReleasesJson(
        jsonArrayStr: String,
        currentVersion: String,
        abi: String = primaryAbi(),
        shaSumsText: String = "",
        nowMs: Long = System.currentTimeMillis()
    ): UpdateCheckResult {
        val list = JsonCodec.parseList(jsonArrayStr)
        val entries = ArrayList<ReleaseLogEntry>()
        for (item in list) {
            val m = item as? Map<*, *> ?: continue
            if (HarnessCore.mapBool(m, "draft", false)) continue
            val tag = HarnessCore.mapStr(m, "tag_name").trim()
            if (tag.isBlank()) continue
            val ver = tag.removePrefix("v").removePrefix("V")
            val assetList = ArrayList<ReleaseAssetInfo>()
            (m["assets"] as? List<*>)?.forEach { aRaw ->
                val am = aRaw as? Map<*, *> ?: return@forEach
                val name = HarnessCore.mapStr(am, "name").trim()
                val url = HarnessCore.mapStr(am, "browser_download_url").trim()
                val size = (am["size"] as? Number)?.toLong() ?: 0L
                if (name.isNotBlank() && url.isNotBlank()) {
                    assetList += ReleaseAssetInfo(name = name, downloadUrl = url, sizeBytes = size)
                }
            }
            entries += ReleaseLogEntry(
                tagName = tag,
                version = ver,
                name = HarnessCore.mapStr(m, "name").ifBlank { tag },
                body = HarnessCore.mapStr(m, "body").trim(),
                htmlUrl = HarnessCore.mapStr(m, "html_url").ifBlank { RELEASES_WEB_URL },
                publishedAt = HarnessCore.mapStr(m, "published_at").take(10),
                prerelease = HarnessCore.mapBool(m, "prerelease", false),
                assets = assetList
            )
        }
        if (entries.isEmpty()) {
            return UpdateCheckResult(
                currentVersion = currentVersion,
                checkedAtMs = nowMs,
                recentReleases = bundledFallbackReleases(),
                error = "No published releases found."
            )
        }
        val enriched = enrichEntriesWithFallback(entries)
        val latest = enriched.firstOrNull { !it.prerelease } ?: enriched.first()
        val hasUpdate = compareSemver(latest.version, currentVersion) > 0
        val pref = selectPreferredApkAsset(latest.assets, abi)
        val sums = parseSha256Sums(shaSumsText)
        val prefSha = if (pref != null) sums[pref.name].orEmpty() else ""
        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            hasUpdate = hasUpdate,
            latestRelease = latest,
            recentReleases = enriched,
            preferredAsset = pref,
            preferredSha256 = prefSha
        )
    }

    fun fetchUpdates(currentVersion: String, abi: String = primaryAbi()): UpdateCheckResult {
        val nowMs = System.currentTimeMillis()
        var primaryError = ""
        val resp = PhoneHttp.call(
            rawUrl = RELEASES_API_URL,
            extraHeaders = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Drawork-Android/$currentVersion"
            ),
            connectTimeoutMs = 10_000,
            readTimeoutMs = 15_000,
            maxBytes = 512_000L
        )
        if (resp.ok && resp.text.isNotBlank()) {
            val parsed = runCatching {
                parseReleasesJson(resp.text, currentVersion = currentVersion, abi = abi, nowMs = nowMs)
            }.getOrNull()
            if (parsed != null && parsed.error.isBlank() && parsed.latestRelease != null) {
                val shaAsset = parsed.latestRelease.assets.firstOrNull {
                    it.name.equals("SHA256SUMS", ignoreCase = true) || it.name.equals("SHA256SUMS.txt", ignoreCase = true)
                }
                if (shaAsset == null) return parsed
                val shaResp = runCatching {
                    PhoneHttp.call(
                        rawUrl = shaAsset.downloadUrl,
                        extraHeaders = mapOf("User-Agent" to "Drawork-Android/$currentVersion"),
                        connectTimeoutMs = 8_000,
                        readTimeoutMs = 10_000,
                        maxBytes = 64_000L
                    )
                }.getOrNull()
                if (shaResp?.ok != true || shaResp.text.isBlank()) return parsed
                val sums = parseSha256Sums(shaResp.text)
                val sha = parsed.preferredAsset?.let { sums[it.name].orEmpty() }.orEmpty()
                return parsed.copy(preferredSha256 = sha)
            }
            primaryError = parsed?.error ?: "Parse error"
        } else {
            primaryError = resp.err.ifBlank { "HTTP ${resp.code}" }
        }

        // Fallback via GitHub release static download (`update.json`), avoiding api.github.com shared-IP 403 rate limits.
        val manifestResp = runCatching {
            PhoneHttp.call(
                rawUrl = UPDATE_JSON_URL,
                extraHeaders = mapOf("User-Agent" to "Drawork-Android/$currentVersion"),
                connectTimeoutMs = 10_000,
                readTimeoutMs = 15_000,
                maxBytes = 256_000L
            )
        }.getOrNull()
        if (manifestResp?.ok == true && manifestResp.text.isNotBlank()) {
            val manifestParsed = runCatching {
                parseUpdateJsonManifest(manifestResp.text, currentVersion = currentVersion, abi = abi, nowMs = nowMs)
            }.getOrNull()
            if (manifestParsed != null && manifestParsed.error.isBlank() && manifestParsed.latestRelease != null) {
                return manifestParsed
            }
        }

        return UpdateCheckResult(
            currentVersion = currentVersion,
            checkedAtMs = nowMs,
            recentReleases = bundledFallbackReleases(),
            error = primaryError.ifBlank { "Update check failed." }
        )
    }
}
