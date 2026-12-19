package com.moji.xauusd.domain

/**
 * Immutable provenance envelope for a complete screenshot-derived candle series.
 * It is intentionally not constructible by UI/OCR code; only the verified extraction
 * pipeline should create it after one-to-one pixel/OHLC/time validation.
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
        if (!sourceImageSha256ByTimeframe.keys.containsAll(required) ||
            !visibleCandleCounts.keys.containsAll(required) ||
            !priceAxisVerified.containsAll(required) ||
            !timeAxisVerified.containsAll(required) ||
            !ohlcSeriesVerified.containsAll(required)
        ) return false

        return required.all { timeframe ->
            val record = records[timeframe] ?: return@all false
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

data class GateResult(
    val mayAnalyze: Boolean,
    val reasons: List<String>
)

/**
 * Screenshot-only analysis gate. A caller-provided Boolean is deliberately insufficient:
 * the gate requires provenance-bound evidence for every required timeframe.
 */
object AnalysisGate {
    fun evaluate(
        records: Map<Timeframe, ChartImageRecord>,
        verifiedExtraction: VerifiedScreenshotExtraction? = null
    ): GateResult {
        val reasons = mutableListOf<String>()
        listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
            .filter { it !in records }
            .forEach { reasons += "تصویر تایم‌فریم ${it.name} دریافت نشده است." }

        records.values.forEach { image ->
            if (!image.horizontalLayout) reasons += "تصویر ${image.timeframe.name} افقی و عریض نیست."
            if (!image.resolutionAdequate) reasons += "وضوح تصویر ${image.timeframe.name} برای بررسی کافی نیست."
        }

        if (verifiedExtraction == null || !verifiedExtraction.validates(records)) {
            reasons += "استخراج OHLC، تطبیق هش تصویر، شمارش کندل‌های قابل‌مشاهده و کالیبراسیون هر چهار تایم‌فریم هنوز به‌صورت یکپارچه تأیید نشده است."
        }

        return GateResult(mayAnalyze = reasons.isEmpty(), reasons = reasons)
    }
}
