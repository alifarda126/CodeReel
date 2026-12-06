# Domain Glossary — Original HypeFrame Terms -> Rust Identifiers

Ensures consistent naming across all Rust crates, UniFFI bindings, SQLite tables, and Kotlin Compose screens.

| Original HypeFrame Term (ID/JS/Java) | Meaning | Rust Type / Module / Method |
| :--- | :--- | :--- |
| `Proyek` (`videoai.proyek.*`) | Video editing project with resolution, fps, duration, background, layers, markers, notes | `hypeframe_core::model::Project` |
| `Lapisan` (`layers[]`) | Timeline element (`video`, `image`, `text`, `shape`, `sticker`, `motion`, `audio`) | `hypeframe_core::model::Layer` |
| `Keyframes` (`set_keyframe`) | Animated property interpolation points on a layer | `hypeframe_core::model::Keyframe` |
| `Penanda` / `Catatan` (`review_notes`) | Timeline markers and AI/user review notes | `TimelineMarker`, `ReviewNote` |
| `Beranda` (`Vo`) | Home dashboard screen | `HomeScreen` |
| `Template` (`HalamanTemplate`, `indeks.json`) | 287 motion/presenter/studio templates with remix params | `TemplateCatalog`, `TemplateItem`, `TemplateParam` |
| `Ide video` / `Prompt` (`HalamanPrompt`) | Community prompt feed, sharing, preview upload, reporting | `CommunityPrompt`, `PromptService` |
| `Klip otomatis` (`HalamanKlip`, `KlipOtomatis`) | YouTube/local video auto-clipper, transcript, filler removal, word captions | `ClipSource`, `TranscriptSegment`, `ClipProposal`, `CaptionStyle` |
| `Setelan` (`sh`) | Settings hub with 10 sub-screens | `AppSettings`, `SettingsScreen` |
| `Tema` (`terang`, `nila`, `arang`, `hitam`) | 4 UI themes (Light, Indigo Dark, Charcoal, OLED Black) | `AppTheme` (`Light`, `Nila`, `Arang`, `Hitam`) |
| `Penyedia` (`penyedia.js`) | 8 LLM chat providers (Gemini, Claude, OpenRouter, DeepSeek, Groq, Mistral, OpenCode Zen, Custom) | `LlmProviderKind`, `LlmProviderConfig` |
| `Media AI` (`mediaAi.js`) | Image/Video/TTS/Music generators (Gemini, OpenAI, ElevenLabs, fal.ai, Atlas Cloud) | `MediaProviderKind`, `MediaGenerationRequest` |
| `Stok` (`stok.js`) | Free stock/archive search (NASA, Wikimedia, Internet Archive, Openverse, Pexels, Pixabay) | `StockSource`, `StockSearchResult` |
| `Jangkau` (`jangkau.js`) | Web link reader & source search (Jina, GitHub, HN, Wikipedia, V2EX, YouTube oEmbed) | `WebReachClient` |
| `STT` (`stt.js`, `whisper.js`) | Speech-to-text transcription (On-device Whisper, Groq, OpenAI, ElevenLabs Scribe) | `SttEngine`, `TranscriptResult` |
| `Izin alat AI` (`hf.izin.v2`) | Per-tool execution permission (`Auto`, `AskFirst`, `Denied`) | `ToolPermissionPolicy`, `ToolPermissionMode` |
| `Skill` (`hf.skill.*`) | Built-in and user-defined AI video instruction skills + attached files | `Skill`, `SkillFile` |
| `Identitas merek` (`hf.merek`) | Brand Kit (name, colors, fonts, logo asset IDs, tone guidelines) | `BrandKit` |
| `Anggaran` (`hf.anggaran*`) | Token & cost budget tracker and spend limits | `BudgetConfig`, `BudgetEntry` |
| `EncoderVideoPlugin` | Hardware MediaCodec AVC/AAC + EGL14 Surface + MediaMuxer MP4 encoder | `HardwareVideoEncoder` (Kotlin) + `RenderJob` (Rust) |
| `PerangkatVideoPlugin` | Gallery saver (MediaStore) & system edge bar color/insets controller | `GallerySaver` (Kotlin) |
| `JagaHidupService` | `FOREGROUND_SERVICE_SPECIAL_USE` keeping MCP/AI connection alive | `KeepAliveForegroundService` (Kotlin) |
| `LinuxPlugin` / `TerminalNativePlugin` | PRoot Ubuntu 24.04 runner, PTY terminal, local `127.0.0.1` MCP bridge | `ProotLinuxManager` (Kotlin) + `LocalMcpServer` (Rust) |
