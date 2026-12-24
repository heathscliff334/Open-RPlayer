package dev.openrplayer.mobile.ui

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.max

private object ThumbnailCache {
    private const val MAX_ENTRIES = 32
    private val cache = LruCache<String, ImageBitmap>(MAX_ENTRIES)

    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

private fun decodeSampledBitmap(file: File, reqWidth: Int, reqHeight: Int): ImageBitmap? {
    if (!file.isFile || !file.canRead()) return null
    return runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var inSampleSize = 1
        while (rawW / (inSampleSize * 2) >= reqWidth && rawH / (inSampleSize * 2) >= reqHeight) {
            inSampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = max(1, inSampleSize)
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
    }.getOrNull()
}

@Composable
internal fun ThumbnailImage(
    file: File?,
    seedKey: String,
    reqWidthPx: Int,
    reqHeightPx: Int,
    modifier: Modifier = Modifier,
) {
    val cacheKey = file?.let { "${it.absolutePath}:${it.lastModified()}" }
    var bitmap by remember(cacheKey) {
        mutableStateOf(cacheKey?.let(ThumbnailCache::get))
    }

    LaunchedEffect(cacheKey, reqWidthPx, reqHeightPx) {
        if (file == null || cacheKey == null || bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            decodeSampledBitmap(file, reqWidthPx, reqHeightPx)
        }
        if (loaded != null) {
            ThumbnailCache.put(cacheKey, loaded)
            bitmap = loaded
        }
    }

    Box(modifier = modifier) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            PlaceholderArt(seedKey = seedKey, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun PlaceholderArt(seedKey: String, modifier: Modifier = Modifier) {
    val variant = remember(seedKey) { abs(seedKey.hashCode()) % 4 }
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val sky = when (variant) {
            0 -> listOf(Color(0xFF1F4E56), Color(0xFF3E5E4F), Color(0xFF6B532C))
            1 -> listOf(Color(0xFF28206B), Color(0xFF563274), Color(0xFFA84C2C))
            2 -> listOf(Color(0xFF1D2C43), Color(0xFF294662), Color(0xFF182230))
            else -> listOf(Color(0xFF3B3227), Color(0xFF2A2622), Color(0xFF1B1917))
        }
        drawRect(
            brush = Brush.linearGradient(
                colors = sky,
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
        )
        if (variant == 0) {
            drawCircle(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFFF3D487), Color(0xFF9C7238)),
                    startY = h * 0.1f,
                    endY = h * 0.55f,
                ),
                radius = minOf(w, h) * 0.18f,
                center = Offset(w * 0.68f, h * 0.30f),
            )
        }
        val backRidge = Path().apply {
            moveTo(0f, h * 0.85f)
            lineTo(w * 0.28f, h * 0.42f)
            lineTo(w * 0.54f, h * 0.72f)
            lineTo(w * 0.82f, h * 0.34f)
            lineTo(w, h * 0.62f)
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        drawPath(backRidge, color = Color(0x66121412))

        val frontRidge = Path().apply {
            moveTo(0f, h)
            lineTo(0f, h * 0.76f)
            lineTo(w * 0.22f, h * 0.62f)
            lineTo(w * 0.48f, h * 0.80f)
            lineTo(w * 0.76f, h * 0.56f)
            lineTo(w, h * 0.78f)
            lineTo(w, h)
            close()
        }
        drawPath(frontRidge, color = Color(0xA6100F0F))
    }
}
