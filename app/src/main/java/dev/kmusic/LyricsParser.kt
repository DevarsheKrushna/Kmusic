package dev.kmusic

data class Line(val ms: Long?, val text: String)
private val stamp=Regex("""\[(\d{1,4}):([0-5]\d)(?:[.:](\d{1,3}))?]""")
private val offset=Regex("""(?i)\[offset:\s*([+-]?\d{1,8})]""")
private val header=Regex("""(?i)^\[(ar|ti|al|au|by|offset|re|ve|length):.*]$""")

fun parseLyrics(raw: String): List<Line> {
    val shift=offset.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
    val timed=mutableListOf<Line>()
    val plain=mutableListOf<Line>()
    for(row in raw.lineSequence()) {
        val text=row.trim()
        if(header.matches(text) || text.isEmpty()) continue
        val body=stamp.replace(text,"").trim()
        if(body.isEmpty()) continue
        if(!stamp.containsMatchIn(text)) plain.add(Line(null,text))
        else for(match in stamp.findAll(text)) {
            val (m,s,f)=match.destructured
            timed.add(Line((m.toLong()*60000+s.toLong()*1000+f.padEnd(3,'0').toLong()+shift).coerceAtLeast(0),body))
        }
    }
    return if(timed.isEmpty()) plain else timed.sortedBy {it.ms}
}

fun decodeUslt(bytes: ByteArray): String? {
    if(bytes.size !in 6..1048576) return null
    val encoding=bytes[0].toInt()
    val charset=when(encoding) {
        0->Charsets.ISO_8859_1
        1->Charsets.UTF_16
        2->Charsets.UTF_16BE
        3->Charsets.UTF_8
        else->return null
    }
    val stride=if(encoding in 1..2) 2 else 1
    var i=4
    while(i+stride<=bytes.size) {
        if(bytes[i].toInt()==0 && (stride==1 || bytes[i+1].toInt()==0)) {
            val start=i+stride
            return String(bytes,start,bytes.size-start,charset).trimEnd('\u0000')
        }
        i+=stride
    }
    return null
}
