//! 9Router-Style Flexible Multi-Provider & Multi-Key Pool Engine.
//!
//! Allows adding unlimited OpenAI-compatible, Anthropic-compatible, or Gemini providers
//! (e.g., River AI, 9Router, Ollama, Together, Cerebras, SiliconFlow, custom proxies),
//! attaching multiple API keys per provider with Round-Robin + Sticky rotation & auto-failover,
//! testing connections one-by-one, and importing models directly from `/models`.
//!
//! Security guarantee: actual API key strings are stored ONLY in `SecretStore`
//! (`SecretKey::RouterConnectionKey(conn_id)` -> Android Keystore AES-256-GCM),
//! never persisted in plaintext SQLite JSON.

use crate::map_reqwest_error;
use hypeframe_config::{AppError, AppResult, LlmWireFormat, SecretKey, SecretStore};
use hypeframe_storage::Database;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::{Arc, Mutex};
use std::time::Instant;
use uuid::Uuid;

pub const ROUTER_KV_KEY: &str = "router_providers_v1";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RouterConnection {
    pub id: String,
    pub label: String,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default)]
    pub last_status: Option<String>,
    #[serde(default)]
    pub last_latency_ms: Option<u64>,
    #[serde(default)]
    pub has_key: bool,
}

fn default_true() -> bool {
    true
}

fn default_sticky() -> u32 {
    1
}

fn default_thinking() -> String {
    "auto".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RouterProvider {
    pub id: String,
    pub name: String,
    pub base_url: String,
    #[serde(default = "default_wire")]
    pub protocol: LlmWireFormat,
    #[serde(default = "default_true")]
    pub round_robin: bool,
    #[serde(default = "default_sticky")]
    pub sticky_count: u32,
    #[serde(default = "default_thinking")]
    pub thinking_mode: String,
    #[serde(default)]
    pub connections: Vec<RouterConnection>,
    #[serde(default)]
    pub models: Vec<String>,
    #[serde(default)]
    pub active_model: Option<String>,
}

fn default_wire() -> LlmWireFormat {
    LlmWireFormat::OpenAiCompatible
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ConnectionTestResult {
    pub connection_id: String,
    pub label: String,
    pub ok: bool,
    pub status_code: u16,
    pub latency_ms: u64,
    pub message: String,
}

/// Manages 9Router-style provider definitions, Keystore-backed connection pools,
/// Round-Robin + Sticky counters, live connection probes, and `/models` importing.
pub struct ProviderRouter {
    db: Arc<Database>,
    secrets: Arc<dyn SecretStore>,
    http: reqwest::Client,
    /// Maps provider_id -> (current_index, sticky_uses_so_far)
    rr_state: Mutex<HashMap<String, (usize, u32)>>,
}

impl ProviderRouter {
    pub fn new(db: Arc<Database>, secrets: Arc<dyn SecretStore>, http: reqwest::Client) -> Self {
        Self {
            db,
            secrets,
            http,
            rr_state: Mutex::new(HashMap::new()),
        }
    }

    pub fn list_providers(&self) -> AppResult<Vec<RouterProvider>> {
        let raw = self.db.get_kv(ROUTER_KV_KEY)?;
        let mut list: Vec<RouterProvider> = match raw {
            Some(s) if !s.trim().is_empty() => serde_json::from_str(&s).unwrap_or_default(),
            _ => Vec::new(),
        };
        for p in &mut list {
            for c in &mut p.connections {
                c.has_key = self
                    .secrets
                    .has(&SecretKey::RouterConnectionKey(c.id.clone()))
                    .unwrap_or(false);
            }
        }
        Ok(list)
    }

    pub fn get_provider(&self, provider_id: &str) -> AppResult<Option<RouterProvider>> {
        Ok(self.list_providers()?.into_iter().find(|p| p.id == provider_id))
    }

    pub fn save_all(&self, providers: &[RouterProvider]) -> AppResult<()> {
        let json = serde_json::to_string(providers)
            .map_err(|e| AppError::Serialization(e.to_string()))?;
        self.db.set_kv(ROUTER_KV_KEY, &json)
    }

    pub fn upsert_provider(
        &self,
        id: Option<&str>,
        name: &str,
        base_url: &str,
        protocol_str: &str,
        round_robin: bool,
        sticky_count: u32,
        thinking_mode: &str,
    ) -> AppResult<RouterProvider> {
        let clean_name = name.trim();
        let clean_url = base_url.trim().trim_end_matches('/');
        if clean_name.is_empty() {
            return Err(AppError::InvalidInput("Nama provider tidak boleh kosong.".into()));
        }
        url::Url::parse(clean_url)
            .map_err(|e| AppError::InvalidInput(format!("Base URL tidak valid: {e}")))?;

        let protocol = match protocol_str.trim().to_lowercase().as_str() {
            "anthropic" | "claude" => LlmWireFormat::AnthropicMessages,
            "gemini" | "google" => LlmWireFormat::GoogleGemini,
            _ => LlmWireFormat::OpenAiCompatible,
        };

        let mut list = self.list_providers()?;
        let pid = id
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .unwrap_or_else(|| {
                let slug: String = clean_name
                    .chars()
                    .map(|c| if c.is_ascii_alphanumeric() { c.to_ascii_lowercase() } else { '-' })
                    .collect();
                format!("cr-{}-{}", slug.trim_matches('-'), &Uuid::new_v4().to_string()[..6])
            });

        let updated = if let Some(existing) = list.iter_mut().find(|p| p.id == pid) {
            existing.name = clean_name.to_string();
            existing.base_url = clean_url.to_string();
            existing.protocol = protocol;
            existing.round_robin = round_robin;
            existing.sticky_count = sticky_count.max(1);
            existing.thinking_mode = thinking_mode.trim().to_lowercase();
            existing.clone()
        } else {
            let created = RouterProvider {
                id: pid.clone(),
                name: clean_name.to_string(),
                base_url: clean_url.to_string(),
                protocol,
                round_robin,
                sticky_count: sticky_count.max(1),
                thinking_mode: thinking_mode.trim().to_lowercase(),
                connections: Vec::new(),
                models: Vec::new(),
                active_model: None,
            };
            list.push(created.clone());
            created
        };

        self.save_all(&list)?;
        Ok(updated)
    }

    pub fn delete_provider(&self, provider_id: &str) -> AppResult<()> {
        let mut list = self.list_providers()?;
        if let Some(target) = list.iter().find(|p| p.id == provider_id) {
            for c in &target.connections {
                let _ = self.secrets.delete(&SecretKey::RouterConnectionKey(c.id.clone()));
            }
        }
        list.retain(|p| p.id != provider_id);
        self.save_all(&list)
    }

    pub fn add_connection(
        &self,
        provider_id: &str,
        label: &str,
        api_key: &str,
    ) -> AppResult<RouterProvider> {
        let clean_key = api_key.trim();
        if clean_key.is_empty() {
            return Err(AppError::InvalidInput("API Key tidak boleh kosong.".into()));
        }
        let mut list = self.list_providers()?;
        let prov = list
            .iter_mut()
            .find(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;

        let cid = format!("conn-{}", &Uuid::new_v4().to_string()[..8]);
        self.secrets
            .set(&SecretKey::RouterConnectionKey(cid.clone()), clean_key)?;

        let clean_label = if label.trim().is_empty() {
            format!("Key #{}", prov.connections.len() + 1)
        } else {
            label.trim().to_string()
        };

        prov.connections.push(RouterConnection {
            id: cid,
            label: clean_label,
            enabled: true,
            last_status: Some("siap".into()),
            last_latency_ms: None,
            has_key: true,
        });
        let res = prov.clone();
        self.save_all(&list)?;
        Ok(res)
    }

    pub fn toggle_connection(
        &self,
        provider_id: &str,
        connection_id: &str,
        enabled: bool,
    ) -> AppResult<RouterProvider> {
        let mut list = self.list_providers()?;
        let prov = list
            .iter_mut()
            .find(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;
        if let Some(c) = prov.connections.iter_mut().find(|c| c.id == connection_id) {
            c.enabled = enabled;
        }
        let res = prov.clone();
        self.save_all(&list)?;
        Ok(res)
    }

    pub fn delete_connection(&self, provider_id: &str, connection_id: &str) -> AppResult<RouterProvider> {
        let _ = self
            .secrets
            .delete(&SecretKey::RouterConnectionKey(connection_id.to_string()));
        let mut list = self.list_providers()?;
        let prov = list
            .iter_mut()
            .find(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;
        prov.connections.retain(|c| c.id != connection_id);
        let res = prov.clone();
        self.save_all(&list)?;
        Ok(res)
    }

    pub fn add_model(&self, provider_id: &str, model_id: &str) -> AppResult<RouterProvider> {
        let m = model_id.trim();
        if m.is_empty() {
            return Err(AppError::InvalidInput("Model ID tidak boleh kosong.".into()));
        }
        let mut list = self.list_providers()?;
        let prov = list
            .iter_mut()
            .find(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;
        if !prov.models.iter().any(|x| x == m) {
            prov.models.push(m.to_string());
        }
        if prov.active_model.is_none() {
            prov.active_model = Some(m.to_string());
        }
        let res = prov.clone();
        self.save_all(&list)?;
        Ok(res)
    }

    pub fn remove_model(&self, provider_id: &str, model_id: &str) -> AppResult<RouterProvider> {
        let mut list = self.list_providers()?;
        let prov = list
            .iter_mut()
            .find(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;
        prov.models.retain(|x| x != model_id);
        if prov.active_model.as_deref() == Some(model_id) {
            prov.active_model = prov.models.first().cloned();
        }
        let res = prov.clone();
        self.save_all(&list)?;
        Ok(res)
    }

    /// Returns ordered active `(connection_id, api_key)` candidates honoring Round-Robin + Sticky count
    /// so callers automatically fail over to the next key on HTTP 429 / 401 / 5xx!
    pub fn ordered_keys_for_provider(&self, provider: &RouterProvider) -> AppResult<Vec<(String, String)>> {
        let mut enabled_keys = Vec::new();
        for c in &provider.connections {
            if !c.enabled {
                continue;
            }
            if let Some(key) = self.secrets.get(&SecretKey::RouterConnectionKey(c.id.clone()))? {
                enabled_keys.push((c.id.clone(), key));
            }
        }
        if enabled_keys.is_empty() {
            return Ok(Vec::new());
        }
        if !provider.round_robin || enabled_keys.len() == 1 {
            return Ok(enabled_keys);
        }

        let start_idx = {
            let mut guard = self.rr_state.lock().unwrap();
            let entry = guard.entry(provider.id.clone()).or_insert((0, 0));
            let idx = entry.0 % enabled_keys.len();
            entry.1 += 1;
            if entry.1 >= provider.sticky_count.max(1) {
                entry.0 = (idx + 1) % enabled_keys.len();
                entry.1 = 0;
            }
            idx
        };

        let mut rotated = Vec::with_capacity(enabled_keys.len());
        for offset in 0..enabled_keys.len() {
            rotated.push(enabled_keys[(start_idx + offset) % enabled_keys.len()].clone());
        }
        Ok(rotated)
    }

    /// Collects all available Google Gemini API keys (primary built-in Keystore key + any custom Gemini/Google router keys)
    /// for automatic multi-key rotation on Gemini TTS & Google Flow/Lyria Music!
    pub fn collect_google_ai_keys(&self) -> AppResult<Vec<String>> {
        let mut keys = Vec::new();
        if let Some(k) = self.secrets.get(&SecretKey::LlmApiKey("gemini".into()))? {
            keys.push(k);
        }
        if let Some(k) = self.secrets.get(&SecretKey::MediaApiKey("gemini".into()))? {
            if !keys.contains(&k) {
                keys.push(k);
            }
        }
        if let Some(k) = self.secrets.get(&SecretKey::MediaApiKey("google_flow_music".into()))? {
            if !keys.contains(&k) {
                keys.push(k);
            }
        }
        if let Ok(providers) = self.list_providers() {
            for p in providers {
                if p.protocol == LlmWireFormat::GoogleGemini
                    || p.base_url.contains("generativelanguage.googleapis.com")
                {
                    if let Ok(ordered) = self.ordered_keys_for_provider(&p) {
                        for (_, k) in ordered {
                            if !keys.contains(&k) {
                                keys.push(k);
                            }
                        }
                    }
                }
            }
        }
        Ok(keys)
    }

    /// Live `Import from /models` (exact 9Router workflow!).
    /// Supports OpenAI `data[].id`, Gemini `models[].name`, and Anthropic `data[].id`.
    pub async fn import_models_from_endpoint(&self, provider_id: &str) -> AppResult<RouterProvider> {
        let prov = self
            .get_provider(provider_id)?
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;

        let keys = self.ordered_keys_for_provider(&prov)?;
        let (_, api_key) = keys.first().ok_or_else(|| {
            AppError::Unauthorized("Tambahkan minimal 1 API Key aktif terlebih dahulu sebelum mengimpor /models.".into())
        })?;

        let base = prov.base_url.trim_end_matches('/');
        let url = format!("{base}/models");

        let mut req = self.http.get(&url);
        req = match prov.protocol {
            LlmWireFormat::OpenAiCompatible => req.bearer_auth(api_key),
            LlmWireFormat::AnthropicMessages => req
                .header("x-api-key", api_key)
                .header("anthropic-version", "2023-06-01"),
            LlmWireFormat::GoogleGemini => req.header("x-goog-api-key", api_key),
        };

        let resp = req.send().await.map_err(map_reqwest_error)?;
        let status = resp.status();
        let body: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(format!("Respons /models bukan JSON valid: {e}")))?;

        if !status.is_success() {
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: format!("Endpoint /models mengembalikan HTTP {}", status.as_u16()),
            });
        }

        let mut imported = Vec::new();
        if let Some(arr) = body.get("data").and_then(|v| v.as_array()) {
            for item in arr {
                if let Some(id) = item.get("id").and_then(|v| v.as_str()) {
                    if !id.is_empty() {
                        imported.push(id.to_string());
                    }
                }
            }
        } else if let Some(arr) = body.get("models").and_then(|v| v.as_array()) {
            for item in arr {
                if let Some(name) = item.get("name").and_then(|v| v.as_str()) {
                    let clean = name.strip_prefix("models/").unwrap_or(name);
                    if !clean.is_empty() {
                        imported.push(clean.to_string());
                    }
                }
            }
        }

        let mut list = self.list_providers()?;
        let target = list
            .iter_mut()
            .find(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;
        for m in imported {
            if !target.models.contains(&m) {
                target.models.push(m);
            }
        }
        if target.active_model.is_none() {
            target.active_model = target.models.first().cloned();
        }
        let out = target.clone();
        self.save_all(&list)?;
        Ok(out)
    }

    /// Live `Test Connection One-by-One` (exact 9Router workflow!).
    pub async fn test_connections_one_by_one(&self, provider_id: &str) -> AppResult<Vec<ConnectionTestResult>> {
        let mut list = self.list_providers()?;
        let prov_idx = list
            .iter()
            .position(|p| p.id == provider_id)
            .ok_or_else(|| AppError::NotFound(format!("Provider '{provider_id}'")))?;

        let base = list[prov_idx].base_url.trim_end_matches('/').to_string();
        let protocol = list[prov_idx].protocol;
        let url = format!("{base}/models");

        let mut results = Vec::new();
        for conn in &mut list[prov_idx].connections {
            let Some(key) = self.secrets.get(&SecretKey::RouterConnectionKey(conn.id.clone()))? else {
                conn.last_status = Some("key kosong".into());
                results.push(ConnectionTestResult {
                    connection_id: conn.id.clone(),
                    label: conn.label.clone(),
                    ok: false,
                    status_code: 0,
                    latency_ms: 0,
                    message: "Kunci belum tersimpan di Keystore".into(),
                });
                continue;
            };

            let start = Instant::now();
            let req = match protocol {
                LlmWireFormat::OpenAiCompatible => self.http.get(&url).bearer_auth(&key),
                LlmWireFormat::AnthropicMessages => self
                    .http
                    .get(&url)
                    .header("x-api-key", &key)
                    .header("anthropic-version", "2023-06-01"),
                LlmWireFormat::GoogleGemini => self.http.get(&url).header("x-goog-api-key", &key),
            };

            match req.send().await {
                Ok(resp) => {
                    let ms = start.elapsed().as_millis() as u64;
                    let code = resp.status().as_u16();
                    let ok = resp.status().is_success();
                    conn.last_latency_ms = Some(ms);
                    conn.last_status = Some(if ok {
                        format!("active ({ms}ms)")
                    } else {
                        format!("HTTP {code}")
                    });
                    results.push(ConnectionTestResult {
                        connection_id: conn.id.clone(),
                        label: conn.label.clone(),
                        ok,
                        status_code: code,
                        latency_ms: ms,
                        message: if ok {
                            format!("Terhubung ({ms} ms)")
                        } else {
                            format!("Ditolak server (HTTP {code})")
                        },
                    });
                }
                Err(e) => {
                    let ms = start.elapsed().as_millis() as u64;
                    conn.last_latency_ms = Some(ms);
                    conn.last_status = Some("gagal koneksi".into());
                    results.push(ConnectionTestResult {
                        connection_id: conn.id.clone(),
                        label: conn.label.clone(),
                        ok: false,
                        status_code: 0,
                        latency_ms: ms,
                        message: format!("Gagal terhubung: {e}"),
                    });
                }
            }
        }
        self.save_all(&list)?;
        Ok(results)
    }
}
