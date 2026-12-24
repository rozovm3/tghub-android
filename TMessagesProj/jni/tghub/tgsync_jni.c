// TGHub: JNI for the TGHub Sync client core (org.telegram.tghub.TGHubSyncCore). The core is Rust in the prebuilt
// tgrust archive (rust-bundle), its C API is tghub_sync.h.
#include <jni.h>
#include <stdint.h>
#include "tghub_sync.h"

JNIEXPORT jint Java_org_telegram_tghub_TGHubSyncCore_nativeAbiVersion(JNIEnv *env, jclass clazz) {
    return (jint) tgsync_abi_version();
}

JNIEXPORT jstring Java_org_telegram_tghub_TGHubSyncCore_nativeVersion(JNIEnv *env, jclass clazz) {
    return (*env)->NewStringUTF(env, tgsync_version());
}

JNIEXPORT jint Java_org_telegram_tghub_TGHubSyncCore_nativeSelfTest(JNIEnv *env, jclass clazz) {
    return (jint) tgsync_selftest();
}

// The bytes of a Java array, for the time of one call.
typedef struct {
    jbyteArray array;
    jbyte *data;
    jsize size;
} Bytes;

// 0 if there are none to be had; an exception (no memory) does not stay pending: the caller returns an error.
static int take(JNIEnv *env, jbyteArray array, Bytes *bytes) {
    bytes->array = array;
    bytes->data = NULL;
    bytes->size = 0;
    if (array == NULL) {
        return 0;
    }
    bytes->size = (*env)->GetArrayLength(env, array);
    bytes->data = (*env)->GetByteArrayElements(env, array, NULL);
    if (bytes->data == NULL) {
        (*env)->ExceptionClear(env);
        return 0;
    }
    return 1;
}

static void give(JNIEnv *env, Bytes *bytes) {
    if (bytes->data != NULL) {
        (*env)->ReleaseByteArrayElements(env, bytes->array, bytes->data, JNI_ABORT);
    }
}

JNIEXPORT jlong Java_org_telegram_tghub_TGHubSyncCore_nativeOpen(JNIEnv *env, jclass clazz, jlong user, jbyteArray server) {
    Bytes key;
    tgsync_engine *engine = NULL;
    if (take(env, server, &key) && key.size == 32) {
        engine = tgsync_open((uint64_t) user, (const uint8_t *) key.data);
    }
    give(env, &key);
    return (jlong) (intptr_t) engine;
}

JNIEXPORT jint Java_org_telegram_tghub_TGHubSyncCore_nativeLoad(JNIEnv *env, jclass clazz, jlong engine, jbyteArray key, jbyteArray value) {
    Bytes k, v;
    int32_t result = TGSYNC_ARGUMENT;
    const int whole = take(env, key, &k) & take(env, value, &v);
    if (engine != 0 && whole) {
        result = tgsync_load((tgsync_engine *) (intptr_t) engine, (const uint8_t *) k.data, (size_t) k.size,
                             (const uint8_t *) v.data, (size_t) v.size);
    }
    give(env, &k);
    give(env, &v);
    return (jint) result;
}

// output[0]: the encoded output if the result is TGSYNC_OK.
JNIEXPORT jint Java_org_telegram_tghub_TGHubSyncCore_nativeCall(JNIEnv *env, jclass clazz, jlong engine, jlong now, jbyteArray random, jbyteArray command, jobjectArray output) {
    Bytes r, c;
    tgsync_buffer buffer = {NULL, 0};
    int32_t result = TGSYNC_ARGUMENT;
    const int whole = take(env, random, &r) & take(env, command, &c);
    if (engine != 0 && whole && now >= 0 && output != NULL && (*env)->GetArrayLength(env, output) == 1) {
        result = tgsync_call((tgsync_engine *) (intptr_t) engine, (uint64_t) now, (const uint8_t *) r.data, (size_t) r.size,
                             (const uint8_t *) c.data, (size_t) c.size, &buffer);
    }
    give(env, &r);
    give(env, &c);
    if (result == TGSYNC_OK) {
        jbyteArray bytes = buffer.size <= INT32_MAX ? (*env)->NewByteArray(env, (jsize) buffer.size) : NULL;
        if (bytes != NULL) {
            (*env)->SetByteArrayRegion(env, bytes, 0, (jsize) buffer.size, (const jbyte *) buffer.data);
            (*env)->SetObjectArrayElement(env, output, 0, bytes);
            (*env)->DeleteLocalRef(env, bytes);
        }
        if (bytes == NULL || (*env)->ExceptionCheck(env)) {
            // The engine has gone on, but what it gave is lost: it has to be made anew from what is saved.
            (*env)->ExceptionClear(env);
            result = TGSYNC_BROKEN;
        }
    }
    tgsync_buffer_free(&buffer);
    return (jint) result;
}

JNIEXPORT void Java_org_telegram_tghub_TGHubSyncCore_nativeClose(JNIEnv *env, jclass clazz, jlong engine) {
    tgsync_close((tgsync_engine *) (intptr_t) engine);
}
