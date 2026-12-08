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

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import org.json.JSONArray

suspend fun Kmusic.readText(uri: Uri): String = withContext(Dispatchers.IO) {
    contentResolver.openInputStream(uri)!!.bufferedReader().use {
        val buf=CharArray(1024*1024+1)
        var n=0
        while(n<buf.size) {
            val size=it.read(buf,n,buf.size-n)
            if(size<0) break
            n+=size
        }
        require(n<buf.size) { "File too large. Use a text file under 1 million characters." }
        String(buf,0,n).removePrefix("\uFEFF")
    }
}
fun Kmusic.attempt(action: suspend ()->Unit) {
    scope.launch {
        try { action() } catch(e: CancellationException) { throw e }
        catch(e: Exception) { error.value=e.message ?: "Couldn’t access this document." }
    }
}

@Composable
fun NameDialog(title: String,initial: String,invalid: (String)->Boolean,close: ()->Unit,submit: (String)->Unit) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(onDismissRequest=close,title={Text(title)},text={
        OutlinedTextField(value,{value=it.take(80)},singleLine=true,label={Text("Name")},
            isError=value.isNotBlank() && invalid(value.trim()))
    },confirmButton={TextButton(onClick={submit(value.trim());close()},
        enabled=value.isNotBlank() && !invalid(value.trim())) { Text("Save") }},
        dismissButton={TextButton(onClick=close) {Text("Cancel")}})
}

@Composable
fun PlaylistTools(app: Kmusic,p: Prefs,name: String?,list: List<Song>,open: (String)->Unit,back: ()->Unit) {
    var dialog by rememberSaveable {mutableStateOf("")}
    val importer=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) app.attempt {
            val text=app.readText(uri)
            val songs=app.songs.value.orEmpty()
            val (ids,total)=withContext(Dispatchers.Default) {
                val paths=songs.associateBy {it.folder+"/"+it.file}
                val match=songs.groupBy { it.file.lowercase() }
                val lines=text.lines().map {it.trim().replace('\\','/')}.filter {it.isNotEmpty() && !it.startsWith("#")}
                lines.mapNotNull { path -> (paths[path] ?: match[path.substringAfterLast('/').lowercase()]?.singleOrNull())?.id } to lines.size
            }
            require(ids.isNotEmpty()) { "No matching local tracks. Check filenames and folder access." }
            val n=generateSequence(1) {it+1}.map {"Imported $it"}.first { "list:$it" !in app.prefs.value }
            app.save("list:$n" to JSONArray(ids).toString())
            if(ids.size<total) app.error.value="Imported "+ids.size+" of $total tracks. Missing or ambiguous names were skipped."
        }
    }
    val exporter=rememberLauncherForActivityResult(CreateDocument("audio/x-mpegurl")) { uri ->
        if(uri!=null) app.attempt {
            withContext(Dispatchers.IO) {
                app.contentResolver.openOutputStream(uri,"wt")!!.bufferedWriter().use { w ->
                    w.appendLine("#EXTM3U")
                    list.forEach { w.appendLine(it.folder+"/"+it.file) }
                }
            }
        }
    }
    if(name==null) {
        Link(Icons.Rounded.Add,"Create playlist") {dialog="New playlist"}
        Link(Icons.Rounded.FileOpen,"Import M3U or M3U8") { importer.launch(arrayOf("*/*")) }
    } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
        TextButton(onClick={dialog="Rename playlist"}) {Text("Rename")}
        TextButton(onClick={exporter.launch("$name.m3u8")},enabled=list.isNotEmpty()) {Text("Export")}
        TextButton(onClick={dialog="Delete"}) {Text("Delete")}
    }
    if(dialog=="Delete") AlertDialog(onDismissRequest={dialog=""},title={Text("Delete $name?")},
        text={Text("Your audio files will stay on the phone.")},confirmButton={
            TextButton(onClick={app.save("list:$name" to null);dialog="";back()}) {Text("Delete")}
        },dismissButton={TextButton(onClick={dialog=""}) {Text("Cancel")}})
    else if(dialog!="") NameDialog(dialog,name.orEmpty(),{"list:$it" in p},{dialog=""}) { n ->
        if(name==null) app.save("list:$n" to "[]")
        else { app.save("list:$n" to p["list:$name"],"list:$name" to null);back() }
        open("Playlist|$n")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongMenu(app: Kmusic,s: Song,player: Player,p: Prefs,close: ()->Unit) {
    var lists by rememberSaveable {mutableStateOf(false)}
    var creating by rememberSaveable {mutableStateOf(false)}
    val key="video:"+s.id
    val picker=rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if(uri!=null) {
            app.attempt {
                withContext(Dispatchers.IO) {
                    app.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                app.setVideo(key,uri.toString())
                app.save("videoEnabled" to "true")
            }
            close()
        }
    }
    ModalBottomSheet(onDismissRequest=close) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            Row(Modifier.padding(horizontal=20.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
                Art(s,Modifier.size(66.dp))
                Label(s.title,s.artist+" · "+clock(s.duration),Modifier.weight(1f).padding(start=14.dp))
            }
            if(lists) {
                Link(Icons.Rounded.Add,"New playlist") {creating=true}
                p.keys.filter {it.startsWith("list:")}.sorted().forEach { k ->
                    Link(Icons.Rounded.PlaylistAdd,k.drop(5)) {
                        app.save(k to JSONArray(p[k].ids()+s.id).toString());close()
                    }
                }
                if(creating) NameDialog("New playlist","",{"list:$it" in p},{creating=false}) {
                    app.save("list:$it" to JSONArray(listOf(s.id)).toString());close()
                }
            } else {
                Link(Icons.Rounded.Favorite,if(p.on("fav:"+s.id)) "Remove favorite" else "Add to favorites") {
                    app.favorite(s,p);close()
                }
                Link(Icons.Rounded.QueuePlayNext,"Play next") {
                    if(player.shuffleModeEnabled) player.shuffleModeEnabled=false
                    player.addMediaItem((player.currentMediaItemIndex+1).coerceIn(0,player.mediaItemCount),s.item);close()
                }
                Link(Icons.Rounded.QueueMusic,"Add to queue") {player.addMediaItem(s.item);close()}
                Link(Icons.Rounded.PlaylistAdd,"Add to playlist") {lists=true}
                Link(Icons.Rounded.Movie,if(key in p) "Replace video" else "Choose looping video") {
                    picker.launch(arrayOf("video/*"))
                }
                if(key in p) Link(Icons.Rounded.DeleteOutline,"Remove video") {app.setVideo(key,null);close()}
                Text(s.mime+" · "+(p["plays:"+s.id] ?: "0")+" plays\n"+s.folder+"/"+s.file,
                    Modifier.padding(20.dp),fontSize=13.sp)
            }
        }
    }
}

fun Kmusic.setVideo(key: String,uri: String?) {
    val old=prefs.value[key]
    save(key to uri)
    if(old!=null && old !in prefs.value.values) scope.launch(Dispatchers.IO) {
        runCatching {contentResolver.releasePersistableUriPermission(Uri.parse(old),Intent.FLAG_GRANT_READ_URI_PERMISSION)}
    }
}
