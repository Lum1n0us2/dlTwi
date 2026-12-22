// <!-- Lucian UX/UI Prompt #433 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#433 -->
package io.github.lum1n0us2.dltwi

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.RadioButton

class SourceRadio(context: Context, title: String) : RadioButton(context) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private var scale = 0f
    private var motion: ValueAnimator? = null

    init {
        id = View.generateViewId()
        buttonDrawable = null
        isSaveEnabled = false
        background = null
        text = title
        textSize = 15f
        setTextColor(context.getColor(R.color.ink))
        minHeight = context.dp(48)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(42), 0, 0, 0)
    }

    override fun setChecked(value: Boolean) {
        if (isChecked == value) return
        super.setChecked(value)
        motion?.cancel()
        val goal = if (value) 1f else 0f
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) {
            scale = goal
            invalidate()
            return
        }
        motion = ValueAnimator.ofFloat(scale, goal).apply {
            duration = if (value) 550 else 200
            interpolator = if (value) PathInterpolator(.3f, 1.9f, .5f, 1f) else PathInterpolator(.2f, .8f, .2f, 1f)
            addUpdateListener { scale = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.save()
        canvas.translate(context.dp(17).toFloat(), height * .5f)
        val d = resources.displayMetrics.density * if (isPressed) .88f else 1f
        canvas.scale(d, d)
        ink.color = context.getColor(R.color.accent)
        ink.strokeWidth = 1.75f
        ink.style = Paint.Style.STROKE
        if (isFocused || isHovered) canvas.drawCircle(0f, 0f, 16f, ink)
        ink.style = Paint.Style.FILL
        ink.color = context.getColor(if (isChecked) R.color.accent else R.color.edge)
        canvas.drawCircle(0f, 0f, 13f, ink)
        if (!isChecked) {
            ink.color = context.getColor(R.color.surface)
            canvas.drawCircle(0f, 0f, 11.25f, ink)
        } else {
            ink.color = context.getColor(R.color.on_accent)
            canvas.drawCircle(0f, 0f, 5f * scale, ink)
        }
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        motion?.cancel()
        scale = if (isChecked) 1f else 0f
        super.onDetachedFromWindow()
    }
}
