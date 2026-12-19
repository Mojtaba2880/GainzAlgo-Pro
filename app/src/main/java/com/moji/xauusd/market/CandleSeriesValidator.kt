package com.moji.xauusd.market

object CandleSeriesValidator {
    /** Provider payloads may be newest-first; output is always strictly chronological. */
    fun normalizeNewestFirst(
        candles: List<Candle>,
        intervalMillis: Long,
        nowMillis: Long,
        timeframe: String,
        minimumBars: Int = 50,
        maximumAgeIntervals: Long = 2L,
        maximumFutureSkewMillis: Long = 30_000L
    ): List<Candle> {
        require(intervalMillis > 0L && nowMillis > 0L && minimumBars >= 1 &&
            maximumAgeIntervals >= 0L && maximumFutureSkewMillis >= 0L) {
            "پارامترهای اعتبارسنجی زمان برای $timeframe نامعتبر هستند."
        }
        require(candles.size >= minimumBars) { "کندل بسته‌شده کافی برای $timeframe وجود ندارد." }
        require(candles.all { it.isValid() }) { "کندل OHLC نامعتبر در $timeframe وجود دارد." }
        val ordered = candles.sortedBy { it.epochMillis }
        require(ordered.map { it.epochMillis }.distinct().size == ordered.size) {
            "timestamp تکراری در کندل‌های $timeframe وجود دارد."
        }
        require(ordered.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis }) {
            "ترتیب timestamp در $timeframe نامعتبر است."
        }
        require(ordered.all { it.epochMillis % intervalMillis == 0L }) {
            "زمان بازشدن کندل $timeframe با مرز UTC تایم‌فریم هم‌تراز نیست."
        }

        // Use saturating bounds so hostile/extreme provider timestamps cannot wrap Long
        // arithmetic and accidentally pass the future-age checks.
        val latestCloseMillis = try {
            Math.addExact(ordered.last().epochMillis, intervalMillis)
        } catch (_: ArithmeticException) {
            throw IllegalArgumentException("محاسبه زمان بسته‌شدن کندل $timeframe سرریز کرد.")
        }
        val futureLimit = if (maximumFutureSkewMillis > Long.MAX_VALUE - nowMillis) {
            Long.MAX_VALUE
        } else {
            nowMillis + maximumFutureSkewMillis
        }
        require(latestCloseMillis <= futureLimit) {
            "آخرین کندل $timeframe در آینده قرار دارد."
        }
        val maximumAgeMillis = if (maximumAgeIntervals > Long.MAX_VALUE / intervalMillis) {
            Long.MAX_VALUE
        } else {
            intervalMillis * maximumAgeIntervals
        }
        val ageMillis = nowMillis - latestCloseMillis
        require(ageMillis <= maximumAgeMillis) {
            "آخرین کندل بسته‌شده $timeframe کهنه است."
        }
        return ordered
    }
}
