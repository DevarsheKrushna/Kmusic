package dev.kmusic

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.id3.BinaryFrame
import java.nio.ByteBuffer

data class Band(val hz: Float,val db: Float=0f,val q: Float=1f)
val flat=listOf(60,120,250,500,1000,2500,6000,12000).map { Band(it.toFloat()) }
data class Tone(val bands: List<Band> = flat,val pre: Float=0f,val balance: Float=0f,val limit: Boolean=true) {
    fun encode()=listOf(pre,balance,if(limit) 1f else 0f).plus(bands.flatMap {listOf(it.hz,it.db,it.q)}).joinToString(",")
    fun native(enabled: Boolean,rg: Float): FloatArray {
        val values=FloatArray(28)
        values[0]=if(enabled) 1f else 0f
        values[1]=(pre+rg).coerceIn(-40f,18f)
        values[2]=balance
        values[3]=if(limit) 1f else 0f
        bands.forEachIndexed { i,b -> values[4+i*3]=b.hz;values[5+i*3]=b.db;values[6+i*3]=b.q }
        return values
    }
}
fun String?.tone(): Tone = runCatching {
    val f=this!!.split(',').map {it.toFloat()}
    Tone(List(8) { i->Band(f[3+3*i],f[4+3*i],f[5+3*i]) },f[0],f[1],f[2]>0)
}.getOrDefault(Tone())

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ToneProcessor : BaseAudioProcessor() {
    init {System.loadLibrary("kmusic")}
    private external fun create(rate: Int,channels: Int): Long
    private external fun destroy(handle: Long)
    private external fun process(handle: Long,buffer: ByteBuffer,frames: Int,update: FloatArray?)
    private var handle=0L
    @Volatile var config=Tone().native(false,0f)
    private var applied: FloatArray?=null
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if(inputAudioFormat.encoding==C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount in 1..8)
            inputAudioFormat else AudioFormat.NOT_SET
    override fun onFlush() { onReset() }
    override fun onReset() {
        if(handle!=0L) destroy(handle)
        handle=0
        applied=null
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        val size=inputBuffer.remaining()
        if(size==0) return
        val out=replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
        val next=config
        if(handle==0L && next[0]==0f) return
        if(handle==0L) handle=create(inputAudioFormat.sampleRate,inputAudioFormat.channelCount)
        process(handle,out,size/inputAudioFormat.bytesPerFrame,next.takeUnless {it===applied})
        applied=next
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AudioFactory(context: Context,val tone: ToneProcessor) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context,enableFloatOutput: Boolean,
                                enableAudioOutputPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(tone)).build()
}

data class Tags(val lyrics: String?=null,val gain: Float?=null)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun tags(tracks: Tracks): Tags {
    var lyric: String?=null
    var gain: Float?=null
    fun tag(key: String?,value: String?) {
        when(key?.uppercase()) {
            "LYRICS","UNSYNCEDLYRICS","UNSYNCED LYRICS","SYNCEDLYRICS" -> lyric=value?.take(512000)
            "REPLAYGAIN_TRACK_GAIN" -> gain=value?.trim()?.substringBefore(" ")?.toFloatOrNull()
                ?.takeIf { it.isFinite() }?.coerceIn(-24f,12f)
        }
    }
    for(group in tracks.groups) for(i in 0 until group.length) {
        if(!group.isTrackSelected(i)) continue
        val metadata=group.getTrackFormat(i).metadata ?: continue
        for(j in 0 until metadata.length()) when(val frame=metadata[j]) {
            is VorbisComment -> tag(frame.key,frame.value)
            is TextInformationFrame -> tag(frame.description,frame.values.firstOrNull())
            is BinaryFrame -> if(frame.id=="USLT") lyric=decodeUslt(frame.data) ?: lyric
        }
    }
    return Tags(lyric,gain)
}
