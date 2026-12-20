package com.moji.xauusd.domain

data class GateResult(
    val mayAnalyze: Boolean,
    val reasons: List<String>
)

/**
 * Fail-closed gate: image intake and caller-supplied flags are not proof of extraction.
 * Every supplied chart, including optional D1, must have matching extraction provenance.
 */
object AnalysisGate {
    fun evaluate(
        records: Map<Timeframe, ChartImageRecord>,
        candleExtractionVerified: Boolean = false,
        marketFeedVerified: Boolean = false,
        statisticalEvidenceVerified: Boolean = false,
        verifiedExtraction: VerifiedScreenshotExtraction? = null
    ): GateResult {
        val reasons = mutableListOf<String>()
        val required = listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        required.filter { it !in records }
            .forEach { reasons += "تصویر تایم‌فریم ${it.name} دریافت نشده است." }

        records.values.forEach { image ->
            if (!image.horizontalLayout) reasons += "تصویر ${image.timeframe.name} افقی و عریض نیست."
            if (!image.resolutionAdequate) reasons += "وضوح تصویر ${image.timeframe.name} برای بررسی کافی نیست."
        }

        if (!candleExtractionVerified || verifiedExtraction == null || !verifiedExtraction.validates(records)) {
            reasons += "استخراج OHLC و تطبیق یک‌به‌یک کندل‌ها با تصویر و محورهای قیمت/زمان تأیید نشده است."
        }
        if (!marketFeedVerified) reasons += "داده مستقل و زمان‌دار بازار برای تطبیق قیمت و اسپرد تأیید نشده است."
        if (!statisticalEvidenceVerified) reasons += "شواهد آماری خارج از نمونه و کالیبراسیون احتمال در دسترس نیست."

        return GateResult(mayAnalyze = reasons.isEmpty(), reasons = reasons)
    }
}
