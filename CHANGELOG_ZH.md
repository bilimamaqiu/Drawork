# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版：`v0.3.4`、`v0.3.3`、`v0.3.2`）。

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

---

## [0.3.3] - 2026-12-19

### 修复与安全加固
- **根治 `agy`/`claude` 安装恒真与 4 端 API Key 登录假成功（`OfficialBackendEngine.kt`、`LinuxContainerEngine.kt`）**：
  - 修复 `installAntigravity` 与 `installOfficialClaude` 中 `installed = rc == 0 || stagedPath.isNotBlank()` 永远为真的缺陷，同时在 `LinuxContainerEngine.installBackendInLinux` 严格校验 `--version` 退出码（移除 `|| true`，自检失败立即清理坏二进制并报错）。
  - 全部 4 家官方后端（`Codex / DSH / agy / Claude`）API Key 登录改为**严格在线 fail-closed 验真**：验证通过前绝不保存 Key、绝不误标已登录、绝不回退硬编码模型表，并明确区分 `HTTP 401/403` 无效 Key 与网络/代理故障；同步移除 `completeAntigravityWebCode` 中 `|| rc == 0` 假成功。
- **彻底修复流式思考重复爆炸与外部 CLI 非零退出假成功（`OfficialBackendEngine.kt`、`AppStateChatExtensions.kt`）**：
  - 新增 `emitReasoningIncrement` 仅派发 `reasonSb` 新增切片，彻底解决 `agy`/`claude`/`codex` 流式输出思考时按行重复追加整段旧思考（$O(N^2)$ 重复）及重复派发历史步骤的问题。
  - 外部 CLI 返回 `rc != 0` 时（`finalizeCliTurnResult`）不再把原始 `stderr` 冒充成正常回复正文，仅在已有真实解析正文时保留并附带错误提示，同时补齐外部 CLI 轮次的 `KernelTaskStore` 终态（`COMPLETED`/`FAILED`）流转。
- **自有 Logo 单色通知小图标与多会话并发零串话（`DynamicIslandBridge.kt`、`LocalRunService.kt`、`AppStateChatExtensions.kt`、`AppStateBackendsExtensions.kt`）**：
  - 直接从 Drawork 官方羽毛 `D` Logo 原图（`brand.png`）提取 `mdpi`–`xxxhdpi` 五档纯白透明单色通知小图标 `ic_stat_drawork.png`，替换 `R.mipmap.ic_launcher`，在 Android 8–17 状态栏与灵动岛清晰锐利不糊白块。
  - `LocalRunService` 移除全局静态 `latestSteps`/`latestSessionId`，改按 `sessionId` 独立维护 `sessionNotices` 并发通知状态并在单会话结束时经 `stopSession` 精准切回其他运行中会话；全量回调（步骤、流式、视频、缺权）统一加 `turnId + turnGen` 校验；`buildBackendConversationBridge` 自动剥离瞬态 `auth_*`/`e_*` 提示消息防止跨后端串话。
- **DSH 与多后端凭据安全加固（`OfficialBackendEngine.kt`、`SandboxPolicy.kt`、`PhoneUseVirtualDisplay.kt`）**：
  - 后端凭据存储统一升级为 `ByokVaultCrypto`（`AndroidKeyStore` AES-256-GCM `v1:` 密文 + fail-closed 内存态防明文落盘），彻底禁止向 `backends_state.json` 持久化临时 `?token=...` 登录链接与授权码（`0600` 权限），收紧 `maskKey` 掩码，并在沙箱与 Shizuku 检查中补齐对 `dra_backends_sec`、`backends_state.json`、`.credentials.yaml`、`/.dsh/` 与 `codex_home/auth.json` 的硬拦。
- **验证结论**：全量单元测试扩容至 **`102 / 102`**（12 组套件全绿，含 `v0.3.3` 专项回归），二进制精确集合校验 **`138 / 138`**，Lint/JaCoCo 全绿，并在 `Xiaomi M2012K11AC` 真机验收通过。

---

## [0.3.2] - 2026-12-18

### 新增与重磅重构
- **彻底隐藏终端黑框 · 4 路完全隔离的后台多后端引擎（`LinuxContainerEngine.kt`、`OfficialBackendEngine.kt`、`AppStateBackendsExtensions.kt`、`BackendsScreen.kt`）**：
  - **免 Root / 免 Termux / 免 Shizuku 内置 Debian 12（ARM64 PRoot）+ `musl` + `libatomic` + Node.js `v26.15.0`**：在标准 Android App 沙箱内原生运行未经修改的官方 **`OpenAI Codex (0.178.0)`**、**`DeepSeek DSH (@deepseek-ai/dsh@0.3.0-rc.3)`**、**`Google Antigravity (agy 1.5.32 linux_arm64)`** 与 **`Claude Code (2.1.351)`**。
  - **独立目录与进程隔离**：每个后端严格隔离于 `/var/drawork/backends/{codex,dsh,agy,claude}/home`（独立 `CODEX_HOME`、`DSH_HOME`、`AGY_HOME`、`CLAUDE_CONFIG_DIR`、`TMPDIR` 与独立后台进程/端口 `17391`），彼此互不干扰，支持空闲 10 分钟自动休眠省电。
  - **聊天流实时可视化授权卡片（`InlineBackendAuthCard`）+ 智能小窗/系统浏览器路由**：主界面完全移除终端页面（仅在「设置 → 诊断」保留只读后台日志）。切换到未登录的官方后端直接发消息时，**不再要求填写 API Key**，而是原地渲染三步实时可视化进度卡片（隔离槽位 → 捕获官方登录链接 → 网页授权并同步模型），同时将真实官方登录链接发入对话并自动智能拉起 Drawork 悬浮小窗（DSH，内置兼容旧版 Android WebView 的 ES2024 同源适配层）或系统浏览器（Codex / agy / Claude），登录完成后自动同步账号可用模型。
- **100% Drawork 原生界面样式 + 5 枚真实官方品牌图标 + 零卡顿瞬切（`BackendBrandLogos.kt`、`ComposerBar.kt`、`Thread.kt`、`ThreadMessageCards.kt`）**：
  - 恢复 Drawork 原生羽毛 `D` Logo，替换为 OpenAI、DeepSeek、Google Antigravity 与 Anthropic Claude 真实官方图标。
  - 根治切换卡死/需刷新问题（`sessionBackendOverrides` 响应式状态首帧零延迟刷新 + IO 异步落盘 + 底部 Tab 稳定 `contentKey`）；不同会话独立绑定不同后端，输入框左侧胶囊、顶部状态微标、欢迎页与助手回复头自动同步为当前后端图标与账号模型名。
- **双安装包架构（`Lite 轻量版` vs `Full 全内置离线版`）+ 国内/海外双镜像源一键切换**：
  - **`Lite 轻量版`**：轻巧装机，按需安装时带实时进度条与自动推进，支持 `自动源 / 国内源（清华 TUNA + npmmirror + 阿里云） / 海外源` 一键切换。
  - **`Full 全内置版`（`arm64-v8a`）**：一次安装全量离线内置 **Debian 12 ARM64 + Node.js `v26.15.0` + 官方 `@deepseek-ai/dsh (linux-arm64-gnu)` + `Codex` + `agy` + `Claude Code`**，首次打开全自动离线解压初始化，零手动安装步骤。

### 修复与真机验证
- **多后端实机登录、弹窗 OAuth 与输入法深度修复（`FloatingMiniBrowser.kt`、`Kit.kt`、`OfficialBackendEngine.kt`、`ModelByokGateway.kt`、`AppStateChatExtensions.kt`、`AppStateMediaExtensions.kt`）**：
  - 为悬浮小窗补齐堆叠 Popup WebView（`onCreateWindow`/`onCloseWindow` + `DraBridge.openPopupUrl`），彻底打通 DeepSeek DSH 官方 `window.open("about:blank")` 授权页渲染；修复 DSH 登录框与聊天气泡输入框中文输入法光标被顶回最左导致倒序输入的问题。
  - 修复对话内拉起 `Codex`/`agy`/`Claude` 登录时误自动跳出系统浏览器的问题；根治未登录误显示「已登录」状态（改为琥珀色「未登录 · 待授权」+ 中性刷新同步按钮）；增加 PRoot `/proc` 进程树清理与 `17391` 端口活体复用；修复登录后发消息空列表崩溃（`multiModels.firstOrNull()`）、新增 `dsh-account`（`x-dsh-auth-token`）协议直连，并从发给模型的历史中自动剔除瞬态 `auth_*`/`e_*` 提示消息。
- **全面安全、稳定性与供应链加固（基于 2026-12-18 审计报告全量闭环）**：
  - **本机安全与隐私**：`job_start` 环境变量脱敏与按会话隔离（`C-02`）；`drawork-install.js` 改为静态导出校验不执行待测代码（`C-03`）；`SkillSdkEngine` 强制 `scriptPath` 规范目录限制与显式审阅门禁（`C-04`）；`ByokStore` 在 KeyStore 不可用时 fail-closed 仅存内存绝不落明文（`C-06`）；公开下载目录镜像自动跳过 `.env`/私钥/证书/凭证敏感文件（`C-10`）；锁定语音目录路径（`C-16`）、扩展 `CrashGuard` 脱敏规则（`C-17`）、`AutomationAlarmReceiver` 改为 `exported="false"`（`C-18`）、修正 `ThreadMessageCards` `.files` 权限串（`C-19`）、`file_paths.xml` 收缩至 `Download/Drawork/`（`C-21`）、补齐夜间启动窗底色（`M-02`）与按钮无障碍双语默认描述（`M-03`）。
  - **稳定性、解析器与网络**：Skill ZIP 与 XLSX 流式防炸弹上限、XLSX 规范 `r="A1"` 单元格坐标与非法 XML 控制字符剥离（`C-11`/`C-12`）；核心状态文件防先删后写原子持久化 + `.bak` 自动恢复（`C-13`）；每会话 `turnGeneration` 防竞态与 Python 超时标记（`C-14`）；`VirtualDisplay` 帧 Bitmap 安全回收（`C-15`）；外部 Share `ClipData` 收集与即时私有缓存暂存（`C-20`）；前台服务异常记日志与完成即释放 WakeLock/WifiLock（`C-22`）；跨源重定向脱敏头剥离与 IPv4 映射 IPv6 SSRF 拦截（`C-24`）；远程视频下载先检 `Content-Length`/预检上限与 `.part` 清理（`C-25`）；流式解析剥离 `partial_json` 且识别 HTTP 200 `{error:...}` 报错（`C-26`）。
  - **供应链与发布门禁**：新增 `scripts/full-backends-lock.json` 锁定 Full 版官方 CLI 版本与 SRI/SHA 摘要（`C-08`）；为 `gradle-wrapper.properties` 加上 `distributionSha256Sum`、`verify-binaries` 升级为精确集合扫描、移除 CI JaCoCo `continue-on-error`（`C-28`）；`release-apk.yml` 强制 fail-closed 校验版本号一致与正式签名证书指纹（`C-09`）。
- **验证结论**：全量单元测试通过 **`98 / 98`**（12 组套件，含 `AuditSecurityAndStabilityTest`），二进制来源精确集合核验 **`138 / 138`**（`BINARY_PROVENANCE.md`），并在 `Xiaomi M2012K11AC`（Android 13，`arm64-v8a`）真机实测通过官方 DSH 账号真人登录、余额模型同步、`deepseek-flash` 首句正常回复（`398 ms`）及全 4 路后端授权与零崩溃验证。

---

## [0.3.0] - 2026-12-16

### 新增与升级
- **官方多后端 Agent 客户端架构（`OfficialBackendEngine.kt`、`BackendsScreen.kt`、`ComposerBar.kt`、`SessionStore.kt`）**：零封号风险接入真实官方客户端作为可插拔执行后端，同时工作区文件、沙箱审计、检查点回滚与导出交付仍由 Drawork 统一承接：
  - **OpenAI Codex CLI（`@openai/codex@0.178.0-linux-arm64`）**：支持端内校验 npm 元数据一键安装官方静态 `musl arm64` 二进制至 Shizuku `shell` 目录、官方设备码网页授权（`codex login --device-auth`）或 `OPENAI_API_KEY` 登录、自动从 `$CODEX_HOME/models_cache.json` 与 `/v1/models` 拉取账号实际可用模型，并流式解析 `codex exec --json` JSONL 实时步骤。
  - **DeepSeek Harness（`@deepseek-ai/dsh-sdk-minimal@0.3.0-rc.3`）**：支持在 Drawork 内置 Node.js 26 V8 纯 JS 运行官方 DSH 核心包（免 Shizuku 可用，亦支持绑定电脑端官方 DSH Host）、自动从 DeepSeek 官方接口拉取账号可用模型与真实账户余额，并联动 Drawork 52 项本地工具核。
  - **会话内客户端热切换与扩展卡位**：在输入框顶部胶囊即可直接在 `Drawork 原生核`、`Codex CLI` 与 `DSH` 间随时切换并延续当前对话上下文（亦支持 `/codex`、`/dsh` 快捷指令），另已预留 `Claude Code CLI` 与 `Gemini CLI` 官方接入卡位。
- **公开目录自动镜像 `/sdcard/Download/Drawork/`（`NodesWorkspaces.kt`、`EngineFs.kt`、`EngineRuntimes.kt`、`ThreadFileChangesCard.kt`、`AppStateWorkspaceAndBrowserExtensions.kt`）**：`write_file`、`edit_file`、`export_file` 及 `run_python` / `run_js` / `shell` / Codex 生成的文档、表格、网页、代码与图片，自动双轨同步一份到公开 **`/sdcard/Download/Drawork/<工作区>/`**（已授权所有文件权限时直写，Android 10–17 未授权亦自动走 `MediaStore.Downloads` 静默落盘）；回复文件卡片直接标出真实可见路径，点击「其他软件 / 文件夹」直达系统文件管理器可见目录。
- **Phone-use v2 虚屏闭环与 P1 能力补全（`PhoneUseVirtualDisplay.kt`、`PhoneUseProtocol.kt`、`PhoneUseEngine.kt`、`PhoneUseScreen.kt`）**：通过 Shizuku Binder `ParcelFileDescriptor` 管道打通真实 `screencap -d` 虚拟屏截图与专屏 `uiautomator dump` XML UI 控件树解析；新增 **`Planner -> Safety -> Executor -> Auditor` 四角色严谨验证模式**、覆盖 14 个常见生态的 **`AppCapabilityRegistry`**、操作轨迹一键转存 Skill（`exportTraceAsSkillDraft`），并将内置自检基准由 10 项扩充至 **30 项（`run30Benchmarks`）**。

### 修复与验证
- **真正零拦截的「全权」体验与外部路径放行（`SandboxPolicy.kt`、`EngineGitAndShell.kt`、`EngineRuntimes.kt`、`PhoneControlCatalog.kt`、`PhoneControlEngine.kt`、`AgentLoop.kt`、`AppState.kt`）**：根治开启全权仍被拦截的问题——修正 `PRIVATE_APP_PATTERNS` 与 `BLOCKED_SHELL_FRAGMENTS` 误把 `/data/user/0/com.dra.app.open/files/workshop` 自有工作区当作私有密钥库的问题，使 `checkShellSandbox` 与 `PhoneControlGuard` 正确尊重全权模式直通，默认关闭全权强制倒计时确认，并支持在全权下读写 `/sdcard/`、`/storage/` 真实外部路径（同时严守 `dra_byok.xml` / `shared_prefs` / `databases` 密钥防泄露防误删底线）。
- **自动化测试与实机验收（`OfficialBackendsAndFullAccessTest`、`PhoneUseV2Test`）**：全量单元测试扩容至 **`86 / 86`（11 组套件）全绿**，并在 `Xiaomi M2012K11AC`（Android 13，`arm64-v8a`）完成实机冷启动、内存、官方 Codex 二进制与 `v0.3.0` UI/目录实测。
