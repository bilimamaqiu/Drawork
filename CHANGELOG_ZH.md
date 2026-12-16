# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版）。

## [0.3.1] - 2026-12-16

### 新增与升级
- **重点推出双版本安装包（`Lite 轻量版` vs `Full 全内置版`）**：
  - **`Drawork-0.3.1-lite-arm64-stable.apk`（`Lite 轻量版`）**：保持轻巧体积（约 68 MB），开箱内置 CPython 3.13 + Node.js 26 + JGit + **DeepSeek DSH (`assets/node/dsh_minimal.zip`)** + 双擎 Phone-use，适合日常装机、`Codex` / `Antigravity` / `Claude Code` 在「个人」页点击品牌图标按需拉取或连电脑端官方桥。
  - **`Drawork-0.3.1-full-arm64-stable.apk`（`Full 全内置版 · arm64-v8a`）**：一次安装全量内置未经修改的官方 **`OpenAI Codex CLI`** + **`Antigravity (agy android_arm64)`** + **`Claude Code CLI (arm64-musl)`** + **`DeepSeek DSH`**，彻底省去大包在线等待。
  - 另同步产出 **`Lite x86_64`（模拟器/WSA）** 与 **`Lite Universal`（双架构兜底）** 安装包。
- **「个人」主页大改 + 裸露官方品牌图标矩阵 + 极简开屏首页（`ProfileAndAboutScreens.kt`、`BackendBrandLogos.kt`、`BackendsScreen.kt`、`ThreadUsageAndDialogs.kt`）**：
  - 将「多模型切换 & 快速导入 Key」卡片直接提到「个人」页首屏（内置 DeepSeek / OpenAI / Claude / Gemini / Ollama 一键快填与模型切换胶囊），无需再钻进「设置」。
  - 去掉大段探测文字，直接在「个人」主页平铺 **5 枚专属官方矢量品牌图标**（**Drawork · Codex · DSH · Antigravity `agy` · Claude**）与简洁状态小圆点，点击任意图标原地弹出授权/填 Key/连接电脑官方软件桥/切模型弹窗。
  - 重做开屏会话首页为居中 Logo + 一句标语 + 3 枚轻量快捷胶囊，彻底清理冗杂四步大卡片。
- **完整接入 `Antigravity (agy 1.5.32)` + `Claude Code CLI` + APK 内置 `DSH`（`OfficialBackendEngine.kt`）**：
  - 真机验证 Google Antigravity 原生 `android_arm64` 构建（支持 `agy login --no-browser`、`agy models`、`--output-format stream-json`），新增 `@anthropic-ai/claude-code-linux-arm64-musl`，全 4 家均支持 `Desktop Bridge` 直连电脑真实官方软件。
- **免外部 Shizuku 本机无线调试 + 双擎 Phone-use（`WirelessAdbEngine.kt`、`IntentActionHub`、`PhoneUseScreen.kt`）**：
  - 移除 `0/5` 新手锁定；零系统权限直接内置 **42 项系统/主流应用 Intent/DeepLink 直达** + **隐形 Web 视觉小窗**，连接内置本机无线调试（或 Shizuku）后无感解锁后台虚拟屏。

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

---

## [0.2.7] - 2026-12-15

### 新增与优化
- **硬性成本预算与轮前自动暂停（`BudgetEngine.kt`、`AgentLoop.kt`、`KernelTaskStore.kt`、`SettingsScreen.kt`）**：本地离线估算并原子持久化（`<filesDir>/budget_ledger.json`）单任务、月度及按工作区隔离的美元参考花费（本地 Ollama / LM Studio 自动记为 `$0.00`），同步写入 `KernelTask.spentUsd`；即将超出上限前自动转入 `PAUSED`（`TASK_CAP` / `MONTHLY_CAP`）暂停，并在任务控制卡与用量弹窗内支持一键追加 `+$0.50`、单次不限或取消任务。
- **无状态 4 项连接体检（`ConnectionHealthEngine.kt`、`SettingsScreen.kt`）**：消耗 `0` Token 一键检测手机联网通道、系统/本地代理探测（`PhoneHttp`）、GitHub `update.json` 可达性与个人 BYOK `/models` 端点连通性。
- **项目空间总览与长期目标（`NodesWorkspaces.kt`、`WorkspaceScreens.kt`）**：为每个工作区增加可编辑的持久**项目目标**，联动显示当前空间下的文件数、记忆数、任务数、产物数与累计开销。
- **四步首用引导与 20 项标准内核基准（`StandardBenchmarks.kt`、`DiagAndGitScreens.kt`、`ThreadUsageAndDialogs.kt`）**：无 Key 欢迎卡片升级为 `1.本机内核 -> 2.连接体检 -> 3.填 Key -> 4.首任务` 四步直达引导；内置确定性 20 项标准测试集（文件/回滚、OOXML 校验、沙箱、安全闸门与预算/记忆恢复），支持在「自检 -> 运行 20 项基准」真机一键验证。

### 修复与验证
- **单测与覆盖率扩容**：新增 `BudgetAndBenchmarksTest` 与 `DraworkSmokeAndroidTest.standardBenchmarks_runAllPassOnRealDevice`；实测 **`81 / 81`** 项单元测试（9 组套件）在 `zh-CN` / `en-US` 双语环境全部通过（JaCoCo `0.8.12` 全包行覆盖率 `16.08%`，`harness` 内核包 `31.5%`），`134 / 134` 项二进制校验一致。
