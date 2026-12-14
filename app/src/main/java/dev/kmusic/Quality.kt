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

import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri

private data class SourceInfo(val codec: String,val rate: Int,val bitrate: Int,val channels: Int,val bits: Int) {
    val type get() = codec.substringAfter('/').uppercase().replace("MP4A-LATM","AAC").replace("MPEG","MP3")
    val summary get() = listOfNotNull(type,if(rate>0) "${rate/1000.0} kHz" else null,
        if(bitrate>0) "${bitrate/1000} kbps" else null).joinToString("  ·  ")
    val encoding get() = when(type) {
        "FLAC","ALAC","RAW" -> "Lossless"
        "MP3","AAC","VORBIS","OPUS","AC3","EAC3" -> "Lossy"
        else -> "Unknown"
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun QualityBadge(song: Song,player: Player,p: Prefs) {
    val context=LocalContext.current
    val info by produceState(SourceInfo(song.mime,0,0,0,0),song) {
        value=withContext(Dispatchers.IO) {
            runCatching {
                val reader=MediaExtractor()
                try {
                    reader.setDataSource(context,Uri.parse(song.id),null)
                    val format=(0 until reader.trackCount).map(reader::getTrackFormat)
                        .first {it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
                    fun number(name: String)=format.getInteger(name,0)
                    SourceInfo(format.getString(MediaFormat.KEY_MIME) ?: song.mime,number(MediaFormat.KEY_SAMPLE_RATE),
                        number(MediaFormat.KEY_BIT_RATE),number(MediaFormat.KEY_CHANNEL_COUNT),number("bits-per-sample"))
                } finally {reader.release()}
            }.getOrDefault(SourceInfo(song.mime,0,0,0,0))
        }
    }
    var show by remember(song.id) { mutableStateOf(false) }
    Text(info.summary,Modifier.clip(CircleShape).background(Color.White.copy(.14f)).clickable {show=true}
        .padding(horizontal=14.dp,vertical=7.dp),fontSize=12.sp,fontWeight=FontWeight.SemiBold)
    if(show) {
        val device=(player as? androidx.media3.exoplayer.ExoPlayer)?.audioSessionId
        val route by produceState("Unknown",device) {
            while(isActive) {
                val track=(context.applicationContext as Kmusic).service.value?.tone?.outputTrack?.get()
                value=runCatching {
                    val output=track?.routedDevice
                    if(output==null) "Unknown" else {
                        val kind=when(output.type) {
                            android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP->"Bluetooth"
                            android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER->"Phone speaker"
                            android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES,android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET->"Wired"
                            android.media.AudioDeviceInfo.TYPE_USB_DEVICE,android.media.AudioDeviceInfo.TYPE_USB_HEADSET->"USB"
                            else -> "Audio device"
                        }
                        "$kind · ${output.productName}\nAudioTrack · ${track.sampleRate} Hz"
                    }
                }.getOrDefault("Unknown")
                delay(1000)
            }
        }
        val session by (context.applicationContext as Kmusic).service.collectAsState()
        val processing=session?.processingFormat
        AlertDialog(onDismissRequest={show=false},title={Text("Audio quality")},text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Label("Source",info.summary+" · "+info.encoding)
                Label("File",song.file.substringAfterLast('.',song.mime).uppercase()+" · "+song.mime)
                Label("Channels / source depth",(info.channels.takeIf {it>0}?.toString() ?: "Unknown")+" / "+
                    (info.bits.takeIf {it>0}?.let {"$it bit"} ?: "Unknown"))
                Label("App processing",processing ?: "Unknown")
                Label("DSP",if(p.on("eq")) "Enabled on supported PCM" else "Bypassed")
                Label("Output route",route)
            }
        },confirmButton={TextButton({show=false}) {Text("Done")}})
    }
}
