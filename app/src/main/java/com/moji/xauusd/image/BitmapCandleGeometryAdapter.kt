package com.moji.xauusd.image

import android.graphics.Bitmap

/**
 * Android Bitmap bridge for the conservative pixel-geometry detector.
 *
 * Plot bounds must come from an explicit, independently validated chart-region selection.
 * This adapter never guesses the plot rectangle, chart theme, candle direction, price scale,
 * or timestamps. Its output is geometry only and must not be treated as OHLC.
 */
data class BitmapPlotBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    fun isInside(width: Int, height: Int): Boolean =
        left >= 0 && top >= 0 && right < width && bottom < height &&
            left < right && top < bottom
}

data class BitmapCandleGeometryResult(
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val plotBounds: BitmapPlotBounds,
    val detection: CandlePixelDetectionResult
)

/**
 * Copies only the selected plot rectangle (never the full screenshot) into a bounded
 * row-major pixel buffer, invokes the platform-independent detector, then restores
 * screenshot-relative coordinates. The detector enforces its 4-million-pixel cap.
 */
object BitmapCandleGeometryAdapter {
    fun detect(
        bitmap: Bitmap,
        plotBounds: BitmapPlotBounds,
        allowedRgbColors: Set<Int>? = null
    ): Result<BitmapCandleGeometryResult> {
        if (bitmap.isRecycled) {
            return Result.failure(IllegalArgumentException("Decoded chart bitmap has been recycled."))
        }
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0 || !plotBounds.isInside(width, height)) {
            return Result.failure(IllegalArgumentException("Explicit plot bounds are invalid for this bitmap."))
        }

        val cropWidth = plotBounds.right - plotBounds.left + 1
        val cropHeight = plotBounds.bottom - plotBounds.top + 1
        val area = cropWidth.toLong() * cropHeight.toLong()
        if (area > MAX_PLOT_PIXELS || area > Int.MAX_VALUE) {
            return Result.failure(IllegalArgumentException("Selected plot area exceeds the safe pixel-processing limit."))
        }

        return runCatching {
            val pixels = IntArray(area.toInt())
            bitmap.getPixels(
                pixels, 0, cropWidth,
                plotBounds.left, plotBounds.top,
                cropWidth, cropHeight
            )
            val local = CandlePixelGeometryDetector.detect(
                pixels = pixels,
                width = cropWidth,
                height = cropHeight,
                plotLeft = 0,
                plotTop = 0,
                plotRight = cropWidth - 1,
                plotBottom = cropHeight - 1,
                allowedRgbColors = allowedRgbColors
            )
            val absolute = local.copy(
                candidates = local.candidates.map { candidate ->
                    candidate.copy(
                        left = candidate.left + plotBounds.left,
                        right = candidate.right + plotBounds.left,
                        highY = candidate.highY + plotBounds.top,
                        lowY = candidate.lowY + plotBounds.top,
                        bodyTopY = candidate.bodyTopY + plotBounds.top,
                        bodyBottomY = candidate.bodyBottomY + plotBounds.top
                    )
                }
            )
            BitmapCandleGeometryResult(width, height, plotBounds, absolute)
        }
    }

    private const val MAX_PLOT_PIXELS = 4_000_000L
}
