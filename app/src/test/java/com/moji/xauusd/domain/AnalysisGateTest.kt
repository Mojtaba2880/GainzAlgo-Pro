package com.moji.xauusd.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalysisGateTest {
    private fun record(tf: Timeframe, horizontal: Boolean = true, resolution: Boolean = true) = ChartImageRecord(
        timeframe = tf,
        relativePath = "${tf.name}.image",
        sha256 = "b".repeat(64),
        widthPx = 1600,
        heightPx = 900,
        savedAtEpochMs = 1L,
        horizontalLayout = horizontal,
        resolutionAdequate = resolution
    )

    private fun allRequired() = listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        .associateWith { record(it) }

    @Test fun noAnalysisWhenAnyRequiredChartIsMissing() {
        val result = AnalysisGate.evaluate(allRequired() - Timeframe.M5, candleExtractionVerified = true)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("M5") })
    }

    @Test fun imageIntakeAloneDoesNotPretendCandleExtractionExists() {
        val result = AnalysisGate.evaluate(allRequired())
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("استخراج و کالیبراسیون OHLC") })
        assertFalse(result.reasons.any { it.contains("بروکر") || it.contains("فید مستقل") })
        assertFalse(result.reasons.any { it.contains("آماری") || it.contains("کالیبراسیون احتمال") })
    }

    @Test fun poorImageQualityBlocksAnalysis() {
        val records = allRequired() + (Timeframe.M15 to record(Timeframe.M15, horizontal = false))
        val result = AnalysisGate.evaluate(records, candleExtractionVerified = true)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("M15") })
    }

    @Test fun poorDailyChartBlocksWhenOptionalD1IsProvided() {
        val records = allRequired() + (Timeframe.D1 to record(Timeframe.D1, horizontal = false, resolution = false))
        val result = AnalysisGate.evaluate(records, candleExtractionVerified = true)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("D1") })
    }

    @Test fun verifiedScreenshotExtractionIsSufficientForTheImageAnalysisGate() {
        val result = AnalysisGate.evaluate(allRequired(), candleExtractionVerified = true)
        assertTrue(result.reasons.joinToString(), result.mayAnalyze)
    }
}
