package com.moji.xauusd.storage

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Looper
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.IntakePolicy
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.CandlePixelColorProfile
import com.moji.xauusd.image.CandlePixelDirection
import com.moji.xauusd.image.ScreenshotTimeAxisSettings
import com.moji.xauusd.image.ScreenshotTimestampConvention
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.io.FileInputStream

class ChartSessionStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("chart_session_v1", Context.MODE_PRIVATE)
    private val root = File(appContext.filesDir, "chart_sessions/current")

    @Synchronized
    fun records(): Map<Timeframe, ChartImageRecord> {
        val json = runCatching { JSONObject(prefs.getString(KEY_RECORDS, "{}") ?: "{}") }.getOrNull()
            ?: JSONObject()
        return Timeframe.entries.mapNotNull { timeframe ->
            val item = json.optJSONObject(timeframe.name) ?: return@mapNotNull null
            runCatching {
                timeframe to ChartImageRecord(
                    timeframe = timeframe,
                    relativePath = item.getString("relativePath"),
                    sha256 = item.getString("sha256"),
                    widthPx = item.getInt("widthPx"),
                    heightPx = item.getInt("heightPx"),
                    savedAtEpochMs = item.getLong("savedAtEpochMs"),
                    horizontalLayout = item.getBoolean("horizontalLayout"),
                    resolutionAdequate = item.getBoolean("resolutionAdequate"),
                    declaredSymbol = item.optString("declaredSymbol", "UNVERIFIED")
                )
            }.getOrNull()
        }.toMap()
    }

    @Synchronized
    @Throws(IOException::class)
    fun saveImage(uri: Uri, timeframe: Timeframe): ChartImageRecord {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Image persistence must run off the Android main thread."
        }
        if (!root.exists() && !root.mkdirs()) throw IOException("ذخیره‌سازی داخلی در دسترس نیست.")
        val destination = File(root, "${timeframe.name.lowercase()}.image")
        val temp = File(root, "${timeframe.name.lowercase()}.tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var totalBytes = 0L

        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IOException("خواندن تصویر انتخاب‌شده ممکن نیست.")
            input.use { stream ->
                FileOutputStream(temp).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        totalBytes += count
                        if (totalBytes > MAX_IMAGE_BYTES) throw IOException("حجم تصویر بیشتر از ۲۰ مگابایت است.")
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            if (totalBytes == 0L) throw IOException("فایل تصویر خالی است.")

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(temp.absolutePath, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) throw IOException("فایل انتخاب‌شده تصویر قابل‌خواندن نیست.")
            val backup = File(root, "${timeframe.name.lowercase()}.backup")
            backup.delete()
            val hadOriginal = destination.exists()
            if (hadOriginal && !destination.renameTo(backup)) {
                throw IOException("آماده‌سازی جایگزینی تصویر قبلی ناموفق بود.")
            }
            if (!temp.renameTo(destination)) {
                if (hadOriginal) backup.renameTo(destination)
                throw IOException("ثبت فایل تصویر ناموفق بود.")
            }

            val existing = records()
            val retainedTimeframes = IntakePolicy.retainedTimeframesAfterSave(timeframe, existing.keys)
            val laterTimeframes = existing.keys.filterNot { it in retainedTimeframes }
            val updated = existing.filterKeys { it in retainedTimeframes }.toMutableMap()

            val record = ChartImageRecord(
                timeframe = timeframe,
                relativePath = destination.relativeTo(appContext.filesDir).path,
                sha256 = digest.digest().joinToString("") { "%02x".format(it) },
                widthPx = width,
                heightPx = height,
                savedAtEpochMs = System.currentTimeMillis(),
                horizontalLayout = width >= (height * 1.25f),
                resolutionAdequate = width >= 1200 && height >= 500
            )
            updated[timeframe] = record
            try {
                writeRecords(updated)
            } catch (error: Exception) {
                destination.delete()
                if (hadOriginal) backup.renameTo(destination)
                throw error
            }
            laterTimeframes.forEach { later -> File(root, "${later.name.lowercase()}.image").delete() }
            backup.delete()
            return record
        } catch (error: Exception) {
            temp.delete()
            if (error is IOException) throw error
            throw IOException("ذخیره تصویر انجام نشد: ${error.message ?: "خطای ناشناخته"}", error)
        } finally {
            temp.delete()
        }
    }

    /** Verify both the expected private path and the content hash before OCR/analysis. */
    fun verifyIntegrity(record: ChartImageRecord): Boolean {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Screenshot integrity hashing must run off the Android main thread."
        }
        return runCatching {
        val expected = File(root, "${record.timeframe.name.lowercase()}.image").canonicalFile
        val actual = File(appContext.filesDir, record.relativePath).canonicalFile
        if (actual != expected || !actual.isFile || actual.length() <= 0L) return@runCatching false
        if (!record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) return@runCatching false
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(actual).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }.equals(record.sha256, ignoreCase = true)
        }.getOrDefault(false)
    }

    fun imageFile(record: ChartImageRecord): File = File(appContext.filesDir, record.relativePath)

    /** Persist plot bounds against both timeframe and the exact source image hash. */
    @Synchronized
    fun savePlotBounds(record: ChartImageRecord, bounds: com.moji.xauusd.image.BitmapPlotBounds) {
        require(record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Source image SHA-256 is invalid." }
        require(bounds.isInside(record.widthPx, record.heightPx)) { "Plot bounds are outside the source image." }
        val rootJson = runCatching {
            JSONObject(prefs.getString(KEY_PLOT_BOUNDS, "{}") ?: "{}")
        }.getOrElse { JSONObject() }
        rootJson.put(record.timeframe.name, JSONObject().apply {
            put("sha256", record.sha256)
            put("left", bounds.left)
            put("top", bounds.top)
            put("right", bounds.right)
            put("bottom", bounds.bottom)
        })
        if (!prefs.edit().putString(KEY_PLOT_BOUNDS, rootJson.toString()).commit()) {
            throw IOException("ثبت محدودهٔ نمودار ناموفق بود.")
        }
    }

    /** Persist exact user-sampled candle colors against the screenshot hash. */
    @Synchronized
    fun saveColorProfile(record: ChartImageRecord, profile: CandlePixelColorProfile) {
        require(record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Source image SHA-256 is invalid." }
        require(profile.validate() == null) { profile.validate() ?: "Chart color profile is invalid." }
        val rootJson = runCatching {
            JSONObject(prefs.getString(KEY_COLOR_PROFILES, "{}") ?: "{}")
        }.getOrElse { JSONObject() }
        val bullish = profile.directionByRgb
            .filterValues { it == CandlePixelDirection.BULLISH }.keys.sorted()
        val bearish = profile.directionByRgb
            .filterValues { it == CandlePixelDirection.BEARISH }.keys.sorted()
        rootJson.put(record.timeframe.name, JSONObject().apply {
            put("sha256", record.sha256)
            // Keep the original scalar keys for backward compatibility with older readers.
            put("bullishRgb", bullish.first())
            put("bearishRgb", bearish.first())
            put("bullishRgbs", JSONArray().apply { bullish.forEach { put(it) } })
            put("bearishRgbs", JSONArray().apply { bearish.forEach { put(it) } })
        })
        if (!prefs.edit().putString(KEY_COLOR_PROFILES, rootJson.toString()).commit()) {
            throw IOException("ثبت پروفایل رنگ کندل‌ها ناموفق بود.")
        }
    }

    /** Persist the chart's explicitly selected timezone and bar timestamp convention. */
    @Synchronized
    fun saveTimeAxisSettings(record: ChartImageRecord, settings: ScreenshotTimeAxisSettings) {
        require(record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) { "Source image SHA-256 is invalid." }
        require(settings.validate() == null) { settings.validate() ?: "Time-axis settings are invalid." }
        val rootJson = runCatching {
            JSONObject(prefs.getString(KEY_TIME_SETTINGS, "{}") ?: "{}")
        }.getOrElse { JSONObject() }
        rootJson.put(record.timeframe.name, JSONObject().apply {
            put("sha256", record.sha256)
            put("zoneId", settings.zoneId)
            put("timestampConvention", settings.timestampConvention.name)
        })
        if (!prefs.edit().putString(KEY_TIME_SETTINGS, rootJson.toString()).commit()) {
            throw IOException("ثبت تنظیمات محور زمان ناموفق بود.")
        }
    }

    /** Return settings only for the exact screenshot version they were selected for. */
    @Synchronized
    fun timeAxisSettings(record: ChartImageRecord): ScreenshotTimeAxisSettings? {
        val item = runCatching {
            JSONObject(prefs.getString(KEY_TIME_SETTINGS, "{}") ?: "{}")
                .optJSONObject(record.timeframe.name)
        }.getOrNull() ?: return null
        if (!item.optString("sha256").equals(record.sha256, ignoreCase = true)) return null
        val settings = runCatching {
            ScreenshotTimeAxisSettings(
                zoneId = item.getString("zoneId"),
                timestampConvention = ScreenshotTimestampConvention.valueOf(item.getString("timestampConvention"))
            )
        }.getOrNull() ?: return null
        return settings.takeIf { it.validate() == null }
    }

    /**
     * Reuse a consistent timezone and timestamp convention from another currently stored
     * timeframe screenshot. Settings are inherited only when all available current-image
     * settings agree; stale hashes and conflicting chart settings are ignored.
     */
    @Synchronized
    fun inheritedTimeAxisSettings(record: ChartImageRecord): ScreenshotTimeAxisSettings? {
        val settingsJson = runCatching {
            JSONObject(prefs.getString(KEY_TIME_SETTINGS, "{}") ?: "{}")
        }.getOrNull() ?: return null
        val currentImages = records()
        val candidates = Timeframe.entries.mapNotNull { timeframe ->
            if (timeframe == record.timeframe) return@mapNotNull null
            val currentImage = currentImages[timeframe] ?: return@mapNotNull null
            val item = settingsJson.optJSONObject(timeframe.name) ?: return@mapNotNull null
            if (!item.optString("sha256").equals(currentImage.sha256, ignoreCase = true)) {
                return@mapNotNull null
            }
            val settings = runCatching {
                ScreenshotTimeAxisSettings(
                    zoneId = item.getString("zoneId"),
                    timestampConvention = ScreenshotTimestampConvention.valueOf(item.getString("timestampConvention"))
                )
            }.getOrNull() ?: return@mapNotNull null
            settings.takeIf { it.validate() == null }
        }.distinct()
        return candidates.singleOrNull()
    }

    /** Return a color profile only for the exact screenshot version it was sampled from. */
    @Synchronized
    fun colorProfile(record: ChartImageRecord): CandlePixelColorProfile? {
        val item = runCatching {
            JSONObject(prefs.getString(KEY_COLOR_PROFILES, "{}") ?: "{}")
                .optJSONObject(record.timeframe.name)
        }.getOrNull() ?: return null
        if (!item.optString("sha256").equals(record.sha256, ignoreCase = true)) return null
        val profile = runCatching {
            fun readColors(arrayKey: String, legacyKey: String): List<Int> {
                if (!item.has(arrayKey)) return listOf(item.getInt(legacyKey))
                val array = item.getJSONArray(arrayKey)
                require(array.length() > 0) { "A stored candle color family cannot be empty." }
                return (0 until array.length()).map { array.getInt(it) }
            }
            val bullish = readColors("bullishRgbs", "bullishRgb")
            val bearish = readColors("bearishRgbs", "bearishRgb")
            require(bullish.toSet().intersect(bearish.toSet()).isEmpty()) {
                "A stored RGB color cannot be both bullish and bearish."
            }
            CandlePixelColorProfile(
                bullish.associateWith { CandlePixelDirection.BULLISH } +
                    bearish.associateWith { CandlePixelDirection.BEARISH }
            )
        }.getOrNull() ?: return null
        return profile.takeIf { it.validate() == null }
    }

    /** Return bounds only when they still belong to the exact current image version. */
    @Synchronized
    fun plotBounds(record: ChartImageRecord): com.moji.xauusd.image.BitmapPlotBounds? {
        val item = runCatching {
            JSONObject(prefs.getString(KEY_PLOT_BOUNDS, "{}") ?: "{}")
                .optJSONObject(record.timeframe.name)
        }.getOrNull() ?: return null
        if (!item.optString("sha256").equals(record.sha256, ignoreCase = true)) return null
        val bounds = runCatching {
            com.moji.xauusd.image.BitmapPlotBounds(
                item.getInt("left"), item.getInt("top"),
                item.getInt("right"), item.getInt("bottom")
            )
        }.getOrNull() ?: return null
        return bounds.takeIf { it.isInside(record.widthPx, record.heightPx) }
    }

    @Synchronized
    fun clearAll() {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Chart image deletion must run off the Android main thread."
        }
        root.deleteRecursively()
        prefs.edit().remove(KEY_RECORDS).remove(KEY_PLOT_BOUNDS).remove(KEY_COLOR_PROFILES).remove(KEY_TIME_SETTINGS).apply()
    }

    private fun writeRecords(records: Map<Timeframe, ChartImageRecord>) {
        val json = JSONObject()
        records.forEach { (timeframe, record) ->
            json.put(timeframe.name, JSONObject().apply {
                put("relativePath", record.relativePath)
                put("sha256", record.sha256)
                put("widthPx", record.widthPx)
                put("heightPx", record.heightPx)
                put("savedAtEpochMs", record.savedAtEpochMs)
                put("horizontalLayout", record.horizontalLayout)
                put("resolutionAdequate", record.resolutionAdequate)
                put("declaredSymbol", record.declaredSymbol)
            })
        }
        if (!prefs.edit().putString(KEY_RECORDS, json.toString()).commit()) {
            throw IOException("ثبت فهرست تصاویر در حافظهٔ داخلی ناموفق بود.")
        }
    }

    companion object {
        private const val KEY_RECORDS = "records_json"
        private const val KEY_PLOT_BOUNDS = "plot_bounds_json"
        private const val KEY_COLOR_PROFILES = "color_profiles_json"
        private const val KEY_TIME_SETTINGS = "time_axis_settings_json"
        private const val MAX_IMAGE_BYTES = 20L * 1024L * 1024L
    }
}
