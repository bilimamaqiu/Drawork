# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.0.3`、`v1.0.2`、`v1.0.1`）。

## [未发布 / main] - Liquid Glass v3、全后端真流式与思考强度/上下文设置

### 新增与重构
- **霜白墨玉 / 黑曜霜玉 Liquid Glass v3 全面焕新（`Theme.kt`、`DraLiquidGlass.kt`、`OnboardingWizard.kt`、`ComposerBar.kt`、`Sessions.kt`、`ModelsScreen.kt`、`SettingsScreen.kt`、`Thread*.kt`）**：
  - 去掉开屏动画与底部导航栏，合并「面板 / 能力」进四分组「设置」并默认关闭 `开发者详情`；悬浮圆角玻璃抽屉、顶部精简为 `☰ | 标题 | ⚙`（去掉右上 `+` 与重复模型胶囊）、首页移植桌面端 4 款手绘表情欢迎语、首次向导改为诚实的「配置自己的 API Key」并更新新版 Codex 图标与 `Antigravity` 全名；全部弹窗改用不透明 `sheetBg`，卡片/胶囊改用不透明 `surfaceSolid` 彻底消除阴影穿透重影。
- **新增「默认思考强度」与「上下文窗口大小」设置（`SettingsScreen.kt`、`AppStateChatExtensions.kt`、`AppStateSessionModelsExtensions.kt`、`ModelsScreen.kt`）**：
  - 在 **设置 → AI 与模型** 新增默认思考强度与上下文窗口大小（`自动 / 32K / 64K / 128K / 256K / 512K / 1M` 及自定义上限 + 可选最大输出 Token）设置项，与底部模型弹窗实时联动，模型管理页档位芯片升级为可直接点击切换；`ContextCompactor` 压缩预算上限放宽至 `1.5M` 字符。
- **全后端真流式逐字输出（`LinuxContainerEngine.kt`、`OfficialBackendWarmPool.kt`、`ModelByokGateway.kt`、`AppStateChatExtensions.kt`）**：
  - 新增幂等 `ensureDshSdkLiveStreamPatch()` 补丁，订阅 `agent/assistant-stream` 并经 `session.stream` 实时转发 DSH 的 `text-delta` / `reasoning-delta`，搭配 `DshStreamState` 在 `assistant/message` 结算时自动去重防重吐。
  - 将 `ModelByokGateway` 的 OpenAI Responses（`/responses`）与 Anthropic Messages（`/messages`）升级为真 SSE 流式输出（带看门狗与非 SSE JSON 回退）；实时流 UI 刷新间隔由 `64ms` 收紧至 `24ms`。
- **多后端稳定性与细节修复（`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`、`ModelCapabilities.kt`、`ComposerBar.kt`、`DraworkSmokeAndroidTest.kt`）**：
  - DSH 主动 `session/resume` + `dshSessionAliases` 冲突别名重试与 headless 兜底；Codex 清理失效 `codexThreads` 并修复 TOML 思考强度引号；Antigravity 放宽协议错误识别并增加 `--effort` 回退；修复 `128_000` 显示为 `125K`、模型弹窗标签截断与双括号账户名、设置页重复项及上下文预设裁切；同步替换全部 `docs/media/` 下中英文新图（裁去手机顶部状态栏）与双语 Hero 横幅。
- **验证结论**：24 组套件 **`188 / 188`** 单测全绿、`lintLiteDebug` **0 错误**、`DraworkSmokeAndroidTest` **`3 / 3` 通过**（`2.206s`），已在 `Xiaomi M2012K11AC` 真机逐帧验证 DSH 流式回复。

## [1.0.3] - 2026-12-26

### 新增功能
- **新增「AI 对用户交互式提问」模块（`AskUserQuestionCard.kt`、`UserQuestionModels.kt`、`ToolsCatalog.kt`、`AgentLoop.kt`、`OfficialBackendWarmPool.kt`）**：
  - 在聊天输入区上方与任务面板新增可折叠原生 Compose 交互提问卡片，完整支持**单选/多选卡片**、**选项说明**、**「推荐」徽标**、**自定义与私密掩码输入**以及**多题步骤导航**。
  - 全链路打通 Drawork 原生 `ask_user` 工具及三家官方 CLI 后端（`codex app-server` `item/tool/requestUserInput`、DeepSeek DSH `question/request`、`agy` `ask_user_question`），等待用户选择期间自动暂停热池回合超时计时。

### 核心修复（全量 115 项稳定性、安全与生命周期专项治理：28 项 P0 + 52 项 P1 + 35 项 P2）
- **多后端与 Linux PRoot 容器**：
  - 根治按一次「停止」永久废掉该会话官方后端（`clearExactAbort` 与热池取消键精确清理）、新增 `prootSetupLock` 与原子符号链接/脚本替换（`Os.rename`）、修复 DSH `session.status=idle` 提前空回复、热池改用阻塞入队 + 60 秒空闲回收、消除 >64KB stdin 双向管道死锁、修复 `agy` 错误事件干等及旧式 `is_error:true` 误判、加固 Tar PAX 字节偏移与提前 EOF 校验。
- **Android 生命周期、前台服务与 Phone-use**：
  - 移除 `DraAccessibilityService` 的 `directBootAware="true"` 根治开机锁屏崩溃、在 `AndroidManifest.xml` 补齐 `rikka.shizuku.ShizukuProvider`、修复 `LocalRunService` 前台启动失败自停/通知广播停止/WakeLock 与 WifiLock 同步锁、修复 `SessionStore.flushNow()` 并发旧快照覆盖、修复 Shizuku `ServiceConnection`/`TX_DESTROY` 及虚拟屏浮窗暂停/停止/高危确认、按会话隔离待发附件，并为全部 4 处 `WebView` 补齐 `onRenderProcessGone` 防整进程连带闪退。
- **原生内核、工具链与安全**：
  - CPython 单 GIL 超时防二次 `nativeInit` 段错误、彻底封堵 `trySelfHealToolError` 与 `walkFiles` 泄漏 `.env`、MCP `headers` 升级 KeyStore 加密、检查点回滚采用 Base64 无损保存二进制文件、修复 `FileNode.moveTo` 大小写改名误删源文件、收紧 `SandboxPolicy` 逐路径校验与 `git clone` SSRF 防护、为 `JsonCodec`/`evalCalc` 加递归深度上限并修复 `-2^2 == -4`，收敛 PDF/目录快照内存上限。
- **Compose UI、打包瘦身与合规**：
  - 修复 4 处 `LazyColumn` 重复 Key 闪退、导出长图改用 `RGB_565` 与高度上限防 OOM、重构 `BuiltinWavRecorder` 防主线程阻塞与双释放、封堵 UI 侧两道安全门禁绕过；升级 **CameraX `1.3.4 -> 1.4.1`**（修复 `libimage_processing_util_jni.so` 16KB 页对齐）、剔除泄漏的 32 位 `.so`（通用包直降 ~17.9 MB）、移除 3.42 MB 废弃 `dsh_minimal.zip`、补全 `THIRD_PARTY_NOTICES.md` 并修复更新器 `### Verification` 剥离与 SemVer 预发布比较。
- **验证结论**：23 组套件共 **`180 / 180`** 项单测与回归套件全绿、`compileFullDebugKotlin` + `compileLiteDebugAndroidTestKotlin` + `jacocoVerifyThresholds`（`harness 61.21% >= 60%`、`data/local 71.21% >= 65%`）+ `0` 错误 `lintLiteDebug` + `140 / 140` 二进制精确审计 + `check-docs-consistency` 通过，完成 38 项独立二轮全量 Diff 回归治理与 `Xiaomi M2012K11AC` 真机冒烟实测。

---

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
