#include "../app/src/main/cpp/equalizer.hpp"
#include <cassert>
#include <iostream>
#include <vector>
#include <random>
using namespace km;

double response(float freq, float q, float gain, int rate) {
    Equalizer eq(rate,2);
    Parameters p;
    p.values={1,0,0,0,1000,gain,q};
    eq.set(p);
    std::vector<int16_t> a(rate*2);
    for(int i=0;i<rate;i++) a[i*2]=int16_t(4000*std::sin(6.28318530718*i*freq/rate));
    auto in=a;
    for(int i=0;i<rate;i+=257) eq.process(a.data()+2*i,std::min(257,rate-i));
    double x=0,y=0;
    for(int i=rate/2;i<rate;i++) {
        assert(a[2*i+1]==0);
        x+=double(in[2*i])*in[2*i];y+=double(a[2*i])*a[2*i];
    }
    return 10*std::log10(y/x);
}

int main() {
    std::mt19937 rng(42);
    for(int rate:{32000,44100,48000,96000}) {
        for(int ch:{1,2,6,8}) {
            Equalizer eq(rate,ch);
            std::vector<int16_t> input(4096*ch);
            for(auto& x:input) x=static_cast<int16_t>(rng());
            input[0]=-32768;input[1]=32767;
            auto a=input;
            Parameters p;
            p.values={0,12,1,1,90,12,2};
            eq.set(p);eq.process(a.data(),4096);assert(input==a);
            p.values={1,0,0,0};eq.set(p);eq.process(a.data(),4096);assert(a==input);
            p.values={1,-6,0,0};eq.set(p);eq.process(a.data(),4096);
            for(int i=1024*ch;i<4096*ch;i++) assert(std::abs(a[i]-input[i]*amplitude(-6))<=.501);
            p.values={1,12,0,1,1000,12,.4f};eq.set(p);eq.process(a.data(),4096);
            for(int i=1024*ch;i<4096*ch;i++) assert(std::abs(int(a[i]))<=32000);
            p.values={};eq.set(p);eq.process(a.data(),4096);
            a=input;eq.process(a.data(),4096);assert(a==input);
        }
        assert(std::abs(response(1000,1,6,rate)-6)<.01);
        assert(std::abs(response(1000,1,-9,rate)+9)<.01);
        assert(response(500,.5,9,rate)>response(500,5,9,rate)+3);
    }
    Parameters p; p.values={1,0,1,0};
    Equalizer eq(48000,2);eq.set(p);
    int16_t frame[]={1234,-1234};eq.process(frame,1);
    assert(frame[0]==0 && frame[1]==-1234);
    // Check the actual transfer functions used by the UI response graph.
    for(int kind:{1,2}) {
        Peak shelf;
        shelf.configure(48000,1000,6,.707,kind);
        const double low=20*std::log10(shelf.magnitude({1,0}));
        const double high=20*std::log10(shelf.magnitude({-1,0}));
        assert(std::abs(low-(kind==1?6:0))<1e-5);
        assert(std::abs(high-(kind==2?6:0))<1e-5);
    }
    Parameters room;
    room.values[0]=1;
    room.values[41]=.4f;
    room.values[42]=.65f;
    room.values[43]=.5f;
    room.values[44]=20;
    Equalizer echo(48000,2);
    echo.set(room);
    std::vector<int16_t> impulse(48000*2);
    impulse[0]=impulse[1]=24000;
    echo.process(impulse.data(),48000);
    assert(std::abs(impulse[0]-14400)<=1);
    assert(std::all_of(impulse.begin()+2,impulse.begin()+4700,[](auto x){return x==0;}));
    assert(*std::max_element(impulse.begin()+4700,impulse.end())>2000);
    Parameters dynamics;
    dynamics.values[0]=1;
    dynamics.values[39]=-20;
    dynamics.values[40]=4;
    Equalizer compression(48000,1);
    compression.set(dynamics);
    std::vector<int16_t> loud(24000,30000);
    compression.process(loud.data(),24000);
    assert(loud.back()<6000 && loud.back()>4000);
    Parameters narrow;
    narrow.values[0]=1;
    narrow.values[38]=-1;
    Equalizer mono(44100,2);
    mono.set(narrow);
    int16_t stereo[]={1234,-1234};
    mono.process(stereo,1);
    assert(stereo[0]==0 && stereo[1]==0);
    std::cout<<"PASS: shelves, reverb pre-delay and tail, compression, stereo width\n";
    std::cout<<"PASS: bypass, flat, preamp, limiter, peak gain/cut, Q, balance, channel isolation, block boundaries\n";
}
