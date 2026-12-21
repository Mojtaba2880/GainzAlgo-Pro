package com.moji.xauusd

import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.CandlePixelColorProfile
import com.moji.xauusd.image.CandlePixelDirection
import com.moji.xauusd.image.ScreenshotGeometryDiagnostic
import com.moji.xauusd.image.BitmapPlotBounds
import com.moji.xauusd.storage.ChartSessionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ScreenshotGeometryDiagnosticTest {
    @Test fun inspectsOnlySavedPlotUsingExactSavedColorProfileAndRestoresSourceCoordinates() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val sourceFile = File.createTempFile("geometry-diagnostic", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888)
        val bullish = 0xff20c060.toInt()
        val bearish = 0xffe04444.toInt()
        try {
            bitmap.eraseColor(0xff202830.toInt())
            fun candle(centerX: Int, top: Int, bottom: Int, color: Int) {
                for (y in top - 8..bottom + 8) bitmap.setPixel(centerX, y, color)
                for (y in top..bottom) for (x in centerX - 2..centerX + 2) {
                    bitmap.setPixel(x, y, color)
                }
            }
            candle(30, 30, 40, bullish)
            candle(70, 42, 52, bearish)
            sourceFile.outputStream().use { output ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            }

            val record = store.saveImage(Uri.fromFile(sourceFile), Timeframe.M5)
            val plot = BitmapPlotBounds(10, 10, 120, 80)
            store.savePlotBounds(record, plot)
            store.saveColorProfile(
                record,
                CandlePixelColorProfile(
                    mapOf(
                        bullish and 0x00ffffff to CandlePixelDirection.BULLISH,
                        bearish and 0x00ffffff to CandlePixelDirection.BEARISH
                    )
                )
            )

            val result = ScreenshotGeometryDiagnostic(store).inspect(record).getOrThrow()
            assertEquals(160, result.imageWidthPx)
            assertEquals(100, result.imageHeightPx)
            assertEquals(plot, result.plotBounds)
            assertEquals(2, result.detection.candidates.size)
            assertEquals(30, result.detection.candidates.first().left + 2)
            assertEquals(70, result.detection.candidates.last().left + 2)
            assertNotNull(result.detection.candidates.first())
        } finally {
            bitmap.recycle()
            sourceFile.delete()
            store.clearAll()
        }
    }

    @Test fun infersConventionalGreenRedPaletteWhenNoManualProfileExists() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val sourceFile = File.createTempFile("geometry-auto-palette", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(160, 100, Bitmap.Config.ARGB_8888)
        val bullish = 0xff20c060.toInt()
        val bearish = 0xffe04444.toInt()
        try {
            bitmap.eraseColor(0xff202830.toInt())
            fun candle(centerX: Int, top: Int, bottom: Int, color: Int) {
                for (y in top - 8..bottom + 8) bitmap.setPixel(centerX, y, color)
                for (y in top..bottom) for (x in centerX - 2..centerX + 2) {
                    bitmap.setPixel(x, y, color)
                }
            }
            candle(30, 30, 40, bullish)
            candle(70, 42, 52, bearish)
            sourceFile.outputStream().use { output ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
            }

            val record = store.saveImage(Uri.fromFile(sourceFile), Timeframe.M5)
            val plot = BitmapPlotBounds(10, 10, 120, 80)
            store.savePlotBounds(record, plot)
            assertEquals(null, store.colorProfile(record))

            val result = ScreenshotGeometryDiagnostic(store).inspect(record).getOrThrow()
            assertEquals(plot, result.plotBounds)
            assertEquals(2, result.detection.candidates.size)
        } finally {
            bitmap.recycle()
            sourceFile.delete()
            store.clearAll()
        }
    }

    @Test fun rejectsAStaleScreenshotRecordAfterReplacement() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val first = File.createTempFile("geometry-old", ".png", context.cacheDir)
        val second = File.createTempFile("geometry-new", ".png", context.cacheDir)
        val a = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        val b = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888)
        try {
            a.eraseColor(0xff202830.toInt())
            b.eraseColor(0xff303030.toInt())
            first.outputStream().use { a.compress(Bitmap.CompressFormat.PNG, 100, it) }
            second.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val oldRecord = store.saveImage(Uri.fromFile(first), Timeframe.M5)
            store.saveImage(Uri.fromFile(second), Timeframe.M5)
            val result = ScreenshotGeometryDiagnostic(store).inspect(oldRecord)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("replaced"))
        } finally {
            a.recycle()
            b.recycle()
            first.delete()
            second.delete()
            store.clearAll()
        }
    }
}
