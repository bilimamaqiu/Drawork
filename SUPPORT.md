# Support & Troubleshooting Guide ([中文 / English](README_ZH.md))

Need help running **Drawork** on your Android device or building from source? Start here before opening a new Issue.

## 1. Where to Ask Questions

- **Setup, BYOK Tips & Ideas**: Open a thread in [GitHub Discussions](https://github.com/bilimamaqiu/Drawork/discussions) (Q&A / Show & Tell).
- **Bug Reports**: Use our [Bug Report form](https://github.com/bilimamaqiu/Drawork/issues/new?template=bug_report.yml).
- **Device / ROM Compatibility**: Use the [Device Compatibility form](https://github.com/bilimamaqiu/Drawork/issues/new?template=device_compatibility.yml).
- **Slow Startup / Memory / Runtime Errors**: Use the [Performance & Runtime form](https://github.com/bilimamaqiu/Drawork/issues/new?template=performance_issue.yml).
- **Security Vulnerabilities**: Follow [SECURITY.md](SECURITY.md) (do not disclose exploits in public issues).

## 2. Fast Self-Checks Inside the App

1. **In-App Environment Check**: **Me -> Full Self-Check** verifies local CPython 3.13, Node.js 26, JGit, and active hardware capabilities.
2. **Overseas Network / Proxy Issues**: **Me -> Settings -> Overseas Proxy** supports explicit `host:port` or automatic Android system/Wi-Fi/VPN proxy detection.
3. **LAN Self-Hosted Models (Ollama / vLLM)**: Enable **Me -> Settings -> Allow LAN Cleartext HTTP Models** to connect to private-IP `http://192.168.x.x` endpoints on your local Wi-Fi.
4. **Diagnostic Bundle**: **Me -> Settings -> Crash Logs & Diagnostics -> Copy** exports a redacted bundle (API keys stripped automatically) for bug reports.
5. **In-App Updates**: **Me -> Check for Updates** checks GitHub Releases (with automatic `update.json` fallback) and displays `SHA256SUMS`.
