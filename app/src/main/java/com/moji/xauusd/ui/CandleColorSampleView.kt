package com.moji.xauusd.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.min

/** Tap a visible candle body; returned sample coordinates refer to the original image. */
class CandleColorSampleView(
    context: Context,
    private val preview: Bitmap,
    private val sourceWidth: Int,
    private val sourceHeight: Int
) : View(context) {
    private val imageRect = RectF()
    private var selected: Point? = null
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 3f * resources.displayMetrics.density
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val scale = min(width.toFloat() / preview.width, height.toFloat() / preview.height)
        val drawWidth = preview.width * scale
        val drawHeight = preview.height * scale
        val left = (width - drawWidth) / 2f
        val top = (height - drawHeight) / 2f
        imageRect.set(left, top, left + drawWidth, top + drawHeight)
        canvas.drawColor(Color.rgb(25, 30, 38))
        canvas.drawBitmap(preview, null, imageRect, bitmapPaint)
        selected?.let { point ->
            val x = imageRect.left + point.x.toFloat() / sourceWidth * imageRect.width()
            val y = imageRect.top + point.y.toFloat() / sourceHeight * imageRect.height()
            val radius = 12f * resources.displayMetrics.density
            canvas.drawCircle(x, y, radius, markerPaint)
            canvas.drawLine(x - radius * 1.5f, y, x + radius * 1.5f, y, markerPaint)
            canvas.drawLine(x, y - radius * 1.5f, x, y + radius * 1.5f, markerPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP && imageRect.contains(event.x, event.y)) {
            val x = ((event.x - imageRect.left) / imageRect.width() * sourceWidth)
                .toInt().coerceIn(0, sourceWidth - 1)
            val y = ((event.y - imageRect.top) / imageRect.height() * sourceHeight)
                .toInt().coerceIn(0, sourceHeight - 1)
            selected = Point(x, y)
            invalidate()
            performClick()
            return true
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun selectedSourcePoint(): Point? = selected?.let { Point(it) }
}
