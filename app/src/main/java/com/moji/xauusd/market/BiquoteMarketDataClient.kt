package com.moji.xauusd.market

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Read-only XAUUSD reference feed adapter.
 * Provider: biquote.io public MT5/CFD aggregation. It is not the user's broker feed.
 * The provider documents mixed OHLC sources; returned values remain reference data only.
 */
class BiquoteMarketDataClient(
    private val executor: ExecutorService = Executors.newFixedThreadPool(7) { task ->
        Thread(task, "xauusd-reference-feed").apply { isDaemon = true }
    },
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun fetchSnapshot(callback: (MarketFeedSnapshot) -> Unit) {
        val intervals = linkedMapOf("D1" to "1d", "H4" to "4h", "H1" to "1h", "M15" to "15m", "M5" to "5m")
        val quoteFuture = CompletableFuture.supplyAsync({ runCatching { fetchQuote() } }, executor)
        val candleFutures = intervals.mapValues { (timeframe, interval) ->
            CompletableFuture.supplyAsync({ runCatching { fetchCandles(interval, timeframe) } }, executor)
        }
        val calendarFuture = CompletableFuture.supplyAsync({ BiquoteEconomicCalendarClient().fetch() }, executor)
        val all = CompletableFuture.allOf(quoteFuture, calendarFuture, *candleFutures.values.toTypedArray())
        all.whenComplete { _, failure ->
            val now = clock()
            val errors = mutableListOf<String>()
            val quoteResult = runCatching { quoteFuture.join() }.getOrElse {
                Result.failure(it)
            }
            val quote = quoteResult.getOrNull()
            quoteResult.exceptionOrNull()?.let { errors += "قیمت زنده: ${it.message ?: "ناموجود"}" }

            val candles = linkedMapOf<String, List<Candle>>()
            candleFutures.forEach { (timeframe, future) ->
                val result = runCatching { future.join() }.getOrElse { Result.failure(it) }
                result.onSuccess { candles[timeframe] = it }
                    .onFailure { errors += "$timeframe: ${it.message ?: "داده ناموجود"}" }
            }
            if (quote == null) errors += "قیمت bid/ask معتبر در دسترس نیست."
            if (quote != null && (quote.stale || quote.quoteAgeSeconds > MAX_QUOTE_AGE_SECONDS || !quote.marketState.equals("open", ignoreCase = true))) {
                errors += "قیمت مرجع تازه و بازار باز نیست."
            }
            listOf("H4", "H1", "M15", "M5").forEach { timeframe ->
                if ((candles[timeframe]?.size ?: 0) < MIN_CLOSED_BARS) {
                    errors += "تعداد کندل بسته‌شده $timeframe برای تحلیل کافی نیست."
                }
            }
            if (failure != null) errors += "بخشی از دریافت فید با خطا روبه‌رو شد."
            val verified = errors.isEmpty() && quote != null &&
                quote.timestampMillis <= now + MAX_FUTURE_SKEW_MS
            val calendar = runCatching { calendarFuture.join() }.getOrNull()
            val news = EconomicNewsFilter.evaluate(calendar, now)
            callback(MarketFeedSnapshot(quote, candles, now, verified, errors.distinct(), news))
        }
    }

    private fun fetchQuote(): MarketQuote {
        val json = JSONObject(get("https://biquote.io/api/XAUUSD?allowStale=false"))
        val symbol = json.optString("symbol")
        val bid = json.optDouble("bid", Double.NaN)
        val ask = json.optDouble("ask", Double.NaN)
        val mid = json.optDouble("mid", Double.NaN)
        val spread = json.optDouble("spread", Double.NaN)
        val timestamp = parseInstant(json.getString("timestamp"))
        val age = json.optLong("quoteAgeSeconds", Long.MAX_VALUE)
        val source = json.optString("source")
        val marketState = json.optString("marketState")
        val stale = json.optBoolean("stale", true)
        require(symbol == "XAUUSD") { "نماد پاسخ‌دهنده XAUUSD نیست." }
        require(bid.isFinite() && ask.isFinite() && mid.isFinite() && spread.isFinite()) { "قیمت bid/ask یا spread معتبر نیست." }
        require(bid > 0.0 && ask >= bid && mid in bid..ask && spread >= 0.0) { "ساختار قیمت bid/ask نامعتبر است." }
        require(source.isNotBlank()) { "منبع قیمت در پاسخ مشخص نشده است." }
        require(timestamp > 0L && age >= 0L) { "زمان یا سن قیمت نامعتبر است." }
        return MarketQuote(symbol, bid, ask, mid, spread, timestamp, source, marketState, stale, age)
    }

    private fun fetchCandles(interval: String, timeframe: String): List<Candle> {
        val json = JSONObject(get("https://biquote.io/api/XAUUSD/ohlc?interval=$interval&limit=300"))
        require(json.optString("symbol") == "XAUUSD") { "نماد کندل‌ها XAUUSD نیست." }
        require(json.optString("interval") == interval) { "تایم‌فریم پاسخ با درخواست تطابق ندارد." }
        val bars = json.optJSONArray("bars") ?: error("آرایه کندل دریافت نشد.")
        val result = ArrayList<Candle>(bars.length())
        val intervalMillis = when (interval) {
            "1d" -> 86_400_000L
            "4h" -> 14_400_000L
            "1h" -> 3_600_000L
            "15m" -> 900_000L
            "5m" -> 300_000L
            else -> error("تایم‌فریم پشتیبانی نمی‌شود.")
        }
        for (i in 0 until bars.length()) {
            val item = bars.getJSONObject(i)
            if (item.optBoolean("isOpen", false)) continue
            val candle = Candle(
                epochMillis = parseInstant(item.getString("openTime")),
                open = item.getDouble("open"),
                high = item.getDouble("high"),
                low = item.getDouble("low"),
                close = item.getDouble("close"),
                tickVolume = if (item.has("tickVolume") && !item.isNull("tickVolume")) item.getDouble("tickVolume") else null
            )
            require(candle.isValid()) { "کندل OHLC نامعتبر در $timeframe index=$i." }
            require(candle.epochMillis % intervalMillis == 0L) { "زمان بازشدن کندل $timeframe با مرز UTC تایم‌فریم هم‌تراز نیست." }
            result += candle
        }
        require(result.size >= MIN_CLOSED_BARS) { "کندل بسته‌شده کافی برای $timeframe وجود ندارد." }
        // The provider returns newest-first; normalize before any time-series analysis.
        val chronological = result.sortedBy { it.epochMillis }
        require(chronological.map { it.epochMillis }.distinct().size == chronological.size) {
            "timestamp تکراری در کندل‌های $timeframe وجود دارد."
        }
        require(chronological.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis }) {
            "ترتیب timestamp در $timeframe نامعتبر است."
        }
        val latestCloseMillis = chronological.last().epochMillis + intervalMillis
        val now = clock()
        require(latestCloseMillis <= now + MAX_FUTURE_SKEW_MS) { "آخرین کندل $timeframe در آینده قرار دارد." }
        require(now - latestCloseMillis <= intervalMillis * MAX_CANDLE_AGE_INTERVALS) { "آخرین کندل بسته‌شده $timeframe کهنه است." }
        return chronological
    }

    private fun get(address: String): String {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "XAUUSDChartAnalyst/0.2 Android")
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            require(status in 200..299) { "HTTP $status: ${body.take(180)}" }
            require(body.isNotBlank() && body.length <= MAX_RESPONSE_CHARS) { "پاسخ خالی یا بیش از حد بزرگ است." }
            body
        } finally {
            connection.disconnect()
        }
    }

    private fun parseInstant(value: String): Long = try {
        Instant.parse(value).toEpochMilli()
    } catch (error: DateTimeParseException) {
        throw IllegalArgumentException("timestamp باید ISO-8601 و UTC باشد.", error)
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 12_000
        private const val MAX_RESPONSE_CHARS = 2_000_000
        private const val MIN_CLOSED_BARS = 50
        private const val MAX_QUOTE_AGE_SECONDS = 300L
        private const val MAX_FUTURE_SKEW_MS = 30_000L
        private const val MAX_CANDLE_AGE_INTERVALS = 2L
    }
}
