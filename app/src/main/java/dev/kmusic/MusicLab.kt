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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import kotlinx.coroutines.*

import android.content.Context
import android.net.Uri
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.*
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.*
import androidx.media3.exoplayer.audio.*
import java.nio.ByteBuffer
import kotlin.math.*

private val letters=listOf("C","C♯","D","D♯","E","F","F♯","G","G♯","A","A♯","B")
private val solfege=listOf("Do","Di","Re","Ri","Mi","Fa","Fi","Sol","Si","La","Li","Ti")
private val white=listOf(0,2,4,5,7,9,11)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class StemMixer : BaseAudioProcessor() {
    @Volatile var harmonic=1f
    @Volatile var drums=1f
    private var h=0f
    private var d=0f
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        require(inputAudioFormat.channelCount==2 && inputAudioFormat.encoding==C.ENCODING_PCM_16BIT)
        return inputAudioFormat
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val out=replaceOutputBuffer(inputBuffer.remaining())
        while(inputBuffer.remaining()>=4) {
            h+=(harmonic-h)*.03f
            d+=(drums-d)*.03f
            val sample=(inputBuffer.short*h+inputBuffer.short*d).roundToInt().coerceIn(-32768,32767).toShort()
            out.putShort(sample).putShort(sample)
        }
        out.flip()
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class PracticeFactory(context: Context,val mixer: StemMixer):DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context,enableFloatOutput: Boolean,enableAudioOutputPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(mixer)).build()
}

@Composable
private fun Piano(notes: List<Int>,scale: Set<Int>) {
    val center=(notes.firstOrNull() ?: 60)/12
    val start=(center-1).coerceIn(1,6)*12
    val keys=(start until start+36).filter {it%12 in white}
    val accent=MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(115.dp).semantics {
        contentDescription="Piano from C${start/12-1} to B${start/12+1}"
    }) {
        val w=size.width/keys.size
        fun drawKey(note: Int,left: Float,width: Float,height: Float,black: Boolean) {
            val active=note in notes
            val color=when {active->accent;black->Color(0xff171722);else->Color(0xfff5f3ef)}
            drawRoundRect(color,androidx.compose.ui.geometry.Offset(left,0f),
                androidx.compose.ui.geometry.Size(width-1.5f,height),androidx.compose.ui.geometry.CornerRadius(3f))
            if(note%12 in scale) drawCircle(if(active) Color.White else if(black) Color.LightGray else Color.DarkGray,
                width*.12f,androidx.compose.ui.geometry.Offset(left+width/2,height-10.dp.toPx()))
        }
        keys.forEachIndexed {i,n->drawKey(n,w*i,w,size.height,false)}
        keys.forEachIndexed {i,n->if((n+1)%12 !in white) drawKey(n+1,w*(i+.68f),w*.64f,size.height*.61f,true)}
    }
}

private fun Tonality?.label(): String {
    if(this==null) return "Uncertain"
    val key=letters[root]+if(minor) " minor" else " major"
    val alternative=if(minor) letters[(root+3)%12]+" major" else letters[(root+9)%12]+" minor"
    return "$key · "+(if(margin<.08) "ambiguous, check $alternative" else "fit %.2f".format(score))
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun MusicLab(song: Song,main: Player,app: Kmusic,p: Prefs) {
    val scope=rememberCoroutineScope()
    var results by remember {mutableStateOf(Analysis(emptyList(),null,0f))}
    var task by remember {mutableStateOf<Job?>(null)}
    var error by remember {mutableStateOf<String?>(null)}
    var separate by remember {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    fun analyze(stems: Boolean) {
        task?.cancel()
        error=null
        separate=stems
        busy=true
        task=scope.launch {
            try {
                LabCache.run(app,song,stems) {results=it}
            } catch(e: CancellationException) {throw e}
            catch(e: Exception) {error=e.message?.take(100) ?: "Cannot decode this file"}
            finally {if(isActive) busy=false}
        }
    }
    LaunchedEffect(song.id) {analyze(false)}
    val mixer=remember {StemMixer()}
    var practice by remember {mutableStateOf<ExoPlayer?>(null)}
    var voice by remember {mutableStateOf("Mix")}
    var levels by remember {mutableStateOf(listOf(1f,1f))}
    var muted by remember {mutableStateOf(setOf<Int>())}
    var solo by remember {mutableIntStateOf(-1)}
    fun restore(resume: Boolean) {
        val preview=practice ?: return
        practice=null
        val pos=preview.currentPosition
        val play=preview.playWhenReady
        preview.release()
        if(main.currentMediaItem?.mediaId==song.id) {
            main.seekTo(pos)
            if(resume && play) main.play()
        }
    }
    DisposableEffect(main) {
        val listener=object: Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean,reason: Int) {
                if(playWhenReady) restore(false)
            }
        }
        main.addListener(listener)
        onDispose {main.removeListener(listener);restore(false)}
    }
    LifecycleStartEffect(Unit) { onStopOrDispose {practice?.pause()} }
    val player=practice ?: main
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    DisposableEffect(player) {
        val observer=object: Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {playing=isPlaying}
            override fun onPlayerError(exception: PlaybackException) {
                if(player!=main) {error="Practice audio unavailable";restore(false)}
            }
        }
        player.addListener(observer)
        onDispose {player.removeListener(observer)}
    }
    var time by remember {mutableLongStateOf(player.currentPosition)}
    var a by remember {mutableStateOf<Long?>(null)}
    var b by remember {mutableStateOf<Long?>(null)}
    LaunchedEffect(player,a,b,playing) {
        while(isActive) {
            time=player.currentPosition
            if(playing && time >= (b ?: Long.MAX_VALUE)) a?.let {player.seekTo(it)}
            delay(if(playing) 40 else 180)
        }
    }
    val tuning=p["tuning"]?.toIntOrNull() ?: 440
    val names=if(p.on("solfege")) solfege else letters
    val mono=p.on("single")
    fun label(n: Int)=names[n.mod(12)]+(n/12-1)
    fun notesAt(row: Reading): Notes=when(voice) {
        "Harmonic" -> row.harmonic
        "Percussive" -> row.percussion
        else -> row.mix
    } ?: row.mix
    val index=(time*LAB_RATE/1000/STEP).toInt()
    val rows=results.rows
    val current=rows.getOrNull(index)?.let(::notesAt)
    fun pitches(frame: Notes): List<Int> = if(mono) listOfNotNull(frame.melody.takeIf {it>0}?.let {midi(it,tuning)})
        else frame.peaks.map {midi(it,tuning)}.distinct()
    val detected=current?.let(::pitches).orEmpty()
    val overall by produceState<Tonality?>(null,rows.size,tuning) {
        value=withContext(Dispatchers.Default) {estimateKey(rows.flatMap {row->row.mix.peaks.map {midi(it,tuning)}})}
    }
    val local=remember(index/12,rows.size,tuning) {
        estimateKey(rows.subList((index-140).coerceIn(0,rows.size),index.coerceIn(0,rows.size))
            .flatMap {row-> row.mix.peaks.map {midi(it,tuning)}})
    }
    var tonic by remember {mutableStateOf("Auto")}
    var mode by remember {mutableStateOf("Major")}
    val root=if(tonic=="Auto") overall?.root else letters.indexOf(tonic)
    val minor=if(tonic=="Auto") overall?.minor==true else mode=="Minor"
    val scale=if(root==null) emptySet() else (if(minor) listOf(0,2,3,5,7,8,10) else white).map {(it+root)%12}.toSet()
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f),contentPadding=PaddingValues(bottom=22.dp)) {
            item {
                Column(Modifier.padding(horizontal=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Label(song.title,if(mono) "Single pitch · YIN" else "Chord candidates · estimates")
                    Text(detected.joinToString("  ") {label(it)}.ifEmpty {if(index>=rows.size && busy) "Analyzing…" else "—"},
                        fontSize=31.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
                    Piano(detected,scale)
                    if(mono && current!=null) Text("Pitch confidence ${(current.certainty*100).roundToInt()}%")
                    Text((max(0,index-30)..index).mapNotNull {rows.getOrNull(it)?.let(::notesAt)?.let(::pitches)?.firstOrNull()}
                        .fold(mutableListOf<Int>()) {list,n->if(list.lastOrNull()!=n) list.add(n);list}
                        .takeLast(9).joinToString("   ") {label(it)},maxLines=1,overflow=TextOverflow.Ellipsis)
                    Label("Estimated key",overall.label())
                    Label("Recent passage",local.label())
                    if(busy) {
                        LinearProgressIndicator(progress={results.progress},modifier=Modifier.fillMaxWidth())
                        TextButton({task?.cancel();busy=false;error="Analysis stopped"}) {Text("Cancel · ${(results.progress*100).toInt()}%")}
                    }
                    error?.let {Text(it);TextButton({analyze(separate)}) {Text("Retry")}}
                }
            }
            item {
                Panel("Practice mix") {
                    val wav=results.wav
                    if(wav==null) {
                        Text("Separate sustained sounds and percussion for practice. The preview uses 12 kHz mono audio and takes about 3 MB per minute.",
                            Modifier.padding(horizontal=18.dp))
                        TextButton({analyze(true)},Modifier.padding(start=10.dp),enabled=!busy) {Text("Separate on device")}
                    } else {
                        TextButton({
                            if(practice!=null) restore(true) else {
                                val start=main.currentPosition
                                val play=main.playWhenReady
                                val preview=ExoPlayer.Builder(app,PracticeFactory(app,mixer)).build()
                                preview.setAudioAttributes(AudioAttributes.DEFAULT,true)
                                preview.setHandleAudioBecomingNoisy(true)
                                preview.setMediaItem(MediaItem.fromUri(Uri.fromFile(wav)),start)
                                preview.playbackParameters=main.playbackParameters
                                main.pause()
                                practice=preview
                                preview.prepare()
                                preview.playWhenReady=play
                            }
                        },Modifier.padding(start=10.dp)) {Text(if(practice==null) "Listen to practice mix" else "Return to original")}
                        Choices(listOf("Mix","Harmonic","Percussive"),voice) {voice=it}
                        Text("Keyboard source above · 12 kHz practice monitor",Modifier.padding(horizontal=18.dp),fontSize=12.sp)
                        if(practice!=null) for(i in 0..1) {
                            Dial(if(i==0) "Harmonic" else "Percussive",levels[i],0f..1f,{"${(it*100).roundToInt()}%"}) {level ->
                                levels=levels.toMutableList().also {it[i]=level}
                            }
                            Row(Modifier.padding(horizontal=18.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                FilterChip(i in muted,{muted=if(i in muted) muted-i else muted+i},{Text("Mute")})
                                FilterChip(solo==i,{solo=if(solo==i) -1 else i},{Text("Solo")})
                            }
                        }
                    }
                    TextButton({scope.launch {
                        restore(false)
                        task?.cancelAndJoin()
                        LabCache.clear(app)
                        voice="Mix"
                        results=Analysis(emptyList(),null,0f)
                        error="Practice cache cleared"
                        separate=false
                    }},enabled=!busy,modifier=Modifier.padding(start=10.dp)) {Text("Clear practice cache")}
                }
            }
            item {
                Panel("Keyboard") {
                    SwitchLine("Single pitch","For one clear melody",mono) {app.save("single" to it.toString())}
                    SwitchLine("Fixed Do","Show solfège",p.on("solfege")) {app.save("solfege" to it.toString())}
                    Dial("A4 tuning",tuning.toFloat(),430f..450f,{"${it.roundToInt()} Hz"}) {app.save("tuning" to it.roundToInt().toString())}
                    Choices(listOf("Auto")+letters,tonic) {tonic=it}
                    if(tonic!="Auto") Choices(listOf("Major","Minor"),mode) {mode=it}
                    Text("Dots mark scale tones. Speed changes preserve pitch.",Modifier.padding(18.dp))
                }
            }
        }
        var drag by remember {mutableStateOf<Float?>(null)}
        val duration=song.duration.coerceAtLeast(1).toFloat()
        Slider(drag ?: time.toFloat().coerceIn(0f,duration),{drag=it},Modifier.padding(horizontal=20.dp)
            .semantics {contentDescription="Practice position"},valueRange=0f..duration,onValueChangeFinished={
                drag?.let {if(it.toLong() !in (a ?: 0L)..(b ?: Long.MAX_VALUE)) b=null; player.seekTo(it.toLong())};drag=null
            })
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
            Action(if(playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,"Play or pause") {player.toggle()}
            Text(clock(time))
            TextButton({a=time;b=null}) {Text(a?.let {"A "+clock(it)} ?: "Set A")}
            TextButton({a?.let {start->b=time;player.seekTo(start)}},enabled=a!=null && time>=(a ?: 0)+300) {Text(b?.let {"B "+clock(it)} ?: "Set B")}
            TextButton({a=null;b=null}) {Text("Clear")}
        }
        var speed by remember(player) {mutableStateOf(player.playbackParameters.speed)}
        Choices(listOf("0.5","0.75","1.0","1.25"),speed.toString()) {
            speed=it.toFloat()
            main.setPlaybackSpeed(speed)
            practice?.setPlaybackSpeed(speed)
        }
    }
    SideEffect {
        fun gain(i: Int)=if(i in muted || solo>=0 && solo!=i) 0f else levels[i]
        mixer.harmonic=gain(0)
        mixer.drums=gain(1)
    }
}
