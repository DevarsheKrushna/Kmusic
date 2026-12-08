package dev.kmusic

import android.Manifest
import android.app.Application
import android.content.*
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray

data class Song(val id: String, val title: String, val artist: String, val album: String,
                val genre: String, val folder: String, val file: String, val added: Long,
                val modified: Long, val duration: Long, val track: Int, val mime: String) {
    val order = title.lowercase()
    val search = "$title $artist $album $folder $genre".lowercase()
    val item by lazy {
        MediaItem.Builder().setMediaId(id).setUri(id).setMediaMetadata(
            MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album)
                .setIsPlayable(true).setIsBrowsable(false).build()
        ).build()
    }
}

val permission get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
    else Manifest.permission.READ_EXTERNAL_STORAGE

fun String?.ids(): List<String> = runCatching {
    val a = JSONArray(this ?: "[]")
    List(a.length()) { a.getString(it) }
}.getOrDefault(emptyList())

typealias Prefs = Map<String, String>
fun Prefs.on(key: String, default: Boolean = false) = get(key)?.toBoolean() ?: default

class Kmusic : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    val prefs = MutableStateFlow<Prefs>(emptyMap())
    val ready = CompletableDeferred<Unit>()
    val songs = MutableStateFlow<List<Song>?>(null)
    val error = MutableStateFlow<String?>(null)
    val embedded = MutableStateFlow<Pair<String,Tags>?>(null)
    val service = MutableStateFlow<MusicService?>(null)
    private var scan: Job? = null
    private var watching = false
    private val pending = mutableSetOf<Long>()
    private var fullScan = true
    private val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    fun allowed() = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun onCreate() {
        super.onCreate()
        scope.launch {
            val saved = withContext(disk) {
                (getSharedPreferences("studio", MODE_PRIVATE).all +
                    getSharedPreferences("transport", MODE_PRIVATE).all).mapValues { it.value.toString() }
            }
            transport = saved.filterKeys {it in transportKeys}
            prefs.value = saved.filterKeys {it !in transportKeys}
            ready.complete(Unit)
            refresh()
        }
    }

    fun save(vararg edits: Pair<String, String?>) {
        val playback=edits.all { it.first in transportKeys }
        val map = (if(playback) transport else prefs.value).toMutableMap()
        for ((k,v) in edits) if (v == null) map.remove(k) else map[k] = v
        if(playback) transport=map else prefs.value=map
        scope.launch(disk) {
            val editor = getSharedPreferences(if(playback) "transport" else "studio", MODE_PRIVATE).edit()
            for ((k,v) in edits) editor.putString(k,v)
            if (!editor.commit()) error.value = "Couldn’t save changes. Check available storage."
        }
    }

    private val transportKeys = setOf("position","index","cursor","queue","repeat","shuffle","speed")
    private var transport = emptyMap<String,String>()
    fun snapshot(): Prefs = prefs.value + transport
    fun refresh(delayMs: Long = 0, changed: Uri? = null) {
        val id=changed?.lastPathSegment?.toLongOrNull()
        if(id==null || pending.size>=256) fullScan=true else pending.add(id)
        scan?.cancel()
        if (!allowed()) { songs.value = null; return }
        scan = scope.launch {
            if (!watching) {
                contentResolver.registerContentObserver(collection, true, object : ContentObserver(
                    android.os.Handler(mainLooper)) {
                    override fun onChange(selfChange: Boolean, uri: Uri?) {
                        refresh(600,uri)
                    }
                })
                watching = true
            }
            delay(delayMs)
            try {
                val old = songs.value.orEmpty()
                val ids=if(fullScan || old.isEmpty()) emptySet() else pending.toSet()
                songs.value = withContext(Dispatchers.IO) { readIndex(old,ids) }
                pending.clear()
                fullScan=false
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                error.value = "Library unavailable. Check Music and audio permission, then refresh."
                if (songs.value == null) songs.value = emptyList()
            }
        }
    }

    private suspend fun readIndex(old: List<Song>,ids: Set<Long>): List<Song> {
        val cache = old.associateBy { it.id }
        val fields = mutableListOf("_id","title","artist","album","relative_path","_display_name",
            "date_added","date_modified","duration","track","mime_type","volume_name")
        if (Build.VERSION.SDK_INT >= 30) fields.add("genre")
        val result = ArrayList<Song>()
        val filter=if(ids.isEmpty()) "" else " AND _id IN ("+ids.joinToString(",")+")"
        if(ids.isNotEmpty()) old.filterTo(result) { it.id.substringAfterLast('/').toLong() !in ids }
        contentResolver.query(collection, fields.toTypedArray(),
            "is_music != 0 AND is_pending = 0"+filter, null, null)!!.use { c ->
            fun tag(i: Int, fallback: String) =
                c.getString(i)?.takeUnless { it.isBlank() || it == "<unknown>" } ?: fallback
            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val vol = c.getString(11)
                val id = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(vol), c.getLong(0)).toString()
                val file = tag(5,"Untitled")
                val song = Song(id,tag(1,file.substringBeforeLast('.')),tag(2,"Unknown artist"),
                    tag(3,"Unknown album"),if (fields.size > 12) tag(12,"Unclassified") else "Unclassified",
                    vol + "/" + tag(4,"").trimEnd('/'),file,c.getLong(6),c.getLong(7),c.getLong(8),
                    c.getInt(9),tag(10,"Audio"))
                result.add(cache[id]?.takeIf { it == song } ?: song)
            }
        }
        return result.sortedBy { it.order }
    }
}
