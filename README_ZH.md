<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner_zh.png" width="880" alt="Drawork v1.1.0 — 3D 小灯灵 Drule Beta、多模型群聊 Beta 与 4 大引擎同屏协作" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/%E6%AD%A3%E5%BC%8F%E7%89%88-v1.2.0-12161C?style=for-the-badge&logo=android&logoColor=white&labelColor=0C0E12" alt="下载 Drawork v1.2.0 正式版 APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/English-334155?style=for-the-badge" alt="Switch to English" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/%E5%8D%95%E6%B5%8B-214%2F214%20%E5%85%A8%E7%BB%BF-12161C?style=flat-square" alt="214/214 单元测试全绿" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/140%20%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6%E5%AE%A1%E8%AE%A1-475569?style=flat-square" alt="140 项二进制审计清单" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/%E5%8D%8F%E8%AE%AE-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0 + NO CLAUDE" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/%E5%AE%89%E5%85%A8%E5%A8%81%E8%83%81%E6%A8%A1%E5%9E%8B-64748b?style=flat-square" alt="安全模型" /></a>
</p>

<h3>真透明 3D 小灯灵 <b>Drule</b>（Beta）· 多模型协同群聊（Beta）· 4 大引擎与实时双窗口额度。</h3>
<p><sub><b>Drawork</b> 推出的源码可见手机原生 AI 工作台（<a href="LICENSE"><code>Apache-2.0</code></a> + <a href="LICENSE-NO-CLAUDE"><code>NO CLAUDE 附加条款 (Apache-2.0-NC-1.0)</code></a> · <a href="NOTICE"><code>NOTICE</code></a> · 自备 API Key 与官方原版客户端 · 唯一官方发布入口 <code>bilimamaqiu/Drawork</code>）。</sub></p>

<p>
  <a href="#下载安装与签名校验v120-正式版"><b>下载 v1.2.0 正式版 APK</b></a> &nbsp;·&nbsp;
  <a href="#v110-宣传片免下载直接播放"><b>免下载直看宣传片</b></a> &nbsp;·&nbsp;
  <a href="#drule-beta-与多模型群聊-beta-实机一览无状态栏"><b>实机界面一览</b></a> &nbsp;·&nbsp;
  <a href="#一部手机四大引擎无缝热切"><b>4 引擎速览</b></a> &nbsp;·&nbsp;
  <a href="#内核架构与实测证据链"><b>架构与实测证据</b></a>
</p>

</div>

---

> [!IMPORTANT]
> **Drawork `v1.2.0` 正式版发布！** 完成全量 **P0 / P1 / P2 安全、隐私与可靠性审计闭环**：**`Drule` 重构接入主 `AgentHarness`** 并在「**手账 → 算力**」内新增独立后端与模型切换器；升级 **`compileSdk = 36`** 接入原生 **Android 16+ 实况通知 / 灵动岛**（`Notification.ProgressStyle`、`android.requestPromotedOngoing`、`shortCriticalText` 与系统推广权限检测）；全面收紧 `SkillSdkEngine` / `ByokStore` / `Drule` / `WebView` 沙箱，并同步替换一加 15（`Android 17`）实拍无状态栏中英文新图。

## `v1.1.0` 宣传片（免下载直接播放）

<div align="center">
  <img src="docs/media/drawork_promo_v110_zh.gif" width="760" alt="Drawork v1.1.0 宣传片：3D 小灯灵 Drule Beta、多模型群聊 Beta、实时额度与无状态栏实机演示" />
  <br />
  <sub>全程裁去手机顶部状态栏 · 一加 15（<code>Android 17</code>）真机实拍合成 · 直接内联循环播放，无需下载</sub>
</div>

---

## `Drule Beta` 与多模型群聊 `Beta` 实机一览（无状态栏）

> **零学习成本、无终端黑框、不虚构自有模型。** 全新 **霜白墨玉 / 黑曜霜玉 Liquid Glass v3** 视觉语言，将端侧原生执行内核（**CPython 3.13 + Node.js 26 + JGit + 52 项本地工具 + 双擎 Phone-use**）与免 Root **Debian 12 ARM64** 容器融为一体。

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v110_drule_zh.png" width="205" alt="Drule Beta 居中悬浮 3D 小灯灵" /><br /><sub><b>Drule <code>Beta</code> 主界面</b><br />居中 3D 小灯灵、自由改名与顶栏渐隐遮罩</sub></td>
    <td align="center" width="25%"><img src="docs/media/v110_stage_zh.png" width="205" alt="全屏 3D 小灯灵舞台正面" /><br /><sub><b>全屏 3D 舞台（正面）</b><br />拖动 360° 旋转、双指缩放与 8 种姿态</sub></td>
    <td align="center" width="25%"><img src="docs/media/v110_group_zh.png" width="205" alt="多模型协同群聊 Beta" /><br /><sub><b>多模型群聊 <code>Beta</code></b><br />统一 <code>#seq</code> 记忆与真实 diff 折叠</sub></td>
    <td align="center" width="25%"><img src="docs/media/v110_compute_zh.png" width="205" alt="算力与实时 5h / 周 / 月额度" /><br /><sub><b>算力与实时额度窗口</b><br />Codex 月额度 · Antigravity 5h/周额度</sub></td>
  </tr>
</table>
</div>

<details>
<summary><strong>展开查看更多实机界面（3D 背面细节、手账工作台、悬浮抽屉 Beta 标签、启动首屏与核心弹窗）</strong></summary>

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v110_stage_back_zh.png" width="200" alt="3D 小灯灵背面细节" /><br /><sub><b>3D 舞台（背面青釉灯芯）</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v110_workbench_zh.png" width="200" alt="Drule 手账工作台" /><br /><sub><b>手账工作台（五栏）</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v110_drawer_zh.png" width="200" alt="悬浮抽屉与 Beta 标签" /><br /><sub><b>悬浮抽屉与 Beta 徽章</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v110_settings_zh.png" width="200" alt="设置页启动首屏切换" /><br /><sub><b>启动首屏与灵动岛设置</b></sub></td>
  </tr>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v110_home_zh.png" width="200" alt="霜白墨玉主对话" /><br /><sub><b>主对话与产物回滚卡片</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_onboarding.png" width="200" alt="连上你的 AI 首次引导" /><br /><sub><b>首次连接 AI 向导</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_home_night.png" width="200" alt="黑曜霜玉夜间首页" /><br /><sub><b>黑曜霜玉夜间模式</b></sub></td>
    <td align="center" width="25%"><img src="docs/media/v3_model_picker.png" width="200" alt="模型与思考强度弹窗" /><br /><sub><b>模型与思考强度弹窗</b></sub></td>
  </tr>
</table>
</div>

</details>

---

## `v1.1.0` 核心亮点

- **真透明 3D 哑光陶瓷小灯灵 `Drule`（Beta）**：
  - 离线内置 Three.js `lantern_bot_3d.html`，通过 **离屏 WebGL → 2D 透明 WebP 帧桥接** 直绘原生 Compose `Image`，彻底解决 WebView/AdrenoVK 透明图层丢帧与白框问题。
  - **居中悬浮无边框顶栏**：左 `Menu`、中 `3D 小灯灵 + Drule [Beta]` 胶囊（支持对话自由改名，如图所示可改为「奶龙」；点击胶囊打开原创「手账 / 守卫 / 算力 / 节律 / 记忆」五栏工作台）、右 `Settings` 直达设置；加深顶部渐隐遮罩杜绝滚动穿模，回复头像升级为瓷白小灯灵 + 轻玻璃气泡。
  - **互动与后台闭环**：支持单指 360° 惯性旋转、重力视线视差、8 种实时姿态（招手/琢磨/写码/看信/查资料/守卫/开心/小憩）与全屏 3D 舞台自定义换装；静默抓取系统通知（无白名单、无刷屏提示）、`drule-view` 自由绘图卡片自动撑高并注入浅/深玻璃样式、Sentinel 敏感动作冻结单次审批（含灵动岛/实况通知直达）、进程内精确 `Handler` + 前台 15 秒补跑 + `oneShot` 准点提醒，彻底消除 `[tool] -> OK:` 原始调试串外泄。
- **多模型协同群聊（Beta）**：
  - 将 **OpenAI Codex、DeepSeek DSH、Antigravity、Drule** 拉入同一群聊，自由增删成员、独立选模与配置权限档位，共享统一 `#seq` 时间线记忆，支持 `@点名`、并行/接力模式、附件上传与逐字真流式。
  - 严格依据真实工作区快照 diff 汇总产出文件（彻底修复误扫正文提及文件名的问题），群聊产出文件卡片默认折叠为单行汇总条；修复加粗内嵌套行内代码的递归解析，杜绝反引号裸露。
- **实时双窗口额度与全应用交互打磨**：
  - 修复 **Antigravity** 登录状态识别，并在「算力」页实时展示 **OpenAI Codex（月额度）** 与 **Antigravity（5 小时 / 周额度）** 的进度条与重置倒计时。
  - 统一 `Thread / GroupChat / Drule` 的 `bottom_anchor` 尾锚点与键盘弹起自动贴底、发送强制贴底、上滑看历史不强拉（右下角纯 SVG `↓ 回到底部` 胶囊）；内联 `WebView` 透传纵向滑动手势彻底解决无法下滑问题，并全站统一使用 SVG `Lu` 图标与根栈 `BackHandler` 正确回退。
- **全后端真流式、本地执行内核与 Fail-Closed 安全底座**：
  - **全后端真流式逐字输出**（`dsh --profile sdk` `agent/assistant-stream` 补丁、Codex / Antigravity 热池、OpenAI Chat/Responses & Anthropic Messages SSE）、**默认思考强度** 与 **上下文窗口大小** 直调（上限放宽至 `1.5M` 字符）。
  - 内置 **CPython 3.13.9 (JNI)**、**Node.js 26.10 (Javet V8)**、**Eclipse JGit**、**Sherpa-ONNX 离线语音**、**52 项本地工具 + 动态 MCP**、`/multi` 并发、`@子智能体` 与 `TurnCheckpointStore` 一键回滚。
  - 零遥测、不虚构自有模型；密钥经 `ByokVaultCrypto`（**AndroidKeyStore AES-256-GCM `v1:`**，`0600` 文件）加密保护，并通过 **`214 / 214`** 单元测试、**0 错误** Android Lint 与 **`140`** 项二进制精确审计。

---

## 一部手机，四大引擎无缝热切

在任意对话内随时切换客户端引擎，保留各自隔离状态、真实官方品牌图标与跨后端上下文桥接：

| 引擎 | 官方运行时 / 锁定包（`full-backends-lock.json`） | 隔离目录 | 登录与验真方式 | 最适合场景 |
| :--- | :--- | :--- | :--- | :--- |
| **API Key（自备密钥）** | 原生 Kotlin + CPython 3.13 + Node 26 + JGit + 52 工具 | Android 应用沙箱 | 配置自己的 API Key（`DeepSeek / OpenAI / Gemini / Ollama / LM Studio`） | 全套本地工具、Excel/PDF 生成、`/multi` 并发、`@子代理`、控机与回滚 |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64`（官方 `aarch64` 原版） | `/var/drawork/backends/codex/home` | 官方浏览器 OAuth 或联网验真 `OPENAI_API_KEY` | 官方 OpenAI 代码 Agent、月额度实时可视与账号解锁模型 |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4`（常驻 `dsh --profile sdk` + 真流式补丁） | `/var/drawork/backends/dsh/home` | 小窗官方账号登录（`deepseek-account`）或联网验真 `DEEPSEEK_API_KEY` | 秒级热响应 DeepSeek Harness CLI 与逐字流式输出 |
| **Antigravity** | `agy@1.6.0`（`linux_arm64`） | `/var/drawork/backends/agy/home` | 官方浏览器 OAuth + PKCE 授权码或联网验真 `GEMINI_API_KEY` | 手机直跑官方 Antigravity CLI，实时 5h / 周额度窗口与变体折叠 |

> [!NOTE]
> **许可协议说明（`Apache-2.0-NC-1.0`）**：本项目基于标准 [Apache-2.0](LICENSE) 并附加 [LICENSE-NO-CLAUDE](LICENSE-NO-CLAUDE) 与 [NOTICE](NOTICE) 声明发布（源码可见 / Source-Available）。已移除 Anthropic / Claude 官方后端、模型预设与品牌资源，并明确禁止将本软件用于 Anthropic / Claude 服务；代码内仅保留通用 `anthropic-messages` HTTP/SSE 协议解析器用于用户自配兼容第三方端点。

---

## 核心能力动态演示

> **机型兼容分级说明**：**已验证** `Xiaomi M2012K11AC`（Android 13, `arm64-v8a`）与 `一加 15`（Android 17, `v1.1.0` 全链路实机验证）、**CI 编译已验证** `x86_64` 模拟器、**理论基础支持** `Android 8.0–15 (API 26+, targetSdk 35)`。详表见 [设备兼容矩阵](docs/device-matrix/README.md) 与 [已知限制](docs/known-limitations/README.md)。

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

---

## 下载安装与签名校验（`v1.2.0` 正式版）

> [!IMPORTANT]
> **按需选择 `Lite 轻量版` 或 `Full 全内置离线版`**：
> - **日常轻装首选 — `Lite`**：内置 **CPython 3.13 + Node 26 + JGit + Sherpa 离线语音 + 双擎 Phone-use + PRoot 引擎 + 离线 Three.js 3D 小灯灵**；支持 `自动 / 镜像 / 官方源` 一键切换，按需带进度条安装 Debian 与三家官方 CLI 后端。
> - **一装全配真离线版 — `Full`（`arm64-v8a`）**：直接离线内置 **Debian 12 ARM64 + Node.js `v26.15.0` + 官方 DSH + Codex（含 GPT-6 `codex-code-mode-host` 与 `rg`）+ Antigravity**，首次打开全自动离线解压初始化，免折腾。

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)（保留最近 3 个正式签名版本：`v1.2.0`、`v1.1.0`、`v1.0.6`；应用内 **设置 → 检查更新** 自动识别当前 `Lite` / `Full` 版本匹配更新；老用户直接覆盖安装即可保留登录态与记忆）：

| 安装包 | 版本定位与内置栈 | 适用设备 | 一键直链 |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.2.0-lite-arm64-stable.apk`** | **Lite 轻量版** — Python/Node/JGit/PRoot（按需装后端） | 主流 64 位 Android 8.0–17 手机 | [**推荐下载 Lite 版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-arm64-stable.apk) |
| **`Drawork-1.2.0-full-arm64-stable.apk`** | **Full 全内置离线版** — Lite + **Debian 12 + Node 26 + DSH + Codex (`code-mode-host`) + Antigravity** | 希望 100% 离线一步到位的 `arm64-v8a` 真机 | [**下载 Full 全内置版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-full-arm64-stable.apk) |
| **`Drawork-1.2.0-lite-x86_64-stable.apk`** | **Lite 轻量模拟器版**（`x86_64`） | PC Android 模拟器 / WSA | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-x86_64-stable.apk) |
| **`Drawork-1.2.0-lite-universal-stable.apk`** | **Lite 通用回退版**（`arm64` + `x86_64`） | 不确定架构时通用回退 | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/Drawork-1.2.0-lite-universal-stable.apk) |

> [!NOTE]
> 安装前可核对 [`v1.2.0 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.2.0/SHA256SUMS) 并通过 `apksigner verify --print-certs` 校验签名证书 SHA-256 为 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`。全部 **140** 项预编译二进制已建档于 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)。

---

## 内核架构与实测证据链

> 可复现 ADB 命令、CI 日志与 JaCoCo 覆盖率明细见 **[docs/evidence/README.md](docs/evidence/README.md)** · 内核设计深挖见 **[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose 原生交互层（霜白墨玉 / 黑曜霜玉 Liquid Glass v3）\nDrule Beta（真透明 3D 小灯灵 + 手账工作台） · 多模型群聊 Beta（#seq 统一记忆） · 四分组设置"]
    KERNEL["Dra Kernel 编排内核\nAgentLoop · GroupChatEngine · DruleEngine · DruleProactiveScheduler · ContextCompactor (1.5M) · TurnCheckpointStore"]
    GATE["Fail-Closed 安全网关与硬件密钥库\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · Sentinel 审批闭环 · 外源污点 · 不可逆硬闸 · 5h/周/月额度探测"]
    RT["全量内嵌 64 位原生执行引擎\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · 离线 Three.js · 双擎 Phone-use"]
    PROOT["免 Root Debian 12 ARM64 PRoot 容器（不挂载宿主 /Download）\nNode v26.15.0 + 独立隔离槽：/var/drawork/backends/{codex, dsh, agy} + live session.stream"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|全协议 SSE 直连自有 API| LLM(("DeepSeek / OpenAI / Gemini\nOllama / LM Studio / 自定义"))
    PROOT -->|常驻热池与真流式转发| CLI(("官方 Codex / DSH\nAntigravity 账号"))
```

| 校验项（`一加 15 · Android 17` & `Xiaomi M2012K11AC · Android 13`） | 实机与构建直接观测结果 |
| :--- | :--- |
| **单元测试（`:app:testLiteDebugUnitTest`）** | **28 组套件共 `214 / 214` 全绿**（新增 `V120AuditRegressionTest`：覆盖 Drule Sentinel 防伪造与隐私过滤、`AgentHarness`/网关 SSE 流式与截断工具全拒绝、`SandboxPolicy` 路径规范化、`MemoryStore` 标题/标签密钥脱敏、视频拆解英文汉化、XLSX 自闭合单元格及 `SkillSdkEngine` fail-closed） |
| **Android Lint（`:app:lintLiteDebug`）** | **`0` 错误**（`abortOnError = true`） |
| **二进制精确审计与一致性门禁** | **`140 / 140` 项精确集合核验一致**（[BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)）+ `check-docs-consistency` 通过 |
| **真机 `v1.1.0` 全链路实拍（一加 15）** | **已实机验证**：3D 小灯灵真透明 24 FPS 渲染与 360° 旋转、17:20 单次提醒准点触发、静默收件箱、实时 `Codex 月额度 99%` / `Antigravity 5h 99% · 周 92%`、`群聊 Beta` / `Drule Beta` 标签与全局键盘自动贴底 |
| **真机核心 UI 冒烟（`DraworkSmokeAndroidTest`）** | **`5` 项 androidTest 覆盖**（瞬时冷启与双语设置热切、硬件 KeyStore、不可逆权限硬闸） |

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
