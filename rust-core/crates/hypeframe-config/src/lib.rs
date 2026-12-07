//! Centralized public configuration, error taxonomy, provider catalog, and secret storage traits.
//! Private secrets are never stored in config files or logs; they flow through `SecretStore`.

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::RwLock;
use thiserror::Error;

/// Unified application error taxonomy covering network, auth, database, validation, permissions, and media.
#[derive(Debug, Error)]
pub enum AppError {
    #[error("Tidak ada koneksi internet: {0}")]
    NoInternet(String),

    #[error("Permintaan ke server melebihi batas waktu (timeout): {0}")]
    Timeout(String),

    #[error("Akses tidak diizinkan (401 Unauthorized): {0}")]
    Unauthorized(String),

    #[error("Sesi login telah berakhir. Silakan masuk kembali.")]
    SessionExpired,

    #[error("Respons server tidak valid: {0}")]
    InvalidResponse(String),

    #[error("Server bermasalah (HTTP {status}): {message}")]
    ServerError { status: u16, message: String },

    #[error("Input tidak valid: {0}")]
    InvalidInput(String),

    #[error("Data tidak ditemukan: {0}")]
    NotFound(String),

    #[error("Izin ditolak: {0}")]
    PermissionDenied(String),

    #[error("Kesalahan penyimpanan lokal (SQLite): {0}")]
    Database(String),

    #[error("Kesalahan berkas I/O: {0}")]
    Io(String),

    #[error("Kesalahan serialisasi data: {0}")]
    Serialization(String),

    #[error("Aksi alat AI dibatalkan atau menunggu persetujuan pengguna: {0}")]
    ToolApprovalRequired(String),

    #[error("Kesalahan render video: {0}")]
    RenderError(String),

    #[error("Kesalahan internal: {0}")]
    Internal(String),
}

impl AppError {
    /// Human-readable user-facing message safe to show in Android UI dialogs/snackbars.
    /// Never exposes raw API keys or stack internals.
    pub fn user_message(&self) -> String {
        match self {
            AppError::NoInternet(_) => {
                "Tidak ada koneksi internet. Periksa jaringan Anda lalu coba lagi.".to_string()
            }
            AppError::Timeout(_) => {
                "Koneksi terlalu lambat dan melebihi batas waktu. Coba lagi sebentar.".to_string()
            }
            AppError::Unauthorized(msg) => {
                if msg.trim().is_empty() {
                    "Kunci API atau autentikasi ditolak. Periksa pengaturan kunci di Setelan.".to_string()
                } else {
                    msg.clone()
                }
            }
            AppError::SessionExpired => {
                "Sesi login berakhir. Silakan masuk ulang melalui menu Setelan > Akun.".to_string()
            }
            AppError::InvalidResponse(_) => {
                "Respons dari layanan tidak dapat dibaca. Coba lagi nanti.".to_string()
            }
            AppError::ServerError { status, message } => {
                format!("Layanan sedang bermasalah (kode {status}): {message}")
            }
            AppError::InvalidInput(msg) => msg.clone(),
            AppError::NotFound(msg) => format!("Tidak ditemukan: {msg}"),
            AppError::PermissionDenied(msg) => format!("Izin diperlukan: {msg}"),
            AppError::Database(_) => {
                "Gagal mengakses database lokal aplikasi. Pastikan ruang penyimpanan cukup.".to_string()
            }
            AppError::Io(msg) => format!("Gagal membaca/menulis berkas: {msg}"),
            AppError::Serialization(_) => "Format data proyek atau respons rusak.".to_string(),
            AppError::ToolApprovalRequired(tool) => {
                format!("Alat '{tool}' memerlukan persetujuan Anda sebelum dijalankan.")
            }
            AppError::RenderError(msg) => format!("Gagal merender video: {msg}"),
            AppError::Internal(msg) => format!("Terjadi kesalahan: {msg}"),
        }
    }

    /// Stable machine-readable error code for FFI / UI handling.
    pub fn code(&self) -> &'static str {
        match self {
            AppError::NoInternet(_) => "NO_INTERNET",
            AppError::Timeout(_) => "TIMEOUT",
            AppError::Unauthorized(_) => "UNAUTHORIZED",
            AppError::SessionExpired => "SESSION_EXPIRED",
            AppError::InvalidResponse(_) => "INVALID_RESPONSE",
            AppError::ServerError { .. } => "SERVER_ERROR",
            AppError::InvalidInput(_) => "INVALID_INPUT",
            AppError::NotFound(_) => "NOT_FOUND",
            AppError::PermissionDenied(_) => "PERMISSION_DENIED",
            AppError::Database(_) => "DATABASE_ERROR",
            AppError::Io(_) => "IO_ERROR",
            AppError::Serialization(_) => "SERIALIZATION_ERROR",
            AppError::ToolApprovalRequired(_) => "APPROVAL_REQUIRED",
            AppError::RenderError(_) => "RENDER_ERROR",
            AppError::Internal(_) => "INTERNAL_ERROR",
        }
    }
}

pub type AppResult<T> = Result<T, AppError>;

/// Centralized public (non-secret) configuration.
/// Replaceable via environment variables, Android BuildConfig, or runtime settings.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AppConfig {
    /// Primary backend API base URL (placeholder by default; no private secrets included).
    pub api_base_url: String,
    /// When true (or when api_base_url is placeholder), backend endpoints serve deterministic mock responses.
    pub mock_backend: bool,
    /// Deep link redirect URI for Google OAuth PKCE flow (`hypeframe://masuk`).
    pub auth_redirect_uri: String,
    /// Deep link redirect URI for OpenRouter OAuth PKCE flow (`hypeframe://oauth`).
    pub openrouter_redirect_uri: String,
    /// Public community URL shown in interstitial / about screen.
    pub community_url: String,
    /// Public homepage / referer URL.
    pub app_homepage_url: String,
    /// Full path to local SQLite database file.
    pub database_path: String,
    /// Full path to app private files directory for media assets, exports, and PRoot rootfs.
    pub files_dir: String,
    /// HTTP request timeout in seconds.
    pub request_timeout_secs: u64,
    /// Application semantic version matching reference parity.
    pub app_version: String,
}

impl Default for AppConfig {
    fn default() -> Self {
        Self {
            api_base_url: "https://api.example.com".to_string(),
            mock_backend: true,
            auth_redirect_uri: "codereel://masuk".to_string(),
            openrouter_redirect_uri: "codereel://oauth".to_string(),
            community_url: "https://example.com/community".to_string(),
            app_homepage_url: "https://example.com".to_string(),
            database_path: "codereel.db".to_string(),
            files_dir: ".".to_string(),
            request_timeout_secs: 30,
            app_version: "0.34.0".to_string(),
        }
    }
}

impl AppConfig {
    pub fn validate(&self) -> AppResult<()> {
        if self.api_base_url.trim().is_empty() {
            return Err(AppError::InvalidInput(
                "API_BASE_URL tidak boleh kosong".to_string(),
            ));
        }
        url::Url::parse(&self.api_base_url)
            .map_err(|e| AppError::InvalidInput(format!("API_BASE_URL tidak valid: {e}")))?;
        if self.database_path.trim().is_empty() {
            return Err(AppError::InvalidInput(
                "database_path tidak boleh kosong".to_string(),
            ));
        }
        if self.request_timeout_secs == 0 || self.request_timeout_secs > 300 {
            return Err(AppError::InvalidInput(
                "request_timeout_secs harus antara 1 dan 300 detik".to_string(),
            ));
        }
        Ok(())
    }

    pub fn is_placeholder_backend(&self) -> bool {
        self.mock_backend
            || self.api_base_url.contains("example.com")
            || self.api_base_url.contains("REPLACE_WITH")
    }

    pub fn normalized_api_base(&self) -> String {
        self.api_base_url.trim_end_matches('/').to_string()
    }
}

/// Typed key identifiers for sensitive credentials stored in Android Keystore.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize)]
pub enum SecretKey {
    SessionToken,
    PkceVerifier,
    OpenRouterPkceVerifier,
    LlmApiKey(String),
    RouterConnectionKey(String),
    MediaApiKey(String),
    StockApiKey(String),
    SttApiKey(String),
    TikTokToken,
    McpLocalToken,
}

impl SecretKey {
    pub fn storage_key(&self) -> String {
        match self {
            SecretKey::SessionToken => "secret.auth.session_token".to_string(),
            SecretKey::PkceVerifier => "secret.auth.pkce_verifier".to_string(),
            SecretKey::OpenRouterPkceVerifier => "secret.openrouter.pkce_verifier".to_string(),
            SecretKey::LlmApiKey(p) => format!("secret.llm.key.{}", sanitize_key(p)),
            SecretKey::RouterConnectionKey(cid) => format!("secret.router.conn.{}", sanitize_key(cid)),
            SecretKey::MediaApiKey(p) => format!("secret.media.key.{}", sanitize_key(p)),
            SecretKey::StockApiKey(p) => format!("secret.stock.key.{}", sanitize_key(p)),
            SecretKey::SttApiKey(p) => format!("secret.stt.key.{}", sanitize_key(p)),
            SecretKey::TikTokToken => "secret.tiktok.token".to_string(),
            SecretKey::McpLocalToken => "secret.mcp.local_token".to_string(),
        }
    }
}

fn sanitize_key(raw: &str) -> String {
    raw.chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '_' || c == '-' {
                c.to_ascii_lowercase()
            } else {
                '_'
            }
        })
        .collect()
}

/// Abstract secret storage backend.
/// Implemented in Kotlin using Android Keystore (AES-256-GCM) and passed into Rust via UniFFI.
pub trait SecretStore: Send + Sync {
    fn get_secret(&self, key: &str) -> AppResult<Option<String>>;
    fn set_secret(&self, key: &str, value: &str) -> AppResult<()>;
    fn delete_secret(&self, key: &str) -> AppResult<()>;

    fn get(&self, key: &SecretKey) -> AppResult<Option<String>> {
        self.get_secret(&key.storage_key())
    }

    fn set(&self, key: &SecretKey, value: &str) -> AppResult<()> {
        if value.trim().is_empty() {
            return self.delete(key);
        }
        self.set_secret(&key.storage_key(), value.trim())
    }

    fn delete(&self, key: &SecretKey) -> AppResult<()> {
        self.delete_secret(&key.storage_key())
    }

    fn has(&self, key: &SecretKey) -> AppResult<bool> {
        Ok(self.get(key)?.is_some_and(|v| !v.trim().is_empty()))
    }
}

/// Thread-safe in-memory SecretStore used for unit tests and CLI smoke tests.
#[derive(Default)]
pub struct InMemorySecretStore {
    inner: RwLock<HashMap<String, String>>,
}

impl InMemorySecretStore {
    pub fn new() -> Self {
        Self::default()
    }
}

impl SecretStore for InMemorySecretStore {
    fn get_secret(&self, key: &str) -> AppResult<Option<String>> {
        let guard = self
            .inner
            .read()
            .map_err(|_| AppError::Internal("SecretStore read lock poisoned".to_string()))?;
        Ok(guard.get(key).cloned())
    }

    fn set_secret(&self, key: &str, value: &str) -> AppResult<()> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| AppError::Internal("SecretStore write lock poisoned".to_string()))?;
        guard.insert(key.to_string(), value.to_string());
        Ok(())
    }

    fn delete_secret(&self, key: &str) -> AppResult<()> {
        let mut guard = self
            .inner
            .write()
            .map_err(|_| AppError::Internal("SecretStore write lock poisoned".to_string()))?;
        guard.remove(key);
        Ok(())
    }
}

/// Supported LLM provider metadata matching HypeFrame v0.34 (`penyedia.js`).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LlmProviderDescriptor {
    pub id: String,
    pub name: String,
    pub default_base_url: String,
    pub default_model: String,
    pub api_key_help_url: String,
    pub supports_oauth_pkce: bool,
    pub wire_format: LlmWireFormat,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum LlmWireFormat {
    OpenAiCompatible,
    AnthropicMessages,
    GoogleGemini,
}

/// Returns all 8 LLM providers discovered in HypeFrame v0.34.
pub fn builtin_llm_providers() -> Vec<LlmProviderDescriptor> {
    vec![
        LlmProviderDescriptor {
            id: "gemini".to_string(),
            name: "Google Gemini".to_string(),
            default_base_url: "https://generativelanguage.googleapis.com/v1beta".to_string(),
            default_model: "gemini-2.5-flash".to_string(),
            api_key_help_url: "https://aistudio.google.com/apikey".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::GoogleGemini,
        },
        LlmProviderDescriptor {
            id: "claude".to_string(),
            name: "Claude API".to_string(),
            default_base_url: "https://api.anthropic.com/v1".to_string(),
            default_model: "claude-sonnet-4-20250514".to_string(),
            api_key_help_url: "https://console.anthropic.com/settings/keys".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::AnthropicMessages,
        },
        LlmProviderDescriptor {
            id: "openrouter".to_string(),
            name: "OpenRouter".to_string(),
            default_base_url: "https://openrouter.ai/api/v1".to_string(),
            default_model: "google/gemini-2.5-flash".to_string(),
            api_key_help_url: "https://openrouter.ai/keys".to_string(),
            supports_oauth_pkce: true,
            wire_format: LlmWireFormat::OpenAiCompatible,
        },
        LlmProviderDescriptor {
            id: "deepseek".to_string(),
            name: "DeepSeek".to_string(),
            default_base_url: "https://api.deepseek.com/v1".to_string(),
            default_model: "deepseek-chat".to_string(),
            api_key_help_url: "https://platform.deepseek.com/api_keys".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::OpenAiCompatible,
        },
        LlmProviderDescriptor {
            id: "groq".to_string(),
            name: "Groq".to_string(),
            default_base_url: "https://api.groq.com/openai/v1".to_string(),
            default_model: "llama-3.3-70b-versatile".to_string(),
            api_key_help_url: "https://console.groq.com/keys".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::OpenAiCompatible,
        },
        LlmProviderDescriptor {
            id: "mistral".to_string(),
            name: "Mistral".to_string(),
            default_base_url: "https://api.mistral.ai/v1".to_string(),
            default_model: "mistral-large-latest".to_string(),
            api_key_help_url: "https://console.mistral.ai/api-keys".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::OpenAiCompatible,
        },
        LlmProviderDescriptor {
            id: "opencode".to_string(),
            name: "OpenCode Zen".to_string(),
            default_base_url: "https://opencode.ai/zen/v1".to_string(),
            default_model: "grok-code".to_string(),
            api_key_help_url: "https://opencode.ai/auth".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::OpenAiCompatible,
        },
        LlmProviderDescriptor {
            id: "custom".to_string(),
            name: "Alamat lain".to_string(),
            default_base_url: "https://contoh.com/v1".to_string(),
            default_model: "default".to_string(),
            api_key_help_url: "".to_string(),
            supports_oauth_pkce: false,
            wire_format: LlmWireFormat::OpenAiCompatible,
        },
    ]
}

/// Supported AI Media generation providers matching `mediaAi.js`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MediaProviderDescriptor {
    pub id: String,
    pub name: String,
    pub base_url: String,
    pub capabilities: Vec<String>,
    pub api_key_help_url: String,
}

pub fn builtin_media_providers() -> Vec<MediaProviderDescriptor> {
    vec![
        MediaProviderDescriptor {
            id: "gemini".to_string(),
            name: "Google AI Studio (VO TTS / Image / Video)".to_string(),
            base_url: "https://generativelanguage.googleapis.com/v1beta".to_string(),
            capabilities: vec!["tts".to_string(), "image".to_string(), "video".to_string()],
            api_key_help_url: "https://aistudio.google.com/apikey".to_string(),
        },
        MediaProviderDescriptor {
            id: "google_flow_music".to_string(),
            name: "Google Flow / Lyria Music (BGM)".to_string(),
            base_url: "https://generativelanguage.googleapis.com/v1beta".to_string(),
            capabilities: vec!["music".to_string(), "bgm".to_string()],
            api_key_help_url: "https://aistudio.google.com/apikey".to_string(),
        },
        MediaProviderDescriptor {
            id: "openai".to_string(),
            name: "OpenAI".to_string(),
            base_url: "https://api.openai.com/v1".to_string(),
            capabilities: vec!["image".to_string(), "tts".to_string(), "stt".to_string()],
            api_key_help_url: "https://platform.openai.com/api-keys".to_string(),
        },
        MediaProviderDescriptor {
            id: "elevenlabs".to_string(),
            name: "ElevenLabs".to_string(),
            base_url: "https://api.elevenlabs.io/v1".to_string(),
            capabilities: vec!["tts".to_string(), "sfx".to_string(), "stt".to_string()],
            api_key_help_url: "https://elevenlabs.io/app/settings/api-keys".to_string(),
        },
        MediaProviderDescriptor {
            id: "fal".to_string(),
            name: "fal.ai".to_string(),
            base_url: "https://queue.fal.run".to_string(),
            capabilities: vec!["image".to_string(), "video".to_string(), "music".to_string()],
            api_key_help_url: "https://fal.ai/dashboard/keys".to_string(),
        },
        MediaProviderDescriptor {
            id: "atlascloud".to_string(),
            name: "Atlas Cloud".to_string(),
            base_url: "https://api.atlascloud.ai/api/v1/model".to_string(),
            capabilities: vec!["image".to_string(), "video".to_string()],
            api_key_help_url: "https://www.atlascloud.ai/console/api-keys".to_string(),
        },
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn default_config_is_valid_and_mock() {
        let cfg = AppConfig::default();
        assert!(cfg.validate().is_ok());
        assert!(cfg.is_placeholder_backend());
        assert_eq!(cfg.normalized_api_base(), "https://api.example.com");
    }

    #[test]
    fn invalid_config_rejected() {
        let mut cfg = AppConfig::default();
        cfg.api_base_url = "not-a-url".to_string();
        assert!(cfg.validate().is_err());

        cfg.api_base_url = "https://api.valid.dev".to_string();
        cfg.request_timeout_secs = 0;
        assert!(cfg.validate().is_err());
    }

    #[test]
    fn secret_store_roundtrip_and_sanitize() {
        let store = InMemorySecretStore::new();
        let key = SecretKey::LlmApiKey("OpenRouter/Test".to_string());
        assert_eq!(key.storage_key(), "secret.llm.key.openrouter_test");
        assert!(!store.has(&key).unwrap());
        store.set(&key, "  sk-test-123  ").unwrap();
        assert_eq!(store.get(&key).unwrap().as_deref(), Some("sk-test-123"));
        store.set(&key, "   ").unwrap();
        assert!(!store.has(&key).unwrap());
    }

    #[test]
    fn provider_catalogs_complete() {
        assert_eq!(builtin_llm_providers().len(), 8);
        assert_eq!(builtin_media_providers().len(), 6);
    }
}
