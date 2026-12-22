package io.github.lum1n0us2.dltwi

import android.content.Context
import android.content.res.Configuration
import android.graphics.Typeface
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
        if (border != null) it.setStroke(dp(thickness), getColor(border))
    }

fun Context.states(primary: Boolean = false, surface: Int = R.color.page) = StateListDrawable().apply {
    val fill = if (primary) R.color.accent else surface
    addState(intArrayOf(-android.R.attr.state_enabled), box(14, R.color.line))
    addState(intArrayOf(android.R.attr.state_pressed), box(14, if (primary) R.color.ink else R.color.line))
    addState(intArrayOf(android.R.attr.state_focused),
        box(14, fill, if (primary) R.color.ink else R.color.accent, 3))
    addState(intArrayOf(android.R.attr.state_hovered), box(14, fill, R.color.accent))
    addState(intArrayOf(), box(14, fill))
}

fun Context.label(copy: String, size: Int, color: Int = R.color.ink, bold: Boolean = false) =
    TextView(this).apply {
        text = copy
        textSize = size.toFloat()
        setTextColor(getColor(color))
        if (bold) typeface = Typeface.DEFAULT_BOLD
        letterSpacing = -.01f
        setLineSpacing(dp(2).toFloat(), 1f)
    }

fun Context.action(copy: String, primary: Boolean = false, click: () -> Unit) =
    Button(this).apply {
        text = copy
        isAllCaps = false
        textSize = if (primary) 17f else 14f
        typeface = Typeface.DEFAULT_BOLD
        minWidth = dp(48)
        minimumWidth = minWidth
        minHeight = dp(if (primary) 56 else 48)
        minimumHeight = minHeight
        stateListAnimator = null
        background = states(primary)
        setPadding(dp(10), dp(8), dp(10), dp(8))
        setTextColor(getColor(if (primary) R.color.on_accent else R.color.accent))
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
        top, height = context.dp(1))
}
