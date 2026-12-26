package io.github.lum1n0us2.dltwi

import android.graphics.ImageDecoder
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.MediaController
import android.widget.VideoView
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Open only a local item selected in LumiTwiTake. No media address or account is needed. */
class ViewerActivity : ThemedActivity() {
    private lateinit var file: Saved
    private lateinit var stage: FrameLayout
    private val decoder = Executors.newSingleThreadExecutor()
    private var player: VideoView? = null
    private var resumeAt = 0
    private var shouldPlay = true
    private var visible = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val uri = intent.data?.takeIf { it.scheme == "content" } ?: return finish()
        val mime = intent.type?.takeIf { it.startsWith("video/") || it.startsWith("image/") } ?: return finish()
        file = Saved(intent.getStringExtra("fileName").orEmpty(), uri, mime, 0L, 0L)
        resumeAt = state?.getInt("position") ?: 0
        shouldPlay = state?.getBoolean("play") ?: true
        val layout = column().apply { setBackgroundColor(getColor(R.color.page)) }
        if (Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT < 35) window.setDecorFitsSystemWindows(false)
            layout.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        val top = layout.put(row())
        top.setPadding(dp(8), dp(4), dp(8), dp(4))
        top.put(action("닫기") { finish() }, width = dp(60))
        top.put(label(file.name, 14, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            gravity = Gravity.CENTER
        }, width = 0, weight = 1f)
        top.put(action("공유") { shareFile(file) }, width = dp(60))
        stage = layout.put(FrameLayout(this), height = 0, weight = 1f)
        layout.put(action("다른 앱으로 열기") { openExternally(file) })
        setContentView(layout)
        if (file.video) video() else photo()
    }

    private fun failed() {
        if (isFinishing || isDestroyed) return
        player?.stopPlayback()
        player = null
        stage.removeAllViews()
        val message = label("파일을 열 수 없어요. 다른 앱으로 열거나 다운로드 폴더를 확인하세요.", 16)
        message.setPadding(dp(24), 0, dp(24), 0)
        message.gravity = Gravity.CENTER
        stage.addView(message)
    }

    private fun video() {
        val view = VideoView(this)
        player = view
        stage.setBackgroundColor(android.graphics.Color.BLACK)
        stage.addView(view, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        view.setMediaController(MediaController(this).apply { setAnchorView(view) })
        view.setOnErrorListener { _, _, _ ->
            stage.setBackgroundColor(getColor(R.color.page))
            failed()
            true
        }
        view.setOnPreparedListener {
            if (resumeAt > 0) view.seekTo(resumeAt)
            if (visible && shouldPlay) view.start()
        }
        view.setOnCompletionListener { shouldPlay = false; resumeAt = 0 }
        view.setVideoURI(file.uri)
    }

    private fun photo() {
        val image = ImageView(this).apply {
            contentDescription = file.name
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        stage.addView(image)
        enableZoom(image)
        val limit = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
            .coerceIn(1440, 3072)
        decoder.execute {
            val bitmap = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, file.uri)) { d, info, _ ->
                    val (w, h) = info.size.let { it.width to it.height }
                    val factor = maxOf(w, h).toFloat() / limit
                    if (factor > 1f) d.setTargetSize((w / factor).roundToInt().coerceAtLeast(1),
                        (h / factor).roundToInt().coerceAtLeast(1))
                }
            }.getOrNull()
            runOnUiThread {
                if (!isDestroyed && !isFinishing) {
                    if (bitmap == null) failed() else image.setImageBitmap(bitmap)
                }
            }
        }
    }

    private fun enableZoom(image: ImageView) {
        fun move(scale: Float, x: Float, y: Float) {
            val bounds = image.drawable ?: return
            if (bounds.intrinsicWidth <= 0 || bounds.intrinsicHeight <= 0) return
            val fit = minOf(image.width.toFloat() / bounds.intrinsicWidth,
                image.height.toFloat() / bounds.intrinsicHeight)
            val dx = maxOf(0f, (bounds.intrinsicWidth * fit * scale - image.width) / 2)
            val dy = maxOf(0f, (bounds.intrinsicHeight * fit * scale - image.height) / 2)
            image.scaleX = scale
            image.scaleY = scale
            image.translationX = x.coerceIn(-dx, dx)
            image.translationY = y.coerceIn(-dy, dy)
        }
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val scale = (image.scaleX * detector.scaleFactor).coerceIn(1f, 5f)
                val ratio = scale / image.scaleX
                move(scale, image.translationX * ratio + (detector.focusX - stage.width / 2) * (1 - ratio),
                    image.translationY * ratio + (detector.focusY - stage.height / 2) * (1 - ratio))
                return true
            }
        })
        stage.setOnClickListener { move(if (image.scaleX > 1f) 1f else 2.5f, 0f, 0f) }
        stage.contentDescription = "사진 확대 또는 축소"
        val pan = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onDoubleTap(e: MotionEvent) = stage.performClick()
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean {
                if (!pinch.isInProgress) move(image.scaleX, image.translationX - dx, image.translationY - dy)
                return true
            }
        })
        stage.setOnTouchListener { _, event ->
            pinch.onTouchEvent(event)
            pan.onTouchEvent(event)
            true
        }
    }

    override fun onResume() {
        super.onResume()
        visible = true
        if (shouldPlay) player?.start()
    }

    override fun onPause() {
        visible = false
        player?.let {
            shouldPlay = it.isPlaying
            resumeAt = it.currentPosition.coerceAtLeast(0)
            it.pause()
        }
        super.onPause()
    }

    override fun onSaveInstanceState(out: Bundle) {
        val playing = player
        out.putInt("position", if (visible && playing != null) playing.currentPosition else resumeAt)
        out.putBoolean("play", if (visible && playing != null) playing.isPlaying else shouldPlay)
        super.onSaveInstanceState(out)
    }

    override fun onDestroy() {
        player?.stopPlayback()
        decoder.shutdownNow()
        super.onDestroy()
    }
}
