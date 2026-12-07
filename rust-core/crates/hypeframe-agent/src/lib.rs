//! HypeFrame AI Agent Orchestrator:
//! - Complete catalog of HypeFrame's ~65 structured video-editing tools
//! - Per-tool permission policy (`auto` | `ask_first` | `denied`)
//! - Brand Kit + Active Skills + Memory system prompt injection
//! - Multi-turn tool execution loop & budget logging

use chrono::Utc;
use hypeframe_config::{builtin_media_providers, AppError, AppResult, SecretStore};
use hypeframe_core::*;
use hypeframe_net::audio_gen::AudioStudioClient;
use hypeframe_net::{LlmClient, LlmMessage, LlmToolSpec, StockMediaClient, WebReachClient};
use hypeframe_storage::{
    AssetRecord, BudgetLogRecord, ChatMessageRecord, ClipSourceRecord, Database, ProjectRecord,
    SkillFileRecord, SkillRecord,
};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::sync::{Arc, RwLock};
use uuid::Uuid;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ToolExecutionOutcome {
    pub tool_name: String,
    pub ok: bool,
    pub requires_approval: bool,
    pub result_json: serde_json::Value,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AgentTurnResult {
    pub reply_text: String,
    pub executed_tools: Vec<ToolExecutionOutcome>,
    pub provider: String,
    pub model: String,
    pub total_tokens: i64,
    pub estimated_usd: f64,
}

/// Complete registry of all HypeFrame v0.34 AI & MCP video-editing tools.
pub fn all_video_tools() -> Vec<LlmToolSpec> {
    let tools: &[(&str, &str)] = &[
        ("list_skills", "Daftar semua skill pembuatan video yang tersedia dan status aktifnya."),
        ("use_skill", "Baca isi lengkap instruksi sebuah skill video."),
        ("list_skill_files", "Daftar berkas lampiran di dalam sebuah paket skill."),
        ("read_skill_file", "Baca isi berkas tertentu dari paket skill."),
        ("import_skill_files", "Tambahkan berkas instruksi baru ke dalam paket skill."),
        ("get_memory", "Baca memori preferensi pengguna yang tersimpan."),
        ("save_memory", "Simpan preferensi pengguna ke memori permanen."),
        ("resume_last_project", "Buka kembali proyek video yang terakhir dikerjakan."),
        ("list_projects", "Daftar seluruh proyek video lokal di perangkat."),
        ("open_project", "Buka proyek video berdasarkan ID."),
        ("create_project", "Buat proyek video baru dengan rasio, FPS, dan durasi."),
        ("get_timeline_summary", "Ringkasan struktur timeline, lapisan visual, audio, dan penanda."),
        ("validate_project", "Periksa kelayakan proyek (resolusi genap, durasi, lapisan kosong)."),
        ("set_duration", "Ubah total durasi proyek dalam frame atau detik."),
        ("set_background", "Ubah warna latar belakang kanvas proyek (hex #RRGGBB)."),
        ("set_aspect_ratio", "Ubah rasio aspek proyek (9:16, 16:9, 1:1, 4:5)."),
        ("import_media", "Impor berkas media lokal ke proyek aktif."),
        ("add_audio", "Tambahkan trek audio/musik/VO ke timeline."),
        ("add_text", "Tambahkan lapisan teks dengan gaya huruf, warna, dan animasi."),
        ("add_image", "Tambahkan lapisan gambar ke timeline."),
        ("add_video", "Tambahkan lapisan video ke timeline."),
        ("add_shape", "Tambahkan lapisan bentuk vektor (rect, circle, progress_bar, badge)."),
        ("update_layer", "Perbarui properti lapisan (teks, warna, posisi, skala, rotasi, opasitas)."),
        ("move_layer", "Geser posisi mulai (from_frame) lapisan pada timeline."),
        ("reorder_layer", "Ubah urutan tumpukan (z_index) lapisan."),
        ("delete_layer", "Hapus lapisan tertentu dari timeline."),
        ("trim_clip", "Potong awal/durasi klip pada timeline."),
        ("split_clip", "Belah satu klip menjadi dua pada frame tertentu."),
        ("duplicate_layer", "Duplikasi lapisan yang dipilih."),
        ("set_speed", "Ubah kecepatan putar klip (0.1x sampai 8.0x)."),
        ("set_audio_effects", "Atur volume, fade in/out, mute, pitch, dan EQ audio."),
        ("set_keyframe", "Tambahkan atau ubah keyframe animasi untuk properti lapisan."),
        ("clear_keyframes", "Hapus keyframe pada lapisan."),
        ("align_layers", "Ratakan beberapa lapisan (left, right, top, bottom, center)."),
        ("batch_edit", "Jalankan beberapa aksi edit timeline secara berurutan."),
        ("get_job_status", "Cek status pekerjaan latar belakang."),
        ("preview_frame", "Minta pratinjau kanvas pada frame tertentu."),
        ("preview_range", "Minta pratinjau rentang frame."),
        ("snapshot", "Ambil snapshot status proyek saat ini."),
        ("preview_motion", "Pratinjau kode animasi motion (GSAP/Three.js)."),
        ("create_motion", "Tambahkan lapisan motion prosedural ke proyek."),
        ("get_motion_code", "Baca kode motion pada lapisan tertentu."),
        ("set_motion_library", "Pilih pustaka motion default (gsap, three, lottie)."),
        ("preview_audio", "Pratinjau trek audio/SFX."),
        ("create_audio", "Buat lapisan audio sintetis/VO baru."),
        ("list_video_templates", "Cari dan tampilkan daftar 287 template video bawaan."),
        ("get_video_template", "Baca detail & parameter remix sebuah template."),
        ("use_video_template", "Terapkan template ke proyek baru dengan parameter kustom."),
        ("make_presenter_video", "Buat proyek presenter dengan media & poin teks kinetik."),
        ("list_style_guides", "Daftar panduan gaya visual bawaan."),
        ("get_style_guide", "Baca detail palet warna dan aturan panduan gaya."),
        ("list_media_providers", "Daftar penyedia AI media (Google AI Studio TTS/Image/Video, Google Flow / Lyria Music BGM, ElevenLabs VO/SFX, OpenAI, fal.ai, Atlas Cloud)."),
        ("generate_media", "Buat aset gambar/video/VO/musik via penyedia AI media."),
        ("generate_voiceover", "Buat narasi Voiceover (VO) via Google AI Studio TTS (Gemini TTS) atau ElevenLabs, lalu opsional langsung tambahkan ke trek audio timeline."),
        ("generate_music_bgm", "Buat BGM/musik latar via Google Flow / Lyria Music atau efek suara (SFX) via ElevenLabs, lalu opsional langsung tambahkan ke trek audio timeline."),
        ("export_motion_md", "Ekspor spesifikasi proyek ke format dokumen motion.md."),
        ("compare_video", "Bandingkan metadata proyek dengan video referensi."),
        ("get_brand_kit", "Baca Identitas Merek (nama, warna, font, logo, nada suara)."),
        ("use_brand_logo", "Tambahkan logo dari Identitas Merek ke proyek."),
        ("get_review_notes", "Daftar catatan tinjauan pada timeline."),
        ("resolve_review_note", "Tandai catatan tinjauan sebagai selesai."),
        ("propose_concepts", "Ajukan beberapa konsep/sudut pandang video kepada pengguna."),
        ("view_chat_attachment", "Inspeksi lampiran foto atau video yang dikirim pengguna di obrolan."),
        ("read_link", "Baca teks halaman web publik lewat Jina Reader."),
        ("search_sources", "Cari sumber referensi di GitHub, Hacker News, Wikipedia, atau V2EX."),
        ("set_production_plan", "Simpan rencana produksi bertahap pada proyek."),
        ("request_approval", "Minta persetujuan pengguna sebelum langkah besar."),
        ("check_video_quality", "Jalankan cek kualitas proyek sebelum/sesudah render."),
        ("search_stock_media", "Cari media bebas pakai di NASA, Wikimedia, Internet Archive, Openverse, Pexels, Pixabay."),
        ("estimate_render", "Hitung estimasi ukuran berkas dan lama render MP4."),
        ("render_video", "Mulai permintaan render hardware MP4 (MediaCodec)."),
        ("get_render_status", "Cek status dan riwayat render proyek."),
        ("cancel_render", "Batalkan pekerjaan render yang sedang berjalan."),
        ("list_clip_sources", "Daftar sumber video untuk fitur Klip Otomatis."),
        ("add_clip_source", "Tambahkan tautan YouTube atau berkas video sebagai sumber Klip Otomatis."),
        ("get_clip_transcript", "Ambil transkrip dari sumber Klip Otomatis."),
        ("propose_clips", "Usulkan potongan klip viral terbaik dari transkrip sumber."),
        ("create_clips", "Ubah usulan klip terpilih menjadi proyek video 9:16 lengkap dengan subtitle."),
        ("bedah_video_md", "Bedah video referensi shot-by-shot ala rea-video ke format terbuka VIDEO.md (11 klasifikasi produksi + rencana remake) dan opsional buat proyeknya."),
        ("export_video_md", "Ekspor timeline proyek aktif menjadi dokumen terbuka VIDEO.md lengkap dengan daftar shot dan catatan."),
    ];

    tools
        .iter()
        .map(|(name, desc)| LlmToolSpec {
            name: (*name).to_string(),
            description: (*desc).to_string(),
            parameters: tool_parameters_schema(name),
        })
        .collect()
}

fn tool_parameters_schema(name: &str) -> serde_json::Value {
    let props = match name {
        "use_skill" => serde_json::json!({
            "id": { "type": "string", "description": "ID atau nama skill." }
        }),
        "list_skill_files" => serde_json::json!({
            "skill_id": { "type": "string", "description": "ID skill." }
        }),
        "read_skill_file" => serde_json::json!({
            "skill_id": { "type": "string", "description": "ID skill." },
            "path": { "type": "string", "description": "Path berkas di dalam skill." }
        }),
        "import_skill_files" => serde_json::json!({
            "skill_id": { "type": "string", "description": "ID skill tujuan." },
            "path": { "type": "string", "description": "Nama berkas." },
            "content": { "type": "string", "description": "Isi berkas markdown/teks." }
        }),
        "save_memory" => serde_json::json!({
            "key": { "type": "string", "description": "Nama kunci memori." },
            "value": { "type": "string", "description": "Nilai preferensi yang disimpan." }
        }),
        "open_project" | "resume_last_project" | "get_timeline_summary" | "snapshot"
        | "validate_project" | "check_video_quality" | "export_motion_md"
        | "export_video_md" | "use_brand_logo" | "get_review_notes" | "get_render_status" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional (default: proyek aktif)." }
        }),
        "create_project" => serde_json::json!({
            "name": { "type": "string", "description": "Nama proyek video." },
            "aspect_ratio": { "type": "string", "description": "Rasio aspek: 9:16, 16:9, 1:1, atau 4:5." },
            "fps": { "type": "integer", "description": "Frame per detik (default 30)." },
            "duration_sec": { "type": "integer", "description": "Durasi proyek dalam detik (default 15)." },
            "hd": { "type": "boolean", "description": "Resolusi HD 1080p (default true)." }
        }),
        "set_duration" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "seconds": { "type": "number", "description": "Durasi baru dalam detik." },
            "frames": { "type": "integer", "description": "Durasi baru dalam frame." }
        }),
        "set_background" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "color": { "type": "string", "description": "Warna hex latar belakang, mis. #092726." }
        }),
        "set_aspect_ratio" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "aspect_ratio": { "type": "string", "description": "Rasio aspek: 9:16, 16:9, 1:1, atau 4:5." },
            "hd": { "type": "boolean", "description": "Resolusi HD (default true)." }
        }),
        "add_text" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "text": { "type": "string", "description": "Isi teks yang ditampilkan." },
            "from_frame": { "type": "integer", "description": "Frame mulai (default 0)." },
            "duration_frames": { "type": "integer", "description": "Durasi dalam frame (default 90)." },
            "color": { "type": "string", "description": "Warna teks hex, mis. #FFFFFF." },
            "font_family": { "type": "string", "description": "Nama font." },
            "font_size": { "type": "number", "description": "Ukuran huruf." }
        }),
        "add_shape" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "shape": { "type": "string", "description": "Jenis bentuk: rect, circle, progress_bar, badge." },
            "color": { "type": "string", "description": "Warna hex, mis. #FFC83D." },
            "from_frame": { "type": "integer", "description": "Frame mulai (default 0)." },
            "duration_frames": { "type": "integer", "description": "Durasi dalam frame (default 90)." }
        }),
        "add_image" | "add_video" | "add_audio" | "import_media" | "create_audio" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "name": { "type": "string", "description": "Nama lapisan media." },
            "path": { "type": "string", "description": "Path lokal berkas media." },
            "from_frame": { "type": "integer", "description": "Frame mulai." },
            "duration_frames": { "type": "integer", "description": "Durasi dalam frame." }
        }),
        "update_layer" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan yang akan diubah." },
            "text": { "type": "string", "description": "Teks baru (jika lapisan teks)." },
            "color": { "type": "string", "description": "Warna hex baru." },
            "x": { "type": "number", "description": "Posisi horizontal 0.0-1.0." },
            "y": { "type": "number", "description": "Posisi vertikal 0.0-1.0." },
            "scale": { "type": "number", "description": "Skala ukuran." },
            "rotation": { "type": "number", "description": "Rotasi derajat." },
            "opacity": { "type": "number", "description": "Opasitas 0.0-1.0." },
            "font_size": { "type": "number", "description": "Ukuran huruf." }
        }),
        "move_layer" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "from_frame": { "type": "integer", "description": "Frame mulai baru." }
        }),
        "reorder_layer" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "z_index": { "type": "integer", "description": "Urutan tumpukan z_index." }
        }),
        "delete_layer" | "duplicate_layer" | "get_motion_code" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." }
        }),
        "trim_clip" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "trim_start_frames": { "type": "integer", "description": "Potong awal dalam frame." },
            "duration_frames": { "type": "integer", "description": "Durasi akhir dalam frame." }
        }),
        "split_clip" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "at_frame": { "type": "integer", "description": "Frame titik potong." }
        }),
        "set_speed" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "speed": { "type": "number", "description": "Kecepatan putar 0.1 - 8.0." }
        }),
        "set_audio_effects" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan audio." },
            "volume": { "type": "number", "description": "Volume 0.0 - 2.0." },
            "muted": { "type": "boolean", "description": "Bisukan trek audio." },
            "fade_in_frames": { "type": "integer", "description": "Durasi fade in (frame)." },
            "fade_out_frames": { "type": "integer", "description": "Durasi fade out (frame)." }
        }),
        "set_keyframe" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "frame": { "type": "integer", "description": "Nomor frame." },
            "property": { "type": "string", "description": "Properti: x, y, scale, rotation, opacity." },
            "value": { "type": "number", "description": "Nilai properti pada frame tersebut." },
            "easing": { "type": "string", "description": "Kurva easing: linear, ease-in, ease-out, ease-in-out." }
        }),
        "clear_keyframes" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_id": { "type": "string", "description": "ID lapisan." },
            "property": { "type": "string", "description": "Nama properti opsional." }
        }),
        "align_layers" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "layer_ids": { "type": "array", "items": { "type": "string" }, "description": "Daftar ID lapisan." },
            "alignment": { "type": "string", "description": "left, right, top, bottom, center." }
        }),
        "batch_edit" => serde_json::json!({
            "operations": {
                "type": "array",
                "description": "Daftar operasi edit berurutan.",
                "items": {
                    "type": "object",
                    "properties": {
                        "tool": { "type": "string", "description": "Nama alat yang dijalankan." },
                        "args": { "type": "string", "description": "JSON string argumen untuk alat." }
                    },
                    "required": ["tool"]
                }
            }
        }),
        "create_motion" | "preview_motion" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "name": { "type": "string", "description": "Nama adegan motion." },
            "code": { "type": "string", "description": "Kode animasi motion (GSAP/Three.js)." },
            "from_frame": { "type": "integer", "description": "Frame mulai." },
            "duration_frames": { "type": "integer", "description": "Durasi dalam frame." }
        }),
        "set_motion_library" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "library": { "type": "string", "description": "gsap, three, atau lottie." }
        }),
        "list_video_templates" => serde_json::json!({
            "query": { "type": "string", "description": "Kata kunci pencarian template." },
            "category": { "type": "string", "description": "Filter kategori opsional." }
        }),
        "get_video_template" | "get_style_guide" => serde_json::json!({
            "id": { "type": "string", "description": "ID template atau panduan gaya." }
        }),
        "use_video_template" | "make_presenter_video" => serde_json::json!({
            "template_id": { "type": "string", "description": "ID template yang dipakai." },
            "aspect_ratio": { "type": "string", "description": "Rasio aspek: 9:16, 16:9, 1:1." },
            "params": {
                "type": "object",
                "description": "Parameter remix kustom.",
                "properties": {
                    "title": { "type": "string", "description": "Judul utama." },
                    "subtitle": { "type": "string", "description": "Subjudul." },
                    "accent_color": { "type": "string", "description": "Warna aksen hex." }
                },
                "additionalProperties": true
            }
        }),
        "generate_voiceover" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "provider": { "type": "string", "description": "google_ai_studio atau elevenlabs." },
            "text": { "type": "string", "description": "Naskah voiceover." },
            "voice": { "type": "string", "description": "Nama/ID suara." },
            "style": { "type": "string", "description": "Gaya/emosi narasi." },
            "add_to_timeline": { "type": "boolean", "description": "Langsung tambahkan ke timeline." }
        }),
        "generate_music_bgm" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "provider": { "type": "string", "description": "google_flow_music atau elevenlabs_sfx." },
            "prompt": { "type": "string", "description": "Deskripsi musik atau SFX." },
            "duration_sec": { "type": "number", "description": "Durasi dalam detik." },
            "add_to_timeline": { "type": "boolean", "description": "Langsung tambahkan ke timeline." }
        }),
        "resolve_review_note" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "note_id": { "type": "string", "description": "ID catatan tinjauan." }
        }),
        "set_production_plan" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "title": { "type": "string", "description": "Judul rencana produksi." },
            "summary": { "type": "string", "description": "Ringkasan rencana." },
            "steps": { "type": "array", "items": { "type": "string" }, "description": "Langkah-langkah produksi." }
        }),
        "estimate_render" | "render_video" => serde_json::json!({
            "project_id": { "type": "string", "description": "ID proyek opsional." },
            "quality": { "type": "string", "description": "low, medium, atau high." }
        }),
        "search_stock_media" => serde_json::json!({
            "source": { "type": "string", "description": "openverse, nasa, wikimedia, archive, pexels, pixabay." },
            "query": { "type": "string", "description": "Kata kunci media." },
            "kind": { "type": "string", "description": "image, video, atau audio." }
        }),
        "read_link" => serde_json::json!({
            "url": { "type": "string", "description": "URL halaman web publik." }
        }),
        "search_sources" => serde_json::json!({
            "source": { "type": "string", "description": "wikipedia, github, hackernews, v2ex." },
            "query": { "type": "string", "description": "Kata kunci pencarian." }
        }),
        "add_clip_source" => serde_json::json!({
            "url": { "type": "string", "description": "URL YouTube atau path lokal." },
            "title": { "type": "string", "description": "Judul sumber klip." },
            "duration_sec": { "type": "number", "description": "Durasi video dalam detik." }
        }),
        "get_clip_transcript" | "create_clips" => serde_json::json!({
            "source_id": { "type": "string", "description": "ID sumber klip." }
        }),
        "propose_clips" => serde_json::json!({
            "source_id": { "type": "string", "description": "ID sumber klip." },
            "focus": { "type": "string", "description": "Topik atau momen fokus opsional." }
        }),
        "bedah_video_md" => serde_json::json!({
            "title": { "type": "string", "description": "Judul video referensi." },
            "source_ref": { "type": "string", "description": "URL atau path video." },
            "duration_sec": { "type": "integer", "description": "Durasi dalam detik." },
            "aspect_ratio": { "type": "string", "description": "Rasio aspek (default 9:16)." },
            "remake_style": { "type": "string", "description": "Gaya remake: shotcraft, papercraft, storytime, dll." },
            "notes": { "type": "string", "description": "Catatan/konteks video." },
            "create_project": { "type": "boolean", "description": "Langsung buat proyek remake." }
        }),
        "propose_concepts" | "request_approval" | "preview_frame" | "preview_range"
        | "preview_audio" | "get_job_status" | "cancel_render" | "compare_video"
        | "view_chat_attachment" | "generate_media" => serde_json::json!({
            "summary": { "type": "string", "description": "Ringkasan atau detail permintaan." }
        }),
        // Zero-arg listing/read tools
        _ => serde_json::json!({}),
    };

    serde_json::json!({
        "type": "object",
        "properties": props,
        "additionalProperties": true
    })
}

pub struct ToolDispatcher {
    db: Arc<Database>,
    templates: Arc<RwLock<TemplateCatalog>>,
    stock: Arc<StockMediaClient>,
    reach: Arc<WebReachClient>,
    secrets: Arc<dyn SecretStore>,
    active_project_id: Arc<RwLock<Option<String>>>,
    audio_studio: Option<Arc<AudioStudioClient>>,
    audio_output_dir: String,
}

impl ToolDispatcher {
    pub fn new(
        db: Arc<Database>,
        templates: Arc<RwLock<TemplateCatalog>>,
        stock: Arc<StockMediaClient>,
        reach: Arc<WebReachClient>,
        secrets: Arc<dyn SecretStore>,
        active_project_id: Arc<RwLock<Option<String>>>,
    ) -> Self {
        Self {
            db,
            templates,
            stock,
            reach,
            secrets,
            active_project_id,
            audio_studio: None,
            audio_output_dir: std::env::temp_dir().to_string_lossy().to_string(),
        }
    }

    pub fn with_audio_studio(
        mut self,
        audio_studio: Arc<AudioStudioClient>,
        output_dir: String,
    ) -> Self {
        self.audio_studio = Some(audio_studio);
        self.audio_output_dir = output_dir;
        self
    }

    /// Checks per-tool permission stored in SQLite (`auto`, `ask_first`, `denied`).
    pub fn permission_mode(&self, tool_name: &str) -> String {
        let perms = self.db.list_tool_permissions().unwrap_or_default();
        if let Some((_, mode)) = perms.into_iter().find(|(k, _)| k == tool_name) {
            return mode;
        }
        // Destructive or external spend tools default to ask_first; read/edit default to auto
        match tool_name {
            "delete_layer" | "generate_media" | "render_video" => "ask_first".to_string(),
            _ => "auto".to_string(),
        }
    }

    pub async fn execute_tool(
        &self,
        tool_name: &str,
        args: &serde_json::Value,
        bypass_approval: bool,
    ) -> ToolExecutionOutcome {
        let mode = self.permission_mode(tool_name);
        if mode == "denied" {
            return ToolExecutionOutcome {
                tool_name: tool_name.to_string(),
                ok: false,
                requires_approval: false,
                result_json: serde_json::json!({ "error": "Alat dinonaktifkan oleh kebijakan Izin Alat AI." }),
            };
        }
        if mode == "ask_first" && !bypass_approval {
            return ToolExecutionOutcome {
                tool_name: tool_name.to_string(),
                ok: false,
                requires_approval: true,
                result_json: serde_json::json!({
                    "requires_approval": true,
                    "tool": tool_name,
                    "args": args,
                    "message": format!("Konfirmasi diperlukan sebelum menjalankan '{tool_name}'.")
                }),
            };
        }

        match self.dispatch_inner(tool_name, args).await {
            Ok(val) => ToolExecutionOutcome {
                tool_name: tool_name.to_string(),
                ok: true,
                requires_approval: false,
                result_json: val,
            },
            Err(e) => ToolExecutionOutcome {
                tool_name: tool_name.to_string(),
                ok: false,
                requires_approval: false,
                result_json: serde_json::json!({ "error": e.user_message(), "code": e.code() }),
            },
        }
    }

    fn load_active_project(&self, args: &serde_json::Value) -> AppResult<Project> {
        let pid = args
            .get("project_id")
            .and_then(|v| v.as_str())
            .map(|s| s.to_string())
            .or_else(|| self.active_project_id.read().ok().and_then(|g| g.clone()));
        let rec = match pid {
            Some(id) => self
                .db
                .get_project(&id)?
                .ok_or_else(|| AppError::NotFound(format!("Proyek '{id}'")))?,
            None => self
                .db
                .list_projects()?
                .into_iter()
                .next()
                .ok_or_else(|| AppError::NotFound("Belum ada proyek aktif. Buat proyek terlebih dahulu.".into()))?,
        };
        serde_json::from_str(&rec.project_json).map_err(|e| AppError::Serialization(e.to_string()))
    }

    fn save_project(&self, p: &Project) -> AppResult<()> {
        let json = serde_json::to_string(p).map_err(|e| AppError::Serialization(e.to_string()))?;
        let rec = ProjectRecord {
            id: p.id.clone(),
            name: p.name.clone(),
            width: p.width,
            height: p.height,
            fps: p.fps,
            duration_frames: p.duration_frames,
            background: p.background.clone(),
            aspect_ratio: p.aspect_ratio.as_str().to_string(),
            caption: p.caption.clone(),
            thumbnail_path: None,
            project_json: json,
            created_at: p.created_at,
            updated_at: Utc::now().timestamp(),
        };
        self.db.upsert_project(&rec)?;
        if let Ok(mut g) = self.active_project_id.write() {
            *g = Some(p.id.clone());
        }
        Ok(())
    }

    async fn dispatch_inner(
        &self,
        tool_name: &str,
        args: &serde_json::Value,
    ) -> AppResult<serde_json::Value> {
        match tool_name {
            "list_projects" => {
                let list = self.db.list_projects()?;
                let summary: Vec<_> = list
                    .iter()
                    .map(|p| {
                        serde_json::json!({
                            "id": p.id, "name": p.name, "aspect": p.aspect_ratio,
                            "fps": p.fps, "duration_frames": p.duration_frames, "updated_at": p.updated_at
                        })
                    })
                    .collect();
                Ok(serde_json::json!({ "projects": summary }))
            }
            "create_project" => {
                let name = args.get("name").and_then(|v| v.as_str()).unwrap_or("Proyek Baru");
                let aspect = AspectRatio::from_str_loose(
                    args.get("aspect_ratio").and_then(|v| v.as_str()).unwrap_or("9:16"),
                );
                let fps = args.get("fps").and_then(|v| v.as_u64()).unwrap_or(30) as u32;
                let dur = args.get("duration_sec").and_then(|v| v.as_u64()).unwrap_or(15) as u32;
                let hd = args.get("hd").and_then(|v| v.as_bool()).unwrap_or(true);
                let p = Project::new(name, aspect, fps, dur, hd);
                self.save_project(&p)?;
                Ok(serde_json::json!({ "project": timeline_summary(&p) }))
            }
            "open_project" | "resume_last_project" => {
                let p = self.load_active_project(args)?;
                if let Ok(mut g) = self.active_project_id.write() {
                    *g = Some(p.id.clone());
                }
                Ok(serde_json::json!({ "project": timeline_summary(&p) }))
            }
            "get_timeline_summary" | "snapshot" => {
                let p = self.load_active_project(args)?;
                Ok(timeline_summary(&p))
            }
            "validate_project" | "check_video_quality" => {
                let p = self.load_active_project(args)?;
                let issues = validate_project(&p);
                Ok(serde_json::json!({
                    "valid": issues.iter().all(|i| i.severity != "error"),
                    "issues": issues
                }))
            }
            "set_duration" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let frames = if let Some(f) = args.get("frames").and_then(|v| v.as_u64()) {
                    f as u32
                } else {
                    let sec = args.get("seconds").and_then(|v| v.as_f64()).unwrap_or(15.0);
                    (sec * s.project.fps as f64).round().max(1.0) as u32
                };
                s.set_duration_frames(frames)?;
                self.save_project(&s.project)?;
                Ok(timeline_summary(&s.project))
            }
            "set_background" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let color = args.get("color").and_then(|v| v.as_str()).unwrap_or("#14122B");
                s.set_background(color)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "background": s.project.background }))
            }
            "set_aspect_ratio" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let ratio = AspectRatio::from_str_loose(
                    args.get("aspect_ratio").and_then(|v| v.as_str()).unwrap_or("9:16"),
                );
                let hd = args.get("hd").and_then(|v| v.as_bool()).unwrap_or(true);
                s.set_aspect_ratio(ratio, hd);
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "width": s.project.width, "height": s.project.height, "aspect_ratio": ratio.as_str() }))
            }
            "add_text" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let text = args.get("text").and_then(|v| v.as_str()).unwrap_or("Teks Baru");
                let from = args.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = args.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(90) as u32;
                let mut style = TextStyle::default();
                if let Some(c) = args.get("color").and_then(|v| v.as_str()) {
                    style.color = c.to_string();
                }
                if let Some(f) = args.get("font_family").and_then(|v| v.as_str()) {
                    style.font_family = f.to_string();
                }
                if let Some(sz) = args.get("font_size").and_then(|v| v.as_f64()) {
                    style.font_size = sz;
                }
                let layer = s.add_text(text, from, dur, Some(style))?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "add_shape" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let shape = args.get("shape").and_then(|v| v.as_str()).unwrap_or("rect");
                let color = args.get("color").and_then(|v| v.as_str()).unwrap_or("#FFC83D");
                let from = args.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = args.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(90) as u32;
                let layer = s.add_shape(shape, color, from, dur);
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "add_image" | "add_video" | "add_audio" | "import_media" | "create_audio" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let kind = match tool_name {
                    "add_video" => LayerKind::Video,
                    "add_audio" | "create_audio" => LayerKind::Audio,
                    _ => LayerKind::Image,
                };
                let path = args.get("path").and_then(|v| v.as_str()).unwrap_or("");
                let name = args.get("name").and_then(|v| v.as_str()).unwrap_or("Media");
                let from = args.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = args.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(150) as u32;
                let asset_id = Uuid::new_v4().to_string();
                let _ = self.db.insert_asset(&AssetRecord {
                    id: asset_id.clone(),
                    project_id: Some(s.project.id.clone()),
                    kind: format!("{kind:?}").to_lowercase(),
                    name: name.to_string(),
                    mime_type: "application/octet-stream".into(),
                    file_path: path.to_string(),
                    size_bytes: 0,
                    duration_ms: None,
                    width: None,
                    height: None,
                    source: "ai_tool".into(),
                    credit: None,
                    created_at: Utc::now().timestamp(),
                });
                let layer = s.add_media_layer(kind, name, path, Some(asset_id), from, dur);
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "update_layer" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let layer = s.update_layer_patch(id, args)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "move_layer" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let from = args.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let layer = s.move_layer(id, from)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "reorder_layer" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let z = args.get("z_index").and_then(|v| v.as_i64()).unwrap_or(1) as i32;
                let layer = s.reorder_layer(id, z)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "delete_layer" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                s.delete_layer(id)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "deleted": id }))
            }
            "trim_clip" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let ts = args.get("trim_start_frames").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = args.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(60) as u32;
                let layer = s.trim_clip(id, ts, dur)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "split_clip" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let at = args.get("at_frame").and_then(|v| v.as_u64()).unwrap_or(30) as u32;
                let (l, r) = s.split_clip(id, at)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "left": l, "right": r }))
            }
            "duplicate_layer" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let copy = s.duplicate_layer(id)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": copy }))
            }
            "set_speed" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let spd = args.get("speed").and_then(|v| v.as_f64()).unwrap_or(1.0);
                let layer = s.set_speed(id, spd)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "set_audio_effects" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let fx: AudioEffects = serde_json::from_value(args.clone()).unwrap_or_default();
                let layer = s.set_audio_effects(id, fx)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "set_keyframe" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let kf = Keyframe {
                    frame: args.get("frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32,
                    property: args.get("property").and_then(|v| v.as_str()).unwrap_or("opacity").into(),
                    value: args.get("value").and_then(|v| v.as_f64()).unwrap_or(1.0),
                    easing: args.get("easing").and_then(|v| v.as_str()).unwrap_or("ease-out").into(),
                };
                let layer = s.set_keyframe(id, kf)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "clear_keyframes" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("layer_id").and_then(|v| v.as_str()).ok_or_else(|| AppError::InvalidInput("layer_id wajib diisi".into()))?;
                let prop = args.get("property").and_then(|v| v.as_str());
                let layer = s.clear_keyframes(id, prop)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": layer }))
            }
            "align_layers" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let ids: Vec<String> = args
                    .get("layer_ids")
                    .and_then(|v| v.as_array())
                    .map(|a| a.iter().filter_map(|x| x.as_str().map(|s| s.to_string())).collect())
                    .unwrap_or_default();
                let align = args.get("alignment").and_then(|v| v.as_str()).unwrap_or("center");
                let count = s.align_layers(&ids, align)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "aligned": count }))
            }
            "batch_edit" => {
                let mut results = Vec::new();
                if let Some(ops) = args.get("operations").and_then(|v| v.as_array()) {
                    for op in ops {
                        let name = op.get("tool").and_then(|v| v.as_str()).unwrap_or("");
                        let op_args = match op.get("args") {
                            Some(serde_json::Value::String(s)) => {
                                serde_json::from_str(s).unwrap_or_else(|_| serde_json::json!({}))
                            }
                            Some(v) => v.clone(),
                            None => serde_json::json!({}),
                        };
                        if !name.is_empty() && name != "batch_edit" {
                            let res = Box::pin(self.dispatch_inner(name, &op_args)).await;
                            results.push(serde_json::json!({
                                "tool": name,
                                "ok": res.is_ok(),
                                "result": res.unwrap_or_else(|e| serde_json::json!({"error": e.user_message()}))
                            }));
                        }
                    }
                }
                Ok(serde_json::json!({ "results": results }))
            }
            "create_motion" | "preview_motion" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let code = args.get("code").and_then(|v| v.as_str()).unwrap_or("// GSAP motion");
                let name = args.get("name").and_then(|v| v.as_str()).unwrap_or("Adegan Motion");
                let from = args.get("from_frame").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
                let dur = args.get("duration_frames").and_then(|v| v.as_u64()).unwrap_or(150) as u32;
                let mut l = s.add_media_layer(LayerKind::Motion, name, "", None, from, dur);
                l.motion_code = Some(code.to_string());
                let _ = s.update_layer_patch(&l.id, &serde_json::json!({ "motion_code": code }));
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer_id": l.id, "status": "motion_ready" }))
            }
            "get_motion_code" => {
                let p = self.load_active_project(args)?;
                let id = args.get("layer_id").and_then(|v| v.as_str()).unwrap_or("");
                let code = p
                    .layers
                    .iter()
                    .find(|l| l.id == id || l.kind == LayerKind::Motion)
                    .and_then(|l| l.motion_code.clone())
                    .unwrap_or_default();
                Ok(serde_json::json!({ "code": code }))
            }
            "set_motion_library" => {
                let mut p = self.load_active_project(args)?;
                p.motion_library = args.get("library").and_then(|v| v.as_str()).unwrap_or("gsap").into();
                self.save_project(&p)?;
                Ok(serde_json::json!({ "motion_library": p.motion_library }))
            }
            "list_video_templates" => {
                let q = args.get("query").and_then(|v| v.as_str()).unwrap_or("");
                let cat = args.get("category").and_then(|v| v.as_str());
                let guard = self.templates.read().map_err(|_| AppError::Internal("Template lock poisoned".into()))?;
                let found: Vec<_> = guard.search(q, cat).into_iter().take(25).collect();
                Ok(serde_json::json!({ "total": guard.len(), "items": found }))
            }
            "get_video_template" => {
                let id = args.get("id").and_then(|v| v.as_str()).unwrap_or("");
                let guard = self.templates.read().map_err(|_| AppError::Internal("Template lock poisoned".into()))?;
                let tpl = guard.get(id).cloned().ok_or_else(|| AppError::NotFound(format!("Template '{id}'")))?;
                Ok(serde_json::json!({ "template": tpl }))
            }
            "use_video_template" | "make_presenter_video" => {
                let id = args.get("template_id").and_then(|v| v.as_str()).unwrap_or("pr-kinetik");
                let params: HashMap<String, serde_json::Value> = args
                    .get("params")
                    .and_then(|v| serde_json::from_value(v.clone()).ok())
                    .unwrap_or_default();
                let aspect = AspectRatio::from_str_loose(
                    args.get("aspect_ratio").and_then(|v| v.as_str()).unwrap_or("9:16"),
                );
                let proj = {
                    let guard = self.templates.read().map_err(|_| AppError::Internal("Template lock poisoned".into()))?;
                    guard.instantiate_project(id, params, aspect)?
                };
                self.save_project(&proj)?;
                Ok(serde_json::json!({ "project": timeline_summary(&proj) }))
            }
            "list_style_guides" => Ok(serde_json::json!({ "guides": builtin_style_guides() })),
            "get_style_guide" => {
                let id = args.get("id").and_then(|v| v.as_str()).unwrap_or("");
                let g = builtin_style_guides()
                    .into_iter()
                    .find(|x| x.id == id)
                    .ok_or_else(|| AppError::NotFound(format!("Panduan gaya '{id}'")))?;
                Ok(serde_json::json!({ "guide": g }))
            }
            "list_media_providers" => Ok(serde_json::json!({ "providers": builtin_media_providers() })),
            "export_motion_md" => {
                let p = self.load_active_project(args)?;
                Ok(serde_json::json!({ "markdown": export_motion_md(&p) }))
            }
            "get_brand_kit" => {
                let bk = self.db.get_brand_kit()?;
                Ok(serde_json::json!({ "brand_kit": bk }))
            }
            "use_brand_logo" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let bk = self.db.get_brand_kit()?;
                let name = if bk.brand_name.is_empty() { "Logo Merek" } else { &bk.brand_name };
                let l = s.add_text(name, 0, s.project.duration_frames, None)?;
                let _ = s.update_layer_patch(&l.id, &serde_json::json!({ "x": 0.18, "y": 0.08, "font_size": 32.0 }));
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "layer": l }))
            }
            "get_review_notes" => {
                let p = self.load_active_project(args)?;
                Ok(serde_json::json!({ "notes": p.review_notes }))
            }
            "resolve_review_note" => {
                let p = self.load_active_project(args)?;
                let mut s = TimelineSession::new(p);
                let id = args.get("note_id").and_then(|v| v.as_str()).unwrap_or("");
                let note = s.resolve_review_note(id)?;
                self.save_project(&s.project)?;
                Ok(serde_json::json!({ "note": note }))
            }
            "set_production_plan" => {
                let mut p = self.load_active_project(args)?;
                let steps: Vec<String> = args
                    .get("steps")
                    .and_then(|v| v.as_array())
                    .map(|a| a.iter().filter_map(|x| x.as_str().map(|s| s.to_string())).collect())
                    .unwrap_or_default();
                p.production_plan = Some(ProductionPlan {
                    title: args.get("title").and_then(|v| v.as_str()).unwrap_or("Rencana Produksi").into(),
                    summary: args.get("summary").and_then(|v| v.as_str()).unwrap_or("").into(),
                    steps,
                    approved: false,
                });
                self.save_project(&p)?;
                Ok(serde_json::json!({ "production_plan": p.production_plan }))
            }
            "list_skills" => Ok(serde_json::json!({ "skills": self.db.list_skills()? })),
            "use_skill" => {
                let id = args.get("id").and_then(|v| v.as_str()).unwrap_or("");
                let sk = self
                    .db
                    .list_skills()?
                    .into_iter()
                    .find(|s| s.id == id || s.name.eq_ignore_ascii_case(id))
                    .ok_or_else(|| AppError::NotFound(format!("Skill '{id}'")))?;
                Ok(serde_json::json!({ "skill": sk }))
            }
            "list_skill_files" => {
                let id = args.get("skill_id").and_then(|v| v.as_str()).unwrap_or("");
                Ok(serde_json::json!({ "files": self.db.list_skill_files(id)? }))
            }
            "read_skill_file" => {
                let sid = args.get("skill_id").and_then(|v| v.as_str()).unwrap_or("");
                let path = args.get("path").and_then(|v| v.as_str()).unwrap_or("");
                let f = self
                    .db
                    .list_skill_files(sid)?
                    .into_iter()
                    .find(|x| x.path == path)
                    .ok_or_else(|| AppError::NotFound(format!("Berkas skill '{path}'")))?;
                Ok(serde_json::json!({ "file": f }))
            }
            "import_skill_files" => {
                let sid = args.get("skill_id").and_then(|v| v.as_str()).unwrap_or("custom");
                let path = args.get("path").and_then(|v| v.as_str()).unwrap_or("panduan.md");
                let content = args.get("content").and_then(|v| v.as_str()).unwrap_or("");
                self.db.upsert_skill_file(&SkillFileRecord {
                    id: Uuid::new_v4().to_string(),
                    skill_id: sid.to_string(),
                    path: path.to_string(),
                    content: content.to_string(),
                    mime_type: "text/markdown".into(),
                })?;
                Ok(serde_json::json!({ "imported": path }))
            }
            "get_memory" => Ok(serde_json::json!({ "memories": self.db.list_memories()? })),
            "save_memory" => {
                let k = args.get("key").and_then(|v| v.as_str()).unwrap_or("catatan");
                let v = args.get("value").and_then(|v| v.as_str()).unwrap_or("");
                self.db.save_memory(k, v)?;
                Ok(serde_json::json!({ "saved": k }))
            }
            "estimate_render" => {
                let p = self.load_active_project(args)?;
                let q = args.get("quality").and_then(|v| v.as_str()).unwrap_or("medium");
                Ok(serde_json::json!({ "estimate": estimate_render(&p, q) }))
            }
            "render_video" => {
                let p = self.load_active_project(args)?;
                let q = args.get("quality").and_then(|v| v.as_str()).unwrap_or("medium");
                let est = estimate_render(&p, q);
                Ok(serde_json::json!({
                    "queued": true,
                    "project_id": p.id,
                    "quality": q,
                    "estimate": est,
                    "message": "Permintaan render diteruskan ke HardwareVideoEncoder (MediaCodec AVC/AAC)."
                }))
            }
            "get_render_status" => {
                let p = self.load_active_project(args)?;
                Ok(serde_json::json!({ "renders": self.db.list_renders(&p.id)? }))
            }
            "search_stock_media" => {
                let source = args.get("source").and_then(|v| v.as_str()).unwrap_or("openverse");
                let query = args.get("query").and_then(|v| v.as_str()).unwrap_or("nature");
                let kind = args.get("kind").and_then(|v| v.as_str()).unwrap_or("image");
                let items = self.stock.search(source, query, kind, 10).await?;
                Ok(serde_json::json!({ "items": items }))
            }
            "read_link" => {
                let url = args.get("url").and_then(|v| v.as_str()).unwrap_or("");
                let content = self.reach.read_link(url).await?;
                Ok(serde_json::json!({ "url": url, "content": content }))
            }
            "search_sources" => {
                let source = args.get("source").and_then(|v| v.as_str()).unwrap_or("wikipedia");
                let query = args.get("query").and_then(|v| v.as_str()).unwrap_or("");
                let results = self.reach.search_sources(source, query, 8).await?;
                Ok(serde_json::json!({ "results": results }))
            }
            "list_clip_sources" => Ok(serde_json::json!({ "sources": self.db.list_clip_sources()? })),
            "add_clip_source" => {
                let url = args.get("url").and_then(|v| v.as_str()).unwrap_or("");
                let meta = self.reach.youtube_oembed(url).await.unwrap_or(hypeframe_net::YouTubeMetadata {
                    video_id: Uuid::new_v4().to_string(),
                    title: args.get("title").and_then(|v| v.as_str()).unwrap_or("Sumber Video").into(),
                    author: "Lokal".into(),
                    thumbnail_url: String::new(),
                });
                let rec = ClipSourceRecord {
                    id: Uuid::new_v4().to_string(),
                    url: url.to_string(),
                    title: meta.title,
                    source_type: if extract_youtube_id(url).is_some() { "youtube" } else { "local" }.into(),
                    local_path: args.get("local_path").and_then(|v| v.as_str()).map(|s| s.to_string()),
                    duration_sec: args.get("duration_sec").and_then(|v| v.as_f64()).unwrap_or(60.0),
                    thumbnail_url: Some(meta.thumbnail_url),
                    transcript_json: "[]".into(),
                    proposals_json: "[]".into(),
                    caption_style_json: serde_json::to_string(&CaptionStyle::default()).unwrap_or_default(),
                    created_at: Utc::now().timestamp(),
                };
                self.db.upsert_clip_source(&rec)?;
                Ok(serde_json::json!({ "source": rec }))
            }
            "get_clip_transcript" => {
                let id = args.get("source_id").and_then(|v| v.as_str()).unwrap_or("");
                let src = self.db.get_clip_source(id)?.ok_or_else(|| AppError::NotFound(format!("Sumber klip '{id}'")))?;
                let segs: Vec<TranscriptSegment> = serde_json::from_str(&src.transcript_json).unwrap_or_default();
                Ok(serde_json::json!({ "source_id": id, "segments": segs }))
            }
            "propose_clips" => {
                let id = args.get("source_id").and_then(|v| v.as_str()).unwrap_or("");
                let focus = args.get("focus").and_then(|v| v.as_str());
                let mut src = self.db.get_clip_source(id)?.ok_or_else(|| AppError::NotFound(format!("Sumber klip '{id}'")))?;
                let segs: Vec<TranscriptSegment> = serde_json::from_str(&src.transcript_json).unwrap_or_default();
                let proposals = propose_clips_from_transcript(&src.title, &segs, focus, 5);
                src.proposals_json = serde_json::to_string(&proposals).unwrap_or_default();
                self.db.upsert_clip_source(&src)?;
                Ok(serde_json::json!({ "proposals": proposals }))
            }
            "create_clips" => {
                let id = args.get("source_id").and_then(|v| v.as_str()).unwrap_or("");
                let src = self.db.get_clip_source(id)?.ok_or_else(|| AppError::NotFound(format!("Sumber klip '{id}'")))?;
                let segs: Vec<TranscriptSegment> = serde_json::from_str(&src.transcript_json).unwrap_or_default();
                let proposals: Vec<ClipProposal> = serde_json::from_str(&src.proposals_json).unwrap_or_default();
                let style: CaptionStyle = serde_json::from_str(&src.caption_style_json).unwrap_or_default();
                let mut created = Vec::new();
                for prop in proposals.iter().filter(|p| p.selected) {
                    let proj = build_clip_project(
                        src.local_path.as_deref().unwrap_or(&src.url),
                        prop,
                        &segs,
                        &style,
                        30,
                    )?;
                    self.save_project(&proj)?;
                    created.push(proj.id);
                }
                Ok(serde_json::json!({ "created_project_ids": created }))
            }
            "bedah_video_md" => {
                let title = args.get("title").and_then(|v| v.as_str()).unwrap_or("");
                let source_ref = args.get("source_ref").or_else(|| args.get("url")).and_then(|v| v.as_str()).unwrap_or("");
                let dur = args.get("duration_sec").and_then(|v| v.as_u64()).unwrap_or(15) as u32;
                let aspect = args.get("aspect_ratio").and_then(|v| v.as_str()).unwrap_or("9:16");
                let style = args.get("remake_style").and_then(|v| v.as_str()).unwrap_or("shotcraft");
                let notes = args.get("notes").and_then(|v| v.as_str()).unwrap_or("");
                let create_now = args.get("create_project").and_then(|v| v.as_bool()).unwrap_or(false);
                let bd = analyze_video_to_video_md(title, source_ref, dur, aspect, style, notes);
                if create_now {
                    let proj = build_project_from_video_md(&bd);
                    self.save_project(&proj)?;
                    if let Ok(mut g) = self.active_project_id.write() {
                        *g = Some(proj.id.clone());
                    }
                    Ok(serde_json::json!({ "breakdown": bd, "project_id": proj.id }))
                } else {
                    Ok(serde_json::json!({ "breakdown": bd }))
                }
            }
            "export_video_md" => {
                let proj = self.load_active_project(args)?;
                let md = export_project_to_video_md(&proj);
                Ok(serde_json::json!({ "project_id": proj.id, "video_md": md }))
            }
            "generate_voiceover" => {
                let client = self.audio_studio.as_ref().ok_or_else(|| {
                    AppError::Internal("AudioStudioClient belum terhubung di sesi ini.".into())
                })?;
                let provider = args
                    .get("provider")
                    .and_then(|v| v.as_str())
                    .unwrap_or("google_ai_studio");
                let text = args.get("text").and_then(|v| v.as_str()).unwrap_or("");
                let voice = args.get("voice").and_then(|v| v.as_str()).unwrap_or("Kore");
                let style = args.get("style").and_then(|v| v.as_str()).unwrap_or("");
                let model = args.get("model").and_then(|v| v.as_str()).unwrap_or("");
                let add_tl = args.get("add_to_timeline").and_then(|v| v.as_bool()).unwrap_or(true);

                let out = if provider == "elevenlabs" {
                    client
                        .generate_vo_elevenlabs(text, voice, model, &self.audio_output_dir)
                        .await?
                } else {
                    client
                        .generate_vo_google_ai_studio(text, voice, style, model, &self.audio_output_dir)
                        .await?
                };

                let mut added_layer_id: Option<String> = None;
                if add_tl {
                    if let Ok(proj) = self.load_active_project(args) {
                        let mut s = TimelineSession::new(proj);
                        let label = format!("VO ({})", out.provider);
                        let aid = Uuid::new_v4().to_string();
                        let _ = self.db.insert_asset(&AssetRecord {
                            id: aid.clone(),
                            project_id: Some(s.project.id.clone()),
                            kind: "audio".into(),
                            name: label.clone(),
                            mime_type: out.mime_type.clone(),
                            file_path: out.file_path.clone(),
                            size_bytes: out.size_bytes as i64,
                            duration_ms: None,
                            width: None,
                            height: None,
                            source: out.provider.clone(),
                            credit: Some(out.model.clone()),
                            created_at: Utc::now().timestamp(),
                        });
                        let dur_frames = s.project.duration_frames.min(s.project.fps * 15).max(90);
                        let layer = s.add_media_layer(
                            LayerKind::Audio,
                            &label,
                            &out.file_path,
                            Some(aid),
                            0,
                            dur_frames,
                        );
                        added_layer_id = Some(layer.id);
                        let _ = self.save_project(&s.project);
                    }
                }

                Ok(serde_json::json!({
                    "audio": out,
                    "added_layer_id": added_layer_id
                }))
            }
            "generate_music_bgm" => {
                let client = self.audio_studio.as_ref().ok_or_else(|| {
                    AppError::Internal("AudioStudioClient belum terhubung di sesi ini.".into())
                })?;
                let provider = args
                    .get("provider")
                    .and_then(|v| v.as_str())
                    .unwrap_or("google_flow_music");
                let prompt = args.get("prompt").and_then(|v| v.as_str()).unwrap_or("");
                let model = args.get("model").and_then(|v| v.as_str()).unwrap_or("");
                let duration_sec = args.get("duration_sec").and_then(|v| v.as_f64()).unwrap_or(5.0);
                let add_tl = args.get("add_to_timeline").and_then(|v| v.as_bool()).unwrap_or(true);

                let out = if provider == "elevenlabs_sfx" || provider == "elevenlabs" {
                    client
                        .generate_sfx_elevenlabs(prompt, duration_sec, &self.audio_output_dir)
                        .await?
                } else {
                    client
                        .generate_music_google_flow(prompt, model, &self.audio_output_dir)
                        .await?
                };

                let mut added_layer_id: Option<String> = None;
                if add_tl {
                    if let Ok(proj) = self.load_active_project(args) {
                        let mut s = TimelineSession::new(proj);
                        let label = if out.kind == "sfx" {
                            "SFX ElevenLabs".to_string()
                        } else {
                            "BGM Google Flow / Lyria".to_string()
                        };
                        let aid = Uuid::new_v4().to_string();
                        let _ = self.db.insert_asset(&AssetRecord {
                            id: aid.clone(),
                            project_id: Some(s.project.id.clone()),
                            kind: "audio".into(),
                            name: label.clone(),
                            mime_type: out.mime_type.clone(),
                            file_path: out.file_path.clone(),
                            size_bytes: out.size_bytes as i64,
                            duration_ms: None,
                            width: None,
                            height: None,
                            source: out.provider.clone(),
                            credit: Some(out.model.clone()),
                            created_at: Utc::now().timestamp(),
                        });
                        let dur_frames = s.project.duration_frames.max(90);
                        let layer = s.add_media_layer(
                            LayerKind::Audio,
                            &label,
                            &out.file_path,
                            Some(aid),
                            0,
                            dur_frames,
                        );
                        added_layer_id = Some(layer.id);
                        let _ = self.save_project(&s.project);
                    }
                }

                Ok(serde_json::json!({
                    "audio": out,
                    "added_layer_id": added_layer_id
                }))
            }
            "propose_concepts" | "request_approval" | "preview_frame" | "preview_range"
            | "preview_audio" | "get_job_status" | "cancel_render" | "compare_video"
            | "view_chat_attachment" | "generate_media" => {
                let _ = &self.secrets;
                Ok(serde_json::json!({
                    "tool": tool_name,
                    "status": "ok",
                    "payload": args
                }))
            }
            other => Err(AppError::NotFound(format!("Alat AI '{other}' tidak dikenal."))),
        }
    }
}

pub struct AgentOrchestrator {
    db: Arc<Database>,
    llm: Arc<LlmClient>,
    dispatcher: Arc<ToolDispatcher>,
}

impl AgentOrchestrator {
    pub fn new(db: Arc<Database>, llm: Arc<LlmClient>, dispatcher: Arc<ToolDispatcher>) -> Self {
        Self { db, llm, dispatcher }
    }

    pub fn build_system_prompt(&self, project_id: &str) -> String {
        self.build_system_prompt_for_turn(project_id, "")
    }

    /// Universal Model-Agnostic Skill Compiler & Router:
    /// Injects a compact index of all active skills PLUS the full structured contract of up to 2 matched skills
    /// so every LLM provider (Gemini, Claude, GPT, DeepSeek, Groq, Mistral, OpenRouter, Custom)
    /// produces consistent, style-faithful output without relying on Claude/Codex-only CLI scripts.
    pub fn build_system_prompt_for_turn(&self, project_id: &str, user_text: &str) -> String {
        let mut prompt = String::from(
            "Kamu adalah Asisten AI CodeReel di Android yang membantu pengguna merancang, membedah (VIDEO.md), mengedit, dan merender video dari kode menjadi motion menggunakan alat terstruktur. Jawab ringkas dalam Bahasa Indonesia kecuali pengguna meminta bahasa lain.\n\n\
## KONTRAK EKSEKUSI UNIVERSAL (BERLAKU UNTUK SEMUA MODEL AI)\n\
1. Selalu ikuti urutan kerja deterministik: Pahami tujuan -> Pilih template/skill yang tepat -> Susun shot/lapisan dengan alat terstruktur -> Sinkronkan durasi/frame & Safe Area -> Panggil `check_video_quality` bila perlu.\n\
2. Jangan pernah mengarang klaim kepastian saat membedah video tanpa bukti visual; tandai estimasi secara jujur.\n\
3. Gunakan satu gaya visual utama per video (jangan campur gaya acak). Terapkan token palet, tipografi, ritme shot, dan aturan SFX dari skill yang cocok di bawah.\n",
        );

        let active_proj_rec = self.db.get_project(project_id).ok().flatten();
        let query_ctx = format!(
            "{} {}",
            user_text.to_lowercase(),
            active_proj_rec
                .as_ref()
                .map(|r| format!("{} {}", r.name, r.project_json.chars().take(400).collect::<String>()))
                .unwrap_or_default()
                .to_lowercase()
        );

        if let Ok(bk) = self.db.get_brand_kit() {
            if !bk.brand_name.is_empty() {
                prompt.push_str(&format!(
                    "\n## Identitas Merek\nNama: {}\nTagline: {}\nWarna: {}\nFont: {}\nCatatan: {}\n",
                    bk.brand_name, bk.tagline, bk.colors_json, bk.fonts_json, bk.voice_notes
                ));
            }
        }

        if let Ok(skills) = self.db.list_skills() {
            let active: Vec<_> = skills.into_iter().filter(|s| s.enabled).collect();
            if !active.is_empty() {
                prompt.push_str("\n## Direktori Skill Aktif\n");
                for s in &active {
                    prompt.push_str(&format!("- `{}` ({}): {}\n", s.id, s.name, s.description));
                }

                // Score and inject up to 2 full skill contracts matching the user's current request or active project
                let mut scored: Vec<(usize, &SkillRecord)> = active
                    .iter()
                    .map(|s| {
                        let hay = format!("{} {} {}", s.id, s.name, s.description).to_lowercase();
                        let mut score = 0usize;
                        for token in hay.split(|c: char| !c.is_alphanumeric()).filter(|w| w.len() >= 3) {
                            if query_ctx.contains(token) {
                                score += 2;
                            }
                        }
                        if query_ctx.contains(&s.id.to_lowercase()) {
                            score += 10;
                        }
                        (score, s)
                    })
                    .filter(|(sc, _)| *sc > 0)
                    .collect();
                scored.sort_by(|a, b| b.0.cmp(&a.0));

                if !scored.is_empty() {
                    prompt.push_str("\n## KONTRAK SKILL TERPILIH (WAJIB IKUTI PERSIS)\n");
                    for (_, s) in scored.into_iter().take(2) {
                        prompt.push_str(&format!(
                            "### [{} — {}]\n{}\n\n",
                            s.id, s.name, s.content
                        ));
                    }
                }
            }
        }

        if let Some(rec) = active_proj_rec {
            prompt.push_str(&format!(
                "\n## Proyek Aktif\nID: {}\nNama: {}\nResolusi: {}x{} ({}, {} fps, {} frame)\n",
                rec.id, rec.name, rec.width, rec.height, rec.aspect_ratio, rec.fps, rec.duration_frames
            ));
        }
        prompt
    }

    pub async fn send_user_message(
        &self,
        project_id: &str,
        user_text: &str,
        settings: &AppSettings,
    ) -> AppResult<AgentTurnResult> {
        if user_text.trim().is_empty() {
            return Err(AppError::InvalidInput("Pesan tidak boleh kosong.".into()));
        }

        // Persist user message
        self.db.insert_chat_message(&ChatMessageRecord {
            id: Uuid::new_v4().to_string(),
            project_id: project_id.to_string(),
            role: "user".into(),
            content: user_text.trim().to_string(),
            tool_calls_json: "[]".into(),
            attachments_json: "[]".into(),
            created_at: Utc::now().timestamp(),
        })?;

        let history: Vec<LlmMessage> = self
            .db
            .list_chat_messages(project_id)?
            .into_iter()
            .rev()
            .take(20)
            .collect::<Vec<_>>()
            .into_iter()
            .rev()
            .map(|m| LlmMessage {
                role: m.role,
                content: m.content,
            })
            .collect();

        let sys = self.build_system_prompt_for_turn(project_id, user_text);
        let tools = all_video_tools();

        let custom_url = if settings.active_llm_provider == "custom" {
            Some(settings.custom_llm_base_url.as_str())
        } else {
            None
        };

        let resp = self
            .llm
            .chat(
                &settings.active_llm_provider,
                &settings.active_llm_model,
                custom_url,
                &sys,
                &history,
                &tools,
            )
            .await?;

        // Log token budget
        let _ = self.db.add_budget_log(&BudgetLogRecord {
            id: Uuid::new_v4().to_string(),
            provider: resp.provider.clone(),
            model: resp.model.clone(),
            input_tokens: resp.input_tokens,
            output_tokens: resp.output_tokens,
            estimated_usd: resp.estimated_usd,
            created_at: Utc::now().timestamp(),
        });

        let mut executed = Vec::new();
        for tc in &resp.tool_calls {
            let outcome = self.dispatcher.execute_tool(&tc.name, &tc.arguments, false).await;
            executed.push(outcome);
        }

        let mut total_in_tokens = resp.input_tokens;
        let mut total_out_tokens = resp.output_tokens;
        let mut total_usd = resp.estimated_usd;
        let mut reply_text = resp.text.trim().to_string();

        // When tools executed cleanly (none waiting for user approval) and the model gave no final text,
        // synthesize a concise natural reply using the tool outputs so users see real answers.
        if !executed.is_empty()
            && reply_text.is_empty()
            && executed.iter().all(|e| !e.requires_approval)
        {
            let tool_summary: String = executed
                .iter()
                .map(|e| {
                    let raw = serde_json::to_string(&e.result_json).unwrap_or_else(|_| "{}".into());
                    let clipped: String = raw.chars().take(1200).collect();
                    format!("- {} (ok={}): {}", e.tool_name, e.ok, clipped)
                })
                .collect::<Vec<_>>()
                .join("\n");

            let mut follow_history = history.clone();
            follow_history.push(LlmMessage {
                role: "assistant".into(),
                content: format!(
                    "Saya telah menjalankan alat: {}",
                    executed
                        .iter()
                        .map(|e| e.tool_name.as_str())
                        .collect::<Vec<_>>()
                        .join(", ")
                ),
            });
            follow_history.push(LlmMessage {
                role: "user".into(),
                content: format!(
                    "Berikut hasil eksekusi alatnya:\n{tool_summary}\n\nBerikan jawaban ringkas dan jelas untuk pengguna berdasarkan hasil di atas."
                ),
            });

            if let Ok(follow) = self
                .llm
                .chat(
                    &settings.active_llm_provider,
                    &settings.active_llm_model,
                    custom_url,
                    &sys,
                    &follow_history,
                    &[],
                )
                .await
            {
                total_in_tokens += follow.input_tokens;
                total_out_tokens += follow.output_tokens;
                total_usd += follow.estimated_usd;
                let _ = self.db.add_budget_log(&BudgetLogRecord {
                    id: Uuid::new_v4().to_string(),
                    provider: follow.provider.clone(),
                    model: follow.model.clone(),
                    input_tokens: follow.input_tokens,
                    output_tokens: follow.output_tokens,
                    estimated_usd: follow.estimated_usd,
                    created_at: Utc::now().timestamp(),
                });
                if !follow.text.trim().is_empty() {
                    reply_text = follow.text.trim().to_string();
                }
            }
        }

        if reply_text.is_empty() && !executed.is_empty() {
            let names: Vec<_> = executed.iter().map(|e| e.tool_name.as_str()).collect();
            reply_text = format!("Menjalankan alat: {}", names.join(", "));
        } else if reply_text.is_empty() {
            reply_text = "Permintaan diproses, tetapi model tidak mengembalikan teks balasan.".into();
        }

        self.db.insert_chat_message(&ChatMessageRecord {
            id: Uuid::new_v4().to_string(),
            project_id: project_id.to_string(),
            role: "assistant".into(),
            content: reply_text.clone(),
            tool_calls_json: serde_json::to_string(&executed).unwrap_or_else(|_| "[]".into()),
            attachments_json: "[]".into(),
            created_at: Utc::now().timestamp(),
        })?;

        Ok(AgentTurnResult {
            reply_text,
            executed_tools: executed,
            provider: resp.provider,
            model: resp.model,
            total_tokens: total_in_tokens + total_out_tokens,
            estimated_usd: total_usd,
        })
    }

    pub fn seed_builtin_skills(&self) -> AppResult<()> {
        let now = Utc::now().timestamp();
        let builtins = [
            (
                "jalur-promo",
                "Promo Produk Kinetik",
                "Alur produksi video promo produk 15-30 detik dengan teks besar & CTA.",
                "1. Tentukan hook harga/manfaat di 2 detik pertama.\n2. Tampilkan 3 poin keunggulan.\n3. Tutup dengan CTA dan logo merek.",
                "jalur",
            ),
            (
                "rea-video-bedah",
                "Bedah Video (VIDEO.md / rea-video)",
                "Reverse-engineer video referensi shot-by-shot (11 kelas produksi: filmed/AI/3D/2D/kode) ke format terbuka VIDEO.md + rencana remake.",
                "GAYA: Reverse Engineering Video (adaptasi JuneYaooo/rea-video).\nKLASIFIKASI 11 SHOT: filmed, cinema_clip, ai_video, digital_human, render_3d, anim_2d, stop_motion, code_motion, screen_capture, ken_burns, still_frame.\nATURAN KETAT:\n1. Setiap kesimpulan wajib berbasis bukti; bila belum melihat frame visual, tulis 'Perlu verifikasi visual (estimasi X%)' — jangan mengarang.\n2. Pisahkan aset nyata yang wajib disiapkan pengguna vs aset kode/AI.\n3. Sertakan breakdown audio (VO/TTS, BGM BPM, SFX tepat di kejadian layar).\n4. Gunakan alat `bedah_video_md` untuk menghasilkan dokumen VIDEO.md dan langsung buat timeline remake jika diminta.",
                "bedah",
            ),
            (
                "papercraft-diorama",
                "Papercraft Pop-Up (xikhar/papercraft)",
                "Animasi & adegan diorama kertas karton pop-up dengan engsel lipat, tepi potong tipis, dan bayangan lembut.",
                "GAYA: Handcrafted Pop-Up Papercraft (adaptasi xikhar/papercraft).\nPALET: Kertas krem hangat (#F5EFE6), terakota (#D95D39), hijau pinus (#2B6F6C), bayangan hangat lembut.\nATURAN KETAT:\n1. Semua elemen tampak seperti potongan karton matte berlapis dengan garis tepi tipis gelap + sorotan tepi terang.\n2. Gerak masuk memakai mekanisme engsel lipat (fold-up spring) bukan sekadar fade polos.\n3. Jaga kedalaman diorama 3 lapisan (latar, panggung tengah, fokus depan) ala lensa makro tilt-shift.\n4. Gunakan template `pc_popup_diorama` atau `pc_origami_card` lalu tambahkan lapisan teks/SFX lipatan kertas.",
                "skill",
            ),
            (
                "video-shotcraft-promo",
                "Shotcraft Product Promo (video-shotcraft)",
                "Promo produk sinematik bergaya Ink Press, Spotlight Hero, Deck Fly-In & Bento Reveal dengan beat sync & SFX.",
                "GAYA: Cinematic Product Promo (adaptasi Vincentwei1021/video-shotcraft).\nRESEP SHOT: Ink Press Editorial (`sc_ink_press`), Spotlight Hero (`sc_spotlight_hero`), Deck Deal Fly-In (`sc_deck_flyin`), Bento Grid Reveal (`sc_bento_reveal`).\nATURAN KETAT:\n1. Dilarang membuat slideshow generik — tiap shot wajib punya satu fokus produk/UI nyata dan gerak kinetik bermakna (spring settle).\n2. Sinkronkan pergantian shot tepat pada ketukan beat (120 BPM) dan pasangkan SFX sesuai aksi fisik (whoosh, click, chime).\n3. Akhiri 3 detik terakhir dengan penawaran/CTA yang kontras dan bersih.",
                "skill",
            ),
            (
                "storytime-toon-id",
                "Storytime Toon 2D/3D (Indonesia)",
                "Animasi komedi & explainer storytime 9:16 Bahasa Indonesia (outline tebal, cel-shaded, balon pikiran, Safe Area).",
                "GAYA: Storytime Toon Indonesia.\nATURAN KETAT:\n1. Bahasa Indonesia santai, natural, dan ekspresif; subtitle 1-3 kata di Safe Area bawah.\n2. Struktur 4 babak: Hook heboh (0-3 dtk) -> Setup/Eskalasi -> Momen dramatis (`dramatic_red` / `black_doodle` / timecard) -> Punchline visual.\n3. Terapkan prinsip Show Don't Tell (aksi fisik bergerak, bukan karakter diam). Gunakan template `st_storytime_id`.",
                "skill",
            ),
            (
                "kurzgesagt-explainer",
                "Kurzgesagt Flat-Vector Space",
                "Explainer sains & luar angkasa bergaya vektor datar bercahaya, planet bulan sabit, dan label kapsul bersih.",
                "GAYA: Kurzgesagt Science Explainer.\nPALET: Angkasa ungu-navy (#13103A), biru cyan (#38BDF8), emas (#FACC15), koral (#FB7185).\nATURAN KETAT:\n1. Subjek vektor datar tanpa outline hitam kasar; beri bayangan sabit gelap di satu sisi + pendar halus.\n2. Label menggunakan pil membulat warna cerah, caption putih rapi di bawah.\n3. Gunakan template `kz_space_explainer`.",
                "skill",
            ),
            (
                "dan-koe-minimal",
                "Dan Koe & Minimalist Graph B&W",
                "Motion grafis garis tipis hitam-putih filosofis, titik putih bergerak, tangga naik, dan grafik angka statistik.",
                "GAYA: Minimal Monochrome Line Art & Growth Graph.\nPALET: Hitam pekat (#050507) + putih murni (#FFFFFF) atau putih + tinta gelap (#092726) untuk grafik.\nATURAN KETAT:\n1. Satu fokus titik/garis bergerak (pohon bercabang `dk_line_tree`, tangga `dk_minimal_steps`, atau kurva angka `gr_stat_counter`).\n2. Teks tenang huruf kecil, ruang negatif sangat lega, tanpa dekorasi ramai.",
                "skill",
            ),
            (
                "map-breakdown-3d",
                "3D Map Route, Teardown & Impact",
                "Animasi rute peta kota 3D + pin ETA, bongkar lapisan perangkat (exploded view), dan simulasi slow-mo 3D.",
                "GAYA: Technical 3D Explainer.\nTEMPLATE: Rute peta (`mr_city_route`), bongkar perangkat (`bd_device_teardown`), simulasi what-if impact (`zf_impact_3d`).\nATURAN KETAT:\n1. Untuk teardown, pisahkan komponen berlapis dengan garis leader tipis & label singkat.\n2. Untuk rute, gerakkan kamera mengikuti lintasan dan jatuhkan pin merah dengan pantulan spring.",
                "skill",
            ),
            (
                "retro-voxel-craft",
                "Voxel, Low-Poly PS1 & Stick-Figure",
                "Gaya retro PS1 dithering, konstruksi balok voxel ala Minecraft, dan explainer kartun stick-figure cepat.",
                "GAYA: Playful & Retro Indie Animation.\nTEMPLATE: Voxel (`mc_voxel_build`), Low-Poly PS1 (`lp_ps1_retro`), Stick-Figure (`sf_stick_whatif`).\nATURAN KETAT:\n1. Voxel: balok jatuh memantul berurutan dengan judul piksel tegas.\n2. Low-Poly: palet hangat + caption kuning ber-outline hitam tipis.\n3. Stick-Figure: transisi whip cepat + caption 1-2 kata di tengah bawah.",
                "skill",
            ),
            (
                "animate-manim-riso",
                "Manim Math, Riso Print & Procedural",
                "Animasi matematika/vektor ala Manim, cetak Risograph halftone, dan animasi kanvas deterministik.",
                "GAYA: Procedural Math & Print Craft (adaptasi animate + manim-skill + motion-skills).\nTEMPLATE: Manim (`mn_math_proof`), Riso Editorial (`rs_riso_editorial`).\nATURAN KETAT:\n1. Seluruh gerak deterministik berbasis nomor frame dan kurva spring (tanpa acak non-seed).\n2. Untuk Manim, gambar persamaan/kurva bertahap lalu morph ke hasil akhir; untuk Riso, gunakan maksimum 2 warna tinta kontras di atas kertas krem.",
                "skill",
            ),
            (
                "remotion-hyperframes-core",
                "Remotion & HyperFrames Motion Spec",
                "Standar komposisi timeline tunggal seek-safe, spring physics, subtitle kata per kata, dan Safe Area 9:16.",
                "STANDAR INTI MOTION:\n1. Single paused timeline berbasis frame; setiap lapisan punya `from_frame`, `duration_frames`, dan easing jelas.\n2. Jaga Safe Area Reels/TikTok/Shorts (hindari teks di 14% atas dan 22% bawah).\n3. Selalu panggil `check_video_quality` setelah menyusun timeline.",
                "motion",
            ),
        ];
        for (id, name, desc, content, cat) in builtins {
            if self.db.list_skills()?.iter().all(|s| s.id != id) {
                self.db.upsert_skill(&SkillRecord {
                    id: id.into(),
                    name: name.into(),
                    description: desc.into(),
                    content: content.into(),
                    category: cat.into(),
                    is_builtin: true,
                    enabled: true,
                    created_at: now,
                    updated_at: now,
                })?;
            }
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use hypeframe_config::{AppConfig, InMemorySecretStore};
    use hypeframe_net::build_http_client;

    #[tokio::test]
    async fn tool_dispatcher_executes_project_and_permission_gate() {
        let cfg = AppConfig::default();
        let http = build_http_client(&cfg).unwrap();
        let secrets = Arc::new(InMemorySecretStore::new());
        let db = Arc::new(Database::open_in_memory().unwrap());
        let templates = Arc::new(RwLock::new(TemplateCatalog::empty()));
        let stock = Arc::new(StockMediaClient::new(http.clone(), secrets.clone()));
        let reach = Arc::new(WebReachClient::new(http, secrets.clone()));
        let active = Arc::new(RwLock::new(None));

        let dispatcher = ToolDispatcher::new(db.clone(), templates, stock, reach, secrets, active);
        assert!(all_video_tools().len() >= 70);

        let created = dispatcher
            .execute_tool("create_project", &serde_json::json!({ "name": "Demo AI", "aspect_ratio": "9:16" }), false)
            .await;
        assert!(created.ok);

        let txt = dispatcher
            .execute_tool("add_text", &serde_json::json!({ "text": "Diskon 50%", "from_frame": 0, "duration_frames": 90 }), false)
            .await;
        assert!(txt.ok);
        let layer_id = txt.result_json.pointer("/layer/id").unwrap().as_str().unwrap();

        // delete_layer defaults to ask_first
        let del_wait = dispatcher
            .execute_tool("delete_layer", &serde_json::json!({ "layer_id": layer_id }), false)
            .await;
        assert!(del_wait.requires_approval);

        // Approved execution deletes layer
        let del_ok = dispatcher
            .execute_tool("delete_layer", &serde_json::json!({ "layer_id": layer_id }), true)
            .await;
        assert!(del_ok.ok);
    }

    #[test]
    fn all_video_tools_sanitize_cleanly_for_gemini() {
        fn assert_no_forbidden_keys(val: &serde_json::Value, tool: &str) {
            if let Some(obj) = val.as_object() {
                assert!(
                    !obj.contains_key("additionalProperties"),
                    "tool {tool} leaked additionalProperties into Gemini schema"
                );
                if obj.get("type").and_then(|v| v.as_str()) == Some("object") {
                    let props = obj.get("properties").and_then(|v| v.as_object());
                    assert!(
                        props.is_some_and(|p| !p.is_empty()),
                        "tool {tool} has empty OBJECT schema for Gemini"
                    );
                }
                for v in obj.values() {
                    assert_no_forbidden_keys(v, tool);
                }
            } else if let Some(arr) = val.as_array() {
                for v in arr {
                    assert_no_forbidden_keys(v, tool);
                }
            }
        }

        for tool in all_video_tools() {
            if let Some(clean) = hypeframe_net::llm::sanitize_gemini_schema(&tool.parameters, true) {
                assert_no_forbidden_keys(&clean, &tool.name);
            }
        }
    }
}
