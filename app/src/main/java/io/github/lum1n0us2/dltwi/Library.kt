package io.github.lum1n0us2.dltwi

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

data class Choice(val number: Int, val photo: Boolean, val format: Format)
data class Batch(val id: String, val author: String, val files: List<Choice>)
data class Saved(val name: String, val uri: Uri, val mime: String, val size: Long, val time: Long)

class Library(private val context: Context) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    fun recent(): List<Saved> {
        val data = JSONArray(prefs.getString("files", "[]"))
        return (0 until data.length()).map { i ->
            val item = data.getJSONObject(i)
            Saved(item.getString("name"), Uri.parse(item.getString("uri")),
                item.getString("mime"), item.getLong("size"), item.getLong("time"))
        }
    }

    fun clear() = prefs.edit().remove("files").apply()

    fun record(saved: Saved) {
        val array = JSONArray()
        for (entry in (listOf(saved) + recent()).take(20)) {
            array.put(JSONObject().put("name", entry.name).put("uri", entry.uri.toString())
                .put("mime", entry.mime).put("size", entry.size).put("time", entry.time))
        }
        prefs.edit().putString("files", array.toString()).apply()
    }

    fun write(
        name: String, type: FileType, input: InputStream, size: Long,
        cancelled: () -> Boolean, progress: (Long) -> Unit
    ): Saved {
        val resolver = context.contentResolver
        val filename = "$name." + type.ext
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, filename)
            put(MediaColumns.MIME_TYPE, type.mime)
            put(MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/dlTwi")
            put(MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create download")
        try {
            val total = resolver.openOutputStream(uri)?.use {
                copyMedia(input, it, size, cancelled, progress)
            } ?: throw IOException("Cannot open download")
            if (cancelled()) throw CancellationException()
            val done = ContentValues().apply { put(MediaColumns.IS_PENDING, 0) }
            if (resolver.update(uri, done, null, null) != 1) throw IOException("Cannot publish download")
            return Saved(filename, uri, type.mime, total, System.currentTimeMillis())
        } catch (failure: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw failure
        }
    }
}
