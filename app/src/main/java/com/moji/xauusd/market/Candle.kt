package com.moji.xauusd.market

data class Candle(
    val epochMillis: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val tickVolume: Double? = null
) {
    fun isValid(): Boolean =
        epochMillis > 0 &&
            listOf(open, high, low, close).all { it.isFinite() && it > 0.0 } &&
            high >= maxOf(open, close) &&
            low <= minOf(open, close) &&
            high >= low &&
            (tickVolume == null || tickVolume.isFinite() && tickVolume >= 0.0)
}

/** A contiguous run of visible candle indexes; gaps are boundaries, never synthetic bars. */
data class CandleIndexSegment(
    val firstIndex: Int,
    val lastIndex: Int
) {
    val candleCount: Int get() = lastIndex - firstIndex + 1
}

enum class Direction { BULLISH, BEARISH, NEUTRAL }
enum class EventType { SWING_HIGH, SWING_LOW, BOS, CHOCH, LIQUIDITY_SWEEP, FVG, DISPLACEMENT, ORDER_BLOCK_CANDIDATE }

data class MarketEvent(
    val id: String,
    val type: EventType,
    val direction: Direction,
    val sourceIndex: Int,
    val confirmedAtIndex: Int,
    val price: Double,
    val lowerBound: Double = price,
    val upperBound: Double = price,
    val labels: Set<String>
)

/** A confirmed swing that has not been broken by a candle close. */
data class ActiveSwingLevel(
    val sourceIndex: Int,
    val price: Double,
    /** True when price wicked through the level but closed back inside it. */
    val swept: Boolean
)

data class StructureSnapshot(
    val direction: Direction,
    val events: List<MarketEvent>,
    /** Latest confirmed pivot, even if a later candle close has broken it. */
    val latestConfirmedSwingHigh: Double?,
    /** Latest confirmed pivot, even if a later candle close has broken it. */
    val latestConfirmedSwingLow: Double?,
    val dataValid: Boolean,
    val validationErrors: List<String>,
    /** Confirmed highs not yet broken by a close; wick sweeps are exposed separately. */
    val activeSwingHighs: List<ActiveSwingLevel> = emptyList(),
    /** Confirmed lows not yet broken by a close; wick sweeps are exposed separately. */
    val activeSwingLows: List<ActiveSwingLevel> = emptyList()
)
