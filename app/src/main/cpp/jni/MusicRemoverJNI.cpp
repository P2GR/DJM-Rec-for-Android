#include <jni.h>

#include <new>
#include <utility>
#include <vector>

#include "../MusicRemover.h"

// The set editor's music removal for the phone mic. Every call stands on its own, so windows can run on several threads.
extern "C" {

JNIEXPORT jint JNICALL
Java_com_audiopro_djmrec_editor_NativeMusicRemover_windowFrames(JNIEnv* /*env*/, jobject /*thiz*/, jint sampleRate) {
    return djmrec::MusicRemover::windowFrames(sampleRate);
}

/** Cleans one window of @p mic in place; false when an array has another length, or memory runs out. */
JNIEXPORT jboolean JNICALL
Java_com_audiopro_djmrec_editor_NativeMusicRemover_clean(
    JNIEnv* env, jobject /*thiz*/, jint sampleRate, jfloatArray left, jfloatArray right, jfloatArray mic) {
    const jsize frames = djmrec::MusicRemover::windowFrames(sampleRate);
    if (!left || !right || !mic || env->GetArrayLength(left) != frames || env->GetArrayLength(right) != frames ||
        env->GetArrayLength(mic) != frames) return JNI_FALSE;
    try {
        std::vector<float> l(frames), r(frames), heard(frames);
        env->GetFloatArrayRegion(left, 0, frames, l.data());
        env->GetFloatArrayRegion(right, 0, frames, r.data());
        env->GetFloatArrayRegion(mic, 0, frames, heard.data());
        djmrec::MusicRemover(sampleRate).process(std::move(l), std::move(r), heard);
        env->SetFloatArrayRegion(mic, 0, frames, heard.data());
        return JNI_TRUE;
    } catch (const std::bad_alloc&) {
        return JNI_FALSE;
    }
}

} // extern "C"
