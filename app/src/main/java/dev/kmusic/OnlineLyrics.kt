package dev.kmusic

import android.net.Uri
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

internal data class LyricMatch(val title: String,val artist: String,val album: String,val duration: Double,
                              val synced: String?,val plain: String?)

internal object OnlineLyrics {
    private val spaces = Regex("\\s+")
    private fun normalized(value: String) = value.trim().lowercase().replace(spaces, " ")

    suspend fun find(song: Song): String? {
        if (song.artist == "Unknown artist") return null
        val uri = Uri.parse("https://lrclib.net/api/search").buildUpon()
            .appendQueryParameter("track_name",song.title)
            .appendQueryParameter("artist_name",song.artist).build()
        val request = URL(uri.toString()).openConnection() as HttpURLConnection
        try {
            request.connectTimeout = 5000
            request.readTimeout = 8000
            request.setRequestProperty("User-Agent","Kmusic/0.1 (Android)")
            if (request.responseCode != 200) return null
            val body = StringBuilder()
            request.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val buffer = CharArray(8192)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = reader.read(buffer)
                    if (n < 0) break
                    if (body.length+n > 2_000_000) return null
                    body.append(buffer,0,n)
                }
            }
            val results = JSONArray(body.toString())
            val records = (0 until results.length()).map { index ->
                val row = results.getJSONObject(index)
                fun field(name: String) = if (row.isNull(name)) null else row.optString(name)
                LyricMatch(row.optString("trackName"),row.optString("artistName"),row.optString("albumName"),
                    row.optDouble("duration"),field("syncedLyrics"),field("plainLyrics"))
            }
            return select(records,song.title,song.artist,song.album,song.duration)
        } finally { request.disconnect() }
    }

    internal fun select(records: List<LyricMatch>, title: String, artist: String, album: String, duration: Long): String? {
            val matches = records
                .filter { normalized(it.title) == normalized(title) &&
                    normalized(it.artist) == normalized(artist) &&
                    abs(it.duration - duration/1000.0) <= 3 }
                .sortedWith(compareByDescending<LyricMatch> {
                    normalized(it.album) == normalized(album)
                }.thenBy { abs(it.duration - duration/1000.0) })
            fun valid(text: String?) = text?.trim()?.takeIf { it.length in 1..200_000 }
            return matches.firstNotNullOfOrNull { match ->
                valid(match.synced)?.takeIf { parseLyrics(it).firstOrNull()?.ms != null }
            } ?: matches.firstNotNullOfOrNull { valid(it.plain) }
    }
}
