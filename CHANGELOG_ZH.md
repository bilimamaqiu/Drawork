# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版）。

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

---

## [0.2.4] - 2026-12-12

### 新增与门面治理
- **真机 `androidTest` Compose UI 冒烟测试与 CI 门禁**：新增 `DraworkSmokeAndroidTest.kt`，覆盖冷启动零敏感权限阻塞、设置页中英文切换、`AndroidKeyStore` 真机硬件加密闭环与 `AccessTier` 防呆/污点门禁；`.github/workflows/ci.yml` 新增 `:app:assembleDebugAndroidTest` 每次推送自动编译校验。
- **全套英文版真机实拍 GIF 与实景图**：新增 `docs/media/en/` 下 3 条英文版实拍动图与 9 张英文 UI 实景图；修复标准 `Apache-2.0` `LICENSE` 识别、配置仓库 Homepage / 精简 About / 1280×640 社交预览横幅与 Topics 标签。

### 修复与工程重构
- **拆解剩余 5 个超 1,500 行巨型文件**：将 `FloatingMiniBrowser.kt`、`EngineRuntimes.kt`、`ModelByokGateway.kt`、`EngineNet.kt`、`PhoneControlEngine.kt` 拆分为职责清晰、均在 **800 行以内**（最高 788 行）的独立模块。
- **消除全部 9 处 Kotlin 空 `catch` 块**：引入 `DraLog.w` 统一告警日志，不再静默吞异常。
- **英文模式全量细节补齐与预设修复**：完成 `@` 内置子智能体模板（`@CodeReviewer` / `@MarketAnalyst` / `@PaperReader` / `@WebDesigner` / `@DataChecker`）与真机环境自检摘要双语适配；修复 DeepSeek 预设中 `deepseek-v4-pro` 缺少推理档位导致无法直接保存的问题；应用内更新日志列表收敛为显示最近 **3** 个版本，并补充 `run_js` 异步桥接单测。

---

## [0.2.3] - 2026-12-12

### 新增
- **应用内 GitHub Release 检测更新与发行日志查看器**：端侧直连 `api.github.com/repos/bilimamaqiu/Drawork/releases`（[AppUpdateEngine.kt](app/app/src/main/java/com/dra/app/harness/AppUpdateEngine.kt)），支持启动静默防抖检测与「个人 / 关于 / 设置」一键手动检测；自动匹配当前设备 ABI（`arm64-v8a` / `x86_64` / `universal`）安装包并读取 `SHA256SUMS`（支持一键复制校验值）；弹窗展示最近多个版本的完整更新日志与发布会详情（不申请敏感静默安装权限 `REQUEST_INSTALL_PACKAGES`，交由系统浏览器安全下载安装）。
- **中英双语自动跟随系统与全量适配**：新增 `跟随系统 (Auto)` / `中文` / `English` 语言档位（默认随系统区域自动匹配并在切回前台时即时生效），补齐开源协议与隐私边界对话框、环境自检面板、文件预览、调试小窗工具条、长图/PDF 导出卡片与交互提示的英文翻译，清理英文模式残留中文。
- **Dra Kernel 架构深挖文档与真机实录**：新增 [docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md) 与 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)、真机基准数据（`Xiaomi M2012K11AC`）、实录演示动图与 UI 实景画廊。

### 修复
- **内嵌 Node.js 26 (`run_js`) 执行修复**：在 [EngineRuntimes.kt](app/app/src/main/java/com/dra/app/harness/EngineRuntimes.kt) 初始化及调用 `NodeRuntime` 时显式开启 `allowEval(true)`，修复默认禁止动态代码生成导致 `AsyncFunction` 失败的问题；同步清理并兼容 `result = ...`、表达式与 `console.log` 多路返回。已在 `Node.js 26.10.0`（`BigInt`）+ `CPython 3.13.9` 真机并行子代理场景验证通过。
- **品牌命名统一**：清理界面及提示文案中残余标识，全文统一为 `Drawork`。
