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
    !p.on("reduce") && "video:"+song.id in p

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun Preview(song: Song,p: Prefs,playing: Boolean,onVisible: (Boolean)->Unit = {}) {
    val uri=p["video:"+song.id] ?: return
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
    key(uri) {
        var failed by remember {mutableStateOf(false)}
        if(failed) {
            Text("Video unavailable · Choose another",Modifier.statusBarsPadding().background(Color.Black.copy(.72f)).padding(10.dp),
                color=Color.White,fontSize=13.sp)
        } else {
            val video=remember {
                ExoPlayer.Builder(context).build().apply {
                    volume=0f
                    trackSelectionParameters=trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO,true)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT,true).build()
                    repeatMode=Player.REPEAT_MODE_ONE
                    addListener(object: Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {failed=true}
                        override fun onRenderedFirstFrame() {report(true)}
                        override fun onTracksChanged(tracks: Tracks) {
                            if(!tracks.isEmpty && !tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) failed=true
                        }
                    })
                    setMediaItem(MediaItem.fromUri(uri))
                    prepare()
                }
            }
            DisposableEffect(video) { onDispose {report(false);video.release()} }
            SideEffect {video.playWhenReady=playing}
            AndroidView(factory={LayoutInflater.from(it).inflate(R.layout.preview,null) as PlayerView},
                modifier=Modifier.fillMaxSize(),update={
                    it.player=video
                    it.resizeMode=if(p["fit"]=="Fit") AspectRatioFrameLayout.RESIZE_MODE_FIT else AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                })
        }
    }
}
