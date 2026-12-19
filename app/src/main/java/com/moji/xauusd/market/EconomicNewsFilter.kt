package com.moji.xauusd.market

import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant

data class EconomicEvent(
    val id: String,
    val timeMillis: Long?,
    val currency: String,
    val importance: String,
    val name: String,
    val timeMode: String
)

data class EconomicCalendarSnapshot(
    val events: List<EconomicEvent>,
    val fetchedAtMillis: Long,
    val verified: Boolean,
    val error: String? = null
)

enum class NewsFilterStatus { BLOCKED, CLEAR, UNKNOWN }
data class NewsFilterResult(val status: NewsFilterStatus, val reasons: List<String>, val nextEvent: EconomicEvent?)

/** Missing/stale calendar data is UNKNOWN, never silently interpreted as a clear news window. */
object EconomicNewsFilter {
    fun evaluate(
        snapshot: EconomicCalendarSnapshot?,
        nowMillis: Long,
        minutesBefore: Long = 30,
        minutesAfter: Long = 30
    ): NewsFilterResult {
        require(minutesBefore >= 0 && minutesAfter >= 0)
        if (snapshot == null || !snapshot.verified) {
            return NewsFilterResult(NewsFilterStatus.UNKNOWN, listOf("تقویم اقتصادی معتبر در دسترس نیست."), null)
        }
        if (snapshot.fetchedAtMillis > nowMillis + 30_000L || nowMillis - snapshot.fetchedAtMillis > 5 * 60_000L) {
            return NewsFilterResult(NewsFilterStatus.UNKNOWN, listOf("دادهٔ تقویم اقتصادی کهنه یا زمان‌دار نیست."), null)
        }
        val relevant = snapshot.events.filter { it.currency == "USD" && it.importance.equals("high", true) }
        val untimedToday = relevant.firstOrNull { event ->
            event.name.isNotBlank() && (
                event.timeMillis == null ||
                    (event.timeMode != "exact" && kotlin.math.abs(event.timeMillis - nowMillis) <= 24L * 60L * 60L * 1000L)
            )
        }
        if (untimedToday != null) {
            return NewsFilterResult(NewsFilterStatus.UNKNOWN, listOf("رویداد مهم USD زمان دقیق ندارد: ${untimedToday.name}."), untimedToday)
        }
        val active = relevant.filter { event ->
            val time = event.timeMillis ?: return@filter false
            nowMillis >= time - minutesBefore * 60_000L && nowMillis <= time + minutesAfter * 60_000L
        }.minByOrNull { kotlin.math.abs((it.timeMillis ?: nowMillis) - nowMillis) }
        if (active != null) {
            return NewsFilterResult(NewsFilterStatus.BLOCKED, listOf("پنجرهٔ خبر مهم USD فعال است: ${active.name}."), active)
        }
        val future = relevant.filter { (it.timeMillis ?: Long.MIN_VALUE) > nowMillis }
            .minByOrNull { it.timeMillis ?: Long.MAX_VALUE }
        return NewsFilterResult(NewsFilterStatus.CLEAR, listOf("در پنجرهٔ زمانی تعریف‌شده خبر مهم USD شناسایی نشد."), future)
    }
}

class BiquoteEconomicCalendarClient {
    fun fetch(): EconomicCalendarSnapshot {
        val now = System.currentTimeMillis()
        val from = URLEncoder.encode(Instant.ofEpochMilli(now - 24L * 60L * 60L * 1000L).toString(), StandardCharsets.UTF_8)
        val to = URLEncoder.encode(Instant.ofEpochMilli(now + 24L * 60L * 60L * 1000L).toString(), StandardCharsets.UTF_8)
        val address = "https://biquote.io/api/calendar?from=$from&to=$to&countries=US&importance=high&limit=200"
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 12_000
        connection.setRequestProperty("Accept", "application/json")
        return try {
            val status = connection.responseCode
            require(status in 200..299) { "تقویم اقتصادی HTTP $status" }
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            require(body.length <= 1_000_000) { "پاسخ تقویم بیش از حد بزرگ است." }
            val array = JSONArray(body)
            val events = (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                val timeText = item.optString("time").takeIf { it.isNotBlank() && it != "null" }
                val time = timeText?.let { Instant.parse(it).toEpochMilli() }
                val id = item.getString("id")
                val currency = item.getString("currency")
                val importance = item.getString("importance")
                val name = item.getString("name")
                val timeMode = item.getString("timeMode")
                require(id.isNotBlank() && name.isNotBlank()) { "شناسه یا نام رویداد تقویم خالی است." }
                require(currency.matches(Regex("[A-Z]{3}"))) { "ارز رویداد تقویم نامعتبر است." }
                require(importance.lowercase() in setOf("low", "medium", "high")) { "اهمیت رویداد تقویم نامعتبر است." }
                require(timeMode in setOf("exact", "date", "notime", "tentative")) { "حالت زمان رویداد تقویم نامعتبر است." }
                EconomicEvent(id, time, currency, importance, name, timeMode)
            }
            EconomicCalendarSnapshot(events, now, true)
        } catch (error: Exception) {
            EconomicCalendarSnapshot(emptyList(), now, false, error.message ?: "دریافت تقویم ناموفق بود.")
        } finally {
            connection.disconnect()
        }
    }
}
