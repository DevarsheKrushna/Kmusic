package dev.kmusic

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class PitchTest {
    private val engine=Spectrum()
    private fun tones(vararg notes: Int)=DoubleArray(WINDOW) {i->
        notes.sumOf {sin(2*PI*440*2.0.pow((it-69)/12.0)*i/LAB_RATE)}*.15
    }

    @Test fun singlePitch() {
        val correct=(36..93).count {n->
            val result=engine.notes(tones(n))
            result.melody>0 && midi(result.melody)==n
        }
        println("Mono $correct/58")
        assertTrue(correct>=55)
        assertEquals(0f,engine.notes(DoubleArray(WINDOW)).melody)
        assertTrue(engine.notes(DoubleArray(WINDOW)).peaks.isEmpty())
    }
    @Test fun chordCandidates() {
        val chords=listOf(listOf(60,64,67),listOf(57,60,64),listOf(62,66,69),listOf(65,69,72))
        val actual=chords.map { chord->engine.notes(tones(*chord.toIntArray())).peaks.map {midi(it)}.sorted() }
        println("Chords $actual")
        assertEquals(chords,actual)
        assertEquals(0,estimateKey(listOf(60,60,60,64,67,67,62,65,69,71))?.root)
        assertNull(estimateKey(listOf(69,69,81)))
    }
    @Test fun practiceTimelineAndReconstruction() {
        val bytes=java.io.ByteArrayOutputStream()
        val out=bytes.buffered()
        val detector=Analyzer(out)
        val signal=DoubleArray(LAB_RATE*5) {i->
            val tone=if(i<STEP*6) 0.0 else .28*sin(2*PI*440*i/LAB_RATE)
            tone+if(i%6000==0) .54 else 0.0
        }
        val started=System.nanoTime()
        signal.forEach(detector::sample)
        detector.finish()
        out.flush()
        val millis=(System.nanoTime()-started)/1000000
        val decoded=java.nio.ByteBuffer.wrap(bytes.toByteArray()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals(signal.size*4,decoded.remaining())
        var maxError=0.0
        for(x in signal) {
            val mix=(decoded.short+decoded.short)/32768.0
            maxError=max(maxError,abs(x-mix))
        }
        val first=detector.rows.indexOfFirst {it.mix.melody>0}
        println("5s synthetic mix: ${millis}ms, first tone window $first, maximum summed error $maxError")
        assertTrue(maxError<=1.0/32768)
        assertEquals(6,first)
        assertEquals(69,midi(detector.rows[12].harmonic!!.melody))
    }

    @Test fun legacyPresetAndBypass() {
        val old="0.0,0.0,1.0,"+flat.joinToString(",") {"${it.hz},0.0,1.0"}
        assertEquals(Tone(),old.tone())
        val changes=Tone(bands=flat.map {it.copy(kind=2,active=false)},mix=.4f,graphic=true)
        assertEquals(changes,changes.encode().tone())
        assertEquals(45,changes.native(true,0f).size)
        assertEquals(0f,changes.native(false,0f)[0])
    }

    @Test fun harmonicMask() {
        val signal=tones(69)
        val frames=List(9) {Spectrum.Frame().also {engine.analyze(signal,it)}}
        val result=DoubleArray(WINDOW)
        engine.harmonic(frames,result)
        assertTrue(result.max()>.06)
        val isolated=List(9) {Spectrum.Frame()}
        engine.analyze(signal,isolated[4])
        val transient=DoubleArray(WINDOW)
        engine.harmonic(isolated,transient)
        assertEquals(0.0,transient.max(),1e-8)
    }
}
