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

    @Test fun missingRequiredChartBlocksAnalysis() {
        val result = AnalysisGate.evaluate(allRequired() - Timeframe.M5)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("M5") })
    }

    @Test fun imageIntakeAloneDoesNotPretendCandleExtractionExists() {
        val result = AnalysisGate.evaluate(allRequired())
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("استخراج OHLC") })
    }

    @Test fun mismatchedMapKeyCannotAliasOneScreenshotIntoAnotherTimeframe() {
        val records = allRequired().toMutableMap()
        records[Timeframe.H4] = record(Timeframe.M5)

        val result = AnalysisGate.evaluate(records)

        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("H4") && it.contains("M5") })
    }

    @Test fun poorImageQualityBlocksAnalysis() {
        val records = allRequired() + (Timeframe.M15 to record(Timeframe.M15, horizontal = false))
        val result = AnalysisGate.evaluate(records)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("M15") })
    }

    @Test fun poorOptionalDailyImageDoesNotBlockRequiredTimeframes() {
        val records = allRequired() + (Timeframe.D1 to record(Timeframe.D1, horizontal = false, resolution = false))
        val result = AnalysisGate.evaluate(records)
        assertFalse(result.mayAnalyze) // Extraction evidence is still deliberately absent.
        assertFalse(result.reasons.any { it.contains("D1") })
    }

    @Test fun completeImageSetStillFailsClosedUntilRealExtractionPipelineExists() {
        val result = AnalysisGate.evaluate(allRequired())
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("استخراج OHLC") })
    }
}
