//! What must hold whatever comes: broken files, wrong languages, freed ids. And, with the real models, that the texts
//! are the ones measured for #1198. Those tests need files that are not in the repository, so they are asked for:
//!
//!   TINYASR_MODELS=<folder with en-ru-uk.tzf, he.tzf, silero_vad.onnx>
//!   TINYASR_KNOWN=<folder with ru_ru_file.out and he_il_file.out: a WAV file, a tab, its text in each line>
//!   cargo test --release -- --include-ignored

use std::path::PathBuf;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::time::{Duration, Instant};
use typegrain_tinyasr::engine::*;

fn folder(name: &str) -> PathBuf {
    std::env::var_os(name).unwrap_or_else(|| panic!("set {name}")).into()
}

fn model(name: &str) -> i64 {
    let dir = folder("TINYASR_MODELS");
    load(dir.join(name).to_str().unwrap(), dir.join("silero_vad.onnx").to_str().unwrap()).expect("the model loads")
}

fn recognize_once(model: i64, language: &str, samples: &[f32]) -> Option<String> {
    let id = open_recording(model, language, vec![])?;
    let text = recognize(id, samples);
    free(id);
    text
}

/// 16 kHz 16-bit mono.
fn wav(path: &str) -> Vec<f32> {
    let bytes = std::fs::read(path).unwrap();
    let size = |at: usize| u32::from_le_bytes(bytes[at..at + 4].try_into().unwrap()) as usize;
    let mut at = 12;
    while &bytes[at..at + 4] != b"data" {
        at += 8 + size(at + 4) + size(at + 4) % 2;
    }
    let end = (at + 8 + size(at + 4)).min(bytes.len());
    bytes[at + 8..end].chunks_exact(2).map(|it| i16::from_le_bytes([it[0], it[1]]) as f32 / 32768.0).collect()
}

fn known(name: &str) -> Vec<(String, String)> {
    let text = std::fs::read_to_string(folder("TINYASR_KNOWN").join(name)).unwrap();
    text.lines().map(|it| it.split_once('\t').unwrap()).map(|(a, b)| (a.into(), b.into())).collect()
}

#[test]
fn broken_files_and_unknown_ids_are_errors() {
    let dir = std::env::temp_dir().join(format!("typegrain_tinyasr_{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let (broken, empty) = (dir.join("broken"), dir.join("empty"));
    std::fs::write(&broken, [b"TZF7".as_slice(), &[0xff; 4096]].concat()).unwrap();
    std::fs::write(&empty, []).unwrap();
    let missing = dir.join("missing");
    for recognizer in [&broken, &empty, &missing] {
        for detector in [&broken, &empty, &missing] {
            assert_eq!(load(recognizer.to_str().unwrap(), detector.to_str().unwrap()), None);
        }
    }
    std::fs::remove_dir_all(&dir).unwrap();
    for id in [i64::MIN, -1, 0, 1, 77, i64::MAX] {
        assert_eq!(open_recording(id, "ru", vec![]), None);
        assert_eq!(open_live(id, "ru", vec![], false), None);
        assert_eq!(open_detector(id), None);
        assert_eq!(recognize(id, &[0.0; 1600]), None);
        assert_eq!(push(id, &[0.0; 1600]), None);
        assert_eq!(finish(id), None);
        assert_eq!(speech(id, &[0.0; WINDOW]), None);
        free(id);
    }
}

#[test]
fn a_panic_is_an_error() {
    assert_eq!(guarded(|| -> Option<i32> { panic!("with a text") }), None);
    assert_eq!(guarded(|| Some(3)), Some(3));
}

#[test]
#[ignore = "needs the models"]
fn a_cut_off_model_is_an_error() {
    let dir = folder("TINYASR_MODELS");
    let whole = std::fs::read(dir.join("he.tzf")).unwrap();
    let vad = dir.join("silero_vad.onnx");
    let cut = std::env::temp_dir().join(format!("typegrain_tinyasr_cut_{}", std::process::id()));
    for size in [8, 1000, whole.len() / 2, whole.len() - 1] {
        std::fs::write(&cut, &whole[..size]).unwrap();
        assert_eq!(load(cut.to_str().unwrap(), vad.to_str().unwrap()), None, "{size} bytes");
    }
    std::fs::remove_file(&cut).unwrap();
    assert_eq!(load(vad.to_str().unwrap(), vad.to_str().unwrap()), None);
    assert_eq!(load(dir.join("he.tzf").to_str().unwrap(), dir.join("he.tzf").to_str().unwrap()), None);
}

#[test]
#[ignore = "needs the models"]
fn a_wrong_language_or_a_wrong_kind_of_id_is_an_error() {
    let hebrew = model("he.tzf");
    for language in ["ru", "", "he,ru", "xx", "\u{5e2}"] {
        assert_eq!(open_recording(hebrew, language, vec![]), None, "{language}");
        assert_eq!(open_live(hebrew, language, vec![], true), None, "{language}");
    }
    let detector = open_detector(hebrew).unwrap();
    assert_eq!(recognize(hebrew, &[0.0; 1600]), None);
    assert_eq!(push(detector, &[0.0; 1600]), None);
    assert_eq!(speech(detector, &[0.0; 5]), None);
    assert!(speech(detector, &[0.0; WINDOW]).unwrap() < 0.3);
    for samples in [vec![], vec![0.0; 1], vec![0.0; 40_000], vec![f32::NAN; 40_000], vec![f32::INFINITY; 40_000], vec![1e30; 40_000]] {
        recognize_once(hebrew, "he", &samples); // any answer, no crash
    }
    assert!(recognize_once(hebrew, "he", &[0.0; 40_000]).unwrap().is_empty());
    free(detector);
    free(hebrew);
}

#[test]
#[ignore = "needs the models"]
fn free_while_it_works() {
    let russian = model("en-ru-uk.tzf");
    let sound: Vec<f32> = known("ru_ru_file.out").iter().take(12).flat_map(|it| wav(&it.0)).collect();
    // The recording itself: it stops at the next sentence.
    let recording = open_recording(russian, "ru", vec![]).unwrap();
    let whole = Instant::now();
    assert!(!recognize(recording, &sound).unwrap().is_empty());
    let whole = whole.elapsed();
    let began = Instant::now();
    std::thread::scope(|all| {
        let work = all.spawn(|| recognize(recording, &sound));
        std::thread::sleep(whole / 10);
        free(recording);
        assert_eq!(work.join().unwrap(), None);
    });
    assert!(began.elapsed() < whole * 3 / 4, "{:?} of {whole:?}", began.elapsed());
    // The model under a recording, a live session and a detector: they go on, and the memory goes with the last of them.
    let recording = open_recording(russian, "ru", vec![]).unwrap();
    let live = open_live(russian, "ru", vec![], false).unwrap();
    let detector = open_detector(russian).unwrap();
    std::thread::scope(|all| {
        let work = all.spawn(|| recognize(recording, &sound[..160_000]));
        let typing = all.spawn(|| sound[..160_000].chunks(1600).map(|it| push(live, it)).filter(Option::is_some).count());
        std::thread::sleep(Duration::from_millis(50));
        free(russian);
        assert!(!work.join().unwrap().unwrap().is_empty());
        assert_eq!(typing.join().unwrap(), 100);
    });
    assert!(speech(detector, &sound[..WINDOW]).is_some());
    assert_eq!(open_recording(russian, "ru", vec![]), None);
    // A live session under its own feet.
    std::thread::scope(|all| {
        let typing = all.spawn(|| sound.chunks(1600).map(|it| push(live, it)).filter(Option::is_none).count());
        std::thread::sleep(Duration::from_millis(50));
        free(live);
        assert!(typing.join().unwrap() > 0);
    });
    free(recording);
    free(detector);
}

/// The texts of `file`, sentence by sentence, on three threads.
fn same_texts(name: &str, language: &str, file: &str) {
    let model = model(name);
    let known = known(file);
    let (next, same) = (AtomicUsize::new(0), AtomicUsize::new(0));
    std::thread::scope(|all| {
        for _ in 0..3 {
            all.spawn(|| {
                while let Some((path, text)) = known.get(next.fetch_add(1, Ordering::Relaxed)) {
                    let heard = recognize_once(model, language, &wav(path)).unwrap();
                    if heard.trim() == text {
                        same.fetch_add(1, Ordering::Relaxed);
                    } else {
                        println!("{path}\n  known {text}\n  heard {}", heard.trim());
                    }
                }
            });
        }
    });
    free(model);
    assert_eq!(same.into_inner(), known.len());
}

#[test]
#[ignore = "needs the models and the recordings"]
fn russian_as_measured() {
    same_texts("en-ru-uk.tzf", "ru", "ru_ru_file.out");
}

#[test]
#[ignore = "needs the models and the recordings"]
fn hebrew_as_measured() {
    same_texts("he.tzf", "he", "he_il_file.out");
}

/// The share of `a`'s words that are not in `b` in the same order.
fn lost(a: &str, b: &str) -> f32 {
    let (a, b): (Vec<_>, Vec<_>) = (a.split_whitespace().collect(), b.split_whitespace().collect());
    let mut row = vec![0; b.len() + 1];
    for x in &a {
        let mut before = 0;
        for (j, y) in b.iter().enumerate() {
            let here = row[j + 1];
            row[j + 1] = if x == y { before + 1 } else { here.max(row[j]) };
            before = here;
        }
    }
    1.0 - row[b.len()] as f32 / a.len() as f32
}

/// Not word for word: a live session spaces its second looks by the clock, so its text is not the same every time.
#[test]
#[ignore = "needs the models and the recordings"]
fn live_text_comes_early_and_ends_close_to_the_measured_one() {
    for (name, language, file) in [("en-ru-uk.tzf", "ru", "ru_ru_live.out"), ("he.tzf", "he", "he_il_live.out")] {
        let model = model(name);
        let (mut all, mut all_heard) = (String::new(), String::new());
        for (path, text) in known(file).iter().take(5) {
            let live = open_live(model, language, vec![], language == "he").unwrap(); // as the app does
            let sound = wav(path);
            let (mut fixed, mut first) = (String::new(), None);
            for (at, block) in sound.chunks(1600).enumerate() {
                let change = push(live, block).unwrap();
                fixed += &change.fixed;
                if change.open.is_some_and(|it| !it.is_empty()) {
                    first.get_or_insert(at);
                }
            }
            fixed += &finish(live).unwrap().fixed;
            assert!(first.unwrap() < sound.len() / 1600 / 2, "{first:?}");
            assert_eq!(finish(live).unwrap(), Change::default(), "nothing comes after the end");
            free(live);
            all += &format!(" {text}");
            all_heard += &fixed;
        }
        free(model);
        assert!(lost(&all, &all_heard) < 0.15, "{language}: {}", lost(&all, &all_heard));
    }
}
