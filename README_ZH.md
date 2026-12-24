<div align="center">

<a href="https://github.com/bilimamaqiu/Drawork/releases/latest">
  <img src="docs/media/hero_banner_zh.png" width="880" alt="Drawork — 手机原生 AI 执行内核 + 3 路隔离官方 CLI 后端" />
</a>

<br /><br />

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/releases/latest"><img src="https://img.shields.io/badge/%E6%AD%A3%E5%BC%8F%E7%89%88-v1.0.2-059669?style=for-the-badge&logo=android&logoColor=white&labelColor=064e3b" alt="下载 Drawork v1.0.2 正式版 APK" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/stargazers"><img src="https://img.shields.io/github/stars/bilimamaqiu/Drawork?style=for-the-badge&logo=github&label=Star&color=f59e0b&labelColor=1e293b" alt="Star on GitHub" /></a>
  <a href="README.md"><img src="https://img.shields.io/badge/English-0284c7?style=for-the-badge" alt="Switch to English" /></a>
</p>

<p>
  <a href="https://github.com/bilimamaqiu/Drawork/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/bilimamaqiu/Drawork/ci.yml?branch=main&style=flat-square&label=CI&labelColor=1e293b&logo=githubactions&logoColor=white" alt="Android CI" /></a>
  <a href="https://github.com/bilimamaqiu/Drawork/releases"><img src="https://img.shields.io/github/downloads/bilimamaqiu/Drawork/total?style=flat-square&label=Downloads&color=f97316&labelColor=1e293b" alt="总下载量" /></a>
  <a href="docs/evidence/README.md"><img src="https://img.shields.io/badge/%E5%8D%95%E6%B5%8B-160%2F160%20%E5%85%A8%E7%BB%BF-10b981?style=flat-square" alt="160/160 单元测试全绿" /></a>
  <a href="BINARY_PROVENANCE.md"><img src="https://img.shields.io/badge/140%20%E9%A1%B9%E4%BA%8C%E8%BF%9B%E5%88%B6%E5%AE%A1%E8%AE%A1-8b5cf6?style=flat-square" alt="140 项二进制审计清单" /></a>
  <a href="LICENSE-NO-CLAUDE"><img src="https://img.shields.io/badge/%E5%8D%8F%E8%AE%AE-Apache--2.0--NC-0ea5e9?style=flat-square" alt="Apache-2.0 + NO CLAUDE" /></a>
  <a href="SECURITY.md"><img src="https://img.shields.io/badge/%E5%AE%89%E5%85%A8%E5%A8%81%E8%83%81%E6%A8%A1%E5%9E%8B-64748b?style=flat-square" alt="安全模型" /></a>
</p>

<h3>把完整端侧 AI 执行内核 + 3 路隔离官方 CLI 后端，装进一部免 Root 安卓手机。</h3>
<p><sub><b>Drawork</b> 推出的源码可见手机原生 AI 工作台（<a href="LICENSE"><code>Apache-2.0</code></a> + <a href="LICENSE-NO-CLAUDE"><code>NO CLAUDE 附加条款 (Apache-2.0-NC-1.0)</code></a> · <a href="NOTICE"><code>NOTICE</code></a> · 纯净 BYOK 与官方原版客户端 · 唯一官方发布入口 <code>bilimamaqiu/Drawork</code>）。</sub></p>

<p>
  <a href="#下载安装与签名校验v102-正式版"><b>下载 v1.0.2 正式版 APK</b></a> &nbsp;·&nbsp;
  <a href="#一部手机四大引擎无缝热切"><b>4 引擎速览</b></a> &nbsp;·&nbsp;
  <a href="#真机实录动态演示"><b>真机实录</b></a> &nbsp;·&nbsp;
  <a href="#内核架构与实测证据链"><b>架构与实测证据</b></a>
</p>

</div>

---

> [!IMPORTANT]
> **Drawork `v1.0.2` 正式版已发布！** 集原生端侧执行内核（**CPython 3.13 + Node.js 26 + JGit + 52 项本地工具 + 双擎 Phone-use + 智能轮次熔断**）与 **3 路常驻热进程池官方 CLI 后端**（`OpenAI Codex app-server` + GPT-6 `codex-code-mode-host`、`DeepSeek DSH --profile sdk` 提速约 8.5 倍、`Google Antigravity agy stream-json` + 三端按账号实时模型）于一体，新增启动自动后台预热与渐变边框预热状态卡，同步提供 **`Lite` 轻量版**与 **`Full` 全离线内置版**签名包。

## `v1.0.2` 正式版实机界面一览

> **不是云端聊天套壳，也没有劝退人的终端黑框。** Drawork 将端侧原生执行内核（**CPython 3.13 + Node.js 26 + JGit + 52 项本地工具 + 双擎 Phone-use**）与免 Root **Debian 12 ARM64** 用户态容器融为一体，在一个原生 Jetpack Compose 界面里零卡顿切换 **Drawork、OpenAI Codex、DeepSeek DSH (`dsh --profile sdk`)、Google Antigravity (`agy`)** 四大引擎。

<div align="center">
<table>
  <tr>
    <td align="center" width="25%"><img src="docs/media/v034_profile_backends.png" width="205" alt="全新个人中心与 4 大引擎图标" /><br /><sub><b>全新个人中心 · 4 引擎直显</b><br />Drawork / Codex / DSH / agy</sub></td>
    <td align="center" width="25%"><img src="docs/media/v034_backend_picker.png" width="205" alt="会话内 4 引擎热切与账号模型同步" /><br /><sub><b>会话内 4 引擎零卡顿热切</b><br />自动同步账号真实模型与思考深度</sub></td>
    <td align="center" width="25%"><img src="docs/media/v034_settings.png" width="205" alt="MaterialTheme 控件与安全开关" /><br /><sub><b>MaterialTheme 与细粒度开关</b><br />局域网 HTTP、下载镜像与协议</sub></td>
    <td align="center" width="25%"><img src="docs/media/v034_dark_profile.png" width="205" alt="OLED 夜间主题个人中心" /><br /><sub><b>OLED 夜间主题实机</b><br />全链路日夜对比度与 4 引擎卡片</sub></td>
  </tr>
</table>
</div>

---

## 双核亮点

- **全栈端侧本地执行内核**：内置 **CPython 3.13.9 (JNI)**、**Node.js 26.10 (Javet V8)**、**Eclipse JGit**、**Sherpa-ONNX 离线语音识别/朗读**、**52 项本地工具 + 动态 MCP**、`/multi` 多模型并发同屏、`@子智能体`、三层隔离脱敏 `MemoryStore`、`SessionStore` 索引自愈、透明 `UsageFact`（区分真实上报/估算/未知）与 `TurnCheckpointStore` 一键回滚。
- **免 Root · 免 Termux · 无终端黑框的 3 路隔离官方 CLI 后端**：内置免 Root **Debian 12 ARM64 PRoot**，按 `/var/drawork/backends/{codex,dsh,agy}` 独立隔离运行原版 **Codex CLI（`0.178.0`）· DeepSeek DSH（`@deepseek-ai/dsh@0.3.0-rc.4` 真实 `dsh --profile headless --json`）· Antigravity `agy`（`1.6.0`）**；原子切换安装、不挂载宿主 `/Download`、`/workspace` 路径映射、聊天内三步可视化授权卡，安装与 API Key 严格联网/自检验真。
- **`Lite 轻量版` vs `Full 全内置离线版` + 国内/海外源一键切换**：日常选 **`Lite`**，按需带进度条与 `自动源 / 国内源 / 海外源` 安装后端；想一步到位直接装 **`Full` 全内置版**（`arm64-v8a`），离线打包 Debian 12 + Node 26.15 + 三家官方 CLI 后端，首启自动完成初始化。
- **双擎 Phone-use 与可选公开下载镜像**：零系统权限开箱直用 **42 项 Android Intent / DeepLink 快捷动作 + 隐形小窗浏览器（白名单防混内容）**，配对本机无线调试 / Shizuku 后升级后台虚拟屏；按需开启公开目录镜像将非敏感产出导出至 **`/sdcard/Download/Drawork/<workspace>/`**（自动扫描并拦截含 API Key/私钥文件）。
- **Fail-Closed 安全底座、硬件密钥库与自动化质量门禁**：零后台遥测；BYOK 与全部官方后端凭据由 `ByokVaultCrypto`（**AndroidKeyStore AES-256-GCM `v1:`**，fail-closed 内存兜底，`0600` 状态文件）保护；通过 **`159 / 159`** 单元测试、JaCoCo 强制覆盖门槛（`harness >= 60%`、`data/local >= 65%`）、**0 错误** Android Lint（`abortOnError = true`）与 **`140`** 项二进制精确审计。

---

## 一部手机，四大引擎无缝热切

在任意对话内随时切换客户端引擎，保留各自隔离状态、真实官方品牌图标与跨后端上下文桥接：

| 引擎 | 官方运行时 / 锁定包（`full-backends-lock.json`） | 隔离目录 | 登录与验真方式 | 最适合场景 |
| :--- | :--- | :--- | :--- | :--- |
| **Drawork 原生核** | 原生 Kotlin + CPython 3.13 + Node 26 + JGit + 52 工具 | Android 应用沙箱 | 纯净 BYOK（`DeepSeek / OpenAI / Gemini / Ollama` + 通用 Messages API） | 全套本地工具、Excel/PDF 生成、`/multi` 并发、`@子代理`、控机与回滚 |
| **OpenAI Codex** | `@openai/codex@0.178.0-linux-arm64`（官方 `aarch64` 原版） | `/var/drawork/backends/codex/home` | 官方浏览器 OAuth（`127.0.0.1:1455`）或联网验真 `OPENAI_API_KEY` | 官方 OpenAI 代码 Agent 与账号真实解锁模型 |
| **DeepSeek DSH** | `@deepseek-ai/dsh@0.3.0-rc.4`（真实 `dsh --profile headless --json`） | `/var/drawork/backends/dsh/home` | 小窗 Popup 官方账号登录（`deepseek-account`）或联网验真 `DEEPSEEK_API_KEY` | DeepSeek 官方 Harness CLI 与账号模型（`deepseek-flash` / `deepseek-v4-pro`） |
| **Antigravity (`agy`)** | `agy@1.6.0`（`linux_arm64`） | `/var/drawork/backends/agy/home` | 官方浏览器 OAuth + PKCE 授权码或联网验真 `GEMINI_API_KEY` | 手机直跑官方 Google Antigravity CLI 工作流 |

> [!NOTE]
> **许可协议说明（`Apache-2.0-NC-1.0`）**：本项目基于 [Apache-2.0 + 第 10 条 NO CLAUDE 排除条款](LICENSE) 发布（源码可见 / Source-Available）。已全面移除 Anthropic / Claude 模型预设、后端与品牌资源，并明确禁止将本软件用于 Anthropic / Claude 相关 API、SDK 或工作流。

---

## 真机实录动态演示

> **机型兼容分级说明**：**已验证** `Xiaomi M2012K11AC`（Android 13, `arm64-v8a`）、**部分验证** `一加 15`（Android 17）、**CI 编译已验证** `x86_64` 模拟器、**理论基础支持** `Android 8.0–15 (API 26+, targetSdk 35)`。详表见 [设备兼容矩阵](docs/device-matrix/README.md) 与 [已知限制](docs/known-limitations/README.md)。

<div align="center">
<table>
  <tr>
    <th width="25%">1. DSH 官方 CLI 实机工具调用（<code>v0.3.4</code>）</th>
    <th width="25%">2. 代码 Diff 审阅与一键回滚</th>
    <th width="25%">3. Node + Python 双子代理并行</th>
    <th width="25%">4. 不可逆高危操作强制硬闸</th>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/v034_chat_dsh.png" width="190" alt="DeepSeek DSH 官方 CLI 真机实测" /></td>
    <td align="center"><img src="docs/media/demo_python_rollback.gif" width="190" alt="Unified Diff 与一键回滚演示" /></td>
    <td align="center"><img src="docs/media/demo_subagents.gif" width="190" alt="并行子智能体演示" /></td>
    <td align="center"><img src="docs/media/demo_safety_gate.gif" width="190" alt="不可逆动作硬闸拦截演示" /></td>
  </tr>
  <tr>
    <td>原版 <b>DeepSeek DSH CLI</b> 在 PRoot 内执行真实 <code>/workspace</code> 巡检、原生表格渲染并回采真实 Token 消耗。</td>
    <td>端侧 <b>CPython 3.13</b> 生成带公式 <code>.xlsx</code> 报表，展开 <code>Unified Diff</code> 并经 <code>TurnCheckpointStore</code> 一键恢复。</td>
    <td>单轮并发派发 <b>Node.js 26</b>（<code>BigInt</code>）与 <b>CPython 3.13</b> 子代理约 2 秒完成核验。</td>
    <td>遇 <code>delete_file</code>、付款、外发或卸载自动隐藏“本轮全放行”，锁定为单次人工审批。</td>
  </tr>
</table>
</div>

<details>
<summary><strong>展开查看更多真机界面（52 工具能力中心、Phone-use v2 权限页、夜间主题、外源污点拦截与 60 秒内核宣传片）</strong></summary>

> **[▶ 播放 60 秒端侧内核横屏宣传片（`docs/media/drawork_showcase_landscape.mp4`，5.88 MB，`v0.2.6` 实录）](docs/media/drawork_showcase_landscape.mp4)** —— 演示 `CPython 3.13` 生成 Excel、`JGit` Diff 回滚、`/multi` 并发子代理、手机代理自动探测与 `SHA256SUMS` 更新校验。

<div align="center">
<table>
  <tr>
    <td align="center"><img src="docs/media/v034_capabilities.png" width="185" alt="能力中心与 52 本地工具" /><br /><sub><b>52 工具 · 9 MCP · 32 插件</b></sub></td>
    <td align="center"><img src="docs/media/v033_phone_use.png" width="185" alt="Phone-use v2 与权限档位" /><br /><sub><b>Phone-use v2 与分级权限</b></sub></td>
    <td align="center"><img src="docs/media/ui_dark.png" width="185" alt="OLED 夜间主题" /><br /><sub><b>OLED 夜间主题与并发调度</b></sub></td>
    <td align="center"><img src="docs/media/ui_usage.png" width="185" alt="TTFT 与生成速度统计" /><br /><sub><b>TTFT 435–532ms · 346 tok/s</b></sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/media/ui_subagent_drawer.png" width="185" alt="Node.js 子代理详情抽屉" /><br /><sub><b>子代理 <code>run_js</code> 独立详情</b></sub></td>
    <td align="center"><img src="docs/media/ui_diag_bench.png" width="185" alt="真机环境自检面板" /><br /><sub><b>CPython 3.13 + Node 26 自检</b></sub></td>
    <td align="center"><img src="docs/media/ui_taint_gate.png" width="185" alt="外源污染防注入网关" /><br /><sub><b>外源不可信输入污点拦截</b></sub></td>
    <td align="center"><img src="docs/media/ui_melotts.png" width="185" alt="按需下载离线语音引擎" /><br /><sub><b>71 MB MeloTTS 按需离线朗读</b></sub></td>
  </tr>
</table>
</div>

</details>

---

## 下载安装与签名校验（`v1.0.2` 正式版）

> [!IMPORTANT]
> **按需选择 `Lite 轻量版` 或 `Full 全内置离线版`**：
> - **日常轻装首选 — `Lite`**：内置 **CPython 3.13 + Node 26 + JGit + Sherpa 离线语音 + 双擎 Phone-use + PRoot 引擎**；支持 `自动源 / 国内源 / 海外源` 一键切换，按需带进度条安装 Debian 与三家官方 CLI 后端。
> - **一装全配真离线版 — `Full`（`arm64-v8a`）**：直接离线内置 **Debian 12 ARM64 + Node.js `v26.15.0` + 官方 DSH + Codex（含 GPT-6 `codex-code-mode-host` 与 `rg`）+ `agy`**，首次打开全自动离线解压初始化，免折腾。

唯一官方发布入口：[GitHub Releases](https://github.com/bilimamaqiu/Drawork/releases/latest)（保留最近 3 个正式签名版本：`v1.0.2`、`v1.0.1`、`v1.0.0`；应用内 **个人 → 检查更新** 自动识别当前 `Lite` / `Full` 版本匹配更新）：

| 安装包 | 版本定位与内置栈 | 适用设备 | 一键直链 |
| :--- | :--- | :--- | :--- |
| **`Drawork-1.0.2-lite-arm64-stable.apk`** | **Lite 轻量版** — Python/Node/JGit/PRoot（按需装后端） | 主流 64 位 Android 8.0–15 手机 | [**推荐下载 Lite 版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-lite-arm64-stable.apk) |
| **`Drawork-1.0.2-full-arm64-stable.apk`** | **Full 全内置离线版** — Lite + **Debian 12 + Node 26 + DSH + Codex (`code-mode-host`) + `agy`** | 希望 100% 离线一步到位的 `arm64-v8a` 真机 | [**下载 Full 全内置版**](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-full-arm64-stable.apk) |
| **`Drawork-1.0.2-lite-x86_64-stable.apk`** | **Lite 轻量模拟器版**（`x86_64`） | PC Android 模拟器 / WSA | [下载 x86_64](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-lite-x86_64-stable.apk) |
| **`Drawork-1.0.2-lite-universal-stable.apk`** | **Lite 通用回退版**（`arm64` + `x86_64`） | 不确定架构时通用回退 | [下载通用包](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/Drawork-1.0.2-lite-universal-stable.apk) |

> [!NOTE]
> 安装前可核对 [`v1.0.2 SHA256SUMS`](https://github.com/bilimamaqiu/Drawork/releases/download/v1.0.2/SHA256SUMS) 并通过 `apksigner verify --print-certs` 校验签名证书 SHA-256 为 `83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`。全部 **140** 项预编译二进制已建档于 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)。

---

## 内核架构与实测证据链

> 可复现 ADB 命令、CI 日志与 JaCoCo 覆盖率明细见 **[docs/evidence/README.md](docs/evidence/README.md)** · 内核设计深挖见 **[docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md)**

```mermaid
flowchart TB
    UI["Jetpack Compose 原生交互层（MaterialTheme 桥接 · 零终端黑框）\n4 引擎热切 · 聊天内三步授权卡 · 悬浮小窗 (白名单+Popup) · Diff 一键回滚 · 自有单色通知图标"]
    KERNEL["Dra Kernel 编排内核\nAgentLoop · /multi 并发 · @子智能体 · SessionStore 索引自愈 · 三层记忆脱敏 · UsageFact · TurnCheckpointStore"]
    GATE["Fail-Closed 安全网关与硬件密钥库\nByokVaultCrypto (AndroidKeyStore AES-256-GCM v1:) · 0600 状态清扫 · AccessTier · 外源污点 · 不可逆硬闸"]
    RT["全量内嵌 64 位原生执行引擎\nCPython 3.13.9 (JNI) · Node.js 26.10 (Javet) · Eclipse JGit · Sherpa-ONNX · 双擎 Phone-use (42 Intent + 虚拟屏)"]
    PROOT["免 Root Debian 12 ARM64 PRoot 容器（不挂载宿主 /Download）\nNode v26.15.0 + 独立隔离槽：/var/drawork/backends/{codex, dsh, agy} + /workspace 映射"]
    UI <--> KERNEL
    KERNEL <--> GATE
    GATE <--> RT
    GATE <--> PROOT
    RT -->|手机端直连个人 API| LLM(("DeepSeek / OpenAI / Gemini\nOllama / 通用 Messages API"))
    PROOT -->|原版官方客户端认证与流式调用| CLI(("官方 Codex / DSH\nagy 账号"))
```

| 校验项 (`Xiaomi M2012K11AC · Android 13`) | 实机与 CI 直接观测结果 |
| :--- | :--- |
| **单元测试（`:app:testLiteDebugUnitTest`，`v1.0.2`）** | **22 组套件共 `160 / 160` 全绿**（中/英双语 Locale，含 Codex `code-mode-host`、DSH `sdk` 沙箱、`agy` `"event":"user"` 热复用、三端按账号动态模型与智能熔断回归） |
| **JaCoCo 强制门槛与零错误 Lint（`v1.0.2`）** | **`com/dra/app/harness >= 60%`**、**`com/dra/app/data/local >= 65%`**（PR/手动门禁）、**`:app:lintLiteDebug` `0` 错误**（`abortOnError = true`） |
| **二进制精确审计与一致性门禁（`v1.0.2`）** | **`140 / 140` 项精确集合核验一致**（[BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)）+ `check-docs-consistency` 通过 |
| **3 路官方常驻热进程池（`v1.0.2` 真机实测）** | **启动自动预热 + 预热状态卡片；`codex app-server`（含 GPT-6 `codex-code-mode-host` 与 `rg`）、`dsh --profile sdk`（PRoot `sandbox-policy` + `600ms` 提速 + `1.05s` 热响应）、`agy`（`"event":"user"` + 原样 TSV 模型）** |
| **真机核心 UI 冒烟（`DraworkSmokeAndroidTest`）** | **`3 / 3` 核心冒烟通过**（冷启与双语设置热切、硬件 KeyStore、不可逆权限硬闸；基准测试拆至按需 `DraworkBenchmarkAndroidTest`） |
| **正式签名包冷启动与内存基线 (`am start -W` / `meminfo`)** | **`292 ms` 冷启动** · **`94,171 KB`（约 `92.0 MB`）TOTAL PSS**（`v0.2.7` 签名包实测基线） |

<details>
<summary><strong>点击展开：对比云端聊天套壳 / Termux 手搓方案 · 查看全部 52 项本地内置工具清单</strong></summary>

### Drawork vs 云端套壳聊天软件 vs Termux 手搓命令行

| 维度 | Drawork（`v1.0.0`） | 常见云端套壳聊天软件 | Termux 手搓 Linux + CLI |
| :--- | :--- | :--- | :--- |
| **端侧内核 + 3 路官方 CLI 后端** | CPython 3.13 + Node 26 + JGit + **隔离 Codex / DSH / `agy`** | 仅远程对话或云端沙箱 | 需手动折腾 PRoot/Node/依赖，无统一原生内核 |
| **交互体验** | 原生 Compose 对话、4 引擎热切、聊天内可视化授权卡、Diff 与语音 | 仅聊天界面 | 纯终端黑框输入，手动复制 OAuth 链接 |
| **凭据与隐私安全** | 硬件级 `AndroidKeyStore (AES-256-GCM v1:)` + `0600` 状态自动清扫 | 平台账号云端托管 | 明文配置文件落在 `$HOME` |
| **防误删与防注入** | 轮前 `TurnCheckpointStore` 一键回滚、外源污点隔离与高危硬闸 | 缺少端侧硬闸与回滚 | 无内置回滚与提示词注入拦截 |
| **安装门槛** | `Lite`（双源按需装）与 `Full`（全离线内置） | 依赖厂商云服务 | 多步命令行 `pkg` / `npm` 易撞墙失败 |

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
./gradlew :app:testLiteDebugUnitTest :app:jacocoVerifyThresholds :app:lintLiteDebug :app:assembleLiteDebug --console=plain "-Dorg.gradle.jvmargs=-Xmx3072m"

# 可选：离线拉取锁定的 Debian 12 + 3 家官方 CLI 后端并构建 Full 全内置版 (arm64-v8a)
cd ..
bash scripts/stage-full-backends.sh
cd app
./gradlew :app:assembleFullRelease --console=plain "-Dorg.gradle.jvmargs=-Xmx4096m"
```

</details>
