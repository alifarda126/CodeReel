//! UniFFI Kotlin <-> Rust FFI bridge exposing the entire HypeFrame Rust Engine to Android.
//! Zero unchecked panics cross the FFI boundary; all errors return `Result<T, FfiError>`.

use chrono::Utc;
use hypeframe_agent::{all_video_tools, AgentOrchestrator, ToolDispatcher};
use hypeframe_config::{
    builtin_llm_providers, builtin_media_providers, AppConfig, AppError, AppResult, SecretKey,
    SecretStore,
};
use hypeframe_core::*;
use hypeframe_mcp::{LocalMcpInfo, LocalMcpServer};
use hypeframe_net::audio_gen::AudioStudioClient;
use hypeframe_net::router::ProviderRouter;
use hypeframe_net::{
    build_http_client, AuthService, BackendClient, LlmClient, StockMediaClient,
    TikTokPublishRequest, WebReachClient,
};
use hypeframe_storage::{
    AssetRecord, BrandKitRecord, ClipSourceRecord, Database, ProjectRecord, RenderRecord,
    SkillRecord,
};
use std::collections::HashMap;
use std::sync::{Arc, Mutex, RwLock};
use thiserror::Error;
use uuid::Uuid;

uniffi::setup_scaffolding!();

#[derive(Debug, Error, uniffi::Error)]
pub enum FfiError {
    #[error("[{code}] {detail}")]
    App { code: String, detail: String },
}

impl From<AppError> for FfiError {
    fn from(err: AppError) -> Self {
        FfiError::App {
            code: err.code().to_string(),
            detail: err.user_message(),
        }
    }
}

/// Callback implemented in Kotlin using Android Keystore (`AES-256-GCM`).
#[uniffi::export(callback_interface)]
pub trait NativeSecretStore: Send + Sync {
    fn get_secret(&self, key: String) -> Option<String>;
    fn set_secret(&self, key: String, value: String) -> bool;
    fn delete_secret(&self, key: String) -> bool;
}

struct BridgeSecretStore {
    cb: Box<dyn NativeSecretStore>,
}

impl SecretStore for BridgeSecretStore {
    fn get_secret(&self, key: &str) -> AppResult<Option<String>> {
        Ok(self.cb.get_secret(key.to_string()))
    }

    fn set_secret(&self, key: &str, value: &str) -> AppResult<()> {
        if self.cb.set_secret(key.to_string(), value.to_string()) {
            Ok(())
        } else {
            Err(AppError::Io("Gagal menyimpan kredensial ke Android Keystore.".into()))
        }
    }

    fn delete_secret(&self, key: &str) -> AppResult<()> {
        if self.cb.delete_secret(key.to_string()) {
            Ok(())
        } else {
            Err(AppError::Io("Gagal menghapus kredensial dari Android Keystore.".into()))
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiEngineConfig {
    pub api_base_url: String,
    pub mock_backend: bool,
    pub auth_redirect_uri: String,
    pub openrouter_redirect_uri: String,
    pub community_url: String,
    pub app_homepage_url: String,
    pub database_path: String,
    pub files_dir: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiProjectSummary {
    pub id: String,
    pub name: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub duration_frames: u32,
    pub aspect_ratio: String,
    pub background: String,
    pub layer_count: u32,
    pub updated_at: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMcpStatus {
    pub running: bool,
    pub host: String,
    pub port: u16,
    pub token: String,
}

#[derive(uniffi::Object)]
pub struct HypeFrameEngine {
    rt: tokio::runtime::Runtime,
    db: Arc<Database>,
    secrets: Arc<dyn SecretStore>,
    templates: Arc<RwLock<TemplateCatalog>>,
    auth: Arc<AuthService>,
    backend: Arc<BackendClient>,
    router: Arc<ProviderRouter>,
    audio_studio: Arc<AudioStudioClient>,
    files_dir: String,
    stock: Arc<StockMediaClient>,
    reach: Arc<WebReachClient>,
    dispatcher: Arc<ToolDispatcher>,
    agent: Arc<AgentOrchestrator>,
    active_project_id: Arc<RwLock<Option<String>>>,
    sessions: Mutex<HashMap<String, TimelineSession>>,
    mcp_server: Mutex<Option<LocalMcpServer>>,
}

#[uniffi::export]
impl HypeFrameEngine {
    #[uniffi::constructor]
    pub fn new(
        config: FfiEngineConfig,
        secret_store: Box<dyn NativeSecretStore>,
    ) -> Result<Arc<Self>, FfiError> {
        let app_cfg = AppConfig {
            api_base_url: config.api_base_url,
            mock_backend: config.mock_backend,
            auth_redirect_uri: config.auth_redirect_uri,
            openrouter_redirect_uri: config.openrouter_redirect_uri,
            community_url: config.community_url,
            app_homepage_url: config.app_homepage_url,
            database_path: config.database_path,
            files_dir: config.files_dir,
            ..AppConfig::default()
        };
        app_cfg.validate()?;

        let rt = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(3)
            .enable_all()
            .build()
            .map_err(|e| AppError::Internal(format!("Tokio runtime error: {e}")))?;

        let db = Arc::new(Database::open(&app_cfg.database_path)?);
        let secrets: Arc<dyn SecretStore> = Arc::new(BridgeSecretStore { cb: secret_store });
        let http = build_http_client(&app_cfg)?;
        let templates = Arc::new(RwLock::new(TemplateCatalog::empty()));
        let active_project_id = Arc::new(RwLock::new(None));

        let auth = Arc::new(AuthService::new(app_cfg.clone(), http.clone(), secrets.clone()));
        let backend = Arc::new(BackendClient::new(
            app_cfg.clone(),
            http.clone(),
            secrets.clone(),
            db.clone(),
        ));
        let router = Arc::new(ProviderRouter::new(db.clone(), secrets.clone(), http.clone()));
        let audio_studio = Arc::new(AudioStudioClient::new(
            http.clone(),
            secrets.clone(),
            router.clone(),
        ));
        let audio_dir = std::path::Path::new(&app_cfg.files_dir)
            .join("audio_studio")
            .to_string_lossy()
            .to_string();
        let llm = Arc::new(
            LlmClient::new(app_cfg.clone(), http.clone(), secrets.clone()).with_router(router.clone()),
        );
        let stock = Arc::new(StockMediaClient::new(http.clone(), secrets.clone()));
        let reach = Arc::new(WebReachClient::new(http, secrets.clone()));
        let dispatcher = Arc::new(
            ToolDispatcher::new(
                db.clone(),
                templates.clone(),
                stock.clone(),
                reach.clone(),
                secrets.clone(),
                active_project_id.clone(),
            )
            .with_audio_studio(audio_studio.clone(), audio_dir),
        );
        let agent = Arc::new(AgentOrchestrator::new(db.clone(), llm, dispatcher.clone()));
        let _ = agent.seed_builtin_skills();

        Ok(Arc::new(Self {
            rt,
            db,
            secrets,
            templates,
            auth,
            backend,
            router,
            audio_studio,
            files_dir: app_cfg.files_dir,
            stock,
            reach,
            dispatcher,
            agent,
            active_project_id,
            sessions: Mutex::new(HashMap::new()),
            mcp_server: Mutex::new(None),
        }))
    }

    // ==================== TEMPLATES & STYLE GUIDES ====================

    pub fn load_template_index_json(&self, index_json: String) -> Result<u32, FfiError> {
        let cat = TemplateCatalog::from_index_json(&index_json)?;
        let count = cat.len() as u32;
        let mut guard = self
            .templates
            .write()
            .map_err(|_| AppError::Internal("Template lock poisoned".into()))?;
        *guard = cat;
        Ok(count)
    }

    pub fn search_templates_json(
        &self,
        query: String,
        category: Option<String>,
    ) -> Result<String, FfiError> {
        let guard = self
            .templates
            .read()
            .map_err(|_| AppError::Internal("Template lock poisoned".into()))?;
        let found = guard.search(&query, category.as_deref());
        Ok(serde_json::to_string(&found).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn instantiate_template(
        &self,
        template_id: String,
        params_json: String,
        aspect_ratio: String,
    ) -> Result<String, FfiError> {
        let params: HashMap<String, serde_json::Value> =
            serde_json::from_str(&params_json).unwrap_or_default();
        let aspect = AspectRatio::from_str_loose(&aspect_ratio);
        let proj = {
            let guard = self
                .templates
                .read()
                .map_err(|_| AppError::Internal("Template lock poisoned".into()))?;
            guard.instantiate_project(&template_id, params, aspect)?
        };
        self.persist_project(&proj)?;
        Ok(serde_json::to_string(&proj).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn get_style_guides_json(&self) -> Result<String, FfiError> {
        Ok(serde_json::to_string(&builtin_style_guides())
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn get_prompt_lessons_json(&self) -> Result<String, FfiError> {
        Ok(serde_json::to_string(&builtin_prompt_lessons())
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== BEDAH VIDEO (VIDEO.md / rea-video) ====================

    pub fn analyze_video_md_json(
        &self,
        title: String,
        source_ref: String,
        duration_sec: u32,
        aspect_ratio: String,
        remake_style: String,
        notes: String,
    ) -> Result<String, FfiError> {
        let bd = analyze_video_to_video_md(
            &title,
            &source_ref,
            duration_sec,
            &aspect_ratio,
            &remake_style,
            &notes,
        );
        Ok(serde_json::to_string(&bd).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn create_project_from_video_md_json(&self, breakdown_json: String) -> Result<String, FfiError> {
        let bd: VideoMdBreakdown = serde_json::from_str(&breakdown_json)
            .map_err(|e| AppError::Serialization(format!("Format VIDEO.md JSON tidak valid: {e}")))?;
        let proj = build_project_from_video_md(&bd);
        self.persist_project(&proj)?;
        Ok(serde_json::to_string(&proj).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn export_active_video_md(&self) -> Result<String, FfiError> {
        let active_id = self
            .active_project_id
            .read()
            .ok()
            .and_then(|g| g.clone())
            .ok_or_else(|| AppError::InvalidInput("Tidak ada proyek aktif.".into()))?;
        let rec = self
            .db
            .get_project(&active_id)?
            .ok_or_else(|| AppError::NotFound("Proyek aktif tidak ditemukan.".into()))?;
        let proj: Project = serde_json::from_str(&rec.project_json)
            .map_err(|e| AppError::Serialization(e.to_string()))?;
        Ok(export_project_to_video_md(&proj))
    }

    // ==================== PROJECTS & TIMELINE ====================

    pub fn list_projects(&self) -> Result<Vec<FfiProjectSummary>, FfiError> {
        let rows = self.db.list_projects()?;
        let mut out = Vec::with_capacity(rows.len());
        for r in rows {
            let layer_count = serde_json::from_str::<Project>(&r.project_json)
                .map(|p| p.layers.len() as u32)
                .unwrap_or(0);
            out.push(FfiProjectSummary {
                id: r.id,
                name: r.name,
                width: r.width,
                height: r.height,
                fps: r.fps,
                duration_frames: r.duration_frames,
                aspect_ratio: r.aspect_ratio,
                background: r.background,
                layer_count,
                updated_at: r.updated_at,
            });
        }
        Ok(out)
    }

    pub fn create_project(
        &self,
        name: String,
        aspect_ratio: String,
        fps: u32,
        duration_sec: u32,
        hd: bool,
    ) -> Result<String, FfiError> {
        let title = if name.trim().is_empty() {
            "Video Baru".to_string()
        } else {
            name.trim().to_string()
        };
        let p = Project::new(title, AspectRatio::from_str_loose(&aspect_ratio), fps, duration_sec, hd);
        self.persist_project(&p)?;
        Ok(serde_json::to_string(&p).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn get_project_json(&self, project_id: String) -> Result<String, FfiError> {
        let rec = self
            .db
            .get_project(&project_id)?
            .ok_or_else(|| AppError::NotFound(format!("Proyek '{project_id}'")))?;
        if let Ok(mut g) = self.active_project_id.write() {
            *g = Some(project_id);
        }
        Ok(rec.project_json)
    }

    pub fn duplicate_project(&self, project_id: String) -> Result<String, FfiError> {
        let rec = self
            .db
            .get_project(&project_id)?
            .ok_or_else(|| AppError::NotFound(format!("Proyek '{project_id}'")))?;
        let mut p: Project =
            serde_json::from_str(&rec.project_json).map_err(|e| AppError::Serialization(e.to_string()))?;
        let now = Utc::now().timestamp();
        p.id = Uuid::new_v4().to_string();
        p.name = format!("{} (Salinan)", p.name);
        p.created_at = now;
        p.updated_at = now;
        self.persist_project(&p)?;
        Ok(serde_json::to_string(&p).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn delete_project(&self, project_id: String) -> Result<bool, FfiError> {
        if let Ok(mut s) = self.sessions.lock() {
            s.remove(&project_id);
        }
        Ok(self.db.delete_project(&project_id)?)
    }

    pub fn mutate_project_timeline(
        &self,
        project_id: String,
        action: String,
        payload_json: String,
    ) -> Result<String, FfiError> {
        let payload: serde_json::Value =
            serde_json::from_str(&payload_json).unwrap_or(serde_json::json!({}));
        let mut sessions = self
            .sessions
            .lock()
            .map_err(|_| AppError::Internal("Session mutex poisoned".into()))?;
        if !sessions.contains_key(&project_id) {
            let rec = self
                .db
                .get_project(&project_id)?
                .ok_or_else(|| AppError::NotFound(format!("Proyek '{project_id}'")))?;
            let proj: Project = serde_json::from_str(&rec.project_json)
                .map_err(|e| AppError::Serialization(e.to_string()))?;
            sessions.insert(project_id.clone(), TimelineSession::new(proj));
        }
        let session = sessions
            .get_mut(&project_id)
            .ok_or_else(|| AppError::NotFound(project_id.clone()))?;

        match action.as_str() {
            "undo" => {
                session.undo();
            }
            "redo" => {
                session.redo();
            }
            "add_text" => {
                let text = payload.get("text").and_then(|v| v.as_str()).unwrap_or("Teks Baru");
                let from = payload.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = payload.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(90) as u32;
                let mut st = TextStyle::default();
                if let Some(c) = payload.get("color").and_then(|v| v.as_str()) {
                    st.color = c.to_string();
                }
                if let Some(f) = payload.get("font_family").and_then(|v| v.as_str()) {
                    st.font_family = f.to_string();
                }
                if let Some(sz) = payload.get("font_size").and_then(|v| v.as_f64()) {
                    st.font_size = sz;
                }
                session.add_text(text, from, dur, Some(st))?;
            }
            "add_shape" => {
                let shape = payload.get("shape").and_then(|v| v.as_str()).unwrap_or("rect");
                let color = payload.get("color").and_then(|v| v.as_str()).unwrap_or("#FFC83D");
                let from = payload.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = payload.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(90) as u32;
                session.add_shape(shape, color, from, dur);
            }
            "add_media" => {
                let kind = match payload.get("kind").and_then(|v| v.as_str()).unwrap_or("image") {
                    "video" => LayerKind::Video,
                    "audio" => LayerKind::Audio,
                    "sticker" => LayerKind::Sticker,
                    _ => LayerKind::Image,
                };
                let name = payload.get("name").and_then(|v| v.as_str()).unwrap_or("Media");
                let path = payload.get("path").and_then(|v| v.as_str()).unwrap_or("");
                let from = payload.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = payload.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(120) as u32;
                let aid = Uuid::new_v4().to_string();
                let _ = self.db.insert_asset(&AssetRecord {
                    id: aid.clone(),
                    project_id: Some(project_id.clone()),
                    kind: format!("{kind:?}").to_lowercase(),
                    name: name.to_string(),
                    mime_type: "application/octet-stream".into(),
                    file_path: path.to_string(),
                    size_bytes: 0,
                    duration_ms: None,
                    width: None,
                    height: None,
                    source: payload.get("source").and_then(|v| v.as_str()).unwrap_or("local").into(),
                    credit: payload.get("credit").and_then(|v| v.as_str()).map(|s| s.to_string()),
                    created_at: Utc::now().timestamp(),
                });
                session.add_media_layer(kind, name, path, Some(aid), from, dur);
            }
            "update_layer" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                session.update_layer_patch(lid, &payload)?;
            }
            "move_layer" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                let from = payload.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                session.move_layer(lid, from)?;
            }
            "split_clip" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                let at = payload.get("at_frame").and_then(|v| v.as_u64()).unwrap_or(30) as u32;
                session.split_clip(lid, at)?;
            }
            "duplicate_layer" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                session.duplicate_layer(lid)?;
            }
            "delete_layer" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                session.delete_layer(lid)?;
            }
            "set_speed" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                let spd = payload.get("speed").and_then(|v| v.as_f64()).unwrap_or(1.0);
                session.set_speed(lid, spd)?;
            }
            "set_background" => {
                let col = payload.get("color").and_then(|v| v.as_str()).unwrap_or("#14122B");
                session.set_background(col)?;
            }
            "set_aspect_ratio" => {
                let ratio = AspectRatio::from_str_loose(
                    payload.get("aspect_ratio").and_then(|v| v.as_str()).unwrap_or("9:16"),
                );
                let hd = payload.get("hd").and_then(|v| v.as_bool()).unwrap_or(true);
                session.set_aspect_ratio(ratio, hd);
            }
            "set_duration" => {
                let frames = payload.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(300) as u32;
                session.set_duration_frames(frames)?;
            }
            "add_marker" => {
                let frame = payload.get("frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let label = payload.get("label").and_then(|v| v.as_str()).unwrap_or("Penanda");
                let color = payload.get("color").and_then(|v| v.as_str()).unwrap_or("#FFC83D");
                session.add_marker(frame, label, color);
            }
            "add_review_note" => {
                let frame = payload.get("frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let text = payload.get("text").and_then(|v| v.as_str()).unwrap_or("");
                session.add_review_note(frame, "Pengguna", text);
            }
            "resolve_review_note" => {
                let nid = payload.get("note_id").and_then(|v| v.as_str()).unwrap_or("");
                session.resolve_review_note(nid)?;
            }
            "set_keyframe" => {
                let lid = payload.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                let kf = Keyframe {
                    frame: payload.get("frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32,
                    property: payload.get("property").and_then(|v| v.as_str()).unwrap_or("opacity").into(),
                    value: payload.get("value").and_then(|v| v.as_f64()).unwrap_or(1.0),
                    easing: payload.get("easing").and_then(|v| v.as_str()).unwrap_or("ease-out").into(),
                };
                session.set_keyframe(lid, kf)?;
            }
            other => {
                return Err(AppError::InvalidInput(format!("Aksi timeline tidak dikenal: {other}")).into());
            }
        }

        let updated = session.project.clone();
        let can_undo = session.can_undo();
        let can_redo = session.can_redo();
        drop(sessions);

        self.persist_project(&updated)?;
        Ok(serde_json::to_string(&serde_json::json!({
            "project": updated,
            "can_undo": can_undo,
            "can_redo": can_redo,
            "issues": validate_project(&updated)
        }))
        .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn estimate_render_json(&self, project_id: String, quality: String) -> Result<String, FfiError> {
        let rec = self
            .db
            .get_project(&project_id)?
            .ok_or_else(|| AppError::NotFound(format!("Proyek '{project_id}'")))?;
        let p: Project =
            serde_json::from_str(&rec.project_json).map_err(|e| AppError::Serialization(e.to_string()))?;
        let est = estimate_render(&p, &quality);
        Ok(serde_json::to_string(&est).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn record_render_result(
        &self,
        project_id: String,
        output_path: String,
        width: u32,
        height: u32,
        fps: u32,
        quality: String,
        size_bytes: i64,
        status: String,
        error_message: Option<String>,
    ) -> Result<String, FfiError> {
        let id = Uuid::new_v4().to_string();
        self.db.upsert_render(&RenderRecord {
            id: id.clone(),
            project_id,
            output_path,
            width,
            height,
            fps,
            quality,
            size_bytes,
            status,
            error_message,
            created_at: Utc::now().timestamp(),
        })?;
        Ok(id)
    }

    // ==================== AUTO CLIPPER ====================

    pub fn list_clip_sources_json(&self) -> Result<String, FfiError> {
        Ok(serde_json::to_string(&self.db.list_clip_sources()?)
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn add_clip_source(
        &self,
        url_or_path: String,
        custom_title: String,
        sample_transcript: String,
    ) -> Result<String, FfiError> {
        let is_yt = extract_youtube_id(&url_or_path).is_some();
        let (title, thumb) = if is_yt {
            let meta = self.rt.block_on(self.reach.youtube_oembed(&url_or_path));
            match meta {
                Ok(m) => (
                    if custom_title.trim().is_empty() { m.title } else { custom_title },
                    Some(m.thumbnail_url),
                ),
                Err(_) => (
                    if custom_title.trim().is_empty() { "Video YouTube".into() } else { custom_title },
                    None,
                ),
            }
        } else {
            (
                if custom_title.trim().is_empty() { "Video Lokal".into() } else { custom_title },
                None,
            )
        };

        // Parse optional provided transcript lines or generate initial demo segments for immediate testing
        let mut segments = Vec::new();
        let text_src = if sample_transcript.trim().is_empty() {
            "Eh ternyata rahasia bikin video viral itu ada di tiga detik pertama.\nTips pertama pastikan hook langsung menjawab rasa penasaran penonton.\nUm yang kedua pakai subtitle kata per kata dengan warna sorotan kuning agar retensi naik drastis."
        } else {
            sample_transcript.trim()
        };
        for (idx, line) in text_src.lines().filter(|l| !l.trim().is_empty()).enumerate() {
            segments.push(TranscriptSegment {
                index: idx,
                start_sec: idx as f64 * 8.0,
                end_sec: (idx as f64 + 1.0) * 8.0,
                text: line.trim().to_string(),
                words: vec![],
            });
        }
        annotate_transcript(&mut segments, &["rahasia".into(), "viral".into(), "tips".into(), "subtitle".into()]);
        let proposals = propose_clips_from_transcript(&title, &segments, None, 4);

        let rec = ClipSourceRecord {
            id: Uuid::new_v4().to_string(),
            url: url_or_path.clone(),
            title,
            source_type: if is_yt { "youtube" } else { "local" }.into(),
            local_path: if is_yt { None } else { Some(url_or_path) },
            duration_sec: segments.last().map(|s| s.end_sec).unwrap_or(30.0),
            thumbnail_url: thumb,
            transcript_json: serde_json::to_string(&segments).unwrap_or_else(|_| "[]".into()),
            proposals_json: serde_json::to_string(&proposals).unwrap_or_else(|_| "[]".into()),
            caption_style_json: serde_json::to_string(&CaptionStyle::default()).unwrap_or_default(),
            created_at: Utc::now().timestamp(),
        };
        self.db.upsert_clip_source(&rec)?;
        Ok(serde_json::to_string(&rec).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn update_clip_caption_style(
        &self,
        source_id: String,
        caption_style_json: String,
    ) -> Result<String, FfiError> {
        let mut rec = self
            .db
            .get_clip_source(&source_id)?
            .ok_or_else(|| AppError::NotFound(format!("Sumber klip '{source_id}'")))?;
        let parsed: CaptionStyle = serde_json::from_str(&caption_style_json)
            .map_err(|e| AppError::InvalidInput(format!("Gaya subtitle tidak valid: {e}")))?;
        rec.caption_style_json = serde_json::to_string(&parsed).unwrap_or_default();
        self.db.upsert_clip_source(&rec)?;
        Ok(rec.caption_style_json)
    }

    pub fn create_projects_from_clip_source(&self, source_id: String) -> Result<String, FfiError> {
        let out = self.rt.block_on(self.dispatcher.execute_tool(
            "create_clips",
            &serde_json::json!({ "source_id": source_id }),
            true,
        ));
        Ok(serde_json::to_string(&out.result_json)
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== AI CHAT & TOOLS ====================

    pub fn list_ai_tools_json(&self) -> Result<String, FfiError> {
        let perms: HashMap<String, String> = self.db.list_tool_permissions()?.into_iter().collect();
        let list: Vec<_> = all_video_tools()
            .into_iter()
            .map(|t| {
                let mode = perms
                    .get(&t.name)
                    .cloned()
                    .unwrap_or_else(|| self.dispatcher.permission_mode(&t.name));
                serde_json::json!({
                    "name": t.name,
                    "description": t.description,
                    "mode": mode
                })
            })
            .collect();
        Ok(serde_json::to_string(&list).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn set_tool_permission(&self, tool_name: String, mode: String) -> Result<(), FfiError> {
        if !matches!(mode.as_str(), "auto" | "ask_first" | "denied") {
            return Err(AppError::InvalidInput("Mode izin harus auto, ask_first, atau denied.".into()).into());
        }
        Ok(self.db.set_tool_permission(&tool_name, &mode)?)
    }

    pub fn list_chat_messages_json(&self, project_id: String) -> Result<String, FfiError> {
        Ok(serde_json::to_string(&self.db.list_chat_messages(&project_id)?)
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn clear_chat(&self, project_id: String) -> Result<(), FfiError> {
        Ok(self.db.clear_chat_messages(&project_id)?)
    }

    pub fn send_ai_chat(&self, project_id: String, message: String) -> Result<String, FfiError> {
        let settings = self.load_settings_inner()?;
        let turn = self
            .rt
            .block_on(self.agent.send_user_message(&project_id, &message, &settings))?;
        Ok(serde_json::to_string(&turn).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn run_ai_tool_directly(
        &self,
        tool_name: String,
        args_json: String,
        approved: bool,
    ) -> Result<String, FfiError> {
        let args: serde_json::Value = serde_json::from_str(&args_json).unwrap_or(serde_json::json!({}));
        let out = self
            .rt
            .block_on(self.dispatcher.execute_tool(&tool_name, &args, approved));
        Ok(serde_json::to_string(&out).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== STOCK MEDIA & WEB REACH ====================

    pub fn search_stock_media_json(
        &self,
        source: String,
        query: String,
        kind: String,
    ) -> Result<String, FfiError> {
        let items = self
            .rt
            .block_on(self.stock.search(&source, &query, &kind, 12))?;
        Ok(serde_json::to_string(&items).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== AUTH, PROMPTS, BACKUP, TIKTOK ====================

    pub fn start_google_login_json(&self) -> Result<String, FfiError> {
        let res = self.auth.start_google_login()?;
        Ok(serde_json::to_string(&res).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn complete_google_callback_json(&self, callback_url: String) -> Result<String, FfiError> {
        let prof = self
            .rt
            .block_on(self.auth.complete_google_callback(&callback_url))?;
        let json = serde_json::to_string(&prof).map_err(|e| AppError::Serialization(e.to_string()))?;
        self.db.set_kv("account.profile", &json)?;
        Ok(json)
    }

    pub fn get_account_profile_json(&self) -> Result<Option<String>, FfiError> {
        Ok(self.db.get_kv("account.profile")?)
    }

    pub fn logout_account(&self) -> Result<(), FfiError> {
        self.auth.logout()?;
        self.db.delete_kv("account.profile")?;
        Ok(())
    }

    pub fn start_openrouter_oauth_json(&self) -> Result<String, FfiError> {
        let res = self.auth.start_openrouter_oauth()?;
        Ok(serde_json::to_string(&res).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn complete_openrouter_callback(&self, callback_url: String) -> Result<bool, FfiError> {
        Ok(self
            .rt
            .block_on(self.auth.complete_openrouter_callback(&callback_url))?)
    }

    pub fn fetch_community_prompts_json(&self, only_mine: bool) -> Result<String, FfiError> {
        let list = self.rt.block_on(self.backend.fetch_prompts(only_mine))?;
        Ok(serde_json::to_string(&list).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn share_community_prompt_json(
        &self,
        title: String,
        description: String,
        prompt_text: String,
        category: String,
        format: String,
        style: String,
    ) -> Result<String, FfiError> {
        let rec = self.rt.block_on(self.backend.share_prompt(
            &title,
            &description,
            &prompt_text,
            &category,
            &format,
            &style,
        ))?;
        Ok(serde_json::to_string(&rec).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn delete_community_prompt(&self, id: String) -> Result<bool, FfiError> {
        Ok(self.rt.block_on(self.backend.delete_prompt(&id))?)
    }

    pub fn report_community_prompt(&self, id: String) -> Result<String, FfiError> {
        Ok(self.rt.block_on(self.backend.report_prompt(&id))?)
    }

    pub fn list_cloud_backups_json(&self) -> Result<String, FfiError> {
        let list = self.rt.block_on(self.backend.list_cloud_backups())?;
        Ok(serde_json::to_string(&list).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn tiktok_status_json(&self) -> Result<String, FfiError> {
        let st = self.rt.block_on(self.backend.tiktok_status())?;
        Ok(serde_json::to_string(&st).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn tiktok_connect(&self) -> Result<String, FfiError> {
        Ok(self.rt.block_on(self.backend.tiktok_connect_mock_or_live())?)
    }

    pub fn tiktok_disconnect(&self) -> Result<(), FfiError> {
        Ok(self.rt.block_on(self.backend.tiktok_disconnect())?)
    }

    pub fn tiktok_publish_json(&self, req_json: String) -> Result<String, FfiError> {
        let req: TikTokPublishRequest = serde_json::from_str(&req_json)
            .map_err(|e| AppError::InvalidInput(format!("Data TikTok tidak valid: {e}")))?;
        let res = self.rt.block_on(self.backend.tiktok_publish(&req))?;
        Ok(serde_json::to_string(&res).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== SETTINGS, PROVIDERS, SKILLS, BRAND, BUDGET ====================

    pub fn get_settings_json(&self) -> Result<String, FfiError> {
        let s = self.load_settings_inner()?;
        Ok(serde_json::to_string(&s).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn save_settings_json(&self, settings_json: String) -> Result<(), FfiError> {
        let parsed: AppSettings = serde_json::from_str(&settings_json)
            .map_err(|e| AppError::InvalidInput(format!("Format setelan tidak valid: {e}")))?;
        let normalized = serde_json::to_string(&parsed)
            .map_err(|e| AppError::Serialization(e.to_string()))?;
        Ok(self.db.set_kv("app.settings", &normalized)?)
    }

    pub fn get_providers_catalog_json(&self) -> Result<String, FfiError> {
        let llm = builtin_llm_providers();
        let mut llm_status = Vec::new();
        for p in llm {
            let has_key = self
                .secrets
                .has(&SecretKey::LlmApiKey(p.id.clone()))
                .unwrap_or(false);
            llm_status.push(serde_json::json!({
                "provider": p,
                "configured": has_key
            }));
        }
        let media = builtin_media_providers();
        let mut media_status = Vec::new();
        for m in media {
            let has_key = self
                .secrets
                .has(&SecretKey::MediaApiKey(m.id.clone()))
                .unwrap_or(false);
            media_status.push(serde_json::json!({
                "provider": m,
                "configured": has_key
            }));
        }
        let pexels_ok = self.secrets.has(&SecretKey::StockApiKey("pexels".into())).unwrap_or(false);
        let pixabay_ok = self.secrets.has(&SecretKey::StockApiKey("pixabay".into())).unwrap_or(false);
        Ok(serde_json::to_string(&serde_json::json!({
            "llm": llm_status,
            "media": media_status,
            "stock": { "pexels": pexels_ok, "pixabay": pixabay_ok }
        }))
        .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn save_provider_secret(
        &self,
        category: String,
        provider_id: String,
        api_key: String,
    ) -> Result<(), FfiError> {
        let key = match category.as_str() {
            "llm" => SecretKey::LlmApiKey(provider_id),
            "media" => SecretKey::MediaApiKey(provider_id),
            "stock" => SecretKey::StockApiKey(provider_id),
            "stt" => SecretKey::SttApiKey(provider_id),
            _ => return Err(AppError::InvalidInput("Kategori kunci tidak dikenal.".into()).into()),
        };
        Ok(self.secrets.set(&key, &api_key)?)
    }

    // ==================== 9ROUTER FLEXIBLE MULTI-PROVIDER & KEY POOL ====================

    pub fn list_router_providers_json(&self) -> Result<String, FfiError> {
        let list = self.router.list_providers()?;
        Ok(serde_json::to_string(&list).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn upsert_router_provider_json(
        &self,
        id: Option<String>,
        name: String,
        base_url: String,
        protocol: String,
        round_robin: bool,
        sticky_count: u32,
        thinking_mode: String,
    ) -> Result<String, FfiError> {
        let prov = self.router.upsert_provider(
            id.as_deref(),
            &name,
            &base_url,
            &protocol,
            round_robin,
            sticky_count,
            &thinking_mode,
        )?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn delete_router_provider(&self, provider_id: String) -> Result<(), FfiError> {
        Ok(self.router.delete_provider(&provider_id)?)
    }

    pub fn add_router_connection_json(
        &self,
        provider_id: String,
        label: String,
        api_key: String,
    ) -> Result<String, FfiError> {
        let prov = self.router.add_connection(&provider_id, &label, &api_key)?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn toggle_router_connection_json(
        &self,
        provider_id: String,
        connection_id: String,
        enabled: bool,
    ) -> Result<String, FfiError> {
        let prov = self
            .router
            .toggle_connection(&provider_id, &connection_id, enabled)?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn delete_router_connection_json(
        &self,
        provider_id: String,
        connection_id: String,
    ) -> Result<String, FfiError> {
        let prov = self.router.delete_connection(&provider_id, &connection_id)?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn add_router_model_json(
        &self,
        provider_id: String,
        model_id: String,
    ) -> Result<String, FfiError> {
        let prov = self.router.add_model(&provider_id, &model_id)?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn remove_router_model_json(
        &self,
        provider_id: String,
        model_id: String,
    ) -> Result<String, FfiError> {
        let prov = self.router.remove_model(&provider_id, &model_id)?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn import_router_models_json(&self, provider_id: String) -> Result<String, FfiError> {
        let prov = self
            .rt
            .block_on(self.router.import_models_from_endpoint(&provider_id))?;
        Ok(serde_json::to_string(&prov).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn test_router_connections_json(&self, provider_id: String) -> Result<String, FfiError> {
        let results = self
            .rt
            .block_on(self.router.test_connections_one_by_one(&provider_id))?;
        Ok(serde_json::to_string(&results).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== AUDIO STUDIO (GOOGLE AI STUDIO TTS + GOOGLE FLOW/LYRIA MUSIC + ELEVENLABS) ====================

    pub fn generate_voiceover_json(
        &self,
        provider: String,
        text: String,
        voice: String,
        style: String,
        model: String,
        add_to_active_project: bool,
    ) -> Result<String, FfiError> {
        let audio_dir = std::path::Path::new(&self.files_dir)
            .join("audio_studio")
            .to_string_lossy()
            .to_string();
        let outcome = self.rt.block_on(async {
            if provider == "elevenlabs" {
                self.audio_studio
                    .generate_vo_elevenlabs(&text, &voice, &model, &audio_dir)
                    .await
            } else {
                self.audio_studio
                    .generate_vo_google_ai_studio(&text, &voice, &style, &model, &audio_dir)
                    .await
            }
        })?;

        let added_layer_id = if add_to_active_project {
            self.attach_audio_to_active_project(
                &format!("VO ({})", outcome.provider),
                &outcome.file_path,
                &outcome.mime_type,
                outcome.size_bytes,
                &outcome.provider,
                &outcome.model,
            )
            .ok()
            .flatten()
        } else {
            None
        };

        Ok(serde_json::to_string(&serde_json::json!({
            "audio": outcome,
            "added_layer_id": added_layer_id
        }))
        .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn generate_music_bgm_json(
        &self,
        provider: String,
        prompt: String,
        model: String,
        duration_sec: f64,
        add_to_active_project: bool,
    ) -> Result<String, FfiError> {
        let audio_dir = std::path::Path::new(&self.files_dir)
            .join("audio_studio")
            .to_string_lossy()
            .to_string();
        let outcome = self.rt.block_on(async {
            if provider == "elevenlabs_sfx" || provider == "elevenlabs" {
                self.audio_studio
                    .generate_sfx_elevenlabs(&prompt, duration_sec, &audio_dir)
                    .await
            } else {
                self.audio_studio
                    .generate_music_google_flow(&prompt, &model, &audio_dir)
                    .await
            }
        })?;

        let label = if outcome.kind == "sfx" {
            "SFX ElevenLabs"
        } else {
            "BGM Google Flow / Lyria"
        };
        let added_layer_id = if add_to_active_project {
            self.attach_audio_to_active_project(
                label,
                &outcome.file_path,
                &outcome.mime_type,
                outcome.size_bytes,
                &outcome.provider,
                &outcome.model,
            )
            .ok()
            .flatten()
        } else {
            None
        };

        Ok(serde_json::to_string(&serde_json::json!({
            "audio": outcome,
            "added_layer_id": added_layer_id
        }))
        .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn list_skills_json(&self) -> Result<String, FfiError> {
        Ok(serde_json::to_string(&self.db.list_skills()?)
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn save_skill(
        &self,
        id: String,
        name: String,
        description: String,
        content: String,
        enabled: bool,
    ) -> Result<String, FfiError> {
        if name.trim().is_empty() || content.trim().is_empty() {
            return Err(AppError::InvalidInput("Nama dan isi panduan skill wajib diisi.".into()).into());
        }
        let now = Utc::now().timestamp();
        let sid = if id.trim().is_empty() {
            format!("custom-{}", Uuid::new_v4())
        } else {
            id
        };
        let rec = SkillRecord {
            id: sid,
            name: name.trim().to_string(),
            description: description.trim().to_string(),
            content: content.trim().to_string(),
            category: "custom".into(),
            is_builtin: false,
            enabled,
            created_at: now,
            updated_at: now,
        };
        self.db.upsert_skill(&rec)?;
        Ok(serde_json::to_string(&rec).map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn set_skill_enabled(&self, id: String, enabled: bool) -> Result<bool, FfiError> {
        Ok(self.db.set_skill_enabled(&id, enabled)?)
    }

    pub fn delete_skill(&self, id: String) -> Result<bool, FfiError> {
        Ok(self.db.delete_skill(&id)?)
    }

    pub fn get_brand_kit_json(&self) -> Result<String, FfiError> {
        Ok(serde_json::to_string(&self.db.get_brand_kit()?)
            .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    pub fn save_brand_kit_json(&self, brand_json: String) -> Result<(), FfiError> {
        let mut rec: BrandKitRecord = serde_json::from_str(&brand_json)
            .map_err(|e| AppError::InvalidInput(format!("Format Identitas Merek tidak valid: {e}")))?;
        rec.updated_at = Utc::now().timestamp();
        Ok(self.db.save_brand_kit(&rec)?)
    }

    pub fn get_budget_summary_json(&self) -> Result<String, FfiError> {
        let logs = self.db.list_budget_logs(50)?;
        let total = self.db.total_budget_usd()?;
        let settings = self.load_settings_inner()?;
        Ok(serde_json::to_string(&serde_json::json!({
            "total_usd": total,
            "monthly_limit_usd": settings.monthly_budget_usd,
            "logs": logs
        }))
        .map_err(|e| AppError::Serialization(e.to_string()))?)
    }

    // ==================== UNIVERSAL RUST MCP SERVER (HTTP + SSE + TCP) ====================

    pub fn start_local_mcp_server(&self) -> Result<FfiMcpStatus, FfiError> {
        self.start_local_mcp_server_with_lan(false)
    }

    pub fn start_local_mcp_server_with_lan(&self, allow_lan: bool) -> Result<FfiMcpStatus, FfiError> {
        let mut guard = self
            .mcp_server
            .lock()
            .map_err(|_| AppError::Internal("MCP mutex poisoned".into()))?;
        if let Some(existing) = guard.as_ref() {
            let currently_lan = existing.info.host == "0.0.0.0";
            if currently_lan == allow_lan {
                return Ok(map_mcp(&existing.info));
            }
            if let Some(mut old) = guard.take() {
                old.stop();
            }
        }
        let srv = self.rt.block_on(LocalMcpServer::start_with_options(
            self.dispatcher.clone(),
            allow_lan,
            hypeframe_mcp::DEFAULT_MCP_PORT,
        ))?;
        let status = map_mcp(&srv.info);
        *guard = Some(srv);
        Ok(status)
    }

    pub fn stop_local_mcp_server(&self) -> Result<(), FfiError> {
        let mut guard = self
            .mcp_server
            .lock()
            .map_err(|_| AppError::Internal("MCP mutex poisoned".into()))?;
        if let Some(mut srv) = guard.take() {
            srv.stop();
        }
        Ok(())
    }

    pub fn get_local_mcp_status(&self) -> Result<FfiMcpStatus, FfiError> {
        let guard = self
            .mcp_server
            .lock()
            .map_err(|_| AppError::Internal("MCP mutex poisoned".into()))?;
        Ok(match guard.as_ref() {
            Some(srv) => map_mcp(&srv.info),
            None => FfiMcpStatus {
                running: false,
                host: "127.0.0.1".into(),
                port: 0,
                token: String::new(),
            },
        })
    }
}

impl HypeFrameEngine {
    fn load_settings_inner(&self) -> AppResult<AppSettings> {
        if let Some(raw) = self.db.get_kv("app.settings")? {
            if let Ok(s) = serde_json::from_str::<AppSettings>(&raw) {
                return Ok(s);
            }
        }
        let def = AppSettings::default();
        let raw = serde_json::to_string(&def).map_err(|e| AppError::Serialization(e.to_string()))?;
        self.db.set_kv("app.settings", &raw)?;
        Ok(def)
    }

    fn attach_audio_to_active_project(
        &self,
        label: &str,
        file_path: &str,
        mime_type: &str,
        size_bytes: usize,
        source: &str,
        model: &str,
    ) -> AppResult<Option<String>> {
        let active_id = self
            .active_project_id
            .read()
            .ok()
            .and_then(|g| g.clone());
        let Some(pid) = active_id else {
            return Ok(None);
        };
        let Some(rec) = self.db.get_project(&pid)? else {
            return Ok(None);
        };
        let proj: Project = serde_json::from_str(&rec.project_json)
            .map_err(|e| AppError::Serialization(e.to_string()))?;
        let mut session = TimelineSession::new(proj);
        let aid = Uuid::new_v4().to_string();
        let _ = self.db.insert_asset(&AssetRecord {
            id: aid.clone(),
            project_id: Some(pid.clone()),
            kind: "audio".into(),
            name: label.to_string(),
            mime_type: mime_type.to_string(),
            file_path: file_path.to_string(),
            size_bytes: size_bytes as i64,
            duration_ms: None,
            width: None,
            height: None,
            source: source.to_string(),
            credit: Some(model.to_string()),
            created_at: Utc::now().timestamp(),
        });
        let dur = session.project.duration_frames.max(90);
        let layer = session.add_media_layer(LayerKind::Audio, label, file_path, Some(aid), 0, dur);
        self.persist_project(&session.project)?;
        if let Ok(mut guard) = self.sessions.lock() {
            guard.insert(pid, session);
        }
        Ok(Some(layer.id))
    }

    fn persist_project(&self, p: &Project) -> AppResult<()> {
        let json = serde_json::to_string(p).map_err(|e| AppError::Serialization(e.to_string()))?;
        self.db.upsert_project(&ProjectRecord {
            id: p.id.clone(),
            name: p.name.clone(),
            width: p.width,
            height: p.height,
            fps: p.fps,
            duration_frames: p.duration_frames,
            background: p.background.clone(),
            aspect_ratio: p.aspect_ratio.as_str().to_string(),
            caption: p.caption.clone(),
            thumbnail_path: None,
            project_json: json,
            created_at: p.created_at,
            updated_at: Utc::now().timestamp(),
        })
    }
}

fn map_mcp(i: &LocalMcpInfo) -> FfiMcpStatus {
    FfiMcpStatus {
        running: i.running,
        host: i.host.clone(),
        port: i.port,
        token: i.token.clone(),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::RwLock as StdRwLock;

    struct DummyStore(StdRwLock<HashMap<String, String>>);
    impl NativeSecretStore for DummyStore {
        fn get_secret(&self, key: String) -> Option<String> {
            self.0.read().ok()?.get(&key).cloned()
        }
        fn set_secret(&self, key: String, value: String) -> bool {
            self.0.write().map(|mut m| { m.insert(key, value); }).is_ok()
        }
        fn delete_secret(&self, key: String) -> bool {
            self.0.write().map(|mut m| { m.remove(&key); }).is_ok()
        }
    }

    #[test]
    fn ffi_engine_end_to_end_smoke() {
        let tmp = std::env::temp_dir().join(format!("hf_ffi_test_{}.db", Uuid::new_v4()));
        let cfg = FfiEngineConfig {
            api_base_url: "https://api.example.com".into(),
            mock_backend: true,
            auth_redirect_uri: "codereel://masuk".into(),
            openrouter_redirect_uri: "codereel://oauth".into(),
            community_url: "https://example.com".into(),
            app_homepage_url: "https://example.com".into(),
            database_path: tmp.to_string_lossy().to_string(),
            files_dir: std::env::temp_dir().to_string_lossy().to_string(),
        };
        let eng = HypeFrameEngine::new(cfg, Box::new(DummyStore(StdRwLock::new(HashMap::new())))).unwrap();

        let p_json = eng.create_project("Uji FFI".into(), "9:16".into(), 30, 10, true).unwrap();
        let proj: Project = serde_json::from_str(&p_json).unwrap();
        assert_eq!(eng.list_projects().unwrap().len(), 1);

        let mutated = eng
            .mutate_project_timeline(
                proj.id.clone(),
                "add_text".into(),
                r#"{"text":"Halo Rust!","from_frame":0,"duration_frames":90}"#.into(),
            )
            .unwrap();
        assert!(mutated.contains("Halo Rust!"));

        let mcp = eng.start_local_mcp_server().unwrap();
        assert!(mcp.running);
        assert!(mcp.port > 0);
        eng.stop_local_mcp_server().unwrap();

        // 9Router custom provider CRUD smoke test
        let rp_raw = eng
            .upsert_router_provider_json(
                None,
                "River AI".into(),
                "https://api.river.ai/v1".into(),
                "openai".into(),
                true,
                2,
                "auto".into(),
            )
            .unwrap();
        let rp_val: serde_json::Value = serde_json::from_str(&rp_raw).unwrap();
        let rp_id = rp_val["id"].as_str().unwrap().to_string();
        eng.add_router_connection_json(rp_id.clone(), "Key 1".into(), "sk-test-1".into()).unwrap();
        let m_raw = eng
            .add_router_model_json(rp_id.clone(), "deepseek-ai/DeepSeek-V4.1-Flash".into())
            .unwrap();
        assert!(m_raw.contains("DeepSeek-V4.1-Flash"));
        eng.delete_router_provider(rp_id).unwrap();

        let _ = std::fs::remove_file(tmp);
    }
}
