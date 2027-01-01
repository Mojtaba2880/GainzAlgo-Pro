package com.moji.xauusd

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.ui.MainActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    @Test fun launchesAndShowsXauUsdIntake() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val root = activity.findViewById<ViewGroup>(android.R.id.content)
                val labels = mutableListOf<String>()
                fun collect(view: View) {
                    if (view is TextView) labels += view.text.toString()
                    if (view is ViewGroup) {
                        for (index in 0 until view.childCount) collect(view.getChildAt(index))
                    }
                }
                collect(root)
                assertTrue(labels.any { it.contains("تحلیل‌گر طلا") })
                assertTrue(labels.any { it.contains("XAUUSD") })
                assertTrue(labels.any { it.contains("M5") })
                assertFalse(labels.any { it.contains("ماشین‌حساب حجم و مدیریت ریسک") })
            }
        }
    }
}
