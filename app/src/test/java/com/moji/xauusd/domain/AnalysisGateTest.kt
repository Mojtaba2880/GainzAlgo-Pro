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

    private fun evidence(records: Map<Timeframe, ChartImageRecord>, count: Int = 25) = VerifiedScreenshotExtraction(
        sourceImageSha256ByTimeframe = records.filterKeys { it != Timeframe.D1 }.mapValues { it.value.sha256 },
        visibleCandleCounts = records.filterKeys { it != Timeframe.D1 }.keys.associateWith { count },
        priceAxisVerified = setOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5),
        timeAxisVerified = setOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5),
        ohlcSeriesVerified = setOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
    )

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

    @Test fun poorImageQualityBlocksAnalysisEvenWithEvidence() {
        val records = allRequired() + (Timeframe.M15 to record(Timeframe.M15, horizontal = false))
        assertFalse(AnalysisGate.evaluate(records, evidence(records)).mayAnalyze)
    }

    @Test fun poorOptionalDailyImageBlocksWhenProvided() {
        val records = allRequired() + (Timeframe.D1 to record(Timeframe.D1, horizontal = false, resolution = false))
        assertFalse(AnalysisGate.evaluate(records, evidence(records)).mayAnalyze)
    }

    @Test fun matchingProvenanceEvidenceCanOpenGate() {
        val records = allRequired()
        assertTrue(AnalysisGate.evaluate(records, evidence(records)).mayAnalyze)
    }

    @Test fun staleImageHashCannotReuseExtractionEvidence() {
        val records = allRequired()
        val oldEvidence = evidence(records)
        val replaced = records + (Timeframe.M5 to record(Timeframe.M5).copy(sha256 = "c".repeat(64)))
        val result = AnalysisGate.evaluate(replaced, oldEvidence)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("استخراج OHLC") })
    }

    @Test fun fewerThanTenVisibleCandlesCannotOpenGate() {
        val records = allRequired()
        assertFalse(AnalysisGate.evaluate(records, evidence(records, count = 9)).mayAnalyze)
    }
}
