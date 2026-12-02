#include <jni.h>
#include <stdint.h>
#include <stddef.h>

extern int32_t fm_pcm(const uint8_t *, size_t, uint8_t *, size_t, int32_t, int32_t, int32_t, int32_t *);

JNIEXPORT jint JNICALL Java_app_futuremagic_tts_Pcm_convert(
    JNIEnv *env, jclass cls, jbyteArray input, jint length, jbyteArray output,
    jint rate, jint format, jint channels, jintArray state) {
    if (length <= 0 || length > (*env)->GetArrayLength(env, input) ||
        (*env)->GetArrayLength(env, state) != 2) return -1;
    jint cursor[2];
    (*env)->GetIntArrayRegion(env, state, 0, 2, cursor);
    jbyte *src = (*env)->GetByteArrayElements(env, input, NULL);
    if (!src) return -1;
    jbyte *dst = (*env)->GetByteArrayElements(env, output, NULL);
    int result = -1;
    if (dst) {
        result = fm_pcm((uint8_t *)src, length, (uint8_t *)dst,
            (*env)->GetArrayLength(env, output), rate, format, channels, cursor);
        (*env)->ReleaseByteArrayElements(env, output, dst, result < 0 ? JNI_ABORT : 0);
    }
    (*env)->ReleaseByteArrayElements(env, input, src, JNI_ABORT);
    if (result >= 0) (*env)->SetIntArrayRegion(env, state, 0, 2, cursor);
    return result;
}
