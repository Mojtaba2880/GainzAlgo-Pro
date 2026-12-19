package com.moji.xauusd.backtest

import org.junit.Assert.*
import org.junit.Test

class ProbabilityCalibrationTest {
    @Test fun doesNotClaimReliabilityBelowMinimumSample() {
        val result = ProbabilityCalibration.evaluate(
            listOf(
                ProbabilityObservation(0.8, true, true),
                ProbabilityObservation(0.7, false, true)
            ),
            minimumSamples = 100,
            minimumSampleStudyId = "power-study-001",
            minimumSampleStudyApproved = true,
            calibrationStudyId = "calibration-study-001",
            calibrationStudyApproved = true
        )
        assertFalse(result.sampleSufficient)
        assertEquals(2, result.sampleCount)
        assertNotNull(result.brierScore)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInSampleCalibrationRows() {
        ProbabilityCalibration.evaluate(
            listOf(ProbabilityObservation(0.8, true, false)),
            minimumSamples = 1,
            minimumSampleStudyId = "power-study-001",
            minimumSampleStudyApproved = true,
            calibrationStudyId = "calibration-study-001",
            calibrationStudyApproved = true
        )
    }

    @Test fun calculatesBrierScoreAndBinsForOutOfSampleInputs() {
        val result = ProbabilityCalibration.evaluate(
            listOf(
                ProbabilityObservation(0.8, true, true),
                ProbabilityObservation(0.2, false, true)
            ),
            minimumSamples = 2,
            minimumSampleStudyId = "power-study-001",
            minimumSampleStudyApproved = true,
            calibrationStudyId = "calibration-study-001",
            calibrationStudyApproved = true
        )
        assertTrue(result.sampleSufficient)
        assertEquals(0.04, result.brierScore!!, 0.000001)
    }
}
