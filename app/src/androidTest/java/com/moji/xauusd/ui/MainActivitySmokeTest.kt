package com.moji.xauusd.ui

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    @Test
    fun launchRendersPersianXauusdWorkflow() {
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            scenario.onActivity { activity ->
                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                val renderedText = buildString {
                    appendVisibleText(content, this)
                }
                assertTrue("The main Persian title must be visible", renderedText.contains("تحلیل‌گر طلا"))
                assertTrue("The XAUUSD-only scope must be visible", renderedText.contains("XAUUSD فقط"))
                assertTrue("The image intake workflow must be visible", renderedText.contains("افزودن تصویر"))
                assertTrue("The analysis gate must be visible", renderedText.contains("وضعیت تحلیل"))
            }
        } finally {
            scenario.close()
        }
    }

    private fun appendVisibleText(view: View, output: StringBuilder) {
        if (view.visibility != View.VISIBLE) return
        if (view is TextView) output.append(view.text).append('\n')
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                appendVisibleText(view.getChildAt(index), output)
            }
        }
    }
}
