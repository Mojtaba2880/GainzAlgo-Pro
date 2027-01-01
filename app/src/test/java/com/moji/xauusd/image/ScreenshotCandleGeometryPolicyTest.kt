package com.moji.xauusd.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotCandleGeometryPolicyTest {
    private fun candle(left: Int, clipped: Boolean = false) = CandlePixelCandidate(
        left = left,
        right = left + 4,
        highY = 10,
        lowY = 30,
        bodyTopY = 15,
        bodyBottomY = 25,
        dominantRgb = 0x20C060,
        chromaticPixelCount = 40,
        touchesPlotBoundary = clipped
    )

    @Test fun keepsCompleteCandidatesWhenOtherPartsAreClippedOrAmbiguous() {
        val detection = CandlePixelDetectionResult(
            candidates = listOf(candle(10), candle(20, clipped = true), candle(30)),
            rejectedColumnGroups = 2,
            reason = null
        )

        val selection = ScreenshotCandleGeometryPolicy.select(detection).getOrThrow()

        assertEquals(listOf(10, 30), selection.completeCandidates.map { it.left })
        assertEquals(3, selection.visibleCandidateCount)
        assertEquals(1, selection.incompleteCandidateCount)
        assertEquals(2, selection.ignoredAmbiguousComponentCount)
        assertEquals(2, selection.warnings.size)
    }

    @Test fun refusesOhlcWhenEveryVisibleCandidateIsClipped() {
        val detection = CandlePixelDetectionResult(
            candidates = listOf(candle(10, clipped = true)),
            rejectedColumnGroups = 0,
            reason = null
        )

        val result = ScreenshotCandleGeometryPolicy.select(detection)

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("no complete OHLC"))
    }
}
