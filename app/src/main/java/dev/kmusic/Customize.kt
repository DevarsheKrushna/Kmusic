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

internal val LocalStyle = staticCompositionLocalOf<Prefs> { emptyMap() }
private val destinations = listOf("Library","Playlists","Search")
internal fun Prefs.sections() = (this["sections"]?.split(",") ?: destinations).filter { it in destinations }.distinct()
private val appearanceKeys = listOf("homeTitle","sections","summary","theme","accent","amoled","colors","reduce",
    "density","art","tiles","quick","cinema","shape","size","rotate","wash","times","quality","listQuality","controls","haptic","swipe")

@Composable
internal fun Panel(title: String,content: @Composable ColumnScope.()->Unit) {
    Section(title)
    Column(Modifier.padding(horizontal=14.dp).fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(3.dp),content=content)
}

@Composable
internal fun Customize(app: Kmusic,p: Prefs) {
    @Composable fun toggle(id: String,name: String,detail: String,default: Boolean=false) {
        SwitchLine(name,detail,p.on(id,default)) { app.save(id to it.toString()) }
    }
    @Composable fun choice(id: String,name: String,vararg values: String) {
        Text(name,Modifier.padding(start=18.dp,top=12.dp),fontWeight=FontWeight.SemiBold)
        Choices(values.toList(),p[id] ?: values.first()) { app.save(id to it) }
    }
    var reset by remember {mutableStateOf(false)}
    LazyColumn(contentPadding=PaddingValues(bottom=36.dp)) {
        item { Panel("Home & navigation") {
            var title by remember(p["homeTitle"]) { mutableStateOf(p["homeTitle"].orEmpty()) }
            OutlinedTextField(title,{title=it.take(32)},label={Text("Home title")},placeholder={Text("Kmusic")},
                modifier=Modifier.fillMaxWidth().padding(horizontal=16.dp),singleLine=true,
                trailingIcon={Action(Icons.Rounded.Check,"Apply title") {app.save("homeTitle" to title.trim().ifBlank { null })}})
            toggle("summary","Listening summary","Show library totals and quick play",true)
            val visible=p.sections()
            for(name in visible + (destinations-visible.toSet())) {
                Row(Modifier.padding(horizontal=18.dp),verticalAlignment=Alignment.CenterVertically) {
                    Text(name,Modifier.weight(1f))
                    if (visible.indexOf(name)>0) Action(Icons.Rounded.ArrowUpward,"Move $name up") {
                        val order=visible.toMutableList()
                        java.util.Collections.swap(order,order.indexOf(name),order.indexOf(name)-1)
                        app.save("sections" to order.joinToString(","))
                    }
                    Switch(name in visible,{ show ->
                        app.save("sections" to (if(show) visible+name else visible-name).joinToString(","))
                    },modifier=Modifier.semantics { contentDescription="Show $name" })
                }
            }
        } }
        item { Panel("Color & motion") {
            choice("theme","Theme","System","Dark","Light")
            toggle("amoled","AMOLED black","Pure black canvas in dark mode")
            choice("accent","Accent","Rose","Lagoon","Iris","Amber","Artwork")
            toggle("colors","Artwork backdrop","Use colors from the current sleeve",true)
            toggle("reduce","Reduce motion","Pause animations, rotation and videos")
        } }
        item { Panel("Library") {
            choice("density","Song rows","Comfortable","Compact","Roomy")
            toggle("art","Song artwork","Show covers beside song titles",true)
            toggle("tiles","Library tiles","Use a two-column category grid",true)
            toggle("listQuality","File format","Show the source type on song rows")
            toggle("quick","Quick return","Jump to the top of long lists",true)
        } }
        item { Panel("Now Playing") {
            toggle("cinema","Cinematic layout","Wide artwork with an edge-to-edge fade",true)
            choice("shape","Standard cover","Rounded","Square","Disc")
            choice("size","Standard cover size","Large","Medium","Small")
            toggle("rotate","Spin disc","Rotate standard disc artwork during playback")
            choice("wash","Backdrop intensity","Soft","Deep","Vivid")
            toggle("times","Timestamps","Show elapsed and remaining time",true)
            toggle("quality","Audio quality","Show source details on the player",true)
            choice("controls","Skip controls","Tracks","10 seconds","30 seconds")
            toggle("haptic","Haptic feedback","Vibrate on transport taps")
            choice("swipe","Horizontal artwork swipe","Tracks","Seek 10s","Off")
        } }
        item { TextButton({reset=true},Modifier.padding(16.dp)) { Text("Reset customization") } }
    }
    if(reset) AlertDialog(onDismissRequest={reset=false},title={Text("Restore appearance defaults?")},
        confirmButton={TextButton({app.save(*appearanceKeys.map {it to null}.toTypedArray());reset=false}){Text("Reset")}},
        dismissButton={TextButton({reset=false}){Text("Cancel")}})
}
