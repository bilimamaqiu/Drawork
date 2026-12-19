<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner_zh.png" width="880" alt="Drawork — 本地优先的 Android AI 工作台" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD_APK-v0.3.3-059669?style=for-the-badge&logo=android&logoColor=white&labelColor=064e3b" alt="下载 v0.3.3 APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/English-0284c7?style=for-the-badge" alt="Switch to English" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="docs/quickstart/README.md"><img src="https://img.shields.io/badge/5%E5%88%86%E9%92%9F%E4%B8%8A%E6%89%8B-10b981?style=flat-square" alt="5 分钟上手" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/%E5%AE%9E%E6%B5%8B%E8%AF%81%E6%8D%AE%E9%93%BE-Verified-3b82f6?style=flat-square" alt="真机实测证据" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/138%20%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6%E6%B8%85%E5%8D%95-8b5cf6?style=flat-square" alt="138 项二进制审计清单" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/%E5%AE%89%E5%85%A8%E5%A8%81%E8%83%81%E6%A8%A1%E5%9E%8B-64748b?style=flat-square" alt="安全模型" /></a>
</p>

<h3>Drawork 是一个本地优先的 Android AI 工作台，把多模型 Agent 与端侧原生执行内核结合起来。</h3>
<p><sub><b>Darwork</b> 开源推出的手机原生 AI 工作台（<code>Apache-2.0</code> · 唯一官方发布入口为 <code>bilimamaqiu/Drawork</code>）。</sub></p>

<p>
  <a href="#下载安装与签名校验v033"><b>下载 v0.3.3 APK（Lite 轻量 / Full 全内置）</b></a> &nbsp;·&nbsp;
  <a href="docs/media/drawork_showcase_landscape.mp4"><b>观看 60 秒演示 (MP4)</b></a> &nbsp;·&nbsp;
  <a href="docs/evidence/README.md"><b>实测证据与测试矩阵</b></a> &nbsp;·&nbsp;
  <a href="docs/ARCHITECTURE_ZH.md"><b>Dra Kernel 内核架构</b></a>
</p>

</div>

---

- **无终端黑框 · 4 路独立隔离的官方多后端引擎（v0.3.3 持续加固）**：免 Root、免 Termux、免 Shizuku，内置无根 **Debian 12 (ARM64 PRoot) + Node.js `v26.15.0`**，在各自隔离目录 `/var/drawork/backends/{codex,dsh,agy,claude}` 后台静默运行官方原版 **OpenAI Codex · DeepSeek DSH (`@deepseek-ai/dsh`) · Google Antigravity `agy` · Claude Code**；聊天未登录直接发消息原地展示**三步实时可视化进度与授权卡片**并发送官方登录链接，智能拉起悬浮小窗或系统浏览器登录，完成后自动同步你账号下的真实模型列表。
- **100% Drawork 原生界面 + 真实官方品牌图标 + 零卡顿瞬切**：在会话中随时切换 5 大引擎，底部胶囊、顶部微标与助手头像同步显示对应后端真实品牌 Logo 与账号模型名，且各会话独立绑定互不串扰；主界面彻底移除黑框终端（仅「诊断」保留只读排障日志）。
- **双安装包架构（`Lite 轻量版` vs `Full 全内置离线版`）+ 国内/海外双源一键切**：**`Lite` 版**保持轻巧体积，按需安装附带实时进度条、自动推进与 `自动源 / 国内源 / 海外源` 一键切换；**`Full` 全内置版（`arm64-v8a`）** 直接离线打包 **Debian 12 + Node 26.15 + 官方 DSH + Codex + `agy` + Claude**，首次启动自动离线初始化，免下载零折腾。
- **免外部 Shizuku + 双擎 Phone-use**：零系统权限即可开箱直用 **42 项 Android Intent / DeepLink 快捷直达 + 隐形 Web 视觉小窗**，内置本机无线调试内核（或 Shizuku）配对后自动升为真后台虚拟屏。
- **公开导出可查找与全权零拦截**：工作区文件与各后端产物自动镜像至 **`/sdcard/Download/Drawork/<workspace>/`**（Android 10–17 零权限 `MediaStore.Downloads` 兜底）；「全权（`FULL_ACCESS`）」仅严守私钥与数据库不泄漏不清空，其余路径与终端零误拦。
- **纯净 BYOK 密钥库与可恢复状态机**：零云端埋点与账号墙，API Key 与各家客户端凭据均由硬件 **AndroidKeyStore**（`AES/GCM/NoPadding`）本地加密，搭配 `TurnCheckpointStore` 一键代码回滚。

---

## 真机实录演示与 60 秒宣传片

> [!TIP]
> **[▶ 播放 Drawork 1080p 横屏宣传片（`docs/media/drawork_showcase_landscape.mp4`，5.88 MB）](docs/media/drawork_showcase_landscape.mp4)** —— 集中展示 `CPython 3.13` 生成 Excel、`JGit` Diff 回滚、`/multi` 并发子代理、手机代理自动探测与 `SHA256SUMS` 校验更新。

> **机型兼容分级说明**：**已验证** `Xiaomi M2012K11AC`（Android 13, `arm64-v8a`）、**部分验证** `一加 15`（Android 17）、**CI 编译已验证** `x86_64` 模拟器、**理论基础支持** `Android 8.0–17 (API 26+)`。详表与边界见 [设备兼容矩阵](docs/device-matrix/README.md) 与 [已知限制](docs/known-limitations/README.md)。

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
    <td>端侧 <b>CPython 3.13</b> 生成带公式 <code>.xlsx</code> 报表，直接展开 <code>Unified Diff</code> 并经 <code>TurnCheckpointStore</code> 一键恢复。</td>
    <td>单轮并发派发 2 个子智能体，本机 <b>Node.js 26.10.0</b>（<code>BigInt</code>）与 <b>CPython 3.13.9</b> 约 2 秒完成核验。</td>
    <td>遇 <code>delete_file</code>、付款、外发或卸载等不可逆操作自动隐藏“本轮全放行”，降级为单次人工审批。</td>
  </tr>
</table>
</div>

<details>
<summary><strong>点击展开查看 8 张真机界面与内核实景截图</strong></summary>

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

</details>

---

## 下载安装与签名校验（`v0.3.3`）

> [!IMPORTANT]
> **v0.3.3 提供两种版本包，请按需求选用**：
> - **日常轻装首选 — `Lite 轻量版`**：内置完整 **Python 3.13 + Node 26 + JGit + Sherpa 离线语音 + 双擎 Phone-use + PRoot 引擎**；支持一键切换国内/海外源，按需带进度条安装 Debian 与官方后端。
> - **一装全配真离线版 — `Full 全内置版`（`arm64-v8a`）**：安装包内直接离线内置 **Debian 12 ARM64 + Node.js `v26.15.0` + 官方 `@deepseek-ai/dsh` + `Codex` + `Antigravity (agy)` + `Claude Code`**，首次打开全自动离线解压初始化，免手动安装。

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)（保留最近 3 个正式签名版本：`v0.3.3`、`v0.3.2`、`v0.3.0`；应用内 **个人 -> 检查更新** 自动识别当前已装的是 `Lite` 还是 `Full` 包并匹配更新）：

| 安装包 | 版本定位与内置后端 | 适用设备 | 签名体积 | 一键直链 |
| :--- | :--- | :--- | :---: | :--- |
| **`Drawork-0.3.3-lite-arm64-stable.apk`** | **Lite 轻量版** — Python/Node/JGit/PRoot（按需装后端） | 所有主流 64 位 Android 8.0–17 手机 | **`~68.7 MB`** | [**推荐下载 Lite 版**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-arm64-stable.apk) |
| **`Drawork-0.3.3-full-arm64-stable.apk`** | **Full 全内置离线版** — Lite + **Debian 12 + Node 26 + DSH + Codex + `agy` + Claude** | 希望 100% 离线一步到位的 `arm64-v8a` 真机 | **`~679 MB`** | [**下载 Full 全内置版**](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-full-arm64-stable.apk) |
| **`Drawork-0.3.3-lite-x86_64-stable.apk`** | **Lite 轻量模拟器版**（`x86_64`） | PC Android 模拟器 / WSA | **`~71.3 MB`** | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-x86_64-stable.apk) |
| **`Drawork-0.3.3-lite-universal-stable.apk`** | **Lite 通用回退版**（`arm64` + `x86_64`） | 不确定手机架构时通用回退 | **`~157 MB`** | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/Drawork-0.3.3-lite-universal-stable.apk) |

> [!NOTE]
> 安装前可比对 [`SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v0.3.3/SHA256SUMS) 并通过 `apksigner verify --print-certs` 核验证书 SHA-256 指纹为 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`。全部 138 项预编译二进制已建档于 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)。

---

## 可验证实测证据、测试矩阵与内核架构

> 可复现 ADB 命令、CI 日志与 JaCoCo 覆盖率明细见 **[docs/evidence/README.md](docs/evidence/README.md)** · 内核设计深挖见 **[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)**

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

| 校验项 (`Xiaomi M2012K11AC · Android 13 · v0.2.7+`) | 实机直接观测结果 |
| :--- | :--- |
| **冷启动速度 (`am start -W`，`v0.2.7` 签名包)** | **`292 ms`**（`LaunchState: COLD`；`v0.2.6` 为 `265 ms`） |
| **渲染后内存占用 (`dumpsys meminfo`，`v0.2.7`)** | **`94,171 KB`（约 `92.0 MB`）TOTAL PSS**（`88,548 KB` RSS） |
| **单元测试（`:app:testLiteDebugUnitTest`，`v0.3.3`）** | **12 组套件共 `102 / 102` 全绿**（含安全与稳定性专项 `AuditSecurityAndStabilityTest`） |
| **4 路隔离官方多后端实机自检（`Xiaomi M2012K11AC`）** | **`Debian 12.15` + `Node v26.15.0` + `DSH` + `Codex 0.178.0` + `agy 1.6.0` + `Claude 2.1.352`**（版本与校验摘要锁入 `scripts/full-backends-lock.json`，真机实测 DSH 官方账号登录与 `deepseek-flash` 回复） |
| **真机 UI 冒烟（`androidTest`，`v0.2.6`）** | **`DraworkSmokeAndroidTest` `3 / 3` 通过**（`7.247s`） |
| **二进制校验（`verify-binaries`）** | **`138 / 138` 项精确集合核验一致**（见 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)） |

<details>
<summary><strong>点击展开查看对比常见云端 AI 软件及全部 52 项内置本地工具清单</strong></summary>

### 与常见云端 AI 应用对比

| 维度 | Drawork（本地优先） | 常见云端套壳聊天软件 |
| :--- | :--- | :--- |
| **执行内核** | 手机本机原生运行（Kotlin + CPython 3.13 + Node.js 26 + JGit） | 运行在远程服务器或仅聊天 |
| **密钥安全** | 硬件级 `AndroidKeyStore (AES-256-GCM)` 本地加密 | 云端账户或平台托管 |
| **首次权限体验** | 仅请求通知权限；敏感权限用前先弹窗说明理由与后果 | 启动连环索权或不透明索权 |
| **不可逆与防注入** | 付款/删除/外源网页文档污染操控强制硬闸；自由模式自动备份 | 缺少端侧细分硬闸与快照 |
| **修改可逆性** | 每轮修改前置快照，`TurnCheckpointStore` 一键回滚 | 难以追踪与一键回退 |
| **`/multi` 并发** | 单轮并发流式对比 2 家及以上 BYOK 模型 | 单次单模型 |
| **隐私与遥测** | 零后台遥测；诊断导出自动剥离 API Key 与私密路径 | 常含埋点上报 |

### 8 大分组共 52 项本地内置工具（+ 动态 MCP 扩展）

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
- **可信与审计**：[实测证据链](docs/evidence/README.md) · [安全政策与威胁模型](SECURITY.md) · [依赖治理](DEPENDENCIES.md) · [开源致谢](THIRD_PARTY_NOTICES.md)
- **社区与构建**：[支持与常见问题](SUPPORT.md) · [参与贡献](CONTRIBUTING.md) · [行为准则](CODE_OF_CONDUCT.md) · [公开路线图](ROADMAP.md) · [更新日志](CHANGELOG_ZH.md)

<details>
<summary><strong>从源码自行构建与校验命令</strong></summary>

```bash
git clone https://github.com/bilimamaqiu/Drawork.git
cd Drawork
bash scripts/verify-binaries.sh
cd app
./gradlew :app:testDebugUnitTest :app:jacocoUnitTestReport :app:lintDebug :app:assembleDebugAndroidTest --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"
```

</details>
