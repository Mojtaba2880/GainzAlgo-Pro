package com.moji.xauusd.validation

import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.market.Candle
import org.junit.Assert.*
import org.junit.Test

class ChartFeedMatcherTest {
    private val candles = (0 until 5).map { i ->
        Candle(i * 300_000L + 1, 2000.0 + i, 2001.0 + i, 1999.0 + i, 2000.5 + i)
    }
    private val calibration = FeedMatchCalibration("study-001", 0.01, 0L, 5, true, 1.0)

    @Test fun exactOverlappingCandlesMatchOnlyWithApprovedCalibration() {
        val result = ChartFeedMatcher.compare(Timeframe.M5, "a".repeat(64), candles, candles, "reference-feed", calibration)
        assertTrue(result.verified)
        assertTrue(result.matched)
    }

    @Test fun insufficientOverlapCannotBeVerified() {
        val result = ChartFeedMatcher.compare(Timeframe.M5, "a".repeat(64), candles, candles.take(2), "reference-feed", calibration)
        assertFalse(result.verified)
        assertFalse(result.matched)
    }

    @Test fun noCalibrationApprovalNeverProducesMatch() {
        val result = ChartFeedMatcher.compare(Timeframe.M5, "a".repeat(64), candles, candles, "reference-feed", calibration.copy(calibrationApproved = false))
        assertFalse(result.verified)
        assertFalse(result.matched)
    }
}
