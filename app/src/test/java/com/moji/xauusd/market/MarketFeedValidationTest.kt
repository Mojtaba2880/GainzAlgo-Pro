package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test

class MarketFeedValidationTest {
    @Test fun candleDomainRejectsImpossibleOhlc() {
        assertFalse(Candle(1, 10.0, 9.0, 8.0, 9.5).isValid())
        assertFalse(Candle(1, 10.0, 11.0, 12.0, 10.5).isValid())
        assertTrue(Candle(1, 10.0, 12.0, 9.0, 11.0, 5.0).isValid())
    }

    @Test fun candleRequiresPositiveFinitePricesAndNonNegativeVolume() {
        assertFalse(Candle(1, Double.NaN, 12.0, 9.0, 11.0).isValid())
        assertFalse(Candle(1, 10.0, 12.0, 9.0, 11.0, -1.0).isValid())
        assertFalse(Candle(0, 10.0, 12.0, 9.0, 11.0).isValid())
    }

    @Test fun quoteTimestampMustBeRecentEvenWhenProviderClaimsFresh() {
        val now = 1_800_000_000_000L
        assertTrue(isQuoteTimestampFresh(now, now))
        assertTrue(isQuoteTimestampFresh(now - 300_000L, now))
        assertFalse(isQuoteTimestampFresh(now - 300_001L, now))
    }

    @Test fun quoteTimestampRejectsExcessiveFutureSkewAndInvalidClocks() {
        val now = 1_800_000_000_000L
        assertTrue(isQuoteTimestampFresh(now + 30_000L, now))
        assertFalse(isQuoteTimestampFresh(now + 30_001L, now))
        assertFalse(isQuoteTimestampFresh(0L, now))
        assertFalse(isQuoteTimestampFresh(now, 0L))
    }
}
