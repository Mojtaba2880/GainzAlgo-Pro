package com.moji.xauusd.validation

import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.market.Candle
import com.moji.xauusd.image.ScreenshotTimestampConvention
import org.junit.Assert.*
import org.junit.Test

class ChartExtractionBenchmarkEvaluatorTest {
    private val hash = "a".repeat(64)
    private val plot = BenchmarkPixelBounds(0, 0, 99, 99)

    private fun bar(index: Int, x: Int, close: Double = 2400.0 + index): BenchmarkCandle {
        val open = close - 0.2
        return BenchmarkCandle(
            BenchmarkPixelBounds(x, 20, x + 3, 35),
            Candle(
                epochMillis = 1_767_600_000_000L + index * 300_000L,
                open = open,
                high = close + 0.3,
                low = open - 0.3,
                close = close
            )
        )
    }

    private fun truth(candles: List<BenchmarkCandle> = (0..2).map { bar(it, 10 + it * 15) }) =
        ScreenshotChartGroundTruth(
            datasetId = "raw-mt5-xauusd-m5-v1",
            annotationProtocolVersion = "1.0",
            sourceImageSha256 = hash,
            timeframe = Timeframe.M5,
            timeAxisZoneId = "Europe/Berlin",
            timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
            imageWidthPx = 100,
            imageHeightPx = 100,
            plotBounds = plot,
            candles = candles
        )

    private fun prediction(candles: List<BenchmarkCandle>) =
        ScreenshotChartPrediction(
            sourceImageSha256 = hash,
            timeframe = Timeframe.M5,
            timeAxisZoneId = "Europe/Berlin",
            timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
            imageWidthPx = 100,
            imageHeightPx = 100,
            plotBounds = plot,
            candles = candles,
            extractionVersion = "bitmap-candidate-1"
        )

    @Test fun exactExtractionProducesPerfectCountGeometryOhlcAndTimestampMetrics() {
        val expected = (0..2).map { bar(it, 10 + it * 15) }
        val report = ChartExtractionBenchmarkEvaluator.evaluate(truth(expected), prediction(expected))

        assertEquals(3, report.truePositive)
        assertEquals(0, report.falsePositive)
        assertEquals(0, report.falseNegative)
        assertEquals(1.0, report.precision, 1e-12)
        assertEquals(1.0, report.recall, 1e-12)
        assertEquals(1.0, report.f1Score, 1e-12)
        assertTrue(report.exactCandleCountMatch)
        assertEquals(1.0, report.meanBoundingBoxIoU!!, 1e-12)
        assertEquals(0.0, report.meanOhlcMae!!, 1e-12)
        assertEquals(0.0, report.meanTimestampErrorMillis!!, 1e-12)
    }

    @Test fun identifiesOneMissedCandleAndOneFalsePositiveWithoutDoubleMatching() {
        val expected = (0..2).map { bar(it, 10 + it * 15) }
        val detected = listOf(
            bar(0, 10),
            bar(2, 40),
            bar(3, 70)
        )
        val report = ChartExtractionBenchmarkEvaluator.evaluate(truth(expected), prediction(detected))

        assertEquals(2, report.truePositive)
        assertEquals(1, report.falsePositive)
        assertEquals(1, report.falseNegative)
        assertEquals(2.0 / 3.0, report.precision, 1e-12)
        assertEquals(2.0 / 3.0, report.recall, 1e-12)
        assertTrue(report.exactCandleCountMatch)
        assertEquals(0, report.absoluteCandleCountError)
    }

    @Test fun reportsOhlcAndTimestampErrorForMatchedBoxes() {
        val expected = (0..2).map { bar(it, 10 + it * 15) }
        val shifted = expected.map { item ->
            item.copy(candle = item.candle.copy(
                open = item.candle.open + 0.1,
                high = item.candle.high + 0.1,
                low = item.candle.low + 0.1,
                close = item.candle.close + 0.1,
                epochMillis = item.candle.epochMillis + 60_000L
            ))
        }
        val report = ChartExtractionBenchmarkEvaluator.evaluate(truth(expected), prediction(shifted))
        assertEquals(0.1, report.meanOhlcMae!!, 1e-9)
        assertEquals(60_000.0, report.meanTimestampErrorMillis!!, 0.0)
    }

    @Test fun rejectsDifferentImageHashEvenWhenDimensionsAndTimeframeMatch() {
        val error = runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(
                truth(),
                prediction((0..2).map { bar(it, 10 + it * 15) }).copy(sourceImageSha256 = "b".repeat(64))
            )
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("same screenshot SHA-256"))
    }

    @Test fun rejectsDifferentTimeframeTimezoneAndPlotBounds() {
        val expected = truth()
        val predicted = prediction((0..2).map { bar(it, 10 + it * 15) })
        assertTrue(runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(expected, predicted.copy(timeframe = Timeframe.H1))
        }.isFailure)
        assertTrue(runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(expected, predicted.copy(timeAxisZoneId = "UTC"))
        }.isFailure)
        assertTrue(runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(
                expected, predicted.copy(timestampConvention = ScreenshotTimestampConvention.BAR_CLOSE)
            )
        }.isFailure)
        assertTrue(runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(expected, predicted.copy(
                plotBounds = BenchmarkPixelBounds(1, 1, 99, 99)
            ))
        }.isFailure)
    }

    @Test fun supportsEmptyPredictionAsAllFalseNegatives() {
        val report = ChartExtractionBenchmarkEvaluator.evaluate(truth(), prediction(emptyList()))
        assertEquals(0, report.truePositive)
        assertEquals(0, report.falsePositive)
        assertEquals(3, report.falseNegative)
        assertEquals(0.0, report.precision, 0.0)
        assertEquals(0.0, report.recall, 0.0)
        assertEquals(0.0, report.f1Score, 0.0)
        assertNull(report.meanOhlcMae)
    }

    @Test fun rejectsBadIouThresholdAndOverlappingOrOutOfPlotLabels() {
        val expected = truth()
        val predicted = prediction((0..2).map { bar(it, 10 + it * 15) })
        assertTrue(runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(expected, predicted, Double.NaN)
        }.isFailure)
        val overlapping = expected.copy(candles = listOf(
            bar(0, 10), bar(1, 12), bar(2, 40)
        ))
        assertTrue(runCatching {
            ChartExtractionBenchmarkEvaluator.evaluate(overlapping, predicted)
        }.isFailure)
    }
}
