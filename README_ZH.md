<div align="center">
  <img src="app/app/src/main/res/drawable-xxxhdpi/brand.png" width="116" height="116" alt="Drawork Logo" />
  <h1>Drawork</h1>
  <p><strong>把完整 AI 智能体与执行内核装进口袋 · 手机端原生执行</strong></p>
  <p>
    <a href="README.md">English</a> ·
    <a href="README_ZH.md">简体中文</a> ·
    <a href="https://github.com/bilimamaqiu/Drawork/releases/latest">下载正式版 APK (v0.2.2)</a> ·
    <a href="BINARY_PROVENANCE.md">二进制来源清单</a> ·
    <a href="ROADMAP.md">路线图</a> ·
    <a href="THIRD_PARTY_NOTICES.md">开源声明</a>
  </p>
  <p>
    <code>Android 8.0+ (arm64-v8a &amp; x86_64)</code> · <code>Apache-2.0</code> · <code>100% 本地内核 + 自备 API (BYOK)</code> · <code>52 项本地工具</code> · <code>/multi 多模型并发</code>
  </p>
</div>

---

**Drawork** 是一款 **AI Agent 与核心执行内核（Kernel）全部原生运行在手机本地** 的开源 Android 智能体工作站，而非依赖远程代理的纯聊天外壳。

市面上大多数移动端 AI 应用离开远程云端服务器就无法操作本地文件或运行真实脚本。**Drawork 将 ReAct 多轮决策循环、并行工具编排、命名子智能体、风险硬闸与外源防注入追踪、单轮快照回滚，以及原生 CPython 3.13 / Node.js v26 / Eclipse JGit 完整装入手机本地。** 只需导入你自己的大模型 API Key（或局域网 Ollama），手机即可独立干活。

---

## 下载安装与签名校验（`v0.2.2`）

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)，全部正式版均附 `SHA256SUMS` 与固定证书签名：

| 安装包 | 适用设备 | 体积 | 说明 |
| :--- | :--- | ---: | :--- |
| **`Drawork-0.2.2-arm64-stable.apk`** | 绝大多数现代手机 / 平板（`arm64-v8a`） | ~64.8 MB | **首选推荐** · 功能零精简，含完整运行时 |
| **`Drawork-0.2.2-x86_64-stable.apk`** | PC Android 模拟器 / WSA（`x86_64`） | ~67.6 MB | 功能零精简，含完整运行时 |
| **`Drawork-0.2.2-universal-stable.apk`** | 双架构通用回退包 | ~153.3 MB | 同时包含两种原生架构 |

**正式签名证书指纹**（`apksigner verify --print-certs`，`CN=Drawork, OU=OpenSource, O=Drawork, C=US`）：
```text
SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24
SHA-1:   09:73:D4:51:F1:9F:AF:3E:49:5E:A8:9C:03:CB:54:F3:29:1C:F6:68
```

> 仓库中全部 **134** 个预编译二进制（132 个 `.so`、`sherpa-onnx-2.0.3.aar`、`gradle-wrapper.jar`）均可对照 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) 核验上游仓库地址与 SHA-256（支持运行 `scripts/verify-binaries.sh` / `.ps1` 一键全量校验）。

---

## 与常见云端 AI 应用的差异

| 维度 | Drawork（端侧原生） | 常见云端套壳聊天软件 |
| :--- | :--- | :--- |
| **执行内核** | 手机本机原生运行（Kotlin + CPython 3.13 + Node.js v26 + JGit） | 运行在远程服务器或仅聊天 |
| **密钥安全** | 硬件级 `AndroidKeyStore (AES-256-GCM)` 本地加密 | 云端账户或平台托管 |
| **首次权限体验** | 仅请求通知权限；敏感权限用前先弹窗说明理由与后果 | 启动连环索权或不透明索权 |
| **不可逆与防注入** | 付款/删除/外源网页文档污染操控强制硬闸；自由模式自动备份 | 缺少端侧细分硬闸与快照 |
| **修改可逆性** | 每轮修改前置快照，`TurnCheckpointStore` 一键回滚 | 难以追踪与一键回退 |
| **`/multi` 并发** | 单轮并发流式对比 2 家及以上 BYOK 模型 | 单次单模型 |
| **隐私与遥测** | 零后台遥测；诊断导出自动剥离 API Key 与私密路径 | 常含埋点上报 |

---

## 三步快速上手（无需注册）

1. **安装 `Drawork-0.2.2-arm64-stable.apk`**：首次打开只申请系统通知权限；暂无 API Key 时也可直接在欢迎卡片点击 **「Excel / `/multi` / 视频拆解」** 查看示例演示效果。
2. **填入个人 API Key（BYOK）**：支持 **DeepSeek / OpenAI / Anthropic / Gemini / Kimi / GLM / Qwen / MiniMax / Grok / OpenRouter / 本地 Ollama** 模板，填入 Key 即用并支持 `/models` 自动拉取模型列表。
3. **直接跑真实任务**：
   - 发一份 `.xlsx` / `.csv` / `.docx` / `.pdf` -> 用本机 **CPython 3.13** 算完准确表格导出；
   - 输入 `/multi` 同屏并发对比多家大模型；
   - 贴入视频链接或本地视频，自动抽字幕 + 原生关键帧分镜拆解；
   - 按需开启无障碍控制、小窗浏览器、本地 MCP 扩展与 `WorkManager` 定时任务。

---

## 常见问题（FAQ）

<details>
<summary><strong>为什么安装后不会立刻索要无障碍、所有文件、定位等权限？</strong></summary>

`v0.2.2` 已移除 `REQUEST_INSTALL_PACKAGES` 与 `QUERY_ALL_PACKAGES`。首次启动仅申请通知权限；无障碍、所有文件（`MANAGE_EXTERNAL_STORAGE`）、悬浮窗与定位都会在你用到相关功能前先弹出用途说明与「不开启的影响」说明，拒绝后其余全部能力（对话、Python/Node、单目录 SAF 文件访问）照常使用。
</details>

<details>
<summary><strong>安全模式与自由模式的区别是什么？</strong></summary>

**安全确认（默认）**：写入文件、Shell/Python/JS、屏幕点击均需确认；对付款/发送/删除/卸载及网页/视频/外部文件污染后的指令触发不可绕过硬闸。**自由模式**：尊重全放行效率，执行高危/外源动作前自动写入本地快照备份与完整审计日志，并提供可随时关闭的 4 秒倒计时提醒。
</details>

<details>
<summary><strong>离线语音模型（SenseVoice / MeloTTS）是否会打包进 APK？</strong></summary>

不会。两个语音模型仅在你主动触发下载时按需拉取，设置页实时展示本地磁盘占用（MB），随时可一键删除释放空间。
</details>

---

## 从源码构建与参与贡献

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:lintDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

- 贡献规范：[CONTRIBUTING.md](CONTRIBUTING.md)
- 依赖版本与治理：[DEPENDENCIES.md](DEPENDENCIES.md)
- 开源组件致谢：[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
- 更新日志：[CHANGELOG.md](CHANGELOG.md)

基于 **[Apache License 2.0](LICENSE)** 开源。如果 Drawork 对你有帮助，欢迎点亮 **Star ⭐**！
