//! Dual-engine SQL database layer:
//! - PostgreSQL (`sqlx::PgPool`) in Zerops production
//! - SQLite (`sqlx::SqlitePool`) for local dev & automated integration tests

use std::str::FromStr;

use chrono::Utc;
use serde::{Deserialize, Serialize};
use sqlx::{
    sqlite::{SqliteConnectOptions, SqlitePoolOptions},
    PgPool, Row, SqlitePool,
};

#[derive(Clone)]
pub enum Db {
    Postgres(PgPool),
    Sqlite(SqlitePool),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UserRow {
    pub id: String,
    pub email: String,
    pub name: String,
    pub avatar_url: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BackupSummary {
    pub id: String,
    pub name: String,
    pub size_bytes: i64,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BackupFull {
    pub id: String,
    pub name: String,
    pub project_json: String,
    pub updated_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PromptRow {
    pub id: String,
    pub user_id: String,
    pub penulis: String,
    pub judul: String,
    pub ringkas: String,
    pub prompt: String,
    pub jenis: String,
    pub format: String,
    pub gaya: String,
    pub pratinjau: Option<String>,
    pub dipakai: i64,
    pub dibuat: i64,
}

#[derive(Debug, Clone)]
pub struct AuthCodeRow {
    pub code: String,
    pub challenge: String,
    pub email: String,
    pub name: String,
    pub avatar_url: Option<String>,
    pub expires_at: i64,
}

impl Db {
    pub async fn connect(database_url: &str) -> Result<Self, sqlx::Error> {
        let db = if database_url.starts_with("postgres://") || database_url.starts_with("postgresql://") {
            let pool = PgPool::connect(database_url).await?;
            Db::Postgres(pool)
        } else {
            let opts = SqliteConnectOptions::from_str(database_url)?.create_if_missing(true);
            let pool = if database_url.contains(":memory:") {
                SqlitePoolOptions::new()
                    .max_connections(1)
                    .connect_with(opts)
                    .await?
            } else {
                SqlitePoolOptions::new()
                    .max_connections(5)
                    .connect_with(opts)
                    .await?
            };
            Db::Sqlite(pool)
        };
        db.migrate().await?;
        Ok(db)
    }

    async fn migrate(&self) -> Result<(), sqlx::Error> {
        let stmts = [
            "CREATE TABLE IF NOT EXISTS users (
                id TEXT PRIMARY KEY,
                email TEXT UNIQUE NOT NULL,
                name TEXT NOT NULL,
                avatar_url TEXT,
                created_at BIGINT NOT NULL
            )",
            "CREATE TABLE IF NOT EXISTS oauth_states (
                state TEXT PRIMARY KEY,
                challenge TEXT NOT NULL,
                expires_at BIGINT NOT NULL
            )",
            "CREATE TABLE IF NOT EXISTS auth_codes (
                code TEXT PRIMARY KEY,
                challenge TEXT NOT NULL,
                email TEXT NOT NULL,
                name TEXT NOT NULL,
                avatar_url TEXT,
                expires_at BIGINT NOT NULL
            )",
            "CREATE TABLE IF NOT EXISTS revoked_tokens (
                jti TEXT PRIMARY KEY,
                revoked_at BIGINT NOT NULL
            )",
            "CREATE TABLE IF NOT EXISTS backups (
                id TEXT NOT NULL,
                user_id TEXT NOT NULL,
                name TEXT NOT NULL,
                project_json TEXT NOT NULL,
                size_bytes BIGINT NOT NULL,
                updated_at BIGINT NOT NULL,
                PRIMARY KEY (id, user_id)
            )",
            "CREATE TABLE IF NOT EXISTS prompts (
                id TEXT PRIMARY KEY,
                user_id TEXT NOT NULL,
                penulis TEXT NOT NULL,
                judul TEXT NOT NULL,
                ringkas TEXT NOT NULL,
                prompt TEXT NOT NULL,
                jenis TEXT NOT NULL,
                format TEXT NOT NULL,
                gaya TEXT NOT NULL,
                pratinjau TEXT,
                dipakai BIGINT NOT NULL DEFAULT 0,
                dibuat BIGINT NOT NULL
            )",
            "CREATE TABLE IF NOT EXISTS tiktok_connections (
                user_id TEXT PRIMARY KEY,
                access_token TEXT NOT NULL,
                refresh_token TEXT,
                username TEXT,
                updated_at BIGINT NOT NULL
            )",
            "CREATE TABLE IF NOT EXISTS router_configs (
                user_id TEXT PRIMARY KEY,
                config_json TEXT NOT NULL,
                updated_at BIGINT NOT NULL
            )",
        ];

        for sql in stmts {
            match self {
                Db::Postgres(p) => {
                    sqlx::query(sql).execute(p).await?;
                }
                Db::Sqlite(p) => {
                    sqlx::query(sql).execute(p).await?;
                }
            }
        }
        Ok(())
    }

    // ==================== OAUTH & USERS ====================

    pub async fn save_oauth_state(&self, state: &str, challenge: &str, expires_at: i64) -> Result<(), sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                sqlx::query("INSERT INTO oauth_states (state, challenge, expires_at) VALUES ($1, $2, $3)")
                    .bind(state).bind(challenge).bind(expires_at).execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query("INSERT INTO oauth_states (state, challenge, expires_at) VALUES (?1, ?2, ?3)")
                    .bind(state).bind(challenge).bind(expires_at).execute(p).await?;
            }
        }
        Ok(())
    }

    pub async fn take_oauth_state(&self, state: &str) -> Result<Option<(String, i64)>, sqlx::Error> {
        let res = match self {
            Db::Postgres(p) => {
                let row = sqlx::query("SELECT challenge, expires_at FROM oauth_states WHERE state = $1")
                    .bind(state).fetch_optional(p).await?;
                let _ = sqlx::query("DELETE FROM oauth_states WHERE state = $1").bind(state).execute(p).await;
                row.map(|r| (r.get::<String, _>(0), r.get::<i64, _>(1)))
            }
            Db::Sqlite(p) => {
                let row = sqlx::query("SELECT challenge, expires_at FROM oauth_states WHERE state = ?1")
                    .bind(state).fetch_optional(p).await?;
                let _ = sqlx::query("DELETE FROM oauth_states WHERE state = ?1").bind(state).execute(p).await;
                row.map(|r| (r.get::<String, _>(0), r.get::<i64, _>(1)))
            }
        };
        Ok(res)
    }

    pub async fn save_auth_code(&self, row: &AuthCodeRow) -> Result<(), sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                sqlx::query("INSERT INTO auth_codes (code, challenge, email, name, avatar_url, expires_at) VALUES ($1,$2,$3,$4,$5,$6)")
                    .bind(&row.code).bind(&row.challenge).bind(&row.email).bind(&row.name).bind(&row.avatar_url).bind(row.expires_at)
                    .execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query("INSERT INTO auth_codes (code, challenge, email, name, avatar_url, expires_at) VALUES (?1,?2,?3,?4,?5,?6)")
                    .bind(&row.code).bind(&row.challenge).bind(&row.email).bind(&row.name).bind(&row.avatar_url).bind(row.expires_at)
                    .execute(p).await?;
            }
        }
        Ok(())
    }

    pub async fn take_auth_code(&self, code: &str) -> Result<Option<AuthCodeRow>, sqlx::Error> {
        let res = match self {
            Db::Postgres(p) => {
                let r = sqlx::query("SELECT code, challenge, email, name, avatar_url, expires_at FROM auth_codes WHERE code = $1")
                    .bind(code).fetch_optional(p).await?;
                let _ = sqlx::query("DELETE FROM auth_codes WHERE code = $1").bind(code).execute(p).await;
                r.map(|row| AuthCodeRow {
                    code: row.get(0),
                    challenge: row.get(1),
                    email: row.get(2),
                    name: row.get(3),
                    avatar_url: row.get(4),
                    expires_at: row.get(5),
                })
            }
            Db::Sqlite(p) => {
                let r = sqlx::query("SELECT code, challenge, email, name, avatar_url, expires_at FROM auth_codes WHERE code = ?1")
                    .bind(code).fetch_optional(p).await?;
                let _ = sqlx::query("DELETE FROM auth_codes WHERE code = ?1").bind(code).execute(p).await;
                r.map(|row| AuthCodeRow {
                    code: row.get(0),
                    challenge: row.get(1),
                    email: row.get(2),
                    name: row.get(3),
                    avatar_url: row.get(4),
                    expires_at: row.get(5),
                })
            }
        };
        Ok(res)
    }

    pub async fn upsert_user(&self, email: &str, name: &str, avatar_url: Option<&str>) -> Result<UserRow, sqlx::Error> {
        let now = Utc::now().timestamp();
        let new_id = uuid::Uuid::new_v4().to_string();
        match self {
            Db::Postgres(p) => {
                let row = sqlx::query(
                    "INSERT INTO users (id, email, name, avatar_url, created_at) VALUES ($1,$2,$3,$4,$5)
                     ON CONFLICT (email) DO UPDATE SET name = EXCLUDED.name, avatar_url = EXCLUDED.avatar_url
                     RETURNING id, email, name, avatar_url",
                )
                .bind(&new_id).bind(email).bind(name).bind(avatar_url).bind(now)
                .fetch_one(p).await?;
                Ok(UserRow { id: row.get(0), email: row.get(1), name: row.get(2), avatar_url: row.get(3) })
            }
            Db::Sqlite(p) => {
                sqlx::query(
                    "INSERT INTO users (id, email, name, avatar_url, created_at) VALUES (?1,?2,?3,?4,?5)
                     ON CONFLICT (email) DO UPDATE SET name = excluded.name, avatar_url = excluded.avatar_url",
                )
                .bind(&new_id).bind(email).bind(name).bind(avatar_url).bind(now)
                .execute(p).await?;
                let row = sqlx::query("SELECT id, email, name, avatar_url FROM users WHERE email = ?1")
                    .bind(email).fetch_one(p).await?;
                Ok(UserRow { id: row.get(0), email: row.get(1), name: row.get(2), avatar_url: row.get(3) })
            }
        }
    }

    pub async fn revoke_token(&self, jti: &str) -> Result<(), sqlx::Error> {
        let now = Utc::now().timestamp();
        match self {
            Db::Postgres(p) => {
                sqlx::query("INSERT INTO revoked_tokens (jti, revoked_at) VALUES ($1, $2) ON CONFLICT DO NOTHING")
                    .bind(jti).bind(now).execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query("INSERT OR IGNORE INTO revoked_tokens (jti, revoked_at) VALUES (?1, ?2)")
                    .bind(jti).bind(now).execute(p).await?;
            }
        }
        Ok(())
    }

    pub async fn is_token_revoked(&self, jti: &str) -> Result<bool, sqlx::Error> {
        let found = match self {
            Db::Postgres(p) => {
                sqlx::query("SELECT 1 FROM revoked_tokens WHERE jti = $1").bind(jti).fetch_optional(p).await?.is_some()
            }
            Db::Sqlite(p) => {
                sqlx::query("SELECT 1 FROM revoked_tokens WHERE jti = ?1").bind(jti).fetch_optional(p).await?.is_some()
            }
        };
        Ok(found)
    }

    pub async fn delete_account(&self, user_id: &str) -> Result<(), sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                sqlx::query("DELETE FROM backups WHERE user_id = $1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM prompts WHERE user_id = $1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM tiktok_connections WHERE user_id = $1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM router_configs WHERE user_id = $1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM users WHERE id = $1").bind(user_id).execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query("DELETE FROM backups WHERE user_id = ?1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM prompts WHERE user_id = ?1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM tiktok_connections WHERE user_id = ?1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM router_configs WHERE user_id = ?1").bind(user_id).execute(p).await?;
                sqlx::query("DELETE FROM users WHERE id = ?1").bind(user_id).execute(p).await?;
            }
        }
        Ok(())
    }

    // ==================== BACKUPS ====================

    pub async fn upsert_backup(&self, user_id: &str, id: &str, name: &str, project_json: &str) -> Result<BackupSummary, sqlx::Error> {
        let now = Utc::now().timestamp();
        let size = project_json.len() as i64;
        match self {
            Db::Postgres(p) => {
                sqlx::query(
                    "INSERT INTO backups (id, user_id, name, project_json, size_bytes, updated_at)
                     VALUES ($1,$2,$3,$4,$5,$6)
                     ON CONFLICT (id, user_id) DO UPDATE SET
                       name = EXCLUDED.name, project_json = EXCLUDED.project_json,
                       size_bytes = EXCLUDED.size_bytes, updated_at = EXCLUDED.updated_at",
                )
                .bind(id).bind(user_id).bind(name).bind(project_json).bind(size).bind(now)
                .execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query(
                    "INSERT INTO backups (id, user_id, name, project_json, size_bytes, updated_at)
                     VALUES (?1,?2,?3,?4,?5,?6)
                     ON CONFLICT (id, user_id) DO UPDATE SET
                       name = excluded.name, project_json = excluded.project_json,
                       size_bytes = excluded.size_bytes, updated_at = excluded.updated_at",
                )
                .bind(id).bind(user_id).bind(name).bind(project_json).bind(size).bind(now)
                .execute(p).await?;
            }
        }
        Ok(BackupSummary { id: id.to_string(), name: name.to_string(), size_bytes: size, updated_at: now })
    }

    pub async fn list_backups(&self, user_id: &str) -> Result<Vec<BackupSummary>, sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                let rows = sqlx::query("SELECT id, name, size_bytes, updated_at FROM backups WHERE user_id = $1 ORDER BY updated_at DESC")
                    .bind(user_id).fetch_all(p).await?;
                Ok(rows.into_iter().map(|r| BackupSummary { id: r.get(0), name: r.get(1), size_bytes: r.get(2), updated_at: r.get(3) }).collect())
            }
            Db::Sqlite(p) => {
                let rows = sqlx::query("SELECT id, name, size_bytes, updated_at FROM backups WHERE user_id = ?1 ORDER BY updated_at DESC")
                    .bind(user_id).fetch_all(p).await?;
                Ok(rows.into_iter().map(|r| BackupSummary { id: r.get(0), name: r.get(1), size_bytes: r.get(2), updated_at: r.get(3) }).collect())
            }
        }
    }

    pub async fn get_backup(&self, user_id: &str, id: &str) -> Result<Option<BackupFull>, sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                let r = sqlx::query("SELECT id, name, project_json, updated_at FROM backups WHERE user_id = $1 AND id = $2")
                    .bind(user_id).bind(id).fetch_optional(p).await?;
                Ok(r.map(|x| BackupFull { id: x.get(0), name: x.get(1), project_json: x.get(2), updated_at: x.get(3) }))
            }
            Db::Sqlite(p) => {
                let r = sqlx::query("SELECT id, name, project_json, updated_at FROM backups WHERE user_id = ?1 AND id = ?2")
                    .bind(user_id).bind(id).fetch_optional(p).await?;
                Ok(r.map(|x| BackupFull { id: x.get(0), name: x.get(1), project_json: x.get(2), updated_at: x.get(3) }))
            }
        }
    }

    pub async fn delete_backup(&self, user_id: &str, id: &str) -> Result<bool, sqlx::Error> {
        let rows = match self {
            Db::Postgres(p) => sqlx::query("DELETE FROM backups WHERE user_id = $1 AND id = $2").bind(user_id).bind(id).execute(p).await?.rows_affected(),
            Db::Sqlite(p) => sqlx::query("DELETE FROM backups WHERE user_id = ?1 AND id = ?2").bind(user_id).bind(id).execute(p).await?.rows_affected(),
        };
        Ok(rows > 0)
    }

    // ==================== PROMPTS ====================

    pub async fn insert_prompt(&self, pr: &PromptRow) -> Result<(), sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                sqlx::query(
                    "INSERT INTO prompts (id, user_id, penulis, judul, ringkas, prompt, jenis, format, gaya, pratinjau, dipakai, dibuat)
                     VALUES ($1,$2,$3,$4,$5,$6,$7,$8,$9,$10,$11,$12)",
                )
                .bind(&pr.id).bind(&pr.user_id).bind(&pr.penulis).bind(&pr.judul).bind(&pr.ringkas)
                .bind(&pr.prompt).bind(&pr.jenis).bind(&pr.format).bind(&pr.gaya).bind(&pr.pratinjau)
                .bind(pr.dipakai).bind(pr.dibuat)
                .execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query(
                    "INSERT INTO prompts (id, user_id, penulis, judul, ringkas, prompt, jenis, format, gaya, pratinjau, dipakai, dibuat)
                     VALUES (?1,?2,?3,?4,?5,?6,?7,?8,?9,?10,?11,?12)",
                )
                .bind(&pr.id).bind(&pr.user_id).bind(&pr.penulis).bind(&pr.judul).bind(&pr.ringkas)
                .bind(&pr.prompt).bind(&pr.jenis).bind(&pr.format).bind(&pr.gaya).bind(&pr.pratinjau)
                .bind(pr.dipakai).bind(pr.dibuat)
                .execute(p).await?;
            }
        }
        Ok(())
    }

    pub async fn list_prompts(&self, user_filter: Option<&str>) -> Result<Vec<PromptRow>, sqlx::Error> {
        match (self, user_filter) {
            (Db::Postgres(p), Some(uid)) => {
                let rows = sqlx::query("SELECT id,user_id,penulis,judul,ringkas,prompt,jenis,format,gaya,pratinjau,dipakai,dibuat FROM prompts WHERE user_id = $1 ORDER BY dibuat DESC")
                    .bind(uid).fetch_all(p).await?;
                Ok(rows.into_iter().map(map_pg_prompt).collect())
            }
            (Db::Postgres(p), None) => {
                let rows = sqlx::query("SELECT id,user_id,penulis,judul,ringkas,prompt,jenis,format,gaya,pratinjau,dipakai,dibuat FROM prompts ORDER BY dibuat DESC LIMIT 100")
                    .fetch_all(p).await?;
                Ok(rows.into_iter().map(map_pg_prompt).collect())
            }
            (Db::Sqlite(p), Some(uid)) => {
                let rows = sqlx::query("SELECT id,user_id,penulis,judul,ringkas,prompt,jenis,format,gaya,pratinjau,dipakai,dibuat FROM prompts WHERE user_id = ?1 ORDER BY dibuat DESC")
                    .bind(uid).fetch_all(p).await?;
                Ok(rows.into_iter().map(map_sq_prompt).collect())
            }
            (Db::Sqlite(p), None) => {
                let rows = sqlx::query("SELECT id,user_id,penulis,judul,ringkas,prompt,jenis,format,gaya,pratinjau,dipakai,dibuat FROM prompts ORDER BY dibuat DESC LIMIT 100")
                    .fetch_all(p).await?;
                Ok(rows.into_iter().map(map_sq_prompt).collect())
            }
        }
    }

    pub async fn set_prompt_preview(&self, user_id: &str, id: &str, url: &str) -> Result<bool, sqlx::Error> {
        let n = match self {
            Db::Postgres(p) => sqlx::query("UPDATE prompts SET pratinjau = $1 WHERE id = $2 AND user_id = $3").bind(url).bind(id).bind(user_id).execute(p).await?.rows_affected(),
            Db::Sqlite(p) => sqlx::query("UPDATE prompts SET pratinjau = ?1 WHERE id = ?2 AND user_id = ?3").bind(url).bind(id).bind(user_id).execute(p).await?.rows_affected(),
        };
        Ok(n > 0)
    }

    pub async fn delete_prompt(&self, user_id: &str, id: &str) -> Result<bool, sqlx::Error> {
        let n = match self {
            Db::Postgres(p) => sqlx::query("DELETE FROM prompts WHERE id = $1 AND user_id = $2").bind(id).bind(user_id).execute(p).await?.rows_affected(),
            Db::Sqlite(p) => sqlx::query("DELETE FROM prompts WHERE id = ?1 AND user_id = ?2").bind(id).bind(user_id).execute(p).await?.rows_affected(),
        };
        Ok(n > 0)
    }

    // ==================== TIKTOK ====================

    pub async fn get_tiktok_connection(&self, user_id: &str) -> Result<Option<(String, Option<String>)>, sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                let r = sqlx::query("SELECT access_token, username FROM tiktok_connections WHERE user_id = $1")
                    .bind(user_id).fetch_optional(p).await?;
                Ok(r.map(|x| (x.get(0), x.get(1))))
            }
            Db::Sqlite(p) => {
                let r = sqlx::query("SELECT access_token, username FROM tiktok_connections WHERE user_id = ?1")
                    .bind(user_id).fetch_optional(p).await?;
                Ok(r.map(|x| (x.get(0), x.get(1))))
            }
        }
    }

    pub async fn save_tiktok_connection(&self, user_id: &str, access_token: &str, refresh_token: Option<&str>, username: Option<&str>) -> Result<(), sqlx::Error> {
        let now = Utc::now().timestamp();
        match self {
            Db::Postgres(p) => {
                sqlx::query(
                    "INSERT INTO tiktok_connections (user_id, access_token, refresh_token, username, updated_at)
                     VALUES ($1,$2,$3,$4,$5)
                     ON CONFLICT (user_id) DO UPDATE SET
                       access_token = EXCLUDED.access_token, refresh_token = EXCLUDED.refresh_token,
                       username = EXCLUDED.username, updated_at = EXCLUDED.updated_at",
                )
                .bind(user_id).bind(access_token).bind(refresh_token).bind(username).bind(now)
                .execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query(
                    "INSERT INTO tiktok_connections (user_id, access_token, refresh_token, username, updated_at)
                     VALUES (?1,?2,?3,?4,?5)
                     ON CONFLICT (user_id) DO UPDATE SET
                       access_token = excluded.access_token, refresh_token = excluded.refresh_token,
                       username = excluded.username, updated_at = excluded.updated_at",
                )
                .bind(user_id).bind(access_token).bind(refresh_token).bind(username).bind(now)
                .execute(p).await?;
            }
        }
        Ok(())
    }

    pub async fn delete_tiktok_connection(&self, user_id: &str) -> Result<(), sqlx::Error> {
        match self {
            Db::Postgres(p) => { sqlx::query("DELETE FROM tiktok_connections WHERE user_id = $1").bind(user_id).execute(p).await?; }
            Db::Sqlite(p) => { sqlx::query("DELETE FROM tiktok_connections WHERE user_id = ?1").bind(user_id).execute(p).await?; }
        }
        Ok(())
    }

    // ==================== 9ROUTER PROVIDER CONFIG SYNC (NON-SECRET METADATA) ====================

    pub async fn get_router_config(&self, user_id: &str) -> Result<Option<(String, i64)>, sqlx::Error> {
        match self {
            Db::Postgres(p) => {
                let r = sqlx::query("SELECT config_json, updated_at FROM router_configs WHERE user_id = $1")
                    .bind(user_id).fetch_optional(p).await?;
                Ok(r.map(|x| (x.get(0), x.get(1))))
            }
            Db::Sqlite(p) => {
                let r = sqlx::query("SELECT config_json, updated_at FROM router_configs WHERE user_id = ?1")
                    .bind(user_id).fetch_optional(p).await?;
                Ok(r.map(|x| (x.get(0), x.get(1))))
            }
        }
    }

    pub async fn upsert_router_config(&self, user_id: &str, config_json: &str) -> Result<i64, sqlx::Error> {
        let now = Utc::now().timestamp();
        match self {
            Db::Postgres(p) => {
                sqlx::query(
                    "INSERT INTO router_configs (user_id, config_json, updated_at) VALUES ($1, $2, $3)
                     ON CONFLICT (user_id) DO UPDATE SET config_json = EXCLUDED.config_json, updated_at = EXCLUDED.updated_at",
                )
                .bind(user_id).bind(config_json).bind(now)
                .execute(p).await?;
            }
            Db::Sqlite(p) => {
                sqlx::query(
                    "INSERT INTO router_configs (user_id, config_json, updated_at) VALUES (?1, ?2, ?3)
                     ON CONFLICT (user_id) DO UPDATE SET config_json = excluded.config_json, updated_at = excluded.updated_at",
                )
                .bind(user_id).bind(config_json).bind(now)
                .execute(p).await?;
            }
        }
        Ok(now)
    }
}

fn map_pg_prompt(r: sqlx::postgres::PgRow) -> PromptRow {
    PromptRow {
        id: r.get(0), user_id: r.get(1), penulis: r.get(2), judul: r.get(3), ringkas: r.get(4),
        prompt: r.get(5), jenis: r.get(6), format: r.get(7), gaya: r.get(8),
        pratinjau: r.get(9), dipakai: r.get(10), dibuat: r.get(11),
    }
}

fn map_sq_prompt(r: sqlx::sqlite::SqliteRow) -> PromptRow {
    PromptRow {
        id: r.get(0), user_id: r.get(1), penulis: r.get(2), judul: r.get(3), ringkas: r.get(4),
        prompt: r.get(5), jenis: r.get(6), format: r.get(7), gaya: r.get(8),
        pratinjau: r.get(9), dipakai: r.get(10), dibuat: r.get(11),
    }
}
