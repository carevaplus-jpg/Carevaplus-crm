// Usage: jarvis_llm_test [model.gguf]. Without a model it only checks the UTF-8 splitter.
#include <cassert>
#include <chrono>
#include <cstdio>
#include "jarvis_llm.h"

using jarvis::LocalLlm;

static int fails = 0;
#define CHECK(c) do { if (!(c)) { std::printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #c); ++fails; } } while (0)

int main(int argc, char** argv) {
    // UTF-8: "தமிழ்" is 15 bytes; a cut inside a letter must hold the letter back.
    std::string tamil = "\xE0\xAE\xA4\xE0\xAE\xAE\xE0\xAE\xBF\xE0\xAE\xB4\xE0\xAF\x8D";
    CHECK(LocalLlm::complete_utf8(tamil) == 15);
    CHECK(LocalLlm::complete_utf8(tamil.substr(0, 14)) == 12);
    CHECK(LocalLlm::complete_utf8(tamil.substr(0, 13)) == 12);
    CHECK(LocalLlm::complete_utf8("abc") == 3);
    CHECK(LocalLlm::complete_utf8("ab\xF0\x9F\x98") == 2);
    CHECK(LocalLlm::complete_utf8("ab\xF0\x9F\x98\x80") == 6);
    if (argc < 2) { std::printf(fails ? "FAILED\n" : "utf8 ok\n"); return fails ? 1 : 0; }

    std::string err;
    auto t0 = std::chrono::steady_clock::now();
    LocalLlm* llm = LocalLlm::load(argv[1], 2048, 4, err);
    CHECK(llm != nullptr);
    if (!llm) { std::printf("load error: %s\n", err.c_str()); return 1; }
    auto t1 = std::chrono::steady_clock::now();
    std::printf("loaded in %lld ms\n", (long long)std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count());

    auto ask = [&](const std::vector<jarvis::ChatMsg>& chat) {
        std::string streamed;
        int pieces = 0;
        auto s = std::chrono::steady_clock::now();
        std::string r = llm->generate(chat, 120, 0.3f, [&](const std::string& p) { streamed += p; ++pieces; return true; }, err);
        auto e = std::chrono::steady_clock::now();
        std::printf("[%d pieces, %lld ms] %s\n", pieces, (long long)std::chrono::duration_cast<std::chrono::milliseconds>(e - s).count(), r.c_str());
        CHECK(err.empty());
        CHECK(r == streamed);
        CHECK(LocalLlm::complete_utf8(r) == r.size());
        return r;
    };
    std::vector<jarvis::ChatMsg> sys = {{"system", "You are JARVIS, a helpful assistant on a phone. Answer in one short sentence."}};
    auto a = sys; a.push_back({"user", "What is the capital of France?"});
    std::string r1 = ask(a);
    CHECK(r1.find("Paris") != std::string::npos);
    auto b = sys; b.push_back({"user", "My name is Jithish."}); b.push_back({"assistant", "Nice to meet you, Jithish!"}); b.push_back({"user", "What is my name?"});
    std::string r2 = ask(b);
    CHECK(r2.find("Jithish") != std::string::npos);
    auto c = sys; c.push_back({"user", "\xE0\xAE\xB5\xE0\xAE\xA3\xE0\xAE\x95\xE0\xAF\x8D\xE0\xAE\x95\xE0\xAE\xAE\xE0\xAF\x8D"});  // "வணக்கம்"
    ask(c);
    // Stop works from the callback.
    auto d = sys; d.push_back({"user", "Count from 1 to 100."});
    int seen = 0;
    llm->generate(d, 200, 0.3f, [&](const std::string&) { return ++seen < 3; }, err);
    CHECK(seen == 3);
    delete llm;
    std::printf(fails ? "FAILED\n" : "all ok\n");
    return fails ? 1 : 0;
}
