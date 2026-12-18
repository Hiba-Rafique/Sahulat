package com.example.sahulat.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.TypedValue
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.example.sahulat.accessibility.ScreenBounds
import com.example.sahulat.ui.AssistantIcon
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class GuidanceOverlayView(context: Context) : View(context) {
    private val density get() = resources.displayMetrics.density
    private val origin = IntArray(2)
    private val targetRect = RectF()
    private val screenRect = RectF()
    private val viewportRect = RectF()
    private val cardRect = RectF()
    private val obstacleRect = RectF()
    private val path = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        color = AssistantInk
    }
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.BOLD)
        color = AssistantInk
    }
    private var target: ScreenBounds? = null
    private var viewport: ScreenBounds? = null
    private var obstacles = emptyList<ScreenBounds>()
    private var footerTop: Int? = null
    private var showHintCard = true
    private var title = ""
    private var instruction = ""
    private var icon: AssistantIcon? = null
    private var iconDrawable: Drawable? = null
    private var titleLayout: StaticLayout? = null
    private var textLayout: StaticLayout? = null
    private var fade: ValueAnimator? = null
    private var motion: ValueAnimator? = null
    private var border: ValueAnimator? = null
    private var opacity = 0f
    private var emphasis = 0f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun updateViewport(bounds: ScreenBounds, controls: List<ScreenBounds>, footerTop: Int?, showHintCard: Boolean) {
        if (viewport == bounds && obstacles == controls && this.footerTop == footerTop &&
            this.showHintCard == showHintCard) return
        viewport = bounds
        obstacles = controls
        this.footerTop = footerTop
        this.showHintCard = showHintCard
        invalidate()
    }

    fun show(bounds: ScreenBounds, heading: String, message: String, glyph: AssistantIcon, emphasize: Boolean) {
        if (target == bounds && instruction == message && title == heading && glyph == icon && !emphasize) return

        val wasHidden = target == null
        val instructionChanged = instruction != message || title != heading
        if (glyph != icon) {
            icon = glyph
            iconDrawable = glyph.drawable(AssistantGreen, context.dp(22))
        }
        title = heading
        instruction = message
        if (instructionChanged) {
            titleLayout = null
            textLayout = null
        }
        target = bounds
        motion?.cancel()
        if (wasHidden || instructionChanged || emphasize || screenRect.isEmpty) {
            screenRect.set(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat())
        } else {
            val start = RectF(screenRect)
            motion = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 150L
                interpolator = DecelerateInterpolator()
                addUpdateListener { animation ->
                    val progress = animation.animatedValue as Float
                    screenRect.set(
                        lerp(start.left, bounds.left.toFloat(), progress),
                        lerp(start.top, bounds.top.toFloat(), progress),
                        lerp(start.right, bounds.right.toFloat(), progress),
                        lerp(start.bottom, bounds.bottom.toFloat(), progress),
                    )
                    invalidate()
                }
                start()
            }
        }
        if (emphasize) {
            border?.cancel()
            border = ValueAnimator.ofFloat(1f, 0f).apply {
                duration = 550L
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    emphasis = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        if (wasHidden) animateOpacity(1f)
        invalidate()
    }

    fun clear(animate: Boolean) {
        target = null
        motion?.cancel()
        border?.cancel()
        emphasis = 0f
        if (animate && opacity > 0f) {
            animateOpacity(0f)
        } else {
            fade?.cancel()
            opacity = 0f
            screenRect.setEmpty()
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        clear(animate = false)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val usable = viewport ?: return
        if (opacity <= 0f || screenRect.isEmpty) return

        // Accessibility bounds are in screen pixels, while Canvas starts at this window's origin.
        getLocationOnScreen(origin)
        toLocal(usable, viewportRect)
        if (!viewportRect.intersect(0f, 0f, width.toFloat(), height.toFloat())) return
        targetRect.set(screenRect)
        targetRect.offset(-origin[0].toFloat(), -origin[1].toFloat())
        targetRect.inset(-3 * density, -3 * density)
        val safeBottom = footerTop?.let { (it - origin[1] - context.dp(4)).toFloat() } ?: viewportRect.bottom
        if (!targetRect.intersect(viewportRect.left, viewportRect.top, viewportRect.right, safeBottom)) return

        val radius = 10 * density
        path.rewind()
        path.fillType = Path.FillType.EVEN_ODD
        path.addRect(viewportRect, Path.Direction.CW)
        path.addRoundRect(targetRect, radius, radius, Path.Direction.CW)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb((82 * opacity).roundToInt(), 5, 24, 17)
        canvas.drawPath(path, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = (5f + 2f * emphasis) * density
        paint.color = Color.rgb(8, 58, 40)
        paint.alpha = (255 * opacity).roundToInt()
        canvas.drawRoundRect(targetRect, radius, radius, paint)
        paint.strokeWidth = (3f + 1.5f * emphasis) * density
        paint.color = Color.rgb(158, 255, 205)
        paint.alpha = (255 * opacity).roundToInt()
        canvas.drawRoundRect(targetRect, radius, radius, paint)
        drawInstruction(canvas, safeBottom)
    }

    private fun drawInstruction(canvas: Canvas, safeBottom: Float) {
        if (!showHintCard || title.isEmpty() && instruction.isEmpty()) {
            drawStandaloneArrow(canvas, safeBottom)
            return
        }
        val padding = context.dp(10).toFloat()
        val iconSpace = context.dp(32).toFloat()
        val cardWidth = minOf(context.dp(242).toFloat(), viewportRect.width() - 2 * padding)
        val textWidth = (cardWidth - 2 * padding - iconSpace).toInt()
        if (textWidth < context.dp(72)) return
        val titleSize = sp(16f)
        val bodySize = sp(14f)
        if (titleLayout?.width != textWidth || titlePaint.textSize != titleSize || textPaint.textSize != bodySize) {
            titlePaint.textSize = titleSize
            textPaint.textSize = bodySize
            titleLayout = layout(title, titlePaint, textWidth)
            textLayout = layout(instruction, textPaint, textWidth)
        }
        val label = requireNotNull(titleLayout)
        val detail = requireNotNull(textLayout)
        val gap = context.dp(3)
        val cardHeight = 2 * padding + maxOf(context.dp(22), label.height + gap + detail.height)

        if (!placeCard(cardWidth, cardHeight, safeBottom)) {
            drawStandaloneArrow(canvas, safeBottom)
            return
        }
        drawArrow(canvas, targetRect.centerX().coerceIn(cardRect.left, cardRect.right),
            targetRect.centerY().coerceIn(cardRect.top, cardRect.bottom))
        paint.style = Paint.Style.FILL
        paint.color = AssistantSurface
        paint.alpha = (255 * opacity).roundToInt()
        canvas.drawRoundRect(cardRect, 12 * density, 12 * density, paint)
        titlePaint.alpha = paint.alpha
        textPaint.alpha = paint.alpha
        val rtl = layoutDirection == LAYOUT_DIRECTION_RTL
        val iconX = (if (rtl) cardRect.right - padding - context.dp(22) else cardRect.left + padding).roundToInt()
        val iconY = (cardRect.top + padding).roundToInt()
        iconDrawable?.apply {
            alpha = paint.alpha
            setBounds(iconX, iconY, iconX + context.dp(22), iconY + context.dp(22))
            draw(canvas)
        }
        canvas.save()
        canvas.translate(cardRect.left + padding + if (rtl) 0f else iconSpace, cardRect.top + padding)
        label.draw(canvas)
        canvas.translate(0f, (label.height + gap).toFloat())
        detail.draw(canvas)
        canvas.restore()
    }

    private fun layout(text: String, paint: TextPaint, width: Int) =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()

    private fun sp(value: Float) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

    private fun placeCard(cardWidth: Float, cardHeight: Float, safeBottom: Float): Boolean {
        val margin = 8 * density
        val gap = 23 * density
        val minX = viewportRect.left + margin
        val minY = viewportRect.top + margin
        val maxX = viewportRect.right - margin - cardWidth
        val maxY = safeBottom - margin - cardHeight
        if (minX > maxX || minY > maxY) return false

        val centeredX = (targetRect.centerX() - cardWidth / 2).coerceIn(minX, maxX)
        val centeredY = (targetRect.centerY() - cardHeight / 2).coerceIn(minY, maxY)
        fun fits(x: Float, y: Float): Boolean {
            if (x !in minX..maxX || y !in minY..maxY) return false
            cardRect.set(x, y, x + cardWidth, y + cardHeight)
            return obstacles.none { obstacle ->
                toLocal(obstacle, obstacleRect)
                RectF.intersects(cardRect, obstacleRect)
            }
        }
        val above = targetRect.top - gap - cardHeight
        val below = targetRect.bottom + gap
        return fits(centeredX, above) || fits(centeredX, below) ||
            fits(targetRect.left - gap - cardWidth, centeredY) ||
            fits(targetRect.right + gap, centeredY) ||
            fits(minX, above) || fits(maxX, above) || fits(minX, below) || fits(maxX, below)
    }

    private fun drawStandaloneArrow(canvas: Canvas, safeBottom: Float) {
        val distance = context.dp(26)
        val x = targetRect.centerX()
        val above = targetRect.top - distance
        val below = targetRect.bottom + distance
        val y = when {
            above > viewportRect.top -> above
            below < safeBottom -> below
            else -> return
        }
        if (obstacles.none {
            toLocal(it, obstacleRect)
            obstacleRect.contains(x, y)
        }) drawArrow(canvas, x, y)
    }

    private fun drawArrow(canvas: Canvas, startX: Float, startY: Float) {
        val tipX = startX.coerceIn(targetRect.left, targetRect.right)
        val tipY = startY.coerceIn(targetRect.top, targetRect.bottom)
        val distance = hypot(tipX - startX, tipY - startY)
        if (distance < 1f) return

        val dx = (tipX - startX) / distance
        val dy = (tipY - startY) / distance
        val head = 10 * density
        val backX = tipX - head * dx
        val backY = tipY - head * dy
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6f * density
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = Color.rgb(8, 58, 40)
        paint.alpha = (255 * opacity).roundToInt()
        canvas.drawLine(startX, startY, tipX, tipY, paint)
        paint.strokeWidth = 3.4f * density
        paint.color = Color.rgb(158, 255, 205)
        paint.alpha = (255 * opacity).roundToInt()
        canvas.drawLine(startX, startY, tipX, tipY, paint)
        path.rewind()
        path.moveTo(tipX, tipY)
        path.lineTo(backX + dy * head / 2, backY - dx * head / 2)
        path.lineTo(backX - dy * head / 2, backY + dx * head / 2)
        path.close()
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
    }

    private fun toLocal(bounds: ScreenBounds, out: RectF) {
        out.set(
            (bounds.left - origin[0]).toFloat(), (bounds.top - origin[1]).toFloat(),
            (bounds.right - origin[0]).toFloat(), (bounds.bottom - origin[1]).toFloat(),
        )
    }

    private fun animateOpacity(end: Float) {
        fade?.cancel()
        fade = ValueAnimator.ofFloat(opacity, end).apply {
            duration = 180L
            addUpdateListener {
                opacity = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun lerp(from: Float, to: Float, progress: Float) = from + (to - from) * progress
}
