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

        val expectedKind = if (assessment.detectedTimeframe == Timeframe.D1.name) {
            TimeAxisLabelKind.DATE
        } else {
            TimeAxisLabelKind.DATE_TIME
        }
        val time = assessment.timeAxisAnchors
            .filter { it.kind == expectedKind && hasExactBox(it) }
            .sortedBy { it.xCenterPx }
        require(time.size >= 3) { "At least three exact date/time label boxes are required." }
        require(time.map { it.xCenterPx }.distinct().size == time.size) {
            "Time-axis label positions must be unique."
        }
        require(time.map { it.yCenterPx }.maxOrNull()!! - time.map { it.yCenterPx }.minOrNull()!! <= maxOf(8, height / 100)) {
            "Time-axis labels do not belong to one consistent horizontal row."
        }

        val priceOrdered = price.sortedBy { it.yCenterPx }
        require(priceOrdered.map { it.yCenterPx }.distinct().size == priceOrdered.size) {
            "Price-axis label positions must be unique."
        }
        val priceSpacings = priceOrdered.zipWithNext { a, b -> b.yCenterPx - a.yCenterPx }
        require(priceSpacings.all { it > 0 }) { "Price-axis ticks are not strictly ordered." }
        val medianPriceSpacing = median(priceSpacings.map { it.toDouble() })
        require(medianPriceSpacing >= 4.0) { "Price-axis labels are too close to estimate plot height." }

        val timeSpacings = time.zipWithNext { a, b -> b.xCenterPx - a.xCenterPx }
        require(timeSpacings.all { it > 0 }) { "Time-axis ticks are not strictly ordered." }
        val medianTimeSpacing = median(timeSpacings.map { it.toDouble() })
        require(medianTimeSpacing >= width * 0.025) {
            "Time-axis anchors do not span enough horizontal distance."
        }

        val firstTime = time.first()
        val lastTime = time.last()
        val halfTimeStep = (medianTimeSpacing / 2.0).toInt().coerceAtLeast(1)
        val horizontalPadding = maxOf(2, width / 1000)
        val plotLeft: Int
        val plotRight: Int
        when (side) {
            PriceAxisSide.RIGHT -> {
                plotLeft = (firstTime.labelLeftPx!! - halfTimeStep).coerceAtLeast(0)
                val rightOfTimeTicks = lastTime.labelRightPx!! + halfTimeStep
                val leftOfPriceScale = price.minOf { it.labelLeftPx!! } - horizontalPadding
                plotRight = minOf(rightOfTimeTicks, leftOfPriceScale)
            }
            PriceAxisSide.LEFT -> {
                val rightOfPriceScale = price.maxOf { it.labelRightPx!! } + horizontalPadding
                plotLeft = maxOf(rightOfPriceScale, firstTime.labelLeftPx!! - halfTimeStep)
                plotRight = lastTime.labelRightPx!! + halfTimeStep
            }
        }

        val halfPriceStep = (medianPriceSpacing / 2.0).toInt().coerceAtLeast(1)
        val plotTop = (price.minOf { it.yCenterPx } - halfPriceStep).coerceAtLeast(0)
        val estimatedBottom = price.maxOf { it.yCenterPx } + halfPriceStep
        val timeAxisTop = time.minOf { it.labelTopPx!! }
        val plotBottom = minOf(estimatedBottom, timeAxisTop - horizontalPadding)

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
            timeAnchorCount = time.size,
            priceAxisSide = side,
            explanation = "Estimated from exact OCR label boxes and median tick spacing. Visual confirmation is required."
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

        val expectedKind = if (assessment.detectedTimeframe == Timeframe.D1.name) {
            TimeAxisLabelKind.DATE
        } else {
            TimeAxisLabelKind.DATE_TIME
        }
        val time = assessment.timeAxisAnchors
            .filter { it.kind == expectedKind && hasExactBox(it) }
            .sortedBy { it.xCenterPx }
        require(time.size >= 3) { "At least three exact time-axis boxes are required." }
        require(time.map { it.xCenterPx }.distinct().size == time.size) {
            "Time-axis anchor positions must be unique."
        }
        val timeSpacings = time.zipWithNext { a, b -> (b.xCenterPx - a.xCenterPx).toDouble() }
        require(timeSpacings.all { it.isFinite() && it > 0.0 }) {
            "Time-axis anchors must increase from left to right."
        }
        val timeLabelWidths = time.map {
            (it.labelRightPx!! - it.labelLeftPx!! + 1).toDouble()
        }
        require(timeLabelWidths.all { it.isFinite() && it > 0.0 }) {
            "Time-axis OCR label boxes have invalid widths."
        }

        // Half a label dimension bounds the center-location uncertainty; a tick-spacing
        // fraction keeps a long label from dominating a dense axis.
        val priceLimit = maxOf(
            2.0,
            minOf(median(priceLabelHeights) * 0.5, median(priceSpacings) * 0.05)
        )
        val timeLimit = maxOf(
            2.0,
            minOf(median(timeLabelWidths) * 0.5, median(timeSpacings) * 0.05)
        )
        require(priceLimit.isFinite() && timeLimit.isFinite()) {
            "Image-derived axis residual limits are not finite."
        }
        ScreenshotAxisResidualLimits(priceLimit, timeLimit)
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
