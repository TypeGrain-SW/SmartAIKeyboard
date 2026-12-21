// On-device language model engine, see tg_engine.h.
#include "tg_engine.h"

#include <atomic>
#include <chrono>
#include <mutex>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"

namespace tg {

class Engine {
  public:
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    std::string device;
    int n_batch = 512;
    std::atomic<bool> cancelled{false};
};

namespace {

/** Below this much room for the answer, a request is refused as too long. */
constexpr int MIN_ANSWER_TOKENS = 32;

std::once_flag g_backend_once;

void init_backend() {
    std::call_once(g_backend_once, [] { llama_backend_init(); });
}

bool is_npu(ggml_backend_dev_t dev) {
    return std::string(ggml_backend_dev_name(dev)).rfind("HTP", 0) == 0;
}

bool is_gpu(ggml_backend_dev_t dev) {
    const auto type = ggml_backend_dev_type(dev);
    return !is_npu(dev) && (type == GGML_BACKEND_DEVICE_TYPE_GPU || type == GGML_BACKEND_DEVICE_TYPE_IGPU);
}

// The first registered device of the wanted kind, or nullptr when the phone has none.
// The Hexagon backend leaves HTP0 out of the registry when its DSP session does not open.
ggml_backend_dev_t find_device(Device kind) {
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        if ((kind == Device::NPU && is_npu(dev)) || (kind == Device::GPU && is_gpu(dev))) {
            return dev;
        }
    }
    return nullptr;
}

const char * label(Device kind) {
    switch (kind) {
        case Device::NPU: return "NPU";
        case Device::GPU: return "GPU";
        default:          return "CPU";
    }
}

bool abort_requested(void * data) {
    return static_cast<Engine *>(data)->cancelled.load();
}

// Loads the model with every layer on one device (or none, for the CPU). nullptr when it fails.
Engine * try_load(const LoadOptions & options, Device kind, std::string & error) {
    ggml_backend_dev_t dev = nullptr;
    if (kind != Device::CPU) {
        dev = find_device(kind);
        if (dev == nullptr) {
            error += std::string(label(kind)) + ": not available. ";
            return nullptr;
        }
    }
    // An explicit, null-terminated list: with no list llama.cpp would spread layers over every device.
    ggml_backend_dev_t devices[2] = {dev, nullptr};

    llama_model_params mparams = llama_model_default_params();
    mparams.devices = devices;
    mparams.n_gpu_layers = dev ? 999 : 0;

    llama_model * model = llama_model_load_from_file(options.model_path.c_str(), mparams);
    if (model == nullptr) {
        error += std::string(label(kind)) + ": the model did not load. ";
        return nullptr;
    }

    auto * engine = new Engine();
    engine->model = model;
    // The NPU takes the prompt in bigger chunks; 1024 measured fastest on the Hexagon v81.
    engine->n_batch = kind == Device::NPU ? 1024 : 512;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = options.n_ctx;
    cparams.n_batch = engine->n_batch;
    cparams.n_ubatch = engine->n_batch;
    cparams.n_threads = options.n_threads;
    cparams.n_threads_batch = options.n_threads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
    cparams.abort_callback = abort_requested;
    cparams.abort_callback_data = engine;

    engine->ctx = llama_init_from_model(model, cparams);
    if (engine->ctx == nullptr) {
        error += std::string(label(kind)) + ": no context. ";
        llama_model_free(model);
        delete engine;
        return nullptr;
    }
    engine->device = std::string(label(kind)) + (dev ? std::string(" ") + ggml_backend_dev_name(dev) : "");
    return engine;
}

std::string token_piece(const llama_vocab * vocab, llama_token token) {
    char buf[256];
    const int n = llama_token_to_piece(vocab, token, buf, sizeof(buf), 0, false);
    if (n >= 0) {
        return std::string(buf, n);
    }
    std::string big(-n, '\0');
    llama_token_to_piece(vocab, token, big.data(), (int) big.size(), 0, false);
    return big;
}

bool tokenize(const llama_vocab * vocab, const std::string & text, std::vector<llama_token> & out) {
    const int n = -llama_tokenize(vocab, text.data(), (int) text.size(), nullptr, 0, true, true);
    if (n <= 0) {
        return false;
    }
    out.resize(n);
    return llama_tokenize(vocab, text.data(), (int) text.size(), out.data(), n, true, true) == n;
}

llama_sampler * make_sampler(const GenerateOptions & options) {
    llama_sampler * chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (options.temperature <= 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
        return chain;
    }
    llama_sampler_chain_add(chain, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(chain, llama_sampler_init_top_p(options.top_p, 1));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(options.temperature));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(options.seed));
    return chain;
}

double ms_since(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration<double, std::milli>(std::chrono::steady_clock::now() - start).count();
}

}  // namespace

size_t complete_utf8_prefix(const std::string & text) {
    size_t i = text.size();
    // Walk back over at most 3 continuation bytes to the lead byte of the last character.
    size_t back = 0;
    while (i > 0 && back < 4) {
        const auto c = static_cast<unsigned char>(text[i - 1]);
        if ((c & 0xC0) != 0x80) {
            size_t need = 1;
            if ((c & 0xE0) == 0xC0) {
                need = 2;
            } else if ((c & 0xF0) == 0xE0) {
                need = 3;
            } else if ((c & 0xF8) == 0xF0) {
                need = 4;
            }
            return back + 1 >= need ? text.size() : i - 1;
        }
        i--;
        back++;
    }
    return i;
}

std::string list_devices() {
    init_backend();
    std::string out;
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        ggml_backend_dev_t dev = ggml_backend_dev_get(i);
        out += ggml_backend_dev_name(dev);
        out += '\t';
        out += ggml_backend_dev_description(dev);
        out += '\n';
    }
    return out;
}

Engine * load(const LoadOptions & options, std::string & error) {
    init_backend();
    error.clear();
    std::vector<Device> order;
    if (options.device == Device::AUTO) {
        order = {Device::NPU, Device::GPU, Device::CPU};
    } else {
        order = {options.device};
    }
    for (Device kind : order) {
        if (Engine * engine = try_load(options, kind, error)) {
            error.clear();
            return engine;
        }
    }
    return nullptr;
}

std::string used_device(const Engine * engine) {
    return engine ? engine->device : "";
}

bool generate(Engine * engine, const std::string & prompt, const GenerateOptions & options,
              const PieceCallback & on_piece, Stats & stats, std::string & error) {
    stats = Stats();
    // The stop flag is not cleared here but by the caller (reset_cancel), so a cancel between the
    // caller's start and this call is kept: it stops the request before the prompt is read.
    if (engine->cancelled) {
        return true;
    }
    const llama_vocab * vocab = llama_model_get_vocab(engine->model);
    llama_memory_clear(llama_get_memory(engine->ctx), true);

    std::vector<llama_token> tokens;
    if (!tokenize(vocab, prompt, tokens)) {
        error = "The prompt could not be tokenized.";
        return false;
    }
    // The answer gets the room the prompt leaves in the context, up to max_tokens: callers count
    // characters, not tokens, and a dense script can take more tokens than they expect.
    // The request's own context when it asked for less than the loaded one (#645).
    const int loaded_ctx = (int) llama_n_ctx(engine->ctx);
    const int n_ctx = options.n_ctx > 0 ? std::min(options.n_ctx, loaded_ctx) : loaded_ctx;
    const int room = n_ctx - (int) tokens.size();
    if (room < MIN_ANSWER_TOKENS) {
        error = "The text is too long for the model.";
        return false;
    }
    const int max_tokens = std::min(options.max_tokens, room);
    stats.prompt_tokens = (int) tokens.size();

    const auto prompt_start = std::chrono::steady_clock::now();
    for (size_t i = 0; i < tokens.size(); i += engine->n_batch) {
        const int n = (int) std::min(tokens.size() - i, (size_t) engine->n_batch);
        const int rc = llama_decode(engine->ctx, llama_batch_get_one(tokens.data() + i, n));
        if (engine->cancelled) {
            return true;
        }
        if (rc != 0) {
            error = "The model failed to read the prompt (" + std::to_string(rc) + ").";
            return false;
        }
    }
    stats.prompt_ms = ms_since(prompt_start);

    llama_sampler * sampler = make_sampler(options);
    const auto gen_start = std::chrono::steady_clock::now();
    std::string pending;
    bool ok = true;
    for (int i = 0; i < max_tokens && !engine->cancelled; i++) {
        llama_token token = llama_sampler_sample(sampler, engine->ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) {
            break;
        }
        stats.generated_tokens++;
        pending += token_piece(vocab, token);
        const size_t ready = complete_utf8_prefix(pending);
        if (ready > 0) {
            const std::string piece = pending.substr(0, ready);
            pending.erase(0, ready);
            if (!on_piece(piece)) {
                break;
            }
        }
        const int rc = llama_decode(engine->ctx, llama_batch_get_one(&token, 1));
        if (rc != 0 && !engine->cancelled) {
            error = "The model failed while writing (" + std::to_string(rc) + ").";
            ok = false;
            break;
        }
    }
    stats.generate_ms = ms_since(gen_start);
    llama_sampler_free(sampler);
    return ok;
}

void cancel(Engine * engine) {
    if (engine) {
        engine->cancelled = true;
    }
}

void reset_cancel(Engine * engine) {
    if (engine) {
        engine->cancelled = false;
    }
}

void set_threads(Engine * engine, int n_threads) {
    if (engine && n_threads > 0) {
        llama_set_n_threads(engine->ctx, n_threads, n_threads);
    }
}

void release(Engine * engine) {
    if (engine == nullptr) {
        return;
    }
    llama_free(engine->ctx);
    llama_model_free(engine->model);
    delete engine;
}

}  // namespace tg
