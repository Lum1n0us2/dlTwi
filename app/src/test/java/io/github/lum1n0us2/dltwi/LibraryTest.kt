package io.github.lum1n0us2.dltwi

import android.content.ContentProvider
import android.content.ContentValues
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
    val calls = mutableListOf<String>()
    val file by lazy { File(context!!.cacheDir, "transfer") }

    override fun onCreate() = true
    override fun getType(uri: Uri) = "video/mp4"
    override fun insert(uri: Uri, values: ContentValues?): Uri {
        assertEquals("Download/dlTwi", values?.getAsString(MediaColumns.RELATIVE_PATH))
        assertEquals(1, values?.getAsInteger(MediaColumns.IS_PENDING))
        calls.add("pending")
        return Uri.withAppendedPath(uri, "1")
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_WRITE_ONLY or
            ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE)

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
        assertEquals(0, values?.getAsInteger(MediaColumns.IS_PENDING))
        calls.add("publish")
        return 1
    }

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        calls.add("discard")
        return 1
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryTest {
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
        for (i in 1..25) library.record(file.copy(name = "$i.mp4"))
        assertEquals(20, library.recent().size)
        assertEquals("25.mp4", library.recent().first().name)
        library.clear()
        assertTrue(library.recent().isEmpty())
    }
}
