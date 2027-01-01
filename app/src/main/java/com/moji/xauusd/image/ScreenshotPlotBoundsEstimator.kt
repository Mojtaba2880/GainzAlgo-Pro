package com.moji.xauusd.image

import com.moji.xauusd.domain.Timeframe

/**
 * Conservative geometric proposal for the main price-plot rectangle.
 *
 * The proposal uses only exact OCR token boxes and repeated price/time tick spacing.
 * It is never accepted as verified evidence: a person must visually confirm or adjust it.
 */
data class ScreenshotPlotBoundsProposal(
    val bounds: BitmapPlotBounds,
    val priceAnchorCount: Int,
    val timeAnchorCount: Int,
    val priceAxisSide: PriceAxisSide,
    val explanation: String
)

data class ScreenshotAxisResidualLimits(
    val priceAxisPixels: Double,
    val timeAxisPixels: Double
)

object ScreenshotPlotBoundsEstimator {
    fun estimate(assessment: ChartTextAssessment): Result<ScreenshotPlotBoundsProposal> = runCatching {
        require(assessment.accepted && assessment.detectedSymbol == "XAUUSD") {
            "OCR metadata must first identify an accepted XAUUSD chart."
        }
        val width = assessment.imageWidthPx
        val height = assessment.imageHeightPx
        require(width >= 400 && height >= 250) { "Screenshot dimensions are too small for a plot proposal." }

        val price = assessment.priceAxisAnchors.filter(::hasExactBox)
        require(price.size >= 3) { "At least three exact price-label boxes are required." }
        val sides = price.map { it.side }.distinct()
        require(sides.size == 1) { "Left and right price scales cannot be mixed." }
        val side = sides.single()

        val priceOrdered = price.sortedBy { it.yCenterPx }
        require(priceOrdered.map { it.yCenterPx }.distinct().size == priceOrdered.size) {
            "Price-axis label positions must be unique."
        }
        val priceSpacings = priceOrdered.zipWithNext { a, b -> b.yCenterPx - a.yCenterPx }
        require(priceSpacings.all { it > 0 }) { "Price-axis ticks are not strictly ordered." }
        val medianPriceSpacing = median(priceSpacings.map { it.toDouble() })
        require(medianPriceSpacing >= 4.0) { "Price-axis labels are too close to estimate plot height." }

        val horizontalPadding = maxOf(2, width / 1000)
        val plotLeft: Int
        val plotRight: Int
        when (side) {
            PriceAxisSide.RIGHT -> {
                plotLeft = (width * 0.02).toInt()
                plotRight = price.minOf { it.labelLeftPx!! } - horizontalPadding
            }
            PriceAxisSide.LEFT -> {
                plotLeft = price.maxOf { it.labelRightPx!! } + horizontalPadding
                plotRight = (width * 0.98).toInt()
            }
        }

        val halfPriceStep = (medianPriceSpacing / 2.0).toInt().coerceAtLeast(1)
        val plotTop = (price.minOf { it.yCenterPx } - halfPriceStep).coerceAtLeast(0)
        val estimatedBottom = price.maxOf { it.yCenterPx } + halfPriceStep
        val plotBottom = minOf(estimatedBottom, (height * 0.88).toInt())

        val bounds = BitmapPlotBounds(plotLeft, plotTop, plotRight, plotBottom)
        require(bounds.isInside(width, height)) { "Proposed plot rectangle is outside the screenshot." }
        require(bounds.right - bounds.left + 1 >= (width * 0.45).toInt()) {
            "Proposed plot width is too small relative to the screenshot."
        }
        require(bounds.bottom - bounds.top + 1 >= (height * 0.30).toInt()) {
            "Proposed plot height is too small relative to the screenshot."
        }
        require(bounds.bottom < timeAxisTop) { "Proposed plot overlaps the time-axis labels." }

        ScreenshotPlotBoundsProposal(
            bounds = bounds,
            priceAnchorCount = price.size,
            timeAnchorCount = 0,
            priceAxisSide = side,
            explanation = "Estimated from exact price-axis OCR boxes and screenshot edges; time-axis labels are not required. Visual confirmation is required."
        )
    }

    /**
     * Image-local consistency limits derived from exact OCR label boxes and tick spacing.
     * These are conservative fit guards, not independent measurements of extraction accuracy.
     */
    fun calibrationResidualLimits(
        assessment: ChartTextAssessment
    ): Result<ScreenshotAxisResidualLimits> = runCatching {
        require(assessment.accepted && assessment.detectedSymbol == "XAUUSD") {
            "Accepted XAUUSD OCR metadata is required for axis residual calibration."
        }
        val price = assessment.priceAxisAnchors.filter(::hasExactBox).sortedBy { it.yCenterPx }
        require(price.size >= 3) { "At least three exact price-axis boxes are required." }
        require(price.map { it.side }.distinct().size == 1) {
            "Price-axis boxes from different sides cannot be combined."
        }
        require(price.map { it.yCenterPx }.distinct().size == price.size) {
            "Price-axis anchor positions must be unique."
        }
        val priceSpacings = price.zipWithNext { a, b -> (b.yCenterPx - a.yCenterPx).toDouble() }
        require(priceSpacings.all { it.isFinite() && it > 0.0 }) {
            "Price-axis anchors must increase vertically."
        }
        val priceLabelHeights = price.map {
            (it.labelBottomPx!! - it.labelTopPx!! + 1).toDouble()
        }
        require(priceLabelHeights.all { it.isFinite() && it > 0.0 }) {
            "Price-axis OCR label boxes have invalid heights."
        }

        // Half a label dimension bounds the center-location uncertainty; a tick-spacing
        // fraction keeps a long label from dominating a dense axis.
        val priceLimit = maxOf(
            2.0,
            minOf(median(priceLabelHeights) * 0.5, median(priceSpacings) * 0.05)
        )
        require(priceLimit.isFinite()) {
            "Image-derived price-axis residual limit is not finite."
        }
        // Time is assigned only a neutral relative ordering below; no time-axis fit is performed.
        ScreenshotAxisResidualLimits(priceLimit, 2.0)
    }

    private fun hasExactBox(anchor: PriceAxisAnchor): Boolean =
        anchor.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER &&
            anchor.labelLeftPx != null && anchor.labelTopPx != null &&
            anchor.labelRightPx != null && anchor.labelBottomPx != null &&
            anchor.labelLeftPx <= anchor.labelRightPx &&
            anchor.labelTopPx <= anchor.labelBottomPx

    private fun hasExactBox(anchor: TimeAxisAnchor): Boolean =
        anchor.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER &&
            anchor.labelLeftPx != null && anchor.labelTopPx != null &&
            anchor.labelRightPx != null && anchor.labelBottomPx != null &&
            anchor.labelLeftPx <= anchor.labelRightPx &&
            anchor.labelTopPx <= anchor.labelBottomPx

    private fun median(values: List<Double>): Double {
        require(values.isNotEmpty())
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else sorted[middle]
    }
}
