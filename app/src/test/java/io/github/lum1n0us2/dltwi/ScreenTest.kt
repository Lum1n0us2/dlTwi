package io.github.lum1n0us2.dltwi

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import java.io.File
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w375dp-h812dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenTest {
    private lateinit var activity: MainActivity
    private val root get() = activity.findViewById<ViewGroup>(android.R.id.content)
    private val main get() = shadowOf(Looper.getMainLooper())
    private fun views(node: View = root): List<View> {
        if (node.visibility != View.VISIBLE) return emptyList()
        val all = mutableListOf(node)
        if (node is ViewGroup) for (i in 0 until node.childCount) all.addAll(views(node.getChildAt(i)))
        return all
    }

    private fun text(copy: String) = views().filterIsInstance<TextView>().first { it.text.toString() == copy }
    private fun click(copy: String) = assertTrue(text(copy).performClick())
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
        Library(activity).record(Saved("clip.mp4", Uri.parse("content://media/external/downloads/1"),
            "video/mp4", 1000L, 0L))
        Transfers.finish(Outcome("완료", true))
        assertTrue(save.isDone())
        save.performClick()
        assertEquals(Intent.ACTION_VIEW, shadowOf(activity).nextStartedActivity.action)
        main.idleFor(Duration.ofSeconds(4))
        assertFalse(save.isDone())
        text("clip.mp4").let { (it.parent as View).performClick() }
        assertEquals(Intent.ACTION_VIEW, shadowOf(activity).nextStartedActivity.action)
        click("다운로드 폴더")
        assertEquals(DownloadManager.ACTION_VIEW_DOWNLOADS, shadowOf(activity).nextStartedActivity.action)
        click("기록 지우기")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        main.idle()
        assertEquals(1, Library(activity).recent().size)
        click("기록 지우기")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        main.idle()
        assertTrue(Library(activity).recent().isEmpty())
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
