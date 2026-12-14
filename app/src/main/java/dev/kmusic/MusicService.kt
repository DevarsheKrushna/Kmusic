package dev.kmusic

import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MusicService : MediaSessionService(), Player.Listener {
    private val app get() = application as Kmusic
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private var timer: Job? = null
    val deadline = MutableStateFlow(0L)
    private var pendingPlay = true
    private var ticker: Job? = null
    private var restored = false
    internal val tone = ToneProcessor()
    val processingFormat get() = tone.format
    private val lyricsTrack = MutableStateFlow<Song?>(null)
    private val lyricsPlaying = MutableStateFlow(false)
    val onlineLyrics = MutableStateFlow<Pair<String,String>?>(null)
    val lookingUpLyrics = MutableStateFlow<String?>(null)

    private suspend fun observeLyrics() {
        val cache = getSharedPreferences("downloaded_lyrics", MODE_PRIVATE)
        combine(lyricsTrack, lyricsPlaying, app.prefs, app.embedded) { song, playing, prefs, tags ->
            val local = tags?.takeIf { it.first == song?.id }?.second?.lyrics
            val enabled = prefs.on("onlineLyrics",true) && prefs["lyrics:"+song?.id].isNullOrBlank()
            Triple(song, playing && enabled, local)
        }.distinctUntilChanged().collectLatest { (song, search, embedded) ->
            onlineLyrics.value = null
            lookingUpLyrics.value = null
            if (song == null) return@collectLatest
            val key = song.id + "/" + song.modified
            val existing = withContext(Dispatchers.IO) { cache.getString(key,null) }
            if (existing != null) {
                onlineLyrics.value = song.id to existing
                return@collectLatest
            }
            if (!search || (!embedded.isNullOrBlank() && withContext(Dispatchers.Default) {
                    parseLyrics(embedded).firstOrNull()?.ms != null
                })) return@collectLatest
            delay(550)
            lookingUpLyrics.value = song.id
            try {
                val found = withContext(Dispatchers.IO) { OnlineLyrics.find(song) } ?: return@collectLatest
                onlineLyrics.value = song.id to found
                withContext(Dispatchers.IO) { cache.edit().putString(key,found).apply() }
            } catch (e: CancellationException) { throw e }
            catch (_: java.io.IOException) { }
            catch (_: org.json.JSONException) { }
            finally { lookingUpLyrics.value = null }
        }
    }

    private var tagJob: Job? = null
    private fun refreshTags() {
        tagJob?.cancel()
        app.embedded.value=null
        val id=player.currentMediaItem?.mediaId ?: return
        val tracks=player.currentTracks
        tagJob=scope.launch {
            val tags=withContext(Dispatchers.Default) { tags(tracks) }
            if(player.currentMediaItem?.mediaId==id) app.embedded.value=id to tags
        }
    }
    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this,AudioFactory(this,tone))
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_LOCAL).build()
        session = MediaSession.Builder(this, player).setSessionActivity(
            PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        ).build()
        scope.launch {
            app.ready.await()
            launch {
                combine(app.prefs,app.embedded) { p,t ->
                    listOf(p["tone"],p["eq"],p["rg"],t?.second?.gain?.toString())
                }.distinctUntilChanged().collect { (settings,enabled,rg,gain) ->
                    tone.config=settings.tone().native(enabled.toBoolean(),if(rg.toBoolean()) gain?.toFloatOrNull() ?: 0f else 0f)
                }
            }
            launch { observeLyrics() }
            val songs = app.songs.filterNotNull().first()
            val p = app.snapshot()
            val (list,index) = withContext(Dispatchers.Default) {
                val byId = songs.associateBy { it.id }
                val ids = p["queue"].ids()
                val start = p["index"]?.toIntOrNull() ?: 0
                val available = ids.mapIndexedNotNull { i,id -> byId[id]?.let { i to it.item } }
                available.map { it.second } to available.indexOfFirst { it.first >= start }.coerceAtLeast(0)
            }
            if (list.isNotEmpty()) player.setMediaItems(list,index,
                if (list[index].mediaId == p["cursor"]) p["position"]?.toLongOrNull() ?: 0 else 0)
            player.repeatMode = p["repeat"]?.toIntOrNull() ?: Player.REPEAT_MODE_OFF
            player.shuffleModeEnabled = p.on("shuffle")
            player.setPlaybackSpeed(p["speed"]?.toFloatOrNull() ?: 1f)
            lyricsTrack.value = songs.firstOrNull { it.id == player.currentMediaItem?.mediaId }
            lyricsPlaying.value = player.isPlaying
            restored = true
            player.addListener(this@MusicService)
            app.service.value = this@MusicService
            app.songs.filterNotNull().drop(1).collect { library ->
                val available=withContext(Dispatchers.Default) { library.mapTo(hashSetOf()) { it.id } }
                for(i in player.mediaItemCount-1 downTo 0) {
                    if(player.getMediaItemAt(i).mediaId !in available) player.removeMediaItem(i)
                }
            }
        }
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    fun sleep(minutes: Int) {
        timer?.cancel()
        deadline.value = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60000L else 0
        if (minutes > 0) timer = scope.launch {
            delay(minutes * 60000L)
            player.pause()
            deadline.value = 0
        }
    }
    private fun checkpoint() {
        if (!restored) return
        app.save("position" to player.currentPosition.toString(), "index" to player.currentMediaItemIndex.toString(),
            "cursor" to player.currentMediaItem?.mediaId)
    }
    override fun onEvents(p: Player, events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED) && queueDirty) {
            queueDirty = false
            val ids = List(p.mediaItemCount) { p.getMediaItemAt(it).mediaId }
            queueJob?.cancel()
            queueJob = app.scope.launch {
                val json = withContext(Dispatchers.Default) { JSONArray(ids).toString() }
                app.save("queue" to json)
            }
        }
        if (events.containsAny(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_IS_PLAYING_CHANGED,
                Player.EVENT_TIMELINE_CHANGED)) checkpoint()
        if (events.containsAny(Player.EVENT_REPEAT_MODE_CHANGED,Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED))
            app.save("repeat" to p.repeatMode.toString(),"shuffle" to p.shuffleModeEnabled.toString(),
                "speed" to p.playbackParameters.speed.toString())
        if (events.containsAny(Player.EVENT_TRACKS_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) refreshTags()
        if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION,Player.EVENT_IS_PLAYING_CHANGED)) {
            val id = p.currentMediaItem?.mediaId
            lyricsTrack.value = app.songs.value?.firstOrNull { it.id == id }
            lyricsPlaying.value = p.isPlaying
        }
        if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) pendingPlay = true
        if (p.isPlaying && pendingPlay) {
            pendingPlay = false
            val id = p.currentMediaItem?.mediaId ?: return
            val count = app.prefs.value["plays:$id"]?.toIntOrNull() ?: 0
            app.save("plays:$id" to (count + 1).toString(),"played:$id" to System.currentTimeMillis().toString())
        }
    }
    private var queueDirty = false
    private var queueJob: Job? = null
    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) queueDirty = true
    }
    override fun onIsPlayingChanged(isPlaying: Boolean) {
        ticker?.cancel()
        if (isPlaying) ticker = scope.launch { while (isActive) { delay(15000); checkpoint() } }
    }
    override fun onPlayerError(error: PlaybackException) {
        app.error.value = "Can’t play this file. Check storage or try another track. (" + error.errorCodeName + ")"
    }
    override fun onDestroy() {
        checkpoint()
        app.service.value = null
        scope.cancel()
        player.removeListener(this)
        session.release()
        player.release()
        super.onDestroy()
    }
}

fun Player.toggle() {
    if (playWhenReady && playbackState != Player.STATE_ENDED && playbackState != Player.STATE_IDLE) pause()
    else {
        if (playbackState == Player.STATE_ENDED) seekToDefaultPosition(0)
        if (playbackState == Player.STATE_IDLE) prepare()
        play()
    }
}
