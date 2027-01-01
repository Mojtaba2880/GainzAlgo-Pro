package com.moji.xauusd.image

import com.moji.xauusd.market.CandleIndexSegment
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.LocalDateTime

class ScreenshotCandleSeriesMapperTest {
    private fun timeAxis(): CalibratedTimeAxisCandidate {
        val zone = ZoneId.of("UTC")
        val anchors = listOf(
            TimeAxisAnchor("20 Dec 2026 10:00", 100, 700, TimeAxisLabelKind.DATE_TIME, "", AxisAnchorPositionMethod.OCR_LINE_CENTER),
            TimeAxisAnchor("20 Dec 2026 10:05", 200, 700, TimeAxisLabelKind.DATE_TIME, "", AxisAnchorPositionMethod.OCR_LINE_CENTER),
            TimeAxisAnchor("20 Dec 2026 10:10", 300, 700, TimeAxisLabelKind.DATE_TIME, "", AxisAnchorPositionMethod.OCR_LINE_CENTER)
        )
        return (TimeAxisCalibrator.fit(anchors, 800, 900, zone, 1.0) as TimeAxisCalibrationResult.Candidate).calibration
    }
    private fun millis(hour: Int, minute: Int) =
        LocalDateTime.of(2026,12,20,hour,minute).atZone(ZoneId.of("UTC")).toInstant().toEpochMilli()
    private fun candidate(left: Int, right: Int) =
        ScreenshotOhlcCandidate(CandlePixelCandidate(left,right,120,280,160,240,0x20C060,40),2399.3,2399.9,2399.1,2399.7,CandlePixelDirection.BULLISH)

    @Test fun mapsOnlyExactVisibleBarsUsingDeclaredConvention() {
        val result = ScreenshotCandleSeriesMapper.map(
            listOf(candidate(100,100), candidate(200,200)),
            timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(result.isSuccess)
        assertEquals(millis(10,0), result.getOrThrow()[0].timestampEpochMillis)
        assertEquals(millis(10,5), result.getOrThrow()[1].timestampEpochMillis)
    }

    @Test fun barCloseConventionSubtractsExactlyOneDeclaredInterval() {
        val result = ScreenshotCandleSeriesMapper.map(
            listOf(candidate(100,100), candidate(200,200)),
            timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_CLOSE
        )
        assertTrue(result.isSuccess)
        assertEquals(millis(9,55), result.getOrThrow()[0].timestampEpochMillis)
        assertEquals(millis(10,0), result.getOrThrow()[1].timestampEpochMillis)
    }

    @Test fun segmentedMappingPreservesOnlyObservedCandlesAcrossUnclassifiedGaps() {
        val result = ScreenshotCandleSeriesMapper.mapSegmented(
            listOf(candidate(100,100), candidate(300,300)),
            timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )

        assertTrue(result.isSuccess)
        val series = result.getOrThrow()
        assertEquals(2, series.candles.size)
        assertEquals(listOf(
            CandleIndexSegment(0, 0),
            CandleIndexSegment(1, 1)
        ), series.segments)
        assertEquals(1, series.gaps.size)
        val gap = series.gaps.single()
        assertEquals(0, gap.afterCandleIndex)
        assertEquals(1, gap.beforeCandleIndex)
        assertEquals(1L, gap.unobservedBarIntervals)
        assertEquals(millis(10,0), series.candles[0].timestampEpochMillis)
        assertEquals(millis(10,10), series.candles[1].timestampEpochMillis)
    }

    @Test fun rejectsSessionGapRatherThanFillingUnseenBars() {
        val result = ScreenshotCandleSeriesMapper.map(
            listOf(candidate(100,100), candidate(300,300)),
            timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("not exactly the declared timeframe"))
    }

    @Test fun rejectsIrregularVisibleBarSpacingInsteadOfInventingMissingCandles() {
        val result = ScreenshotCandleSeriesMapper.map(
            listOf(candidate(100,100), candidate(250,250)),
            timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("not exactly the declared timeframe"))
    }

    @Test fun rejectsNonIncreasingCandlePixelCenters() {
        val result = ScreenshotCandleSeriesMapper.map(
            listOf(candidate(200,200), candidate(100,100)),
            timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(result.isFailure)
    }

    @Test fun rejectsClippedCandleGeometryBeforeAssigningScreenshotTime() {
        val clipped = candidate(100, 100).copy(
            pixelBounds = candidate(100, 100).pixelBounds.copy(touchesPlotBoundary = true)
        )

        val result = ScreenshotCandleSeriesMapper.mapSegmented(
            listOf(clipped), timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("touches the plot boundary"))
    }

    @Test fun rejectsOverlappingCandlePixelBoundsEvenWhenTheirLeftEdgesIncrease() {
        val result = ScreenshotCandleSeriesMapper.mapSegmented(
            listOf(candidate(100, 160), candidate(150, 250)),
            timeAxis(), 210_000L, ScreenshotTimestampConvention.BAR_OPEN
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("overlap"))
    }

    @Test fun rejectsMalformedOhlcAndBodyDirectionMismatchBeforeTimeMapping() {
        val malformedOhlc = candidate(100, 100).copy(high = 2399.2)
        val invalidOhlcResult = ScreenshotCandleSeriesMapper.mapSegmented(
            listOf(malformedOhlc), timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(invalidOhlcResult.isFailure)
        assertTrue(invalidOhlcResult.exceptionOrNull()?.message.orEmpty().contains("invalid OHLC"))

        val mismatchedDirection = candidate(100, 100).copy(direction = CandlePixelDirection.BEARISH)
        val directionResult = ScreenshotCandleSeriesMapper.mapSegmented(
            listOf(mismatchedDirection), timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(directionResult.isFailure)
        assertTrue(directionResult.exceptionOrNull()?.message.orEmpty().contains("conflicts"))
    }

    @Test fun mapsRelativeCandleOrderWithoutInventingChartTimestamps() {
        val result = ScreenshotCandleSeriesMapper.mapRelative(
            listOf(candidate(100,100), candidate(200,200), candidate(300,300)),
            300_000L
        )
        assertTrue(result.isSuccess)
        val candles = result.getOrThrow().candles
        assertEquals(3, candles.size)
        assertTrue(candles[0].timestampEpochMillis < candles[1].timestampEpochMillis)
        assertTrue(candles[1].timestampEpochMillis < candles[2].timestampEpochMillis)
        assertEquals(1, result.getOrThrow().segments.size)
        assertTrue(result.getOrThrow().gaps.isEmpty())
    }

    @Test fun rejectsCandlesOutsideTimeAnchorCoverage() {
        val result = ScreenshotCandleSeriesMapper.map(
            listOf(candidate(50,50)), timeAxis(), 300_000L, ScreenshotTimestampConvention.BAR_OPEN
        )
        assertTrue(result.isFailure)
    }
}
