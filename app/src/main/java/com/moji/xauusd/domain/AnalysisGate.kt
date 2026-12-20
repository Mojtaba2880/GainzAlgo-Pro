package com.moji.xauusd.domain

data class GateResult(
    val mayAnalyze: Boolean,
    val reasons: List<String>
)

/**
 * Screenshot-only analysis gate. A caller-provided Boolean is insufficient:
 * provenance-bound evidence for every required timeframe is mandatory.
 */
object AnalysisGate {
    fun evaluate(
        records: Map<Timeframe, ChartImageRecord>,
        verifiedExtraction: VerifiedScreenshotExtraction? = null
    ): GateResult {
        val reasons = mutableListOf<String>()
        val required = setOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
            .filter { it !in records }
            .forEach { reasons += "تصویر تایم‌فریم ${it.name} دریافت نشده است." }

        // A map key is not proof of the timeframe stored inside its value. Reject aliases
        // and duplicate-image substitution instead of letting one screenshot satisfy several
        // required timeframe slots.
        records.forEach { (key, image) ->
            if (key != image.timeframe) {
                reasons += "کلید تایم‌فریم ${key.name} با تصویر ${image.timeframe.name} مطابقت ندارد."
            }
        }

        val requiredHashes = records
            .filterKeys { it in required }
            .values
            .map { it.sha256.lowercase() }
        if (requiredHashes.size != requiredHashes.distinct().size) {
            reasons += "یک تصویر تکراری نمی‌تواند بیش از یک تایم‌فریم الزامی را تأمین کند."
        }

        records.values.filter { it.timeframe != Timeframe.D1 }.forEach { image ->
            if (!image.horizontalLayout) reasons += "تصویر ${image.timeframe.name} افقی و عریض نیست."
            if (!image.resolutionAdequate) reasons += "وضوح تصویر ${image.timeframe.name} برای بررسی کافی نیست."
        }

        if (verifiedExtraction == null || !verifiedExtraction.validates(records)) {
            reasons += "استخراج OHLC، تطبیق هش تصویر، شمارش کندل‌های قابل‌مشاهده و کالیبراسیون هر چهار تایم‌فریم هنوز به‌صورت یکپارچه تأیید نشده است."
        }

        return GateResult(mayAnalyze = reasons.isEmpty(), reasons = reasons)
    }
}
