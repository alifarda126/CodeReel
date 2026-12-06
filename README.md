<p align="center">
  <img src="./codereel-icon-1024.png" width="128" height="128" alt="CodeReel Logo" />
</p>

<h1 align="center">CodeReel</h1>

<p align="center">
  <strong>Code-to-Motion Video Studio for Android</strong><br/>
  Powered by Rust Core, Kotlin Jetpack Compose, 9Router Multi-Key AI, Audio Studio &amp; Universal MCP.
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Rust-Core%20%26%20Backend-orange?logo=rust&logoColor=white" alt="Rust" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin Jetpack Compose" />
  <img src="https://img.shields.io/badge/Android-API%2024--35-3DDC84?logo=android&logoColor=white" alt="Android" />
  <img src="https://img.shields.io/badge/MCP-Streamable%20HTTP%20%2B%20SSE-092726" alt="MCP" />
  <img src="https://img.shields.io/badge/Backend-Axum%20%2B%20PostgreSQL%20(Zerops)-2F8885" alt="Zerops Backend" />
</p>

---

## Overview

**CodeReel** (`com.codereel.app`) is a self-hosted, personal Android studio for turning **code, motion templates, and AI prompts into rendered MP4 videos** directly on-device.

Core domain logic, timeline editing, AI orchestration, multi-key routing, audio synthesis, SQLite persistence, and the embedded MCP server are built in **Rust** (`7` workspace crates bridged to Android via **UniFFI**), paired with a native **Frosted Sage-Pine Glassmorphism** UI in **Kotlin Jetpack Compose**, hardware **MediaCodec** MP4 export, and a lightweight personal **Rust Axum + PostgreSQL** cloud backend deployable to **Zerops**.

Zero subscriptions, zero paywalls, zero ads — designed for full creative and infrastructure ownership.

---

## Key Features

### 1. 307 Playable Motion Templates & Procedural Skill Packs
- **287 Bundled Studio & OpenMotion Templates** with authentic `.webp` cover previews and live 60fps interactive playback (`Studio HyperFrames` + `OpenMotion Canvas`), customizable title & accent color before entering the Editor.
- **20 Adapted Procedural Skill Packs** ready for any LLM:
  - *Papercraft Pop-Up Diorama & Origami Card*, *Shotcraft Product Promo* (Ink Press, Spotlight Hero, Deck Fly-In, Bento Reveal), *Bedah Video (`VIDEO.md`)*, *Kurzgesagt Flat-Vector Space*, *Dan Koe Minimal Line Art & Steps*, *Animated Growth Graph*, *3D City Map Route*, *3D Device Breakdown*, *Storytime Toon 2D/3D*, *Stick-Figure Explainer*, *Zack 3D Slow-Mo Impact*, *Minecraft Voxel Build*, *PS1 Low-Poly Retro*, *Manim Math Proof*, and *Risograph Print*.

### 2. Bedah Video (`VIDEO.md` Reverse Engineering)
- Deconstructs reference videos shot-by-shot across **11 production classifications** (`filmed`, `cinema_clip`, `ai_video`, `digital_human`, `render_3d`, `anim_2d`, `stop_motion`, `code_motion`, `screen_capture`, `ken_burns`, `still_frame`).
- Generates structured open-spec `VIDEO.md` breakdowns and converts them directly into editable remake timelines.

### 3. 9Router-Style Multi-Provider & Multi-Key AI Router
- Connect **unlimited custom providers** (OpenAI-compatible, Anthropic Messages, or Google Gemini — e.g., *River AI, 9Router, Ollama, Together, Cerebras, SiliconFlow*, or private proxies) alongside 8 built-in providers.
- **Multi-Key Rotation Pool** per provider with **Round-Robin**, **Sticky count (`1/2/3/5`)**, automatic **429 / 401 / 5xx failover**, live **Test Connection One-by-One** (status + latency ms), **Thinking Mode** control (`Auto / Off / Low / Medium / High`), and 1-tap **`Import /models`**.

### 4. Built-In Audio Studio (VO, BGM & SFX)
- **Voiceover (VO)**: **Google AI Studio TTS** (`gemini-3.8-flash-tts` with automatic fallback, voice selector & expressive `speech_metadata.style`) and **ElevenLabs** (`eleven_multilingual_v2`).
- **BGM & Soundtracks**: **Google Flow / Lyria Music** (`lyria-3-clip-preview`, `lyria-3.5`, `lyria-3-pro-preview`) plus **ElevenLabs SFX** (`/v1/sound-generation`).
- Accessible directly from the Editor's **`+ Audio AI`** sheet (attaches straight to the timeline Audio track), Settings, or via AI Agent tools (`generate_voiceover`, `generate_music_bgm`).

### 5. Universal Plug-and-Play MCP Server (80 Video Tools)
- Embedded pure-Rust MCP server on port `:8765` speaking **MCP Streamable HTTP (`POST /mcp`)**, **Legacy SSE (`GET /sse` + `POST /messages`)**, **Health (`GET /health`)**, and **PRoot TCP (`AUTH <token>`)** simultaneously.
- Optional **Wi-Fi LAN Mode** (`0.0.0.0:8765` protected by a random 48-char Bearer token) with **1-Tap Copy** presets for **Antigravity, Claude Code, Claude Desktop, Cursor, Windsurf, Codex CLI, ChatGPT Developer Mode, n8n, and Termux**.
- Per-tool permission controls (`Otomatis` / `Tanya dulu` / `Tolak`) for all 80 tools.

### 6. Native Android Editing, Auto-Clipper & Hardware Export
- Multi-track Timeline Editor with 50-step Undo/Redo, Split/Trim/Speed/Keyframes, hybrid Canvas + WebView motion preview, and local **MediaCodec AVC + MediaMuxer** MP4 rendering.
- **Auto-Clipper**: YouTube URL / local clip ingestion, Indonesian & English filler stripping, viral-moment scoring, and 9:16 word-by-word caption generation.
- **Personal Cloud Backend (`backend/`)**: Rust Axum + PostgreSQL/SQLite supporting Google OAuth 2.0 PKCE, cloud project backups, prompt feed, 9Router non-secret config sync (`/akun/router-config`), and optional TikTok Sandbox/Production OAuth publishing.

---

## Architecture

```mermaid
flowchart LR
    UI["Android App (Kotlin + Jetpack Compose)<br/>Sage Glass UI • Live Preview • MediaCodec"]
    FFI["UniFFI Bridge<br/>libcodereel_ffi.so (arm64-v8a / armeabi-v7a / x86_64)"]
    CORE["Rust Core Workspace (7 Crates)<br/>Timeline • 307 Templates • VIDEO.md • Auto-Clipper<br/>9Router LLM • Audio Studio • SQLite • 80 AI Tools"]
    KS["Android Keystore<br/>AES-256-GCM Secrets"]
    MCP["Universal Rust MCP Server (:8765)<br/>Streamable HTTP / SSE / Wi-Fi LAN"]
    ZEROPS["Personal Cloud Backend (Zerops)<br/>Rust Axum + PostgreSQL 16"]

    UI <--> FFI
    FFI <--> CORE
    CORE <--> KS
    CORE <--> MCP
    CORE <--> ZEROPS
```

---

## Project Structure

```text
CodeReel/
├── android/                  # Kotlin Jetpack Compose Android app (com.codereel.app)
│   └── app/src/main/
│       ├── assets/           # 287 bundled templates, sampul/*.webp, Studio & OpenMotion engines
│       └── java/com/codereel/app/
│           ├── bridge/       # ViewModel & UniFFI state orchestration
│           ├── platform/     # Android Keystore, MediaCodec MP4 Encoder, KeepAlive, PRoot
│           └── ui/           # Frosted Sage-Pine Glassmorphism screens & components
├── rust-core/                # Platform-independent Rust engine (7 crates)
│   └── crates/
│       ├── hypeframe-config/ # Config, error taxonomy, secret key registry & provider catalogs
│       ├── hypeframe-core/   # Timeline, 307 templates, Auto-Clipper & VIDEO.md engine
│       ├── hypeframe-storage/# Embedded SQLite persistence (rusqlite)
│       ├── hypeframe-net/    # 9Router multi-key LLM, Audio Studio (Gemini/Lyria/ElevenLabs), OAuth, Stock
│       ├── hypeframe-agent/  # 80-tool AI Agent Orchestrator & universal skill router
│       ├── hypeframe-mcp/    # Universal Streamable HTTP + SSE + TCP MCP Server
│       └── hypeframe-ffi/    # UniFFI Kotlin bindings & C-ABI cdylib (libcodereel_ffi.so)
├── backend/                  # Self-hosted personal Rust Axum + PostgreSQL backend (Zerops-ready)
│   ├── src/                  # OAuth PKCE, backups, prompts, router-config sync, TikTok proxy
│   ├── zerops.yml            # Zerops build & runtime pipeline
│   └── zerops-project-import.yml
└── scripts/
    └── build-android-rust.ps1 # Cross-compile libcodereel_ffi.so for all 3 Android ABIs
```

---

## Quick Start

### 1. Run Rust Core & Backend Tests
```powershell
cd rust-core
cargo test --workspace

cd ..\backend
cargo test
```

### 2. Build Android Native Libraries & Signed Release APK
1. Copy `.env.example` to `.env` and set your public `API_BASE_URL` (or leave `CODEREEL_MOCK_BACKEND=true` for offline mode).
2. Cross-compile `libcodereel_ffi.so` for `arm64-v8a`, `armeabi-v7a`, and `x86_64`:
   ```powershell
   .\scripts\build-android-rust.ps1
   ```
3. Assemble the Android APK:
   ```powershell
   cd android
   .\gradlew.bat assembleRelease
   ```
   *(See [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md) for UniFFI binding regeneration and keystore setup.)*

### 3. Deploy Your Personal Backend to Zerops
1. In **Zerops Dashboard** → **Import a project**, paste [`backend/zerops-project-import.yml`](backend/zerops-project-import.yml).
2. Configure `PUBLIC_BASE_URL`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`, and optional `ALLOWED_EMAILS` / `TIKTOK_*` in Zerops Environment Variables.
3. Deploy with Zerops CLI:
   ```powershell
   irm https://zerops.io/zcli/install.ps1 | iex
   zcli login
   cd backend
   zcli push
   ```
   Full walkthrough: [backend/ZEROPS_DEPLOY.md](backend/ZEROPS_DEPLOY.md).

### 4. Connect Any AI Client via Universal MCP
Open **Profil → Server MCP Universal** in CodeReel, enable **Mode Wi-Fi LAN**, start the server, and tap **Salin JSON** to paste directly into **Antigravity, Cursor, or Claude**:

```json
{
  "mcpServers": {
    "codereel": {
      "url": "http://<PHONE_WIFI_IP>:8765/mcp",
      "headers": {
        "Authorization": "Bearer <YOUR_SESSION_TOKEN>"
      }
    }
  }
}
```

---

## Security & Privacy
- **Hardware-Backed Secret Storage**: Every LLM key, 9Router connection key, Audio Studio key, and OAuth token is encrypted in **Android Keystore (`AES-256-GCM`)** — never hardcoded in source code or stored in plaintext SQLite.
- **Strict `.gitignore` Hygiene**: `.env`, `backend/.env`, `keystore.properties`, `android/keystore/`, `*.jks`, and build outputs are excluded from version control.
- **Owner-Controlled Backend**: Supports RFC 7636 S256 PKCE, JWT revocation on logout, and optional `ALLOWED_EMAILS` whitelisting.

---

## Documentation
- [ARCHITECTURE.md](ARCHITECTURE.md) — Rust crate boundaries, UniFFI bridge & data flow
- [API_DOCUMENTATION.md](API_DOCUMENTATION.md) — Backend, LLM, Audio Studio & MCP API specs
- [ENVIRONMENT_SETUP.md](ENVIRONMENT_SETUP.md) — Public config & runtime Keystore secrets
- [BUILD_INSTRUCTIONS.md](BUILD_INSTRUCTIONS.md) — Prerequisites, NDK cross-compile & Gradle build
- [SCREEN_INVENTORY.md](SCREEN_INVENTORY.md) — Screen hierarchy & UI flows
- [backend/ZEROPS_DEPLOY.md](backend/ZEROPS_DEPLOY.md) — Zerops deployment guide
