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

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

private val cache = object : LruCache<String,Bitmap>(20 * 1024 * 1024) {
    override fun sizeOf(key: String,value: Bitmap) = value.byteCount
}
private val slots = Semaphore(2)
private val missing = LruCache<String,Boolean>(2000)

@Composable
fun cover(song: Song, px: Int): Bitmap? {
    val context = LocalContext.current.applicationContext
    val cacheKey = song.id + ":" + song.modified + ":" + px
    return key(cacheKey) {
        produceState(cache[cacheKey], cacheKey) {
            if (value != null || missing[cacheKey] == true) return@produceState
            value = withContext(Dispatchers.IO) {
                slots.withPermit {
                    cache[cacheKey] ?: runCatching {
                        val uri = Uri.parse(song.id)
                        runCatching { context.contentResolver.loadThumbnail(uri,android.util.Size(px,px),null) }
                            .getOrNull() ?: MediaMetadataRetriever().use { retriever ->
                            retriever.setDataSource(context,uri)
                            val bytes = retriever.embeddedPicture ?: return@use null
                            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                            while (maxOf(options.outWidth,options.outHeight) / options.inSampleSize > px * 1.5)
                                options.inSampleSize *= 2
                            options.inJustDecodeBounds = false
                            BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                        }
                    }.getOrNull()?.also { cache.put(cacheKey,it) } ?: run { missing.put(cacheKey,true); null }
                }
            }
        }.value
    }
}

@Composable
fun Art(song: Song, modifier: Modifier, px: Int = 160, radius: Int = 9, bitmap: Bitmap? = cover(song, px)) {
    val hue = (song.album.hashCode() and 0xffff) % 360f
    Box(modifier.clip(RoundedCornerShape(radius.dp)).background(Brush.linearGradient(
        listOf(Color.hsv(hue,.53f,.81f),Color.hsv((hue+54)%360,.72f,.32f)))),
        contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else {
            Canvas(Modifier.fillMaxSize()) {
                repeat(5) { drawCircle(Color.White.copy(.14f),size.minDimension*(.24f+it*.07f),
                    style=androidx.compose.ui.graphics.drawscope.Stroke(size.minDimension*.012f)) }
            }
            Icon(Icons.Rounded.GraphicEq,null,Modifier.fillMaxSize(.47f),tint=Color.White)
        }
    }
}

@Composable
fun Action(image: ImageVector, label: String, tint: Color = LocalContentColor.current,
           size: Int = 25, run: () -> Unit) {
    IconButton(onClick=run,modifier=Modifier.size(maxOf(48,size+10).dp)) {
        Icon(image,label,Modifier.size(size.dp),tint)
    }
}

@Composable
fun Label(text: String, sub: String, modifier: Modifier = Modifier, large: Boolean = false) {
    Column(modifier) {
        Text(text,fontSize=if (large) 23.sp else 16.sp,fontWeight=FontWeight.SemiBold,
            maxLines=if (large) 2 else 1,overflow=TextOverflow.Ellipsis)
        if (sub.isNotBlank()) Text(sub,fontSize=if (large) 17.sp else 14.sp,
            color=LocalContentColor.current.copy(.72f),maxLines=1,overflow=TextOverflow.Ellipsis)
    }
}
