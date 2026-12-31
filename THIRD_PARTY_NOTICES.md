# 第三方开源技术与组件声明 / Third-Party Open-Source Notices

Drawork（包名 `com.dra.app.open`，Apache License 2.0）在端侧智能体运行环境、语音推理、版本控制、文档处理与界面构建中集成了以下开源项目与公开模型资源。我们尊重并遵守各上游项目的开源协议；下表按组件类别逐一列明项目来源、许可证与在 Drawork 中的用途。

> **二进制来源与 SHA-256 校验**：仓内随附的全部 140 个预编译二进制文件（138 个 `.so` / 含 PRoot 与支撑库、`sherpa-onnx-2.0.3.aar`、`gradle-wrapper.jar`）的完整上游地址与 SHA-256 校验值请见 [BINARY_PROVENANCE.md](BINARY_PROVENANCE.md)；依赖稳定版治理清单见 [DEPENDENCIES.md](DEPENDENCIES.md)。

Drawork incorporates or references the following open-source software, native runtimes, and on-demand open model weights under their respective licenses.

---

## 1. 嵌入式语言与版本控制运行时 / Embedded Runtimes & VCS

| 组件 / Component | 版本或标识 / Version | 上游项目 / Upstream | 开源协议 / License | 在 Drawork Open 中的用途 / Usage |
| :--- | :--- | :--- | :--- | :--- |
| **CPython** | `3.13` (`libpython3.13.so`, `stdlib.zip`) | https://github.com/python/cpython | PSF-2.0 | 端侧 Python 3.13 解释器与标准 C 扩展执行引擎（`run_python`） |
| **Chaquopy Native Runtime Deps** | OpenSSL / SQLite / libffi (`*_chaquopy.so`) | https://github.com/chaquo/chaquopy | MIT | 为 Android `arm64-v8a` 与 `x86_64` 提供编译好的 Python C 扩展依赖 |
| **Javet (`javet-node-android`)** | `6.0.2` (`libjavet-node-android.v.6.0.2.so`) | https://github.com/caoccao/Javet | Apache-2.0 | 嵌入式 V8 + Node.js v26 引擎（`run_js` 与纯 JS npm 扩展沙盒） |
| **Node.js & V8** | v26 bundled in Javet | https://nodejs.org/ / https://v8.dev/ | MIT / BSD-3-Clause | JavaScript 标准库与 V8 运行时内核 |
| **Eclipse JGit** | `5.13.5.202508271544-r` | https://www.eclipse.org/jgit/ | EDL-1.0 (3-Clause BSD) | 会话工作区独立 Git 仓库管理、状态、Diff 与日志查看 |
| **PRoot (`termux/proot`)** | `libproot.so`, `libproot_loader.so` | https://github.com/termux/proot | GPL-2.0 | 免 Root Linux 用户态文件系统隔离与路径映射（独立外部进程执行） |
| **Samba talloc** | `libproot_talloc.so` | https://talloc.samba.org/ | LGPL-3.0 | PRoot 分层内存池运行时支撑库 |
| **libandroid-shmem** | `libandroid-shmem.so` | https://github.com/termux/libandroid-shmem | Apache-2.0 | Android 匿名共享内存（ashmem）POSIX SysV IPC 适配层 |
| **GNU GCC libatomic** | `libatomic.so.1` | https://gcc.gnu.org/ | GPL-3.0 with GCC Runtime Library Exception | Debian 12 ARM64 内 Node.js v26 原子操作运行时支撑库 |
| **musl libc** | Bundled static runtime in official Linux CLI binaries | https://musl.libc.org/ | MIT | 静态链接 Linux `aarch64` CLI 二进制的标准 C 运行库 |
| **XZ for Java (`org.tukaani:xz`)** | `1.10` | https://tukaani.org/xz/java.html | Public Domain | 纯 JVM 流式解压 Debian 12 ARM64 `.tar.xz` 根文件系统 |

---

## 2. 端侧离线语音识别与合成 / On-Device Speech & AI Inference

| 组件 / Component | 版本或标识 / Version | 上游项目 / Upstream | 开源协议 / License | 在 Drawork Open 中的用途 / Usage |
| :--- | :--- | :--- | :--- | :--- |
| **k2-fsa / sherpa-onnx** | `2.0.3` (`sherpa-onnx-2.0.3.aar`, `libsherpa-onnx-*.so`) | https://github.com/k2-fsa/sherpa-onnx | Apache-2.0 | Android NDK 离线 ASR 与离线 VITS TTS 原生推理框架 |
| **ONNX Runtime** | Bundled `libonnxruntime.so` | https://github.com/microsoft/onnxruntime | MIT | `sherpa-onnx` 神经网络计算后端 |
| **SenseVoice-Small (int8)** | `csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09` | https://github.com/FunAudioLLM/SenseVoice | Apache-2.0 | **按需下载（不内置于 APK）**，提供中/英/粤/日/韩离线语音转文字与 ITN |
| **MeloTTS zh-en (int8)** | `csukuangfj/vits-melo-tts-zh_en` | https://github.com/myshell-ai/MeloTTS | MIT | **按需下载（不内置于 APK）**，为无系统 TTS 的设备提供中英离线语音朗读 |

---

## 3. Android Jetpack、Kotlin 与基础库 / AndroidX, Kotlin & Core Libraries

| 组件 / Component | 版本或标识 / Version | 上游项目 / Upstream | 开源协议 / License | 用途 / Usage |
| :--- | :--- | :--- | :--- | :--- |
| **Kotlin & Kotlinx Coroutines** | `org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0` | https://github.com/Kotlin/kotlinx.coroutines | Apache-2.0 | 异步协程调度与多模型并发流式执行 |
| **Jetpack Compose BOM & Material 3** | `androidx.compose:compose-bom:2024.12.01`, `activity-compose:1.9.3`, `navigation-compose:2.8.3` | https://developer.android.com/jetpack/compose | Apache-2.0 | 声明式 UI、Warm Paper 主题与单页路由导航 |
| **Android Keystore (`AES-256-GCM`)** | Platform API (`Android SDK 26+`) | Android Security Keystore | Apache-2.0 | 使用系统级硬件/TEE 保护的 `AndroidKeyStore` (`dra_byok_aes256_v1`) 进行本地 API Key AES-256-GCM 加密存储（已于 v0.2.2 替换旧 `security-crypto` alpha 依赖） |
| **AndroidX WorkManager** | `androidx.work:work-runtime-ktx:2.9.1` | https://developer.android.com/jetpack/androidx/releases/work | Apache-2.0 | 周期定时简报与网页监控后台调度 |
| **AndroidX CameraX** | `androidx.camera:camera-{camera2,lifecycle,view}:1.4.1` | https://developer.android.com/jetpack/androidx/releases/camera | Apache-2.0 | 相机图像采集与扫码预览（支持 Android 15 16KB 页对齐） |
| **AndroidX Lifecycle, Core, DocumentFile** | `lifecycle-*:2.8.7`, `core-ktx:1.13.1`, `documentfile:1.0.1` | https://developer.android.com/jetpack | Apache-2.0 | SAF 外部目录授权读写与生命周期管理 |
| **Android Core Library Desugaring** | `com.android.tools:desugar_jdk_libs_nio:2.1.5` | https://github.com/google/desugar_jdk_libs | BSD / GPL+Classpath | 低版本 Android 的 Java 17 / NIO API 兼容支持 |
| **Google ML Kit Barcode Scanning** | `com.google.mlkit:barcode-scanning:17.3.0` | https://developers.google.com/ml-kit/vision/barcode-scanning | Google APIs Terms / Apache-2.0 SDK wrapper | 本地离线二维码/条码识别能力 |
| **Shizuku API & Provider (`rikka.shizuku`)** | `13.1.5` (`dev.rikka.shizuku:api`, `provider`) | https://github.com/RikkaApps/Shizuku-API | Apache-2.0 | 免 Root 无线调试 `UserService` IPC，支撑 Tier 2 后台虚拟屏与受限输入注入（默认关闭、按需授权） |
| **JUnit & org.json** | `junit:4.13.2`, `org.json:20240303` | https://junit.org/ · https://github.com/stleary/JSON-java | EPL-1.0 / Public Domain | JVM 单元测试框架与测试 JSON 解析 |

---

## 4. 前端与 3D 资产 / Web & 3D Assets

| 组件 / Component | 版本或标识 / Version | 上游项目 / Upstream | 开源协议 / License | 用途 / Usage |
| :--- | :--- | :--- | :--- | :--- |
| **Three.js** | `r160` (`assets/mascot/three.min.js`) | https://github.com/mrdoob/three.js | MIT | Drule 离线按需 3D 舞台渲染（默认首页使用静态 WebP，点击/开启开关后加载） |
| **Lantern-Bot Sprites** | `dra_bot_*.webp` (8 poses) & `lantern_bot_3d.html` | Drawork Project Assets | Same as repository (`Apache-2.0` + `LICENSE-NO-CLAUDE` / `NOTICE`) | 8 种姿态高清静帧角色精灵与离线 3D 材质场景 |

## 5. GPL / LGPL 组件源码获取说明 / Copyleft Source Availability

APK 中以独立进程或系统支撑库形式随附的 GPL/LGPL 组件（`PRoot` GPL-2.0、`Samba talloc` LGPL-3.0、`GNU GCC libatomic` GPL-3.0 with GCC Runtime Library Exception）均按各自上游许可证分发，**`LICENSE-NO-CLAUDE` 附加条款不限制或覆盖上述第三方组件原上游许可证赋予您的权利**：
- **PRoot (`termux/proot`)**: https://github.com/termux/proot（完整 GPL-2.0 文本见 https://www.gnu.org/licenses/old-licenses/gpl-2.0.txt）
- **Samba talloc**: https://talloc.samba.org/（完整 LGPL-3.0 文本见 https://www.gnu.org/licenses/lgpl-3.0.txt）
- **GNU GCC libatomic**: https://gcc.gnu.org/（完整 GPL-3.0 与 Runtime Library Exception 见 https://www.gnu.org/licenses/gpl-3.0.txt 与 https://www.gnu.org/licenses/gcc-exception-3.1.html）
- 如需对应版本的源代码压缩包书面要约，请在本仓库提交 Issue 联系维护者免费获取（自对应版本发布之日起至少 3 年有效）。

## 6. 协议与规范兼容 / Protocol Specifications

- **Model Context Protocol (MCP)** (https://modelcontextprotocol.io/): JSON-RPC 2.0 外部工具接入规范，Drawork 在 `SkillMarketMcp.kt` 中实现了纯客户端 HTTP/离线 MCP 桥接。
- **OpenAI Chat/Responses & Generic Messages API Specifications**: 标准模型流式（SSE）对话、推理努力度（reasoning effort）与多模态视觉输入协议适配。

---

如发现任何署名遗漏或许可证声明需要补充，欢迎提交 Issue 或 Pull Request 指正。
