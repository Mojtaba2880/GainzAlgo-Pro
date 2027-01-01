package com.moji.xauusd.image

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * A geometric, affine price-axis fit derived from OCR label anchors.
 *
 * The result is deliberately named a candidate: passing this numerical fit does not
 * validate OCR placement, chart type, broker parity, candle pixels, or OHLC extraction.
 * Production use requires calibration against a labelled real-chart corpus.
 */
class PriceAxisCalibrationCandidate internal constructor(
    val side: PriceAxisSide,
    val pricePerPixel: Double,
    val priceAtPixelZero: Double,
    val anchorCount: Int,
    val minimumPixelY: Int,
    val maximumPixelY: Int,
    val minimumPrice: Double,
    val maximumPrice: Double,
    val maximumResidualPixels: Double,
    val rootMeanSquareResidualPixels: Double,
    val residualLimitPixels: Double,
    /** Maximum edge extrapolation, limited to half the median distance between OCR ticks. */
    val maximumExtrapolationPixels: Double
) {
    /** Returns null outside the vertical span supported by the observed axis labels. */
    fun priceAt(pixelY: Double): Double? {
        if (!pixelY.isFinite() || pixelY < minimumPixelY || pixelY > maximumPixelY) return null
        return (priceAtPixelZero + pricePerPixel * pixelY).takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * Maps a point inside the selected plot, allowing only the small edge continuation
     * needed when the plot extends half a tick beyond the first/last visible OCR label.
     * It never extrapolates beyond that bounded margin or outside the selected plot.
     */
    fun priceAtWithinPlot(pixelY: Double, plotTopY: Int, plotBottomY: Int): Double? {
        if (!pixelY.isFinite() || plotTopY < 0 || plotTopY > plotBottomY ||
            pixelY < plotTopY || pixelY > plotBottomY ||
            pixelY < minimumPixelY - maximumExtrapolationPixels ||
            pixelY > maximumPixelY + maximumExtrapolationPixels
        ) return null
        return (priceAtPixelZero + pricePerPixel * pixelY)
            .takeIf { it.isFinite() && it > 0.0 }
    }

    /** Returns null when the requested price would require extrapolation beyond the anchors. */
    fun pixelYAt(price: Double): Double? {
        if (!price.isFinite() || price < minimumPrice || price > maximumPrice) return null
        val y = (price - priceAtPixelZero) / pricePerPixel
        return y.takeIf { it.isFinite() && y >= minimumPixelY && y <= maximumPixelY }
    }
}

sealed interface PriceAxisCalibrationResult {
    data class Candidate(val calibration: PriceAxisCalibrationCandidate) : PriceAxisCalibrationResult
    data class Rejected(val reasons: List<String>) : PriceAxisCalibrationResult
}

/**
 * Fits price = intercept + slope * pixelY using ordinary least squares.
 *
 * Caller must provide an explicit pixel-residual limit selected from a benchmark;
 * this class does not invent a tolerance or mark a candidate as production-verified.
 */
object PriceAxisCalibrator {
    fun fit(
        anchors: List<PriceAxisAnchor>,
        imageWidthPx: Int,
        imageHeightPx: Int,
        maxResidualPixels: Double
    ): PriceAxisCalibrationResult {
        val errors = mutableListOf<String>()
        if (imageWidthPx <= 0) errors += "Image width must be positive."
        if (imageHeightPx <= 0) errors += "Image height must be positive."
        if (!maxResidualPixels.isFinite() || maxResidualPixels <= 0.0) {
            errors += "A finite, positive residual limit must be supplied explicitly."
        }
        if (anchors.size < 3) errors += "At least three price-axis anchors are required."
        if (anchors.map { it.side }.distinct().size > 1) {
            errors += "Anchors from left and right scales must not be mixed."
        }
        if (anchors.any { !it.value.isFinite() || it.value <= 0.0 }) {
            errors += "Every price-axis value must be finite and positive."
        }
        if (anchors.any { it.xCenterPx !in 0 until imageWidthPx || it.yCenterPx !in 0 until imageHeightPx }) {
            errors += "An anchor lies outside the decoded image bounds."
        }
        if (imageWidthPx > 0 && anchors.isNotEmpty()) {
            val selectedSide = anchors.map { it.side }.distinct().singleOrNull()
            val liesOnSelectedEdge = when (selectedSide) {
                PriceAxisSide.LEFT -> anchors.all { it.xCenterPx <= imageWidthPx * 0.10 }
                PriceAxisSide.RIGHT -> anchors.all { it.xCenterPx >= imageWidthPx * 0.90 }
                null -> false
            }
            if (!liesOnSelectedEdge) {
                errors += "Price-axis anchors are not consistently located on the selected image edge."
            }
        }
        if (anchors.any { it.label.replace(",", "").toDoubleOrNull() != it.value }) {
            errors += "An anchor label does not match its parsed numeric value."
        }
        if (anchors.map { it.yCenterPx }.distinct().size != anchors.size) {
            errors += "Each price-axis anchor must have a unique vertical coordinate."
        }
        if (anchors.map { it.value }.distinct().size != anchors.size) {
            errors += "Each price-axis anchor must have a unique price value."
        }
        if (anchors.any { it.positionMethod != AxisAnchorPositionMethod.OCR_LINE_CENTER }) {
            errors += "Estimated OCR token coordinates are not admissible for price-axis calibration."
        }
        if (errors.isNotEmpty()) return PriceAxisCalibrationResult.Rejected(errors)

        val ordered = anchors.sortedBy { it.yCenterPx }
        val differences = ordered.zipWithNext { a, b -> b.value - a.value }
        val direction = when {
            differences.all { it < 0.0 } -> -1
            differences.all { it > 0.0 } -> 1
            else -> 0
        }
        if (direction == 0) {
            return PriceAxisCalibrationResult.Rejected(
                listOf("Price labels are not strictly monotonic along the selected axis.")
            )
        }

        val meanY = ordered.map { it.yCenterPx.toDouble() }.average()
        val meanPrice = ordered.map { it.value }.average()
        val varianceY = ordered.sumOf { (it.yCenterPx - meanY) * (it.yCenterPx - meanY) }
        if (varianceY <= 0.0 || !varianceY.isFinite()) {
            return PriceAxisCalibrationResult.Rejected(listOf("Axis anchor geometry is degenerate."))
        }
        val covariance = ordered.sumOf { (it.yCenterPx - meanY) * (it.value - meanPrice) }
        val slope = covariance / varianceY
        val intercept = meanPrice - slope * meanY
        if (!slope.isFinite() || abs(slope) < 1e-12 || !intercept.isFinite()) {
            return PriceAxisCalibrationResult.Rejected(listOf("A stable linear price-axis fit could not be calculated."))
        }

        val residuals = ordered.map { anchor ->
            val fittedY = (anchor.value - intercept) / slope
            abs(fittedY - anchor.yCenterPx)
        }
        val maxResidual = residuals.maxOrNull() ?: Double.POSITIVE_INFINITY
        val rmsResidual = sqrt(residuals.sumOf { it * it } / residuals.size)
        if (!maxResidual.isFinite() || !rmsResidual.isFinite()) {
            return PriceAxisCalibrationResult.Rejected(listOf("The fitted axis residual is not finite."))
        }
        if (maxResidual > maxResidualPixels) {
            return PriceAxisCalibrationResult.Rejected(
                listOf("The linear fit exceeds the supplied pixel-residual limit.")
            )
        }

        val prices = ordered.map { it.value }
        val tickSpacings = ordered.zipWithNext { a, b ->
            (b.yCenterPx - a.yCenterPx).toDouble()
        }.sorted()
        val middle = tickSpacings.size / 2
        val medianTickSpacing = if (tickSpacings.size % 2 == 0) {
            (tickSpacings[middle - 1] + tickSpacings[middle]) / 2.0
        } else {
            tickSpacings[middle]
        }
        // Keep this equal to the half-tick vertical margin used by
        // ScreenshotPlotBoundsEstimator. No unrestricted price-axis extrapolation is allowed.
        val maximumExtrapolationPixels = kotlin.math.floor(medianTickSpacing / 2.0)
            .coerceAtLeast(1.0)
        return PriceAxisCalibrationResult.Candidate(
            PriceAxisCalibrationCandidate(
                side = ordered.first().side,
                pricePerPixel = slope,
                priceAtPixelZero = intercept,
                anchorCount = ordered.size,
                minimumPixelY = ordered.first().yCenterPx,
                maximumPixelY = ordered.last().yCenterPx,
                minimumPrice = prices.minOrNull()!!,
                maximumPrice = prices.maxOrNull()!!,
                maximumResidualPixels = maxResidual,
                rootMeanSquareResidualPixels = rmsResidual,
                residualLimitPixels = maxResidualPixels,
                maximumExtrapolationPixels = maximumExtrapolationPixels
            )
        )
    }
}
