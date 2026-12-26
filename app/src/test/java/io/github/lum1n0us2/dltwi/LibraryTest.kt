package io.github.lum1n0us2.dltwi

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore.MediaColumns
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

class TestDownloads : ContentProvider() {
    val calls = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var next = 1
    val file get() = File(context!!.cacheDir, "transfer-1")

    override fun onCreate() = true
    override fun getType(uri: Uri) = "video/mp4"
    @Synchronized override fun insert(uri: Uri, values: ContentValues?): Uri {
        assertEquals("Download/LumiTwiTake", values?.getAsString(MediaColumns.RELATIVE_PATH))
        assertEquals(1, values?.getAsInteger(MediaColumns.IS_PENDING))
        calls.add("pending")
        return Uri.withAppendedPath(uri, (next++).toString())
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(File(context!!.cacheDir, "transfer-${uri.lastPathSegment}"), ParcelFileDescriptor.MODE_WRITE_ONLY or
            ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        assertEquals(0, values?.getAsInteger(MediaColumns.IS_PENDING))
        calls.add("publish")
        return 1
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        File(context!!.cacheDir, "transfer-${uri.lastPathSegment}").delete()
        calls.add("discard")
        return 1
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryTest {
    @Test fun groupsAndFiltersOnlyLocalHistory() {
        val context = RuntimeEnvironment.getApplication()
        Library(context).use { library ->
            for (i in 0..3) {
                val author = if (i == 1) "aa" else "abc_x"
                library.record(Saved("${author}_${i + 10}_1.mp4",
                    Uri.parse("content://media/external/downloads/$i"), "video/mp4", 42, i.toLong()))
            }
            assertEquals(listOf("abc_x" to 3, "aa" to 1), library.frequentAuthors())
            assertTrue(library.hasFile("11", 1))
            assertFalse(library.hasFile("11", 2))
            assertFalse(library.hasFile("1", 1))
            assertEquals("Download/LumiTwiTake/abc_x", Folders.AUTHOR.path("abc_x_10_1", FileType.MP4))
            assertEquals("Download/LumiTwiTake/Photos", Folders.TYPE.path("abc_x_10_1", FileType.JPG))
            assertTrue(Folders.DATE.path("abc_x_10_1", FileType.JPG).startsWith("Download/LumiTwiTake/abc_x/"))
            assertEquals("Download/LumiTwiTake/X", Folders.AUTHOR.path("../_10_1", FileType.JPG))
        }
    }

    @Test fun upgradesV1RecordsOnceAndKeepsOrder() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
        prefs.edit().putString("files", """[
          {"uri":"content://media/external/downloads/2","name":"fox_7_1.mp4","mime":"video/mp4","size":10,"time":2},
          {"uri":"content://media/external/downloads/1","name":"a_b_4_1.jpg","mime":"image/jpeg","size":11,"time":1}
        ]""").commit()
        Library(context).use {
            val files = it.recent()
            assertEquals(listOf("fox", "a_b"), files.map { f -> f.author })
            assertEquals(listOf("7", "4"), files.map { f -> f.postId })
            assertTrue(files[0].video)
            assertFalse(files[1].video)
            it.forget(files[0])
        }
        assertFalse(prefs.contains("files"))
        Library(context).use { assertEquals("a_b", it.recent().single().author) }
    }

    @Test fun commitsOnlyCompleteDownloads() {
        val provider = Robolectric.buildContentProvider(TestDownloads::class.java).create("media").get()
        val library = Library(RuntimeEnvironment.getApplication())
        val data = ByteArray(64) { it.toByte() }
        val file = library.write("clip", FileType.MP4, data.inputStream(), 64, { false }) {}
        assertEquals(listOf("pending", "publish"), provider.calls)
        assertArrayEquals(data, provider.file.readBytes())
        assertEquals(64L, file.size)
        assertEquals("clip.mp4", file.name)
        assertThrows(IOException::class.java) {
            library.write("partial", FileType.MP4, data.inputStream(), 100, { false }) {}
        }
        assertThrows(CancellationException::class.java) {
            library.write("cancel", FileType.MP4, data.inputStream(), 64, { true }) {}
        }
        assertEquals(listOf("pending", "publish", "pending", "discard", "pending", "discard"), provider.calls)
        for (i in 1..25) library.record(file.copy(name = "$i.mp4",
            uri = Uri.parse("content://media/external/downloads/$i")))
        assertEquals(8, library.recent().size)
        assertEquals(25, library.recent(Int.MAX_VALUE).size)
        assertEquals("25.mp4", library.recent().first().name)
        library.clear()
        assertTrue(library.recent().isEmpty())
        assertArrayEquals(data, provider.file.readBytes())
        library.close()
    }
}
