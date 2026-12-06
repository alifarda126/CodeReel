//! Template catalog (287 bundled HypeFrame/OpenMotion templates), built-in style guides,
//! and built-in skills registry.

use crate::model::*;
use crate::timeline::TimelineSession;
use hypeframe_config::{AppError, AppResult};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use uuid::Uuid;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StyleGuide {
    pub id: String,
    pub name: String,
    pub category: String,
    pub palette: Vec<String>,
    pub font: String,
    pub instructions: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct PromptLesson {
    pub number: String,
    pub title: String,
    pub summary: String,
    pub example_prompt: String,
}

pub struct TemplateCatalog {
    items: Vec<TemplateItem>,
}

impl TemplateCatalog {
    pub fn from_index_json(json_str: &str) -> AppResult<Self> {
        let mut items = adapted_skill_templates();
        if let Ok(raw_list) = serde_json::from_str::<Vec<serde_json::Value>>(json_str) {
            for val in raw_list {
                if let Ok(t) = serde_json::from_value::<TemplateItem>(val) {
                    if items.iter().all(|e| e.id != t.id) {
                        items.push(t);
                    }
                }
            }
        }
        Ok(Self { items })
    }

    pub fn empty() -> Self {
        Self { items: Vec::new() }
    }

    pub fn len(&self) -> usize {
        self.items.len()
    }

    pub fn is_empty(&self) -> bool {
        self.items.is_empty()
    }

    pub fn all(&self) -> &[TemplateItem] {
        &self.items
    }

    pub fn get(&self, id: &str) -> Option<&TemplateItem> {
        self.items.iter().find(|t| t.id == id)
    }

    pub fn search(&self, query: &str, category: Option<&str>) -> Vec<TemplateItem> {
        let q = query.trim().to_lowercase();
        let cat = category.map(|c| c.trim().to_lowercase()).filter(|c| !c.is_empty() && c != "semua");

        self.items
            .iter()
            .filter(|t| {
                if let Some(ref c) = cat {
                    let match_jenis = t.jenis.to_lowercase() == *c;
                    let match_guna = t.guna.iter().any(|g| g.to_lowercase() == *c);
                    let match_gaya = t.gaya.iter().any(|g| g.to_lowercase() == *c);
                    if !match_jenis && !match_guna && !match_gaya {
                        return false;
                    }
                }
                if q.is_empty() {
                    return true;
                }
                t.display_title().to_lowercase().contains(&q)
                    || t.ringkas.to_lowercase().contains(&q)
                    || t.id.to_lowercase().contains(&q)
                    || t.gaya.iter().any(|g| g.to_lowercase().contains(&q))
                    || t.guna.iter().any(|g| g.to_lowercase().contains(&q))
            })
            .cloned()
            .collect()
    }

    /// Instantiates a template into a ready-to-edit HypeFrame `Project` with customizable remix parameters.
    pub fn instantiate_project(
        &self,
        template_id: &str,
        params: HashMap<String, serde_json::Value>,
        aspect: AspectRatio,
    ) -> AppResult<Project> {
        let tpl = self
            .get(template_id)
            .ok_or_else(|| AppError::NotFound(format!("Template '{template_id}'")))?;

        let duration_sec = tpl.detik.ceil().max(3.0) as u32;
        let mut session = TimelineSession::new(Project::new(
            tpl.display_title(),
            aspect,
            30,
            duration_sec,
            true,
        ));

        if let Some(bg) = tpl.warna.as_deref() {
            let _ = session.set_background(bg);
        }

        let total_frames = session.project.duration_frames;
        let layer = Layer {
            id: Uuid::new_v4().to_string(),
            name: tpl.display_title().to_string(),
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
            text: params
                .get("judul")
                .or_else(|| params.get("title"))
                .and_then(|v| v.as_str())
                .map(|s| s.to_string()),
            text_style: None,
            shape_kind: None,
            fill_color: tpl.aksen.clone(),
            motion_code: Some(format!("// template:{}", tpl.id)),
            template_id: Some(tpl.id.clone()),
            template_params: params,
            transition_in: Some("fade".to_string()),
            transition_out: None,
            effect: None,
            audio_effects: AudioEffects::default(),
            keyframes: Vec::new(),
        };
        session.add_layer(layer);
        Ok(session.project)
    }
}

/// 20 curated procedural & skill-adapted templates from:
/// - `xikhar/papercraft`
/// - `Vincentwei1021/video-shotcraft`
/// - `JuneYaooo/rea-video` (`VIDEO.md`)
/// - Local PC animation skills (`claude-animation-skills`, `animate`, `hyperframes`, `remotion`)
/// - Open-source community skills (`awesome-skills/manim-skill`, `iart-ai/motion-skills`)
pub fn adapted_skill_templates() -> Vec<TemplateItem> {
    let mk = |id: &str, jenis: &str, nama: &str, ringkas: &str, gaya: &[&str], guna: &[&str], detik: f64, warna: &str, aksen: &str| TemplateItem {
        id: id.into(),
        jenis: jenis.into(),
        nama: nama.into(),
        judul: nama.into(),
        ringkas: ringkas.into(),
        gaya: gaya.iter().map(|s| (*s).to_string()).collect(),
        guna: guna.iter().map(|s| (*s).to_string()).collect(),
        detik,
        warna: Some(warna.into()),
        aksen: Some(aksen.into()),
        remix: None,
    };

    vec![
        // xikhar/papercraft
        mk("pc_popup_diorama", "skill", "Papercraft Pop-Up Diorama", "Diorama kertas lipat 3D ala xikhar/papercraft dengan tepi potong & bayangan lembut.", &["papercraft", "skill", "motion"], &["cerita", "promo"], 12.0, "#F5EFE6", "#D95D39"),
        mk("pc_origami_card", "skill", "Papercraft Kartu Lipat", "Kartu karton matte berengsel yang membuka berlapis dengan efek tilt-shift tabletop.", &["papercraft", "skill", "promo"], &["produk", "ucapan"], 10.0, "#EFE6D5", "#2B6F6C"),
        // Vincentwei1021/video-shotcraft
        mk("sc_ink_press", "skill", "Shotcraft Ink Press Promo", "Template promo sinematik ala video-shotcraft: tipografi editorial & transisi beat-sync.", &["shotcraft", "skill", "promo"], &["produk", "saas"], 15.0, "#101418", "#F39237"),
        mk("sc_spotlight_hero", "skill", "Shotcraft Spotlight Hero", "Kartu produk utama dengan sorotan cahaya halus & spring physics presisi.", &["shotcraft", "skill", "promo"], &["saas", "launch"], 12.0, "#0C2221", "#38BDF8"),
        mk("sc_deck_flyin", "skill", "Shotcraft Deck Deal Fly-In", "Deretan kartu fitur melesat masuk bergiliran mengikuti ketukan 120 BPM.", &["shotcraft", "skill", "motion"], &["fitur", "promo"], 12.0, "#141824", "#818CF8"),
        mk("sc_bento_reveal", "skill", "Shotcraft Bento Grid Reveal", "Tata letak bento modern yang membuka modul demi modul dengan aksi SFX sinkron.", &["shotcraft", "skill", "demo"], &["dashboard", "app"], 14.0, "#12171B", "#34D399"),
        // JuneYaooo/rea-video
        mk("rea_breakdown_hud", "skill", "Bedah Video VIDEO.md HUD", "Visualisasi breakdown shot-by-shot ala rea-video lengkap dengan tag klasifikasi & timecode.", &["rea-video", "skill", "studio"], &["analisis", "remake"], 15.0, "#0E1719", "#FACC15"),
        // Local PC: claude-animation-skills
        mk("kz_space_explainer", "skill", "Kurzgesagt Space Explainer", "Planet vektor datar bercahaya bulan sabit di ruang angkasa berbintang + label kapsul.", &["kurzgesagt", "skill", "motion"], &["edukasi", "sains"], 15.0, "#13103A", "#38BDF8"),
        mk("dk_line_tree", "skill", "Dan Koe Branching Tree", "Garis tipis hitam-putih filosofis: 1 titik putih tumbuh bercabang + caption huruf kecil.", &["dan-koe", "skill", "motion"], &["refleksi", "quotes"], 12.0, "#050507", "#FFFFFF"),
        mk("dk_minimal_steps", "skill", "Minimalist Hopping Steps", "Tangga tipis naik satu per satu dengan titik putih melompat + orbit puncak.", &["minimal", "skill", "motion"], &["habit", "growth"], 12.0, "#060608", "#E2E8F0"),
        mk("gr_stat_counter", "skill", "Growth Graph Stat Counter", "Kurva pertumbuhan halus menggambar sendiri sambil angka statistik menghitung naik.", &["graph", "skill", "demo"], &["data", "bisnis"], 10.0, "#FFFFFF", "#092726"),
        mk("mr_city_route", "skill", "3D Map Route & ETA Pin", "Peta kota putih bersih dengan jalur berwarna menggambar rute, pin merah & kartu ETA.", &["map-route", "skill", "studio"], &["perjalanan", "lokasi"], 14.0, "#F1F5F9", "#EF4444"),
        mk("bd_device_teardown", "skill", "3D Exploded Teardown", "Tampilan bongkar lapisan perangkat (kaca, layar, rangka, papan) + garis label tipis.", &["breakdown", "skill", "studio"], &["produk", "tekno"], 14.0, "#0B0E14", "#38BDF8"),
        mk("st_storytime_id", "skill", "Storytime Toon 2D ID", "Karakter kartun putih cel-shaded outline tebal, balon pikiran & subtitle Safe Area ID.", &["storytime", "skill", "presenter"], &["komedi", "cerita"], 20.0, "#1E293B", "#F2BF27"),
        mk("sf_stick_whatif", "skill", "Stick-Figure What If", "Explainer kartun stick-figure cerah, transisi whip cepat & caption 1-2 kata punchy.", &["stick-figure", "skill", "presenter"], &["what-if", "edukasi"], 18.0, "#FFFDF5", "#F97316"),
        mk("zf_impact_3d", "skill", "Zack 3D Slow-Mo Impact", "Latar langit studio biru, efek gelombang kejut merah gerak lambat & caption singkat.", &["zach-3d", "skill", "studio"], &["sains", "simulasi"], 15.0, "#1E40AF", "#EF4444"),
        mk("lp_ps1_retro", "skill", "Low-Poly PS1 Retro Short", "Nuansa 3D retro low-poly dithering hangat dengan subtitle kuning ber-outline hitam.", &["low-poly", "skill", "motion"], &["nostalgia", "cerita"], 15.0, "#1C1917", "#FDE047"),
        mk("mc_voxel_build", "skill", "Voxel Block-by-Block Build", "Balok voxel berjatuhan memantul membangun adegan + judul piksel tegas.", &["minecraft", "skill", "studio"], &["gaming", "bangun"], 14.0, "#1E3A5F", "#4ADE80"),
        // Local animate + open-source manim & riso motion skills
        mk("mn_math_proof", "skill", "Manim Math & Vector Proof", "Animasi rumus matematika, kurva fungsi & transformasi geometri presisi ala Manim.", &["manim", "skill", "demo"], &["matematika", "edukasi"], 15.0, "#0B1120", "#60A5FA"),
        mk("rs_riso_editorial", "skill", "Riso Print Editorial", "Gaya cetak Risograph bertekstur halftone dua warna + komposisi tipografi Swiss.", &["riso", "skill", "merek"], &["editorial", "seni"], 12.0, "#F8F3E6", "#E11D48"),
    ]
}

pub fn builtin_style_guides() -> Vec<StyleGuide> {
    vec![
        StyleGuide {
            id: "papercraft-diorama".into(),
            name: "Papercraft Pop-Up (xikhar)".into(),
            category: "skill".into(),
            palette: vec!["#F5EFE6".into(), "#D95D39".into(), "#2B6F6C".into()],
            font: "Plus Jakarta Sans".into(),
            instructions: "Lapisan kertas karton matte, garis potong tipis gelap, engsel lipatan pop-up, bayangan lembut berwarna latar.".into(),
        },
        StyleGuide {
            id: "shotcraft-inkpress".into(),
            name: "Shotcraft Ink Press Promo".into(),
            category: "skill".into(),
            palette: vec!["#101418".into(), "#F39237".into(), "#FFFFFF".into()],
            font: "Plus Jakarta Sans".into(),
            instructions: "Resep shot promo sinematik: spotlight hero, bento grid reveal, deck fly-in sinkron ketukan 120 BPM & SFX aksi.".into(),
        },
        StyleGuide {
            id: "kurzgesagt-flat".into(),
            name: "Kurzgesagt Space Explainer".into(),
            category: "skill".into(),
            palette: vec!["#13103A".into(), "#38BDF8".into(), "#FACC15".into()],
            font: "Poppins".into(),
            instructions: "Vektor datar cerah di latar angkasa gelap berbintang, pencahayaan bulan sabit satu sisi, label pil membulat.".into(),
        },
        StyleGuide {
            id: "dan-koe-bw".into(),
            name: "Dan Koe Minimal B&W".into(),
            category: "skill".into(),
            palette: vec!["#050507".into(), "#FFFFFF".into(), "#94A3B8".into()],
            font: "Plus Jakarta Sans".into(),
            instructions: "Garis rambut putih di atas hitam murni, 1 titik bergerak sebagai fokus, teks huruf kecil tenang di bagian atas.".into(),
        },
        StyleGuide {
            id: "storytime-viral".into(),
            name: "Storytime Toon Indonesia".into(),
            category: "skill".into(),
            palette: vec!["#1E293B".into(), "#F2BF27".into(), "#FFFFFF".into()],
            font: "Fredoka".into(),
            instructions: "Karakter kartun putih outline hitam tebal, hook cepat 2 detik, balon pikiran untuk tokoh sampingan, subtitle Safe Area.".into(),
        },
        StyleGuide {
            id: "manim-math".into(),
            name: "Manim Math & Data Proof".into(),
            category: "skill".into(),
            palette: vec!["#0B1120".into(), "#60A5FA".into(), "#FACC15".into()],
            font: "JetBrains Mono".into(),
            instructions: "Latar gelap ilmiah, kurva & persamaan tergambar progresif dengan transisi morph deterministik.".into(),
        },
        StyleGuide {
            id: "kinetic-clean".into(),
            name: "Teks Kinetik Bersih".into(),
            category: "desain".into(),
            palette: vec!["#092726".into(), "#F39237".into(), "#FFFFFF".into()],
            font: "Plus Jakarta Sans".into(),
            instructions: "Gunakan tipografi besar tegas, kontras tinggi, ritme cepat 0.8-1.5 detik per adegan, animasi spring halus.".into(),
        },
    ]
}

pub fn builtin_prompt_lessons() -> Vec<PromptLesson> {
    vec![
        PromptLesson {
            number: "PELAJARAN 01".into(),
            title: "Struktur Hook + Isi + CTA".into(),
            summary: "Mulai prompt dengan siapa penontonnya, apa hook 2 detik pertama, alur 3 poin utama, dan penutup CTA.".into(),
            example_prompt: "Buat video promo 9:16 durasi 15 detik untuk toko kopi lokal. Hook: 'Kopi susu Rp12 ribu seenak kafe?'. Tampilkan 3 keunggulan dengan teks kinetik kuning-ungu, akhiri CTA pesan sekarang.".into(),
        },
        PromptLesson {
            number: "PELAJARAN 02".into(),
            title: "Menentukan Palet Warna & Tipografi".into(),
            summary: "Sebutkan warna latar, warna aksen, dan gaya font agar AI konsisten di seluruh adegan.".into(),
            example_prompt: "Video explainer 30 detik bertema gelap OLED (#000000), aksen cyan (#4EB5CF), font tebal Bebas Neue untuk angka statistik yang menghitung naik.".into(),
        },
        PromptLesson {
            number: "PELAJARAN 03".into(),
            title: "Sinkronisasi Audio & Beat".into(),
            summary: "Minta AI menempatkan pergantian adegan pada ketukan musik atau kata kunci voiceover.".into(),
            example_prompt: "Buat video JJ 15 detik mengikuti ketukan 128 BPM: 6 foto produk berganti tepat di setiap ketukan kuat dengan zoom punch dan flash halus.".into(),
        },
    ]
}
