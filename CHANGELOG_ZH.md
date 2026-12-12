# 更新日志 ([English](CHANGELOG.md))

本文件记录 Drawork 最新 **3 个历史版本** 的实质变更、缺陷修复与发行校验说明（仓库 Releases 页同步保留最近 3 个发行版）。

## [0.2.4] - 2026-12-12

### 新增与门面治理
- **真机 `androidTest` Compose UI 冒烟测试与 CI 门禁**：新增 `DraworkSmokeAndroidTest.kt`，覆盖冷启动零敏感权限阻塞、设置页中英文切换、`AndroidKeyStore` 真机硬件加密闭环与 `AccessTier` 防呆/污点门禁；`.github/workflows/ci.yml` 新增 `:app:assembleDebugAndroidTest` 每次推送自动编译校验。
- **全套英文版真机实拍 GIF 与实景图**：新增 `docs/media/en/` 下 3 条英文版实拍动图与 9 张英文 UI 实景图；修复标准 `Apache-2.0` `LICENSE` 识别、配置仓库 Homepage / 精简 About / 1280×640 社交预览横幅与 Topics 标签。

### 修复与工程重构
- **拆解剩余 5 个超 1,500 行巨型文件**：将 `FloatingMiniBrowser.kt`、`EngineRuntimes.kt`、`ModelByokGateway.kt`、`EngineNet.kt`、`PhoneControlEngine.kt` 拆分为职责清晰、均在 **800 行以内**（最高 788 行）的独立模块。
- **消除全部 9 处 Kotlin 空 `catch` 块**：引入 `DraLog.w` 统一告警日志，不再静默吞异常。
- **英文模式全量细节补齐与预设修复**：完成 `@` 内置子智能体模板（`@CodeReviewer` / `@MarketAnalyst` / `@PaperReader` / `@WebDesigner` / `@DataChecker`）与真机环境自检摘要双语适配；修复 DeepSeek 预设中 `deepseek-v4-pro` 缺少推理档位导致无法直接保存的问题；应用内更新日志列表收敛为显示最近 **3** 个版本，并补充 `run_js` 异步桥接单测。

---

## [0.2.3] - 2026-12-12

### 新增
- **应用内 GitHub Release 检测更新与发行日志查看器**：端侧直连 `api.github.com/repos/bilimamaqiu/Drawork/releases`（[AppUpdateEngine.kt](app/app/src/main/java/com/dra/app/harness/AppUpdateEngine.kt)），支持启动静默防抖检测与「个人 / 关于 / 设置」一键手动检测；自动匹配当前设备 ABI（`arm64-v8a` / `x86_64` / `universal`）安装包并读取 `SHA256SUMS`（支持一键复制校验值）；弹窗展示最近多个版本的完整更新日志与发布会详情（不申请敏感静默安装权限 `REQUEST_INSTALL_PACKAGES`，交由系统浏览器安全下载安装）。
- **中英双语自动跟随系统与全量适配**：新增 `跟随系统 (Auto)` / `中文` / `English` 语言档位（默认随系统区域自动匹配并在切回前台时即时生效），补齐开源协议与隐私边界对话框、环境自检面板、文件预览、调试小窗工具条、长图/PDF 导出卡片与交互提示的英文翻译，清理英文模式残留中文。
- **Dra Kernel 架构深挖文档与真机实录**：新增 [docs/ARCHITECTURE_ZH.md](docs/ARCHITECTURE_ZH.md) 与 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)、真机基准数据（`Xiaomi M2012K11AC`）、实录演示动图与 UI 实景画廊。

### 修复
- **内嵌 Node.js 26 (`run_js`) 执行修复**：在 [EngineRuntimes.kt](app/app/src/main/java/com/dra/app/harness/EngineRuntimes.kt) 初始化及调用 `NodeRuntime` 时显式开启 `allowEval(true)`，修复默认禁止动态代码生成导致 `AsyncFunction` 失败的问题；同步清理并兼容 `result = ...`、表达式与 `console.log` 多路返回。已在 `Node.js 26.10.0`（`BigInt`）+ `CPython 3.13.9` 真机并行子代理场景验证通过。
- **品牌命名统一**：清理界面及提示文案中残余标识，全文统一为 `Drawork`。

---

## [0.2.2] - 2026-12-12

### 安全与可信基线
- **正式签名发版**：切换专用正式发布证书（`SHA-256: 83:7F:61:E2:C0:2C:A2:1A:42:99:92:21:83:39:85:9A:9F:78:58:93:4F:C4:2A:2F:CD:E4:B5:38:D2:C3:41:24`）并附带 `SHA256SUMS` 校验清单。
- **硬件级 Keystore 密钥库 (`AES-256-GCM`)**：移除 `alpha` 依赖 `security-crypto`，改用系统原生 `AndroidKeyStore (AES/GCM/NoPadding)` 并支持旧库无感迁移。
- **权限分步说明与最小化**：移除了 `REQUEST_INSTALL_PACKAGES` 与 `QUERY_ALL_PACKAGES`，首次打开仅申请通知权限；无障碍、所有文件、悬浮窗与定位均在使用前弹窗说明原因及拒绝后果。
- **不可逆动作硬闸与防注入污点追踪**：对 `delete_file`、付款/转账/发送/卸载操作及外源网页/文档污点实施强制单次拦截，全权模式自动备份前置快照并保留可选 4 秒倒计时。
- **预编译二进制来源审计**：补充 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md) 登记全量 134 项二进制资产与 SHA-256，并提供 `scripts/verify-binaries.sh` / `.ps1` 自动校验脚本。

### 体积与体验
- **分架构 Release APK**：独立拆出 `arm64-v8a`（~64.8 MB）与 `x86_64`（~67.6 MB）正式包，保留 100% 完整运行时；内置 3 组免 Key 示例预览与脱敏 GitHub Issues 一键反馈。
- **模块化代码治理**：拆分原有超千行大文件为单文件 800 行以内独立模块并补全单元测试。
