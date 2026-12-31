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
    // What the model has read already, so the same start is not read twice. The conversation keeps its place while a
    // short question about it (is that true?) gets the other one.
    std::array<std::vector<llama_token>, 2> kept;
    int places = 1, at = 0;
    int over = 0;  // how often it had to read all of it again, see read()
    std::vector<llama_token> & read() { return kept[(size_t) at]; }
    std::atomic<bool> stop{false};
    bool prose = true;  // writes words, not code
    std::mutex saying;
    std::string said;  // what is being written, for someone who listens in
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

/** Lets the model read these in the place that is open now. */
int32_t decode(Talk & t, const llama_token * what, size_t n) {
    struct Batch { llama_batch b; explicit Batch(int32_t n) : b(llama_batch_init(n, 0, 1)) {} ~Batch() { llama_batch_free(b); } } batch((int32_t) n);
    for (size_t i = 0; i < n; i++) {
        batch.b.token[i] = what[i];
        batch.b.pos[i] = (llama_pos) (t.read().size() + i);
        batch.b.n_seq_id[i] = 1;
        batch.b.seq_id[i][0] = t.at;
        batch.b.logits[i] = i + 1 == n;
    }
    batch.b.n_tokens = (int32_t) n;
    return llama_decode(t.ctx, batch.b);
}

void forget(Talk & t) {
    llama_memory_clear(llama_get_memory(t.ctx), true);
    for (auto & k : t.kept) k.clear();
}

/** Reads the prompt. Afterwards the model is ready to say what comes next. */
void read(Talk & t, const std::string & prompt, int room) {
    const auto all = tokens(t, prompt, true);
    if (all.empty()) throw std::string("nothing to read");
    if ((int) all.size() + room > (int) llama_n_ctx(t.ctx)) throw std::string("too much to read at once");
    const auto shared = [&](int i) { const auto & k = t.kept[(size_t) i]; size_t n = 0; while (n < k.size() && n < all.size() && k[n] == all[n]) n++; return n; };
    auto * memory = llama_get_memory(t.ctx);
    if (t.places > 1) {
        const size_t zero = shared(0), one = shared(1);
        // It goes where most of it is known. A new text takes the place of the shorter one.
        t.at = std::max(zero, one) > 100 ? (one > zero ? 1 : 0) : (t.kept[1].size() < t.kept[0].size() ? 1 : 0);
        const int other = 1 - t.at;
        if (all.size() + (size_t) room + t.kept[(size_t) other].size() > llama_n_ctx(t.ctx)) { llama_memory_seq_rm(memory, other, -1, -1); t.kept[(size_t) other].clear(); }
    }
    size_t same = std::min(shared(t.at), all.size() - 1);  // the last word is read again, to know what follows it
    if (same < t.read().size() && !llama_memory_seq_rm(memory, t.at, (llama_pos) same, -1)) {
        llama_memory_seq_rm(memory, t.at, -1, -1);
        same = 0;
    }
    // Every other layer of Gemma only looks back a short way (512 pieces of words), and the engine writes over what those
    // layers don't need for the words that come next. After going back in the text they do need it. The engine says
    // nothing then, and the model answers with a hole in its memory: until December 31, 2026 the same question got 72%
    // at the start of a talk and 25% later on. The engine's own server checks for this in the same way.
    if (const int back = llama_model_n_swa(t.model); same > 0 && back > 0) {
        const llama_pos first = llama_memory_seq_pos_min(memory, t.at);
        if (first < 0 || first > std::max(0, (int) same - back + 1)) {
            llama_memory_seq_rm(memory, t.at, -1, -1);
            same = 0;
            t.over++;
        }
    }
    t.read().resize(same);
    const size_t batch = llama_n_batch(t.ctx);
    while (t.read().size() < all.size()) {
        if (t.stop) throw Stopped();
        const size_t n = std::min(batch, all.size() - t.read().size());
        const auto from = all.begin() + (long) t.read().size();
        if (decode(t, &*from, n) != 0) {
            forget(t);
            if (t.stop) throw Stopped();
            throw std::string("the model could not read this");
        }
        t.read().insert(t.read().end(), from, from + (long) n);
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

FN(jlong, load)(JNIEnv * env, jobject, jbyteArray path, jbyteArray parts, jint ctx, jint threads, jboolean chip) {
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
        // Only the model that talks gets asked about its own answers. Both places share the same memory.
        t->places = t->prose ? 2 : 1;
        cp.n_seq_max = (uint32_t) t->places;
        cp.kv_unified = true;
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
        // Before the reading, which takes a moment: until December 30, 2026, heard() still told the answer before.
        { std::lock_guard<std::mutex> hold(t.saying); t.said.clear(); }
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
            if (n > 0) { out.append(piece, n); std::lock_guard<std::mutex> hold(t.saying); t.said = out; }
            if (decode(t, &next, 1) != 0) {
                forget(t);
                if (t.stop) throw Stopped();
                throw std::string("the model stopped in the middle");
            }
            t.read().push_back(next);
        }
        auto bytes = env->NewByteArray((jsize) out.size());
        env->SetByteArrayRegion(bytes, 0, (jsize) out.size(), (const jbyte *) out.data());
        return bytes;
    });
}

/** May come from any thread. A letter that isn't finished yet stays out. */
FN(jbyteArray, heard)(JNIEnv * env, jobject, jlong at) {
    auto & t = *(Talk *) at;
    std::string s;
    { std::lock_guard<std::mutex> hold(t.saying); s = t.said; }
    size_t end = s.size(), back = 0;
    while (back < 4 && back < end && ((unsigned char) s[end - 1 - back] & 0xC0) == 0x80) back++;
    if (back < end) {
        const auto first = (unsigned char) s[end - 1 - back];
        const size_t needs = first >= 0xF0 ? 3 : first >= 0xE0 ? 2 : first >= 0xC0 ? 1 : 0;
        if (needs > back) end -= back + 1;
    }
    auto bytes = env->NewByteArray((jsize) end);
    env->SetByteArrayRegion(bytes, 0, (jsize) end, (const jbyte *) s.data());
    return bytes;
}
