package com.moji.xauusd.backtest

data class ProbabilityObservation(val probability: Double, val outcome: Boolean, val isOutOfSample: Boolean)
data class CalibrationMetrics(
    val sampleCount: Int,
    val minimumSampleStudyId: String,
    val calibrationStudyId: String,
    val brierScore: Double?,
    val bins: List<CalibrationBin>,
    val sampleSufficient: Boolean
)
data class CalibrationBin(
    val lowerInclusive: Double,
    val upperExclusive: Double,
    val count: Int,
    val meanForecast: Double?,
    val observedWinRate: Double?
)

/** Reports calibration only when the caller supplies genuinely out-of-sample observations. */
object ProbabilityCalibration {
    fun evaluate(
        observations: List<ProbabilityObservation>,
        minimumSamples: Int,
        minimumSampleStudyId: String,
        minimumSampleStudyApproved: Boolean,
        calibrationStudyId: String,
        calibrationStudyApproved: Boolean,
        binCount: Int = 10
    ): CalibrationMetrics {
        require(minimumSamples >= 1 && binCount >= 2)
        require(minimumSampleStudyId.isNotBlank() && minimumSampleStudyApproved) {
            "A documented and approved sample-size study is required."
        }
        require(calibrationStudyId.isNotBlank() && calibrationStudyApproved) {
            "A separate documented and approved calibration study is required."
        }
        require(observations.all { it.probability.isFinite() && it.probability in 0.0..1.0 })
        require(observations.all { it.isOutOfSample }) { "Calibration accepts only explicitly out-of-sample observations." }
        val bins = (0 until binCount).map { index ->
            val lower = index.toDouble() / binCount
            val upper = (index + 1.0) / binCount
            val members = observations.filter {
                it.probability >= lower && (it.probability < upper || index == binCount - 1 && it.probability <= 1.0)
            }
            CalibrationBin(lower, upper, members.size,
                members.takeIf { it.isNotEmpty() }?.map { it.probability }?.average(),
                members.takeIf { it.isNotEmpty() }?.count { it.outcome }?.toDouble()?.div(members.size))
        }
        val enough = observations.size >= minimumSamples
        return CalibrationMetrics(
            observations.size,
            minimumSampleStudyId,
            calibrationStudyId,
            observations.takeIf { it.isNotEmpty() }?.map { (it.probability - if (it.outcome) 1.0 else 0.0).let { error -> error * error } }?.average(),
            bins,
            sampleSufficient = enough
        )
    }
}
