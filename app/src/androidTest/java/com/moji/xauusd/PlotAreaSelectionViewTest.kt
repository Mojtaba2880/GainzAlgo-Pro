package com.moji.xauusd

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.ui.PlotAreaSelectionView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlotAreaSelectionViewTest {
    @Test fun mapsReverseDragFromPreviewToOriginalScreenshotCoordinates() {
        val preview = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        try {
            val view = PlotAreaSelectionView(
                ApplicationProvider.getApplicationContext(), preview, 400, 200
            )
            view.layout(0, 0, 400, 300)
            view.draw(Canvas(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)))

            val downTime = android.os.SystemClock.uptimeMillis()
            view.dispatchTouchEvent(MotionEvent.obtain(
                downTime, downTime, MotionEvent.ACTION_DOWN, 300f, 200f, 0
            ))
            view.dispatchTouchEvent(MotionEvent.obtain(
                downTime, downTime + 20, MotionEvent.ACTION_UP, 100f, 100f, 0
            ))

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
