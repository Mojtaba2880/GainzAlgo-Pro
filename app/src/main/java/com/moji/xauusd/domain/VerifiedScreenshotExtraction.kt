package com.moji.xauusd.domain

/**
 * Provenance envelope for a complete screenshot-derived candle series.
 *
 * The constructor is deliberately private. Until the real bitmap -> geometry -> axis ->
 * OHLC/time pipeline is implemented and independently validated, no application caller
 * can manufacture evidence that opens AnalysisGate.
 */
class VerifiedScreenshotExtraction private constructor(
    val sourceImageSha256ByTimeframe: Map<Timeframe, String>,
    val visibleCandleCounts: Map<Timeframe, Int>,
    val priceAxisVerified: Set<Timeframe>,
    val timeAxisVerified: Set<Timeframe>,
    val ohlcSeriesVerified: Set<Timeframe>
) {
    internal fun validates(records: Map<Timeframe, ChartImageRecord>): Boolean {
        val required = setOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        if (records.any { (key, record) -> key != record.timeframe }) return false
        if (!sourceImageSha256ByTimeframe.keys.containsAll(required) ||
            !visibleCandleCounts.keys.containsAll(required) ||
            !priceAxisVerified.containsAll(required) ||
            !timeAxisVerified.containsAll(required) ||
            !ohlcSeriesVerified.containsAll(required)
        ) return false

        val requiredHashes = required.map { timeframe ->
            sourceImageSha256ByTimeframe[timeframe]?.lowercase() ?: return false
        }
        if (requiredHashes.distinct().size != requiredHashes.size) return false

        return required.all { timeframe ->
            val record = records[timeframe] ?: return@all false
            if (record.timeframe != timeframe) return@all false
            val sourceHash = sourceImageSha256ByTimeframe[timeframe] ?: return@all false
            val count = visibleCandleCounts[timeframe] ?: return@all false
            sourceHash.equals(record.sha256, ignoreCase = true) &&
                sourceHash.matches(Regex("[a-fA-F0-9]{64}")) && count >= MIN_VISIBLE_CANDLES
        }
    }

    companion object {
        private const val MIN_VISIBLE_CANDLES = 10
    }
}
