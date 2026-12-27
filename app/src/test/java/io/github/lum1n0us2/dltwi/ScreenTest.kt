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
        // Earlier gallery screenshot contains the eight landscape fixtures, never a device photo.
        val sheet = File("../docs/recent.png")
        if (System.getProperty("dltwi.gallery") == null && sheet.exists()) {
            val sample = BitmapFactory.decodeFile(sheet.path)
            // Exclude the old overlay and camera marks from the source image.
            if (index == 0) return Bitmap.createBitmap(sample, 55, 74, 220, 112)
            val edge = if (index == 3 || index == 6) 46 else 66
            return Bitmap.createBitmap(sample, 37 + (index % 4) * 78, 308 + (index / 4) * 78 + 71 - edge, edge, edge)
        }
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
        if (System.getProperty("dltwi.gallery") != null || File("../docs/recent.png").exists()) {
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
            val author = listOf("example", "landscape", "bluesky", "outdoor")[i % 4]
            library.record(Saved("${author}_${i + 10}_1.$ext",
                Uri.parse("content://media/external/downloads/$i"),
                if (video) "video/mp4" else "image/jpeg",
                (if (video) 16256000L else 652000L) + i * 65247L, 1787149200000L - 1572000L * i))
        }
    }

    @Test @Config(qualifiers = "ko-rKR-w320dp-h640dp-night-mdpi")
    fun xWebControlsDoNotReadLoginPage() {
        val start = Intent().putExtra("id", "42")
        val web = Robolectric.buildActivity(XWebActivity::class.java, start).setup()
        gallery = web.get()
        val view = views().filterIsInstance<android.webkit.WebView>().single()
        assertEquals("https://x.com/i/status/42", shadowOf(view).lastLoadedUrl)
        assertFalse(view.settings.allowContentAccess)
        assertFalse(view.settings.allowFileAccess)
        assertFalse(android.webkit.CookieManager.getInstance().acceptThirdPartyCookies(view))
        assertTrue(web.get().window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE != 0)
        click("로그인")
        assertEquals("https://x.com/i/flow/login", shadowOf(view).lastLoadedUrl)
        click("다시 찾기")
        text("로그인한 다음 원문 열기를 눌러 주세요.")
        assertNull(shadowOf(view).lastEvaluatedJavascript)
        view.webViewClient.doUpdateVisitedHistory(view, "https://x.com/home", false)
        assertEquals("https://x.com/i/status/42", shadowOf(view).lastLoadedUrl)
        click("닫기")
        web.pause().stop().destroy()
    }

    @Test fun accountAndPostShareWebViewStorageUntilLogout() {
        val auth = Robolectric.buildActivity(XWebActivity::class.java).setup()
        gallery = auth.get()
        val login = views().filterIsInstance<android.webkit.WebView>().single()
        val cookies = android.webkit.CookieManager.getInstance()
        assertEquals("https://x.com/home", shadowOf(login).lastLoadedUrl)
        assertTrue(cookies.acceptCookie())
        cookies.setCookie("https://x.com", "sample_locale=ko; Path=/; Max-Age=1200; Secure")
        assertTrue(cookies.hasCookies())
        main.idleFor(Duration.ofSeconds(2))
        assertNull(shadowOf(login).lastEvaluatedJavascript)
        click("닫기")
        auth.pause().stop().destroy()
        val post = Robolectric.buildActivity(XWebActivity::class.java, Intent().putExtra("id", "42")).setup()
        gallery = post.get()
        assertTrue(android.webkit.CookieManager.getInstance().hasCookies())
        val target = views().filterIsInstance<android.webkit.WebView>().single()
        assertEquals("https://x.com/i/status/42", shadowOf(target).lastLoadedUrl)
        post.pause().stop().destroy()
        val web = Robolectric.buildActivity(XWebActivity::class.java).setup()
        gallery = web.get()
        click("로그아웃")
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        main.idle()
        assertFalse(web.get().isFinishing)
        assertTrue(cookies.hasCookies())
        click("로그아웃")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertFalse(cookies.hasCookies())
        assertTrue(web.get().isFinishing)
        assertEquals(XWebActivity.CLEARED, shadowOf(web.get()).resultCode)
        web.pause().stop().destroy()
    }

    @Test fun profileChoiceNeverFallsBackToAnotherLogin() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        assertEquals(0, XProfiles.selected(context))
        assertThrows(IllegalArgumentException::class.java) { XProfiles.select(context, -1) }
        assertThrows(IllegalArgumentException::class.java) { XProfiles.select(context, 3) }
        if (!XProfiles.supported()) {
            context.getSharedPreferences("options", 0).edit().putInt("xProfile", 2).apply()
            assertThrows(IllegalArgumentException::class.java) { XProfiles.open(context) }
            XProfiles.select(context, 0)
            assertEquals(0, XProfiles.selected(context))
        }
    }

    @Test fun automaticScanRequiresStableVisibleMedia() {
        val start = Intent().putExtra("id", "42")
        val web = Robolectric.buildActivity(XWebActivity::class.java, start).setup()
        gallery = web.get()
        val view = views().filterIsInstance<android.webkit.WebView>().single()
        view.webViewClient.onPageFinished(view, "https://x.com/i/status/42")
        val body = """{"page":"https://x.com/alice/status/42","author":"alice","media":[
            {"type":"photo","url":"https://pbs.twimg.com/media/test?format=jpg&name=small"}]}"""
        main.idleFor(Duration.ofMillis(800))
        val first = shadowOf(view).lastEvaluatedJavascriptCallback
        first.onReceiveValue(body)
        assertFalse(web.get().isFinishing)
        main.idleFor(Duration.ofMillis(800))
        val next = shadowOf(view).lastEvaluatedJavascriptCallback
        assertNotSame(first, next)
        next.onReceiveValue(body)
        assertTrue(web.get().isFinishing)
        assertEquals(Activity.RESULT_OK, shadowOf(web.get()).resultCode)
        assertTrue(shadowOf(web.get()).resultIntent.getStringExtra("media")!!.contains("alice"))
        web.pause().stop().destroy()
    }

    private fun icon(label: String) {
        assertTrue(views().first { it.contentDescription == label }.performClick())
    }

    private fun option(label: String) {
        click("설정")
        val list = ShadowAlertDialog.getLatestAlertDialog().listView
        val index = (0 until list.count).first { list.getItemAtPosition(it).toString().startsWith(label) }
        list.performItemClick(null, index, index.toLong())
        main.idle()
    }

    @Test fun sameScreenForInputAndAccountLookup() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        activity.resolve = { null }
        val field = views().filterIsInstance<EditText>().single()
        assertTrue(views().none { it is android.widget.RadioButton })
        click("X 계정")
        val account = shadowOf(activity).nextStartedActivityForResult
        assertEquals(XWebActivity.ACCOUNT, account.requestCode)
        assertFalse(account.intent.hasExtra("id"))
        // Robolectric records startActivityForResult in two independent queues.
        assertTrue(account.intent.filterEquals(shadowOf(activity).nextStartedActivity))
        shadowOf(activity).receiveResult(account.intent, Activity.RESULT_CANCELED, Intent())
        field.setText("https://x.com/alice/status/42")
        draw("one-link")
        click("미디어 찾기")
        awaitView { views().any { it is android.webkit.WebView } }
        val view = views().filterIsInstance<android.webkit.WebView>().single()
        val layers = view.parent as ViewGroup
        assertEquals(0, layers.indexOfChild(view))
        assertTrue(layers.getChildAt(1).isOpaque)
        assertFalse(view.isFocusable)
        assertNull(shadowOf(activity).nextStartedActivity)
        assertEquals("https://x.com/alice/status/42", shadowOf(view).lastLoadedUrl)
        view.webViewClient.onPageFinished(view, "https://x.com/alice/status/42")
        val body = """{"page":"https://x.com/alice/status/42","author":"alice","media":[
            {"type":"video","url":"https://video.twimg.com/ext_tw_video/42/pu/vid/720x900/test.mp4"}]}"""
        repeat(2) {
            main.idleFor(Duration.ofMillis(800))
            shadowOf(view).lastEvaluatedJavascriptCallback.onReceiveValue(body)
        }
        awaitView { views().any { it is TextView && it.text.toString().contains("@alice") } }
        assertTrue(views().none { it is android.webkit.WebView })
        assertEquals(1, views().filterIsInstance<MediaCheck>().size)
        option("저장 폴더")
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 2, 2L)
        main.idle()
        assertEquals(Folders.AUTHOR, (activity.application as DlTwi).library.folders)
        option("테마")
        assertEquals(3, ShadowAlertDialog.getLatestAlertDialog().listView.count)
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        main.idle()
        controller.pause().stop().destroy()
    }

    @Test fun noExternalLookupWhenDisabledAndTimeoutReturnsToApp() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        var calls = 0
        activity.resolve = { calls++; sample }
        option("공개 글 외부 조회")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        val field = views().filterIsInstance<EditText>().single()
        field.setText(clip)
        click("미디어 찾기")
        main.idle()
        assertTrue(views().any { it is android.webkit.WebView })
        main.idleFor(Duration.ofSeconds(14))
        assertEquals(0, calls)
        assertTrue(views().none { it is android.webkit.WebView })
        assertNull(shadowOf(activity).nextStartedActivity)
        text("다시 찾기")
        text("X에서 게시물을 확인하지 못했어요. 원문에서 직접 확인을 눌러 주세요.")
        draw("session-timeout")
        click("원문에서 직접 확인")
        val intent = shadowOf(activity).nextStartedActivityForResult
        assertEquals("123", intent.intent.getStringExtra("id"))
        assertEquals(XWebActivity.POST, intent.requestCode)
        controller.pause().stop().destroy()
    }

    @Test @Config(qualifiers = "ko-rKR-w320dp-h640dp-mdpi")
    fun mediaWarningOffersOriginalInsteadOfLoginTimeout() {
        val home = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = home.get()
        activity.getSharedPreferences("options", 0).edit().putBoolean("publicMedia", false).apply()
        val link = "https://x.com/alice/status/42"
        views().filterIsInstance<EditText>().single().setText(link)
        click("미디어 찾기")
        main.idle()
        val web = views().filterIsInstance<android.webkit.WebView>().single()
        web.webViewClient.onPageFinished(web, link)
        repeat(3) {
            main.idleFor(Duration.ofMillis(800))
            shadowOf(web).lastEvaluatedJavascriptCallback.onReceiveValue(
                """{"page":"$link","state":"warning","media":[]}""")
        }
        main.idleFor(Duration.ofMillis(100))
        val message = views().filterIsInstance<TextView>().single { it.text.startsWith("X에서 미디어를") }
        val open = text("원문에서 직접 확인")
        val a = IntArray(2)
        val b = IntArray(2)
        message.getLocationInWindow(a)
        open.getLocationInWindow(b)
        draw("warning")
        val gap = b[1] - a[1] - message.height
        assertTrue("gap=$gap text=${a[1]}+${message.height} parent=${(message.parent as View).height} top=${message.top} " +
            "open=${b[1]} lines=${message.lineCount} layout=${message.layout.height}", gap >= activity.dp(12))
        assertTrue(message.lineCount >= 2)
        assertTrue(views().none { it is android.webkit.WebView })
        assertNull(shadowOf(activity).nextStartedActivity)
        click("원문에서 직접 확인")
        val intent = shadowOf(activity).nextStartedActivityForResult
        assertEquals(link, intent.intent.getStringExtra("url"))
        assertEquals("42", intent.intent.getStringExtra("id"))
        home.pause().stop().destroy()
    }

    @Test fun manualScanKeepsWatchingWhenVideoStartsLate() {
        val web = Robolectric.buildActivity(XWebActivity::class.java, Intent().putExtra("id", "42")).setup()
        gallery = web.get()
        val view = views().filterIsInstance<android.webkit.WebView>().single()
        view.webViewClient.onPageFinished(view, "https://x.com/i/status/42")
        fun body(n: Int) = """{"page":"https://x.com/alice/status/42","author":"alice",
            "media":[{"type":"video","duration":$n,"thumbnail_url":"https://pbs.twimg.com/ext_tw_video_thumb/123/pu/img/a.jpg"}]}"""
        click("다시 찾기")
        shadowOf(view).lastEvaluatedJavascriptCallback.onReceiveValue(body(0))
        assertFalse(web.get().isFinishing)
        val url = "https://video.twimg.com/ext_tw_video/123/pu/vid/avc1/720x720/clip.mp4"
        view.webViewClient.onLoadResource(view, url)
        repeat(2) { index ->
            main.idleFor(Duration.ofMillis(800))
            shadowOf(view).lastEvaluatedJavascriptCallback.onReceiveValue(body(10 + index))
        }
        assertTrue(web.get().isFinishing)
        val resolved = shadowOf(web.get()).resultIntent.getStringExtra("media")!!
        assertEquals(url, XPage.resolve("42", resolved).items.single().formats.single().url)
        web.pause().stop().destroy()
    }

    @Test fun shareGoesStraightToSelectionWithoutOpeningX() {
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, clip)
        val home = Robolectric.buildActivity(MainActivity::class.java, shared)
        activity = home.get()
        activity.resolve = { sample }
        home.setup()
        awaitView { views().any { it is SaveButton } }
        assertTrue(views().none { it is android.webkit.WebView })
        assertNull(shadowOf(activity).nextStartedActivity)
        click("전체 해제")
        assertFalse(views().filterIsInstance<SaveButton>().single().isEnabled)
        click("전체 선택")
        assertTrue(views().filterIsInstance<MediaCheck>().all { it.isChecked })
        home.pause().stop().destroy()
    }

    @Test fun optionalSharedMixedMediaThroughSaveService() {
        val directory = System.getProperty("dltwi.mixed")?.let(::File) ?: return
        directory.mkdirs()
        val provider = Robolectric.buildContentProvider(TestDownloads::class.java).create("media").get()
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "https://x.com/oshtru/status/1577855540407197696?s=20")
        val home = Robolectric.buildActivity(MainActivity::class.java, shared).setup()
        activity = home.get()
        fun waitFor(limit: Int, condition: () -> Boolean) {
            repeat(limit * 10) {
                main.idleFor(Duration.ofMillis(100))
                if (condition()) return
                Thread.sleep(100)
            }
            fail(views().filterIsInstance<TextView>().joinToString { it.text.toString() })
        }
        try {
            waitFor(30) { views().any { it is SaveButton } }
            assertNull(shadowOf(activity).nextStartedActivity)
            assertTrue(views().none { it is android.webkit.WebView })
            waitFor(22) { views().filterIsInstance<ImageView>().count {
                it.contentDescription?.endsWith("미리보기") == true && it.drawable != null
            } >= 2 }
            draw("mixed")
            activity.getSharedPreferences("options", 0).edit().putInt("parallel", 2).apply()
            views().filterIsInstance<SaveButton>().single().performClick()
            assertEquals(listOf(true, false), Transfers.batch!!.files.map { it.photo })
            val service = Robolectric.buildService(SaveService::class.java).create()
            service.get().onStartCommand(Intent(), 0, 1)
            waitFor(85) { Transfers.batch == null }
            assertEquals(listOf("pending", "pending", "publish", "publish"), provider.calls.sorted())
            val files = (activity.application as DlTwi).library.recent()
            assertEquals(listOf("image/jpeg", "video/mp4"), files.map { it.mime }.sorted())
            for (file in files) {
                val source = File(activity.cacheDir, "transfer-" + file.uri.lastPathSegment)
                assertEquals(file.size, source.length())
                source.copyTo(File(directory, file.name), overwrite = true)
            }
            service.destroy()
        } finally {
            home.pause().stop().destroy()
        }
    }

    @Test fun alreadySavedAsksBeforeDownloadingAgain() {
        seed()
        val home = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = home.get()
        activity.resolve = { sample.copy(id = "10", author = "example") }
        icon("링크 추가")
        views().filterIsInstance<EditText>().single().setText("https://x.com/example/status/10")
        click("미디어 찾기")
        awaitView { views().any { it is SaveButton } }
        views().filterIsInstance<SaveButton>().single().performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        assertNull(Transfers.batch)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        main.idle()
        assertEquals(listOf(2), Transfers.batch!!.files.map { it.number })
        Transfers.finish(Outcome("취소", false))
        home.pause().stop().destroy()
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
        assertEquals(8, views().filterIsInstance<SavedRow>().size)
        icon("격자 보기")
        main.idle()
        waitForPhotos()
        awaitView { views().any { it.contentDescription == "@example 저장 기록 8개 보기" } }
        draw("recent-grid")
        val tiles = views().filterIsInstance<GalleryTile>()
        assertEquals(9, tiles.size)
        assertTrue(tiles[0].width > tiles[1].width * 3)
        assertTrue(tiles[1].height == tiles[1].width)
        assertEquals(tiles[1].top, tiles[4].top)
        assertTrue(tiles[1].contentDescription.startsWith("동영상"))
        assertTrue(tiles[2].contentDescription.startsWith("사진"))
        icon("링크 추가")
        text("미디어 찾기")
        click("접기")
        views().first { it.contentDescription == "파일 공유" }.performClick()
        assertEquals(Intent.ACTION_CHOOSER, shadowOf(activity).nextStartedActivity.action)
        views().first { it.contentDescription == "파일 정보와 작업" }.performClick()
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 2, 2)
        main.idle()
        assertEquals("https://x.com/i/status/10", shadowOf(activity).nextStartedActivity.dataString)
        tiles.first().performLongClick()
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 4, 4)
        main.idle()
        val clipboard = activity.getSystemService(ClipboardManager::class.java)
        assertEquals("https://x.com/i/status/10", clipboard.primaryClip!!.getItemAt(0).text.toString())
        tiles.first().performLongClick()
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 6, 6)
        main.idle()
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        main.idle()
        assertEquals(32, (activity.application as DlTwi).library.recent(Int.MAX_VALUE).size)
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
        click("최신순  ▾")
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 1, 1)
        main.idleFor(Duration.ofMillis(1300))
        assertEquals("31", (grid.getItemAtPosition(0) as Saved).uri.lastPathSegment)
        click("오래된순  ▾")
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 0, 0)
        main.idleFor(Duration.ofMillis(1300))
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
        val opened = shadowOf(full.get()).nextStartedActivity
        assertEquals("1", opened.data!!.lastPathSegment)
        assertEquals(ViewerActivity::class.java.name, opened.component!!.className)
        grid.onItemLongClickListener!!.onItemLongClick(grid, grid.getChildAt(0), 0, 0L)
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 3, 3)
        main.idle()
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        awaitView { grid.count == 20 }
        click("전체")
        assertEquals(31, grid.count)
        icon("목록 보기")
        awaitView { grid.numColumns == 1 && grid.getChildAt(0) is SavedRow }
        draw("all-rows")
        click("닫기")
        assertTrue(full.get().isFinishing)
        full.pause().stop().destroy()
        home.destroy()
    }

    @Test @Config(qualifiers = "ko-rKR-w320dp-h640dp-night-mdpi")
    fun galleryWithSharedLinkOnSmallScreen() {
        seed()
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, clip)
        val home = Robolectric.buildActivity(MainActivity::class.java, shared)
        activity = home.get()
        activity.resolve = { sample }
        home.setup()
        assertEquals("https://x.com/Example/status/123", views().filterIsInstance<EditText>().single().text.toString())
        click("접기")
        waitForPhotos()
        draw("recent-dark")
        icon("격자 보기")
        draw("recent-grid-dark")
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
            File(it).mkdirs()
            File(it, "$name.png").outputStream().use { out -> canvas.compress(Bitmap.CompressFormat.PNG, 100, out) }
        }
    }

    private val clip = "https://twitter.com/Example/status/123?ref=abc"
    private val sample = Post("123", "example", listOf(
        Item(1, false, null, listOf(Format("https://video.twimg.com/a.mp4", "1280 × 720"),
            Format("https://video.twimg.com/b.mp4", "640 × 360")), 67),
        Item(2, true, null, listOf(Format("https://pbs.twimg.com/media/x.jpg", "960 × 640")), 0)
    ))

    @Test fun selectSeveralFilesAndRemoveOnlyTheirRecords() {
        seed()
        val full = Robolectric.buildActivity(GalleryActivity::class.java).setup()
        gallery = full.get()
        val grid = views().filterIsInstance<GridView>().single()
        awaitView { grid.count == 32 && grid.childCount > 2 }
        click("선택")
        grid.performItemClick(grid.getChildAt(0), 0, 0L)
        grid.performItemClick(grid.getChildAt(1), 1, 1L)
        text("2개 선택")
        click("선택 작업")
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 0, 0L)
        main.idle()
        val chooser = shadowOf(full.get()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND_MULTIPLE, send.action)
        assertEquals(2, send.clipData!!.itemCount)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        click("선택 작업")
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 2, 2L)
        main.idle()
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        main.idle()
        text("2개 선택")
        assertEquals(32, grid.count)
        click("선택 작업")
        ShadowAlertDialog.getLatestAlertDialog().listView.performItemClick(null, 1, 1L)
        main.idle()
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        awaitView { grid.count == 30 }
        assertEquals("2", (grid.getItemAtPosition(0) as Saved).uri.lastPathSegment)
        full.pause().stop().destroy()
    }

    @Test fun downloadLimitPersistsInSettings() {
        val home = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = home.get()
        option("동시 다운로드")
        val choices = ShadowAlertDialog.getLatestAlertDialog().listView
        assertEquals(0, choices.checkedItemPosition)
        choices.performItemClick(null, 1, 1)
        main.idle()
        assertEquals(2, activity.getSharedPreferences("options", 0).getInt("parallel", 1))
        home.pause().stop().destroy()
    }

    @Test fun fastSaveCanBeStoppedAndOnlyRunsOnce() {
        val home = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = home.get()
        activity.resolve = { sample }
        option("빠른 저장")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertTrue(activity.getSharedPreferences("options", android.content.Context.MODE_PRIVATE).getBoolean("quickSave", false))
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("X", clip))
        click("붙여넣기")
        awaitView { views().any { it is SaveButton } }
        click("빠른 저장 취소")
        main.idleFor(Duration.ofSeconds(4))
        assertNull(Transfers.batch)
        click("지우기")
        click("붙여넣기")
        awaitView { views().any { it is SaveButton } }
        main.idleFor(Duration.ofSeconds(4))
        assertEquals(2, Transfers.batch!!.files.size)
        Transfers.finish(Outcome("중지", false))
        home.pause().stop().destroy()
    }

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
        val pending = java.util.concurrent.CountDownLatch(1)
        activity.resolve = { pending.await(30, java.util.concurrent.TimeUnit.SECONDS); sample }
        val field = views().filterIsInstance<EditText>().single()
        draw("empty")
        option("사용법")
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertFalse(dialog.isShowing)
        click("미디어 찾기")
        text("X 게시물 링크를 입력해 주세요.")
        assertTrue(field.isFocused)
        draw("error")
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("post", clip))
        click("붙여넣기")
        assertEquals("https://x.com/Example/status/123", field.text.toString())
        click("지우기")
        assertEquals("", field.text.toString())
        click("붙여넣기")
        click("조회 취소")
        pending.countDown()
        val button = text("미디어 찾기")
        click("미디어 찾기")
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
        views().filterIsInstance<SavedRow>().last().performClick()
        assertEquals(Intent.ACTION_VIEW, shadowOf(activity).nextStartedActivity.action)
        option("다운로드 폴더")
        assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, shadowOf(activity).nextStartedActivity.action)
        option("기록 지우기")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        main.idle()
        assertEquals(1, (activity.application as DlTwi).library.recent().size)
        option("기록 지우기")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertTrue((activity.application as DlTwi).library.recent().isEmpty())
        controller.pause().stop().destroy()
    }

    @Test @Config(qualifiers = "ko-rKR-w320dp-h640dp-night-mdpi")
    fun narrowDarkShareAndKeyboard() {
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "본문 $clip")
        val controller = Robolectric.buildActivity(MainActivity::class.java, shared)
        activity = controller.get()
        val pending = java.util.concurrent.CountDownLatch(1)
        activity.resolve = { pending.await(15, java.util.concurrent.TimeUnit.SECONDS); sample }
        controller.setup()
        val field = views().filterIsInstance<EditText>().single()
        assertEquals("https://x.com/Example/status/123", field.text.toString())
        draw("share-dark")
        val clear = text("지우기")
        assertTrue(clear.requestFocusFromTouch())
        assertTrue(clear.isFocused)
        draw("keyboard")
        clear.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        clear.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        main.idle()
        pending.countDown()
        assertEquals("", field.text.toString())
        assertSame(text("미디어 찾기"), clear.focusSearch(View.FOCUS_FORWARD))
        controller.pause().stop().destroy()
    }
}
