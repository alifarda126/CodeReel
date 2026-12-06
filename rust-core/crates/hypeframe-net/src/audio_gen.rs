//! Native Audio Studio Generation Client:
//! 1. **Google AI Studio TTS (VO)** — `gemini-3.8-flash-tts` / `gemini-3.8-flash-lite-tts` / `gemini-3.1-flash-tts-preview` / `gemini-2.5-flash-preview-tts`
//!    via Gemini Interactions REST API (`POST /v1beta/interactions`), with multi-key rotation & expressive `speech_metadata.style`!
//! 2. **Google Flow / Lyria Music (BGM & Soundtrack)** — `lyria-3-clip-preview` / `lyria-3.5` / `lyria-3-pro-preview`
//!    via Gemini Interactions REST API (`POST /v1beta/interactions`, `Api-Revision: 2026-05-20`), returning high-fidelity audio + structure/lyrics!
//! 3. **ElevenLabs Voiceover & Sound Effects** — `eleven_multilingual_v2` & `/sound-generation`.

use crate::map_reqwest_error;
use crate::router::ProviderRouter;
use base64::{engine::general_purpose::STANDARD as B64, Engine};
use hypeframe_config::{AppError, AppResult, SecretKey, SecretStore};
use serde::{Deserialize, Serialize};
use std::path::Path;
use std::sync::Arc;
use uuid::Uuid;

const GEMINI_INTERACTIONS_URL: &str = "https://generativelanguage.googleapis.com/v1beta/interactions";
const GEMINI_API_REVISION: &str = "2026-05-20";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GeneratedAudioOutcome {
    pub provider: String,
    pub model: String,
    pub kind: String, // "voiceover" | "music" | "sfx"
    pub file_path: String,
    pub mime_type: String,
    pub size_bytes: usize,
    pub voice_or_style: String,
    pub notes: Option<String>,
}

pub struct AudioStudioClient {
    http: reqwest::Client,
    secrets: Arc<dyn SecretStore>,
    router: Arc<ProviderRouter>,
}

impl AudioStudioClient {
    pub fn new(
        http: reqwest::Client,
        secrets: Arc<dyn SecretStore>,
        router: Arc<ProviderRouter>,
    ) -> Self {
        Self {
            http,
            secrets,
            router,
        }
    }

    /// Generates Voiceover via **Google AI Studio (Gemini TTS)** with automatic model & multi-key fallback.
    pub async fn generate_vo_google_ai_studio(
        &self,
        text: &str,
        voice: &str,
        style: &str,
        preferred_model: &str,
        output_dir: &str,
    ) -> AppResult<GeneratedAudioOutcome> {
        let clean_text = text.trim();
        if clean_text.is_empty() {
            return Err(AppError::InvalidInput("Teks naskah VO tidak boleh kosong.".into()));
        }
        let keys = self.router.collect_google_ai_keys()?;
        if keys.is_empty() {
            return Err(AppError::Unauthorized(
                "API Key Google AI Studio (Gemini) belum diatur. Tambahkan di Profil > Asisten AI atau Media AI.".into(),
            ));
        }

        let voice_name = if voice.trim().is_empty() { "Kore" } else { voice.trim() };
        let style_note = if style.trim().is_empty() {
            "natural, clear, expressive narrator"
        } else {
            style.trim()
        };

        let mut models = Vec::new();
        if !preferred_model.trim().is_empty() {
            models.push(preferred_model.trim().to_string());
        }
        for fallback in [
            "gemini-3.8-flash-tts",
            "gemini-3.8-flash-lite-tts",
            "gemini-3.1-flash-tts-preview",
            "gemini-2.5-flash-preview-tts",
        ] {
            if !models.iter().any(|m| m == fallback) {
                models.push(fallback.to_string());
            }
        }

        let mut last_err = String::from("Gagal memanggil Google AI Studio TTS.");

        for model in &models {
            for key in &keys {
                let payload = serde_json::json!({
                    "model": model,
                    "input": [{
                        "type": "user_input",
                        "content": [{
                            "type": "text",
                            "text": clean_text,
                            "annotations": [{
                                "type": "speech_metadata",
                                "style": style_note
                            }]
                        }]
                    }],
                    "response_format": {
                        "type": "audio",
                        "mime_type": "audio/wav"
                    },
                    "generation_config": {
                        "speech_config": [
                            { "voice": voice_name }
                        ]
                    }
                });

                let resp = self
                    .http
                    .post(GEMINI_INTERACTIONS_URL)
                    .header("x-goog-api-key", key)
                    .header("Api-Revision", GEMINI_API_REVISION)
                    .json(&payload)
                    .send()
                    .await
                    .map_err(map_reqwest_error)?;

                let status = resp.status();
                let body: serde_json::Value = resp.json().await.unwrap_or_default();
                if status.is_success() {
                    if let Some((b64_data, mime, notes)) = extract_interaction_audio(&body) {
                        let bytes = B64
                            .decode(b64_data.as_bytes())
                            .map_err(|e| AppError::InvalidResponse(format!("Base64 audio tidak valid: {e}")))?;
                        let ext = if mime.contains("mpeg") || mime.contains("mp3") { "mp3" } else { "wav" };
                        let path = write_audio_file(output_dir, "vo_gemini", ext, &bytes)?;
                        return Ok(GeneratedAudioOutcome {
                            provider: "google_ai_studio".into(),
                            model: model.clone(),
                            kind: "voiceover".into(),
                            file_path: path,
                            mime_type: mime,
                            size_bytes: bytes.len(),
                            voice_or_style: format!("{voice_name} ({style_note})"),
                            notes,
                        });
                    }
                    last_err = format!("Respons {model} tidak mengandung blok audio.");
                } else {
                    let msg = body
                        .pointer("/error/message")
                        .and_then(|v| v.as_str())
                        .unwrap_or("HTTP error");
                    last_err = format!("{model} HTTP {}: {msg}", status.as_u16());
                    // Rotate to next key on 429/401/403; try next model on 404/400
                    if status.as_u16() == 404 || status.as_u16() == 400 {
                        break;
                    }
                }
            }
        }

        Err(AppError::ServerError {
            status: 502,
            message: last_err,
        })
    }

    /// Generates BGM / Soundtrack via **Google Flow / Lyria Music** (`lyria-3-clip-preview`, `lyria-3.5`, `lyria-3-pro-preview`).
    pub async fn generate_music_google_flow(
        &self,
        prompt: &str,
        preferred_model: &str,
        output_dir: &str,
    ) -> AppResult<GeneratedAudioOutcome> {
        let clean_prompt = prompt.trim();
        if clean_prompt.is_empty() {
            return Err(AppError::InvalidInput("Deskripsi musik / BGM tidak boleh kosong.".into()));
        }
        let keys = self.router.collect_google_ai_keys()?;
        if keys.is_empty() {
            return Err(AppError::Unauthorized(
                "API Key Google AI Studio / Google Flow Music belum diatur. Tambahkan di Profil > Media AI atau Asisten AI.".into(),
            ));
        }

        let mut models = Vec::new();
        if !preferred_model.trim().is_empty() {
            models.push(preferred_model.trim().to_string());
        }
        for fallback in ["lyria-3-clip-preview", "lyria-3.5", "lyria-3-pro-preview"] {
            if !models.iter().any(|m| m == fallback) {
                models.push(fallback.to_string());
            }
        }

        let mut last_err = String::from("Gagal membuat musik melalui Google Flow / Lyria.");

        for model in &models {
            for key in &keys {
                let payload = serde_json::json!({
                    "model": model,
                    "input": clean_prompt
                });

                let resp = self
                    .http
                    .post(GEMINI_INTERACTIONS_URL)
                    .header("x-goog-api-key", key)
                    .header("Api-Revision", GEMINI_API_REVISION)
                    .json(&payload)
                    .send()
                    .await
                    .map_err(map_reqwest_error)?;

                let status = resp.status();
                let body: serde_json::Value = resp.json().await.unwrap_or_default();
                if status.is_success() {
                    if let Some((b64_data, mime, notes)) = extract_interaction_audio(&body) {
                        let bytes = B64
                            .decode(b64_data.as_bytes())
                            .map_err(|e| AppError::InvalidResponse(format!("Base64 musik tidak valid: {e}")))?;
                        let ext = if mime.contains("wav") { "wav" } else { "mp3" };
                        let path = write_audio_file(output_dir, "bgm_lyria", ext, &bytes)?;
                        return Ok(GeneratedAudioOutcome {
                            provider: "google_flow_music".into(),
                            model: model.clone(),
                            kind: "music".into(),
                            file_path: path,
                            mime_type: mime,
                            size_bytes: bytes.len(),
                            voice_or_style: clean_prompt.chars().take(48).collect(),
                            notes,
                        });
                    }
                    last_err = format!("Respons {model} tidak mengandung blok audio musik.");
                } else {
                    let msg = body
                        .pointer("/error/message")
                        .and_then(|v| v.as_str())
                        .unwrap_or("HTTP error");
                    last_err = format!("{model} HTTP {}: {msg}", status.as_u16());
                    if status.as_u16() == 404 || status.as_u16() == 400 {
                        break;
                    }
                }
            }
        }

        Err(AppError::ServerError {
            status: 502,
            message: last_err,
        })
    }

    /// Generates Voiceover via **ElevenLabs** (`eleven_multilingual_v2`).
    pub async fn generate_vo_elevenlabs(
        &self,
        text: &str,
        voice_id: &str,
        model_id: &str,
        output_dir: &str,
    ) -> AppResult<GeneratedAudioOutcome> {
        let clean_text = text.trim();
        if clean_text.is_empty() {
            return Err(AppError::InvalidInput("Teks naskah VO tidak boleh kosong.".into()));
        }
        let api_key = self
            .secrets
            .get(&SecretKey::MediaApiKey("elevenlabs".into()))?
            .ok_or_else(|| {
                AppError::Unauthorized("Kunci API ElevenLabs belum diatur di Profil > Media AI.".into())
            })?;

        let vid = if voice_id.trim().is_empty() {
            "TX3LPaxmHKxFdv7VOQHJ" // Liam default
        } else {
            voice_id.trim()
        };
        let mid = if model_id.trim().is_empty() {
            "eleven_multilingual_v2"
        } else {
            model_id.trim()
        };

        let url = format!("https://api.elevenlabs.io/v1/text-to-speech/{vid}");
        let resp = self
            .http
            .post(&url)
            .header("xi-api-key", api_key)
            .header("accept", "audio/mpeg")
            .json(&serde_json::json!({
                "text": clean_text,
                "model_id": mid,
                "voice_settings": {
                    "stability": 0.42,
                    "similarity_boost": 0.78,
                    "style": 0.35
                }
            }))
            .send()
            .await
            .map_err(map_reqwest_error)?;

        if !resp.status().is_success() {
            let status = resp.status().as_u16();
            let err_txt = resp.text().await.unwrap_or_default();
            return Err(AppError::ServerError {
                status,
                message: format!("ElevenLabs TTS HTTP {status}: {err_txt}"),
            });
        }

        let bytes = resp.bytes().await.map_err(map_reqwest_error)?;
        let path = write_audio_file(output_dir, "vo_elevenlabs", "mp3", &bytes)?;
        Ok(GeneratedAudioOutcome {
            provider: "elevenlabs".into(),
            model: mid.into(),
            kind: "voiceover".into(),
            file_path: path,
            mime_type: "audio/mpeg".into(),
            size_bytes: bytes.len(),
            voice_or_style: vid.into(),
            notes: None,
        })
    }

    /// Generates Sound Effects (SFX) via **ElevenLabs** (`/v1/sound-generation`).
    pub async fn generate_sfx_elevenlabs(
        &self,
        prompt: &str,
        duration_sec: f64,
        output_dir: &str,
    ) -> AppResult<GeneratedAudioOutcome> {
        let api_key = self
            .secrets
            .get(&SecretKey::MediaApiKey("elevenlabs".into()))?
            .ok_or_else(|| {
                AppError::Unauthorized("Kunci API ElevenLabs belum diatur di Profil > Media AI.".into())
            })?;

        let resp = self
            .http
            .post("https://api.elevenlabs.io/v1/sound-generation")
            .header("xi-api-key", api_key)
            .json(&serde_json::json!({
                "text": prompt.trim(),
                "duration_seconds": duration_sec.clamp(0.5, 22.0)
            }))
            .send()
            .await
            .map_err(map_reqwest_error)?;

        if !resp.status().is_success() {
            let status = resp.status().as_u16();
            return Err(AppError::ServerError {
                status,
                message: format!("ElevenLabs SFX HTTP {status}"),
            });
        }
        let bytes = resp.bytes().await.map_err(map_reqwest_error)?;
        let path = write_audio_file(output_dir, "sfx_elevenlabs", "mp3", &bytes)?;
        Ok(GeneratedAudioOutcome {
            provider: "elevenlabs".into(),
            model: "elevenlabs-sfx".into(),
            kind: "sfx".into(),
            file_path: path,
            mime_type: "audio/mpeg".into(),
            size_bytes: bytes.len(),
            voice_or_style: prompt.trim().chars().take(40).collect(),
            notes: None,
        })
    }
}

/// Extracts base64 audio bytes, mime_type, and optional lyrics/text notes from Gemini Interactions REST JSON.
/// Handles raw `steps[].content[]` (REST standard), `outputs[]`, and `output_audio` shapes cleanly.
pub fn extract_interaction_audio(body: &serde_json::Value) -> Option<(String, String, Option<String>)> {
    let mut notes = Vec::new();
    let mut found_audio: Option<(String, String)> = None;

    if let Some(steps) = body.get("steps").and_then(|v| v.as_array()) {
        for step in steps {
            if let Some(contents) = step.get("content").and_then(|v| v.as_array()) {
                for item in contents {
                    let t = item.get("type").and_then(|v| v.as_str()).unwrap_or("");
                    if t == "audio" {
                        if let Some(data) = item.get("data").and_then(|v| v.as_str()) {
                            let mime = item
                                .get("mime_type")
                                .and_then(|v| v.as_str())
                                .unwrap_or("audio/mpeg")
                                .to_string();
                            found_audio = Some((data.to_string(), mime));
                        }
                    } else if t == "text" {
                        if let Some(txt) = item.get("text").and_then(|v| v.as_str()) {
                            if !txt.trim().is_empty() {
                                notes.push(txt.trim().to_string());
                            }
                        }
                    }
                }
            }
        }
    }

    if found_audio.is_none() {
        if let Some(outputs) = body.get("outputs").and_then(|v| v.as_array()) {
            for item in outputs {
                if item.get("type").and_then(|v| v.as_str()) == Some("audio") {
                    if let Some(data) = item.get("data").and_then(|v| v.as_str()) {
                        let mime = item
                            .get("mime_type")
                            .and_then(|v| v.as_str())
                            .unwrap_or("audio/wav")
                            .to_string();
                        found_audio = Some((data.to_string(), mime));
                    }
                }
            }
        }
    }

    if found_audio.is_none() {
        if let Some(data) = body.pointer("/output_audio/data").and_then(|v| v.as_str()) {
            let mime = body
                .pointer("/output_audio/mime_type")
                .and_then(|v| v.as_str())
                .unwrap_or("audio/wav")
                .to_string();
            found_audio = Some((data.to_string(), mime));
        }
    }

    let (data, mime) = found_audio?;
    let note_opt = if notes.is_empty() {
        None
    } else {
        Some(notes.join("\n"))
    };
    Some((data, mime, note_opt))
}

fn write_audio_file(output_dir: &str, prefix: &str, ext: &str, bytes: &[u8]) -> AppResult<String> {
    let dir = Path::new(output_dir).join("audio");
    std::fs::create_dir_all(&dir)
        .map_err(|e| AppError::Io(format!("Gagal membuat folder audio: {e}")))?;
    let file = dir.join(format!("{prefix}_{}.{ext}", &Uuid::new_v4().to_string()[..8]));
    std::fs::write(&file, bytes)
        .map_err(|e| AppError::Io(format!("Gagal menulis berkas audio: {e}")))?;
    Ok(file.to_string_lossy().to_string())
}
