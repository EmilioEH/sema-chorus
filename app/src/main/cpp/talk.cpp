// The small piece between the app and llama.cpp: load a model, pick one of a few answers, write a few sentences.
// One model and one conversation at a time. Every call but stop() comes from one thread at a time.
#include <jni.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cctype>
#include <cmath>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"

namespace {

std::mutex log_lock;
std::string last_error;

void on_log(ggml_log_level level, const char * text, void *) {
    if (level != GGML_LOG_LEVEL_ERROR) return;
    std::lock_guard<std::mutex> hold(log_lock);
    last_error = text;
}

struct Talk {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    std::vector<llama_token> read;  // what the model has read already, so the same start is not read twice
    std::atomic<bool> stop{false};
    bool prose = true;  // writes words, not code
    ~Talk() {
        if (ctx) llama_free(ctx);
        if (model) llama_model_free(model);
    }
};

struct Stopped {};

std::string text_of(JNIEnv * env, jbyteArray bytes) {
    std::string s(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, (jsize) s.size(), (jbyte *) s.data());
    return s;
}

void fail(JNIEnv * env, const std::string & what) {
    std::string why;
    { std::lock_guard<std::mutex> hold(log_lock); why.swap(last_error); }
    while (!why.empty() && why.back() == '\n') why.pop_back();
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), (why.empty() ? what : what + ": " + why).c_str());
}

std::vector<llama_token> tokens(const Talk & t, const std::string & text, bool start) {
    std::vector<llama_token> out(text.size() + 8);
    const int n = llama_tokenize(t.vocab, text.data(), (int) text.size(), out.data(), (int) out.size(), start, true);
    if (n < 0) throw std::string("could not split the text");
    out.resize(n);
    return out;
}

/** Reads the prompt. Afterwards the model is ready to say what comes next. */
void read(Talk & t, const std::string & prompt, int room) {
    const auto all = tokens(t, prompt, true);
    if (all.empty()) throw std::string("nothing to read");
    if ((int) all.size() + room > (int) llama_n_ctx(t.ctx)) throw std::string("too much to read at once");
    size_t same = 0;
    while (same < t.read.size() && same < all.size() && t.read[same] == all[same]) same++;
    same = std::min(same, all.size() - 1);  // the last word is read again, to know what follows it
    auto * memory = llama_get_memory(t.ctx);
    if (!llama_memory_seq_rm(memory, 0, (llama_pos) same, -1)) {
        llama_memory_clear(memory, true);
        same = 0;
    }
    t.read.resize(same);
    const size_t batch = llama_n_batch(t.ctx);
    while (t.read.size() < all.size()) {
        if (t.stop) throw Stopped();
        const size_t n = std::min(batch, all.size() - t.read.size());
        std::vector<llama_token> next(all.begin() + (long) t.read.size(), all.begin() + (long) (t.read.size() + n));
        if (llama_decode(t.ctx, llama_batch_get_one(next.data(), (int) n)) != 0) {
            llama_memory_clear(memory, true);
            t.read.clear();
            if (t.stop) throw Stopped();
            throw std::string("the model could not read this");
        }
        t.read.insert(t.read.end(), next.begin(), next.end());
    }
}

/** The phone's AI chip, if the engine found one. Its half of the engine is libggml-htp-v81.so. */
ggml_backend_dev_t ai_chip() {
    for (size_t i = 0; i < ggml_backend_dev_count(); i++) {
        auto * dev = ggml_backend_dev_get(i);
        if (std::string(ggml_backend_dev_name(dev)).rfind("HTP", 0) == 0) return dev;
    }
    return nullptr;
}

/**
 * Small files of Gemma 4 E4B now and then write "don'm" and "don'd". After words like "don" only "'t" can follow, so
 * when the model picks something else there, it gets "'t" and goes on from that. Returns what has to be written, or "".
 */
std::string only_t(const std::string & out, const std::string & piece) {
    static const std::array<const char *, 19> stems = {"don", "won", "isn", "aren", "wasn", "weren", "doesn", "didn", "hasn", "haven", "hadn", "couldn", "wouldn", "shouldn", "mustn", "needn", "ain", "can", "mightn"};
    const auto letter = [](char c) { return std::isalpha((unsigned char) c) || (unsigned char) c >= 0x80; };
    const bool marked = !out.empty() && out.back() == '\'';
    if (!marked && (piece.size() < 2 || piece[0] != '\'' || !letter(piece[1]))) return "";  // "'" alone waits for the next piece
    const std::string next = marked ? piece : piece.substr(1);
    if (next.empty()) return "";
    size_t end = out.size() - (marked ? 1 : 0), begin = end;
    while (begin > 0 && letter(out[begin - 1])) begin--;
    std::string word = out.substr(begin, end - begin);
    if (word == "Don" && next[0] == 's') return "";  // a person called Don
    for (auto & c : word) c = (char) std::tolower((unsigned char) c);
    if (std::find_if(stems.begin(), stems.end(), [&](const char * w) { return word == w; }) == stems.end()) return "";
    if (word == "can" && (next.empty() || !letter(next[0]))) return "";  // the end of a quote: 'as fast as you can'
    if (!next.empty() && next[0] == 't' && (next.size() == 1 || !letter(next[1]))) return "";
    if (next.empty() || !letter(next[0])) return "";
    return marked ? "t" : "'t";
}

template <class T, class F> T guard(JNIEnv * env, T none, F work) {
    try { return work(); }
    catch (const Stopped &) { return none; }
    catch (const std::string & s) { fail(env, s); }
    catch (const std::exception & e) { fail(env, e.what()); }
    return none;
}

}  // namespace

#define FN(type, name) extern "C" JNIEXPORT type JNICALL Java_com_emilioeh_semachorus_talk_Native_##name

FN(jlong, load)(JNIEnv * env, jobject, jbyteArray path, jbyteArray parts, jint ctx, jint threads, jboolean chip, jboolean beside) {
    return guard<jlong>(env, 0, [&]() -> jlong {
        llama_log_set(on_log, nullptr);
        // The Fold's engine has its parts built in. The others come with a part for each kind of processor, and load the
        // best one that fits.
        static bool found = false;
        if (!found) { if (ggml_backend_dev_count() == 0) ggml_backend_load_all_from_path(text_of(env, parts).c_str()); llama_backend_init(); found = true; }
        { std::lock_guard<std::mutex> hold(log_lock); last_error.clear(); }
        auto t = std::make_unique<Talk>();
        auto mp = llama_model_default_params();
        ggml_backend_dev_t on[] = {chip ? ai_chip() : nullptr, nullptr};
        if (chip && !on[0]) throw std::string("the engine found no AI chip");
        mp.devices = on;  // nothing in the list means: only the processor
        mp.n_gpu_layers = chip ? 99 : 0;
        // The faster copy for the processor is as big as the model, and Android can't drop it. The file itself it can.
        if (beside) mp.use_extra_bufts = false;
        t->model = llama_model_load_from_file(text_of(env, path).c_str(), mp);
        if (!t->model) throw std::string("could not open the model");
        t->vocab = llama_model_get_vocab(t->model);
        // Only the model that talks gets its words mended. In code, "'" after "can" can mean anything.
        char kind[64] = "";
        llama_model_meta_val_str(t->model, "general.architecture", kind, sizeof kind);
        t->prose = std::string(kind).rfind("gemma", 0) == 0;
        auto cp = llama_context_default_params();
        cp.n_ctx = ctx;
        cp.n_batch = cp.n_ubatch = 512;
        cp.n_threads = cp.n_threads_batch = threads;
        cp.swa_full = true;  // lets the model keep the start of the last prompt
        cp.no_perf = true;
        t->ctx = llama_init_from_model(t->model, cp);
        if (!t->ctx) throw std::string("could not get the model ready");
        llama_set_abort_callback(t->ctx, [](void * p) { return ((Talk *) p)->stop.load(); }, t.get());
        return (jlong) t.release();
    });
}

FN(void, close)(JNIEnv *, jobject, jlong at) { delete (Talk *) at; }

/** May come from any thread. The call that is running ends soon after and returns null. */
FN(void, stop)(JNIEnv *, jobject, jlong at) { ((Talk *) at)->stop = true; }
FN(void, ready)(JNIEnv *, jobject, jlong at) { ((Talk *) at)->stop = false; }

FN(jint, count)(JNIEnv * env, jobject, jlong at, jbyteArray text) {
    return guard<jint>(env, 0, [&] { return (jint) tokens(*(Talk *) at, text_of(env, text), true).size(); });
}

/** How likely each of the one-letter answers is. They add up to 1. */
FN(jfloatArray, choose)(JNIEnv * env, jobject, jlong at, jbyteArray prompt, jbyteArray letters) {
    return guard<jfloatArray>(env, nullptr, [&]() -> jfloatArray {
        auto & t = *(Talk *) at;
        std::vector<llama_token> ids;
        for (const char c : text_of(env, letters)) {
            const auto one = tokens(t, std::string(1, c), false);
            if (one.size() != 1) throw std::string("a letter is more than one word piece");
            ids.push_back(one[0]);
        }
        read(t, text_of(env, prompt), 1);
        const float * logits = llama_get_logits_ith(t.ctx, -1);
        if (!logits) throw std::string("no answer");
        std::vector<float> p;
        float top = -INFINITY;
        for (const auto id : ids) { p.push_back(logits[id]); top = std::max(top, logits[id]); }
        float sum = 0;
        for (auto & x : p) sum += (x = std::exp(x - top));
        for (auto & x : p) x /= sum;
        auto out = env->NewFloatArray((jsize) p.size());
        env->SetFloatArrayRegion(out, 0, (jsize) p.size(), p.data());
        return out;
    });
}

FN(jbyteArray, say)(JNIEnv * env, jobject, jlong at, jbyteArray prompt, jint most, jfloat heat, jint seed) {
    return guard<jbyteArray>(env, nullptr, [&]() -> jbyteArray {
        auto & t = *(Talk *) at;
        read(t, text_of(env, prompt), most);
        struct Sampler {
            llama_sampler * s = llama_sampler_chain_init(llama_sampler_chain_default_params());
            ~Sampler() { llama_sampler_free(s); }
        } pick;
        llama_sampler_chain_add(pick.s, llama_sampler_init_top_k(64));
        llama_sampler_chain_add(pick.s, llama_sampler_init_top_p(.95f, 1));
        llama_sampler_chain_add(pick.s, llama_sampler_init_temp(heat));
        llama_sampler_chain_add(pick.s, llama_sampler_init_dist((uint32_t) seed));
        std::string out;
        for (int i = 0; i < most; i++) {
            if (t.stop) throw Stopped();
            llama_token next = llama_sampler_sample(pick.s, t.ctx, -1);
            if (llama_vocab_is_eog(t.vocab, next)) break;
            char piece[256];
            int n = llama_token_to_piece(t.vocab, next, piece, sizeof piece, 0, false);
            if (const auto right = t.prose ? only_t(out, std::string(piece, std::max(n, 0))) : ""; !right.empty()) {
                next = tokens(t, right, false).at(0);
                n = llama_token_to_piece(t.vocab, next, piece, sizeof piece, 0, false);
            }
            if (n > 0) out.append(piece, n);
            if (llama_decode(t.ctx, llama_batch_get_one(&next, 1)) != 0) {
                if (t.stop) { llama_memory_clear(llama_get_memory(t.ctx), true); t.read.clear(); throw Stopped(); }
                throw std::string("the model stopped in the middle");
            }
            t.read.push_back(next);
        }
        auto bytes = env->NewByteArray((jsize) out.size());
        env->SetByteArrayRegion(bytes, 0, (jsize) out.size(), (const jbyte *) out.data());
        return bytes;
    });
}
