package io.github.lum1n0us2.dltwi

import android.app.Application
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import org.json.JSONArray
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.CancellationException

data class Choice(val number: Int, val photo: Boolean, val format: Format)
data class Batch(val id: String, val author: String, val files: List<Choice>)
data class Saved(val name: String, val uri: Uri, val mime: String, val size: Long, val time: Long) {
    val video get() = mime.startsWith("video/")
    private val source by lazy {
        Regex("""^([A-Za-z0-9_]{1,15})_([0-9]{1,20})_[1-4]\.[a-zA-Z0-9]+$""").matchEntire(name)
    }
    val author get() = source?.groupValues?.get(1)?.takeUnless { it == "X" }
    val postId get() = source?.groupValues?.get(2)
}

class DlTwi : Application() {
    val library by lazy { Library(this) }
}

class Library(private val context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {
    private val legacy = context.getSharedPreferences("library", Context.MODE_PRIVATE)

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE saved (
            uri TEXT UNIQUE NOT NULL, name TEXT NOT NULL, mime TEXT NOT NULL,
            size INTEGER NOT NULL, time INTEGER NOT NULL)""")
        val data = runCatching { JSONArray(legacy.getString("files", "[]")) }.getOrNull() ?: return
        for (i in data.length() - 1 downTo 0) {
            val item = data.optJSONObject(i) ?: continue
            val uri = Uri.parse(item.optString("uri"))
            if (uri.scheme != "content" || uri.authority != "media") continue
            insert(db, Saved(item.optString("name"), uri, item.optString("mime"),
                item.optLong("size"), item.optLong("time")))
        }
    }

    override fun onOpen(db: SQLiteDatabase) {
        if (legacy.contains("files")) legacy.edit().remove("files").apply()
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private fun insert(db: SQLiteDatabase, file: Saved) {
        db.execSQL("INSERT OR REPLACE INTO saved (uri,name,mime,size,time) VALUES(?,?,?,?,?)",
            arrayOf<Any>(file.uri.toString(), file.name, file.mime, file.size, file.time))
    }

    fun record(saved: Saved) = insert(writableDatabase, saved)
    fun clear() = writableDatabase.delete("saved", null, null)
    fun forget(file: Saved) = writableDatabase.delete("saved", "uri=?", arrayOf(file.uri.toString()))

    fun recent(limit: Int = 8): List<Saved> = readableDatabase.query(
        "saved", arrayOf("name", "uri", "mime", "size", "time"), null, null, null, null,
        "rowid DESC", limit.toString()
    ).use { rows ->
        buildList {
            while (rows.moveToNext()) add(Saved(rows.getString(0), Uri.parse(rows.getString(1)),
                rows.getString(2), rows.getLong(3), rows.getLong(4)))
        }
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
