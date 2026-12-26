# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.0.6`、`v1.0.5`、`v1.0.4`）。

## [1.0.6] - 2026-12-26

### 修复（本地静态预览服务、外部浏览器直开与模型用量/TTFT 统计）
- **按需本地回环静态 HTTP 预览服务（`LocalWorkspaceHttpServer.kt`、`NodesWorkspaces.kt`、`FloatingMiniBrowserBridge.kt`、`FloatingMiniBrowser.kt`）**：
  - `NodesWorkspaces.rootNode()` 自动剥离 PRoot 容器 `/workspace/` 前缀（仅当宿主工作区根目录不存在同名真实文件夹时），根治直接点击正文中 `/workspace/xxx.html` 链接报「文件不存在」的问题。
  - 新增按需启停的 `127.0.0.1:<随机端口>/<128位Token>/...` 静态 HTTP/1.1 服务（`canonicalPath` 工作区越界校验、阻断 `..` 穿越、完整 MIME 类型含 `.mjs`/`.js`/`.css`/`.svg`/`.woff2`/`.pdf`、10 分钟空闲自动关闭），内置小窗完整渲染相对 CSS/JS/ES 模块/SVG/图片/字体，替代易残缺的 `loadDataWithBaseURL`。
- **支持用用户自己的浏览器直接打开（`AppStateWorkspaceAndBrowserExtensions.kt`、`FloatingMiniBrowserComponents.kt`、`ThreadFileChangesCard.kt`）**：
  - 新增 `openInUserBrowser()`，以 `CATEGORY_BROWSABLE` + 回环 HTTP URL 直接唤起 Chrome / Via / 夸克 / Edge 等系统浏览器选择框（不被 `DocumentsContract` 目录 Intent 劫持，规避 `content://` HTML 兼容缺陷）；保留「其他应用」走 `FileProvider` 给编辑器/文件管理器。
  - 在内置小窗工具栏新增「浏览器」芯片，并在网页/SVG/图片/PDF 产出文件卡片新增「在浏览器打开」入口。
- **用量统计模型跟随当前会话、真实 TTFT 与按模型分桶明细（`OfficialBackendModels.kt`、`OfficialBackendWarmPool.kt`、`OfficialBackendEngine.kt`、`SessionStore.kt`、`AppStateSessionModelsExtensions.kt`、`AppStateChatExtensions.kt`、`ThreadUsageAndDialogs.kt`）**：
  - 新增 `activeSessionModelDisplayLabel()`，修正用量弹窗只读 BYOK `activeByokProvider()` 导致显示错模型的 Bug，全面跟随 `OpenAI Codex` / `DeepSeek DSH` / `Antigravity` / `API Key`；官方账号后端诚实显示「官方账号 / 订阅额度」，不再错套 BYOK 单价。
  - 升级 `UsageAccumulator`（`markTurnStart` / `markFirstVisible` / `toLlmUsage`），覆盖三大官方后端热池与冷启动全部 6 条执行链路，精准记录真实 `ttftMs`（发送→首个正文或思考 delta）与纯生成耗时 `genMs`（`tok/s`）。
  - 在 `SessionStats` 中持久化 `ModelUsageBucket` 列表，并在用量弹窗展示「按模型分桶明细」。
- **验证结论**：25 组套件 **`197 / 197`** 单测全绿、`lintLiteDebug` **0 错误**、`check-docs-consistency.ps1` 通过。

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
