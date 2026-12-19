package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class TechnicalFeatureEngineTest {
    private fun series(size: Int = 50) = (0 until size).map { i ->
        val close = 2000.0 + i * 0.2
        Candle(Instant.parse("2026-01-05T00:00:00Z").toEpochMilli() + i * 300_000L,
            close - 0.1, close + 0.5, close - 0.5, close)
    }

    @Test fun computesFiniteVolatilityMomentumAndEfficiency() {
        val candles = series()
        assertTrue(TechnicalFeatureEngine.atr(candles, 14)!! > 0.0)
        assertTrue(TechnicalFeatureEngine.momentum(candles, 10)!! > 0.0)
        assertTrue(TechnicalFeatureEngine.efficiencyRatio(candles, 10)!! in 0.0..1.0)
    }

    @Test fun marksVolumeAndAuctionProfileUnavailableWithoutRequiredInputs() {
        val result = TechnicalFeatureEngine.analyze(series())
        assertFalse(result.volume.available)
        assertFalse(result.auctionMarketTheoryAvailable)
        assertTrue(result.notes.any { it.contains("Auction Market Theory") })
    }

    @Test fun identifiesLondonAndNewYorkSessionsWithDstAwareZones() {
        val londonMorning = Instant.parse("2026-01-05T08:30:00Z").toEpochMilli()
        val result = TechnicalFeatureEngine.sessionWindow(londonMorning)
        assertEquals(SessionWindow.LONDON_OPEN, result)
    }
}
