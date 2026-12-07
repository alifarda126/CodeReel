//! Unified multi-provider LLM client supporting:
//! - Unlimited 9Router-style custom providers (OpenAI-compatible, Anthropic, Gemini) with
//!   multi-key Round-Robin + Sticky rotation & automatic failover on 429/401/403/5xx.
//! - All 8 built-in providers: Gemini, Claude API, OpenRouter, DeepSeek, Groq, Mistral, OpenCode Zen, and Custom URL.

use crate::router::ProviderRouter;
use hypeframe_config::{
    builtin_llm_providers, AppConfig, AppError, AppResult, LlmWireFormat, SecretKey, SecretStore,
};
use serde::{Deserialize, Serialize};
use std::sync::Arc;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LlmMessage {
    pub role: String,
    pub content: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LlmToolSpec {
    pub name: String,
    pub description: String,
    pub parameters: serde_json::Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LlmToolCall {
    pub id: String,
    pub name: String,
    pub arguments: serde_json::Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LlmResponse {
    pub text: String,
    pub tool_calls: Vec<LlmToolCall>,
    pub input_tokens: i64,
    pub output_tokens: i64,
    pub estimated_usd: f64,
    pub provider: String,
    pub model: String,
}

pub struct LlmClient {
    config: AppConfig,
    http: reqwest::Client,
    secrets: Arc<dyn SecretStore>,
    router: Option<Arc<ProviderRouter>>,
}

impl LlmClient {
    pub fn new(config: AppConfig, http: reqwest::Client, secrets: Arc<dyn SecretStore>) -> Self {
        Self {
            config,
            http,
            secrets,
            router: None,
        }
    }

    pub fn with_router(mut self, router: Arc<ProviderRouter>) -> Self {
        self.router = Some(router);
        self
    }

    pub async fn chat(
        &self,
        provider_id: &str,
        model: &str,
        custom_base_url: Option<&str>,
        system_prompt: &str,
        messages: &[LlmMessage],
        tools: &[LlmToolSpec],
    ) -> AppResult<LlmResponse> {
        // 1. Check 9Router custom providers first (supports multi-key Round-Robin + Sticky + auto-failover).
        if let Some(router) = &self.router {
            if let Some(rp) = router.get_provider(provider_id)? {
                let keys = router.ordered_keys_for_provider(&rp)?;
                if keys.is_empty() {
                    return Err(AppError::Unauthorized(format!(
                        "Belum ada API Key aktif untuk provider {}. Tambahkan kunci di Profil > Asisten AI.",
                        rp.name
                    )));
                }
                let chosen_model = if !model.trim().is_empty() {
                    model.trim().to_string()
                } else if let Some(active) = &rp.active_model {
                    active.clone()
                } else if let Some(first) = rp.models.first() {
                    first.clone()
                } else {
                    "gpt-4o-mini".to_string()
                };

                let base_url = rp.base_url.trim_end_matches('/');
                let mut last_err: Option<AppError> = None;
                for (_, api_key) in &keys {
                    match self
                        .dispatch_wire(
                            rp.protocol,
                            &rp.id,
                            base_url,
                            api_key,
                            &chosen_model,
                            &rp.thinking_mode,
                            system_prompt,
                            messages,
                            tools,
                        )
                        .await
                    {
                        Ok(resp) => return Ok(resp),
                        Err(e) if should_failover_next_key(&e) => {
                            last_err = Some(e);
                            continue;
                        }
                        Err(e) => return Err(e),
                    }
                }
                return Err(last_err.unwrap_or_else(|| {
                    AppError::ServerError {
                        status: 502,
                        message: format!("Semua kunci aktif pada {} gagal merespons.", rp.name),
                    }
                }));
            }
        }

        // 2. Fallback to built-in 8 providers.
        let providers = builtin_llm_providers();
        let desc = providers
            .iter()
            .find(|p| p.id == provider_id)
            .cloned()
            .ok_or_else(|| AppError::InvalidInput(format!("Penyedia AI tidak dikenal: {provider_id}")))?;

        let mut candidate_keys = Vec::new();
        if let Some(primary) = self.secrets.get(&SecretKey::LlmApiKey(provider_id.to_string()))? {
            candidate_keys.push(primary);
        }
        // If Gemini built-in has extra keys in custom Google router providers, append as failover!
        if provider_id == "gemini" {
            if let Some(router) = &self.router {
                if let Ok(extra) = router.collect_google_ai_keys() {
                    for k in extra {
                        if !candidate_keys.contains(&k) {
                            candidate_keys.push(k);
                        }
                    }
                }
            }
        }
        if candidate_keys.is_empty() {
            return Err(AppError::Unauthorized(format!(
                "Kunci API untuk {} belum diatur. Masukkan kunci di Profil > Asisten AI.",
                desc.name
            )));
        }

        let base_url = if provider_id == "custom" {
            custom_base_url
                .filter(|u| !u.trim().is_empty())
                .unwrap_or(&desc.default_base_url)
        } else {
            &desc.default_base_url
        }
        .trim_end_matches('/');

        let chosen_model = if model.trim().is_empty() {
            desc.default_model.as_str()
        } else {
            model.trim()
        };

        let mut last_err: Option<AppError> = None;
        for api_key in &candidate_keys {
            match self
                .dispatch_wire(
                    desc.wire_format,
                    provider_id,
                    base_url,
                    api_key,
                    chosen_model,
                    "auto",
                    system_prompt,
                    messages,
                    tools,
                )
                .await
            {
                Ok(resp) => return Ok(resp),
                Err(e) if should_failover_next_key(&e) => {
                    last_err = Some(e);
                    continue;
                }
                Err(e) => return Err(e),
            }
        }
        Err(last_err.unwrap_or_else(|| AppError::ServerError {
            status: 502,
            message: format!("Permintaan ke {} gagal.", desc.name),
        }))
    }

    #[allow(clippy::too_many_arguments)]
    async fn dispatch_wire(
        &self,
        wire: LlmWireFormat,
        provider_id: &str,
        base_url: &str,
        api_key: &str,
        model: &str,
        thinking_mode: &str,
        system_prompt: &str,
        messages: &[LlmMessage],
        tools: &[LlmToolSpec],
    ) -> AppResult<LlmResponse> {
        match wire {
            LlmWireFormat::OpenAiCompatible => {
                self.call_openai_compat(
                    provider_id,
                    base_url,
                    api_key,
                    model,
                    thinking_mode,
                    system_prompt,
                    messages,
                    tools,
                )
                .await
            }
            LlmWireFormat::AnthropicMessages => {
                self.call_anthropic(provider_id, base_url, api_key, model, system_prompt, messages, tools)
                    .await
            }
            LlmWireFormat::GoogleGemini => {
                self.call_gemini(provider_id, base_url, api_key, model, system_prompt, messages, tools)
                    .await
            }
        }
    }

    #[allow(clippy::too_many_arguments)]
    async fn call_openai_compat(
        &self,
        provider_id: &str,
        base_url: &str,
        api_key: &str,
        model: &str,
        thinking_mode: &str,
        system_prompt: &str,
        messages: &[LlmMessage],
        tools: &[LlmToolSpec],
    ) -> AppResult<LlmResponse> {
        let mut msg_arr = vec![serde_json::json!({ "role": "system", "content": system_prompt })];
        for m in messages {
            msg_arr.push(serde_json::json!({ "role": m.role, "content": m.content }));
        }

        let mut payload = serde_json::json!({
            "model": model,
            "messages": msg_arr,
        });
        match thinking_mode {
            "low" | "medium" | "high" => {
                payload["reasoning_effort"] = serde_json::json!(thinking_mode);
            }
            _ => {}
        }
        if !tools.is_empty() {
            let tool_defs: Vec<_> = tools
                .iter()
                .map(|t| {
                    serde_json::json!({
                        "type": "function",
                        "function": {
                            "name": t.name,
                            "description": t.description,
                            "parameters": t.parameters
                        }
                    })
                })
                .collect();
            payload["tools"] = serde_json::Value::Array(tool_defs);
        }

        let mut req = self
            .http
            .post(format!("{base_url}/chat/completions"))
            .bearer_auth(api_key)
            .json(&payload);

        if provider_id == "openrouter" {
            req = req
                .header("x-title", "CodeReel")
                .header("http-referer", &self.config.app_homepage_url);
        }

        let resp = req.send().await.map_err(crate::map_reqwest_error)?;
        let status = resp.status();
        let raw_text = resp
            .text()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let body: serde_json::Value = serde_json::from_str(&raw_text)
            .unwrap_or_else(|_| serde_json::json!({ "error": { "message": truncate_error(&raw_text, 320) } }));
        if status.as_u16() == 401 || status.as_u16() == 403 {
            return Err(AppError::Unauthorized("Kunci API ditolak oleh penyedia AI.".into()));
        }
        if !status.is_success() {
            let msg = body
                .pointer("/error/message")
                .and_then(|v| v.as_str())
                .unwrap_or("Permintaan LLM gagal");
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: truncate_error(msg, 360),
            });
        }

        let msg = body.pointer("/choices/0/message").cloned().unwrap_or_default();
        let text = msg
            .get("content")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string();

        let mut tool_calls = Vec::new();
        if let Some(arr) = msg.get("tool_calls").and_then(|v| v.as_array()) {
            for tc in arr {
                let id = tc.get("id").and_then(|v| v.as_str()).unwrap_or("tc").to_string();
                let name = tc
                    .pointer("/function/name")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string();
                let args_raw = tc
                    .pointer("/function/arguments")
                    .and_then(|v| v.as_str())
                    .unwrap_or("{}");
                let arguments = serde_json::from_str(args_raw).unwrap_or(serde_json::json!({}));
                if !name.is_empty() {
                    tool_calls.push(LlmToolCall { id, name, arguments });
                }
            }
        }

        let in_tok = body.pointer("/usage/prompt_tokens").and_then(|v| v.as_i64()).unwrap_or(0);
        let out_tok = body.pointer("/usage/completion_tokens").and_then(|v| v.as_i64()).unwrap_or(0);

        Ok(LlmResponse {
            text,
            tool_calls,
            input_tokens: in_tok,
            output_tokens: out_tok,
            estimated_usd: estimate_cost_usd(in_tok, out_tok),
            provider: provider_id.to_string(),
            model: model.to_string(),
        })
    }

    #[allow(clippy::too_many_arguments)]
    async fn call_anthropic(
        &self,
        provider_id: &str,
        base_url: &str,
        api_key: &str,
        model: &str,
        system_prompt: &str,
        messages: &[LlmMessage],
        tools: &[LlmToolSpec],
    ) -> AppResult<LlmResponse> {
        let msg_arr = coalesce_messages_for_anthropic(messages);

        let mut payload = serde_json::json!({
            "model": model,
            "max_tokens": 2048,
            "system": system_prompt,
            "messages": msg_arr,
        });
        if !tools.is_empty() {
            let defs: Vec<_> = tools
                .iter()
                .map(|t| {
                    serde_json::json!({
                        "name": t.name,
                        "description": t.description,
                        "input_schema": t.parameters
                    })
                })
                .collect();
            payload["tools"] = serde_json::Value::Array(defs);
        }

        let resp = self
            .http
            .post(format!("{base_url}/messages"))
            .header("x-api-key", api_key)
            .header("anthropic-version", "2023-06-01")
            .json(&payload)
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;

        let status = resp.status();
        let raw_text = resp
            .text()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let body: serde_json::Value = serde_json::from_str(&raw_text)
            .unwrap_or_else(|_| serde_json::json!({ "error": { "message": truncate_error(&raw_text, 320) } }));
        if status.as_u16() == 401 || status.as_u16() == 403 {
            return Err(AppError::Unauthorized("Kunci API Anthropic Claude ditolak.".into()));
        }
        if !status.is_success() {
            let msg = body
                .pointer("/error/message")
                .and_then(|v| v.as_str())
                .unwrap_or("Permintaan Claude gagal");
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: truncate_error(msg, 360),
            });
        }

        let mut text = String::new();
        let mut tool_calls = Vec::new();
        if let Some(arr) = body.get("content").and_then(|v| v.as_array()) {
            for block in arr {
                match block.get("type").and_then(|v| v.as_str()) {
                    Some("text") => {
                        if let Some(t) = block.get("text").and_then(|v| v.as_str()) {
                            if !text.is_empty() {
                                text.push('\n');
                            }
                            text.push_str(t);
                        }
                    }
                    Some("tool_use") => {
                        let id = block.get("id").and_then(|v| v.as_str()).unwrap_or("tu").to_string();
                        let name = block.get("name").and_then(|v| v.as_str()).unwrap_or("").to_string();
                        let arguments = block.get("input").cloned().unwrap_or(serde_json::json!({}));
                        if !name.is_empty() {
                            tool_calls.push(LlmToolCall { id, name, arguments });
                        }
                    }
                    _ => {}
                }
            }
        }

        let in_tok = body.pointer("/usage/input_tokens").and_then(|v| v.as_i64()).unwrap_or(0);
        let out_tok = body.pointer("/usage/output_tokens").and_then(|v| v.as_i64()).unwrap_or(0);

        Ok(LlmResponse {
            text,
            tool_calls,
            input_tokens: in_tok,
            output_tokens: out_tok,
            estimated_usd: estimate_cost_usd(in_tok, out_tok),
            provider: provider_id.to_string(),
            model: model.to_string(),
        })
    }

    #[allow(clippy::too_many_arguments)]
    async fn call_gemini(
        &self,
        provider_id: &str,
        base_url: &str,
        api_key: &str,
        model: &str,
        system_prompt: &str,
        messages: &[LlmMessage],
        tools: &[LlmToolSpec],
    ) -> AppResult<LlmResponse> {
        let contents = coalesce_messages_for_gemini(messages);

        let mut payload = serde_json::json!({
            "systemInstruction": { "parts": [{ "text": system_prompt }] },
            "contents": contents
        });
        if !tools.is_empty() {
            let decls: Vec<_> = tools
                .iter()
                .map(|t| {
                    let mut decl = serde_json::Map::new();
                    decl.insert("name".into(), serde_json::json!(t.name));
                    decl.insert("description".into(), serde_json::json!(t.description));
                    // Gemini OpenAPI 3.0.3 `parameters` rejects `additionalProperties` and empty OBJECT schemas.
                    if let Some(clean_params) = sanitize_gemini_schema(&t.parameters, true) {
                        decl.insert("parameters".into(), clean_params);
                    }
                    serde_json::Value::Object(decl)
                })
                .collect();
            payload["tools"] = serde_json::json!([{ "functionDeclarations": decls }]);
        }

        let clean_model = model.trim().trim_start_matches("models/");
        let url = format!("{base_url}/models/{clean_model}:generateContent");
        let resp = self
            .http
            .post(url)
            .header("x-goog-api-key", api_key)
            .json(&payload)
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;

        let status = resp.status();
        let raw_text = resp
            .text()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let body: serde_json::Value = serde_json::from_str(&raw_text)
            .unwrap_or_else(|_| serde_json::json!({ "error": { "message": truncate_error(&raw_text, 320) } }));
        if status.as_u16() == 401 || status.as_u16() == 403 {
            return Err(AppError::Unauthorized("Kunci API Google Gemini ditolak. Periksa di Setelan > Asisten AI.".into()));
        }
        if !status.is_success() {
            let msg = body
                .pointer("/error/message")
                .and_then(|v| v.as_str())
                .unwrap_or("Permintaan Gemini gagal");
            let lower = msg.to_ascii_lowercase();
            let raw_upper = raw_text.to_ascii_uppercase();
            if status.as_u16() == 400
                && (raw_upper.contains("API_KEY_INVALID") || lower.contains("api key not valid"))
            {
                return Err(AppError::Unauthorized(
                    "Kunci API Google Gemini tidak valid. Periksa kembali kunci di Setelan > Asisten AI.".into(),
                ));
            }
            return Err(AppError::ServerError {
                status: status.as_u16(),
                message: truncate_error(msg, 360),
            });
        }

        let mut text = String::new();
        let mut tool_calls = Vec::new();
        if let Some(parts) = body
            .pointer("/candidates/0/content/parts")
            .and_then(|v| v.as_array())
        {
            for (idx, p) in parts.iter().enumerate() {
                if let Some(t) = p.get("text").and_then(|v| v.as_str()) {
                    if !text.is_empty() {
                        text.push('\n');
                    }
                    text.push_str(t);
                }
                if let Some(fc) = p.get("functionCall") {
                    let name = fc.get("name").and_then(|v| v.as_str()).unwrap_or("").to_string();
                    let arguments = fc.get("args").cloned().unwrap_or(serde_json::json!({}));
                    if !name.is_empty() {
                        tool_calls.push(LlmToolCall {
                            id: format!("gem_{idx}"),
                            name,
                            arguments,
                        });
                    }
                }
            }
        }

        let in_tok = body
            .pointer("/usageMetadata/promptTokenCount")
            .and_then(|v| v.as_i64())
            .unwrap_or(0);
        let out_tok = body
            .pointer("/usageMetadata/candidatesTokenCount")
            .and_then(|v| v.as_i64())
            .unwrap_or(0);

        Ok(LlmResponse {
            text,
            tool_calls,
            input_tokens: in_tok,
            output_tokens: out_tok,
            estimated_usd: estimate_cost_usd(in_tok, out_tok),
            provider: provider_id.to_string(),
            model: model.to_string(),
        })
    }
}

fn should_failover_next_key(err: &AppError) -> bool {
    match err {
        AppError::Unauthorized(_) => true,
        AppError::ServerError { status, .. } => *status == 429 || *status >= 500,
        _ => false,
    }
}

fn estimate_cost_usd(in_tokens: i64, out_tokens: i64) -> f64 {
    (in_tokens.max(0) as f64 * 0.0000005) + (out_tokens.max(0) as f64 * 0.0000015)
}

fn truncate_error(raw: &str, max_chars: usize) -> String {
    let trimmed = raw.trim();
    if trimmed.chars().count() <= max_chars {
        return trimmed.to_string();
    }
    let prefix: String = trimmed.chars().take(max_chars).collect();
    format!("{prefix}...")
}

/// Converts a generic JSON Schema into Gemini's strict OpenAPI 3.0.3 `Schema` subset:
/// - Strips unsupported keywords (`additionalProperties`, `$schema`, `default`, etc.)
/// - Omits top-level empty OBJECT schemas (returns `None` so `parameters` is omitted)
/// - Converts nested empty OBJECT properties to `string` to avoid HTTP 400 from Gemini
pub fn sanitize_gemini_schema(
    value: &serde_json::Value,
    is_root: bool,
) -> Option<serde_json::Value> {
    let obj = value.as_object()?;
    let mut out = serde_json::Map::new();

    // Handle `type` (including JSON Schema nullable array forms like ["string", "null"])
    let mut schema_type: Option<String> = None;
    if let Some(t) = obj.get("type") {
        match t {
            serde_json::Value::String(s) => {
                schema_type = Some(s.to_ascii_lowercase());
                out.insert("type".into(), serde_json::Value::String(s.to_ascii_lowercase()));
            }
            serde_json::Value::Array(arr) => {
                let mut has_null = false;
                for item in arr {
                    if let Some(s) = item.as_str() {
                        if s.eq_ignore_ascii_case("null") {
                            has_null = true;
                        } else if schema_type.is_none() {
                            schema_type = Some(s.to_ascii_lowercase());
                        }
                    }
                }
                if let Some(st) = &schema_type {
                    out.insert("type".into(), serde_json::Value::String(st.clone()));
                }
                if has_null {
                    out.insert("nullable".into(), serde_json::Value::Bool(true));
                }
            }
            _ => {}
        }
    }

    // Copy safe primitive Gemini Schema fields
    for key in [
        "format",
        "title",
        "description",
        "nullable",
        "enum",
        "maxItems",
        "minItems",
        "propertyOrdering",
        "minimum",
        "maximum",
    ] {
        if let Some(v) = obj.get(key) {
            if !v.is_null() && !out.contains_key(key) {
                out.insert(key.into(), v.clone());
            }
        }
    }

    // Sanitize `properties`
    if let Some(props) = obj.get("properties").and_then(|v| v.as_object()) {
        let mut clean_props = serde_json::Map::new();
        for (k, v) in props {
            if let Some(sv) = sanitize_gemini_schema(v, false) {
                clean_props.insert(k.clone(), sv);
            }
        }
        if !clean_props.is_empty() {
            if let Some(req) = obj.get("required").and_then(|v| v.as_array()) {
                let filtered: Vec<serde_json::Value> = req
                    .iter()
                    .filter(|r| r.as_str().is_some_and(|name| clean_props.contains_key(name)))
                    .cloned()
                    .collect();
                if !filtered.is_empty() {
                    out.insert("required".into(), serde_json::Value::Array(filtered));
                }
            }
            out.insert("properties".into(), serde_json::Value::Object(clean_props));
        }
    }

    // Sanitize `items` for arrays
    if let Some(items) = obj.get("items") {
        let clean_items = sanitize_gemini_schema(items, false)
            .unwrap_or_else(|| serde_json::json!({ "type": "string" }));
        out.insert("items".into(), clean_items);
    } else if schema_type.as_deref() == Some("array") {
        out.insert("items".into(), serde_json::json!({ "type": "string" }));
    }

    // Sanitize `anyOf`
    if let Some(any_of) = obj.get("anyOf").and_then(|v| v.as_array()) {
        let branches: Vec<serde_json::Value> = any_of
            .iter()
            .filter_map(|b| sanitize_gemini_schema(b, false))
            .collect();
        if !branches.is_empty() {
            out.insert("anyOf".into(), serde_json::Value::Array(branches));
        }
    }

    // Gemini rejects OBJECT schemas without non-empty `properties`
    let is_object = schema_type.as_deref() == Some("object")
        || (schema_type.is_none() && obj.contains_key("properties"));
    if is_object {
        let has_props = out
            .get("properties")
            .and_then(|v| v.as_object())
            .is_some_and(|m| !m.is_empty());
        if !has_props {
            if is_root {
                return None;
            }
            let desc = out
                .get("description")
                .and_then(|v| v.as_str())
                .unwrap_or("JSON object")
                .to_string();
            return Some(serde_json::json!({
                "type": "string",
                "description": desc
            }));
        }
        out.entry("type".to_string())
            .or_insert_with(|| serde_json::Value::String("object".into()));
    }

    if out.is_empty() {
        None
    } else {
        Some(serde_json::Value::Object(out))
    }
}

fn coalesce_messages_for_gemini(messages: &[LlmMessage]) -> Vec<serde_json::Value> {
    let mut out: Vec<serde_json::Value> = Vec::new();
    for m in messages {
        let text = m.content.trim();
        if text.is_empty() {
            continue;
        }
        let role = if m.role == "assistant" { "model" } else { "user" };
        if out.is_empty() && role == "model" {
            continue;
        }
        if let Some(last) = out.last_mut() {
            if last.get("role").and_then(|v| v.as_str()) == Some(role) {
                if let Some(parts) = last.get_mut("parts").and_then(|v| v.as_array_mut()) {
                    parts.push(serde_json::json!({ "text": text }));
                    continue;
                }
            }
        }
        out.push(serde_json::json!({
            "role": role,
            "parts": [{ "text": text }]
        }));
    }
    if out.is_empty() {
        out.push(serde_json::json!({
            "role": "user",
            "parts": [{ "text": "Halo" }]
        }));
    }
    out
}

fn coalesce_messages_for_anthropic(messages: &[LlmMessage]) -> Vec<serde_json::Value> {
    let mut out: Vec<(String, String)> = Vec::new();
    for m in messages {
        let text = m.content.trim();
        if text.is_empty() {
            continue;
        }
        let role = if m.role == "assistant" { "assistant" } else { "user" };
        if out.is_empty() && role == "assistant" {
            continue;
        }
        if let Some(last) = out.last_mut() {
            if last.0 == role {
                last.1.push_str("\n\n");
                last.1.push_str(text);
                continue;
            }
        }
        out.push((role.to_string(), text.to_string()));
    }
    if out.is_empty() {
        out.push(("user".to_string(), "Halo".to_string()));
    }
    out.into_iter()
        .map(|(role, content)| serde_json::json!({ "role": role, "content": content }))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn gemini_schema_strips_additional_properties_and_empty_root_objects() {
        let empty = serde_json::json!({
            "type": "object",
            "properties": {},
            "additionalProperties": true
        });
        assert!(sanitize_gemini_schema(&empty, true).is_none());

        let typed = serde_json::json!({
            "type": "object",
            "additionalProperties": true,
            "properties": {
                "text": { "type": "string", "description": "Isi teks", "default": "Halo" },
                "from_frame": { "type": "integer" },
                "extra": { "type": "object", "properties": {}, "additionalProperties": true, "description": "Opsi" }
            },
            "required": ["text", "nonexistent"]
        });
        let clean = sanitize_gemini_schema(&typed, true).expect("should keep non-empty object");
        assert!(clean.get("additionalProperties").is_none());
        assert!(clean.pointer("/properties/text/default").is_none());
        assert_eq!(clean.pointer("/properties/extra/type").and_then(|v| v.as_str()), Some("string"));
        assert_eq!(
            clean.get("required").and_then(|v| v.as_array()).map(|a| a.len()),
            Some(1)
        );
    }

    #[test]
    fn coalesces_consecutive_user_messages_for_gemini_and_anthropic() {
        let msgs = vec![
            LlmMessage { role: "assistant".into(), content: "stale".into() },
            LlmMessage { role: "user".into(), content: "test".into() },
            LlmMessage { role: "user".into(), content: "halo".into() },
            LlmMessage { role: "assistant".into(), content: "hai".into() },
            LlmMessage { role: "user".into(), content: "buat video".into() },
        ];
        let g = coalesce_messages_for_gemini(&msgs);
        assert_eq!(g.len(), 3);
        assert_eq!(g[0]["role"], "user");
        assert_eq!(g[0]["parts"].as_array().unwrap().len(), 2);
        assert_eq!(g[1]["role"], "model");
        assert_eq!(g[2]["role"], "user");

        let a = coalesce_messages_for_anthropic(&msgs);
        assert_eq!(a.len(), 3);
        assert_eq!(a[0]["role"], "user");
        assert_eq!(a[0]["content"], "test\n\nhalo");
        assert_eq!(a[1]["role"], "assistant");
        assert_eq!(a[2]["role"], "user");
    }
}
