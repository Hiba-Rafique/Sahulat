package com.example.sahulat.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

internal enum class AssistantIcon {
    PIN, CAR, MOTO, AC, PRICE, HELP, REVIEW, CHECK, CLOSE, BACK, PLAY, PAUSE, MORE, ROUTE, SETTINGS, FLAG, MIC, SPEAKER;

    fun drawable(color: Int, size: Int): Drawable = object : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeWidth = 1.8f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val path = Path()

        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
        @Deprecated("Required by Drawable")
        override fun getOpacity() = PixelFormat.TRANSLUCENT

        override fun draw(canvas: Canvas) {
            canvas.save()
            canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
            canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            if (this@AssistantIcon == BACK && layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL) {
                canvas.translate(24f, 0f)
                canvas.scale(-1f, 1f)
            }
            fun line(x: Float, y: Float, endX: Float, endY: Float) =
                canvas.drawLine(x, y, endX, endY, paint)
            fun circle(x: Float, y: Float, radius: Float) = canvas.drawCircle(x, y, radius, paint)
            fun pathOf(vararg points: Float) {
                path.rewind()
                path.moveTo(points[0], points[1])
                for (index in 2 until points.size step 2) path.lineTo(points[index], points[index + 1])
                canvas.drawPath(path, paint)
            }
            when (this@AssistantIcon) {
                PIN -> {
                    path.rewind()
                    path.moveTo(12f, 22f)
                    path.cubicTo(8f, 18f, 5f, 14f, 5f, 9f)
                    path.cubicTo(5f, 0f, 19f, 0f, 19f, 9f)
                    path.cubicTo(19f, 14f, 16f, 18f, 12f, 22f)
                    canvas.drawPath(path, paint)
                    circle(12f, 9f, 2.5f)
                }
                CAR -> {
                    canvas.drawRoundRect(2f, 10f, 22f, 18f, 2f, 2f, paint)
                    pathOf(4f, 10f, 7f, 5f, 17f, 5f, 20f, 10f)
                    line(5f, 18f, 5f, 21f); line(19f, 18f, 19f, 21f)
                    line(5f, 14f, 7f, 14f); line(17f, 14f, 19f, 14f)
                }
                MOTO -> {
                    circle(5f, 17f, 3f); circle(19f, 17f, 3f)
                    pathOf(5f, 17f, 10f, 10f, 14f, 16f, 19f, 17f, 16f, 7f, 13f, 7f)
                    line(7f, 10f, 11f, 10f)
                }
                AC -> {
                    line(12f, 2f, 12f, 22f); line(3f, 7f, 21f, 17f); line(3f, 17f, 21f, 7f)
                    pathOf(8f, 4f, 12f, 8f, 16f, 4f); pathOf(8f, 20f, 12f, 16f, 16f, 20f)
                }
                PRICE -> {
                    canvas.drawRoundRect(2f, 6f, 22f, 18f, 2f, 2f, paint)
                    circle(12f, 12f, 2.8f); line(5f, 12f, 6f, 12f); line(18f, 12f, 19f, 12f)
                }
                HELP -> {
                    circle(12f, 12f, 9.5f)
                    path.rewind()
                    path.moveTo(9f, 9f)
                    path.cubicTo(9f, 5f, 16f, 6f, 15f, 10f)
                    path.quadTo(14f, 12f, 12f, 13f)
                    canvas.drawPath(path, paint)
                    line(12f, 17f, 12f, 17.2f)
                }
                REVIEW -> {
                    canvas.drawRoundRect(5f, 3f, 19f, 21f, 2f, 2f, paint)
                    line(9f, 8f, 15f, 8f); line(9f, 12f, 15f, 12f); line(9f, 16f, 15f, 16f)
                }
                CHECK -> pathOf(4f, 12f, 9f, 17f, 20f, 6f)
                CLOSE -> { line(6f, 6f, 18f, 18f); line(6f, 18f, 18f, 6f) }
                BACK -> { pathOf(12f, 5f, 5f, 12f, 12f, 19f); line(5f, 12f, 21f, 12f) }
                PLAY -> pathOf(8f, 4f, 20f, 12f, 8f, 20f, 8f, 4f)
                PAUSE -> { line(8f, 5f, 8f, 19f); line(16f, 5f, 16f, 19f) }
                MORE -> { circle(5f, 12f, 0.65f); circle(12f, 12f, 0.65f); circle(19f, 12f, 0.65f) }
                ROUTE -> { circle(5f, 18f, 2.5f); circle(19f, 6f, 2.5f); pathOf(8f, 18f, 13f, 18f, 13f, 6f, 16f, 6f) }
                SETTINGS -> {
                    line(4f, 6f, 20f, 6f); line(4f, 12f, 20f, 12f); line(4f, 18f, 20f, 18f)
                    line(8f, 3f, 8f, 9f); line(15f, 9f, 15f, 15f); line(10f, 15f, 10f, 21f)
                }
                FLAG -> pathOf(6f, 21f, 6f, 4f, 19f, 4f, 16f, 9f, 19f, 14f, 6f, 14f)
                MIC -> {
                    canvas.drawRoundRect(9f, 2f, 15f, 14f, 3f, 3f, paint)
                    path.rewind()
                    path.moveTo(5f, 11f)
                    path.cubicTo(5f, 21f, 19f, 21f, 19f, 11f)
                    canvas.drawPath(path, paint)
                    line(12f, 18f, 12f, 22f)
                    line(8f, 22f, 16f, 22f)
                }
                SPEAKER -> {
                    pathOf(3f, 9f, 7f, 9f, 12f, 5f, 12f, 19f, 7f, 15f, 3f, 15f, 3f, 9f)
                    canvas.drawArc(12f, 7f, 20f, 17f, -65f, 130f, false, paint)
                }
            }
            canvas.restore()
        }
    }
}
