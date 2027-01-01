package com.moji.xauusd.image

/**
 * Conservative connected-component detector for high-contrast chromatic candle geometry.
 *
 * It returns pixel candidates only: never OHLC, price, time, or candle direction. Components
 * that are too wide, too small, or lack a dense body are rejected. Real-chart validation and
 * a supported chart-style/color profile are still required before production use.
 */
data class CandlePixelCandidate(
    val left: Int,
    val right: Int,
    val highY: Int,
    val lowY: Int,
    val bodyTopY: Int,
    val bodyBottomY: Int,
    val dominantRgb: Int,
    val chromaticPixelCount: Int,
    /** True when the component touches the selected plot crop and may be clipped. */
    val touchesPlotBoundary: Boolean = false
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
    private const val GREEN_HUE_MIN_DEGREES = 90.0
    private const val GREEN_HUE_MAX_DEGREES = 165.0
    private const val RED_HUE_MAX_DEGREES = 12.0
    private const val RED_HUE_MIN_DEGREES = 348.0
    private const val MAX_PLOT_PIXELS = 4_000_000L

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
        plotBottom: Int,
        allowedRgbColors: Set<Int>? = null
    ): CandlePixelDetectionResult {
        if (width <= 0 || height <= 0 || width.toLong() * height.toLong() != pixels.size.toLong()) {
            return rejected("Pixel buffer dimensions are invalid.")
        }
        if (plotLeft < 0 || plotTop < 0 || plotRight >= width || plotBottom >= height ||
            plotLeft >= plotRight || plotTop >= plotBottom
        ) return rejected("Plot bounds are invalid or outside the image.")

        val plotWidth = plotRight - plotLeft + 1
        val plotHeight = plotBottom - plotTop + 1
        val plotAreaLong = plotWidth.toLong() * plotHeight.toLong()
        if (plotAreaLong > MAX_PLOT_PIXELS) {
            return rejected("Selected plot area exceeds the safe pixel-processing limit.")
        }
        val plotArea = plotAreaLong.toInt()

        if (allowedRgbColors != null && (allowedRgbColors.isEmpty() ||
                allowedRgbColors.any { it !in 0x000000..0xFFFFFF })) {
            return rejected("An explicit, non-empty 24-bit candle color profile is required.")
        }

        fun isCandleColor(argb: Int): Boolean {
            val alpha = (argb ushr 24) and 0xff
            if (alpha < 200) return false
            val rgb = argb and 0x00ffffff
            if (allowedRgbColors != null) return rgb in allowedRgbColors
            val red = (argb ushr 16) and 0xff
            val green = (argb ushr 8) and 0xff
            val blue = argb and 0xff
            val maximum = maxOf(red, green, blue)
            val minimum = minOf(red, green, blue)
            val spread = maximum - minimum
            if (maximum < MIN_MAX_CHANNEL || spread < MIN_CHANNEL_SPREAD) return false

            // Automatic mode is intentionally limited to the same conventional red/green
            // hue families accepted by CandlePixelColorProfileInference. This prevents
            // unrelated yellow/orange/blue annotations from being merged into the candle
            // candidate set and poisoning an otherwise supported chart palette. Explicit
            // user profiles still use exact RGB membership above.
            val hue = when (maximum) {
                red -> 60.0 * (((green - blue).toDouble() / spread) % 6.0)
                green -> 60.0 * ((blue - red).toDouble() / spread + 2.0)
                else -> 60.0 * ((red - green).toDouble() / spread + 4.0)
            }.let { if (it < 0.0) it + 360.0 else it }
            return hue in GREEN_HUE_MIN_DEGREES..GREEN_HUE_MAX_DEGREES ||
                hue <= RED_HUE_MAX_DEGREES || hue >= RED_HUE_MIN_DEGREES
        }

        // Eight-connected components avoid merging two candles merely because their
        // horizontal pixel columns touch while their colored pixels occupy separate rows.
        val visited = ByteArray(plotArea)
        val queue = IntArray(plotArea)
        val candidates = mutableListOf<CandlePixelCandidate>()
        var rejectedComponents = 0

        for (seed in 0 until plotArea) {
            if (visited[seed].toInt() != 0) continue
            val seedX = plotLeft + seed % plotWidth
            val seedY = plotTop + seed / plotWidth
            if (!isCandleColor(pixels[seedY * width + seedX])) {
                visited[seed] = 1
                continue
            }

            var head = 0
            var tail = 0
            queue[tail++] = seed
            visited[seed] = 1
            var left = seedX
            var right = seedX
            var highY = seedY
            var lowY = seedY
            var total = 0
            val rowCounts = IntArray(plotHeight)
            val colorCounts = HashMap<Int, Int>()

            while (head < tail) {
                val local = queue[head++]
                val x = plotLeft + local % plotWidth
                val y = plotTop + local / plotWidth
                val color = pixels[y * width + x]
                total++
                left = minOf(left, x)
                right = maxOf(right, x)
                highY = minOf(highY, y)
                lowY = maxOf(lowY, y)
                rowCounts[y - plotTop]++
                val rgb = color and 0x00ffffff
                colorCounts[rgb] = (colorCounts[rgb] ?: 0) + 1

                for (dy in -1..1) {
                    val ny = y + dy
                    if (ny !in plotTop..plotBottom) continue
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = x + dx
                        if (nx !in plotLeft..plotRight) continue
                        val neighbor = (ny - plotTop) * plotWidth + (nx - plotLeft)
                        if (visited[neighbor].toInt() != 0) continue
                        visited[neighbor] = 1
                        if (isCandleColor(pixels[ny * width + nx])) {
                            queue[tail++] = neighbor
                        }
                    }
                }
            }

            // Keep a valid candle-like component at the image edge in the visible
            // candidate count, but mark it incomplete. OHLC mapping must fail closed
            // because the unseen part of its body or wick cannot be reconstructed.
            val touchesPlotBoundary =
                left == plotLeft || right == plotRight || highY == plotTop || lowY == plotBottom

            val componentWidth = right - left + 1
            if (componentWidth !in 2..MAX_BODY_WIDTH) {
                rejectedComponents++
                continue
            }

            val rowThreshold = maxOf(2, kotlin.math.ceil(componentWidth * 0.45).toInt())
            val bodyRows = rowCounts.indices.filter { rowCounts[it] >= rowThreshold }
            if (bodyRows.isEmpty()) {
                rejectedComponents++
                continue
            }

            val bodyRuns = mutableListOf<IntRange>()
            var runStart = -1
            bodyRows.forEachIndexed { index, row ->
                if (runStart < 0) runStart = row
                val next = bodyRows.getOrNull(index + 1)
                if (next == null || next > row + 1) {
                    bodyRuns += runStart..row
                    runStart = -1
                }
            }
            val body = bodyRuns.maxByOrNull { it.last - it.first + 1 }
            if (body == null || body.last - body.first + 1 < MIN_BODY_HEIGHT ||
                highY > body.first + plotTop || lowY < body.last + plotTop
            ) {
                rejectedComponents++
                continue
            }

            val dominant = colorCounts.maxByOrNull { it.value }?.key
            if (dominant == null) {
                rejectedComponents++
                continue
            }
            candidates += CandlePixelCandidate(
                left = left,
                right = right,
                highY = highY,
                lowY = lowY,
                bodyTopY = body.first + plotTop,
                bodyBottomY = body.last + plotTop,
                dominantRgb = dominant,
                chromaticPixelCount = total,
                touchesPlotBoundary = touchesPlotBoundary
            )
        }

        val ordered = candidates.sortedBy { it.left }
        if (ordered.isEmpty()) return CandlePixelDetectionResult(
            emptyList(), rejectedComponents,
            "No unambiguous chromatic candle bodies were detected in the selected plot area."
        )
        // A horizontally overlapping pair is ambiguous: it may be a drawing annotation,
        // two stacked components, or merged candle geometry. Reject only the conflicting
        // components; keep independently separated candidates from the same screenshot.
        val overlaps = BooleanArray(ordered.size)
        for (index in 0 until ordered.lastIndex) {
            if (ordered[index].right >= ordered[index + 1].left) {
                overlaps[index] = true
                overlaps[index + 1] = true
            }
        }
        val safeCandidates = ordered.filterIndexed { index, _ -> !overlaps[index] }
        rejectedComponents += overlaps.count { it }
        if (safeCandidates.isEmpty()) {
            return CandlePixelDetectionResult(
                emptyList(),
                rejectedComponents,
                "Detected candle components overlap; no unambiguous candidates remain."
            )
        }
        return CandlePixelDetectionResult(safeCandidates, rejectedComponents, null)
    }

    private fun rejected(reason: String) = CandlePixelDetectionResult(emptyList(), 0, reason)
}
