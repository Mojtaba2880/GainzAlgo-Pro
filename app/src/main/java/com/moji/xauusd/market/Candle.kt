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

data class StructureSnapshot(
    val direction: Direction,
    val events: List<MarketEvent>,
    val latestConfirmedSwingHigh: Double?,
    val latestConfirmedSwingLow: Double?,
    val dataValid: Boolean,
    val validationErrors: List<String>
)
