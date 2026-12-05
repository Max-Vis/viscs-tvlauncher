package dev.docklauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

object Images {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    suspend fun load(ctx: Context, uri: String, reqWidth: Int): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(uri)?.let { return@withContext it }
        try {
            val bytes = if (uri.startsWith("http")) Net.bytes(uri)
            else ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() } ?: return@withContext null
            decode(bytes, reqWidth)?.also { cache.put(uri, it) }
        } catch (_: Exception) {
            null
        }
    }

    fun decode(bytes: ByteArray, reqWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqWidth) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    /** Average perceived brightness, 0–100. */
    fun brightness(b: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(b, 48, 27, true)
        var sum = 0.0
        for (y in 0 until small.height) for (x in 0 until small.width) {
            val p = small.getPixel(x, y)
            sum += (0.2126 * Color.red(p) + 0.7152 * Color.green(p) + 0.0722 * Color.blue(p)) / 255.0
        }
        if (small != b) small.recycle()
        return (sum / (48 * 27) * 100).roundToInt()
    }
}
