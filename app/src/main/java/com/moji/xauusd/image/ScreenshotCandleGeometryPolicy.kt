package com.moji.xauusd.image

/** Separates complete candle geometry from local screenshot ambiguities. */
data class ScreenshotCandleGeometrySelection(
    val completeCandidates: List<CandlePixelCandidate>,
    val visibleCandidateCount: Int,
    val incompleteCandidateCount: Int,
    val ignoredAmbiguousComponentCount: Int,
    val warnings: List<String>
)

object ScreenshotCandleGeometryPolicy {
    fun select(detection: CandlePixelDetectionResult): Result<ScreenshotCandleGeometrySelection> =
        runCatching {
            require(detection.reason == null) {
                detection.reason ?: "Candle geometry detection did not produce a usable result."
            }
            require(detection.candidates.isNotEmpty()) {
                "No visible candle candidates remain after geometry filtering."
            }

            val ordered = detection.candidates.sortedBy { it.left }
            val overlap = BooleanArray(ordered.size)
            for (index in 0 until ordered.lastIndex) {
                if (ordered[index].right >= ordered[index + 1].left) {
                    overlap[index] = true
                    overlap[index + 1] = true
                }
            }

            val overlapCount = overlap.count { it }
            val nonOverlapping = ordered.filterIndexed { index, _ -> !overlap[index] }
            val incomplete = nonOverlapping.filter { it.touchesPlotBoundary }
            val complete = nonOverlapping.filterNot { it.touchesPlotBoundary }
            val ambiguousCount = detection.rejectedColumnGroups + overlapCount

            require(complete.isNotEmpty()) {
                "Only incomplete or ambiguous candle candidates were visible; no complete OHLC can be read safely."
            }

            val warnings = mutableListOf<String>()
            if (incomplete.isNotEmpty()) {
                warnings += "${incomplete.size} کندل ناقصِ چسبیده به لبهٔ تصویر کنار گذاشته شد؛ کندل‌های سالم ادامهٔ پردازش شدند."
            }
            if (ambiguousCount > 0) {
                warnings += "$ambiguousCount جزء رنگی مبهم یا هم‌پوشان کنار گذاشته شد؛ اجزای مستقل و سالم حفظ شدند."
            }

            ScreenshotCandleGeometrySelection(
                completeCandidates = complete,
                visibleCandidateCount = detection.candidates.size,
                incompleteCandidateCount = incomplete.size,
                ignoredAmbiguousComponentCount = ambiguousCount,
                warnings = warnings
            )
        }
}
