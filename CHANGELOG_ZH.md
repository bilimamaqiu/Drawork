# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v1.2.0`、`v1.1.0`、`v1.0.6`）。

## [1.2.0] - 2026-12-30

### 多后端 Loopback MCP 桥接、GitHub 连接器与可靠性闭环
- **Loopback 内核 MCP 桥接（`DraworkKernelMcpServer.kt`、`OfficialBackendEngine.kt`、`OfficialBackendWarmPool.kt`、`PhoneHttp.kt`）**：
  - 新增仅绑定 `127.0.0.1:<随机端口>/mcp` 的 Streamable HTTP MCP 服务端（128 位随机 Bearer 令牌、常量时间 `MessageDigest.isEqual`、支持 `chunked`、`Mcp-Session-Id`、`initialize`/`ping`/`resources/list`/`prompts/list`/`tools/list`/`tools/call`）。
  - 自动挂载至 **Codex**（`config.toml` + `DRAWORK_MCP_TOKEN` + `enabled = true`）、**Antigravity**（`0600` `~/.gemini/config/mcp_config.json`）及 **DSH**（存在 `@deepseek-ai/dsh-mcp-client` 时写入 `cordis.patch.yml`）；暴露 29 项内核工具（`github_*`、BM25 记忆、`read_table`/`export_file`、联网/视频、`run_python`/`run_js`、`phone_use`/`browser_control`、`drule_*`、`mcp_call`）与已审核启用的 Skill SDK 工具，全程受 `SandboxMode` 与审批硬闸约束。
  - 在 `PhoneHttp.resolveProxyEnvMap()` 与热进程环境中注入 `NO_PROXY=127.0.0.1,localhost,::1` 及 `no_proxy`，杜绝本地 MCP/登录回环流量被系统代理拦走；三后端 `configKey` 纳入 `mcpKey` 确保端口/令牌变化自动重启热进程。
- **Drule 全量工具与内置 GitHub 连接器（`GitHubConnectorEngine.kt`、`AppStateDruleAgentExtensions.kt`、`AppStateGroupAndDruleExtensions.kt`、`DruleProactiveScheduler.kt`、`DruleControlCenter.kt`）**：
  - 向 Drule 开放全部 52 项本地工具 + MCP + 8 项 `drule_github_*` + 3 项盯防工具（风险操作继续走 Sentinel 确认）；CLI 路径升至 8 轮并回显实时步骤；定时例程与 `github://owner/repo/{releases,ci,issues,prs}` 盯防自动拉取实时 GitHub 快照。
  - 新增 `GitHubConnectorEngine`（公开仓库免配置，HTTP 403 自动回退 `.atom`；可选 `AndroidKeyStore` 加密 PAT 解锁私有仓库、代码搜索、未读通知与 `5,000 次/小时` 额度），并在「手账 → 算力」提供配置与探测卡片。
- **文件链接预览、群聊真并发与登录体验修复（`FloatingMiniBrowserBridge.kt`、`MarkdownView.kt`、`GroupChatEngine.kt`、`OfficialBackendAuth.kt`、`BackendsScreen.kt`、`AppState.kt`、`AndroidManifest.xml`）**：
  - 新增 `resolveLocalWorkspacePreviewPath` 安全解析 `file:///workspace/...`、`file://localhost/`、`sandbox://`、`%XX` 编码、`#L12` 锚点、`?query` 与会话工作区，并支持 `.xlsx`/`.docx` 表格 HTML 预览及 `MarkdownView` 裸 `file://` 自动加链。
  - 群聊并行预热冷后端、LRU 常驻上限提至 `3`，非写文件类问答跳过写互斥锁实现真并发。
  - 修复 `agy` 掉登录根因（`login --status` 超时 `30s`、`DBUS_SESSION_BUS_ADDRESS=""`、静默刷新节流 `120s`、无明确登出文案不再抹账号），补齐 `AgyStream` 逐帧时序日志与扩展 `step_update` delta 解析；将登录浮层与聊天内登录卡重做为不透明 `skin.surfaceSolid` + 即时加载卡（修复取消按钮），补齐 `<queries>` `http`/`https` `BROWSABLE` 声明，`openExternalUrl` 增设「直拉 → 选择器 → 内置小窗」三级兜底并放宽轮询频率（`AGY=10s`、`Codex=5s`、`DSH=3.5s`）。
  - 真机与自动化验证：**`215 / 215` 单测通过**、**`0` 错误 Lint**、**`140 / 140` 二进制精确审计**，一加 15（`Android 17`）实测跑通 `Codex → DraworkKernelMcpServer → github_repo`（`297ms` 握手）、`agy → DraworkKernelMcpServer` + `AgyStream`（`3.17s` 热响应）、Drule 实查 GitHub 与群聊直开 HTML 产物。

### 安全、隐私与可靠性全量加固（`P0 / P1 / P2` 审计闭环）
- **`Drule` 接入主 `AgentHarness` 与专属模型切换（`AppStateGroupAndDruleExtensions.kt`、`DruleControlCenter.kt`、`DruleScreen.kt`、`DruleEngine.kt`、`DruleProactiveScheduler.kt`、`DruleSystemHooks.kt`、`AppStateDruleAgentExtensions.kt`）**：
  - 将 Drule BYOK 对话重构到主 `AgentHarness`（支持原生工具调用、11 项 `drule_*` 专属工具、多模态识图、相关性记忆召回、14 轮历史上下文与 Sentinel 审批回调），CLI 路径保留完整历史、报错自修正与审批路由。
  - 仅在「**手账 → 算力**」内新增 Drule 专属后端与模型切换器（独立持久化 `assistantBackendId`/`assistantProviderId`/`assistantModelId`，不改动主聊天默认模型）；将「静默收件箱」迁入「守卫」并增加清空二次确认；在「节律」展示 `ds.watchers` 监控列表（开关/立即检查/删除）；加宽顶部标题胶囊避免截断。
  - 通知抓取 `sourceNotifEnabled` 默认改为 `false`（按需开启）；`fromMap(allowSentinelAction = false)` 剥离 LLM 伪造 `sentinel` 审批卡；`DruleStore` 采用 `fd.sync()` + `.bak` + `0600` 原子落盘；Sentinel 审批冻结 `workspaceId` 并经 `goAsync()` 异步执行（文件删除在全部档位均强制审批）；`DruleInboxHelper` 增加 OTP/敏感脱敏、白名单与通知可见性过滤。
- **原生 Android 16+ 实况通知 / 灵动岛升级（`build.gradle.kts`、`DynamicIslandBridge.kt`、`LocalRunService.kt`、`SettingsScreen.kt`）**：
  - 升级 **`compileSdk = 36`**（保持 `targetSdk = 35`），无反射接入原生 Android 16+ `Notification.ProgressStyle`、`Segment`、`setRequestPromotedOngoing(true)`、`setShortCriticalText()`、`canPostPromotedNotifications()` 与 `Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS`。
  - 通知通道迁移至 `dra_local_run_v2`（`IMPORTANCE_DEFAULT`），遵循 `floatingIslandEnabled` 总开关，彻底移除虚构厂商 Bundle 键与 Samsung 伪声明；HyperOS `miui.focus.param` 严格仅在 `ongoing == true` 附带；Sentinel `denyPi`/`allowPi` 使用互不冲突的 `requestCode` 与 `VISIBILITY_PRIVATE`；设置页「发送实况测试」改为发送真实 `ongoing = true` 通知。
- **沙箱、密钥、WebView 与引擎全面加固（`SkillSdkEngine.kt`、`SandboxPolicy.kt`、`ByokStore.kt`、`MemoryStore.kt`、`SessionStore.kt`、`CrashGuard.kt`、`ModelByokGateway.kt`、`OfficialBackend*.kt`、`PhoneUseVirtualDisplay.kt`、`LinuxContainerArchives.kt`、`file_paths.xml`、`FloatingMiniBrowser*.kt`、`DraBot3DStage.kt`）**：
  - `SkillSdkEngine` fail-closed 默认禁用未审技能并将 `skill__*` 视作 `ACT_SYSTEM`；`ByokStore` 解密失败防覆盖 + `.enc_bak`；`CrashGuard` 落盘前脱敏；`MemoryStore` 扩展密钥脱敏与项目范围隔离；`SessionStore` 原子写入；`AskUserQuestionCard` 敏感回答脱敏；4 秒自动放行倒计时绑定前台生命周期；公开下载镜像与局域网明文 HTTP 默认关闭；收缩 `file_paths.xml`；Gemini API Key 改走 `x-goog-api-key` 请求头。
  - 全面加固全部内嵌 `WebView`（`Drule` 卡片与全屏沙箱预览、内置小窗、`WorkspaceScreens`、3D 小灯灵生命周期暂停 + WebGL 上下文恢复 + 中性丝带配色）、`PhoneUseVirtualDisplay` UID 校验与防注入、`LinuxContainerArchives` 链式软链校验、`LocalWorkspaceHttpServer` 常量时间鉴权与 CSP、`ModelByokGateway` 禁重定向与部分工具截断拒绝、`OfficialBackendEngine` >128KB 检查点防误删。
- **群聊、UI 与工具链修复（`GroupChatScreen.kt`、`GroupChatEngine.kt`、`MarkdownView.kt`、`Thread.kt`、`Sessions.kt`、`ModelsScreen.kt`、`OnboardingWizard.kt`、`ProfileAndAboutScreens.kt`、`VideoDeconEngine.kt`、`DocParserEngine.kt`、`VoiceTtsEngine.kt`、`OfflineAsrEngine.kt`、`JsonHelper.kt`、`BudgetEngine.kt`）**：
  - 修复群聊顶栏 `群聊 [Beta]` 裁切、双重状态栏留白、`druleBridgeAuthorized` 默认关闭开关、接力报错重试与产出卡、草稿保留、`parseMentions` 边界与 `cancelled = true` 不误记失败。
  - 修复 `MarkdownView` 多反引号与 `~~~` 代码块、`Thread` 按会话隔离 key、`SubagentAndJobDrawers` 返回键、引导/快速预设失败 fail-closed、诊断日志嵌套滚动、视频拆解英文汉化遗漏、XLSX 自闭合单元格、语音/TTS 重定向与 `Content-Range` 校验、`BudgetEngine` `NaN`/单次放行、`JsonHelper` `netflix.com` 误判、`DesktopVoice` 整型溢出、`Theme.kt` `onPrimary` 及 `Lu.Sliders` 多余填充。
  - 在一加 15（`Android 17`）重新抓取 `v1.2.0` 中英文实机截图，对齐 `README`/`SECURITY`/`ROADMAP`/`AppUpdateEngine` 与 `LICENSE-NO-CLAUDE` / 保留 `anthropic-messages` 协议代码的一致性，并加固 CI/发布/暂存脚本。

## [1.1.0] - 2026-12-27

### 新增与重大升级（Drule Beta · 多模型群聊 Beta · 真透明 3D 哑光陶瓷小灯灵）
- **Drule 个人主动助理（Beta）**（`DruleScreen.kt`、`DruleControlCenter.kt`、`DruleAtelierKit.kt`、`DruleEngine.kt`、`DruleProactiveScheduler.kt`、`DruleSystemHooks.kt`、`DruleAvatarStudio.kt`）：
  - **居中悬浮真透明 3D「哑光陶瓷小灯灵」**：内置离线 Three.js `lantern_bot_3d.html`，采用离屏 WebGL → 2D 透明帧桥接渲染，零白框悬浮于日/夜双主题渐隐消息之上；支持单指 360° 惯性旋转、重力视线视差、8 姿态 props（招手/琢磨/写码/看信/查资料/守卫/开心/小憩），点击打开全屏沉浸 3D 舞台（支持双指缩放与 3D 形象工坊自定义）。
  - **居中顶栏重构 & 原创「手账工作台」**：左 `Menu`、居中 3D 小灯灵与 `Drule [Beta]` 胶囊（点击打开「手账 / 守卫 / 算力 / 节律 / 记忆」五栏工作台）、右 `Settings` 直达设置；加深顶部渐变遮罩杜绝文字穿模；左侧气泡换用瓷白小灯灵头像与轻玻璃气泡。
  - **真实后台与守卫闭环**：静默抓取系统通知（无白名单、无刷屏日志）、自由绘图 `drule-view` HTML/SVG 自动撑高卡片（注入浅/深玻璃样式并抑制刺眼亮绿）、3 档权限 Sentinel 审批闭环（含灵动岛/实况通知直达操作）、精确进程内 `Handler` + 前台 15 秒补跑提醒 + `oneShot` 单次定时任务，补齐 4 项 Drule 组件 ProGuard keep 规则，杜绝原始 `[tool] -> OK:` 调试串外泄。
- **多模型协同群聊（Beta）**（`GroupChatScreen.kt`、`GroupChatEngine.kt`、`AppStateGroupAndDruleExtensions.kt`）：
  - 支持将 `OpenAI Codex`、`DeepSeek DSH`、`Antigravity`、`Drule` 拉入同一群聊，自由增删成员、独立选择模型与权限档位，共享统一 `#seq` 时间线记忆，支持 `@点名`、并行/接力模式、附件上传与真流式输出。
  - 修复群聊与 Drule 误把正文提及文件当作 `本轮产出文件` 的严重 Bug（严格依据真实工作区快照 diff），群聊产出文件卡片默认折叠为单行汇总条；修复加粗内嵌套行内代码的递归解析（不再裸露反引号）。
- **官方额度双窗口、全局键盘贴底与全软件体验打磨**（`OfficialBackendAuth.kt`、`OfficialBackendModels.kt`、`AppStateBackendQuotaExtensions.kt`、`DraBot3DStage.kt`、`Sessions.kt`、`SettingsScreen.kt`）：
  - 修复 `Antigravity` 登录识别并接入 `Codex` 与 `Antigravity` 的 5 小时 / 周 / 月实时额度窗口条（`QuotaWindowsStrip`）。
  - 统一全应用 `Thread / GroupChat / Drule` 尾锚点 `bottom_anchor` 与键盘弹起自动贴底、发送强制贴底、上滑看历史不强拉（右下角纯 SVG `↓ 回到底部` 胶囊）；内联 `WebView` 卡片透传纵向滑动解决无法下滑问题。
  - 修复跨界面 `BackHandler` 与单根导航栈错跳，补齐 `Drule` / `群聊` `Beta` 标签，全应用统一使用 SVG `Lu` 图标并完善系统灵动岛与启动首屏切换。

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
