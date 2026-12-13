package chat.weights.mic.ui

import android.content.Context
import android.graphics.ImageDecoder
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

@Composable
fun Cover(url: String?, size: Dp, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val file = url?.let(Covers::file)
    val picture by key(file) {
        produceState(file?.let(Covers.seen::get)) { if (value == null && url != null) value = Covers.load(ctx, url) }
    }
    Box(
        modifier.size(size).clip(RoundedCornerShape(Cbs.Radius)).background(Cbs.Bg100).drawBehind {
            val h = this.size.height * 0.382f
            brandMark(Cbs.Bg200, h, Offset((this.size.width - h * 75 / 65) / 2, this.size.height * 0.236f))
        },
    ) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), Alignment.TopCenter, ContentScale.Crop) }
    }
}

// Signed URLs change on every request. Each upload has a unique path, so both caches use it as the key.
private object Covers {
    private const val PX = 224
    private val kept = CacheControl.Builder().maxStale(Int.MAX_VALUE, TimeUnit.SECONDS).build()
    val seen = LruCache<String, ImageBitmap>(80)
    private var http: OkHttpClient? = null

    @Synchronized
    private fun http(ctx: Context): OkHttpClient =
        http ?: OkHttpClient.Builder().cache(Cache(File(ctx.cacheDir, "covers"), 64L shl 20)).build().also { http = it }

    fun file(url: String): String = url.substringBefore('?')

    suspend fun load(ctx: Context, url: String): ImageBitmap? = runInterruptible(Dispatchers.IO) {
        try {
            val ask = Request.Builder().url(url).cacheUrlOverride(file(url).toHttpUrl()).cacheControl(kept).build()
            http(ctx).newCall(ask).execute().use { r ->
                if (!r.isSuccessful) return@runInterruptible null
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(r.body.bytes()))) { d, info, _ ->
                    d.setTargetSampleSize((minOf(info.size.width, info.size.height) / PX).coerceAtLeast(1))
                }.asImageBitmap().also { seen.put(file(url), it) }
            }
        } catch (_: IOException) {
            null
        }
    }
}
