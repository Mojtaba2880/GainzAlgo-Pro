package com.moji.xauusd.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartOcrInspectorTest {
    @Test fun dailyChartUsesDateAxisLabelsWithoutRequiringIntradayClockLabels() {
        val lines = listOf(
            OcrLine("XAUUSD", 20, 20, 180, 55),
            OcrLine("D1", 190, 20, 230, 55),
            OcrLine("2350.50", 1450, 250, 1580, 280),
            OcrLine("2325.25", 1450, 500, 1580, 530),
            OcrLine("18 Dec 2026", 180, 835, 300, 865),
            OcrLine("19 Dec 2026", 700, 835, 820, 865),
            OcrLine("20 Dec 2026", 1200, 835, 1320, 865)
        )

        val assessment = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue("D1 must be accepted using horizontal-axis dates", assessment.accepted)
        assertEquals("D1", assessment.detectedTimeframe)
        assertEquals(3, assessment.dateLabels.size)
        assertTrue(assessment.timeLabels.isEmpty())
    }

    @Test fun marketClosedOverlayIsIgnoredAndCannotRejectDailyChart() {
        val lines = listOf(
            OcrLine("XAUUSD", 20, 20, 180, 55),
            OcrLine("D1", 190, 20, 230, 55),
            OcrLine("بازار بسته است", 600, 420, 1000, 460),
            OcrLine("2350.50", 1450, 250, 1580, 280),
            OcrLine("2325.25", 1450, 500, 1580, 530),
            OcrLine("18 Dec 2026", 180, 835, 300, 865),
            OcrLine("19 Dec 2026", 700, 835, 820, 865)
        )

        val assessment = ChartOcrInspector.assess(lines, 1600, 900)

        assertTrue("Platform market-status text is not chart evidence", assessment.accepted)
        assertEquals("D1", assessment.detectedTimeframe)
        assertEquals(listOf("بازار بسته است"), assessment.ignoredUiStatusLines)
    }
}
