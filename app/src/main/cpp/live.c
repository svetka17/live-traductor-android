#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <pthread.h>
#include "tinyasr.h"
#include "voxnexus-mt.h"
#include "ggml-backend.h"

#define API(type, name) JNIEXPORT type JNICALL Java_io_github_svetka17_livetraductor_Bridge_##name
#define ENV JNIEnv *e, jobject self
#define ASR(p) ((tinyasr_models *)(intptr_t)(p))
#define SESSION(p) ((tinyasr_session *)(intptr_t)(p))
#define MT(p) ((voxnexus_mt_context *)(intptr_t)(p))

// Text is real UTF-8. Modified UTF-8 is used only for ASCII paths and language codes.
static jbyteArray copy(JNIEnv *e, const char *s) {
    if (!s) return NULL;
    jsize n = (jsize)strlen(s);
    jbyteArray out = (*e)->NewByteArray(e, n);
    if (out) (*e)->SetByteArrayRegion(e, out, 0, n, (const jbyte *)s);
    return out;
}

API(jlong, loadAsr)(ENV, jstring asr, jstring vad) {
    if (tinyasr_version() != 10) return 0;
    const char *a = (*e)->GetStringUTFChars(e, asr, NULL);
    const char *v = (*e)->GetStringUTFChars(e, vad, NULL);
    char err[512];
    tinyasr_models *m = a && v ? tinyasr_load_file(a, v, err, sizeof err) : NULL;
    if (a) (*e)->ReleaseStringUTFChars(e, asr, a);
    if (v) (*e)->ReleaseStringUTFChars(e, vad, v);
    if (m) tinyasr_set_threads(m, 2);
    return (jlong)(intptr_t)m;
}
API(jint, chunk)(ENV, jlong m) { return tinyasr_chunk_ms(ASR(m)); }
API(void, freeAsr)(ENV, jlong m) { tinyasr_free(ASR(m)); }
API(jlong, start)(ENV, jlong m, jstring lang) {
    const char *code = (*e)->GetStringUTFChars(e, lang, NULL);
    if (!code) return 0;
    tinyasr_session *s = NULL;
    for (unsigned i=0; i<tinyasr_lang_count(ASR(m)); ++i) {
        if (!strcmp(code, tinyasr_lang(ASR(m), i))) {
            s = tinyasr_session_new(ASR(m), code, NULL, 0, 0, NULL, 0);
            break;
        }
    }
    (*e)->ReleaseStringUTFChars(e, lang, code);
    return (jlong)(intptr_t)s;
}
API(jbyteArray, push)(ENV, jlong session, jfloatArray pcm, jint n) {
    if (n <= 0 || n > (*e)->GetArrayLength(e, pcm)) return NULL;
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, NULL);
    if (!p) return NULL;
    const char *json = tinyasr_session_push(SESSION(session), p, n);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    return copy(e, json);
}
API(jbyteArray, finish)(ENV, jlong session) {
    return copy(e, tinyasr_session_finish(SESSION(session)));
}
API(void, end)(ENV, jlong session) { tinyasr_session_free(SESSION(session)); }

static pthread_mutex_t init_lock = PTHREAD_MUTEX_INITIALIZER;
static bool initialized;
API(jlong, loadMt)(ENV, jstring file, jstring dir) {
    const char *path = (*e)->GetStringUTFChars(e, file, NULL);
    const char *libs = (*e)->GetStringUTFChars(e, dir, NULL);
    voxnexus_mt_context *ctx = NULL;
    if (path && libs) {
        pthread_mutex_lock(&init_lock);
        if (!initialized) {
            voxnexus_mt_set_log_level(VOXNEXUS_MT_LOG_NONE);
            ggml_backend_load_all_from_path(libs);
            initialized = true;
        }
        pthread_mutex_unlock(&init_lock);
        struct voxnexus_mt_params params = voxnexus_mt_default_params();
        params.n_threads = 2;
        params.n_threads_batch = 2;
        if (voxnexus_mt_init(path, &params, &ctx) == VOXNEXUS_MT_OK) {
            int mask = 0;
            for (int i=0; i<voxnexus_mt_n_languages(ctx); i++) {
                const char *code = voxnexus_mt_language_code(ctx, i);
                if (!strcmp(code,"es")) mask |= 1;
                if (!strcmp(code,"ru")) mask |= 2;
                if (!strcmp(code,"en")) mask |= 4;
            }
            if (mask != 7) { voxnexus_mt_free(ctx); ctx = NULL; }
        } else ctx = NULL;
    }
    if (path) (*e)->ReleaseStringUTFChars(e, file, path);
    if (libs) (*e)->ReleaseStringUTFChars(e, dir, libs);
    return (jlong)(intptr_t)ctx;
}

struct callback { JNIEnv *e; jobject receiver; jmethodID send; };
static bool progress(const char *text, void *opaque) {
    struct callback *cb = opaque;
    JNIEnv *e = cb->e;
    jbyteArray bytes = copy(e, text);
    if (!bytes) return false;
    jboolean keep = (*e)->CallBooleanMethod(e, cb->receiver, cb->send, bytes);
    (*e)->DeleteLocalRef(e, bytes);
    return !(*e)->ExceptionCheck(e) && keep;
}
API(jbyteArray, translate)(ENV, jlong handle, jbyteArray input, jstring from, jstring to,
                          jobject receiver, jdoubleArray metrics) {
    jsize n = (*e)->GetArrayLength(e, input);
    char *text = calloc((size_t)n+1, 1);
    if (!text) return NULL;
    (*e)->GetByteArrayRegion(e, input, 0, n, (jbyte *)text);
    const char *src = (*e)->GetStringUTFChars(e, from, NULL);
    const char *dst = (*e)->GetStringUTFChars(e, to, NULL);
    jclass cls = (*e)->GetObjectClass(e, receiver);
    struct callback cb = { e, receiver, (*e)->GetMethodID(e, cls, "send", "([B)Z") };
    struct voxnexus_mt_result r = {0};
    int status = VOXNEXUS_MT_ERROR_INVALID_ARGUMENT;
    if (src && dst && cb.send && !memchr(text, 0, n))
        status = voxnexus_mt_translate_stream(MT(handle), text, src, dst, progress, &cb, &r);
    if (src) (*e)->ReleaseStringUTFChars(e, from, src);
    if (dst) (*e)->ReleaseStringUTFChars(e, to, dst);
    free(text);
    jbyteArray out = NULL;
    if (!(*e)->ExceptionCheck(e)) {
        jdouble values[] = {status, r.truncated, r.t_first_token_ms, r.t_total_ms};
        (*e)->SetDoubleArrayRegion(e, metrics, 0, 4, values);
        if (!status) out = copy(e, r.text);
    }
    voxnexus_mt_result_free(&r);
    return out;
}
API(void, cancel)(ENV, jlong handle) { voxnexus_mt_cancel(MT(handle)); }
API(void, freeMt)(ENV, jlong handle) { voxnexus_mt_free(MT(handle)); }
#include "tinylid.h"
#define LID(p) ((TinylidModel *)(intptr_t)(p))

API(jlong, loadLid)(ENV, jbyteArray weights, jbyteArray vad) {
    jbyte *data = (*e)->GetByteArrayElements(e, weights, NULL);
    if (!data) return 0;
    TinylidModel *model = tinylid_load((uint8_t *)data, (*e)->GetArrayLength(e, weights));
    (*e)->ReleaseByteArrayElements(e, weights, data, JNI_ABORT);
    if (!model) return 0;
    data = (*e)->GetByteArrayElements(e, vad, NULL);
    int ok = data && tinylid_set_vad(model, (uint8_t *)data, (*e)->GetArrayLength(e, vad)) == 0;
    if (data) (*e)->ReleaseByteArrayElements(e, vad, data, JNI_ABORT);
    if (!ok) { tinylid_free(model); return 0; }
    tinylid_set_threads(model, 2);
    return (jlong)(intptr_t)model;
}
API(void, freeLid)(ENV, jlong model) { tinylid_free(LID(model)); }

API(jint, voiced)(ENV, jlong model, jfloatArray pcm, jint n) {
    if (!model || n <= 0 || n > 16000 || n > (*e)->GetArrayLength(e, pcm)) return -1;
    float speech[16000];
    jfloat *input = (*e)->GetFloatArrayElements(e, pcm, NULL);
    if (!input) return -1;
    int count = (int)tinylid_speech(LID(model), input, n, speech);
    (*e)->ReleaseFloatArrayElements(e, pcm, input, JNI_ABORT);
    return count;
}
API(jstring, detect)(ENV, jlong model, jfloatArray pcm, jint n, jstring pair, jboolean finalAttempt) {
    if (!model || n <= 0 || n > (*e)->GetArrayLength(e, pcm)) return NULL;
    const char *codes = (*e)->GetStringUTFChars(e, pair, NULL);
    if (!codes) return NULL;
    jfloat *input = (*e)->GetFloatArrayElements(e, pcm, NULL);
    char lang[32] = {0};
    float confidence = 0;
    int status = input ? tinylid_detect(LID(model), input, n, codes, lang, sizeof lang, &confidence) : -1;
    if (input) (*e)->ReleaseFloatArrayElements(e, pcm, input, JNI_ABORT);
    (*e)->ReleaseStringUTFChars(e, pair, codes);
    if (status < 0) return NULL;
    // TinyLID also assigns probability to "other". A low score can still
    // be the best of the two languages. Wait for more speech only if possible.
    return (*e)->NewStringUTF(e, status && (finalAttempt || confidence >= 0.16f) ? lang : "");
}
