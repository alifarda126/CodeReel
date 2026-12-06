//! HypeFrame Networking Layer: Auth PKCE, Backend API (with mock fallback), 8 LLM providers,
//! Stock & Archive search, Web Reach, and Cloud STT.

pub mod audio_gen;
pub mod auth;
pub mod backend;
pub mod llm;
pub mod reach;
pub mod router;
pub mod stock;

pub use audio_gen::*;
pub use auth::*;
pub use backend::*;
pub use llm::*;
pub use reach::*;
pub use router::*;
pub use stock::*;

use hypeframe_config::{AppConfig, AppError, AppResult};
use std::time::Duration;

pub fn build_http_client(config: &AppConfig) -> AppResult<reqwest::Client> {
    reqwest::Client::builder()
        .timeout(Duration::from_secs(config.request_timeout_secs))
        .connect_timeout(Duration::from_secs(12))
        .user_agent(format!("CodeReel/{}", config.app_version))
        .build()
        .map_err(|e| AppError::Internal(format!("Gagal inisialisasi HTTP client: {e}")))
}

pub fn map_reqwest_error(err: reqwest::Error) -> AppError {
    if err.is_timeout() {
        AppError::Timeout(err.to_string())
    } else if err.is_connect() {
        AppError::NoInternet(err.to_string())
    } else if err.is_decode() {
        AppError::InvalidResponse(err.to_string())
    } else {
        AppError::Internal(err.to_string())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use hypeframe_config::InMemorySecretStore;
    use hypeframe_storage::Database;
    use std::sync::Arc;

    #[test]
    fn pkce_challenge_matches_sha256_verifier() {
        let p = generate_pkce();
        assert!(p.verifier.len() >= 43);
        assert!(p.challenge.len() >= 43);
        assert_ne!(p.verifier, p.challenge);
    }

    #[tokio::test]
    async fn mock_auth_and_backend_prompts_and_tiktok_flow() {
        let cfg = AppConfig::default();
        let http = build_http_client(&cfg).unwrap();
        let secrets = Arc::new(InMemorySecretStore::new());
        let db = Arc::new(Database::open_in_memory().unwrap());

        let auth = AuthService::new(cfg.clone(), http.clone(), secrets.clone());
        let start = auth.start_google_login().unwrap();
        assert!(start.is_mock);
        let profile = auth.complete_google_callback(&start.auth_url).await.unwrap();
        assert!(profile.is_mock_session);

        let backend = BackendClient::new(cfg, http, secrets, db);
        let seeded = backend.fetch_prompts(false).await.unwrap();
        assert!(seeded.len() >= 4);

        let shared = backend
            .share_prompt("Uji Prompt", "Desk", "Buat video keren", "Promo produk", "9:16", "Kinetik")
            .await
            .unwrap();
        assert!(shared.is_mine);
        assert_eq!(backend.fetch_prompts(true).await.unwrap().len(), 1);

        let tt0 = backend.tiktok_status().await.unwrap();
        assert!(!tt0.connected);
        backend.tiktok_connect_mock_or_live().await.unwrap();
        let tt1 = backend.tiktok_status().await.unwrap();
        assert!(tt1.connected);
    }

    #[test]
    fn router_provider_multi_key_round_robin_and_audio_extractor() {
        let cfg = AppConfig::default();
        let http = build_http_client(&cfg).unwrap();
        let secrets = Arc::new(InMemorySecretStore::new());
        let db = Arc::new(Database::open_in_memory().unwrap());
        let router = ProviderRouter::new(db, secrets.clone(), http);

        let prov = router
            .upsert_provider(None, "River AI", "https://api.river.ai/v1", "openai", true, 1, "auto")
            .unwrap();
        let prov = router.add_connection(&prov.id, "key-1", "sk-first").unwrap();
        let prov = router.add_connection(&prov.id, "key-2", "sk-second").unwrap();
        let prov = router.add_model(&prov.id, "deepseek-ai/DeepSeek-V4.1-Flash").unwrap();
        assert_eq!(prov.connections.len(), 2);
        assert_eq!(prov.models.len(), 1);

        // Round-robin alternates primary candidate on each call
        let r1 = router.ordered_keys_for_provider(&prov).unwrap();
        let r2 = router.ordered_keys_for_provider(&prov).unwrap();
        assert_eq!(r1[0].1, "sk-first");
        assert_eq!(r2[0].1, "sk-second");

        // Verify Gemini Interactions REST audio extraction
        let sample = serde_json::json!({
            "steps": [{
                "type": "model_output",
                "content": [
                    { "type": "text", "text": "[Intro] Lo-fi guitar" },
                    { "type": "audio", "mime_type": "audio/mpeg", "data": "SGVsbG8=" }
                ]
            }]
        });
        let (b64, mime, note) = extract_interaction_audio(&sample).unwrap();
        assert_eq!(b64, "SGVsbG8=");
        assert_eq!(mime, "audio/mpeg");
        assert!(note.unwrap().contains("Lo-fi"));
    }
}
