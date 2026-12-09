package dev.kmusic

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ln

internal data class StockClip(val file: File, val creator: String, val page: String)

internal object StockVideo {
    private val lock = Mutex()
    private var retryAt = 0L
    private val themes = listOf(
        Regex("rain|monsoon|baarish|????") to "rain window droplets",
        Regex("night|jazz|raat|???") to "city night lights bokeh",
        Regex("dance|electro|disco|party") to "abstract neon lights",
        Regex("ocean|sea\\b|wave") to "gentle ocean waves",
        Regex("folk|acoustic|classical|morning") to "sunlight forest leaves",
        Regex("love|romantic|pyaar|?????") to "sunset clouds"
    )

    private fun directory(context: Context) = File(context.cacheDir, "stock-video").apply { mkdirs() }

    private fun trim(dir: File, budget: Long) {
        val files = dir.listFiles().orEmpty()
        files.filter { it.extension == "part" || (it.extension == "json" && !File(dir,it.nameWithoutExtension+".mp4").exists()) }.forEach { it.delete() }
        val clips = files.filter { it.extension == "mp4" }.sortedBy { it.lastModified() }
        var size = dir.listFiles().orEmpty().sumOf { it.length() }
        for (clip in clips) {
            if (size <= budget) break
            for (f in listOf(clip, File(dir,clip.nameWithoutExtension+".json"))) {
                val bytes = f.length()
                if (f.delete()) size -= bytes
            }
        }
    }

    suspend fun invalidate(clip: StockClip) = withContext(Dispatchers.IO) {
        lock.withLock {
            clip.file.delete()
            File(clip.file.parentFile,clip.file.nameWithoutExtension+".json").delete()
        }
    }

    suspend fun resize(context: Context, mb: Int) = withContext(Dispatchers.IO) {
        lock.withLock { trim(directory(context), mb * 1024L * 1024) }
    }

    suspend fun resolve(context: Context, song: Song, aspect: Double, apiKey: String, mb: Int): StockClip? =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    fetch(directory(context), song, aspect, apiKey, mb * 1024L * 1024)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { null }
            }
        }

    private suspend fun fetch(dir: File, song: Song, aspect: Double, key: String, budget: Long): StockClip? {
        val metadata = listOf(song.title,song.artist,song.album,song.genre).joinToString(" ").lowercase()
        val query = themes.firstOrNull { it.first.containsMatchIn(metadata) }?.second ?: "slow moving clouds"
        val orientation = when { aspect < .8 -> "portrait"; aspect > 1.25 -> "landscape"; else -> "square" }
        val id = MessageDigest.getInstance("SHA-256").digest("$query/$orientation".toByteArray()).joinToString("") { "%02x".format(it) }
        val file = File(dir,"$id.mp4")
        val index = File(dir,"$id.json")
        trim(dir,budget)
        val saved = runCatching { JSONObject(index.readText()) }.getOrNull()
        if (saved != null && file.length() > 0 && saved.optLong("bytes") == file.length()) {
            file.setLastModified(System.currentTimeMillis())
            return StockClip(file,saved.optString("creator"),saved.optString("page"))
        }
        file.delete()
        index.delete()
        if (key.isBlank() || SystemClock.elapsedRealtime() < retryAt) return null
        val api = connection("https://api.pexels.com/v1/videos/search?query="+Uri.encode(query)+"&orientation=$orientation&per_page=12")
        val videos = try {
            api.instanceFollowRedirects = false
            api.setRequestProperty("Authorization",key)
            if (api.responseCode == 429) {
                retryAt = SystemClock.elapsedRealtime() + (api.getHeaderField("Retry-After")?.toLongOrNull() ?: 3600L).coerceIn(1,86400)*1000
                return null
            }
            if (api.responseCode != 200) return null
            JSONObject(api.inputStream.bufferedReader().use { it.readText() }).getJSONArray("videos")
        } finally { api.disconnect() }
        var score = Double.MAX_VALUE
        var download = ""
        var creator = ""
        var page = ""
        for (i in 0 until videos.length()) {
            val video = videos.getJSONObject(i)
            val duration = video.optInt("duration")
            if (duration !in 3..45) continue
            val files = video.getJSONArray("video_files")
            for (j in 0 until files.length()) {
                val f = files.getJSONObject(j)
                val w = f.optInt("width")
                val h = f.optInt("height")
                if (f.optString("file_type") != "video/mp4" || minOf(w,h)<360 || maxOf(w,h)>1920) continue
                val fps = f.optDouble("fps",30.0)
                if (fps !in 20.0..60.0) continue
                val crop = abs(ln(w.toDouble()/h/aspect))
                val link = f.optString("link")
                if (crop > .85 || !link.startsWith("https://")) continue
                val rank = crop*4 + abs(duration-12)*.035 + abs(maxOf(w,h)-1280)/3000.0
                if (rank < score) {
                    score = rank
                    download = link
                    creator = video.optJSONObject("user")?.optString("name").orEmpty()
                    page = video.optString("url")
                }
            }
        }
        if (download.isEmpty()) return null
        val tmp = File(dir,"$id.part")
        val media = connection(download)
        try {
            if (media.responseCode != 200) return null
            val limit = minOf(24L*1024*1024,budget-4096)
            val expected = media.contentLengthLong
            if (expected > limit) return null
            currentCoroutineContext().ensureActive()
            trim(dir,budget-(expected.takeIf { it > 0 } ?: limit)-4096)
            val deadline = SystemClock.elapsedRealtime() + 30_000
            media.inputStream.use { input -> tmp.outputStream().use { output ->
                val buffer = ByteArray(32768)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    if (SystemClock.elapsedRealtime() >= deadline) throw IOException("Clip download timed out")
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > limit || (expected >= 0 && total > expected)) throw IOException("Clip exceeds cache limit")
                    output.write(buffer,0,count)
                }
                if (total == 0L || (expected >= 0 && total != expected)) return null
            } }
            currentCoroutineContext().ensureActive()
            index.writeText(JSONObject().put("creator",creator).put("page",page).put("bytes",tmp.length()).toString())
            if (!tmp.renameTo(file)) return null
            return StockClip(file,creator,page)
        } finally { media.disconnect(); tmp.delete() }
    }

    private fun connection(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 5000
        readTimeout = 6000
    }
}
