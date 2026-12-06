//! Stock & Archive Media search client:
//! NASA, Wikimedia Commons, Internet Archive, Openverse (keyless) + Pexels & Pixabay (user API keys).

use hypeframe_config::{AppError, AppResult, SecretKey, SecretStore};
use serde::{Deserialize, Serialize};
use std::sync::Arc;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StockMediaItem {
    pub id: String,
    pub source: String,
    pub kind: String,
    pub title: String,
    pub preview_url: String,
    pub download_url: String,
    pub credit: String,
    pub license: String,
}

pub struct StockMediaClient {
    http: reqwest::Client,
    secrets: Arc<dyn SecretStore>,
}

impl StockMediaClient {
    pub fn new(http: reqwest::Client, secrets: Arc<dyn SecretStore>) -> Self {
        Self { http, secrets }
    }

    pub async fn search(
        &self,
        source: &str,
        query: &str,
        kind: &str,
        limit: usize,
    ) -> AppResult<Vec<StockMediaItem>> {
        let q = query.trim();
        if q.is_empty() {
            return Err(AppError::InvalidInput("Kata kunci pencarian stok tidak boleh kosong.".into()));
        }
        let lim = limit.clamp(1, 20);
        match source.to_lowercase().as_str() {
            "nasa" => self.search_nasa(q, kind, lim).await,
            "wikimedia" => self.search_wikimedia(q, lim).await,
            "archive" => self.search_archive(q, kind, lim).await,
            "openverse" => self.search_openverse(q, kind, lim).await,
            "pexels" => self.search_pexels(q, kind, lim).await,
            "pixabay" => self.search_pixabay(q, kind, lim).await,
            _ => self.search_openverse(q, kind, lim).await,
        }
    }

    async fn search_nasa(&self, q: &str, kind: &str, limit: usize) -> AppResult<Vec<StockMediaItem>> {
        let media_type = if kind == "video" { "video" } else { "image" };
        let resp = self
            .http
            .get("https://images-api.nasa.gov/search")
            .query(&[("q", q), ("media_type", media_type)])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let mut out = Vec::new();
        if let Some(items) = val.pointer("/collection/items").and_then(|v| v.as_array()) {
            for item in items.iter().take(limit) {
                let data = item.pointer("/data/0");
                let id = data.and_then(|d| d.get("nasa_id")).and_then(|v| v.as_str()).unwrap_or_default();
                let title = data.and_then(|d| d.get("title")).and_then(|v| v.as_str()).unwrap_or("NASA Media");
                let preview = item.pointer("/links/0/href").and_then(|v| v.as_str()).unwrap_or("");
                if !id.is_empty() && !preview.is_empty() {
                    out.push(StockMediaItem {
                        id: format!("nasa:{id}"),
                        source: "nasa".into(),
                        kind: media_type.into(),
                        title: title.into(),
                        preview_url: preview.into(),
                        download_url: preview.into(),
                        credit: "NASA (Public Domain)".into(),
                        license: "Public Domain".into(),
                    });
                }
            }
        }
        Ok(out)
    }

    async fn search_wikimedia(&self, q: &str, limit: usize) -> AppResult<Vec<StockMediaItem>> {
        let lim_s = limit.to_string();
        let resp = self
            .http
            .get("https://commons.wikimedia.org/w/api.php")
            .header("user-agent", "CodeReel/1.0")
            .query(&[
                ("action", "query"),
                ("format", "json"),
                ("generator", "search"),
                ("gsrnamespace", "6"),
                ("gsrlimit", lim_s.as_str()),
                ("gsrsearch", q),
                ("prop", "imageinfo"),
                ("iiprop", "url|extmetadata"),
            ])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let mut out = Vec::new();
        if let Some(pages) = val.pointer("/query/pages").and_then(|v| v.as_object()) {
            for (pid, p) in pages.iter().take(limit) {
                let title = p.get("title").and_then(|v| v.as_str()).unwrap_or("Wikimedia");
                let url = p.pointer("/imageinfo/0/url").and_then(|v| v.as_str()).unwrap_or("");
                let lic = p
                    .pointer("/imageinfo/0/extmetadata/LicenseShortName/value")
                    .and_then(|v| v.as_str())
                    .unwrap_or("CC / Public Domain");
                if !url.is_empty() {
                    out.push(StockMediaItem {
                        id: format!("wiki:{pid}"),
                        source: "wikimedia".into(),
                        kind: "image".into(),
                        title: title.trim_start_matches("File:").to_string(),
                        preview_url: url.into(),
                        download_url: url.into(),
                        credit: format!("Wikimedia Commons ({lic})"),
                        license: lic.into(),
                    });
                }
            }
        }
        Ok(out)
    }

    async fn search_archive(&self, q: &str, kind: &str, limit: usize) -> AppResult<Vec<StockMediaItem>> {
        let mediatype = if kind == "audio" {
            "audio"
        } else if kind == "video" {
            "movies"
        } else {
            "image"
        };
        let query = format!("({q}) AND mediatype:{mediatype}");
        let rows_s = limit.to_string();
        let resp = self
            .http
            .get("https://archive.org/advancedsearch.php")
            .query(&[
                ("q", query.as_str()),
                ("rows", rows_s.as_str()),
                ("output", "json"),
            ])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let mut out = Vec::new();
        if let Some(docs) = val.pointer("/response/docs").and_then(|v| v.as_array()) {
            for d in docs.iter().take(limit) {
                let id = d.get("identifier").and_then(|v| v.as_str()).unwrap_or_default();
                let title = d.get("title").and_then(|v| v.as_str()).unwrap_or(id);
                if !id.is_empty() {
                    out.push(StockMediaItem {
                        id: format!("archive:{id}"),
                        source: "archive".into(),
                        kind: kind.into(),
                        title: title.into(),
                        preview_url: format!("https://archive.org/services/img/{id}"),
                        download_url: format!("https://archive.org/details/{id}"),
                        credit: "Internet Archive".into(),
                        license: "Public Domain".into(),
                    });
                }
            }
        }
        Ok(out)
    }

    async fn search_openverse(&self, q: &str, kind: &str, limit: usize) -> AppResult<Vec<StockMediaItem>> {
        let endpoint = if kind == "audio" { "audio" } else { "images" };
        let lim_s = limit.to_string();
        let resp = self
            .http
            .get(format!("https://api.openverse.org/v1/{endpoint}/"))
            .header("user-agent", "CodeReel/1.0")
            .query(&[("q", q), ("page_size", lim_s.as_str())])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let mut out = Vec::new();
        if let Some(results) = val.get("results").and_then(|v| v.as_array()) {
            for r in results.iter().take(limit) {
                let id = r.get("id").and_then(|v| v.as_str()).unwrap_or_default();
                let url = r.get("url").and_then(|v| v.as_str()).unwrap_or("");
                let thumb = r.get("thumbnail").and_then(|v| v.as_str()).unwrap_or(url);
                let title = r.get("title").and_then(|v| v.as_str()).unwrap_or("Openverse");
                let creator = r.get("creator").and_then(|v| v.as_str()).unwrap_or("Unknown");
                let lic = r.get("license").and_then(|v| v.as_str()).unwrap_or("CC0");
                if !url.is_empty() {
                    out.push(StockMediaItem {
                        id: format!("openverse:{id}"),
                        source: "openverse".into(),
                        kind: if kind == "audio" { "audio" } else { "image" }.into(),
                        title: title.into(),
                        preview_url: thumb.into(),
                        download_url: url.into(),
                        credit: format!("{creator} via Openverse ({lic})"),
                        license: lic.into(),
                    });
                }
            }
        }
        Ok(out)
    }

    async fn search_pexels(&self, q: &str, kind: &str, limit: usize) -> AppResult<Vec<StockMediaItem>> {
        let key = self
            .secrets
            .get(&SecretKey::StockApiKey("pexels".into()))?
            .ok_or_else(|| AppError::Unauthorized("Kunci API Pexels belum diisi di Setelan > Media AI.".into()))?;
        let url = if kind == "video" {
            "https://api.pexels.com/videos/search"
        } else {
            "https://api.pexels.com/v1/search"
        };
        let lim_s = limit.to_string();
        let resp = self
            .http
            .get(url)
            .header("Authorization", key)
            .query(&[("query", q), ("per_page", lim_s.as_str())])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let mut out = Vec::new();
        if kind == "video" {
            if let Some(arr) = val.get("videos").and_then(|v| v.as_array()) {
                for v in arr.iter().take(limit) {
                    let id = v.get("id").and_then(|x| x.as_i64()).unwrap_or(0);
                    let thumb = v.get("image").and_then(|x| x.as_str()).unwrap_or("");
                    let dl = v.pointer("/video_files/0/link").and_then(|x| x.as_str()).unwrap_or("");
                    let user = v.pointer("/user/name").and_then(|x| x.as_str()).unwrap_or("Pexels");
                    if !dl.is_empty() {
                        out.push(StockMediaItem {
                            id: format!("pexels:v:{id}"),
                            source: "pexels".into(),
                            kind: "video".into(),
                            title: format!("Pexels Video #{id}"),
                            preview_url: thumb.into(),
                            download_url: dl.into(),
                            credit: format!("{user} / Pexels"),
                            license: "Pexels License".into(),
                        });
                    }
                }
            }
        } else if let Some(arr) = val.get("photos").and_then(|v| v.as_array()) {
            for p in arr.iter().take(limit) {
                let id = p.get("id").and_then(|x| x.as_i64()).unwrap_or(0);
                let thumb = p.pointer("/src/medium").and_then(|x| x.as_str()).unwrap_or("");
                let dl = p.pointer("/src/large2x").and_then(|x| x.as_str()).unwrap_or(thumb);
                let photographer = p.get("photographer").and_then(|x| x.as_str()).unwrap_or("Pexels");
                if !dl.is_empty() {
                    out.push(StockMediaItem {
                        id: format!("pexels:p:{id}"),
                        source: "pexels".into(),
                        kind: "image".into(),
                        title: p.get("alt").and_then(|x| x.as_str()).unwrap_or("Pexels Photo").into(),
                        preview_url: thumb.into(),
                        download_url: dl.into(),
                        credit: format!("{photographer} / Pexels"),
                        license: "Pexels License".into(),
                    });
                }
            }
        }
        Ok(out)
    }

    async fn search_pixabay(&self, q: &str, kind: &str, limit: usize) -> AppResult<Vec<StockMediaItem>> {
        let key = self
            .secrets
            .get(&SecretKey::StockApiKey("pixabay".into()))?
            .ok_or_else(|| AppError::Unauthorized("Kunci API Pixabay belum diisi di Setelan > Media AI.".into()))?;
        let url = if kind == "video" {
            "https://pixabay.com/api/videos/"
        } else {
            "https://pixabay.com/api/"
        };
        let lim_s = limit.to_string();
        let resp = self
            .http
            .get(url)
            .query(&[("key", key.as_str()), ("q", q), ("per_page", lim_s.as_str())])
            .send()
            .await
            .map_err(crate::map_reqwest_error)?;
        let val: serde_json::Value = resp
            .json()
            .await
            .map_err(|e| AppError::InvalidResponse(e.to_string()))?;
        let mut out = Vec::new();
        if let Some(hits) = val.get("hits").and_then(|v| v.as_array()) {
            for h in hits.iter().take(limit) {
                let id = h.get("id").and_then(|x| x.as_i64()).unwrap_or(0);
                let user = h.get("user").and_then(|x| x.as_str()).unwrap_or("Pixabay");
                let tags = h.get("tags").and_then(|x| x.as_str()).unwrap_or("Pixabay");
                let (thumb, dl) = if kind == "video" {
                    (
                        h.pointer("/videos/medium/thumbnail").and_then(|x| x.as_str()).unwrap_or(""),
                        h.pointer("/videos/medium/url").and_then(|x| x.as_str()).unwrap_or(""),
                    )
                } else {
                    (
                        h.get("webformatURL").and_then(|x| x.as_str()).unwrap_or(""),
                        h.get("largeImageURL").and_then(|x| x.as_str()).unwrap_or(""),
                    )
                };
                if !dl.is_empty() {
                    out.push(StockMediaItem {
                        id: format!("pixabay:{id}"),
                        source: "pixabay".into(),
                        kind: kind.into(),
                        title: tags.into(),
                        preview_url: thumb.into(),
                        download_url: dl.into(),
                        credit: format!("{user} / Pixabay"),
                        license: "Pixabay License".into(),
                    });
                }
            }
        }
        Ok(out)
    }
}
