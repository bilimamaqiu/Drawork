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
            tagName = "v1.2.0",
            version = "1.2.0",
            name = "Drawork v1.2.0",
            publishedAt = "2026-12-28",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v1.2.0",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Full Security, Privacy & Reliability Audit Closure (P0 / P1 / P2)**:
                  - Hardened `SkillSdkEngine` (fail-closed `_state.json`, strict `declaredPerms`), `Drule` (opt-in notification sync default OFF, stripped LLM-emitted `sentinel` cards, atomic `0600` `.bak` persistence, workspace-pinned Sentinel execution, OTP/visibility/secret redaction), `SandboxPolicy` (canonical path normalization, missing sensitive paths), `ByokStore` (decrypt-failure write guard), `CrashGuard` (pre-write redaction), `PhoneUseVirtualDisplay` (UID pinning, zero shell-injection chars), `FileProvider` (scoped paths), and every embedded `WebView` (strict CSP, deny-all interception, `onRenderProcessGone`).
                  - Refactored `Drule` onto the main **`AgentHarness`** (native tool-calling + 11 `drule_*` tools + multimodal images + relevance-ranked memory + full multi-turn history) and added a dedicated **Drule Backend & Model Switcher** strictly inside `Atelier -> Compute`.
                  - Upgraded to **`compileSdk = 36`** (keeping `targetSdk = 35`) with genuine Android 16+ **Live Updates** (`Notification.ProgressStyle`, `setRequestPromotedOngoing`, `shortCriticalText`, `ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`, `IMPORTANCE_DEFAULT` channel `dra_local_run_v2`, real `ongoing=true` test action), removed fabricated OEM Bundle keys, and honored the Dynamic Island master toggle.
                  - Fixed Group Chat `Group [Beta]` header clipping, `druleBridgeAuthorized` opt-in switch, draft preservation, double status bar padding, `MarkdownView` multi-backtick & `~~~` fences, `Thread` per-session keys, `VideoDeconEngine` EN parity, `DocParserEngine` self-closing XLSX cells, and `VoiceTts`/`OfflineAsr` redirect & `Content-Range` guards.

                ### 中文更新日志
                - **全量 P0 / P1 / P2 审计加固与架构升级**：
                  - 安全与数据层：`SkillSdkEngine` fail-closed 默认禁用未审技能；`Drule` 通知抓取改为默认关闭、`fromMap` 剥离 LLM 伪造 `sentinel` 审批卡、`0600` 原子 `.bak` 落盘、审批锁定冻结时工作区与敏感脱敏；补齐 `SandboxPolicy` 规范化路径与敏感目录拦截、`ByokStore` 解密失败防覆盖、`CrashGuard` 落盘前脱敏、`PhoneUseVirtualDisplay` UID 绑定与防注入、收缩 `FileProvider` 根目录并全面加固内嵌 `WebView`。
                  - **`Drule` 接入主 `AgentHarness` 与专属模型切换**：BYOK 对话升级为原生工具调用 + 11 个 `drule_*` 工具 + 多模态识图 + 相关性记忆召回与多轮历史；在「**手账 → 算力**」内新增 Drule 专属后端与模型切换器（不污染主聊天默认模型）。
                  - **原生 Android 16+ 实况通知 / 灵动岛升级**：升级 **`compileSdk = 36`**（保留 `targetSdk = 35`），接入原生 `Notification.ProgressStyle`、`setRequestPromotedOngoing`、`shortCriticalText` 与系统推广通知权限跳转；迁移至 `dra_local_run_v2` 通道，移除虚构厂商 Bundle 键，设置页提供真实 `ongoing=true` 实况测试。
                  - **UI 与核心体验修复**：修复群聊 `群聊 [Beta]` 裁切、双重状态栏留白、草稿丢失与 `druleBridgeAuthorized` 默认关闭开关；修复 `MarkdownView` 多反引号与 `~~~` 代码块、视频拆解英文汉化遗漏、XLSX 自闭合单元格与离线语音/TTS 重定向及 `Content-Range` 校验。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v1.1.0",
            version = "1.1.0",
            name = "Drawork v1.1.0",
            publishedAt = "2026-12-27",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v1.1.0",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Drule Proactive Personal Assistant (`Beta`)** with centered true-alpha 3D matte ceramic Lantern-Bot, 5-tab Atelier Workbench, quiet notification inbox, Sentinel approvals & exact reminders.
                - **Multi-Backend Group Chat (`Beta`)** unifying Codex, DSH, Antigravity & Drule on a shared `#seq` timeline with diff-only output cards.
                - **Live Quota Windows & Global IME Auto-Scroll** across Codex monthly and Antigravity 5h / weekly meters.

                ### 中文更新日志
                - **Drule 个人主动助理（Beta）**：居中悬浮真透明 3D 哑光陶瓷小灯灵、五栏手账工作台、静默收件箱、Sentinel 审批与准点提醒。
                - **多模型协同群聊（Beta）**：打通 Codex / DSH / Antigravity / Drule 统一 `#seq` 记忆与真实 diff 折叠汇总。
                - **官方实时额度窗口与全局键盘自动贴底**：上线 Codex 月额度与 Antigravity 5h / 周额度窗口。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v1.0.3",
            version = "1.0.3",
            name = "Drawork v1.0.3",
            publishedAt = "2026-12-26",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v1.0.3",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **New Interactive AI-to-User Question Module (`AskUserQuestionCard.kt`, `UserQuestionModels.kt`, `AgentLoop.kt`, `OfficialBackendWarmPool.kt`)**:
                  - Added a docked native Compose question card supporting single-select, multi-select, option descriptions, Recommended badges, custom & secret free-text replies, multi-question wizard steps, and collapse-to-pill across both Drawork's native `ask_user` tool and official CLI backends (`codex app-server` `item/tool/requestUserInput`, DSH `question/request`, `agy` `ask_user_question`).
                - **Comprehensive 115-Item Stability, Security & Lifecycle Overhaul (28 P0 + 52 P1 + 35 P2)**:
                  - **Multi-Backend & PRoot**: Fixed permanent per-session cancellation after Stop (`clearExactAbort`), atomic PRoot symlink/wrapper updates (`prootSetupLock`), DSH `session.status=idle` premature completion, warm-pool blocking queues & idle reaper, stdin >64 KB pipe deadlock, `agy` error termination, and tar PAX/truncation parsing.
                  - **Android Services, Phone-use & Lifecycle**: Removed `directBootAware` crash on `DraAccessibilityService`, declared `rikka.shizuku.ShizukuProvider`, fixed `LocalRunService` foreground/broadcast stop/WakeLock leaks, `SessionStore.flushNow()` stale overwrite, `PhoneUseVirtualDisplay` Shizuku `TX_DESTROY` & overlay pause/stop/confirmation gates, per-session attachments, and all 4 `WebView` `onRenderProcessGone` handlers.
                  - **Kernel, Tools & Security**: Single-GIL-safe CPython timeout handling, `.env` self-heal & `walkFiles` isolation, encrypted MCP headers, `TurnCheckpointStore` binary Base64 rollback, FUSE-safe `FileNode.moveTo`, `SandboxPolicy` token/path checks & `git clone` SSRF guard, `JsonCodec`/`evalCalc` depth caps, and bounded PDF/directory memory caps.
                  - **Compose UI & Packaging**: Fixed 4 duplicate `LazyColumn` keys, `RGB_565` bounded share exports, `BuiltinWavRecorder` concurrency, UI safety gate bypasses, upgraded CameraX `1.3.4 -> 1.4.1` (16KB ELF alignment for `libimage_processing_util_jni.so`), stripped unused 32-bit `.so` ABIs (`-17.9 MB`), and removed dead `dsh_minimal.zip` (`-3.42 MB`).

                ### 中文更新日志
                - **新增「AI 对用户交互式提问」模块（`AskUserQuestionCard.kt`、`UserQuestionModels.kt`、`AgentLoop.kt`、`OfficialBackendWarmPool.kt`）**：
                  - 在聊天输入区上方与任务面板新增原生交互式提问卡片，完整支持单选/多选卡片、选项说明、推荐徽标、自定义/私密输入、多题步骤导航与折叠收起，全面打通 Drawork 原生 `ask_user` 工具及三家官方 CLI 后端（Codex `item/tool/requestUserInput`、DSH `question/request`、`agy` `ask_user_question`）。
                - **全量 115 项稳定性、安全与生命周期专项修复（28 项 P0 + 52 项 P1 + 35 项 P2）**：
                  - **多后端与 PRoot**：根治按一次「停止」永久废掉该会话官方后端、PRoot 并发更新符号链接/脚本竞争、DSH `session.status=idle` 提前空回复、热池丢帧与空闲回收、stdin 超 64KB 死锁、`agy` 错误干等、Tar PAX 偏移与截断校验。
                  - **Android 生命周期与 Phone-use**：移除无障碍 Direct-Boot 重启必崩、补齐 `ShizukuProvider`、修复 `LocalRunService` 前台服务/广播停止与锁泄漏、`SessionStore` 并发旧快照覆盖、虚拟屏浮窗暂停/停止/高危确认、`WebView` `onRenderProcessGone` 全覆盖与按会话隔离待发附件。
                  - **内核、工具链与安全**：CPython 单 GIL 安全超时保护、彻底封堵 `.env` 自愈与检索泄漏、MCP 鉴权头 KeyStore 加密、二进制文件 Base64 检查点无损回滚、大小写改名防删源文件、`git clone` SSRF 防护、`JsonCodec`/`evalCalc` 深度防栈溢出与内存上限收敛。
                  - **Compose UI 与构建打包**：修复 4 处 `LazyColumn` 重复 Key 闪退、导出长图 OOM、录音并发双释放与 UI 安全门禁绕过；升级 CameraX 至 `1.4.1`（`libimage_processing_util_jni.so` 达 16KB 页对齐）、剔除泄漏的 32 位 `.so`（通用包直降 ~17.9 MB）并移除 3.42 MB 废弃 `dsh_minimal.zip`。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v1.0.2",
            version = "1.0.2",
            name = "Drawork v1.0.2",
            publishedAt = "2026-12-24",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v1.0.2",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Fixed Codex GPT-6 Code Execution Environment Failure (`LinuxContainerEngine.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendInstallers.kt`, `stage-full-backends.*`)**:
                  - Bundled and extracted `bin/codex-code-mode-host` (required by GPT-6 models such as `gpt-6-luna` / `gpt-6.3-astra` with `tool_mode: code_mode_only`), `codex-path/rg`, and `codex-package.json` in both **Full** (zero-copy PRoot bind-mount at `/usr/local/lib/codex/`) and **Lite** editions, with automatic self-healing for existing Lite installs.
                  - Added live step parsing for `dynamicToolCall`, `webSearch`, `collabAgentToolCall`, `subAgentActivity`, and `imageGeneration` items, exported `SHELL=/bin/bash` inside PRoot, and prevented Android PRoot `bubblewrap` failures in `READ_ONLY` mode via `approvalPolicy="untrusted"` + auto-decline.
                - **Fixed DSH & Antigravity (`agy`) Multi-Backend Execution Issues (`LinuxContainerEngine.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`)**:
                  - Injected `sandbox-policy` (`DSH_PERMISSION_MODE ?? 'danger-full-access'`) and lowered `startupWaitMs` (`5000ms` → `600ms`) in DSH's `sdk/cordis.patch.yml`, forwarded `reasoningEffort` to DSH `initialize`, and raised warm-init timeouts (`Codex 25s`, `DSH 35s`) to prevent false-timeout double cold boots.
                  - Fixed `agy` under default Guarded (`WORKSPACE_WRITE`) mode inside PRoot by passing `--dangerously-skip-permissions` (filesystem confined to `/workspace`) and injecting the workspace path on the first warm turn.
                - **Auto Startup Pre-Warm & Polished Warmup Status Card (`AppState.kt`, `AppStateBackendsExtensions.kt`, `ThreadLiveTurnCards.kt`, `Thread.kt`)**:
                  - Automatically pre-warms the landing session's active signed-in official backend right at app launch and on session switch so the first message no longer absorbs a ~20–30s cold boot.
                  - Added an animated gradient-bordered **Runtime Warmup / Debian Linux Init Card** with 3-stage progress (`Linux -> Engine -> Ready`), live timer, one-tap retry, and smooth 2.6s auto-collapse once ready, plus cold-start phase labels inside active turn cards.

                ### 中文更新日志
                - **修复 Codex GPT-6 报「代码执行环境启动失败」无法读写工作区/创建文件（`LinuxContainerEngine.kt`、`OfficialBackendWarmPool.kt`、`stage-full-backends.*`）**：
                  - Lite 与 Full 双版均补齐 `@openai/codex` 完整目录布局中的 **`bin/codex-code-mode-host`**（GPT-6 系列 `gpt-6-luna` / `gpt-6.3-astra` 的 `code_mode_only` 必选 V8 宿主）、`codex-path/rg` 与 `codex-package.json`（Full 版经 PRoot 零拷贝挂载到 `/usr/local/lib/codex/`，旧版 Lite 用户自动静默补齐）。
                  - 补齐 `dynamicToolCall` / `webSearch` / `collabAgentToolCall` / `imageGeneration` 等新工具步骤展示；PRoot 全局补齐 `SHELL=/bin/bash`；修复只读模式下触发内置 `bubblewrap` 报错的问题。
                - **同步修复 DSH 与 Antigravity (`agy`) 多后端工具与超时问题（`LinuxContainerEngine.kt`、`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`）**：
                  - 为 `dsh --profile sdk` 自动写入 `sandbox-policy`（`DSH_PERMISSION_MODE ?? 'danger-full-access'`），彻底解决 PRoot 下无 `bwrap`/Landlock 导致工具被拦问题；将 `startupWaitMs` 从 `5000ms` 降至 `600ms`、透传思考深度 `reasoningEffort`，并放宽 Codex (`25s`) / DSH (`35s`) 冷启动超时避免误杀触发二次冷启。
                  - 修复 `agy` 在默认「守护」模式下跑终端命令被非交互审批拦住的问题，并在热进程首轮补全 `/workspace` 工作区提示。
                - **启动自动预热与全新高颜值 Linux / 后端预热状态卡片（`AppState.kt`、`AppStateBackendsExtensions.kt`、`ThreadLiveTurnCards.kt`、`Thread.kt`）**：
                  - 打开 App 及切换会话时立即在后台预热当前活跃的已登录官方后端（Full 版解压完 Debian 后自动衔接预热），消除首条消息干等 20–30 秒冷启动的痛点。
                  - 新增渐变边框 + 品牌呼吸光环的 **Linux / 后端运行环境预热提示卡片**（三段进度：`1. Linux 环境 → 2. 引擎进程 → 3. 协议就绪`、实时计时与一键重试，就绪变绿后 2.6 秒丝滑收起），且提前发消息时执行卡片同步提示冷启动阶段。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v1.0.1",
            version = "1.0.1",
            name = "Drawork v1.0.1",
            publishedAt = "2026-12-24",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v1.0.1",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Fixed Antigravity (`agy`) Message Sending Failure (#12, `OfficialBackendWarmPool.kt`, `OfficialBackendModels.kt`)**:
                  - Fixed `buildAgyStreamInputLine()` emitting `"type": "user"` instead of `agy 1.6.0`'s required **`"event": "user"`** (`{"event":"user","message":{"role":"user","content":"..."}}`), resolving `Antigravity failed (rc=1): stream input message is missing the "event" field` across warm multi-turn sessions.
                  - Added automatic fallback from the warm `agy` worker back to one-shot `agy -p -` whenever a `stream input` protocol error occurs before any reply text is emitted, and aligned `step_update` parsing with `agy 1.6.0`'s `"state": "DONE"`, `thinking_delta`, and step-level `usage`.
                - **Live Per-Account Model Sync Across All 3 Official Backends (`OfficialBackendAuth.kt`, `OfficialBackendWarmPool.kt`, `OfficialBackendModels.kt`, `AppStateBackendsExtensions.kt`, `ComposerBar.kt`)**:
                  - **`agy`**: Raised `agy models` timeout (`15s` → `45s`) for Android PRoot and upgraded `parseAntigravityModelsOutput()` to parse real tab-separated `<model_id>\t<Display Name>` lines verbatim for all models unlocked on the user's account.
                  - **`Codex`**: Added live `codex app-server` **`model/list`** JSON-RPC query (with `models_cache.json` and `/v1/models` fallback) so signed-in ChatGPT/OpenAI accounts sync their real unlocked models immediately.
                  - **`DSH` & Model Picker UX**: Removed hardcoded `official_catalog` fake fallback lists across all 3 backends (preserving previously synced live account models when offline), added a one-tap **Refresh** button inside the in-chat model picker, and auto-refreshes empty or legacy hardcoded model lists on open.

                ### 中文更新日志
                - **修复 Antigravity (`agy`) 后端无法发消息（Issue #12，`OfficialBackendWarmPool.kt`、`OfficialBackendModels.kt`）**：
                  - 修正 `buildAgyStreamInputLine()` 错发 `"type": "user"` 的协议缺陷，改为 `agy 1.6.0` 要求的 **`"event": "user"`**（`{"event":"user","message":{"role":"user","content":"..."}}`），彻底根治 `Antigravity failed (rc=1): stream input message is missing the "event" field` 报错并恢复多轮常驻热复用。
                  - 补齐热进程 `stream input` 协议错误且尚无正文输出时自动回落一次性 `agy -p -` 的兜底通路，并补齐 `step_update` 对 `"state": "DONE"`、`thinking_delta` 与分步用量的解析。
                - **三家官方后端全面改为按用户真实账户实时同步可用模型（`OfficialBackendAuth.kt`、`OfficialBackendWarmPool.kt`、`OfficialBackendModels.kt`、`AppStateBackendsExtensions.kt`、`ComposerBar.kt`）**：
                  - **`agy`**：将 Android PRoot 下 `agy models` 超时由 `15s` 提升至 `45s`，重写 `parseAntigravityModelsOutput()` 精准解析原版 `<model_id>\t<显示名>`，原样呈现当前登录 Google 账号实际解锁的全部模型。
                  - **`Codex`**：新增经 `codex app-server` 实时调用 **`model/list`** JSON-RPC 拉取当前 ChatGPT/OpenAI 账号真实可用模型（并兼容 `models_cache.json` 与 API `/v1/models`）。
                  - **`DSH` 与聊天选模弹窗**：三家后端全面移除写死假模型兜底目录（离线时保留上次同步的真实账号列表），聊天选模弹窗新增一键「刷新模型」按钮，打开时检测到空列表或旧版写死目录自动向当前账号重新同步。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v1.0.0",
            version = "1.0.0",
            name = "Drawork v1.0.0 — Official Release",
            publishedAt = "2026-12-23",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v1.0.0",
            assets = emptyList(),
            body = """
                ### English Changelog — Official 1.0.0 Major Release
                - **Drawork `1.0.0` General Availability Milestone**: Marks Drawork's first official stable `1.0.0` release — a production-hardened dual-core Android AI workspace uniting the native **Drawork Execution Kernel** (CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX + 52 local tools + Dual Phone-use) with **3 isolated persistent-warm official CLI backends** (`OpenAI Codex`, `DeepSeek DSH`, and `Google Antigravity agy`) behind a zero-terminal native Jetpack Compose UI (`Lite` & `Full All-in-One` signed editions, `Apache-2.0` + `NO CLAUDE` Addendum).
                - **Smart Round-Aware Circuit Breaker & Graceful Tool-less Wrap-Up (`AgentLoop.kt`, `AppState.kt`)**:
                  - Replaced the rigid per-tool-call `consecutiveErrors >= 5` abort (which falsely tripped whenever 5 parallel exploration calls failed in a single round) with round-aware stall detection: triggers only after **5 consecutive all-failed rounds** or **3 consecutive rounds repeating the same `(tool, error)` signature**, resetting immediately whenever any tool succeeds.
                  - When triggered, automatically performs a single **tool-less wrap-up turn** so the assistant summarizes completed progress, explains the concrete tool error, and proposes next steps instead of dumping a raw English interruption banner; non-network errors no longer misreport `"网络波动"`.
                - **Streamlined Verification, Fast CI & Core On-Device Smoke (`DraworkSmokeAndroidTest.kt`, `DraworkBenchmarkAndroidTest.kt`, `.github/workflows/{ci,release-apk}.yml`)**:
                  - Separated the 3 fast core on-device smoke checks (UI launch + bilingual switch, hardware `AndroidKeyStore`, `AccessTier` gates) from opt-in 20/30-benchmark suites (`DraworkBenchmarkAndroidTest`), keeping manual benchmark triggers in-app while accelerating routine verification.
                  - `Release APK` defaults `run_tests=true` with a fail-closed target-SHA `Android CI` check before packaging, and `Android CI` runs JaCoCo threshold checks on PRs and manual dispatches.

                ### 中文更新日志 — 1.0.0 正式版里程碑
                - **Drawork `1.0.0` 正式版发布**：标志着 Drawork 迈入首个生产级 **`1.0.0` 正式版**——集原生端侧执行内核（CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX 离线语音 + 52 项本地工具 + 双擎 Phone-use）与 **3 路常驻热进程池官方 CLI 后端**（`OpenAI Codex`、`DeepSeek DSH`、`Google Antigravity agy`）于一体，全原生 Jetpack Compose 零终端黑框交互，提供 **`Lite` 轻量版**与 **`Full` 全离线内置版**正式签名包（`Apache-2.0` + `NO CLAUDE` 附加条款）。
                - **重构智能熔断器与自动无工具收尾总结（`AgentLoop.kt`、`AppState.kt`）**：
                  - 告别旧版按单次工具调用累计 5 次即硬中断的误杀问题（单轮并发探查 5 个工具失败不再当场熔断），升级为**按「连续整轮全失败（5 轮）」或「连续 3 轮重复相同错误签名」**才触发保护，任一工具成功即清零。
                  - 触发保护后自动发起一次**无工具收尾总结**，让模型直接清晰汇报已完成进展、具体失败工具与原因及下一步建议，彻底告别突兀的英文硬中断弹窗；同步修正非网络错误不再误报「网络波动」。
                - **研发提速、精简重复跑分与保留核心真机冒烟（`DraworkSmokeAndroidTest.kt`、`DraworkBenchmarkAndroidTest.kt`、`.github/workflows/{ci,release-apk}.yml`）**：
                  - 将 20/30 项基准跑分拆至按需运行的 `DraworkBenchmarkAndroidTest`，`DraworkSmokeAndroidTest` 专注高频必跑的 3 项真机核心冒烟（UI 双语热切、硬件 KeyStore、权限闸门），App 自检页手动入口完整保留。
                  - `Release APK` 流水线默认开启 `run_tests=true` 并在打包前强制核验目标 SHA 的 `Android CI` 通过；`Android CI` 在 PR 与手动触发时执行 JaCoCo 覆盖率门禁。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.3.5",
            version = "0.3.5",
            name = "Drawork v0.3.5",
            publishedAt = "2026-12-23",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.3.5",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Persistent Warm Official Backend Pool & 8.5x Faster Responses (`OfficialBackendWarmPool.kt`, `OfficialBackendEngine.kt`, `LinuxContainerEngine.kt`)**:
                  - Replaced per-turn cold CLI launches with persistent warm stdio servers across all 3 official backends: **DeepSeek DSH** (`dsh --profile sdk` JSON-RPC 2.0, hardware-measured end-to-end drop from `8.7–10.1s` to **`1.05s`**), **OpenAI Codex** (`codex app-server` JSON-RPC 2.0 with live token-by-token `item/agentMessage/delta` streaming and `threadId` reuse), and **Google Antigravity** (`agy --input-format stream-json --output-format stream-json --disable-slash-commands` keeping the Go Language Server warm across turns).
                  - Added automatic background pre-warming on backend switch and session open, end-to-end reasoning effort pass-through (`思考:低/中/高` → Codex `effort` / `-c model_reasoning_effort` & `agy --effort`), resolved-binary path caching, lightweight workspace snapshots, 5-minute idle worker auto-reap, and automatic one-shot CLI fallback.
                - **Per-Message Frozen Backend Icons (`SessionStore.kt`, `ThreadMessageCards.kt`, `ThreadLiveTurnCards.kt`, `AppStateChatExtensions.kt`)**:
                  - Persisted `backendId` and `modelLabel` on every `ChatMessage` (and locked active turn metadata in `SessionLiveState`) so switching the session's active backend only changes future sends and never mutates icons of earlier bubbles; legacy messages auto-infer their original backend/model from persisted turn steps.
                - **Antigravity (`agy v1.6.0`) Protocol, Zero-EPERM Mode & Stale Failure Banner Fixes (`OfficialBackendModels.kt`, `KernelTaskStore.kt`, `Thread.kt`)**:
                  - Updated `parseUnifiedStreamJsonLine` for `agy 1.6.0` `"event"` stream-json schema (`init`, `text_delta`, `thinking_delta`, deduplicated `step_update`, nested `result` + `conversation_id` + `status` + `usage`), switched Android `agy` modes away from `--mode auto` / `--sandbox` (`EPERM`) to `--mode plan` / `--mode accept-edits --dangerously-skip-permissions`, and stripped raw NDJSON/startup warning lines from fallback output.
                  - Fixed stale `KernelTask` failure banner (`任务失败 · 第 0 步`) lingering across newer successful turns (`supersedePriorRecoverable` + latest-task-only check + real `lastError` subtitle), and cleared transient Codex `Reconnecting...` notices on `turn.completed` with real usage capture (`159 / 159` unit tests passing, JaCoCo `harness 61.20%` & `data/local 72.40%`, `0`-error Lint).

                ### 中文更新日志
                - **三端官方常驻热进程池与 8.5 倍提速（`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`、`LinuxContainerEngine.kt`）**：
                  - 彻底告别每发一句都冷启一次 CLI：全面升级三家官方常驻 stdio 热引擎——**DeepSeek DSH**（`dsh --profile sdk` JSON-RPC 2.0，真机端到端耗时由 `8.7–10.1s` 降至 **`1.05s`**）、**OpenAI Codex**（`codex app-server` 支持 `item/agentMessage/delta` 逐字真流式输出与会话线程复用）、**Google Antigravity**（`agy --input-format stream-json --output-format stream-json --disable-slash-commands` 常驻免重复冷启 Go Language Server）。
                  - 切换后端或打开历史会话时自动后台静默预热；底栏「思考:低/中/高」全链路透传至 Codex 与 `agy`；缓存二进制路径并收紧发前工作区快照开销；5 分钟空闲自动回收并保留一次性 CLI 自动兜底。
                - **按消息永久固定后端图标与模型名（`SessionStore.kt`、`ThreadMessageCards.kt`、`ThreadLiveTurnCards.kt`、`AppStateChatExtensions.kt`）**：
                  - 每条 `ChatMessage` 独立持久化 `backendId` 与 `modelLabel`（流式阶段同步锁定当前轮后端），切换后端仅影响接下来发出的会话，不再连带篡改上方历史回复图标；升级前旧消息按步骤记录自动反推原后端并固定。
                - **修复 `agy v1.6.0` 原始 JSON / `EPERM` 警告与 Codex 滞留报错红条（`OfficialBackendModels.kt`、`KernelTaskStore.kt`、`Thread.kt`）**：
                  - 完整适配 `agy 1.6.0` 的 `"event"` 协议（`init` / `text_delta` / `thinking_delta` / `step_update` / 嵌套 `result` 与真实 Token 用量），Android 全路径改用 `--mode plan` / `--mode accept-edits --dangerously-skip-permissions` 消除 user namespace `EPERM` 警告，并禁止原始 NDJSON 与启动警告漏入聊天气泡。
                  - 修复旧失败任务导致后续 Codex / `agy` 正常回复仍常驻「任务失败 · 第 0 步」红条的问题（仅展示最新一轮可恢复任务，新轮启动或成功后自动作废旧失败项，并直接展示真实错误摘要），同步修复 Codex 瞬态重连事件在 `turn.completed` 后误报失败的问题（`159 / 159` 单测全绿，JaCoCo `harness 61.20%` / `data/local 72.40%`，`0` 错误 Lint）。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.3.4",
            version = "0.3.4",
            name = "Drawork v0.3.4",
            publishedAt = "2026-12-22",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.3.4",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **License Upgrade (`Apache-2.0-NC-1.0`) & 4-Engine Scope**: Adopted `LICENSE-NO-CLAUDE` / `NOTICE` addendum alongside `Apache-2.0` and removed Claude Code backend & Anthropic/Claude branding (retaining Drawork Kernel + 3 isolated official CLI backends: Codex, DSH, agy).
                - **Genuine DSH CLI & PRoot Overhaul**: Real `dsh --profile headless --json` execution with per-turn provider/model overlay (`deepseek-account` vs `deepseek-official`), accurate permission presets (`read-only` / `workspace-write` / `danger-full-access` + `--approval-policy never`), real reported token usage, fail-closed PRoot atomic staging swap, `/workspace` path mapper, and unbound host `/Download`.
                - **Reliability, Security, UI & CI Gates**: Stop text preservation + process-tree cancellation, `SessionStore` auto-rebuild, 3-tier `MemoryStore` isolation + redaction, `UsageFact` transparency, opt-in LAN HTTP & Downloads mirror toggles, `WirelessAdbEngine` RSA fix, `DraTheme -> MaterialTheme` bridge, WCAG AA contrast fixes, `154 / 154` tests, enforced JaCoCo gates (`harness >= 60%`, `data/local >= 65%`), and `0`-error Android Lint.

                ### 中文更新日志
                - **协议升级（`Apache-2.0-NC-1.0`）与 4 引擎聚焦**：基于 `Apache-2.0` 附加 `LICENSE-NO-CLAUDE` / `NOTICE` 声明并移除 Claude Code 后端与 Anthropic/Claude 预设（保留 Drawork 原生核 + Codex / DSH / agy 三路官方 CLI 后端）。
                - **真实 DSH CLI 发消息闭环与 PRoot 加固**：升级真实 `dsh --profile headless --json` 执行与按轮 `deepseek-account` / `deepseek-official` 补丁路由、准确权限预设与真实 Token 回采，容器改为原子切换、`/workspace` 映射并移除宿主 `/Download` 挂载。
                - **可靠性、安全、UI 与 CI 门禁全量闭环**：停止保留正文与进程树级联终止、`SessionStore` 索引自愈、三层记忆隔离与脱敏、`UsageFact` 透明统计、局域网明文 HTTP 与公开下载镜像开关、无线 ADB RSA 溢出修复、`MaterialTheme` 桥接与 WCAG 对比度修复、`154 / 154` 单测全绿、JaCoCo 强制门槛与零错误 Android Lint。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.3.3",
            version = "0.3.3",
            name = "Drawork v0.3.3",
            publishedAt = "2026-12-19",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.3.3",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Fail-Closed Backend Install & Strict Online API Key Verification (`OfficialBackendEngine.kt`, `LinuxContainerEngine.kt`)**:
                  - Fixed always-true `installed = rc == 0 || stagedPath.isNotBlank()` on `agy` and `Claude Code` installers plus missing `--version` exit-code verification in Linux PRoot installs.
                  - Enforced strict online fail-closed verification across all 4 backends (`Codex`, `DSH`, `agy`, `Claude Code`) before saving API keys or marking `signedIn = true` (distinguishing HTTP 401/403 invalid keys vs network/proxy failures; removed `|| rc == 0` false success on `agy` OAuth code completion).
                - **Zero-Duplication Streaming Reasoning & Honest CLI Error Handling (`OfficialBackendEngine.kt`, `AppStateChatExtensions.kt`)**:
                  - Fixed O(N^2) cumulative reasoning duplication (`emitReasoningIncrement` streams only newly appended slices) and deduplicated step callbacks.
                  - Non-zero CLI exits (`rc != 0`) no longer promote raw `stderr` as assistant reply content, and external CLI turns now transition `KernelTaskStore` cleanly to `COMPLETED`/`FAILED`.
                - **Authentic Monochrome Notification Icon & Zero Multi-Session Cross-Talk (`DynamicIslandBridge.kt`, `LocalRunService.kt`, `AppStateBackendsExtensions.kt`, `res/drawable-*/ic_stat_drawork.png`)**:
                  - Extracted a pixel-faithful pure-white transparent silhouette of Drawork's official ribbon-`D` logo (`ic_stat_drawork`) across `mdpi`–`xxxhdpi` to replace `R.mipmap.ic_launcher`.
                  - Replaced global static `LocalRunService` state with per-session `sessionNotices` isolation (`stopSession`), added `turnId + turnGen` guards across all turn callbacks, and stripped transient auth/error notices from `buildBackendConversationBridge`.
                - **DSH & Backend Credential Vault Hardening (`OfficialBackendEngine.kt`, `SandboxPolicy.kt`, `PhoneUseVirtualDisplay.kt`)**:
                  - Unified backend secret storage onto `ByokVaultCrypto` (`AndroidKeyStore` AES-256-GCM `v1:` envelope, fail-closed memory-only fallback), stopped persisting transient `deviceAuthUrl` (`?token=...`) / `deviceAuthCode` into `backends_state.json` (`0600`), and added backend credential stores to `SandboxPolicy`.

                ### 中文更新日志
                - **修复 `agy`/`claude` 安装恒真与 4 端 API Key 登录假成功（`OfficialBackendEngine.kt`、`LinuxContainerEngine.kt`）**：
                  - 根治 `installed = rc == 0 || stagedPath.isNotBlank()` 恒真缺陷与 Linux 内置安装丢弃 `--version` 退出码的问题，必须真实自检 `rc == 0` 才标记已安装。
                  - 全部 4 家官方后端（`Codex / DSH / agy / Claude`）API Key 登录改为严格在线 fail-closed 验真，明确区分 `401/403` 无效 Key 与网络/代理故障，验证未通过绝不落盘 Key 或误标已登录；同步移除 `agy` 授权码校验 `|| rc == 0` 假成功。
                - **根治流式思考重复爆炸与外部 CLI 非零退出假成功（`OfficialBackendEngine.kt`、`AppStateChatExtensions.kt`）**：
                  - 新增增量切片派发 `emitReasoningIncrement`，彻底修复 `agy/claude/codex` 每行重复重发整段累计思考导致的 O(N^2) 重复与步骤重复刷屏。
                  - 外部 CLI 返回 `rc != 0` 时不再把原始 `stderr` 冒充为正常回复正文，并补齐外部 CLI 轮次的 `KernelTaskStore` 终态流转。
                - **自有 Logo 单色通知小图标与多会话并发零串话（`DynamicIslandBridge.kt`、`LocalRunService.kt`、`AppStateBackendsExtensions.kt`）**：
                  - 直接从 Drawork 官方 Logo 原图提取 `mdpi`–`xxxhdpi` 五档纯白透明轮廓 `ic_stat_drawork.png` 替换 `R.mipmap.ic_launcher`，状态栏与灵动岛清晰锐利不糊白块。
                  - `LocalRunService` 改按 `sessionId` 独立维护并发通知状态与点击/停止路由；全量流式与步骤回调补齐 `turnId + turnGen` 守卫；跨后端上下文桥接自动剔除瞬态授权与报错卡片。
                - **DSH 与多后端凭据加密加固（`OfficialBackendEngine.kt`、`SandboxPolicy.kt`、`PhoneUseVirtualDisplay.kt`）**：
                  - 统一升级 `ByokVaultCrypto`（`AndroidKeyStore` AES-256-GCM `v1:` 密文 + fail-closed 防明文落盘），彻底禁止向 `backends_state.json` 持久化临时 `?token=...` 登录链接与授权码（`0600` 权限），并在沙箱与 Shizuku 命令检查中加拦 `dra_backends_sec` 与 `.credentials.yaml`。
            """.trimIndent()
        ),
        ReleaseLogEntry(
            tagName = "v0.3.2",
            version = "0.3.2",
            name = "Drawork v0.3.2",
            publishedAt = "2026-12-18",
            prerelease = false,
            htmlUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/tag/v0.3.2",
            assets = emptyList(),
            body = """
                ### English Changelog
                - **Zero-Terminal Headless Multi-Backend Isolation (`LinuxContainerEngine.kt`, `OfficialBackendEngine.kt`, `DiagAndGitScreens.kt`)**:
                  - Completely removed interactive terminal screens from `Me`, `Backends`, and `Chat` (retaining only a collapsible read-only isolated log viewer under `Me -> Environment Diagnostics`).
                  - Strict per-backend isolation (`/var/drawork/backends/{codex,dsh,agy,claude}/home`, dedicated `CODEX_HOME`/`DSH_HOME`/`AGY_HOME`/`CLAUDE_CONFIG_DIR`/`TMPDIR`, independent ports `17391`/`1455`, 10-min idle auto-sleep).
                - **Live Inline Chat Visual Auth Card (`InlineBackendAuthCard`) & Smart Browser Routing**:
                  - Sending a message on an unsigned official backend never nags for an API Key — it renders a live 3-step visual progress & auth card inside the chat stream with clickable official OAuth/Web login URL, smart Floating Mini-Browser (`DSH` with ES2024 WebView polyfill) vs System Browser (`Codex`/`agy`/`Claude`) routing, inline PKCE code paste, and automatic account model sync.
                - **True 100% Offline `Full` Edition & Mirror-Selectable `Lite` Edition**:
                  - Upgraded embedded Linux Node.js to `v26.15.0` with Debian Bookworm ARM64 `libatomic.so.1`, `.tgz` archive packaging, and POSIX PAX long-path tar extraction.
                  - **`Full`**: Pre-bundles Debian 12 + Node 26.15 + official `@deepseek-ai/dsh@0.3.0-rc.3` (`linux-arm64-gnu`) + `Codex` + `agy` + `Claude` for zero-click offline initialization.
                  - **`Lite`**: On-demand install with live progress bar and `Auto / China / Global` mirror switcher.
                - **Authentic 5-Brand Logos & Zero-Lag Switching (`BackendBrandLogos.kt`, `ComposerBar.kt`, `Thread.kt`)**:
                  - Restored genuine `R.drawable.brand` for Drawork and replaced all 4 backend marks with real official OpenAI, DeepSeek, Google Antigravity, and Anthropic Claude assets; frame-1 reactive switching with per-session isolation.

                ### 中文更新日志
                - **零终端后台 4 路严格隔离架构（`LinuxContainerEngine.kt`、`OfficialBackendEngine.kt`、`DiagAndGitScreens.kt`）**：
                  - 全面移除主界面、个人页、后端管理页与聊天页所有终端黑框入口（仅在「个人 → 环境自检」底部保留可折叠只读隔离日志供排查）。
                  - 为 `Codex / DSH / agy / Claude` 分配完全独立的隔离目录（`/var/drawork/backends/{id}/home`）、环境变量、本地端口（`17391` / `1455`）与 10 分钟空闲自动休眠。
                - **聊天流实时可视化授权卡片（`InlineBackendAuthCard`）与智能浏览器路由**：
                  - 在未登录的官方后端发送消息时绝不弹窗索要 API Key，而是在聊天流内实时渲染 3 步进度卡片并发送官方授权链接；`DSH` 默认在悬浮小窗直开（内置 ES2024 兼容垫片，安卓 13 WebView 完美渲染官方页面），`Codex / agy / Claude` 默认拉起系统浏览器并支持一键切换小窗、内联粘贴授权码与登录后自动同步账号模型。
                - **`Full` 真离线全内置版与 `Lite` 自动/国内/海外源按需版**：
                  - 内置 Linux Node.js 升级至 `v26.15.0` 并补齐 `libatomic.so.1`、`.tgz` 打包防 `aapt2` 剥离与 POSIX PAX 长路径解压；`Full` 首次冷启动零点击自动离线就绪 6 大组件，`Lite` 提供实时进度条与一键换源。
                - **5 枚真正官方品牌 Logo 与首帧零卡顿热切换**：
                  - 全面恢复 Drawork 官方图标及 OpenAI、DeepSeek、Google Antigravity、Anthropic Claude 真实官方图标，会话顶标、输入栏左胶囊、欢迎卡片与回复头全链路同步。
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
        val footerHeader = Regex("""(?im)^#{2,4}\s*(Downloads & Integrity|Downloads|下载与校验|Verification|校验与完整性|校验说明)\s*$""")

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

    private fun extractPrerelease(raw: String): String {
        val stripped = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val dash = stripped.indexOf('-')
        if (dash < 0) return ""
        val pre = stripped.substring(dash + 1).trim().lowercase()
        return if (pre.isBlank() || pre == "stable") "" else pre
    }

    /** Returns >0 when [latest] is strictly newer than [current] (SemVer 2.0 prerelease aware; `-stable` == release). */
    fun compareSemver(latest: String, current: String): Int {
        val a = parseSemverParts(latest)
        val b = parseSemverParts(current)
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av.compareTo(bv)
        }
        val preA = extractPrerelease(latest)
        val preB = extractPrerelease(current)
        if (preA == preB) return 0
        if (preA.isEmpty()) return 1   // 1.0.2 > 1.0.2-rc1
        if (preB.isEmpty()) return -1  // 1.0.2-rc1 < 1.0.2
        val segA = preA.split('.', '-')
        val segB = preB.split('.', '-')
        val mLen = maxOf(segA.size, segB.size)
        for (i in 0 until mLen) {
            val sa = segA.getOrNull(i) ?: return -1
            val sb = segB.getOrNull(i) ?: return 1
            val na = sa.toIntOrNull()
            val nb = sb.toIntOrNull()
            val cmp = when {
                na != null && nb != null -> na.compareTo(nb)
                na != null -> -1
                nb != null -> 1
                else -> sa.compareTo(sb)
            }
            if (cmp != 0) return cmp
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
