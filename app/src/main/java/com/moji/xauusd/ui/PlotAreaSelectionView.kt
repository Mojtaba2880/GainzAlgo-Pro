package com.moji.xauusd.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.moji.xauusd.image.BitmapPlotBounds
import kotlin.math.max
import kotlin.math.min

/**
 * Drag-to-select plot region. The preview may be downsampled; returned coordinates
 * are mapped back to the original decoded screenshot dimensions.
 */
class PlotAreaSelectionView(
    context: Context,
    private val preview: Bitmap,
    private val sourceWidth: Int,
    private val sourceHeight: Int,
    private val initialBounds: BitmapPlotBounds? = null
) : View(context) {
    private val imageRect = RectF()
    private val selection = RectF()
    private var hasSelection = false
    private var initialSelectionApplied = false
    private var dragging = false
    private var anchorX = 0f
    private var anchorY = 0f
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint().apply { color = 0x66000000 }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.GREEN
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
        canvas.drawBitmap(preview, null, imageRect, imagePaint)
        if (!initialSelectionApplied && width > 0 && height > 0) {
            initialBounds?.takeIf { it.isInside(sourceWidth, sourceHeight) }?.let { bounds ->
                val sx = imageRect.width() / sourceWidth.toFloat()
                val sy = imageRect.height() / sourceHeight.toFloat()
                selection.set(
                    imageRect.left + bounds.left * sx,
                    imageRect.top + bounds.top * sy,
                    imageRect.left + (bounds.right + 1) * sx,
                    imageRect.top + (bounds.bottom + 1) * sy
                )
                hasSelection = true
            }
            initialSelectionApplied = true
        }
        if (hasSelection) {
            canvas.drawRect(imageRect.left, imageRect.top, imageRect.right, selection.top, shadePaint)
            canvas.drawRect(imageRect.left, selection.bottom, imageRect.right, imageRect.bottom, shadePaint)
            canvas.drawRect(imageRect.left, selection.top, selection.left, selection.bottom, shadePaint)
            canvas.drawRect(selection.right, selection.top, imageRect.right, selection.bottom, shadePaint)
            canvas.drawRect(selection, borderPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!imageRect.contains(event.x, event.y)) return false
                anchorX = event.x
                anchorY = event.y
                selection.set(event.x, event.y, event.x, event.y)
                hasSelection = true
                dragging = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                updateSelection(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                updateSelection(event.x, event.y)
                dragging = false
                invalidate()
                return true
            }
        }
        return true
    }

    private fun updateSelection(x: Float, y: Float) {
        val currentX = x.coerceIn(imageRect.left, imageRect.right)
        val currentY = y.coerceIn(imageRect.top, imageRect.bottom)
        selection.set(
            min(anchorX, currentX), min(anchorY, currentY),
            max(anchorX, currentX), max(anchorY, currentY)
        )
    }

    fun selectedBounds(): BitmapPlotBounds? {
        if (!hasSelection || imageRect.width() <= 0f || imageRect.height() <= 0f) return null
        val left = min(selection.left, selection.right).coerceIn(imageRect.left, imageRect.right)
        val right = max(selection.left, selection.right).coerceIn(imageRect.left, imageRect.right)
        val top = min(selection.top, selection.bottom).coerceIn(imageRect.top, imageRect.bottom)
        val bottom = max(selection.top, selection.bottom).coerceIn(imageRect.top, imageRect.bottom)
        val sx = sourceWidth.toFloat() / imageRect.width()
        val sy = sourceHeight.toFloat() / imageRect.height()
        val bounds = BitmapPlotBounds(
            left = (((left - imageRect.left) * sx).toInt()).coerceIn(0, sourceWidth - 1),
            top = (((top - imageRect.top) * sy).toInt()).coerceIn(0, sourceHeight - 1),
            right = (((right - imageRect.left) * sx).toInt()).coerceIn(0, sourceWidth - 1),
            bottom = (((bottom - imageRect.top) * sy).toInt()).coerceIn(0, sourceHeight - 1)
        )
        return bounds.takeIf {
            it.isInside(sourceWidth, sourceHeight) &&
                it.right - it.left + 1 >= 20 && it.bottom - it.top + 1 >= 20
        }
    }
}
