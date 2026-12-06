//! Auto-clipper engine (`Klip Otomatis`): YouTube URL parsing, transcript processing,
//! Indonesian/English filler word removal, viral moment scoring, SRT/word-caption generation,
//! and project creation.

use crate::model::*;
use crate::timeline::TimelineSession;
use hypeframe_config::AppResult;
use regex::Regex;
use uuid::Uuid;

const FILLER_WORDS: &[&str] = &[
    "eh", "ehh", "em", "emm", "emmm", "um", "umm", "uh", "uhh", "hmm", "anu", "ee", "eee",
];

/// Extracts a 11-char YouTube video ID from watch, shorts, youtu.be, or embed URLs.
pub fn extract_youtube_id(url: &str) -> Option<String> {
    let re = Regex::new(
        r"(?:youtube\.com/(?:watch\?v=|shorts/|embed/|live/)|youtu\.be/)([A-Za-z0-9_-]{11})",
    )
    .ok()?;
    re.captures(url.trim())
        .and_then(|c| c.get(1))
        .map(|m| m.as_str().to_string())
}

/// Builds timed word tokens from transcript segments, tagging filler words and keywords.
pub fn annotate_transcript(segments: &mut [TranscriptSegment], keywords: &[String]) {
    let kw_lower: Vec<String> = keywords
        .iter()
        .map(|k| k.trim().to_lowercase())
        .filter(|k| !k.is_empty())
        .collect();

    for seg in segments.iter_mut() {
        if seg.words.is_empty() {
            let tokens: Vec<&str> = seg.text.split_whitespace().collect();
            if tokens.is_empty() {
                continue;
            }
            let step = ((seg.end_sec - seg.start_sec).max(0.1)) / tokens.len() as f64;
            for (i, tok) in tokens.iter().enumerate() {
                let clean = tok
                    .trim_matches(|c: char| !c.is_alphanumeric())
                    .to_lowercase();
                let is_filler = FILLER_WORDS.contains(&clean.as_str());
                let is_keyword = kw_lower.iter().any(|k| clean == *k || clean.contains(k));
                seg.words.push(ClipWord {
                    word: (*tok).to_string(),
                    start_sec: seg.start_sec + step * i as f64,
                    end_sec: seg.start_sec + step * (i + 1) as f64,
                    is_filler,
                    is_keyword,
                });
            }
        } else {
            for w in &mut seg.words {
                let clean = w
                    .word
                    .trim_matches(|c: char| !c.is_alphanumeric())
                    .to_lowercase();
                w.is_filler = FILLER_WORDS.contains(&clean.as_str());
                w.is_keyword = kw_lower.iter().any(|k| clean == *k || clean.contains(k));
            }
        }
    }
}

/// Searches transcript segments for matching terms (case-insensitive).
pub fn search_transcript<'a>(
    segments: &'a [TranscriptSegment],
    query: &str,
) -> Vec<&'a TranscriptSegment> {
    let q = query.trim().to_lowercase();
    if q.is_empty() {
        return segments.iter().collect();
    }
    segments
        .iter()
        .filter(|s| s.text.to_lowercase().contains(&q))
        .collect()
}

/// Proposes high-retention short clip windows (15–60s) from transcript segments.
pub fn propose_clips_from_transcript(
    title: &str,
    segments: &[TranscriptSegment],
    focus_topic: Option<&str>,
    max_clips: usize,
) -> Vec<ClipProposal> {
    if segments.is_empty() {
        return Vec::new();
    }
    let focus_terms: Vec<String> = focus_topic
        .unwrap_or("")
        .split([',', ' '])
        .map(|s| s.trim().to_lowercase())
        .filter(|s| s.len() >= 3)
        .collect();

    let hook_triggers = [
        "rahasia", "ternyata", "tips", "cara", "jangan", "penting", "kenapa", "fakta", "gratis",
        "cuan", "viral", "kesalahan", "secret", "mistake", "how to", "why",
    ];

    let mut proposals = Vec::new();
    let window_sec = 30.0;
    let mut i = 0;

    while i < segments.len() {
        let start = segments[i].start_sec;
        let mut end = segments[i].end_sec;
        let mut combined = String::new();
        let mut j = i;
        while j < segments.len() && (segments[j].end_sec - start) <= window_sec {
            if !combined.is_empty() {
                combined.push(' ');
            }
            combined.push_str(&segments[j].text);
            end = segments[j].end_sec;
            j += 1;
        }
        let lower = combined.to_lowercase();
        let mut score: u8 = 62;
        for trig in &hook_triggers {
            if lower.contains(trig) {
                score = score.saturating_add(9);
            }
        }
        for term in &focus_terms {
            if lower.contains(term) {
                score = score.saturating_add(12);
            }
        }
        if lower.contains('?') || lower.contains('!') {
            score = score.saturating_add(5);
        }
        score = score.min(98);

        let snippet: String = combined.chars().take(54).collect();
        proposals.push(ClipProposal {
            id: Uuid::new_v4().to_string(),
            title: format!("Klip {} — {}", proposals.len() + 1, title),
            hook_title: if snippet.is_empty() {
                title.to_string()
            } else {
                snippet
            },
            start_sec: start,
            end_sec: end.max(start + 5.0),
            viral_score: score,
            reason: if !focus_terms.is_empty() {
                "Cocok dengan fokus topik dan memiliki kalimat pembuka kuat.".to_string()
            } else {
                "Memiliki hook retensi tinggi dan durasi pas untuk Reels/Shorts/TikTok.".to_string()
            },
            hashtags: vec!["#klip".into(), "#fyp".into(), "#shorts".into()],
            selected: true,
        });

        i = j.max(i + 1);
    }

    proposals.sort_by(|a, b| b.viral_score.cmp(&a.viral_score));
    proposals.truncate(max_clips.max(1));
    proposals
}

/// Converts selected clip proposals into editable 9:16 HypeFrame projects with captions, hook title, progress bar, and credit.
pub fn build_clip_project(
    source_path: &str,
    proposal: &ClipProposal,
    segments: &[TranscriptSegment],
    style: &CaptionStyle,
    fps: u32,
) -> AppResult<Project> {
    let duration_sec = (proposal.end_sec - proposal.start_sec).max(3.0);
    let mut session = TimelineSession::new(
        Project::new(&proposal.title, AspectRatio::Portrait9x16, fps, duration_sec.ceil() as u32, true),
    );
    session.project.caption = proposal.hashtags.join(" ");

    let total_frames = (duration_sec * fps as f64).round().max(1.0) as u32;
    session.set_duration_frames(total_frames)?;

    // 1. Base video layer trimmed to clip window
    let mut base = session.add_media_layer(
        LayerKind::Video,
        "Video Sumber",
        source_path,
        None,
        0,
        total_frames,
    );
    base.trim_start_frames = (proposal.start_sec * fps as f64).round() as u32;
    let _ = session.trim_clip(&base.id, base.trim_start_frames, total_frames);

    // 2. Optional Hook Title banner at start (first 3 seconds)
    let hook = if !style.hook_title.trim().is_empty() {
        style.hook_title.trim()
    } else {
        proposal.hook_title.trim()
    };
    if !hook.is_empty() {
        let mut hook_style = TextStyle::default();
        hook_style.font_size = style.font_size * 1.15;
        hook_style.color = "#14122B".to_string();
        hook_style.background_color = Some(style.highlight_color.clone());
        let l = session.add_text(hook, 0, (fps * 3).min(total_frames), Some(hook_style))?;
        let _ = session.update_layer_patch(&l.id, &serde_json::json!({ "y": 0.18 }));
    }

    // 3. Progress bar shape layer
    let bar = session.add_shape("progress_bar", &style.progress_bar_color, 0, total_frames);
    let _ = session.update_layer_patch(&bar.id, &serde_json::json!({ "y": 0.96 }));

    // 4. Optional Source Credit
    if !style.source_credit.trim().is_empty() {
        let mut credit_style = TextStyle::default();
        credit_style.font_size = 28.0;
        credit_style.color = "#BDB8E0".to_string();
        let l = session.add_text(style.source_credit.trim(), 0, total_frames, Some(credit_style))?;
        let _ = session.update_layer_patch(&l.id, &serde_json::json!({ "y": 0.08 }));
    }

    // 5. Subtitle / Word-by-word caption layers
    for seg in segments {
        if seg.end_sec <= proposal.start_sec || seg.start_sec >= proposal.end_sec {
            continue;
        }
        let words: Vec<&ClipWord> = seg
            .words
            .iter()
            .filter(|w| !(style.hide_fillers && w.is_filler))
            .collect();

        if style.word_by_word && !words.is_empty() {
            for chunk in words.chunks(3) {
                let c_start = (chunk.first().map(|w| w.start_sec).unwrap_or(seg.start_sec) - proposal.start_sec).max(0.0);
                let c_end = (chunk.last().map(|w| w.end_sec).unwrap_or(seg.end_sec) - proposal.start_sec).max(c_start + 0.2);
                let from_f = (c_start * fps as f64).round() as u32;
                let dur_f = ((c_end - c_start) * fps as f64).round().max(3.0) as u32;
                let mut text = chunk
                    .iter()
                    .map(|w| w.word.as_str())
                    .collect::<Vec<_>>()
                    .join(" ");
                if !style.show_punctuation {
                    text = text
                        .chars()
                        .filter(|c| !matches!(c, '.' | ',' | ';' | ':'))
                        .collect();
                }
                if text.trim().is_empty() {
                    continue;
                }
                let has_kw = style.highlight_keywords && chunk.iter().any(|w| w.is_keyword);
                let mut ts = TextStyle::default();
                ts.font_size = style.font_size;
                ts.color = if has_kw {
                    style.keyword_color.clone()
                } else {
                    style.highlight_color.clone()
                };
                let l = session.add_text(&text, from_f, dur_f, Some(ts))?;
                let _ = session.update_layer_patch(&l.id, &serde_json::json!({ "y": 0.78 }));
            }
        } else if !seg.text.trim().is_empty() {
            let from_f = ((seg.start_sec - proposal.start_sec).max(0.0) * fps as f64).round() as u32;
            let dur_f = ((seg.end_sec - seg.start_sec).max(0.5) * fps as f64).round() as u32;
            let mut ts = TextStyle::default();
            ts.font_size = style.font_size;
            let l = session.add_text(&seg.text, from_f, dur_f, Some(ts))?;
            let _ = session.update_layer_patch(&l.id, &serde_json::json!({ "y": 0.78 }));
        }
    }

    Ok(session.project)
}

/// Generates standard SRT subtitle text from transcript segments.
pub fn export_srt(segments: &[TranscriptSegment], hide_fillers: bool) -> String {
    let mut out = String::new();
    for (idx, seg) in segments.iter().enumerate() {
        let text = if hide_fillers && !seg.words.is_empty() {
            seg.words
                .iter()
                .filter(|w| !w.is_filler)
                .map(|w| w.word.as_str())
                .collect::<Vec<_>>()
                .join(" ")
        } else {
            seg.text.clone()
        };
        if text.trim().is_empty() {
            continue;
        }
        out.push_str(&format!(
            "{}\n{} --> {}\n{}\n\n",
            idx + 1,
            fmt_srt_time(seg.start_sec),
            fmt_srt_time(seg.end_sec),
            text.trim()
        ));
    }
    out
}

fn fmt_srt_time(sec: f64) -> String {
    let total_ms = (sec.max(0.0) * 1000.0).round() as u64;
    let h = total_ms / 3_600_000;
    let m = (total_ms % 3_600_000) / 60_000;
    let s = (total_ms % 60_000) / 1_000;
    let ms = total_ms % 1_000;
    format!("{h:02}:{m:02}:{s:02},{ms:03}")
}
