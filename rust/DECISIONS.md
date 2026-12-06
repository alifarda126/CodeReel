# Architectural Decision Records (ADRs) — HypeFrame Rust Recreation

Source of truth for all settled architectural decisions derived from forensic analysis of `HypeFrame-0.34.apk` (`com.sairipedia.hypeframe`, v0.34, versionCode 45) and user alignment.

## ADR-001: Project Root & Side-by-Side Android Application ID
- **Status**: accepted (2026-12-06)
- **Context**: The user wants the recreated project and its `rust-anything` workflow artifacts inside `C:\RustAnything\hypeframe-rust`, installable side-by-side with the reference APK (`com.sairipedia.hypeframe`) for direct functional and visual comparison.
- **Decision**: Place the repository at `C:\RustAnything\hypeframe-rust` and use Android `applicationId = "com.hypeframe.rust"`, `minSdk = 24`, `targetSdk = 36`, `compileSdk = 36`.
- **Consequences**: Both the reference APK and our Rust-powered APK can be installed simultaneously on the same Android device/emulator without package conflicts.

## ADR-002: Rust-First Modular Architecture with UniFFI Bridge
- **Status**: accepted (2026-12-06)
- **Context**: The reference app is a Capacitor React/Vite bundle with 6 Java plugins. Our objective is an independent, maintainable Android application with Rust as the primary language for all core business logic, networking, AI orchestration, persistence, and local MCP server, paired with native Kotlin Jetpack Compose UI.
- **Decision**: Split Rust logic into 7 modular crates (`hypeframe-config`, `hypeframe-storage`, `hypeframe-net`, `hypeframe-core`, `hypeframe-agent`, `hypeframe-mcp`, `hypeframe-ffi`) exposed via UniFFI (`cdylib` `libhypeframe_core.so` for `arm64-v8a`, `armeabi-v7a`, `x86_64`) into Kotlin Jetpack Compose.
- **Consequences**: All business logic is platform-independent, unit-tested natively via `cargo test`, and cleanly decoupled from Android UI/lifecycle code.

## ADR-003: Hybrid Native Canvas + Isolated Motion/Template Runner + Hardware MediaCodec Export
- **Status**: accepted (2026-12-06)
- **Context**: HypeFrame bundles 287 motion/presenter/studio templates (`template/indeks.json`) plus GSAP/Three.js/GLSL motion scenes (`motion/runner.js`) and exports MP4 via hardware `MediaCodec` (`video/avc` + `audio/mp4a-latm`) and `EGL14` Surface.
- **Decision**: Build 100% of screens, timeline, layer controls, and native 2D layer compositing in Kotlin Jetpack Compose + Rust Core, hardware-encode MP4 via native Android `MediaCodec` + `EGL14` + `MediaMuxer`, AND embed an isolated headless/surface template runner strictly for rendering the 287 GSAP/Three.js/Motion templates identically to the reference.
- **Consequences**: Native 60fps Android UI feel everywhere while preserving 100% compatibility with all 287 motion templates.

## ADR-004: Centralized Configuration, Keystore Secrets & Offline/Mock Backend Fallback
- **Status**: accepted (2026-12-06)
- **Context**: The reference app calls `https://api.sairipedia.com` (Google PKCE login, Pro billing, Cloud Backup, Community Prompt feed, TikTok OAuth proxy, Remote MCP relay) plus 15+ third-party AI/media/stock APIs using user-supplied keys. Private backend credentials must never be hardcoded.
- **Decision**: Centralize all base URLs and public flags in `hypeframe-config` with replaceable placeholders (`API_BASE_URL`, `AUTH_REDIRECT_URI`, etc.). Store all sensitive tokens and API keys exclusively via the `SecretStore` trait backed by Android Keystore (`AES-256-GCM`). Provide deterministic mock/offline fallback mode when `API_BASE_URL` is unconfigured or offline so every workflow remains testable and functional.
- **Consequences**: Zero leaked secrets in Git, logs, or APK assets; full functionality during development and self-hosted deployment.

## ADR-005: SQLite Persistence via Bundled `rusqlite`
- **Status**: accepted (2026-12-06)
- **Context**: The reference app spreads state across ~55 `localStorage` keys and 4 `IndexedDB` databases (`videoai-aset`, `videoai-render`, `hf-skill-berkas`, `videoai-klip`).
- **Decision**: Consolidate all non-secret persistent state into a versioned SQLite database managed by `hypeframe-storage` (`rusqlite` with `bundled` feature) with explicit schema migrations and typed repositories.
- **Consequences**: Transactional integrity, zero cross-compile external library dependencies, fast local search/filtering across projects, assets, clips, skills, prompts, and budget logs.

## ADR-006: Full Local MCP Server in Rust (`127.0.0.1`) + PRoot Linux Mini & Terminal
- **Status**: accepted (2026-12-06)
- **Context**: Reference HypeFrame includes `LinuxPlugin` + `libproot.so` + `TerminalNativePlugin` to run Ubuntu 24.04 arm64 with Claude Code, Codex CLI/ACP, and Gemini/Antigravity CLI wired back to the editor over a tokenized `127.0.0.1` TCP MCP bridge, plus `JagaHidupService` (`FOREGROUND_SERVICE_SPECIAL_USE`).
- **Decision**: Implement the tokenized `127.0.0.1` JSON-RPC 2.0 MCP server and remote WebSocket relay natively in `hypeframe-mcp` (Rust/Tokio), paired with Kotlin `ProotLinuxManager`, `TerminalScreen`, and `KeepAliveForegroundService`.
- **Consequences**: Full functional parity with HypeFrame v0.34, including local AI CLI tool orchestration on Android devices.

## ADR-007: Pure-Rust TLS (`rustls`) & Windows GNU Host Toolchain
- **Status**: accepted (2026-12-06)
- **Context**: Cross-compiling OpenSSL for Android NDK on Windows is error-prone, and MSVC Build Tools requires a 4GB+ install.
- **Decision**: Use `reqwest` with `rustls-tls` (no OpenSSL) and `tokio-tungstenite` with `rustls-tls-webpki-roots`. Build host tests with `x86_64-pc-windows-gnu` (WinLibs GCC MSVCRT) and Android `.so` artifacts directly with Android NDK 28 `clang`.
- **Consequences**: Fast, reproducible builds and full `cargo test` execution on Windows plus 3-ABI Android native builds (`arm64-v8a`, `armeabi-v7a`, `x86_64`).

## ADR-008: Personal Edition — Remove Pro Subscription, Billing & Ads
- **Status**: accepted (2026-12-06)
- **Context**: The user explicitly requested removing the Pro subscription tier because the application is strictly for private/personal use.
- **Decision**: Removed `is_pro` / `pro_until_epoch` fields from `AccountProfile`, omitted `/pro*` and `/iklan` endpoints, and replaced the `Pro & Info` Settings screen with `Tentang & Info` (Personal Edition, all features unlocked with zero ads or paywalls).
- **Consequences**: Cleaner backend contract (ideal for lightweight personal hosting such as Zerops) and unrestricted access to every feature on-device.
