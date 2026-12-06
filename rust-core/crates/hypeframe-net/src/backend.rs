//! Modular Backend API client (Cloud Backup, Community Prompts, Pro status, TikTok Publish)
//! with centralized `API_BASE_URL` and transparent mock/offline fallback when unconfigured.

use chrono::Utc;
use hypeframe_config::{AppConfig, AppError, AppResult, SecretKey, SecretStore};
use hypeframe_storage::{CommunityPromptRecord, Database};
use serde::{Deserialize, Serialize};
use std::sync::Arc;
use uuid::Uuid;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CloudBackupItem {
    pub id: String,
    pub name: String,
    pub size_bytes: u64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TikTokStatus {
    pub enabled: bool,
    pub connected: bool,
    pub creator_username: Option<String>,
    pub max_video_sec: u32,
    pub is_mock: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TikTokPublishRequest {
    pub project_id: String,
    pub video_path: String,
    pub caption: String,
    pub privacy_level: String,
    pub allow_comments: bool,
    pub allow_duet: bool,
    pub allow_stitch: bool,
    pub branded_content: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TikTokPublishResult {
    pub publish_id: String,
    pub status: String,
    pub message: String,
}

pub struct BackendClient {
    config: AppConfig,
    http: reqwest::Client,
    secrets: Arc<dyn SecretStore>,
    db: Arc<Database>,
}

impl BackendClient {
    pub fn new(
        config: AppConfig,
        http: reqwest::Client,
        secrets: Arc<dyn SecretStore>,
        db: Arc<Database>,
    ) -> Self {
        Self {
            config,
            http,
            secrets,
            db,
        }
    }

    async fn authed_json(
        &self,
        method: reqwest::Method,
        path: &str,
        body: Option<serde_json::Value>,
    ) -> AppResult<serde_json::Value> {
        let token = self
            .secrets
            .get(&SecretKey::SessionToken)?
            .ok_or_else(|| AppError::Unauthorized("Masuk dulu dengan Google di Setelan > Akun.".into()))?;

        let url = format!("{}{}", self.config.normalized_api_base(), path);
        let mut req = self
            .http
            .request(method, url)
            .bearer_auth(token)
            .header("x-app-name", "CodeReel");
        if let Some(b) = body {
            req = req.json(&b);
        }

        let resp = req.send().await.map_err(crate::map_reqwest_error)?;
        let status = resp.status();
        if status.as_u16() == 401 {
            let _ = self.secrets.delete(&SecretKey::SessionToken);
            return Err(AppError::SessionExpired);
        }
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        if !status.is_success() {
            let msg = val
                .get("pesan")
                .and_then(|v| v.as_str())
                .unwrap_or("Permintaan ke server gagal")
                .to_string();
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: msg,
            });
        }
        Ok(val)
    }

    // ==================== COMMUNITY PROMPTS ====================

    pub async fn fetch_prompts(&self, only_mine: bool) -> AppResult<Vec<CommunityPromptRecord>> {
        if self.config.is_placeholder_backend() {
            self.seed_mock_prompts_if_empty()?;
            return self.db.list_prompts(only_mine);
        }

        let path = if only_mine { "/prompt/punyaku" } else { "/prompt" };
        let val = self.authed_json(reqwest::Method::GET, path, None).await?;
        let arr = val
            .as_array()
            .or_else(|| val.get("daftar").and_then(|v| v.as_array()))
            .cloned()
            .unwrap_or_default();

        let mut list = Vec::new();
        for item in arr {
            let rec = CommunityPromptRecord {
                id: item.get("id").and_then(|v| v.as_str()).unwrap_or_default().to_string(),
                author_name: item.get("penulis").and_then(|v| v.as_str()).unwrap_or("Kreator").to_string(),
                title: item.get("judul").and_then(|v| v.as_str()).unwrap_or("Ide Video").to_string(),
                description: item.get("ringkas").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                prompt_text: item.get("prompt").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                category: item.get("jenis").and_then(|v| v.as_str()).unwrap_or("Umum").to_string(),
                format: item.get("format").and_then(|v| v.as_str()).unwrap_or("9:16").to_string(),
                style: item.get("gaya").and_then(|v| v.as_str()).unwrap_or("Kinetik").to_string(),
                preview_url: item.get("pratinjau").and_then(|v| v.as_str()).map(|s| s.to_string()),
                is_mine: only_mine,
                uses_count: item.get("dipakai").and_then(|v| v.as_i64()).unwrap_or(0),
                created_at: item.get("dibuat").and_then(|v| v.as_i64()).unwrap_or_else(|| Utc::now().timestamp()),
            };
            let _ = self.db.upsert_prompt(&rec);
            list.push(rec);
        }
        Ok(list)
    }

    pub async fn share_prompt(
        &self,
        title: &str,
        description: &str,
        prompt_text: &str,
        category: &str,
        format: &str,
        style: &str,
    ) -> AppResult<CommunityPromptRecord> {
        if title.trim().is_empty() || prompt_text.trim().is_empty() {
            return Err(AppError::InvalidInput(
                "Judul dan isi prompt wajib diisi.".to_string(),
            ));
        }

        let rec = CommunityPromptRecord {
            id: Uuid::new_v4().to_string(),
            author_name: "Saya".to_string(),
            title: title.trim().to_string(),
            description: description.trim().to_string(),
            prompt_text: prompt_text.trim().to_string(),
            category: category.to_string(),
            format: format.to_string(),
            style: style.to_string(),
            preview_url: None,
            is_mine: true,
            uses_count: 1,
            created_at: Utc::now().timestamp(),
        };

        if self.config.is_placeholder_backend() {
            self.db.upsert_prompt(&rec)?;
            return Ok(rec);
        }

        let resp = self
            .authed_json(
                reqwest::Method::POST,
                "/prompt",
                Some(serde_json::json!({
                    "judul": rec.title,
                    "ringkas": rec.description,
                    "prompt": rec.prompt_text,
                    "jenis": rec.category,
                    "format": rec.format,
                    "gaya": rec.style,
                })),
            )
            .await?;

        let mut saved = rec;
        if let Some(id) = resp.get("id").and_then(|v| v.as_str()) {
            saved.id = id.to_string();
        }
        self.db.upsert_prompt(&saved)?;
        Ok(saved)
    }

    pub async fn delete_prompt(&self, id: &str) -> AppResult<bool> {
        if !self.config.is_placeholder_backend() {
            let _ = self
                .authed_json(reqwest::Method::DELETE, &format!("/prompt/{id}"), None)
                .await?;
        }
        self.db.delete_prompt(id)
    }

    pub async fn report_prompt(&self, id: &str) -> AppResult<String> {
        if self.config.is_placeholder_backend() {
            return Ok("Laporan diterima (mode lokal/mock).".to_string());
        }
        let val = self
            .authed_json(reqwest::Method::POST, &format!("/prompt/{id}/lapor"), None)
            .await?;
        Ok(val
            .get("pesan")
            .and_then(|v| v.as_str())
            .unwrap_or("Laporan terkirim.")
            .to_string())
    }

    // ==================== CLOUD BACKUP ====================

    pub async fn list_cloud_backups(&self) -> AppResult<Vec<CloudBackupItem>> {
        if self.config.is_placeholder_backend() {
            let projects = self.db.list_projects()?;
            return Ok(projects
                .into_iter()
                .map(|p| CloudBackupItem {
                    id: p.id,
                    name: p.name,
                    size_bytes: p.project_json.len() as u64,
                    updated_at: p.updated_at,
                })
                .collect());
        }
        let val = self
            .authed_json(reqwest::Method::GET, "/akun/cadangan", None)
            .await?;
        let items: Vec<CloudBackupItem> = serde_json::from_value(
            val.get("daftar").cloned().unwrap_or(serde_json::json!([])),
        )
        .unwrap_or_default();
        Ok(items)
    }

    // ==================== TIKTOK PUBLISH ====================

    pub async fn tiktok_status(&self) -> AppResult<TikTokStatus> {
        if self.config.is_placeholder_backend() {
            let connected = self.secrets.has(&SecretKey::TikTokToken)?;
            return Ok(TikTokStatus {
                enabled: true,
                connected,
                creator_username: if connected {
                    Some("@kreator_codereel".to_string())
                } else {
                    None
                },
                max_video_sec: 180,
                is_mock: true,
            });
        }

        let st = self
            .authed_json(reqwest::Method::GET, "/tiktok/status", None)
            .await?;
        let connected = st.get("tersambung").and_then(|v| v.as_bool()).unwrap_or(false);
        let mut username = None;
        if connected {
            if let Ok(kr) = self
                .authed_json(reqwest::Method::GET, "/tiktok/kreator", None)
                .await
            {
                username = kr
                    .get("username")
                    .or_else(|| kr.get("nama"))
                    .and_then(|v| v.as_str())
                    .map(|s| s.to_string());
            }
        }
        Ok(TikTokStatus {
            enabled: st.get("aktif").and_then(|v| v.as_bool()).unwrap_or(false),
            connected,
            creator_username: username,
            max_video_sec: 180,
            is_mock: false,
        })
    }

    pub async fn tiktok_connect_mock_or_live(&self) -> AppResult<String> {
        if self.config.is_placeholder_backend() {
            self.secrets
                .set(&SecretKey::TikTokToken, "mock-tiktok-oauth-token")?;
            return Ok("Akun TikTok tersambung (mode simulasi lokal).".to_string());
        }
        let val = self
            .authed_json(reqwest::Method::POST, "/tiktok/masuk", None)
            .await?;
        Ok(val
            .get("url")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string())
    }

    pub async fn tiktok_disconnect(&self) -> AppResult<()> {
        let _ = self.secrets.delete(&SecretKey::TikTokToken);
        if !self.config.is_placeholder_backend() {
            let _ = self
                .authed_json(reqwest::Method::POST, "/tiktok/putus", None)
                .await?;
        }
        Ok(())
    }

    pub async fn tiktok_publish(&self, req: &TikTokPublishRequest) -> AppResult<TikTokPublishResult> {
        if req.video_path.trim().is_empty() {
            return Err(AppError::InvalidInput("Path video render belum tersedia.".into()));
        }
        if self.config.is_placeholder_backend() {
            return Ok(TikTokPublishResult {
                publish_id: format!("mock_tt_{}", Uuid::new_v4()),
                status: "DRAFT_CREATED".to_string(),
                message: "Video berhasil dikirim ke draft TikTok (mode simulasi lokal; atur API_BASE_URL untuk publikasi live).".to_string(),
            });
        }
        let val = self
            .authed_json(
                reqwest::Method::POST,
                "/tiktok/kirim",
                Some(serde_json::to_value(req).map_err(|e| AppError::Serialization(e.to_string()))?),
            )
            .await?;
        Ok(TikTokPublishResult {
            publish_id: val
                .get("id")
                .and_then(|v| v.as_str())
                .unwrap_or_default()
                .to_string(),
            status: val
                .get("status")
                .and_then(|v| v.as_str())
                .unwrap_or("PROCESSING")
                .to_string(),
            message: val
                .get("pesan")
                .and_then(|v| v.as_str())
                .unwrap_or("Video dikirim ke TikTok.")
                .to_string(),
        })
    }

    fn seed_mock_prompts_if_empty(&self) -> AppResult<()> {
        if !self.db.list_prompts(false)?.is_empty() {
            return Ok(());
        }
        let now = Utc::now().timestamp();
        let seeds = [
            (
                "prompt-promo-kopi",
                "Tim CodeReel",
                "Promo Produk Kopi Kinetik",
                "Video vertikal 15 detik dengan teks besar dan badge harga kuning.",
                "Buat video promo 9:16 15 detik untuk toko kopi. Hook: 'Kopi Susu Gula Aren Rp12.000!'. Latar #14122B, aksen kuning #FFC83D, animasi teks spring cepat.",
                "Promo produk",
                "9:16",
                "Teks kinetik",
                248,
            ),
            (
                "prompt-jj-ketukan",
                "Nadia Motion",
                "JJ Ikut Ketukan 128 BPM",
                "Transisi zoom-punch mengikuti beat musik untuk showcase produk.",
                "Susun 6 klip pendek masing-masing 1.5 detik dengan zoom punch dan flash lembut di setiap ketukan, tambahkan subtitle hook di atas.",
                "JJ ikut ketukan",
                "9:16",
                "Energetik",
                512,
            ),
            (
                "prompt-explainer-sains",
                "Bima Studio",
                "Opener & Motion Graphic Explainer",
                "Infografis angka naik + presenter split screen bergaya bersih.",
                "Buat explainer 30 detik tentang teknologi baterai solid-state: angka statistik menghitung naik dari 0 ke 1200 km dengan warna biru #4A4AF4 dan cyan #4EB5CF.",
                "Opener & motion graphic",
                "16:9",
                "Presenter",
                194,
            ),
            (
                "prompt-film-kode",
                "Raka Dev",
                "Film Pendek dari Kode (GSAP)",
                "Animasi prosedural minimalis bergaya terminal dan garis tipis.",
                "Buat film pendek 20 detik dengan latar hitam OLED #000000, animasi garis dan titik bercahaya yang bertumbuh menjadi pohon keputusan dengan narasi tenang.",
                "Film pendek dari kode",
                "9:16",
                "Minimalis",
                317,
            ),
        ];
        for (id, author, title, desc, prompt, cat, fmt, style, uses) in seeds {
            self.db.upsert_prompt(&CommunityPromptRecord {
                id: id.into(),
                author_name: author.into(),
                title: title.into(),
                description: desc.into(),
                prompt_text: prompt.into(),
                category: cat.into(),
                format: fmt.into(),
                style: style.into(),
                preview_url: None,
                is_mine: false,
                uses_count: uses,
                created_at: now,
            })?;
        }
        Ok(())
    }
}
