package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test

class MarketStructureEngineTest {
    private fun candles(values: List<Double>) = values.mapIndexed { i, close ->
        Candle(i * 300_000L + 1, close - 0.2, close + 0.5, close - 0.5, close)
    }

    @Test fun rejectsInvalidOrUnorderedData() {
        val valid = candles((1..12).map { it.toDouble() })
        assertFalse(MarketStructureEngine.analyze(valid.reversed()).dataValid)
        assertFalse(MarketStructureEngine.analyze(valid.dropLast(4)).dataValid)
    }

    @Test fun reportsOnlyConfirmedPivotsAndClosedBarEvents() {
        val values = listOf(10.0, 11.0, 13.0, 11.0, 10.0, 11.0, 12.0, 11.0, 10.0, 11.0, 12.0, 14.0, 15.0, 16.0)
        val result = MarketStructureEngine.analyze(candles(values))
        assertTrue(result.dataValid)
        assertTrue(result.events.all { it.confirmedAtIndex >= it.sourceIndex })
        assertTrue(result.events.filter { it.type == EventType.SWING_HIGH }.all { it.confirmedAtIndex > it.sourceIndex })
    }

    @Test fun detectsAnOlderUnsweptHighAfterANewerLowerHighIsConfirmed() {
        fun bar(index: Int, open: Double, high: Double, low: Double, close: Double) =
            Candle(index * 300_000L + 1L, open, high, low, close)

        val bars = listOf(
            bar(0, 8.5, 9.0, 8.0, 8.5),
            bar(1, 8.6, 9.5, 8.1, 9.0),
            bar(2, 9.2, 10.0, 8.5, 9.0), // Older confirmed high: 10.0
            bar(3, 8.8, 9.2, 8.4, 8.6),
            bar(4, 8.4, 9.0, 8.0, 8.5),
            bar(5, 7.8, 8.0, 7.5, 7.8),
            bar(6, 7.9, 8.2, 7.6, 8.0),
            bar(7, 8.1, 8.5, 7.8, 8.2), // Newer lower high: 8.5
            bar(8, 7.8, 8.0, 7.3, 7.6),
            bar(9, 7.6, 8.1, 7.2, 7.7),
            bar(10, 8.0, 10.5, 7.9, 9.0), // Sweeps 10.0, closes above 8.5 only
            bar(11, 8.9, 9.2, 8.4, 8.8),
            bar(12, 8.8, 9.0, 8.5, 8.7)
        )

        val result = MarketStructureEngine.analyze(bars)
        val sweep = result.events.singleOrNull {
            it.type == EventType.LIQUIDITY_SWEEP && it.sourceIndex == 2
        }

        assertTrue(result.dataValid)
        assertNotNull("Older high should remain a detectable liquidity level.", sweep)
        assertEquals(10.0, sweep!!.price, 1e-8)
        assertEquals(10, sweep.confirmedAtIndex)

        val olderHigh = result.activeSwingHighs.singleOrNull { it.sourceIndex == 2 }
        assertNotNull("The wick-swept level remains unbroken because the candle closed below it.", olderHigh)
        assertEquals(10.0, olderHigh!!.price, 1e-8)
        assertTrue(olderHigh.swept)
        assertFalse(
            "The newer 8.5 swing was broken by a close above it and must not remain active.",
            result.activeSwingHighs.any { it.sourceIndex == 7 }
        )
    }

    @Test fun labelsDoNotCreateDuplicateVotes() {
        val values = (0..35).map { 100.0 + kotlin.math.sin(it / 2.0) * 2.0 }
        val result = MarketStructureEngine.analyze(candles(values))
        val structural = result.events.filter { it.type == EventType.BOS || it.type == EventType.CHOCH }
        assertEquals(structural.map { it.id }.distinct().size, structural.size)
        assertTrue(structural.all { "smc" in it.labels && "ict" in it.labels })
    }
}
