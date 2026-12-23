/*
 * Copies the PCM the game hands to OpenSL ES, so the screen recorder can have game audio
 * without any permission. OpenSL interfaces are shared constant tables inside the system
 * library: patching them once covers every player created afterwards in this process.
 */
#include <SLES/OpenSLES.h>
#include <SLES/OpenSLES_Android.h>
#include <android/log.h>
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "AudioTap", __VA_ARGS__)

#define MAX_SOURCES 8
#define RING_SAMPLES (48000 * 2 * 2) /* two seconds of 48 kHz stereo */

typedef struct {
    const void *key;
    int rate, channels, bytes, is_float;
} source_t;

static source_t players[MAX_SOURCES], queues[MAX_SOURCES];
static int next_player, next_queue;
static const void *active_queue;

static int16_t ring[RING_SAMPLES];
static size_t ring_head, ring_size;
static int capturing;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;

static SLresult (*real_create_player)(SLEngineItf, SLObjectItf *, SLDataSource *, SLDataSink *,
                                      SLuint32, const SLInterfaceID *, const SLboolean *);
static SLresult (*real_get_interface)(SLObjectItf, const SLInterfaceID, void *);
static SLresult (*real_enqueue)(SLAndroidSimpleBufferQueueItf, const void *, SLuint32);

static void patch(const void *slot, void *hook) {
    long page = sysconf(_SC_PAGESIZE);
    void *start = (void *) ((uintptr_t) slot & ~(uintptr_t) (page - 1));
    if (mprotect(start, page, PROT_READ | PROT_WRITE) != 0) {
        LOGI("mprotect failed");
        return;
    }
    *(void **) slot = hook;
    mprotect(start, page, PROT_READ);
}

static source_t *find(source_t *list, const void *key) {
    for (int i = 0; i < MAX_SOURCES; i++) {
        if (list[i].key == key) return &list[i];
    }
    return NULL;
}

static int16_t read_sample(const uint8_t *data, const source_t *source) {
    if (source->is_float) {
        float value;
        memcpy(&value, data, sizeof(value));
        if (value > 1.0f) value = 1.0f;
        if (value < -1.0f) value = -1.0f;
        return (int16_t) (value * 32767.0f);
    }
    if (source->bytes == 1) return (int16_t) ((data[0] - 128) << 8);
    /* Signed little endian, keep the two most significant bytes */
    int16_t value;
    memcpy(&value, data + source->bytes - 2, sizeof(value));
    return value;
}

static void push(int16_t sample) {
    ring[(ring_head + ring_size) % RING_SAMPLES] = sample;
    if (ring_size < RING_SAMPLES) ring_size++;
    else ring_head = (ring_head + 1) % RING_SAMPLES;
}

static SLresult hook_enqueue(SLAndroidSimpleBufferQueueItf self, const void *buffer, SLuint32 size) {
    pthread_mutex_lock(&lock);
    if (capturing && buffer != NULL && (const void *) self == active_queue) {
        source_t *source = find(queues, self);
        if (source != NULL) {
            size_t frame = (size_t) source->bytes * source->channels;
            const uint8_t *data = buffer;
            for (size_t offset = 0; offset + frame <= size; offset += frame) {
                int16_t left = read_sample(data + offset, source);
                int16_t right = source->channels > 1 ? read_sample(data + offset + source->bytes, source) : left;
                push(left);
                push(right);
            }
        }
    }
    pthread_mutex_unlock(&lock);
    return real_enqueue(self, buffer, size);
}

static SLresult hook_get_interface(SLObjectItf self, const SLInterfaceID iid, void *result) {
    SLresult status = real_get_interface(self, iid, result);
    if (status != SL_RESULT_SUCCESS || (iid != SL_IID_ANDROIDSIMPLEBUFFERQUEUE && iid != SL_IID_BUFFERQUEUE))
        return status;

    pthread_mutex_lock(&lock);
    source_t *player = find(players, self);
    if (player != NULL) {
        SLAndroidSimpleBufferQueueItf queue = *(SLAndroidSimpleBufferQueueItf *) result;
        source_t *entry = find(queues, queue);
        if (entry == NULL) entry = &queues[next_queue++ % MAX_SOURCES];
        *entry = *player;
        entry->key = queue;
        active_queue = queue;
        if ((void *) (*queue)->Enqueue != (void *) hook_enqueue) {
            real_enqueue = (*queue)->Enqueue;
            patch(&(*queue)->Enqueue, (void *) hook_enqueue);
        }
        LOGI("Tapping audio: %d Hz, %d channels", entry->rate, entry->channels);
    }
    pthread_mutex_unlock(&lock);
    return status;
}

static SLresult hook_create_player(SLEngineItf self, SLObjectItf *object, SLDataSource *source,
                                   SLDataSink *sink, SLuint32 count, const SLInterfaceID *ids,
                                   const SLboolean *required) {
    SLresult status = real_create_player(self, object, source, sink, count, ids, required);
    if (status != SL_RESULT_SUCCESS || source == NULL || source->pLocator == NULL || source->pFormat == NULL)
        return status;

    SLuint32 locator = *(const SLuint32 *) source->pLocator;
    if (locator != SL_DATALOCATOR_ANDROIDSIMPLEBUFFERQUEUE && locator != SL_DATALOCATOR_BUFFERQUEUE)
        return status;

    SLuint32 type = *(const SLuint32 *) source->pFormat;
    source_t info = {0};
    if (type == SL_DATAFORMAT_PCM) {
        const SLDataFormat_PCM *format = source->pFormat;
        info.rate = (int) (format->samplesPerSec / 1000);
        info.channels = (int) format->numChannels;
        info.bytes = format->containerSize / 8;
    } else if (type == SL_ANDROID_DATAFORMAT_PCM_EX) {
        const SLAndroidDataFormat_PCM_EX *format = source->pFormat;
        info.rate = (int) (format->sampleRate / 1000);
        info.channels = (int) format->numChannels;
        info.bytes = format->containerSize / 8;
        info.is_float = format->representation == SL_ANDROID_PCM_REPRESENTATION_FLOAT;
    } else return status;
    if (info.channels < 1 || info.bytes < 1) return status;

    pthread_mutex_lock(&lock);
    info.key = *object;
    players[next_player++ % MAX_SOURCES] = info;
    pthread_mutex_unlock(&lock);
    return status;
}

JNIEXPORT void JNICALL
Java_com_movtery_zalithlauncher_feature_record_AudioTap_nativeInstall(JNIEnv *env, jclass clazz) {
    static int installed;
    if (installed) return;
    installed = 1;

    SLObjectItf object;
    SLEngineItf engine;
    if (slCreateEngine(&object, 0, NULL, 0, NULL, NULL) != SL_RESULT_SUCCESS) return;
    if ((*object)->Realize(object, SL_BOOLEAN_FALSE) == SL_RESULT_SUCCESS
        && (*object)->GetInterface(object, SL_IID_ENGINE, &engine) == SL_RESULT_SUCCESS) {
        real_create_player = (*engine)->CreateAudioPlayer;
        patch(&(*engine)->CreateAudioPlayer, (void *) hook_create_player);
        real_get_interface = (*object)->GetInterface;
        patch(&(*object)->GetInterface, (void *) hook_get_interface);
    }
    (*object)->Destroy(object);
}

/* Starts or stops keeping samples, returns the sample rate or 0 if no player was seen */
JNIEXPORT jint JNICALL
Java_com_movtery_zalithlauncher_feature_record_AudioTap_nativeSetCapturing(JNIEnv *env, jclass clazz, jboolean enable) {
    pthread_mutex_lock(&lock);
    capturing = enable;
    ring_head = ring_size = 0;
    source_t *source = active_queue == NULL ? NULL : find(queues, active_queue);
    int rate = source == NULL ? 0 : source->rate;
    pthread_mutex_unlock(&lock);
    return rate;
}

/* Reads interleaved stereo samples, returns how many shorts were written */
JNIEXPORT jint JNICALL
Java_com_movtery_zalithlauncher_feature_record_AudioTap_nativeRead(JNIEnv *env, jclass clazz, jshortArray out, jint max) {
    pthread_mutex_lock(&lock);
    size_t count = ring_size < (size_t) max ? ring_size : (size_t) max;
    count &= ~(size_t) 1;
    size_t first = count < RING_SAMPLES - ring_head ? count : RING_SAMPLES - ring_head;
    (*env)->SetShortArrayRegion(env, out, 0, (jsize) first, ring + ring_head);
    (*env)->SetShortArrayRegion(env, out, (jsize) first, (jsize) (count - first), ring);
    ring_head = (ring_head + count) % RING_SAMPLES;
    ring_size -= count;
    pthread_mutex_unlock(&lock);
    return (jint) count;
}
