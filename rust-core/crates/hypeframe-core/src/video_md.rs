//! Open `VIDEO.md` Reverse-Engineering & Remake Engine (adapted from `JuneYaooo/rea-video`).
//!
//! Classifies shots across the 11 production methods (`filmed`, `cinema_clip`, `ai_video`,
//! `digital_human`, `render_3d`, `anim_2d`, `stop_motion`, `code_motion`, `screen_capture`,
//! `ken_burns`, `still_frame`), documents overlays, audio/SFX cues, honest confidence levels,
//! and converts any breakdown directly into an editable CodeReel multi-layer timeline.

use crate::model::*;
use crate::timeline::TimelineSession;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use uuid::Uuid;

/// The 11 shot production classes defined in `rea-video`'s open taxonomy.
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum ShotProductionClass {
    Filmed,
    CinemaClip,
    AiVideo,
    DigitalHuman,
    Render3d,
    Anim2d,
    StopMotion,
    CodeMotion,
    ScreenCapture,
    KenBurns,
    StillFrame,
}

impl ShotProductionClass {
    pub fn label_id(&self) -> &'static str {
        match self {
            Self::Filmed => "Syuting Kamera (Filmed)",
            Self::CinemaClip => "Cuplikan Film/Series",
            Self::AiVideo => "AI Video Gen",
            Self::DigitalHuman => "Digital Human / Avatar",
            Self::Render3d => "Render 3D",
            Self::Anim2d => "Animasi 2D",
            Self::StopMotion => "Stop Motion",
            Self::CodeMotion => "Kode Motion / Template",
            Self::ScreenCapture => "Rekam Layar / UI",
            Self::KenBurns => "Foto Statis Pan/Zoom",
            Self::StillFrame => "Frame Diam",
        }
    }

    pub fn code(&self) -> &'static str {
        match self {
            Self::Filmed => "filmed",
            Self::CinemaClip => "cinema_clip",
            Self::AiVideo => "ai_video",
            Self::DigitalHuman => "digital_human",
            Self::Render3d => "render_3d",
            Self::Anim2d => "anim_2d",
            Self::StopMotion => "stop_motion",
            Self::CodeMotion => "code_motion",
            Self::ScreenCapture => "screen_capture",
            Self::KenBurns => "ken_burns",
            Self::StillFrame => "still_frame",
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VideoMdShot {
    pub index: usize,
    pub start_sec: f64,
    pub end_sec: f64,
    pub role: String,
    pub production_class: ShotProductionClass,
    pub confidence_pct: u8,
    pub camera_motion: String,
    pub lighting_grade: String,
    pub overlay_text: String,
    pub sfx_cue: String,
    pub remake_route: String,
    pub matched_template_id: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VideoMdBreakdown {
    pub id: String,
    pub title: String,
    pub source_ref: String,
    pub duration_sec: u32,
    pub aspect_ratio: String,
    pub remake_style: String,
    pub made_mix: String,
    pub confidence_note: String,
    pub audio_bpm: u32,
    pub audio_plan: String,
    pub required_assets: Vec<String>,
    pub shots: Vec<VideoMdShot>,
    pub video_md_markdown: String,
}

/// Maps a user-chosen remake style preset to its CodeReel template id, palette, and default shot class.
fn resolve_remake_preset(style: &str) -> (&'static str, &'static str, &'static str, ShotProductionClass) {
    match style.trim().to_lowercase().as_str() {
        "papercraft" | "paper" => ("pc_popup_diorama", "#F5EFE6", "#D95D39", ShotProductionClass::StopMotion),
        "shotcraft" | "promo" | "inkpress" => ("sc_ink_press", "#101418", "#F39237", ShotProductionClass::CodeMotion),
        "kurzgesagt" | "science" | "space" => ("kz_space_explainer", "#13103A", "#38BDF8", ShotProductionClass::Anim2d),
        "dan_koe" | "minimal" | "lineart" => ("dk_line_tree", "#060608", "#FFFFFF", ShotProductionClass::CodeMotion),
        "storytime" | "toon" => ("st_storytime_id", "#1E293B", "#F2BF27", ShotProductionClass::Anim2d),
        "manim" | "math" => ("mn_math_proof", "#0F172A", "#60A5FA", ShotProductionClass::CodeMotion),
        "breakdown" | "3d" => ("bd_device_teardown", "#0B0E14", "#38BDF8", ShotProductionClass::Render3d),
        "map" | "route" => ("mr_city_route", "#F8FAFC", "#EF4444", ShotProductionClass::Render3d),
        _ => ("sc_spotlight_hero", "#0C2221", "#F39237", ShotProductionClass::CodeMotion),
    }
}

/// Builds a `rea-video`-compliant shot-by-shot `VIDEO.md` reverse-engineering breakdown.
///
/// Honors `rea-video`'s core honesty principle: when no VLM frame scan is attached,
/// estimates are explicitly labeled `Perlu verifikasi visual` rather than fabricated certainty.
pub fn analyze_video_to_video_md(
    title_input: &str,
    source_ref: &str,
    duration_sec: u32,
    aspect_ratio: &str,
    remake_style: &str,
    notes: &str,
) -> VideoMdBreakdown {
    let dur = duration_sec.clamp(6, 120);
    let (tpl_id, _bg, _accent, default_class) = resolve_remake_preset(remake_style);

    let clean_title = if title_input.trim().is_empty() {
        let base = source_ref
            .split(&['/', '\\', '?', '='][..])
            .filter(|s| !s.is_empty())
            .last()
            .unwrap_or("Referensi Video");
        format!("Bedah: {}", base.chars().take(28).collect::<String>())
    } else {
        title_input.trim().to_string()
    };

    let lower_notes = notes.to_lowercase();
    let lower_src = source_ref.to_lowercase();
    let has_vlm_notes = notes.trim().len() >= 20;

    // Infer probable source mix transparently from cues in user notes/URL
    let primary_class = if lower_notes.contains("ai") || lower_notes.contains("sora") || lower_notes.contains("veo") || lower_notes.contains("kling") {
        ShotProductionClass::AiVideo
    } else if lower_notes.contains("kamera") || lower_notes.contains("syuting") || lower_notes.contains("orang") || lower_notes.contains("vlog") {
        ShotProductionClass::Filmed
    } else if lower_notes.contains("layar") || lower_notes.contains("ui") || lower_notes.contains("demo") || lower_notes.contains("aplikasi") {
        ShotProductionClass::ScreenCapture
    } else if lower_notes.contains("3d") || lower_notes.contains("blender") {
        ShotProductionClass::Render3d
    } else if lower_notes.contains("kartun") || lower_notes.contains("2d") || lower_notes.contains("animasi") {
        ShotProductionClass::Anim2d
    } else if lower_src.contains("youtube") || lower_src.contains("youtu.be") || lower_src.contains("tiktok") {
        ShotProductionClass::CodeMotion
    } else {
        default_class.clone()
    };

    let conf: u8 = if has_vlm_notes { 78 } else { 62 };
    let t1 = (dur as f64 * 0.20).clamp(2.0, 4.0);
    let t2 = (dur as f64 * 0.55).max(t1 + 2.0);
    let t3 = (dur as f64 * 0.82).max(t2 + 2.0);
    let t4 = dur as f64;

    let note_lines: Vec<String> = notes
        .lines()
        .map(|l| l.trim().to_string())
        .filter(|l| !l.is_empty())
        .collect();

    let hook_caption = note_lines
        .first()
        .cloned()
        .unwrap_or_else(|| format!("HOOK: {}", clean_title.replace("Bedah: ", "")));
    let body_caption = note_lines
        .get(1)
        .cloned()
        .unwrap_or_else(|| "Detail utama • visual bergerak mengikuti beat".to_string());
    let payoff_caption = note_lines
        .get(2)
        .cloned()
        .unwrap_or_else(|| "Klimaks / Pembuktian visual + angka kunci".to_string());
    let cta_caption = note_lines
        .get(3)
        .cloned()
        .unwrap_or_else(|| "Penutup bersih • Simpan & bagikan".to_string());

    let shots = vec![
        VideoMdShot {
            index: 1,
            start_sec: 0.0,
            end_sec: t1,
            role: "Hook Pembuka (0–3 dtk)".into(),
            production_class: primary_class.clone(),
            confidence_pct: conf,
            camera_motion: "Fast push-in 1.0x -> 1.08x + whip entry".into(),
            lighting_grade: "Kontras tinggi, subjek fokus di tengah Safe Area".into(),
            overlay_text: hook_caption,
            sfx_cue: "Whoosh pendek + bass hit pada frame 6".into(),
            remake_route: format!("CodeReel template `{tpl_id}` + teks hook kinetik"),
            matched_template_id: tpl_id.to_string(),
        },
        VideoMdShot {
            index: 2,
            start_sec: t1,
            end_sec: t2,
            role: "Pengembangan / Eksposisi".into(),
            production_class: ShotProductionClass::CodeMotion,
            confidence_pct: (conf + 8).min(90),
            camera_motion: "Smooth slide parallax + 2.5D card stagger".into(),
            lighting_grade: "Latar bersih konsisten palet utama".into(),
            overlay_text: body_caption,
            sfx_cue: "Pop lembut tiap elemen/kartu muncul pada ketukan".into(),
            remake_route: "Layer motion + kartu data/UI atau stok media bebas pakai".into(),
            matched_template_id: tpl_id.to_string(),
        },
        VideoMdShot {
            index: 3,
            start_sec: t2,
            end_sec: t3,
            role: "Klimaks / Visual Payoff".into(),
            production_class: default_class,
            confidence_pct: conf,
            camera_motion: "Punch-in dramatis 1.15x + slow settle spring".into(),
            lighting_grade: "Aksen warna hangat menyorot fokus utama".into(),
            overlay_text: payoff_caption,
            sfx_cue: "Jeda hening 0.3 dtk -> impact chime / riser".into(),
            remake_route: "Keyframes skala/opasitas + highlight kata kunci".into(),
            matched_template_id: tpl_id.to_string(),
        },
        VideoMdShot {
            index: 4,
            start_sec: t3,
            end_sec: t4,
            role: "Penutup & CTA".into(),
            production_class: ShotProductionClass::CodeMotion,
            confidence_pct: 88,
            camera_motion: "Zoom-out lembut ke end-card simetris".into(),
            lighting_grade: "Vignette halus + ruang aman subtitle bawah".into(),
            overlay_text: cta_caption,
            sfx_cue: "Out-chime hangat + fade-out BGM 0.5 dtk".into(),
            remake_route: "End-card kode + logo Identitas Merek".into(),
            matched_template_id: tpl_id.to_string(),
        },
    ];

    let made_mix = format!("{}:50%, code_motion:50%", primary_class.code());
    let confidence_note = if has_vlm_notes {
        "Estimasi berbasis catatan/referensi pengguna; kirim frame ke Asisten AI multimodal (Gemini/Claude/GPT) untuk verifikasi piksel 100%.".to_string()
    } else {
        "Perlu verifikasi visual (belum ada frame VLM): klasifikasi shot memakai struktur standar rea-video dan dapat disempurnakan lewat Asisten AI.".to_string()
    };

    let required_assets = vec![
        format!("Sumber referensi: {}", if source_ref.trim().is_empty() { "(deskripsi teks)" } else { source_ref.trim() }),
        "Audio/VO narasi (opsional) atau musik BGM 120 BPM".to_string(),
        "Aset produk/logo asli jika membuat promo (hindari layar palsu)".to_string(),
    ];

    let audio_plan = "BGM 120 BPM (duck -12dB saat narasi) + SFX terikat kejadian (whoosh masuk, pop kartu, impact klimaks, chime penutup).".to_string();

    let mut md = String::new();
    md.push_str("---\n");
    md.push_str("spec: VIDEO.md/1.0 (CodeReel x rea-video)\n");
    md.push_str(&format!("title: \"{}\"\n", clean_title.replace('"', "'")));
    md.push_str(&format!("source: \"{}\"\n", source_ref.replace('"', "'")));
    md.push_str(&format!("aspect: \"{}\"\n", aspect_ratio));
    md.push_str(&format!("duration_sec: {}\n", dur));
    md.push_str(&format!("remake_style: \"{}\"\n", remake_style));
    md.push_str(&format!("made_mix: \"{}\"\n", made_mix));
    md.push_str(&format!("confidence_pct: {}\n", conf));
    md.push_str("---\n\n");
    md.push_str(&format!("# VIDEO.md — {}\n\n", clean_title));
    md.push_str(&format!("> **Status Bukti:** {}\n\n", confidence_note));
    md.push_str("## 1. Ringkasan Produksi & Audio\n");
    md.push_str(&format!("- **Komposisi Metode (`made_mix`):** `{}`\n", made_mix));
    md.push_str(&format!("- **Target Gaya Remake:** `{}` (template `{}`)\n", remake_style, tpl_id));
    md.push_str(&format!("- **Rencana Audio & Beat:** {}\n\n", audio_plan));
    md.push_str("## 2. Bedah Shot-by-Shot\n");
    md.push_str("| Shot | Waktu | Peran | Klasifikasi | Keyakinan | Kamera & Gerak | Overlay / Teks | SFX | Rute Remake |\n");
    md.push_str("| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |\n");
    for s in &shots {
        md.push_str(&format!(
            "| #{} | {:.1}s–{:.1}s | {} | `{}` | {}% | {} | {} | {} | {} |\n",
            s.index,
            s.start_sec,
            s.end_sec,
            s.role,
            s.production_class.code(),
            s.confidence_pct,
            s.camera_motion,
            s.overlay_text.replace('|', "/"),
            s.sfx_cue,
            s.remake_route
        ));
    }
    md.push_str("\n## 3. Aset yang Perlu Disiapkan\n");
    for a in &required_assets {
        md.push_str(&format!("- {}\n", a));
    }
    if !notes.trim().is_empty() {
        md.push_str("\n## 4. Catatan Referensi Pengguna\n");
        md.push_str(notes.trim());
        md.push('\n');
    }

    VideoMdBreakdown {
        id: Uuid::new_v4().to_string(),
        title: clean_title,
        source_ref: source_ref.to_string(),
        duration_sec: dur,
        aspect_ratio: aspect_ratio.to_string(),
        remake_style: remake_style.to_string(),
        made_mix,
        confidence_note,
        audio_bpm: 120,
        audio_plan,
        required_assets,
        shots,
        video_md_markdown: md,
    }
}

/// Converts a `VIDEO.md` breakdown directly into an editable multi-layer CodeReel `Project`.
pub fn build_project_from_video_md(breakdown: &VideoMdBreakdown) -> Project {
    let aspect = AspectRatio::from_str_loose(&breakdown.aspect_ratio);
    let fps = 30u32;
    let (tpl_id, bg_hex, accent_hex, _) = resolve_remake_preset(&breakdown.remake_style);

    let mut session = TimelineSession::new(Project::new(
        &breakdown.title,
        aspect,
        fps,
        breakdown.duration_sec.max(6),
        true,
    ));
    let _ = session.set_background(bg_hex);
    session.project.caption = format!("{} #CodeReel", breakdown.title);

    let total_frames = session.project.duration_frames;

    // Base procedural motion template layer matching the selected remake style
    let mut params = HashMap::new();
    params.insert("judul".into(), serde_json::json!(breakdown.title));
    params.insert("warna_utama".into(), serde_json::json!(accent_hex));
    params.insert("video_md_id".into(), serde_json::json!(breakdown.id));

    session.add_layer(Layer {
        id: Uuid::new_v4().to_string(),
        name: format!("Remake Engine ({})", breakdown.remake_style),
        kind: LayerKind::Motion,
        from_frame: 0,
        duration_frames: total_frames,
        z_index: 1,
        speed: 1.0,
        trim_start_frames: 0,
        visible: true,
        locked: false,
        transform: Transform {
            width: 1.0,
            height: 1.0,
            ..Transform::default()
        },
        asset_id: None,
        media_path: None,
        text: Some(breakdown.title.clone()),
        text_style: None,
        shape_kind: None,
        fill_color: Some(accent_hex.to_string()),
        motion_code: Some(format!("// template:{tpl_id} via VIDEO.md")),
        template_id: Some(tpl_id.to_string()),
        template_params: params,
        transition_in: Some("fade".into()),
        transition_out: None,
        effect: None,
        audio_effects: AudioEffects::default(),
        keyframes: Vec::new(),
    });

    // Timed shot overlay layers + VIDEO.md review cues for every shot
    for shot in &breakdown.shots {
        let from = (shot.start_sec * fps as f64).round() as u32;
        let end = (shot.end_sec * fps as f64).round().max((from + 15) as f64) as u32;
        let dur = end.saturating_sub(from).max(15);

        let text_color = if bg_hex == "#F5EFE6" || bg_hex == "#F8FAFC" {
            "#0E2928".to_string()
        } else {
            "#FFFFFF".to_string()
        };

        let _ = session.add_text(
            &shot.overlay_text,
            from,
            dur,
            Some(TextStyle {
                color: text_color,
                font_size: if shot.index == 1 { 62.0 } else { 48.0 },
                animation: "fade-up".into(),
                ..TextStyle::default()
            }),
        );

        let _ = session.add_review_note(
            from,
            "VIDEO.md",
            &format!(
                "Shot #{} [{}] • Kamera: {} • SFX: {}",
                shot.index,
                shot.production_class.code(),
                shot.camera_motion,
                shot.sfx_cue
            ),
        );
    }

    session.project
}

/// Exports any existing CodeReel `Project` into open `VIDEO.md` breakdown format.
pub fn export_project_to_video_md(project: &Project) -> String {
    let fps = project.fps.max(1) as f64;
    let dur_sec = project.duration_frames as f64 / fps;
    let mut md = String::new();
    md.push_str("---\n");
    md.push_str("spec: VIDEO.md/1.0 (CodeReel Export)\n");
    md.push_str(&format!("title: \"{}\"\n", project.name.replace('"', "'")));
    md.push_str(&format!("aspect: \"{}\"\n", project.aspect_ratio.as_str()));
    md.push_str(&format!("resolution: \"{}x{}\"\n", project.width, project.height));
    md.push_str(&format!("fps: {}\n", project.fps));
    md.push_str(&format!("duration_sec: {:.2}\n", dur_sec));
    md.push_str("made_mix: \"code_motion:100%\"\n");
    md.push_str("---\n\n");
    md.push_str(&format!("# VIDEO.md — {}\n\n", project.name));
    md.push_str("## Lapisan & Shot Timeline\n");
    md.push_str("| # | Waktu | Jenis | Nama / Teks | Template / Kode |\n");
    md.push_str("| :--- | :--- | :--- | :--- | :--- |\n");
    for (idx, layer) in project.layers.iter().enumerate() {
        let s = layer.from_frame as f64 / fps;
        let e = (layer.from_frame + layer.duration_frames) as f64 / fps;
        let label = layer.text.as_deref().unwrap_or(&layer.name);
        let tpl = layer.template_id.as_deref().unwrap_or("-");
        md.push_str(&format!(
            "| #{} | {:.2}s–{:.2}s | `{:?}` | {} | `{}` |\n",
            idx + 1,
            s,
            e,
            layer.kind,
            label.replace('|', "/"),
            tpl
        ));
    }
    if !project.review_notes.is_empty() {
        md.push_str("\n## Catatan & Arahan Shot\n");
        for n in &project.review_notes {
            md.push_str(&format!("- [f{}] {}\n", n.frame, n.text));
        }
    }
    md
}
