package com.moji.xauusd.image

import java.time.Duration

enum class ScreenshotTimestampConvention { BAR_OPEN, BAR_CLOSE }

data class ScreenshotCandleOhlcTime(
    val pixelCandidate: CandlePixelCandidate,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val timestampEpochMillis: Long
)

/**
 * Joins pixel-derived OHLC candidates to the independently calibrated screenshot time axis.
 * The caller must supply the timeframe duration and timestamp convention explicitly.
 * Every candle center must lie inside observed time-axis coverage, and adjacent visible
 * candles must map to exactly one expected interval. Any gap/irregularity is rejected rather
 * than interpolated or silently repaired.
 */
object ScreenshotCandleSeriesMapper {
    fun map(
        ohlc: List<ScreenshotOhlcCandidate>,
        timeAxis: CalibratedTimeAxisCandidate,
        expectedBarDurationMillis: Long,
        convention: ScreenshotTimestampConvention
    ): Result<List<ScreenshotCandleOhlcTime>> {
        if (expectedBarDurationMillis <= 0L) {
            return Result.failure(IllegalArgumentException("Expected timeframe duration must be positive."))
        }
        if (ohlc.isEmpty()) {
            return Result.failure(IllegalArgumentException("No screenshot-derived OHLC candidates were supplied."))
        }
        if (ohlc.zipWithNext().any { (a, b) -> a.pixelBounds.left >= b.pixelBounds.left }) {
            return Result.failure(IllegalArgumentException("Candle pixels are not ordered left to right."))
        }

        val mapped = mutableListOf<ScreenshotCandleOhlcTime>()
        for ((index, candle) in ohlc.withIndex()) {
            val centerX = (candle.pixelBounds.left + candle.pixelBounds.right) / 2.0
            val axisMillis = timeAxis.epochMillisAt(centerX)
                ?: return Result.failure(IllegalArgumentException(
                    "Candle $index lies outside observed date-time anchor coverage."
                ))
            val timestamp = when (convention) {
                ScreenshotTimestampConvention.BAR_OPEN -> axisMillis
                ScreenshotTimestampConvention.BAR_CLOSE -> runCatching {
                    Math.subtractExact(axisMillis, expectedBarDurationMillis)
                }.getOrElse {
                    return Result.failure(IllegalArgumentException("Candle $index timestamp underflows."))
                }
            }
            mapped += ScreenshotCandleOhlcTime(
                candle.pixelBounds, candle.open, candle.high, candle.low, candle.close, timestamp
            )
        }

        for (index in 1 until mapped.size) {
            val delta = runCatching {
                Math.subtractExact(mapped[index].timestampEpochMillis, mapped[index - 1].timestampEpochMillis)
            }.getOrElse {
                return Result.failure(IllegalArgumentException("Visible candle timestamp difference overflows at index $index."))
            }
            if (delta != expectedBarDurationMillis) {
                return Result.failure(IllegalArgumentException(
                    "Visible candle interval at index $index is not exactly the declared timeframe; series rejected."
                ))
            }
        }
        if (mapped.any { it.timestampEpochMillis <= 0L }) {
            return Result.failure(IllegalArgumentException("A mapped candle timestamp is not a positive epoch value."))
        }
        return Result.success(mapped)
    }
}
