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
        if (directionByRgb.isEmpty()) {
            return "At least one observed candle color with explicit direction is required."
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
        calibration: PriceAxisCalibrationCandidate,
        /** Screenshot-coordinate plot bounds; enables only bounded half-tick edge mapping. */
        plotBounds: BitmapPlotBounds? = null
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

        if (plotBounds != null && (
                plotBounds.left < 0 || plotBounds.top < 0 ||
                plotBounds.left > plotBounds.right || plotBounds.top > plotBounds.bottom
            )
        ) {
            return Result.failure(IllegalArgumentException("Selected plot bounds are invalid for price mapping."))
        }

        val mapped = mutableListOf<ScreenshotOhlcCandidate>()
        for ((index, candidate) in candidates.withIndex()) {
            if (plotBounds != null && (
                    candidate.left < plotBounds.left || candidate.right > plotBounds.right ||
                    candidate.highY < plotBounds.top || candidate.lowY > plotBounds.bottom
                )
            ) {
                return Result.failure(IllegalArgumentException(
                    "Candle $index geometry is outside the selected plot bounds."
                ))
            }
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

            fun calibratedPrice(y: Int): Double? = if (plotBounds == null) {
                calibration.priceAt(y.toDouble())
            } else {
                calibration.priceAtWithinPlot(y.toDouble(), plotBounds.top, plotBounds.bottom)
            }
            val highEdge = calibratedPrice(candidate.highY)
                ?: return Result.failure(IllegalArgumentException(
                    "Candle $index high at y=${candidate.highY} is outside calibrated price-axis coverage."
                ))
            val lowEdge = calibratedPrice(candidate.lowY)
                ?: return Result.failure(IllegalArgumentException(
                    "Candle $index low at y=${candidate.lowY} is outside calibrated price-axis coverage."
                ))
            val bodyA = calibratedPrice(candidate.bodyTopY)
                ?: return Result.failure(IllegalArgumentException(
                    "Candle $index body top at y=${candidate.bodyTopY} is outside calibrated price-axis coverage."
                ))
            val bodyB = calibratedPrice(candidate.bodyBottomY)
                ?: return Result.failure(IllegalArgumentException(
                    "Candle $index body bottom at y=${candidate.bodyBottomY} is outside calibrated price-axis coverage."
                ))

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
