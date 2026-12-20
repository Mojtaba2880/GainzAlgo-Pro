package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test

class CandlePixelGeometryDetectorTest {
    private val background = 0xff202830.toInt()
    private val bullishColor = 0xff20c060.toInt()
    private val bearishColor = 0xffe04444.toInt()

    private fun canvas(width: Int, height: Int) = IntArray(width * height) { background }

    private fun paint(
        pixels: IntArray,
        width: Int,
        left: Int,
        right: Int,
        top: Int,
        bottom: Int,
        color: Int
    ) {
        for (y in top..bottom) for (x in left..right) pixels[y * width + x] = color
    }

    @Test fun detectsTwoBodiesAndTheirSeparateWickExtremes() {
        val width = 48
        val height = 44
        val pixels = canvas(width, height)
        paint(pixels, width, 10, 14, 20, 29, bullishColor)
        paint(pixels, width, 12, 12, 15, 34, bullishColor)
        paint(pixels, width, 25, 29, 10, 17, bearishColor)
        paint(pixels, width, 27, 27, 8, 22, bearishColor)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height,
            plotLeft = 2, plotTop = 2, plotRight = 40, plotBottom = 40
        )

        assertEquals(2, result.candidates.size)
        val first = result.candidates[0]
        assertEquals(10, first.left)
        assertEquals(14, first.right)
        assertEquals(15, first.highY)
        assertEquals(34, first.lowY)
        assertEquals(20, first.bodyTopY)
        assertEquals(29, first.bodyBottomY)
        assertEquals(bullishColor and 0x00ffffff, first.dominantRgb)

        val second = result.candidates[1]
        assertEquals(25, second.left)
        assertEquals(29, second.right)
        assertEquals(8, second.highY)
        assertEquals(22, second.lowY)
        assertEquals(10, second.bodyTopY)
        assertEquals(17, second.bodyBottomY)
        assertEquals(bearishColor and 0x00ffffff, second.dominantRgb)
    }

    @Test fun separatesAdjacentCandlesWithTouchingColumnsButDisconnectedPixels() {
        val width = 32
        val height = 32
        val pixels = canvas(width, height)
        paint(pixels, width, 10, 12, 8, 12, bullishColor)
        paint(pixels, width, 13, 15, 19, 24, bearishColor)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 28, 28
        )

        assertEquals(2, result.candidates.size)
        assertEquals(10, result.candidates[0].left)
        assertEquals(12, result.candidates[0].right)
        assertEquals(13, result.candidates[1].left)
        assertEquals(15, result.candidates[1].right)
    }

    @Test fun explicitColorProfileExcludesOtherChromaticAnnotations() {
        val width = 64
        val height = 48
        val pixels = canvas(width, height)
        paint(pixels, width, 8, 12, 16, 25, bullishColor)
        paint(pixels, width, 10, 10, 12, 29, bullishColor)
        paint(pixels, width, 30, 34, 8, 28, 0xff2080e0.toInt())
        paint(pixels, width, 32, 32, 5, 32, 0xff2080e0.toInt())

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 60, 44,
            allowedRgbColors = setOf(bullishColor and 0x00ffffff)
        )

        assertEquals(1, result.candidates.size)
        assertEquals(bullishColor and 0x00ffffff, result.candidates.single().dominantRgb)
    }

    @Test fun explicitColorProfileRejectsEmptyOrInvalidProfiles() {
        val pixels = canvas(20, 20)
        val empty = CandlePixelGeometryDetector.detect(
            pixels, 20, 20, 1, 1, 18, 18, allowedRgbColors = emptySet()
        )
        val invalid = CandlePixelGeometryDetector.detect(
            pixels, 20, 20, 1, 1, 18, 18, allowedRgbColors = setOf(-1)
        )
        assertTrue(empty.reason.orEmpty().contains("explicit"))
        assertTrue(invalid.reason.orEmpty().contains("explicit"))
    }

    @Test fun rejectsGrayGridLinesAndLowContrastNoise() {
        val width = 40
        val height = 40
        val pixels = canvas(width, height)
        val gray = 0xff777777.toInt()
        paint(pixels, width, 5, 35, 18, 18, gray)
        paint(pixels, width, 15, 16, 5, 8, 0xff55585a.toInt())

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 37, 37
        )

        assertTrue(result.candidates.isEmpty())
        assertNotNull(result.reason)
    }

    @Test fun rejectsInvalidBufferAndOutOfBoundsPlot() {
        val pixels = canvas(10, 10)
        assertNotNull(CandlePixelGeometryDetector.detect(pixels, 10, 10, 0, 0, 10, 9).reason)
        assertNotNull(CandlePixelGeometryDetector.detect(pixels, 10, 10, 0, 0, 9, 9).reason)
        assertNotNull(CandlePixelGeometryDetector.detect(IntArray(2), 10, 10, 0, 0, 9, 9).reason)
    }

    @Test fun rejectsPlotsAboveTheBoundedMemoryBudget() {
        val width = 2200
        val height = 2000
        val pixels = IntArray(width * height)
        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 0, 0, width - 1, height - 1
        )
        assertTrue(result.candidates.isEmpty())
        assertTrue(result.reason.orEmpty().contains("safe pixel-processing limit"))
    }

    @Test fun rejectsOverwideChromaticRegionsInsteadOfCallingThemCandles() {
        val width = 60
        val height = 40
        val pixels = canvas(width, height)
        paint(pixels, width, 8, 45, 12, 24, bullishColor)
        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 55, 35
        )
        assertTrue(result.candidates.isEmpty())
        assertEquals(1, result.rejectedColumnGroups)
    }
}
