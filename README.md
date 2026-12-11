<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="112" height="112" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>开源纯本地自备 API 版 · Open-Source On-Device AI Agent Studio</strong></p>
  <p>
    <a href="README.md">中文</a> ·
    <a href="README_EN.md">English</a> ·
    <a href="THIRD_PARTY_NOTICES.md">第三方开源致谢 / Third-Party Notices</a>
  </p>
  <p>
    <code>com.dra.app.open</code> · Apache-2.0 · Bring Your Own Key (BYOK) · <code>/multi</code> 多模型并发对比 · 52 项本地工具 · <code>arm64-v8a</code> + <code>x86_64</code>
  </p>
</div>

---

**Drawork**（开源版包名 `com.dra.app.open`）是一款把完整 AI 智能体运行时装进 Android 手机的开源本地工作站：彻底剥离官方云端账号、服务器连接、5 小时/周配额与桌面端中继耦合。**安装包冷启动直达本地会话工作区，模型请求 100% 由你自己的 API Key 直连发出**，同时完整开放多模型并发对比、完整工具目录与双 64 位嵌入式开发/语音/自动化运行环境。

---

## 为什么选择 Drawork Open（核心优势）

1. **零云端绑定、隐私完全自控**
   - 移除全部官方账号登录、配额窗口、充值入口与桌面中继服务；对话记录、工作区文件、长期记忆与向量检索索引全量留在本地。
   - 你的 API Key 使用 Android Jetpack Security `EncryptedSharedPreferences (AES-256-GCM)` 加密存储于设备安全区，除你主动配置的大模型网关与主动发起的网页/MCP 请求外，不连接任何官方后端。
2. **开箱即用真原生运行时，而不只是“聊天壳”**
   - 市面上多数移动端 AI 客户端只提供纯文本问答；Drawork Open 直接将 **CPython 3.13**、**Node.js v26（Javet V8）**、**Eclipse JGit** 与受控 Shell 编进端侧，在离线真机和 `x86_64` 模拟器上都能跑代码、审计 Excel/CSV、查看 Git Diff、拉起后台 Job 并执行多步 Tool-Calling。
3. **多模型并发对比（`/multi` & `⚡多模型`）**
   - 一键同时调度多个已导入的自备模型（例如 `DeepSeek` + `Claude` + `GPT` + 本地 `Ollama`）并发流式输出并并排对比推理细节、工具执行表现与结论差异，开源版无条件解锁。
4. **双 64 位全量工具环境（`arm64-v8a` + `x86_64`）**
   - 区别于官方精简发行包（仅保留单 `arm64-v8a`），开源版恢复双 64 位 ABI 原生库支持，无论真机还是桌面 Android 模拟器/WSA/云手机都能完整运行全部 **52 项内置工具**与离线语音引擎。
5. **Apache-2.0 宽松开源协议 + 桌面端 BYOK 配置互通**
   - 代码、工具体系、提示词约束完全透明可审计；支持标准 JSON 一键导入/导出个人网关与模型配置（含上下文窗口、最大输出 Token、推理档位与视觉能力标记），兼容 Drawork 桌面端 BYOK 格式。

---

## 核心功能全景

### 1. 多协议 BYOK 与 `/multi` 多模型并发
- **三种原生协议**：`OpenAI Chat Completions`、`OpenAI Responses`、`Anthropic Messages`。
- **主流预设与自定义网关**：支持 OpenAI、Anthropic、DeepSeek、Google Gemini、Ollama（局域网/本机模型）、LM Studio 及任意自建中转站；支持自动探测 `/models` 模型列表，支持 JSON 脱敏导出/全量备份导入。
- **多模型并发对比**：在输入框中输入 `/multi` 或点击底部功能条 `⚡多模型` 胶囊，勾选 2 个及以上已配置模型即可在单轮对话内并行流式生成。

### 2. 端侧嵌入式运行时（`arm64-v8a` + `x86_64`）
- **CPython 3.13（`libpython3.13.so` + JNI 桥 `libdraworkpy.so` + `stdlib.zip`）**：完整打包 OpenSSL、SQLite3、zlib、lzma、bz2、ctypes 等标准 C 扩展，支持工作区表格行直接绑定计算。
- **Node.js v26（`javet-node-android:6.0.2`）**：基于 V8 + libnode 在进程内直跑 JS；内置纯 JS 工具包安装器（`drawork-install.js`），校验 `SHA-512`、支持 tar/gzip 解包并强制禁止生命周期脚本与 `child_process` 提权执行。
- **Eclipse JGit（`5.13.5`）**：支持会话级独立 Git 仓库管理，随时查看工作树状态、Diff 改动与提交历史，并在 UI 中查看和提交快照。
- **离线语音（`sherpa-onnx` + `ONNX Runtime`）**：
  - **ASR**：按需下载量化版多语种 **SenseVoice-Small (int8)**（中/英/粤/日/韩混说、自动标点与逆文本归一化）。
  - **TTS**：按需下载量化版中英双语 **MeloTTS (`vits-melo-tts-zh_en`)**，解决无系统 TTS 服务设备的离线朗读问题；国内默认走 `hf-mirror.com` 断点续传并自动回落 HuggingFace 官方源。

### 3. 全解锁 52 项内置工具（8 大能力域）
所有工具均为开源版开放（`desktopOnly = false`）：

| 能力域 | 工具数量 | 代表能力与代表工具 |
| :--- | :---: | :--- |
| **文件与 Git** | 11 | 读写/片段编辑/移动/删除/目录列举/正则全文搜/会话 Unified Diff、`git_status` / `git_diff` / `git_log`（JGit） |
| **联网与视频拆解** | 7 | 本机直连多引擎网页搜索（`web_search`）、正文与结构抽取（`web_fetch` / `page_recipes`）、HN/GitHub 热榜（`tech_hot`）、后台下载（`download_job`）、跨平台视频拆解（`video_analyze` / `video_fastlook`） |
| **计算与多媒体抽帧** | 6 | `run_python`（CPython 3.13）、`run_js`（Node.js v26）、`shell`、`calc`、`now`、原生 `MediaMetadataRetriever` 视频关键帧宫格抽帧（`video_extract_frames`） |
| **文档与表格** | 2 | 纯 Kotlin 结构化解析 `DOCX` / `XLSX` / `PDF`（`read_table`）、真实文件导出 `CSV` / `XLSX` / `DOCX` / `PDF` / `MD`（`export_file`） |
| **长期记忆与交互** | 5 | BM25 全文检索 + `[[wikilink]]` 双链本地记忆图谱（`memory_save` / `memory_get` / `memory_list` / `memory_delete`）、结构化澄清提问（`ask_user`） |
| **规划与决策** | 3 | 会话任务看板（`todo_write`）、加权多方案打分（`score_options`）、多视角专家会诊（`expert_panel`） |
| **协同与后台定时** | 9 | 并行命名子智能体（`subagent_start` / `send` / `list`）、后台长耗时进程（`job_start` / `list` / `output` / `kill`）、`WorkManager` 周期定时简报与网页监控（`schedule_task` / `list_scheduled_tasks`） |
| **系统操控、小窗浏览器与扩展** | 9 | 无障碍语义控件树精准操控与自由小窗启动（`computer_control` / `desktop_ground` / `desktop_recover`）、本地确定性常用 App 快捷脚本（`quick_app_action`）、内置悬浮小窗 DOM 自动化浏览器（`browser_control`）、纯 JS 扩展管理（`install_tool` / `remove_tool`）、HTTP MCP 调用（`mcp_call`） |

---

## 架构概览

```mermaid
flowchart TB
    UI["Jetpack Compose UI (Warm Paper 主题)\n主会话 / 多模型对比 / 能力面板 / 工作区 Git"]
    VM["AppState & Controllers\n会话管理 · /multi 并发调度 · Turn Checkpoint · WorkManager 定时"]
    GW["ModelByokGateway\nAES-256-GCM 密钥库 · OpenAI / Anthropic 协议适配"]
    LOOP["AgentLoop & Harness\n52 项本地工具 · Subagents · MCP & Skills · BM25 长期记忆"]
    RT["双 64 位原生运行时 (arm64-v8a + x86_64)\nCPython 3.13 · Javet Node.js v26 · JGit · Sherpa-ONNX"]
    SYS["Android 系统层\nAccessibilityService · Freeform Window · MiniBrowser · SAF"]

    UI --> VM
    VM --> GW
    VM --> LOOP
    LOOP --> RT
    LOOP --> SYS
    GW -->|用户自备 API Key 直连| LLM(("OpenAI / Anthropic / DeepSeek\nGemini / Ollama / 自定义网关"))
```

---

## 与官方发行版的差异

| 维度 | Drawork Open（开源版） | Drawork（官方闭源云端版） |
| :--- | :--- | :--- |
| 应用包名 (`applicationId`) | `com.dra.app.open`（可并存安装） | `com.dra.app` |
| 登录鉴权与服务器连接 | 无（冷启动直达工作区） | 官方账号体系与云端服务 |
| 5 小时 / 周配额与等级体系 | 无 | 有 |
| 模型来源 | **100% 用户自备 API（BYOK）** | 官方云端 + BYOK |
| `/multi` 多模型并发对比 | 全量开启 | 按官方策略受控 |
| 桌面端 E2EE 中继联动 | 已剥离 | 支持 |
| 原生 ABI 与工具环境 | **完整 `arm64-v8a` + `x86_64` 双架构** | 单 `arm64-v8a` 精简发行 |
| 开源协议 | Apache License 2.0 | 专有发行条款 |

---

## 引用的开源技术与项目致谢

Drawork Open 得以实现，离不开以下优秀开源项目与社区生态（完整清单与许可证详情见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)）：

| 类别 | 项目名称 | 用途 | 开源协议 |
| :--- | :--- | :--- | :--- |
| 语言运行时 | [CPython 3.13](https://github.com/python/cpython) | 嵌入式 Python 3.13 解释器与标准库 | PSF License 2.0 |
| Python Android 构建 | [Chaquopy](https://github.com/chaquo/chaquopy) | CPython Android 原生库与 C 扩展依赖（OpenSSL/SQLite） | MIT |
| JS 运行时 | [Javet (`javet-node-android`)](https://github.com/caoccao/Javet) | Android 端内嵌 V8 + Node.js v26 引擎 | Apache-2.0 |
| 版本控制 | [Eclipse JGit](https://www.eclipse.org/jgit/) | 纯 JVM 实现的 Git 仓库读写、Diff 与提交 | EDL-1.0 (BSD) |
| 离线语音框架 | [k2-fsa / sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | Android 离线语音识别（ASR）与合成（TTS）推理 | Apache-2.0 |
| 推理引擎 | [ONNX Runtime](https://github.com/microsoft/onnxruntime) | `sherpa-onnx` 底层神经网络端侧推理加速 | MIT |
| 语音模型权重（按需下载） | [FunAudioLLM/SenseVoice](https://github.com/FunAudioLLM/SenseVoice) · [MeloTTS](https://github.com/myshell-ai/MeloTTS) | SenseVoice-Small 多语种离线 ASR 与 MeloTTS 中英离线 TTS 模型 | Apache-2.0 / MIT |
| UI 与系统库 | [AndroidX Jetpack](https://developer.android.com/jetpack) · [Kotlin](https://kotlinlang.org/) · [CameraX](https://developer.android.com/training/camerax) | Compose Material 3 界面、WorkManager、Security Crypto、SAF 与相机扫码 | Apache-2.0 |
| 协议与标准规范 | [Model Context Protocol (MCP)](https://modelcontextprotocol.io/) · [OpenAI / Anthropic API Specs](https://github.com/openai/openai-openapi) | HTTP/本地 MCP 工具扩展、模型流式对话与多模态协议兼容 | MIT / Apache-2.0 |

---

## 本地构建与自动化发布

### 环境要求
- Android SDK（`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`）
- JDK 17 + Gradle `8.14.3`（仓库内已包含 Wrapper）

### 运行单元测试（Windows PowerShell）
```powershell
cd app
.\gradlew.bat :app:testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=GBK" --console=plain
```

### 构建完整双架构 APK
```powershell
cd app
.\gradlew.bat :app:assembleDebug "-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=GBK" --console=plain
```
> 若需签名正式版 `assembleRelease`，请配置环境变量 `DW_APK_STORE`、`DW_APK_PASS`（或 `DW_APK_PASS_FILE`）与 `DW_APK_ALIAS`（对应 GitHub Actions 的 `.github/workflows/release-apk.yml` 已内置支持 `ANDROID_KEYSTORE_BASE64` Secrets、自动生成 `SHA256SUMS` 与 `update.json` 及草稿校验后再公开发布流程）。

---

## 开源协议

本项目基于 **[Apache License 2.0](LICENSE)** 开源，欢迎 Fork、二次开发与提交 Pull Request。
