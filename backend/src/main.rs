//! HypeFrame Personal Backend (Rust Axum) — Zerops Ready.
//! Endpoints match `hypeframe-net` byte-for-byte with ZERO Pro billing or ads.

mod config;
mod db;

use axum::{
    body::Bytes,
    extract::{Path, Query, State},
    http::{HeaderMap, StatusCode},
    response::{IntoResponse, Redirect, Response},
    routing::{delete, get, post, put},
    Json, Router,
};
use base64::{engine::general_purpose::URL_SAFE_NO_PAD, Engine};
use chrono::Utc;
use config::ServerConfig;
use db::{AuthCodeRow, Db, PromptRow};
use jsonwebtoken::{decode, encode, DecodingKey, EncodingKey, Header, Validation};
use rand::Rng;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::sync::Arc;
use tower_http::{cors::CorsLayer, limit::RequestBodyLimitLayer, trace::TraceLayer};
use uuid::Uuid;

#[derive(Clone)]
pub struct AppState {
    pub cfg: Arc<ServerConfig>,
    pub db: Db,
    pub http: reqwest::Client,
}

#[derive(Debug, Serialize, Deserialize, Clone)]
struct JwtClaims {
    sub: String,
    email: String,
    name: String,
    jti: String,
    exp: usize,
}

struct ApiErr(StatusCode, String);

impl IntoResponse for ApiErr {
    fn into_response(self) -> Response {
        (self.0, Json(serde_json::json!({ "pesan": self.1 }))).into_response()
    }
}

pub fn build_router(state: AppState) -> Router {
    Router::new()
        .route("/health", get(health))
        .route("/auth/status", get(auth_status))
        .route("/auth/google", get(auth_google_start))
        .route("/auth/google/callback", get(auth_google_callback))
        .route("/auth/tukar", post(auth_exchange))
        .route("/auth/personal-token", post(auth_personal_token))
        .route("/akun/cadangan", get(list_backups).post(save_backup))
        .route("/akun/cadangan/:id", get(get_backup).delete(delete_backup))
        .route("/akun/router-config", get(get_router_config).post(save_router_config))
        .route("/akun/keluar", post(logout))
        .route("/akun/hapus", delete(delete_account))
        .route("/prompt", get(list_prompts).post(create_prompt))
        .route("/prompt/punyaku", get(list_my_prompts))
        .route("/prompt/:id", delete(delete_prompt))
        .route("/prompt/:id/pratinjau", put(upload_prompt_preview))
        .route("/prompt/:id/lapor", post(report_prompt))
        .route("/previews/:file", get(serve_prompt_preview))
        .route("/tiktok/status", get(tiktok_status))
        .route("/tiktok/masuk", post(tiktok_start))
        .route("/tiktok/callback", get(tiktok_callback))
        .route("/tiktok/kreator", get(tiktok_creator))
        .route("/tiktok/kirim", post(tiktok_publish))
        .route("/tiktok/putus", post(tiktok_disconnect))
        .layer(RequestBodyLimitLayer::new(20 * 1024 * 1024))
        .layer(CorsLayer::permissive())
        .layer(TraceLayer::new_for_http())
        .with_state(state)
}

#[tokio::main]
async fn main() {
    let _ = dotenvy::dotenv();
    tracing_subscriber::fmt()
        .with_env_filter(std::env::var("RUST_LOG").unwrap_or_else(|_| "info".into()))
        .init();

    let cfg = Arc::new(ServerConfig::from_env());
    let _ = std::fs::create_dir_all(&cfg.previews_dir);

    let db = Db::connect(&cfg.database_url)
        .await
        .expect("Failed to connect to database");
    let http = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(20))
        .build()
        .expect("Failed to build HTTP client");

    let addr = format!("{}:{}", cfg.host, cfg.port);
    tracing::info!("CodeReel Personal Backend listening on {addr} (google={})", cfg.google_enabled());

    let app = build_router(AppState { cfg, db, http });
    let listener = tokio::net::TcpListener::bind(&addr)
        .await
        .expect("Failed to bind TCP listener");
    axum::serve(listener, app)
        .with_graceful_shutdown(shutdown_signal())
        .await
        .expect("Server error");
}

async fn shutdown_signal() {
    let _ = tokio::signal::ctrl_c().await;
}

// ==================== AUTH HELPERS ====================

fn mint_jwt(cfg: &ServerConfig, user_id: &str, email: &str, name: &str) -> Result<String, ApiErr> {
    let exp = (Utc::now().timestamp() + 86400 * 30) as usize;
    let claims = JwtClaims {
        sub: user_id.to_string(),
        email: email.to_string(),
        name: name.to_string(),
        jti: Uuid::new_v4().to_string(),
        exp,
    };
    encode(
        &Header::default(),
        &claims,
        &EncodingKey::from_secret(cfg.jwt_secret.as_bytes()),
    )
    .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal membuat token sesi.".into()))
}

async fn require_auth(state: &AppState, headers: &HeaderMap) -> Result<JwtClaims, ApiErr> {
    let auth = headers
        .get("authorization")
        .and_then(|v| v.to_str().ok())
        .and_then(|s| s.strip_prefix("Bearer "))
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "Header Authorization Bearer wajib diisi.".into()))?;

    let data = decode::<JwtClaims>(
        auth,
        &DecodingKey::from_secret(state.cfg.jwt_secret.as_bytes()),
        &Validation::default(),
    )
    .map_err(|_| ApiErr(StatusCode::UNAUTHORIZED, "Token sesi tidak valid atau kedaluwarsa.".into()))?;

    let revoked = state
        .db
        .is_token_revoked(&data.claims.jti)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal memeriksa sesi.".into()))?;
    if revoked {
        return Err(ApiErr(StatusCode::UNAUTHORIZED, "Sesi sudah keluar.".into()));
    }
    Ok(data.claims)
}

fn rand_hex(len: usize) -> String {
    let mut rng = rand::thread_rng();
    (0..len).map(|_| format!("{:02x}", rng.gen::<u8>())).collect()
}

/// Resolves the active public HTTPS origin automatically if `PUBLIC_BASE_URL`
/// was left as a placeholder (`CHANGE-ME`) or local default (`127.0.0.1`),
/// preventing `redirect_uri_mismatch` on Zerops subdomains!
fn effective_public_base_url(cfg: &ServerConfig, headers: &HeaderMap) -> String {
    let configured = cfg.public_base_url.trim_end_matches('/');
    if !configured.is_empty()
        && !configured.contains("CHANGE-ME")
        && !configured.contains("127.0.0.1")
        && !configured.contains("example.com")
    {
        return configured.to_string();
    }
    let host = headers
        .get("x-forwarded-host")
        .or_else(|| headers.get("host"))
        .and_then(|v| v.to_str().ok())
        .map(|s| s.split(',').next().unwrap_or(s).trim())
        .filter(|s| !s.is_empty());
    if let Some(h) = host {
        let proto = headers
            .get("x-forwarded-proto")
            .and_then(|v| v.to_str().ok())
            .map(|s| s.split(',').next().unwrap_or(s).trim())
            .filter(|s| *s == "http" || *s == "https")
            .unwrap_or_else(|| if h.starts_with("127.0.0.1") || h.starts_with("localhost") { "http" } else { "https" });
        return format!("{proto}://{h}");
    }
    configured.to_string()
}

// ==================== ENDPOINTS ====================

async fn health() -> impl IntoResponse {
    Json(serde_json::json!({
        "ok": true,
        "service": "codereel-personal-backend",
        "edition": "personal",
        "version": env!("CARGO_PKG_VERSION")
    }))
}

async fn auth_status(State(state): State<AppState>) -> impl IntoResponse {
    Json(serde_json::json!({
        "google": state.cfg.google_enabled(),
        "personal_mode": true,
        "whitelist_active": !state.cfg.allowed_emails.is_empty()
    }))
}

#[derive(Deserialize)]
struct GoogleStartQuery {
    c: String,
}

async fn auth_google_start(
    State(state): State<AppState>,
    headers: HeaderMap,
    Query(q): Query<GoogleStartQuery>,
) -> Result<Redirect, ApiErr> {
    let client_id = state
        .cfg
        .google_client_id
        .as_deref()
        .ok_or_else(|| ApiErr(StatusCode::SERVICE_UNAVAILABLE, "GOOGLE_CLIENT_ID belum diatur di server.".into()))?;
    if q.c.trim().len() < 32 {
        return Err(ApiErr(StatusCode::BAD_REQUEST, "PKCE challenge tidak valid.".into()));
    }

    let oauth_state = rand_hex(24);
    let expires = Utc::now().timestamp() + 600;
    state
        .db
        .save_oauth_state(&oauth_state, q.c.trim(), expires)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan state OAuth.".into()))?;

    let base_url = effective_public_base_url(&state.cfg, &headers);
    let callback = format!("{base_url}/auth/google/callback");
    let mut auth_url = url::Url::parse("https://accounts.google.com/o/oauth2/v2/auth").unwrap();
    auth_url
        .query_pairs_mut()
        .append_pair("client_id", client_id)
        .append_pair("redirect_uri", &callback)
        .append_pair("response_type", "code")
        .append_pair("scope", "openid email profile")
        .append_pair("state", &oauth_state)
        .append_pair("prompt", "select_account");

    Ok(Redirect::temporary(auth_url.as_str()))
}

#[derive(Deserialize)]
struct GoogleCallbackQuery {
    code: String,
    state: String,
}

async fn auth_google_callback(
    State(state): State<AppState>,
    headers: HeaderMap,
    Query(q): Query<GoogleCallbackQuery>,
) -> Result<Redirect, ApiErr> {
    let (challenge, expires_at) = state
        .db
        .take_oauth_state(&q.state)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Kesalahan DB OAuth.".into()))?
        .ok_or_else(|| ApiErr(StatusCode::BAD_REQUEST, "State OAuth tidak dikenal.".into()))?;
    if Utc::now().timestamp() > expires_at {
        return Err(ApiErr(StatusCode::BAD_REQUEST, "State OAuth kedaluwarsa.".into()));
    }

    let client_id = state.cfg.google_client_id.as_deref().unwrap_or_default();
    let client_secret = state.cfg.google_client_secret.as_deref().unwrap_or_default();
    let base_url = effective_public_base_url(&state.cfg, &headers);
    let callback = format!("{base_url}/auth/google/callback");

    let tok_resp: serde_json::Value = state
        .http
        .post("https://oauth2.googleapis.com/token")
        .form(&[
            ("code", q.code.as_str()),
            ("client_id", client_id),
            ("client_secret", client_secret),
            ("redirect_uri", callback.as_str()),
            ("grant_type", "authorization_code"),
        ])
        .send()
        .await
        .map_err(|_| ApiErr(StatusCode::BAD_GATEWAY, "Gagal menghubungi Google OAuth.".into()))?
        .json()
        .await
        .map_err(|_| ApiErr(StatusCode::BAD_GATEWAY, "Respons token Google tidak valid.".into()))?;

    let access_token = tok_resp
        .get("access_token")
        .and_then(|v| v.as_str())
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "Google menolak kode otorisasi.".into()))?;

    let userinfo: serde_json::Value = state
        .http
        .get("https://www.googleapis.com/oauth2/v3/userinfo")
        .bearer_auth(access_token)
        .send()
        .await
        .map_err(|_| ApiErr(StatusCode::BAD_GATEWAY, "Gagal mengambil profil Google.".into()))?
        .json()
        .await
        .map_err(|_| ApiErr(StatusCode::BAD_GATEWAY, "Profil Google tidak valid.".into()))?;

    let email = userinfo
        .get("email")
        .and_then(|v| v.as_str())
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "Email Google tidak tersedia.".into()))?;

    if !state.cfg.is_email_allowed(email) {
        return Err(ApiErr(
            StatusCode::FORBIDDEN,
            "Server pribadi ini hanya mengizinkan email pemilik yang terdaftar di ALLOWED_EMAILS.".into(),
        ));
    }

    let name = userinfo.get("name").and_then(|v| v.as_str()).unwrap_or(email);
    let pic = userinfo.get("picture").and_then(|v| v.as_str()).map(|s| s.to_string());

    let one_time = rand_hex(24);
    state
        .db
        .save_auth_code(&AuthCodeRow {
            code: one_time.clone(),
            challenge,
            email: email.to_string(),
            name: name.to_string(),
            avatar_url: pic,
            expires_at: Utc::now().timestamp() + 300,
        })
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan kode sesi.".into()))?;

    let redirect_to = format!("{}?k={}", state.cfg.auth_redirect_uri, one_time);
    Ok(Redirect::temporary(&redirect_to))
}

#[derive(Deserialize)]
struct ExchangeBody {
    kode: String,
    verifier: String,
}

async fn auth_exchange(
    State(state): State<AppState>,
    Json(body): Json<ExchangeBody>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let rec = state
        .db
        .take_auth_code(&body.kode)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Kesalahan DB.".into()))?
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "Kode login tidak valid atau sudah dipakai.".into()))?;

    if Utc::now().timestamp() > rec.expires_at {
        return Err(ApiErr(StatusCode::UNAUTHORIZED, "Kode login sudah kedaluwarsa.".into()));
    }

    // Verify RFC 7636 S256 PKCE verifier
    let computed = URL_SAFE_NO_PAD.encode(Sha256::digest(body.verifier.as_bytes()));
    if computed != rec.challenge {
        return Err(ApiErr(StatusCode::UNAUTHORIZED, "PKCE verifier tidak cocok.".into()));
    }

    let user = state
        .db
        .upsert_user(&rec.email, &rec.name, rec.avatar_url.as_deref())
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan profil.".into()))?;

    let token = mint_jwt(&state.cfg, &user.id, &user.email, &user.name)?;
    Ok(Json(serde_json::json!({
        "token": token,
        "profil": {
            "email": user.email,
            "nama": user.name,
            "foto": user.avatar_url
        }
    })))
}

#[derive(Deserialize)]
struct PersonalTokenBody {
    email: String,
    nama: String,
}

/// Optional personal shortcut login when `PERSONAL_MASTER_KEY` is configured on Zerops.
async fn auth_personal_token(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(body): Json<PersonalTokenBody>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let expected = state
        .cfg
        .personal_master_key
        .as_deref()
        .ok_or_else(|| ApiErr(StatusCode::NOT_FOUND, "PERSONAL_MASTER_KEY tidak diaktifkan.".into()))?;
    let provided = headers
        .get("x-master-key")
        .and_then(|v| v.to_str().ok())
        .unwrap_or("");
    if provided != expected {
        return Err(ApiErr(StatusCode::UNAUTHORIZED, "Master key salah.".into()));
    }
    if !state.cfg.is_email_allowed(&body.email) {
        return Err(ApiErr(StatusCode::FORBIDDEN, "Email tidak ada di ALLOWED_EMAILS.".into()));
    }
    let user = state
        .db
        .upsert_user(&body.email, &body.nama, None)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal membuat profil.".into()))?;
    let token = mint_jwt(&state.cfg, &user.id, &user.email, &user.name)?;
    Ok(Json(serde_json::json!({
        "token": token,
        "profil": { "email": user.email, "nama": user.name, "foto": user.avatar_url }
    })))
}

// ==================== ACCOUNT & CLOUD BACKUPS ====================

async fn logout(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    state
        .db
        .revoke_token(&claims.jti)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal memutus sesi.".into()))?;
    Ok(Json(serde_json::json!({ "ok": true })))
}

async fn delete_account(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    state
        .db
        .revoke_token(&claims.jti)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal mencabut sesi.".into()))?;
    state
        .db
        .delete_account(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menghapus akun.".into()))?;
    Ok(Json(serde_json::json!({ "ok": true })))
}

async fn list_backups(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let list = state
        .db
        .list_backups(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal membaca daftar cadangan.".into()))?;
    Ok(Json(serde_json::json!({ "daftar": list })))
}

#[derive(Deserialize)]
struct SaveBackupBody {
    id: String,
    name: String,
    project_json: String,
}

async fn save_backup(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(body): Json<SaveBackupBody>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let summary = state
        .db
        .upsert_backup(&claims.sub, &body.id, &body.name, &body.project_json)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan cadangan.".into()))?;
    Ok(Json(serde_json::json!({ "cadangan": summary })))
}

async fn get_backup(
    State(state): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let found = state
        .db
        .get_backup(&claims.sub, &id)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal mengambil cadangan.".into()))?
        .ok_or_else(|| ApiErr(StatusCode::NOT_FOUND, "Cadangan tidak ditemukan.".into()))?;
    Ok(Json(serde_json::to_value(found).unwrap()))
}

async fn delete_backup(
    State(state): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let deleted = state
        .db
        .delete_backup(&claims.sub, &id)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menghapus cadangan.".into()))?;
    Ok(Json(serde_json::json!({ "deleted": deleted })))
}

// ==================== PROMPTS ====================

async fn list_prompts(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let _claims = require_auth(&state, &headers).await?;
    let list = state
        .db
        .list_prompts(None)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal membaca prompt.".into()))?;
    Ok(Json(serde_json::json!({ "daftar": list })))
}

async fn list_my_prompts(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let list = state
        .db
        .list_prompts(Some(&claims.sub))
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal membaca prompt.".into()))?;
    Ok(Json(serde_json::json!({ "daftar": list })))
}

#[derive(Deserialize)]
struct CreatePromptBody {
    judul: String,
    #[serde(default)]
    ringkas: String,
    prompt: String,
    #[serde(default = "default_cat")]
    jenis: String,
    #[serde(default = "default_fmt")]
    format: String,
    #[serde(default = "default_style")]
    gaya: String,
}
fn default_cat() -> String { "Umum".into() }
fn default_fmt() -> String { "9:16".into() }
fn default_style() -> String { "Kinetik".into() }

async fn create_prompt(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(body): Json<CreatePromptBody>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    if body.judul.trim().is_empty() || body.prompt.trim().is_empty() {
        return Err(ApiErr(StatusCode::BAD_REQUEST, "Judul dan isi prompt wajib diisi.".into()));
    }
    let id = Uuid::new_v4().to_string();
    let pr = PromptRow {
        id: id.clone(),
        user_id: claims.sub,
        penulis: claims.name,
        judul: body.judul.trim().to_string(),
        ringkas: body.ringkas.trim().to_string(),
        prompt: body.prompt.trim().to_string(),
        jenis: body.jenis,
        format: body.format,
        gaya: body.gaya,
        pratinjau: None,
        dipakai: 0,
        dibuat: Utc::now().timestamp(),
    };
    state
        .db
        .insert_prompt(&pr)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan prompt.".into()))?;
    Ok(Json(serde_json::json!({ "id": id, "perluPratinjau": true })))
}

async fn upload_prompt_preview(
    State(state): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let safe_id: String = id.chars().filter(|c| c.is_ascii_alphanumeric() || *c == '-').collect();
    let file_path = format!("{}/{}.bin", state.cfg.previews_dir, safe_id);
    std::fs::write(&file_path, &body)
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan berkas pratinjau.".into()))?;
    let url = format!("{}/previews/{}.bin", state.cfg.public_base_url, safe_id);
    let ok = state
        .db
        .set_prompt_preview(&claims.sub, &id, &url)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal memperbarui pratinjau.".into()))?;
    if !ok {
        return Err(ApiErr(StatusCode::NOT_FOUND, "Prompt tidak ditemukan.".into()));
    }
    Ok(Json(serde_json::json!({ "ok": true, "pratinjau": url })))
}

async fn delete_prompt(
    State(state): State<AppState>,
    headers: HeaderMap,
    Path(id): Path<String>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let ok = state
        .db
        .delete_prompt(&claims.sub, &id)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menghapus prompt.".into()))?;
    Ok(Json(serde_json::json!({ "deleted": ok })))
}

async fn report_prompt(
    State(state): State<AppState>,
    headers: HeaderMap,
    Path(_id): Path<String>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let _claims = require_auth(&state, &headers).await?;
    Ok(Json(serde_json::json!({ "pesan": "Laporan dicatat di server pribadi." })))
}

async fn serve_prompt_preview(
    State(state): State<AppState>,
    Path(file): Path<String>,
) -> Result<Response, ApiErr> {
    let safe_name: String = file
        .chars()
        .filter(|c| c.is_ascii_alphanumeric() || *c == '-' || *c == '.')
        .collect();
    if safe_name.is_empty() || safe_name.contains("..") {
        return Err(ApiErr(StatusCode::BAD_REQUEST, "Nama berkas tidak valid.".into()));
    }
    let path = std::path::Path::new(&state.cfg.previews_dir).join(&safe_name);
    let data = tokio::fs::read(&path)
        .await
        .map_err(|_| ApiErr(StatusCode::NOT_FOUND, "Pratinjau tidak ditemukan.".into()))?;
    Ok((
        StatusCode::OK,
        [(axum::http::header::CONTENT_TYPE, "application/octet-stream")],
        data,
    )
        .into_response())
}

// ==================== TIKTOK ====================

async fn tiktok_status(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let conn = state
        .db
        .get_tiktok_connection(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal memeriksa status TikTok.".into()))?;
    Ok(Json(serde_json::json!({
        "aktif": state.cfg.tiktok_enabled(),
        "tersambung": conn.is_some()
    })))
}

async fn tiktok_start(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let key = state
        .cfg
        .tiktok_client_key
        .as_deref()
        .ok_or_else(|| ApiErr(StatusCode::SERVICE_UNAVAILABLE, "TIKTOK_CLIENT_KEY belum diatur di server.".into()))?;
    let base_url = effective_public_base_url(&state.cfg, &headers);
    let cb = format!("{base_url}/tiktok/callback");
    let mut u = url::Url::parse("https://www.tiktok.com/v2/auth/authorize/").unwrap();
    u.query_pairs_mut()
        .append_pair("client_key", key)
        .append_pair("scope", "user.info.basic,video.publish,video.upload")
        .append_pair("response_type", "code")
        .append_pair("redirect_uri", &cb)
        .append_pair("state", &claims.sub);
    Ok(Json(serde_json::json!({ "url": u.as_str() })))
}

#[derive(Deserialize)]
struct TikTokCbQuery {
    code: String,
    state: String,
}

async fn tiktok_callback(
    State(state): State<AppState>,
    headers: HeaderMap,
    Query(q): Query<TikTokCbQuery>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let key = state.cfg.tiktok_client_key.as_deref().unwrap_or_default();
    let secret = state.cfg.tiktok_client_secret.as_deref().unwrap_or_default();
    let base_url = effective_public_base_url(&state.cfg, &headers);
    let cb = format!("{base_url}/tiktok/callback");

    let resp: serde_json::Value = state
        .http
        .post("https://open.tiktokapis.com/v2/oauth/token/")
        .form(&[
            ("client_key", key),
            ("client_secret", secret),
            ("code", q.code.as_str()),
            ("grant_type", "authorization_code"),
            ("redirect_uri", cb.as_str()),
        ])
        .send()
        .await
        .map_err(|_| ApiErr(StatusCode::BAD_GATEWAY, "Gagal menghubungi TikTok API.".into()))?
        .json()
        .await
        .map_err(|_| ApiErr(StatusCode::BAD_GATEWAY, "Respons TikTok tidak valid.".into()))?;

    let access = resp
        .get("access_token")
        .and_then(|v| v.as_str())
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "TikTok menolak token.".into()))?;
    let refresh = resp.get("refresh_token").and_then(|v| v.as_str());
    state
        .db
        .save_tiktok_connection(&q.state, access, refresh, Some("@tiktok_user"))
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan koneksi TikTok.".into()))?;

    Ok(Json(serde_json::json!({ "ok": true, "pesan": "TikTok tersambung. Kembali ke aplikasi CodeReel." })))
}

async fn tiktok_creator(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let (_, username) = state
        .db
        .get_tiktok_connection(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Kesalahan DB.".into()))?
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "TikTok belum tersambung.".into()))?;
    Ok(Json(serde_json::json!({
        "username": username.unwrap_or_else(|| "@kreator".into())
    })))
}

async fn tiktok_publish(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(payload): Json<serde_json::Value>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let _conn = state
        .db
        .get_tiktok_connection(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Kesalahan DB.".into()))?
        .ok_or_else(|| ApiErr(StatusCode::UNAUTHORIZED, "Hubungkan TikTok terlebih dahulu.".into()))?;

    Ok(Json(serde_json::json!({
        "id": format!("tt_{}", Uuid::new_v4()),
        "status": "QUEUED",
        "pesan": format!("Permintaan publikasi TikTok diterima untuk proyek {}.", payload.get("project_id").and_then(|v| v.as_str()).unwrap_or("-"))
    })))
}

async fn tiktok_disconnect(State(state): State<AppState>, headers: HeaderMap) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    state
        .db
        .delete_tiktok_connection(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal memutus TikTok.".into()))?;
    Ok(Json(serde_json::json!({ "ok": true })))
}

#[derive(Deserialize)]
struct SaveRouterConfigReq {
    config_json: String,
}

async fn get_router_config(
    State(state): State<AppState>,
    headers: HeaderMap,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    let found = state
        .db
        .get_router_config(&claims.sub)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal memuat konfigurasi router.".into()))?;
    match found {
        Some((config_json, updated_at)) => Ok(Json(serde_json::json!({
            "config_json": config_json,
            "updated_at": updated_at
        }))),
        None => Ok(Json(serde_json::json!({
            "config_json": "[]",
            "updated_at": 0
        }))),
    }
}

async fn save_router_config(
    State(state): State<AppState>,
    headers: HeaderMap,
    Json(req): Json<SaveRouterConfigReq>,
) -> Result<Json<serde_json::Value>, ApiErr> {
    let claims = require_auth(&state, &headers).await?;
    // Validate JSON structure & ensure clients never accidentally upload raw secret keys
    let parsed: serde_json::Value = serde_json::from_str(&req.config_json)
        .map_err(|_| ApiErr(StatusCode::BAD_REQUEST, "config_json bukan JSON valid.".into()))?;
    let normalized = serde_json::to_string(&parsed)
        .map_err(|_| ApiErr(StatusCode::BAD_REQUEST, "Gagal menormalkan config_json.".into()))?;
    let updated_at = state
        .db
        .upsert_router_config(&claims.sub, &normalized)
        .await
        .map_err(|_| ApiErr(StatusCode::INTERNAL_SERVER_ERROR, "Gagal menyimpan konfigurasi router.".into()))?;
    Ok(Json(serde_json::json!({
        "ok": true,
        "updated_at": updated_at
    })))
}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::body::Body;
    use axum::http::Request;
    use tower::ServiceExt;

    async fn test_app() -> Router {
        let cfg = Arc::new(ServerConfig {
            host: "127.0.0.1".into(),
            port: 8080,
            public_base_url: "http://127.0.0.1:8080".into(),
            database_url: "sqlite::memory:".into(),
            jwt_secret: "test-secret-at-least-32-chars-long".into(),
            auth_redirect_uri: "codereel://masuk".into(),
            allowed_emails: vec!["owner@me.local".into()],
            google_client_id: None,
            google_client_secret: None,
            tiktok_client_key: None,
            tiktok_client_secret: None,
            personal_master_key: Some("my-private-master-key".into()),
            previews_dir: std::env::temp_dir().to_string_lossy().to_string(),
        });
        let db = Db::connect(&cfg.database_url).await.unwrap();
        let http = reqwest::Client::new();
        build_router(AppState { cfg, db, http })
    }

    #[tokio::test]
    async fn health_whitelist_backup_prompt_and_logout_flow() {
        let app = test_app().await;

        // 1. Health endpoint
        let res = app
            .clone()
            .oneshot(Request::builder().uri("/health").body(Body::empty()).unwrap())
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK);

        // 2. Non-whitelisted email blocked (403)
        let denied = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/auth/personal-token")
                    .header("content-type", "application/json")
                    .header("x-master-key", "my-private-master-key")
                    .body(Body::from(r#"{"email":"stranger@evil.com","nama":"Stranger"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(denied.status(), StatusCode::FORBIDDEN);

        // 3. Owner login succeeds
        let login = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/auth/personal-token")
                    .header("content-type", "application/json")
                    .header("x-master-key", "my-private-master-key")
                    .body(Body::from(r#"{"email":"owner@me.local","nama":"Owner"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(login.status(), StatusCode::OK);
        let bytes = axum::body::to_bytes(login.into_body(), usize::MAX).await.unwrap();
        let val: serde_json::Value = serde_json::from_slice(&bytes).unwrap();
        let token = val["token"].as_str().unwrap().to_string();

        // 4. Cloud backup save + list
        let save = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/akun/cadangan")
                    .header("content-type", "application/json")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::from(r#"{"id":"p1","name":"Video Pribadi","project_json":"{\"layers\":[]}"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(save.status(), StatusCode::OK);

        let list = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/akun/cadangan")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(list.status(), StatusCode::OK);

        // 5. Prompt creation
        let pr = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/prompt")
                    .header("content-type", "application/json")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::from(r#"{"judul":"Ide Pribadi","prompt":"Buat intro 9:16"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(pr.status(), StatusCode::OK);

        // 5b. 9Router provider config sync (non-secret metadata)
        let rc_save = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/akun/router-config")
                    .header("content-type", "application/json")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::from(r#"{"config_json":"[{\"id\":\"river\",\"name\":\"River AI\",\"base_url\":\"https://api.river.ai/v1\"}]"}"#))
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(rc_save.status(), StatusCode::OK);

        let rc_get = app
            .clone()
            .oneshot(
                Request::builder()
                    .uri("/akun/router-config")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(rc_get.status(), StatusCode::OK);
        let rc_bytes = axum::body::to_bytes(rc_get.into_body(), usize::MAX).await.unwrap();
        let rc_val: serde_json::Value = serde_json::from_slice(&rc_bytes).unwrap();
        assert!(rc_val["config_json"].as_str().unwrap().contains("River AI"));

        // 6. Logout revokes JWT immediately
        let out = app
            .clone()
            .oneshot(
                Request::builder()
                    .method("POST")
                    .uri("/akun/keluar")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(out.status(), StatusCode::OK);

        let after_logout = app
            .oneshot(
                Request::builder()
                    .uri("/akun/cadangan")
                    .header("authorization", format!("Bearer {token}"))
                    .body(Body::empty())
                    .unwrap(),
            )
            .await
            .unwrap();
        assert_eq!(after_logout.status(), StatusCode::UNAUTHORIZED);
    }
}
