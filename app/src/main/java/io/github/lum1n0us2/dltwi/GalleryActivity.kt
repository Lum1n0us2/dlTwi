// <!-- Lucian UX/UI Prompt #292 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#292 -->
package io.github.lum1n0us2.dltwi

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.graphics.Point
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.TextView
import java.util.concurrent.Executors

class GalleryActivity : ThemedActivity() {
    companion object { const val SHOW_SETTINGS = RESULT_FIRST_USER + 10 }
    private var compact = false
    private val thumbnails by lazy { Thumbnails(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val adapter = Tiles()
    private val filters = listOf("전체", "동영상", "사진")
    private val buttons = mutableListOf<Button>()
    private lateinit var grid: GridView
    private lateinit var counter: TextView
    private lateinit var empty: TextView
    private lateinit var order: Button
    private lateinit var pick: Button
    private lateinit var tasks: Button
    private var picking = false
    private val selected = linkedSetOf<Uri>()
    private var files = emptyList<Saved>()
    private var filter = 0
    private var initialPosition = 0
    private var version = 0
    private val preferences by lazy { getSharedPreferences("options", MODE_PRIVATE) }
    private val sorts = arrayOf("최신순", "오래된순", "이름 오름차순", "이름 내림차순")
    private var sort = 0
    private var author: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        filter = state?.getInt("filter") ?: 0
        compact = preferences.getBoolean("grid", false)
        sort = preferences.getInt("sort", 0).coerceIn(0, sorts.lastIndex)
        author = intent.getStringExtra("author")
        initialPosition = state?.getInt("position") ?: 0
        val root = column().apply { setBackgroundColor(getColor(R.color.page)) }
        root.safeArea(ime = true)
        val page = root.put(column(), height = 0, weight = 1f)
        page.setPadding(dp(16), dp(8), dp(16), 0)
        val header = page.put(row())
        header.put(label(author?.let { "@$it" } ?: "다운로드 기록", 26, bold = true).apply { isAccessibilityHeading = true },
            width = 0, weight = 1f)
        val layoutSwitch = header.put(layoutToggle(compact) { }, width = dp(44), height = dp(44))
        layoutSwitch.setOnClickListener {
            val first = grid.firstVisiblePosition.coerceAtLeast(0)
            compact = !compact
            preferences.edit().putBoolean("grid", compact).apply()
            layoutSwitch.contentDescription = if (compact) "목록 보기" else "격자 보기"
            layoutSwitch.setImageResource(if (compact) R.drawable.nav_list else R.drawable.nav_grid)
            grid.numColumns = if (compact) maxOf(4, resources.configuration.screenWidthDp / 100) else 1
            grid.verticalSpacing = if (compact) dp(4) else 1
            adapter.notifyDataSetChanged()
            grid.setSelection(first)
        }
        header.put(action("닫기") { finish() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        val tabs = page.put(row(), top = 8)
        filters.forEachIndexed { index, name ->
            val button = action(name) { if (index != filter) applyFilter(index, true) }
            tabs.put(button, width = 0, weight = 1f, left = if (index == 0) 0 else 5)
            buttons.add(button)
        }
        val tools = page.put(row())
        counter = tools.put(label("기록을 불러오는 중", 14, R.color.muted), width = 0, weight = 1f)
        tasks = tools.put(action("선택 작업") { selectedActions() }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        tasks.visibility = View.GONE
        pick = tools.put(action("선택") {
            picking = !picking
            selected.clear()
            selectionChanged()
        }, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        order = tools.put(action(sorts[sort] + "  ▾") {}, width = ViewGroup.LayoutParams.WRAP_CONTENT)
        order.setOnClickListener {
            AlertDialog.Builder(this).setTitle("정렬 기준")
                .setSingleChoiceItems(sorts, sort) { d, i ->
                    sort = i
                    preferences.edit().putInt("sort", i).apply()
                    order.text = sorts[i] + "  ▾"
                    applyFilter(filter, true)
                    d.dismiss()
                }.setNegativeButton("취소", null).show()
        }
        counter.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        empty = page.put(label("", 16, R.color.muted), top = 42).apply {
            visibility = View.GONE
            gravity = Gravity.CENTER
        }
        grid = page.put(GridView(this).apply {
            numColumns = if (compact) maxOf(4, resources.configuration.screenWidthDp / 100) else 1
            horizontalSpacing = dp(4)
            verticalSpacing = if (compact) dp(4) else 1
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            isVerticalScrollBarEnabled = false
            setPadding(0, 0, 0, dp(24))
            clipToPadding = false
            adapter = this@GalleryActivity.adapter
            setOnItemClickListener { _, _, position, _ ->
                val file = this@GalleryActivity.adapter.getItem(position)
                if (!picking) openFile(file)
                else {
                    if (!selected.add(file.uri)) selected.remove(file.uri)
                    selectionChanged()
                }
            }
            setOnItemLongClickListener { _, _, position, _ ->
                if (picking) performItemClick(getChildAt(position - firstVisiblePosition), position, position.toLong())
                else fileOptions(this@GalleryActivity.adapter.getItem(position)) { refresh() }
                true
            }
        }, height = 0, weight = 1f)
        root.put(navigation(1) { tab ->
            when (tab) {
                0 -> finish()
                1 -> grid.smoothScrollToPosition(0)
                2 -> { setResult(SHOW_SETTINGS); finish() }
            }
        })
        setContentView(root)
        styleFilters()
    }

    override fun onStart() {
        super.onStart()
        refresh()
        Transfers.listener = refreshWhenDone
    }

    private val refreshWhenDone: () -> Unit = {
        if (Transfers.batch == null) refresh()
    }

    override fun onStop() {
        if (Transfers.listener === refreshWhenDone) Transfers.listener = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt("filter", filter)
        outState.putInt("position", maxOf(grid.firstVisiblePosition, 0))
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        version++
        worker.shutdownNow()
        thumbnails.close()
        super.onDestroy()
    }

    private fun refresh() {
        val generation = ++version
        worker.execute {
            val result = runCatching {
                val all = (application as DlTwi).library.recent(Int.MAX_VALUE)
                author?.let { name -> all.filter { it.author.equals(name, true) } } ?: all
            }
            runOnUiThread {
                if (generation != version || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    files = it
                    applyFilter(filter, false)
                    if (initialPosition > 0) {
                        grid.setSelection(initialPosition.coerceAtMost(maxOf(adapter.count - 1, 0)))
                        initialPosition = 0
                    }
                }.onFailure { counter.text = "기록을 읽을 수 없어요. 화면을 닫고 다시 열어 주세요." }
            }
        }
    }

    private fun selectionChanged() {
        pick.text = if (picking) "취소" else "선택"
        pick.isEnabled = picking || adapter.count > 0
        order.visibility = if (picking) View.GONE else View.VISIBLE
        tasks.visibility = if (picking) View.VISIBLE else View.GONE
        tasks.isEnabled = selected.isNotEmpty()
        counter.text = if (picking) "${selected.size}개 선택" else "${adapter.count}개"
        adapter.notifyDataSetChanged()
    }

    private fun selectedActions() {
        val chosen = adapter.items.filter { it.uri in selected }
        if (chosen.isEmpty()) return
        AlertDialog.Builder(this).setItems(arrayOf("파일 공유", "기록에서 빼기", "기기에서 파일 삭제")) { _, index ->
            if (index == 0) shareFiles(chosen)
            else confirmRemoval(chosen, deleteFiles = index == 2)
        }.sheet("${chosen.size}개 선택")
    }

    private fun confirmRemoval(chosen: List<Saved>, deleteFiles: Boolean) {
        val count = chosen.size
        AlertDialog.Builder(this)
            .setTitle(if (deleteFiles) "기기에서 파일 ${count}개를 삭제할까요?" else "목록에서 ${count}개를 뺄까요?")
            .setMessage(if (deleteFiles) "실제 파일과 다운로드 기록을 함께 지워요. 이 작업은 되돌릴 수 없어요."
                else "저장한 파일은 기기에 남아요.")
            .setNegativeButton("취소", null)
            .setPositiveButton(if (deleteFiles) "파일 삭제" else "빼기") { _, _ ->
                val app = application as DlTwi
                picking = false
                selected.clear()
                selectionChanged()
                worker.execute {
                    val failed = chosen.count { file ->
                        runCatching {
                            if (deleteFiles) app.deleteSavedFile(file) else app.library.forget(file)
                        }.isFailure
                    }
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        refresh()
                        if (failed > 0) android.widget.Toast.makeText(this,
                            "${failed}개를 지우지 못했어요. 다운로드 폴더를 확인하세요.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
            }.show()
    }

    private fun styleFilters() {
        buttons.forEachIndexed { index, button ->
            val active = filter == index
            val fill = if (active) R.color.soft else R.color.surface
            button.isSelected = active
            button.setTextColor(getColor(if (active) R.color.active_text else R.color.muted))
            button.background = android.graphics.drawable.StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), box(12, fill, R.color.accent, 3))
                addState(intArrayOf(android.R.attr.state_focused), box(12, fill, R.color.accent, 3))
                addState(intArrayOf(android.R.attr.state_hovered), box(12, fill, R.color.accent))
                addState(intArrayOf(), box(12, fill, if (active) fill else R.color.line))
            }
        }
    }

    private fun applyFilter(index: Int, animate: Boolean) {
        val filtered = when (index) {
            1 -> files.filter { it.video }
            2 -> files.filterNot { it.video }
            else -> files
        }
        val next = when (sort) {
            1 -> filtered.asReversed()
            2 -> filtered.sortedBy { it.name.lowercase() }
            3 -> filtered.sortedByDescending { it.name.lowercase() }
            else -> filtered
        }
        val previous = mutableMapOf<Uri, Point>()
        if (compact && animate && ValueAnimator.areAnimatorsEnabled()) {
            for (i in 0 until grid.childCount) {
                val uri = adapter.items.getOrNull(grid.firstVisiblePosition + i)?.uri ?: continue
                val tile = grid.getChildAt(i)
                previous[uri] = Point(tile.left, tile.top)
            }
        }
        if (filter != index) {
            picking = false
            selected.clear()
        } else if (picking) selected.retainAll(next.map { it.uri }.toSet())
        filter = index
        styleFilters()
        empty.text = when (index) {
            1 -> "저장한 동영상이 없어요."
            2 -> "저장한 사진이 없어요."
            else -> "아직 저장한 파일이 없어요."
        }
        empty.visibility = if (next.isEmpty()) View.VISIBLE else View.GONE
        adapter.items = next
        selectionChanged()
        if (animate) grid.setSelection(0)
        if (previous.isNotEmpty()) animateTiles(next, previous)
    }

    private fun animateTiles(next: List<Saved>, previous: Map<Uri, Point>) {
        grid.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int,
                                        oldL: Int, oldT: Int, oldR: Int, oldB: Int) {
                grid.removeOnLayoutChangeListener(this)
                if (adapter.items !== next || isDestroyed) return
                val curve = PathInterpolator(.3f, 1.25f, .4f, 1f)
                for (i in 0 until minOf(grid.childCount, 12)) {
                    val child = grid.getChildAt(i)
                    val file = next.getOrNull(grid.firstVisiblePosition + i) ?: continue
                    val origin = previous[file.uri]
                    if (origin != null) {
                        child.translationX = (origin.x - child.left).toFloat()
                        child.translationY = (origin.y - child.top).toFloat()
                    } else {
                        child.scaleX = 0f
                        child.scaleY = 0f
                    }
                    child.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                        .setStartDelay(i * 35L).setDuration(600).setInterpolator(curve).start()
                }
            }
        })
    }

    private fun describeSelection(view: View, file: Saved) {
        if (Build.VERSION.SDK_INT >= 30) {
            view.stateDescription = if (!picking) null else if (file.uri in selected) "선택됨" else "선택 안 됨"
        }
    }

    private inner class Tiles : BaseAdapter() {
        var items: List<Saved> = emptyList()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, recycled: View?, parent: ViewGroup): View {
            if (!compact) {
                val row = recycled as? SavedRow ?: SavedRow(this@GalleryActivity, thumbnails)
                row.animate().cancel()
                row.translationX = 0f
                row.translationY = 0f
                row.scaleX = 1f
                row.scaleY = 1f
                row.bind(items[position])
                row.mark(items[position].uri in selected)
                describeSelection(row, items[position])
                return row
            }
            val tile = recycled as? GalleryTile ?: GalleryTile(this@GalleryActivity, thumbnails)
            tile.animate().cancel()
            tile.translationX = 0f
            tile.translationY = 0f
            tile.scaleX = 1f
            tile.scaleY = 1f
            tile.bind(items[position])
            tile.mark(items[position].uri in selected)
            describeSelection(tile, items[position])
            return tile
        }
    }
}
