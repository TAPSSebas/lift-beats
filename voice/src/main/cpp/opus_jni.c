#include <jni.h>
#include <stdint.h>
#include <opus.h>

#define FN(name) JNICALL Java_app_liftbeats_voice_OpusNative_##name
#define MAX_PACKET 1200
#define MAX_FRAME 960

JNIEXPORT jlong FN(encoderCreate)(JNIEnv *env, jobject self, jint rate, jint bitrate) {
    int err = OPUS_OK;
    OpusEncoder *e = opus_encoder_create(rate, 1, OPUS_APPLICATION_VOIP, &err);
    if (err != OPUS_OK) return 0;
    opus_encoder_ctl(e, OPUS_SET_BITRATE(bitrate));
    opus_encoder_ctl(e, OPUS_SET_INBAND_FEC(1));
    opus_encoder_ctl(e, OPUS_SET_PACKET_LOSS_PERC(5));
    opus_encoder_ctl(e, OPUS_SET_COMPLEXITY(5));
    return (jlong) (intptr_t) e;
}

JNIEXPORT jbyteArray FN(encode)(JNIEnv *env, jobject self, jlong h, jshortArray pcm) {
    jsize n = (*env)->GetArrayLength(env, pcm);
    if (n > MAX_FRAME) return NULL;
    jshort in[MAX_FRAME];
    unsigned char out[MAX_PACKET];
    (*env)->GetShortArrayRegion(env, pcm, 0, n, in);
    int size = opus_encode((OpusEncoder *) (intptr_t) h, in, n, out, sizeof out);
    if (size < 0) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, size);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, size, (const jbyte *) out);
    return result;
}

JNIEXPORT void FN(encoderDestroy)(JNIEnv *env, jobject self, jlong h) {
    opus_encoder_destroy((OpusEncoder *) (intptr_t) h);
}

JNIEXPORT jlong FN(decoderCreate)(JNIEnv *env, jobject self, jint rate) {
    int err = OPUS_OK;
    OpusDecoder *d = opus_decoder_create(rate, 1, &err);
    return err == OPUS_OK ? (jlong) (intptr_t) d : 0;
}

/* data == NULL asks Opus to conceal a lost frame. fec recovers it from the frame after it. */
JNIEXPORT jint FN(decode)(JNIEnv *env, jobject self, jlong h, jbyteArray data, jshortArray pcm, jboolean fec) {
    jsize cap = (*env)->GetArrayLength(env, pcm);
    if (cap > MAX_FRAME) return OPUS_BAD_ARG;
    jshort out[MAX_FRAME];
    unsigned char in[MAX_PACKET];
    jsize len = 0;
    if (data) {
        len = (*env)->GetArrayLength(env, data);
        if (len == 0 || len > MAX_PACKET) return OPUS_BAD_ARG;
        (*env)->GetByteArrayRegion(env, data, 0, len, (jbyte *) in);
    }
    int n = opus_decode((OpusDecoder *) (intptr_t) h, data ? in : NULL, len, out, cap, data && fec);
    if (n > 0) (*env)->SetShortArrayRegion(env, pcm, 0, n, out);
    return n;
}

JNIEXPORT void FN(decoderDestroy)(JNIEnv *env, jobject self, jlong h) {
    opus_decoder_destroy((OpusDecoder *) (intptr_t) h);
}
