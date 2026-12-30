# Drawork 架构与内核说明（`v1.2.0`）

Drawork 是面向 64 位 Android 设备（`arm64-v8a` / `x86_64`，`minSdk = 26`，`targetSdk = 35`，`compileSdk = 36`）的本地 AI 执行内核与多后端协作工作台，基于 `Apache-2.0` 并附加 `LICENSE-NO-CLAUDE` 与 `NOTICE`（`Apache-2.0-NC-1.0`）发布。

> **English Documentation**: See [ARCHITECTURE.md](ARCHITECTURE.md).

---

## 1. 系统总览

```mermaid
flowchart TB
    UI["Jetpack Compose 界面\n单聊 · 群聊 (Beta) · Drule (Beta) · 设置 · FloatingMiniBrowser"]
    KERNEL["Dra Kernel (com.dra.app.harness)\nAgentLoop · GroupChatEngine · DruleEngine · DruleProactiveScheduler · ContextCompactor · TurnCheckpointStore"]
    SEC["Fail-Closed 安全与密钥库\nByokVaultCrypto (AES-256-GCM) · AccessTier 硬闸 · 污点标记 · Sentinel"]
    RT["内嵌 64 位原生运行时\nCPython 3.13.9 (JNI) · Node.js 26.10.0 (Javet) · Eclipse JGit · Sherpa-ONNX · DocParser · 双擎 Phone-use"]
    MCP["DraworkKernelMcpServer\n127.0.0.1 Streamable HTTP · 128 位令牌 · NO_PROXY"]
    GH["GitHubConnectorEngine\n公开免配置 + 加密 PAT · .atom 回退"]
    PROOT["免 Root Debian 12 ARM64 PRoot\n独立隔离槽：/var/drawork/backends/{codex, dsh, agy}"]
    UI <--> KERNEL
    KERNEL <--> SEC
    SEC <--> RT
    SEC <--> GH
    SEC <--> MCP
    MCP <--> PROOT
    RT -->|直连 SSE| API(("BYOK / Ollama\nLM Studio"))
    PROOT -->|常驻 stdio / stream-json| CLI(("Codex / DSH\nAntigravity"))
```

---

## 2. 核心子系统

### 2.1 编排内核（`AgentLoop.kt`）
- 按工作区粒度加锁，结合 BM25 + `[[双链]]` `MemoryStore`（写入前对 `title` / `content` / `tags` 统一做密钥脱敏）与 `ContextCompactor`（最高 `1.5M` 字符上下文，强制对齐 `"user"` 轮次边界保证工具调用成对）。
- 直连 OpenAI Chat Completions、OpenAI Responses 与通用 `anthropic-messages` SSE 端点（后者仅用于用户自配兼容第三方端点；官方 Anthropic/Claude 预设与品牌资源已移除）。
- 支持断连退避重试、运行期插话纠偏（`lateSteers`）、单轮并发工具池（`<= 4`）以及 `TurnCheckpointStore` 快照与一键回滚。

### 2.2 嵌入式原生运行时（`EngineRuntimes.kt`、`EnginePy.kt`、`DocParserEngine.kt`）
- **CPython 3.13.9**（`libdraworkpy.so` + `libpython3.13.so`）：单线程 `pyPool` 满足 GIL 亲和性，解压 `stdlib.zip` 时校验路径穿越，支持在 `pylibs/` 安装纯 Python wheel。
- **Node.js 26.10.0**（Javet `NodeRuntime`）：独立 4 MB 栈线程配合 `await()` 事件循环，超时自动重建 Isolate，内置 SHA-512 校验的 `npm` 安装器。
- **Eclipse JGit**、`aarch64 toybox 0.8.6`、**Sherpa-ONNX** 离线语音、`MediaMetadataRetriever` 关键帧抽取以及纯 Kotlin `.xlsx` / `.docx` / `.pdf` 解析与导出（支持自闭合 `<c .../>` XLSX 单元格）。

### 2.3 安全门禁与原生实况通知
- **三档权限（`AccessTier.kt`）**：`READ_ONLY`、`WORKSPACE_WRITE`（默认，改写前确认）、`FULL_ACCESS`（前后台生命周期倒计时确认）；未知工具类别默认 fail-closed 拒绝。
- **不可逆硬闸（`RiskClass.IRREVERSIBLE`）**：覆盖 `delete_file`、`remove_tool`、`memory_delete`、`job_kill`、危险 Shell/Python/JS 命令、付款、外发与卸载，强制隐藏全放行、仅允许单次授权。
- **外源污点标记**：网页抓取、字幕、外部 MCP 与 `/sdcard` 文档进入上下文后触发污点降级，高风险操作必须人工逐次放行。
- **密钥库与原子落盘**：`ByokVaultCrypto`（`AndroidKeyStore AES-256-GCM v1:`）加密保存 BYOK Key、官方后端密钥、MCP 凭据与可选 GitHub PAT；状态文件使用 `0600` 原子写入与 `.bak` 恢复。
- **Android 16+ 原生实况通知（`DynamicIslandBridge.kt`）**：通知渠道迁移至 `dra_local_run_v2`，使用平台原生 `Notification.ProgressStyle`、`android.requestPromotedOngoing`、`shortCriticalText` 与 `canPostPromotedNotifications()`（已删除所有伪造厂商 Bundle 键）。

### 2.4 官方多后端与 `DraworkKernelMcpServer`
- 在免 Root PRoot 独立槽（`/var/drawork/backends/{codex,dsh,agy}/home`，不挂载宿主 `/Download`）运行 **OpenAI Codex**（`0.178.0`，`codex app-server`）、**DeepSeek DSH**（`0.3.0-rc.4`，常驻 `dsh --profile sdk` 流式补丁）与 **Google Antigravity**（`agy 1.6.0`，常驻 `stream-json`）。注：PRoot 为应用 UID 内用户态目录隔离，非内核虚拟机边界。
- **Loopback MCP 桥接（`DraworkKernelMcpServer.kt`）**：仅绑定 `127.0.0.1:<随机端口>/mcp`，128 位随机 Bearer 令牌常量时间校验（`MessageDigest.isEqual`），支持 `Content-Length` 与 `Transfer-Encoding: chunked`、`Mcp-Session-Id`、`initialize`、`ping`、`resources/list`、`resources/templates/list`、`prompts/list`、`tools/list`、`tools/call`。热进程 `configKey` 纳入 MCP 地址与令牌前缀，端口/令牌变化自动重启一次。
- **代理回环隔离（`PhoneHttp.resolveProxyEnvMap`）**：统一注入 `NO_PROXY=127.0.0.1,localhost,::1` 与 `no_proxy=127.0.0.1,localhost,::1`，确保本地 MCP 与 DSH 登录回环流量不走系统代理。
- **登录稳定性（`OfficialBackendAuth.kt`）**：`agy login --status` 超时放宽至 `30s`，显式置空 `DBUS_SESSION_BUS_ADDRESS=""`，静默刷新节流至 `120s`，且仅在明确匹配登出/过期文案时清除已登录账号；登录浮层改用不透明 `skin.surfaceSolid`，点击即弹加载卡（含可用取消按钮），补齐 `<queries>` `http`/`https` `BROWSABLE`，`openExternalUrl` 实现「直拉 → 选择器 → 内置小窗」三级兜底。

### 2.5 Drule、`GitHubConnectorEngine` 与群聊
- **Drule**：BYOK 模式直接接入 `AgentHarness` 开放全量 52 项工具 + MCP + 8 项 `drule_github_*` + 3 项盯防工具（风险操作走 Sentinel）；CLI 后端扩展至 8 轮工具回调并回显实时步骤。定时例程在涉及仓库时自动附带实时 GitHub 快照。
- **`GitHubConnectorEngine.kt`**：仅访问 `https://api.github.com` 与 `https://github.com`，公开仓库免配置（403 限流自动回退 `.atom`），可选 PAT 使用 `AndroidKeyStore`（`dra_github_aes256_v1`）加密存储。
- **群聊（`GroupChatEngine.kt`）**：共享 `#seq` 时间线，进入/发消息前并行预热冷后端，LRU 常驻上限提至 `3`，并通过 `promptLikelyMutatesFiles` 让非写操作并发问答跳过写锁。

### 2.6 本地文件预览解析（`FloatingMiniBrowserBridge.kt`）
- `resolveLocalWorkspacePreviewPath` 安全剥离 `file://`、`file://localhost/`、`sandbox://`，解码 `%XX`，清除 `#fragment` / `?query`，剥离宿主工作区前缀与 `/workspace/`，并拒绝 `..` 穿越。
- 按「会话工作区 → 当前工作区 → 工作区容器只读回退」查找文件；HTML/SVG/图片/PDF 经令牌化 `LocalWorkspaceHttpServer` 渲染，`.xlsx` / `.docx` 经 `DocParserEngine` 转为可读表格/文本预览。

---

## 3. 实测性能与验证基线

| 指标 | 设备 / 门禁 | 观测结果 |
| :--- | :--- | :--- |
| 冷启动（`LaunchState: COLD`） | `Xiaomi M2012K11AC`（Android 13） | `292 ms`（`TOTAL PSS 94.2 MB`） |
| 常驻 `dsh --profile sdk` 回合 | `Xiaomi M2012K11AC` | `1.05 s`（原冷启 CLI `8.7–10.1 s`） |
| 常驻 `codex app-server` 就绪与 MCP | `OnePlus 15`（Android 17） | `0.3 s` 就绪；MCP `sync → initialize → tools/list` `297 ms` |
| 常驻 `agy 1.6.0`（`gemini-4-hydrogen`） | `OnePlus 15`（Android 17） | `2.57 s` 首字 / `3.17 s` 完成（首轮冷启 `7.11 s`） |
| 单元测试 | `:app:testLiteDebugUnitTest` | `215 / 215` 通过（`0` 失败） |
| Android Lint | `:app:lintLiteDebug` | `0` 错误 |
| 二进制审计 | `scripts/verify-binaries.sh` | `140 / 140` 精确集合核验一致 |
