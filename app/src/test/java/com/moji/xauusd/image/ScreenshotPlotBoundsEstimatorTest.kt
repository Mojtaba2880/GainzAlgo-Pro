package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test

class ScreenshotPlotBoundsEstimatorTest {
    private fun assessment(
        priceSide: PriceAxisSide = PriceAxisSide.RIGHT,
        exactBoxes: Boolean = true
    ): ChartTextAssessment {
        val price = listOf(200, 400, 600).mapIndexed { index, y ->
            val left = if (priceSide == PriceAxisSide.RIGHT) 1450 else 20
            val right = if (priceSide == PriceAxisSide.RIGHT) 1510 else 80
            PriceAxisAnchor(
                value = 2400.0 - index,
                label = (2400 - index).toString(),
                xCenterPx = (left + right) / 2,
                yCenterPx = y,
                side = priceSide,
                sourceText = (2400 - index).toString(),
                positionMethod = AxisAnchorPositionMethod.OCR_LINE_CENTER,
                labelLeftPx = if (exactBoxes) left else null,
                labelTopPx = if (exactBoxes) y - 10 else null,
                labelRightPx = if (exactBoxes) right else null,
                labelBottomPx = if (exactBoxes) y + 10 else null
            )
        }
        val time = listOf(300, 600, 900).map { x ->
            TimeAxisAnchor(
                label = "20 Dec 2026 ${10 + (x - 300) / 300}:00",
                xCenterPx = x,
                yCenterPx = 862,
                kind = TimeAxisLabelKind.DATE_TIME,
                sourceText = "date time",
                positionMethod = AxisAnchorPositionMethod.OCR_LINE_CENTER,
                labelLeftPx = if (exactBoxes) x - 35 else null,
                labelTopPx = if (exactBoxes) 850 else null,
                labelRightPx = if (exactBoxes) x + 35 else null,
                labelBottomPx = if (exactBoxes) 875 else null
            )
        }
        return ChartTextAssessment(
            rawText = "XAUUSD M5",
            detectedSymbol = "XAUUSD",
            detectedTimeframe = "M5",
            priceLabels = price.map { it.label },
            timeLabels = time.map { it.label },
            accepted = true,
            rejectionReasons = emptyList(),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            priceAxisAnchors = price,
            timeAxisAnchors = time
        )
    }

    @Test fun proposesPlotFromPriceScaleWithoutTimeAxisBoxes() {
        val result = ScreenshotPlotBoundsEstimator.estimate(assessment())
        assertTrue(result.exceptionOrNull()?.message.orEmpty(), result.isSuccess)
        val proposal = result.getOrThrow()
        assertTrue(proposal.bounds.isInside(1600, 900))
        assertTrue(proposal.bounds.left >= 0)
        assertTrue(proposal.bounds.right < 1450)
        assertTrue(proposal.bounds.top < 200)
        assertTrue(proposal.bounds.bottom < 850)
        assertEquals(3, proposal.priceAnchorCount)
        assertEquals(0, proposal.timeAnchorCount)
    }

    @Test fun proposesPlotForLeftPriceScale() {
        val result = ScreenshotPlotBoundsEstimator.estimate(assessment(priceSide = PriceAxisSide.LEFT))
        assertTrue(result.exceptionOrNull()?.message.orEmpty(), result.isSuccess)
        assertTrue(result.getOrThrow().bounds.left > 80)
    }

    @Test fun rejectsEstimatedOcrBoxesInsteadOfGuessingPlotBounds() {
        val result = ScreenshotPlotBoundsEstimator.estimate(assessment(exactBoxes = false))
        assertTrue(result.isFailure)
    }

    @Test fun derivesStrictResidualLimitsFromExactImageLabelGeometry() {
        val limits = ScreenshotPlotBoundsEstimator
            .calibrationResidualLimits(assessment())
            .getOrThrow()

        assertTrue(limits.priceAxisPixels >= 2.0)
        assertTrue(limits.priceAxisPixels <= 10.01)
        assertTrue(limits.timeAxisPixels >= 2.0)
        assertTrue(limits.timeAxisPixels <= 15.01)
        assertTrue(limits.priceAxisPixels < kotlin.math.hypot(1600.0, 900.0))
        assertTrue(limits.timeAxisPixels < kotlin.math.hypot(1600.0, 900.0))
    }

    @Test fun rejectsResidualCalibrationWhenExactAxisBoxesAreUnavailable() {
        val result = ScreenshotPlotBoundsEstimator.calibrationResidualLimits(
            assessment(exactBoxes = false)
        )
        assertTrue(result.isFailure)
    }

    @Test fun estimatesPlotWhenTimeAxisLabelsAreAbsent() {
        val withoutTime = assessment().copy(timeAxisAnchors = emptyList())
        val result = ScreenshotPlotBoundsEstimator.estimate(withoutTime)
        assertTrue(result.exceptionOrNull()?.message.orEmpty(), result.isSuccess)
    }
}
