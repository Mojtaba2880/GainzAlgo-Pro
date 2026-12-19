package com.moji.xauusd.domain

data class GateResult(
    val mayAnalyze: Boolean,
    val reasons: List<String>
)

/** Fail-closed gate: image intake alone is never treated as market data or a validated setup. */
object AnalysisGate {
    fun evaluate(
        records: Map<Timeframe, ChartImageRecord>,
        candleExtractionVerified: Boolean = false,
        marketFeedVerified: Boolean = false,
        statisticalEvidenceVerified: Boolean = false
    ): GateResult {
        val reasons = mutableListOf<String>()
        listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
            .filter { it !in records }
            .forEach { reasons += "تصویر تایم‌فریم ${it.name} دریافت نشده است." }

        records.values.filter { it.timeframe != Timeframe.D1 }.forEach { image ->
            if (!image.horizontalLayout) reasons += "تصویر ${image.timeframe.name} افقی و عریض نیست."
            if (!image.resolutionAdequate) reasons += "وضوح تصویر ${image.timeframe.name} برای بررسی کافی نیست."
        }

        if (!candleExtractionVerified) reasons += "استخراج و تطبیق کندل‌ها از تصویر هنوز اعتبارسنجی نشده است."
        if (!marketFeedVerified) reasons += "داده مستقل و زمان‌دار بازار برای تطبیق قیمت و اسپرد تأیید نشده است."
        if (!statisticalEvidenceVerified) reasons += "شواهد آماری خارج از نمونه و کالیبراسیون احتمال در دسترس نیست."

        return GateResult(mayAnalyze = reasons.isEmpty(), reasons = reasons)
    }
}
