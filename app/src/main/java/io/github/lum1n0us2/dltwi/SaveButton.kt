// <!-- Lucian UX/UI Prompt #004 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#004 -->
package io.github.lum1n0us2.dltwi

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.animation.PathInterpolator
import android.widget.Button

class SaveButton(context: Context) : Button(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val arrow = context.getDrawable(R.drawable.download)!!.mutate()
    private val ease = PathInterpolator(.2f, .8f, .2f, 1f)
    private val spring = PathInterpolator(.34f, 1.45f, .64f, 1f)
    private var motion: ValueAnimator? = null
    private var elapsed = 0f
    private var done = false
    private var count = 0
    private var running: Progress? = null
    private val reset = Runnable { idle(count) }

    init {
        background = null
        stateListAnimator = null
        isAllCaps = false
    }

    fun idle(selected: Int) {
        motion?.cancel()
        removeCallbacks(reset)
        running = null
        done = false
        count = selected
        isEnabled = count > 0
        contentDescription = if (count == 0) "저장할 항목을 선택하세요" else "${count}개 저장"
        invalidate()
    }

    fun show(p: Progress) {
        val starting = running == null
        running = p
        done = false
        isEnabled = p.label != "취소 중"
        contentDescription = "저장 ${p.file} ${p.label}, 누르면 취소"
        if (starting) animateFor(500)
        invalidate()
    }

    fun complete() {
        running = null
        done = true
        isEnabled = true
        contentDescription = "저장 완료. 눌러서 파일 열기"
        animateFor(1250)
        postDelayed(reset, if (ValueAnimator.areAnimatorsEnabled()) 3400 else 1600)
    }

    fun isDone() = done

    private fun animateFor(ms: Long) {
        motion?.cancel()
        removeCallbacks(reset)
        elapsed = ms.toFloat()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            invalidate()
            return
        }
        motion = ValueAnimator.ofFloat(0f, ms.toFloat()).apply {
            duration = ms
            interpolator = null
            addUpdateListener {
                elapsed = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun label(c: Canvas, value: String, x: Float, size: Float, max: Float, color: Int) {
        paint.color = color
        paint.style = Paint.Style.FILL
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = size * resources.configuration.fontScale
        paint.textAlign = Paint.Align.CENTER
        val measured = paint.measureText(value)
        if (measured > max) paint.textSize *= max / measured
        c.drawText(value, x, -(paint.ascent() + paint.descent()) / 2, paint)
    }

    override fun onDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val full = minOf(268f, width / density - 12f)
        val half = if (!done) full / 2 else {
            val fold = ease.getInterpolation((elapsed / 600).coerceIn(0f, 1f))
            val open = spring.getInterpolation(((elapsed - 650) / 600).coerceIn(0f, 1f))
            (full / 2 - 33f) * (1 - fold + open) + 33f
        }
        canvas.save()
        canvas.translate(width / 2f, height / 2f - if (isHovered) 2 * density else 0f)
        val scale = if (isPressed) .97f * density else density
        canvas.scale(scale, scale)
        if (isFocused) {
            paint.style = Paint.Style.STROKE
            paint.color = context.getColor(R.color.accent)
            paint.strokeWidth = 2f
            canvas.drawRoundRect(-half - 4, -37f, half + 4, 37f, 37f, 37f, paint)
        }
        val p = running
        paint.style = Paint.Style.FILL
        paint.color = when {
            done -> context.getColor(R.color.accent)
            p != null -> Color.rgb(25, 42, 40)
            !isEnabled -> context.getColor(R.color.line)
            else -> context.getColor(R.color.ink)
        }
        canvas.drawRoundRect(-half, -33f, half, 33f, 33f, 33f, paint)
        shape.rewind()
        shape.addRoundRect(-half, -33f, half, 33f, 33f, 33f, Path.Direction.CW)
        canvas.clipPath(shape)
        when {
            done -> {
                val color = context.getColor(R.color.on_accent)
                val open = ease.getInterpolation(((elapsed - 650) / 600).coerceIn(0f, 1f))
                paint.color = (color and 0xffffff) or 0x2e000000
                val offset = -48f * open
                canvas.drawCircle(offset, 0f, 15f, paint)
                val tick = Path().apply {
                    moveTo(offset - 4.5f, .4f)
                    rLineTo(3f, 3f)
                    rLineTo(6f, -6.4f)
                }
                val measure = PathMeasure(tick, false)
                val t = ease.getInterpolation(((elapsed - 250) / 450).coerceIn(0f, 1f))
                shape.rewind()
                measure.getSegment(0f, t * measure.length, shape, true)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.8f
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = color
                canvas.drawPath(shape, paint)
                if (open > .1f) label(canvas, "저장 완료", 20f, 16f, open * 80, color)
            }
            p != null -> {
                paint.shader = LinearGradient(-half, 0f, half, 0f, 0xff005950.toInt(),
                    0xff087365.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(-half, -33f, -half + 2 * half * p.fraction, 33f, paint)
                paint.shader = null
                canvas.translate(0f, 12 * (1 - ease.getInterpolation((elapsed / 500).coerceAtMost(1f))))
                label(canvas, p.label, -half * .5f, 19f, half - 20, Color.WHITE)
                label(canvas, if (isEnabled) "${p.file}  취소" else "", half * .49f, 14f, half - 20, Color.WHITE)
            }
            else -> {
                val color = context.getColor(if (isEnabled) R.color.page else R.color.muted)
                paint.color = (color and 0xffffff) or 0x24000000
                val x = -half + 33f
                canvas.drawCircle(x, 0f, 24f, paint)
                arrow.setTint(color)
                arrow.setBounds(x.toInt() - 11, -11, x.toInt() + 11, 11)
                arrow.draw(canvas)
                label(canvas, if (isEnabled) "${count}개 저장" else "항목 선택", 12f, 17f, full - 110, color)
            }
        }
        canvas.restore()
    }

    override fun onDetachedFromWindow() {
        motion?.cancel()
        removeCallbacks(reset)
        super.onDetachedFromWindow()
    }
}
