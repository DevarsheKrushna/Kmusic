package dev.kmusic

import org.junit.Assert.*
import org.junit.Test

class LyricsTest {
    @Test fun repeatedTimestampsAndShift() {
        val lines=parseLyrics("[ar:artist]\n[offset:-100]\n[01:02.345][00:00.05]Echo\n[00:10.2]Next")
        assertEquals(listOf(Line(0,"Echo"),Line(10100,"Next"),Line(62245,"Echo")),lines)
    }
    @Test fun plainUnicode() {
        assertEquals(listOf(Line(null,"संगीत"),Line(null,"गीत")),parseLyrics("संगीत\r\n\nगीत"))
        assertTrue(parseLyrics("[ti:Title]\n").isEmpty())
    }
    @Test fun unsynchronizedLyrics() {
        val bytes=byteArrayOf(3,101,110,103,0)+"गीत".toByteArray()
        assertEquals("गीत",decodeUslt(bytes))
        assertNull(decodeUslt(byteArrayOf(3,1)))
    }
    @Test fun presetRoundTripAndBypass() {
        val tone=Tone(flat.map {it.copy(q=2.8f,db=-3.5f)},-4f,.5f,false)
        assertEquals(tone,tone.encode().tone())
        assertEquals(Tone(),"broken".tone())
        assertEquals(0f,tone.native(false,6f)[0],0f)
        assertEquals(2f,tone.native(true,6f)[1],0f)
    }
}
