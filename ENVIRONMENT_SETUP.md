# Environment & Credential Setup — HypeFrame Rust

## Security Architecture

- **Public configuration** (`API_BASE_URL`, redirect URIs, mock toggle) lives in `.env` (loaded into Android `BuildConfig` at build time) — see [.env.example](.env.example).
- **Private credentials** (LLM API keys, Media AI keys, Pexels/Pixabay keys, Google session JWT, PKCE verifiers, TikTok token) are **NEVER** placed in `.env`, `BuildConfig`, APK assets, or SQLite. They are entered at runtime in **Setelan** and encrypted via **Android Keystore (`AES-256-GCM`)** inside `AndroidKeystoreSecretStore`.

## Public Configuration Variables (`.env`)

Copy `.env.example` to `.env` before building if you want to point at your own backend:

| Variable | Default Placeholder | Description |
| :--- | :--- | :--- |
| `API_BASE_URL` | `https://api.example.com` | Base URL for your authorized backend (Auth, Prompts, Cloud Backup, TikTok proxy) |
| `HYPEFRAME_MOCK_BACKEND` | `true` | Set `true` to run Auth, Prompts, Cloud Backup, and TikTok locally in mock/offline mode; set `false` when using a live backend |
| `AUTH_REDIRECT_URI` | `hypeframe://masuk` | Deep-link callback URI registered in `AndroidManifest.xml` for Google PKCE login |
| `OPENROUTER_REDIRECT_URI` | `hypeframe://oauth` | Deep-link callback URI registered in `AndroidManifest.xml` for OpenRouter OAuth PKCE |
| `COMMUNITY_URL` | `https://example.com/community` | Public community link |
| `APP_HOMEPAGE_URL` | `https://example.com` | Public referer sent to OpenRouter (`http-referer`) |

## Runtime User Credentials (Stored in Android Keystore)

Configure these inside the Android app under **Setelan**:
1. **Setelan > Asisten AI**: Enter API keys for any of the 8 supported LLM providers (Google Gemini, Claude API, OpenRouter [or one-tap OAuth], DeepSeek, Groq, Mistral, OpenCode Zen, Custom URL).
2. **Setelan > Media AI, Stok & STT**: Optionally enter keys for OpenAI, ElevenLabs, fal.ai, Atlas Cloud, Pexels, or Pixabay (NASA, Wikimedia Commons, Internet Archive, and Openverse work without keys).
3. **Setelan > Akun**: Sign in via Google OAuth PKCE (or use one-tap local mock login while `HYPEFRAME_MOCK_BACKEND=true`).
