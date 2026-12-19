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

    @Test fun labelsDoNotCreateDuplicateVotes() {
        val values = (0..35).map { 100.0 + kotlin.math.sin(it / 2.0) * 2.0 }
        val result = MarketStructureEngine.analyze(candles(values))
        val structural = result.events.filter { it.type == EventType.BOS || it.type == EventType.CHOCH }
        assertEquals(structural.map { it.id }.distinct().size, structural.size)
        assertTrue(structural.all { "smc" in it.labels && "ict" in it.labels })
    }
}
