# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.0.2`、`v1.0.1`、`v1.0.0`）。

## [1.0.2] - 2026-12-24

### 核心修复
- **彻底修复 Codex GPT-6 报「代码执行环境启动失败」无法读写工作区/创建文件（`LinuxContainerEngine.kt`、`OfficialBackendWarmPool.kt`、`OfficialBackendInstallers.kt`、`stage-full-backends.*`）**：
  - Lite 与 Full 双版均补齐 `@openai/codex` 官方完整包布局中的 **`bin/codex-code-mode-host`**（`gpt-6-luna` / `gpt-6.3-astra` 等全部 GPT-6 `code_mode_only` 模型的必选 V8 宿主）、`codex-path/rg` 与 `codex-package.json`（Full 版经 PRoot 零拷贝直挂 `/usr/local/lib/codex/` 不占额外存储，已装旧版 Lite 用户升级后自动补齐）。
  - 补齐 `dynamicToolCall`、`webSearch`、`collabAgentToolCall`、`subAgentActivity`、`imageGeneration` 步骤事件解析；PRoot 环境统一导出 `SHELL=/bin/bash`；只读模式改用 `approvalPolicy="untrusted"` + 自动拒绝，杜绝 Android PRoot 下触发内置 `bubblewrap` 报错。
- **同步修复 DeepSeek DSH 与 Antigravity (`agy`) 多后端工具与超时问题（`LinuxContainerEngine.kt`、`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`）**：
  - 为 `dsh --profile sdk` 自动写入 `sandbox-policy`（`DSH_PERMISSION_MODE ?? 'danger-full-access'`），避免 Android PRoot 缺少 `bwrap`/Landlock 导致 bash 与文件工具被拒；将 `sdk-jsonrpc-server` `startupWaitMs` 由 `5000ms` 降至 `600ms`、向 `initialize` 透传 `reasoningEffort`，并将热启动握手超时放宽至 Codex `25s` / DSH `35s`，避免机身繁忙时误杀回退导致二次冷启。
  - 修复 `agy` 在默认「守护」模式下跑终端命令可能被非交互审批拦截的问题（PRoot 已将目录限定在 `/workspace`），并在热进程首轮补齐工作区路径提示。

### 新增与体验提升
- **启动自动后台预热与高颜值 Linux / 后端预热提示卡片（`AppState.kt`、`AppStateBackendsExtensions.kt`、`ThreadLiveTurnCards.kt`、`Thread.kt`）**：
  - 打开 App 及切换会话时即自动在后台预热当前活跃的已登录官方后端（Full 版首次解压 Debian 完成后自动衔接预热），消除发头一条消息干等 ~20–30 秒冷启动的痛点。
  - 聊天页新增渐变边框 + 品牌呼吸光环的 **Linux / 后端运行环境预热提示卡片**（三段式实时进度条：`1. Linux 环境 → 2. 引擎进程 → 3. 协议就绪`、实时秒数/百分比与一键重试，就绪变绿 2.6 秒后丝滑自动收起）；未等预热完即发送首条消息时，执行卡片也会明确区分「正在启动 Linux 运行环境」与「模型思考中」。
- **验证结论**：核心与多后端回归单测通过（**`160 / 160`**，22 组套件）、`140 / 140` 二进制精确审计与 `check-docs-consistency` 全绿，`Xiaomi M2012K11AC` 真机 PRoot `codex-code-mode-host` / `node-pty` 与核心冒烟 `DraworkSmokeAndroidTest`（`3 / 3`）实测通过。

---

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
