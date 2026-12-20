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
