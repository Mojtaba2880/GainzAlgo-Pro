package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test

class ScreenshotOhlcPixelMapperTest {
    private fun calibration(): PriceAxisCalibrationCandidate {
        val anchors = listOf(
            PriceAxisAnchor(2400.0, "2400.0", 1500, 100, PriceAxisSide.RIGHT, "2400.0", AxisAnchorPositionMethod.OCR_LINE_CENTER),
            PriceAxisAnchor(2399.0, "2399.0", 1500, 300, PriceAxisSide.RIGHT, "2399.0", AxisAnchorPositionMethod.OCR_LINE_CENTER),
            PriceAxisAnchor(2398.0, "2398.0", 1500, 500, PriceAxisSide.RIGHT, "2398.0", AxisAnchorPositionMethod.OCR_LINE_CENTER)
        )
        return (PriceAxisCalibrator.fit(anchors, 1600, 800, 1.0) as PriceAxisCalibrationResult.Candidate).calibration
    }

    @Test fun mapsBullishAndBearishBodiesUsingExplicitColorSemantics() {
        val green = 0x20C060
        val red = 0xE04444
        val candidates = listOf(
            CandlePixelCandidate(10, 14, 120, 280, 160, 240, green, 40),
            CandlePixelCandidate(20, 24, 180, 340, 220, 300, red, 40)
        )
        val result = ScreenshotOhlcPixelMapper.map(
            candidates,
            CandlePixelColorProfile(mapOf(green to CandlePixelDirection.BULLISH, red to CandlePixelDirection.BEARISH)),
            calibration()
        )
        assertTrue(result.isSuccess)
        val candles = result.getOrThrow()
        assertEquals(2399.3, candles[0].open, 1e-8)
        assertEquals(2399.7, candles[0].close, 1e-8)
        assertEquals(2399.9, candles[0].high, 1e-8)
        assertEquals(2399.1, candles[0].low, 1e-8)
        assertEquals(2399.4, candles[1].open, 1e-8)
        assertEquals(2399.0, candles[1].close, 1e-8)
    }

    @Test fun acceptsMultipleObservedJpegShadesForEachDirection() {
        val greenA = 0x20C060
        val greenB = 0x24C365
        val redA = 0xE04444
        val redB = 0xE64A49
        val candidates = listOf(
            CandlePixelCandidate(10, 14, 120, 280, 160, 240, greenA, 40),
            CandlePixelCandidate(20, 24, 180, 340, 220, 300, redB, 40)
        )
        val profile = CandlePixelColorProfile(
            mapOf(
                greenA to CandlePixelDirection.BULLISH,
                greenB to CandlePixelDirection.BULLISH,
                redA to CandlePixelDirection.BEARISH,
                redB to CandlePixelDirection.BEARISH
            )
        )
        val result = ScreenshotOhlcPixelMapper.map(candidates, profile, calibration())
        assertTrue(result.isSuccess)
        assertEquals(CandlePixelDirection.BULLISH, result.getOrThrow()[0].direction)
        assertEquals(CandlePixelDirection.BEARISH, result.getOrThrow()[1].direction)
    }

    @Test fun mapsSingleDirectionScreenshotWhenItsObservedColorIsExplicit() {
        val green = 0x20C060
        val candidate = CandlePixelCandidate(10, 14, 120, 280, 160, 240, green, 40)
        val profile = CandlePixelColorProfile(mapOf(green to CandlePixelDirection.BULLISH))

        val result = ScreenshotOhlcPixelMapper.map(
            listOf(candidate), profile, calibration()
        )

        assertTrue(result.isSuccess)
        assertEquals(CandlePixelDirection.BULLISH, result.getOrThrow().single().direction)
    }

    @Test fun mapsEdgeCandlesOnlyWithinBoundedPlotAndAxisCoverage() {
        val green = 0x20C060
        val profile = CandlePixelColorProfile(mapOf(green to CandlePixelDirection.BULLISH))
        val edgeCandidate = CandlePixelCandidate(
            left = 10,
            right = 14,
            highY = 480,
            lowY = 550,
            bodyTopY = 500,
            bodyBottomY = 530,
            dominantRgb = green,
            chromaticPixelCount = 40
        )
        val plot = BitmapPlotBounds(left = 0, top = 90, right = 100, bottom = 550)

        // Without an explicit plot rectangle the mapper keeps its strict anchor-only behavior.
        assertTrue(ScreenshotOhlcPixelMapper.map(
            listOf(edgeCandidate), profile, calibration()
        ).isFailure)

        // The estimated plot reaches half a tick beyond the last label; this is bounded and safe.
        val mapped = ScreenshotOhlcPixelMapper.map(
            listOf(edgeCandidate), profile, calibration(), plotBounds = plot
        )
        assertTrue(mapped.exceptionOrNull()?.message ?: "edge candle should map", mapped.isSuccess)
        assertEquals(2397.75, mapped.getOrThrow().single().low, 1e-8)

        // Even when the selected plot is larger, extrapolation beyond the half-tick margin fails.
        val tooFar = edgeCandidate.copy(lowY = 610, bodyBottomY = 590)
        val rejected = ScreenshotOhlcPixelMapper.map(
            listOf(tooFar),
            profile,
            calibration(),
            plotBounds = BitmapPlotBounds(left = 0, top = 90, right = 100, bottom = 610)
        )
        assertTrue(rejected.isFailure)
        assertTrue(rejected.exceptionOrNull()?.message.orEmpty().contains("outside calibrated"))
    }

    @Test fun rejectsUnknownColorInsteadOfGuessingDirection() {
        val candidate = CandlePixelCandidate(10, 14, 120, 280, 160, 240, 0x123456, 40)
        val result = ScreenshotOhlcPixelMapper.map(
            listOf(candidate), CandlePixelColorProfile(mapOf(0x20C060 to CandlePixelDirection.BULLISH, 0xE04444 to CandlePixelDirection.BEARISH)),
            calibration()
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("absent from the explicit chart profile"))
    }

    @Test fun rejectsCandlesOutsideObservedAxisAnchorRange() {
        val candidate = CandlePixelCandidate(10, 14, 80, 280, 160, 240, 0x20C060, 40)
        val result = ScreenshotOhlcPixelMapper.map(
            listOf(candidate), CandlePixelColorProfile(mapOf(0x20C060 to CandlePixelDirection.BULLISH, 0xE04444 to CandlePixelDirection.BEARISH)),
            calibration()
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("outside calibrated"))
    }

    @Test fun rejectsVisibleEdgeCandleCandidatesInsteadOfInventingMissingWickPrices() {
        val clipped = CandlePixelCandidate(
            left = 0,
            right = 4,
            highY = 80,
            lowY = 280,
            bodyTopY = 160,
            bodyBottomY = 240,
            dominantRgb = 0x20C060,
            chromaticPixelCount = 40,
            touchesPlotBoundary = true
        )
        val profile = CandlePixelColorProfile(
            mapOf(
                0x20C060 to CandlePixelDirection.BULLISH,
                0xE04444 to CandlePixelDirection.BEARISH
            )
        )

        val result = ScreenshotOhlcPixelMapper.map(
            listOf(clipped), profile, calibration()
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("touches the selected plot boundary"))
    }

    @Test fun rejectsUnorderedOrOverlappingCandidates() {
        val a = CandlePixelCandidate(10, 15, 120, 280, 160, 240, 0x20C060, 40)
        val b = CandlePixelCandidate(14, 20, 180, 340, 220, 300, 0x20C060, 40)
        val result = ScreenshotOhlcPixelMapper.map(
            listOf(a, b), CandlePixelColorProfile(mapOf(0x20C060 to CandlePixelDirection.BULLISH)),
            calibration()
        )
        assertTrue(result.isFailure)
    }
}
