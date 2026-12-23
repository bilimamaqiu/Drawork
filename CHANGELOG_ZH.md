# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.0.0`、`v0.3.5`、`v0.3.4`）。

## [1.0.0] - 2026-12-23

### `1.0.0` 正式版里程碑发布
- **首个生产级双核手机 AI 工作台正式版**：**Drawork `v1.0.0`** 正式迈入稳定主版本阶段，完整融合原生端侧执行内核（**CPython 3.13 + Node.js 26 + JGit + Sherpa-ONNX 离线语音 + 52 项本地工具 + 双擎 Phone-use + TurnCheckpointStore 一键回滚**）与 **3 路常驻热进程池官方 CLI 后端**（`OpenAI Codex`、`DeepSeek DSH`、`Google Antigravity agy`，热响应最高提速 **8.5 倍**），配备硬件级 `AndroidKeyStore (AES-256-GCM v1:)` 凭据库、零终端黑框原生 Compose 界面，并以 `Apache-2.0` + `LICENSE-NO-CLAUDE (Apache-2.0-NC-1.0)` 协议同步提供 **`Lite` 轻量版**与 **`Full` 全离线内置版**正式签名包。

### 核心修复与提速优化
- **智能轮次感知熔断器与自动无工具收尾总结（`AgentLoop.kt`、`AppState.kt`、`V034HarnessWave5Test.kt`）**：
  - 根治旧版按单次工具调用累计 5 次即硬中断的问题（单轮并发探查 5 个工具失败会当场触发 `Circuit breaker triggered after 5 consecutive tool failures.` 误杀），重构为**连续 5 轮整轮工具全失败**或**连续 3 轮重复相同 `(工具, 错误)` 签名**才触发保护，任一工具成功即刻清零。
  - 触发保护后自动注入收尾指令并执行一次**无工具收尾总结**，让模型直接清晰汇报已完成进展、具体失败工具与原因及建议下一步；仅在收尾本身失败时才返回带具体工具名的中文错误说明。
  - 修正 `AppState.buildFinalReplyText`，非网络异常（如工具失败/熔断保护）不再误提示「因网络波动中断」。
- **精简重复基准跑分、保留核心真机冒烟并加速 CI / 发版（`DraworkSmokeAndroidTest.kt`、`DraworkBenchmarkAndroidTest.kt`、`.github/workflows/ci.yml`、`.github/workflows/release-apk.yml`）**：
  - 将 20/30 项基准跑分拆分为按需运行的 `DraworkBenchmarkAndroidTest`，日常 `DraworkSmokeAndroidTest` 专注高频必跑的 3 项核心真机冒烟（冷启 UI 与中英双语热切、硬件 KeyStore 往返、权限闸门），App 自检页手动基准入口完整保留。
  - `Release APK` 新增 `run_tests` 开关（默认 `false`），跳过与 `Android CI` 重复的单测与 Lint 以显著加速签发；`Android CI` 将 JaCoCo 覆盖率门禁调整为 PR 与手动触发执行。
- **验证结论**：熔断器与全量回归单测通过（**`159 / 159`**，22 组套件）、`140 / 140` 二进制精确审计与 `check-docs-consistency` 全绿，`Xiaomi M2012K11AC` 真机核心冒烟 `DraworkSmokeAndroidTest` 实测通过。

---

## [0.3.5] - 2026-12-23

### 性能跃升 · 三端官方常驻热进程池（最高提速 8.5 倍）
- **三路官方 CLI 全面升级为常驻热进程（`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`、`LinuxContainerEngine.kt`）**：
  - **DeepSeek DSH（`dsh --profile sdk`）**：告别每轮 `dsh --profile headless` 冷启 PRoot + Node/Cordis（真机实测光冷启即占 `5.02s`、端到端 `8.7–10.1s`），改走官方常驻 stdio JSON-RPC 2.0 SDK 引擎（`initialize` → `session/prompt` → 实时 `session.event` + 自动 `approval/request` → `turn/end`），`Xiaomi M2012K11AC` 真机端到端热响应降至 **`1.05s`**（提速约 **8.5 倍**）。
  - **OpenAI Codex（`codex app-server`）**：告别 `codex exec --json` 整段憋完才吐字的非流式体验，改走官方常驻 `codex app-server`（真机握手 `395ms`），支持 **`item/agentMessage/delta` 与 `item/reasoning/summaryTextDelta` 逐字真流式输出**、按会话复用 `threadId` 与真实 Token 消耗回采（`thread/tokenUsage/updated`）。
  - **Google Antigravity（`agy --input-format stream-json --output-format stream-json`）**：常驻复用 268 MB 嵌入式 Go Language Server（后续轮次 **0ms 冷启**）并启用 `--disable-slash-commands`，分离 stderr 日志防止污染协议帧，5 分钟空闲自动回收，热进程异常时无缝回落至一次性 CLI。
- **后台静默预热、「思考档位」全链路透传与轻量发前快照（`AppStateBackendsExtensions.kt`、`AppStateSessionModelsExtensions.kt`、`AppStateChatExtensions.kt`）**：
  - 切换会话后端或打开外部后端历史会话时自动在后台预热对应热进程，打字期间完成热身、点击发送直接吐字。
  - 底栏「思考:低/中/高/关」实时透传至 **Codex**（`turn/start` `effort` 与回落 `-c model_reasoning_effort=...`）及 **Antigravity**（`--effort ...`）。
  - 缓存已探查的 CLI 二进制路径，并将发前工作区快照收敛为轻量上限（单文件 `<= 128 KB`、总计 `<= 1 MB`）。

### 核心修复
- **按消息永久固定后端图标与模型名（`SessionStore.kt`、`ThreadMessageCards.kt`、`ThreadLiveTurnCards.kt`、`OfficialBackendModels.kt`）**：
  - 每条 `ChatMessage` 独立持久化 `backendId` 与 `modelLabel`（流式输出期同步在 `SessionLiveState` 锁定本轮后端），切换后端仅改变接下来发出的会话图标，不再连带把上方历史回复图标全部改写；升级前无 `backendId` 的旧消息自动根据持久化步骤反推并固定原后端与模型名。
- **修复 `agy v1.6.0` 原始 JSON 泄露与 Android `EPERM` 警告（`OfficialBackendModels.kt`、`OfficialBackendEngine.kt`）**：
  - 为 `parseUnifiedStreamJsonLine` 完整适配 `agy 1.6.0` 的 `"event"` 协议（`init`、`text_delta`、`thinking_delta`、增量去重 `step_update`、嵌套 `result` 含 `conversation_id`/`status`/`finished_reason`/`usage`），并新增 `sanitizeFallbackRawCliOutput` 彻底拦截原始 NDJSON 帧与启动告警。
  - 将 Android 上必报 user namespace `EPERM` 的 `--mode auto` / `--sandbox` 替换为 `--mode plan`（只读）与 `--mode accept-edits --dangerously-skip-permissions`（全权），真机实测零警告。
- **根治「任务失败 · 第 0 步」红条滞留与 Codex 瞬态重连误报（`KernelTaskStore.kt`、`AppStateKernelTasksExtensions.kt`、`Thread.kt`、`OfficialBackendModels.kt`）**：
  - 修复旧失败任务导致后续 Codex / `agy` 正常回复仍常驻底部红条的问题：`latestRecoverable` 仅检查该会话最新一条任务，新增 `supersedePriorRecoverable` 在发起新轮或新轮成功时自动作废历史失败/中断项；`currentRound == 0` 时隐藏「第 0 步」并在横幅副标题展示真实 `lastError`。
  - Codex 自动忽略 `Reconnecting...` / WebSocket 回退等瞬态提示，收到 `turn.completed` 时清零瞬态错误并回采真实用量。
- **开源协议勋章与 NO CLAUDE 条款拆分（`LICENSE`、`LICENSE-NO-CLAUDE`、`NOTICE`）**：
  - 根目录 `LICENSE` 恢复标准 `Apache-2.0` 原文以完整点亮 GitHub 协议勋章，同时通过 `LICENSE-NO-CLAUDE` 与 `Apache-2.0 Section 4(d)` 强制保留的 `NOTICE` 完整承接 `NO CLAUDE (Apache-2.0-NC-1.0)` 约束条款。
- **验证结论**：单元测试扩容至 **`159 / 159`** 全绿（22 组套件），JaCoCo 覆盖率提升至 **`com/dra/app/harness = 61.20%`**、**`com/dra/app/data/local = 72.40%`**，`:app:lintLiteDebug` **0 错误**，`140 / 140` 二进制精确集合校验一致，`Xiaomi M2012K11AC` 真机 `DraworkSmokeAndroidTest` **`5 / 5`** 通过（`3.32s`，20 项基准 `94ms`）。

---

## [0.3.4] - 2026-12-22

### 协议升级与引擎范围调整
- **开源协议升级为 `Apache-2.0 + Section 10 NO CLAUDE Exclusion (Apache-2.0-NC-1.0)`（`LICENSE`）**：在 Apache 2.0 基础上新增第 10 条明确禁止将本软件用于 Anthropic / Claude 模型、API、SDK 或相关工作流（源码可见 / Source-Available 附加限制）。
- **彻底移除 Claude Code 后端与 Anthropic / Claude 预设及图标（`OfficialBackendModels.kt`、`ByokPresets.kt`、`scripts/full-backends-lock.json`、`scripts/stage-full-backends.*`、`.github/workflows/release-apk.yml`）**：现提供 **4 大引擎**——原生 **Drawork 内核** + **3 路隔离官方 CLI 后端**（`OpenAI Codex`、`DeepSeek DSH`、`Google Antigravity agy`）；底层保留去品牌化的通用 `Messages API` 协议以兼容第三方端点。

### 核心修复与三份审查报告全量闭环
- **免 Root Debian PRoot 与多后端引擎深度重构（`LinuxContainerEngine.kt`、`LinuxContainerArchives.kt`、`OfficialBackendEngine.kt`、`OfficialBackendModels.kt`、`OfficialBackendInstallers.kt`、`OfficialBackendAuth.kt`）**：
  - 将 `OfficialBackendEngine.kt` 拆分为 `Models` / `Installers` / `Auth` / `Engine` 四个职责清晰模块。
  - 容器安装升级为 Fail-Closed 临时目录解压 + 原子切换 + `v2` 就绪标记、安装互斥锁、550 MB 剩余空间预检、流式 SHA-256/SHA-512/SRI 校验，并彻底移除 PRoot 对宿主 `/sdcard/Download` 的挂载（`F-06a`）。
  - **真实 DeepSeek DSH 官方 CLI 闭环与发消息修复**：改由真实 `dsh --profile headless --json` 在 PRoot 内执行，按轮动态注入 `agent-default-model` 补丁路由（精准区分 `deepseek-account` 官方账号与 `deepseek-official` API Key 及用户所选模型），修正权限预设映射（`read-only` / `workspace-write` / `danger-full-access` + `--approval-policy never`），解包嵌套错误 `reason.error.message`，并直接回采 `status.step_end.usage` 真实 Token 消耗。
  - 新增 `BackendPathMapper` 统一将宿主工作区映射为容器内 `/workspace`；自动清理升级遗留的 `/usr/local/bin/claude` 与 Lite 版下失效的 `/dra_libs/lib*_cli.so` 空壳脚本。
- **停止保护、持久化自愈、三层记忆隔离、透明用量与 P1 修复**：
  - **停止即保留 + 进程树级联清理**：点击停止保留已流式输出的正文、写入回滚检查点，并同步级联终止 CLI / PRoot / 子代理进程树与在途 HTTP 请求。
  - **会话与检查点加固**：`SessionStore` 在 `index.json` 缺失或损坏时自动从 `s_*.json` 重建索引；`TurnCheckpointStore` 拆分 `turn_cp/` 与 `pre_action/` 并记录超 512 KB 跳过文件。
  - **三层记忆隔离与密钥脱敏**：`MemoryStore` 实现 `global` / `workspace` / `session` 隔离，落盘前自动脱敏凭据特征。
  - **用量来源透明化（`UsageFact`）**：明确区分 `REPORTED`（真实上报）、`ESTIMATED`（本地估算）与 `UNKNOWN`。
  - **安全与稳定性 P1**：设置页新增「局域网明文 HTTP 模型」与「同步导出到公开下载目录」独立开关（带导出内容密钥扫描）；修复 `WirelessAdbEngine.encodeAdbPublicKey` 50% 概率触发 `intValueExact()` 溢出的线上崩溃及真实 Shell 退出码解析；稀疏 XLSX DOM 解析器（`EngineFs`）；异步外部 Share 暂存（`MainActivity`）；`AutomationScheduler` `inFlightTaskIds` 防重入；`PhoneUseEngine` 补齐 `stealth_web`/`downloads_folder`；`FloatingMiniBrowser` 域名白名单与混合内容拦截。
- **MaterialTheme 桥接、WCAG 对比度、无障碍与死文案清扫（`Theme.kt`、`SettingsScreen.kt`、`ProfileAndAboutScreens.kt`、`values-night/colors.xml`、`values-en/strings.xml`）**：
  - `DraTheme` 桥接至 Material 3 `MaterialTheme(colorScheme)`，消除开关与输入框默认紫色；修复 5 处 WCAG AA 对比度问题、补齐 `48dp` 触控热区与 TalkBack 语义、异步工作区文件枚举（`produceState`）、编辑器 `imePadding()`，并清理约 101 条废弃文案。
- **覆盖率跃升、零错误 Lint 与 CI 一致性门禁（`app/app/build.gradle.kts`、`.github/workflows/ci.yml`、`scripts/check-docs-consistency.*`）**：
  - 单元测试由 `102` 扩充至 **`154 / 154`** 全绿，启用 JaCoCo 强制门槛（**`com/dra/app/harness >= 60%`**、**`com/dra/app/data/local >= 65%`**）。
  - 删除 `lint-baseline.xml` 并恢复 `lint { abortOnError = true }`（`:app:lintLiteDebug` **0 错误**）。
  - 新增 `check-docs-consistency` CI 门禁，自动校验版本号、`140` 项审计二进制、锁文件、协议与零 Claude 漂移。
