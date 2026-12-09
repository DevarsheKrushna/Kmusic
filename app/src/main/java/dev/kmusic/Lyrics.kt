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

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun Lyrics(app: Kmusic,s: Song,player: Player,playing: Boolean,p: Prefs,service: MusicService) {
    val embedded by app.embedded.collectAsStateWithLifecycle()
    val key="lyrics:"+s.id
    val online by service.onlineLyrics.collectAsStateWithLifecycle()
    val searching by service.lookingUpLyrics.collectAsStateWithLifecycle()
    val local = embedded?.takeIf { it.first == s.id }?.second?.lyrics
    val downloaded = online?.takeIf { it.first == s.id }?.second
    val raw = remember(key,p[key],local,downloaded) {
        p[key] ?: when {
            local.isNullOrBlank() -> downloaded.orEmpty()
            downloaded.isNullOrBlank() || parseLyrics(local).firstOrNull()?.ms != null -> local
            parseLyrics(downloaded).firstOrNull()?.ms != null -> downloaded
            else -> local
        }
    }
    var editing by rememberSaveable(key) { mutableStateOf(false) }
    var draft by remember(key) { mutableStateOf("") }
    val picker=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) app.attempt {
            draft=app.readText(uri)
            editing=true
        }
    }
    val lines by produceState(emptyList<Line>(),raw) {value=withContext(Dispatchers.Default) {parseLyrics(raw)}}
    val state=rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        if(editing) {
            OutlinedTextField(draft,{draft=it},Modifier.weight(1f).fillMaxWidth().padding(16.dp),
                label={Text("Plain text or [mm:ss.xx] lines")})
            Row {
                TextButton(onClick={editing=false}) {Text("Cancel")}
                Button(onClick={app.save(key to draft.takeIf {it.isNotBlank()});editing=false}) {Text("Save lyrics")}
            }
        } else {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                TextButton(onClick={picker.launch(arrayOf("*/*"))}) {Text("Import LRC / TXT")}
                TextButton(onClick={draft=raw;editing=true}) {Text("Edit")}
                if(key in p) TextButton(onClick={app.save(key to null)}) {Text("Reset")}
            }
            if(downloaded != null && raw == downloaded && key !in p) Text("Lyrics from LRCLIB",Modifier.padding(horizontal=24.dp),style=MaterialTheme.typography.labelMedium)
            if(lines.isEmpty() && searching==s.id) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if(lines.isEmpty()) CenterMessage("No lyrics yet","Import a local file or type your own lyrics for "+s.title+".")
            else {
                val timed=lines.first().ms!=null
                val time=if(timed) position(player,playing) else 0L
                val active=if(!timed) -1 else lines.binarySearchBy(time) {it.ms ?: 0L}.let {if(it<0) -it-2 else it}
                LaunchedEffect(active) {
                    if(active>=0) {
                        val target=(active-1).coerceAtLeast(0)
                        if(p.on("reduce")) state.scrollToItem(target) else state.animateScrollToItem(target)
                    }
                }
                LazyColumn(state=state,contentPadding=PaddingValues(horizontal=24.dp,vertical=34.dp)) {
                    itemsIndexed(lines) { i,line ->
                        val color by animateColorAsState(when {
                            !timed->LocalContentColor.current
                            i==active->MaterialTheme.colorScheme.primary
                            else->LocalContentColor.current.copy(.59f)
                        },androidx.compose.animation.core.tween(if(p.on("reduce")) 0 else 220),label="Lyric")
                        Text(line.text,Modifier.fillMaxWidth().then(if(line.ms==null) Modifier else
                            Modifier.clickable(onClickLabel="Seek to "+clock(line.ms)) {player.seekTo(line.ms)})
                            .padding(vertical=10.dp),color=color,fontSize=27.sp,lineHeight=35.sp,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
    }
}
