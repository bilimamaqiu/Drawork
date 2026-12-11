# Drawork Open

> **Pure On-Device Open-Source Android AI Agent Studio (`com.dra.app.open`)**  
> Bring Your Own Key (BYOK) · Multi-Model Parallel Comparison · Full Local Runtimes (`arm64-v8a` + `x86_64`)

Drawork Open 是 Drawork 手机端的纯本地开源版本：移除全部官方云端账号、服务器连接、配额体系与桌面中继耦合，**开箱直达会话工作区，仅使用你自己的大模型 API Key**，并完整保留端侧多模型并发对比、全工具链与双 64 位原生运行时环境。

---

## 核心特性

- **100% 自备 API（BYOK）**
  - 原生支持 OpenAI Chat Completions、OpenAI Responses、Anthropic Messages 三种协议。
  - 支持预设接入 OpenAI、Anthropic、DeepSeek、Google Gemini、Ollama、LM Studio 及任意自建中转站；支持 `/models` 自动拉取与桌面端兼容 JSON 批量导入/导出。
  - API Key 使用 Android `EncryptedSharedPreferences (AES-256-GCM)` 加密保存在本地。

- **多模型并发对比（`/multi`）**
  - 输入框输入 `/multi` 或点击底栏 `⚡多模型` 胶囊，勾选 2 个及以上已导入模型，即可并发流式生成并排对比输出。

- **完整端侧工具与双 64 位运行时环境（`arm64-v8a` + `x86_64`）**
  - **CPython 3.13**（`libpython3.13.so` + 完整标准库与 C 扩展）
  - **Node.js v26**（`javet-node-android` + 内置 npm 纯 JS 工具库安装器）
  - **JGit**（会话级独立工作区仓库状态、Diff 与历史查看）
  - **原生文档与多媒体解析**：DOCX / XLSX / PDF 抽取、原生 `MediaMetadataRetriever` 视频关键帧宫格抽帧、图表与 Markdown 表格导出
  - **无障碍系统自动化 & 悬浮小窗浏览器**：语义节点优先点击、多 OEM 自由小窗拉起、DOM 框选调试
  - **离线语音**：`sherpa-onnx` SenseVoice 多语种离线语音识别 + MeloTTS 中英离线朗读
  - **MCP & Skills 扩展**：内置离线 Android API MCP、自定义 HTTP MCP、WorkManager 定时任务

---

## 与官方发行版的差异

| 维度 | Drawork Open（开源版） | 官方版 |
| :--- | :--- | :--- |
| 应用包名 (`applicationId`) | `com.dra.app.open` | `com.dra.app` |
| 账号登录 / 服务器依赖 | 无（冷启动直进主界面） | 官方账号体系 |
| 云端配额（5小时 / 周额度） | 无 | 有 |
| 模型来源 | 仅用户自备 API（BYOK） | 云端托管 + BYOK |
| 多模型并发对比 (`/multi`) | ✅ 开启 | 按官方版本策略 |
| 原生 ABI 运行环境 | 完整 `arm64-v8a` + `x86_64` | 单 `arm64-v8a` 瘦身 |

---

## 本地构建与测试

### 环境要求
- Android Studio / Android SDK（`compileSdk = 35`, `minSdk = 26`）
- JDK 17

### 运行单元测试
```powershell
cd app
.\gradlew.bat :app:testDebugUnitTest "-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=GBK" --console=plain
```

### 构建 Debug APK
```powershell
cd app
.\gradlew.bat :app:assembleDebug "-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=GBK" --console=plain
```

---

## 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源。
