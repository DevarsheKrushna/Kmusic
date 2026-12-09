package dev.kmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineLyricsTest {
    private val plain = LyricMatch("Song","Artist","Album",180.0,null,"Words")
    private fun select(vararg rows: LyricMatch) =
        OnlineLyrics.select(rows.toList(),"song","artist","album",180000)

    @Test fun prefersTimedMatches() {
        assertEquals("[00:01] Words",select(plain,plain.copy(synced="[00:01] Words")))
    }
    @Test fun malformedTimedLyricsFallBackToPlain() {
        assertEquals("Words",select(plain.copy(synced="invalid timing")))
    }
    @Test fun rejectsOtherRecordings() {
        assertNull(select(plain.copy(duration=193.0),plain.copy(artist="Cover Artist"),plain.copy(title="Song (Live)")))
    }
    @Test fun breaksTiesByAlbumThenDuration() {
        assertEquals("Words",select(plain.copy(album="Other",plain="Other words"),
            plain.copy(duration=182.0,plain="Different edit"),plain))
    }
}
