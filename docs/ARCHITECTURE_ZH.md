# Drawork 架构与 Dra Kernel 内核深度解析

Drawork 是一个完全运行在 64 位 Android 手机端（`arm64-v8a` 与 `x86_64`）的**本地 AI Agent 与执行内核**。不同于只在云端运行、本地仅套聊天壳的 AI 客户端，Drawork 将完整的编排循环（**Dra Kernel**）、双语言原生运行时（**CPython 3.13.9** 与 **Node.js 26.10.0**）、纯 JVM **Eclipse JGit**、分层权限与污染追踪门禁、文件快照回滚以及系统级无障碍操控全部内嵌在 Android 安装包中，本地直连执行。

> **机型支持**：已于 **Xiaomi M2012K11AC（Android 13）** 与 **一加 15（Android 17）** 实机验证；**理论支持所有 Android 8.0+ 机型**（`API 26+` · `arm64-v8a` 与 `x86_64`）。
>
> 📖 **English Documentation**: See [ARCHITECTURE.md](ARCHITECTURE.md)

---

## 1. 全链路内核架构图

```mermaid
flowchart TB
    subgraph UI["Jetpack Compose 交互层与系统实况"]
        Chat["对话线程 / 输入框 / /multi / @子智能体"]
        DiffUI["TurnFileChangesCard (Unified Diff + 一键回滚)"]
        ApprUI["ApprovalScreen (不可逆硬闸 + 外源污染徽章)"]
        DiagUI["本地引擎自检面板与 TTFT / tok/s 用量统计"]
        Island["DynamicIslandBridge (Android 16+ 实况与厂商灵动岛)"]
    end

    subgraph Kernel["Dra Kernel（端侧 Agent 编排内核）"]
        Loop["AgentLoop（流式多轮 / 中途插话 / 上下文压缩）"]
        Tier["AccessTier 权限网关 + 不可逆硬闸 + Taint 污点标记"]
        Ckpt["TurnCheckpointStore（轮次前置快照与秒级恢复）"]
        Mem["MemoryStore（BM25 全文检索 + [[双链]] 图谱）"]
        Sub["并发工具池（单轮 <=4 并发 + 硬件自适应子代理并发）"]
    end

    subgraph Runtimes["内嵌原生与系统执行环境"]
        Py["CPython 3.13.9 (libdraworkpy.so + libpython3.13.so JNI)"]
        Node["Node.js 26.10.0 (Javet V8Runtime + SHA-512 npm 沙箱)"]
        Git["Eclipse JGit + aarch64 toybox 0.8.6"]
        A11y["DraAccessibilityService 控件树引擎 + 小窗浏览器"]
        Sched["AutomationScheduler (AlarmManager + WorkManager)"]
    end

    subgraph Security["零遥测 BYOK 密钥与二进制溯源"]
        Vault["ByokStore (AndroidKeyStore AES-256-GCM)"]
        Prov["BINARY_PROVENANCE.md（134 份原生二进制全量清单）"]
    end

    UI <--> Kernel
    Kernel <--> Runtimes
    Vault --> Loop
    Loop --> Island
    DiffUI <--> Ckpt
    ApprUI <--> Tier
```

---

## 2. 核心子系统实现细节

### 2.1 Dra Kernel 编排主循环（`AgentLoop.kt`、`GlobalKernelConfig.kt`）
* **工作区互斥锁与开局检索**：每次 `runTurn` 获取当前工作区粒度的执行锁，通过 `MemoryAutoDistiller` 与本地 **BM25 `MemoryStore`** 自动召回长期记忆卡片和 `[[wikilink]]` 知识图谱，并注入本机硬件环境与工具定义。
* **上下文压缩（`ContextCompactor`）**：发包前由 `compactHistoryMessages` 自动压缩长对话历史，强制将 `tailStart` 对齐至 `"user"` 轮次边界，保证工具调用（`tool_calls`）与工具结果（`tool_result`）成对完整，避免出现连续 `assistant` 消息导致的接口拒收；循环内部通过 `pruneStaleToolMessagesInPlace` 实时裁剪过时的大体积工具返回。
* **高鲁棒流式循环**：
  * 手机端直连 OpenAI Chat Completions、OpenAI Responses、Anthropic Messages 与 Gemini 原生协议，不经过任何中间代理服务器。
  * 内置流式瞬时断连重试（退避 `2s * round`，最多 2 次）、空回复唤醒纠偏（`emptyRecoveryCount < 2`），以及运行期中途纠偏指令注入（`lateSteers`）。
  * 当批内不含阻塞交互工具 `ask_user` 时，自动开启并发执行池（最多 `minOf(4, toolCalls.size)` 路并行）。

### 2.2 端侧原生多语言运行时（`EngineRuntimes.kt`、`EnginePy.kt`）
* **内嵌 CPython `3.13.9`（`libdraworkpy.so` + `libpython3.13.so`）**：
  * 启动校验并安全解压 `stdlib.zip`（`EnginePy.kt` 内置路径穿越校验）。
  * 所有 `Pyx` JNI 调用严格固定到单线程 `pyPool` 执行，完全匹配 CPython GIL 线程亲和性。
  * 自动注入工作区上下文 `_dra_ns`（`rows`、`text`、`ws_dir`），并支持运行期动态拉取纯 Python 轮子写入工作区 `pylibs/` 目录（真机实测：模型在无预装 `openpyxl` 时自主下载 wheel 到本地 `pylibs/` 并生成多表单带公式 `.xlsx` 财务报表）。
* **内嵌 Node.js `26.10.0`（Javet `NodeRuntime`）**：
  * 运行于独立的 `4 MB` 原生栈线程 `drawork-node`。
  * 显式放开 `V8Runtime.allowEval(true)`（`allowCodeGenerationFromStrings`），配合 `NodeRuntime.await()` 驱动异步微任务、定时器与 `Promise` 结算；超时后立即终止并重建 Isolate（`resetNodeExecutor`），杜绝主线程卡死。
  * `buildWrappedJsScript` 同时兼容 `return`、表达式求值、`result = ...`（自动清理并回读 `globalThis.result`）与 `console.log` 输出；内建纯 JS `npm` 包安装器（`install_tool`，BFS 解析传递依赖上限 `maxDeps = 48`），强制校验 tarball 的 `SHA-512` `integrity`。
* **Eclipse JGit 与 Android 系统工具箱**：
  * 通过纯 JVM **JGit** 提供工作区内的 `git_status`、`git_diff`、`git_log`，并在每次执行前后与 Android SAF 外置目录双向增量同步（`pullSafToMirrorIfNeeded` / `syncMirrorToSafSince`）。
  * 整合 `aarch64 toybox 0.8.6-android`（`sh`、`curl`、`tar`）以及 Android 原生 `MediaMetadataRetriever`（`video_extract_frames` 本地视频关键帧宫格抽帧）。
* **硬件自适应档位（`AdaptiveEnvProfile`）**：
  * 按设备真实内存与 CPU 核数自动定档：`HIGH`（`>= 9500 MB` 且 `>= 8 核`，并发=5）、`BALANCED`（并发=3，Shell 超时 `20s` / 脚本超时 `35s`）、`COMPACT`（`<= 3600 MB` 或 `<= 4 核`，并发=2）。

### 2.3 安全防线：权限档位、不可逆硬闸、外源污点与秒级回滚
* **双档位权限门禁（`AccessTier.kt`）**：
  * **`GUARDED（改动前先问你，默认）`**：`fs.read`、`net`、`ASK_EXEMPT` 内部状态工具与只读屏显探查自动放行；所有 `fs.write`、`shell` 与 `system` 动作均弹出 `ApprovalScreen` 等待人工放行；未知动作分类采取 Fail-Closed 拒绝策略。
  * **`FREE（全权放行）`**：需阅读风险并完成数秒倒计时确认后方可开启，执行前仍自动录制工作区快照并全量落盘审计日志（`files/turns/`）。
* **不可逆高危动作硬闸（`RiskClass.IRREVERSIBLE`）**：
  * 覆盖 `delete_file` / `remove_tool` / `memory_delete` / `job_kill`、高危 Shell/Python/JS 删除模式（`rm -rf`、`shutil.rmtree`、`fs.rm`、`pm uninstall`、HTTP `POST/DELETE/PUT`）、敏感支付与系统包名（支付宝、微信、安装包安装器）以及发送/转账/卸载类控件操作。
  * 在 `GUARDED` 模式下强制隐藏「本轮全部放行」按钮，仅保留单次授权或拒绝。
* **外部不可信输入污点隔离（`untrustedSourceTag`）**：
  * 网页抓取/搜索、视频字幕、外部 `mcp__*` 工具输出或外置 `/sdcard` / `/download` 文档（`.pdf`、`.docx`、`.csv`、`.html` 等）一旦进入上下文，即激活污点标记；后续触发 Shell、系统操控或删除动作时，界面亮出橙色 **`外源输入已标记`** 警示并降级为逐次人工确认。
* **每轮快照与一键回滚（`TurnCheckpointStore.kt`）**：
  * 将改动前文件基线落盘到 `<filesDir>/checkpoints/`（单文件上限 `512 KB`，`FREE` 模式下预存最多 60 个 `<= 256 KB` 文件），对话卡片直接提供 **Unified Diff 审阅 + 一键回滚**。

### 2.4 本地加密库与系统原生联动
* **硬件级 KeyStore 密钥库（`ByokStore`）**：全部个人 API Key 仅经 `AndroidKeyStore`（`dra_byok_aes256_v1`，`AES/GCM/NoPadding`）加密存于本机，零遥测、零后端上传。
* **语义化无障碍操控与跨厂商灵动岛**：
  * `DraAccessibilityService` 抓取多窗口 `UiNodeSnap` 控件树（元素文本、`viewId`、`bounds` 与可点击祖先溯源），告别瞎猜屏幕像素坐标。
  * `DynamicIslandBridge` 原生适配 Android 16+ `Notification.ProgressStyle`、小米 HyperOS 焦点通知（`miui.focus.param`）、ColorOS 流体云、OriginOS 原子岛、鸿蒙/MagicOS 实况窗与 OneUI Now Bar。
  * `AutomationScheduler` 融合 `AlarmManager` 精准唤醒与 `WorkManager` 前台任务，后台定时巡检不受息屏打断。

---

## 3. 真机实测性能与体积数据

以下数据全部来自 **`Xiaomi M2012K11AC`（Redmi，Android 13 / SDK 33，aarch64，8 核 CPU，7609 MB RAM）** 运行正式签名版 **`v0.2.4`**（`arm64-v8a` Release 包）的实机测量记录：

| 评测维度 | 真机实测数值 (`83d7db0d`) |
| :--- | :--- |
| **冷启动耗时 (`am start -W`)** | `271 ms – 406 ms`（`LaunchState: COLD`） |
| **Release APK 安装包体积** | `arm64-v8a` 分包 **`64.9 MiB`**（`68,004,283 B`），较 `universal` 版 `153.3 MiB` 瘦身 **58%** |
| **自适应硬件档位** | `BALANCED`（并发=`3`，Shell 超时=`20s`，脚本超时=`35s`） |
| **内嵌 CPython 运行时** | `Python 3.13.9`（`Clang 18.0.4`），**`15 / 15` 核心扩展模块就绪** |
| **内嵌 Node.js 运行时** | `Node.js 26.10.0`（`Javet`），`run_js` `BigInt` 运算核验 **`~2s`（1 步完成）** |
| **在线模型实测吞吐 (`DeepSeek V4.1 Flash`)** | 首字延迟 **`TTFT: 435 – 532 ms`**，纯生成速度 **`234.6 – 346 tok/s`**，提示词缓存命中率 **`88% – 97%`** |
| **内置本地工具集** | **8 大分组共 51 个内置工具**（`file`: 11, `agent`: 9, `sys`: 8, `net`: 7, `data`: 6, `mem`: 5, `plan`: 3, `doc`: 2）+ **MCP** + **`SKILL.md`** |
| **预编译原生依赖审计** | **`134`** 个二进制资产全量建档于 [`BINARY_PROVENANCE.md`](../BINARY_PROVENANCE.md)（含 `66` 个 `arm64-v8a` `.so`） |

---

## 4. 核心源码模块索引

| 模块路径 | 职责说明 |
| :--- | :--- |
| `app/app/src/main/java/com/dra/app/harness/AgentLoop.kt` | 流式编排主循环、上下文压缩注入、并发工具执行与自动重试 |
| `app/app/src/main/java/com/dra/app/harness/KernelTaskStore.kt` | 持久化任务状态机（暂停/无损恢复/重试/冷启动中断恢复） |
| `app/app/src/main/java/com/dra/app/harness/SandboxPolicy.kt` | 三档执行沙箱（只读/工作区写/完全访问）、环境变量脱敏与审计日志环 |
| `app/app/src/main/java/com/dra/app/harness/ResultVerifier.kt` | 写入文件、OOXML/PDF 文件头与 Python/JS 异常堆栈确定性二次校验 |
| `app/app/src/main/java/com/dra/app/harness/WorkspaceArtifactEngine.kt` | 工作区产物索引、`[[wikilink]]` 双链知识关联与 SAF 快速索引 |
| `app/app/src/main/java/com/dra/app/harness/SkillSdkEngine.kt` | 声明式 `.zip` / `drawork-skill.json` 技能包引擎与权限预审网关 |
| `app/app/src/main/java/com/dra/app/ui/screens/ControlCenterWidgets.kt` | GUI 执行控制中心状态条、沙箱档位切换、审计流水与断点恢复卡 |
| `app/app/src/main/java/com/dra/app/harness/GlobalKernelConfig.kt` | 内核提示词构建、`ContextCompactor` 与旧工具输出裁剪 |
| `app/app/src/main/java/com/dra/app/harness/EngineRuntimes.kt`（及 `EngineGitAndShell.kt`、`EngineNodeNpm.kt`） | CPython 3.13、Javet Node.js v26、npm SHA-512 安装、JGit、Toybox 与 `DiagReport` |
| `app/app/src/main/java/com/dra/app/harness/EngineNet.kt`（及 `PhoneHttp.kt`、`VideoExtractors.kt`、`VideoDeconEngine.kt`） | HTTP 请求传输、多平台视频抓取与口播/时间轴拆解引擎 |
| `app/app/src/main/java/com/dra/app/harness/ToolsCatalog.kt` | 8 大分组 51 个内置工具的 OpenAI JSON-Schema 定义 |
| `app/app/src/main/java/com/dra/app/harness/AccessTier.kt` | `GUARDED`/`FREE` 权限网关、不可逆高危硬闸、外源污点标记与 `DraLog` |
| `app/app/src/main/java/com/dra/app/harness/TurnCheckpointStore.kt` | 轮次前/操作前文件快照持久化与一键回滚 |
| `app/app/src/main/java/com/dra/app/harness/ModelByokGateway.kt`（及 `ByokStore.kt`、`ModelCapabilities.kt`） | 多协议大模型直连网关与 `AndroidKeyStore`（AES-256-GCM）加密存储 |
| `app/app/src/main/java/com/dra/app/harness/PhoneControlEngine.kt`（及 `PhoneControlAppActions.kt`、`PhoneControlCatalog.kt`、`DraAccessibilityService.kt`） | 多窗口语义无障碍控件树、应用 DeepLink 调度与触控执行引擎 |
| `app/app/src/main/java/com/dra/app/harness/AppUpdateEngine.kt` | 应用内 GitHub Releases 更新检查与 `SHA256SUMS` 校验器 |
| `app/app/src/main/java/com/dra/app/ui/kit/FloatingMiniBrowser.kt`（及 `FloatingMiniBrowserBridge.kt`、`FloatingMiniBrowserComponents.kt`） | 悬浮 DOM 点选/框选调试小窗与 AI 实时热更新器 |
| `app/app/src/main/java/com/dra/app/harness/DynamicIslandBridge.kt` | Android 16+ 实况与多厂商系统灵动岛桥接 |
| `app/app/src/main/java/com/dra/app/harness/AutomationScheduler.kt` | `AlarmManager` + `WorkManager` 后台定时自动化调度器 |
| `app/app/src/main/java/com/dra/app/harness/MemoryStore.kt` | 本地 BM25 记忆检索引擎与 `[[wikilink]]` 知识图谱 |
| `app/app/src/androidTest/java/com/dra/app/DraworkSmokeAndroidTest.kt` | 真机 Compose UI、双语切换、KeyStore 与 AccessTier 冒烟测试集 |
