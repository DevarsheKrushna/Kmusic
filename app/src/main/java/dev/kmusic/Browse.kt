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

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridIndexed
import org.json.JSONArray

fun Kmusic.favorite(song: Song,p: Prefs) {
    val k="fav:"+song.id
    save(k to if(p.on(k)) null else "true")
}

@Composable
fun Link(icon: ImageVector, name: String, detail: String="", click: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick=click).padding(horizontal=20.dp,vertical=13.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Icon(icon,null,tint=MaterialTheme.colorScheme.primary,modifier=Modifier.size(26.dp))
        Label(name,detail,Modifier.weight(1f).padding(horizontal=16.dp))
        Icon(Icons.Rounded.ChevronRight,null,tint=LocalContentColor.current.copy(.4f))
    }
}

@Composable
fun Section(title: String) {
    Text(title,Modifier.padding(start=20.dp,top=20.dp,bottom=12.dp,end=12.dp),
        fontSize=22.sp,letterSpacing=(-.5).sp,fontWeight=FontWeight.Bold)
}

@Composable
fun Track(song: Song, detail: String = song.artist, highlighted: Boolean=false, play: () -> Unit,
          controls: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel="Play "+song.title,onClick=play)
        .padding(start=18.dp,end=6.dp,top=7.dp,bottom=7.dp),verticalAlignment=Alignment.CenterVertically) {
        Art(song,Modifier.size(52.dp))
        CompositionLocalProvider(LocalContentColor provides if(highlighted) MaterialTheme.colorScheme.primary
            else LocalContentColor.current) { Label(song.title,detail,Modifier.weight(1f).padding(horizontal=12.dp)) }
        controls()
    }
}

private fun Song.group(kind: String) = when(kind) {
    "Albums" -> album
    "Genres" -> genre
    "Artists" -> artist
    else -> folder
}
val categories = listOf("Songs" to Icons.Rounded.MusicNote,"Albums" to Icons.Rounded.Album,
    "Artists" to Icons.Rounded.Person,"Genres" to Icons.Rounded.Piano,"Folders" to Icons.Rounded.Folder,
    "Favorites" to Icons.Rounded.Favorite,"Recently played" to Icons.Rounded.History,
    "Most played" to Icons.Rounded.BarChart)

@Composable
fun Browse(page: String,app: Kmusic,library: List<Song>,p: Prefs,query: String,change: (String)->Unit,
           open: (String)->Unit,back: ()->Unit,start: (List<Song>,Int)->Unit,menu: (Song)->Unit) {
    val kind=page.substringBefore('|')
    val name=page.substringAfter('|')
    val playlists = p.keys.filter { it.startsWith("list:") }.map { it.drop(5) }.sorted()
    val grid = page in listOf("Albums","Artists","Genres","Folders")
    val listKey = "list:$name"
    val ids = remember(p[listKey]) { p[listKey].ids() }
    val tracks by produceState<List<Song>?>(null,page,library,p,query) {
        value=withContext(Dispatchers.Default) {
            when {
                kind=="Playlist" -> {
                    val map=library.associateBy { it.id }
                    ids.mapNotNull { map[it] }
                }
                kind!=page -> library.filter { it.group(kind)==name }.let {
                    if(kind=="Albums") it.sortedBy { s->s.track } else it
                }
                page=="Favorites" -> library.filter { p.on("fav:"+it.id) }
                page=="Recently played" || page=="Most played" -> {
                    val prefix=if(page=="Most played") "plays:" else "played:"
                    library.filter { prefix+it.id in p }.sortedByDescending { p[prefix+it.id]?.toLongOrNull() ?: 0 }
                }
                page=="Search" -> {
                    val terms=query.lowercase().split(' ').filter { it.isNotBlank() }
                    if(terms.isEmpty()) emptyList() else library.filter { s->terms.all { it in s.search } }
                }
                page=="Home" -> library.sortedByDescending { it.added }.take(12)
                else -> library
            }
        }
    }
    val groups by produceState<Map<String,List<Song>>>(emptyMap(),page,library) {
        value=if(grid) withContext(Dispatchers.Default) {
            library.groupBy { it.group(page) }.toSortedMap(compareBy<String> { it.lowercase() }.thenBy { it })
        } else emptyMap()
    }
    val list=tracks.orEmpty()
    val gridState=rememberLazyGridState()
    LaunchedEffect(query) { if(page=="Search") gridState.scrollToItem(0) }
    LazyVerticalGrid(if(grid) GridCells.Adaptive(155.dp) else GridCells.Fixed(1),state=gridState,
        contentPadding=PaddingValues(bottom=24.dp)) {
        if(page=="Library") {
            gridItems(categories) { (key,icon) -> Link(icon,key) { open(key) } }
            item { Link(Icons.Rounded.QueueMusic,"Queue") { open("Queue") } }
            item { Link(Icons.Rounded.FolderOpen,"Manage folders",library.size.toString()+" songs") {open("Library settings")} }
        } else if(page=="Playlists") {
            item { PlaylistTools(app,p,null,emptyList(),open,back) }
            item { Link(Icons.Rounded.Favorite,"Favorites") {open("Favorites")} }
            item { Link(Icons.Rounded.History,"Recently played") {open("Recently played")} }
            gridItems(playlists) { n -> Link(Icons.Rounded.PlaylistPlay,n,p["list:$n"].ids().size.toString()+" songs") { open("Playlist|$n") } }
        } else {
            if(page=="Home") {
                item { HomeShelf(library,p,open,start) }
                if(list.isNotEmpty()) item { Section("Recently added") }
            }
            if(page=="Search") item {
                OutlinedTextField(query,change,Modifier.fillMaxWidth().padding(16.dp),singleLine=true,
                    leadingIcon={Icon(Icons.Rounded.Search,null)},placeholder={Text("Songs, albums, artists.")},
                    shape=RoundedCornerShape(18.dp),trailingIcon={if(query.isNotEmpty()) Action(Icons.Rounded.Clear,"Clear") {change("")}})
            }
            if(kind=="Playlist") item { PlaylistTools(app,p,name,list,open,back) }
            if(tracks==null) item(span={GridItemSpan(maxLineSpan)}) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            else if(list.isEmpty()) item(span={GridItemSpan(maxLineSpan)}) {
                val msg=when(page) {
                    "Search" -> if(query.isBlank()) "Search your music" else "No matches"
                    "Favorites" -> "No favorites yet"
                    "Recently played","Most played" -> "No plays yet"
                    else -> if(kind=="Playlist") "This playlist is empty" else "No music found"
                }
                CenterMessage(msg,when {
                    kind=="Playlist" -> "Use the menu beside a song to add it here."
                    page=="Search" -> "Search by title, artist, genre or folder."
                    page=="Favorites" -> "Tap the heart in Now Playing to save a song."
                    library.isEmpty() -> "Add songs to Music or check the folders you've selected."
                    else -> "Listen to a song to see it here."
                }) {
                    if(library.isEmpty()) TextButton(onClick={open("Library settings")}) {Text("Library settings")}
                }
            } else if(grid) {
                gridItems(groups.keys.toList(),key={it}) { group ->
                    val songs=groups.getValue(group)
                    Sleeve(songs.first(),if(page=="Folders") group.substringAfterLast('/') else group,
                        if(page=="Folders") group else songs.size.toString()+" songs",Modifier.fillMaxWidth().padding(10.dp),
                        page=="Artists") {open("$page|$group")}
                }
            } else {
                if(page!="Home") item {
                    Row(Modifier.fillMaxWidth().padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Button(onClick={start(list,0)},modifier=Modifier.weight(1f)) { Text("Play all") }
                        OutlinedButton(onClick={start(list.shuffled(),0)},modifier=Modifier.weight(1f)) {Text("Mix order")}
                    }
                }
                gridIndexed(list,key={ i,s -> if(kind=="Playlist") "$i:"+s.id else s.id }) { i,s ->
                    val plays=p["plays:"+s.id] ?: "0"
                    Track(s,if(page=="Most played") s.artist+" � $plays plays" else s.artist,play={start(list,i)}) {
                        if(kind=="Playlist") {
                            EditOrder(i,list.size) { target ->
                                val visible=list.map { it.id }.toSet()
                                val indices=ids.indices.filter { ids[it] in visible }
                                val next=ids.toMutableList()
                                val removed=next.removeAt(indices[i])
                                if(target!=null) next.add(indices[target],removed)
                                app.save(listKey to JSONArray(next).toString())
                            }
                        } else {
                            if(p.on("fav:"+s.id)) Icon(Icons.Rounded.Favorite,"Favorite",Modifier.size(16.dp),MaterialTheme.colorScheme.primary)
                            Action(Icons.Rounded.MoreHoriz,"Options for "+s.title) {menu(s)}
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Sleeve(s: Song,title: String,detail: String,modifier: Modifier,round: Boolean=false,click: ()->Unit) {
    Column(modifier.clickable(onClick=click)) {
        Art(s,Modifier.fillMaxWidth().aspectRatio(1f),480,if(round) 400 else 16)
        Label(title,detail,Modifier.fillMaxWidth().padding(top=8.dp))
    }
}

@Composable
fun HomeShelf(library: List<Song>,p: Prefs,open: (String)->Unit,start: (List<Song>,Int)->Unit) {
    val shelf by produceState(false to emptyList<Song>(),library,p) {
        value=withContext(Dispatchers.Default) {
            val recent=library.filter { "played:"+it.id in p }.sortedByDescending { p["played:"+it.id] }.take(10)
            recent.isNotEmpty() to recent.ifEmpty { library.sortedByDescending {it.added}.distinctBy {it.album}.take(10) }
        }
    }
    val (hasRecent,shelves)=shelf
    if(shelves.isNotEmpty()) {
        Section(if(!hasRecent) "New in albums" else "Listen again")
        LazyRow(contentPadding=PaddingValues(horizontal=20.dp),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
            itemsIndexed(shelves) { i,s ->
                Box(Modifier.width(252.dp).height(210.dp).clip(RoundedCornerShape(24.dp)).clickable {
                    if(!hasRecent) open("Albums|"+s.album) else start(shelves,i)
                }) {
                    Art(s,Modifier.fillMaxSize(),512,0)
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                        listOf(Color.Transparent,Color.Black.copy(.85f)),startY=75f)))
                    Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                        Text(if(hasRecent) s.title else s.album,color=Color.White,fontSize=23.sp,
                            fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(s.artist,color=Color.White.copy(.86f),fontSize=14.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Link(Icons.Rounded.Favorite,"Favorites") {open("Favorites")}
        Link(Icons.Rounded.LibraryMusic,"All songs",library.size.toString()+" tracks on device") {open("Songs")}
    }
}

@Composable
fun EditOrder(index: Int,count: Int,move: (Int?)->Unit) {
    var show by remember { mutableStateOf(false) }
    Box {
        Action(Icons.Rounded.MoreVert,"Edit order") {show=true}
        DropdownMenu(show,{show=false}) {
            if(index>0) DropdownMenuItem({Text("Move up")},{show=false;move(index-1)})
            if(index<count-1) DropdownMenuItem({Text("Move down")},{show=false;move(index+1)})
            DropdownMenuItem({Text("Remove")},{show=false;move(null)})
        }
    }
}

@Composable
fun QueueScreen(player: Player,byId: Map<String,Song>,revision: Int) {
    val count=player.mediaItemCount
    val index=player.currentMediaItemIndex
    val ids=remember(player,revision) { List(count) {player.getMediaItemAt(it).mediaId} }
    val state=rememberLazyListState(index.coerceAtLeast(0))
    Column {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            val shuffle=player.shuffleModeEnabled
            FilterChip(shuffle,{player.shuffleModeEnabled=!shuffle},{Text("Shuffle")})
            val repeat=player.repeatMode
            FilterChip(repeat!=0,{player.repeatMode=(repeat+1)%3},{Text(listOf("Repeat off","Repeat one","Repeat all")[repeat])})
        }
        if(player.shuffleModeEnabled) Text("The list shows the original order. Play next turns shuffle off.",
            Modifier.padding(horizontal=20.dp,vertical=6.dp),fontSize=13.sp)
        if(count==0) CenterMessage("Nothing queued","Use Play next or Add to queue beside a song.")
        else LazyColumn(state=state) {
            items(count) { i ->
                val song=byId[ids[i]]
                if(song!=null) Track(song,highlighted=i==index,play={
                    player.seekToDefaultPosition(i);player.prepare();player.play()
                }) {
                    if(i==index) Icon(Icons.Rounded.GraphicEq,"Current song",tint=MaterialTheme.colorScheme.primary)
                    EditOrder(i,count) { if(it==null) player.removeMediaItem(i) else player.moveMediaItem(i,it) }
                } else Link(Icons.Rounded.Delete,"Remove unavailable track") {player.removeMediaItem(i)}
            }
        }
    }
}
