//! OAuth 2.0 PKCE authentication flows (Google Login & OpenRouter PKCE) and session management.

use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use hypeframe_config::{AppConfig, AppError, AppResult, SecretKey, SecretStore};
use hypeframe_core::AccountProfile;
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::sync::Arc;
use url::Url;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PkcePair {
    pub verifier: String,
    pub challenge: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AuthStartResponse {
    pub auth_url: String,
    pub is_mock: bool,
}

/// Generates a RFC 7636 S256 PKCE code verifier & challenge pair.
pub fn generate_pkce() -> PkcePair {
    let mut bytes = [0u8; 32];
    rand::thread_rng().fill_bytes(&mut bytes);
    let verifier = URL_SAFE_NO_PAD.encode(bytes);
    let digest = Sha256::digest(verifier.as_bytes());
    let challenge = URL_SAFE_NO_PAD.encode(digest);
    PkcePair {
        verifier,
        challenge,
    }
}

pub struct AuthService {
    config: AppConfig,
    http: reqwest::Client,
    secrets: Arc<dyn SecretStore>,
}

impl AuthService {
    pub fn new(config: AppConfig, http: reqwest::Client, secrets: Arc<dyn SecretStore>) -> Self {
        Self {
            config,
            http,
            secrets,
        }
    }

    /// Starts Google OAuth PKCE flow (`GET /auth/google?c=<challenge>&a=hypeframe`).
    pub fn start_google_login(&self) -> AppResult<AuthStartResponse> {
        let pkce = generate_pkce();
        self.secrets.set(&SecretKey::PkceVerifier, &pkce.verifier)?;

        if self.config.is_placeholder_backend() {
            // In mock mode, return a deep link callback the app can immediately complete locally.
            let mock_url = format!("{}?k=mock_auth_code_codereel", self.config.auth_redirect_uri);
            return Ok(AuthStartResponse {
                auth_url: mock_url,
                is_mock: true,
            });
        }

        let auth_url = format!(
            "{}/auth/google?c={}&a=codereel",
            self.config.normalized_api_base(),
            urlencoding(&pkce.challenge)
        );
        Ok(AuthStartResponse {
            auth_url,
            is_mock: false,
        })
    }

    /// Completes Google OAuth PKCE callback (`hypeframe://masuk?k=<code>` -> `POST /auth/tukar`).
    pub async fn complete_google_callback(&self, callback_url: &str) -> AppResult<AccountProfile> {
        let parsed = Url::parse(callback_url)
            .map_err(|e| AppError::InvalidInput(format!("URL callback tidak valid: {e}")))?;
        let code = parsed
            .query_pairs()
            .find(|(k, _)| k == "k" || k == "code")
            .map(|(_, v)| v.to_string())
            .ok_or_else(|| AppError::InvalidInput("Kode autentikasi tidak ditemukan di callback.".into()))?;

        let verifier = self
            .secrets
            .get(&SecretKey::PkceVerifier)?
            .ok_or_else(|| AppError::Unauthorized("PKCE verifier tidak ditemukan. Mulai login ulang.".into()))?;
        let _ = self.secrets.delete(&SecretKey::PkceVerifier);

        if self.config.is_placeholder_backend() || code.starts_with("mock_") {
            self.secrets
                .set(&SecretKey::SessionToken, "mock-session-token-local")?;
            return Ok(AccountProfile {
                email: "kreator@codereel.local".to_string(),
                name: "Kreator CodeReel (Mode Lokal)".to_string(),
                avatar_url: None,
                is_mock_session: true,
            });
        }

        let resp = self
            .http
            .post(format!("{}/auth/tukar", self.config.normalized_api_base()))
            .json(&serde_json::json!({ "kode": code, "verifier": verifier }))
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;

        let status = resp.status();
        let body: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;

        if !status.is_success() {
            let msg = body
                .get("pesan")
                .and_then(|v| v.as_str())
                .unwrap_or("Gagal menukar kode login")
                .to_string();
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: msg,
            });
        }

        let token = body
            .get("token")
            .and_then(|v| v.as_str())
            .ok_or_else(|| AppError::InvalidResponse("Token sesi tidak ditemukan".into()))?;
        self.secrets.set(&SecretKey::SessionToken, token)?;

        let profil = body.get("profil").cloned().unwrap_or(serde_json::json!({}));
        Ok(AccountProfile {
            email: profil
                .get("email")
                .and_then(|v| v.as_str())
                .unwrap_or("pengguna@codereel")
                .to_string(),
            name: profil
                .get("nama")
                .and_then(|v| v.as_str())
                .unwrap_or("Pengguna")
                .to_string(),
            avatar_url: profil.get("foto").and_then(|v| v.as_str()).map(|s| s.to_string()),
            is_mock_session: false,
        })
    }

    /// Starts OpenRouter OAuth PKCE flow (`https://openrouter.ai/auth?...`).
    pub fn start_openrouter_oauth(&self) -> AppResult<AuthStartResponse> {
        let pkce = generate_pkce();
        self.secrets
            .set(&SecretKey::OpenRouterPkceVerifier, &pkce.verifier)?;
        let auth_url = format!(
            "https://openrouter.ai/auth?callback_url={}&code_challenge={}&code_challenge_method=S256",
            urlencoding(&self.config.openrouter_redirect_uri),
            urlencoding(&pkce.challenge)
        );
        Ok(AuthStartResponse {
            auth_url,
            is_mock: false,
        })
    }

    /// Exchanges OpenRouter OAuth callback code for an OpenRouter API key stored in Android Keystore.
    pub async fn complete_openrouter_callback(&self, callback_url: &str) -> AppResult<bool> {
        let parsed = Url::parse(callback_url)
            .map_err(|e| AppError::InvalidInput(format!("URL OpenRouter tidak valid: {e}")))?;
        let code = parsed
            .query_pairs()
            .find(|(k, _)| k == "code")
            .map(|(_, v)| v.to_string())
            .ok_or_else(|| AppError::InvalidInput("Parameter 'code' tidak ditemukan.".into()))?;
        let verifier = self
            .secrets
            .get(&SecretKey::OpenRouterPkceVerifier)?
            .ok_or_else(|| AppError::Unauthorized("OpenRouter PKCE verifier hilang.".into()))?;
        let _ = self.secrets.delete(&SecretKey::OpenRouterPkceVerifier);

        let resp = self
            .http
            .post("https://openrouter.ai/api/v1/auth/keys")
            .json(&serde_json::json!({
                "code": code,
                "code_verifier": verifier,
                "code_challenge_method": "S256"
            }))
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;

        let status = resp.status();
        let body: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        if !status.is_success() {
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: body.to_string(),
            });
        }
        let key = body
            .get("key")
            .and_then(|v| v.as_str())
            .ok_or_else(|| AppError::InvalidResponse("OpenRouter tidak mengembalikan kunci API.".into()))?;
        self.secrets
            .set(&SecretKey::LlmApiKey("openrouter".to_string()), key)?;
        Ok(true)
    }

    pub fn logout(&self) -> AppResult<()> {
        self.secrets.delete(&SecretKey::SessionToken)?;
        self.secrets.delete(&SecretKey::TikTokToken)?;
        Ok(())
    }
}

fn urlencoding(input: &str) -> String {
    url::form_urlencoded::byte_serialize(input.as_bytes()).collect()
}
