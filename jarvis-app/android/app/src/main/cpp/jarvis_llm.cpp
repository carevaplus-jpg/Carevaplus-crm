#include "jarvis_llm.h"

#include "llama.h"

#include <algorithm>
#include <cstring>
#include <mutex>

namespace jarvis {

static std::once_flag g_backend_once;

size_t LocalLlm::complete_utf8(const std::string& s) {
    size_t i = s.size();
    // Walk back at most 3 bytes to find the start of the last character.
    size_t back = 0;
    while (back < 4 && i > 0) {
        unsigned char c = static_cast<unsigned char>(s[i - 1]);
        if ((c & 0xC0) != 0x80) {  // a start byte (or ASCII)
            size_t need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 1;
            return (back + 1 >= need) ? s.size() : i - 1;
        }
        --i;
        ++back;
    }
    return s.size();
}

LocalLlm* LocalLlm::load(const std::string& path, int n_ctx, int n_threads, std::string& error) {
    std::call_once(g_backend_once, [] {
        llama_log_set([](enum ggml_log_level, const char*, void*) {}, nullptr);
        llama_backend_init();
    });
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model* model = llama_model_load_from_file(path.c_str(), mp);
    if (!model) { error = "could not load the model file"; return nullptr; }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = n_ctx;
    cp.n_batch = 512;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads;
    llama_context* ctx = llama_init_from_model(model, cp);
    if (!ctx) { llama_model_free(model); error = "not enough memory for the model"; return nullptr; }

    auto* llm = new LocalLlm();
    llm->model_ = model;
    llm->ctx_ = ctx;
    llm->vocab_ = llama_model_get_vocab(model);
    llm->batch_ = llama_batch_ext_init(ctx);
    return llm;
}

LocalLlm::~LocalLlm() {
    if (batch_) llama_batch_ext_free(batch_);
    if (ctx_) llama_free(ctx_);
    if (model_) llama_model_free(model_);
}

std::string LocalLlm::generate(const std::vector<ChatMsg>& chat, int max_tokens, float temperature,
                               const std::function<bool(const std::string&)>& on_bytes, std::string& error) {
    stopping_ = false;
    // 1. Chat template from the model itself.
    std::vector<llama_chat_message> msgs;
    msgs.reserve(chat.size());
    for (auto& m : chat) msgs.push_back({m.role.c_str(), m.content.c_str()});
    const char* tmpl = llama_model_chat_template(model_, nullptr);
    std::vector<char> buf(8192);
    int len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t)buf.size());
    if (len > (int)buf.size()) {
        buf.resize(len);
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t)buf.size());
    }
    if (len < 0) { error = "the model's chat format isn't supported"; return {}; }
    std::string prompt(buf.data(), len);

    // 2. Tokens.
    int n = -llama_tokenize(vocab_, prompt.c_str(), (int32_t)prompt.size(), nullptr, 0, true, true);
    std::vector<llama_token> tokens(n);
    if (llama_tokenize(vocab_, prompt.c_str(), (int32_t)prompt.size(), tokens.data(), n, true, true) < 0) {
        error = "could not read the question"; return {};
    }
    const int n_ctx = (int)llama_n_ctx(ctx_);
    if ((int)tokens.size() + max_tokens > n_ctx) {
        error = "the question is too long for the phone model"; return {};
    }

    // 3. Fresh start each time: the app sends the recent conversation with every question.
    llama_memory_clear(llama_get_memory(ctx_), true);

    llama_sampler* smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab_), 64, 1.1f, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    auto decode = [&](const llama_token* toks, int count, int pos0) -> bool {
        const int n_batch = (int)llama_n_batch(ctx_);
        for (int start = 0; start < count; start += n_batch) {
            const int m = std::min(n_batch, count - start);
            llama_batch_ext_clear(batch_);
            for (int i = 0; i < m; ++i) {
                const int idx = llama_batch_ext_add_token(batch_, 0, toks[start + i]);
                if (idx < 0) return false;
                const llama_pos pos = pos0 + start + i;
                llama_batch_ext_set_pos(batch_, idx, &pos);
            }
            llama_batch_ext_set_output_logits(batch_, m - 1, true);
            if (llama_process(ctx_, LLAMA_PROCESS_TYPE_DECODE, batch_) != 0) return false;
        }
        return true;
    };

    std::string reply, pending;
    int pos = (int)tokens.size();
    if (!decode(tokens.data(), (int)tokens.size(), 0)) {
        llama_sampler_free(smpl); error = "the phone model failed to read the question"; return {};
    }
    for (int i = 0; i < max_tokens && !stopping_; ++i) {
        llama_token t = llama_sampler_sample(smpl, ctx_, -1);
        if (llama_vocab_is_eog(vocab_, t)) break;
        char piece[256];
        int pn = llama_token_to_piece(vocab_, t, piece, sizeof(piece), 0, false);
        if (pn > 0) {
            pending.append(piece, pn);
            size_t ok = complete_utf8(pending);
            if (ok > 0) {
                std::string out = pending.substr(0, ok);
                pending.erase(0, ok);
                reply += out;
                if (!on_bytes(out)) break;
            }
        }
        if (!decode(&t, 1, pos++)) { error = "the phone model stopped"; break; }
    }
    llama_sampler_free(smpl);
    return reply;
}

}  // namespace jarvis
