package com.moji.xauusd.image

/**
 * Explicit chart-style color semantics. RGB keys are exact 24-bit colors observed in the
 * selected chart profile; unknown or ambiguous colors are rejected rather than guessed.
 */
enum class CandlePixelDirection { BULLISH, BEARISH }

data class CandlePixelColorProfile(
    val directionByRgb: Map<Int, CandlePixelDirection>
) {
    fun validate(): String? {
        // JPEG palettes may contain multiple exact RGB shades for each direction.
        // Preserve exact lookup so unobserved colors still fail closed.
        if (directionByRgb.isEmpty() ||
            directionByRgb.values.none { it == CandlePixelDirection.BULLISH } ||
            directionByRgb.values.none { it == CandlePixelDirection.BEARISH }
        ) {
            return "Observed bullish and bearish candle color families are both required."
        }
        if (directionByRgb.keys.any { it !in 0x000000..0xFFFFFF }) {
            return "Candle profile colors must be 24-bit RGB values."
        }
        return null
    }
}

data class ScreenshotOhlcCandidate(
    val pixelBounds: CandlePixelCandidate,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val direction: CandlePixelDirection
)

/**
 * Maps detected candle geometry to prices only when an explicit chart color profile and
 * an accepted price-axis calibration are supplied. This does not infer plot bounds,
 * timestamps, candle closure, or chart style. It therefore cannot independently authorize
 * an analysis signal.
 */
object ScreenshotOhlcPixelMapper {
    fun map(
        candidates: List<CandlePixelCandidate>,
        colorProfile: CandlePixelColorProfile,
        calibration: PriceAxisCalibrationCandidate
    ): Result<List<ScreenshotOhlcCandidate>> {
        colorProfile.validate()?.let { return Result.failure(IllegalArgumentException(it)) }
        if (candidates.isEmpty()) {
            return Result.failure(IllegalArgumentException("No candle pixel candidates were supplied."))
        }
        val clippedIndex = candidates.indexOfFirst { it.touchesPlotBoundary }
        if (clippedIndex >= 0) {
            return Result.failure(IllegalArgumentException(
                "Candle $clippedIndex touches the selected plot boundary; its body or wick may be clipped, so complete OHLC cannot be mapped safely."
            ))
        }
        if (candidates.zipWithNext().any { (a, b) ->
                a.left >= b.left || a.right >= b.left
            }) {
            return Result.failure(IllegalArgumentException("Candle pixel candidates overlap or are not ordered."))
        }

        val mapped = mutableListOf<ScreenshotOhlcCandidate>()
        for ((index, candidate) in candidates.withIndex()) {
            val direction = colorProfile.directionByRgb[candidate.dominantRgb]
                ?: return Result.failure(IllegalArgumentException(
                    "Candle $index uses a color absent from the explicit chart profile."
                ))
            if (candidate.left > candidate.right ||
                candidate.highY > candidate.bodyTopY ||
                candidate.bodyTopY > candidate.bodyBottomY ||
                candidate.bodyBottomY > candidate.lowY
            ) {
                return Result.failure(IllegalArgumentException("Candle $index has inconsistent pixel geometry."))
            }

            val highEdge = calibration.priceAt(candidate.highY.toDouble())
                ?: return Result.failure(IllegalArgumentException("Candle $index high is outside calibrated price-axis coverage."))
            val lowEdge = calibration.priceAt(candidate.lowY.toDouble())
                ?: return Result.failure(IllegalArgumentException("Candle $index low is outside calibrated price-axis coverage."))
            val bodyA = calibration.priceAt(candidate.bodyTopY.toDouble())
                ?: return Result.failure(IllegalArgumentException("Candle $index body top is outside calibrated price-axis coverage."))
            val bodyB = calibration.priceAt(candidate.bodyBottomY.toDouble())
                ?: return Result.failure(IllegalArgumentException("Candle $index body bottom is outside calibrated price-axis coverage."))

            val bodyLow = minOf(bodyA, bodyB)
            val bodyHigh = maxOf(bodyA, bodyB)
            val high = maxOf(highEdge, lowEdge, bodyHigh)
            val low = minOf(highEdge, lowEdge, bodyLow)
            val open: Double
            val close: Double
            when (direction) {
                CandlePixelDirection.BULLISH -> { open = bodyLow; close = bodyHigh }
                CandlePixelDirection.BEARISH -> { open = bodyHigh; close = bodyLow }
            }
            if (!listOf(open, high, low, close).all { it.isFinite() && it > 0.0 } ||
                high < maxOf(open, close) || low > minOf(open, close) || high <= low
            ) {
                return Result.failure(IllegalArgumentException("Candle $index produced invalid OHLC values."))
            }
            mapped += ScreenshotOhlcCandidate(candidate, open, high, low, close, direction)
        }
        return Result.success(mapped)
    }
}
