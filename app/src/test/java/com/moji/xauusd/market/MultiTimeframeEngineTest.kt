package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test

class MultiTimeframeEngineTest {
    private fun series(size: Int, slope: Double) = (0 until size).map { i ->
        val close = 2000.0 + i * slope
        Candle(i * 300_000L + 1, close, close + 0.5, close - 0.5, close)
    }

    @Test fun missingRequiredTimeframeBlocksMtfAssessment() {
        val result = MultiTimeframeEngine.analyze(mapOf("H4" to series(40, 0.1)))
        assertFalse(result.valid)
        assertTrue(result.errors.any { it.contains("M5") })
    }

    @Test fun mtfDoesNotClaimIndependentVotesOrCreateTradeProbability() {
        val data = mapOf(
            "H4" to series(40, 0.1), "H1" to series(40, 0.1),
            "M15" to series(40, 0.1), "M5" to series(40, 0.1)
        )
        val result = MultiTimeframeEngine.analyze(data)
        assertTrue(result.valid)
        assertTrue(result.note.contains("احتمال"))
        assertTrue(result.structures.containsKey("M5"))
    }

    @Test fun partialPreviewRequiresM5ButAllowsMissingOrInvalidHigherTimeframes() {
        val result = MultiTimeframeEngine.analyze(
            mapOf(
                "H4" to series(5, 0.1),
                "M5" to series(40, 0.1)
            ),
            allowPartialHigherTimeframes = true
        )

        assertTrue("Partial preview should retain readable M5: $result", result.valid)
        assertTrue(result.structures.containsKey("M5"))
        assertFalse(result.structures.containsKey("H4"))
        assertTrue(result.warnings.any { it.contains("H4") })
        assertTrue(result.warnings.any { it.contains("H1") && it.contains("موجود نیست") })
        assertTrue(result.warnings.any { it.contains("M15") && it.contains("موجود نیست") })
    }


    @Test fun invalidOptionalDailyStructureDoesNotBlockRequiredMtf() {
        val data = mapOf(
            "D1" to series(5, 0.1),
            "H4" to series(40, 0.1),
            "H1" to series(40, 0.1),
            "M15" to series(40, 0.1),
            "M5" to series(40, 0.1)
        )
        val result = MultiTimeframeEngine.analyze(data)

        assertTrue("An insufficient optional D1 must not block required frames: $result", result.valid)
        assertFalse(result.structures.containsKey("D1"))
        assertTrue(result.warnings.any { it.contains("D1") })
        assertTrue(result.structures.keys.containsAll(listOf("H4", "H1", "M15", "M5")))
    }

}
