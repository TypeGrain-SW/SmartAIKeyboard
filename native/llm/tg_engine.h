// On-device language model engine: llama.cpp on the Hexagon NPU, the GPU (OpenCL) or the CPU.
// Plain C++ so the JNI bridge (tg_jni.cpp) and the adb test tool (tg_cli.cpp) share it.
#pragma once

#include <cstdint>
#include <functional>
#include <string>

namespace tg {

// Where the model runs. AUTO tries the NPU, then the GPU, then the CPU.
enum class Device { AUTO, NPU, GPU, CPU };

struct LoadOptions {
    std::string model_path;
    Device device = Device::AUTO;
    int n_ctx = 2048;
    int n_threads = 4;
};

struct GenerateOptions {
    /** The most the answer may take; less when the prompt leaves less room in the context. */
    int max_tokens = 256;
    /**
     * The context this request may use, prompt and answer together: at most the loaded one. 0 (or more
     * than the loaded one) means the loaded context. A model loaded with a larger context for another
     * request still holds each request to its own (#645).
     */
    int n_ctx = 0;
    float temperature = 0.7f;
    float top_p = 0.95f;
    uint32_t seed = 0;
};

struct Stats {
    int prompt_tokens = 0;
    int generated_tokens = 0;
    double prompt_ms = 0;
    double generate_ms = 0;
};

class Engine;

// Called with each complete UTF-8 piece of the answer. Return false to stop early.
using PieceCallback = std::function<bool(const std::string & piece)>;

// One line per backend device: "name<TAB>description".
std::string list_devices();

// Loads the model on the first device that works. Returns nullptr and sets error on failure.
Engine * load(const LoadOptions & options, std::string & error);

// The device the model was loaded on: "NPU", "GPU" or "CPU", plus the backend name, e.g. "NPU HTP0".
std::string used_device(const Engine * engine);

// Generates an answer to an already formatted prompt (the chat format is the caller's job).
// Returns false and sets error on failure; a cancel is not a failure.
// It does not clear the stop flag: a cancel() that came after the caller's reset_cancel() but before
// this call stops it before it reads the prompt.
bool generate(Engine * engine, const std::string & prompt, const GenerateOptions & options,
              const PieceCallback & on_piece, Stats & stats, std::string & error);

// Sets the stop flag: a running generate() stops as soon as possible. Safe from any thread.
// The flag stays set until reset_cancel(); a new engine starts with it clear.
void cancel(Engine * engine);

// Clears the stop flag. The caller does it before each generate(), in the same step (under the same
// lock) in which it decides that the request runs, so no cancel falls between the two.
void reset_cancel(Engine * engine);

// Sets the threads the next generate() uses, for the prompt and the answer, on the loaded model: a
// warmer or cooler phone changes them without loading the model again (#645). Call it between
// generate() calls, on the thread that runs them.
void set_threads(Engine * engine, int n_threads);

void release(Engine * engine);

// Length of the longest prefix of text that ends on a complete UTF-8 character.
size_t complete_utf8_prefix(const std::string & text);

}  // namespace tg
