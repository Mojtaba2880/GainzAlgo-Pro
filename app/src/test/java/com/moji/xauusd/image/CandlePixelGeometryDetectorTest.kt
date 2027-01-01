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

    @Test fun countsVisibleCandleLikeComponentsAtEveryPlotEdgeButMarksThemIncomplete() {
        val width = 40
        val height = 40

        val leftPixels = canvas(width, height)
        paint(leftPixels, width, 2, 6, 12, 20, bullishColor)
        paint(leftPixels, width, 4, 4, 8, 24, bullishColor)
        val left = CandlePixelGeometryDetector.detect(leftPixels, width, height, 2, 2, 37, 37)
        assertEquals(1, left.candidates.size)
        assertTrue(left.candidates.single().touchesPlotBoundary)
        assertEquals(0, left.rejectedColumnGroups)

        val topPixels = canvas(width, height)
        paint(topPixels, width, 10, 14, 2, 12, bearishColor)
        val top = CandlePixelGeometryDetector.detect(topPixels, width, height, 2, 2, 37, 37)
        assertEquals(1, top.candidates.size)
        assertTrue(top.candidates.single().touchesPlotBoundary)
        assertEquals(0, top.rejectedColumnGroups)

        val bottomPixels = canvas(width, height)
        paint(bottomPixels, width, 20, 24, 25, 37, bullishColor)
        val bottom = CandlePixelGeometryDetector.detect(bottomPixels, width, height, 2, 2, 37, 37)
        assertEquals(1, bottom.candidates.size)
        assertTrue(bottom.candidates.single().touchesPlotBoundary)
        assertEquals(0, bottom.rejectedColumnGroups)

        val rightPixels = canvas(width, height)
        paint(rightPixels, width, 33, 37, 12, 20, bearishColor)
        val right = CandlePixelGeometryDetector.detect(rightPixels, width, height, 2, 2, 37, 37)
        assertEquals(1, right.candidates.size)
        assertTrue(right.candidates.single().touchesPlotBoundary)
        assertEquals(0, right.rejectedColumnGroups)
    }

    @Test fun rejectsEdgeComponentsWithoutAVisibleCandleBody() {
        val width = 40
        val height = 40
        val pixels = canvas(width, height)
        // A thin wick alone is not enough to count a candle-like visible component.
        paint(pixels, width, 2, 2, 8, 24, bullishColor)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 37, 37
        )

        assertTrue(result.candidates.isEmpty())
        assertEquals(1, result.rejectedColumnGroups)
    }

    @Test fun detectsExactVisibleCandleCountInSyntheticPlotWithGridAndAnnotations() {
        val width = 180
        val height = 100
        val pixels = canvas(width, height)
        val gray = 0xff555b62.toInt()
        val blue = 0xff2080e0.toInt()
        // Horizontal gridlines and a blue annotation must not become candle candidates.
        for (y in listOf(20, 40, 60, 80)) {
            paint(pixels, width, 4, 175, y, y, gray)
        }
        paint(pixels, width, 90, 130, 12, 13, blue)
        val expected = 12
        repeat(expected) { index ->
            val left = 12 + index * 12
            val top = 25 + (index % 4) * 5
            val bottom = top + 8
            val high = top - 7
            val low = bottom + 6
            val color = if (index % 2 == 0) bullishColor else bearishColor
            paint(pixels, width, left, left + 4, top, bottom, color)
            paint(pixels, width, left + 2, left + 2, high, low, color)
        }

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 4, 4, 175, 95,
            allowedRgbColors = setOf(
                bullishColor and 0x00ffffff,
                bearishColor and 0x00ffffff
            )
        )

        assertNull(result.reason)
        assertEquals(expected, result.candidates.size)
        assertEquals(0, result.rejectedColumnGroups)
        assertEquals(expected, result.candidates.map { it.left }.distinct().size)
    }

    @Test fun automaticDetectionIgnoresUnsupportedOrangeAndBlueAnnotations() {
        val width = 180
        val height = 100
        val pixels = canvas(width, height)
        val orange = 0xffff9900.toInt()
        val blue = 0xff2080e0.toInt()
        val expected = 8

        // Supported green/red candle bodies and wicks.
        repeat(expected) { index ->
            val left = 10 + index * 18
            val top = 25 + (index % 3) * 6
            val bottom = top + 9
            val high = top - 7
            val low = bottom + 6
            val color = if (index % 2 == 0) bullishColor else bearishColor
            paint(pixels, width, left, left + 4, top, bottom, color)
            paint(pixels, width, left + 2, left + 2, high, low, color)
        }

        // These are common annotation colors, not candle directions in the supported
        // automatic palette. They must not poison the red/green inference set.
        paint(pixels, width, 145, 170, 12, 13, orange)
        paint(pixels, width, 150, 174, 30, 31, blue)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 176, 95
        )

        assertNull(result.reason)
        assertEquals(expected, result.candidates.size)
        assertEquals(0, result.rejectedColumnGroups)
        val inferred = CandlePixelColorProfileInference.infer(result.candidates).getOrThrow()
        assertEquals(2, inferred.directionByRgb.size)
        assertTrue(inferred.directionByRgb.values.contains(CandlePixelDirection.BULLISH))
        assertTrue(inferred.directionByRgb.values.contains(CandlePixelDirection.BEARISH))
    }

    @Test fun rejectsSameHueAnnotationThatConnectsSeparateCandlesInsteadOfInventingTheirBoundaries() {
        val width = 100
        val height = 60
        val pixels = canvas(width, height)
        // Two bearish candles become one connected component because a red drawing
        // annotation bridges them. The detector must reject the merged region rather
        // than split it into two guessed candles.
        paint(pixels, width, 10, 14, 20, 30, bearishColor)
        paint(pixels, width, 12, 12, 15, 35, bearishColor)
        paint(pixels, width, 55, 59, 18, 28, bearishColor)
        paint(pixels, width, 57, 57, 12, 34, bearishColor)
        paint(pixels, width, 14, 55, 24, 24, bearishColor)
        // A separate valid green candle remains detectable, but the rejected group
        // means exact visible-candle count cannot be claimed for this screenshot.
        paint(pixels, width, 75, 79, 20, 30, bullishColor)
        paint(pixels, width, 77, 77, 15, 35, bullishColor)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 95, 55
        )

        assertEquals(1, result.candidates.size)
        assertEquals(bullishColor and 0x00ffffff, result.candidates.single().dominantRgb)
        assertEquals(1, result.rejectedColumnGroups)
    }

    @Test fun rejectsOnePixelWideVerticalBarsBecauseBodyAndWickCannotBeDistinguished() {
        val width = 40
        val height = 40
        val pixels = canvas(width, height)
        paint(pixels, width, 12, 12, 8, 28, bullishColor)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 37, 37
        )

        assertTrue(result.candidates.isEmpty())
        assertEquals(1, result.rejectedColumnGroups)
    }

    @Test fun rejectsOnlyOverlappingComponentsAndKeepsIndependentCandles() {
        val width = 110
        val height = 70
        val pixels = canvas(width, height)

        // Two separate candle-like components overlap in horizontal extent only.
        paint(pixels, width, 10, 14, 15, 25, bearishColor)
        paint(pixels, width, 12, 12, 10, 30, bearishColor)
        paint(pixels, width, 12, 16, 40, 50, bullishColor)
        paint(pixels, width, 14, 14, 35, 55, bullishColor)

        // A third, independent candle must survive the local ambiguity.
        paint(pixels, width, 75, 79, 18, 28, bullishColor)
        paint(pixels, width, 77, 77, 13, 33, bullishColor)

        val result = CandlePixelGeometryDetector.detect(
            pixels, width, height, 2, 2, 105, 65
        )

        assertNull(result.reason)
        assertEquals(1, result.candidates.size)
        assertEquals(75, result.candidates.single().left)
        assertEquals(2, result.rejectedColumnGroups)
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
