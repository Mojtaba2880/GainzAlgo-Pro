package com.moji.xauusd.domain

data class GateResult(
    val mayAnalyze: Boolean,
    val reasons: List<String>
)

/**
 * Screenshot-only analysis gate.
 * Broker feeds, live quotes, spreads, news calendars and statistical win-rate calibration
 * are not runtime prerequisites for descriptive chart scenarios and evidence-strength scores.
 */
object AnalysisGate {
    fun evaluate(
        records: Map<Timeframe, ChartImageRecord>,
        candleExtractionVerified: Boolean = false
    ): GateResult {
        val reasons = mutableListOf<String>()
        listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
            .filter { it !in records }
            .forEach { reasons += "تصویر تایم‌فریم ${it.name} دریافت نشده است." }

        records.values.forEach { image ->
            if (!image.horizontalLayout) reasons += "تصویر ${image.timeframe.name} افقی و عریض نیست."
            if (!image.resolutionAdequate) reasons += "وضوح تصویر ${image.timeframe.name} برای بررسی کافی نیست."
        }

        if (!candleExtractionVerified) {
            reasons += "استخراج و کالیبراسیون OHLC از کندل‌های قابل‌مشاهدهٔ خود تصویر هنوز تأیید نشده است."
        }

        return GateResult(mayAnalyze = reasons.isEmpty(), reasons = reasons)
    }
}
