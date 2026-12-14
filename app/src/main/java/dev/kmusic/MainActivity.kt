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
import android.os.Bundle
import android.provider.Settings
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.lifecycle.compose.*
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken

import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC
        setContent { KmusicApp(application as Kmusic) }
    }
}

@Composable
fun KmusicApp(app: Kmusic) {
    val prefs by app.prefs.collectAsStateWithLifecycle()
    val service by app.service.collectAsStateWithLifecycle()
    val songs by app.songs.collectAsStateWithLifecycle()
    val error by app.error.collectAsStateWithLifecycle()
    val dark = when (prefs["theme"]) { "Dark" -> true; "Light" -> false; else -> isSystemInDarkTheme() }
    val accent = when (prefs["accent"]) {
        "Iris" -> if (dark) 0xffbfadff else 0xff6442b4
        "Lagoon" -> if (dark) 0xff60ddcc else 0xff006c62
        "Amber" -> if (dark) 0xffffbd70 else 0xff954700
        else -> if(dark) 0xffff829f else 0xffc21e51
    }
    val accentTrack = if (prefs["accent"]=="Artwork") service?.let { session ->
        var id by remember(session) { mutableStateOf(session.player.currentMediaItem?.mediaId) }
        DisposableEffect(session) {
            val listener=object: Player.Listener {
                override fun onEvents(player: Player,events: Player.Events) { id=player.currentMediaItem?.mediaId }
            }
            session.player.addListener(listener)
            onDispose { session.player.removeListener(listener) }
        }
        remember(id,songs) { songs?.firstOrNull {it.id==id} }
    } else null
    val art=accentTrack?.let {cover(it,160)}
    val primary=remember(art,dark,accent) {
        if(art==null) Color(accent) else runCatching {
            val hsv=FloatArray(3)
            android.graphics.Color.colorToHSV(art.getPixel(art.width/2,art.height/2),hsv)
            Color.hsv(hsv[0],if(dark) .45f else .82f,if(dark) 1f else .55f)
        }.getOrDefault(Color(accent))
    }
    val scheme = if(dark) darkColorScheme(primary=primary,onPrimary=Color.Black,
        background=if(prefs.on("amoled")) Color.Black else Color(0xff101014),surface=Color(0xff17171c),surfaceContainerHigh=Color(0xff292930))
        else lightColorScheme(primary=primary,background=Color(0xfffbfafc),
            surface=Color.White,surfaceContainerHigh=Color(0xfff1eef3))
    var granted by remember { mutableStateOf(app.allowed()) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val request = rememberLauncherForActivityResult(RequestPermission()) {
        granted=it; denied=!it
        if(it) app.refresh()
    }
    var connection by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        granted=app.allowed()
        if(granted && app.ready.isCompleted) app.refresh(250)
        onPauseOrDispose { }
    }
    if (granted) key(connection) {
        DisposableEffect(Unit) {
            failed=false
            val token = SessionToken(app,ComponentName(app,MusicService::class.java))
            val link = MediaController.Builder(app,token).buildAsync()
            link.addListener({ if(!link.isCancelled && runCatching { link.get() }.isFailure) failed=true },app.mainExecutor)
            onDispose { MediaController.releaseFuture(link) }
        }
    }
    MaterialTheme(colorScheme=scheme) {
        Surface(Modifier.fillMaxSize(),color=scheme.background,contentColor=scheme.onBackground) {
            val current = service
            val library = songs
            when {
                !granted -> CenterMessage("Your music lives here",
                    "Allow audio access to find music on this phone and SD card. Your files stay on this device.") {
                    Button(onClick={request.launch(permission)}) { Text("Find my music") }
                    if(denied) TextButton(onClick={
                        app.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:"+app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }) { Text("Open app settings") }
                }
                failed -> CenterMessage("Playback unavailable","Couldn't connect to the playback service.") {
                    Button(onClick={connection++}) { Text("Reconnect") }
                }
                current==null || library==null -> CenterMessage("Opening your library","Reading local audio.") {
                    CircularProgressIndicator()
                }
                else -> CompositionLocalProvider(LocalStyle provides prefs) { Studio(app,current,library,prefs,dark) }
            }
            if(error!=null) AlertDialog(onDismissRequest={app.error.value=null},
                text={Text(error.orEmpty())},confirmButton={TextButton(onClick={app.error.value=null}) { Text("OK") }})
        }
    }
}

@Composable
fun CenterMessage(title: String, body: String, actions: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.GraphicEq,null,Modifier.size(74.dp),MaterialTheme.colorScheme.primary)
        Text(title,Modifier.padding(top=20.dp),fontWeight=FontWeight.Bold,fontSize=26.sp)
        Text(body,Modifier.padding(vertical=16.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        actions()
    }
}

@Composable
fun Studio(app: Kmusic, service: MusicService, all: List<Song>, prefs: Prefs, dark: Boolean) {
    val player = service.player
    var tick by remember(player) { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { tick++ }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val revision = tick
    val playing = player.isPlaying
    val byId = remember(all) { all.associateBy { it.id } }
    val current = byId[player.currentMediaItem?.mediaId]
    var stack by rememberSaveable { mutableStateOf(listOf("Home")) }
    val page = stack.last()
    fun open(name: String) { stack = stack + name }
    fun back() { stack=if(stack.size>1) stack.dropLast(1) else listOf("Home") }
    var menuId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val state = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? ComponentActivity)?.window
        if(window!=null) WindowCompat.getInsetsController(window,view).apply {
            isAppearanceLightStatusBars = !dark && page!="Player"
            isAppearanceLightNavigationBars = !dark && page!="Player"
        }
    }
    BackHandler(page!="Home") { back() }
    LaunchedEffect(current,page) {
        if(current==null && page in listOf("Player","Lyrics","Music Lab")) stack=stack.filterNot { it in listOf("Player","Lyrics","Music Lab") }.ifEmpty { listOf("Home") }
    }
    fun start(list: List<Song>,index: Int) {
        scope.launch {
            val media = withContext(Dispatchers.Default) { list.map { it.item } }
            player.setMediaItems(media,index,0)
            player.prepare()
            player.play()
            open("Player")
        }
    }
    val availableTabs = listOf("Home" to Icons.Rounded.Home,"Library" to Icons.Rounded.LibraryMusic,
        "Playlists" to Icons.Rounded.QueueMusic,"Search" to Icons.Rounded.Search)
    val tabs = (listOf("Home")+prefs.sections()).map { name->availableTabs.first {it.first==name} }
    val excluded = remember(prefs["exclude"]) { prefs["exclude"].ids().toSet() }
    val only = prefs["only"]
    val library by produceState<List<Song>>(emptyList(),all,excluded,only) {
        value=if(excluded.isEmpty() && only==null) all else withContext(Dispatchers.Default) {
            all.filter { it.folder !in excluded && (only==null || it.folder==only) }
        }
    }
    val menu = byId[menuId]
    if (menu!=null) SongMenu(app,menu,player,prefs) { menuId=null }
    if(page=="Player" && current!=null) {
        NowPlaying(current,player,playing,prefs,::back,{menuId=current.id},
            {app.favorite(current,prefs)},::open)
        return
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        val root = tabs.any { it.first==page }
        Row(Modifier.fillMaxWidth().padding(start=if(root) 20.dp else 4.dp,end=8.dp,top=8.dp,bottom=6.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if(!root) Action(Icons.Rounded.ArrowBack,"Back",run=::back)
            Text(if(page=="Home") prefs["homeTitle"] ?: "Kmusic" else if(page=="Equalizer") "Audio Studio" else page.substringAfter('|').substringBefore('\u001f'),
                Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=if(root) 33.sp else 23.sp,
                letterSpacing=(-.8).sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(root) Action(Icons.Rounded.Settings,"Settings") { open("Settings") }
        }
        val reveal = remember(page) { androidx.compose.animation.core.Animatable(if(prefs.on("reduce")) 1f else 0f) }
        LaunchedEffect(page,prefs.on("reduce")) {
            reveal.animateTo(1f,androidx.compose.animation.core.tween(if(prefs.on("reduce")) 0 else 240))
        }
        Box(Modifier.weight(1f).graphicsLayer {
            alpha = reveal.value
            translationY = 12.dp.toPx() * (1f-reveal.value)
        }) {
            state.SaveableStateProvider(page) {
                when(page) {
                    "Music Lab" -> if(current!=null) key(current.id) {MusicLab(current,player,app,prefs)}
                    "Customization" -> Customize(app,prefs)
                    "Queue" -> QueueScreen(player,byId,revision)
                    "Lyrics" -> if(current!=null) key(current.id) { Lyrics(app,current,player,playing,prefs,service) }
                    "Settings","Playback","Appearance","Library settings","Video","Equalizer" ->
                        SettingsPage(page,app,service,prefs,all,revision,::open)
                    else -> Browse(page,app,library,prefs,query,{query=it},::open,::back,::start,{menuId=it.id})
                }
            }
        }
        if(current!=null && "Player" !in stack) Mini(current,player,playing) { open("Player") }
        if(root) Row(Modifier.padding(horizontal=12.dp,vertical=5.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh,RoundedCornerShape(28.dp)),horizontalArrangement=Arrangement.SpaceEvenly) {
            tabs.forEach { (name,icon) ->
                val selected = name==page
                val tint by animateColorAsState(if(selected) MaterialTheme.colorScheme.primary else LocalContentColor.current.copy(.67f),
                    androidx.compose.animation.core.tween(if(prefs.on("reduce")) 0 else 200),label="Tab selection")
                val indicator by animateColorAsState(if(selected) MaterialTheme.colorScheme.primary.copy(.15f) else Color.Transparent,
                    androidx.compose.animation.core.tween(if(prefs.on("reduce")) 0 else 200),label="Tab background")
                Column(Modifier.weight(1f).semantics { this.selected=selected }.clickable { stack=listOf(name) }
                    .padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Box(Modifier.background(indicator,CircleShape).padding(horizontal=14.dp,vertical=3.dp)) {
                        Icon(icon,null,tint=tint)
                    }
                    Text(name,fontSize=12.sp,color=tint,fontWeight=FontWeight.Medium)
                }
            }
        }
    }
}
