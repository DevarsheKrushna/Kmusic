package dev.kmusic

import kotlin.math.*

internal const val LAB_RATE = 12000
internal const val HOP = 256
internal const val WINDOW = 1024
internal const val STEP = HOP*4

internal data class Notes(val melody: Float,val certainty: Float,val peaks: List<Float>)
internal fun midi(hz: Float, tuning: Int=440)=(69+12*log2(hz/tuning)).roundToInt()

// Radix-2 transform. Use a shared twiddle table for analysis and overlap-add synthesis.
internal class Spectrum {
    private val cosines=DoubleArray(WINDOW/2) { cos(2*PI*it/WINDOW) }
    private val sines=DoubleArray(WINDOW/2) { sin(2*PI*it/WINDOW) }
    private val reverse=IntArray(WINDOW) {Integer.reverse(it) ushr (32-Integer.numberOfTrailingZeros(WINDOW))}
    private val window=DoubleArray(WINDOW) { .5-.5*cos(2*PI*it/WINDOW) }

    private fun fft(re: DoubleArray,im: DoubleArray,inverse: Boolean) {
        for(i in re.indices) {
            val j=reverse[i]
            if(j>i) {
                val a=re[i]; re[i]=re[j]; re[j]=a
                val b=im[i]; im[i]=im[j]; im[j]=b
            }
        }
        var span=2
        while(span<=WINDOW) {
            for(base in 0 until WINDOW step span) for(k in 0 until span/2) {
                val i=base+k
                val j=i+span/2
                val twiddle=k*WINDOW/span
                val c=cosines[twiddle]
                val s=if(inverse) sines[twiddle] else -sines[twiddle]
                val x=re[j]*c-im[j]*s
                val y=re[j]*s+im[j]*c
                re[j]=re[i]-x; im[j]=im[i]-y
                re[i]+=x; im[i]+=y
            }
            span*=2
        }
    }

    class Frame {
        val real=DoubleArray(WINDOW)
        val imag=DoubleArray(WINDOW)
        val magnitude=DoubleArray(WINDOW/2+1)
    }

    fun analyze(input: DoubleArray,frame: Frame) {
        for(i in input.indices) frame.real[i]=input[i]*window[i]
        frame.imag.fill(0.0)
        fft(frame.real,frame.imag,false)
        for(i in frame.magnitude.indices) frame.magnitude[i]=sqrt(frame.real[i]*frame.real[i]+frame.imag[i]*frame.imag[i])
    }

    private val scratch=DoubleArray(9)
    private val real=DoubleArray(WINDOW)
    private val imag=DoubleArray(WINDOW)
    // Median-filter harmonic/percussive separation. Estimate one soft mask, then
    // derive its complement by subtraction after synthesis for exact reconstruction.
    fun harmonic(frames: List<Frame>,overlap: DoubleArray) {
        val middle=frames[4]
        for(i in middle.magnitude.indices) {
            for(j in scratch.indices) scratch[j]=frames[j].magnitude[i]
            scratch.sort()
            val h=scratch[4]
            for(j in scratch.indices) scratch[j]=middle.magnitude[(i+j-4).coerceIn(0,WINDOW/2)]
            scratch.sort()
            val p=scratch[4]
            val mask=h*h/(h*h+p*p+1e-18)
            real[i]=middle.real[i]*mask
            imag[i]=middle.imag[i]*mask
            if(i>0 && i<WINDOW/2) {
                real[WINDOW-i]=real[i]
                imag[WINDOW-i]=-imag[i]
            }
        }
        fft(real,imag,true)
        for(i in overlap.indices) overlap[i]+=real[i]*window[i]/(1.5*WINDOW)
    }

    fun notes(input: DoubleArray): Notes {
        if(input.sumOf {it*it}/WINDOW<1e-6) return Notes(0f,0f,emptyList())
        val frame=Frame()
        analyze(input,frame)
        val bins=frame.magnitude
        val threshold=bins.max()*0.20
        val candidates=(5..170).filter {bins[it]>threshold && bins[it]>bins[it-1] && bins[it]>=bins[it+1]}
            .sortedByDescending {bins[it]}
        val pitches=mutableListOf<Float>()
        for(i in candidates) {
            val left=ln(bins[i-1]+1e-12)
            val right=ln(bins[i+1]+1e-12)
            val offset=.5*(left-right)/(left+right-2*ln(bins[i]+1e-12))
            val hz=((i+offset)*LAB_RATE/WINDOW).toFloat()
            if(pitches.none { low ->
                val ratio=hz/low
                ratio>=1.96 && abs(ratio-round(ratio))<.035
            }) pitches.add(hz)
            if(pitches.size==5) break
        }
        // YIN cumulative mean normalized difference, with parabolic refinement.
        val norm=DoubleArray(224)
        var sum=0.0
        for(lag in 1 until norm.size) {
            var diff=0.0
            for(i in 0 until WINDOW-norm.size) {
                val v=input[i]-input[i+lag]
                diff+=v*v
            }
            sum+=diff
            norm[lag]=if(sum>0) diff*lag/sum else 1.0
        }
        val lag=(6..norm.lastIndex-1).firstOrNull { norm[it]<.14 && norm[it]<=norm[it+1] && norm[it]<norm[it-1] }
            ?: return Notes(0f,0f,pitches)
        val shift=.5*(norm[lag-1]-norm[lag+1])/(norm[lag-1]+norm[lag+1]-2*norm[lag])
        val hz=(LAB_RATE/(lag+shift)).toFloat()
        if(pitches.none {abs(it-hz)<max(5f,hz*.025f)}) return Notes(0f,0f,pitches)
        return Notes(hz,(1-norm[lag]).toFloat(),pitches)
    }
}

internal data class Tonality(val root: Int,val minor: Boolean,val score: Double,val margin: Double)
internal fun estimateKey(pitches: List<Int>): Tonality? {
    val histogram=DoubleArray(12)
    for(pitch in pitches) histogram[pitch.mod(12)]++
    if(histogram.count {it>0}<3) return null
    val profiles=listOf(doubleArrayOf(6.35,2.23,3.48,2.33,4.38,4.09,2.52,5.19,2.39,3.66,2.29,2.88),
        doubleArrayOf(6.33,2.68,3.52,5.38,2.60,3.53,2.54,4.75,3.98,2.69,3.34,3.17))
    val mean=histogram.average()
    val scores=mutableListOf<Tonality>()
    for((index,profile) in profiles.withIndex()) for(root in 0..11) {
        val center=profile.average()
        var dot=0.0; var xx=0.0; var yy=0.0
        for(i in 0..11) {
            val x=histogram[(root+i)%12]-mean
            val y=profile[i]-center
            dot+=x*y; xx+=x*x; yy+=y*y
        }
        scores.add(Tonality(root,index==1,dot/sqrt(xx*yy+1e-12),0.0))
    }
    scores.sortByDescending {it.score}
    return scores.first().takeIf {it.score>.48}?.copy(margin=scores.first().score-scores[1].score)
}
