package io.github.lum1n0us2.dltwi

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
import android.app.AlertDialog
import android.view.MotionEvent
import android.widget.FrameLayout
import android.view.WindowInsets
import android.os.Build
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

open class ThemedActivity : android.app.Activity() {
    override fun attachBaseContext(base: Context) {
        val theme = base.getSharedPreferences("options", Context.MODE_PRIVATE).getInt("theme", 0)
        if (theme == 0) return super.attachBaseContext(base)
        val config = Configuration(base.resources.configuration)
        val mode = if (theme == 2) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
        super.attachBaseContext(base.createConfigurationContext(config))
    }
}

fun Context.dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()

fun Context.box(radius: Int, fill: Int, border: Int? = null, thickness: Int = 1) =
    GradientDrawable().also {
        it.cornerRadius = dp(radius).toFloat()
        it.setColor(getColor(fill))
        if (border != null) it.setStroke(if (thickness == 1) 1 else dp(thickness), getColor(border))
    }

fun Context.states(primary: Boolean = false, surface: Int = R.color.page) = StateListDrawable().apply {
    val fill = if (primary) R.color.accent else surface
    addState(intArrayOf(-android.R.attr.state_enabled), box(12, R.color.line))
    addState(intArrayOf(android.R.attr.state_pressed), box(12, if (primary) R.color.accent_pressed else R.color.pressed))
    addState(intArrayOf(android.R.attr.state_focused),
        box(12, fill, if (primary) R.color.ink else R.color.accent, 3))
    addState(intArrayOf(android.R.attr.state_hovered), box(12, fill, R.color.accent))
    addState(intArrayOf(), box(12, fill))
}

fun Context.label(copy: String, size: Int, color: Int = R.color.ink, bold: Boolean = false) =
    TextView(this).apply {
        text = copy
        textSize = size.toFloat()
        setTextColor(getColor(color))
        fontFeatureSettings = "tnum"
        typeface = Typeface.create(Typeface.DEFAULT, when {
            size >= 26 -> 700
            bold -> 600
            size <= 11 -> 500
            else -> 400
        }, false)
        letterSpacing = when {
            size >= 26 -> -.4f / size
            size >= 17 -> -.2f / size
            else -> 0f
        }
        val heightSp = when {
            size >= 26 -> 34
            size >= 17 -> 22
            size == 15 && bold -> 20
            size >= 15 -> 22
            size >= 13 -> 18
            else -> 14
        }
        setLineHeight((textSize * heightSp / size).roundToInt())
    }

fun Context.action(copy: String, primary: Boolean = false, click: () -> Unit) =
    Button(this).apply {
        text = copy
        isAllCaps = false
        textSize = if (primary) 15f else 14f
        fontFeatureSettings = "tnum"
        typeface = Typeface.create(Typeface.DEFAULT, 600, false)
        minWidth = dp(44)
        minimumWidth = minWidth
        minHeight = dp(if (primary) 48 else 44)
        minimumHeight = minHeight
        stateListAnimator = null
        background = states(primary)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(getColor(if (primary) R.color.on_accent else R.color.active_text))
        setOnClickListener { click() }
    }

fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
fun Context.row() = LinearLayout(this).apply {
    gravity = Gravity.CENTER_VERTICAL
    orientation = LinearLayout.HORIZONTAL
}

fun <T : View> LinearLayout.put(
    view: T, top: Int = 0, width: Int = MATCH_PARENT, height: Int = WRAP_CONTENT,
    weight: Float = 0f, left: Int = 0
): T {
    addView(view, LinearLayout.LayoutParams(width, height, weight).apply {
        topMargin = context.dp(top)
        leftMargin = context.dp(left)
    })
    return view
}

fun LinearLayout.rule(top: Int = 0) {
    put(View(context).apply { setBackgroundColor(context.getColor(R.color.line)) },
        top, height = 1)
}

fun Context.secondary(copy: String, click: () -> Unit) = action(copy, click = click).apply {
    minHeight = dp(48)
    minimumHeight = minHeight
    setTextColor(getColor(R.color.ink))
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_pressed), box(12, R.color.pressed, R.color.line))
        addState(intArrayOf(android.R.attr.state_focused), box(12, R.color.elevated, R.color.accent, 2))
        addState(intArrayOf(), box(12, R.color.elevated, R.color.line))
    }
}

fun View.safeArea(ime: Boolean = false) {
    if (Build.VERSION.SDK_INT < 30) return
    val window = (context as android.app.Activity).window
    if (Build.VERSION.SDK_INT < 35) window.setDecorFitsSystemWindows(false)
    setOnApplyWindowInsetsListener { v, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
            (if (ime) WindowInsets.Type.ime() else 0))
        v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
        insets
    }
}

fun AlertDialog.Builder.sheet(title: String): AlertDialog {
    val body = context.column()
    val handle = body.put(FrameLayout(context), height = context.dp(44))
    handle.addView(View(context).apply { background = context.box(2, R.color.line) },
        FrameLayout.LayoutParams(context.dp(36), context.dp(4), Gravity.CENTER))
    body.put(context.label(title, 17, bold = true).apply {
        isAccessibilityHeading = true
        setPadding(context.dp(20), 0, context.dp(20), context.dp(12))
    })
    body.rule()
    val dialog = setCustomTitle(body).create()
    val w = requireNotNull(dialog.window)
    val radius = context.dp(20).toFloat()
    w.setBackgroundDrawable(GradientDrawable().apply {
        setColor(context.getColor(R.color.elevated))
        cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
    })
    w.setGravity(Gravity.BOTTOM)
    w.setLayout(MATCH_PARENT, WRAP_CONTENT)
    var down = 0f
    handle.contentDescription = "닫기"
    handle.setOnClickListener { dialog.dismiss() }
    handle.setOnTouchListener { view, event ->
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down = event.rawY
            MotionEvent.ACTION_MOVE -> w.decorView.translationY = maxOf(0f, event.rawY - down)
            MotionEvent.ACTION_UP -> {
                if (event.rawY - down > context.dp(60)) dialog.dismiss()
                else if (kotlin.math.abs(event.rawY - down) < context.dp(4)) view.performClick()
                else w.decorView.animate().translationY(0f).setDuration(150).start()
            }
            MotionEvent.ACTION_CANCEL -> w.decorView.translationY = 0f
        }
        true
    }
    dialog.show()
    dialog.listView?.apply {
        setPadding(0, 0, 0, context.dp(16))
        divider = android.graphics.drawable.ColorDrawable(context.getColor(R.color.line))
        dividerHeight = 1
        clipToPadding = false
    }
    return dialog
}

fun Context.navigation(active: Int, navigate: (Int) -> Unit) = column().apply {
    setBackgroundColor(getColor(R.color.surface))
    rule()
    val items = put(row(), height = dp(56))
    val icons = intArrayOf(R.drawable.nav_home, R.drawable.nav_library, R.drawable.nav_settings)
    listOf("홈", "보관함", "설정").forEachIndexed { index, title ->
        val color = getColor(if (index == active) R.color.active_text else R.color.muted)
        items.put(action(title) { navigate(index) }.apply {
            textSize = 11f
            isSelected = index == active
            typeface = Typeface.create(Typeface.DEFAULT, if (isSelected) 600 else 500, false)
            gravity = Gravity.CENTER
            val icon = getDrawable(icons[index])!!.mutate()
            icon.setTint(color)
            setCompoundDrawablesRelativeWithIntrinsicBounds(null, icon, null, null)
            compoundDrawablePadding = dp(2)
            setPadding(0, dp(4), 0, dp(4))
            setTextColor(color)
            background = states(surface = R.color.surface)
        }, width = 0, height = dp(56), weight = 1f)
    }
}

fun Context.layoutToggle(grid: Boolean, toggle: () -> Unit) =
    android.widget.ImageButton(this).apply {
        contentDescription = if (grid) "목록 보기" else "격자 보기"
        setImageResource(if (grid) R.drawable.nav_list else R.drawable.nav_grid)
        setColorFilter(getColor(R.color.muted))
        background = states()
        setOnClickListener { toggle() }
    }
