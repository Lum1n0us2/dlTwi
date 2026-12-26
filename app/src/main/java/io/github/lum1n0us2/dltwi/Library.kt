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
import java.io.OutputStream
import java.time.LocalDate
import java.util.concurrent.CancellationException

data class Choice(val number: Int, val photo: Boolean, val format: Format, val cover: Boolean = false)
data class Batch(val id: String, val author: String, val files: List<Choice>)
enum class Folders(val title: String) {
    FLAT("한 폴더에 저장"), TYPE("사진과 동영상별"), AUTHOR("계정별"), DATE("계정과 날짜별");

    fun path(name: String, type: FileType): String {
        val user = name.removeSuffix("_cover").substringBeforeLast('_').substringBeforeLast('_')
            .takeIf { it.matches(Regex("[A-Za-z0-9_]{1,15}")) } ?: "X"
        return Environment.DIRECTORY_DOWNLOADS + "/LumiTwiTake" + when (this) {
            FLAT -> ""
            TYPE -> if (type == FileType.MP4) "/Videos" else "/Photos"
            AUTHOR -> "/" + user
            DATE -> "/" + user + "/" + LocalDate.now()
        }
    }
}
data class Saved(val name: String, val uri: Uri, val mime: String, val size: Long, val time: Long) {
    val video get() = mime.startsWith("video/")
    private val source by lazy { fileName.matchEntire(name) }
    companion object {
        private val fileName = Regex("""^([A-Za-z0-9_]{1,15})_([0-9]{1,20})_[1-4](?:_cover)?\.[a-zA-Z0-9]+$""")
    }
    val author get() = source?.groupValues?.get(1)?.takeUnless { it == "X" }
    val postId get() = source?.groupValues?.get(2)
}

class DlTwi : Application() {
    val library by lazy { Library(this) }
}

class Library(private val context: Context) : SQLiteOpenHelper(context, "history.db", null, 1) {
    private val legacy = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    var folders: Folders
        get() = Folders.entries.getOrNull(legacy.getInt("folders", 0)) ?: Folders.FLAT
        set(value) { legacy.edit().putInt("folders", value.ordinal).apply() }

    fun hasFile(id: String, number: Int, cover: Boolean = false): Boolean {
        val tail = "_${id}_${number}" + if (cover) "_cover." else "."
        return readableDatabase.rawQuery("SELECT 1 FROM saved WHERE instr(name, ?) > 0 LIMIT 1",
            arrayOf(tail)).use { it.moveToFirst() }
    }

    fun frequentAuthors(): List<Pair<String, Int>> = recent(256).mapNotNull { it.author }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8).map { it.key to it.value }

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
    ): Saved = publish(name, type, cancelled) { output ->
        copyMedia(input, output, size, cancelled, progress)
    }

    fun publish(name: String, type: FileType, cancelled: () -> Boolean, writeTo: (OutputStream) -> Long): Saved {
        val resolver = context.contentResolver
        val filename = "$name." + type.ext
        val values = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, filename)
            put(MediaColumns.MIME_TYPE, type.mime)
            put(MediaColumns.RELATIVE_PATH, folders.path(name, type))
            put(MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Cannot create download")
        try {
            val total = resolver.openOutputStream(uri)?.use(writeTo) ?: throw IOException("Cannot open download")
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
