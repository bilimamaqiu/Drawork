# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.0.5`、`v1.0.4`、`v1.0.3`）。

## [1.0.5] - 2026-12-26

### 安全、正确性与发版门禁加固
- **严格登录态解析（`OfficialBackendAuth.kt`）**：移除 `contains("Logged in")` 误判 `"Not logged in"` 及 `contains("signed in"/"@")` 误判报错的问题，改为负面短语优先 + 正向严格正则（`isCodexLoginStatusSignedIn`、`isAgyLoginStatusSignedIn`）。
- **斜杠切换模型归属修正（`AppStateChatExtensions.kt`）**：`/codex`、`/dsh`、`/agy` 单次切换后端时，改为读取目标后端自身的 `selectedModelId`，不再沿用会话旧后端的模型标签。
- **`WORKSPACE_WRITE` 真审批与防静默提权（`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`）**：DSH（`approval/request`）与 Codex 在 `WORKSPACE_WRITE` 档位改为弹出原生审批卡片由用户确认，不再等同 `FULL_ACCESS` 自动放行；常驻审批不可用时拒绝静默降级到 `danger-full-access`。
- **私密提问脱敏与 5 分钟超时释放（`UserQuestionModels.kt`、`AgentLoop.kt`、`AppStatePermsAndSafetyExtensions.kt`）**：新增 `formatRedactedSummary()`，对 `isSecret = true` 的回答在工具输出、模型上下文和会话记录中统一存 `[REDACTED]`；提问与审批等待均增加 5 分钟超时保护，到期自动取消并释放热池 worker 与锁。
- **Codex 回合校验、熔断 fail-closed 与 effort/上下文兜底（`OfficialBackendWarmPool.kt`、`OfficialBackendModels.kt`、`AgentLoop.kt`、`AppStateSessionModelsExtensions.kt`、`SettingsScreen.kt`）**：
  - 记录 `turn/start` 返回的 `turn.id`，忽略同线程旧回合迟到的 `turn/completed`。
  - `finalizeCliTurnResult()` 与 `AgentLoop` 熔断收尾一律 fail-closed：非零退出码 / 显式报错 / 熔断绝不标 `COMPLETED`（保留部分文本供审阅与重试）。
  - 按模型 `supportsReasoning` / `supportedEfforts` 前置过滤 effort，并在 Codex/DSH 报不支持 effort 时自动剥离重试一次。
  - `effectiveContextWindow()` 对超过当前模型真实上限的 override 自动按模型窗口封顶，并在设置页与 Toast 明确提示。
- **发版管线双保险硬门禁（`.github/workflows/release-apk.yml`）**：`run_tests` 默认改为 `true`，并新增 fail-closed 步骤经 GitHub API 校验目标 SHA 的 `Android CI` 状态必须为 `success` 后方可打包发布。
- **验证结论**：24 组套件 **`192 / 192`** 单测全绿、`lintLiteDebug` **0 错误**、`check-docs-consistency.sh` 通过。

## [1.0.4] - 2026-12-26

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
