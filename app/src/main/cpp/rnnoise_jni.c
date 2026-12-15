/* JNI for chat.weights.mic.cloud.Rnnoise. Denoises 48 kHz mono 16-bit PCM in place, 10 ms at a time. */
#include <jni.h>
#include <math.h>
#include <stdint.h>
#include "rnnoise.h"

/* rnnoise_get_frame_size(): 480 samples, 10 ms at 48 kHz, the size of one WebRTC record buffer. */
#define FRAME 480

JNIEXPORT jlong JNICALL
Java_chat_weights_mic_cloud_Rnnoise_create(JNIEnv *env, jobject self) {
    return (jlong) (intptr_t) rnnoise_create(NULL);
}

JNIEXPORT void JNICALL
Java_chat_weights_mic_cloud_Rnnoise_denoise(JNIEnv *env, jobject self, jlong st, jbyteArray pcm) {
    int16_t s[FRAME];
    float x[FRAME];
    (*env)->GetByteArrayRegion(env, pcm, 0, sizeof s, (jbyte *) s);
    for (int i = 0; i < FRAME; i++) x[i] = s[i];
    rnnoise_process_frame((DenoiseState *) (intptr_t) st, x, x);
    for (int i = 0; i < FRAME; i++) s[i] = (int16_t) lrintf(fminf(fmaxf(x[i], -32768.f), 32767.f));
    (*env)->SetByteArrayRegion(env, pcm, 0, sizeof s, (const jbyte *) s);
}

JNIEXPORT void JNICALL
Java_chat_weights_mic_cloud_Rnnoise_destroy(JNIEnv *env, jobject self, jlong st) {
    rnnoise_destroy((DenoiseState *) (intptr_t) st);
}
