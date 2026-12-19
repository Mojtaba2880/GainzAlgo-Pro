package com.moji.xauusd.backtest

import kotlin.random.Random

data class NumericInterval(val lower: Double, val upper: Double)
data class OutOfSampleStatistics(
    val sampleCount: Int,
    val meanR: Double,
    val expectancyInterval: NumericInterval,
    val winRate: Double,
    val winRateInterval: NumericInterval,
    val profitFactor: Double?,
    val profitFactorInterval: NumericInterval?,
    val confidenceLevel: Double,
    val bootstrapResamples: Int,
    val method: String
)

/**
 * Deterministic percentile bootstrap over net R-multiples from a separate OOS test period.
 * This computes uncertainty intervals; it does not decide whether the sample is large enough.
 */
object OutOfSampleStatisticsEngine {
    fun evaluate(
        netRMultiples: List<Double>,
        explicitlyOutOfSample: Boolean,
        bootstrapResamples: Int = 10_000,
        confidenceLevel: Double = 0.95,
        seed: Long = 31L
    ): OutOfSampleStatistics {
        require(explicitlyOutOfSample) { "Confidence intervals require an explicitly out-of-sample dataset." }
        require(netRMultiples.size >= 2 && netRMultiples.all { it.isFinite() })
        require(bootstrapResamples >= 1_000)
        require(confidenceLevel in 0.80..0.999)
        val n = netRMultiples.size
        val mean = netRMultiples.average()
        val winRate = netRMultiples.count { it > 0.0 }.toDouble() / n
        val profitFactor = profitFactor(netRMultiples)
        val rng = Random(seed)
        val means = DoubleArray(bootstrapResamples)
        val winRates = DoubleArray(bootstrapResamples)
        val profitFactors = ArrayList<Double>(bootstrapResamples)

        repeat(bootstrapResamples) { iteration ->
            val sample = List(n) { netRMultiples[rng.nextInt(n)] }
            means[iteration] = sample.average()
            winRates[iteration] = sample.count { it > 0.0 }.toDouble() / n
            profitFactor(sample)?.takeIf { it.isFinite() }?.let(profitFactors::add)
        }

        val alpha = (1.0 - confidenceLevel) / 2.0
        val expectancyInterval = interval(means, alpha)
        val winRateInterval = interval(winRates, alpha)
        val pfInterval = if (profitFactors.size == bootstrapResamples) {
            interval(profitFactors.toDoubleArray(), alpha)
        } else null

        return OutOfSampleStatistics(
            n, mean, expectancyInterval, winRate, winRateInterval, profitFactor,
            pfInterval, confidenceLevel, bootstrapResamples, "deterministic percentile bootstrap"
        )
    }

    private fun profitFactor(values: List<Double>): Double? {
        val gains = values.filter { it > 0.0 }.sum()
        val losses = -values.filter { it < 0.0 }.sum()
        return if (losses > 0.0) gains / losses else null
    }

    private fun interval(values: DoubleArray, alpha: Double): NumericInterval {
        val sorted = values.sortedArray()
        return NumericInterval(percentile(sorted, alpha), percentile(sorted, 1.0 - alpha))
    }

    private fun percentile(sorted: DoubleArray, p: Double): Double {
        val position = p * (sorted.size - 1)
        val lower = position.toInt()
        val upper = kotlin.math.ceil(position).toInt()
        if (lower == upper) return sorted[lower]
        val weight = position - lower
        return sorted[lower] * (1.0 - weight) + sorted[upper] * weight
    }
}
