//! Configuration loaded strictly from environment variables (Zerops Vault / .env).
//! Zero secrets are hardcoded in source code.

use std::env;

#[derive(Debug, Clone)]
pub struct ServerConfig {
    pub host: String,
    pub port: u16,
    pub public_base_url: String,
    pub database_url: String,
    pub jwt_secret: String,
    pub auth_redirect_uri: String,
    /// Optional comma-separated list of Google emails allowed to log in (recommended for personal use!).
    pub allowed_emails: Vec<String>,
    pub google_client_id: Option<String>,
    pub google_client_secret: Option<String>,
    pub tiktok_client_key: Option<String>,
    pub tiktok_client_secret: Option<String>,
    /// Optional personal master key to mint a token without configuring Google OAuth.
    pub personal_master_key: Option<String>,
    /// Directory for uploaded prompt preview files (or mount Zerops shared storage).
    pub previews_dir: String,
}

impl ServerConfig {
    pub fn from_env() -> Self {
        let host = env::var("HOST").unwrap_or_else(|_| "0.0.0.0".to_string());
        let port = env::var("PORT")
            .ok()
            .and_then(|v| v.parse::<u16>().ok())
            .unwrap_or(8080);

        let public_base_url = env::var("PUBLIC_BASE_URL")
            .unwrap_or_else(|_| format!("http://127.0.0.1:{port}"))
            .trim_end_matches('/')
            .to_string();

        // Zerops injects `db_connectionString` automatically if PostgreSQL service is named `db`
        let database_url = env::var("DATABASE_URL")
            .or_else(|_| env::var("db_connectionString"))
            .unwrap_or_else(|_| "sqlite://codereel-backend.db?mode=rwc".to_string());

        let jwt_secret = env::var("JWT_SECRET")
            .ok()
            .filter(|s| s.len() >= 16)
            .unwrap_or_else(|| "dev-insecure-jwt-secret-change-in-zerops".to_string());

        let auth_redirect_uri = env::var("AUTH_REDIRECT_URI")
            .unwrap_or_else(|_| "codereel://masuk".to_string());

        let allowed_emails = env::var("ALLOWED_EMAILS")
            .unwrap_or_default()
            .split(',')
            .map(|s| s.trim().to_lowercase())
            .filter(|s| !s.is_empty())
            .collect();

        let opt_env = |k: &str| {
            env::var(k)
                .ok()
                .map(|s| s.trim().to_string())
                .filter(|s| !s.is_empty() && !s.starts_with("REPLACE_WITH"))
        };

        Self {
            host,
            port,
            public_base_url,
            database_url,
            jwt_secret,
            auth_redirect_uri,
            allowed_emails,
            google_client_id: opt_env("GOOGLE_CLIENT_ID"),
            google_client_secret: opt_env("GOOGLE_CLIENT_SECRET"),
            tiktok_client_key: opt_env("TIKTOK_CLIENT_KEY"),
            tiktok_client_secret: opt_env("TIKTOK_CLIENT_SECRET"),
            personal_master_key: opt_env("PERSONAL_MASTER_KEY"),
            previews_dir: env::var("PREVIEWS_DIR").unwrap_or_else(|_| "./data/previews".to_string()),
        }
    }

    pub fn google_enabled(&self) -> bool {
        self.google_client_id.is_some() && self.google_client_secret.is_some()
    }

    pub fn tiktok_enabled(&self) -> bool {
        self.tiktok_client_key.is_some() && self.tiktok_client_secret.is_some()
    }

    pub fn is_email_allowed(&self, email: &str) -> bool {
        if self.allowed_emails.is_empty() {
            return true;
        }
        let target = email.trim().to_lowercase();
        self.allowed_emails.iter().any(|e| e == &target)
    }
}
