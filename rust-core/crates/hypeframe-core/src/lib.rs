//! HypeFrame Core — platform-independent domain models, timeline engine, auto-clipper, and template catalog.

pub mod clipper;
pub mod model;
pub mod templates;
pub mod timeline;
pub mod video_md;

pub use clipper::*;
pub use model::*;
pub use templates::*;
pub use timeline::*;
pub use video_md::*;

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashMap;

    #[test]
    fn timeline_add_split_undo_redo_validate() {
        let mut s = TimelineSession::new(Project::new("Uji Timeline", AspectRatio::Portrait9x16, 30, 10, true));
        assert_eq!(s.project.width, 1080);
        assert_eq!(s.project.height, 1920);
        assert_eq!(s.project.duration_frames, 300);

        let txt = s.add_text("Halo HypeFrame!", 0, 120, None).unwrap();
        assert_eq!(s.project.layers.len(), 1);

        let (left, right) = s.split_clip(&txt.id, 60).unwrap();
        assert_eq!(left.duration_frames, 60);
        assert_eq!(right.from_frame, 60);
        assert_eq!(right.duration_frames, 60);
        assert_eq!(s.project.layers.len(), 2);

        assert!(s.undo());
        assert_eq!(s.project.layers.len(), 1);
        assert!(s.redo());
        assert_eq!(s.project.layers.len(), 2);

        let issues = validate_project(&s.project);
        assert!(issues.iter().all(|i| i.severity != "error"));

        let est = estimate_render(&s.project, "high");
        assert_eq!(est.width, 1080);
        assert_eq!(est.height, 1920);
        assert!(est.estimated_size_bytes > 0);
    }

    #[test]
    fn auto_clipper_parses_youtube_strips_fillers_and_builds_project() {
        assert_eq!(
            extract_youtube_id("https://youtu.be/dQw4w9WgXcQ?si=abc"),
            Some("dQw4w9WgXcQ".to_string())
        );
        assert_eq!(
            extract_youtube_id("https://www.youtube.com/shorts/abcdefghijk"),
            Some("abcdefghijk".to_string())
        );

        let mut segs = vec![
            TranscriptSegment {
                index: 0,
                start_sec: 0.0,
                end_sec: 5.0,
                text: "Eh ternyata rahasia bisnis kopi itu simpel banget!".into(),
                words: vec![],
            },
            TranscriptSegment {
                index: 1,
                start_sec: 5.0,
                end_sec: 12.0,
                text: "Um tips pertama jaga konsistensi rasa setiap hari.".into(),
                words: vec![],
            },
        ];
        annotate_transcript(&mut segs, &["bisnis".into(), "kopi".into()]);
        assert!(segs[0].words[0].is_filler);
        assert!(segs[0].words.iter().any(|w| w.is_keyword));

        let proposals = propose_clips_from_transcript("Podcast Kopi", &segs, Some("bisnis"), 3);
        assert_eq!(proposals.len(), 1);
        assert!(proposals[0].viral_score >= 80);

        let srt = export_srt(&segs, true);
        assert!(!srt.to_lowercase().contains("eh "));
        assert!(srt.contains("rahasia bisnis kopi"));

        let proj = build_clip_project("/tmp/src.mp4", &proposals[0], &segs, &CaptionStyle::default(), 30).unwrap();
        assert!(proj.layers.len() >= 4);
    }

    #[test]
    fn template_catalog_parses_real_indeks_json() {
        let real_indeks = include_str!("../../../../android/app/src/main/assets/template/indeks.json");
        let cat = TemplateCatalog::from_index_json(real_indeks).unwrap();
        assert!(cat.len() >= 300, "Expected >=300 templates, got {}", cat.len());
        let found = cat.search("teknologi", Some("presenter"));
        assert_eq!(found.len(), 1);
        let paper = cat.search("papercraft", Some("skill"));
        assert!(paper.len() >= 2);
        let proj = cat
            .instantiate_project("pr-kinetik", HashMap::new(), AspectRatio::Portrait9x16)
            .unwrap();
        assert_eq!(proj.layers.len(), 1);
        assert_eq!(proj.layers[0].template_id.as_deref(), Some("pr-kinetik"));
    }

    #[test]
    fn video_md_bedah_and_remake_roundtrip() {
        let bd = analyze_video_to_video_md(
            "Promo Papercraft",
            "https://youtu.be/demo123",
            20,
            "9:16",
            "papercraft",
            "Hook buka kertas pop-up\nKartu produk muncul\nKlimaks diskon 50%",
        );
        assert_eq!(bd.shots.len(), 4);
        assert!(bd.video_md_markdown.contains("spec: VIDEO.md/1.0"));
        assert!(bd.video_md_markdown.contains("pc_popup_diorama"));

        let proj = build_project_from_video_md(&bd);
        assert!(proj.layers.len() >= 5);
        assert_eq!(proj.review_notes.len(), 4);

        let exported = export_project_to_video_md(&proj);
        assert!(exported.contains("# VIDEO.md — Promo Papercraft"));
    }
}
