package com.moji.xauusd

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScreenshotOnlyManifestTest {
    @Suppress("DEPRECATION")
    @Test
    fun installedScreenshotOnlyAppDoesNotRequestInternetPermission() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        val requestedPermissions = packageInfo.requestedPermissions.orEmpty()

        assertFalse(
            "The screenshot-only app must not request INTERNET permission.",
            requestedPermissions.contains(Manifest.permission.INTERNET)
        )
    }
}
