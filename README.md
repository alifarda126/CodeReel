# HypeFrame Rust — Android Recreation

An independent, production-quality recreation of **HypeFrame (v0.34)** for Android built with **Rust** as the primary application logic language and **Kotlin Jetpack Compose** for native Android UI and platform integrations.

## Highlights

- **Rust Core (7 Modular Crates)**: Timeline engine with 50-step undo/redo, 287 template catalog loader, Auto-Clipper (YouTube URL parsing, Indonesian/English filler word removal, viral moment scoring, SRT/word-by-word captions), 76 AI/MCP video tools with per-tool permission gates, multi-provider LLM client (8 providers), Stock & Web Reach clients, SQLite (`rusqlite`) persistence, and a pure-Rust tokenized `127.0.0.1` TCP JSON-RPC 2.0 MCP Server.
- **Native Android UI (Jetpack Compose)**: All 10+ screens with exact HypeFrame visual design tokens, 4 switchable themes (**Terang/Light**, **Nila `#14122B`**, **Arang `#121316`**, **Hitam OLED `#000000`**), edge-to-edge system bar insets, Hybrid GSAP/Three.js Template Runner for the 287 bundled OpenMotion templates, and floating AI Assistant + PRoot Linux Mini Terminal drawer.
- **Native Hardware & Security Integrations**:
  - **Android Keystore (`AES-256-GCM`)** via UniFFI `NativeSecretStore` callback — zero hardcoded secrets.
  - **Hardware Video Encoder (`MediaCodec` AVC + `MediaMuxer`)** for local MP4 rendering, **MediaStore** Gallery saving, and **FileProvider** sharing.
  - **Special-Use Foreground Service (`KeepAliveForegroundService`)** keeping the local Rust MCP server alive across app switches.
  - **PRoot Linux Mini (`libproot.so`)** wired to Rust's local `127.0.0.1` MCP server via `/usr/local/bin/hf-mcp`.
- **Personal Edition & Self-Hosted Backend (`backend/`)**:
  - Zero Pro subscription paywalls, Play Billing, or ads — all features unlocked for personal use.
  - Ready-to-deploy **Rust Axum** personal backend (`backend/`) for **Zerops** (`zerops.yml`, `zerops-project-import.yml`) with PostgreSQL/SQLite support, `ALLOWED_EMAILS` owner whitelist, Google OAuth PKCE, Cloud Backup, Prompts, and optional TikTok proxy.

## Quick Start

1. Read [ENVIRONMENT_SETUP.md](ENVIRONMENT_SETUP.md) to configure public URLs (`.env`) and runtime API keys (stored in Android Keystore).
2. Read [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md) to run `cargo test`, cross-compile `libhypeframe_ffi.so` for Android ABIs, and assemble the installable APK.
3. Optional Cloud Sync/Backup: read [backend/ZEROPS_DEPLOY.md](backend/ZEROPS_DEPLOY.md) to deploy your private Rust backend to Zerops.

## Documentation Index

1. [README.md](README.md) — Project overview and quick start
2. [ARCHITECTURE.md](ARCHITECTURE.md) — Rust crate boundaries, UniFFI bridge, Kotlin Compose UI, and data flow
3. [API_DOCUMENTATION.md](API_DOCUMENTATION.md) — Complete backend, OAuth PKCE, 8 LLM, AI Media, Stock, STT, TikTok, and Local MCP API specifications
4. [ENVIRONMENT_SETUP.md](ENVIRONMENT_SETUP.md) — Public config placeholders, Android Keystore secret management, and mock vs live backend modes
5. [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md) — Prerequisites, Rust/NDK cross-compilation, UniFFI binding generation, Gradle APK build, and test execution
6. [FEATURE_CHECKLIST.md](FEATURE_CHECKLIST.md) — Reference parity checklist against `HypeFrame-0.34.apk`
7. [SCREEN_INVENTORY.md](SCREEN_INVENTORY.md) — Complete screen hierarchy, navigation flows, and UI component mapping
8. [backend/ZEROPS_DEPLOY.md](backend/ZEROPS_DEPLOY.md) — Step-by-step guide to deploy the personal Rust Axum backend on Zerops
