<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner.png" width="880" alt="Drawork — 手机端原生 AI Agent 与执行内核" />
</a>

<br /><br />

<p>
  <a href="README.md"><img src="https://img.shields.io/badge/Language-English-10b981?style=flat-square&labelColor=0f172a" alt="Switch to English" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/APK-%E4%B8%8B%E8%BD%BD%20v0.2.4-059669?style=flat-square&labelColor=0f172a&logo=android&logoColor=white" alt="下载正式版 APK v0.2.4" /></a>
  <a href="docs/ARCHITECTURE_ZH.md"><img src="https://img.shields.io/badge/%E6%96%87%E6%A1%A3-%E5%86%85%E6%A0%B8%E6%9E%B6%E6%9E%84-3b82f6?style=flat-square&labelColor=0f172a" alt="Dra Kernel 内核架构" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/%E5%AE%A1%E8%AE%A1-134%20%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6-8b5cf6?style=flat-square&labelColor=0f172a" alt="134 项二进制审计清单" /></a>
  <a href="ROADMAP.md"><img src="https://img.shields.io/badge/%E8%AE%A1%E5%88%92-%E4%BC%98%E5%8C%96%E8%B7%AF%E7%BA%BF%E5%9B%BE-f59e0b?style=flat-square&labelColor=0f172a" alt="路线图" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/github/v/release/bilimamaqiu/Drawork?style=flat-square&label=Release&color=10b981&labelColor=1e293b&logo=github" alt="最新版本" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=Android%20CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/bilimamaqiu/Drawork?style=flat-square&label=License&color=6366f1&labelColor=1e293b" alt="Apache-2.0 协议" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=flat-square&label=Stars&color=eab308&labelColor=1e293b&logo=github" alt="GitHub Stars" /></a>
</p>

<p>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3ddc84?style=flat-square&labelColor=1e293b&logo=android&logoColor=white" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/CPython-3.13.9-3b82f6?style=flat-square&labelColor=1e293b&logo=python&logoColor=white" alt="CPython 3.13.9" />
  <img src="https://img.shields.io/badge/Node.js-26.10%20V8-22c55e?style=flat-square&labelColor=1e293b&logo=nodedotjs&logoColor=white" alt="Node.js 26.10.0" />
  <img src="https://img.shields.io/badge/Git-Eclipse%20JGit-f59e0b?style=flat-square&labelColor=1e293b&logo=git&logoColor=white" alt="Eclipse JGit" />
  <img src="https://img.shields.io/badge/Tools-51%20Local%20%2B%20MCP-ec4899?style=flat-square&labelColor=1e293b" alt="51 项本地工具 + MCP" />
</p>

</div>

---

> [!IMPORTANT]
> **不是依赖云端转发的纯聊天外壳，你的手机就是完整 AI 执行工作站。**
> **Drawork** 将完整 **AI Agent 决策主循环与本地执行内核（`Dra Kernel`）** 直接编译进 Android 安装包——填入你自己的 API Key（或连接本地 Ollama），手机本地即可独立编写并运行 Python / Node.js 脚本、精算导出 Excel/PDF、追踪 Git Diff、秒级一键回滚并并发调度多模型 `/multi`。

<table>
  <tr>
    <td width="50%" valign="top">
      <strong>全量内嵌 64 位多语言执行内核</strong><br />
      自带真实 <b>CPython 3.13.9</b>（动态 <code>pylibs/</code> 扩展）、<b>Node.js 26.10.0</b>（Javet V8 + SHA-512 npm 安装）、<b>Eclipse JGit</b> 与 <code>aarch64</code> toybox，端侧原生跑通。
    </td>
    <td width="50%" valign="top">
      <strong>不可逆防呆硬闸 + 一键快照回滚</strong><br />
      遇 <code>delete_file</code> / 付款 / 发送 / 卸载及外源网页文档污点自动剥离批量放行；<code>TurnCheckpointStore</code> 每轮前置快照一键恢复。
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <strong>纯本机 BYOK 密钥库 + 零遥测</strong><br />
      密钥仅经硬件级 <b>AndroidKeyStore</b>（<code>AES/GCM/NoPadding</code>）加密保存于本机。无登录墙、无统计埋点、无后端中转。
    </td>
    <td width="50%" valign="top">
      <strong><code>@子智能体</code> 并行 + <code>/multi</code> 同屏比对</strong><br />
      单轮可并发派发 Python + Node.js 专项子代理分工核验，也可同屏并行流式对比 DeepSeek / OpenAI / Claude / Gemini / Ollama。
    </td>
  </tr>
</table>

---

## 真机实录演示（`Xiaomi M2012K11AC · Android 13` & `一加 15 · Android 17`）

> **机型兼容**：已在 **Xiaomi M2012K11AC（Android 13）** 与 **一加 15（Android 17）** 实机验证运行，**理论支持所有 Android 8.0+ 机型**（`API 26+` · `arm64-v8a` 与 `x86_64`）。下方动图直接录制于安装正式签名包 **Drawork `v0.2.4`** 的 `arm64-v8a` 真机（`DeepSeek V4.1 Flash`，**零后期剪辑**）：

<div align="center">
<table>
  <tr>
    <th width="33%">1. 代码 Diff 审阅与一键回滚</th>
    <th width="33%">2. Node.js + Python 双子代理并行</th>
    <th width="33%">3. 不可逆高危操作强制硬闸</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/demo_python_rollback.gif" width="230" alt="Unified Diff 与一键回滚演示" /></td>
    <td align="center"><img src="docs/media/demo_subagents.gif" width="230" alt="并行子智能体演示" /></td>
    <td align="center"><img src="docs/media/demo_safety_gate.gif" width="230" alt="不可逆动作硬闸拦截演示" /></td>
  </tr>
  <tr>
    <td>端侧 <b>CPython 3.13</b> 动态拉取 <code>openpyxl</code> 生成带公式报表，卡片直接展平 <code>Unified Diff</code> 并经 <code>TurnCheckpointStore</code> 一键恢复。</td>
    <td>单轮并发派发 2 个子智能体，本机 <b>Node.js 26.10.0</b>（<code>BigInt</code>）与 <b>CPython 3.13.9</b> 同时核验运算，约 2 秒完成工具闭环。</td>
    <td>遇 <code>delete_file</code>、转账/发送/卸载等不可逆操作自动隐藏“本轮全放行”，降级为单次人工审批或一键拦截。</td>
  </tr>
</table>
</div>

---

## 界面与内核实景展示

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/media/ui_welcome_byok.png" width="185" alt="零密钥启动引导" /><br /><sub><b>零密钥上手卡片与模板</b></sub></td>
    <td align="center"><img src="docs/media/ui_dark.png" width="185" alt="夜间深色主题与子智能体" /><br /><sub><b>OLED 夜间主题与并发调度</b></sub></td>
    <td align="center"><img src="docs/media/ui_usage.png" width="185" alt="TTFT 与生成速度统计" /><br /><sub><b>实测 TTFT 435–532ms · 346 tok/s</b></sub></td>
    <td align="center"><img src="docs/media/ui_subagent_drawer.png" width="185" alt="Node.js 子代理详情抽屉" /><br /><sub><b>子代理 <code>run_js</code> 独立详情</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/ui_diag_bench.png" width="185" alt="真机环境自检面板" /><br /><sub><b>CPython 3.13 + Node 26 自检</b></sub></td>
    <td align="center"><img src="docs/media/ui_taint_gate.png" width="185" alt="外源污染防注入网关" /><br /><sub><b>外源不可信输入污点拦截</b></sub></td>
    <td align="center"><img src="docs/media/ui_at_picker.png" width="185" alt="@ 子智能体快速派发面板" /><br /><sub><b><code>@</code> 一键派发专项子智能体</b></sub></td>
    <td align="center"><img src="docs/media/ui_melotts.png" width="185" alt="按需下载离线语音引擎" /><br /><sub><b>71 MB MeloTTS 按需离线下载</b></sub></td>
  </tr>
</table>
</div>

---

## 下载安装与签名校验（`v0.2.4`）

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)（默认保留最近 3 个签名历史版本；应用内 **个人 -> 检查更新** 亦可直接检出新版、阅读发行日志并跳转下载）：

| 安装包 | 适用设备 | 体积 | 一键直链 |
| :--- | :--- | ---: | :--- |
| **`Drawork-0.2.4-arm64-stable.apk`** | 所有主流 Android 8.0+ 手机 / 平板（`arm64-v8a` · 已验证 Xiaomi Android 13 与一加 15 Android 17） | 64.9 MB | [**推荐直接下载**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/Drawork-0.2.4-arm64-stable.apk) |
| **`Drawork-0.2.4-x86_64-stable.apk`** | PC Android 模拟器 / WSA（`x86_64`） | 67.6 MB | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/Drawork-0.2.4-x86_64-stable.apk) |
| **`Drawork-0.2.4-universal-stable.apk`** | 双架构通用回退包 | 153.3 MB | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/Drawork-0.2.4-universal-stable.apk) |

> [!NOTE]
> 所有分架构包均保留 **100% 完整内核与工具运行时**。安装前可下载 [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v0.2.4/SHA256SUMS) 比对哈希，并用 `apksigner verify --print-certs` 核验证书 SHA-256 指纹为 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`。全部 134 项预编译二进制已建档于 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)。

---

## Dra Kernel 内核架构与真机实测指标

> 完整内核设计细节、状态机与安全防线解析见：**[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)**（[English](docs/ARCHITECTURE.md)）

```mermaid
flowchart TB
    UI["Jetpack Compose 交互界面\n对话 · /multi 并发 · @子智能体 · Diff 与一键回滚 · 各厂商灵动岛实况"]
    KERNEL["Dra Kernel 编排内核 (AgentLoop + GlobalKernelConfig)\n智能上下文压缩 · 中途纠偏插话 · 并发工具池 · BM25 + [[双链]] 长期记忆"]
    GATE["Fail-Closed 安全网关与硬件加密库\nAccessTier · 外源输入污点追踪 · 不可逆动作硬闸 · TurnCheckpointStore · AndroidKeyStore AES-256-GCM"]
    RT["全量内嵌 64 位原生执行引擎\nCPython 3.13.9 (JNI) · Node.js 26.10.0 (Javet) · Eclipse JGit · aarch64 toybox · 控件树无障碍与小窗浏览器"]
    UI <--> KERNEL
    KERNEL <--> GATE
    KERNEL <--> RT
    GATE -->|手机端直接发起个人 API 调用| LLM(("DeepSeek / OpenAI / Anthropic\nGemini / Ollama / 自定义中转"))
```

| 实测项 (`Xiaomi M2012K11AC · Android 13 · aarch64`) | 真机实测数据 |
| :--- | :--- |
| **冷启动速度 (`am start -W`)** | **`271 – 406 ms`**（`LaunchState: COLD`） |
| **正式签名包体积 (`arm64-v8a`)** | **`64.9 MiB`**（`68,004,283 B`），较通用包 `153.3 MiB` 瘦身 **58%** |
| **内嵌 Python / Node.js 运行时** | **`Python 3.13.9`**（`15 / 15` 标准库模块）+ **`Node.js 26.10.0`**（`Javet`），子代理并行 **~2 秒**完成 |
| **在线大模型端到端吞吐 (`DeepSeek V4.1 Flash`)** | 首字延迟 **`435 – 532 ms`**，生成速度 **`234.6 – 346 tok/s`**，提示词缓存命中 **`88% – 97%`** |
| **硬件自适应档位** | 自动定档 **`BALANCED`**（并发=`3`，Shell 超时=`20s`，脚本超时=`35s`） |

> 已于 **Xiaomi M2012K11AC（Android 13）** 与 **一加 15（Android 17）** 实机跑通全链路，理论兼容 **所有 Android 8.0+ 机型**（`API 26+` · `arm64-v8a` 与 `x86_64`）。

---

## 与常见云端 AI 应用的差异

| 维度 | Drawork（端侧原生） | 常见云端套壳聊天软件 |
| :--- | :--- | :--- |
| **执行内核** | 手机本机原生运行（Kotlin + CPython 3.13 + Node.js 26 + JGit） | 运行在远程服务器或仅聊天 |
| **密钥安全** | 硬件级 `AndroidKeyStore (AES-256-GCM)` 本地加密 | 云端账户或平台托管 |
| **首次权限体验** | 仅请求通知权限；敏感权限用前先弹窗说明理由与后果 | 启动连环索权或不透明索权 |
| **不可逆与防注入** | 付款/删除/外源网页文档污染操控强制硬闸；自由模式自动备份 | 缺少端侧细分硬闸与快照 |
| **修改可逆性** | 每轮修改前置快照，`TurnCheckpointStore` 一键回滚 | 难以追踪与一键回退 |
| **`/multi` 并发** | 单轮并发流式对比 2 家及以上 BYOK 模型 | 单次单模型 |
| **隐私与遥测** | 零后台遥测；诊断导出自动剥离 API Key 与私密路径 | 常含埋点上报 |

---

## 三步快速上手（无需注册）

1. **安装 `Drawork-0.2.4-arm64-stable.apk`**：首次打开只申请系统通知权限；暂无 API Key 时也可直接在欢迎卡片点击 **「Excel / `/multi` / 视频拆解」** 查看示例演示效果。
2. **填入个人 API Key（BYOK）**：支持 **DeepSeek / OpenAI / Anthropic / Gemini / Kimi / GLM / Qwen / MiniMax / Grok / OpenRouter / 本地 Ollama** 模板，填入 Key 即用并支持 `/models` 自动拉取模型列表。
3. **直接跑真实任务**：用本机 Python 3.13 处理 `.xlsx`/`.pdf`/`.docx`、通过 `@` 并行调度 Node.js 26 + Python、解析视频与本地抽帧，或按需开启无障碍控制、小窗浏览器、MCP 与 `WorkManager` 定时巡检。

<details>
<summary><strong>点击展开查看 8 大分组共 51 项本地内置工具（+ 动态 MCP 扩展）</strong></summary>

| 分组 | 数量 | 包含工具 |
| :--- | :---: | :--- |
| **文件与 Git** | 11 | `read_file`, `write_file`, `edit_file`, `delete_file`, `move_file`, `list_dir`, `search_text`, `diff`, `git_status`, `git_diff`, `git_log` (`JGit`) |
| **联网与视频拆解** | 7 | `web_search`, `web_fetch`, `page_recipes`, `tech_hot` (HN / GitHub), `download_job`, `video_analyze`, `video_fastlook` |
| **原生计算与抽帧** | 6 | `run_python` (CPython 3.13), `run_js` (Node.js v26), `shell`, `calc`, `now`, `video_extract_frames` |
| **文档与表格处理** | 2 | `read_table` (CSV/TSV/XLSX), `export_file` (`CSV`, `XLSX`, `DOCX`, `PDF`, `MD`) |
| **长期记忆与交互** | 5 | `memory_save`, `memory_get` (BM25), `memory_list` (`[[双链]]`), `memory_delete`, `ask_user` |
| **规划与多方案决策** | 3 | `todo_write`, `score_options`, `expert_panel` |
| **并发子代理与定时** | 9 | `subagent_start`, `subagent_send`, `subagent_list`, `job_start`, `job_list`, `job_output`, `job_kill`, `schedule_task`, `list_scheduled_tasks` |
| **屏控、浏览器与 MCP** | 8 | `quick_app_action`, `computer_control`, `browser_control`, `desktop_ground`, `desktop_recover`, `install_tool`, `remove_tool`, `mcp_call` |

</details>

---

## 常见问题（FAQ）

<details>
<summary><strong>为什么安装后不会立刻索要无障碍、所有文件、定位等权限？</strong></summary>

`v0.2.2+` 已移除 `REQUEST_INSTALL_PACKAGES` 与 `QUERY_ALL_PACKAGES`。首次启动仅申请通知权限；无障碍、所有文件（`MANAGE_EXTERNAL_STORAGE`）、悬浮窗与定位都会在你用到相关功能前先弹出用途说明与「不开启的影响」说明，拒绝后其余全部能力（对话、Python/Node、单目录 SAF 文件访问）照常使用。
</details>

<details>
<summary><strong>安全模式与自由模式的区别是什么？</strong></summary>

**守护模式（默认）**：写入文件、Shell/Python/JS、屏幕点击均需确认；对付款/发送/删除/卸载及网页/视频/外部文件污染后的指令触发不可绕过硬闸。**全权模式**：尊重全放行效率，执行高危/外源动作前自动写入本地快照备份与完整审计日志，并提供可随时关闭的 4 秒倒计时提醒。
</details>

<details>
<summary><strong>离线语音模型（SenseVoice / MeloTTS）是否会打包进 APK？</strong></summary>

不会。两个语音模型仅在你主动触发下载时按需拉取（例如 MeloTTS `int8` 约 `71 MB`），设置页实时展示本地磁盘占用（MB），随时可一键删除释放空间。
</details>

---

## 从源码构建与参与贡献

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebugAndroidTest --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

- **内核与架构深挖**：[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md) · [English](docs/ARCHITECTURE.md)
- **项目规范与更新记录**：[CONTRIBUTING.md](CONTRIBUTING.md) · [DEPENDENCIES.md](DEPENDENCIES.md) · [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) · [CHANGELOG_ZH.md](CHANGELOG_ZH.md)

> [!TIP]
> 基于 **[Apache License 2.0](LICENSE)** 开源。如果把完整本地执行内核放进手机对你有启发，欢迎点亮右上角 **Star ⭐** 支持！
