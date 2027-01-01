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

    @Test fun rejectsYellowAndOrangeAnnotationsInsteadOfTreatingThemAsBearish() {
        val result = CandlePixelColorProfileInference.infer(
            listOf(
                candle(0x20c060),
                candle(0xe04444),
                candle(0xffcc00),
                candle(0xff9900)
            )
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("green/red hue families"))
    }

    @Test fun rejectsLowContrastColorsBeforeInferringDirection() {
        val result = CandlePixelColorProfileInference.infer(
            listOf(
                candle(0x20c060),
                candle(0xe04444),
                candle(0x705050)
            )
        )

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("insufficient contrast"))
    }

    @Test fun acceptsSingleDirectionPaletteWhenEveryObservedColorIsUnambiguous() {
        val result = CandlePixelColorProfileInference.infer(
            listOf(candle(0x20c060), candle(0x27bb64))
        ).getOrThrow()

        assertEquals(2, result.directionByRgb.size)
        assertTrue(result.directionByRgb.values.all { it == CandlePixelDirection.BULLISH })
    }
}
