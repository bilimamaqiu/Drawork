<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="116" height="116" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>把完整 AI 智能体与执行内核装进口袋 · On-Device Mobile AI Agent & Execution Kernel</strong></p>
  <p>
    <a href="README.md">简体中文</a> ·
    <a href="README_EN.md">English</a> ·
    <a href="https://github.com/bilimamaqiu/Drawork/releases/latest">下载最新 APK / Download Latest</a> ·
    <a href="THIRD_PARTY_NOTICES.md">开源技术声明 / Third-Party Notices</a>
  </p>
  <p>
    <code>Android 8.0+ (arm64-v8a + x86_64)</code> · <code>Apache-2.0</code> · <code>100% 本地内核 + 自备 API (BYOK)</code> · <code>52 项端侧工具</code> · <code>/multi 多模型并发</code>
  </p>
</div>

---

**Drawork** 是一款 **Agent 与核心执行内核（Kernel）全部原生运行在手机本地** 的开源 Android AI 工作站。

市面上大多数移动端 AI 应用本质上只是“联网聊天壳”——离开云端 Agent 服务器就无法执行任何真实任务。**Drawork 完全不同：从 ReAct 决策循环、多步工具编排、并行子智能体调度、权限风险闸门、单轮快照回滚，到 CPython 3.13 / Node.js v26 / JGit 原生运行时，整个智能体内核 100% 驻留在你的手机内部运行。** 你只需填入自己的大模型 API Key（或连接局域网 Ollama），即可零中间商延迟地让手机变成真正可干活的随身生产力终端。

> **立即体验**：前往 [GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest) 下载 `*-universal-debug.apk` 即可直接安装使用（支持真机 `arm64-v8a` 与模拟器 `x86_64`，首次启动无需任何账号注册）。

---

## 为什么你会爱上 Drawork（核心优势）

### 1. 手机端原生 Agent + 手机端独立内核，而非“远程壳”
- **端侧完整智能体内核（`AgentHarness` + `AgentLoop` + `GlobalKernelConfig`）**：多轮思考、并行 Tool-Calling、上下文压缩、失败自动重试、全局回答风格与执行纪律（`工程严谨` / `杂志排版` / `汇报精简` + 自定义全局指令）全部由本机 Kotlin 内核直接驱动。
- **端侧安全闸门与一键后悔药（`TurnCheckpointStore` + `AccessTier`）**：文件读写、网络抓取、Shell 命令与系统操控按风险等级自动校验或弹窗授权；AI 每一轮对工作区文件的新建、修改、删除都会在本地保留前置快照，**改坏了点一下直接回滚到上一轮状态**。
- **独立并行子智能体（`subagent_start`）**：遇到调研对比、多模块审计或复杂文档拆解时，手机本地内核可同时拉起多个命名子智能体并行工作（带独立执行步骤与思考流展示），完成后自动汇总结果。

### 2. 真原生计算与开发环境装进口袋
- **CPython 3.13 原生引擎（`libpython3.13.so` + `stdlib.zip`）**：告别大模型“心算幻觉”，遇到财务报表、CSV/Excel 统计、复杂数学计算或 JSON 清洗时，Agent 直接调起本地 Python 3.13（内置 OpenSSL、SQLite3、zlib、lzma、bz2、ctypes 等标准 C 扩展）算出 100% 精确结果。
- **Node.js v26（`javet-node-android`）**：进程内嵌入完整 V8 + libnode，直接运行 JavaScript 处理复杂脚本，并配备 `SHA-512` 校验的沙盒化纯 JS 工具库安装器（禁止生命周期脚本与提权执行）。
- **Eclipse JGit 版本控制**：每个会话均可绑定独立本地或 SAF 外部授权工作区，内置完整 `git status`、`git diff`、`git log`、分支切换与提交能力，手机上也能像 IDE 一样掌控代码仓库改动。
- **双 64 位完整架构（`arm64-v8a` + `x86_64`）**：原生打包双架构 64 位运行时，无论是旗舰手机、平板，还是 PC 端的 Android 模拟器 / WSA，都能流畅跑满全量功能。

### 3. `/multi` 多模型同场并发对比
- 拿不准哪家模型写代码更稳、分析更透彻？在输入框键入 `/multi` 或点击底部 **`⚡多模型`** 胶囊，同时勾选 2 个及以上已导入的模型（例如 `DeepSeek` + `Claude` + `GPT` + 本地 `Ollama`）。
- 手机端内核将在单轮内并发请求多个模型并实时流式渲染输出，让你一眼看清推理深度、工具执行质量与回答风格差异。

### 4. 纯本地自备 API（BYOK），隐私与选择权 100% 归你
- **三协议原生兼容**：支持 `OpenAI Chat Completions`、`OpenAI Responses` 与 `Anthropic Messages`。
- **主流生态全支持**：预设 OpenAI、Anthropic、DeepSeek、Google Gemini、Ollama（本机/局域网私有部署）、LM Studio 及任意自建反代网关；支持自动拉取 `/models` 模型列表，支持 JSON 脱敏分享与含密钥完整备份一键导入/导出。
- **端侧硬件级加密存储**：所有 API Key 使用 Android `EncryptedSharedPreferences (AES-256-GCM)` 加密保存在本机，除你配置的大模型接口与主动触发的工具联网外，**不向任何第三方收集或中转你的对话与密钥**。

### 5. 不只是写代码：视频拆解、系统操控、悬浮浏览器与离线语音全打通
- **多平台视频深度拆解 + 原生抽帧（`video_analyze` / `video_extract_frames`）**：输入主流平台视频链接或本地视频文件，直接抽取字幕与关键信息，并利用 Android 原生 `MediaMetadataRetriever` 截取带时间戳的分镜宫格图直接送入视觉模型分析节奏与分镜。
- **系统级无障碍精准操控（`computer_control`）与快脚本（`quick_app_action`）**：不靠瞎猜截图坐标！优先读取系统 Accessibility 语义控件树精准定位按钮文本与 `viewId`，支持自由小窗拉起目标 App、地图导航、App 内直达搜索、系统开关切换等零等待确定性脚本。
- **内置悬浮小窗浏览器（`browser_control`）**：随时拉起可见小窗网页执行 DOM 检查、点击、填表与 JS 调试（退到后台小窗仍可持续运行）。
- **离线语音识别与朗读（`sherpa-onnx` + `ONNX Runtime`）**：支持按需下载多语种 **SenseVoice-Small (int8)** 离线语音输入，以及中英双语 **MeloTTS** 离线朗读，弱网或离线环境下依然流畅交互。
- **定时后台任务（`WorkManager`）**：创建定期每日简报、技术热点追踪与网页变更监控任务，到点自动在系统通知栏推送摘要。

---

## 实用场景推荐（装上就能这样玩）

| 场景 | 在 Drawork 中如何一步到位 |
| :--- | :--- |
| **通勤路上审报表 / 算数据** | 直接发一张微信收到的 `.xlsx` / `.csv` / `.docx` / `.pdf` -> Agent 用 `DocParserEngine` 解析表格后自动调用本机 **Python 3.13** 跑透视汇总并导出新 `.xlsx` 报告 |
| **多模型横评 Prompt / 代码** | 输入 `/multi` 选中 `DeepSeek` + `Claude` + `GPT` -> 同一句话并发输出多份答卷，直接对照架构与代码质量 |
| **本地私有模型安全处理敏感文件** | 配置局域网 **Ollama** + SAF 授权手机文件夹 -> 断外网也能用 **BM25 + 双链记忆** 整理私人文档与代码仓库 |
| **短视频 / 教程拆解学习** | 贴入视频链接或本地 MP4 -> 自动拉取字幕、生成时间戳关键帧分镜宫格图并输出 Markdown 结构化拆解笔记 |
| **自动化手机常用操作** | 一句话触发 `quick_app_action` / `computer_control` -> 小窗自动打开地图导航、平台搜教程或检索屏幕界面元素 |

---

## 52 项端侧本地内置工具矩阵（8 大能力域）

| 能力域 | 数量 | 核心工具与能力 |
| :--- | :---: | :--- |
| **文件与 Git 版本控制** | 11 | `read_file` / `write_file` / `edit_file` / `delete_file` / `move_file` / `list_dir` / `search_text` / `diff` / `git_status` / `git_diff` / `git_log`（内置 JGit） |
| **联网检索与视频解析** | 7 | `web_search`（手机直连多引擎搜索） / `web_fetch` / `page_recipes` / `tech_hot`（HN & GitHub 榜单） / `download_job` / `video_analyze` / `video_fastlook` |
| **原生计算与视频抽帧** | 6 | `run_python`（CPython 3.13） / `run_js`（Node.js v26） / `shell` / `calc` / `now` / `video_extract_frames`（`MediaMetadataRetriever`） |
| **文档解析与导出** | 2 | `read_table`（CSV/TSV/XLSX） / `export_file`（导出真实 `CSV` / `XLSX` / `DOCX` / `PDF` / `MD`） |
| **长期记忆与交互** | 5 | `memory_save` / `memory_get`（BM25 全文检索）/ `memory_list`（`[[wikilink]]` 知识图谱）/ `memory_delete` / `ask_user` |
| **规划与多视角决策** | 3 | `todo_write` / `score_options` / `expert_panel` |
| **并行子智能体与后台调度** | 9 | `subagent_start` / `subagent_send` / `subagent_list` / `job_start` / `job_list` / `job_output` / `job_kill` / `schedule_task` / `list_scheduled_tasks` |
| **屏幕操控、小窗浏览器与扩展** | 9 | `computer_control` / `desktop_ground` / `desktop_recover` / `quick_app_action` / `browser_control` / `install_tool` / `remove_tool` / `mcp_call` |

---

## 端侧 Agent 与内核架构

```mermaid
flowchart TB
    UI["Jetpack Compose UI (Warm Paper 主题)\n主会话 · /multi 并发对比 · 能力中心 · Git 视图 · 悬浮小窗"]
    KERNEL["手机本地 Agent 内核 (On-Device Kernel)\nAgentLoop · GlobalKernelConfig · 并行 Subagents · TurnCheckpoint 快照 · CrashGuard"]
    GATE["本地权限与安全网关\nAccessTier 风险审批 · AES-256-GCM 密钥库 · OpenAI / Anthropic 协议适配"]
    RT["全量双 64 位端侧运行时 (arm64-v8a + x86_64)\nCPython 3.13 · Javet Node.js v26 · Eclipse JGit · Sherpa-ONNX (ASR/TTS)"]
    SYS["Android 平台能力\nAccessibilityService 控件树 · Freeform 自由小窗 · WorkManager 定时 · SAF 工作区 · PDF/MediaRetriever"]

    UI --> KERNEL
    KERNEL --> GATE
    KERNEL --> RT
    KERNEL --> SYS
    GATE -->|用户自备 API Key 直连| LLM(("OpenAI / Anthropic / DeepSeek\nGemini / Ollama / 自定义网关"))
```

---

## 快速上手（3 步起飞）

1. **安装 App**：在 [Releases 页面](https://github.com/bilimamaqiu/Drawork/releases/latest) 下载 `*-universal-debug.apk`（支持 Android 8.0+，`arm64-v8a` 真机与 `x86_64` 模拟器通用）。
2. **导入模型 Key**：打开首页引导卡片（或底部设置 -> 模型配置），选择 **DeepSeek / OpenAI / Anthropic / Gemini / Ollama** 或自定义网关，填入你的 API URL 与 Key（也支持直接粘贴 JSON 配置），点一下探测模型即可完成。
3. **开始执行真实任务**：
   - 试试点开附件传一个表格，让它 **“用 Python 统计各分类总额并导出汇总表”**；
   - 或点击底部 **`⚡多模型`**，让几个模型同台 PK 你的复杂问题；
   - 到 **设置 -> 工作区与能力** 探索无障碍操控、本地 MCP 工具、WorkManager 定时简报与离线语音模型。

---

## 引用的开源技术与项目致谢

Drawork 基于多个优秀的开源工程与开放生态构建（详细版本号与协议说明请见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：

| 类别 | 项目名称 | 在 Drawork 中的作用 | 开源协议 |
| :--- | :--- | :--- | :--- |
| Python 运行时 | [CPython 3.13](https://github.com/python/cpython) & [Chaquopy Deps](https://github.com/chaquo/chaquopy) | 端侧 Python 3.13 解释器、标准库与 OpenSSL/SQLite C 扩展 | PSF-2.0 / MIT |
| JS 运行时 | [Javet (`javet-node-android`)](https://github.com/caoccao/Javet) | 嵌入式 V8 + Node.js v26 引擎与纯 JS 工具包运行环境 | Apache-2.0 |
| 版本控制 | [Eclipse JGit](https://www.eclipse.org/jgit/) | 纯 JVM Git 状态检查、Unified Diff 与本地提交管理 | EDL-1.0 (BSD) |
| 离线语音 | [k2-fsa / sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) · [ONNX Runtime](https://github.com/microsoft/onnxruntime) | 端侧神经网络推理引擎，驱动离线语音识别与合成 | Apache-2.0 / MIT |
| 开源语音模型（按需下载） | [FunAudioLLM/SenseVoice](https://github.com/FunAudioLLM/SenseVoice) · [MeloTTS](https://github.com/myshell-ai/MeloTTS) | 多语种 SenseVoice-Small ASR 与中英双语 MeloTTS（不随包捆绑） | Apache-2.0 / MIT |
| UI 与系统库 | [AndroidX Jetpack Compose](https://developer.android.com/jetpack/compose) · [Kotlin](https://kotlinlang.org/) · [CameraX](https://developer.android.com/training/camerax) | Material 3 声明式 UI、AES-256-GCM Security Crypto、WorkManager 与相机扫码 | Apache-2.0 |
| 开放协议规范 | [Model Context Protocol (MCP)](https://modelcontextprotocol.io/) · [OpenAI / Anthropic APIs](https://github.com/openai/openai-openapi) | 标准化 HTTP/本地 MCP 扩展桥接与流式对话/推理/视觉接口适配 | MIT / Apache-2.0 |

---

## 从源码构建

### 环境要求
- Android SDK（`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`）
- JDK 17 & Gradle `8.14.3`（仓库内已包含 Wrapper）

```powershell
cd app
# 运行全量单元测试
.\gradlew.bat :app:testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=GBK" --console=plain

# 构建包含 arm64-v8a + x86_64 完整运行时的 APK
.\gradlew.bat :app:assembleDebug "-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=GBK" --console=plain
```

> 仓库已集成 GitHub Actions CI（[`.github/workflows/ci.yml`](.github/workflows/ci.yml)）与自动发版流水线（[`.github/workflows/release-apk.yml`](.github/workflows/release-apk.yml)），推送即跑全量单测与双架构构建。

---

## 开源协议与参与贡献

本项目基于 **[Apache License 2.0](LICENSE)** 开源发布。如果你觉得 Drawork 有帮助，欢迎点亮右上角 **Star** ⭐，也欢迎提交 Issue 与 Pull Request 一起把最强移动端本地 Agent 做得更好！
