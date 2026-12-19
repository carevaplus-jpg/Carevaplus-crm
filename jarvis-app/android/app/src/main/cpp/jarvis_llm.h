// JARVIS offline brain: a small wrapper round llama.cpp, kept free of JNI so it can be
// tested on a computer with the same model the phone downloads.
#pragma once
#include <atomic>
#include <functional>
#include <string>
#include <vector>

struct llama_model;
struct llama_context;
struct llama_sampler;
struct llama_batch_ext;
struct llama_vocab;

namespace jarvis {

struct ChatMsg { std::string role; std::string content; };

class LocalLlm {
public:
    // Loads a GGUF model. Returns nullptr and fills error when it can't.
    static LocalLlm* load(const std::string& path, int n_ctx, int n_threads, std::string& error);
    ~LocalLlm();

    // Formats the chat with the model's own template and streams the reply. on_bytes gets
    // whole UTF-8 characters only (a Tamil letter is never split); return false to stop.
    // Returns the full reply, or an empty string and fills error.
    std::string generate(const std::vector<ChatMsg>& chat, int max_tokens, float temperature,
                         const std::function<bool(const std::string&)>& on_bytes, std::string& error);

    void stop() { stopping_ = true; }

    // Length of the longest prefix of s that is complete UTF-8.
    static size_t complete_utf8(const std::string& s);

private:
    LocalLlm() = default;
    llama_model* model_ = nullptr;
    llama_context* ctx_ = nullptr;
    llama_batch_ext* batch_ = nullptr;
    const llama_vocab* vocab_ = nullptr;
    std::atomic<bool> stopping_{false};
};

}  // namespace jarvis
