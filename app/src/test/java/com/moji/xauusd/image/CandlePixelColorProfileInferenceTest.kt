package com.moji.xauusd.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CandlePixelColorProfileInferenceTest {
    private fun candle(rgb: Int) = CandlePixelCandidate(
        left = 10, right = 12, highY = 4, lowY = 20,
        bodyTopY = 8, bodyBottomY = 16,
        dominantRgb = rgb, chromaticPixelCount = 40
    )

    @Test fun infersGreenAndRedFamiliesAcrossJpegColorVariation() {
        val result = CandlePixelColorProfileInference.infer(
            listOf(
                candle(0x20c060),
                candle(0x27bb64),
                candle(0xe04444),
                candle(0xd94a49)
            )
        ).getOrThrow()

        assertEquals(CandlePixelDirection.BULLISH, result.directionByRgb[0x20c060])
        assertEquals(CandlePixelDirection.BULLISH, result.directionByRgb[0x27bb64])
        assertEquals(CandlePixelDirection.BEARISH, result.directionByRgb[0xe04444])
        assertEquals(CandlePixelDirection.BEARISH, result.directionByRgb[0xd94a49])
    }

    @Test fun rejectsAmbiguousBlueAndMonochromePalettes() {
        val blue = CandlePixelColorProfileInference.infer(
            listOf(candle(0x2080e0), candle(0x306fd0))
        )
        val monochrome = CandlePixelColorProfileInference.infer(
            listOf(candle(0xaaaaaa), candle(0x555555))
        )

        assertTrue(blue.isFailure)
        assertTrue(monochrome.isFailure)
    }

    @Test fun rejectsSingleDirectionPalette() {
        val result = CandlePixelColorProfileInference.infer(
            listOf(candle(0x20c060), candle(0x27bb64))
        )
        assertTrue(result.isFailure)
    }
}
