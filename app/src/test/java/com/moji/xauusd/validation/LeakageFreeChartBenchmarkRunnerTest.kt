package com.moji.xauusd.validation

import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.ScreenshotTimestampConvention
import com.moji.xauusd.market.Candle
import org.junit.Assert.*
import org.junit.Test

class LeakageFreeChartBenchmarkRunnerTest {
    private val plot = BenchmarkPixelBounds(0, 0, 99, 99)

    private fun image(hashChar: Char, start: Long): Pair<ScreenshotChartGroundTruth, ScreenshotChartPrediction> {
        val hash = hashChar.toString().repeat(64)
        val candles = (0..2).map { index ->
            val close = 2400.0 + index
            BenchmarkCandle(
                BenchmarkPixelBounds(10 + index * 15, 20, 13 + index * 15, 35),
                Candle(start + index * 100L, close - 0.2, close + 0.3, close - 0.5, close)
            )
        }
        val truth = ScreenshotChartGroundTruth(
            datasetId = "independent-xauusd-v1",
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
        val prediction = ScreenshotChartPrediction(
            sourceImageSha256 = hash,
            timeframe = Timeframe.M5,
            timeAxisZoneId = "Europe/Berlin",
            timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
            imageWidthPx = 100,
            imageHeightPx = 100,
            plotBounds = plot,
            candles = candles,
            extractionVersion = "candidate-v1"
        )
        return truth to prediction
    }

    private val train = BenchmarkTimeWindow("train", 1_000L, 2_000L)
    private val validation = BenchmarkTimeWindow("validation", 2_000L, 3_000L)
    private val test = BenchmarkTimeWindow("test", 3_000L, 4_000L)

    @Test
    fun evaluatesEachChronologicalSplitSeparately() {
        val corpus = listOf(image('a', 1_100L), image('b', 2_100L), image('c', 3_100L))
        val report = LeakageFreeChartBenchmarkRunner.evaluate(
            corpus.map { it.first }, corpus.map { it.second }, train, validation, test
        ).getOrThrow()

        assertEquals(1, report.train.screenshotCount)
        assertEquals(1, report.validation.screenshotCount)
        assertEquals(1, report.test.screenshotCount)
        assertEquals(3, report.test.expectedCandleCount)
        assertEquals(1.0, report.test.precision, 0.0)
        assertEquals(1.0, report.test.recall, 0.0)
        assertEquals(1.0, report.test.f1Score, 0.0)
        assertEquals(1.0, report.test.exactCountRate, 0.0)
        assertEquals(0.0, report.test.meanOhlcMae!!, 0.0)
    }

    @Test
    fun rejectsMissingOrExtraPredictions() {
        val corpus = listOf(image('a', 1_100L), image('b', 2_100L), image('c', 3_100L))
        val missing = LeakageFreeChartBenchmarkRunner.evaluate(
            corpus.map { it.first }, corpus.dropLast(1).map { it.second }, train, validation, test
        )
        assertTrue(missing.isFailure)
        val extra = LeakageFreeChartBenchmarkRunner.evaluate(
            corpus.map { it.first }, corpus.map { it.second } + image('d', 4_100L).second,
            train, validation, test
        )
        assertTrue(extra.isFailure)
    }

    @Test
    fun rejectsDuplicateHashesAndSamplesCrossingTemporalBoundaries() {
        val corpus = listOf(image('a', 1_100L), image('b', 2_100L), image('c', 3_100L))
        val duplicateTruth = corpus.map { it.first } + corpus.first().first.copy(
            candles = corpus.first().first.candles.map { it.copy(
                candle = it.candle.copy(epochMillis = it.candle.epochMillis + 1L)
            ) }
        )
        val duplicatePrediction = corpus.map { it.second } + corpus.first().second
        assertTrue(LeakageFreeChartBenchmarkRunner.evaluate(
            duplicateTruth, duplicatePrediction, train, validation, test
        ).isFailure)

        val crossing = corpus.map { it.first }.toMutableList().apply {
            this[0] = this[0].copy(candles = this[0].candles.mapIndexed { index, item ->
                item.copy(candle = item.candle.copy(epochMillis = if (index == 2) 2_100L else 1_900L + index * 50L))
            })
        }
        assertTrue(LeakageFreeChartBenchmarkRunner.evaluate(
            crossing, corpus.map { it.second }, train, validation, test
        ).isFailure)
    }
}
