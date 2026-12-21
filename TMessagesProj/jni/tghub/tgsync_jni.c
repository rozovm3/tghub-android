// TGHub: JNI for the TGHub Sync client core (org.telegram.tghub.TGHubSyncCore). The core is Rust in the prebuilt
// tgrust archive (rust-bundle), its C API is tghub_sync.h.
#include <jni.h>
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
