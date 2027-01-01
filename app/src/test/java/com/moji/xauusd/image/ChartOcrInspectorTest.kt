package com.moji.xauusd.image

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartOcrInspectorTest {
    private val header = OcrLine("XAUUSD.d M5", 20, 12, 220, 42)

    private fun priceLine(value: String, y: Int) =
        OcrLine(value, 1460, y, 1585, y + 22)

    private fun timeLine(value: String, x: Int) =
        OcrLine(value, x, 850, x + 70, 875)

    @Test
    fun sourceHashGuardRejectsAFileChangedAfterOcrHashCapture() {
        val file = File.createTempFile("xauusd-ocr-hash", ".tmp")
        try {
            val originalBytes = byteArrayOf(1, 2, 3, 4, 5)
            file.writeBytes(originalBytes)
            val expected = MessageDigest.getInstance("SHA-256")
                .digest(originalBytes)
                .joinToString("") { "%02x".format(it) }

            assertTrue(ChartOcrInspector.matchesSourceSha256(file, expected))
            file.writeBytes(byteArrayOf(5, 4, 3, 2, 1))
            assertFalse(ChartOcrInspector.matchesSourceSha256(file, expected))
            assertFalse(ChartOcrInspector.matchesSourceSha256(file, "not-a-sha256"))
        } finally {
            file.delete()
        }
    }

    @Test
    fun acceptsM5ChartWhenSymbolPriceScaleAndTimeAxisArePresent() {
        val lines = listOf(
            header,
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 320),
            priceLine("3,340.00", 420),
            timeLine("20 Dec 2026 10:00", 300),
            timeLine("20 Dec 2026 10:05", 600),
            timeLine("20 Dec 2026 10:10", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertEquals("XAUUSD", result.detectedSymbol)
        assertEquals("M5", result.detectedTimeframe)
        assertEquals(3, result.priceAxisAnchors.size)
        assertEquals(3, result.timeAxisAnchors.size)
    }

    @Test
    fun recognizesCompactSymbolAndTimeframeLabelsWithoutWhitespace() {
        fun inspect(headerText: String) = ChartOcrInspector.assess(
            listOf(
                OcrLine(headerText, 20, 12, 240, 42),
                priceLine("3,350.00", 220),
                priceLine("3,345.00", 320),
                priceLine("3,340.00", 420),
                timeLine("20 Dec 2026 10:00", 300),
                timeLine("20 Dec 2026 10:05", 600),
                timeLine("20 Dec 2026 10:10", 900)
            ),
            1600, 900
        )

        val m5 = inspect("XAUUSD.dM5")
        val m15 = inspect("XAUUSD.dM15")

        assertTrue(m5.rejectionReasons.joinToString(), m5.accepted)
        assertEquals("M5", m5.detectedTimeframe)
        assertTrue(m15.rejectionReasons.joinToString(), m15.accepted)
        assertEquals("M15", m15.detectedTimeframe)
    }
    @Test
    fun ignoresMarketClosedOverlayWithoutChangingChartMetadataAcceptance() {
        val lines = listOf(
            header,
            OcrLine("Market closed", 600, 400, 760, 430),
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 320),
            priceLine("3,340.00", 420),
            timeLine("20 Dec 2026 10:00", 300),
            timeLine("20 Dec 2026 10:05", 600),
            timeLine("20 Dec 2026 10:10", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertTrue(result.ignoredUiStatusLines.isEmpty())
        assertFalse(result.rawText.contains("Market closed", ignoreCase = true))
        assertEquals(3, result.priceAxisAnchors.size)
    }

    @Test
    fun ignoresPersianMarketClosedOverlayWithAndWithoutZeroWidthJoiner() {
        val lines = listOf(
            header,
            OcrLine("بازار بسته است", 600, 400, 760, 430),
            OcrLine("بازار بسته\u200cاست", 780, 400, 940, 430),
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 320),
            priceLine("3,340.00", 420),
            timeLine("20 Dec 2026 10:00", 300),
            timeLine("20 Dec 2026 10:05", 600),
            timeLine("20 Dec 2026 10:10", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertFalse(result.rawText.contains("بازار بسته"))
        assertEquals(3, result.priceAxisAnchors.size)
        assertEquals(3, result.timeAxisAnchors.size)
    }

    @Test
    fun acceptsStrictYearFirstDottedMetaTraderDateTimeLabels() {
        val lines = listOf(
            header,
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 320),
            priceLine("3,340.00", 420),
            timeLine("2026.12.20 10:00", 300),
            timeLine("2026.12.20 10:05", 600),
            timeLine("2026.12.20 10:10", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertEquals(
            listOf("2026.12.20 10:00", "2026.12.20 10:05", "2026.12.20 10:10"),
            result.timeAxisAnchors.map { it.label }
        )
    }

    @Test
    fun normalizesPersianDigitsAndChartSeparatorsBeforeParsing() {
        val lines = listOf(
            header,
            OcrLine("۳٬۳۵۰٫۰۰", 1460, 220, 1585, 242),
            OcrLine("۳٬۳۴۵٫۰۰", 1460, 320, 1585, 342),
            OcrLine("۳٬۳۴۰٫۰۰", 1460, 420, 1585, 442),
            OcrLine("۲۰۲۶/۱۲/۲۰ ۱۰:۰۰", 260, 850, 370, 875),
            OcrLine("۲۰۲۶/۱۲/۲۰ ۱۰:۰۵", 560, 850, 670, 875),
            OcrLine("۲۰۲۶/۱۲/۲۰ ۱۰:۱۰", 860, 850, 970, 875)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertEquals(listOf(3350.0, 3345.0, 3340.0), result.priceAxisAnchors.map { it.value })
        assertEquals(
            listOf("2026/12/20 10:00", "2026/12/20 10:05", "2026/12/20 10:10"),
            result.timeAxisAnchors.map { it.label }
        )
    }

    @Test
    fun acceptsD1UsingDateLabelsRatherThanClockLabels() {
        val lines = listOf(
            OcrLine("XAUUSD D1", 20, 12, 220, 42),
            priceLine("3,350.00", 220),
            priceLine("3,300.00", 320),
            priceLine("3,250.00", 420),
            timeLine("01 Oct 2026", 300),
            timeLine("02 Oct 2026", 650),
            timeLine("03 Oct 2026", 1000)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertEquals("D1", result.detectedTimeframe)
        assertEquals(3, result.dateLabels.size)
    }

    @Test
    fun acceptsChartsWithoutReliableDateTimeAxisLabels() {
        fun assessmentWithTicks(ticks: List<String>): ChartTextAssessment {
            return ChartOcrInspector.assess(
                listOf(
                    header,
                    priceLine("3,350.00", 220),
                    priceLine("3,345.00", 320),
                    priceLine("3,340.00", 420),
                    timeLine(ticks[0], 300),
                    timeLine(ticks[1], 600),
                    timeLine(ticks[2], 900)
                ),
                1600, 900
            )
        }

        val yearless = assessmentWithTicks(
            listOf("20 Dec 10:00", "20 Dec 10:05", "20 Dec 10:10")
        )
        val impossibleDate = assessmentWithTicks(
            listOf("31 Feb 2026 10:00", "01 Mar 2026 10:05", "02 Mar 2026 10:10")
        )

        assertTrue(yearless.rejectionReasons.joinToString(), yearless.accepted)
        assertTrue(impossibleDate.rejectionReasons.joinToString(), impossibleDate.accepted)
        assertEquals(3, yearless.priceAxisAnchors.size)
        assertEquals(3, impossibleDate.priceAxisAnchors.size)
    }

    @Test
    fun rejectsInsufficientPriceAnchorsWithoutRequiringTimeAnchors() {
        val lines = listOf(
            header,
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 420),
            timeLine("10:00", 500),
            timeLine("10:05", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertFalse(result.accepted)
        assertTrue(result.rejectionReasons.any { it.contains("حداقل سه برچسب قیمت") })
        assertFalse(result.rejectionReasons.any { it.contains("زمان") })
    }

    @Test
    fun acceptsM15WhenItsTimeAxisLabelsAreMissing() {
        val lines = listOf(
            OcrLine("XAUUSD M15", 20, 12, 220, 42),
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 320),
            priceLine("3,340.00", 420)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue(result.rejectionReasons.joinToString(), result.accepted)
        assertEquals("M15", result.detectedTimeframe)
        assertTrue(result.timeAxisAnchors.isEmpty())
    }

    @Test
    fun rescalesDownsampledOcrAnchorsIntoOriginalScreenshotCoordinates() {
        val assessment = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAUUSD M5", 10, 5, 110, 20),
                OcrLine("3350.00", 740, 100, 790, 112),
                OcrLine("3345.00", 740, 200, 790, 212),
                OcrLine("10:00", 250, 425, 285, 438),
                OcrLine("10:05", 450, 425, 485, 438)
            ),
            800, 450
        )
        val scaled = ChartOcrInspector.run { assessment.toSourceCoordinates(1600, 900) }

        assertEquals(1600, scaled.imageWidthPx)
        assertEquals(900, scaled.imageHeightPx)
        assertEquals(1530, scaled.priceAxisAnchors.first().xCenterPx)
        assertEquals(212, scaled.priceAxisAnchors.first().yCenterPx)
        assertEquals(534, scaled.timeAxisAnchors.first().xCenterPx)
        assertEquals(862, scaled.timeAxisAnchors.first().yCenterPx)
    }

    @Test
    fun usesExactMlKitElementBoxesForMultiplePriceLabelsInOneOcrLine() {
        val lines = listOf(
            header,
            OcrLine(
                "3,350.00 3,345.00", 1450, 300, 1590, 325,
                elements = listOf(
                    OcrElementBox("3,350.00", 1450, 300, 1510, 325),
                    OcrElementBox("3,345.00", 1520, 300, 1590, 325)
                )
            ),
            timeLine("10:00", 500),
            timeLine("10:05", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertEquals(2, result.priceAxisAnchors.size)
        assertEquals(listOf(1480, 1555), result.priceAxisAnchors.map { it.xCenterPx })
        assertTrue(result.priceAxisAnchors.all {
            it.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER
        })
    }

    @Test
    fun usesElementBoxUnionForCompositeDateTimeTicksInOneOcrLine() {
        val elements = listOf(
            OcrElementBox("20", 100, 850, 120, 875),
            OcrElementBox("Dec", 122, 850, 150, 875),
            OcrElementBox("2026", 152, 850, 190, 875),
            OcrElementBox("10:00", 192, 850, 235, 875),
            OcrElementBox("20", 300, 850, 320, 875),
            OcrElementBox("Dec", 322, 850, 350, 875),
            OcrElementBox("2026", 352, 850, 390, 875),
            OcrElementBox("10:05", 392, 850, 435, 875)
        )
        val lines = listOf(
            header,
            priceLine("3,350.00", 220),
            priceLine("3,345.00", 420),
            OcrLine("20 Dec 2026 10:00 20 Dec 2026 10:05", 100, 850, 435, 875, elements)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertEquals(2, result.timeAxisAnchors.size)
        assertEquals(listOf("20 Dec 2026 10:00", "20 Dec 2026 10:05"),
            result.timeAxisAnchors.map { it.label })
        assertEquals(listOf(167, 367), result.timeAxisAnchors.map { it.xCenterPx })
        assertTrue(result.timeAxisAnchors.all {
            it.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER
        })
    }

    @Test
    fun marksTokenPositionEstimatedWhenOneOcrLineContainsMultiplePriceLabels() {
        val lines = listOf(
            header,
            OcrLine("3,350.00 3,345.00", 1450, 300, 1590, 325),
            timeLine("10:00", 500),
            timeLine("10:05", 900)
        )

        val result = ChartOcrInspector.assess(lines, 1600, 900)

        assertEquals(2, result.priceAxisAnchors.size)
        assertTrue(result.priceAxisAnchors.all {
            it.positionMethod == AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE
        })
    }
}
