//
// Created by maks on 15.01.2025.
//

#include <jni.h>
#include <unistd.h>
#include <stdbool.h>
#include <bytehook.h>
#include <dlfcn.h>
#include <android/log.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <stdio.h>
#include "stdio_is.h"
#include "environ/environ.h"

// libSDL3's JNI_OnLoad must only run for Android's VM, not for the game's Java VM
typedef void *(*dlsym_func)(void *handle, const char *symbol);
typedef jint (*on_load_func)(JavaVM *vm, void *reserved);
static on_load_func sdl_on_load;

static jint isolated_sdl_on_load(JavaVM *vm, void *reserved) {
    if (sdl_on_load != NULL && pojav_environ->dalvikJavaVMPtr == vm) return sdl_on_load(vm, reserved);
    return JNI_VERSION_1_4;
}

// The game asks SDL for desktop OpenGL, which Android's EGL can't provide: request OpenGL ES instead
static void *(*real_create_window)(const char *, int, int, uint64_t);
static void *(*real_create_window_props)(uint32_t);
static bool (*real_gl_set_attribute)(int, int);
static bool (*real_gl_get_attribute)(int, int *);
static int wanted_major, wanted_minor = -1;

static bool use_gles(void) {
    const char *renderer = getenv("POJAV_RENDERER");
    return renderer != NULL && strncmp(renderer, "opengles", 8) == 0;
}

// The game reads the version back, so report what it asked for
static bool proxy_gl_get_attribute(int attr, int *value) {
    bool result = real_gl_get_attribute(attr, value);
    if (result && value != NULL && use_gles()) {
        if (attr == 17 && wanted_major > 0) *value = wanted_major;
        if (attr == 18 && wanted_minor >= 0) *value = wanted_minor;
    }
    return result;
}

static int gles_version(void) {
    const char *version = getenv("LIBGL_ES");
    return version != NULL && version[0] == '2' ? 2 : 3;
}

static bool proxy_gl_set_attribute(int attr, int value) {
    if (use_gles()) {
        if (attr == 17) wanted_major = value;
        if (attr == 18) wanted_minor = value;
        if (attr == 17) value = gles_version(); // SDL_GL_CONTEXT_MAJOR_VERSION
        if (attr == 18) value = 0;              // SDL_GL_CONTEXT_MINOR_VERSION
        if (attr == 19) value &= ~2;            // no SDL_GL_CONTEXT_FORWARD_COMPATIBLE_FLAG
        if (attr == 20) value = 4;              // SDL_GL_CONTEXT_PROFILE_ES
    }
    return real_gl_set_attribute(attr, value);
}

static void prepare_gles_window(void) {
    if (!use_gles()) return;
    void *sdl = dlopen("libSDL3.so", RTLD_NOLOAD | RTLD_NOW);
    if (sdl == NULL) return;
    bool (*set_hint)(const char *, const char *) = dlsym(sdl, "SDL_SetHint");
    bool (*set_attribute)(int, int) = real_gl_set_attribute;
    if (set_attribute == NULL) set_attribute = dlsym(sdl, "SDL_GL_SetAttribute");
    // Renderers with their own EGL, such as MobileGlues, provide both libraries in one
    const char *egl = getenv("POJAVEXEC_EGL");
    // SDL silently falls back to the system driver if it can't load this, so use the full path
    if (egl != NULL) {
        void *library = dlopen(egl, RTLD_NOW);
        void *symbol = library != NULL ? dlsym(library, "eglGetProcAddress") : NULL;
        Dl_info info;
        if (symbol != NULL && dladdr(symbol, &info) != 0 && info.dli_fname != NULL) egl = info.dli_fname;
        __android_log_print(ANDROID_LOG_INFO, "exit_hook", "SDL EGL library: %s", egl);
        printf("SDL EGL library: %s\n", egl);
    }
    if (set_hint != NULL && egl != NULL) {
        set_hint("SDL_OPENGL_LIBRARY", egl);
        set_hint("SDL_EGL_LIBRARY", egl);
        set_hint("SDL_OPENGL_FORCE_SRGB_FRAMEBUFFER", "0");
    }
    if (set_attribute != NULL) {
        set_attribute(20, 4);
        set_attribute(17, gles_version());
        set_attribute(18, 0);
    }
}

// Android allows only one SDL window, but the game keeps a hidden one for its GL context
// and then asks for another: hand out the same window, and destroy it with its last user
static void (*real_destroy_window)(void *);
static void *primary_window;
static int primary_window_refs;

static void *reuse_primary_window(void) {
    primary_window_refs++;
    printf("SDL window reused, users: %d\n", primary_window_refs);
    return primary_window;
}

static void *remember_window(void *window) {
    if (window != NULL) {
        primary_window = window;
        primary_window_refs = 1;
    }
    return window;
}

static void *proxy_create_window(const char *title, int w, int h, uint64_t flags) {
    if (primary_window != NULL) return reuse_primary_window();
    prepare_gles_window();
    return remember_window(real_create_window(title, w, h, flags));
}

static void *proxy_create_window_props(uint32_t props) {
    if (primary_window != NULL) return reuse_primary_window();
    prepare_gles_window();
    return remember_window(real_create_window_props(props));
}

static void proxy_destroy_window(void *window) {
    if (window != NULL && window == primary_window) {
        if (--primary_window_refs > 0) return;
        primary_window = NULL;
    }
    real_destroy_window(window);
}

static void *custom_dlsym(void *handle, const char *symbol) {
    static void *sdl_handle = NULL;
    void *result = BYTEHOOK_CALL_PREV(custom_dlsym, dlsym_func, handle, symbol);
    BYTEHOOK_POP_STACK();
    if (result != NULL && symbol != NULL) {
        if (strcmp(symbol, "SDL_CreateWindow") == 0) {
            real_create_window = result;
            return (void *) proxy_create_window;
        }
        if (strcmp(symbol, "SDL_CreateWindowWithProperties") == 0) {
            real_create_window_props = result;
            return (void *) proxy_create_window_props;
        }
        if (strcmp(symbol, "SDL_DestroyWindow") == 0) {
            real_destroy_window = result;
            return (void *) proxy_destroy_window;
        }
        if (strcmp(symbol, "SDL_GL_GetAttribute") == 0) {
            real_gl_get_attribute = result;
            return (void *) proxy_gl_get_attribute;
        }
        if (strcmp(symbol, "SDL_GL_SetAttribute") == 0) {
            real_gl_set_attribute = result;
            return (void *) proxy_gl_set_attribute;
        }
    }
    if (symbol != NULL && strcmp(symbol, "JNI_OnLoad") == 0) {
        if (sdl_handle == NULL) sdl_handle = dlopen("libSDL3.so", RTLD_NOLOAD | RTLD_NOW);
        if (sdl_handle != NULL && handle == sdl_handle) {
            sdl_on_load = (on_load_func) result;
            return (void *) isolated_sdl_on_load;
        }
    }
    return result;
}

static _Atomic bool exit_tripped = false;

typedef void (*exit_func)(int);

static void custom_exit(int code) {
    // If the exit was already done (meaning it is recursive or from a different thread), pass the call through
    if(exit_tripped) {
        BYTEHOOK_CALL_PREV(custom_exit, exit_func, code);
        BYTEHOOK_POP_STACK();
        return;
    }
    exit_tripped = true;
    // Perform a nominal exit, as we expect.
    nominal_exit(code, false);
    BYTEHOOK_POP_STACK();
}

static void custom_atexit() {
    // Same as custom_exit, but without the code or the exit passthrough.
    if(exit_tripped) {
        return;
    }
    exit_tripped = true;
    nominal_exit(0, false);
}

static bool init_exit_hook() {
    void* bytehook_handle = dlopen("libbytehook.so", RTLD_NOW);
    if(bytehook_handle == NULL) {
        goto dlerror;
    }

    bytehook_stub_t (*bytehook_hook_all_p)(const char *callee_path_name, const char *sym_name, void *new_func,
                                           bytehook_hooked_t hooked, void *hooked_arg);
    int (*bytehook_init_p)(int mode, bool debug);

    bytehook_hook_all_p = dlsym(bytehook_handle, "bytehook_hook_all");
    bytehook_init_p = dlsym(bytehook_handle, "bytehook_init");

    if(bytehook_hook_all_p == NULL || bytehook_init_p == NULL) {
        goto dlerror;
    }
    int bhook_status = bytehook_init_p(BYTEHOOK_MODE_AUTOMATIC, false);
    if(bhook_status == BYTEHOOK_STATUS_CODE_OK) {
        bytehook_stub_t stub = bytehook_hook_all_p(NULL, "exit", &custom_exit, NULL, NULL);
        bytehook_hook_all_p(NULL, "dlsym", &custom_dlsym, NULL, NULL);
        __android_log_print(ANDROID_LOG_INFO, "exit_hook", "Successfully initialized exit hook, stub=%p", stub);
        return true;
    } else {
        __android_log_print(ANDROID_LOG_INFO, "exit_hook", "bytehook_init failed (%i)", bhook_status);
        dlclose(bytehook_handle);
        return false;
    }

    dlerror:
    if(bytehook_handle != NULL) dlclose(bytehook_handle);
    __android_log_print(ANDROID_LOG_ERROR, "exit_hook", "Failed to load hook library: %s", dlerror());
    return false;
}

JNIEXPORT void JNICALL
Java_net_kdt_pojavlaunch_utils_JREUtils_initializeGameExitHook(JNIEnv *env, jclass clazz) {
    bool hookReady = init_exit_hook();
    if(!hookReady){
        // If we can't hook, register atexit(). This won't report a proper error code,
        // but it will prevent a SIGSEGV or a SIGABRT from the depths of Dalvik that happens
        // on exit().
        atexit(custom_atexit);
    }
}