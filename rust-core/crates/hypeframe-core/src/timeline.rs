//! Timeline engine with immutable undo/redo history, layer mutations, validation, and render estimation.

use crate::model::*;
use chrono::Utc;
use hypeframe_config::{AppError, AppResult};
use std::collections::HashMap;
use uuid::Uuid;

const MAX_UNDO_HISTORY: usize = 50;

pub struct TimelineSession {
    pub project: Project,
    undo_stack: Vec<Project>,
    redo_stack: Vec<Project>,
}

impl TimelineSession {
    pub fn new(project: Project) -> Self {
        Self {
            project,
            undo_stack: Vec::new(),
            redo_stack: Vec::new(),
        }
    }

    fn push_undo(&mut self) {
        if self.undo_stack.len() >= MAX_UNDO_HISTORY {
            self.undo_stack.remove(0);
        }
        self.undo_stack.push(self.project.clone());
        self.redo_stack.clear();
        self.project.updated_at = Utc::now().timestamp();
    }

    pub fn can_undo(&self) -> bool {
        !self.undo_stack.is_empty()
    }

    pub fn can_redo(&self) -> bool {
        !self.redo_stack.is_empty()
    }

    pub fn undo(&mut self) -> bool {
        if let Some(prev) = self.undo_stack.pop() {
            self.redo_stack.push(self.project.clone());
            self.project = prev;
            true
        } else {
            false
        }
    }

    pub fn redo(&mut self) -> bool {
        if let Some(next) = self.redo_stack.pop() {
            self.undo_stack.push(self.project.clone());
            self.project = next;
            true
        } else {
            false
        }
    }

    pub fn set_duration_frames(&mut self, duration_frames: u32) -> AppResult<()> {
        if duration_frames == 0 {
            return Err(AppError::InvalidInput(
                "Durasi proyek minimal 1 frame.".to_string(),
            ));
        }
        self.push_undo();
        self.project.duration_frames = duration_frames;
        Ok(())
    }

    pub fn set_background(&mut self, hex_color: &str) -> AppResult<()> {
        let trimmed = hex_color.trim();
        if !trimmed.starts_with('#') || (trimmed.len() != 7 && trimmed.len() != 9 && trimmed.len() != 4) {
            return Err(AppError::InvalidInput(format!(
                "Warna latar tidak valid: {trimmed}. Gunakan format hex (#RRGGBB)."
            )));
        }
        self.push_undo();
        self.project.background = trimmed.to_string();
        Ok(())
    }

    pub fn set_aspect_ratio(&mut self, aspect: AspectRatio, hd: bool) {
        self.push_undo();
        let (w, h) = aspect.dimensions(hd);
        self.project.aspect_ratio = aspect;
        self.project.width = w;
        self.project.height = h;
    }

    pub fn add_layer(&mut self, mut layer: Layer) -> Layer {
        self.push_undo();
        if layer.id.is_empty() {
            layer.id = Uuid::new_v4().to_string();
        }
        if layer.z_index == 0 {
            let max_z = self.project.layers.iter().map(|l| l.z_index).max().unwrap_or(0);
            layer.z_index = max_z + 1;
        }
        if layer.end_frame() > self.project.duration_frames {
            self.project.duration_frames = layer.end_frame();
        }
        self.project.layers.push(layer.clone());
        layer
    }

    pub fn add_text(
        &mut self,
        text: &str,
        from_frame: u32,
        duration_frames: u32,
        style: Option<TextStyle>,
    ) -> AppResult<Layer> {
        if text.trim().is_empty() {
            return Err(AppError::InvalidInput("Teks tidak boleh kosong.".to_string()));
        }
        let layer = Layer {
            id: Uuid::new_v4().to_string(),
            name: text.chars().take(24).collect(),
            kind: LayerKind::Text,
            from_frame,
            duration_frames: duration_frames.max(1),
            z_index: 0,
            speed: 1.0,
            trim_start_frames: 0,
            visible: true,
            locked: false,
            transform: Transform::default(),
            asset_id: None,
            media_path: None,
            text: Some(text.to_string()),
            text_style: Some(style.unwrap_or_default()),
            shape_kind: None,
            fill_color: None,
            motion_code: None,
            template_id: None,
            template_params: HashMap::new(),
            transition_in: Some("fade".to_string()),
            transition_out: None,
            effect: None,
            audio_effects: AudioEffects::default(),
            keyframes: Vec::new(),
        };
        Ok(self.add_layer(layer))
    }

    pub fn add_shape(
        &mut self,
        shape_kind: &str,
        fill_color: &str,
        from_frame: u32,
        duration_frames: u32,
    ) -> Layer {
        let layer = Layer {
            id: Uuid::new_v4().to_string(),
            name: format!("Bentuk {}", shape_kind),
            kind: LayerKind::Shape,
            from_frame,
            duration_frames: duration_frames.max(1),
            z_index: 0,
            speed: 1.0,
            trim_start_frames: 0,
            visible: true,
            locked: false,
            transform: Transform {
                width: 0.4,
                height: 0.2,
                ..Transform::default()
            },
            asset_id: None,
            media_path: None,
            text: None,
            text_style: None,
            shape_kind: Some(shape_kind.to_string()),
            fill_color: Some(fill_color.to_string()),
            motion_code: None,
            template_id: None,
            template_params: HashMap::new(),
            transition_in: None,
            transition_out: None,
            effect: None,
            audio_effects: AudioEffects::default(),
            keyframes: Vec::new(),
        };
        self.add_layer(layer)
    }

    pub fn add_media_layer(
        &mut self,
        kind: LayerKind,
        name: &str,
        media_path: &str,
        asset_id: Option<String>,
        from_frame: u32,
        duration_frames: u32,
    ) -> Layer {
        let layer = Layer {
            id: Uuid::new_v4().to_string(),
            name: name.to_string(),
            kind,
            from_frame,
            duration_frames: duration_frames.max(1),
            z_index: 0,
            speed: 1.0,
            trim_start_frames: 0,
            visible: true,
            locked: false,
            transform: Transform {
                width: 1.0,
                height: 1.0,
                ..Transform::default()
            },
            asset_id,
            media_path: Some(media_path.to_string()),
            text: None,
            text_style: None,
            shape_kind: None,
            fill_color: None,
            motion_code: None,
            template_id: None,
            template_params: HashMap::new(),
            transition_in: None,
            transition_out: None,
            effect: None,
            audio_effects: AudioEffects::default(),
            keyframes: Vec::new(),
        };
        self.add_layer(layer)
    }

    pub fn move_layer(&mut self, layer_id: &str, new_from_frame: u32) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        self.project.layers[idx].from_frame = new_from_frame;
        if self.project.layers[idx].end_frame() > self.project.duration_frames {
            self.project.duration_frames = self.project.layers[idx].end_frame();
        }
        Ok(self.project.layers[idx].clone())
    }

    pub fn trim_clip(&mut self, layer_id: &str, trim_start_frames: u32, new_duration_frames: u32) -> AppResult<Layer> {
        if new_duration_frames == 0 {
            return Err(AppError::InvalidInput("Durasi klip minimal 1 frame.".to_string()));
        }
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        self.project.layers[idx].trim_start_frames = trim_start_frames;
        self.project.layers[idx].duration_frames = new_duration_frames;
        Ok(self.project.layers[idx].clone())
    }

    pub fn split_clip(&mut self, layer_id: &str, at_frame: u32) -> AppResult<(Layer, Layer)> {
        let idx = self.find_layer_idx(layer_id)?;
        let orig = self.project.layers[idx].clone();
        if at_frame <= orig.from_frame || at_frame >= orig.end_frame() {
            return Err(AppError::InvalidInput(
                "Garis putar harus berada di dalam rentang klip untuk memotong.".to_string(),
            ));
        }
        self.push_undo();
        let left_dur = at_frame - orig.from_frame;
        let right_dur = orig.duration_frames - left_dur;

        self.project.layers[idx].duration_frames = left_dur;
        let left = self.project.layers[idx].clone();

        let mut right = orig;
        right.id = Uuid::new_v4().to_string();
        right.name = format!("{} (2)", right.name);
        right.from_frame = at_frame;
        right.duration_frames = right_dur;
        right.trim_start_frames = right.trim_start_frames.saturating_add(left_dur);
        self.project.layers.push(right.clone());
        Ok((left, right))
    }

    pub fn duplicate_layer(&mut self, layer_id: &str) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        let mut copy = self.project.layers[idx].clone();
        copy.id = Uuid::new_v4().to_string();
        copy.name = format!("{} (salinan)", copy.name);
        copy.z_index += 1;
        self.project.layers.push(copy.clone());
        Ok(copy)
    }

    pub fn reorder_layer(&mut self, layer_id: &str, new_z_index: i32) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        self.project.layers[idx].z_index = new_z_index;
        Ok(self.project.layers[idx].clone())
    }

    pub fn set_speed(&mut self, layer_id: &str, speed: f64) -> AppResult<Layer> {
        if !(0.1..=8.0).contains(&speed) {
            return Err(AppError::InvalidInput(
                "Kecepatan harus antara 0.1x sampai 8.0x.".to_string(),
            ));
        }
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        let old_speed = self.project.layers[idx].speed.max(0.1);
        let scaled = ((self.project.layers[idx].duration_frames as f64) * (old_speed / speed))
            .round()
            .max(1.0) as u32;
        self.project.layers[idx].speed = speed;
        self.project.layers[idx].duration_frames = scaled;
        Ok(self.project.layers[idx].clone())
    }

    pub fn set_audio_effects(&mut self, layer_id: &str, fx: AudioEffects) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        self.project.layers[idx].audio_effects = fx;
        Ok(self.project.layers[idx].clone())
    }

    pub fn update_layer_patch(&mut self, layer_id: &str, patch: &serde_json::Value) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        let l = &mut self.project.layers[idx];
        if let Some(v) = patch.get("name").and_then(|v| v.as_str()) {
            l.name = v.to_string();
        }
        if let Some(v) = patch.get("text").and_then(|v| v.as_str()) {
            l.text = Some(v.to_string());
        }
        if let Some(v) = patch.get("visible").and_then(|v| v.as_bool()) {
            l.visible = v;
        }
        if let Some(v) = patch.get("locked").and_then(|v| v.as_bool()) {
            l.locked = v;
        }
        if let Some(v) = patch.get("fill_color").and_then(|v| v.as_str()) {
            l.fill_color = Some(v.to_string());
        }
        if let Some(v) = patch.get("color").and_then(|v| v.as_str()) {
            let st = l.text_style.get_or_insert_with(TextStyle::default);
            st.color = v.to_string();
        }
        if let Some(v) = patch.get("font_family").and_then(|v| v.as_str()) {
            let st = l.text_style.get_or_insert_with(TextStyle::default);
            st.font_family = v.to_string();
        }
        if let Some(v) = patch.get("font_size").and_then(|v| v.as_f64()) {
            let st = l.text_style.get_or_insert_with(TextStyle::default);
            st.font_size = v.clamp(8.0, 320.0);
        }
        if let Some(v) = patch.get("x").and_then(|v| v.as_f64()) {
            l.transform.x = v;
        }
        if let Some(v) = patch.get("y").and_then(|v| v.as_f64()) {
            l.transform.y = v;
        }
        if let Some(v) = patch.get("scale_x").and_then(|v| v.as_f64()) {
            l.transform.scale_x = v;
        }
        if let Some(v) = patch.get("scale_y").and_then(|v| v.as_f64()) {
            l.transform.scale_y = v;
        }
        if let Some(v) = patch.get("rotation_deg").and_then(|v| v.as_f64()) {
            l.transform.rotation_deg = v;
        }
        if let Some(v) = patch.get("opacity").and_then(|v| v.as_f64()) {
            l.transform.opacity = v.clamp(0.0, 1.0);
        }
        if let Some(v) = patch.get("transition_in").and_then(|v| v.as_str()) {
            l.transition_in = Some(v.to_string());
        }
        if let Some(v) = patch.get("effect").and_then(|v| v.as_str()) {
            l.effect = Some(v.to_string());
        }
        if let Some(v) = patch.get("motion_code").and_then(|v| v.as_str()) {
            l.motion_code = Some(v.to_string());
        }
        Ok(l.clone())
    }

    pub fn set_keyframe(&mut self, layer_id: &str, kf: Keyframe) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        let kfs = &mut self.project.layers[idx].keyframes;
        kfs.retain(|k| !(k.frame == kf.frame && k.property == kf.property));
        kfs.push(kf);
        kfs.sort_by_key(|k| k.frame);
        Ok(self.project.layers[idx].clone())
    }

    pub fn clear_keyframes(&mut self, layer_id: &str, property: Option<&str>) -> AppResult<Layer> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        if let Some(prop) = property {
            self.project.layers[idx]
                .keyframes
                .retain(|k| k.property != prop);
        } else {
            self.project.layers[idx].keyframes.clear();
        }
        Ok(self.project.layers[idx].clone())
    }

    pub fn align_layers(&mut self, layer_ids: &[String], alignment: &str) -> AppResult<usize> {
        if layer_ids.is_empty() {
            return Ok(0);
        }
        self.push_undo();
        let mut touched = 0usize;
        for l in &mut self.project.layers {
            if layer_ids.iter().any(|id| id == &l.id) {
                match alignment {
                    "left" => l.transform.x = 0.15,
                    "right" => l.transform.x = 0.85,
                    "top" => l.transform.y = 0.15,
                    "bottom" => l.transform.y = 0.85,
                    "center_x" => l.transform.x = 0.5,
                    "center_y" => l.transform.y = 0.5,
                    _ => {
                        l.transform.x = 0.5;
                        l.transform.y = 0.5;
                    }
                }
                touched += 1;
            }
        }
        Ok(touched)
    }

    pub fn delete_layer(&mut self, layer_id: &str) -> AppResult<()> {
        let idx = self.find_layer_idx(layer_id)?;
        self.push_undo();
        self.project.layers.remove(idx);
        Ok(())
    }

    pub fn add_marker(&mut self, frame: u32, label: &str, color: &str) -> TimelineMarker {
        self.push_undo();
        let m = TimelineMarker {
            id: Uuid::new_v4().to_string(),
            frame,
            label: label.to_string(),
            color: color.to_string(),
        };
        self.project.markers.push(m.clone());
        self.project.markers.sort_by_key(|x| x.frame);
        m
    }

    pub fn add_review_note(&mut self, frame: u32, author: &str, text: &str) -> ReviewNote {
        self.push_undo();
        let n = ReviewNote {
            id: Uuid::new_v4().to_string(),
            frame,
            author: author.to_string(),
            text: text.to_string(),
            resolved: false,
            created_at: Utc::now().timestamp(),
        };
        self.project.review_notes.push(n.clone());
        n
    }

    pub fn resolve_review_note(&mut self, note_id: &str) -> AppResult<ReviewNote> {
        let idx = self
            .project
            .review_notes
            .iter()
            .position(|n| n.id == note_id)
            .ok_or_else(|| AppError::NotFound(format!("Catatan {note_id}")))?;
        self.push_undo();
        self.project.review_notes[idx].resolved = true;
        Ok(self.project.review_notes[idx].clone())
    }

    fn find_layer_idx(&self, layer_id: &str) -> AppResult<usize> {
        self.project
            .layers
            .iter()
            .position(|l| l.id == layer_id)
            .ok_or_else(|| AppError::NotFound(format!("Lapisan '{layer_id}'")))
    }
}

/// Validates project invariants (even dimensions for H.264 MediaCodec, non-empty layers, valid frames).
pub fn validate_project(project: &Project) -> Vec<ValidationIssue> {
    let mut issues = Vec::new();
    if project.width % 2 != 0 || project.height % 2 != 0 {
        issues.push(ValidationIssue {
            severity: "error".into(),
            code: "ODD_DIMENSIONS".into(),
            message: format!(
                "Ukuran video ({}x{}) harus genap agar encoder H.264 Android berjalan.",
                project.width, project.height
            ),
            layer_id: None,
        });
    }
    if project.duration_frames == 0 {
        issues.push(ValidationIssue {
            severity: "error".into(),
            code: "ZERO_DURATION".into(),
            message: "Durasi proyek adalah 0 frame.".into(),
            layer_id: None,
        });
    }
    if project.layers.is_empty() {
        issues.push(ValidationIssue {
            severity: "warning".into(),
            code: "EMPTY_TIMELINE".into(),
            message: "Belum ada lapisan di timeline.".into(),
            layer_id: None,
        });
    }
    for l in &project.layers {
        if l.duration_frames == 0 {
            issues.push(ValidationIssue {
                severity: "error".into(),
                code: "ZERO_LAYER_DURATION".into(),
                message: format!("Lapisan '{}' berdurasi 0 frame.", l.name),
                layer_id: Some(l.id.clone()),
            });
        }
        if l.from_frame >= project.duration_frames {
            issues.push(ValidationIssue {
                severity: "warning".into(),
                code: "LAYER_OUT_OF_RANGE".into(),
                message: format!(
                    "Lapisan '{}' dimulai di luar durasi proyek ({} >= {}).",
                    l.name, l.from_frame, project.duration_frames
                ),
                layer_id: Some(l.id.clone()),
            });
        }
    }
    issues
}

/// Estimates MP4 output size & encoding time by quality preset (`low`, `medium`, `high`).
pub fn estimate_render(project: &Project, quality: &str) -> RenderEstimate {
    let (scale, bitrate_bps) = match quality.to_lowercase().as_str() {
        "low" | "rendah" => (0.5, 2_500_000u32),
        "high" | "tinggi" | "hd" => (1.0, 10_000_000u32),
        _ => (0.75, 5_500_000u32),
    };
    let width = (((project.width as f64 * scale) / 2.0).round() as u32 * 2).max(256);
    let height = (((project.height as f64 * scale) / 2.0).round() as u32 * 2).max(256);
    let duration_sec = project.duration_seconds();
    let audio_bps = 128_000u64;
    let total_bps = bitrate_bps as u64 + audio_bps;
    let estimated_size_bytes = ((total_bps as f64 / 8.0) * duration_sec).round() as u64;
    let complexity_factor = 1.0 + (project.layers.len() as f64 * 0.08);
    let estimated_seconds = (duration_sec * 0.45 * complexity_factor).max(1.0);
    RenderEstimate {
        width,
        height,
        fps: project.fps,
        total_frames: project.duration_frames,
        duration_sec,
        bitrate_bps,
        estimated_size_bytes,
        estimated_seconds,
    }
}

/// Generates a compact timeline summary for AI agents & UI cards.
pub fn timeline_summary(project: &Project) -> serde_json::Value {
    let visual: Vec<_> = project
        .layers
        .iter()
        .filter(|l| l.kind != LayerKind::Audio)
        .map(|l| {
            serde_json::json!({
                "id": l.id,
                "name": l.name,
                "kind": l.kind,
                "from": l.from_frame,
                "duration": l.duration_frames,
                "z": l.z_index,
                "text": l.text,
            })
        })
        .collect();
    let audio: Vec<_> = project
        .layers
        .iter()
        .filter(|l| l.kind == LayerKind::Audio)
        .map(|l| {
            serde_json::json!({
                "id": l.id,
                "name": l.name,
                "from": l.from_frame,
                "duration": l.duration_frames,
                "volume": l.audio_effects.volume,
                "muted": l.audio_effects.muted,
            })
        })
        .collect();
    serde_json::json!({
        "id": project.id,
        "name": project.name,
        "resolution": format!("{}x{}", project.width, project.height),
        "aspect_ratio": project.aspect_ratio.as_str(),
        "fps": project.fps,
        "duration_frames": project.duration_frames,
        "duration_seconds": project.duration_seconds(),
        "background": project.background,
        "visual_layers": visual,
        "audio_layers": audio,
        "markers_count": project.markers.len(),
        "unresolved_notes": project.review_notes.iter().filter(|n| !n.resolved).count(),
    })
}

/// Exports project specification as human-readable `motion.md` (matching HypeFrame's `export_motion_md`).
pub fn export_motion_md(project: &Project) -> String {
    let mut md = format!(
        "# {}\n\n- **Resolusi**: {}x{} ({})\n- **FPS**: {}\n- **Durasi**: {:.2} detik ({} frame)\n- **Latar**: `{}`\n\n## Lapisan Timeline\n\n",
        project.name,
        project.width,
        project.height,
        project.aspect_ratio.as_str(),
        project.fps,
        project.duration_seconds(),
        project.duration_frames,
        project.background,
    );
    for l in &project.layers {
        let start_s = l.from_frame as f64 / project.fps.max(1) as f64;
        let end_s = l.end_frame() as f64 / project.fps.max(1) as f64;
        md.push_str(&format!(
            "- **{}** (`{:?}`) — {:.2}s..{:.2}s (z={})",
            l.name, l.kind, start_s, end_s, l.z_index
        ));
        if let Some(t) = &l.text {
            md.push_str(&format!(" — \"{}\"", t.replace('\n', " ")));
        }
        md.push('\n');
    }
    md
}
