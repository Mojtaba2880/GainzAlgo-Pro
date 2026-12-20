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

    private fun evidence(records: Map<Timeframe, ChartImageRecord>) = VerifiedScreenshotExtraction(
        sourceImageSha256ByTimeframe = records.mapValues { it.value.sha256 },
        visibleCandleCounts = records.keys.associateWith { 40 },
        priceAxisVerified = records.keys,
        timeAxisVerified = records.keys,
        ohlcSeriesVerified = records.keys
    )

    @Test fun noSignalWhenAnyRequiredChartIsMissing() {
        val result = AnalysisGate.evaluate(allRequired() - Timeframe.M5)
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("M5") })
    }

    @Test fun imageIntakeAloneNeverProducesAnAnalysis() {
        val result = AnalysisGate.evaluate(allRequired())
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("استخراج") })
        assertTrue(result.reasons.any { it.contains("داده مستقل") })
        assertTrue(result.reasons.any { it.contains("آماری") })
    }

    @Test fun poorImageQualityBlocksAnalysis() {
        val records = allRequired() + (Timeframe.M15 to record(Timeframe.M15, horizontal = false))
        val result = AnalysisGate.evaluate(records, true, true, true, evidence(records))
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("M15") })
    }

    @Test fun poorDailyChartBlocksWhenOptionalD1IsProvided() {
        val records = allRequired() + (Timeframe.D1 to record(Timeframe.D1, horizontal = false, resolution = false))
        val result = AnalysisGate.evaluate(records, true, true, true, evidence(records))
        assertFalse(result.mayAnalyze)
        assertTrue(result.reasons.any { it.contains("D1") })
    }

    @Test fun validEvidenceForAllIntradayChartsAllowsGateWhenIndependentChecksPass() {
        val records = allRequired()
        val result = AnalysisGate.evaluate(records, true, true, true, evidence(records))
        assertTrue(result.mayAnalyze)
    }

    @Test fun suppliedDailyChartMustHaveItsOwnHashAndAxisAndOhlcEvidence() {
        val records = allRequired() + (Timeframe.D1 to record(Timeframe.D1))
        val incomplete = evidence(allRequired())
        assertFalse(AnalysisGate.evaluate(records, true, true, true, incomplete).mayAnalyze)
        assertTrue(AnalysisGate.evaluate(records, true, true, true, evidence(records)).mayAnalyze)
    }

    @Test fun dailyEvidenceHashMustMatchItsSourceImage() {
        val records = allRequired() + (Timeframe.D1 to record(Timeframe.D1))
        val valid = evidence(records)
        val mismatched = VerifiedScreenshotExtraction(
            valid.sourceImageSha256ByTimeframe + (Timeframe.D1 to "c".repeat(64)),
            valid.visibleCandleCounts,
            valid.priceAxisVerified,
            valid.timeAxisVerified,
            valid.ohlcSeriesVerified
        )
        assertFalse(AnalysisGate.evaluate(records, true, true, true, mismatched).mayAnalyze)
    }
}
