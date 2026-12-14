package dev.kmusic

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import kotlinx.coroutines.*

import android.content.*
import android.os.PowerManager
import android.view.LayoutInflater
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

fun pImmersive(p: Prefs,song: Song) = p["fit"]=="Immersive" && p.on("videoEnabled",true) &&
    !p.on("reduce") && ("video:"+song.id in p || p.on("autoVideo"))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun Preview(song: Song,p: Prefs,playing: Boolean,onCredit: (StockClip?)->Unit,onVisible: (Boolean)->Unit = {}) {
    val manual=p["video:"+song.id]
    if(manual==null && !p.on("autoVideo")) return
    if(!p.on("videoEnabled",true) || p.on("reduce")) return
    val context=LocalContext.current
    val power=remember {requireNotNull(context.getSystemService(PowerManager::class.java))}
    var active by remember {mutableStateOf(false)}
    var saver by remember {mutableStateOf(power.isPowerSaveMode)}
    LifecycleResumeEffect(Unit) {
        val receiver=object: BroadcastReceiver() {
            override fun onReceive(c: Context,i: Intent) {saver=power.isPowerSaveMode}
        }
        androidx.core.content.ContextCompat.registerReceiver(context,receiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
        active=true
        saver=power.isPowerSaveMode
        onPauseOrDispose {active=false;context.unregisterReceiver(receiver)}
    }
    if(!active || (saver && p.on("battery",true))) return
    val report by rememberUpdatedState(onVisible)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val aspect = maxWidth.value.toDouble()/maxHeight.value
        key(song.id,manual,aspect,p["pexelsKey"],p["cacheMB"]) {
            var clip by remember { mutableStateOf<StockClip?>(null) }
            LaunchedEffect(Unit) {
                if (manual == null) {
                    delay(400)
                    clip = StockVideo.resolve(context,song,aspect,p["pexelsKey"].orEmpty(),p.cacheMB())
                }
            }
            val uri = manual ?: clip?.let { android.net.Uri.fromFile(it.file).toString() }
            if (uri != null) {
            var failed by remember {mutableStateOf(false)}
            if(failed && clip != null) {
                LaunchedEffect(clip) { clip?.let { StockVideo.invalidate(it) } }
            } else if(failed && !p.on("autoVideo")) {
                Text("Video unavailable · Choose another",Modifier.statusBarsPadding().background(Color.Black.copy(.72f)).padding(10.dp),
                    color=Color.White,fontSize=13.sp)
            } else if (!failed) {
                var rendered by remember { mutableStateOf(false) }
                val video=remember { try {
                    ExoPlayer.Builder(context).build()
                } catch (_: RuntimeException) { null } }
                if (video != null) {
                DisposableEffect(video) {
                    try { with(video) {
                        volume=0f
                        trackSelectionParameters=trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true)
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build()
                        repeatMode=Player.REPEAT_MODE_ONE
                        addListener(object: Player.Listener {
                            override fun onPlayerError(error: PlaybackException) {failed=true}
                            override fun onRenderedFirstFrame() {rendered=true; report(true);onCredit(clip)}
                            override fun onTracksChanged(tracks: Tracks) {
                                if(!tracks.isEmpty && !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) failed=true
                            }
                        })
                        setMediaItem(MediaItem.fromUri(uri))
                        prepare()
                    }
                    } catch (_: RuntimeException) { failed=true }
                    onDispose {report(false);onCredit(null);video.release()}
                }
                SideEffect {video.playWhenReady=playing}
                AndroidView(factory={LayoutInflater.from(it).inflate(R.layout.preview,null) as PlayerView},
                    modifier=Modifier.fillMaxSize().alpha(if(rendered) 1f else 0f),update={
                        it.player=video
                        it.resizeMode=if(p["fit"]=="Fit") AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    })
                }
            }
            }
        }
    }
}
