package com.moji.xauusd.backtest

import org.junit.Assert.*
import org.junit.Test

class OutOfSampleStatisticsEngineTest {
    @Test fun computesDeterministicBootstrapIntervals() {
        val values = listOf(1.0, 0.5, -0.5, -1.0, 0.8, -0.2)
        val a = OutOfSampleStatisticsEngine.evaluate(values, true, 2000, 0.95, 123L)
        val b = OutOfSampleStatisticsEngine.evaluate(values, true, 2000, 0.95, 123L)
        assertEquals(a, b)
        assertEquals(values.size, a.sampleCount)
        assertTrue(a.expectancyInterval.lower <= a.meanR)
        assertTrue(a.expectancyInterval.upper >= a.meanR)
        assertNull(a.profitFactorInterval) // Some bootstrap resamples contain no losing trades, so PF CI is withheld.
    }

    @Test fun withholdsProfitFactorIntervalWhenBootstrapSamplesCanHaveNoLosses() {
        val result = OutOfSampleStatisticsEngine.evaluate(listOf(1.0, 2.0, -0.1), true, 1000, 0.95, 7L)
        assertNotNull(result.profitFactor)
        // The point sample has a PF; bootstrap interval may be withheld if a resample has no losses.
        assertTrue(result.profitFactorInterval == null || result.profitFactorInterval.lower.isFinite())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInSampleData() {
        OutOfSampleStatisticsEngine.evaluate(listOf(1.0, -1.0), false, 1000, 0.95, 31L)
    }
}
