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
        require(intervalMillis > 0L && minimumBars >= 1 && maximumAgeIntervals >= 0L)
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
        val latestCloseMillis = ordered.last().epochMillis + intervalMillis
        require(latestCloseMillis <= nowMillis + maximumFutureSkewMillis) {
            "آخرین کندل $timeframe در آینده قرار دارد."
        }
        require(nowMillis - latestCloseMillis <= intervalMillis * maximumAgeIntervals) {
            "آخرین کندل بسته‌شده $timeframe کهنه است."
        }
        return ordered
    }
}
