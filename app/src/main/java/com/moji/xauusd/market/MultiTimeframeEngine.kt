package com.moji.xauusd.market

data class TimeframeStructure(
    val timeframe: String,
    val direction: Direction,
    val latestSwingHigh: Double?,
    val latestSwingLow: Double?,
    val events: List<MarketEvent>
)

data class MultiTimeframeContext(
    val structures: Map<String, TimeframeStructure>,
    val higherTimeframeBias: Direction,
    val m5Direction: Direction,
    val conflictingTimeframes: List<String>,
    val valid: Boolean,
    val errors: List<String>,
    val note: String,
    /** Optional D1 input that was malformed or insufficient is ignored, not fatal. */
    val warnings: List<String> = emptyList()
)

/**
 * MTF alignment is a single context feature. Higher-timeframe directions are never counted
 * as independent votes, and M5 remains the only execution timeframe.
 */
object MultiTimeframeEngine {
    private val order = listOf("D1", "H4", "H1", "M15", "M5")

    fun analyze(candles: Map<String, List<Candle>>): MultiTimeframeContext {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        listOf("H4", "H1", "M15", "M5").filter { candles[it].isNullOrEmpty() }
            .forEach { errors += "دادهٔ $it موجود نیست." }
        val structures = linkedMapOf<String, TimeframeStructure>()
        order.forEach { timeframe ->
            val series = candles[timeframe] ?: return@forEach
            val result = MarketStructureEngine.analyze(series)
            if (!result.dataValid) {
                val reason = "$timeframe: ${result.validationErrors.joinToString()}"
                if (timeframe == "D1") {
                    warnings += "D1 اختیاری نادیده گرفته شد: ${result.validationErrors.joinToString()}"
                } else {
                    errors += reason
                }
            } else {
                structures[timeframe] = TimeframeStructure(
                    timeframe, result.direction, result.latestConfirmedSwingHigh,
                    result.latestConfirmedSwingLow, result.events
                )
            }
        }
        val higher = listOf("D1", "H4", "H1", "M15").mapNotNull { structures[it] }
        val directional = higher.map { it.direction }.filter { it != Direction.NEUTRAL }.distinct()
        val bias = if (directional.size == 1) directional.single() else Direction.NEUTRAL
        val conflicts = if (directional.size > 1) higher.filter { it.direction != Direction.NEUTRAL }.map { it.timeframe } else emptyList()
        val m5 = structures["M5"]?.direction ?: Direction.NEUTRAL
        return MultiTimeframeContext(
            structures, bias, m5, conflicts, errors.isEmpty(), errors,
            "هم‌راستایی تایم‌فریم‌ها فقط زمینهٔ تحلیل است؛ هیچ رأی یا احتمال مستقلی ایجاد نمی‌کند. ورود فقط روی M5 ارزیابی می‌شود.",
            warnings
        )
    }
}
