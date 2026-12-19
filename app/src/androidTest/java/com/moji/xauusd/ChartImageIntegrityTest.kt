package com.moji.xauusd

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.storage.ChartSessionStore
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.MessageDigest

@RunWith(AndroidJUnit4::class)
class ChartImageIntegrityTest {
    @Test fun acceptsOnlyExpectedPathAndMatchingSha256() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.filesDir, "chart_sessions/current/m5.image")
        file.parentFile?.mkdirs()
        val original = byteArrayOf(1, 2, 3, 4, 5, 6)
        file.writeBytes(original)
        val hash = MessageDigest.getInstance("SHA-256").digest(original)
            .joinToString("") { "%02x".format(it) }
        val record = ChartImageRecord(Timeframe.M5, "chart_sessions/current/m5.image", hash, 1600, 900, 1L, true, true)
        try {
            val store = ChartSessionStore(context)
            assertTrue(store.verifyIntegrity(record))
            file.writeBytes(byteArrayOf(9, 8, 7))
            assertFalse(store.verifyIntegrity(record))
            val outside = record.copy(relativePath = "files/untrusted.image")
            assertFalse(store.verifyIntegrity(outside))
        } finally {
            file.delete()
        }
    }
}
