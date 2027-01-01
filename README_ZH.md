<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/media/hero_v141_dark_zh.png" />
    <img src="docs/media/hero_v141_light_zh.png" width="900" alt="Drawork v1.4.1 — 运行在安卓手机本地的 AI 执行内核" />
  </picture>
</a>

<p><b>在手机里直接跑 CPython 3.13、Node.js 26 和三家官方 CLI，不用开终端，也不走云端中转。</b></p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/%E5%BD%93%E5%89%8D%E5%8F%91%E5%B8%83-v1.4.1-0f172a?style=for-the-badge&logo=android&logoColor=white&labelColor=020617" alt="下载 Drawork v1.4.1" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="GitHub Stars" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/English-334155?style=for-the-badge" alt="English" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/140_%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6%E5%AE%A1%E8%AE%A1-475569?style=flat-square" alt="140 项二进制审计" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/%E5%8D%8F%E8%AE%AE-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0-NC" /></a>
</p>

<p>
  <a href="#实机截图与演示"><b>实机展示</b></a> &nbsp;·&nbsp;
  <a href="#下载安装"><b>下载安装</b></a> &nbsp;·&nbsp;
  <a href="#drawork-是什么"><b>项目介绍</b></a> &nbsp;·&nbsp;
  <a href="#四大引擎与本机-mcp"><b>多后端与 MCP</b></a> &nbsp;·&nbsp;
  <a href="#实测数据"><b>实测数据</b></a> &nbsp;·&nbsp;
  <a href="#架构与安全边界"><b>架构与安全</b></a>
</p>

</div>

---

## 实机截图与演示

以下截图全部在 **OnePlus 15（Android 17，PLK110）** 上用新会话现场抓取（`v1.4.1`，已去除系统状态栏，涉及个人日程标题处已打码）。

> **[▶ 观看中文实机展示视频（`drawork_showcase_zh.mp4`，约 14 秒）](docs/media/drawork_showcase_zh.mp4)**

### 1. Drule 主动助理（Beta）

一个常驻的默认模型，三家官方后端额度自动刷新；支持定时例程、GitHub 公开仓库巡检和随机节奏主动搭话，跨后端共用 `SOUL.md` / `USER.md` / `MEMORY.md` / `GOALS.md` / `JOURNAL.md`。

<div align="center">
<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/v141_drule_zh.png" width="240" alt="Drule 默认模型与三后端实时额度" /><br /><sub><b>默认模型与实时额度</b><br /><code>Codex</code> / <code>Antigravity</code> / <code>DeepSeek DSH</code> 均已连接</sub></td>
    <td align="center" width="50%"><img src="docs/media/v141_drule_rhythm_zh.png" width="240" alt="Drule 近期活动与定时巡检（私人例程名已打码）" /><br /><sub><b>例程与主动节律</b><br />GitHub 巡检与夜间摘要（私人标题已打码）</sub></td>
  </tr>
</table>
</div>

### 2. 多模型群聊（Beta）

把 `OpenAI Codex`、`DeepSeek DSH`、`Antigravity` 拉进同一个 `#seq` 时间线并行作答，共享记忆，各自保留独立的模型与权限档。

<div align="center">
<table>
  <tr>
    <td align="center" width="50%"><img src="docs/media/v141_group_setup_zh.png" width="240" alt="新建三引擎并行群聊" /><br /><sub><b>新建并行群聊</b><br />任选 <code>Codex</code> / <code>DSH</code> / <code>Antigravity</code> / <code>API Key</code> / <code>Drule</code></sub></td>
    <td align="center" width="50%"><img src="docs/media/v141_group_zh.png" width="240" alt="三引擎并行回复实机截图" /><br /><sub><b>三引擎同步回复</b><br />附带真实 <code>TTFT</code>、<code>tok/s</code> 与 <code>#seq</code> 快照</sub></td>
  </tr>
</table>
</div>

### 3. 不同后端独立对话

同一个界面随时开新会话切引擎，每家有自己的隔离 `HOME` 目录和登录态，互不串号。

<div align="center">
<table>
  <tr>
    <td align="center" width="33%"><img src="docs/media/v141_chat_codex_zh.png" width="215" alt="OpenAI Codex 对话" /><br /><sub><b>OpenAI Codex</b><br /><code>gpt-6-luna</code></sub></td>
    <td align="center" width="33%"><img src="docs/media/v141_chat_dsh_zh.png" width="215" alt="DeepSeek DSH 对话" /><br /><sub><b>DeepSeek DSH</b><br /><code>deepseek-flash</code> · 流式思考</sub></td>
    <td align="center" width="33%"><img src="docs/media/v141_chat_agy_zh.png" width="215" alt="Antigravity 对话" /><br /><sub><b>Antigravity</b><br /><code>gemini-helium</code> · 识别本机工具</sub></td>
  </tr>
</table>
</div>

### 4. 手机本机执行与动图演示

官方 CLI 经 `127.0.0.1` 鉴权 MCP 桥接直接调手机里的 Python 3.13 和文件工具。下图中 Antigravity 在一次新会话里调用 `agy: call_mcp_tool → run_python`，在端侧实算 1 到 100 平方和并返回 `verified = True`。

<div align="center">
<img src="docs/media/v141_local_exec_zh.png" width="260" alt="Antigravity 调用本机 run_python 计算并校验结果" />
</div>

<br />

<div align="center">
<table>
  <tr>
    <th width="25%">DSH 流式输出</th>
    <th width="25%">Diff 与一键回滚</th>
    <th width="25%">Node + Python 并行</th>
    <th width="25%">高危动作拦截</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/demo_dsh_streaming.gif" width="185" alt="DeepSeek DSH 流式输出动图" /></td>
    <td align="center"><img src="docs/media/demo_python_rollback.gif" width="185" alt="Diff 审阅与一键回滚动图" /></td>
    <td align="center"><img src="docs/media/demo_subagents.gif" width="185" alt="Node 和 Python 并行子代理动图" /></td>
    <td align="center"><img src="docs/media/demo_safety_gate.gif" width="185" alt="不可逆动作拦截动图" /></td>
  </tr>
  <tr>
    <td>常驻 <code>dsh --profile sdk</code> 边想边出字。</td>
    <td>Python 写表后展示 Unified Diff，可随时回退。</td>
    <td>同时派发 Node.js 26 和 Python 3.13 子代理。</td>
    <td>删文件、付款、发消息一律弹出单次确认。</td>
  </tr>
</table>
</div>

---

## 下载安装

当前正式版为 **`v1.4.1`**。覆盖安装会保留原有登录态、聊天和记忆。

> **升级省流量说明**：设备只要**安装过一次 Full 版**且没卸载或清数据，后续版本没有特殊说明时，**直接覆盖安装 Lite 版就行**。已经解压出来的 Debian 12、Node.js 和各家 CLI 运行时都会留在原地。

| 安装包 | 内容 | 适用场景 | 链接 |
| :--- | :--- | :--- | :--- |
| `Drawork-1.4.1-lite-arm64-stable.apk` | Python + Node + JGit + PRoot（CLI 可按需换源拉取） | 日常 `arm64-v8a` 真机 | [**下载 Lite**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.1/Drawork-1.4.1-lite-arm64-stable.apk) |
| `Drawork-1.4.1-full-arm64-stable.apk` | Lite + Debian 12 + Node `26.15.0` + Codex / DSH / Antigravity | 想一步装齐、离线开用 | [**下载 Full**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.1/Drawork-1.4.1-full-arm64-stable.apk) |
| `Drawork-1.4.1-lite-x86_64-stable.apk` | Lite（`x86_64`） | PC 模拟器 / WSA | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.1/Drawork-1.4.1-lite-x86_64-stable.apk) |
| `Drawork-1.4.1-lite-universal-stable.apk` | Lite 通用双架构包 | 不确定架构时兜底 | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.1/Drawork-1.4.1-lite-universal-stable.apk) |

安装前可对照 [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.4.1/SHA256SUMS) 与签名指纹 SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`（`apksigner verify --print-certs`）。

---

## Drawork 是什么

Drawork 是一个面向 64 位 Android（`arm64-v8a` / `x86_64`，Android 8.0–17）的本地 AI 执行内核。自备 API Key 或官方账号即可用，没有内置代理和遥测。

- **内嵌运行时**：CPython 3.13.9（JNI）、Node.js 26.10.0（Javet V8）、Eclipse JGit、toybox 0.8.6、Sherpa-ONNX 离线语音识别/合成。
- **免 Root Linux 容器**：Debian 12 ARM64 PRoot，隔离托管 OpenAI Codex、DeepSeek DSH 和 Google Antigravity 原版 CLI。
- **52 项本地工具 + 内核登记表**：`KernelCapabilityRegistry` 集中管理 68 项能力定义（文件、Git、Python/Node、文档解析导出 `.xlsx`/`.docx`/`.pdf`、网页与视频拆解、记忆检索、子代理、GitHub 连接器与双轨免 Shizuku `Phone-use`）。
- **记忆与回滚**：每轮执行留 `TurnCheckpointStore` 快照，支持 Unified Diff 一键回滚；长期记忆走 BM25 + `[[双链]]`，写盘前自动脱敏密钥；支持 Markdown / JSON 导进导出，方便在别的助手之间迁移。
- **悬浮预览浏览器**：点回复里的 `file:///workspace/...`、中文 `%XX` 路径或 `#L12` 锚点，直接走带随机令牌的本地 HTTP 服务打开预览。

<details>
<summary><strong>查看全部 52 项基础工具</strong></summary>

| 域 | 数量 | 工具 |
| :--- | :---: | :--- |
| 文件与 Git | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` |
| 网页与视频 | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot`, `download_job`, `video_analyze`, `video_fastlook` |
| 运行时与抽帧 | 6 | `run_python`, `run_js`, `shell`, `calc`, `now`, `video_extract_frames` |
| 文档与表格 | 2 | `read_table`, `export_file`（CSV / XLSX / DOCX / PDF / MD） |
| 记忆与交互 | 5 | `memory_save`, `memory_get`, `memory_list`, `memory_delete`, `ask_user` |
| 规划与分析 | 3 | `todo_write`, `score_options`, `expert_panel` |
| 子代理与定时 | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| 屏控、浏览器与 MCP | 9 | `quick_app_action`, `computer_control`, `phone_use`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## 四大引擎与本机 MCP

| 引擎 | 锁文件版本（`scripts/full-backends-lock.json`） | 隔离目录 | 登录方式 | 额度 |
| :--- | :--- | :--- | :--- | :--- |
| API Key（BYOK） | 原生 Kotlin + Python 3.13 + Node 26 + JGit | 应用沙箱 | DeepSeek / OpenAI / Gemini / Ollama / LM Studio | 余额探测与预算上限 |
| OpenAI Codex | `@openai/codex@0.178.0-linux-arm64` | `/var/drawork/backends/codex/home` | OAuth / 设备码或 `OPENAI_API_KEY` | 月额度窗口 |
| DeepSeek DSH | `@deepseek-ai/dsh@0.3.0-rc.4` | `/var/drawork/backends/dsh/home` | 内置小窗登录或 `DEEPSEEK_API_KEY` | 账户余额 |
| Antigravity | `agy@1.6.0` | `/var/drawork/backends/agy/home` | Google OAuth + PKCE 或 `GEMINI_API_KEY` | 5 小时 / 周窗口 |

`DraworkKernelMcpServer` 监听在 `127.0.0.1:<随机端口>/mcp`，用 128 位随机 Bearer 令牌鉴权，并注入 `NO_PROXY=127.0.0.1,localhost,::1`。启动后自动挂给 Codex（`config.toml`）、Antigravity（`~/.gemini/config/mcp_config.json`）以及装有 `@deepseek-ai/dsh-mcp-client` 的 DSH（`cordis.patch.yml`）。

---

## 实测数据

| 指标 | 设备 / 环境 | 结果 |
| :--- | :--- | :--- |
| 冷启动耗时 | OnePlus 15（Android 17）/ Xiaomi M2012K11AC（Android 13） | `372 ms`（`156.6 MB` PSS）/ `292 ms`（`94.2 MB` PSS） |
| 常驻 `dsh --profile sdk` 回合 | Xiaomi M2012K11AC | `1.05 s`（冷启动 `8.7–10.1 s`） |
| 常驻 `codex app-server` 就绪 / MCP | OnePlus 15 | `0.3 s` / `297 ms`（`initialize` + `tools/list`） |
| 常驻 `agy 1.6.0` 回合 | OnePlus 15 | `2.57 s` 首字 / `3.17 s` 总耗时（首轮冷启 `7.11 s`） |
| 增量单测（`1.4.1`） | JVM | `13 / 13`（`V150*` `9/9` + `V160*` `4/4`） |
| 此前全量单测 / Lint（`feat/v1.5.0`） | JVM / Gradle | `266 / 266`（34 套件）/ Lint `0` 错误（`389` 警告） |
| 预置二进制核验 | SHA-256 精确清单 | `140 / 140`（[BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)） |

完整验证记录见 [docs/evidence/README.md](docs/evidence/README.md)、[设备矩阵](docs/device-matrix/README.md) 和 [已知限制](docs/known-limitations/README.md)。

---

## 架构与安全边界

```mermaid
flowchart TB
    UI["Jetpack Compose\n单聊 · 群聊 (Beta) · Drule (Beta) · 设置"]
    KERNEL["Dra 内核\nAgentLoop · GroupChatEngine · DruleEngine · DruleMindEngine · TurnCheckpointStore"]
    GATE["审批与存储\nByokVaultCrypto (AES-256-GCM) · AccessTier · 污点标记 · Sentinel"]
    RT["本机 64 位运行时\nCPython 3.13 · Node.js 26 · JGit · Sherpa-ONNX · 双轨 Phone-use"]
    MCP["DraworkKernelMcpServer\n127.0.0.1 Streamable HTTP · Bearer Token · NO_PROXY"]
    PROOT["Debian 12 ARM64 PRoot\n/var/drawork/backends/{codex, dsh, agy}"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> MCP
    MCP <--> PROOT
    RT -->|直连 SSE| API(("BYOK / Ollama\nLM Studio"))
    PROOT -->|stdio / stream-json| CLI(("Codex / DSH\nAntigravity"))
```

- 权限档位与 Sentinel 属于**应用层审批策略**，不是操作系统级沙箱；官方 CLI 在 PRoot 容器内运行。
- API 密钥、自定义连接器令牌与可选会话加密走 AndroidKeyStore `AES-256-GCM`。
- **源码许可（`Apache-2.0-NC-1.0`）**：基于 [Apache-2.0](LICENSE) 并附加 [LICENSE-NO-CLAUDE](LICENSE-NO-CLAUDE) 与 [NOTICE](NOTICE)。仓库移除了 Anthropic/Claude 官方预设、后端与品牌；`anthropic-messages` 协议解析器仅用于用户自配的兼容第三方端点。

---

## 文档与源码构建

- 上手：[5 分钟快速上手](docs/quickstart/README.md) · [中文架构说明](docs/ARCHITECTURE_ZH.md) · [更新日志](CHANGELOG_ZH.md) · [问题反馈](SUPPORT.md)
- 规范：[安全政策](SECURITY.md) · [依赖清单](DEPENDENCIES.md) · [第三方声明](THIRD_PARTY_NOTICES.md) · [参与贡献](CONTRIBUTING.md) · [路线图](ROADMAP.md)

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```
