# Drawork 架构与 Dra Kernel 内核深度解析（`v0.3.4`）

Drawork 是一个完全运行在 64 位 Android 手机端（`arm64-v8a` 与 `x86_64`）的**本地 AI 执行内核 + 免 Root 3 路隔离官方 CLI 多后端枢纽**（遵循 `Apache-2.0 + Section 10 NO CLAUDE Exclusion (Apache-2.0-NC-1.0)` 协议）。不同于只在云端运行、本地仅套聊天壳的 AI 客户端，Drawork 将完整的编排循环（**Dra Kernel**）、多语言原生运行时（**CPython 3.13.9**、**Node.js 26.10.0**、**Eclipse JGit**、**Sherpa-ONNX**）、免 Root **Debian 12 ARM64 PRoot** 官方客户端容器（独立隔离运行 **OpenAI Codex**、**DeepSeek DSH**、**Google Antigravity `agy`**）、硬件级 Fail-Closed 密钥库、文件快照回滚与双擎 Phone-use 操控全部封装于原生 Jetpack Compose 应用内。

> **机型支持**：已于 **Xiaomi M2012K11AC（Android 13）** 全量验证、**一加 15（Android 17）** 部分验证；**支持 Android 8.0–15（`minSdk = 26`，`targetSdk = 35`，`arm64-v8a` 与 `x86_64`）**。
>
> 📖 **English Documentation**: See [ARCHITECTURE.md](ARCHITECTURE.md)

---

## 1. 全链路内核架构图

```mermaid
flowchart TB
    subgraph UI["Jetpack Compose 原生交互层（零终端黑框）"]
        Chat["对话线程 / 输入框 / 4 引擎热切 / /multi / @子智能体"]
        AuthUI["聊天内三步可视化授权卡 + 悬浮小窗 (白名单 + Popup WebView)"]
        DiffUI["TurnFileChangesCard (Unified Diff + 一键回滚)"]
        ApprUI["ApprovalScreen (不可逆硬闸 + 外源污点徽章)"]
        Island["DynamicIslandBridge (自有单色 ic_stat_drawork + 厂商灵动岛)"]
    end

    subgraph Kernel["Dra Kernel（端侧 Agent 编排内核）"]
        Loop["AgentLoop（流式多轮 / 中途插话 / 上下文压缩 / UsageFact / turnId+turnGen）"]
        Tier["SandboxPolicy + AccessTier + 不可逆硬闸 + Taint 污点标记"]
        Ckpt["TurnCheckpointStore (turn_cp / pre_action) & SessionStore (自动重建索引)"]
        Mem["MemoryStore（三层 Global/Workspace/Session 隔离 + 密钥脱敏 + BM25）"]
        Sub["并发工具池（单轮 <=4 并发 + 硬件自适应子代理并发）"]
    end

    subgraph Runtimes["内嵌 64 位原生与系统执行引擎"]
        Py["CPython 3.13.9 (libdraworkpy.so + libpython3.13.so JNI)"]
        Node["Node.js 26.10.0 (Javet V8Runtime + SHA-512 npm 沙箱)"]
        Git["Eclipse JGit + aarch64 toybox 0.8.6 + Sherpa-ONNX 离线语音"]
        PhoneUse["双擎 Phone-use（42 项零权限 Intent + 隐形小窗 + 无线 ADB / Shizuku 虚拟屏）"]
        Sched["AutomationScheduler (防重入 + AlarmManager + WorkManager) + LocalRunService"]
    end

    subgraph Backends["免 Root Debian 12 ARM64 PRoot 官方多后端枢纽"]
        PRoot["LinuxContainerEngine + Archives（原子切换 + /proc 进程树清理 + /workspace 映射）"]
        Slots["独立隔离目录：/var/drawork/backends/{codex, dsh, agy}（不挂载宿主 /Download）"]
    end

    subgraph Security["零遥测硬件密钥库与供应链溯源"]
        Vault["ByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) + 0600 状态自动清扫"]
        Prov["BINARY_PROVENANCE.md（140 项精确审计）+ full-backends-lock.json"]
    end

    UI <--> Kernel
    Kernel <--> Runtimes
    Kernel <--> Backends
    Vault --> Loop
    Vault --> Backends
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
  * 手机端直连 OpenAI Chat Completions、OpenAI Responses、通用 Messages API 与 Gemini 原生协议，不经过任何中间代理服务器；设置页支持按需开启局域网私网 HTTP（Ollama / vLLM）。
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
* **硬件级 KeyStore 统一密钥库（`ModelByokGateway.kt` & `OfficialBackendEngine.kt`）**：个人 API Key 与全部官方多后端密钥统一经 `ByokVaultCrypto`（`AndroidKeyStore AES/GCM/NoPadding` `v1:` 封装，KeyStore 异常时 fail-closed 仅存内存）保护；临时登录链接（`?token=...`）严禁写入 `backends_state.json`（强制 `0600` 权限并在冷启动自动清扫旧残留）。
* **双擎 Phone-use、单色通知图标与并发会话隔离**：
  * 开箱零权限提供 **42 项 Android Intent / DeepLink 快捷动作** + 悬浮小窗浏览器（含堆叠 Popup WebView 与 ES2024 适配层），按需升级 `DraAccessibilityService` 语义 `UiNodeSnap` 控屏与无线调试 / Shizuku `VirtualDisplay` 后台虚拟屏（`Phone-use v2`）。
  * `DynamicIslandBridge` 采用基于自有 `brand.png` 提取的纯白透明单色小图标 `ic_stat_drawork.png`，原生适配 Android 16+ `Notification.ProgressStyle`、小米 HyperOS、ColorOS、OriginOS、鸿蒙/MagicOS 与 OneUI。
  * `LocalRunService` 按 `sessionId` 以 `ConcurrentHashMap<String, SessionNoticeState>` 隔离并发会话通知与点击跳转（`stopSession`），并配合 `AutomationScheduler` 实现息屏定时唤醒。

### 2.5 免 Root Debian 12 ARM64 多后端枢纽（`LinuxContainerEngine.kt`、`LinuxContainerArchives.kt`、`OfficialBackend*.kt`）
* **零终端黑框 · 三路用户态隔离**：在 `/var/drawork/backends/{codex,dsh,agy}/home` 独立运行原版 **Codex CLI（`0.178.0`）**、**DeepSeek DSH（`0.3.0-rc.4`，真实 `dsh --profile headless --json`）** 与 **Antigravity（`agy 1.6.0`）**，配套原子切换安装（`.debian_ready_v2` + 550 MB 空间预检）、不挂载宿主 `/Download`、`BackendPathMapper` `/workspace` 映射、`/proc` 进程树级联终止，以及严格 fail-closed 的 `--version`（`rc == 0`）与实时在线 `/models` API Key 验真。注：PRoot 属于应用 UID 内的用户态路径与 HOME 隔离，而非内核级虚拟机边界。
* **零重复增量思考流、DSH 真实用量与诚实 CLI 报错**：通过 `emitReasoningIncrement()` 仅推送增量切片彻底根治 $O(N^2)$ 思考重复，解析 DSH `status.step_end.usage` 真实 Token 写入 `UsageFact`，解包嵌套 `reason.error.message` / `turn.failed` 诊断，并经 `finalizeCliTurnResult()` 防止非零退出码 `stderr` 冒充助手正文。
* **`Lite` / `Full` 双版交付**：`Lite` 提供进度条与 `自动源 / 国内源 / 海外源` 按需安装；`Full`（`arm64-v8a`）按 `scripts/full-backends-lock.json` 锁定版本与校验摘要全离线打包（`Codex + DSH + agy + Node v26.15.0`），首次启动自动初始化。

---

## 3. 真机实测性能与体积数据

以下数据全部来自 **`Xiaomi M2012K11AC`（Snapdragon 870，8 核 CPU，7609 MB RAM，Android 13 / SDK 33，aarch64）** 的直接实机测量与 CI 校验记录：

| 评测维度 | 真机与 CI 实测数值 (`83d7db0d`) |
| :--- | :--- |
| **正式签名包冷启动与内存基线（`v0.2.7`）** | **`292 ms`**（`LaunchState: COLD`；`v0.2.6` 为 `265 ms`），**`94,171 KB`（约 `92.0 MB`）TOTAL PSS** |
| **单元测试套件（`:app:testLiteDebugUnitTest`，`v0.3.4`）** | **21 组套件共 `154 / 154` 全绿**（中/英双语） |
| **JaCoCo 强制门槛与零错误 Lint** | **`com/dra/app/harness >= 60%`** · **`com/dra/app/data/local >= 65%`** · **Android Lint `0` 错误**（`abortOnError = true`） |
| **内嵌 CPython 与 Node.js 运行时** | `Python 3.13.9`（`15 / 15` 核心扩展就绪）+ `Node.js 26.10.0`（`Javet`，`BigInt` 约 `2s` 完成） |
| **3 路隔离官方 CLI 后端实机验收（`v0.3.4`）** | `Debian 12.15` + `Node v26.15.0` + 真实 `dsh --profile headless --json`（`deepseek-account` 实机 `RC=0` 回复并回采真实 Token） |
| **在线模型实测吞吐（`DeepSeek`）** | 首字延迟 **`TTFT: 435 – 532 ms`**，纯生成速度 **`234.6 – 346 tok/s`**，提示词缓存命中率 **`88% – 97%`** |
| **内置本地工具集** | **8 大分组共 52 个内置工具** + **动态 MCP** + **声明式 `.zip` Skills** |
| **预编译原生依赖精确审计** | **`140`** 项二进制资产全量精确建档于 [`BINARY_PROVENANCE.md`](../BINARY_PROVENANCE.md) |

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
| `app/app/src/main/java/com/dra/app/harness/ToolsCatalog.kt` | 8 大分组 52 个内置工具的 OpenAI JSON-Schema 定义 |
| `app/app/src/main/java/com/dra/app/harness/OfficialBackendEngine.kt`（及 `OfficialBackendModels.kt`、`OfficialBackendInstallers.kt`、`OfficialBackendAuth.kt`） | 3 路官方 CLI 多后端执行引擎（`Codex`、`DSH`、`agy`）、`BackendPathMapper` 与 fail-closed 认证验真 |
| `app/app/src/main/java/com/dra/app/harness/LinuxContainerEngine.kt`（及 `LinuxContainerArchives.kt`） | 免 Root Debian 12 ARM64 PRoot 原子切换、流式哈希校验与 `/proc` 进程树清理 |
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
