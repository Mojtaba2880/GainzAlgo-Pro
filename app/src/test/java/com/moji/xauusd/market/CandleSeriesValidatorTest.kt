package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test

class CandleSeriesValidatorTest {
    private val interval = 300_000L
    private val now = 30_000_000L
    private val chronological = (0 until 50).map { index ->
        val openTime = now - interval - (49 - index) * interval
        Candle(openTime, 2000.0, 2001.0, 1999.0, 2000.5)
    }

    @Test fun reversesNewestFirstProviderPayloadToChronologicalSeries() {
        val result = CandleSeriesValidator.normalizeNewestFirst(
            chronological.reversed(), interval, now, "M5"
        )
        assertEquals(chronological.first().epochMillis, result.first().epochMillis)
        assertEquals(chronological.last().epochMillis, result.last().epochMillis)
        assertTrue(result.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis })
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsDuplicateTimestamps() {
        val duplicate = chronological.dropLast(1) + chronological.last().copy(epochMillis = chronological[0].epochMillis)
        CandleSeriesValidator.normalizeNewestFirst(duplicate, interval, now, "M5")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsStaleLastClosedCandle() {
        CandleSeriesValidator.normalizeNewestFirst(
            chronological, interval, now + interval * 4, "M5"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsMisalignedUtcTimes() {
        val bad = chronological.mapIndexed { index, candle ->
            if (index == 0) candle.copy(epochMillis = candle.epochMillis + 1L) else candle
        }
        CandleSeriesValidator.normalizeNewestFirst(bad, interval, now, "M5")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCandleCloseTimestampOverflow() {
        val lastAligned = Long.MAX_VALUE - (Long.MAX_VALUE % interval)
        val nearLimit = (0 until 50).map { index ->
            val timestamp = lastAligned - (49L - index) * interval
            Candle(timestamp, 2000.0, 2001.0, 1999.0, 2000.5)
        }
        CandleSeriesValidator.normalizeNewestFirst(
            nearLimit, interval, Long.MAX_VALUE, "M5"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNegativeFutureSkewConfiguration() {
        CandleSeriesValidator.normalizeNewestFirst(
            chronological, interval, now, "M5", maximumFutureSkewMillis = -1L
        )
    }
}
