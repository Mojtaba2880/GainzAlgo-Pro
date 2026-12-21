package com.moji.xauusd.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BitmapPreviewSamplingTest {
    @Test fun downsamplesWideScreenshotsWhenOnlyWidthExceedsPreviewBound() {
        val sample = BitmapPreviewSampling.calculate(
            width = 8_000,
            height = 1_000,
            requestedWidth = 1_400,
            requestedHeight = 900
        )
        assertEquals(8, sample)
        assertTrue(8_000 / sample <= 1_400)
        assertTrue(1_000 / sample <= 900)
    }

    @Test fun downsamplesTallScreenshotsWhenOnlyHeightExceedsPreviewBound() {
        val sample = BitmapPreviewSampling.calculate(
            width = 1_000,
            height = 8_000,
            requestedWidth = 900,
            requestedHeight = 1_400
        )
        assertEquals(8, sample)
        assertTrue(1_000 / sample <= 900)
        assertTrue(8_000 / sample <= 1_400)
    }

    @Test fun keepsAlreadyBoundedImagesAtFullDecodeResolution() {
        assertEquals(
            1,
            BitmapPreviewSampling.calculate(1_200, 700, 1_400, 900)
        )
    }

    @Test fun usesBothRequestedBoundsForLandscapeChartPreviews() {
        val sample = BitmapPreviewSampling.calculate(
            width = 1_536,
            height = 689,
            requestedWidth = 1_000,
            requestedHeight = 360
        )
        assertEquals(2, sample)
        assertTrue(1_536 / sample <= 1_000)
        assertTrue(689 / sample <= 360)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidSourceDimensions() {
        BitmapPreviewSampling.calculate(0, 100, 100, 100)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidPreviewBounds() {
        BitmapPreviewSampling.calculate(100, 100, 100, 0)
    }
}
