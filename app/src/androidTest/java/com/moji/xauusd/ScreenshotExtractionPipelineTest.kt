package com.moji.xauusd

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.*
import com.moji.xauusd.market.CandleIndexSegment
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class ScreenshotExtractionPipelineTest {
    @Test fun extractsOnlyProfileMatchedVisibleCandlesIntoCandidateSeries() {
        val width = 91
        val height = 96
        val sourceWidth = 160
        val sourceHeight = 120
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val bullish = 0xff20c060.toInt()
        try {
            val pixels = IntArray(width * height) { 0xff202830.toInt() }
            for (index in 0 until 10) {
                val centerX = 16 + index * 8 - 10
                val bodyTop = 38 + (index % 3) - 10
                val bodyBottom = bodyTop + 3
                for (y in bodyTop - 5..bodyBottom + 5) {
                    pixels[y * width + centerX] = bullish
                }
                for (y in bodyTop..bodyBottom) {
                    for (x in centerX - 1..centerX + 1) pixels[y * width + x] = bullish
                }
            }
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)

            val ocr = ChartTextAssessment(
                rawText = "XAUUSD M5",
                detectedSymbol = "XAUUSD",
                detectedTimeframe = "M5",
                priceLabels = listOf("2402.0", "2401.0", "2400.0"),
                timeLabels = listOf("10:00", "10:45"),
                accepted = true,
                rejectionReasons = emptyList(),
                imageWidthPx = sourceWidth,
                imageHeightPx = sourceHeight,
                sourceImageSha256 = "a".repeat(64),
                priceAxisAnchors = listOf(
                    PriceAxisAnchor(2402.0, "2402.0", 150, 5, PriceAxisSide.RIGHT, "2402.0", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    PriceAxisAnchor(2401.0, "2401.0", 150, 50, PriceAxisSide.RIGHT, "2401.0", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    PriceAxisAnchor(2400.0, "2400.0", 150, 95, PriceAxisSide.RIGHT, "2400.0", AxisAnchorPositionMethod.OCR_LINE_CENTER)
                ),
                timeAxisAnchors = listOf(
                    TimeAxisAnchor("01 Oct 2026 10:00", 16, 115, TimeAxisLabelKind.DATE_TIME, "01 Oct 2026 10:00", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    TimeAxisAnchor("01 Oct 2026 10:20", 48, 115, TimeAxisLabelKind.DATE_TIME, "01 Oct 2026 10:20", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    TimeAxisAnchor("01 Oct 2026 10:45", 88, 115, TimeAxisLabelKind.DATE_TIME, "01 Oct 2026 10:45", AxisAnchorPositionMethod.OCR_LINE_CENTER)
                )
            )
            val record = ChartImageRecord(
                timeframe = Timeframe.M5,
                relativePath = "unused-in-memory-test",
                sha256 = "a".repeat(64),
                widthPx = sourceWidth,
                heightPx = sourceHeight,
                savedAtEpochMs = 1L,
                horizontalLayout = true,
                resolutionAdequate = true
            )
            val config = ScreenshotExtractionConfig(
                timeframe = Timeframe.M5,
                plotBounds = BitmapPlotBounds(10, 10, 100, 105),
                colorProfile = CandlePixelColorProfile(
                    mapOf(bullish and 0x00ffffff to CandlePixelDirection.BULLISH, 0xE04444 to CandlePixelDirection.BEARISH)
                ),
                timeframeDurationMillis = 300_000L,
                zoneId = ZoneId.of("UTC"),
                timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
                maximumPriceResidualPixels = 0.1,
                maximumTimeResidualPixels = 0.1
            )

            val result = ScreenshotExtractionPipeline.extract(bitmap, record, ocr, config)

            assertTrue(result.exceptionOrNull()?.message ?: "pipeline rejected", result.isSuccess)
            val candidate = result.getOrThrow()
            assertEquals(10, candidate.detectedCandleCount)
            assertEquals(10, candidate.candles.size)
            assertEquals(16, candidate.candlePixelBounds.first().left + 1)
            assertEquals(88, candidate.candlePixelBounds.last().left + 1)
            assertEquals(300_000L, candidate.candles[1].epochMillis - candidate.candles[0].epochMillis)
            assertEquals(listOf(CandleIndexSegment(0, 9)), candidate.segments)
            assertTrue(candidate.timeGaps.isEmpty())
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun preservesScreenshotTimeGapAsSegmentsWithoutSynthesizingCandles() {
        val width = 91
        val height = 96
        val sourceWidth = 160
        val sourceHeight = 120
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val bullish = 0xff20c060.toInt()
        try {
            val pixels = IntArray(width * height) { 0xff202830.toInt() }
            val sourceCenters = listOf(16, 24, 32, 48, 56, 64, 72, 80, 88, 96)
            sourceCenters.forEachIndexed { index, sourceCenter ->
                val centerX = sourceCenter - 10
                val bodyTop = 28 + (index % 3)
                val bodyBottom = bodyTop + 3
                for (y in bodyTop - 5..bodyBottom + 5) pixels[y * width + centerX] = bullish
                for (y in bodyTop..bodyBottom) {
                    for (x in centerX - 1..centerX + 1) pixels[y * width + x] = bullish
                }
            }
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height)

            val hash = "c".repeat(64)
            val ocr = ChartTextAssessment(
                rawText = "XAUUSD M5",
                detectedSymbol = "XAUUSD",
                detectedTimeframe = "M5",
                priceLabels = listOf("2402.0", "2401.0", "2400.0"),
                timeLabels = listOf("10:00", "10:50"),
                accepted = true,
                rejectionReasons = emptyList(),
                imageWidthPx = sourceWidth,
                imageHeightPx = sourceHeight,
                sourceImageSha256 = hash,
                priceAxisAnchors = listOf(
                    PriceAxisAnchor(2402.0, "2402.0", 150, 5, PriceAxisSide.RIGHT, "2402.0", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    PriceAxisAnchor(2401.0, "2401.0", 150, 50, PriceAxisSide.RIGHT, "2401.0", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    PriceAxisAnchor(2400.0, "2400.0", 150, 95, PriceAxisSide.RIGHT, "2400.0", AxisAnchorPositionMethod.OCR_LINE_CENTER)
                ),
                timeAxisAnchors = listOf(
                    TimeAxisAnchor("01 Oct 2026 10:00", 16, 115, TimeAxisLabelKind.DATE_TIME, "01 Oct 2026 10:00", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    TimeAxisAnchor("01 Oct 2026 10:25", 56, 115, TimeAxisLabelKind.DATE_TIME, "01 Oct 2026 10:25", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                    TimeAxisAnchor("01 Oct 2026 10:50", 96, 115, TimeAxisLabelKind.DATE_TIME, "01 Oct 2026 10:50", AxisAnchorPositionMethod.OCR_LINE_CENTER)
                )
            )
            val record = ChartImageRecord(
                timeframe = Timeframe.M5, relativePath = "unused-in-memory-gap-test",
                sha256 = hash, widthPx = sourceWidth, heightPx = sourceHeight,
                savedAtEpochMs = 1L, horizontalLayout = true, resolutionAdequate = true
            )
            val config = ScreenshotExtractionConfig(
                timeframe = Timeframe.M5,
                plotBounds = BitmapPlotBounds(10, 10, 100, 105),
                colorProfile = CandlePixelColorProfile(mapOf(
                    bullish and 0x00ffffff to CandlePixelDirection.BULLISH,
                    0xE04444 to CandlePixelDirection.BEARISH
                )),
                timeframeDurationMillis = 300_000L,
                zoneId = ZoneId.of("UTC"),
                timestampConvention = ScreenshotTimestampConvention.BAR_OPEN,
                maximumPriceResidualPixels = 0.1,
                maximumTimeResidualPixels = 0.1
            )

            val candidate = ScreenshotExtractionPipeline.extract(bitmap, record, ocr, config).getOrThrow()

            assertEquals(10, candidate.detectedCandleCount)
            assertEquals(10, candidate.candles.size)
            assertEquals(listOf(
                CandleIndexSegment(0, 2),
                CandleIndexSegment(3, 9)
            ), candidate.segments)
            assertEquals(1, candidate.timeGaps.size)
            assertEquals(1L, candidate.timeGaps.single().unobservedBarIntervals)
            assertEquals(600_000L,
                candidate.candles[3].epochMillis - candidate.candles[2].epochMillis
            )
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsPlotBoundsOutsideSourceImageEvenWhenCropDimensionsMatch() {
        val bitmap = Bitmap.createBitmap(91, 96, Bitmap.Config.ARGB_8888)
        try {
            val record = ChartImageRecord(
                Timeframe.M5, "unused", "b".repeat(64), 160, 120, 1L, true, true
            )
            val ocr = ChartTextAssessment(
                "XAUUSD M5", "XAUUSD", "M5", emptyList(), emptyList(), true, emptyList(),
                imageWidthPx = 160, imageHeightPx = 120,
                sourceImageSha256 = "b".repeat(64)
            )
            // The crop dimensions match 91x96, but its right edge is one pixel
            // beyond the original 160px-wide screenshot.
            val config = ScreenshotExtractionConfig(
                Timeframe.M5, BitmapPlotBounds(70, 20, 160, 115),
                CandlePixelColorProfile(mapOf(
                    0x20c060 to CandlePixelDirection.BULLISH,
                    0xe04444 to CandlePixelDirection.BEARISH
                )),
                300_000L, ZoneId.of("UTC"), ScreenshotTimestampConvention.BAR_OPEN, 1.0, 1.0
            )
            val result = ScreenshotExtractionPipeline.extract(bitmap, record, ocr, config)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains(
                "original screenshot dimensions"
            ))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsOcrAssessmentFromDifferentScreenshotWithMatchingDimensions() {
        val bitmap = Bitmap.createBitmap(91, 96, Bitmap.Config.ARGB_8888)
        try {
            val record = ChartImageRecord(
                Timeframe.M5, "unused", "b".repeat(64), 160, 120, 1L, true, true
            )
            val ocr = ChartTextAssessment(
                "XAUUSD M5", "XAUUSD", "M5", emptyList(), emptyList(), true, emptyList(),
                imageWidthPx = 160, imageHeightPx = 120,
                sourceImageSha256 = "c".repeat(64)
            )
            val config = ScreenshotExtractionConfig(
                Timeframe.M5, BitmapPlotBounds(10, 10, 100, 105),
                CandlePixelColorProfile(mapOf(0x20c060 to CandlePixelDirection.BULLISH, 0xe04444 to CandlePixelDirection.BEARISH)),
                300_000L, ZoneId.of("UTC"), ScreenshotTimestampConvention.BAR_OPEN, 1.0, 1.0
            )
            val result = ScreenshotExtractionPipeline.extract(bitmap, record, ocr, config)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("exact source screenshot SHA-256"))
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsWhenOcrCoordinatesAreNotInOriginalScreenshotSpace() {
        val bitmap = Bitmap.createBitmap(91, 96, Bitmap.Config.ARGB_8888)
        try {
            val record = ChartImageRecord(
                Timeframe.M5, "unused", "b".repeat(64), 160, 120, 1L, true, true
            )
            val ocr = ChartTextAssessment(
                "XAUUSD M5", "XAUUSD", "M5", emptyList(), emptyList(), true, emptyList(),
                imageWidthPx = 80, imageHeightPx = 60,
                sourceImageSha256 = "b".repeat(64)
            )
            val config = ScreenshotExtractionConfig(
                Timeframe.M5, BitmapPlotBounds(10, 10, 100, 105),
                CandlePixelColorProfile(mapOf(0x20c060 to CandlePixelDirection.BULLISH, 0xe04444 to CandlePixelDirection.BEARISH)),
                300_000L, ZoneId.of("UTC"), ScreenshotTimestampConvention.BAR_OPEN, 1.0, 1.0
            )
            val result = ScreenshotExtractionPipeline.extract(bitmap, record, ocr, config)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("original screenshot coordinates"))
        } finally {
            bitmap.recycle()
        }
    }
}
