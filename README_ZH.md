<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner_zh.png" width="880" alt="Drawork — 手机原生 AI 执行内核 + 3 路隔离官方 CLI 后端" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/%E6%AD%A3%E5%BC%8F%E7%89%88-v1.0.6-12161C?style=for-the-badge&logo=android&logoColor=white&labelColor=0C0E12" alt="下载 Drawork v1.0.6 正式版 APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/English-334155?style=for-the-badge" alt="Switch to English" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/%E5%8D%95%E6%B5%8B-197%2F197%20%E5%85%A8%E7%BB%BF-12161C?style=flat-square" alt="197/197 单元测试全绿" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/140%20%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6%E5%AE%A1%E8%AE%A1-475569?style=flat-square" alt="140 项二进制审计清单" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/%E5%8D%8F%E8%AE%AE-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0 + NO CLAUDE" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/%E5%AE%89%E5%85%A8%E5%A8%81%E8%83%81%E6%A8%A1%E5%9E%8B-64748b?style=flat-square" alt="安全模型" /></a>
</p>

<h3>霜白墨玉 / 黑曜霜玉双主题 · 全后端真流式输出 · 端侧原生 AI 执行内核 + 3 路隔离官方 CLI 后端。</h3>
<p><sub><b>Drawork</b> 推出的源码可见手机原生 AI 工作台（<a href="LICENSE"><code>Apache-2.0</code></a> + <a href="LICENSE-NO-CLAUDE"><code>NO CLAUDE 附加条款 (Apache-2.0-NC-1.0)</code></a> · <a href="NOTICE"><code>NOTICE</code></a> · 自备 API Key 与官方原版客户端 · 唯一官方发布入口 <code>bilimamaqiu/Drawork</code>）。</sub></p>

<p>
  <a href="#下载安装与签名校验v106-正式版"><b>下载 v1.0.6 正式版 APK</b></a> &nbsp;·&nbsp;
  <a href="#一部手机四大引擎无缝热切"><b>4 引擎速览</b></a> &nbsp;·&nbsp;
  <a href="#真机实录动态演示"><b>真机实录</b></a> &nbsp;·&nbsp;
  <a href="#内核架构与实测证据链"><b>架构与实测证据</b></a>
</p>

</div>

---

> [!IMPORTANT]
> **Drawork `v1.0.6` 正式版发布！** 全面焕新为 **霜白墨玉 / 黑曜霜玉 Liquid Glass v3**（零开屏动画、去底部导航栏、悬浮圆角抽屉、手绘表情欢迎语、**配置自己的 API Key** 首次连接向导），打通 **全后端真流式逐字输出**（新增 `dsh --profile sdk` `agent/assistant-stream` 补丁、OpenAI Responses SSE 与 Anthropic Messages SSE），并在 **设置 → AI 与模型** 中上线 **默认思考强度** 与 **上下文窗口大小** 直调。

## Liquid Glass v3 实机界面一览（无顶部状态栏）

> **零学习成本、无终端黑框、不虚构自有模型。** Drawork 将端侧原生执行内核（**CPython 3.13 + Node.js 26 + JGit + 52 项本地工具 + 双擎 Phone-use**）与免 Root **Debian 12 ARM64** 容器融为一体，在清爽克制的单色玻璃界面里零卡顿切换 **API Key、DeepSeek DSH、OpenAI Codex、Antigravity** 四大引擎。

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v3_onboarding.png" width="205" alt="连上你的 AI 首次引导" /><br /><sub><b>连上你的 AI</b><br />配置自有 Key / 官方账号 / 本地模型</sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_home_day.png" width="205" alt="霜白墨玉日间首页" /><br /><sub><b>霜白墨玉日间首页</b><br />手绘表情欢迎语与双胶囊输入栏</sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_model_picker.png" width="205" alt="模型与思考强度底部弹窗" /><br /><sub><b>模型与思考强度弹窗</b><br />4 完整标签与丝滑档位滑条</sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_settings.png" width="205" alt="四分组全新设置页" /><br /><sub><b>四分组全新设置页</b><br />思考强度、上下文大小与开发者详情</sub></td>
  </tr>
</table>
</div>

<details>
<summary><strong>展开查看更多实机界面（黑曜霜玉夜间模式、悬浮抽屉、模型管理、权限与弹窗）</strong></summary>

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v3_home_night.png" width="200" alt="黑曜霜玉夜间首页" /><br /><sub><b>黑曜霜玉夜间首页</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_drawer.png" width="200" alt="悬浮圆角玻璃抽屉" /><br /><sub><b>悬浮圆角会话抽屉</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_models.png" width="200" alt="模型与引擎管理页" /><br /><sub><b>模型页与可点思考强度</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_access_sheet.png" width="200" alt="执行权限选择弹窗" /><br /><sub><b>执行权限选择弹窗</b></sub></td>
  </tr>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v3_settings_night.png" width="200" alt="黑曜霜玉夜间设置" /><br /><sub><b>黑曜霜玉夜间设置</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_chat_dsh.png" width="200" alt="DeepSeek DSH 真流式对话" /><br /><sub><b>DSH 真流式对话实拍</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_effort_dialog.png" width="200" alt="默认思考强度弹窗" /><br /><sub><b>默认思考强度弹窗</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_context_dialog.png" width="200" alt="上下文窗口大小弹窗" /><br /><sub><b>上下文窗口大小预设</b></sub></td>
  </tr>
</table>
</div>

</details>

---

## 核心亮点

- **霜白墨玉 / 黑曜霜玉 Liquid Glass v3 与极简交互**：去掉开屏动画与底部导航栏，顶部仅保留 `☰ | 标题 | ⚙`，首页采用手绘表情随机欢迎语，输入栏默认只留 **`[引擎·模型]` 与 `[权限盾牌]`** 双胶囊；原「面板 / 能力」收敛进四分组「设置」，`开发者详情` 默认关闭。
- **全后端真流式逐字输出**：
  - **DeepSeek DSH（`dsh --profile sdk`）**：幂等注入 `agent/assistant-stream` 转发补丁，实时推送 `text-delta` 与 `reasoning-delta`（`session.stream`），结算事件 `assistant/message` 自动去重不重复吐字，已在真机实拍中逐帧验证。
  - **OpenAI Codex（`codex app-server`）与 Antigravity**：常驻热池实时流式输出，支持自动 `session/resume`、会话冲突别名重试与异常无感回落单次 CLI。
  - **API Key / 本地模型（`ModelByokGateway`）**：OpenAI Chat Completions、OpenAI Responses（`/responses`）与 Anthropic Messages（`/messages`）全协议真 SSE 流式 + 24ms 丝滑刷新与空闲看门狗。
- **思考强度与上下文窗口直调**：在 **设置 → AI 与模型** 可直接调整 **默认思考强度**（`自动 / 低 / 中 / 高` 或模型声明档位）及 **上下文窗口大小**（`自动 / 32K / 64K / 128K / 256K / 512K / 1M` 及自定义上限 + 可选最大输出 Token），实时同步底部选模弹窗与上下文压缩预算（上限放宽至 `1.5M` 字符）。
- **全栈端侧本地执行内核**：内置 **CPython 3.13.9 (JNI)**、**Node.js 26.10 (Javet V8)**、**Eclipse JGit**、**Sherpa-ONNX 离线语音识别/朗读**、**52 项本地工具 + 动态 MCP**、`AskUserQuestion` 交互提问卡片、`/multi` 多模型并发同屏、`@子智能体`、三层隔离脱敏 `MemoryStore` 与 `TurnCheckpointStore` 一键回滚。
- **Fail-Closed 安全底座与硬件密钥库**：零后台遥测，不提供自有模型；全部 API Key 与官方后端凭据均经 `ByokVaultCrypto`（**AndroidKeyStore AES-256-GCM `v1:`**，`0600` 状态文件）加密保护，并通过 **`197 / 197`** 单元测试、**0 错误** Android Lint（`abortOnError = true`）与 **`140`** 项二进制精确审计。

---

## 一部手机，四大引擎无缝热切

在任意对话内随时切换客户端引擎，保留各自隔离状态、真实官方品牌图标与跨后端上下文桥接：

| 引擎 | 官方运行时 / 锁定包（`full-backends-lock.json`） | 隔离目录 | 登录与验真方式 | 最适合场景 |
| :--- | :--- | :--- | :--- | :--- |
| **API Key（自备密钥）** | 原生 Kotlin + CPython 3.13 + Node 26 + JGit + 52 工具 | Android 应用沙箱 | 配置自己的 API Key（`DeepSeek / OpenAI / Gemini / Ollama / LM Studio`） | 全套本地工具、Excel/PDF 生成、`/multi` 并发、`@子代理`、控机与回滚 |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64`（官方 `aarch64` 原版） | `/var/drawork/backends/codex/home` | 官方浏览器 OAuth 或联网验真 `OPENAI_API_KEY` | 官方 OpenAI 代码 Agent 与账号真实解锁模型 |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4`（常驻 `dsh --profile sdk` + 真流式补丁） | `/var/drawork/backends/dsh/home` | 小窗官方账号登录（`deepseek-account`）或联网验真 `DEEPSEEK_API_KEY` | 秒级热响应 DeepSeek Harness CLI 与逐字流式输出 |
| **Antigravity** | `agy@1.6.0`（`linux_arm64`） | `/var/drawork/backends/agy/home` | 官方浏览器 OAuth + PKCE 授权码或联网验真 `GEMINI_API_KEY` | 手机直跑官方 Antigravity CLI，自动折叠变体档位 |

> [!NOTE]
> **许可协议说明（`Apache-2.0-NC-1.0`）**：本项目基于标准 [Apache-2.0](LICENSE) 并附加 [LICENSE-NO-CLAUDE](LICENSE-NO-CLAUDE) 与 [NOTICE](NOTICE) 声明发布（源码可见 / Source-Available）。已全面移除 Anthropic / Claude 模型预设、后端与品牌资源，并明确禁止将本软件用于 Anthropic / Claude 相关 API、SDK 或工作流。

---

## 真机实录动态演示

> **机型兼容分级说明**：**已验证** `Xiaomi M2012K11AC`（Android 13, `arm64-v8a`）、**部分验证** `一加 15`（Android 17）、**CI 编译已验证** `x86_64` 模拟器、**理论基础支持** `Android 8.0–15 (API 26+, targetSdk 35)`。详表见 [设备兼容矩阵](docs/device-matrix/README.md) 与 [已知限制](docs/known-limitations/README.md)。

<div align="center">
<table>
  <tr>
    <th width="25%">1. DSH 常驻真流式对话</th>
    <th width="25%">2. 代码 Diff 审阅与一键回滚</th>
    <th width="25%">3. Node + Python 双子代理并行</th>
    <th width="25%">4. 不可逆高危操作强制硬闸</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/demo_dsh_streaming.gif" width="190" alt="DeepSeek DSH 真流式输出实拍" /></td>
    <td align="center"><img src="docs/media/demo_python_rollback.gif" width="190" alt="Unified Diff 与一键回滚演示" /></td>
    <td align="center"><img src="docs/media/demo_subagents.gif" width="190" alt="并行子智能体演示" /></td>
    <td align="center"><img src="docs/media/demo_safety_gate.gif" width="190" alt="不可逆动作硬闸拦截演示" /></td>
  </tr>
  <tr>
    <td>原版 <b>DeepSeek DSH</b> 常驻引擎逐字流式输出思考与代码，结算自动去重不重吐。</td>
    <td>端侧 <b>CPython 3.13</b> 生成带公式 <code>.xlsx</code> 报表，展开 <code>Unified Diff</code> 并经 <code>TurnCheckpointStore</code> 一键恢复。</td>
    <td>单轮并发派发 <b>Node.js 26</b>（<code>BigInt</code>）与 <b>CPython 3.13</b> 子代理约 2 秒完成核验。</td>
    <td>遇 <code>delete_file</code>、付款、外发或卸载自动隐藏“本轮全放行”，锁定为单次人工审批。</td>
  </tr>
</table>
</div>

> **[▶ 播放 42 秒 `v1.0.6` 液态玻璃 v3 真机横屏宣传片（`docs/media/drawork_showcase_landscape.mp4`，1.2 MB）](docs/media/drawork_showcase_landscape.mp4)** —— 全程裁去顶部状态栏实录：覆盖 **DeepSeek DSH** 逐字流式、**CPython 3.13** Diff 审阅与一键回滚、**Node.js 26 + CPython 3.13** 并行子代理及 `delete_file` 不可逆硬闸拦截。

---

## 下载安装与签名校验（`v1.0.6` 正式版）

> [!IMPORTANT]
> **按需选择 `Lite 轻量版` 或 `Full 全内置离线版`**：
> - **日常轻装首选 — `Lite`**：内置 **CPython 3.13 + Node 26 + JGit + Sherpa 离线语音 + 双擎 Phone-use + PRoot 引擎**；支持 `自动 / 镜像 / 官方源` 一键切换，按需带进度条安装 Debian 与三家官方 CLI 后端。
> - **一装全配真离线版 — `Full`（`arm64-v8a`）**：直接离线内置 **Debian 12 ARM64 + Node.js `v26.15.0` + 官方 DSH + Codex（含 GPT-6 `codex-code-mode-host` 与 `rg`）+ Antigravity**，首次打开全自动离线解压初始化，免折腾。

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)（保留最近 3 个正式签名版本：`v1.0.6`、`v1.0.4`、`v1.0.3`；应用内 **设置 → 检查更新** 自动识别当前 `Lite` / `Full` 版本匹配更新）：

| 安装包 | 版本定位与内置栈 | 适用设备 | 一键直链 |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.0.6-lite-arm64-stable.apk`** | **Lite 轻量版** — Python/Node/JGit/PRoot（按需装后端） | 主流 64 位 Android 8.0–15 手机 | [**推荐下载 Lite 版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-lite-arm64-stable.apk) |
| **`Drawork-1.0.6-full-arm64-stable.apk`** | **Full 全内置离线版** — Lite + **Debian 12 + Node 26 + DSH + Codex (`code-mode-host`) + Antigravity** | 希望 100% 离线一步到位的 `arm64-v8a` 真机 | [**下载 Full 全内置版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-full-arm64-stable.apk) |
| **`Drawork-1.0.6-lite-x86_64-stable.apk`** | **Lite 轻量模拟器版**（`x86_64`） | PC Android 模拟器 / WSA | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-lite-x86_64-stable.apk) |
| **`Drawork-1.0.6-lite-universal-stable.apk`** | **Lite 通用回退版**（`arm64` + `x86_64`） | 不确定架构时通用回退 | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/Drawork-1.0.6-lite-universal-stable.apk) |

> [!NOTE]
> 安装前可核对 [`v1.0.6 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.6/SHA256SUMS) 并通过 `apksigner verify --print-certs` 校验签名证书 SHA-256 为 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`。全部 **140** 项预编译二进制已建档于 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)。

---

## 内核架构与实测证据链

> 可复现 ADB 命令、CI 日志与 JaCoCo 覆盖率明细见 **[docs/evidence/README.md](docs/evidence/README.md)** · 内核设计深挖见 **[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose 原生交互层（霜白墨玉 / 黑曜霜玉 Liquid Glass v3 · 零终端黑框）\n连接 AI 向导 · 悬浮圆角抽屉 · 模型与思考强度弹窗 · 手绘欢迎语 · 四分组设置"]
    KERNEL["Dra Kernel 编排内核\nAgentLoop · ContextCompactor (上限 1.5M 字符) · /multi 并发 · @子智能体 · MemoryStore · TurnCheckpointStore"]
    GATE["Fail-Closed 安全网关与硬件密钥库\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · 0600 状态清扫 · AccessTier · 外源污点 · 不可逆硬闸"]
    RT["全量内嵌 64 位原生执行引擎\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · 双擎 Phone-use (42 Intent + 虚拟屏)"]
    PROOT["免 Root Debian 12 ARM64 PRoot 容器（不挂载宿主 /Download）\nNode v26.15.0 + 独立隔离槽：/var/drawork/backends/{codex, dsh, agy} + live session.stream"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|全协议 SSE 直连自有 API| LLM(("DeepSeek / OpenAI / Gemini\nOllama / LM Studio / 自定义"))
    PROOT -->|常驻热池与真流式转发| CLI(("官方 Codex / DSH\nAntigravity 账号"))
```

| 校验项 (`Xiaomi M2012K11AC · Android 13`) | 实机与构建直接观测结果 |
| :--- | :--- |
| **单元测试（`:app:testLiteDebugUnitTest`）** | **25 组套件共 `197 / 197` 全绿**（含 DSH `session.stream` 补丁幂等与去重、`AskUserQuestion`、热池恢复、变体折叠与 115 项加固回归） |
| **Android Lint（`:app:lintLiteDebug`）** | **`0` 错误**（`abortOnError = true`） |
| **二进制精确审计与一致性门禁** | **`140 / 140` 项精确集合核验一致**（[BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)）+ `check-docs-consistency` 通过 |
| **真机流式回复实测（`M2012K11AC`）** | **逐帧实拍验证真流式输出**：`dsh --profile sdk` 实时推送 `思考过程 923 → 1824` → 正文流式 → `CODE 12 行` 生成中 → 结算 `CODE 16 行` 零重复 |
| **真机核心 UI 冒烟（`DraworkSmokeAndroidTest`）** | **`3 / 3` 核心冒烟通过**（`2.206s`，瞬时冷启与双语设置热切、硬件 KeyStore、不可逆权限硬闸） |

<details>
<summary><strong>点击展开：查看全部 52 项本地内置工具清单（+ 动态 MCP 扩展）</strong></summary>

| 分组 | 数量 | 包含工具 |
| :--- | :---: | :--- |
| **文件与 Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **联网与视频拆解** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN / GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **原生计算与抽帧** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` |
| **文档与表格处理** | 2 | `read_table` (CSV/TSV/XLSX), `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **长期记忆与交互** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[双链]]`), `memory_delete`, `ask_user` |
| **规划与多方案决策** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **并发子代理与定时** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **屏控、浏览器与 MCP** | 9 | `quick_app_action`, `computer_control`, `phone_use`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## 文档、安全与开源社区

- **上手与兼容**：[5 分钟快速上手](docs/quickstart/README.md) · [设备兼容矩阵](docs/device-matrix/README.md) · [已知限制与排查](docs/known-limitations/README.md)
- **可信与架构**：[内核架构深挖](docs/ARCHITECTURE_ZH.md) · [实测证据链](docs/evidence/README.md) · [开源协议 (`Apache-2.0`)](LICENSE) · [NO CLAUDE 附加条款 (`Apache-2.0-NC-1.0`)](LICENSE-NO-CLAUDE) · [NOTICE 声明](NOTICE) · [安全政策与威胁模型](SECURITY.md) · [依赖治理](DEPENDENCIES.md) · [开源致谢](THIRD_PARTY_NOTICES.md)
- **社区与构建**：[支持与常见问题](SUPPORT.md) · [参与贡献](CONTRIBUTING.md) · [行为准则](CODE_OF_CONDUCT.md) · [公开路线图](ROADMAP.md) · [更新日志](CHANGELOG_ZH.md)

<details>
<summary><strong>从源码自行构建与校验命令（支持 <code>Lite</code> 与 <code>Full</code> 双变体）</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

# 构建并验证 Lite 轻量版（默认日常开发与单测）
cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# 可选：离线拉取锁定的 Debian 12 + 3 家官方 CLI 后端并构建 Full 全内置版 (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
