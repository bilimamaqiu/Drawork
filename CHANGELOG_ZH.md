# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.0.1`、`v1.0.0`、`v0.3.5`）。

## [1.0.1] - 2026-12-24

### 核心修复
- **彻底修复 Antigravity (`agy`) 后端无法发消息（Issue #12，`OfficialBackendWarmPool.kt`、`OfficialBackendModels.kt`、`V034LinuxAndBackendsTest.kt`）**：
  - 修正 `buildAgyStreamInputLine()` 错发 `"type": "user"` 的协议 bug，改为 `agy 1.6.0` `--input-format stream-json` 要求的 **`"event": "user"`**（`{"event":"user","message":{"role":"user","content":"..."}}`），彻底解决 `Antigravity failed (rc=1): stream input message is missing the "event" field` 报错并恢复常驻多轮热复用。
  - 补齐热进程发生 `stream input` 协议错误或未吐字提前退出时的自动回落机制（返回 `null` 触发一次性 `agy -p -` 兜底，不再直接卡死发消息）。
  - 完善 `parseUnifiedStreamJsonLine` 对 `step_update` 中 `"state": "DONE"`、`thinking_delta` 与分步 `usage` 的解析，并在单元测试 mock 中强制校验缺失 `"event": "user"` 时报错防回归。
- **三家官方后端按用户真实账户实时同步可用模型（`OfficialBackendAuth.kt`、`OfficialBackendWarmPool.kt`、`OfficialBackendModels.kt`、`AppStateBackendsExtensions.kt`、`ComposerBar.kt`）**：
  - **Antigravity (`agy`)**：将 Android PRoot 下 `agy models` 超时由 `15s` 放宽至 `45s`，重写 `parseAntigravityModelsOutput()` 精准按 `\t` 解析 `<model_id>\t<显示名>`，原样展示当前登录账号实际可用的全部模型。
  - **OpenAI Codex**：新增经 `codex app-server` 实时发起 **`model/list`** JSON-RPC 查询（兼容 `$CODEX_HOME/models_cache.json` 与 `/v1/models`），登录后即刻同步真实账号解锁模型。
  - **DeepSeek DSH 与选模弹窗体验**：三家后端全面移除写死假模型目录（`official_catalog`），断网拉取失败时保留上次真实同步列表；聊天选模弹窗新增一键「刷新模型」按钮，打开时检测到空列表或旧版写死目录自动向当前账号重新同步。
- **验证结论**：熔断与热进程回归单测通过（**`159 / 159`**，22 组套件）、`140 / 140` 二进制精确审计与 `check-docs-consistency` 全绿，`Xiaomi M2012K11AC` 真机核心冒烟 `DraworkSmokeAndroidTest`（`3 / 3`）实测通过。

---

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
