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

import android.os.SystemClock
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.*
import org.json.JSONArray

internal fun Prefs.cacheMB() = this["cacheMB"]?.toIntOrNull()?.coerceIn(50,500) ?: 300

@Composable
fun SwitchLine(name: String,detail: String,checked: Boolean,set: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().clickable {set(!checked)}.padding(horizontal=20.dp,vertical=10.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Label(name,detail,Modifier.weight(1f).padding(end=12.dp))
        Switch(checked,set)
    }
}

@Composable
fun Choices(values: List<String>,current: String?,choose: (String)->Unit) {
    LazyRow(horizontalArrangement=Arrangement.spacedBy(8.dp),contentPadding=PaddingValues(horizontal=18.dp)) {
        items(values) { name-> FilterChip(current==name,{choose(name)},{Text(name)}) }
    }
}

@Composable
fun SettingsPage(page: String,app: Kmusic,service: MusicService,p: Prefs,all: List<Song>,revision: Int,open: (String)->Unit) {
    val player=service.player
    val speed=remember(revision,player) { player.playbackParameters.speed.toString() }
    val folders by produceState<Map<String,Int>>(emptyMap(),all,page) {
        if(page=="Library settings") value=withContext(Dispatchers.Default) {all.groupingBy {it.folder}.eachCount().toSortedMap()}
    }
    val exclude=remember(p["exclude"]) {p["exclude"].ids().toSet()}
    if(page=="Equalizer") {EqualizerScreen(app,p,service);return}
    LazyColumn(contentPadding=PaddingValues(bottom=32.dp)) {
        when(page) {
            "Settings" -> {
                item {Panel("Listening") {
                    Link(Icons.Rounded.Tune,"Audio Studio","EQ, dynamics and space") {open("Equalizer")}
                    Link(Icons.Rounded.Bedtime,"Playback","Speed and sleep timer") {open("Playback")}
                }}
                item {Panel("Your Kmusic") {
                    Link(Icons.Rounded.Palette,"Customization","Home, library, player and gestures") {open("Customization")}
                    Link(Icons.Rounded.Movie,"Video","Looping song previews") {open("Video")}
                    Link(Icons.Rounded.Folder,"Library settings","Scan and choose folders") {open("Library settings")}
                }}
                item {Panel("About") { Label("Kmusic "+BuildConfig.VERSION_NAME,"Build "+BuildConfig.VERSION_CODE+" · "+BuildConfig.BUILD_TYPE+" · "+BuildConfig.APPLICATION_ID,Modifier.padding(20.dp)) }}
            }
            "Video" -> {
                item {SwitchLine("Video previews","Choose a video from a song's menu",p.on("videoEnabled",true)) {
                    app.save("videoEnabled" to it.toString())}}
                item {SwitchLine("Automatic stock videos","Find Pexels clips for songs without a video",p.on("autoVideo")) {
                    app.save("autoVideo" to it.toString())}}
                item {
                    var token by remember { mutableStateOf(p["pexelsKey"].orEmpty()) }
                    OutlinedTextField(token,{token=it},Modifier.fillMaxWidth().padding(horizontal=20.dp),
                        label={Text("Personal Pexels API key")},singleLine=true,
                        visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
                    TextButton({app.save("pexelsKey" to token.trim())},enabled=token.trim()!=p["pexelsKey"].orEmpty()) {Text("Save key")}
                }
                item {Section("Video cache (MB)")
                    Choices(listOf("50","150","300","500"),p.cacheMB().toString()) {
                        app.save("cacheMB" to it)
                        app.scope.launch { StockVideo.resize(app,it.toInt()) }
                    }}
                item {Section("Frame");Choices(listOf("Fill","Fit","Immersive"),p["fit"] ?: "Fill") {app.save("fit" to it)}}
                item {SwitchLine("Respect Battery Saver","Show artwork while saving power",p.on("battery",true)) {
                    app.save("battery" to it.toString())}}
                item {Text("Videos are silent. Fill crops the edges. Fit keeps the whole frame. Immersive fills the player. Reduce motion always hides videos.",
                    Modifier.padding(20.dp))}
            }
            "Playback" -> {
                item { SwitchLine("Automatic lyrics","Look up song titles and artists on LRCLIB during playback",p.on("onlineLyrics",true)) {
                    app.save("onlineLyrics" to it.toString())
                } }
                item {
                    Section("Playback speed")
                    Choices(listOf("0.5","0.75","1.0","1.1","1.25","1.5","1.75","2.0"),speed) {
                        player.setPlaybackSpeed(it.toFloat())
                    }
                }
                item {
                    val deadline by service.deadline.collectAsStateWithLifecycle()
                    var now by remember {mutableLongStateOf(SystemClock.elapsedRealtime())}
                    LaunchedEffect(deadline) {while(deadline>0L) {now=SystemClock.elapsedRealtime();delay(1000)}}
                    Section(if(deadline>0) "Sleep in "+clock(deadline-now) else "Sleep timer")
                    Choices(listOf("Off","10 min","20 min","30 min","45 min","60 min","90 min"),if(deadline==0L) "Off" else null) {
                        service.sleep(it.substringBefore(' ').toIntOrNull() ?: 0)
                    }
                }
                item {Link(Icons.Rounded.QueueMusic,"Shuffle and repeat") {open("Queue")}}
                item {Link(Icons.Rounded.Tune,"Equalizer") {open("Equalizer")}}
            }
            "Library settings" -> {
                item {Link(Icons.Rounded.Refresh,"Refresh library",all.size.toString()+" indexed songs") {app.refresh()}}
                item {Section("Music folders")
                    Text("Use the switches to exclude folders, or tap a folder name to show only that folder.",Modifier.padding(horizontal=20.dp))
                    TextButton(onClick={app.save("only" to null,"exclude" to null)},modifier=Modifier.padding(start=8.dp)) {Text("Show all folders")}}
                items(folders.keys.toList()) { folder->
                    val selected=p["only"]==folder
                    Row(Modifier.fillMaxWidth().padding(horizontal=20.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable {
                            app.save("only" to if(selected) null else folder,"exclude" to JSONArray((exclude-folder).toList()).toString())
                        }) {
                            Text(folder,fontWeight=FontWeight.Medium)
                            Text(folders[folder].toString()+" songs"+if(selected) " · Only this folder" else "",fontSize=13.sp)
                        }
                        Switch(folder !in exclude && (p["only"]==null || selected),{checked->
                            val next=if(checked) exclude-folder else exclude+folder
                            app.save("only" to null,"exclude" to JSONArray(next.toList()).toString())
                        })
                    }
                }
            }
        }
    }
}

@Composable
fun Dial(label: String,value: Float,range: ClosedFloatingPointRange<Float>,display: (Float)->String,
         update: (Float)->Unit) {
    var drag by remember {mutableStateOf<Float?>(null)}
    val x=drag ?: value.coerceIn(range)
    Column(Modifier.padding(horizontal=20.dp,vertical=4.dp)) {
        Row {
            Text(label,Modifier.weight(1f),fontWeight=FontWeight.Medium)
            Text(display(x),color=MaterialTheme.colorScheme.primary)
        }
        Slider(x,{drag=it},Modifier.semantics {contentDescription=label;stateDescription=display(x)},
            valueRange=range,onValueChangeFinished={drag?.let(update);drag=null})
    }
}

private fun db(x: Float)="%.1f dB".format(x)
private fun preset(gains: List<Int>,pre: Float)=Tone(flat.mapIndexed { i,b->b.copy(db=gains[i].toFloat()) },pre)
private val factory=mapOf("Flat" to Tone(),"Warm" to preset(listOf(3,2,1,0,-1,0,0,-1),-5f),
    "Vocals" to preset(listOf(-2,-1,-1,0,2,3,1,0),-5f),"Air" to preset(listOf(0,0,0,-1,0,1,2,3),-5f))

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun EqualizerScreen(app: Kmusic,p: Prefs,service: MusicService) {
    val tone=remember(p["tone"]) {p["tone"].tone()}
    var index by rememberSaveable {mutableIntStateOf(0)}
    var tab by rememberSaveable {mutableStateOf("EQ")}
    val band=tone.bands[index]
    var naming by rememberSaveable {mutableStateOf(false)}
    fun change(t: Tone) {app.save("tone" to t.encode())}
    fun replace(b: Band) {change(tone.copy(bands=tone.bands.toMutableList().also {it[index]=b}))}
    val presets=factory+p.filterKeys {it.startsWith("preset:")}.mapKeys {it.key.drop(7)}.mapValues {it.value.tone()}
    if(naming) NameDialog("Save preset","",{it in presets},{naming=false}) {app.save("preset:$it" to tone.encode())}
    val enabled=p.on("eq")
    val second=p.on("compareB")
    val rate=service.tone.rate
    val response=remember(tone,rate) {service.tone.response(tone.native(true,0f),rate)}
    LazyColumn(contentPadding=PaddingValues(bottom=24.dp)) {
        item {
            SwitchLine("Audio processing",if(enabled) "Active on PCM16" else "Bypassed · edit a preset",enabled) {app.save("eq" to it.toString())}
            Row(Modifier.fillMaxWidth().padding(horizontal=18.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                listOf("A","B").forEach {name->
                    FilterChip((name=="B")==second,{
                        if((name=="B")!=second) app.save("compareB" to (!second).toString(),
                            "otherTone" to tone.encode(),"tone" to (p["otherTone"] ?: Tone().encode()))
                    },{Text(name)})
                }
                TextButton({app.save("otherTone" to tone.encode())}) {Text("Copy to "+if(second) "A" else "B")}
                TextButton({change(Tone())}) {Text("Reset")}
            }
            ResponseChart(response,rate)
            if(enabled) LevelMeter(service)
            Choices(listOf("EQ","Dynamics","Space","Presets"),tab) {tab=it}
        }
        when(tab) {
            "EQ" -> item {
                Panel("Equalizer") {
                    Choices(listOf("Graphic","Parametric"),if(tone.graphic) "Graphic" else "Parametric") {
                        change(tone.copy(graphic=it=="Graphic"))
                    }
                    Dial("Preamp",tone.pre,-24f..12f,::db) {change(tone.copy(pre=it))}
                    LazyRow(contentPadding=PaddingValues(horizontal=14.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        itemsIndexed(tone.bands) {i,b ->
                            val hz=(if(tone.graphic) flat[i].hz else b.hz).roundToInt()
                            FilterChip(index==i,{index=i},{Text(if(b.active) "$hz Hz" else "$hz off")})
                        }
                    }
                    key(index) {
                        SwitchLine("Band ${index+1}","Enable this filter",band.active) {replace(band.copy(active=it))}
                        if(!tone.graphic) {
                            val types=listOf("Peak","Low shelf","High shelf")
                            Choices(types,types[band.kind]) {replace(band.copy(kind=types.indexOf(it)))}
                            Dial("Frequency",log10(band.hz),log10(20f)..log10(20000f),{10f.pow(it).roundToInt().toString()+" Hz"}) {
                                replace(band.copy(hz=10f.pow(it).coerceIn(20f,20000f)))}
                            Dial("Q",band.q,.2f..10f,{"%.2f".format(it)}) {replace(band.copy(q=it))}
                        }
                        Dial("Gain",band.db,-12f..12f,::db) {replace(band.copy(db=it))}
                    }
                }
                Panel("Tone") {
                    Dial("Bass · 120 Hz",tone.bass,-9f..9f,::db) {change(tone.copy(bass=it))}
                    Dial("Presence · 4.2 kHz",tone.presence,-9f..9f,::db) {change(tone.copy(presence=it))}
                }
            }
            "Dynamics" -> item {
                Panel("Output") {
                    SwitchLine("Peak limiter","Linked sample peaks",tone.limit) {change(tone.copy(limit=it))}
                    SwitchLine("ReplayGain","Use embedded track gain",p.on("rg")) {app.save("rg" to it.toString())}
                    Dial("Balance",tone.balance,-1f..1f,{if(abs(it)<.025f) "Center" else
                        (if(it<0) "Left " else "Right ")+(abs(it)*100).roundToInt()+"%"}) {
                        change(tone.copy(balance=if(abs(it)<.025f) 0f else it))}
                }
                Panel("Compressor") {
                    Text("5 ms attack · 80 ms release · 1× bypasses compression",Modifier.padding(horizontal=18.dp))
                    Dial("Threshold",tone.threshold,-48f..0f,{"%.1f dBFS".format(it)}) {change(tone.copy(threshold=it))}
                    Dial("Ratio",tone.ratio,1f..10f,{"%.1f×".format(it)}) {change(tone.copy(ratio=it))}
                }
            }
            "Space" -> item {
                Panel("Soundstage") {
                    Dial("Stereo width",tone.width,0f..1.8f,::percent) {change(tone.copy(width=it))}
                }
                Panel("Room reverb") {
                    Text("Mono and stereo · set mix to zero for dry playback",Modifier.padding(horizontal=18.dp))
                    RoomDial("Wet mix",tone.mix,0f.. .65f,::percent) {change(tone.copy(mix=it))}
                    RoomDial("Feedback",tone.decay,0f.. .88f,::percent) {change(tone.copy(decay=it))}
                    RoomDial("Damping",tone.damping,0f.. .95f,::percent) {change(tone.copy(damping=it))}
                    RoomDial("Pre-delay",tone.delay,0f..150f,{"${it.roundToInt()} ms"}) {change(tone.copy(delay=it))}
                }
            }
            "Presets" -> {
                item {TextButton({naming=true},Modifier.padding(start=16.dp)) {Text("Save current preset")}}
                items(presets.keys.toList()) {name->
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Link(if(presets[name]==tone) Icons.Rounded.Check else Icons.Rounded.Tune,name) {change(presets.getValue(name))}
                        }
                        if(name !in factory) Action(Icons.Rounded.DeleteOutline,"Delete $name") {app.save("preset:$name" to null)}
                    }
                }
            }
        }
    }
}
