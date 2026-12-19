package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test

class ChartTextAssessmentTest {
    @Test fun acceptsOnlyExplicitSymbolTimeframeAndBothAxes() {
        val ok = ChartOcrInspector.assess(listOf("XAUUSD", "M5", "2345.10", "2346.20", "09:30", "09:35"))
        assertTrue(ok.accepted)
        assertEquals("XAUUSD", ok.detectedSymbol)
        assertEquals("M5", ok.detectedTimeframe)
    }

    @Test fun refusesMissingOrAmbiguousMetadata() {
        val result = ChartOcrInspector.assess(listOf("GOLD", "5", "2345.10", "09:30"))
        assertFalse(result.accepted)
        assertNull(result.detectedSymbol)
        assertNull(result.detectedTimeframe)
        assertTrue(result.rejectionReasons.size >= 3)
    }
}
