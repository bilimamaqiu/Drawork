<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/media/hero_v140_dark_zh.png" />
    <img src="docs/media/hero_v140_light_zh.png" width="880" alt="Drawork v1.4.0 — 运行在手机本地的 AI 执行内核" />
  </picture>
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/%E6%AD%A3%E5%BC%8F%E7%89%88-v1.4.0-0f172a?style=for-the-badge&logo=android&logoColor=white&labelColor=020617" alt="下载 Drawork v1.4.0" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="GitHub Stars" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/English-334155?style=for-the-badge" alt="English" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/%E5%8D%95%E6%B5%8B-257%2F257-0f172a?style=flat-square" alt="257/257 单测通过" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/140_%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6%E5%AE%A1%E8%AE%A1-475569?style=flat-square" alt="140 项二进制审计" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/%E5%8D%8F%E8%AE%AE-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0-NC" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/%E5%AE%89%E5%85%A8%E5%A8%81%E8%83%81%E6%A8%A1%E5%9E%8B-64748b?style=flat-square" alt="安全模型" /></a>
</p>

<p>
  <a href="#下载与校验v120"><b>下载安装</b></a> &nbsp;·&nbsp;
  <a href="#为什么选择-drawork"><b>为什么选我们</b></a> &nbsp;·&nbsp;
  <a href="#内核与运行时"><b>内核与运行时</b></a> &nbsp;·&nbsp;
  <a href="#四大引擎与-loopback-mcp-桥接"><b>多后端与 MCP</b></a> &nbsp;·&nbsp;
  <a href="#实测性能与验证证据"><b>性能与证据</b></a> &nbsp;·&nbsp;
  <a href="#drule-主动助理与多模型群聊"><b>Drule 与群聊</b></a> &nbsp;·&nbsp;
  <a href="#系统架构"><b>系统架构</b></a>
</p>

</div>

---

## Drawork 是什么

**Drawork** 是面向 64 位 Android 设备（`arm64-v8a` / `x86_64`，`Android 8.0–17`）的**本地 AI 执行内核与多后端协作工作台**。

它不是套在云端接口外的聊天壳，而是把完整执行环境直接装进原生 Android 应用：**CPython 3.13（JNI）**、**Node.js 26（Javet V8）**、**Eclipse JGit**、**Sherpa-ONNX 离线语音**、**52 项本地工具**，以及免 Root 的 **Debian 12 ARM64 PRoot 容器**（隔离运行 **OpenAI Codex**、**DeepSeek DSH**、**Google Antigravity** 官方原版客户端）。`DraworkKernelMcpServer` 本地 loopback MCP 桥接让官方 CLI 后端也能调用 Drawork 的 GitHub 连接器、BM25 记忆、Office 导出、音视频工具与已启用 Skill SDK。注：权限档与 Sentinel 为**应用层审批策略，非 OS/内核沙箱**（官方 CLI 在 PRoot 内以完全访问运行）。本项目以源码可见形式（source-available）按 `Apache-2.0` + `LICENSE-NO-CLAUDE` / `NOTICE` 附加条款发布。

全程无需敲终端命令、无云端中转、零遥测，自备 API Key 或官方账号即可使用。

---

## 为什么选择 Drawork

| 维度 | 常见云端聊天客户端 | Termux + 手搭 CLI 脚本 | **Drawork (`v1.2.0`)** |
| :--- | :--- | :--- | :--- |
| **本地代码与文件执行** | 依赖云端或无法执行 | 需手动配置环境与依赖 | 内嵌 **CPython 3.13**、**Node.js 26**、**JGit**、**toybox**，支持离线运行 |
| **多后端隔离** | 绑定单一厂商 | 容易配置串号或冲突 | **4 引擎独立隔离槽**（`BYOK`、`Codex`、`DSH`、`Antigravity`） |
| **官方 CLI 调用手机内核** | 不支持 | 不支持 | **`127.0.0.1` 鉴权 MCP 桥接**，直调 GitHub / 记忆 / 表格导出 / Python/Node / Skill SDK |
| **安全性与可回滚** | 仅文本或盲目执行 | 无硬闸、需手工 Git 回滚 | **3 档权限**、不可逆硬闸、外源污点标记、**Unified Diff + 一键回滚** |
| **日常上手与系统联动** | 上手简单但能力浅 | 全程终端操作 | 零黑框界面、进度条安装、悬浮预览小窗、**Android 16+ 原生实况通知** |
| **多智能体协同** | 单线程对话 | 手动切分屏 | 共享 `#seq` **多模型群聊**、`/multi`、`@子代理` 与 **Drule** 主动助理 |
| **可审计性** | 闭源黑盒 | 源头分散 | **`140 / 140` SHA-256 二进制审计**、`257 / 257` 单测、`0` 错误 Lint、依赖锁文件 |

---

## 实机动态演示

> **验证范围**：已在 `OnePlus 15`（`Android 17`，`arm64-v8a`）与 `Xiaomi M2012K11AC`（`Android 13`，`arm64-v8a`）实机验证；`x86_64` 通过 CI 编译。详表见 [设备兼容矩阵](docs/device-matrix/README.md) · [已知限制](docs/known-limitations/README.md)。

<div align="center">
<table>
  <tr>
    <th width="25%">DSH 真流式输出</th>
    <th width="25%">Diff 审阅与一键回滚</th>
    <th width="25%">Node + Python 并行子代理</th>
    <th width="25%">不可逆动作硬闸</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/demo_dsh_streaming.gif" width="190" alt="DeepSeek DSH 真流式输出" /></td>
    <td align="center"><img src="docs/media/demo_python_rollback.gif" width="190" alt="Unified Diff 与一键回滚" /></td>
    <td align="center"><img src="docs/media/demo_subagents.gif" width="190" alt="并行子代理演示" /></td>
    <td align="center"><img src="docs/media/demo_safety_gate.gif" width="190" alt="不可逆动作审批硬闸" /></td>
  </tr>
  <tr>
    <td>常驻 <code>dsh --profile sdk</code> 实时输出思考与正文增量，结算自动去重。</td>
    <td><b>CPython 3.13</b> 生成 <code>.xlsx</code> 报表，展示 Diff 并经 <code>TurnCheckpointStore</code> 恢复。</td>
    <td>单轮并发派发 <b>Node.js 26</b>（<code>BigInt</code>）与 <b>CPython 3.13</b> 子代理约 2 秒完成。</td>
    <td><code>delete_file</code>、付款、发送、卸载等操作自动移除全放行，强制单次确认。</td>
  </tr>
</table>
</div>

---

## 内核与运行时

Drawork 原生内核（`com.dra.app.harness`）无需 Root 即可在端侧运行：

- **嵌入式 64 位运行时**：**CPython 3.13.9**（JNI，单线程满足 GIL 亲和，支持 `pylibs/` 纯 Python wheel）、**Node.js 26.10.0**（Javet V8 + `await()` 异步事件循环 + SHA-512 校验 `npm` 安装）、**Eclipse JGit**（`git_status` / `git_diff` / `git_log`）、**toybox 0.8.6** 与 **Sherpa-ONNX** 离线语音识别/合成。
- **编排与记忆**：流式多轮 `AgentLoop`（支持中途插话与断连重试）、`ContextCompactor`（最高 `1.5M` 字符上下文并对齐轮次边界）、并发工具池（`<= 4`）、`TurnCheckpointStore` 每轮快照，以及三层隔离 **BM25 + `[[双链]]`** 长期记忆（写入前自动密钥脱敏）。
- **文档、媒体与文件预览**：原生解析/导出 `.xlsx` / `.docx` / `.pdf`（`DocParserEngine`）、视频拆解与关键帧抽取、42 项零权限 Intent/DeepLink 快捷操作、按需无障碍 / Shizuku `VirtualDisplay` 控屏，以及基于随机令牌 loopback HTTP 的内置悬浮预览浏览器（支持 `file:///workspace/...`、`%20` 中文路径、`#L12` 锚点及 Office 表格预览）。
- **安全与隔离**：`ByokVaultCrypto`（**AndroidKeyStore AES-256-GCM `v1:`**，解密失败即拒绝写入）、`0600` 原子文件 + `.bak` 备份、`SandboxPolicy` 规范化路径校验、`untrustedSourceTag` 外源污点标记、`NO_PROXY=127.0.0.1,localhost,::1` 本机回环免代理与零遥测。
- **Android 16+ 原生实况通知**：`compileSdk = 36`，直接调用 `Notification.ProgressStyle`、`android.requestPromotedOngoing`、`shortCriticalText` 与系统推广权限检测（已移除所有伪造厂商私有 Bundle 键）。

<details>
<summary><strong>展开查看全部 52 项内置本地工具（8 大域 + 动态 MCP 与 Skill SDK）</strong></summary>

| 分组 | 数量 | 包含工具 |
| :--- | :---: | :--- |
| **文件与 Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **联网与视频拆解** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN / GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **运行时与抽帧** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js 26), `shell`, `calc`, `now`, `video_extract_frames` |
| **文档与表格** | 2 | `read_table` (CSV/TSV/XLSX), `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **长期记忆与交互** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[双链]]`), `memory_delete`, `ask_user` |
| **规划与决策** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **子代理与定时** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **屏控、浏览器与 MCP** | 9 | `quick_app_action`, `computer_control`, `phone_use`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## 四大引擎与 Loopback MCP 桥接

任意对话内可无缝热切 4 大引擎，各自保留隔离目录、真实账号模型同步与额度探测：

| 引擎 | 运行时 / 锁文件版本（`full-backends-lock.json`） | 隔离目录 | 登录方式 | 额度显示 |
| :--- | :--- | :--- | :--- | :--- |
| **API Key（自备密钥）** | 原生 Kotlin + CPython 3.13 + Node 26 + JGit + 52 工具 | Android 应用沙箱 | 自配 Key（`DeepSeek / OpenAI / Gemini / Ollama / LM Studio`） | 余额探测与消费上限 |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64`（`codex app-server`） | `/var/drawork/backends/codex/home` | 浏览器 OAuth / 设备码或 `OPENAI_API_KEY` | 月额度窗口 |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4`（`dsh --profile sdk` 流式补丁） | `/var/drawork/backends/dsh/home` | 内置小窗登录或 `DEEPSEEK_API_KEY` | 账户余额 |
| **Antigravity** | `agy@1.6.0`（`linux_arm64`，常驻 `stream-json`） | `/var/drawork/backends/agy/home` | Google OAuth + PKCE 授权码或 `GEMINI_API_KEY` | 5 小时 / 周额度窗口 |

**`DraworkKernelMcpServer`（Loopback MCP 内核桥接）**

此前三家官方 CLI 只能访问 `/workspace` 与历史文本。`v1.2.0` 启动仅监听 **`127.0.0.1:<随机端口>/mcp`** 的 Streamable HTTP MCP 服务（128 位随机 Bearer 令牌，常量时间 `MessageDigest.isEqual` 校验），自动挂载至：

- **Codex**：`$CODEX_HOME/config.toml` + `DRAWORK_MCP_TOKEN` 环境变量（`enabled = true`，并注入 `NO_PROXY=127.0.0.1,localhost,::1`）
- **Antigravity**：`0600` `~/.gemini/config/mcp_config.json`
- **DeepSeek DSH**：检测到 `@deepseek-ai/dsh-mcp-client` 时写入 `cordis.patch.yml`

暴露 **29 项内核工具 + 已审核启用的 Skill SDK 工具**：GitHub 连接器（`github_*`）、BM25 记忆、`read_table` / `export_file`、`web_search` / `web_fetch` / `tech_hot` / `video_analyze`、`run_python` / `run_js`、`phone_use` / `browser_control`、`drule_*` 通知/额度/盯防与外部 `mcp_call`。全部受当前 `SandboxMode` 约束（只读模式拦写操作，`phone_use` 与 `memory_delete` 需人工审批）。

<div align="center">
<table>
  <tr>
    <td align="center" width="33%"><img src="docs/media/v3_models.png" width="220" alt="模型与引擎" /><br /><sub><b>模型与引擎管理</b><br />4 后端、模型同步与思考强度</sub></td>
    <td align="center" width="33%"><img src="docs/media/v110_compute_zh.png" width="220" alt="独立算力与额度窗口" /><br /><sub><b>独立算力与额度</b><br />多后端隔离配额与模型绑定</sub></td>
    <td align="center" width="33%"><img src="docs/media/v3_home_night.png" width="220" alt="深色界面" /><br /><sub><b>浅色 / 深色双模式</b><br />全屏专注交互，无终端黑框</sub></td>
  </tr>
</table>
</div>

> [!NOTE]
> **许可协议（`Apache-2.0-NC-1.0`）**：本项目以标准 [Apache-2.0](LICENSE) 附加 [LICENSE-NO-CLAUDE](LICENSE-NO-CLAUDE) 与 [NOTICE](NOTICE) 发布（源码可见）。已移除 Anthropic / Claude 官方后端、模型预设与品牌资源；代码内保留的通用 `anthropic-messages` HTTP/SSE 解析器仅用于用户自配兼容第三方端点。

---

## 实测性能与验证证据

以下数值均来自真机实测与 CI 校验门禁：

| 指标 | 测试设备 / 门禁 | 实测结果 |
| :--- | :--- | :--- |
| **冷启动耗时（`LaunchState: COLD`）** | `OnePlus 15`（`PLK110`，Android 17） / `Xiaomi M2012K11AC`（Android 13） | **`372 ms`**（`v1.4.0`；`156.6 MB` PSS） / **`292 ms`**（`v0.2.7`；`94.2 MB` PSS） |
| **常驻 `dsh --profile sdk` 回合** | `Xiaomi M2012K11AC` | **`1.05 s`**（原冷启 CLI `8.7–10.1 s`） |
| **常驻 `codex app-server` 启动与 MCP** | `OnePlus 15`（Android 17） | **`0.3 s`** 就绪；MCP `sync → initialize → tools/list` **`297 ms`** |
| **常驻 `agy 1.6.0`（`gemini-4-hydrogen`）** | `OnePlus 15`（Android 17） | **`2.57 s` 首字 / `3.17 s` 完成**（首轮冷启 `7.11 s`；CLI 本身按 `34–370 B` 块下发） |
| **单元测试（`:app:testLiteDebugUnitTest`）** | JVM（33 组套件） | **`257 / 257` 通过**（`0` 失败；`harness` `60.18%`，`data/local` `70.55%`） |
| **Android Lint（`:app:lintLiteDebug`）** | Gradle（`abortOnError = true`） | **`0` 错误**（`387` 警告） |
| **二进制溯源（`verify-binaries`）** | SHA-256 精确集合 | **`140 / 140` 核验一致**（[BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)） |
| **真机 UI 冒烟（`androidTest`）** | 设备实跑 | **`5` 项**（冷启、中英热切、KeyStore、权限硬闸） |

完整日志与复现命令：**[docs/evidence/README.md](docs/evidence/README.md)**。

---

## Drule 主动助理与多模型群聊

除单聊执行内核外，Drawork 内置两个可选协同模块（均标注 **`Beta`**）：

### Drule 主动助理（内置 GitHub 连接器）
- BYOK 模式下开放完整 **52 项本地工具 + MCP**（高危/写删动作走 Sentinel 单次确认）；走 `Codex / DSH / Antigravity` 时支持 **8 轮**工具回调与实时步骤状态显示。
- **内置 `GitHubConnectorEngine`**：公开仓库免配置可查 `Star`、`Fork`、`Issue`、`PR`、`Release`（403 限流自动回退 `.atom`）、`Actions` CI、源码读取与搜索；可选在「**手账 → 算力**」填加密 PAT 解锁私有仓库、代码搜索、未读通知与 `5,000 次/小时` 额度。
- **主动节律与盯防**：进程内精确定时 + 前台 15 秒补跑、静默通知收件箱，支持 `github://owner/repo/{releases,ci,issues,prs}` 与 HTTPS 网页/价格盯防。
- **离线 3D 交互形象**：离屏 WebGL → 透明 WebP 帧直绘原生 Compose（360° 拖动旋转、8 种姿态、全屏舞台）。

### 多模型群聊
- 将 **`Codex`**、**`DSH`**、**`Antigravity`**、**`BYOK`**、**`Drule`** 纳入同一 `#seq` 共享时间线，支持统一记忆、`@点名`、并行/接力轮次与独立选模/权限档位。
- **并行并发提速**：进入群聊与发消息前并行预热冷后端，LRU 常驻上限提至 `3`（三家官方 CLI 可同时保活），非写文件类问答/评审跳过写互斥锁实现真并发。
- **可靠文件链接预览**：点击回复中的 `file:///workspace/...`、`%20` 编码路径、`#L12` 锚点及 `.xlsx` / `.docx` / `.html` / `.svg` 产物即可在令牌化 loopback 小窗内直接渲染查看。

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v120_group_setup_zh.png" width="200" alt="三引擎群聊配置" /><br /><sub><b>三引擎群聊配置</b><br /><code>Codex</code> · <code>Antigravity</code> · <code>API Key</code></sub></td>
    <td align="center" width="25%"><img src="docs/media/v120_group_zh.png" width="200" alt="三引擎并行回复" /><br /><sub><b>三引擎实时并行</b><br />共享 <code>#seq</code>、<code>TTFT</code> 与 <code>tok/s</code></sub></td>
    <td align="center" width="25%"><img src="docs/media/v120_github_connector_zh.png" width="200" alt="GitHub 连接器卡片" /><br /><sub><b>GitHub 连接器</b><br />公开免配置 + 加密 PAT</sub></td>
    <td align="center" width="25%"><img src="docs/media/v120_drule_github_zh.png" width="200" alt="Drule 实查 GitHub 数据" /><br /><sub><b>实时查 GitHub 数据</b><br />真实 Star、Release 与下载数</sub></td>
  </tr>
</table>
</div>

---

## 系统架构

```mermaid
flowchart TB
    UI["Jetpack Compose 原生界面\n单聊 · 多模型群聊 (Beta) · Drule (Beta) · 设置"]
    KERNEL["Dra Kernel 编排内核\nAgentLoop · GroupChatEngine · DruleEngine · ContextCompactor (1.5M) · TurnCheckpointStore"]
    GATE["安全与权限层\nByokVaultCrypto (AES-256-GCM) · AccessTier 硬闸 · 污点标记 · Sentinel"]
    RT["内嵌 64 位原生运行时\nCPython 3.13 · Node.js 26 · JGit · Sherpa-ONNX · DocParser · 双擎 Phone-use"]
    MCP["DraworkKernelMcpServer\n127.0.0.1 Streamable HTTP · 128 位令牌 · NO_PROXY"]
    PROOT["免 Root Debian 12 ARM64 PRoot\n独立隔离槽：/var/drawork/backends/{codex, dsh, agy}"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> MCP
    MCP <--> PROOT
    RT -->|直连 SSE| API(("BYOK / Ollama\nLM Studio"))
    PROOT -->|常驻 stdio / stream-json| CLI(("Codex / DSH\nAntigravity"))
```

架构深挖：**[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)**（中文） · **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**（English）。

---

## 下载与校验（`v1.2.0`）

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)（保留最近 3 个正式版本：`v1.2.0`、`v1.1.0`、`v1.0.6`）。直接覆盖安装即可保留现有登录态、对话与记忆。

> [!TIP]
> **后续更新说明（Full → Lite）**：只要你在设备上**安装过一次 Full 版**（且未卸载或清空应用数据），后续版本更新**如果没有特殊说明，只需下载并覆盖安装 Lite 版即可**——已解压的离线 Debian 12 / Node.js / 官方 CLI 环境与登录态都会原样保留，无需重复下载大体积 Full 包。

| 安装包 | 版本定位 | 适用设备 | 下载链接 |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.2.0-lite-arm64-stable.apk`** | **Lite 轻量版** — Python + Node + JGit + PRoot（按需换源安装 CLI） | `arm64-v8a` 真机（推荐） | [**下载 Lite 版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-arm64-stable.apk) |
| **`Drawork-1.2.0-full-arm64-stable.apk`** | **Full 全内置离线版** — Lite + Debian 12 + Node `26.15.0` + Codex + DSH + Antigravity | 希望零下载离线使用的 `arm64-v8a` 真机 | [**下载 Full 版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-full-arm64-stable.apk) |
| **`Drawork-1.2.0-lite-x86_64-stable.apk`** | **Lite 模拟器版**（`x86_64`） | PC 模拟器 / WSA | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-x86_64-stable.apk) |
| **`Drawork-1.2.0-lite-universal-stable.apk`** | **Lite 通用包**（`arm64` + `x86_64`） | 双架构回退 | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-universal-stable.apk) |

安装前请核对 [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/SHA256SUMS) 与签名证书 SHA-256 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`（`apksigner verify --print-certs`）。

---

## 仓库结构与文档索引

```text
Drawork/
├── app/app/src/main/java/com/dra/app/
│   ├── harness/   # AgentLoop、运行时、PRoot、官方后端、DraworkKernelMcpServer、GitHubConnectorEngine
│   ├── data/      # 本地存储、快照回滚、加密库与数据结构
│   ├── vm/        # 对话、多后端、Drule、群聊与悬浮浏览器状态扩展
│   └── ui/        # Jetpack Compose 界面、MarkdownView、FloatingMiniBrowser、图标
├── scripts/       # verify-binaries、check-docs-consistency、stage-full-backends 与版本锁
└── docs/          # ARCHITECTURE*.md、quickstart/、evidence/、device-matrix/、known-limitations/、media/
```

- **上手与支持**：[5 分钟快速上手](docs/quickstart/README.md) · [设备兼容矩阵](docs/device-matrix/README.md) · [已知限制](docs/known-limitations/README.md) · [支持与反馈](SUPPORT.md)
- **可信与协议**：[安全政策](SECURITY.md) · [二进制审计清单](BINARY_PROVENANCE.md) · [依赖治理](DEPENDENCIES.md) · [第三方声明](THIRD_PARTY_NOTICES.md) · [开源协议 (`Apache-2.0`)](LICENSE) · [NO CLAUDE 附加条款](LICENSE-NO-CLAUDE)
- **项目演进**：[更新日志](CHANGELOG_ZH.md) · [路线图](ROADMAP.md) · [参与贡献](CONTRIBUTING.md) · [行为准则](CODE_OF_CONDUCT.md)

<details>
<summary><strong>从源码构建命令</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
bash scripts/check-docs-consistency.sh

# 构建并测试 Lite 轻量版
cd app
./gradlew :app:testLiteDebugUnitTest :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# 构建 Full 全内置离线版 (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
