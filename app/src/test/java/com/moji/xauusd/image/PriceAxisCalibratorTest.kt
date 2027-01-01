package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test

class PriceAxisCalibratorTest {
    private fun anchor(price: String, y: Int, side: PriceAxisSide = PriceAxisSide.RIGHT) =
        PriceAxisAnchor(
            value = price.toDouble(),
            label = price,
            xCenterPx = if (side == PriceAxisSide.RIGHT) 1500 else 20,
            yCenterPx = y,
            side = side,
            sourceText = price,
            positionMethod = AxisAnchorPositionMethod.OCR_LINE_CENTER
        )

    @Test fun fitsLinearPriceAxisAndMapsOnlyInsideObservedRange() {
        val result = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2399.00", 300), anchor("2398.00", 500), anchor("2397.00", 700)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Candidate)
        val model = (result as PriceAxisCalibrationResult.Candidate).calibration
        assertEquals(-0.005, model.pricePerPixel, 1e-10)
        assertEquals(2400.0, model.priceAt(100.0)!!, 1e-8)
        assertEquals(2398.5, model.priceAt(400.0)!!, 1e-8)
        assertEquals(400.0, model.pixelYAt(2398.5)!!, 1e-8)
        assertNull(model.priceAt(99.0))
        assertNull(model.pixelYAt(2401.0))
        assertEquals(4, model.anchorCount)
    }

    @Test fun mapsOnlyHalfTickBeyondAxisAnchorsWhenInsidePlotBounds() {
        val result = PriceAxisCalibrator.fit(
            listOf(
                anchor("2400.00", 100),
                anchor("2399.00", 300),
                anchor("2398.00", 500),
                anchor("2397.00", 700)
            ),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Candidate)
        val model = (result as PriceAxisCalibrationResult.Candidate).calibration

        // The fit remains strict for ordinary callers. Screenshot extraction may map
        // only the half-tick margin represented by the estimated plot rectangle.
        assertNull(model.priceAt(750.0))
        assertNotNull(model.priceAtWithinPlot(50.0, 50, 750))
        assertNotNull(model.priceAtWithinPlot(750.0, 50, 750))
        assertNull(model.priceAtWithinPlot(801.0, 50, 801))
        assertNull(model.priceAtWithinPlot(50.0, 51, 750))
    }

    @Test fun supportsInvertedPriceScaleWithoutAssumingScreenOrientation() {
        val result = PriceAxisCalibrator.fit(
            listOf(anchor("2397.00", 100), anchor("2398.00", 300), anchor("2399.00", 500)),
            imageWidthPx = 1600,
            imageHeightPx = 800,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Candidate)
        val model = (result as PriceAxisCalibrationResult.Candidate).calibration
        assertTrue(model.pricePerPixel > 0.0)
        assertEquals(2398.0, model.priceAt(300.0)!!, 1e-8)
    }

    @Test fun rejectsTooFewAnchors() {
        val result = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2399.00", 300)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsMixedLeftAndRightScales() {
        val result = PriceAxisCalibrator.fit(
            listOf(
                anchor("2400.00", 100),
                anchor("2399.00", 300),
                anchor("2398.00", 500, PriceAxisSide.LEFT)
            ),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsDuplicatePixelCoordinatesAndDuplicatePrices() {
        val duplicateY = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2399.00", 100), anchor("2398.00", 500)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        val duplicatePrice = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2400.00", 300), anchor("2398.00", 500)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(duplicateY is PriceAxisCalibrationResult.Rejected)
        assertTrue(duplicatePrice is PriceAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsNonMonotonicAnchorsAndNonLinearResiduals() {
        val nonMonotonic = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2398.00", 300), anchor("2399.00", 500)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        val nonlinear = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2399.00", 300), anchor("2398.20", 500), anchor("2397.00", 700)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 2.0
        )
        assertTrue(nonMonotonic is PriceAxisCalibrationResult.Rejected)
        assertTrue(nonlinear is PriceAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsEstimatedOcrTokenCoordinates() {
        val estimated = anchor("2399.00", 300).copy(
            sourceText = "BUY 2399.00",
            positionMethod = AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE
        )
        val result = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), estimated, anchor("2398.00", 500)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Rejected)
        assertTrue((result as PriceAxisCalibrationResult.Rejected).reasons.any {
            it.contains("Estimated OCR token coordinates")
        })
    }

    @Test fun rejectsRightAxisAnchorsThatAreNotNearTheRightImageEdge() {
        val misplaced = listOf(
            anchor("2400.00", 100).copy(xCenterPx = 100),
            anchor("2399.00", 300),
            anchor("2398.00", 500)
        )
        val result = PriceAxisCalibrator.fit(
            misplaced,
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        assertTrue(result is PriceAxisCalibrationResult.Rejected)
        assertTrue((result as PriceAxisCalibrationResult.Rejected).reasons.any {
            it.contains("selected image edge")
        })
    }

    @Test fun rejectsOutOfBoundsAnchorsAndUnspecifiedResidualTolerance() {
        val outOfBounds = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2399.00", 300), anchor("2398.00", 900)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 1.0
        )
        val noTolerance = PriceAxisCalibrator.fit(
            listOf(anchor("2400.00", 100), anchor("2399.00", 300), anchor("2398.00", 500)),
            imageWidthPx = 1600,
            imageHeightPx = 900,
            maxResidualPixels = 0.0
        )
        assertTrue(outOfBounds is PriceAxisCalibrationResult.Rejected)
        assertTrue(noTolerance is PriceAxisCalibrationResult.Rejected)
    }
}
