package com.moji.xauusd.market

import org.junit.Assert.*
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.BitmapPlotBounds
import com.moji.xauusd.image.CandlePixelCandidate
import com.moji.xauusd.image.ScreenshotExtractionCandidate
import com.moji.xauusd.image.ScreenshotTimestampConvention
import org.junit.Test
import kotlin.math.sin

class ImageOnlyScenarioEngineTest {
    private fun series(timeframe: String, direction: Double, count: Int = 40): ScreenshotTimeframeData {
        val interval = when (timeframe) {
            "D1" -> 86_400_000L
            "H4" -> 14_400_000L
            "H1" -> 3_600_000L
            "M15" -> 900_000L
            else -> 300_000L
        }
        val referenceM5End = 1_767_600_000_000L + 39L * 300_000L
        val start = referenceM5End - (count - 1L) * interval
        val candles = (0 until count).map { index ->
            val close = 2400.0 + direction * index * 0.18 + sin(index * 1.15) * 1.15
            val open = close - direction * 0.12 + sin(index * 0.7) * 0.08
            Candle(
                epochMillis = start + index * interval,
                open = open,
                high = maxOf(open, close) + 0.45,
                low = minOf(open, close) - 0.45,
                close = close
            )
        }
        return ScreenshotTimeframeData(
            timeframe = timeframe,
            sourceImageSha256 = when (timeframe) {
                "D1" -> "a"
                "H4" -> "b"
                "H1" -> "c"
                "M15" -> "d"
                else -> "e"
            }.repeat(64),
            timeAxisZoneId = "UTC",
            imageWidthPx = 1200,
            imageHeightPx = 800,
            plotBounds = ScreenshotPixelBounds(0, 0, 1000, 700),
            candlePixelBounds = candles.indices.map { index ->
                val left = 20 + index * 20
                ScreenshotPixelBounds(left, 120, left + 3, 650)
            },
            visibleCandleCount = candles.size,
            candles = candles,
            segments = listOf(CandleIndexSegment(0, candles.lastIndex)),
            lastVisibleCandleClosed = true,
            extractionVerified = true,
            priceAxisCalibrationVerified = true,
            timeAxisCalibrationVerified = true
        )
    }

    private fun validScreenshots() = mapOf(
        "H4" to series("H4", 1.0),
        "H1" to series("H1", 1.0),
        "M15" to series("M15", 1.0),
        "M5" to series("M5", 1.0)
    )

    @Test fun scenarioStrengthPercentagesAlwaysSumToOneHundred() {
        val result = ImageOnlyScenarioEngine.analyze(validScreenshots())
        assertTrue("Expected a valid image-only analysis: $result", result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertEquals(
            100.0,
            assessment.bullish.strengthPercent + assessment.bearish.strengthPercent + assessment.noTradePercent,
            1e-8
        )
        assertTrue(assessment.bullish.strengthPercent in 0.0..100.0)
        assertTrue(assessment.bearish.strengthPercent in 0.0..100.0)
        assertTrue(assessment.noTradePercent in 0.0..100.0)
        assertTrue(assessment.scoreLabel.contains("احتمال واقعی برد"))
    }

    @Test fun includesDescriptiveTemporalAnalysisFromTheLatestVisibleM5Segment() {
        val screenshots = validScreenshots()
        val m5 = screenshots.getValue("M5")
        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue("Expected a valid image-only analysis: $result", result is ImageOnlyScenarioResult.Valid)

        val temporal = (result as ImageOnlyScenarioResult.Valid).assessment.temporalAnalysis
        assertEquals(40, temporal.barCount)
        assertEquals(m5.candles.first().epochMillis, temporal.firstBarOpenMillis)
        assertEquals(m5.candles.last().epochMillis, temporal.lastBarOpenMillis)
        assertEquals("UTC", temporal.bucketZone)
        assertEquals(39, temporal.cadence.exactIntervals)
        assertTrue(temporal.sessions.any { it.sessionId == "LONDON" })
        // Forty bars on one day are not enough to call hour/weekday behavior statistically sampled.
        assertTrue(temporal.hourOfDay.none { it.sufficientlySampled })
        assertTrue(temporal.dayOfWeek.none { it.sufficientlySampled })
    }

    @Test fun usesTheExplicitM5ChartTimezoneForTemporalBuckets() {
        val screenshots = validScreenshots().toMutableMap()
        screenshots["M5"] = screenshots.getValue("M5").copy(timeAxisZoneId = "Asia/Tokyo")

        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue("Expected valid analysis: $result", result is ImageOnlyScenarioResult.Valid)

        val temporal = (result as ImageOnlyScenarioResult.Valid).assessment.temporalAnalysis
        assertEquals("Asia/Tokyo", temporal.bucketZone)
        // The fixture begins at 08:00 UTC, which is 17:00 in Tokyo.
        assertTrue(temporal.hourOfDay.any { it.bucket == "Hour 17" })
        assertTrue(temporal.dayOfWeek.any { it.bucket == "MONDAY" })
    }

    @Test fun rejectsAnInvalidM5ChartTimezoneInsteadOfFallingBackToUtc() {
        val screenshots = validScreenshots().toMutableMap()
        screenshots["M5"] = screenshots.getValue("M5").copy(timeAxisZoneId = "Not/ARealZone")

        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any {
            it.contains("منطقهٔ زمانی نمودار M5")
        })
    }

    @Test fun keepsReadableButUnalignedHigherTimeframeAndExcludesItFromCombinedVote() {
        val screenshots = validScreenshots().toMutableMap()
        val h4 = screenshots.getValue("H4")
        screenshots["H4"] = h4.copy(candles = h4.candles.map {
            it.copy(epochMillis = it.epochMillis - 2L * 24L * 60L * 60L * 1000L)
        })

        val result = ImageOnlyScenarioEngine.analyze(screenshots)

        assertTrue("A readable chart set should not be hard-rejected only for time offset: $result",
            result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertTrue(assessment.limitations.any {
            it.contains("H4") && it.contains("در رأی ترکیبی جهت بازار استفاده نمی‌شود")
        })
        // H4 is not silently combined with M5, while independent M5 analysis remains available.
        assertTrue(assessment.bullish.evidence.isNotEmpty() || assessment.bearish.evidence.isNotEmpty())
    }

    @Test fun keepsAnOlderOptionalDailyChartAndReportsItsSeparateContext() {
        val screenshots = validScreenshots().toMutableMap().toMutableMap()
        val daily = series("D1", 1.0).copy(candles = series("D1", 1.0).candles.map {
            it.copy(epochMillis = it.epochMillis - 10L * 24L * 60L * 60L * 1000L)
        })
        screenshots["D1"] = daily

        val result = ImageOnlyScenarioEngine.analyze(screenshots)

        assertTrue(result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertTrue(assessment.limitations.any {
            it.contains("D1") && it.contains("در رأی ترکیبی جهت بازار استفاده نمی‌شود")
        })
    }

    @Test fun acceptsHigherTimeframeBarsWithinTheirOwnTimeframeWindow() {
        val screenshots = validScreenshots().toMutableMap()
        val m5Last = screenshots.getValue("M5").candles.last().epochMillis
        for (timeframe in listOf("M15", "H1", "H4")) {
            val interval = when (timeframe) {
                "M15" -> 900_000L
                "H1" -> 3_600_000L
                else -> 14_400_000L
            }
            val data = screenshots.getValue(timeframe)
            val shift = (m5Last - data.candles.last().epochMillis).coerceIn(0L, interval)
            screenshots[timeframe] = data.copy(candles = data.candles.map {
                it.copy(epochMillis = it.epochMillis + shift)
            })
        }
        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue("Timeframe-close screenshots should be accepted: $result", result is ImageOnlyScenarioResult.Valid)
    }

    @Test fun rejectsSameSourceImageReusedAcrossTimeframes() {
        val screenshots = validScreenshots().toMutableMap()
        screenshots["H1"] = screenshots.getValue("H1").copy(
            sourceImageSha256 = screenshots.getValue("H4").sourceImageSha256
        )

        val result = ImageOnlyScenarioEngine.analyze(screenshots)

        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any { it.contains("تصویر تکراری") })
    }

    @Test fun rejectsAnyMismatchBetweenVisibleCandlesAndExtractedOhlc() {
        val screenshots = validScreenshots().toMutableMap()
        val m5 = screenshots.getValue("M5")
        screenshots["M5"] = m5.copy(visibleCandleCount = m5.visibleCandleCount + 1)
        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any { it.contains("برابر نیست") })
    }

    @Test fun rejectsUnverifiedImageExtractionAndAxisCalibration() {
        val screenshots = validScreenshots().toMutableMap()
        val h1 = screenshots.getValue("H1")
        screenshots["H1"] = h1.copy(priceAxisCalibrationVerified = false)
        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any { it.contains("محور قیمت") })
    }

    @Test fun rejectsOverlappingPixelDetectionsAndUnclosedRightmostCandle() {
        val overlapping = validScreenshots().toMutableMap()
        val m5 = overlapping.getValue("M5")
        val boxes = m5.candlePixelBounds.toMutableList()
        boxes[1] = boxes[1].copy(left = boxes[0].right)
        overlapping["M5"] = m5.copy(candlePixelBounds = boxes)
        val overlapResult = ImageOnlyScenarioEngine.analyze(overlapping)
        assertTrue(overlapResult is ImageOnlyScenarioResult.Rejected)
        assertTrue((overlapResult as ImageOnlyScenarioResult.Rejected).reasons.any { it.contains("هم‌پوشان") })

        val unfinished = validScreenshots().toMutableMap()
        unfinished["M5"] = unfinished.getValue("M5").copy(lastVisibleCandleClosed = false)
        val unfinishedResult = ImageOnlyScenarioEngine.analyze(unfinished)
        assertTrue(unfinishedResult is ImageOnlyScenarioResult.Rejected)
        assertTrue((unfinishedResult as ImageOnlyScenarioResult.Rejected).reasons.any { it.contains("بسته نشده") })
    }

    @Test fun scenarioUsesOnlyTheLatestContiguousSegmentAfterAnUnclassifiedGap() {
        val screenshotsWithGap = validScreenshots().toMutableMap()
        val originalM5 = screenshotsWithGap.getValue("M5")
        val splitIndex = 20
        val shiftedCandles = originalM5.candles.mapIndexed { index, candle ->
            if (index >= splitIndex) candle.copy(epochMillis = candle.epochMillis + 300_000L)
            else candle
        }
        screenshotsWithGap["M5"] = originalM5.copy(
            candles = shiftedCandles,
            segments = listOf(
                CandleIndexSegment(0, splitIndex - 1),
                CandleIndexSegment(splitIndex, shiftedCandles.lastIndex)
            )
        )

        val latestOnlyScreenshots = validScreenshots().toMutableMap()
        latestOnlyScreenshots["M5"] = originalM5.copy(
            candles = shiftedCandles.drop(splitIndex),
            candlePixelBounds = originalM5.candlePixelBounds.drop(splitIndex),
            visibleCandleCount = shiftedCandles.size - splitIndex,
            segments = listOf(CandleIndexSegment(0, shiftedCandles.size - splitIndex - 1))
        )

        val segmented = ImageOnlyScenarioEngine.analyze(screenshotsWithGap)
        val latestOnly = ImageOnlyScenarioEngine.analyze(latestOnlyScreenshots)
        assertTrue("Segmented input should remain analyzable when its latest segment is sufficient: $segmented",
            segmented is ImageOnlyScenarioResult.Valid)
        assertTrue(latestOnly is ImageOnlyScenarioResult.Valid)
        val actual = (segmented as ImageOnlyScenarioResult.Valid).assessment
        val expected = (latestOnly as ImageOnlyScenarioResult.Valid).assessment
        assertEquals(expected.referencePrice, actual.referencePrice, 0.0)
        assertEquals(expected.bullish.strengthPercent, actual.bullish.strengthPercent, 0.0)
        assertEquals(expected.bearish.strengthPercent, actual.bearish.strengthPercent, 0.0)
        assertEquals(expected.noTradePercent, actual.noTradePercent, 0.0)
        assertEquals(expected.bullish.evidence, actual.bullish.evidence)
        assertEquals(expected.bearish.evidence, actual.bearish.evidence)
        assertEquals(20, actual.temporalAnalysis.barCount)
        assertEquals(expected.temporalAnalysis, actual.temporalAnalysis)
        assertTrue(actual.limitations.any {
            it.contains("M5") && it.contains("فاصلهٔ زمانی نامشخص")
        })
    }

    @Test fun rejectsWhenLatestContiguousSegmentHasFewerThanTenCandles() {
        val screenshots = validScreenshots().toMutableMap()
        val m5 = screenshots.getValue("M5")
        val splitIndex = 35
        val shifted = m5.candles.mapIndexed { index, candle ->
            if (index >= splitIndex) candle.copy(epochMillis = candle.epochMillis + 300_000L)
            else candle
        }
        screenshots["M5"] = m5.copy(
            candles = shifted,
            segments = listOf(
                CandleIndexSegment(0, splitIndex - 1),
                CandleIndexSegment(splitIndex, shifted.lastIndex)
            )
        )

        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any {
            it.contains("آخرین بخش پیوسته") && it.contains("۱۰ کندل")
        })
    }

    @Test fun rejectsUnclassifiedGapThatIsNotAnExactTimeframeMultiple() {
        val screenshots = validScreenshots().toMutableMap()
        val m5 = screenshots.getValue("M5")
        val splitIndex = 20
        val shifted = m5.candles.mapIndexed { index, candle ->
            if (index >= splitIndex) candle.copy(epochMillis = candle.epochMillis + 60_000L)
            else candle
        }
        screenshots["M5"] = m5.copy(
            candles = shifted,
            segments = listOf(
                CandleIndexSegment(0, splitIndex - 1),
                CandleIndexSegment(splitIndex, shifted.lastIndex)
            )
        )

        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any {
            it.contains("مضرب صحیح تایم‌فریم")
        })
    }

    @Test fun scenarioNeverUsesCloseBrokenSwingAsAnInvalidationLevel() {
        val screenshots = validScreenshots().toMutableMap()
        val m5 = screenshots.getValue("M5")
        val previous = m5.candles.dropLast(1)
        val finalBar = m5.candles.last().copy(
            open = 2301.0,
            high = 2302.0,
            low = 2298.0,
            close = 2300.0
        )
        val dumpedCandles = previous + finalBar
        val structure = MarketStructureEngine.analyze(dumpedCandles)
        assertTrue(structure.dataValid)
        assertTrue(
            "The fixture must make the last confirmed swing low stale and above the final close.",
            structure.latestConfirmedSwingLow!! > finalBar.close
        )
        assertTrue(
            "Every prior swing low above the final close must be close-broken, not active.",
            structure.activeSwingLows.none { it.price > finalBar.close }
        )
        screenshots["M5"] = m5.copy(candles = dumpedCandles)

        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue("The scenario should remain valid with unavailable bullish invalidation: $result",
            result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment

        assertEquals(finalBar.close, assessment.referencePrice, 0.0)
        assertNull("A broken swing above price must not be used as bullish invalidation.",
            assessment.bullish.invalidationLevel)
        assessment.bullish.invalidationLevel?.let {
            assertTrue(it < assessment.referencePrice)
        }
        assessment.bearish.invalidationLevel?.let {
            assertTrue("Bearish invalidation must be above reference price.", it > assessment.referencePrice)
        }
        assessment.bullish.activationLevel?.let {
            assertTrue("Bullish activation must be above reference price.", it > assessment.referencePrice)
        }
        assessment.bearish.activationLevel?.let {
            assertTrue("Bearish activation must be below reference price.", it < assessment.referencePrice)
        }
        assertTrue(assessment.bullish.targetCandidates.all { it > assessment.referencePrice })
        assertTrue(assessment.bearish.targetCandidates.all { it < assessment.referencePrice })
    }

    @Test fun brokerOrLiveFeedIsNotAnInputToImageOnlyScenarioEngine() {
        val result = ImageOnlyScenarioEngine.analyze(validScreenshots())
        assertTrue(result is ImageOnlyScenarioResult.Valid)
    }

    @Test fun optionalDailyImageWithInvalidTimezoneIsIgnoredWithoutBlockingCoreAnalysis() {
        val screenshots = validScreenshots().toMutableMap()
        screenshots["D1"] = series("D1", -1.0).copy(timeAxisZoneId = "Not/ARealZone")

        val result = ImageOnlyScenarioEngine.analyze(screenshots)

        assertTrue("An invalid optional D1 timezone must not block required timeframes: $result",
            result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertTrue(assessment.limitations.any {
            it.contains("D1") && it.contains("منطقهٔ زمانی محور D1 نامعتبر است")
        })
    }

    @Test fun malformedOptionalDailyImageIsIgnoredWithoutBlockingCoreAnalysis() {
        val screenshots = validScreenshots().toMutableMap()
        screenshots["D1"] = series("D1", -1.0).copy(
            extractionVerified = false,
            priceAxisCalibrationVerified = false,
            timeAxisCalibrationVerified = false
        )
        val result = ImageOnlyScenarioEngine.analyze(screenshots)
        assertTrue("Optional D1 must not block required timeframes: $result", result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertTrue(assessment.limitations.any { it.contains("D1") })
    }

    private fun extractionCandidate(timeframe: String, slope: Double): ScreenshotExtractionCandidate {
        val data = series(timeframe, slope)
        return ScreenshotExtractionCandidate(
            sourceImageSha256 = data.sourceImageSha256,
            timeframe = Timeframe.valueOf(timeframe),
            timeAxisZoneId = "UTC",
            timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
            imageWidthPx = data.imageWidthPx,
            imageHeightPx = data.imageHeightPx,
            plotBounds = BitmapPlotBounds(0, 0, 1000, 700),
            candles = data.candles,
            candlePixelBounds = data.candlePixelBounds.map {
                CandlePixelCandidate(
                    left = it.left, right = it.right,
                    highY = it.top, lowY = it.bottom,
                    bodyTopY = it.top, bodyBottomY = it.bottom,
                    dominantRgb = 0x20c060, chromaticPixelCount = 20
                )
            },
            segments = data.segments,
            timeGaps = emptyList(),
            priceAxisResidualPixels = 0.2,
            timeAxisResidualPixels = 0.2,
            detectedCandleCount = data.visibleCandleCount
        )
    }

    @Test fun candidatePreviewExcludesRightmostCandleAndNeverClaimsVerifiedSignal() {
        val candidates = mapOf(
            "H4" to extractionCandidate("H4", 1.0),
            "H1" to extractionCandidate("H1", 1.0),
            "M15" to extractionCandidate("M15", 1.0),
            "M5" to extractionCandidate("M5", 1.0)
        )
        val result = ImageOnlyScenarioEngine.analyzeCandidatePreview(candidates)
        assertTrue("Expected candidate preview: $result", result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertEquals(39, assessment.temporalAnalysis.barCount)
        assertEquals(
            100.0,
            assessment.bullish.strengthPercent + assessment.bearish.strengthPercent + assessment.noTradePercent,
            1e-8
        )
        assertTrue(assessment.scoreLabel.contains("نه سیگنال"))
        assertTrue(assessment.limitations.any { it.contains("مجاز نیست") })
    }

    @Test fun candidatePreviewContinuesWithM5WhenHigherTimeframeScreenshotsAreUnavailable() {
        val result = ImageOnlyScenarioEngine.analyzeCandidatePreview(
            mapOf("M5" to extractionCandidate("M5", 1.0))
        )

        assertTrue("M5-only preview should remain available: $result", result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertEquals(39, assessment.temporalAnalysis.barCount)
        assertTrue(assessment.limitations.any { it.contains("H4") && it.contains("موجود نیست") })
        assertTrue(assessment.limitations.any { it.contains("H1") && it.contains("موجود نیست") })
        assertTrue(assessment.limitations.any { it.contains("M15") && it.contains("موجود نیست") })
    }


    @Test fun candidatePreviewSkipsAnUnconvertibleHigherTimeframeAndKeepsM5() {
        val candidates = mapOf(
            "H4" to extractionCandidate("H4", 1.0).copy(segments = emptyList()),
            "H1" to extractionCandidate("H1", 1.0),
            "M15" to extractionCandidate("M15", 1.0),
            "M5" to extractionCandidate("M5", 1.0)
        )

        val result = ImageOnlyScenarioEngine.analyzeCandidatePreview(candidates)

        assertTrue("An unconvertible optional H4 must not block M5: $result", result is ImageOnlyScenarioResult.Valid)
        val assessment = (result as ImageOnlyScenarioResult.Valid).assessment
        assertTrue(assessment.limitations.any { it.contains("H4") && it.contains("کنار گذاشته شد") })
    }
    @Test fun candidatePreviewRejectsWhenDroppingLatestCandleLeavesInsufficientHistory() {
        val shortM5 = series("M5", 1.0, count = 10)
        val candidates = mapOf(
            "H4" to extractionCandidate("H4", 1.0),
            "H1" to extractionCandidate("H1", 1.0),
            "M15" to extractionCandidate("M15", 1.0),
            "M5" to ScreenshotExtractionCandidate(
                sourceImageSha256 = "e".repeat(64),
                timeframe = Timeframe.M5,
                timeAxisZoneId = "UTC",
                timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
                imageWidthPx = 1200,
                imageHeightPx = 800,
                plotBounds = BitmapPlotBounds(0, 0, 1000, 700),
                candles = shortM5.candles,
                candlePixelBounds = shortM5.candlePixelBounds.map {
                    CandlePixelCandidate(it.left, it.right, it.top, it.bottom, it.top, it.bottom, 0x20c060, 20)
                },
                segments = listOf(CandleIndexSegment(0, 9)),
                timeGaps = emptyList(),
                priceAxisResidualPixels = 0.2,
                timeAxisResidualPixels = 0.2,
                detectedCandleCount = 10
            )
        )
        val result = ImageOnlyScenarioEngine.analyzeCandidatePreview(candidates)
        assertTrue(result is ImageOnlyScenarioResult.Rejected)
        assertTrue((result as ImageOnlyScenarioResult.Rejected).reasons.any { it.contains("۱۰ کندل") })
    }

}
