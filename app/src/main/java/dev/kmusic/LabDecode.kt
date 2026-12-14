package dev.kmusic

import android.content.Context
import android.media.*
import android.net.Uri
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

internal data class Reading(val mix: Notes,val harmonic: Notes?,val percussion: Notes?)
internal data class Analysis(val rows: List<Reading>,val wav: File?,val progress: Float)

internal class Analyzer(val wav: BufferedOutputStream?) {
    private val spectrum=Spectrum()
    private val input=DoubleArray(WINDOW)
    private val overlap=DoubleArray(WINDOW)
    private val frames=MutableList(9) {Spectrum.Frame()}
    private val original=DoubleArray(WINDOW)
    private val sustained=DoubleArray(WINDOW)
    private val delay=DoubleArray(HOP*8)
    private var samples=0
    val rows=ArrayList<Reading>()
    private fun write(value: Double) {
        val n=(value*32768).roundToInt().coerceIn(-32768,32767)
        wav!!.write(n and 255)
        wav.write(n shr 8)
    }

    fun sample(x: Double) {
        val offset=samples%HOP
        val old=delay[samples%delay.size]
        delay[samples%delay.size]=x
        input[WINDOW-HOP+offset]=x
        if(wav!=null && samples>=delay.size) {
            val h=overlap[offset]
            original[samples%WINDOW]=old
            sustained[samples%WINDOW]=h
            write(h)
            write(old-h)
        }
        samples++
        if(samples%HOP!=0) return
        if(wav!=null) {
            val frame=frames.removeAt(0)
            spectrum.analyze(input,frame)
            frames.add(frame)
            overlap.copyInto(overlap,0,HOP)
            overlap.fill(0.0,WINDOW-HOP)
            spectrum.harmonic(frames,overlap)
            if(samples>delay.size && samples%STEP==0) {
                val residual=DoubleArray(WINDOW) {original[it]-sustained[it]}
                rows.add(Reading(spectrum.notes(original),spectrum.notes(sustained),spectrum.notes(residual)))
            }
        } else if(samples%STEP==0) rows.add(Reading(spectrum.notes(input),null,null))
        input.copyInto(input,0,HOP)
    }

    fun finish() {
        if(wav!=null) repeat(delay.size) {sample(0.0)}
    }
}

private suspend fun decode(context: Context,song: Song,analysis: Analyzer,progress: (Float)->Unit) {
    val extractor=MediaExtractor()
    try {
        extractor.setDataSource(context,Uri.parse(song.id),null)
        val index=(0 until extractor.trackCount).first {extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
        extractor.selectTrack(index)
        val source=extractor.getTrackFormat(index)
        val codec=MediaCodec.createDecoderByType(source.getString(MediaFormat.KEY_MIME)!!)
        try {
            codec.configure(source,null,null,0)
            codec.start()
            var rate=source.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels=source.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floating=false
            var draining=false
            var phase=0
            var sum=0.0
            var count=0
            val info=MediaCodec.BufferInfo()
            var lastProgress=-1L
            var stalled=0
            while(true) {
                currentCoroutineContext().ensureActive()
                if(!draining) {
                    val slot=codec.dequeueInputBuffer(5000)
                    if(slot>=0) {
                        val buffer=codec.getInputBuffer(slot)!!
                        val length=extractor.readSampleData(buffer,0)
                        draining=length<0
                        codec.queueInputBuffer(slot,0,length.coerceAtLeast(0),extractor.sampleTime.coerceAtLeast(0),
                            if(draining) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if(!draining) extractor.advance()
                    }
                }
                val slot=codec.dequeueOutputBuffer(info,5000)
                if(slot==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val fmt=codec.outputFormat
                    rate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    val encoding=fmt.getInteger(MediaFormat.KEY_PCM_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
                    floating=encoding==AudioFormat.ENCODING_PCM_FLOAT
                    require(floating || encoding==AudioFormat.ENCODING_PCM_16BIT)
                }
                if(slot<0) {
                    check(++stalled<1500)
                    continue
                }
                stalled=0
                val buffer=codec.getOutputBuffer(slot)!!.order(ByteOrder.nativeOrder())
                val bytes=channels*if(floating) 4 else 2
                while(buffer.remaining()>=bytes) {
                    var mono=0.0
                    repeat(channels) {mono+=if(floating) buffer.float.toDouble() else buffer.short/32768.0}
                    sum+=mono/channels
                    count++
                    phase+=LAB_RATE
                    while(phase>=rate) {
                        analysis.sample(sum/count)
                        phase-=rate
                    }
                    if(phase<LAB_RATE) { sum=0.0; count=0 }
                }
                codec.releaseOutputBuffer(slot,false)
                val second=info.presentationTimeUs/1000000
                if(second>lastProgress) {
                    progress((info.presentationTimeUs/1000f/song.duration.coerceAtLeast(1)).coerceIn(0f,.999f))
                    lastProgress=second
                }
                if(info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0) break
            }
            analysis.finish()
        } finally {codec.release()}
    } finally {extractor.release()}
}

private fun DataOutputStream.saveNotes(n: Notes) {
    writeFloat(n.melody)
    writeFloat(n.certainty)
    writeByte(n.peaks.size)
    n.peaks.forEach {writeFloat(it)}
}

private fun DataInputStream.loadNotes()=Notes(readFloat(),readFloat(),List(readUnsignedByte().also {require(it<=5)}) {readFloat()})

internal object LabCache {
    private const val LIMIT=256L*1024*1024
    private val mutex=Mutex()
    private fun folder(context: Context)=File(context.cacheDir,"practice-v1").apply {mkdirs()}
    suspend fun clear(context: Context)=withContext(Dispatchers.IO) {
        mutex.withLock {folder(context).listFiles().orEmpty().forEach {it.delete()} }
    }

    suspend fun run(context: Context,song: Song,separate: Boolean,report: (Analysis)->Unit)=withContext(Dispatchers.IO) {
        mutex.withLock {
            val dir=folder(context)
            val id=Uri.parse(song.id).pathSegments.joinToString("_") {Uri.encode(it)}+"_${song.modified}_${song.duration}"
            val wave=File(dir,"$id.wav")
            val data=File(dir,"$id.notes")
            val cached=runCatching {
                DataInputStream(data.inputStream().buffered()).use { stream ->
                    val stems=stream.readBoolean()
                    val size=stream.readLong()
                    require(!separate || stems)
                    require(!stems || (size>44 && wave.length()==size))
                    val rows=List(stream.readInt().also {require(it in 1..500000)}) {
                        val mix=stream.loadNotes()
                        if(stems) Reading(mix,stream.loadNotes(),stream.loadNotes()) else Reading(mix,null,null)
                    }
                    Analysis(rows,if(stems) wave else null,1f)
                }
            }.getOrNull()
            if(cached!=null) {
                data.setLastModified(System.currentTimeMillis())
                wave.setLastModified(System.currentTimeMillis())
                report(cached)
                return@withLock
            }
            val needed=song.duration*(if(separate) 50 else 1)+1048576L
            require(needed<LIMIT && dir.usableSpace>needed+16777216L) {"Insufficient practice storage or track too long"}
            val previous=dir.listFiles().orEmpty().sortedBy {it.lastModified()}
            var total=previous.sumOf {it.length()}
            for(file in previous) {
                if(total+needed<=LIMIT) break
                val bytes=file.length()
                if(file.delete()) total-=bytes
            }
            check(total+needed<=LIMIT) {"Cannot free practice storage"}
            val part=File(dir,"$id.part")
            val index=File(dir,"$id.tmp")
            try {
                val output=if(separate) part.outputStream().buffered(65536) else null
                val analyzer=Analyzer(output)
                output.use {
                    it?.write(ByteArray(44))
                    decode(context,song,analyzer) { fraction ->
                        check(total+part.length()+analyzer.rows.size*88L<LIMIT-1048576 && analyzer.rows.size<150000) {"Track exceeds practice cache"}
                        if(analyzer.rows.size<1200 || analyzer.rows.size%60<12) report(Analysis(analyzer.rows.toList(),null,fraction))
                    }
                }
                require(analyzer.rows.isNotEmpty())
                if(separate) {
                    val bytes=part.length().toInt()-44
                    val header=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
                        .put("RIFF".toByteArray()).putInt(bytes+36).put("WAVEfmt ".toByteArray()).putInt(16)
                        .putShort(1).putShort(2).putInt(LAB_RATE).putInt(LAB_RATE*4).putShort(4).putShort(16)
                        .put("data".toByteArray()).putInt(bytes)
                    RandomAccessFile(part,"rw").use {it.write(header.array())}
                    check(part.renameTo(wave))
                }
                DataOutputStream(index.outputStream().buffered()).use { stream ->
                    stream.writeBoolean(separate)
                    stream.writeLong(if(separate) wave.length() else 0L)
                    stream.writeInt(analyzer.rows.size)
                    for(row in analyzer.rows) {
                        stream.saveNotes(row.mix)
                        if(separate) {stream.saveNotes(row.harmonic!!);stream.saveNotes(row.percussion!!)}
                    }
                }
                check(index.renameTo(data))
                report(Analysis(analyzer.rows,if(separate) wave else null,1f))
            } finally {part.delete();index.delete()}
        }
    }
}
