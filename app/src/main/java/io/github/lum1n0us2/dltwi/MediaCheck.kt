// <!-- Lucian UX/UI Prompt #433 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#433 -->
package io.github.lum1n0us2.dltwi

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.view.animation.PathInterpolator
import android.widget.CheckBox

class MediaCheck(context: Context) : CheckBox(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val check = PathMeasure(Path().apply {
        moveTo(5.5f, 12.5f)
        rLineTo(4f, 4f)
        rLineTo(9f, -9.5f)
    }, false)
    private val visible = Path()
    private val ease = PathInterpolator(.2f, .8f, .2f, 1f)
    private val bounce = PathInterpolator(.3f, 1.6f, .5f, 1f)
    private var tick = 0f
    private var box = 1f
    private var motion: ValueAnimator? = null

    init {
        buttonDrawable = null
        background = null
        minimumWidth = (48 * resources.displayMetrics.density).toInt()
        minimumHeight = minimumWidth
    }

    override fun setChecked(checked: Boolean) {
        if (checked == isChecked) return
        super.setChecked(checked)
        motion?.cancel()
        tick = if (checked) 1f else 0f
        box = 1f
        if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (checked) 500 else 120
            interpolator = null
            addUpdateListener {
                val fraction = it.animatedFraction
                if (checked) {
                    tick = ease.getInterpolation(((fraction - .16f) / .64f).coerceIn(0f, 1f))
                    box = if (fraction < .45f) .8f + .34f * bounce.getInterpolation(fraction / .45f)
                        else 1.14f - .14f * bounce.getInterpolation((fraction - .45f) / .55f)
                } else tick = 1f - ease.getInterpolation(fraction)
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        canvas.save()
        canvas.translate(width * .5f, height * .5f)
        val scale = density * if (isPressed) .88f else box
        canvas.scale(scale, scale)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = context.getColor(R.color.accent)
        if (isFocused) canvas.drawRoundRect(-17f, -17f, 17f, 17f, 10f, 10f, paint)
        paint.style = Paint.Style.FILL
        paint.color = context.getColor(if (isChecked) R.color.accent else R.color.surface)
        canvas.drawRoundRect(-13f, -13f, 13f, 13f, 8f, 8f, paint)
        paint.style = Paint.Style.STROKE
        if (!isChecked) {
            paint.strokeWidth = 1.75f
            paint.color = context.getColor(if (isHovered) R.color.ink else R.color.edge)
            canvas.drawRoundRect(-12.1f, -12.1f, 12.1f, 12.1f, 7f, 7f, paint)
        }
        canvas.scale(16f / 24, 16f / 24)
        canvas.translate(-12f, -12f)
        paint.color = context.getColor(R.color.on_accent)
        paint.strokeWidth = 3f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        visible.rewind()
        check.getSegment(0f, check.length * tick, visible, true)
        canvas.drawPath(visible, paint)
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        motion?.cancel()
        super.onDetachedFromWindow()
    }
}
