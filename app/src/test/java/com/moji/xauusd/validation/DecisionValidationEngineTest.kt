package com.moji.xauusd.validation

import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.ChartTextAssessment
import com.moji.xauusd.market.*
import com.moji.xauusd.risk.RiskRewardPlan
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DecisionValidationEngineTest {
    private val now = Instant.parse("2026-12-19T14:00:00Z").toEpochMilli()
    private val hash = "a".repeat(64)

    private fun candles(timeframe: Timeframe): List<Candle> {
        val interval = when (timeframe) {
            Timeframe.D1 -> 86_400_000L
            Timeframe.H4 -> 14_400_000L
            Timeframe.H1 -> 3_600_000L
            Timeframe.M15 -> 900_000L
            Timeframe.M5 -> 300_000L
        }
        val lastOpen = now / interval * interval - interval
        val firstOpen = lastOpen - 49 * interval
        return (0 until 50).map { index ->
            val open = 2000.0 + index * 0.01
            Candle(firstOpen + index * interval, open, open + 1.0, open - 1.0, open + 0.2)
        }
    }

    private fun emptyEvidence(executionTimeframe: Timeframe = Timeframe.M5) = DecisionEvidence(
        emptyMap(), emptyMap(), emptyMap(), null, emptyMap(), null, null, null,
        executionTimeframe = executionTimeframe,
        selectedScenarioDirection = null,
        bullishScenarioEvaluated = false, bearishScenarioEvaluated = false,
        independentReviewPassed = false
    )

    @Test fun neverIssuesSignalFromEmptyEvidence() {
        val result = DecisionValidationEngine.evaluate(emptyEvidence(), now)
        assertFalse(result.mayIssueSignal)
        assertTrue(result.reasons.size >= 8)
    }

    @Test fun rejectsAnyExecutionTimeframeOtherThanM5() {
        val result = DecisionValidationEngine.evaluate(emptyEvidence(Timeframe.M15), now)
        assertFalse(result.mayIssueSignal)
        assertTrue(result.reasons.any { it.contains("فقط باید M5") })
    }

    @Test fun fullyValidatedEvidenceCanPassTheGate() {
        val required = listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        val images = required.associateWith { tf ->
            ChartImageRecord(tf, "${tf.name}.image", hash, 1600, 900, now - 60_000L, true, true)
        }
        val ocr = required.associateWith { tf ->
            ChartTextAssessment("XAUUSD ${tf.name}", "XAUUSD", tf.name,
                listOf("2000.0", "2001.0"), listOf("13:55", "14:00"), true, emptyList())
        }
        val extracted = required.associateWith { tf ->
            CandleExtractionEvidence(tf, hash, candles(tf), true, "extractor-v1", "candle-study-001", true)
        }
        val matches = required.associateWith { tf ->
            ChartFeedMatch(tf, hash, "reference-provider", "feed-study-001", true, 0.0, 0.1, 0L, 0L, true, 50, 50, 1.0, 1.0)
        }
        val feedBars = required.associate { tf ->
            val key = when (tf) {
                Timeframe.H4 -> "H4"
                Timeframe.H1 -> "H1"
                Timeframe.M15 -> "M15"
                Timeframe.M5 -> "M5"
                Timeframe.D1 -> "D1"
            }
            key to candles(tf)
        }
        val news = NewsFilterResult(NewsFilterStatus.CLEAR, listOf("clear"), null)
        val quote = MarketQuote("XAUUSD", 2000.0, 2000.2, 2000.1, 0.2,
            now - 10_000L, "ScoreCM", "open", false, 10L)
        val feed = MarketFeedSnapshot(quote, feedBars, now, true, emptyList(), news)
        val stats = StatisticalValidationEvidence(
            strategyVersion = "strategy-v1",
            datasetId = "historical-xauusd-oos-v1",
            periodStartMillis = now - 90L * 86_400_000L,
            periodEndMillis = now,
            outOfSampleTradeCount = 500,
            minimumRequiredOutOfSampleTrades = 200,
            calibrationSampleCount = 500,
            minimumRequiredCalibrationSamples = 200,
            walkForwardFoldCount = 5,
            minimumRequiredWalkForwardFolds = 5,
            sampleSizeStudyId = "power-study-001",
            calibrationStudyId = "calibration-study-001",
            costModelVersion = "cost-model-v1",
            minimumSampleStudyApproved = true,
            calibrationSetIndependent = true,
            executionCostsIncluded = true,
            winRate = 0.56,
            expectancyR = 0.2,
            expectancyLowerConfidenceBoundR = 0.05,
            profitFactor = 1.4,
            profitFactorLowerConfidenceBound = 1.1,
            maxDrawdownR = 3.0,
            confidenceIntervalMethod = "bootstrap percentile",
            brierScore = 0.18,
            validationReportHash = "b".repeat(64)
        )
        val risk = RiskRewardPlan(Direction.BULLISH, 2000.0, 1998.0, 2004.0, 2006.0,
            true, 2.0, 0.4, 2.4, 3.6, 5.6, 1.5, 2.33, 2002.0, 2000.4, 0.5, emptyList())
        val evidence = DecisionEvidence(
            images, ocr, extracted, feed, matches, news, stats, risk,
            executionTimeframe = Timeframe.M5,
            selectedScenarioDirection = Direction.BULLISH,
            bullishScenarioEvaluated = true,
            bearishScenarioEvaluated = true,
            independentReviewPassed = true
        )
        val result = DecisionValidationEngine.evaluate(evidence, now)
        assertTrue(result.reasons.joinToString(), result.mayIssueSignal)

        // D1 is ignored even when present, unreadable, and without extraction/feed evidence.
        val ignoredDailyImage = ChartImageRecord(Timeframe.D1, "D1.image", hash, 300, 100, now - 60_000L, false, false)
        val withIgnoredDailyChart = evidence.copy(images = evidence.images + (Timeframe.D1 to ignoredDailyImage))
        val dailyResult = DecisionValidationEngine.evaluate(withIgnoredDailyChart, now)
        assertTrue(dailyResult.reasons.joinToString(), dailyResult.mayIssueSignal)
    }
}
