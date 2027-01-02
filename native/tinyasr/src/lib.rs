//! The JNI side of [`engine`], for voice/own/NativeTinyAsr.kt. Texts cross it as UTF-8 bytes, as Java's own "modified
//! UTF-8" is another encoding. 0 and null mean that it did not work.

pub mod engine;

use std::ffi::c_void;
use std::ptr::null_mut;

/// A JNIEnv: a pointer to a table of functions, whose places the JNI specification fixes for good. Only these five
/// are needed, so there is no crate for it.
type Env = *mut *const [*const c_void; 233];
type Object = *mut c_void;

const GET_ARRAY_LENGTH: usize = 171;
const NEW_BYTE_ARRAY: usize = 176;
const GET_BYTE_ARRAY_REGION: usize = 200;
const GET_FLOAT_ARRAY_REGION: usize = 205;
const SET_BYTE_ARRAY_REGION: usize = 208;

/// SAFETY for all below: Java calls them with its own valid `env` and with arrays of the declared types or null, and
/// each function pointer is cast to its type in jni.h.
unsafe fn function(env: Env, place: usize) -> *const c_void {
    unsafe { (**env)[place] }
}

fn length(env: Env, array: Object) -> Option<usize> {
    if array.is_null() {
        return None;
    }
    let call: extern "system" fn(Env, Object) -> i32 = unsafe { std::mem::transmute(function(env, GET_ARRAY_LENGTH)) };
    usize::try_from(call(env, array)).ok()
}

fn floats(env: Env, array: Object) -> Option<Vec<f32>> {
    let mut to = vec![0f32; length(env, array)?];
    let call: extern "system" fn(Env, Object, i32, i32, *mut f32) = unsafe { std::mem::transmute(function(env, GET_FLOAT_ARRAY_REGION)) };
    call(env, array, 0, to.len() as i32, to.as_mut_ptr());
    Some(to)
}

fn text(env: Env, array: Object) -> Option<String> {
    let mut to = vec![0u8; length(env, array)?];
    let call: extern "system" fn(Env, Object, i32, i32, *mut u8) = unsafe { std::mem::transmute(function(env, GET_BYTE_ARRAY_REGION)) };
    call(env, array, 0, to.len() as i32, to.as_mut_ptr());
    String::from_utf8(to).ok()
}

/// Null when Java has no memory for it; its OutOfMemoryError is thrown on return then.
fn bytes(env: Env, text: &str) -> Object {
    let Ok(size) = i32::try_from(text.len()) else { return null_mut() };
    let new: extern "system" fn(Env, i32) -> Object = unsafe { std::mem::transmute(function(env, NEW_BYTE_ARRAY)) };
    let array = new(env, size);
    if !array.is_null() {
        let set: extern "system" fn(Env, Object, i32, i32, *const u8) = unsafe { std::mem::transmute(function(env, SET_BYTE_ARRAY_REGION)) };
        set(env, array, 0, size, text.as_ptr());
    }
    array
}

/// One word a line.
fn lines(text: &str) -> Vec<String> {
    text.lines().map(str::to_owned).collect()
}

/// The fixed words; then, when the open ones changed, a zero and those.
fn change(env: Env, change: Option<engine::Change>) -> Object {
    let Some(it) = change else { return null_mut() };
    bytes(env, &it.open.map_or(it.fixed.clone(), |open| format!("{}\0{open}", it.fixed)))
}

macro_rules! java {
    ($name:ident($env:ident $(, $arg:ident: $type:ty)*) -> $out:ty, $none:expr, $body:expr) => {
        #[unsafe(no_mangle)]
        pub extern "system" fn $name($env: Env, _this: Object $(, $arg: $type)*) -> $out {
            engine::guarded(|| $body).unwrap_or($none)
        }
    };
}

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_load0(env, recognizer: Object, detector: Object) -> i64, 0, {
    engine::load(&text(env, recognizer)?, &text(env, detector)?)
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_openRecording0(env, model: i64, language: Object, words: Object) -> i64, 0, {
    engine::open_recording(model, &text(env, language)?, lines(&text(env, words)?))
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_recognize0(env, recording: i64, samples: Object) -> Object, null_mut(), {
    Some(bytes(env, &engine::recognize(recording, &floats(env, samples)?)?))
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_openLive0(env, model: i64, language: Object, words: Object, low_cpu: u8) -> i64, 0, {
    engine::open_live(model, &text(env, language)?, lines(&text(env, words)?), low_cpu != 0)
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_push0(env, live: i64, samples: Object) -> Object, null_mut(), {
    Some(change(env, engine::push(live, &floats(env, samples)?)))
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_finish0(env, live: i64) -> Object, null_mut(), {
    Some(change(env, engine::finish(live)))
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_openDetector0(_env, model: i64) -> i64, 0, {
    engine::open_detector(model)
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_speech0(env, detector: i64, window: Object) -> f32, -1.0, {
    engine::speech(detector, &floats(env, window)?)
});

java!(Java_com_github_dm17ryk_smartaikeyboard_voice_own_NativeTinyAsr_free0(_env, id: i64) -> (), (), {
    engine::free(id);
    Some(())
});
