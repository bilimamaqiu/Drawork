# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版）。

## [0.2.7] - 2026-12-15

### 新增与优化
- **硬性成本预算与轮前自动暂停（`BudgetEngine.kt`、`AgentLoop.kt`、`KernelTaskStore.kt`、`SettingsScreen.kt`）**：本地离线估算并原子持久化（`<filesDir>/budget_ledger.json`）单任务、月度及按工作区隔离的美元参考花费（本地 Ollama / LM Studio 自动记为 `$0.00`），同步写入 `KernelTask.spentUsd`；即将超出上限前自动转入 `PAUSED`（`TASK_CAP` / `MONTHLY_CAP`）暂停，并在任务控制卡与用量弹窗内支持一键追加 `+$0.50`、单次不限或取消任务。
- **无状态 4 项连接体检（`ConnectionHealthEngine.kt`、`SettingsScreen.kt`）**：消耗 `0` Token 一键检测手机联网通道、系统/本地代理探测（`PhoneHttp`）、GitHub `update.json` 可达性与个人 BYOK `/models` 端点连通性。
- **项目空间总览与长期目标（`NodesWorkspaces.kt`、`WorkspaceScreens.kt`）**：为每个工作区增加可编辑的持久**项目目标**，联动显示当前空间下的文件数、记忆数、任务数、产物数与累计开销。
- **四步首用引导与 20 项标准内核基准（`StandardBenchmarks.kt`、`DiagAndGitScreens.kt`、`ThreadUsageAndDialogs.kt`）**：无 Key 欢迎卡片升级为 `1.本机内核 -> 2.连接体检 -> 3.填 Key -> 4.首任务` 四步直达引导；内置确定性 20 项标准测试集（文件/回滚、OOXML 校验、沙箱、安全闸门与预算/记忆恢复），支持在「自检 -> 运行 20 项基准」真机一键验证。

### 修复与验证
- **单测与覆盖率扩容**：新增 `BudgetAndBenchmarksTest` 与 `DraworkSmokeAndroidTest.standardBenchmarks_runAllPassOnRealDevice`；实测 **`81 / 81`** 项单元测试（9 组套件）在 `zh-CN` / `en-US` 双语环境全部通过（JaCoCo `0.8.12` 全包行覆盖率 `16.08%`，`harness` 内核包 `31.5%`），`134 / 134` 项二进制校验一致。

---

## [0.2.6] - 2026-12-14

### 新增与优化
- **多层安卓系统代理自动探测（`PhoneHttp.kt`、`DraApp.kt`）**：按 `系统 / Wi-Fi ProxyInfo -> JVM ProxySelector -> 本机 HTTP/SOCKS 端口 -> 直连自动回退` 联动 VPN TUN 路由与 `NetworkCallback` 热刷新，全面支持 GitHub、HuggingFace、BYOK 模型网关、联网搜索与海外视频解析自动走本机代理。
- **多轮 / 子智能体 Token 与生成速度精准统计（`ModelCapabilities.kt`、`ModelByokGateway.kt`、`AgentLoop.kt`、`AccessTier.kt`）**：准确累加多步工具调用与 `/multi` 并发子代理的 Prompt/Output/Cache Token；隔离 `TTFT` 首字延迟与流式单帧突发耗时失真（`computeGenTps`）；7 日活跃柱状图接入真实 Token 权重 (`TurnsLedger`)。
- **GitHub Release 与应用内更新日志闭环（`.github/workflows/release-apk.yml`、`AppUpdateEngine.kt`、`ProfileAndAboutScreens.kt`）**：CI 发版自动从 `CHANGELOG.md` 与 `CHANGELOG_ZH.md` 提取对应版本变更写入 `dist/update.json` 与 Release 描述；应用内更新新增代理优先 + `update.json` 兜底抗限流，并按当前语言智能萃取清晰更新日志（离线时仍展示最近 3 版内嵌日志）。
- **开源版 1080p 横屏宣传片**：新增 [docs/media/drawork_showcase_landscape.mp4](docs/media/drawork_showcase_landscape.mp4)（`1920×1080`，`5.88 MB`）并嵌入双语 `README`，同步产出口径统一的 `1080×1920` 竖屏短视频用于小红书/抖音分发。

### 修复与真机验证
- **英文模式全量无泄漏对齐与 AST 单测门禁**：彻底清理悬浮小窗、后台服务、崩溃导出、语音控制与扩展中的中文硬编码（`S.isZh()`），并在 `UiComponentsAndRoutesTest` 固化静态回归检查。
- **实体机实测验证（`Xiaomi M2012K11AC · Android 13`）**：真机跑通 `DraworkSmokeAndroidTest`（`3 / 3` 全绿）及冷启动（`414 ms`）、中英文实时更新日志拉取、全界面 173 节点英文遍历（**0 中文残留**、零崩溃）。

---

## [0.2.5] - 2026-12-14

### 新增核心能力
- **持久化 `KernelTask` 任务状态机（`KernelTaskStore.kt`、`AppStateKernelTasksExtensions.kt`）**：在 `<filesDir>/tasks/` 原子持久化 ReAct 轮次上下文与工具轨迹，支持 `PENDING` / `RUNNING` / `PAUSED` / `WAITING_APPROVAL` / `RETRYING` / `INTERRUPTED` / `FAILED` / `COMPLETED` / `CANCELLED` 完整状态流转，落地**暂停、无损恢复、重试、取消**与杀后台冷启动自动标定恢复（`markInterruptedOnColdBoot`）。
- **三档执行沙箱与确定性结果校验器（`SandboxPolicy.kt`、`ResultVerifier.kt`）**：强制执行 `READ_ONLY`（只读）、`WORKSPACE_WRITE`（工作区内可修改）与 `FULL_ACCESS`（完全访问）策略，阻断目录逃逸与私有密钥/配置读取；自动从子进程环境变量剥离 `API_KEY`/`TOKEN`/`PASSWORD`/`KEYSTORE`；对导出 Excel/Word/PDF 文件头与 Python/JS 未捕获堆栈执行确定性二次校验。
- **GUI 执行控制中心（`ControlCenterWidgets.kt`）**：新增 `KernelControlBar` 实时状态控制条、三档沙箱即时切换器、实时沙箱审计日志流与断点任务恢复卡。
- **工作区产物注册表、`[[wikilink]]` 知识图谱与 `app_flow` 确定性动作流（`WorkspaceArtifactEngine.kt`、`LocalAppScripts.kt`）**：记录生成文档/报表/网页哈希并自动写入 `MemoryStore` 双链笔记，加速 SAF 目录索引；支持 `click`/`type`/`scroll` + 文本断言的多步 `app_flow` 无障碍确定性微流程。
- **声明式 Skill SDK 扩展引擎（`SkillSdkEngine.kt`、`CapabilitiesScreens.kt`）**：支持导入 `.zip` / `drawork-skill.json` 技能包，动态注册自定义 Python/Node 工具（`skill__<id>__<tool>`），激活前强制弹出权限预审，未授权绝不注入工具 Schema。
- **Git 持久化研发进度账本（`docs/PROGRESS.md`）**：将里程碑进度、测试基线与发版清单一并提交入库，防止本地会话清理后上下文丢失。

### 修复与验证
- **全量英文一致化（`ToolsCatalog.kt`、`SkillMarketMcp.kt`）**：核验全部 **51 项内置工具**、能力市场、Skill 模板与提示词全量英文化并新增自动化断言，8 组测试套件 **74 / 74 用例全绿通过**。
