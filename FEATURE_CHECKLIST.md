# Feature Checklist — Reference Parity vs `HypeFrame-0.34.apk`

| Category | Feature | Implementation Layer | Status |
| :--- | :--- | :--- | :---: |
| **Core & Persistence** | Local SQLite storage with migrations (Projects, Assets, Renders, Clips, Skills, Brand, Permissions, Budget, Chat, Prompts, Settings) | `hypeframe-storage` (`rusqlite`) | Done |
| **Core & Persistence** | Hardware-backed secret storage (`AES-256-GCM` Android Keystore) | `AndroidKeystoreSecretStore` + `SecretStore` | Done |
| **Home & Onboarding** | First-run onboarding tour, greeting, Create CTA, 4 shortcuts, project CRUD (create, open, duplicate, delete) | `HomeScreen` + `hypeframe-core` | Done |
| **Home & Onboarding** | New Project Sheet (idea chips, aspect 9:16/16:9/1:1/4:5, duration, FPS 30/60, HD, style guides, AI launch) | `HomeScreen` + `hypeframe-core` | Done |
| **Templates** | All 287 bundled OpenMotion templates indexed, searchable, filterable by category | `TemplateCatalog` + `TemplateScreen` | Done |
| **Templates** | Hybrid GSAP Template Runner preview + parameter remix -> editable project + *Belajar Prompt* lessons | `HypeTemplateRunnerWebView` + `TemplateScreen` | Done |
| **Community Prompts** | Browse *Semua* / *Punyaku*, search, share prompt with rules check, report, delete, launch in AI | `BackendClient` + `PromptFeedScreen` | Done |
| **Auto Clipper** | YouTube URL / local source import, YouTube oEmbed fetch, transcript search, Indonesian/English filler stripping | `clipper.rs` + `AutoClipScreen` | Done |
| **Auto Clipper** | Viral moment scoring, customizable word-by-word caption style, hook title, progress bar, source credit -> 9:16 projects | `clipper.rs` + `AutoClipScreen` | Done |
| **Video Editor** | Live stage preview (Native Canvas + Hybrid GSAP toggle), play/pause/scrub, multi-track timeline, magnet snap | `EditorScreen` + `TimelineSession` | Done |
| **Video Editor** | Undo/Redo (50 steps), Add Text/Shape/Stock Media, Split, Duplicate, Move, Speed, Keyframe, Background, Aspect Ratio, Markers & Review Notes | `EditorScreen` + `TimelineSession` | Done |
| **Export & Publish** | Hardware H.264 MP4 encoding (`MediaCodec` + `MediaMuxer`), quality presets + size estimate, MediaStore Gallery save, FileProvider Share, TikTok Publish | `HardwareVideoEncoder` + `GallerySaver` + `BackendClient` | Done |
| **AI Assistant & Tools** | Multi-provider LLM chat (8 providers: Gemini, Claude, OpenRouter + PKCE, DeepSeek, Groq, Mistral, OpenCode Zen, Custom) | `LlmClient` + `AgentOrchestrator` + `AiAssistantDrawer` | Done |
| **AI Assistant & Tools** | All 76 structured AI/MCP video tools + per-tool permission matrix (`auto` / `ask_first` / `denied`) + approval UI + budget logs | `ToolDispatcher` + `SettingsScreen` | Done |
| **Stock & Web Reach** | Live search on NASA, Wikimedia Commons, Internet Archive, Openverse, Pexels, Pixabay + Jina/GitHub/HN/Wikipedia/V2EX + Cloud STT | `StockMediaClient` + `WebReachClient` | Done |
| **MCP & Linux Mini** | Pure-Rust tokenized `127.0.0.1` TCP JSON-RPC 2.0 MCP Server + `KeepAliveForegroundService` + `ProotLinuxManager` (`libproot.so`) + Terminal UI | `hypeframe-mcp` + `KeepAliveForegroundService` + `ProotLinuxManager` | Done |
| **Settings & Themes** | All 10 Settings sub-screens + 4 exact themes (Light, Nila `#14122B`, Arang `#121316`, Hitam OLED `#000000`) + Edge-to-Edge insets | `SettingsScreen` + `HypeFrameTheme` | Done |
