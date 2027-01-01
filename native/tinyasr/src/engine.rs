//! TinyASR behind numbers instead of pointers, so that nothing the app does can touch freed memory: each model,
//! recording, live session and detector has an id, and an unknown or freed id is an error, never a crash.
//!
//! [`free`] may come from any thread at any time. Who works with the thing keeps it alive until the work is done;
//! a recording that is freed meanwhile stops at its next sentence.
//!
//! Sound and text are never logged, and no message of an error leaves this library: it may hold a word.

use std::collections::HashMap;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, LazyLock, Mutex, MutexGuard, Once, PoisonError};
use tinyasr::{DEFAULT_BEAM, Event, Models, Options, Session, Transcription, Vad, VadState, Word};

/// What a detector takes at a time.
pub const WINDOW: usize = 512;

struct Model {
    models: Models,
    /// The speech detector once more, for the app's own look for pauses: [`Models`] keeps its own to itself.
    vad: Vad,
}

struct Recording {
    model: Arc<Model>,
    language: String,
    words: Vec<String>,
    freed: AtomicBool,
}

/// `session` borrows from `_model`. Fields are dropped in order, so the session goes first.
struct Live {
    session: Session<'static>,
    _model: Arc<Model>,
}

// SAFETY: a session is not Send only because of its clock, a Box<dyn Fn>, and `open_live` never gives it one.
// It is used by one thread at a time, under its mutex.
unsafe impl Send for Live {}

struct Detector {
    model: Arc<Model>,
    state: Mutex<VadState>,
}

#[derive(Clone)]
enum Item {
    Model(Arc<Model>),
    Recording(Arc<Recording>),
    Live(Arc<Mutex<Live>>),
    Detector(Arc<Detector>),
}

#[derive(Default)]
struct Items {
    last: i64,
    map: HashMap<i64, Item>,
}

static ITEMS: LazyLock<Mutex<Items>> = LazyLock::new(Mutex::default);

/// Held only to look something up or to put it in or out, never during work.
fn items() -> MutexGuard<'static, Items> {
    ITEMS.lock().unwrap_or_else(PoisonError::into_inner)
}

fn add(item: Item) -> i64 {
    let mut items = items();
    items.last += 1;
    let id = items.last;
    items.map.insert(id, item);
    id
}

fn find(id: i64) -> Option<Item> {
    items().map.get(&id).cloned()
}

fn model(id: i64) -> Option<Arc<Model>> {
    match find(id)? {
        Item::Model(it) => Some(it),
        _ => None,
    }
}

/// A panic inside becomes None. What it was working on may be half done; its mutex is poisoned then, and every later
/// use of it is an error too.
pub fn guarded<T>(work: impl FnOnce() -> Option<T>) -> Option<T> {
    static QUIET: Once = Once::new();
    // The usual hook prints the message of the panic, which may quote a text.
    QUIET.call_once(|| std::panic::set_hook(Box::new(|_| {})));
    catch_unwind(AssertUnwindSafe(work)).ok().flatten()
}

/// Loads a model (.tzf, unpacked) and the speech detector (silero_vad.onnx). Each call works on the caller's one
/// thread: that is enough for these models, and the keyboard needs the other cores.
pub fn load(recognizer: &str, detector: &str) -> Option<i64> {
    guarded(|| {
        let vad = Vad::from_onnx(&std::fs::read(detector).ok()?).ok()?;
        let models = Models::load_file(recognizer, detector).ok()?;
        Some(add(Item::Model(Arc::new(Model { models, vad }))))
    })
}

/// A whole piece of speech in `language`, which must be one of the model's; `words` are the user's own, which the
/// search prefers.
pub fn open_recording(id: i64, language: &str, words: Vec<String>) -> Option<i64> {
    guarded(|| {
        let model = model(id)?;
        Transcription::new(&model.models, language, DEFAULT_BEAM).ok()?;
        Some(add(Item::Recording(Arc::new(Recording { model, language: language.into(), words, freed: AtomicBool::new(false) }))))
    })
}

/// The text of `samples`; None as well when it was freed meanwhile.
pub fn recognize(id: i64, samples: &[f32]) -> Option<String> {
    guarded(|| {
        let Item::Recording(it) = find(id)? else { return None };
        let mut work = Transcription::new(&it.model.models, &it.language, DEFAULT_BEAM).ok()?;
        work.set_context_phrases(&phrases(&it.words), 0.0);
        work.push(samples);
        work.finish();
        let mut text = String::new();
        for words in work.by_ref() {
            if it.freed.load(Ordering::Relaxed) {
                return None;
            }
            append(&mut text, &words);
        }
        Some(text)
    })
}

/// Live text in `language`. `low_cpu`: the newest sentence is recognized again less often.
pub fn open_live(id: i64, language: &str, words: Vec<String>, low_cpu: bool) -> Option<i64> {
    guarded(|| {
        let model = model(id)?;
        // SAFETY: `Live` keeps the model alive for longer than the session, and an Arc's content does not move.
        let models: &'static Models = unsafe { &*(&raw const model.models) };
        let mut session = Session::new(models, language, Options { low_cpu, ..Options::default() }).ok()?;
        session.set_context_phrases(&phrases(&words), 0.0);
        Some(add(Item::Live(Arc::new(Mutex::new(Live { session, _model: model })))))
    })
}

/// What more sound changed in the live text.
#[derive(Debug, Default, PartialEq)]
pub struct Change {
    /// Words that are final now, to be put after the earlier ones: with the space before them, where there is one.
    pub fixed: String,
    /// All words that may still change, in place of the earlier ones; None when they are the same as before.
    pub open: Option<String>,
}

pub fn push(id: i64, samples: &[f32]) -> Option<Change> {
    live(id, |session| session.push(samples))
}

/// No more sound comes: all that is left becomes final.
pub fn finish(id: i64) -> Option<Change> {
    live(id, |session| session.finish())
}

fn live(id: i64, work: impl FnOnce(&mut Session<'static>) -> Vec<Event>) -> Option<Change> {
    guarded(|| {
        let Item::Live(it) = find(id)? else { return None };
        let events = work(&mut it.lock().ok()?.session);
        let mut change = Change::default();
        for event in events {
            match event {
                Event::Commit(words) => append(&mut change.fixed, &words),
                Event::Partial { open, tail } => {
                    let mut text = String::new();
                    append(&mut text, &open);
                    append(&mut text, &tail);
                    change.open = Some(text);
                }
                // Only with a model for paragraphs, which is never loaded; and the numbers at a pause.
                Event::Replace(_) | Event::Eou { .. } => {}
            }
        }
        Some(change)
    })
}

/// A listener for speech in sound that comes in windows of [`WINDOW`] samples.
pub fn open_detector(id: i64) -> Option<i64> {
    guarded(|| Some(add(Item::Detector(Arc::new(Detector { model: model(id)?, state: Mutex::default() })))))
}

/// How sure it is, 0 to 1, that `window` is speech.
pub fn speech(id: i64, window: &[f32]) -> Option<f32> {
    guarded(|| {
        let Item::Detector(it) = find(id)? else { return None };
        if window.len() != WINDOW {
            return None;
        }
        Some(it.model.vad.chunk(&mut *it.state.lock().ok()?, window))
    })
}

/// Lets go of anything that has an id; an id that is gone already is fine.
pub fn free(id: i64) {
    guarded(|| {
        let item = items().map.remove(&id); // dropped after the lock
        if let Some(Item::Recording(it)) = &item {
            it.freed.store(true, Ordering::Relaxed);
        }
        Some(())
    });
}

/// How many ids are in use, for the tests.
pub fn in_use() -> usize {
    items().map.len()
}

fn phrases(words: &[String]) -> Vec<&str> {
    words.iter().map(String::as_str).filter(|it| !it.trim().is_empty()).collect()
}

fn append(text: &mut String, words: &[Word]) {
    for word in words {
        if !word.join {
            text.push(' ');
        }
        text.push_str(word.text.trim());
    }
}
