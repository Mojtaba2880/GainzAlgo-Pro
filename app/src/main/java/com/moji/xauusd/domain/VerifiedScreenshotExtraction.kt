package com.moji.xauusd.domain

/**
 * Immutable provenance envelope for screenshot-derived candles.
 * Only the verified extraction pipeline should create it after pixel/OHLC/time validation.
 */
class VerifiedScreenshotExtraction internal constructor(
    val sourceImageSha256ByTimeframe: Map<Timeframe, String>,
    val visibleCandleCounts: Map<Timeframe, Int>,
    val priceAxisVerified: Set<Timeframe>,
    val timeAxisVerified: Set<Timeframe>,
    val ohlcSeriesVerified: Set<Timeframe>
) {
    internal fun validates(records: Map<Timeframe, ChartImageRecord>): Boolean {
        val required = setOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        if (!records.keys.containsAll(required)) return false

        // D1 is optional context, but once supplied it is subject to the same evidence checks.
        val validatedTimeframes = required + if (Timeframe.D1 in records) setOf(Timeframe.D1) else emptySet()
        if (!sourceImageSha256ByTimeframe.keys.containsAll(validatedTimeframes) ||
            !visibleCandleCounts.keys.containsAll(validatedTimeframes) ||
            !priceAxisVerified.containsAll(validatedTimeframes) ||
            !timeAxisVerified.containsAll(validatedTimeframes) ||
            !ohlcSeriesVerified.containsAll(validatedTimeframes)
        ) return false

        return validatedTimeframes.all { timeframe ->
            val record = records[timeframe] ?: return@all false
            val sourceHash = sourceImageSha256ByTimeframe[timeframe] ?: return@all false
            val count = visibleCandleCounts[timeframe] ?: return@all false
            sourceHash.equals(record.sha256, ignoreCase = true) &&
                sourceHash.matches(Regex("[a-fA-F0-9]{64}")) &&
                count >= MIN_VISIBLE_CANDLES
        }
    }

    companion object {
        private const val MIN_VISIBLE_CANDLES = 10
    }
}
