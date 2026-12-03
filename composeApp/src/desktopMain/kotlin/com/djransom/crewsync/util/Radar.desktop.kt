package com.djransom.crewsync.util

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image

actual val hasRadarCard: Boolean = true

private class LoopFrames(val frames: List<ImageBitmap>, val durationsMs: List<Int>)

/** Decodes an animated GIF into its frames with Skia (Compose's own image engine on desktop). */
private fun decodeLoop(bytes: ByteArray): LoopFrames {
    val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
    val count = codec.frameCount.coerceAtLeast(1)
    val work = Bitmap().apply { allocPixels(codec.imageInfo) }
    val frames = ArrayList<ImageBitmap>(count)
    val durations = ArrayList<Int>(count)
    for (i in 0 until count) {
        // Each frame is drawn on top of the previous one, so hand Skia the prior frame it already has.
        codec.readPixels(work, i, if (i > 0) i - 1 else -1)
        frames += Image.makeFromBitmap(work).toComposeImageBitmap()
        val d = codec.framesInfo.getOrNull(i)?.duration ?: 500
        durations += if (d <= 0) 500 else d
    }
    codec.close()
    return LoopFrames(frames, durations)
}

@Composable
actual fun RadarLoop(url: String, modifier: Modifier) {
    var loop by remember(url) { mutableStateOf<LoopFrames?>(null) }
    var frame by remember(url) { mutableStateOf(0) }
    var failed by remember(url) { mutableStateOf(false) }

    // Pull a fresh loop every 5 minutes; NWS publishes a new frame about every 4-6.
    LaunchedEffect(url) {
        while (true) {
            val fresh = withContext(Dispatchers.IO) {
                runCatching { decodeLoop(java.net.URL(url).readBytes()) }.getOrNull()
            }
            if (fresh != null) { loop = fresh; failed = false } else if (loop == null) failed = true
            delay(5 * 60 * 1000L)
        }
    }
    // Step through the frames at the GIF's own timing, holding the last frame a little longer
    // the way the NWS viewer does.
    LaunchedEffect(loop) {
        val l = loop ?: return@LaunchedEffect
        frame = 0
        if (l.frames.size <= 1) return@LaunchedEffect
        while (true) {
            val last = frame == l.frames.size - 1
            delay(if (last) maxOf(l.durationsMs[frame], 1500).toLong() else l.durationsMs[frame].toLong())
            frame = (frame + 1) % l.frames.size
        }
    }

    Box(modifier = modifier.background(Color(0xFF0B1220)), contentAlignment = Alignment.Center) {
        val l = loop
        when {
            l != null -> {
                val img = l.frames[frame.coerceIn(0, l.frames.size - 1)]
                Image(
                    bitmap = img,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                // Each NWS frame prints its own time in its bottom-right corner ("12/03/2026 15:08 UTC
                // (10:08 EST) KAPX"). Filling the card crops that strip off, so copy it out of the
                // frame being shown and pin it to the card's corner - it steps along with the loop.
                val srcX = img.width * 340 / 600
                val srcH = (img.height * 22 / 550).coerceAtLeast(1)
                val srcW = img.width - srcX
                val srcY = img.height - srcH
                androidx.compose.foundation.Canvas(
                    modifier = Modifier.align(Alignment.BottomEnd)
                        .size(width = (srcW * 1.5f).dp, height = (srcH * 1.5f).dp)
                ) {
                    drawImage(
                        img,
                        srcOffset = androidx.compose.ui.unit.IntOffset(srcX, srcY),
                        srcSize = androidx.compose.ui.unit.IntSize(srcW, srcH),
                        dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt())
                    )
                }
            }
            failed -> androidx.compose.material3.Text("Radar unavailable", color = Color(0xFF9FB3C8))
            else -> androidx.compose.material3.CircularProgressIndicator(color = Color(0xFF9FB3C8))
        }
    }
}
