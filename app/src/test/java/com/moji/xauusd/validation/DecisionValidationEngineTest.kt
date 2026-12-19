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

    private fun visibleCandleEvidence(timeframe: Timeframe, count: Int = 32): VisibleCandleCountEvidence {
        require(count > 0)
        val plot = ImagePixelBounds(left = 30, top = 40, right = 1570, bottom = 820)
        val availableSpan = plot.right - plot.left - 10
        val step = if (count > 1) availableSpan.toDouble() / (count - 1) else 0.0
        val boxes = (0 until count).map { index ->
            val left = if (index == count - 1) plot.right - 10
                else plot.left + (index * step).toInt()
            val right = if (index == count - 1) plot.right
                else if (index == 0) plot.left + 6 else left + 6
            ImagePixelBounds(left, 120, right, 700)
        }
        return VisibleCandleCountEvidence(
            sourceImageSha256 = hash,
            plotBounds = plot,
            candleBounds = boxes,
            detectorVersion = "visible-candle-detector-test-v1",
            verified = true
        )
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

    @Test fun rejectsCandleCloseTimestampOverflowAndInvalidReferenceTime() {
        val interval = 300_000L
        val lastAligned = Long.MAX_VALUE - (Long.MAX_VALUE % interval)
        val overflowingClose = (0 until 50).map { index ->
            val timestamp = lastAligned - (49L - index) * interval
            Candle(timestamp, 2000.0, 2001.0, 1999.0, 2000.5)
        }

        assertFalse(hasFreshLastCandleClose(overflowingClose, interval, now))
        assertTrue(hasFreshLastCandleClose(candles(Timeframe.M5), interval, now))
        assertFalse(hasFreshLastCandleClose(candles(Timeframe.M5), interval, 0L))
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
        // The screenshots in this regression fixture visibly contain 32 bars per timeframe.
        // The independent feed may have a larger history, but image-derived evidence remains exactly 32.
        val visibleCount = 32
        val extracted = required.associateWith { tf ->
            CandleExtractionEvidence(
                timeframe = tf,
                sourceImageSha256 = hash,
                candles = candles(tf).takeLast(visibleCount),
                visibleCandleCountEvidence = visibleCandleEvidence(tf, visibleCount),
                verified = true,
                extractionVersion = "extractor-v1",
                calibrationThresholdStudyId = "candle-study-001",
                calibrationThresholdStudyPassed = true
            )
        }
        val matches = required.associateWith { tf ->
            val screenshotTimestamps = extracted.getValue(tf).candles.map { it.epochMillis }
            ChartFeedMatch(tf, hash, "reference-provider", "feed-study-001", true, 0.0, 0.1, 0L, 0L, true,
                visibleCount, visibleCount, 1.0, 1.0, screenshotTimestamps)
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
            true, 2.0, 0.4, 2.4, 3.6, 5.6, 3.6 / 2.4, 5.6 / 2.4, 2002.0, 2000.4, 0.5, emptyList())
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

        // A screenshot may visibly contain fewer than 50 candles. The reference feed
        // can retain its separate history, but the screenshot-derived series must stay
        // exactly at the visible count and must not be padded from that feed.
        val threeVisibleCandles = required.associateWith { tf ->
            val original = extracted.getValue(tf)
            original.copy(
                candles = original.candles.takeLast(3),
                visibleCandleCountEvidence = visibleCandleEvidence(tf, 3)
            )
        }
        val threeVisibleMatches = required.associateWith { tf ->
            val timestamps = threeVisibleCandles.getValue(tf).candles.map { it.epochMillis }
            matches.getValue(tf).copy(
                overlapCount = 3,
                extractedCount = 3,
                matchedCandleTimestampsMillis = timestamps
            )
        }
        val fewVisibleBars = evidence.copy(
            extraction = threeVisibleCandles,
            feedMatches = threeVisibleMatches
        )
        val acceptedFewVisibleBars = DecisionValidationEngine.evaluate(fewVisibleBars, now)
        assertTrue(acceptedFewVisibleBars.reasons.joinToString(), acceptedFewVisibleBars.mayIssueSignal)
        assertEquals(3, fewVisibleBars.extraction.getValue(Timeframe.M5).candles.size)
        assertEquals(50, fewVisibleBars.feed!!.candlesByTimeframe.getValue("M5").size)

        // A 33rd extracted bar is rejected when only 32 candle detections are visible.
        val validM5Extraction = extracted.getValue(Timeframe.M5)
        val tooManyExtractedBars = evidence.copy(
            extraction = evidence.extraction + (Timeframe.M5 to validM5Extraction.copy(
                candles = candles(Timeframe.M5).takeLast(33)
            )),
            feedMatches = evidence.feedMatches + (Timeframe.M5 to matches.getValue(Timeframe.M5).copy(
                extractedCount = 33,
                overlapCount = 33,
                matchedCandleTimestampsMillis = candles(Timeframe.M5).takeLast(33).map { it.epochMillis }
            ))
        )
        val rejectedExtraBar = DecisionValidationEngine.evaluate(tooManyExtractedBars, now)
        assertFalse(rejectedExtraBar.mayIssueSignal)
        assertTrue(rejectedExtraBar.reasons.any { it.contains("تعداد و استخراج کندل‌های قابل‌مشاهده") })

        // A detector that reports 32 visible bars but extracts only 31 is equally invalid.
        val missingExtractedBar = evidence.copy(
            extraction = evidence.extraction + (Timeframe.M5 to validM5Extraction.copy(
                candles = validM5Extraction.candles.drop(1)
            )),
            feedMatches = evidence.feedMatches + (Timeframe.M5 to matches.getValue(Timeframe.M5).copy(
                extractedCount = 31,
                overlapCount = 31,
                overlapRatio = 1.0,
                matchedCandleTimestampsMillis = validM5Extraction.candles.drop(1).map { it.epochMillis }
            ))
        )
        val rejectedMissingBar = DecisionValidationEngine.evaluate(missingExtractedBar, now)
        assertFalse(rejectedMissingBar.mayIssueSignal)
        assertTrue(rejectedMissingBar.reasons.any { it.contains("تعداد و استخراج کندل‌های قابل‌مشاهده") })

        // Duplicate horizontal detections cannot inflate or ambiguously merge the candle count.
        val duplicateDetection = evidence.copy(
            extraction = evidence.extraction + (Timeframe.M5 to validM5Extraction.copy(
                visibleCandleCountEvidence = validM5Extraction.visibleCandleCountEvidence.copy(
                    candleBounds = validM5Extraction.visibleCandleCountEvidence.candleBounds.toMutableList().apply {
                        this[1] = this[0]
                    }
                )
            ))
        )
        val rejectedDuplicateDetection = DecisionValidationEngine.evaluate(duplicateDetection, now)
        assertFalse(rejectedDuplicateDetection.mayIssueSignal)
        assertTrue(rejectedDuplicateDetection.reasons.any { it.contains("تعداد و استخراج کندل‌های قابل‌مشاهده") })

        // Distinct boxes that touch/overlap horizontally are not accepted as two candles:
        // the same pixel column cannot contribute to two visible-candle detections.
        val overlappingDetection = evidence.copy(
            extraction = evidence.extraction + (Timeframe.M5 to validM5Extraction.copy(
                visibleCandleCountEvidence = validM5Extraction.visibleCandleCountEvidence.copy(
                    candleBounds = validM5Extraction.visibleCandleCountEvidence.candleBounds.toMutableList().apply {
                        this[1] = this[1].copy(left = this[0].right)
                    }
                )
            ))
        )
        val rejectedOverlappingDetection = DecisionValidationEngine.evaluate(overlappingDetection, now)
        assertFalse(rejectedOverlappingDetection.mayIssueSignal)
        assertTrue(rejectedOverlappingDetection.reasons.any { it.contains("تعداد و استخراج کندل‌های قابل‌مشاهده") })

        // A candle detection extending even one pixel beyond the price-plot bounds is invalid.
        val outOfPlotDetection = evidence.copy(
            extraction = evidence.extraction + (Timeframe.M5 to validM5Extraction.copy(
                visibleCandleCountEvidence = validM5Extraction.visibleCandleCountEvidence.copy(
                    candleBounds = validM5Extraction.visibleCandleCountEvidence.candleBounds.toMutableList().apply {
                        this[0] = this[0].copy(left = validM5Extraction.visibleCandleCountEvidence.plotBounds.left - 1)
                    }
                )
            ))
        )
        val rejectedOutOfPlotDetection = DecisionValidationEngine.evaluate(outOfPlotDetection, now)
        assertFalse(rejectedOutOfPlotDetection.mayIssueSignal)
        assertTrue(rejectedOutOfPlotDetection.reasons.any { it.contains("تعداد و استخراج کندل‌های قابل‌مشاهده") })

        // Pixel bounds are inclusive: a single-pixel vertical wick at chart resolution
        // is still one visible candle and must not disappear from the count.
        val onePixelWickBounds = validM5Extraction.visibleCandleCountEvidence.copy(
            candleBounds = validM5Extraction.visibleCandleCountEvidence.candleBounds.toMutableList().apply {
                val plot = validM5Extraction.visibleCandleCountEvidence.plotBounds
                this[0] = ImagePixelBounds(plot.left + 1, 120, plot.left + 1, 700)
            }
        )
        val onePixelWickEvidence = evidence.copy(
            extraction = evidence.extraction + (Timeframe.M5 to validM5Extraction.copy(
                visibleCandleCountEvidence = onePixelWickBounds
            ))
        )
        val acceptedOnePixelWick = DecisionValidationEngine.evaluate(onePixelWickEvidence, now)
        assertTrue(acceptedOnePixelWick.reasons.joinToString(), acceptedOnePixelWick.mayIssueSignal)

        // Equal aggregate counts do not prove the same bars were matched.
        // Every screenshot-derived timestamp must appear exactly once in the reference feed.
        val validM5Match = matches.getValue(Timeframe.M5)
        val changedTimestampMapping = evidence.copy(
            feedMatches = evidence.feedMatches + (Timeframe.M5 to validM5Match.copy(
                matchedCandleTimestampsMillis = validM5Match.matchedCandleTimestampsMillis.toMutableList().apply {
                    this[0] = this[0] - 300_000L
                }
            ))
        )
        val rejectedChangedTimestampMapping = DecisionValidationEngine.evaluate(changedTimestampMapping, now)
        assertFalse(rejectedChangedTimestampMapping.mayIssueSignal)
        assertTrue(rejectedChangedTimestampMapping.reasons.any { it.contains("تطبیق تصویر M5") })

        // Keep 50 feed rows, but replace one screenshot-visible timestamp with an older,
        // off-screen bar. The aggregate feed size and overlap count alone must not pass.
        val originalM5Feed = feed.candlesByTimeframe.getValue("M5")
        val removedVisibleTimestamp = extracted.getValue(Timeframe.M5).candles.first().epochMillis
        val replacementTimestamp = originalM5Feed.first().epochMillis - 300_000L
        val replacementOffscreenBar = originalM5Feed.first().copy(epochMillis = replacementTimestamp)
        val feedMissingOneVisibleBar = feed.copy(
            candlesByTimeframe = feed.candlesByTimeframe + ("M5" to (
                originalM5Feed.filterNot { it.epochMillis == removedVisibleTimestamp } + replacementOffscreenBar
            ).sortedBy { it.epochMillis })
        )
        assertEquals(50, feedMissingOneVisibleBar.candlesByTimeframe.getValue("M5").size)
        val rejectedFeedMissingVisibleBar = DecisionValidationEngine.evaluate(
            evidence.copy(feed = feedMissingOneVisibleBar), now
        )
        assertFalse(rejectedFeedMissingVisibleBar.mayIssueSignal)
        assertTrue(rejectedFeedMissingVisibleBar.reasons.any { it.contains("تطبیق تصویر M5") })

        // Exact timestamps and aggregate counts still cannot hide different OHLC.
        // The match metric must equal the computed worst Open/High/Low/Close deviation.
        val originalReferenceM5 = originalM5Feed.first { it.epochMillis == removedVisibleTimestamp }
        val slightlyDifferentReferenceM5 = originalReferenceM5.copy(
            high = originalReferenceM5.high + 0.07,
            close = originalReferenceM5.close + 0.05
        )
        val feedWithSmallPriceDeviation = feed.copy(
            candlesByTimeframe = feed.candlesByTimeframe + ("M5" to originalM5Feed.map {
                if (it.epochMillis == removedVisibleTimestamp) slightlyDifferentReferenceM5 else it
            })
        )
        val truthfulWithinTolerance = evidence.copy(
            feed = feedWithSmallPriceDeviation,
            feedMatches = evidence.feedMatches + (Timeframe.M5 to validM5Match.copy(
                priceDifference = 0.07,
                allowedPriceDifference = 0.10
            ))
        )
        assertTrue(
            DecisionValidationEngine.evaluate(truthfulWithinTolerance, now).reasons.joinToString(),
            DecisionValidationEngine.evaluate(truthfulWithinTolerance, now).mayIssueSignal
        )

        val understatedPriceDifference = truthfulWithinTolerance.copy(
            feedMatches = truthfulWithinTolerance.feedMatches + (Timeframe.M5 to
                truthfulWithinTolerance.feedMatches.getValue(Timeframe.M5).copy(priceDifference = 0.0))
        )
        val rejectedUnderstatedDeviation = DecisionValidationEngine.evaluate(understatedPriceDifference, now)
        assertFalse(rejectedUnderstatedDeviation.mayIssueSignal)
        assertTrue(rejectedUnderstatedDeviation.reasons.any { it.contains("تطبیق تصویر M5") })

        val materiallyDifferentReferenceM5 = originalReferenceM5.copy(
            high = originalReferenceM5.high + 0.11,
            close = originalReferenceM5.close + 0.05
        )
        val feedBeyondPriceTolerance = feed.copy(
            candlesByTimeframe = feed.candlesByTimeframe + ("M5" to originalM5Feed.map {
                if (it.epochMillis == removedVisibleTimestamp) materiallyDifferentReferenceM5 else it
            })
        )
        val beyondPriceTolerance = evidence.copy(
            feed = feedBeyondPriceTolerance,
            feedMatches = evidence.feedMatches + (Timeframe.M5 to validM5Match.copy(
                priceDifference = 0.11,
                allowedPriceDifference = 0.10
            ))
        )
        val rejectedBeyondTolerance = DecisionValidationEngine.evaluate(beyondPriceTolerance, now)
        assertFalse(rejectedBeyondTolerance.mayIssueSignal)
        assertTrue(rejectedBeyondTolerance.reasons.any { it.contains("تطبیق تصویر M5") })

        val missingSelectedScenario = DecisionValidationEngine.evaluate(
            evidence.copy(selectedScenarioDirection = null), now
        )
        assertFalse(missingSelectedScenario.mayIssueSignal)
        assertTrue(missingSelectedScenario.reasons.any { it.contains("سناریوی منتخب") })

        val conflictingSelectedScenario = DecisionValidationEngine.evaluate(
            evidence.copy(selectedScenarioDirection = Direction.BEARISH), now
        )
        assertFalse(conflictingSelectedScenario.mayIssueSignal)
        assertTrue(conflictingSelectedScenario.reasons.any { it.contains("مطابقت ندارد") })

        // D1 is optional, but when supplied it is validated as a context chart.
        // Its horizontal axis is dates, so intraday clock labels are not required.
        val d1Image = ChartImageRecord(Timeframe.D1, "D1.image", hash, 1600, 900, now - 60_000L, true, true)
        val d1Ocr = ChartTextAssessment(
            "XAUUSD D1", "XAUUSD", "D1", listOf("5668.04", "5470.99"),
            emptyList(), true, emptyList(), emptyList(), listOf("12 Mar 2026", "16 Apr 2026")
        )
        val dailyFeed = feed.copy(
            candlesByTimeframe = feed.candlesByTimeframe + ("D1" to candles(Timeframe.D1))
        )
        val withDailyChart = evidence.copy(
            feed = dailyFeed,
            images = evidence.images + (Timeframe.D1 to d1Image),
            ocr = evidence.ocr + (Timeframe.D1 to d1Ocr),
            extraction = evidence.extraction + (Timeframe.D1 to CandleExtractionEvidence(
                timeframe = Timeframe.D1,
                sourceImageSha256 = hash,
                candles = candles(Timeframe.D1).takeLast(32),
                visibleCandleCountEvidence = visibleCandleEvidence(Timeframe.D1, 32),
                verified = true,
                extractionVersion = "extractor-v1",
                calibrationThresholdStudyId = "daily-study-001",
                calibrationThresholdStudyPassed = true
            )),
            feedMatches = evidence.feedMatches + (Timeframe.D1 to ChartFeedMatch(
                Timeframe.D1, hash, "reference-provider", "daily-feed-study", true,
                0.0, 0.1, 0L, 0L, true, 32, 32, 1.0, 1.0,
                candles(Timeframe.D1).takeLast(32).map { it.epochMillis }
            ))
        )
        val dailyResult = DecisionValidationEngine.evaluate(withDailyChart, now)
        assertTrue(dailyResult.reasons.joinToString(), dailyResult.mayIssueSignal)
        val missingDailyFeed = withDailyChart.copy(feed = feed)
        val rejectedMissingDailyFeed = DecisionValidationEngine.evaluate(missingDailyFeed, now)
        assertFalse(rejectedMissingDailyFeed.mayIssueSignal)
        assertTrue(rejectedMissingDailyFeed.reasons.any { it.contains("فید مستقل") })
        val unreadableDaily = withDailyChart.copy(
            ocr = withDailyChart.ocr + (Timeframe.D1 to d1Ocr.copy(dateLabels = emptyList()))
        )
        val rejectedDaily = DecisionValidationEngine.evaluate(unreadableDaily, now)
        assertFalse(rejectedDaily.mayIssueSignal)
        assertTrue(rejectedDaily.reasons.any { it.contains("D1") })

        // A plan marked valid must still be internally consistent with its own prices and costs.
        val inconsistentRisk = evidence.copy(
            riskReward = risk.copy(target1R = risk.target1R + 0.5)
        )
        val rejectedRisk = DecisionValidationEngine.evaluate(inconsistentRisk, now)
        assertFalse(rejectedRisk.mayIssueSignal)
        assertTrue(rejectedRisk.reasons.any { it.contains("ریسک/بازده") })

        // Statistical evidence must not claim a validation period ending in the future.
        val futureDatedStats = evidence.copy(
            statistics = stats.copy(periodEndMillis = now + 86_400_000L)
        )
        val rejectedFutureStats = DecisionValidationEngine.evaluate(futureDatedStats, now)
        assertFalse(rejectedFutureStats.mayIssueSignal)
        assertTrue(rejectedFutureStats.reasons.any { it.contains("اعتبارسنجی آماری") })
    }
}
