package com.moji.xauusd

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.image.BitmapCandleGeometryAdapter
import com.moji.xauusd.image.BitmapPlotBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BitmapCandleGeometryAdapterTest {
    @Test fun cropsExplicitPlotAndRestoresScreenshotRelativeCoordinates() {
        val bitmap = Bitmap.createBitmap(48, 44, Bitmap.Config.ARGB_8888)
        try {
            val pixels = IntArray(48 * 44) { 0xff202830.toInt() }
            fun paint(left: Int, right: Int, top: Int, bottom: Int, color: Int) {
                for (y in top..bottom) for (x in left..right) {
                    pixels[y * 48 + x] = color
                }
            }
            paint(10, 14, 20, 29, 0xff20c060.toInt())
            paint(12, 12, 15, 34, 0xff20c060.toInt())
            bitmap.setPixels(pixels, 0, 48, 0, 0, 48, 44)

            val result = BitmapCandleGeometryAdapter.detect(
                bitmap, BitmapPlotBounds(left = 5, top = 5, right = 40, bottom = 40)
            ).getOrThrow()

            assertEquals(48, result.imageWidthPx)
            assertEquals(44, result.imageHeightPx)
            assertEquals(1, result.detection.candidates.size)
            val candle = result.detection.candidates.single()
            assertEquals(10, candle.left)
            assertEquals(14, candle.right)
            assertEquals(15, candle.highY)
            assertEquals(34, candle.lowY)
            assertEquals(20, candle.bodyTopY)
            assertEquals(29, candle.bodyBottomY)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun explicitColorProfileExcludesUnselectedChromaticAnnotations() {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        try {
            val pixels = IntArray(64 * 48) { 0xff202830.toInt() }
            fun paint(left: Int, right: Int, top: Int, bottom: Int, color: Int) {
                for (y in top..bottom) for (x in left..right) {
                    pixels[y * 64 + x] = color
                }
            }
            val green = 0xff20c060.toInt()
            val blue = 0xff2080e0.toInt()
            paint(10, 14, 20, 29, green)
            paint(12, 12, 15, 34, green)
            paint(30, 34, 18, 27, blue)
            paint(32, 32, 13, 32, blue)
            bitmap.setPixels(pixels, 0, 64, 0, 0, 64, 48)

            val result = BitmapCandleGeometryAdapter.detect(
                bitmap,
                BitmapPlotBounds(2, 2, 60, 44),
                allowedRgbColors = setOf(0x20c060, 0xe04444)
            ).getOrThrow()

            assertEquals(1, result.detection.candidates.size)
            assertEquals(10, result.detection.candidates.single().left)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun rejectsInvalidPlotBoundsAndRecycledBitmap() {
        val bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        val invalid = BitmapCandleGeometryAdapter.detect(
            bitmap, BitmapPlotBounds(0, 0, 20, 19)
        )
        assertTrue(invalid.isFailure)
        bitmap.recycle()
        assertTrue(
            BitmapCandleGeometryAdapter.detect(
                bitmap, BitmapPlotBounds(1, 1, 18, 18)
            ).isFailure
        )
    }

    @Test fun rejectsPlotLargerThanPixelBudgetBeforeAllocatingCropBuffer() {
        val bitmap = Bitmap.createBitmap(2001, 2000, Bitmap.Config.ARGB_8888)
        try {
            val result = BitmapCandleGeometryAdapter.detect(
                bitmap, BitmapPlotBounds(0, 0, 2000, 1999)
            )
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("safe pixel-processing limit"))
        } finally {
            bitmap.recycle()
        }
    }
}
