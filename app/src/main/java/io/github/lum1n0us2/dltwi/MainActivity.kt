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

private class Screen {
    var post: Post? = null
    val selected = mutableSetOf<Int>()
    val formats = mutableMapOf<Int, Int>()
    var loading = false
    var covers = false
}

class MainActivity : ThemedActivity() {
    internal var resolve: (String) -> Post = { Lookup.resolve(it) }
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
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            setBackgroundColor(getColor(R.color.page))
        }
        if (Build.VERSION.SDK_INT >= 30) {
            if (Build.VERSION.SDK_INT < 35) window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or
                    WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        page = column().apply {
            val padding = dp(if (resources.configuration.screenWidthDp < 350) 16 else 24)
            setPadding(padding, dp(14), padding, dp(36))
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
        setContentView(scroll)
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

    override fun onDestroy() {
        request++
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
        expand(true)
        val text = runCatching { shared.getCharSequenceExtra(Intent.EXTRA_TEXT)?.take(8192)?.toString() }.getOrNull()
        setLink(text)
        (page.parent as ScrollView).scrollTo(0, 0)
    }

    private fun setLink(text: String?) {
        val id = Links.id(text.orEmpty())
        if (id == null) {
            message("x.com 또는 twitter.com의 게시물 링크를 확인해 주세요.", true)
            return
        }
        link.setText("https://x.com/i/status/$id")
        page.requestFocus()
        hideKeyboard()
    }

    private fun buildForm() {
        val bar = page.put(row())
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.download)
            setColorFilter(getColor(R.color.accent))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        bar.put(icon, width = dp(26), height = dp(26))
        bar.put(label("dlTwi", 23, bold = true), width = 0, weight = 1f, left = 5)
        toggle = bar.put(action("링크 추가") {
            expand(!expanded)
            if (!expanded) {
                hideKeyboard()
                page.requestFocus()
            }
        }, width = WRAP_CONTENT)
        account = bar.put(action("X 계정") {
            startActivityForResult(Intent(this, XWebActivity::class.java), XWebActivity.ACCOUNT)
        }, width = WRAP_CONTENT)
        bar.put(action("사용법") { help() }, width = WRAP_CONTENT)

        form = page.put(column())
        val title = form.put(label("X 게시물 링크", 26, bold = true), top = 28)
        title.isAccessibilityHeading = true
        val field = form.put(row(), top = 12)
        field.background = box(14, R.color.surface, R.color.edge)
        field.setPadding(dp(14), dp(5), dp(5), dp(5))
        link = field.put(EditText(this).apply {
            id = View.generateViewId()
            isSaveEnabled = false
            hint = "https://x.com/…"
            setTextColor(getColor(R.color.ink))
            setHintTextColor(getColor(R.color.muted))
            setTextSize(16f)
            background = null
            setPadding(0, 0, dp(4), 0)
            minHeight = dp(48)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            filters = arrayOf(InputFilter.LengthFilter(8192))
            setSingleLine(true)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) { lookup(); true } else false
            }
            setOnFocusChangeListener { _, focused ->
                field.background = if (focused) box(14, R.color.surface, R.color.accent, 2)
                    else box(14, R.color.surface, R.color.edge)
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
            if (screen.loading) resetResults() else lookup()
        }, top = 12)
        status = form.put(label("", 14, R.color.muted), top = 12)
        status.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        status.visibility = View.GONE
        results = form.put(column())
        save = form.put(SaveButton(this), top = 10, height = dp(80))
        save.visibility = View.GONE
        save.setOnClickListener {
            when {
                Transfers.batch != null -> Transfers.cancel()
                save.isDone() -> lastSaved?.let { openFile(it) }
                else -> startSaving()
            }
        }
        form.put(label("상단 X 계정에서 한 번 로그인하면 다음 링크에도 같은 계정을 사용해요.", 13, R.color.muted), top = 10)
        form.setPadding(0, 0, 0, dp(20))
        history = page.put(column(), top = 12)
        link.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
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
        status.setTextColor(getColor(if (error) R.color.danger else R.color.muted))
        status.visibility = if (copy.isBlank()) View.GONE else View.VISIBLE
    }

    private fun resetResults() {
        request++
        screen.loading = false
        screen.post = null
        results.removeAllViews()
        find.text = "미디어 찾기"
        account.isEnabled = !busy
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
        resetResults()
        pendingId = id
        startActivityForResult(Intent(this, XWebActivity::class.java).putExtra("id", id), XWebActivity.POST)
    }

    private fun resolveMedia(id: String, load: () -> Post) {
        if (busy || screen.loading || Links.id(link.text.toString()) != id) return
        val own = request
        screen.loading = true
        account.isEnabled = false
        message("영상과 사진을 찾고 있어요.")
        find.text = "조회 취소"
        workers.execute {
            val response = runCatching(load)
            runOnUiThread {
                if (own != request || isDestroyed) return@runOnUiThread
                screen.loading = false
                account.isEnabled = true
                find.text = "다시 찾기"
                response.fold({ showPost(it, true) }, {
                    message((it as? LookupFailure)?.message ?: "다시 시도해 주세요.", true)
                })
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != XWebActivity.POST && requestCode != XWebActivity.ACCOUNT) return
        val expected = pendingId
        pendingId = null
        if (resultCode == XWebActivity.CLEARED || requestCode == XWebActivity.ACCOUNT) {
            resetResults()
            if (resultCode == XWebActivity.CLEARED)
                Toast.makeText(this, "이 앱에서 X 로그인 정보를 지웠어요.", Toast.LENGTH_SHORT).show()
            return
        }
        if (expected == null || expected != Links.id(link.text.toString())) return
        if (resultCode == XWebActivity.OTHER_METHOD) {
            AlertDialog.Builder(this).setTitle("공개 링크를 외부에서 찾아볼까요?")
                .setMessage("게시물 번호를 FxTwitter와 필요시 VxTwitter에 보내요. 비공개 게시물은 취소하고 X 계정을 확인하세요. 로그인 정보는 보내지 않아요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("이번만 조회") { _, _ -> resolveMedia(expected) { resolve(expected) } }.show()
            return
        }
        if (resultCode != RESULT_OK) return
        val media = data?.getStringExtra("media") ?: return
        resolveMedia(expected) { XPage.resolve(expected, media) }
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
        results.put(label("$author  ·  ${post.items.size}개", 17, bold = true), top = 24)
        results.put(label("저장한 파일은 기기의 다운로드 폴더와 갤러리에 보일 수 있어요.", 13, R.color.muted), top = 6)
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
            box.contentDescription = "$title 선택"
            box.isChecked = item.number in screen.selected
            box.setOnCheckedChangeListener { _, checked ->
                if (checked) screen.selected.add(item.number) else screen.selected.remove(item.number)
                save.idle(choices().size)
            }
            results.rule(10)
        }
        if (post.items.any { !it.isPhoto && it.preview != null }) {
            val line = results.put(row(), top = 8)
            line.put(label("동영상 표지도 저장", 15), width = 0, weight = 1f)
            val check = line.put(MediaCheck(this), width = dp(48), height = dp(48))
            check.contentDescription = "동영상 표지도 저장"
            check.isChecked = screen.covers
            check.setOnCheckedChangeListener { _, value ->
                screen.covers = value
                save.idle(choices().size)
            }
            line.setOnClickListener { check.performClick() }
        }
        save.visibility = View.VISIBLE
        save.idle(choices().size)
    }

    private fun formatLabel(format: Format): String = format.resolution.ifEmpty {
        if (format.bitrate > 0) "${format.bitrate / 1000} kbps" else "MP4"
    }

    private fun loadThumbnail(url: String, view: ImageView) {
        workers.execute {
            val image = runCatching {
                val bytes = Network.thumbnail(url)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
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
                message("Download/dlTwi에 저장 중")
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
            .setMessage("상단 X 계정에서 x.com에 로그인하고 닫기를 누르세요. X에서 로그인이 만료되거나 직접 로그아웃할 때까지 이어서 사용할 수 있어요.\n\n게시물을 dlTwi로 공유하거나 링크를 붙여넣고 미디어 찾기를 누르세요. 파일을 찾으면 선택 화면으로 돌아와요. 동영상이 안 잡히면 원문에서 재생해 주세요.\n\n저장할 파일과 화질을 고르세요. 저장 중 버튼을 누르면 취소돼요.\n\n열람할 수 있고 저장 권한이 있는 파일만 내려받으세요. 파일은 기기 갤러리에 표시될 수 있어요.")
            .setPositiveButton("닫기", null).show()
    }

    private fun expand(show: Boolean) {
        expanded = show
        form.visibility = if (show) View.VISIBLE else View.GONE
        toggle.text = if (show) "접기" else "링크 추가"
    }

    private fun showHistory() {
        history.removeAllViews()
        val files = library.recent()
        toggle.visibility = if (files.isEmpty() || busy) View.GONE else View.VISIBLE
        expand(expanded || files.isEmpty() || busy)
        val folder = action("다운로드 폴더") {
            launch(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS), "다운로드 폴더를 열 수 없어요.")
        }
        if (files.isEmpty()) {
            val header = history.put(row())
            header.put(label("최근 저장", 19, bold = true).apply { isAccessibilityHeading = true },
                width = 0, weight = 1f)
            header.put(folder, width = WRAP_CONTENT)
            history.rule()
            history.put(label("아직 저장한 파일이 없어요.", 16, bold = true), top = 24)
            history.put(label("X에서 공유를 누르고 dlTwi를 선택해 보세요.", 14, R.color.muted), top = 6)
            folderOptions()
            return
        }
        fun tile(file: Saved, wide: Boolean) = GalleryTile(this, thumbnails, wide).apply {
            isFocusable = true
            bind(file)
            setOnClickListener { openFile(file) }
            setOnLongClickListener { fileOptions(file, ::showHistory); true }
        }
        history.put(tile(files.first(), true))
        val panel = history.put(column(), top = 16)
        panel.background = box(18, R.color.surface)
        panel.setPadding(dp(10), dp(4), dp(10), dp(12))
        val heading = panel.put(action("최근 다운로드") {
            startActivity(Intent(this, GalleryActivity::class.java))
        })
        heading.textSize = 17f
        heading.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        heading.setPadding(dp(4), 0, dp(4), 0)
        heading.setTextColor(getColor(R.color.ink))
        heading.background = states(surface = R.color.surface)
        heading.contentDescription = "최근 다운로드 전체 보기"
        heading.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.gallery_arrow, 0)
        files.chunked(4).forEach { group ->
            val line = panel.put(row(), top = 4)
            repeat(4) { index ->
                val view = group.getOrNull(index)?.let { tile(it, false) } ?: Space(this)
                line.put(view, width = 0, weight = 1f, left = if (index == 0) 0 else 4)
            }
        }
        val frequent = history.put(column(), top = 18)
        workers.execute {
            val users = library.frequentAuthors()
            runOnUiThread {
                if (isDestroyed || frequent.parent == null || users.isEmpty()) return@runOnUiThread
                frequent.put(label("자주 저장한 계정", 17, bold = true).apply { isAccessibilityHeading = true })
                val scroll = frequent.put(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }, top = 4)
                val names = row()
                scroll.addView(names)
                for (user in users) {
                    val button = action("@$user") {
                        startActivity(Intent(this, GalleryActivity::class.java).putExtra("author", user))
                    }
                    button.contentDescription = "@$user 저장 기록 보기"
                    names.put(button, width = WRAP_CONTENT)
                }
            }
        }
        history.rule(12)
        val footer = history.put(row(), top = 8)
        footer.put(folder, width = 0, weight = 1f)
        footer.put(action("기록 지우기") {
            AlertDialog.Builder(this).setTitle("저장 기록을 지울까요?")
                .setMessage("다운로드한 파일은 기기에 남아요.")
                .setNegativeButton("취소", null)
                .setPositiveButton("지우기") { _, _ -> library.clear(); showHistory() }.show()
        }, width = 0, weight = 1f)
        folderOptions()
    }

    private fun folderOptions() {
        val options = history.put(row(), top = 6)
        val button = options.put(action("저장 폴더  ·  " + library.folders.title) { }, width = 0, weight = 1f)
        button.isEnabled = !busy
        button.setOnClickListener {
            AlertDialog.Builder(this).setTitle("Download/dlTwi 폴더 구성")
                .setSingleChoiceItems(Folders.entries.map { it.title }.toTypedArray(), library.folders.ordinal) { d, i ->
                    library.folders = Folders.entries[i]
                    button.text = "저장 폴더  ·  " + library.folders.title
                    d.dismiss()
                }.setNegativeButton("취소", null).show()
        }
        options.put(action("테마") {
            val current = prefs.getInt("theme", 0)
            AlertDialog.Builder(this).setTitle("화면 테마")
                .setSingleChoiceItems(arrayOf("시스템 설정", "밝게", "어둡게"), current) { d, i ->
                    d.dismiss()
                    if (current != i) {
                        prefs.edit().putInt("theme", i).apply()
                        recreate()
                    }
                }.setNegativeButton("취소", null).show()
        }, width = WRAP_CONTENT)
    }

    private fun launch(intent: Intent, error: String) {
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
        }
    }
}
