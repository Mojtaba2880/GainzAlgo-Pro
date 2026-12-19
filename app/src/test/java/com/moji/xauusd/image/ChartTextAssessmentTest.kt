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
            OcrLine("09:30", 300, 850, 360, 880),
            OcrLine("09:35", 500, 850, 560, 880)
        )
        val ok = ChartOcrInspector.assess(lines, 1600, 900)
        assertTrue(ok.accepted)
        assertEquals("XAUUSD", ok.detectedSymbol)
        assertEquals("M5", ok.detectedTimeframe)
        assertEquals(2, ok.priceLabels.size)
        assertEquals(2, ok.timeLabels.size)
    }

    @Test fun normalizesThousandsSeparatorsAndExplicitSlashSymbol() {
        val result = ChartOcrInspector.assess(
            listOf(
                OcrLine("XAU/USD", 20, 20, 180, 55),
                OcrLine("M5", 220, 20, 260, 55),
                OcrLine("2,345.10", 1450, 250, 1530, 280),
                OcrLine("2,346.20", 1450, 400, 1530, 430),
                OcrLine("09:30", 300, 850, 360, 880),
                OcrLine("09:35", 500, 850, 560, 880)
            ), 1600, 900
        )
        assertTrue(result.accepted)
        assertEquals(listOf("2345.10", "2346.20"), result.priceLabels)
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
        assertTrue(result.rejectionReasons.size >= 4)
    }
}
