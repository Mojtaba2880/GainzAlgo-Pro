package com.moji.xauusd.domain

object IntakePolicy {
    /** D1 is optional context and can be added or replaced independently of the intraday sequence. */
    fun canAdd(timeframe: Timeframe, records: Map<Timeframe, ChartImageRecord>): Boolean {
        if (timeframe == Timeframe.D1) return true
        if (timeframe in records) return true // replacing an earlier chart invalidates all later charts
        return when (timeframe) {
            Timeframe.D1 -> true
            Timeframe.H4 -> true
            Timeframe.H1 -> Timeframe.H4 in records
            Timeframe.M15 -> Timeframe.H1 in records
            Timeframe.M5 -> Timeframe.M15 in records
        }
    }

    /** D1 is independent context; replacing it must not discard any intraday chart. */
    fun retainedTimeframesAfterSave(timeframe: Timeframe, existing: Set<Timeframe>): Set<Timeframe> =
        if (timeframe == Timeframe.D1) existing + Timeframe.D1
        else existing.filter { it.order <= timeframe.order }.toSet() + timeframe

    fun nextRequired(records: Map<Timeframe, ChartImageRecord>): Timeframe? =
        listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
            .firstOrNull { it !in records }
}
