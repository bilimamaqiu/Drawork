# 更新日志 ([English](CHANGELOG.md))

记录 Drawork 的版本变更。GitHub Releases 页当前保留 `v1.4.0`、`v1.2.0`、`v1.1.0`。版本号默认按 `+0.0.1` 递增，只有明确的大更新才按 `+0.1` 递增。

## [1.4.2] - 2027-01-01

- 旁聊复用主 Drule 界面，补齐流式输出、停止按钮、附件和卡片渲染。
- 主对话和旁聊支持并发发送；去掉内联回执胶囊，修复并发回执串会话。
- 主动陪伴通知加时间和新鲜度过滤（过滤超过 90 分钟的旧外卖/私信，不影响无通知时的随机主动陪伴）。
- 补齐 `get_location` 和缺失的 MCP 工具，改进室内定位回退。
- 修复外部分享串入 Drule、通知刷屏、旁聊未读黑点和英文模板问候。
- 去掉默认「交给群聊评审」按钮和待审核草稿队列，冲突改用卡片确认。

## [1.4.1] - 2027-01-01

### 新增
- **随机主动陪伴内核（`DruleMindEngine.kt`）**：在 `drule/state.json` 持久化 `closeness`、`trust`、`moodValence`、`moodArousal`、`initiative`、`energy`、`moodWord`、`grudgeNote` 与 `nextRandomWakeAt`，界面不放好感度或心情数值条。状态通过双语启发式规则与隐藏注释 `<!-- drule-mind: {...} -->`（流式和落盘均剥离）更新。主动唤醒改用受亲密、情绪、精力、时段影响的指数分布随机间隔；选 `不限` 时去掉固定分钟下限（保留 15 秒互斥锁并显示额度提示）。例程、紧急提醒与工具调用不受情绪影响。
- **Drule 默认模型与额度自动刷新（`DruleControlCenter.kt`、`AppStateGroupAndDruleExtensions.kt`、`DruleScreen.kt`）**：在算力页顶部新增 `Drule 默认模型` 卡片；`resolveDruleFastBrainTargetTriple()` 改为跟随默认模型，不再暗切 BYOK，切默认模型时会清空 `fastBackendId`。额度在 `ON_RESUME`、回合结束、`DruleScreen` 每 90 秒、控制中心打开期间每 56 秒自动刷新。
- **执行步骤时间线与虚线选项卡（`DruleEngine.kt`、`DraworkKernelMcpServer.kt`、`DruleWidgets.kt`、`DruleMuseBrain.kt`）**：持久化 `DruleActivityStep`，加入 `druleReadableToolStep`（40+ 中英文工具名与起止去重）、超过 5 分钟的 `"running"` 自动标为 `"error"`，以及虚线内联 `DruleCard.ChoiceCard`（选择记录写入 `ds.approvals`）。
- **跨后端大脑文档与导入导出（`DruleBrainDocs.kt`、`DrulePortability.kt`、`KernelCapabilityRegistry.kt`）**：新增 `0600` 原子权限 Markdown 文档（`SOUL.md`、`USER.md`、`MEMORY.md`、`GOALS.md`、`JOURNAL.md`），在 `BYOK`、`Codex`、`DSH`、`Antigravity` 间共享；`rename_self` 同步重写 `SOUL.md` 与 `customPersona` 中的旧自称。加入带密钥脱敏与冲突计数的 Markdown/JSON 导入导出，并在 `KernelCapabilityRegistry` 集中登记 68 项工具。
- **免 Shizuku 双轨 `Phone-use`（`PhoneUseShizukuFree.kt`、`PhoneUseEngine.kt`、`PhoneUseScreen.kt`）**：轨道一走 `DraAccessibilityService` + 42 项零权限 Intent + 单次 `MediaProjection` 截图兜底（敏感页面拒截）。轨道二用 NSD 发现 `_adb-tls-pairing._tcp.` / `_adb-tls-connect._tcp.`，通过通知 `RemoteInput` 输入 6 位配对码调用 PRoot 内 `adb pair`。
- **免 API GitHub 公共回退（`GitHubConnectorEngine.kt`）**：`repoInfo`、`listIssues`、`listPrs`、`listReleases`、`listCiRuns`、`readFile`、`search` 均补齐公开 HTML / `.atom` / `raw.githubusercontent.com` 回退。

### 变更
- **全站弹窗与开关样式统一（`DraMotion.kt`、`DruleV140Widgets.kt` 及 13 个界面）**：`ui/` 下 43 处 `AlertDialog` 与 23 处 `Switch` 全部替换为 `DraAlertDialog` 和 `DraSoftSwitch`，`GroupChatScreen` 5 处遮罩改为 `DraSpringSheet`。AI 审批（`SimpleApprovalsTab`）与系统权限（`GuardSettingsSheet`）分开展示。去掉 Drule 左侧回复头像。
- **`save_memory` 默认直存（`AppStateDruleAgentExtensions.kt`）**：对话里明确写入记忆时直接保存/合并，并附带一键撤销 `restore_memory` 回执；仅在开启 `memoryDraftReviewEnabled` 时进入草稿审核。

### 修复
- **Android 17 / ColorOS 弹窗底部裁切（`DraMotion.kt`、`WorkspaceScreens.kt`）**：新增 `configureFullBleedDialogWindow()`（`FLAG_LAYOUT_IN_SCREEN`、`Gravity.FILL`、`fitInsetsTypes = 0`、`LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`、透明背景）。`PLK110` 上 `dumpsys window windows` 实测 `frame=[Rect(0, 0 - 1272, 2772)], transform=0.0`（修复前为 `-141 px`）。
- **`drule_summarize_notifications` 60 秒超时（`DraworkKernelMcpServer.kt`、`DruleProactiveScheduler.kt`）**：MCP 调用路径跳过嵌套模型摘要（避开 Codex 自调自死锁），`<50 ms` 完成本地分类并标 `summarized = true`；Codex `tool_timeout_sec` 与 Antigravity `timeoutSeconds` 均调至 `120`。
- **MCP / CLI 30 秒假超时（`DraworkKernelMcpServer.kt`、`OfficialBackendWarmPool.kt`）**：新增 15 秒 `GET /mcp` SSE 保活心跳，工具执行期 `POST /mcp` `soTimeout` 升至 `300_000 ms`，`hasActiveToolCall()` 为真时三条热连接循环每次顺延 `+60 s`（上限 `+600 s`）。
- **节律间隔芯片裁切（`DruleControlCenter.kt`）**：将 5 个档位缩短为 `不限 / 15分 / 30分 / 60分 / 120分`，尾项不再截断。
- **版本号对齐（`build.gradle.kts`、`KernelCapabilityRegistry.kt` 及 3 个测试文件）**：将 `versionName` 与 `KernelCapabilityRegistry.VERSION` 统一设为 `1.4.1`（`versionCode = 10401`），上游 `AGY_VERSION = "1.6.0"` 保持不变。

### 验证
- `1.4.1` 增量单测：`V150MuseBrainAndShizukuFreeTest`（`9/9`）、`V160KernelMindPortabilityTest`（`4/4`），共 `13/13` 通过。
- 此前 `feat/v1.5.0` 全量跑测（早于本轮 Mind/UI 改动）：`266/266` 单测（`34` 套件）、`lintLiteDebug` `0` 错误（`389` 警告）、`140/140` 二进制 SHA-256 核验通过。
- `PLK110`（`Android 17`）：已在 `docs/media/` 补抓中英文新会话实机截图；按要求未重装手机上已安装的 APK。

## [1.4.0] - 2026-12-31

### 记忆 v2、Spaces/追踪器/看板、支线对话、静音时段、自定义 HTTPS 连接器与可选会话加密
- **记忆 v2 与草稿审核（`DruleV140Core.kt`、`DruleEngine.kt`、`AppStateDruleAgentExtensions.kt`、`AppStateV140Extensions.kt`、`DruleControlCenter.kt`、`DruleV140Widgets.kt`）**：
  - 扩展 `DruleMemoryItem`：`kind`（`profile`/`goal`/`preference`/`fact`/`relationship`/`routine`）、`source`、`confidence`、`lastUsedAt`、`expiresAt`、`pinned`、`workspaceId`、`tags`（向后兼容旧数据）。
  - 新增语义冲突检测（`DruleMemoryV2.findConflict`：同标题、详情相似度 `>= 0.60` 及中英文 bigram Jaccard `>= 0.55`）、BM25 + 时间衰减 + 置顶/工作区权重与 `2,000` 字符硬预算召回、待审核记忆草稿队列（新增保留/覆盖旧记忆/忽略）、记忆编辑弹窗，以及「仅记忆（脱敏）/ 完整备份（脱敏）」分项导出与防重 JSON 导入。
- **Spaces / 追踪器 / 保存看板与支线对话（`AgentSpaceStore.kt`、`DruleV140Widgets.kt`、`DruleScreen.kt`、`AppStateV140Extensions.kt`）**：
  - 将 `AgentSpaceStore` 正式接入 Drule（`activeSpaceId` 自动注入当前空间目标与未完成追踪项，手账页内可新建空间与勾选追踪项）。
  - 生成式卡片支持 **保存为看板** 与独立 **支线对话**（不污染主动态流，可一键「发回动态」）。
- **主动代理可靠性（`DruleProactiveScheduler.kt`、`DruleV140Core.kt`、`DruleSystemHooks.kt`）**：
  - 新增静音时段（`quietHoursEnabled`，支持跨午夜如 `23:00–07:00`）、每日主动通知上限及跨天归零、`localOnlyNoCloudNotif` 仅本地开关（禁发通知正文给云端模型）、HTTP `403`/`429` `Retry-After` 退避（`retryAfterAtMs`）以及默认关闭的脱敏 LLM 盯防变更摘要（`watcherLlmSummaryEnabled`）。
  - 新增 `DruleCalendarWriter`（显式检测 `WRITE_CALENDAR` 权限）。
- **自定义 HTTPS REST/Webhook 连接器（`DruleV140Core.kt`、`DruleV140Widgets.kt`）**：
  - 令牌存入 AndroidKeyStore 加密库（`dra_custom_connectors_sec`），严格 HTTPS + SSRF 拦截，`POST`/`PUT`/`PATCH`/`DELETE` 写操作须确认，支持 JSON 点路径提取、体积上限、审计记录与 `[UNTRUSTED_EXTERNAL_DATA]` 标记。
- **群聊 Drule 独立模型覆盖与可选会话落盘加密（`GroupChatEngine.kt`、`GroupChatScreen.kt`、`SessionStore.kt`、`SettingsScreen.kt`）**：
  - `GroupChatState` 新增 `druleBackendId`/`druleModelId`（群设置页提供「跟随主助理 / 独立覆盖」胶囊切换）。
  - 新增可选 `AES-256-GCM` 会话落盘加密（`dra_sessions_aes256_v1`）：兼容明文/密文混合读取、无损一键迁移（含 `.bak`）、解密失败 fail-closed 保留原密文（`unreadableEncryptedCount`）。
- **Drule 居中悬浮样式恢复与 MCP 全量工具打通（`DruleScreen.kt`、`DraworkKernelMcpServer.kt`、`AppStateDruleAgentExtensions.kt`、`AppStateGroupAndDruleExtensions.kt`、`DruleEngine.kt`）**：
  - 按用户要求恢复 `v1.2.0` 居中无框 `Lantern-Bot` 浮层 + 叠压毛玻璃名字/状态胶囊 + `176dp` 顶渐变遮罩与极简底部条（移除底部五胶囊导航栏）。
  - 向 `DraworkKernelMcpServer` 补齐全部 15 项 `drule_*` 工具（改名/记忆/例程/删除/群聊转发限定 `drule_chat` 会话，统一走 `executeDruleAction` + Sentinel + 读回校验与可撤销回执）；修复 `callName`/`tone`/`persona` 别名、`argBool` 字符串 `"false"` 解析、同毫秒 ID 碰撞与 `list_memories`；`DruleCardCodec.extractActions` 兼容单数 `drule-action`/单对象/`"action"` 键/尾逗号；新增 `detectUnverifiedDruleMutation` 防止口头声称成功但未调用工具。
- **验证**：**`257 / 257`** 单测通过（`33` 套件）、JaCoCo **`harness` `60.18%` >= `60%`** / **`data/local` `70.55%` >= `65%`**、**`:app:lintLiteDebug` `0` 错误**（`387` 警告）、**`140 / 140`** 二进制核验通过；`OnePlus 15`（`PLK110`, Android 17）覆盖安装实测冷启动 **`372 ms`**、`TOTAL PSS 156,583 KB`、实时 `tools/call` `drule_rename_self` 与撤销恢复通过。
- **升级提示**：设备只要**安装过一次 Full 版**（且未卸载/清数据），后续更新**无特殊说明时只需覆盖安装 Lite 版即可**。

## [1.3.0] - 2026-12-31

### 可信执行、安全加固、多后端常驻并发提速、Muse 三原语首页与通知美化
- **Drule 动作完整性与可撤销回执（`DruleEngine.kt`、`AppStateDruleAgentExtensions.kt`、`AppStateGroupAndDruleExtensions.kt`、`DruleSystemHooks.kt`）**：
  - 修复 `rename_self` 缺参静默回退旧名仍返回 `OK` 的根因，补齐参数别名、清洗、必填校验、落盘读回验证与消息下轻状态 **ActionReceipt 回执 chip**（含前后值展开与一键撤销）。
  - 清理 `delete_memory` / `delete_routine` / `delete_watcher` / `toggle_routine` / `setDruleAssistantModel` / `setGroupMemberModel` / `delegate_to_group` / `DruleStore.save()`（写失败回滚内存 + `.bak` 防污染）与 Sentinel 广播接收器中的全部“假成功”路径。
  - BYOK 路径遇 ```` ```drule-actions ```` 块时走统一门控与状态读回安全兼容执行；文档如实校准为 **22 项** `drule_*` 自定义工具。
- **统一安全门控、Sentinel v2 与 WebView 加固（`AgentLoop.kt`、`AccessTier.kt`、`ToolsCatalog.kt`、`SandboxPolicy.kt`、`DraworkKernelMcpServer.kt`、`FloatingMiniBrowser*.kt`、`MarkdownView.kt`）**：
  - 全局急停与 `SandboxPolicy` 前置到 `extraToolHandler`、`phone_use`、`mcp_call` 及动态 MCP 之前；`mcp_call` 升为 `ACT_SYSTEM` 并标 `UNTRUSTED_EXTERNAL`。
  - `DruleSentinelGate` 接入**全部权限档位**（含 `FULL_ACCESS`）：不可逆删除与群聊外发一律冻结单次确认；MCP 按 `sessionId` 隔离上下文并校验 `Host`/`Origin`、隐私桥授权及原子加锁写配置。
  - `DraBridge` 限制为可信源，`inspectDom` 屏蔽密码/OTP/卡号；Markdown 内联 HTML 默认禁 JS + 严格离线 CSP + 403 拦网（支持单卡手动开启本地交互 JS）；离线图表/Mermaid 转义 `</script`。
  - `network_security_config.xml` 默认关闭明文 HTTP（仅放行回环），`safeUrl` 默认强制 HTTPS 且 DNS 异常 fail-closed，引导页不再静默开 LAN 明文开关；彻底清空本地数据（含 `.bak`、Drule、checkpoints、spaces、语音与缓存）。
- **已登录后端自动启动常驻与群聊真并发（`DraApp.kt`、`MainActivity.kt`、`OfficialBackendWarmPool.kt`、`EngineFs.kt`、`AppStateGroupAndDruleExtensions.kt`、`SettingsScreen.kt`）**：
  - 启动/回前台/登录后自动错峰预热全部已登录官方后端（`Codex`/`DSH`/`agy`），前台默认常驻（退后台超 15 分钟或低内存回收），设置页提供总开关。
  - 移除群聊 `prewarm(...).awaitAll()` 预热栅栏与整轮 `writeMutex` 排队，改为 `EngineFs` 写工具级短锁；热进程队列满时优先保留 JSON-RPC 协议帧。
- **Muse 三原语 Drule 首页、静帧优先 3D 与通知样式全面美化（`DruleScreen.kt`、`DruleControlCenter.kt`、`DraBot3DStage.kt`、`Theme.kt`、`DynamicIslandBridge.kt`、`res/layout/notif_*.xml`）**：
  - 重做 Drule 首页为统一**瓷白/曜石黑**玻璃体系下的 Muse 三原语（角色 + L1/L2/L3 三层状态 + 纯本地今日 Ideas + Feed + 动态 5 胶囊底栏），修复对比度（`DaySkin.faint` / `NightSkin.faint` / `T.nano >= 11sp`）。
  - Drule 首页默认使用高清静态 WebP（零 WebView 内存消耗；点角色进全屏 3D 舞台或手动开启实时 3D，限帧 ~12fps、回收 Bitmap、禁用 `allowFileAccessFromFileURLs`）。
  - 通知全面美化为 4 套日夜自适应卡片（任务进度、群聊并行带成员状态圆点、Drule 助理 `VISIBILITY_PRIVATE` + 锁屏占位、Sentinel 审批高对比双大按钮），并严格分离通知 ID 区间（`2000..18383` / `19000..27191` / `30000..46383`）。
- **P1 可靠性、文档与 CI 门禁闭环**：
  - 修复价格正则 4 位截断、关键词首基线、一次性例程瞬时失败丢失、Codex 设备码 25s 早杀、DSH `cordis.patch.yml` 合并原子写、流完成帧判定（`message_stop`/`response.completed`）、`job_kill` 进程树清理与通知英文 OTP/紧急出行/词边界分类。
  - `push main` 与 PR 均强制跑 `jacocoVerifyThresholds`；同步更新 `SECURITY.md`、`THIRD_PARTY_NOTICES.md`（Three.js 与 GPL/LGPL 源码要约）与 `docs/evidence/README.md`。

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
