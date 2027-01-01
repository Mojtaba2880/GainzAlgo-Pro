package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test

class ChartTextAssessmentTest {
    @Test fun acceptsOnlyExplicitSymbolTimeframeAndAxisPositionedLabels() {
        val lines = listOf(
            OcrLine("XAUUSD", 20, 20, 180, 55),
            OcrLine("M5", 220, 20, 260, 55),
            OcrLine("2345.10", 1450, 250, 1530, 280),
            OcrLine("2346.20", 1450, 400, 1530, 430),
            OcrLine("2347.30", 1450, 550, 1530, 580),
            OcrLine("20 Dec 2026 09:30", 200, 850, 360, 880),
            OcrLine("20 Dec 2026 09:35", 700, 850, 860, 880),
            OcrLine("20 Dec 2026 09:40", 1200, 850, 1360, 880)
        )
        val ok = ChartOcrInspector.assess(lines, 1600, 900)
        assertTrue(ok.accepted)
        assertEquals("XAUUSD", ok.detectedSymbol)
        assertEquals("M5", ok.detectedTimeframe)
        assertEquals(3, ok.priceLabels.size)
        assertEquals(3, ok.timeLabels.size)
        assertEquals(1600, ok.imageWidthPx)
        assertEquals(900, ok.imageHeightPx)
        assertEquals(listOf(2345.10, 2346.20, 2347.30), ok.priceAxisAnchors.map { it.value })
        assertEquals(listOf("2345.10", "2346.20", "2347.30"), ok.priceAxisAnchors.map { it.label })
        assertEquals(listOf(265, 415, 565), ok.priceAxisAnchors.map { it.yCenterPx })
        assertTrue(ok.priceAxisAnchors.all { it.side == PriceAxisSide.RIGHT })
        assertEquals(listOf(280, 780, 1280), ok.timeAxisAnchors.map { it.xCenterPx })
        assertTrue(ok.timeAxisAnchors.all { it.kind == TimeAxisLabelKind.DATE_TIME })
        assertTrue(ok.timeAxisAnchors.all { it.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER })
    }

    @Test fun marksSinglePriceTokenInsideMixedOcrLineAsEstimatedNotExact() {
        val result = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAUUSD M5", 20, 20, 260, 55),
                OcrLine("BUY 2345.10", 1440, 250, 1580, 280),
                OcrLine("2346.20", 1440, 400, 1530, 430),
                OcrLine("09:30", 300, 850, 360, 880),
                OcrLine("09:35", 500, 850, 560, 880)
            ), 1600, 900
        )
        assertEquals(AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE, result.priceAxisAnchors[0].positionMethod)
        assertTrue(result.priceAxisAnchors[0].xCenterPx > 1440)
        assertEquals(AxisAnchorPositionMethod.OCR_LINE_CENTER, result.priceAxisAnchors[1].positionMethod)
    }

    @Test fun normalizesThousandsSeparatorsAndExplicitSlashSymbol() {
        val result = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAU/USD", 20, 20, 180, 55),
                OcrLine("M5", 220, 20, 260, 55),
                OcrLine("2,345.10", 1450, 250, 1530, 280),
                OcrLine("2,346.20", 1450, 400, 1530, 430),
                OcrLine("2,347.30", 1450, 550, 1530, 580),
                OcrLine("20 Dec 2026 09:30", 200, 850, 360, 880),
                OcrLine("20 Dec 2026 09:35", 700, 850, 860, 880),
                OcrLine("20 Dec 2026 09:40", 1200, 850, 1360, 880)
            ), 1600, 900
        )
        assertTrue(result.accepted)
        assertEquals(listOf("2345.10", "2346.20", "2347.30"), result.priceLabels)
    }

    @Test fun retainsLeftAndRightPriceAxisCoordinatesAndMarksMultiTokenEstimates() {
        val result = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAUUSD M5", 20, 20, 260, 55),
                OcrLine("2345.10", 10, 250, 90, 280),
                OcrLine("2346.20", 1450, 400, 1530, 430),
                OcrLine("09:30 09:35", 300, 850, 560, 880),
                OcrLine("09:40", 650, 850, 710, 880)
            ),
            1600, 900
        )

        assertEquals(listOf(PriceAxisSide.LEFT, PriceAxisSide.RIGHT), result.priceAxisAnchors.map { it.side })
        assertEquals(listOf(265, 415), result.priceAxisAnchors.map { it.yCenterPx })
        assertEquals(listOf(AxisAnchorPositionMethod.OCR_LINE_CENTER, AxisAnchorPositionMethod.OCR_LINE_CENTER),
            result.priceAxisAnchors.map { it.positionMethod })
        val estimatedTimes = result.timeAxisAnchors.take(2)
        assertEquals(listOf("09:30", "09:35"), estimatedTimes.map { it.label })
        assertTrue(estimatedTimes.all { it.positionMethod == AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE })
        assertTrue(estimatedTimes[0].xCenterPx < estimatedTimes[1].xCenterPx)
        assertEquals(AxisAnchorPositionMethod.OCR_LINE_CENTER, result.timeAxisAnchors.last().positionMethod)
    }

    @Test fun createsCompositeDateTimeAnchorsForIntradayAxes() {
        val result = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAUUSD, H1", 20, 20, 260, 55),
                OcrLine("3899.50", 1440, 250, 1530, 280),
                OcrLine("3846.09", 1440, 400, 1530, 430),
                OcrLine("13 Nov 2026 10:00", 200, 600, 360, 630),
                OcrLine("16 Nov 2026 18:00", 1200, 600, 1380, 630)
            ),
            1536, 689
        )

        assertEquals(2, result.timeAxisAnchors.size)
        assertEquals(listOf("13 Nov 2026 10:00", "16 Nov 2026 18:00"), result.timeAxisAnchors.map { it.label })
        assertTrue(result.timeAxisAnchors.all { it.kind == TimeAxisLabelKind.DATE_TIME })
        assertEquals(listOf("10:00", "18:00"), result.timeLabels)
        assertEquals(listOf("13 Nov 2026", "16 Nov 2026"), result.dateLabels)
    }

    @Test fun avoidsInventingDateTimePairsWhenOcrTokenCountsDiffer() {
        val result = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAUUSD H1", 20, 20, 260, 55),
                OcrLine("3899.50", 1440, 250, 1530, 280),
                OcrLine("3846.09", 1440, 400, 1530, 430),
                OcrLine("13 Nov 10:00 14 Nov 18:00 19:00", 200, 600, 700, 630),
                OcrLine("16 Nov 20:00 17 Nov 21:00", 900, 600, 1380, 630)
            ),
            1536, 689
        )
        assertFalse(result.accepted)
        val compositeAnchors = result.timeAxisAnchors.filter { it.kind == TimeAxisLabelKind.DATE_TIME }
        assertEquals(listOf("16 Nov 20:00", "17 Nov 21:00"), compositeAnchors.map { it.label })
        assertTrue(compositeAnchors.none { it.sourceText.contains("13 Nov") })
        assertTrue(result.timeAxisAnchors.any {
            it.kind == TimeAxisLabelKind.DATE && it.sourceText.contains("13 Nov")
        })
        assertTrue(result.timeAxisAnchors.all { it.positionMethod == AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE })
    }

    @Test fun refusesNumbersThatAreNotLocatedOnChartAxes() {
        val lines = listOf(
            OcrLine("XAUUSD M5", 20, 20, 260, 55),
            OcrLine("2345.10 2346.20", 500, 250, 800, 280),
            OcrLine("09:30 09:35", 500, 500, 700, 530)
        )
        val result = ChartOcrInspector.assess(lines, 1600, 900)
        assertFalse(result.accepted)
        assertTrue(result.priceLabels.isEmpty())
        assertTrue(result.timeLabels.isEmpty())
    }

    @Test fun refusesMissingOrAmbiguousMetadata() {
        val result = ChartOcrInspector.assess(
            listOf(OcrLine("GOLD", 20, 20, 100, 50), OcrLine("2345.10", 1500, 250, 1580, 280), OcrLine("09:30", 200, 850, 260, 880)),
            1600, 900
        )
        assertFalse(result.accepted)
        assertNull(result.detectedSymbol)
        assertNull(result.detectedTimeframe)
        assertTrue(result.rejectionReasons.size >= 3)
        assertFalse(result.rejectionReasons.any { it.contains("زمان") })
    }
    @Test fun ignoresPersianMarketClosedOverlayWithoutRejectingChart() {
        val lines = listOf(
            OcrLine("XAUUSD, M5", 20, 20, 260, 55),
            OcrLine("بازار بسته است", 90, 78, 220, 105),
            OcrLine("3697.09", 1440, 100, 1530, 125),
            OcrLine("3684.54", 1440, 175, 1530, 200),
            OcrLine("3670.00", 1440, 250, 1530, 275),
            OcrLine("19 Nov 2026 20:00", 200, 600, 360, 630),
            OcrLine("19 Nov 2026 22:10", 700, 600, 860, 630),
            OcrLine("20 Nov 2026 02:10", 1200, 600, 1380, 630)
        )
        val result = ChartOcrInspector.assess(lines, 1536, 689)
        assertTrue(result.accepted)
        assertEquals("XAUUSD", result.detectedSymbol)
        assertEquals("M5", result.detectedTimeframe)
        assertTrue(result.ignoredUiStatusLines.isEmpty())
        assertFalse(result.rawText.contains("بازار بسته است"))
    }

    @Test fun ignoresEnglishMarketClosedOverlayAsNonChartMetadata() {
        val lines = listOf(
            OcrLine("XAUUSD H1", 20, 20, 260, 55),
            OcrLine("Market closed", 90, 78, 220, 105),
            OcrLine("3899.50", 1440, 100, 1530, 125),
            OcrLine("3870.00", 1440, 137, 1530, 162),
            OcrLine("3846.09", 1440, 175, 1530, 200),
            OcrLine("13 Nov 2026 10:00", 200, 600, 360, 630),
            OcrLine("16 Nov 2026 18:00", 700, 600, 860, 630),
            OcrLine("17 Nov 2026 10:00", 1200, 600, 1380, 630)
        )
        val result = ChartOcrInspector.assess(lines, 1536, 689)
        assertTrue(result.accepted)
        assertTrue(result.ignoredUiStatusLines.isEmpty())
        assertFalse(result.rawText.contains("Market closed", ignoreCase = true))
    }

    @Test fun acceptsDailyChartWithDateAxisInsteadOfIntradayClockTimes() {
        val lines = listOf(
            OcrLine("XAUUSD, D1", 20, 20, 260, 55),
            OcrLine("بازار بسته است", 90, 78, 220, 105),
            OcrLine("5668.04", 1440, 100, 1530, 125),
            OcrLine("5570.00", 1440, 137, 1530, 162),
            OcrLine("5470.99", 1440, 175, 1530, 200),
            OcrLine("12 Mar 2026", 200, 600, 330, 630),
            OcrLine("16 Apr 2026", 400, 600, 530, 630),
            OcrLine("4 Nov 2026", 1200, 600, 1320, 630)
        )
        val result = ChartOcrInspector.assess(lines, 1536, 689)
        assertTrue(result.accepted)
        assertEquals("D1", result.detectedTimeframe)
        assertEquals(3, result.dateLabels.size)
        assertTrue(result.timeLabels.isEmpty())
        assertTrue(result.ignoredUiStatusLines.isEmpty())
        assertFalse(result.rawText.contains("بازار بسته است"))
    }

    @Test fun prefersFocusedHeaderCropWhenFullFrameOcrLosesMInM15() {
        val fullFrame = listOf(
            OcrLine("XAUUSD, 5", 20, 20, 220, 55),
            OcrLine("3697.09", 1440, 100, 1530, 125),
            OcrLine("3684.54", 1440, 175, 1530, 200),
            OcrLine("3670.00", 1440, 250, 1530, 275),
            OcrLine("17 Nov 2026 06:15", 200, 600, 360, 630),
            OcrLine("17 Nov 2026 14:45", 700, 600, 860, 630),
            OcrLine("18 Nov 2026 06:15", 1200, 600, 1380, 630)
        )
        val focusedHeader = listOf(OcrLine("XAUUSD, M15", 20, 20, 260, 55))
        val result = ChartOcrInspector.assess(fullFrame, 1536, 689, focusedHeader)
        assertTrue(result.accepted)
        assertEquals("M15", result.detectedTimeframe)
    }

    @Test fun recognizesH4ChartTitleAndIntradayDateTimeAxis() {
        val lines = listOf(
            OcrLine("XAUUSD, H4", 20, 20, 260, 55),
            OcrLine("بازار بسته است", 90, 78, 220, 105),
            OcrLine("4536.63", 1440, 100, 1530, 125),
            OcrLine("4490.00", 1440, 137, 1530, 162),
            OcrLine("4448.98", 1440, 175, 1530, 200),
            OcrLine("23 Sep 2026 16:00", 200, 600, 360, 630),
            OcrLine("1 Oct 2026 00:00", 700, 600, 860, 630),
            OcrLine("1 Oct 2026 04:00", 1200, 600, 1380, 630)
        )
        val result = ChartOcrInspector.assess(lines, 1536, 689)
        assertTrue(result.accepted)
        assertEquals("H4", result.detectedTimeframe)
        assertEquals(3, result.timeLabels.size)
        assertTrue(result.ignoredUiStatusLines.isEmpty())
        assertFalse(result.rawText.contains("بازار بسته است"))
    }

    @Test fun normalizesCommonOcrLetterSForFiveInM5Header() {
        val lines = listOf(
            OcrLine("XAUUSD, MS", 20, 20, 260, 55),
            OcrLine("3697.09", 1440, 100, 1530, 125),
            OcrLine("3684.54", 1440, 175, 1530, 200),
            OcrLine("3670.00", 1440, 250, 1530, 275),
            OcrLine("19 Nov 2026 20:00", 200, 600, 360, 630),
            OcrLine("19 Nov 2026 22:10", 700, 600, 860, 630),
            OcrLine("20 Nov 2026 02:10", 1200, 600, 1380, 630)
        )
        val result = ChartOcrInspector.assess(lines, 1536, 689)
        assertTrue(result.accepted)
        assertEquals("M5", result.detectedTimeframe)
    }

}
