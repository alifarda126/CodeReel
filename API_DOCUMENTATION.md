# API Documentation — HypeFrame Rust

All network calls are implemented in Rust (`crates/hypeframe-net`) using `tokio` + `reqwest` (`rustls-tls`) with structured timeout, offline, 401/session-expired, and server error handling.

## 1. Primary Backend API (`API_BASE_URL`)

Configured via `BuildConfig.API_BASE_URL` (default placeholder `https://api.example.com` with `MOCK_BACKEND=true` for offline/local operation).

| Endpoint | Method | Auth | Request / Query | Response / Purpose |
| :--- | :--- | :--- | :--- | :--- |
| `/auth/status` | `GET` | Public | — | Check whether Google OAuth is enabled on server |
| `/auth/google` | `GET` | Public | `?c=<pkce_s256>&a=hypeframe` | Opens OAuth browser flow redirecting to `hypeframe://masuk?k=<code>` |
| `/auth/tukar` | `POST` | Public | `{"kode", "verifier"}` | Exchanges PKCE code + verifier for Bearer `token` & `profil` |
| `/akun/cadangan` | `GET` / `POST` | Bearer | Project snapshot JSON | List or upload cloud project backups |
| `/akun/cadangan/{id}` | `GET` / `DELETE` | Bearer | — | Restore or delete a specific cloud backup |
| `/akun/keluar` | `POST` | Bearer | — | Revoke server session |
| `/akun/hapus` | `DELETE` | Bearer | — | Delete account data |
| `/prompt` | `GET` / `POST` | Bearer | `{"judul","ringkas","prompt","jenis","format","gaya"}` | Browse or publish community video prompts |
| `/prompt/punyaku` | `GET` | Bearer | — | List user's own published prompts |
| `/prompt/{id}/pratinjau` | `PUT` | Bearer | Binary preview media | Upload prompt preview image/video |
| `/prompt/{id}` | `DELETE` | Bearer | — | Delete user's prompt |
| `/prompt/{id}/lapor` | `POST` | Bearer | — | Report abusive prompt |
| `/tiktok/status` | `GET` | Bearer | — | Check TikTok OAuth connection state |
| `/tiktok/masuk` | `POST` | Bearer | — | Start TikTok OAuth connection |
| `/tiktok/kreator` | `GET` | Bearer | — | Fetch connected TikTok creator handle & limits |
| `/tiktok/kirim` | `POST` | Bearer | `TikTokPublishRequest` | Submit rendered video to TikTok publish/draft API |
| `/tiktok/putus` | `POST` | Bearer | — | Disconnect TikTok integration |

## 2. LLM Chat Providers (User Keys in Android Keystore)

| Provider ID | Wire Format | Base URL | Auth Header |
| :--- | :--- | :--- | :--- |
| `gemini` | Google Gemini REST | `https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent` | `x-goog-api-key` |
| `claude` | Anthropic Messages | `https://api.anthropic.com/v1/messages` | `x-api-key`, `anthropic-version: 2023-06-01` |
| `openrouter` | OpenAI-Compatible (+ OAuth PKCE `https://openrouter.ai/api/v1/auth/keys`) | `https://openrouter.ai/api/v1/chat/completions` | `Authorization: Bearer`, `x-title`, `http-referer` |
| `deepseek` | OpenAI-Compatible | `https://api.deepseek.com/v1/chat/completions` | `Authorization: Bearer` |
| `groq` | OpenAI-Compatible | `https://api.groq.com/openai/v1/chat/completions` | `Authorization: Bearer` |
| `mistral` | OpenAI-Compatible | `https://api.mistral.ai/v1/chat/completions` | `Authorization: Bearer` |
| `opencode` | OpenAI-Compatible | `https://opencode.ai/zen/v1/chat/completions` | `Authorization: Bearer` |
| `custom` | OpenAI-Compatible | User-defined `custom_llm_base_url` | `Authorization: Bearer` |

## 3. Stock Media, Web Reach & Speech-to-Text APIs

- **Keyless Stock & Archive**: NASA (`images-api.nasa.gov/search`), Wikimedia Commons (`commons.wikimedia.org/w/api.php`), Internet Archive (`archive.org/advancedsearch.php`), Openverse (`api.openverse.org/v1/{images|audio}/`).
- **Keyed Stock**: Pexels (`api.pexels.com`), Pixabay (`pixabay.com/api/`).
- **Web Reach (`jangkau`)**: Jina Reader (`r.jina.ai/{url}`), YouTube oEmbed (`youtube.com/oembed`), GitHub Search REST API, Hacker News Algolia API, Wikipedia MediaWiki API, V2EX API.
- **Cloud STT**: Groq Whisper (`whisper-large-v3-turbo`), OpenAI Whisper (`whisper-1`), ElevenLabs Scribe (`scribe_v1`).

## 4. Local Tokenized MCP Server (`hypeframe-mcp`)

- **Transport**: Loopback TCP `127.0.0.1:<ephemeral_port>`
- **Handshake**: Line 1 must be `AUTH <48-char-hex-token>`, followed by newline-delimited JSON-RPC 2.0 (`initialize`, `tools/list`, `tools/call`).
- **Exposed Tools**: All 76 HypeFrame video-editing, template, stock, web reach, render, and auto-clip tools.
