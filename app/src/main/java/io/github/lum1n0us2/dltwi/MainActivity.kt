package io.github.lum1n0us2.dltwi

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import java.util.concurrent.Executors
import java.util.concurrent.Future

private class Screen {
    var post: Post? = null
    val selected = mutableSetOf<Int>()
    val formats = mutableMapOf<Int, Int>()
    var loading = false
    var covers = false
}

class MainActivity : ThemedActivity() {
    companion object { private const val GALLERY = 20 }
    internal var resolve: (String) -> Post? = { Lookup.publicPost(it) }
    private var job: Future<*>? = null
    private var reader: XReader? = null
    private var foreground = false
    private var quickId: String? = null
    private var quickAction: Runnable? = null
    private lateinit var host: FrameLayout
    private lateinit var add: ImageButton
    private lateinit var spinner: ProgressBar
    private val deadline = Runnable {
        failed(reader?.timeoutMessage ?: "미디어 조회 시간이 지났어요. 인터넷 연결을 확인하고 다시 찾아보세요.")
    }
    private val workers = Executors.newFixedThreadPool(4)
    private val library by lazy { (application as DlTwi).library }
    private val thumbnails by lazy { Thumbnails(this) }
    private lateinit var form: LinearLayout
    private lateinit var toggle: Button
    private var expanded = false
    private lateinit var screen: Screen
    private lateinit var page: LinearLayout
    private lateinit var link: EditText
    private lateinit var paste: Button
    private lateinit var find: Button
    private lateinit var status: TextView
    private lateinit var account: Button
    private val prefs by lazy { getSharedPreferences("options", MODE_PRIVATE) }
    private var pendingId: String? = null
    private lateinit var results: LinearLayout
    private lateinit var save: SaveButton
    private lateinit var history: LinearLayout
    private var request = 0
    private var busy = false
    private var lastSaved: Saved? = null
    private val observer: () -> Unit = { reflectTransfer() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (prefs.contains("viaX")) prefs.edit().remove("viaX").apply()
        screen = lastNonConfigurationInstance as? Screen ?: Screen()
        host = FrameLayout(this)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(getColor(R.color.page))
        }
        host.safeArea(ime = true)
        page = column().apply {
            val padding = dp(if (resources.configuration.screenWidthDp < 350) 16 else 20)
            setPadding(padding, dp(12), padding, dp(32))
            isFocusableInTouchMode = true
        }
        scroll.addView(page, FrameLayout.LayoutParams(
            minOf(dp(580), resources.displayMetrics.widthPixels), WRAP_CONTENT, Gravity.CENTER_HORIZONTAL
        ))
        scroll.addOnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
            val width = minOf(dp(580), view.width - view.paddingLeft - view.paddingRight)
            if (width > 0 && width != page.layoutParams.width) {
                page.layoutParams = page.layoutParams.apply { this.width = width }
            }
        }
        val content = column().apply { setBackgroundColor(getColor(R.color.page)) }
        content.put(scroll, height = 0, weight = 1f)
        content.put(navigation(0) { tab ->
            when (tab) {
                0 -> {
                    scroll.smoothScrollTo(0, 0)
                    if (!busy && !screen.loading && library.recent(1).isNotEmpty()) expand(false)
                }
                1 -> {
                    cancelQuick()
                    startActivityForResult(Intent(this, GalleryActivity::class.java), GALLERY)
                }
                2 -> options()
            }
        })
        host.addView(content)
        setContentView(host)
        buildForm()
        page.requestFocus()
        when {
            state != null -> {
                pendingId = state.getString("pendingId")
                expanded = state.getBoolean("expanded")
                val post = screen.post
                link.setText(state.getString("text").orEmpty())
                if (post != null) showPost(post, false)
                else if (state.getBoolean("looking")) message("조회가 중단됐어요. 미디어 찾기를 다시 눌러 주세요.")
            }
            intent.action == Intent.ACTION_SEND -> receive(intent)
        }
    }

    override fun onRetainNonConfigurationInstance(): Any = screen

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("text", link.text.toString())
        out.putBoolean("looking", screen.loading)
        out.putBoolean("expanded", expanded)
        out.putString("pendingId", pendingId)
        super.onSaveInstanceState(out)
    }

    override fun onStart() {
        super.onStart()
        Transfers.listener = observer
        reflectTransfer()
        showHistory()
    }

    override fun onStop() {
        if (Transfers.listener === observer) Transfers.listener = null
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        foreground = true
    }

    override fun onPause() {
        foreground = false
        cancelQuick()
        if (reader != null) failed("조회가 중단됐어요. 다시 찾기를 눌러 주세요.")
        super.onPause()
    }

    override fun onDestroy() {
        cancelQuick()
        stopLookup()
        thumbnails.close()
        workers.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_SEND) {
            setIntent(intent)
            receive(intent)
        }
    }

    private fun receive(shared: Intent) {
        if (Transfers.batch != null) {
            Toast.makeText(this, "저장 중이에요. 끝난 뒤 다시 공유해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        expand(true)
        val text = runCatching { shared.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(8192)?.toString() }.getOrNull()
        setLink(text)
        (page.parent as ScrollView).scrollTo(0, 0)
    }

    private fun setLink(text: String?) {
        val source = Links.canonical(text.orEmpty())
        if (source == null) {
            link.setText("")
            message("x.com 또는 twitter.com의 게시물 링크를 확인해 주세요.", true)
            return
        }
        link.setText(source)
        if (prefs.getBoolean("quickSave", false)) quickId = Links.id(source)
        lookup()
    }

    private fun buildForm() {
        val bar = page.put(row())
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.download)
            setColorFilter(getColor(R.color.accent))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        bar.put(icon, width = dp(26), height = dp(26))
        bar.put(label(getString(R.string.app_name), 17, bold = true).apply {
            setSingleLine()
            setAutoSizeTextTypeUniformWithConfiguration(12, 17, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }, width = 0, weight = 1f, left = 8)
        toggle = bar.put(action("접기") {
            if (screen.loading) resetResults()
            expand(false)
            hideKeyboard()
            page.requestFocus()
        }, width = WRAP_CONTENT)
        account = bar.put(action("X 계정") {
            cancelQuick()
            startActivityForResult(Intent(this, XWebActivity::class.java), XWebActivity.ACCOUNT)
        }, width = WRAP_CONTENT)
        add = ImageButton(this).apply {
            setImageResource(R.drawable.add)
            setColorFilter(getColor(R.color.on_accent))
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(getColor(R.color.ink)),
                box(28, R.color.accent), null)
            elevation = 0f
            contentDescription = "링크 추가"
            setOnClickListener {
                expand(true)
                (page.parent as ScrollView).scrollTo(0, 0)
                if (screen.post != null) link.setText("")
                link.requestFocus()
            }
        }
        host.addView(add, FrameLayout.LayoutParams(dp(56), dp(56), Gravity.END or Gravity.BOTTOM).apply {
            marginEnd = dp(20)
            bottomMargin = dp(72)
        })

        form = page.put(column())
        val title = form.put(label("X 게시물 링크", 26, bold = true), top = 24)
        title.isAccessibilityHeading = true
        val field = form.put(row(), top = 12)
        field.background = box(10, R.color.surface, R.color.line)
        field.setPadding(dp(14), dp(2), dp(4), dp(2))
        link = field.put(EditText(this).apply {
            id = View.generateViewId()
            isSaveEnabled = false
            hint = "https://x.com/…"
            setTextColor(getColor(R.color.ink))
            setHintTextColor(getColor(R.color.placeholder))
            setTextSize(15f)
            background = null
            setPadding(0, 0, dp(4), 0)
            minHeight = dp(44)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(8192))
            setSingleLine(true)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) { lookup(); true } else false
            }
            setOnFocusChangeListener { _, focused ->
                field.background = if (focused) box(10, R.color.page, R.color.accent, 2)
                    else box(10, R.color.surface, R.color.line)
            }
        }, width = 0, weight = 1f)
        title.labelFor = link.id
        paste = field.put(action("붙여넣기") {
            if (link.text.isNotEmpty()) {
                link.setText("")
            } else {
                val clip = getSystemService(ClipboardManager::class.java).primaryClip
                val first = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                setLink(first?.text?.take(8192)?.toString() ?: first?.uri?.toString())
            }
        }, width = WRAP_CONTENT)
        find = form.put(action("미디어 찾기", true) {
            cancelQuick()
            if (screen.loading) resetResults() else lookup()
        }, top = 12)
        // CENTER_VERTICAL adds a second offset for a top margin and clips the last line.
        val feedback = form.put(row().apply { gravity = Gravity.TOP })
        spinner = feedback.put(ProgressBar(this, null, android.R.attr.progressBarStyleSmall), top = 12,
            width = dp(20), height = dp(20))
        spinner.visibility = View.GONE
        status = feedback.put(label("", 14, R.color.muted), top = 12, width = 0, weight = 1f)
        // Use the system font's natural metrics, including taller Korean glyphs.
        status.setLineSpacing(dp(2).toFloat(), 1f)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status.visibility = View.GONE
        results = form.put(column())
        save = form.put(SaveButton(this), top = 12, height = dp(48))
        save.visibility = View.GONE
        save.setOnClickListener {
            cancelQuick()
            when {
                Transfers.batch != null -> Transfers.cancel()
                save.isDone() -> lastSaved?.let { openFile(it) }
                else -> startSaving()
            }
        }
        form.setPadding(0, 0, 0, dp(20))
        history = page.put(column(), top = 8)
        link.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                cancelQuick()
                paste.text = if (s.isNullOrEmpty()) "붙여넣기" else "지우기"
                resetResults()
            }
        })
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(link.windowToken, 0)
    }

    private fun message(copy: String, error: Boolean = false) {
        status.text = copy
        status.setTextColor(getColor(if (error) R.color.alert_text else R.color.muted))
        status.visibility = if (copy.isBlank()) View.GONE else View.VISIBLE
    }

    private fun stopLookup() {
        request++
        page.removeCallbacks(deadline)
        job?.cancel(true)
        job = null
        reader?.close()
        reader = null
        screen.loading = false
        spinner.visibility = View.GONE
        status.setPadding(0, 0, 0, 0)
        account.isEnabled = !busy
    }

    private fun resetResults() {
        stopLookup()
        screen.post = null
        results.removeAllViews()
        find.text = "미디어 찾기"
        find.visibility = if (Transfers.batch == null) View.VISIBLE else View.GONE
        if (Transfers.batch == null) {
            message("")
            save.visibility = View.GONE
        }
    }

    private fun lookup() {
        if (screen.loading || Transfers.batch != null || pendingId != null) return
        val id = Links.id(link.text.toString())
        if (id == null) {
            message("X 게시물 링크를 입력해 주세요.", true)
            link.requestFocus()
            return
        }
        hideKeyboard()
        page.requestFocus()
        startLookup()
        if (!prefs.getBoolean("publicMedia", true)) {
            val own = request
            page.post { if (own == request) readSession(id) }
            return
        }
        runLookup(id, allowSession = true) { resolve(id) }
    }

    private fun startLookup() {
        resetResults()
        screen.loading = true
        account.isEnabled = false
        find.text = "조회 취소"
        spinner.visibility = View.VISIBLE
        status.setPadding(dp(10), 0, 0, 0)
        message("사진과 동영상을 찾고 있어요.")
        page.postDelayed(deadline, 26000)
    }

    private fun runLookup(id: String, allowSession: Boolean = false, load: () -> Post?) {
        val own = request
        job = workers.submit {
            val response = runCatching(load)
            runOnUiThread {
                if (own != request || isDestroyed || isFinishing) return@runOnUiThread
                job = null
                val post = response.getOrNull()
                if (post != null && post.id == id && post.items.isNotEmpty()) {
                    stopLookup()
                    showPost(post, true)
                } else if (allowSession) {
                    readSession(id)
                } else {
                    failed((response.exceptionOrNull() as? LookupFailure)?.message
                        ?: "저장할 수 있는 사진이나 동영상을 찾지 못했어요.")
                }
            }
        }
    }

    // Only the requested X page can be rendered, behind the native lookup status.
    // Keep the reader alive only while this Activity is in the foreground.
    private fun readSession(id: String) {
        val url = Links.canonical(link.text.toString())
        if (!foreground || url == null || !XPage.matches(url, id)) {
            failed("조회가 중단됐어요. 다시 찾기를 눌러 주세요.")
            return
        }
        val session = runCatching { XProfiles.open(this) }.getOrElse {
            failed("Android 시스템 WebView를 업데이트한 뒤 다시 시도해 주세요.")
            return
        }
        message("내 X 계정으로 게시물을 확인하고 있어요.")
        val web = session.web
        web.isFocusable = false
        web.isFocusableInTouchMode = false
        web.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        web.isSaveEnabled = false
        // A transparent WebView can stop producing frames. The opaque native page above
        // this view already hides it and the reader never accepts input.
        web.setOnTouchListener { _, _ -> true }
        host.addView(web, 0)
        val own = request
        reader = XReader(session, id, url, { if (own == request) message(it) }, blocked = { reason ->
            page.post { if (own == request) failed(reason) }
        }) { media ->
            page.post {
                if (own == request) resolveSession(id, media)
            }
        }
        reader?.resume()
        web.loadUrl(url)
        page.removeCallbacks(deadline)
        page.postDelayed(deadline, 13000)
    }

    private fun resolveSession(id: String, media: String) {
        startLookup()
        runLookup(id) { XPage.resolve(id, media) }
    }

    private fun failed(reason: String) {
        cancelQuick()
        resetResults()
        message(reason, true)
        find.text = "다시 찾기"
        results.put(secondary("원문에서 직접 확인") {
            val url = Links.canonical(link.text.toString()) ?: return@secondary
            pendingId = Links.id(url)
            startActivityForResult(Intent(this, XWebActivity::class.java)
                .putExtra("id", pendingId).putExtra("url", url), XWebActivity.POST)
        }, top = 12)
        if (prefs.getBoolean("publicMedia", true)) results.put(action("공개 링크로 다시 조회") {
            val id = Links.id(link.text.toString()) ?: return@action
            AlertDialog.Builder(this).setTitle("공개 게시물인가요?")
                .setMessage("이 번호를 FxTwitter와 필요시 VxTwitter에 보내요. 비공개 글이라면 취소하세요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("이번만 조회") { _, _ ->
                    if (Links.id(link.text.toString()) == id) {
                        startLookup()
                        runLookup(id) { Lookup.resolve(id) }
                    }
                }.show()
        })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == GALLERY) {
            if (resultCode == GalleryActivity.SHOW_SETTINGS) options()
            return
        }
        if (requestCode == XWebActivity.ACCOUNT) {
            // Discard media resolved under the previous login, including after a switch on x.com.
            if (screen.post != null) resetResults()
            if (resultCode == XWebActivity.CLEARED) {
                resetResults()
                Toast.makeText(this, "이 앱에서 X 로그인 정보를 지웠어요.", Toast.LENGTH_SHORT).show()
            } else if (expanded && screen.post == null && Links.id(link.text.toString()) != null) {
                page.post { if (!isDestroyed && !isFinishing) lookup() }
            }
            return
        }
        if (requestCode != XWebActivity.POST) return
        val expected = pendingId
        pendingId = null
        if (resultCode != RESULT_OK || expected == null || expected != Links.id(link.text.toString())) return
        resolveSession(expected, data?.getStringExtra("media") ?: return)
    }

    private fun showPost(post: Post, fresh: Boolean) {
        screen.post = post
        if (fresh) {
            screen.selected.clear()
            screen.selected.addAll(post.items.map { it.number })
            screen.formats.clear()
            screen.covers = false
        }
        message("")
        find.visibility = View.GONE
        results.removeAllViews()
        val author = if (post.author.isEmpty()) "미디어" else "@${post.author}"
        val heading = results.put(row(), top = 12)
        heading.put(label("$author  ·  ${post.items.size}개", 17, bold = true), width = 0, weight = 1f)
        val checks = mutableListOf<MediaCheck>()
        val select = if (post.items.size > 1) heading.put(action("") {
            val all = checks.all { it.isChecked }
            checks.forEach { it.isChecked = !all }
        }, width = WRAP_CONTENT) else null
        fun selectionLabel() {
            select?.text = if (screen.selected.size == post.items.size) "전체 해제" else "전체 선택"
        }
        selectionLabel()
        post.items.forEach { item ->
            val line = results.put(row(), top = 10)
            val preview = line.put(ImageView(this).apply {
                setBackgroundColor(getColor(R.color.soft))
                scaleType = ImageView.ScaleType.CENTER_CROP
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) {
                        o.setRoundRect(0, 0, v.width, v.height, dp(10).toFloat())
                    }
                }
                contentDescription = "${item.number}번 미리보기"
            }, width = dp(72), height = dp(72))
            if (item.preview != null) loadThumbnail(item.preview, preview)
            val meta = line.put(column(), width = 0, weight = 1f, left = 12)
            val name = if (item.isPhoto) "사진" else "동영상"
            val seconds = item.durationSeconds
            val duration = if (seconds > 0) "  ·  %d:%02d".format(seconds / 60, seconds % 60) else ""
            val title = "$name ${item.number}$duration"
            meta.put(label(title, 15, bold = true))
            if (item.formats.size > 1) {
                val labels = item.formats.map(::formatLabel)
                val quality = meta.put(action(labels[screen.formats[item.number] ?: 0] + "  ▾") { })
                quality.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                quality.setPadding(0, 0, dp(4), 0)
                quality.setOnClickListener {
                    cancelQuick()
                    AlertDialog.Builder(this).setTitle("동영상 화질")
                        .setSingleChoiceItems(labels.toTypedArray(), screen.formats[item.number] ?: 0) { d, i ->
                            screen.formats[item.number] = i
                            quality.text = labels[i] + "  ▾"
                            d.dismiss()
                        }.setNegativeButton("닫기", null).show()
                }
            } else {
                val detail = item.formats.first().resolution.ifBlank { if (item.isPhoto) "원본" else "MP4" }
                meta.put(label(detail, 14, R.color.muted), top = 4)
            }
            val box = line.put(MediaCheck(this), width = dp(48), height = dp(48))
            checks.add(box)
            box.contentDescription = "$title 선택"
            box.isChecked = item.number in screen.selected
            box.setOnCheckedChangeListener { _, checked ->
                cancelQuick()
                if (checked) screen.selected.add(item.number) else screen.selected.remove(item.number)
                selectionLabel()
                save.idle(choices().size)
            }
            line.setOnClickListener { box.performClick() }
            results.rule(10)
        }
        if (post.items.any { !it.isPhoto && it.preview != null }) {
            val line = results.put(row(), top = 8)
            line.put(label("동영상 표지도 저장", 15), width = 0, weight = 1f)
            val check = line.put(MediaCheck(this), width = dp(48), height = dp(48))
            check.contentDescription = "동영상 표지도 저장"
            check.isChecked = screen.covers
            check.setOnCheckedChangeListener { _, value ->
                cancelQuick()
                screen.covers = value
                save.idle(choices().size)
            }
            line.setOnClickListener { check.performClick() }
        }
        results.put(label("저장한 파일은 기기 갤러리에도 표시될 수 있어요.", 13, R.color.muted), top = 10)
        save.visibility = View.VISIBLE
        save.idle(choices().size)
        if (fresh && foreground && quickId == post.id && prefs.getBoolean("quickSave", false)) {
            val cancel = results.put(action("빠른 저장 취소") { cancelQuick() })
            cancel.tag = "cancelQuick"
            message("3초 뒤에 선택한 파일을 저장해요.")
            quickAction = Runnable {
                if (foreground && screen.post === post && quickId == post.id && !busy) {
                    cancelQuick()
                    startSaving()
                }
            }.also { page.postDelayed(it, 3000) }
        }
    }

    private fun cancelQuick() {
        quickId = null
        quickAction?.let {
            page.removeCallbacks(it)
            results.findViewWithTag<View>("cancelQuick")?.let(results::removeView)
            message("")
        }
        quickAction = null
    }

    private fun formatLabel(format: Format): String = format.resolution.ifEmpty {
        if (format.bitrate > 0) "${format.bitrate / 1000} kbps" else "MP4"
    }

    private fun loadThumbnail(url: String, view: ImageView) {
        workers.execute {
            val image = runCatching {
                val bytes = Network.thumbnail(url)
                val opts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                    inSampleSize = 1
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                if (opts.outWidth !in 1..16384 || opts.outHeight !in 1..16384) return@execute
                while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 640) opts.inSampleSize *= 2
                opts.inJustDecodeBounds = false
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }.getOrNull()
            runOnUiThread {
                if (!isDestroyed && image != null) view.setImageBitmap(image)
            }
        }
    }

    private fun choices(): List<Choice> = buildList {
        for (item in screen.post?.items.orEmpty()) {
            if (item.number !in screen.selected) continue
            if (screen.covers && !item.isPhoto && item.preview != null)
                add(Choice(item.number, true, Format(item.preview, ""), cover = true))
            add(Choice(item.number, item.isPhoto, item.formats[screen.formats[item.number] ?: 0]))
        }
    }

    private fun startSaving() {
        val post = screen.post ?: return
        val files = choices()
        val batch = Batch(post.id, post.author, files)
        val duplicate = files.filter { library.hasFile(post.id, it.number, it.cover) }
        if (duplicate.isEmpty()) Transfers.start(this, batch)
        else {
            val remaining = files - duplicate.toSet()
            val dialog = AlertDialog.Builder(this).setTitle("저장 기록에 ${duplicate.size}개가 있어요")
                .setMessage("다시 저장하면 기존 파일을 유지하고 새 파일을 만들어요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("다시 저장") { _, _ -> Transfers.start(this, batch) }
            if (remaining.isNotEmpty()) dialog.setNeutralButton("새 파일만") { _, _ ->
                Transfers.start(this, batch.copy(files = remaining))
            }
            dialog.show()
        }
    }

    private fun reflectTransfer() {
        val progress = Transfers.progress
        if (progress != null) {
            if (!busy) {
                expand(true)
                toggle.visibility = View.GONE
                busy = true
                account.isEnabled = false
                results.visibility = View.GONE
                find.visibility = View.GONE
                link.isEnabled = false
                paste.isEnabled = false
                save.visibility = View.VISIBLE
                message("Download/LumiTwiTake에 저장 중")
            }
            save.show(progress)
            return
        }
        val outcome = Transfers.outcome
        if (!busy && outcome == null) return
        busy = false
        account.isEnabled = true
        results.visibility = View.VISIBLE
        link.isEnabled = true
        paste.isEnabled = true
        val hasPost = screen.post != null
        find.visibility = if (hasPost) View.GONE else View.VISIBLE
        save.visibility = if (hasPost) View.VISIBLE else View.GONE
        save.idle(choices().size)
        if (outcome != null) {
            expand(true)
            message(outcome.message, !outcome.success)
            if (hasPost && outcome.success) {
                lastSaved = library.recent().firstOrNull()
                if (lastSaved != null) save.complete()
            }
            Transfers.outcome = null
            showHistory()
        }
    }

    private fun help() {
        AlertDialog.Builder(this).setTitle("게시물 저장")
            .setMessage("X에서 공유 → LumiTwiTake를 누르거나 링크를 붙여넣으세요. 직접 입력했다면 미디어 찾기를 누르세요.\n\n저장할 파일과 화질을 고르세요. 저장 중 버튼을 누르면 취소돼요. 저장한 파일이 기기 갤러리에 표시될 수 있어요.\n\n로그인이 필요하면 X 계정에서 한 번 로그인해 주세요. 본인이 열람하고 저장할 권한이 있는 파일만 이용하세요.\n\nX에서 공개로 확인된 게시물은 번호만 FxTwitter와 필요시 VxTwitter에 보내요. 설정에서 자동 외부 조회를 끌 수 있어요.")
            .setPositiveButton("닫기", null).show()
    }

    private fun expand(show: Boolean) {
        if (!show) cancelQuick()
        expanded = show
        form.visibility = if (show) View.VISIBLE else View.GONE
        val hasFiles = library.recent(1).isNotEmpty()
        toggle.visibility = if (show && hasFiles && !busy) View.VISIBLE else View.GONE
        add.visibility = if (!show && hasFiles && !busy) View.VISIBLE else View.GONE
    }

    private fun showHistory() {
        history.removeAllViews()
        val files = library.recent()
        expand(expanded || files.isEmpty() || busy)
        if (files.isEmpty()) {
            history.rule()
            history.put(label("아직 저장한 파일이 없어요.", 16, bold = true), top = 24)
            history.put(label("X에서 공유 → LumiTwiTake를 선택하면 바로 찾을 수 있어요.", 14, R.color.muted), top = 6)
            return
        }
        fun tile(file: Saved, wide: Boolean) = GalleryTile(this, thumbnails, wide).apply {
            isFocusable = true
            bind(file)
            setOnClickListener { openFile(file) }
            setOnLongClickListener { fileOptions(file, ::showHistory); true }
        }
        history.put(tile(files.first(), true))
        val compact = prefs.getBoolean("grid", false)
        val heading = history.put(row(), top = 16)
        heading.put(action("최근 다운로드") {
            cancelQuick()
            startActivityForResult(Intent(this, GalleryActivity::class.java), GALLERY)
        }.apply {
            textSize = 15f
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(0, 0, dp(8), 0)
            setTextColor(getColor(R.color.ink))
            contentDescription = "최근 다운로드 전체 보기"
            setCompoundDrawablesRelativeWithIntrinsicBounds(null, null,
                getDrawable(R.drawable.gallery_arrow)!!.mutate().apply { setTint(getColor(R.color.muted)) }, null)
        }, width = 0, weight = 1f)
        heading.put(layoutToggle(compact) {
            prefs.edit().putBoolean("grid", !compact).apply()
            showHistory()
        }, width = dp(44), height = dp(44), left = 4)
        if (compact) {
            files.chunked(4).forEach { group ->
                val line = history.put(row(), top = 4)
                repeat(4) { index ->
                    val view = group.getOrNull(index)?.let { tile(it, false) } ?: Space(this)
                    line.put(view, width = 0, weight = 1f, left = if (index == 0) 0 else 4)
                }
            }
        } else {
            files.forEach { file ->
                history.rule()
                history.put(SavedRow(this, thumbnails).apply {
                    bind(file)
                    isFocusable = true
                    setOnClickListener { openFile(file) }
                    setOnLongClickListener { fileOptions(file, ::showHistory); true }
                })
            }
        }
        val frequent = history.put(column(), top = 24)
        workers.execute {
            val users = library.frequentAuthors()
            runOnUiThread {
                if (isDestroyed || frequent.parent == null || users.isEmpty()) return@runOnUiThread
                frequent.put(label("자주 저장한 계정", 15, bold = true).apply { isAccessibilityHeading = true })
                for ((user, count) in users) {
                    val entry = frequent.put(row(), top = 4)
                    entry.background = states()
                    entry.minimumHeight = dp(48)
                    entry.isFocusable = true
                    entry.contentDescription = "@$user 저장 기록 ${count}개 보기"
                    entry.put(label("@$user", 15).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    }, width = 0, weight = 1f)
                    entry.put(label("${count}개", 13, R.color.muted), width = WRAP_CONTENT, left = 8)
                    entry.put(ImageView(this).apply {
                        setImageResource(R.drawable.gallery_arrow)
                        setColorFilter(getColor(R.color.muted))
                    }, width = dp(20), height = dp(20), left = 8)
                    entry.setOnClickListener {
                        cancelQuick()
                        startActivityForResult(Intent(this, GalleryActivity::class.java).putExtra("author", user), GALLERY)
                    }
                    frequent.rule()
                }
            }
        }
        history.setPadding(0, 0, 0, dp(76))
    }

    private fun options() {
        cancelQuick()
        val automatic = prefs.getBoolean("publicMedia", true)
        val parallel = prefs.getInt("parallel", 1).coerceIn(1, 3)
        val rows = arrayOf("다운로드 폴더", "저장 폴더  ·  " + library.folders.title, "테마",
            "공개 글 외부 조회  ·  " + if (automatic) "켬" else "끔", "사용법", "기록 지우기",
            "빠른 저장  ·  " + if (prefs.getBoolean("quickSave", false)) "켬" else "끔",
            "동시 다운로드  ·  ${parallel}개")
        AlertDialog.Builder(this).setItems(rows) { _, index ->
            when (index) {
                0 -> launch(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS), "다운로드 폴더를 열 수 없어요.")
                1 -> AlertDialog.Builder(this).setTitle("Download/LumiTwiTake 폴더 구성")
                    .setSingleChoiceItems(Folders.entries.map { it.title }.toTypedArray(), library.folders.ordinal) { d, i ->
                        library.folders = Folders.entries[i]
                        d.dismiss()
                    }.setNegativeButton("취소", null).show()
                2 -> {
                    val current = prefs.getInt("theme", 0)
                    AlertDialog.Builder(this).setTitle("화면 테마")
                        .setSingleChoiceItems(arrayOf("시스템 설정", "밝게", "어둡게"), current) { d, i ->
                            d.dismiss()
                            if (current != i) {
                                prefs.edit().putInt("theme", i).apply()
                                recreate()
                            }
                        }.setNegativeButton("취소", null).show()
                }
                3 -> AlertDialog.Builder(this).setTitle("공개 글 외부 조회")
                    .setMessage("X에서 공개로 확인된 게시물의 번호를 FxTwitter와 필요시 VxTwitter에 보내요. 로그인 정보는 보내지 않아요. 끄면 앱의 X 계정으로만 확인해요.")
                    .setNegativeButton("취소", null)
                    .setPositiveButton(if (automatic) "끄기" else "켜기") { _, _ ->
                        if (screen.loading) resetResults()
                        prefs.edit().putBoolean("publicMedia", !automatic).apply()
                    }.show()
                4 -> help()
                7 -> AlertDialog.Builder(this).setTitle("한 번에 받을 파일 수")
                    .setSingleChoiceItems(arrayOf("1개씩", "2개씩", "3개씩"), parallel - 1) { dialog, index ->
                        prefs.edit().putInt("parallel", index + 1).apply()
                        dialog.dismiss()
                    }.setNegativeButton("취소", null).show()
                6 -> {
                    val enabled = prefs.getBoolean("quickSave", false)
                    AlertDialog.Builder(this).setTitle("빠른 저장")
                        .setMessage("앱의 붙여넣기나 공유로 받은 글은 파일을 찾은 뒤 3초 후에 저장해요. 파일 선택이나 화질을 바꾸면 자동 저장을 멈춰요. 기록과 겹치는 항목은 먼저 물어봐요.")
                        .setNegativeButton("취소", null)
                        .setPositiveButton(if (enabled) "끄기" else "켜기") { _, _ ->
                            cancelQuick()
                            prefs.edit().putBoolean("quickSave", !enabled).apply()
                        }.show()
                }
                5 -> AlertDialog.Builder(this).setTitle("저장 기록을 지울까요?")
                    .setMessage("다운로드한 파일은 기기에 남아요.")
                    .setNegativeButton("취소", null)
                    .setPositiveButton("지우기") { _, _ -> library.clear(); showHistory() }.show()
            }
        }.sheet("설정")
    }

    private fun launch(intent: Intent, error: String) {
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        }
    }
}
