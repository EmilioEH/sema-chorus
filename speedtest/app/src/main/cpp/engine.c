// Runs one of llama.cpp's own tools inside this process.
//
// It must be inside an app process and not a separate program: Android only lets
// the app itself reach the phone's AI chip library (see uses-native-library in
// the manifest). The app runs this in a process of its own, so a crash or a hang
// of the chip can't take the screen down with it.
#include <dlfcn.h>
#include <fcntl.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

typedef int (*tool_main)(int, char **);

static int kept_stdin_write_fd = -1;

static void set_env(const char *key, const char *value) { setenv(key, value, 1); }

JNIEXPORT jint JNICALL
Java_com_emilioeh_semachorus_speedtest_Native_run(JNIEnv *env, jobject self, jstring jdir, jstring jlib,
                                                  jstring jsymbol, jstring jout, jstring jerr, jobjectArray jargs,
                                                  jboolean jholdStdin) {
    (void) self;
    const char *dir = (*env)->GetStringUTFChars(env, jdir, NULL);
    const char *lib = (*env)->GetStringUTFChars(env, jlib, NULL);
    const char *symbol = (*env)->GetStringUTFChars(env, jsymbol, NULL);
    const char *out = (*env)->GetStringUTFChars(env, jout, NULL);
    const char *err = (*env)->GetStringUTFChars(env, jerr, NULL);

    int fd_out = open(out, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    int fd_err = open(err, O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd_out < 0 || fd_err < 0) return 120;
    dup2(fd_out, STDOUT_FILENO);
    dup2(fd_err, STDERR_FILENO);
    close(fd_out);
    close(fd_err);
    setvbuf(stdout, NULL, _IOLBF, 0);

    // Keep stdin open with a pipe so interactive llama-completion waits in RAM until killed.
    if (jholdStdin) {
        int pfd[2];
        if (pipe(pfd) == 0) {
            dup2(pfd[0], STDIN_FILENO);
            close(pfd[0]);
            kept_stdin_write_fd = pfd[1];
        }
    }

    // Where the AI chip looks for its half of the engine. Must be set before the engine loads.
    set_env("ADSP_LIBRARY_PATH", dir);
    set_env("DSP_LIBRARY_PATH", dir);
    set_env("CDSP_LIBRARY_PATH", dir);

    void *handle = dlopen(lib, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        fprintf(stderr, "SEMA: could not load %s: %s\n", lib, dlerror());
        return 121;
    }
    tool_main tool = NULL;
    *(void **) (&tool) = dlsym(handle, symbol);
    if (!tool) {
        fprintf(stderr, "SEMA: %s is not in %s\n", symbol, lib);
        return 122;
    }

    int argc = (int) (*env)->GetArrayLength(env, jargs) + 1;
    char **argv = calloc((size_t) argc + 1, sizeof(char *));
    argv[0] = strdup("sema");
    for (int i = 1; i < argc; i++) {
        jstring s = (jstring) (*env)->GetObjectArrayElement(env, jargs, i - 1);
        const char *c = (*env)->GetStringUTFChars(env, s, NULL);
        argv[i] = strdup(c);
        (*env)->ReleaseStringUTFChars(env, s, c);
        (*env)->DeleteLocalRef(env, s);
    }
    int code = tool(argc, argv);
    fflush(stdout);
    fflush(stderr);
    return code;
}
