package com.audiobox.player.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.util.Log
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.request.ErrorResult
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Keeps one processed image, shared across navigation and invalidated when artwork changes. */
private object ArtworkBlurCache {
    private var key: String? = null
    private var bitmap: Bitmap? = null

    @Synchronized fun get(url: String): Bitmap? = bitmap?.takeIf { key == url }
    @Synchronized fun put(url: String, image: Bitmap) {
        key = url
        bitmap = image
    }
}

private suspend fun blurredArtwork(context: Context, url: String): Bitmap? = withContext(Dispatchers.Default) {
    ArtworkBlurCache.get(url)?.let {
        Log.d("ArtworkBackground", "Using cached blurred bitmap")
        return@withContext it
    }
    val result = Coil.imageLoader(context).execute(
        createArtworkRequest(context, url, softwareBitmap = true, decodeSizePx = 96)
    )
    if (result is ErrorResult) {
        Log.w("ArtworkBackground", "Artwork load failed: ${result.throwable.javaClass.simpleName}")
        return@withContext null
    }
    if (result !is SuccessResult) return@withContext null
    val drawable = result.drawable as? BitmapDrawable ?: run {
        Log.w("ArtworkBackground", "Artwork is not a bitmap")
        return@withContext null
    }
    val software = drawable.bitmap.copy(Bitmap.Config.ARGB_8888, true) ?: run {
        Log.w("ArtworkBackground", "Software bitmap conversion failed")
        return@withContext null
    }
    val blurred = boxBlur(software)
    currentCoroutineContext().ensureActive()
    ArtworkBlurCache.put(url, blurred)
    Log.d("ArtworkBackground", "Blurred bitmap ready: ${blurred.width}x${blurred.height}")
    blurred
}

/** Three separable box passes at thumbnail resolution. */
private fun boxBlur(bitmap: Bitmap): Bitmap {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    val scratch = IntArray(pixels.size)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val radius = 8
    fun pass(input: IntArray, output: IntArray, horizontal: Boolean) {
        val lines = if (horizontal) height else width
        val length = if (horizontal) width else height
        fun index(line: Int, position: Int) = if (horizontal) line * width + position else position * width + line
        for (line in 0 until lines) {
            var a = 0
            var r = 0
            var g = 0
            var b = 0
            fun add(pixel: Int, sign: Int) {
                a += (pixel ushr 24) * sign
                r += ((pixel ushr 16) and 255) * sign
                g += ((pixel ushr 8) and 255) * sign
                b += (pixel and 255) * sign
            }
            for (offset in -radius..radius) add(input[index(line, offset.coerceIn(0, length - 1))], 1)
            val count = radius * 2 + 1
            for (position in 0 until length) {
                output[index(line, position)] = ((a / count) shl 24) or ((r / count) shl 16) or
                    ((g / count) shl 8) or (b / count)
                add(input[index(line, (position - radius).coerceIn(0, length - 1))], -1)
                add(input[index(line, (position + radius + 1).coerceIn(0, length - 1))], 1)
            }
        }
    }
    repeat(3) {
        pass(pixels, scratch, true)
        pass(scratch, pixels, false)
    }
    bitmap.setPixels(pixels, 0, width, 0, 0, width, height)
    return bitmap
}

@Composable
fun BlurredArtworkBackground(url: String?, enabled: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val bitmap by produceState<Bitmap?>(null, url, enabled) {
        value = null
        Log.d("ArtworkBackground", "enabled=$enabled artworkUrlPresent=${!url.isNullOrBlank()}")
        if (enabled && !url.isNullOrBlank()) {
            value = try {
                blurredArtwork(context, url)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (error: Exception) {
                Log.w("ArtworkBackground", "Artwork processing failed: ${error.javaClass.simpleName}")
                null
            }
        }
    }
    Crossfade(targetState = bitmap, animationSpec = tween(600), modifier = modifier, label = "artworkBackground") { image ->
        if (image != null) {
            Box(Modifier.fillMaxSize()) {
                val pixels = remember(image) { image.asImageBitmap() }
                val saturation = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.30f) }) }
                Image(pixels, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, colorFilter = saturation)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f),
                    0.5f to Color.Black.copy(alpha = 0.58f),
                    1f to Color.Black.copy(alpha = 0.78f)
                )))
            }
        }
    }
}
