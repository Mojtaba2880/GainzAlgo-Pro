package com.moji.xauusd

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.image.BitmapPlotBounds
import com.moji.xauusd.image.ScreenshotExtractionPipeline
import com.moji.xauusd.image.ChartOcrInspector
import com.moji.xauusd.storage.ChartSessionStore
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MainThreadIoPolicyTest {
    private fun captureMainThreadFailure(action: () -> Unit): Throwable? {
        var failure: Throwable? = null
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            failure = runCatching(action).exceptionOrNull()
        }
        return failure
    }

    @Test fun imagePersistenceRejectsMainThreadInvocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ChartSessionStore(context)
        val failure = captureMainThreadFailure {
            store.saveImage(Uri.parse("content://must-not-be-opened"), Timeframe.M5)
        }

        assertTrue("Expected a main-thread policy failure, got: $failure", failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("Android main thread"))
    }

    @Test fun clearingChartImagesRejectsMainThreadInvocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ChartSessionStore(context)
        val failure = captureMainThreadFailure { store.clearAll() }

        assertTrue("Expected a main-thread policy failure, got: $failure", failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("Android main thread"))
    }

    @Test fun screenshotIntegrityHashingRejectsMainThreadInvocation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = ChartSessionStore(context)
        val record = ChartImageRecord(
            timeframe = Timeframe.M5,
            relativePath = "charts/m5.image",
            sha256 = "a".repeat(64),
            widthPx = 100,
            heightPx = 100,
            savedAtEpochMs = 0L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val failure = captureMainThreadFailure { store.verifyIntegrity(record) }

        assertTrue("Expected a main-thread policy failure, got: $failure", failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("Android main thread"))
    }

    @Test fun screenshotPlotDecodingRejectsMainThreadInvocationBeforeFileAccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val record = ChartImageRecord(
            timeframe = Timeframe.M5,
            relativePath = "charts/m5.image",
            sha256 = "a".repeat(64),
            widthPx = 100,
            heightPx = 100,
            savedAtEpochMs = 0L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val failure = captureMainThreadFailure {
            ScreenshotExtractionPipeline.decodePlotCrop(
                File(context.cacheDir, "must-not-be-read.png"),
                record,
                BitmapPlotBounds(1, 1, 90, 90)
            ).getOrThrow()
        }

        assertTrue("Expected a main-thread policy failure, got: $failure", failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("Android main thread"))
    }

    @Test fun screenshotOcrRejectsMainThreadInvocationBeforeDecoding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val missingFile = File(context.cacheDir, "must-not-be-opened.png")
        val failure = captureMainThreadFailure {
            ChartOcrInspector.inspect(context, missingFile) { }
        }

        assertTrue("Expected a main-thread policy failure, got: $failure", failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("Android main thread"))
    }
}
