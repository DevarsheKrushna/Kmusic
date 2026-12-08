#include "equalizer.hpp"
#include <jni.h>

extern "C" JNIEXPORT jlong JNICALL
Java_dev_kmusic_ToneProcessor_create(JNIEnv*,jobject,jint rate,jint channels) {
    return reinterpret_cast<jlong>(new km::Equalizer(rate,channels));
}
extern "C" JNIEXPORT void JNICALL
Java_dev_kmusic_ToneProcessor_destroy(JNIEnv*,jobject,jlong handle) {
    delete reinterpret_cast<km::Equalizer*>(handle);
}
extern "C" JNIEXPORT void JNICALL
Java_dev_kmusic_ToneProcessor_process(JNIEnv* env,jobject,jlong handle,jobject buffer,
                                    jint frames,jfloatArray update) {
    auto* engine=reinterpret_cast<km::Equalizer*>(handle);
    if(update) {
        km::Parameters p;
        env->GetFloatArrayRegion(update,0,p.values.size(),p.values.data());
        engine->set(p);
    }
    auto* pcm=static_cast<int16_t*>(env->GetDirectBufferAddress(buffer));
    engine->process(pcm,frames);
}
