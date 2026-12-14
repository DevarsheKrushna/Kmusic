#pragma once
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <complex>
#include <vector>

namespace km {
constexpr int bands=8, maxChannels=8;
struct Parameters {
    // enable, preamp (dB), balance, limiter, followed by (Hz,dB,Q) triples.
    std::array<float, 45> values{};
};
inline double amplitude(double db) { return std::pow(10.0,db/20); }

struct Peak {
    double b0=1,b1=0,b2=0,a1=0,a2=0;
    double z1[maxChannels]{},z2[maxChannels]{};
    void configure(int rate, double hz, double db, double q, int type=0) {
        if (db==0 || hz>=rate*.49 || hz<15 || q<=0) return;
        const double a=amplitude(db*.5), w=6.283185307179586*hz/rate;
        const double alpha=std::sin(w)/(2*q), norm=1/(1+alpha/a);
        if(type==1 || type==2) {
            const double c=std::cos(w), k=2*std::sqrt(a)*alpha;
            const double sign=type==1?1:-1;
            const double den=a+1+sign*(a-1)*c+k;
            b0=a*(a+1-sign*(a-1)*c+k)/den;
            b1=2*a*(sign*(a-1)-(a+1)*c)/den;
            b2=a*(a+1-sign*(a-1)*c-k)/den;
            a1=-2*(sign*(a-1)+(a+1)*c)/den;
            a2=(a+1+sign*(a-1)*c-k)/den;
            return;
        }
        b0=(1+alpha*a)*norm;
        b1=a1=-2*std::cos(w)*norm;
        b2=(1-alpha*a)*norm;
        a2=(1-alpha/a)*norm;
    }
    double magnitude(std::complex<double> z) const {
        return std::abs((b0+b1*z+b2*z*z)/(1.0+a1*z+a2*z*z));
    }
    double filter(int ch,double x) {
        const double y=b0*x+z1[ch];
        z1[ch]=b1*x-a1*y+z2[ch];
        z2[ch]=b2*x-a2*y;
        return y;
    }
};

struct Bank {
    Peak filters[bands+2];
    double width=1, threshold=0, slope=0, compressorGain=1, attack=0;
    double wet=0, feedback=0, damping=0;
    int delay=0;
    double gain=1, balance=0, envelope=1, release=0;
    bool enabled=false, limiter=false;
    void configure(const Parameters& params,int rate) {
        const auto& v=params.values;
        enabled=v[0]!=0;
        gain=amplitude(v[1]);
        balance=v[2];
        limiter=v[3]!=0;
        release=1-std::exp(-1.0/(rate*.080));
        for(int i=0;i<bands;i++) filters[i].configure(rate,v[4+i*3],v[5+i*3],v[6+i*3],int(v[28+i]));
        filters[bands].configure(rate,120,v[36],.707,1);
        filters[bands+1].configure(rate,4200,v[37],.707,2);
        width=1+v[38];
        threshold=32768*amplitude(v[39]);
        slope=v[40]>1 ? 1-1/v[40] : 0;
        attack=1-std::exp(-1.0/(rate*.005));
        wet=v[41];
        feedback=v[42];
        damping=v[43];
        delay=int(rate*v[44]/1000);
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
        if(enabled && channels==2 && width!=1) {
            const double mid=(out[0]+out[1])*.5, side=(out[0]-out[1])*.5*width;
            out[0]=mid+side;
            out[1]=mid-side;
            peak=std::max(std::abs(out[0]),std::abs(out[1]));
        }
        if(enabled && slope>0) {
            const double target=peak>threshold ? std::pow(threshold/peak,slope) : 1;
            compressorGain+=(target-compressorGain)*(target<compressorGain?attack:release);
            for(int c=0;c<channels;c++) out[c]*=compressorGain;
        }
    }
};

class Room {
    struct Comb {
        std::vector<float> line;
        size_t cursor=0;
        double low=0;
        double tick(double x,double feedback,double damping) {
            const double y=line[cursor];
            low+=(y-low)*(1-damping);
            line[cursor]=float(x+feedback*low);
            cursor=(cursor+1)%line.size();
            return y;
        }
    };
    Comb combs[2][4];
    std::vector<float> predelay;
    size_t cursor=0;
public:
    explicit Room(int rate):predelay(rate/5+1) {
        const double lengths[]={.0297,.0371,.0411,.0437};
        for(int ch=0;ch<2;ch++) for(int j=0;j<4;j++)
            combs[ch][j].line.resize(std::max(1,int(rate*(lengths[j]+.0011*ch))));
    }
    void tick(double* y,int channels,const Bank& bank,double mix) {
        if(channels>2) return;
        predelay[cursor]=mix>0 ? float(channels==2?(y[0]+y[1])*.5:y[0]) : 0;
        const auto index=(cursor+predelay.size()-bank.delay)%predelay.size();
        cursor=(cursor+1)%predelay.size();
        for(int ch=0;ch<channels;ch++) {
            double sum=0;
            for(auto& comb:combs[ch]) sum+=comb.tick(predelay[index],bank.feedback,bank.damping);
            y[ch]=y[ch]*(1-mix)+sum*.25*mix;
        }
    }
};

class Output {
    double envelope=1;
public:
    double peak=0;
    void limit(double* out,int channels,const Bank& bank) {
        double level=0;
        for(int c=0;c<channels;c++) level=std::max(level,std::abs(out[c]));
        peak=std::max(peak,level);
        if(bank.enabled && bank.limiter) {
            // Zero look-ahead, stereo linked, 80 ms recovery. Sample peak only.
            envelope=std::min(envelope+(1-envelope)*bank.release,32000.0/std::max(level,1.0));
            for(int c=0;c<channels;c++) out[c]*=envelope;
        }
    }
};

class Equalizer {
    Bank current{},previous{};
    Room room;
    Output output;
    int tail=0;
    int channels,rate,left=0,transition;
    bool initialized=false;
public:
    Equalizer(int sr,int ch):room(sr),channels(ch),rate(sr),transition(std::max(1,sr/200)) {}
    void set(const Parameters& p) {
        previous=current;
        current=Bank{};
        current.configure(p,rate);
        left=initialized ? transition : 0;
        initialized=true;
    }
    double peak() const {return output.peak/32768;}
    void process(int16_t* data,int frames) {
        output.peak=0;
        if (!current.enabled && !left) return;
        for(int i=0;i<frames;i++,data+=channels) {
            double y[maxChannels],old[maxChannels];
            current.frame(data,channels,y);
            if(left>0) {
                previous.frame(data,channels,old);
                for(int c=0;c<channels;c++) y[c]+=(old[c]-y[c])*left/transition;
                left--;
            }
            double mix=current.enabled?current.wet:0;
            if(left>0) mix+=((previous.enabled?previous.wet:0)-mix)*left/transition;
            if(mix>0) tail=rate;
            if(tail>0) {
                room.tick(y,channels,current,mix);
                tail--;
            }
            output.limit(y,channels,current);
            for(int c=0;c<channels;c++)
                data[c]=static_cast<int16_t>(std::lround(std::clamp(y[c],-32768.0,32767.0)));
        }
    }
};
}
