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
extern "C" JNIEXPORT jfloat JNICALL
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
    return float(engine->peak());
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_dev_kmusic_ToneProcessor_response(JNIEnv* env,jobject,jfloatArray update,jint rate) {
    km::Parameters p;
    env->GetFloatArrayRegion(update,0,p.values.size(),p.values.data());
    km::Bank bank;
    bank.configure(p,rate);
    constexpr int count=192;
    jfloat result[count];
    for(int i=0;i<count;i++) {
        const double hz=20*std::pow(std::min(20000.,rate*.49)/20.,double(i)/(count-1));
        const auto z=std::polar(1.,-6.283185307179586*hz/rate);
        double gain=bank.gain;
        for(const auto& filter:bank.filters) gain*=filter.magnitude(z);
        result[i]=float(20*std::log10(std::max(1e-10,gain)));
    }
    auto array=env->NewFloatArray(count);
    env->SetFloatArrayRegion(array,0,count,result);
    return array;
}
