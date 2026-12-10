package com.example.sahulat.overlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.Button
import com.example.sahulat.R
import kotlin.math.roundToInt

internal val AssistantGreen = Color.rgb(0, 92, 66)
internal val AssistantInk = Color.rgb(17, 50, 37)
internal val AssistantSurface = Color.rgb(245, 251, 247)

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

internal class AssistantBubble(
    context: Context,
    onOpen: () -> Unit,
    private val onDrag: (dx: Float, dy: Float) -> Unit,
    private val onDragEnd: () -> Unit,
) : Button(context) {
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var dragging = false
    private var canceledTap = false

    init {
        setText(R.string.assistant_icon)
        contentDescription = context.getString(R.string.assistant_open)
        setTextSize(23f)
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(0, 0, 0, 0)
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        stateListAnimator = null
        elevation = context.dp(5).toFloat()
        backgroundTintList = null
        background = RippleDrawable(
            ColorStateList.valueOf(Color.argb(55, 255, 255, 255)),
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(AssistantGreen)
                setStroke(context.dp(2), Color.rgb(190, 241, 209))
            },
            null,
        )
        setOnClickListener { onOpen() }
    }

    fun setInstruction(instruction: String?, announce: Boolean) {
        if (stateDescription == instruction) return
        accessibilityLiveRegion =
            if (announce) ACCESSIBILITY_LIVE_REGION_POLITE else ACCESSIBILITY_LIVE_REGION_NONE
        stateDescription = instruction
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                dragging = false
                canceledTap = false
                isPressed = true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - startX
                val dy = event.rawY - startY
                if (!canceledTap && (dragging || dx * dx + dy * dy > touchSlop * touchSlop)) {
                    dragging = true
                    isPressed = false
                    onDrag(dx, dy)
                }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                canceledTap = true
                isPressed = false
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                if (dragging) {
                    onDragEnd()
                } else if (event.actionMasked == MotionEvent.ACTION_UP && !canceledTap) {
                    performClick()
                }
            }
        }
        return true
    }
}
