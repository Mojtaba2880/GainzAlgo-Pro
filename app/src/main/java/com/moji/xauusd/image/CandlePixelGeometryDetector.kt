package com.moji.xauusd.image

/**
 * Conservative geometry-only detector for high-contrast, chromatic candlestick bodies.
 *
 * This stage returns pixel geometry, not price, time, direction, or OHLC. It deliberately
 * rejects ambiguous/low-contrast columns. A supported-layout benchmark and calibrated
 * color/direction profile are required before these candidates can become trading inputs.
 */
data class CandlePixelCandidate(
    val left: Int,
    val right: Int,
    val highY: Int,
    val lowY: Int,
    val bodyTopY: Int,
    val bodyBottomY: Int,
    val dominantRgb: Int,
    val chromaticPixelCount: Int
)

data class CandlePixelDetectionResult(
    val candidates: List<CandlePixelCandidate>,
    val rejectedColumnGroups: Int,
    val reason: String?
)

object CandlePixelGeometryDetector {
    private const val MIN_CHANNEL_SPREAD = 48
    private const val MIN_MAX_CHANNEL = 88
    private const val MIN_BODY_HEIGHT = 2
    private const val MAX_BODY_WIDTH = 32

    /**
     * pixels must be a row-major ARGB array with exactly width * height entries.
     * Bounds are inclusive and expressed in the same pixel coordinate space.
     */
    fun detect(
        pixels: IntArray,
        width: Int,
        height: Int,
        plotLeft: Int,
        plotTop: Int,
        plotRight: Int,
        plotBottom: Int
    ): CandlePixelDetectionResult {
        if (width <= 0 || height <= 0 || pixels.size != width * height) {
            return rejected("Pixel buffer dimensions are invalid.")
        }
        if (plotLeft < 0 || plotTop < 0 || plotRight >= width || plotBottom >= height ||
            plotLeft >= plotRight || plotTop >= plotBottom
        ) return rejected("Plot bounds are invalid or outside the image.")

        fun isCandleColor(argb: Int): Boolean {
            val alpha = (argb ushr 24) and 0xff
            if (alpha < 200) return false
            val red = (argb ushr 16) and 0xff
            val green = (argb ushr 8) and 0xff
            val blue = argb and 0xff
            val maximum = maxOf(red, green, blue)
            val minimum = minOf(red, green, blue)
            return maximum >= MIN_MAX_CHANNEL && maximum - minimum >= MIN_CHANNEL_SPREAD
        }

        val activeColumns = BooleanArray(plotRight - plotLeft + 1)
        for (x in plotLeft..plotRight) {
            var count = 0
            for (y in plotTop..plotBottom) {
                if (isCandleColor(pixels[y * width + x]) && ++count >= MIN_BODY_HEIGHT) break
            }
            activeColumns[x - plotLeft] = count >= MIN_BODY_HEIGHT
        }

        val groups = mutableListOf<IntRange>()
        var start = -1
        for (index in activeColumns.indices) {
            if (activeColumns[index] && start < 0) start = index
            val atEnd = index == activeColumns.lastIndex
            if (start >= 0 && (!activeColumns[index] || atEnd)) {
                val end = if (activeColumns[index] && atEnd) index else index - 1
                groups += (start + plotLeft)..(end + plotLeft)
                start = -1
            }
        }

        val candidates = mutableListOf<CandlePixelCandidate>()
        var rejectedGroups = 0
        groups.forEach { group ->
            val groupWidth = group.last - group.first + 1
            if (groupWidth !in 2..MAX_BODY_WIDTH) {
                rejectedGroups++
                return@forEach
            }
            val rowCounts = IntArray(plotBottom - plotTop + 1)
            val colorCounts = HashMap<Int, Int>()
            var highY = plotBottom
            var lowY = plotTop
            var total = 0
            for (x in group) {
                for (y in plotTop..plotBottom) {
                    val color = pixels[y * width + x]
                    if (!isCandleColor(color)) continue
                    rowCounts[y - plotTop]++
                    colorCounts[color and 0x00ffffff] = (colorCounts[color and 0x00ffffff] ?: 0) + 1
                    highY = minOf(highY, y)
                    lowY = maxOf(lowY, y)
                    total++
                }
            }
            val rowThreshold = maxOf(2, kotlin.math.ceil(groupWidth * 0.45).toInt())
            val bodyRows = rowCounts.indices.filter { rowCounts[it] >= rowThreshold }
            if (bodyRows.isEmpty()) {
                rejectedGroups++
                return@forEach
            }
            // Choose the densest contiguous body run; isolated wick pixels remain outside it.
            val runs = mutableListOf<IntRange>()
            var runStart = -1
            bodyRows.forEachIndexed { index, row ->
                if (runStart < 0) runStart = row
                val next = bodyRows.getOrNull(index + 1)
                if (next == null || next > row + 1) {
                    runs += runStart..row
                    runStart = -1
                }
            }
            val body = runs.maxByOrNull { it.last - it.first + 1 } ?: run {
                rejectedGroups++
                return@forEach
            }
            if (body.last - body.first + 1 < MIN_BODY_HEIGHT || highY > body.first + plotTop ||
                lowY < body.last + plotTop
            ) {
                rejectedGroups++
                return@forEach
            }
            val dominant = colorCounts.maxByOrNull { it.value }?.key ?: run {
                rejectedGroups++
                return@forEach
            }
            candidates += CandlePixelCandidate(
                left = group.first,
                right = group.last,
                highY = highY,
                lowY = lowY,
                bodyTopY = body.first + plotTop,
                bodyBottomY = body.last + plotTop,
                dominantRgb = dominant,
                chromaticPixelCount = total
            )
        }

        val ordered = candidates.sortedBy { it.left }
        if (ordered.isEmpty()) return CandlePixelDetectionResult(
            emptyList(), rejectedGroups,
            "No unambiguous chromatic candle bodies were detected in the selected plot area."
        )
        if (ordered.zipWithNext().any { (a, b) -> a.right >= b.left }) {
            return rejected("Detected candle geometry overlaps; no candidates are accepted.")
        }
        return CandlePixelDetectionResult(ordered, rejectedGroups, null)
    }

    private fun rejected(reason: String) = CandlePixelDetectionResult(emptyList(), 0, reason)
}
