package io.github.lum1n0us2.dltwi

import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentResolver
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.os.CancellationSignal
import android.util.Size
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowContentResolver
import org.robolectric.shadows.ShadowMediaMetadataRetriever
import org.robolectric.shadows.util.DataSource
import java.io.File
import java.time.Duration

@Implements(ContentResolver::class)
class TestThumbnailResolver : ShadowContentResolver() {
    @Implementation(minSdk = 29)
    fun loadThumbnail(uri: Uri, size: Size, signal: CancellationSignal?): Bitmap {
        signal?.throwIfCanceled()
        if (uri.authority == "test.downloads") throw java.io.FileNotFoundException()
        val index = uri.lastPathSegment!!.toInt() % 8
        val folder = System.getProperty("dltwi.gallery")
        if (folder != null) return BitmapFactory.decodeFile(File(folder, "$index.jpg").path)!!
        return Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w375dp-h812dp-mdpi", shadows = [TestThumbnailResolver::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    @After fun closeLibrary() {
        (org.robolectric.RuntimeEnvironment.getApplication() as DlTwi).library.close()
    }
    private lateinit var activity: MainActivity
    private var gallery: Activity? = null
    private val root get() = (gallery ?: activity).findViewById<ViewGroup>(android.R.id.content)
    private val main get() = shadowOf(Looper.getMainLooper())
    private fun views(node: View = root): List<View> {
        if (node.visibility != View.VISIBLE) return emptyList()
        val all = mutableListOf(node)
        if (node is ViewGroup) for (i in 0 until node.childCount) all.addAll(views(node.getChildAt(i)))
        return all
    }

    private fun text(copy: String) = views().filterIsInstance<TextView>().first { it.text.toString() == copy }
    private fun click(copy: String) = assertTrue(text(copy).performClick())
    private fun awaitView(check: () -> Boolean) {
        repeat(260) {
            main.idleFor(Duration.ofMillis(20))
            if (check()) return
            Thread.sleep(20)
        }
        assertTrue("Views did not finish loading", check())
    }

    private fun waitForPhotos() {
        if (System.getProperty("dltwi.gallery") != null) {
            awaitView {
                val thumbnails = views().filterIsInstance<GalleryTile>()
                thumbnails.isNotEmpty() && thumbnails.all { (it.getChildAt(0) as ImageView).drawable != null &&
                    !it.contentDescription.contains("미리보기 없음") }
            }
        }
    }

    private fun seed() {
        val library = (org.robolectric.RuntimeEnvironment.getApplication() as DlTwi).library
        for (i in 31 downTo 0) {
            val video = i % 3 == 0
            val ext = if (video) "mp4" else "jpg"
            library.record(Saved("example_${i + 10}_1.$ext",
                Uri.parse("content://media/external/downloads/$i"),
                if (video) "video/mp4" else "image/jpeg", 1024L, 1000L))
        }
    }

    @Test fun readsLocalFallbacksWhenNoThumbnailExists() {
        val app = org.robolectric.RuntimeEnvironment.getApplication()
        val thumbs = Thumbnails(app)
        val preview = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val photo = File(app.cacheDir, "local.jpg")
        photo.outputStream().use { assertTrue(preview.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
        val image = Saved("local.jpg", Uri.parse("content://test.downloads/1"), "image/jpeg", photo.length(), 0)
        val video = Saved("local.mp4", Uri.parse("content://test.downloads/2"), "video/mp4", 1, 0)
        try {
            // Robolectric supports ImageDecoder streams but not native Android file descriptors.
            shadowOf(app.contentResolver).registerInputStreamSupplier(image.uri) { photo.readBytes().inputStream() }
            val bitmap = thumbs.read(image, 160)!!
            assertEquals(160, bitmap.width)
            assertEquals(90, bitmap.height)
            val data = DataSource.toDataSource(app, video.uri)
            ShadowMediaMetadataRetriever.addScaledFrame(data, -1L, 320, 320, preview)
            assertEquals(preview, thumbs.read(video, 320))
        } finally {
            thumbs.close()
        }
    }

    @Test fun recentGalleryAndAllFiles() {
        seed()
        val home = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = home.get()
        waitForPhotos()
        draw("recent")
        val tiles = views().filterIsInstance<GalleryTile>()
        assertEquals(9, tiles.size)
        assertTrue(tiles[0].width > tiles[1].width * 3)
        assertTrue(tiles[1].height == tiles[1].width)
        assertEquals(tiles[1].top, tiles[4].top)
        assertTrue(tiles[1].contentDescription.startsWith("동영상"))
        assertTrue(tiles[2].contentDescription.startsWith("사진"))
        click("링크 추가")
        text("미디어 찾기")
        click("접기")
        views().first { it.contentDescription == "파일 공유" }.performClick()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity.action)
        views().first { it.contentDescription == "파일 정보와 작업" }.performClick()
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 2, 2)
        main.idle()
        assertEquals("https://x.com/i/status/10", shadowOf(activity).nextStartedActivity.dataString)
        tiles.last().performClick()
        assertEquals("7", shadowOf(activity).nextStartedActivity.data!!.lastPathSegment)
        click("최근 다운로드")
        assertEquals(GalleryActivity::class.java.name, shadowOf(activity).nextStartedActivity.component!!.className)
        home.pause().stop()
        val full = Robolectric.buildActivity(GalleryActivity::class.java).setup()
        gallery = full.get()
        val grid = views().filterIsInstance<GridView>().single()
        awaitView { grid.count == 32 && grid.childCount > 0 }
        waitForPhotos()
        draw("all-files")
        click("동영상")
        main.idleFor(Duration.ofMillis(1300))
        assertEquals(11, grid.count)
        text("11개")
        waitForPhotos()
        draw("movies")
        click("사진")
        main.idleFor(Duration.ofMillis(1300))
        assertEquals(21, grid.count)
        grid.performItemClick(grid.getChildAt(0), 0, 0L)
        assertEquals("1", shadowOf(full.get()).nextStartedActivity.data!!.lastPathSegment)
        grid.onItemLongClickListener!!.onItemLongClick(grid, grid.getChildAt(0), 0, 0L)
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 3, 3)
        main.idle()
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        awaitView { grid.count == 20 }
        click("전체")
        assertEquals(31, grid.count)
        click("닫기")
        assertTrue(full.get().isFinishing)
        full.pause().stop().destroy()
        home.destroy()
    }

    @Test @Config(qualifiers = "ko-rKR-w320dp-h640dp-night-mdpi")
    fun galleryWithSharedLinkOnSmallScreen() {
        seed()
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, clip)
        val home = Robolectric.buildActivity(MainActivity::class.java, shared).setup()
        activity = home.get()
        assertEquals("https://x.com/i/status/123", views().filterIsInstance<EditText>().single().text.toString())
        click("접기")
        waitForPhotos()
        draw("recent-dark")
        home.pause().stop().destroy()
    }

    private fun draw(name: String) {
        main.idleFor(Duration.ofMillis(60))
        val width = root.width
        assertTrue("Missing layout", width > 0)
        for (child in views().drop(1)) {
            val parent = child.parent as View
            assertTrue("Clipped ${child.javaClass.simpleName} at ${child.right}/${parent.width}",
                child.left >= 0 && child.right <= parent.width)
        }
        val canvas = Bitmap.createBitmap(width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(canvas))
        System.getProperty("dltwi.shots")?.let {
            File(it, "$name.png").outputStream().use { out -> canvas.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    private val clip = "https://twitter.com/Example/status/123?ref=abc"
    private val sample = Post("123", "example", listOf(
        Item(1, false, null, listOf(Format("https://video.twimg.com/a.mp4", "1280 × 720"),
            Format("https://video.twimg.com/b.mp4", "640 × 360")), 67),
        Item(2, true, null, listOf(Format("https://pbs.twimg.com/media/x.jpg", "960 × 640")), 0)
    ))

    @Test fun reducedMotion() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        val scale = ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
        try {
            scale.invoke(null, 0f)
            assertFalse(ValueAnimator.areAnimatorsEnabled())
            val button = SaveButton(activity)
            activity.setContentView(button)
            button.idle(1)
            button.show(Progress(.5f, "50%", "1/1"))
            button.complete()
            assertTrue(button.isDone())
            main.idleFor(Duration.ofMillis(1700))
            assertFalse(button.isDone())
        } finally {
            scale.invoke(null, 1f)
            controller.pause().stop().destroy()
        }
    }

    @Test fun formAndDownload() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        activity.resolve = { sample }
        val field = views().filterIsInstance<EditText>().single()
        draw("empty")
        click("사용법")
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertFalse(dialog.isShowing)
        click("미디어 찾기")
        text("X의 공개 게시물 링크를 입력해 주세요.")
        assertTrue(field.isFocused)
        draw("error")
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("post", clip))
        click("붙여넣기")
        assertEquals("https://x.com/i/status/123", field.text.toString())
        click("지우기")
        assertEquals("", field.text.toString())
        click("붙여넣기")
        click("미디어 찾기")
        click("조회 취소")
        click("미디어 찾기")
        val button = text("조회 취소")
        for (i in 1..100) {
            main.idle()
            if (button.visibility == View.GONE) break
            Thread.sleep(10)
        }
        draw("choice")
        click("1280 × 720  ▾")
        val options = ShadowAlertDialog.getLatestAlertDialog()
        options.listView.performItemClick(null, 1, 1L)
        main.idle()
        text("640 × 360  ▾")
        val checks = views().filterIsInstance<MediaCheck>()
        val save = views().filterIsInstance<SaveButton>().single()
        checks.forEach { it.performClick() }
        assertFalse(save.isEnabled)
        checks.first().performClick()
        assertTrue(save.isEnabled)
        save.performClick()
        assertEquals("640 × 360", Transfers.batch!!.files.single().format.resolution)
        Transfers.show(Progress(.42f, "42%", "1/1"))
        draw("progress")
        save.performClick()
        assertTrue(Transfers.cancelled.get())
        Transfers.finish(Outcome("취소", false))
        save.performClick()
        (activity.application as DlTwi).library.record(Saved("clip.mp4", Uri.parse("content://media/external/downloads/1"),
            "video/mp4", 1000L, 0L))
        Transfers.finish(Outcome("완료", true))
        assertTrue(save.isDone())
        save.performClick()
        assertEquals(Intent.ACTION_VIEW, shadowOf(activity).nextStartedActivity.action)
        main.idleFor(Duration.ofSeconds(4))
        assertFalse(save.isDone())
        views().filterIsInstance<GalleryTile>().last().performClick()
        assertEquals(Intent.ACTION_VIEW, shadowOf(activity).nextStartedActivity.action)
        click("다운로드 폴더")
        assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, shadowOf(activity).nextStartedActivity.action)
        click("기록 지우기")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        main.idle()
        assertEquals(1, (activity.application as DlTwi).library.recent().size)
        click("기록 지우기")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertTrue((activity.application as DlTwi).library.recent().isEmpty())
        controller.pause().stop().destroy()
    }

    @Test @Config(qualifiers = "ko-rKR-w320dp-h640dp-night-mdpi")
    fun narrowDarkShareAndKeyboard() {
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "본문 $clip")
        val controller = Robolectric.buildActivity(MainActivity::class.java, shared).setup()
        activity = controller.get()
        val field = views().filterIsInstance<EditText>().single()
        assertEquals("https://x.com/i/status/123", field.text.toString())
        draw("share-dark")
        val clear = text("지우기")
        assertTrue(clear.requestFocusFromTouch())
        assertTrue(clear.isFocused)
        draw("keyboard")
        clear.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        clear.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        main.idle()
        assertEquals("", field.text.toString())
        assertSame(text("미디어 찾기"), clear.focusSearch(View.FOCUS_FORWARD))
        controller.pause().stop().destroy()
    }
}
