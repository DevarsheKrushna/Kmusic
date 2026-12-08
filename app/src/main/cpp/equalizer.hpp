#pragma once
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>

namespace km {
constexpr int bands=8, maxChannels=8;
struct Parameters {
    // enable, preamp (dB), balance, limiter, followed by (Hz,dB,Q) triples.
    std::array<float, 4+bands*3> values{};
};
inline double amplitude(double db) { return std::pow(10.0,db/20); }

struct Peak {
    double b0=1,b1=0,b2=0,a1=0,a2=0;
    double z1[maxChannels]{},z2[maxChannels]{};
    void configure(int rate, double hz, double db, double q) {
        if (db==0 || hz>=rate*.49 || hz<15 || q<=0) return;
        const double a=amplitude(db*.5), w=6.283185307179586*hz/rate;
        const double alpha=std::sin(w)/(2*q), norm=1/(1+alpha/a);
        b0=(1+alpha*a)*norm;
        b1=a1=-2*std::cos(w)*norm;
        b2=(1-alpha*a)*norm;
        a2=(1-alpha/a)*norm;
    }
    double filter(int ch,double x) {
        const double y=b0*x+z1[ch];
        z1[ch]=b1*x-a1*y+z2[ch];
        z2[ch]=b2*x-a2*y;
        return y;
    }
};

struct Bank {
    Peak filters[bands];
    double gain=1, balance=0, envelope=1, release=0;
    bool enabled=false, limiter=false;
    void configure(const Parameters& params,int rate) {
        const auto& v=params.values;
        enabled=v[0]!=0;
        gain=amplitude(v[1]);
        balance=v[2];
        limiter=v[3]!=0;
        release=1-std::exp(-1.0/(rate*.080));
        for(int i=0;i<bands;i++) filters[i].configure(rate,v[4+i*3],v[5+i*3],v[6+i*3]);
    }
    void frame(const int16_t* input,int channels,double* out) {
        double peak=0;
        for(int c=0;c<channels;c++) {
            double x=input[c];
            if(enabled) {
                x*=gain;
                if(channels==2) x*=1-std::max(0.0,c==0?balance:-balance);
                for(auto& filter:filters) x=filter.filter(c,x);
            }
            out[c]=x;
            peak=std::max(peak,std::abs(x));
        }
        if(enabled && limiter) {
            // Zero look-ahead, stereo linked, 80 ms recovery. Sample peak only.
            envelope=std::min(envelope+(1-envelope)*release,32000.0/std::max(peak,1.0));
            for(int c=0;c<channels;c++) out[c]*=envelope;
        }
    }
};

class Equalizer {
    Bank current{},previous{};
    int channels,rate,left=0,transition;
    bool initialized=false;
public:
    Equalizer(int sr,int ch):channels(ch),rate(sr),transition(std::max(1,sr/200)) {}
    void set(const Parameters& p) {
        previous=current;
        current=Bank{};
        current.configure(p,rate);
        left=initialized ? transition : 0;
        initialized=true;
    }
    void process(int16_t* data,int frames) {
        if (!current.enabled && !left) return;
        for(int i=0;i<frames;i++,data+=channels) {
            double y[maxChannels],old[maxChannels];
            current.frame(data,channels,y);
            if(left>0) {
                previous.frame(data,channels,old);
                for(int c=0;c<channels;c++) y[c]+=(old[c]-y[c])*left/transition;
                left--;
            }
            for(int c=0;c<channels;c++)
                data[c]=static_cast<int16_t>(std::lround(std::clamp(y[c],-32768.0,32767.0)));
        }
    }
};
}
