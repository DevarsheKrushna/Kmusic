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
    if(page=="Equalizer") {EqualizerScreen(app,p);return}
    LazyColumn(contentPadding=PaddingValues(bottom=32.dp)) {
        when(page) {
            "Settings" -> {
                item {Link(Icons.Rounded.Tune,"Equalizer","Eight parametric bands and preamp") {open("Equalizer")}}
                item {Link(Icons.Rounded.Bedtime,"Playback","Speed and sleep timer") {open("Playback")}}
                item {Link(Icons.Rounded.Palette,"Appearance","Theme, accent and motion") {open("Appearance")}}
                item {Link(Icons.Rounded.Movie,"Video","Looping song previews") {open("Video")}}
                item {Link(Icons.Rounded.Folder,"Library settings","Scan and choose folders") {open("Library settings")}}
                item {Text("Kmusic  0.1.0  �  Offline player",Modifier.padding(20.dp),fontSize=13.sp)}
            }
            "Appearance" -> {
                item {Section("Theme");Choices(listOf("System","Light","Dark"),p["theme"] ?: "System") {app.save("theme" to it)}}
                item {Section("Accent");Choices(listOf("Rose","Iris","Lagoon","Amber"),p["accent"] ?: "Rose") {app.save("accent" to it)}}
                item {SwitchLine("Artwork colors","Tint Now Playing",p.on("colors",true)) {app.save("colors" to it.toString())}}
                item {SwitchLine("Reduce motion","Turn off video and player animations",p.on("reduce")) {app.save("reduce" to it.toString())}}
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
                            Text(folders[folder].toString()+" songs"+if(selected) " � Only this folder" else "",fontSize=13.sp)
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

@Composable
fun EqualizerScreen(app: Kmusic,p: Prefs) {
    val tone=remember(p["tone"]) {p["tone"].tone()}
    var index by rememberSaveable {mutableIntStateOf(0)}
    val band=tone.bands[index]
    var naming by rememberSaveable {mutableStateOf(false)}
    fun change(t: Tone) {app.save("tone" to t.encode())}
    fun replace(b: Band) { change(tone.copy(bands=tone.bands.toMutableList().also {it[index]=b})) }
    val presets=factory+p.filterKeys {it.startsWith("preset:")}.mapKeys {it.key.drop(7)}.mapValues {it.value.tone()}
    if(naming) NameDialog("Save preset","",{it in presets},{naming=false}) {app.save("preset:$it" to tone.encode())}
    LazyColumn(contentPadding=PaddingValues(bottom=24.dp)) {
        item {
            SwitchLine("Audio processing",if(p.on("eq")) "Parametric EQ active" else "Bypassed",p.on("eq")) {app.save("eq" to it.toString())}
            Choices(presets.keys.toList(),presets.entries.firstOrNull {it.value==tone}?.key) {change(presets.getValue(it))}
            Row(Modifier.padding(horizontal=10.dp)) {
                TextButton(onClick={naming=true}) {Text("Save preset")}
                TextButton(onClick={app.save("tone" to null,"rg" to null,"eq" to null)}) {Text("Reset all")}
            }
        }
        item {
            Dial("Preamp",tone.pre,-24f..12f,::db) {change(tone.copy(pre=it))}
            Section("Parametric bands")
            Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
                tone.bands.forEachIndexed { i,b ->
                    val color=if(index==i) MaterialTheme.colorScheme.primary else LocalContentColor.current.copy(.55f)
                    Column(Modifier.weight(1f).clickable {index=i}.semantics {
                        contentDescription="Band "+(i+1)+", "+b.hz.toInt()+" Hz, "+db(b.db)
                        selected=index==i
                    },horizontalAlignment=Alignment.CenterHorizontally) {
                        Canvas(Modifier.height(90.dp).fillMaxWidth()) {
                            drawLine(color.copy(.32f),androidx.compose.ui.geometry.Offset(0f,center.y),
                                androidx.compose.ui.geometry.Offset(size.width,center.y))
                            val y=center.y-b.db*size.height/30
                            drawLine(color,center,center.copy(y=y),6.dp.toPx(),StrokeCap.Round)
                            drawCircle(color,5.dp.toPx(),center.copy(y=y))
                        }
                        Text((i+1).toString(),color=color,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
        item {
            key(index) {
                Spacer(Modifier.height(16.dp))
                Dial("Frequency",log10(band.hz),log10(20f)..log10(20000f),{10f.pow(it).roundToInt().toString()+" Hz"}) {
                    replace(band.copy(hz=10f.pow(it).coerceIn(20f,20000f)))}
                Dial("Gain",band.db,-12f..12f,::db) {replace(band.copy(db=it))}
                Dial("Q",band.q,.2f..10f,{"%.2f".format(it)}) {replace(band.copy(q=it))}
            }
            Dial("Stereo balance",tone.balance,-1f..1f,{if(abs(it)<.025f) "Center" else
                (if(it<0) "Left " else "Right ")+(abs(it)*100).roundToInt()+"%"}) {
                change(tone.copy(balance=if(abs(it)<.025f) 0f else it))}
        }
        item {
            SwitchLine("Peak limiter","Linked channels � sample peaks",tone.limit) {change(tone.copy(limit=it))}
            SwitchLine("ReplayGain","Track gain when available",p.on("rg")) {app.save("rg" to it.toString())}
            Text("Lower the preamp before boosting bands. Changes apply when you release a slider. Processing requires decoded PCM16.",
                Modifier.padding(20.dp),fontSize=14.sp)
        }
        items(presets.keys.filter {it !in factory}) {name->
            Link(Icons.Rounded.DeleteOutline,"Delete preset � $name") {app.save("preset:$name" to null)}
        }
    }
}
