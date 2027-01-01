package com.moji.xauusd

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.ui.PlotAreaSelectionView
import com.moji.xauusd.ui.CandleColorSampleView
import com.moji.xauusd.storage.ChartSessionStore
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.BitmapPlotBounds
import com.moji.xauusd.image.CandlePixelColorProfile
import com.moji.xauusd.image.CandlePixelDirection
import com.moji.xauusd.image.ScreenshotTimeAxisSettings
import com.moji.xauusd.image.ScreenshotTimestampConvention
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlotAreaSelectionViewTest {
    @Test fun persistedPlotBoundsAreBoundToTimeframeAndExactImageHash() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val record = ChartImageRecord(
            timeframe = Timeframe.H1,
            relativePath = "unused-for-bounds-test",
            sha256 = "a".repeat(64),
            widthPx = 1600,
            heightPx = 900,
            savedAtEpochMs = 1L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val bounds = BitmapPlotBounds(120, 80, 1480, 820)
        try {
            store.savePlotBounds(record, bounds)
            assertEquals(bounds, store.plotBounds(record))
            val replacement = record.copy(sha256 = "b".repeat(64))
            assertEquals(null, store.plotBounds(replacement))
        } finally {
            store.clearAll()
        }
    }

    @Test fun colorProfileIsBoundToTimeframeAndExactImageHash() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val record = ChartImageRecord(
            timeframe = Timeframe.H1,
            relativePath = "unused-for-color-profile-test",
            sha256 = "c".repeat(64),
            widthPx = 1600,
            heightPx = 900,
            savedAtEpochMs = 1L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val profile = CandlePixelColorProfile(
            mapOf(
                0x20C060 to CandlePixelDirection.BULLISH,
                0xE04444 to CandlePixelDirection.BEARISH
            )
        )
        try {
            store.saveColorProfile(record, profile)
            assertEquals(profile, store.colorProfile(record))
            assertEquals(null, store.colorProfile(record.copy(sha256 = "d".repeat(64))))
        } finally {
            store.clearAll()
        }
    }

    @Test fun multiShadeColorProfilesRoundTripWithoutDroppingJpegColors() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val record = ChartImageRecord(
            timeframe = Timeframe.H1,
            relativePath = "unused-for-multi-shade-color-profile-test",
            sha256 = "9".repeat(64),
            widthPx = 1600,
            heightPx = 900,
            savedAtEpochMs = 1L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val profile = CandlePixelColorProfile(
            mapOf(
                0x20C060 to CandlePixelDirection.BULLISH,
                0x24C365 to CandlePixelDirection.BULLISH,
                0xE04444 to CandlePixelDirection.BEARISH,
                0xE64A49 to CandlePixelDirection.BEARISH
            )
        )
        try {
            store.saveColorProfile(record, profile)
            assertEquals(profile, store.colorProfile(record))
            assertEquals(null, store.colorProfile(record.copy(sha256 = "8".repeat(64))))
        } finally {
            store.clearAll()
        }
    }

    @Test fun legacySingleShadeColorProfilePreferencesRemainReadable() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val hash = "7".repeat(64)
        val record = ChartImageRecord(
            timeframe = Timeframe.H1,
            relativePath = "unused-for-legacy-color-profile-test",
            sha256 = hash,
            widthPx = 1600,
            heightPx = 900,
            savedAtEpochMs = 1L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val legacyJson = org.json.JSONObject().put(
            "H1",
            org.json.JSONObject()
                .put("sha256", hash)
                .put("bullishRgb", 0x20C060)
                .put("bearishRgb", 0xE04444)
        )
        try {
            check(context.getSharedPreferences("chart_session_v1", android.content.Context.MODE_PRIVATE)
                .edit().putString("color_profiles_json", legacyJson.toString()).commit())
            assertEquals(
                CandlePixelColorProfile(
                    mapOf(
                        0x20C060 to CandlePixelDirection.BULLISH,
                        0xE04444 to CandlePixelDirection.BEARISH
                    )
                ),
                store.colorProfile(record)
            )
        } finally {
            store.clearAll()
        }
    }

    @Test fun timeAxisSettingsAreBoundToTimeframeAndExactImageHash() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val store = ChartSessionStore(context)
        store.clearAll()
        val record = ChartImageRecord(
            timeframe = Timeframe.M15,
            relativePath = "unused-for-time-settings-test",
            sha256 = "e".repeat(64),
            widthPx = 1600,
            heightPx = 900,
            savedAtEpochMs = 1L,
            horizontalLayout = true,
            resolutionAdequate = true
        )
        val settings = ScreenshotTimeAxisSettings("Europe/Dublin", ScreenshotTimestampConvention.BAR_CLOSE)
        try {
            store.saveTimeAxisSettings(record, settings)
            assertEquals(settings, store.timeAxisSettings(record))
            assertEquals(null, store.timeAxisSettings(record.copy(sha256 = "f".repeat(64))))
        } finally {
            store.clearAll()
        }
    }

    @Test fun colorSampleTapMapsToOriginalScreenshotPixelCoordinates() {
        val preview = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        try {
            val view = CandleColorSampleView(
                ApplicationProvider.getApplicationContext(), preview, 400, 200
            )
            view.layout(0, 0, 400, 300)
            val surface = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(surface))
            surface.recycle()
            val now = android.os.SystemClock.uptimeMillis()
            MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, 200f, 150f, 0)
                .also { view.dispatchTouchEvent(it); it.recycle() }
            MotionEvent.obtain(now, now + 10, MotionEvent.ACTION_UP, 200f, 150f, 0)
                .also { view.dispatchTouchEvent(it); it.recycle() }
            val point = view.selectedSourcePoint()
            assertNotNull(point)
            assertEquals(200, point!!.x)
            assertEquals(100, point.y)
        } finally {
            preview.recycle()
        }
    }

    @Test fun mapsReverseDragFromPreviewToOriginalScreenshotCoordinates() {
        val preview = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        try {
            val view = PlotAreaSelectionView(
                ApplicationProvider.getApplicationContext(), preview, 400, 200
            )
            view.layout(0, 0, 400, 300)
            val surface = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(surface))
            surface.recycle()

            val downTime = android.os.SystemClock.uptimeMillis()
            MotionEvent.obtain(
                downTime, downTime, MotionEvent.ACTION_DOWN, 300f, 200f, 0
            ).also { view.dispatchTouchEvent(it); it.recycle() }
            MotionEvent.obtain(
                downTime, downTime + 20, MotionEvent.ACTION_UP, 100f, 100f, 0
            ).also { view.dispatchTouchEvent(it); it.recycle() }

            val bounds = view.selectedBounds()
            assertNotNull(bounds)
            assertEquals(100, bounds!!.left)
            assertEquals(50, bounds.top)
            assertEquals(300, bounds.right)
            assertEquals(150, bounds.bottom)
        } finally {
            preview.recycle()
        }
    }
}
