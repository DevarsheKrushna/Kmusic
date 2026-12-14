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

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.*

internal fun percent(v: Float)="${(v*100).roundToInt()}%"

@Composable
internal fun RoomDial(name: String,value: Float,range: ClosedFloatingPointRange<Float>,display: (Float)->String,save: (Float)->Unit) {
    var draft by remember {mutableStateOf<Float?>(null)}
    val accent=MaterialTheme.colorScheme.primary
    val span=range.endInclusive-range.start
    val latest by rememberUpdatedState(save)
    Row(Modifier.padding(start=14.dp),verticalAlignment=Alignment.CenterVertically) {
        Canvas(Modifier.size(70.dp).pointerInput(value) {
            detectVerticalDragGestures(onDragCancel={draft=null},onDragEnd={
                draft?.let(latest);draft=null
            }) {change,dy ->
                change.consume()
                draft=((draft ?: value)-dy*span/175.dp.toPx()).coerceIn(range)
            }
        }) {
            val fraction=((draft ?: value)-range.start)/span
            val inset=6.dp.toPx()
            val radius=size.width/2-inset
            val bounds=Size(radius*2,radius*2)
            val stroke=Stroke(4.dp.toPx(),cap=StrokeCap.Round)
            drawCircle(Color(0xff122328),radius)
            drawArc(accent.copy(.25f),135f,270f,false,Offset(inset,inset),bounds,style=stroke)
            drawArc(accent,135f,270f*fraction,false,Offset(inset,inset),bounds,style=stroke)
            val theta=(135f+270f*fraction)*PI/180
            drawLine(Color.White,center,center+Offset(cos(theta).toFloat(),sin(theta).toFloat())*radius*.7f,3.dp.toPx(),StrokeCap.Round)
        }
        Box(Modifier.weight(1f)) { Dial(name,draft ?: value,range,display,save) }
    }
}

@Composable
internal fun ResponseChart(response: FloatArray,rate: Int) {
    Column(Modifier.padding(horizontal=16.dp,vertical=6.dp).clip(RoundedCornerShape(24.dp))
        .background(Color(0xff101922)).padding(16.dp)) {
        val peak=response.max()
        Text("EQ + preamp   ·   peak %+.1f dB".format(peak),fontWeight=FontWeight.Bold,
            color=if(peak>0) Color(0xffffbf85) else Color(0xff80e4ce))
        Canvas(Modifier.fillMaxWidth().height(112.dp)) {
            for(i in 1..5) drawLine(Color.White.copy(.12f),Offset(0f,i*size.height/6),Offset(size.width,i*size.height/6))
            val path=Path()
            val span=max(18f,response.maxOf {abs(it)}+1)
            for((i,gain) in response.withIndex()) {
                val x=i*size.width/response.lastIndex
                val y=center.y*(1-gain/span)
                if(i==0) path.moveTo(x,y) else path.lineTo(x,y)
            }
            drawPath(path,Brush.horizontalGradient(listOf(Color(0xff65e2b7),Color(0xff8cc7ff),Color(0xffffa3a8))),
                style=Stroke(3.dp.toPx(),cap=StrokeCap.Round))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            for(hz in listOf("20 Hz","Low mids","Presence","${min(20000,rate*49/100)} Hz"))
                Text(hz,color=Color.White.copy(.8f),fontSize=11.sp)
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun LevelMeter(service: MusicService) {
    val peak by produceState(0f,service) {
        while(isActive) {value=if(service.player.isPlaying) service.tone.peak else 0f;delay(100)}
    }
    Text(if(peak<=0f) "Pre-limiter · idle" else "Pre-limiter   %+.1f dBFS".format(20*log10(peak)),
        Modifier.padding(horizontal=22.dp,vertical=4.dp),fontSize=13.sp,
        color=if(peak>=1f) MaterialTheme.colorScheme.error else LocalContentColor.current)
}
