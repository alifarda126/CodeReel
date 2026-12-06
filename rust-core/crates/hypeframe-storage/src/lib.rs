//! SQLite local persistence layer for HypeFrame Rust.
//! Replaces all ~55 localStorage keys and 4 IndexedDB databases from HypeFrame v0.34
//! with a single transactional, migration-versioned SQLite database.

use chrono::Utc;
use hypeframe_config::{AppError, AppResult};
use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use std::path::Path;
use std::sync::Mutex;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectRecord {
    pub id: String,
    pub name: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub duration_frames: u32,
    pub background: String,
    pub aspect_ratio: String,
    pub caption: String,
    pub thumbnail_path: Option<String>,
    pub project_json: String,
    pub created_at: i64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AssetRecord {
    pub id: String,
    pub project_id: Option<String>,
    pub kind: String,
    pub name: String,
    pub mime_type: String,
    pub file_path: String,
    pub size_bytes: i64,
    pub duration_ms: Option<i64>,
    pub width: Option<u32>,
    pub height: Option<u32>,
    pub source: String,
    pub credit: Option<String>,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RenderRecord {
    pub id: String,
    pub project_id: String,
    pub output_path: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub quality: String,
    pub size_bytes: i64,
    pub status: String,
    pub error_message: Option<String>,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ClipSourceRecord {
    pub id: String,
    pub url: String,
    pub title: String,
    pub source_type: String,
    pub local_path: Option<String>,
    pub duration_sec: f64,
    pub thumbnail_url: Option<String>,
    pub transcript_json: String,
    pub proposals_json: String,
    pub caption_style_json: String,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SkillRecord {
    pub id: String,
    pub name: String,
    pub description: String,
    pub content: String,
    pub category: String,
    pub is_builtin: bool,
    pub enabled: bool,
    pub created_at: i64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SkillFileRecord {
    pub id: String,
    pub skill_id: String,
    pub path: String,
    pub content: String,
    pub mime_type: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BrandKitRecord {
    pub brand_name: String,
    pub tagline: String,
    pub colors_json: String,
    pub fonts_json: String,
    pub logo_asset_ids_json: String,
    pub voice_notes: String,
    pub updated_at: i64,
}

impl Default for BrandKitRecord {
    fn default() -> Self {
        Self {
            brand_name: String::new(),
            tagline: String::new(),
            colors_json: r##"["#FFC83D","#14122B","#4A4AF4","#1F8A4C"]"##.to_string(),
            fonts_json: r#"["Plus Jakarta Sans","Poppins","Montserrat"]"#.to_string(),
            logo_asset_ids_json: "[]".to_string(),
            voice_notes: String::new(),
            updated_at: 0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BudgetLogRecord {
    pub id: String,
    pub provider: String,
    pub model: String,
    pub input_tokens: i64,
    pub output_tokens: i64,
    pub estimated_usd: f64,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChatMessageRecord {
    pub id: String,
    pub project_id: String,
    pub role: String,
    pub content: String,
    pub tool_calls_json: String,
    pub attachments_json: String,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CommunityPromptRecord {
    pub id: String,
    pub author_name: String,
    pub title: String,
    pub description: String,
    pub prompt_text: String,
    pub category: String,
    pub format: String,
    pub style: String,
    pub preview_url: Option<String>,
    pub is_mine: bool,
    pub uses_count: i64,
    pub created_at: i64,
}

/// Thread-safe SQLite database handle with schema migrations.
pub struct Database {
    conn: Mutex<Connection>,
}

impl Database {
    pub fn open<P: AsRef<Path>>(path: P) -> AppResult<Self> {
        if let Some(parent) = path.as_ref().parent() {
            if !parent.as_os_str().is_empty() {
                std::fs::create_dir_all(parent)
                    .map_err(|e| AppError::Io(format!("Gagal membuat folder DB: {e}")))?;
            }
        }
        let conn = Connection::open(path).map_err(|e| AppError::Database(e.to_string()))?;
        Self::init_conn(conn)
    }

    pub fn open_in_memory() -> AppResult<Self> {
        let conn = Connection::open_in_memory().map_err(|e| AppError::Database(e.to_string()))?;
        Self::init_conn(conn)
    }

    fn init_conn(conn: Connection) -> AppResult<Self> {
        conn.execute_batch(
            "PRAGMA journal_mode = WAL;
             PRAGMA foreign_keys = ON;
             PRAGMA synchronous = NORMAL;",
        )
        .map_err(|e| AppError::Database(e.to_string()))?;
        let db = Self {
            conn: Mutex::new(conn),
        };
        db.migrate()?;
        Ok(db)
    }

    fn with_conn<F, T>(&self, f: F) -> AppResult<T>
    where
        F: FnOnce(&Connection) -> rusqlite::Result<T>,
    {
        let guard = self
            .conn
            .lock()
            .map_err(|_| AppError::Database("Database mutex poisoned".to_string()))?;
        f(&guard).map_err(|e| AppError::Database(e.to_string()))
    }

    fn migrate(&self) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute_batch(
                "CREATE TABLE IF NOT EXISTS schema_migrations (
                    version INTEGER PRIMARY KEY,
                    applied_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS projects (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    width INTEGER NOT NULL,
                    height INTEGER NOT NULL,
                    fps INTEGER NOT NULL,
                    duration_frames INTEGER NOT NULL,
                    background TEXT NOT NULL,
                    aspect_ratio TEXT NOT NULL,
                    caption TEXT NOT NULL DEFAULT '',
                    thumbnail_path TEXT,
                    project_json TEXT NOT NULL,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS assets (
                    id TEXT PRIMARY KEY,
                    project_id TEXT,
                    kind TEXT NOT NULL,
                    name TEXT NOT NULL,
                    mime_type TEXT NOT NULL,
                    file_path TEXT NOT NULL,
                    size_bytes INTEGER NOT NULL DEFAULT 0,
                    duration_ms INTEGER,
                    width INTEGER,
                    height INTEGER,
                    source TEXT NOT NULL DEFAULT 'local',
                    credit TEXT,
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS renders (
                    id TEXT PRIMARY KEY,
                    project_id TEXT NOT NULL,
                    output_path TEXT NOT NULL,
                    width INTEGER NOT NULL,
                    height INTEGER NOT NULL,
                    fps INTEGER NOT NULL,
                    quality TEXT NOT NULL,
                    size_bytes INTEGER NOT NULL DEFAULT 0,
                    status TEXT NOT NULL,
                    error_message TEXT,
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS clip_sources (
                    id TEXT PRIMARY KEY,
                    url TEXT NOT NULL,
                    title TEXT NOT NULL,
                    source_type TEXT NOT NULL,
                    local_path TEXT,
                    duration_sec REAL NOT NULL DEFAULT 0,
                    thumbnail_url TEXT,
                    transcript_json TEXT NOT NULL DEFAULT '[]',
                    proposals_json TEXT NOT NULL DEFAULT '[]',
                    caption_style_json TEXT NOT NULL DEFAULT '{}',
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS skills (
                    id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    description TEXT NOT NULL,
                    content TEXT NOT NULL,
                    category TEXT NOT NULL DEFAULT 'custom',
                    is_builtin INTEGER NOT NULL DEFAULT 0,
                    enabled INTEGER NOT NULL DEFAULT 1,
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS skill_files (
                    id TEXT PRIMARY KEY,
                    skill_id TEXT NOT NULL,
                    path TEXT NOT NULL,
                    content TEXT NOT NULL,
                    mime_type TEXT NOT NULL DEFAULT 'text/markdown',
                    FOREIGN KEY (skill_id) REFERENCES skills(id) ON DELETE CASCADE
                );

                CREATE TABLE IF NOT EXISTS brand_kit (
                    id INTEGER PRIMARY KEY CHECK (id = 1),
                    brand_name TEXT NOT NULL DEFAULT '',
                    tagline TEXT NOT NULL DEFAULT '',
                    colors_json TEXT NOT NULL,
                    fonts_json TEXT NOT NULL,
                    logo_asset_ids_json TEXT NOT NULL DEFAULT '[]',
                    voice_notes TEXT NOT NULL DEFAULT '',
                    updated_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS tool_permissions (
                    tool_name TEXT PRIMARY KEY,
                    mode TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS budget_logs (
                    id TEXT PRIMARY KEY,
                    provider TEXT NOT NULL,
                    model TEXT NOT NULL,
                    input_tokens INTEGER NOT NULL,
                    output_tokens INTEGER NOT NULL,
                    estimated_usd REAL NOT NULL,
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS memories (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS chat_messages (
                    id TEXT PRIMARY KEY,
                    project_id TEXT NOT NULL,
                    role TEXT NOT NULL,
                    content TEXT NOT NULL,
                    tool_calls_json TEXT NOT NULL DEFAULT '[]',
                    attachments_json TEXT NOT NULL DEFAULT '[]',
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS community_prompts (
                    id TEXT PRIMARY KEY,
                    author_name TEXT NOT NULL,
                    title TEXT NOT NULL,
                    description TEXT NOT NULL,
                    prompt_text TEXT NOT NULL,
                    category TEXT NOT NULL,
                    format TEXT NOT NULL,
                    style TEXT NOT NULL,
                    preview_url TEXT,
                    is_mine INTEGER NOT NULL DEFAULT 0,
                    uses_count INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL
                );

                CREATE TABLE IF NOT EXISTS kv_settings (
                    key TEXT PRIMARY KEY,
                    value_json TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                );

                CREATE INDEX IF NOT EXISTS idx_projects_updated ON projects(updated_at DESC);
                CREATE INDEX IF NOT EXISTS idx_chat_project ON chat_messages(project_id, created_at ASC);
                CREATE INDEX IF NOT EXISTS idx_assets_project ON assets(project_id);
                ",
            )?;

            let now = Utc::now().timestamp();
            conn.execute(
                "INSERT OR IGNORE INTO schema_migrations (version, applied_at) VALUES (1, ?1)",
                params![now],
            )?;
            Ok(())
        })
    }

    // ==================== PROJECTS ====================

    pub fn upsert_project(&self, p: &ProjectRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT INTO projects (
                    id, name, width, height, fps, duration_frames, background, aspect_ratio,
                    caption, thumbnail_path, project_json, created_at, updated_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13)
                 ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name,
                    width = excluded.width,
                    height = excluded.height,
                    fps = excluded.fps,
                    duration_frames = excluded.duration_frames,
                    background = excluded.background,
                    aspect_ratio = excluded.aspect_ratio,
                    caption = excluded.caption,
                    thumbnail_path = excluded.thumbnail_path,
                    project_json = excluded.project_json,
                    updated_at = excluded.updated_at",
                params![
                    p.id,
                    p.name,
                    p.width,
                    p.height,
                    p.fps,
                    p.duration_frames,
                    p.background,
                    p.aspect_ratio,
                    p.caption,
                    p.thumbnail_path,
                    p.project_json,
                    p.created_at,
                    p.updated_at,
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_projects(&self) -> AppResult<Vec<ProjectRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, name, width, height, fps, duration_frames, background, aspect_ratio,
                        caption, thumbnail_path, project_json, created_at, updated_at
                 FROM projects ORDER BY updated_at DESC",
            )?;
            let rows = stmt.query_map([], |r| {
                Ok(ProjectRecord {
                    id: r.get(0)?,
                    name: r.get(1)?,
                    width: r.get(2)?,
                    height: r.get(3)?,
                    fps: r.get(4)?,
                    duration_frames: r.get(5)?,
                    background: r.get(6)?,
                    aspect_ratio: r.get(7)?,
                    caption: r.get(8)?,
                    thumbnail_path: r.get(9)?,
                    project_json: r.get(10)?,
                    created_at: r.get(11)?,
                    updated_at: r.get(12)?,
                })
            })?;
            rows.collect()
        })
    }

    pub fn get_project(&self, id: &str) -> AppResult<Option<ProjectRecord>> {
        self.with_conn(|conn| {
            conn.query_row(
                "SELECT id, name, width, height, fps, duration_frames, background, aspect_ratio,
                        caption, thumbnail_path, project_json, created_at, updated_at
                 FROM projects WHERE id = ?1",
                params![id],
                |r| {
                    Ok(ProjectRecord {
                        id: r.get(0)?,
                        name: r.get(1)?,
                        width: r.get(2)?,
                        height: r.get(3)?,
                        fps: r.get(4)?,
                        duration_frames: r.get(5)?,
                        background: r.get(6)?,
                        aspect_ratio: r.get(7)?,
                        caption: r.get(8)?,
                        thumbnail_path: r.get(9)?,
                        project_json: r.get(10)?,
                        created_at: r.get(11)?,
                        updated_at: r.get(12)?,
                    })
                },
            )
            .optional()
        })
    }

    pub fn delete_project(&self, id: &str) -> AppResult<bool> {
        let count = self.with_conn(|conn| {
            conn.execute("DELETE FROM projects WHERE id = ?1", params![id])
        })?;
        Ok(count > 0)
    }

    // ==================== ASSETS & RENDERS ====================

    pub fn insert_asset(&self, a: &AssetRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO assets (
                    id, project_id, kind, name, mime_type, file_path, size_bytes,
                    duration_ms, width, height, source, credit, created_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, ?13)",
                params![
                    a.id,
                    a.project_id,
                    a.kind,
                    a.name,
                    a.mime_type,
                    a.file_path,
                    a.size_bytes,
                    a.duration_ms,
                    a.width,
                    a.height,
                    a.source,
                    a.credit,
                    a.created_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_assets(&self, project_id: Option<&str>) -> AppResult<Vec<AssetRecord>> {
        self.with_conn(|conn| {
            let mut out = Vec::new();
            if let Some(pid) = project_id {
                let mut stmt = conn.prepare(
                    "SELECT id, project_id, kind, name, mime_type, file_path, size_bytes,
                            duration_ms, width, height, source, credit, created_at
                     FROM assets WHERE project_id = ?1 OR project_id IS NULL ORDER BY created_at DESC",
                )?;
                let rows = stmt.query_map(params![pid], map_asset)?;
                for r in rows {
                    out.push(r?);
                }
            } else {
                let mut stmt = conn.prepare(
                    "SELECT id, project_id, kind, name, mime_type, file_path, size_bytes,
                            duration_ms, width, height, source, credit, created_at
                     FROM assets ORDER BY created_at DESC",
                )?;
                let rows = stmt.query_map([], map_asset)?;
                for r in rows {
                    out.push(r?);
                }
            }
            Ok(out)
        })
    }

    pub fn upsert_render(&self, r: &RenderRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO renders (
                    id, project_id, output_path, width, height, fps, quality,
                    size_bytes, status, error_message, created_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)",
                params![
                    r.id,
                    r.project_id,
                    r.output_path,
                    r.width,
                    r.height,
                    r.fps,
                    r.quality,
                    r.size_bytes,
                    r.status,
                    r.error_message,
                    r.created_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_renders(&self, project_id: &str) -> AppResult<Vec<RenderRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, project_id, output_path, width, height, fps, quality,
                        size_bytes, status, error_message, created_at
                 FROM renders WHERE project_id = ?1 ORDER BY created_at DESC",
            )?;
            let rows = stmt.query_map(params![project_id], |r| {
                Ok(RenderRecord {
                    id: r.get(0)?,
                    project_id: r.get(1)?,
                    output_path: r.get(2)?,
                    width: r.get(3)?,
                    height: r.get(4)?,
                    fps: r.get(5)?,
                    quality: r.get(6)?,
                    size_bytes: r.get(7)?,
                    status: r.get(8)?,
                    error_message: r.get(9)?,
                    created_at: r.get(10)?,
                })
            })?;
            rows.collect()
        })
    }

    // ==================== CLIP SOURCES ====================

    pub fn upsert_clip_source(&self, c: &ClipSourceRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO clip_sources (
                    id, url, title, source_type, local_path, duration_sec, thumbnail_url,
                    transcript_json, proposals_json, caption_style_json, created_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)",
                params![
                    c.id,
                    c.url,
                    c.title,
                    c.source_type,
                    c.local_path,
                    c.duration_sec,
                    c.thumbnail_url,
                    c.transcript_json,
                    c.proposals_json,
                    c.caption_style_json,
                    c.created_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_clip_sources(&self) -> AppResult<Vec<ClipSourceRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, url, title, source_type, local_path, duration_sec, thumbnail_url,
                        transcript_json, proposals_json, caption_style_json, created_at
                 FROM clip_sources ORDER BY created_at DESC",
            )?;
            let rows = stmt.query_map([], map_clip_source)?;
            rows.collect()
        })
    }

    pub fn get_clip_source(&self, id: &str) -> AppResult<Option<ClipSourceRecord>> {
        self.with_conn(|conn| {
            conn.query_row(
                "SELECT id, url, title, source_type, local_path, duration_sec, thumbnail_url,
                        transcript_json, proposals_json, caption_style_json, created_at
                 FROM clip_sources WHERE id = ?1",
                params![id],
                map_clip_source,
            )
            .optional()
        })
    }

    pub fn delete_clip_source(&self, id: &str) -> AppResult<bool> {
        let n = self.with_conn(|conn| {
            conn.execute("DELETE FROM clip_sources WHERE id = ?1", params![id])
        })?;
        Ok(n > 0)
    }

    // ==================== SKILLS ====================

    pub fn upsert_skill(&self, s: &SkillRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT INTO skills (id, name, description, content, category, is_builtin, enabled, created_at, updated_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9)
                 ON CONFLICT(id) DO UPDATE SET
                   name = excluded.name,
                   description = excluded.description,
                   content = excluded.content,
                   category = excluded.category,
                   enabled = excluded.enabled,
                   updated_at = excluded.updated_at",
                params![
                    s.id,
                    s.name,
                    s.description,
                    s.content,
                    s.category,
                    if s.is_builtin { 1 } else { 0 },
                    if s.enabled { 1 } else { 0 },
                    s.created_at,
                    s.updated_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_skills(&self) -> AppResult<Vec<SkillRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, name, description, content, category, is_builtin, enabled, created_at, updated_at
                 FROM skills ORDER BY is_builtin DESC, updated_at DESC",
            )?;
            let rows = stmt.query_map([], |r| {
                Ok(SkillRecord {
                    id: r.get(0)?,
                    name: r.get(1)?,
                    description: r.get(2)?,
                    content: r.get(3)?,
                    category: r.get(4)?,
                    is_builtin: r.get::<_, i64>(5)? != 0,
                    enabled: r.get::<_, i64>(6)? != 0,
                    created_at: r.get(7)?,
                    updated_at: r.get(8)?,
                })
            })?;
            rows.collect()
        })
    }

    pub fn set_skill_enabled(&self, id: &str, enabled: bool) -> AppResult<bool> {
        let now = Utc::now().timestamp();
        let n = self.with_conn(|conn| {
            conn.execute(
                "UPDATE skills SET enabled = ?2, updated_at = ?3 WHERE id = ?1",
                params![id, if enabled { 1 } else { 0 }, now],
            )
        })?;
        Ok(n > 0)
    }

    pub fn delete_skill(&self, id: &str) -> AppResult<bool> {
        let n = self.with_conn(|conn| {
            conn.execute("DELETE FROM skills WHERE id = ?1 AND is_builtin = 0", params![id])
        })?;
        Ok(n > 0)
    }

    pub fn upsert_skill_file(&self, f: &SkillFileRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO skill_files (id, skill_id, path, content, mime_type)
                 VALUES (?1, ?2, ?3, ?4, ?5)",
                params![f.id, f.skill_id, f.path, f.content, f.mime_type],
            )?;
            Ok(())
        })
    }

    pub fn list_skill_files(&self, skill_id: &str) -> AppResult<Vec<SkillFileRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, skill_id, path, content, mime_type FROM skill_files WHERE skill_id = ?1 ORDER BY path ASC",
            )?;
            let rows = stmt.query_map(params![skill_id], |r| {
                Ok(SkillFileRecord {
                    id: r.get(0)?,
                    skill_id: r.get(1)?,
                    path: r.get(2)?,
                    content: r.get(3)?,
                    mime_type: r.get(4)?,
                })
            })?;
            rows.collect()
        })
    }

    // ==================== BRAND KIT ====================

    pub fn get_brand_kit(&self) -> AppResult<BrandKitRecord> {
        let row = self.with_conn(|conn| {
            conn.query_row(
                "SELECT brand_name, tagline, colors_json, fonts_json, logo_asset_ids_json, voice_notes, updated_at
                 FROM brand_kit WHERE id = 1",
                [],
                |r| {
                    Ok(BrandKitRecord {
                        brand_name: r.get(0)?,
                        tagline: r.get(1)?,
                        colors_json: r.get(2)?,
                        fonts_json: r.get(3)?,
                        logo_asset_ids_json: r.get(4)?,
                        voice_notes: r.get(5)?,
                        updated_at: r.get(6)?,
                    })
                },
            )
            .optional()
        })?;
        Ok(row.unwrap_or_default())
    }

    pub fn save_brand_kit(&self, b: &BrandKitRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT INTO brand_kit (id, brand_name, tagline, colors_json, fonts_json, logo_asset_ids_json, voice_notes, updated_at)
                 VALUES (1, ?1, ?2, ?3, ?4, ?5, ?6, ?7)
                 ON CONFLICT(id) DO UPDATE SET
                   brand_name = excluded.brand_name,
                   tagline = excluded.tagline,
                   colors_json = excluded.colors_json,
                   fonts_json = excluded.fonts_json,
                   logo_asset_ids_json = excluded.logo_asset_ids_json,
                   voice_notes = excluded.voice_notes,
                   updated_at = excluded.updated_at",
                params![
                    b.brand_name,
                    b.tagline,
                    b.colors_json,
                    b.fonts_json,
                    b.logo_asset_ids_json,
                    b.voice_notes,
                    b.updated_at
                ],
            )?;
            Ok(())
        })
    }

    // ==================== PERMISSIONS, BUDGET, MEMORY ====================

    pub fn set_tool_permission(&self, tool_name: &str, mode: &str) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO tool_permissions (tool_name, mode) VALUES (?1, ?2)",
                params![tool_name, mode],
            )?;
            Ok(())
        })
    }

    pub fn list_tool_permissions(&self) -> AppResult<Vec<(String, String)>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare("SELECT tool_name, mode FROM tool_permissions ORDER BY tool_name ASC")?;
            let rows = stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))?;
            rows.collect()
        })
    }

    pub fn add_budget_log(&self, b: &BudgetLogRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT INTO budget_logs (id, provider, model, input_tokens, output_tokens, estimated_usd, created_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                params![
                    b.id,
                    b.provider,
                    b.model,
                    b.input_tokens,
                    b.output_tokens,
                    b.estimated_usd,
                    b.created_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_budget_logs(&self, limit: u32) -> AppResult<Vec<BudgetLogRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, provider, model, input_tokens, output_tokens, estimated_usd, created_at
                 FROM budget_logs ORDER BY created_at DESC LIMIT ?1",
            )?;
            let rows = stmt.query_map(params![limit], |r| {
                Ok(BudgetLogRecord {
                    id: r.get(0)?,
                    provider: r.get(1)?,
                    model: r.get(2)?,
                    input_tokens: r.get(3)?,
                    output_tokens: r.get(4)?,
                    estimated_usd: r.get(5)?,
                    created_at: r.get(6)?,
                })
            })?;
            rows.collect()
        })
    }

    pub fn total_budget_usd(&self) -> AppResult<f64> {
        self.with_conn(|conn| {
            conn.query_row("SELECT COALESCE(SUM(estimated_usd), 0.0) FROM budget_logs", [], |r| {
                r.get(0)
            })
        })
    }

    pub fn save_memory(&self, key: &str, value: &str) -> AppResult<()> {
        let now = Utc::now().timestamp();
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO memories (key, value, updated_at) VALUES (?1, ?2, ?3)",
                params![key, value, now],
            )?;
            Ok(())
        })
    }

    pub fn list_memories(&self) -> AppResult<Vec<(String, String)>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare("SELECT key, value FROM memories ORDER BY updated_at DESC")?;
            let rows = stmt.query_map([], |r| Ok((r.get(0)?, r.get(1)?)))?;
            rows.collect()
        })
    }

    // ==================== CHAT MESSAGES ====================

    pub fn insert_chat_message(&self, m: &ChatMessageRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT INTO chat_messages (id, project_id, role, content, tool_calls_json, attachments_json, created_at)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                params![
                    m.id,
                    m.project_id,
                    m.role,
                    m.content,
                    m.tool_calls_json,
                    m.attachments_json,
                    m.created_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_chat_messages(&self, project_id: &str) -> AppResult<Vec<ChatMessageRecord>> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT id, project_id, role, content, tool_calls_json, attachments_json, created_at
                 FROM chat_messages WHERE project_id = ?1 ORDER BY created_at ASC",
            )?;
            let rows = stmt.query_map(params![project_id], |r| {
                Ok(ChatMessageRecord {
                    id: r.get(0)?,
                    project_id: r.get(1)?,
                    role: r.get(2)?,
                    content: r.get(3)?,
                    tool_calls_json: r.get(4)?,
                    attachments_json: r.get(5)?,
                    created_at: r.get(6)?,
                })
            })?;
            rows.collect()
        })
    }

    pub fn clear_chat_messages(&self, project_id: &str) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "DELETE FROM chat_messages WHERE project_id = ?1",
                params![project_id],
            )?;
            Ok(())
        })
    }

    // ==================== COMMUNITY PROMPTS CACHE ====================

    pub fn upsert_prompt(&self, p: &CommunityPromptRecord) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO community_prompts (
                    id, author_name, title, description, prompt_text, category, format, style,
                    preview_url, is_mine, uses_count, created_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12)",
                params![
                    p.id,
                    p.author_name,
                    p.title,
                    p.description,
                    p.prompt_text,
                    p.category,
                    p.format,
                    p.style,
                    p.preview_url,
                    if p.is_mine { 1 } else { 0 },
                    p.uses_count,
                    p.created_at
                ],
            )?;
            Ok(())
        })
    }

    pub fn list_prompts(&self, only_mine: bool) -> AppResult<Vec<CommunityPromptRecord>> {
        self.with_conn(|conn| {
            let sql = if only_mine {
                "SELECT id, author_name, title, description, prompt_text, category, format, style,
                        preview_url, is_mine, uses_count, created_at
                 FROM community_prompts WHERE is_mine = 1 ORDER BY created_at DESC"
            } else {
                "SELECT id, author_name, title, description, prompt_text, category, format, style,
                        preview_url, is_mine, uses_count, created_at
                 FROM community_prompts ORDER BY created_at DESC"
            };
            let mut stmt = conn.prepare(sql)?;
            let rows = stmt.query_map([], |r| {
                Ok(CommunityPromptRecord {
                    id: r.get(0)?,
                    author_name: r.get(1)?,
                    title: r.get(2)?,
                    description: r.get(3)?,
                    prompt_text: r.get(4)?,
                    category: r.get(5)?,
                    format: r.get(6)?,
                    style: r.get(7)?,
                    preview_url: r.get(8)?,
                    is_mine: r.get::<_, i64>(9)? != 0,
                    uses_count: r.get(10)?,
                    created_at: r.get(11)?,
                })
            })?;
            rows.collect()
        })
    }

    pub fn delete_prompt(&self, id: &str) -> AppResult<bool> {
        let n = self.with_conn(|conn| {
            conn.execute("DELETE FROM community_prompts WHERE id = ?1", params![id])
        })?;
        Ok(n > 0)
    }

    // ==================== KV SETTINGS ====================

    pub fn set_kv(&self, key: &str, value_json: &str) -> AppResult<()> {
        let now = Utc::now().timestamp();
        self.with_conn(|conn| {
            conn.execute(
                "INSERT OR REPLACE INTO kv_settings (key, value_json, updated_at) VALUES (?1, ?2, ?3)",
                params![key, value_json, now],
            )?;
            Ok(())
        })
    }

    pub fn get_kv(&self, key: &str) -> AppResult<Option<String>> {
        self.with_conn(|conn| {
            conn.query_row(
                "SELECT value_json FROM kv_settings WHERE key = ?1",
                params![key],
                |r| r.get(0),
            )
            .optional()
        })
    }

    pub fn delete_kv(&self, key: &str) -> AppResult<()> {
        self.with_conn(|conn| {
            conn.execute("DELETE FROM kv_settings WHERE key = ?1", params![key])?;
            Ok(())
        })
    }
}

fn map_asset(r: &rusqlite::Row<'_>) -> rusqlite::Result<AssetRecord> {
    Ok(AssetRecord {
        id: r.get(0)?,
        project_id: r.get(1)?,
        kind: r.get(2)?,
        name: r.get(3)?,
        mime_type: r.get(4)?,
        file_path: r.get(5)?,
        size_bytes: r.get(6)?,
        duration_ms: r.get(7)?,
        width: r.get(8)?,
        height: r.get(9)?,
        source: r.get(10)?,
        credit: r.get(11)?,
        created_at: r.get(12)?,
    })
}

fn map_clip_source(r: &rusqlite::Row<'_>) -> rusqlite::Result<ClipSourceRecord> {
    Ok(ClipSourceRecord {
        id: r.get(0)?,
        url: r.get(1)?,
        title: r.get(2)?,
        source_type: r.get(3)?,
        local_path: r.get(4)?,
        duration_sec: r.get(5)?,
        thumbnail_url: r.get(6)?,
        transcript_json: r.get(7)?,
        proposals_json: r.get(8)?,
        caption_style_json: r.get(9)?,
        created_at: r.get(10)?,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn projects_crud_roundtrip() {
        let db = Database::open_in_memory().unwrap();
        let p = ProjectRecord {
            id: "p-1".into(),
            name: "Promo Kue".into(),
            width: 1080,
            height: 1920,
            fps: 30,
            duration_frames: 450,
            background: "#14122B".into(),
            aspect_ratio: "9:16".into(),
            caption: "#promo".into(),
            thumbnail_path: None,
            project_json: "{}".into(),
            created_at: 100,
            updated_at: 200,
        };
        db.upsert_project(&p).unwrap();
        assert_eq!(db.list_projects().unwrap().len(), 1);
        assert_eq!(db.get_project("p-1").unwrap().unwrap().name, "Promo Kue");
        assert!(db.delete_project("p-1").unwrap());
        assert!(db.get_project("p-1").unwrap().is_none());
    }

    #[test]
    fn skills_brand_budget_and_kv() {
        let db = Database::open_in_memory().unwrap();
        db.upsert_skill(&SkillRecord {
            id: "sk-1".into(),
            name: "Jedag Jedug".into(),
            description: "Sync ke ketukan".into(),
            content: "Ikuti beat lagu.".into(),
            category: "custom".into(),
            is_builtin: false,
            enabled: true,
            created_at: 1,
            updated_at: 1,
        })
        .unwrap();
        db.set_skill_enabled("sk-1", false).unwrap();
        assert!(!db.list_skills().unwrap()[0].enabled);

        let mut bk = db.get_brand_kit().unwrap();
        bk.brand_name = "Toko Kue".into();
        bk.updated_at = 10;
        db.save_brand_kit(&bk).unwrap();
        assert_eq!(db.get_brand_kit().unwrap().brand_name, "Toko Kue");

        db.add_budget_log(&BudgetLogRecord {
            id: "b-1".into(),
            provider: "gemini".into(),
            model: "gemini-2.5-flash".into(),
            input_tokens: 1000,
            output_tokens: 500,
            estimated_usd: 0.0025,
            created_at: 1,
        })
        .unwrap();
        assert!((db.total_budget_usd().unwrap() - 0.0025).abs() < 1e-9);

        db.set_kv("theme", "\"nila\"").unwrap();
        assert_eq!(db.get_kv("theme").unwrap().as_deref(), Some("\"nila\""));
    }
}
