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

import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween

fun clock(ms: Long): String {
    val sec = ms.coerceAtLeast(0) / 1000
    return (sec / 60).toString() + ":" + (sec % 60).toString().padStart(2,'0')
}

@Composable
fun Transport(player: Player, playing: Boolean, compact: Boolean = false) {
    if (!compact) Action(Icons.Rounded.SkipPrevious,"Previous",size=42) { player.seekToPrevious() }
    Action(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
        if (playing) "Pause" else "Play",size=if (compact) 31 else 60) { player.toggle() }
    Action(Icons.Rounded.SkipNext,"Next",size=if (compact) 29 else 42) { player.seekToNextMediaItem() }
}

@Composable
fun Mini(song: Song, player: Player, playing: Boolean, expand: () -> Unit) {
    Surface(Modifier.padding(horizontal=12.dp,vertical=5.dp).fillMaxWidth().clickable(onClickLabel="Now playing",onClick=expand),
        shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surfaceContainerHigh,shadowElevation=6.dp) {
        Row(Modifier.padding(9.dp),verticalAlignment=Alignment.CenterVertically) {
            Art(song,Modifier.size(46.dp))
            Label(song.title,song.artist,Modifier.weight(1f).padding(horizontal=12.dp))
            Transport(player,playing,true)
        }
    }
}

@Composable
fun position(player: Player, playing: Boolean): Long {
    var time by remember(player) { mutableLongStateOf(player.currentPosition) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { time = player.currentPosition }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    var visible by remember {mutableStateOf(false)}
    LifecycleStartEffect(Unit) {
        visible=true
        onStopOrDispose {visible=false}
    }
    LaunchedEffect(player,playing,visible) {
        while (playing && visible) { time=player.currentPosition; delay(200) }
    }
    return time
}

@Composable
private fun Scrubber(player: Player, playing: Boolean, song: Song) {
    val t = position(player,playing)
    var drag by remember(song.id) { mutableStateOf<Float?>(null) }
    val end = player.duration.takeIf { it > 0 } ?: song.duration.coerceAtLeast(1)
    val value = drag ?: t.coerceIn(0,end).toFloat()
    Slider(value,{ drag=it },Modifier.semantics { contentDescription="Seek in song" },
        valueRange=0f..end.toFloat(),onValueChangeFinished={ drag?.let { player.seekTo(it.toLong()) }; drag=null },
        colors=SliderDefaults.colors(thumbColor=Color.White, activeTrackColor=Color.White,
            inactiveTrackColor=Color.White.copy(.24f)))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
        Text(clock(value.toLong()),fontSize=13.sp)
        Text("−"+clock(end-value.toLong()),fontSize=13.sp)
    }
}

@Composable
fun NowPlaying(song: Song, player: Player, playing: Boolean, prefs: Prefs, close: () -> Unit,
               more: () -> Unit, favorite: () -> Unit, open: (String) -> Unit) {
    val motion = !prefs.on("reduce")
    val entry = remember { androidx.compose.animation.core.Animatable(if(motion) 0f else 1f) }
    LaunchedEffect(motion) { entry.animateTo(1f,tween(if(motion) 270 else 0)) }
    val bitmap = cover(song,960)
    val cover = if (prefs.on("colors",true)) bitmap else null
    val accent = MaterialTheme.colorScheme.primary
    val tone by produceState(accent,cover,accent) {
        value=withContext(Dispatchers.Default) { cover?.let { bmp ->
            runCatching {
                val small = android.graphics.Bitmap.createScaledBitmap(bmp,1,1,true)
                Color(small.getPixel(0,0))
            }.getOrNull()
        } ?: accent }
    }
    val color by animateColorAsState(tone,tween(if(motion) 550 else 0),label="Sleeve color")
    val scale by animateFloatAsState(if (playing || !motion) 1f else .88f,
        tween(if(motion) 300 else 0),label="Sleeve size")
    val liked = prefs.on("fav:"+song.id)
    val immersive = pImmersive(prefs,song)
    var showing by remember(song.id,prefs["video:"+song.id],immersive) {mutableStateOf(false)}
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
            translationY = (1f-entry.value)*size.height*.14f
            alpha = .45f+entry.value*.55f
        }.background(Brush.verticalGradient(listOf(
            lerp(Color(0xff13121a),color,.63f),lerp(Color(0xff100f17),color,.15f))))) {
            if(immersive) {
                Preview(song,prefs,playing) { showing=it }
                if(showing) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(.45f),.25f to Color.Transparent,.48f to Color.Black.copy(.12f),
                    .7f to Color.Black.copy(.72f),1f to Color.Black.copy(.93f))))
            }
            val side = minOf(maxWidth-54.dp,maxHeight*.47f,480.dp).coerceAtLeast(144.dp)
            Column(Modifier.fillMaxWidth().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal=24.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth().pointerInput(Unit) {
                    var dy = 0f
                    detectVerticalDragGestures(onDragStart={dy=0f},onDragEnd={if(dy>64.dp.toPx()) close()}) { _,d -> dy+=d }
                },verticalAlignment=Alignment.CenterVertically) {
                    Action(Icons.Rounded.KeyboardArrowDown,"Collapse player",size=32,run=close)
                    Text("NOW PLAYING",Modifier.weight(1f),textAlign=androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize=11.sp,letterSpacing=2.sp,fontWeight=FontWeight.Bold)
                    Action(Icons.Rounded.MoreHoriz,"Song options",run=more)
                }
                Spacer(Modifier.height(18.dp))
                if(immersive && showing) Spacer(Modifier.size(side))
                else Box(Modifier.size(side).scale(scale).shadow(22.dp,RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp))) {
                    Art(song,Modifier.fillMaxSize(),960,20,bitmap)
                    if(!immersive) Preview(song,prefs,playing)
                }
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Label(song.title,song.artist,Modifier.weight(1f),true)
                    Action(if(liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        if(liked) "Remove favorite" else "Favorite",if(liked) Color(0xffff97b2) else Color.White,run=favorite)
                }
                Scrubber(player,playing,song)
                Row(Modifier.fillMaxWidth().padding(vertical=10.dp),horizontalArrangement=Arrangement.SpaceEvenly,
                    verticalAlignment=Alignment.CenterVertically) { Transport(player,playing) }
                Row(Modifier.fillMaxWidth().padding(bottom=16.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                    Action(Icons.Rounded.Lyrics,"Lyrics") { open("Lyrics") }
                    Action(Icons.Rounded.Tune,"Parametric EQ") { open("Equalizer") }
                    Action(Icons.Rounded.QueueMusic,"Queue") { open("Queue") }
                    Action(Icons.Rounded.Bedtime,"Sleep timer and speed") { open("Playback") }
                }
            }
        }
    }
}
