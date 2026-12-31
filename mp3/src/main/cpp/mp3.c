#include <jni.h>
#include <lame.h>

#define GF(handle) ((lame_global_flags *) (intptr_t) (handle))
#define JNI(type, name) JNIEXPORT type JNICALL Java_com_sanayu_mp3_Mp3Encoder_##name

JNI(jlong, open)(JNIEnv *env, jobject self, jint sampleRate, jint channels, jint vbrQuality) {
    lame_global_flags *gf = lame_init();
    if (!gf) return 0;
    lame_set_in_samplerate(gf, sampleRate);
    lame_set_num_channels(gf, channels);
    lame_set_mode(gf, channels == 1 ? MONO : JOINT_STEREO);
    lame_set_VBR(gf, vbr_default);
    lame_set_VBR_quality(gf, (float) vbrQuality);
    lame_set_quality(gf, 5);
    lame_set_bWriteVbrTag(gf, 1);
    // The tags are written by Mp3Tags.kt.
    lame_set_write_id3tag_automatic(gf, 0);
    if (lame_init_params(gf) < 0) {
        lame_close(gf);
        return 0;
    }
    return (jlong) (intptr_t) gf;
}

JNI(jint, encode)(JNIEnv *env, jobject self, jlong handle, jshortArray pcm, jint frames, jint channels, jbyteArray out) {
    jshort *in = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    if (!in) return -1;
    jbyte *mp3 = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    jint size = -1;
    if (mp3) {
        jsize room = (*env)->GetArrayLength(env, out);
        size = channels == 1
            ? lame_encode_buffer(GF(handle), in, in, frames, (unsigned char *) mp3, room)
            : lame_encode_buffer_interleaved(GF(handle), in, frames, (unsigned char *) mp3, room);
        (*env)->ReleasePrimitiveArrayCritical(env, out, mp3, 0);
    }
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, in, JNI_ABORT);
    return size;
}

JNI(jint, flush)(JNIEnv *env, jobject self, jlong handle, jbyteArray out) {
    jbyte *mp3 = (*env)->GetByteArrayElements(env, out, NULL);
    if (!mp3) return -1;
    jint size = lame_encode_flush(GF(handle), (unsigned char *) mp3, (*env)->GetArrayLength(env, out));
    (*env)->ReleaseByteArrayElements(env, out, mp3, 0);
    return size;
}

/** The first frame, which says how long the song is and where in it to seek; known only at the end. */
JNI(jint, header)(JNIEnv *env, jobject self, jlong handle, jbyteArray out) {
    jbyte *mp3 = (*env)->GetByteArrayElements(env, out, NULL);
    if (!mp3) return -1;
    size_t room = (size_t) (*env)->GetArrayLength(env, out);
    size_t size = lame_get_lametag_frame(GF(handle), (unsigned char *) mp3, room);
    (*env)->ReleaseByteArrayElements(env, out, mp3, 0);
    return size > room ? -1 : (jint) size;
}

JNI(void, close)(JNIEnv *env, jobject self, jlong handle) {
    lame_close(GF(handle));
}
