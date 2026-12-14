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

data class Band(val hz: Float,val db: Float=0f,val q: Float=1f,val kind: Int=0,val active: Boolean=true)
val flat=listOf(60,120,250,500,1000,2500,6000,12000).map { Band(it.toFloat()) }
data class Tone(
    val bands: List<Band> = flat,val pre: Float=0f,val balance: Float=0f,val limit: Boolean=true,
    val graphic: Boolean=false,val bass: Float=0f,val presence: Float=0f,val width: Float=1f,
    val threshold: Float=-18f,val ratio: Float=1f,val mix: Float=0f,val decay: Float=.55f,
    val damping: Float=.45f,val delay: Float=18f
) {
    fun encode()=buildList<Float> {
        add(pre);add(balance);add(if(limit) 1f else 0f)
        for(b in bands) addAll(listOf(b.hz,b.db,b.q))
        for(b in bands) add(if(b.active) b.kind.toFloat() else -1f-b.kind)
        addAll(listOf(if(graphic) 1f else 0f,bass,presence,width,threshold,ratio,mix,decay,damping,delay))
    }.joinToString(",")

    fun native(enabled: Boolean,rg: Float): FloatArray {
        val values=FloatArray(45)
        values[0]=if(enabled) 1f else 0f
        values[1]=(pre+rg).coerceIn(-40f,18f)
        values[2]=balance
        values[3]=if(limit) 1f else 0f
        bands.forEachIndexed {i,b ->
            values[4+i*3]=if(graphic) flat[i].hz else b.hz
            values[5+i*3]=if(b.active) b.db else 0f
            values[6+i*3]=if(graphic) 1f else b.q
            values[28+i]=if(graphic) 0f else b.kind.toFloat()
        }
        floatArrayOf(bass,presence,width-1,threshold,ratio,mix,decay,damping,delay).copyInto(values,36)
        return values
    }
}

fun String?.tone(): Tone = runCatching {
    val f=this!!.split(',').map {it.toFloat().also {v->require(v.isFinite())}}
    fun value(i: Int,default: Float,min: Float,max: Float)=(f.getOrNull(i) ?: default).coerceIn(min,max)
    val bands=List(8) { i->
        val kind=value(27+i,0f,-3f,2f).toInt()
        Band(f[3+3*i].coerceIn(20f,20000f),f[4+3*i].coerceIn(-12f,12f),f[5+3*i].coerceIn(.2f,10f),
            if(kind<0) -1-kind else kind,kind>=0)
    }
    Tone(bands,f[0].coerceIn(-24f,12f),f[1].coerceIn(-1f,1f),f[2]>0,
        f.getOrNull(35)==1f,value(36,0f,-9f,9f),value(37,0f,-9f,9f),value(38,1f,0f,1.8f),
        value(39,-18f,-48f,0f),value(40,1f,1f,10f),value(41,0f,0f,.65f),value(42,.55f,0f,.88f),
        value(43,.45f,0f,.95f),value(44,18f,0f,150f))
}.getOrDefault(Tone())

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ToneProcessor : BaseAudioProcessor() {
    init {System.loadLibrary("kmusic")}
    private external fun create(rate: Int,channels: Int): Long
    private external fun destroy(handle: Long)
    private external fun process(handle: Long,buffer: ByteBuffer,frames: Int,update: FloatArray?): Float
    external fun response(update: FloatArray,rate: Int): FloatArray
    @Volatile var outputTrack: java.lang.ref.WeakReference<android.media.AudioTrack>?=null
    @Volatile var rate=48000
    @Volatile var peak=0f
    private var handle=0L
    @Volatile var config=Tone().native(false,0f)
    private var applied: FloatArray?=null
    @Volatile var format: String?=null
    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if(inputAudioFormat.encoding==C.ENCODING_PCM_16BIT && inputAudioFormat.channelCount in 1..8)
            inputAudioFormat else AudioFormat.NOT_SET
    override fun onFlush() { onReset() }
    override fun onReset() {
        if(handle!=0L) destroy(handle)
        handle=0
        applied=null
        format=null
    }
    override fun queueInput(inputBuffer: ByteBuffer) {
        rate=inputAudioFormat.sampleRate
        if(format==null) format="PCM 16-bit · ${inputAudioFormat.sampleRate} Hz · ${inputAudioFormat.channelCount} ch"
        val size=inputBuffer.remaining()
        if(size==0) return
        val out=replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
        val next=config
        if(handle==0L && next[0]==0f) return
        if(handle==0L) handle=create(inputAudioFormat.sampleRate,inputAudioFormat.channelCount)
        peak=kotlin.math.max(peak*.94f,process(handle,out,size/inputAudioFormat.bytesPerFrame,next.takeUnless {it===applied}))
        applied=next
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AudioFactory(context: Context,val tone: ToneProcessor) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context,enableFloatOutput: Boolean,
                                enableAudioOutputPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(tone))
            .setAudioTrackProvider { config,attributes,session,ctx ->
                DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config,attributes,session,ctx).also {
                    tone.outputTrack=java.lang.ref.WeakReference(it)
                }
            }.build()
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
