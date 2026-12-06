# HypeFrame Rust Port — Unit & Module Map

Tracks every architectural unit from reference analysis through Rust implementation, tests, Android integration, and APK build.

## ADR Index
See [DECISIONS.md](DECISIONS.md) (`ADR-001` through `ADR-007`).

## Workspace Units

| Unit | Crate / Module | Responsibility | State | Verification |
| :--- | :--- | :--- | :--- | :--- |
| `config` | `rust-core/crates/hypeframe-config` | Centralized public config, placeholders, `SecretStore` trait, error taxonomy | `done` | 4/4 `cargo test` passing |
| `storage` | `rust-core/crates/hypeframe-storage` | SQLite (`rusqlite`) schema, migrations, repos (projects, layers, assets, clips, skills, brand, budget, chat, settings) | `done` | 2/2 `cargo test` passing |
| `core` | `rust-core/crates/hypeframe-core` | Timeline engine, undo/redo, layer/keyframe ops, validator, render estimator, 287 template catalog, auto-clip engine | `done` | 3/3 `cargo test` passing |
| `net` | `rust-core/crates/hypeframe-net` | Tokio+Reqwest clients: Backend API + mock fallback, OAuth PKCE, 8 LLM providers, AI Media, STT, Stock, Web Reach, TikTok | `done` | 2/2 `cargo test` passing |
| `agent` | `rust-core/crates/hypeframe-agent` | AI orchestrator, 76 structured video-editing tools, permission matrix, budget tracker, brand/skill prompt injection | `done` | 1/1 `cargo test` passing |
| `mcp` | `rust-core/crates/hypeframe-mcp` | Local tokenized `127.0.0.1` TCP JSON-RPC 2.0 MCP server | `done` | 1/1 live loopback MCP test passing |
| `ffi` | `rust-core/crates/hypeframe-ffi` | UniFFI facade (`HypeFrameEngine`) & Kotlin bindings (`hypeframe_ffi.kt`) | `done` | 1/1 FFI smoke + 3-ABI Android NDK `.so` built |
| `android-theme` | `android/.../ui/theme` | 4 exact themes (Light, Nila, Arang, Hitam OLED), tokens, typography | `done` | Gradle unit test + APK verified |
| `android-platform` | `android/.../platform` | Android Keystore SecretStore, MediaCodec HardwareVideoEncoder, MediaStore GallerySaver, KeepAliveForegroundService, ProotLinuxManager | `done` | Gradle assemble + APK verified |
| `android-ui` | `android/.../ui/screens` | All 10+ screens, bottom nav + FAB, Editor + Hybrid Template Runner, AI Drawer + Terminal, Settings 10 sub-screens | `done` | Gradle assemble + APK verified |
| `docs` | Root `*.md` (7 required docs) | README, ARCHITECTURE, API_DOCUMENTATION, ENVIRONMENT_SETUP, BUILD_INSTRUCTIONS, FEATURE_CHECKLIST, SCREEN_INVENTORY | `done` | Complete |
