package io.github.lum1n0us2.dltwi

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ClipboardManager
import android.content.ClipData
import android.graphics.Color
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.Toast
import java.util.concurrent.Future

class GalleryTile(
    private val host: Activity,
    private val thumbnails: Thumbnails,
    private val wide: Boolean = false
) : FrameLayout(host) {
    private var pending: Future<*>? = null
    private var current: Saved? = null
    private val photo = ImageView(host).apply {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    private val camera = ImageView(host).apply {
        setImageResource(R.drawable.video)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val pad = host.dp(3)
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            setColor(0x80000000.toInt())
            cornerRadius = host.dp(6).toFloat()
        }
    }
    private val caption = if (wide) host.label("", 15, bold = true).apply {
        setTextColor(Color.WHITE)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    } else null
    private val radius = if (wide) 14 else 10
    private val corners = Path()
    private val check = ImageView(host).apply {
        setImageResource(R.drawable.file_selected)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    fun mark(selected: Boolean) {
        isActivated = selected
        check.visibility = if (selected) VISIBLE else GONE
        if (selected && check.parent == null) {
            addView(check, LayoutParams(host.dp(24), host.dp(24), Gravity.BOTTOM or Gravity.END).apply {
                bottomMargin = host.dp(4)
                marginEnd = bottomMargin
            })
        }
    }

    init {
        background = host.box(radius, R.color.line)
        clipToOutline = true
        addView(photo, LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val badge = host.dp(if (wide) 28 else 22)
        addView(camera, LayoutParams(badge, badge, Gravity.TOP or Gravity.END).apply {
            topMargin = host.dp(if (wide) 10 else 4)
            marginEnd = topMargin
        })
        foreground = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed),
                GradientDrawable().apply { setColor(0x44000000) })
            addState(intArrayOf(android.R.attr.state_activated), ring())
            addState(intArrayOf(android.R.attr.state_focused), ring())
            addState(intArrayOf(android.R.attr.state_hovered), ring())
        }
        if (caption != null) {
            val bar = host.row().apply {
                setPadding(host.dp(14), 0, host.dp(4), 0)
                setBackgroundColor(0xAF000000.toInt())
            }
            bar.put(caption, width = 0, weight = 1f)
            bar.put(tool(R.drawable.send_file, "파일 공유") { current?.let { host.shareFile(it) } },
                width = host.dp(48), height = host.dp(48))
            bar.put(tool(R.drawable.more, "파일 정보와 작업") { performLongClick() },
                width = host.dp(48), height = host.dp(48))
            addView(bar, LayoutParams(MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        }
    }

    private fun ring() = GradientDrawable().apply {
        setStroke(host.dp(3), host.getColor(R.color.accent))
        cornerRadius = host.dp(radius).toFloat()
    }

    private fun tool(icon: Int, description: String, action: () -> Unit) = ImageButton(host).apply {
        contentDescription = description
        setImageResource(icon)
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(0x55FFFFFF) })
            addState(intArrayOf(android.R.attr.state_focused), ring())
            addState(intArrayOf(android.R.attr.state_hovered), ring())
        }
        setOnClickListener { action() }
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        val height = if (wide) (width * .51f).toInt().coerceAtLeast(host.dp(148)) else width
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        corners.rewind()
        val r = host.dp(radius).toFloat()
        corners.addRoundRect(0f, 0f, w.toFloat(), h.toFloat(), r, r, Path.Direction.CW)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) return super.dispatchDraw(canvas)
        canvas.save()
        canvas.clipPath(corners)
        super.dispatchDraw(canvas)
        canvas.restore()
    }

    fun bind(file: Saved) {
        if (current == file) return
        pending?.cancel(false)
        current = file
        val type = if (file.video) "동영상" else "사진"
        contentDescription = "$type 열기, ${file.name}, " +
            DateFormat.format("MM.dd HH:mm", file.time)
        camera.visibility = if (file.video) VISIBLE else GONE
        caption?.text = file.author?.let { "@$it" } ?: file.name
        photo.setImageDrawable(null)
        pending = thumbnails.load(file, wide) { result ->
            if (current == file) {
                if (result == null) {
                    photo.scaleType = ImageView.ScaleType.CENTER
                    photo.setImageResource(android.R.drawable.ic_menu_gallery)
                    photo.setColorFilter(host.getColor(R.color.muted))
                    contentDescription = "$type 미리보기 없음, ${file.name} 열기"
                } else {
                    photo.clearColorFilter()
                    photo.scaleType = ImageView.ScaleType.CENTER_CROP
                    photo.setImageBitmap(result)
                }
            }
        }
    }
}

/** Same thumbnail loader as the optional grid. A row never keeps a full bitmap. */
class SavedRow(private val owner: Activity, thumbnails: Thumbnails) : android.widget.LinearLayout(owner) {
    private val art = GalleryTile(owner, thumbnails)
    private val title = owner.label("", 15, bold = true)
    private val detail = owner.label("", 13, R.color.muted)
    private val arrow = ImageView(owner)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(owner.dp(4), owner.dp(8), owner.dp(4), owner.dp(8))
        background = owner.states()
        art.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        put(art, width = owner.dp(56), height = owner.dp(56))
        put(owner.column().apply {
            put(title.apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE })
            put(detail.apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END }, top = 4)
        }, width = 0, weight = 1f, left = 12)
        put(arrow.apply {
            setImageResource(R.drawable.gallery_arrow)
            setColorFilter(owner.getColor(R.color.muted))
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, width = owner.dp(20), height = owner.dp(20), left = 8)
    }

    fun mark(selected: Boolean) {
        if (isActivated == selected) return
        isActivated = selected
        background = owner.states(surface = if (selected) R.color.soft else R.color.page)
        arrow.setImageResource(if (selected) R.drawable.file_selected else R.drawable.gallery_arrow)
        if (selected) arrow.clearColorFilter() else arrow.setColorFilter(owner.getColor(R.color.muted))
    }

    fun bind(file: Saved) {
        art.bind(file)
        title.text = file.author?.let { "@$it" } ?: file.name
        val type = if (file.video) "동영상" else "사진"
        val size = Formatter.formatShortFileSize(owner, file.size)
        val date = DateFormat.format("MM.dd HH:mm", file.time)
        detail.text = "$type  ·  $size  ·  $date"
        contentDescription = "$type 열기, ${file.name}, $date"
    }
}

private fun Activity.launchMedia(intent: Intent) {
    try {
        startActivity(intent)
    } catch (_: RuntimeException) {
        Toast.makeText(this, "파일이나 연결할 앱을 찾을 수 없어요.", Toast.LENGTH_LONG).show()
    }
}

fun Activity.openFile(file: Saved) {
    launchMedia(Intent(this, ViewerActivity::class.java).setAction(Intent.ACTION_VIEW)
        .setDataAndType(file.uri, file.mime).putExtra("fileName", file.name))
}

internal fun Activity.openExternally(file: Saved) {
    launchMedia(Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.mime)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}

internal fun Activity.shareFile(file: Saved) {
    val send = Intent(Intent.ACTION_SEND).setType(file.mime)
        .putExtra(Intent.EXTRA_STREAM, file.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    launchMedia(Intent.createChooser(send, "파일 공유"))
}

internal fun Activity.shareFiles(files: List<Saved>) {
    if (files.isEmpty()) return
    if (files.size == 1) return shareFile(files.first())
    val type = when {
        files.all { it.video } -> "video/*"
        files.none { it.video } -> "image/*"
        else -> "*/*"
    }
    val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType(type)
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files.map { it.uri }))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri("파일", files.first().uri).apply {
        files.drop(1).forEach { addItem(ClipData.Item(it.uri)) }
    }
    launchMedia(Intent.createChooser(send, "파일 공유"))
}

internal fun DlTwi.deleteSavedFile(file: Saved) {
    require(file.uri.scheme == "content" && file.uri.authority == "media")
    require(file.uri.pathSegments.let {
        it.size == 3 && it[1] == "downloads" && it[2].toLongOrNull() != null
    })
    check(contentResolver.delete(file.uri, null, null) == 1)
    library.forget(file)
}

fun Activity.fileOptions(file: Saved, changed: () -> Unit) {
    val options = linkedMapOf<String, () -> Unit>(
        "파일 열기" to { openFile(file) },
        "파일 공유" to { shareFile(file) }
    )
    file.postId?.let { id ->
        options["X에서 게시물 보기"] = { launchMedia(Intent(Intent.ACTION_VIEW, Uri.parse("https://x.com/i/status/$id"))) }
    }
    options["기록에서 빼기"] = {
        AlertDialog.Builder(this).setTitle("목록에서 이 파일을 뺄까요?")
            .setMessage("기기에 저장한 파일은 그대로 남아요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("빼기") { _, _ ->
                (application as DlTwi).library.forget(file)
                changed()
            }.show()
    }
    file.postId?.let { id ->
        options["게시물 링크 복사"] = {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(
                ClipData.newPlainText("X 게시물", "https://x.com/i/status/$id"))
            if (android.os.Build.VERSION.SDK_INT < 33)
                Toast.makeText(this, "링크를 복사했어요.", Toast.LENGTH_SHORT).show()
        }
        options["다시 받기"] = {
            launchMedia(Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://x.com/i/status/$id")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
    }
    options["기기에서 파일 삭제"] = {
        AlertDialog.Builder(this).setTitle("기기에서 파일을 삭제할까요?")
            .setMessage(file.name + "\n\n다운로드 기록과 실제 파일을 함께 지워요. 이 작업은 되돌릴 수 없어요.")
            .setNegativeButton("취소", null)
            .setPositiveButton("파일 삭제") { _, _ ->
                val app = application as DlTwi
                kotlin.concurrent.thread(name = "LumiTwiTake-remove") {
                    val deleted = runCatching { app.deleteSavedFile(file) }.isSuccess
                    runOnUiThread {
                        if (isDestroyed || isFinishing) return@runOnUiThread
                        if (deleted) changed() else Toast.makeText(this,
                            "삭제하지 못했어요. 다운로드 폴더에서 파일을 확인해 주세요.", Toast.LENGTH_LONG).show()
                    }
                }
            }.show()
    }
    options["다른 앱으로 열기"] = { openExternally(file) }
    val size = Formatter.formatShortFileSize(this, file.size)
    val date = DateFormat.format("yyyy.MM.dd HH:mm", file.time)
    AlertDialog.Builder(this).setTitle("${file.name}\n$size  ·  $date")
        .setItems(options.keys.toTypedArray()) { _, i -> options.values.elementAt(i).invoke() }
        .setNegativeButton("닫기", null).show()
}
