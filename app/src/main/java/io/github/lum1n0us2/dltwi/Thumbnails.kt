package io.github.lum1n0us2.dltwi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.math.roundToInt

class Thumbnails(context: Context) {
    private val app = context.applicationContext
    private val workers = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val images = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private var closed = false

    fun load(file: Saved, wide: Boolean, accept: (Bitmap?) -> Unit): Future<*>? {
        val key = "${file.uri}:${file.time}:$wide"
        images.get(key)?.let { accept(it); return null }
        if (closed) return null
        val edge = if (wide) app.dp(420).coerceAtMost(1080) else app.dp(120).coerceAtMost(360)
        return workers.submit {
            val bitmap = runCatching { read(file, edge) }.getOrNull()
            if (!Thread.currentThread().isInterrupted) main.post {
                if (!closed) {
                    if (bitmap != null) images.put(key, bitmap)
                    accept(bitmap)
                }
            }
        }
    }

    internal fun read(file: Saved, edge: Int): Bitmap? {
        val resolver = app.contentResolver
        try {
            return resolver.loadThumbnail(file.uri, Size(edge, edge), null)
        } catch (_: Exception) {
            // Some providers can open a Downloads URI but cannot supply its thumbnail.
        }
        if (!file.video) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, file.uri)) { decoder, info, _ ->
                val ratio = minOf(1f, edge.toFloat() / maxOf(info.size.width, info.size.height))
                decoder.setTargetSize((info.size.width * ratio).roundToInt().coerceAtLeast(1),
                    (info.size.height * ratio).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }
        val video = MediaMetadataRetriever()
        try {
            video.setDataSource(app, file.uri)
            return video.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, edge, edge)
        } finally {
            video.release()
        }
    }

    fun close() {
        closed = true
        workers.shutdownNow()
        images.evictAll()
    }
}
