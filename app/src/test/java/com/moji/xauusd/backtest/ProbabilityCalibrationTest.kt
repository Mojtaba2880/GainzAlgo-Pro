package com.moji.xauusd.backtest

import org.junit.Assert.*
import org.junit.Test

class ProbabilityCalibrationTest {
    @Test fun doesNotClaimReliabilityBelowMinimumSample() {
        val result = ProbabilityCalibration.evaluate(
            listOf(ProbabilityObservation(0.8, true), ProbabilityObservation(0.7, false)), minimumSamples = 100
        )
        assertFalse(result.reliable)
        assertEquals(2, result.sampleCount)
        assertNotNull(result.brierScore)
    }

    @Test fun calculatesBrierScoreAndBinsForOutOfSampleInputs() {
        val result = ProbabilityCalibration.evaluate(
            listOf(ProbabilityObservation(0.8, true), ProbabilityObservation(0.2, false)), minimumSamples = 2
        )
        assertTrue(result.reliable)
        assertEquals(0.04, result.brierScore!!, 0.000001)
    }
}
