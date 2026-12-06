//! Core domain models for HypeFrame Rust.

use chrono::Utc;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use uuid::Uuid;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum AppTheme {
    Light,
    Nila,
    Arang,
    Hitam,
}

impl Default for AppTheme {
    fn default() -> Self {
        Self::Nila
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum EditorOrientation {
    Portrait,
    Landscape,
}

impl Default for EditorOrientation {
    fn default() -> Self {
        Self::Portrait
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SttEngine {
    WhisperLocal,
    GroqWhisper,
    OpenAiWhisper,
    ElevenLabsScribe,
}

impl Default for SttEngine {
    fn default() -> Self {
        Self::GroqWhisper
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AppSettings {
    pub theme: AppTheme,
    pub glass_enabled: bool,
    pub editor_orientation: EditorOrientation,
    pub onboarding_done: bool,
    pub editor_tour_done: bool,
    pub active_llm_provider: String,
    pub active_llm_model: String,
    pub custom_llm_base_url: String,
    pub active_media_provider: String,
    pub stt_engine: SttEngine,
    pub monthly_budget_usd: f64,
    pub keep_alive_claude: bool,
    pub remote_mcp_enabled: bool,
    pub device_id: String,
}

impl Default for AppSettings {
    fn default() -> Self {
        Self {
            theme: AppTheme::Nila,
            glass_enabled: true,
            editor_orientation: EditorOrientation::Portrait,
            onboarding_done: false,
            editor_tour_done: false,
            active_llm_provider: "gemini".to_string(),
            active_llm_model: "gemini-2.5-flash".to_string(),
            custom_llm_base_url: "https://contoh.com/v1".to_string(),
            active_media_provider: "gemini".to_string(),
            stt_engine: SttEngine::GroqWhisper,
            monthly_budget_usd: 10.0,
            keep_alive_claude: false,
            remote_mcp_enabled: false,
            device_id: Uuid::new_v4().to_string(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AccountProfile {
    pub email: String,
    pub name: String,
    pub avatar_url: Option<String>,
    pub is_mock_session: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum AspectRatio {
    #[serde(rename = "9:16")]
    Portrait9x16,
    #[serde(rename = "16:9")]
    Landscape16x9,
    #[serde(rename = "1:1")]
    Square1x1,
    #[serde(rename = "4:5")]
    Portrait4x5,
}

impl AspectRatio {
    pub fn from_str_loose(raw: &str) -> Self {
        match raw.trim().to_lowercase().as_str() {
            "16:9" | "datar" | "landscape" => Self::Landscape16x9,
            "1:1" | "kotak" | "square" => Self::Square1x1,
            "4:5" | "feed" => Self::Portrait4x5,
            _ => Self::Portrait9x16,
        }
    }

    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Portrait9x16 => "9:16",
            Self::Landscape16x9 => "16:9",
            Self::Square1x1 => "1:1",
            Self::Portrait4x5 => "4:5",
        }
    }

    pub fn dimensions(&self, hd: bool) -> (u32, u32) {
        let (w, h) = match self {
            Self::Portrait9x16 => (1080, 1920),
            Self::Landscape16x9 => (1920, 1080),
            Self::Square1x1 => (1080, 1080),
            Self::Portrait4x5 => (1080, 1350),
        };
        if hd {
            (w, h)
        } else {
            // Keep dimensions even for MediaCodec AVC compatibility
            (((w * 2 / 3) / 2) * 2, ((h * 2 / 3) / 2) * 2)
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum LayerKind {
    Video,
    Image,
    Text,
    Shape,
    Sticker,
    Motion,
    Audio,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Transform {
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
    pub rotation_deg: f64,
    pub scale_x: f64,
    pub scale_y: f64,
    pub opacity: f64,
}

impl Default for Transform {
    fn default() -> Self {
        Self {
            x: 0.5,
            y: 0.5,
            width: 0.85,
            height: 0.25,
            rotation_deg: 0.0,
            scale_x: 1.0,
            scale_y: 1.0,
            opacity: 1.0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Keyframe {
    pub frame: u32,
    pub property: String,
    pub value: f64,
    #[serde(default = "default_easing")]
    pub easing: String,
}

fn default_easing() -> String {
    "ease-out".to_string()
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AudioEffects {
    pub volume: f64,
    pub fade_in_frames: u32,
    pub fade_out_frames: u32,
    pub muted: bool,
    pub pitch_shift: f64,
    pub eq_bass_db: f64,
    pub eq_treble_db: f64,
}

impl Default for AudioEffects {
    fn default() -> Self {
        Self {
            volume: 1.0,
            fade_in_frames: 0,
            fade_out_frames: 0,
            muted: false,
            pitch_shift: 1.0,
            eq_bass_db: 0.0,
            eq_treble_db: 0.0,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TextStyle {
    pub font_family: String,
    pub font_size: f64,
    pub font_weight: u32,
    pub color: String,
    pub background_color: Option<String>,
    pub stroke_color: Option<String>,
    pub stroke_width: f64,
    pub align: String,
    pub animation: String,
}

impl Default for TextStyle {
    fn default() -> Self {
        Self {
            font_family: "Plus Jakarta Sans".to_string(),
            font_size: 56.0,
            font_weight: 700,
            color: "#FFFFFF".to_string(),
            background_color: None,
            stroke_color: Some("#14122B".to_string()),
            stroke_width: 3.0,
            align: "center".to_string(),
            animation: "fade-up".to_string(),
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Layer {
    pub id: String,
    pub name: String,
    pub kind: LayerKind,
    pub from_frame: u32,
    pub duration_frames: u32,
    pub z_index: i32,
    pub speed: f64,
    pub trim_start_frames: u32,
    pub visible: bool,
    pub locked: bool,
    pub transform: Transform,
    pub asset_id: Option<String>,
    pub media_path: Option<String>,
    pub text: Option<String>,
    pub text_style: Option<TextStyle>,
    pub shape_kind: Option<String>,
    pub fill_color: Option<String>,
    pub motion_code: Option<String>,
    pub template_id: Option<String>,
    #[serde(default)]
    pub template_params: HashMap<String, serde_json::Value>,
    #[serde(default)]
    pub transition_in: Option<String>,
    #[serde(default)]
    pub transition_out: Option<String>,
    #[serde(default)]
    pub effect: Option<String>,
    #[serde(default)]
    pub audio_effects: AudioEffects,
    #[serde(default)]
    pub keyframes: Vec<Keyframe>,
}

impl Layer {
    pub fn end_frame(&self) -> u32 {
        self.from_frame.saturating_add(self.duration_frames)
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TimelineMarker {
    pub id: String,
    pub frame: u32,
    pub label: String,
    pub color: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ReviewNote {
    pub id: String,
    pub frame: u32,
    pub author: String,
    pub text: String,
    pub resolved: bool,
    pub created_at: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProductionPlan {
    pub title: String,
    pub summary: String,
    pub steps: Vec<String>,
    pub approved: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Project {
    pub id: String,
    pub name: String,
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub duration_frames: u32,
    pub background: String,
    pub aspect_ratio: AspectRatio,
    pub caption: String,
    pub motion_library: String,
    pub layers: Vec<Layer>,
    pub markers: Vec<TimelineMarker>,
    pub review_notes: Vec<ReviewNote>,
    pub production_plan: Option<ProductionPlan>,
    pub created_at: i64,
    pub updated_at: i64,
}

impl Project {
    pub fn new(name: impl Into<String>, aspect: AspectRatio, fps: u32, duration_sec: u32, hd: bool) -> Self {
        let now = Utc::now().timestamp();
        let (width, height) = aspect.dimensions(hd);
        let safe_fps = fps.clamp(15, 60);
        let duration_frames = duration_sec.max(1).saturating_mul(safe_fps);
        Self {
            id: Uuid::new_v4().to_string(),
            name: name.into(),
            width,
            height,
            fps: safe_fps,
            duration_frames,
            background: "#14122B".to_string(),
            aspect_ratio: aspect,
            caption: String::new(),
            motion_library: "gsap".to_string(),
            layers: Vec::new(),
            markers: Vec::new(),
            review_notes: Vec::new(),
            production_plan: None,
            created_at: now,
            updated_at: now,
        }
    }

    pub fn duration_seconds(&self) -> f64 {
        if self.fps == 0 {
            0.0
        } else {
            self.duration_frames as f64 / self.fps as f64
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ValidationIssue {
    pub severity: String,
    pub code: String,
    pub message: String,
    pub layer_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RenderEstimate {
    pub width: u32,
    pub height: u32,
    pub fps: u32,
    pub total_frames: u32,
    pub duration_sec: f64,
    pub bitrate_bps: u32,
    pub estimated_size_bytes: u64,
    pub estimated_seconds: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ClipWord {
    pub word: String,
    pub start_sec: f64,
    pub end_sec: f64,
    #[serde(default)]
    pub is_filler: bool,
    #[serde(default)]
    pub is_keyword: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TranscriptSegment {
    pub index: usize,
    pub start_sec: f64,
    pub end_sec: f64,
    pub text: String,
    #[serde(default)]
    pub words: Vec<ClipWord>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ClipProposal {
    pub id: String,
    pub title: String,
    pub hook_title: String,
    pub start_sec: f64,
    pub end_sec: f64,
    pub viral_score: u8,
    pub reason: String,
    pub hashtags: Vec<String>,
    pub selected: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CaptionStyle {
    pub word_by_word: bool,
    pub hide_fillers: bool,
    pub cut_fillers: bool,
    pub show_punctuation: bool,
    pub highlight_keywords: bool,
    pub highlight_color: String,
    pub keyword_color: String,
    pub progress_bar_color: String,
    pub font_size: f64,
    pub hook_title: String,
    pub source_credit: String,
    pub music_volume: f64,
    pub auto_reframe_face: bool,
}

impl Default for CaptionStyle {
    fn default() -> Self {
        Self {
            word_by_word: true,
            hide_fillers: true,
            cut_fillers: false,
            show_punctuation: false,
            highlight_keywords: true,
            highlight_color: "#FFC83D".to_string(),
            keyword_color: "#4EB5CF".to_string(),
            progress_bar_color: "#FFC83D".to_string(),
            font_size: 48.0,
            hook_title: String::new(),
            source_credit: String::new(),
            music_volume: 0.25,
            auto_reframe_face: true,
        }
    }
}

/// Template entry matching all 287 records in `assets/template/indeks.json`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TemplateItem {
    pub id: String,
    #[serde(default = "default_template_kind")]
    pub jenis: String,
    #[serde(default)]
    pub nama: String,
    #[serde(default)]
    pub judul: String,
    #[serde(default)]
    pub ringkas: String,
    #[serde(default)]
    pub gaya: Vec<String>,
    #[serde(default)]
    pub guna: Vec<String>,
    #[serde(default = "default_detik")]
    pub detik: f64,
    #[serde(default, deserialize_with = "deserialize_warna_opt")]
    pub warna: Option<String>,
    #[serde(default)]
    pub aksen: Option<String>,
    #[serde(default)]
    pub remix: Option<serde_json::Value>,
}

fn deserialize_warna_opt<'de, D>(deserializer: D) -> Result<Option<String>, D::Error>
where
    D: serde::Deserializer<'de>,
{
    let val: Option<serde_json::Value> = Option::deserialize(deserializer)?;
    Ok(match val {
        Some(serde_json::Value::String(s)) if !s.trim().is_empty() => Some(s),
        Some(serde_json::Value::Array(arr)) => arr
            .into_iter()
            .find_map(|v| v.as_str().map(|s| s.to_string()).filter(|s| !s.trim().is_empty())),
        _ => None,
    })
}

fn default_template_kind() -> String {
    "motion".to_string()
}

fn default_detik() -> f64 {
    6.0
}

impl TemplateItem {
    pub fn display_title(&self) -> &str {
        if !self.nama.is_empty() {
            &self.nama
        } else if !self.judul.is_empty() {
            &self.judul
        } else {
            &self.id
        }
    }
}
