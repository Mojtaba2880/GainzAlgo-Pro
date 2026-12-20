package com.moji.xauusd

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.BitmapPlotBounds
import com.moji.xauusd.image.ScreenshotExtractionPipeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ScreenshotPlotCropDecoderTest {
    @Test fun decodesOnlySelectedNativeResolutionPlotRectangle() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("plot-crop", ".png", context.cacheDir)
        val source = Bitmap.createBitmap(100, 80, Bitmap.Config.ARGB_8888)
        try {
            source.eraseColor(0xff202830.toInt())
            source.setPixel(23, 17, 0xff20c060.toInt())
            file.outputStream().use { output ->
                assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            val record = ChartImageRecord(
                Timeframe.M5, "unused", "a".repeat(64), 100, 80, 1L, true, true
            )
            val crop = ScreenshotExtractionPipeline.decodePlotCrop(
                file, record, BitmapPlotBounds(20, 10, 79, 59)
            ).getOrThrow()
            try {
                assertEquals(60, crop.width)
                assertEquals(50, crop.height)
                assertEquals(0xff20c060.toInt(), crop.getPixel(3, 7))
            } finally {
                crop.recycle()
            }
        } finally {
            source.recycle()
            file.delete()
        }
    }

    @Test fun rejectsImageDimensionsThatDifferFromIntakeRecord() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("plot-crop-size", ".png", context.cacheDir)
        val source = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { output ->
                assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            val record = ChartImageRecord(
                Timeframe.H1, "unused", "b".repeat(64), 21, 20, 1L, true, true
            )
            val result = ScreenshotExtractionPipeline.decodePlotCrop(
                file, record, BitmapPlotBounds(1, 1, 18, 18)
            )
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("dimensions do not match"))
        } finally {
            source.recycle()
            file.delete()
        }
    }

    @Test fun rejectsOversizedPlotBeforeOpeningRegionDecoder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("plot-crop-limit", ".png", context.cacheDir)
        val source = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { output ->
                assertTrue(source.compress(Bitmap.CompressFormat.PNG, 100, output))
            }
            val record = ChartImageRecord(
                Timeframe.M5, "unused", "c".repeat(64), 2001, 2000, 1L, true, true
            )
            val result = ScreenshotExtractionPipeline.decodePlotCrop(
                file, record, BitmapPlotBounds(0, 0, 2000, 1999)
            )
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("safe pixel-processing limit"))
        } finally {
            source.recycle()
            file.delete()
        }
    }
}
