//! Web Reach (`jangkau.js`: Jina Reader, GitHub, Hacker News, Wikipedia, V2EX, YouTube oEmbed)
//! + Cloud STT (`stt.js`: Groq Whisper, OpenAI Whisper, ElevenLabs Scribe) + AI Media generation.

use hypeframe_config::{AppError, AppResult, SecretKey, SecretStore};
use hypeframe_core::{SttEngine, TranscriptSegment};
use serde::{Deserialize, Serialize};
use std::sync::Arc;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct WebSourceResult {
    pub source: String,
    pub title: String,
    pub url: String,
    pub snippet: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct YouTubeMetadata {
    pub video_id: String,
    pub title: String,
    pub author: String,
    pub thumbnail_url: String,
}

pub struct WebReachClient {
    http: reqwest::Client,
    secrets: Arc<dyn SecretStore>,
}

impl WebReachClient {
    pub fn new(http: reqwest::Client, secrets: Arc<dyn SecretStore>) -> Self {
        Self { http, secrets }
    }

    /// Reads any public web URL via Jina Reader (`https://r.jina.ai/<url>`).
    pub async fn read_link(&self, url: &str) -> AppResult<String> {
        let trimmed = url.trim();
        if !trimmed.starts_with("http://") && !trimmed.starts_with("https://") {
            return Err(AppError::InvalidInput("Tautan harus diawali http:// atau https://".into()));
        }
        let jina_url = format!("https://r.jina.ai/{trimmed}");
        let resp = self
            .http
            .get(&jina_url)
            .header("Accept", "text/plain")
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        if !resp.status().is_success() {
            return Err(AppError::ServerError {
                status: resp.status().as_u16(),
                message: "Gagal membaca halaman lewat Jina Reader.".into(),
            });
        }
        let text = resp
            .text()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        Ok(text.chars().take(12_000).collect())
    }

    /// Fetches YouTube video title/author/thumbnail via public oEmbed API.
    pub async fn youtube_oembed(&self, video_url: &str) -> AppResult<YouTubeMetadata> {
        let video_id = hypeframe_core::extract_youtube_id(video_url)
            .ok_or_else(|| AppError::InvalidInput("Link YouTube tidak valid.".into()))?;
        let canonical = format!("https://www.youtube.com/watch?v={video_id}");
        let resp = self
            .http
            .get("https://www.youtube.com/oembed")
            .query(&[("format", "json"), ("url", canonical.as_str())])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        if !resp.status().is_success() {
            return Ok(YouTubeMetadata {
                video_id: video_id.clone(),
                title: format!("Video YouTube {video_id}"),
                author: "YouTube".into(),
                thumbnail_url: format!("https://i.ytimg.com/vi/{video_id}/hqdefault.jpg"),
            });
        }
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        Ok(YouTubeMetadata {
            video_id: video_id.clone(),
            title: val
                .get("title")
                .and_then(|v| v.as_str())
                .unwrap_or("Video YouTube")
                .to_string(),
            author: val
                .get("author_name")
                .and_then(|v| v.as_str())
                .unwrap_or("YouTube")
                .to_string(),
            thumbnail_url: val
                .get("thumbnail_url")
                .and_then(|v| v.as_str())
                .map(|s| s.to_string())
                .unwrap_or_else(|| format!("https://i.ytimg.com/vi/{video_id}/hqdefault.jpg")),
        })
    }

    /// Searches public web sources (`github`, `hn`, `wikipedia`, `v2ex`).
    pub async fn search_sources(&self, source: &str, query: &str, limit: usize) -> AppResult<Vec<WebSourceResult>> {
        let q = query.trim();
        let lim = limit.clamp(1, 15);
        match source.to_lowercase().as_str() {
            "github" => {
                let resp = self
                    .http
                    .get("https://api.github.com/search/repositories")
                    .header("user-agent", "CodeReel/1.0")
                    .query(&[("q", q), ("per_page", &lim.to_string())])
                    .send()
                    .await
                    .map_err(crate::map_reqwest_error)?;
                let val: serde_json::Value = resp.json().await.map_err(|e| AppError::InvalidResponse(e.to_string()))?;
                Ok(val
                    .get("items")
                    .and_then(|v| v.as_array())
                    .map(|arr| {
                        arr.iter()
                            .take(lim)
                            .map(|it| WebSourceResult {
                                source: "github".into(),
                                title: it.get("full_name").and_then(|v| v.as_str()).unwrap_or("").into(),
                                url: it.get("html_url").and_then(|v| v.as_str()).unwrap_or("").into(),
                                snippet: it.get("description").and_then(|v| v.as_str()).unwrap_or("").into(),
                            })
                            .collect()
                    })
                    .unwrap_or_default())
            }
            "hn" | "hackernews" => {
                let resp = self
                    .http
                    .get("https://hn.algolia.com/api/v1/search")
                    .query(&[("tags", "story"), ("query", q), ("hitsPerPage", &lim.to_string())])
                    .send()
                    .await
                    .map_err(crate::map_reqwest_error)?;
                let val: serde_json::Value = resp.json().await.map_err(|e| AppError::InvalidResponse(e.to_string()))?;
                Ok(val
                    .get("hits")
                    .and_then(|v| v.as_array())
                    .map(|arr| {
                        arr.iter()
                            .take(lim)
                            .map(|it| {
                                let oid = it.get("objectID").and_then(|v| v.as_str()).unwrap_or("");
                                WebSourceResult {
                                    source: "hn".into(),
                                    title: it.get("title").and_then(|v| v.as_str()).unwrap_or("").into(),
                                    url: it
                                        .get("url")
                                        .and_then(|v| v.as_str())
                                        .map(|s| s.to_string())
                                        .unwrap_or_else(|| format!("https://news.ycombinator.com/item?id={oid}")),
                                    snippet: format!(
                                        "{} pts • {} comments",
                                        it.get("points").and_then(|v| v.as_i64()).unwrap_or(0),
                                        it.get("num_comments").and_then(|v| v.as_i64()).unwrap_or(0)
                                    ),
                                }
                            })
                            .collect()
                    })
                    .unwrap_or_default())
            }
            "v2ex" => {
                let resp = self
                    .http
                    .get("https://www.v2ex.com/api/topics/hot.json")
                    .send()
                    .await
                    .map_err(crate::map_reqwest_error)?;
                let val: serde_json::Value = resp.json().await.map_err(|e| AppError::InvalidResponse(e.to_string()))?;
                Ok(val
                    .as_array()
                    .map(|arr| {
                        arr.iter()
                            .take(lim)
                            .map(|it| WebSourceResult {
                                source: "v2ex".into(),
                                title: it.get("title").and_then(|v| v.as_str()).unwrap_or("").into(),
                                url: it.get("url").and_then(|v| v.as_str()).unwrap_or("").into(),
                                snippet: it
                                    .get("content")
                                    .and_then(|v| v.as_str())
                                    .unwrap_or("")
                                    .chars()
                                    .take(140)
                                    .collect(),
                            })
                            .collect()
                    })
                    .unwrap_or_default())
            }
            _ => {
                // Wikipedia API (Indonesian default)
                let resp = self
                    .http
                    .get("https://id.wikipedia.org/w/api.php")
                    .header("user-agent", "CodeReel/1.0")
                    .query(&[
                        ("action", "query"),
                        ("list", "search"),
                        ("srsearch", q),
                        ("srlimit", &lim.to_string()),
                        ("format", "json"),
                    ])
                    .send()
                    .await
                    .map_err(crate::map_reqwest_error)?;
                let val: serde_json::Value = resp.json().await.map_err(|e| AppError::InvalidResponse(e.to_string()))?;
                Ok(val
                    .pointer("/query/search")
                    .and_then(|v| v.as_array())
                    .map(|arr| {
                        arr.iter()
                            .take(lim)
                            .map(|it| {
                                let t = it.get("title").and_then(|v| v.as_str()).unwrap_or("");
                                WebSourceResult {
                                    source: "wikipedia".into(),
                                    title: t.into(),
                                    url: format!("https://id.wikipedia.org/wiki/{}", t.replace(' ', "_")),
                                    snippet: it.get("snippet").and_then(|v| v.as_str()).unwrap_or("").into(),
                                }
                            })
                            .collect()
                    })
                    .unwrap_or_default())
            }
        }
    }

    /// Transcribes an audio file using user-configured Cloud STT (Groq Whisper, OpenAI Whisper, or ElevenLabs Scribe).
    pub async fn transcribe_audio_file(
        &self,
        engine: SttEngine,
        audio_path: &str,
        language: &str,
    ) -> AppResult<Vec<TranscriptSegment>> {
        let bytes = std::fs::read(audio_path)
            .map_err(|e| AppError::Io(format!("Berkas audio '{audio_path}' tidak bisa dibaca: {e}")))?;

        match engine {
            SttEngine::WhisperLocal => Err(AppError::InvalidInput(
                "Whisper lokal dijalankan melalui engine perangkat; pilih Groq/OpenAI/ElevenLabs untuk transkrip cloud."
                    .into(),
            )),
            SttEngine::GroqWhisper | SttEngine::OpenAiWhisper => {
                let (key_id, endpoint, model) = match engine {
                    SttEngine::GroqWhisper => (
                        "groq",
                        "https://api.groq.com/openai/v1/audio/transcriptions",
                        "whisper-large-v3-turbo",
                    ),
                    _ => (
                        "openai",
                        "https://api.openai.com/v1/audio/transcriptions",
                        "whisper-1",
                    ),
                };
                let api_key = self
                    .secrets
                    .get(&SecretKey::SttApiKey(key_id.into()))?
                    .or(self.secrets.get(&SecretKey::LlmApiKey(key_id.into()))?)
                    .or(self.secrets.get(&SecretKey::MediaApiKey(key_id.into()))?)
                    .ok_or_else(|| {
                        AppError::Unauthorized(format!("Kunci API {key_id} belum diatur di Setelan."))
                    })?;

                let part = reqwest::multipart::Part::bytes(bytes)
                    .file_name("suara.wav")
                    .mime_str("audio/wav")
                    .map_err(|e| AppError::Internal(e.to_string()))?;
                let form = reqwest::multipart::Form::new()
                    .part("file", part)
                    .text("model", model.to_string())
                    .text("language", language.to_string())
                    .text("response_format", "verbose_json");

                let resp = self
                    .http
                    .post(endpoint)
                    .bearer_auth(api_key)
                    .multipart(form)
                    .send()
                    .await
                    .map_err(crate::map_reqwest_error)?;
                let status = resp.status();
                let val: serde_json::Value = resp.json().await.map_err(|e| AppError::InvalidResponse(e.to_string()))?;
                if !status.is_success() {
                    return Err(AppError::ServerError {
                        status: status.as_u16(),
                        message: val.to_string(),
                    });
                }
                let mut out = Vec::new();
                if let Some(segs) = val.get("segments").and_then(|v| v.as_array()) {
                    for (idx, s) in segs.iter().enumerate() {
                        out.push(TranscriptSegment {
                            index: idx,
                            start_sec: s.get("start").and_then(|v| v.as_f64()).unwrap_or(0.0),
                            end_sec: s.get("end").and_then(|v| v.as_f64()).unwrap_or(1.0),
                            text: s.get("text").and_then(|v| v.as_str()).unwrap_or("").trim().to_string(),
                            words: vec![],
                        });
                    }
                } else if let Some(text) = val.get("text").and_then(|v| v.as_str()) {
                    out.push(TranscriptSegment {
                        index: 0,
                        start_sec: 0.0,
                        end_sec: 10.0,
                        text: text.trim().to_string(),
                        words: vec![],
                    });
                }
                Ok(out)
            }
            SttEngine::ElevenLabsScribe => {
                let api_key = self
                    .secrets
                    .get(&SecretKey::MediaApiKey("elevenlabs".into()))?
                    .ok_or_else(|| {
                        AppError::Unauthorized("Kunci API ElevenLabs belum diatur di Setelan > Media AI.".into())
                    })?;
                let part = reqwest::multipart::Part::bytes(bytes)
                    .file_name("suara.wav")
                    .mime_str("audio/wav")
                    .map_err(|e| AppError::Internal(e.to_string()))?;
                let form = reqwest::multipart::Form::new()
                    .part("file", part)
                    .text("model_id", "scribe_v1".to_string());
                let resp = self
                    .http
                    .post("https://api.elevenlabs.io/v1/speech-to-text")
                    .header("xi-api-key", api_key)
                    .multipart(form)
                    .send()
                    .await
                    .map_err(crate::map_reqwest_error)?;
                let status = resp.status();
                let val: serde_json::Value = resp.json().await.map_err(|e| AppError::InvalidResponse(e.to_string()))?;
                if !status.is_success() {
                    return Err(AppError::ServerError {
                        status: status.as_u16(),
                        message: val.to_string(),
                    });
                }
                let text = val.get("text").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
                Ok(vec![TranscriptSegment {
                    index: 0,
                    start_sec: 0.0,
                    end_sec: 15.0,
                    text,
                    words: vec![],
                }])
            }
        }
    }
}
