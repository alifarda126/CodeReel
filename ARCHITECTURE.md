# Architecture — HypeFrame Rust

## High-Level Design

HypeFrame Rust cleanly separates **platform-independent application logic (Rust)** from **Android native presentation & OS integrations (Kotlin Jetpack Compose)** across a type-safe **UniFFI** boundary (`libhypeframe_ffi.so`).

```text
C:\RustAnything\CodeReel/
├── rust/                           # rust-anything workflow records (DECISIONS.md, MAP.md, GLOSSARY.md, RULES.md)
├── rust-core/                      # Cargo Workspace (Primary Application Logic)
│   └── crates/
│       ├── hypeframe-config/       # Public AppConfig, AppError taxonomy, SecretStore trait, Provider catalogs
│       ├── hypeframe-storage/      # Bundled SQLite (rusqlite) with versioned migrations & typed repos
│       ├── hypeframe-core/         # Domain models, TimelineSession (undo/redo), Auto-Clipper, 287 TemplateCatalog
│       ├── hypeframe-net/          # Tokio + Reqwest (rustls): PKCE Auth, Backend + Mock, 8 LLMs, Stock, Web Reach, STT
│       ├── hypeframe-agent/        # 76 structured AI video tools, ToolDispatcher, Permission Policy, AgentOrchestrator
│       ├── hypeframe-mcp/          # Pure-Rust tokenized 127.0.0.1 TCP JSON-RPC 2.0 MCP Server
│       └── hypeframe-ffi/          # UniFFI facade (HypeFrameEngine + NativeSecretStore callback) & uniffi-bindgen
├── android/                        # Android Native Application (Kotlin + Jetpack Compose + Gradle)
│   └── app/src/main/
│       ├── java/com/hypeframe/rust/
│       │   ├── MainActivity.kt     # Edge-to-edge host, DeepLink handler (hypeframe://masuk, hypeframe://oauth)
│       │   ├── bridge/             # HypeFrameViewModel (reactive StateFlow bridge to HypeFrameEngine)
│       │   ├── platform/           # AndroidKeystoreSecretStore, HardwareVideoEncoder, GallerySaver,
│       │   │                       # KeepAliveForegroundService, ProotLinuxManager
│       │   └── ui/
│       │       ├── theme/          # 4 exact themes (Light, Nila, Arang, Hitam OLED) & typography
│       │       ├── components/     # Shared HypeFrame buttons, tiles, bottom nav + FAB, Hybrid GSAP WebView Runner
│       │       └── screens/        # Home, Template, PromptFeed, AutoClip, Editor, AiAssistantDrawer, Settings (10 sub-screens)
│       ├── assets/                 # 287 OpenMotion templates, motion runner, GSAP/Three.js vendor runtime
│       └── jniLibs/                # libhypeframe_ffi.so + libproot*.so (arm64-v8a, armeabi-v7a, x86_64)
└── scripts/
    └── build-android-rust.ps1      # Automated 3-ABI Android NDK cross-compile & jniLibs copy script
```

## Key Architectural Guarantees

1. **Zero Panics Across FFI**: `hypeframe-ffi` catches and converts all Rust errors into `FfiError::App { code, message }` with localized user-facing messages.
2. **Hardware-Backed Secret Isolation**: `NativeSecretStore` is implemented by `AndroidKeystoreSecretStore` (`EncryptedSharedPreferences` with `AES256-GCM` `MasterKey`). Rust never writes API keys or OAuth tokens into SQLite or logs.
3. **Pure-Rust TLS (`rustls`)**: `reqwest` uses `rustls-tls`, eliminating OpenSSL native cross-compilation issues across all 3 Android ABIs.
4. **Hybrid Canvas Strategy**: 100% of app chrome, navigation, timeline editing, and MP4 export (`MediaCodec` H.264) run natively in Kotlin + Rust, while `HypeTemplateRunnerWebView` provides an isolated GSAP/Three.js surface strictly for rendering motion templates.
5. **Local Tokenized MCP Bridge**: `LocalMcpServer` binds strictly to `127.0.0.1:0` and requires `AUTH <48-hex-token>` on line 1 before accepting JSON-RPC 2.0 calls (`initialize`, `tools/list`, `tools/call`).
