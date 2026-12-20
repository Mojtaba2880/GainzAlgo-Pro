package com.moji.xauusd.image

import com.moji.xauusd.market.CandleIndexSegment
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

data class ScreenshotCandleTimeGap(
    val afterCandleIndex: Int,
    val beforeCandleIndex: Int,
    val previousTimestampEpochMillis: Long,
    val nextTimestampEpochMillis: Long,
    /** Number of timeframe-sized timestamp slots between observed candles; no candles are synthesized. */
    val unobservedBarIntervals: Long
)

data class SegmentedScreenshotCandleSeries(
    val candles: List<ScreenshotCandleOhlcTime>,
    val segments: List<CandleIndexSegment>,
    val gaps: List<ScreenshotCandleTimeGap>
)

/**
 * Joins pixel-derived OHLC candidates to the independently calibrated screenshot time axis.
 * Gaps that are exact multiples of the timeframe are retained as unclassified segment
 * boundaries. The mapper never decides whether such a gap is a market closure or missing data,
 * and never inserts, pads, or extrapolates candles across it.
 */
object ScreenshotCandleSeriesMapper {
    /** Strict legacy mapping: callers requiring a single continuous series still reject every gap. */
    fun map(
        ohlc: List<ScreenshotOhlcCandidate>,
        timeAxis: CalibratedTimeAxisCandidate,
        expectedBarDurationMillis: Long,
        convention: ScreenshotTimestampConvention
    ): Result<List<ScreenshotCandleOhlcTime>> =
        mapSegmented(ohlc, timeAxis, expectedBarDurationMillis, convention).mapCatching { series ->
            if (series.gaps.isNotEmpty()) {
                throw IllegalArgumentException(
                    "Visible candle interval is not exactly the declared timeframe; series rejected."
                )
            }
            series.candles
        }

    /**
     * Preserves all and only visible OHLC candidates while partitioning them at exact,
     * timeframe-aligned gaps. Non-integral or non-positive intervals remain hard failures.
     */
    fun mapSegmented(
        ohlc: List<ScreenshotOhlcCandidate>,
        timeAxis: CalibratedTimeAxisCandidate,
        expectedBarDurationMillis: Long,
        convention: ScreenshotTimestampConvention
    ): Result<SegmentedScreenshotCandleSeries> {
        if (expectedBarDurationMillis <= 0L) {
            return Result.failure(IllegalArgumentException("Expected timeframe duration must be positive."))
        }
        if (ohlc.isEmpty()) {
            return Result.failure(IllegalArgumentException("No screenshot-derived OHLC candidates were supplied."))
        }
        if (ohlc.any { it.pixelBounds.left < 0 || it.pixelBounds.left > it.pixelBounds.right }) {
            return Result.failure(IllegalArgumentException("A candle has invalid horizontal pixel bounds."))
        }
        val clippedIndex = ohlc.indexOfFirst { it.pixelBounds.touchesPlotBoundary }
        if (clippedIndex >= 0) {
            return Result.failure(IllegalArgumentException(
                "Candle $clippedIndex touches the plot boundary; its incomplete geometry cannot be assigned a timestamp."
            ))
        }
        if (ohlc.zipWithNext().any { (a, b) ->
                a.pixelBounds.left >= b.pixelBounds.left || a.pixelBounds.right >= b.pixelBounds.left
            }) {
            return Result.failure(IllegalArgumentException("Candle pixels overlap or are not ordered left to right."))
        }
        for ((index, candle) in ohlc.withIndex()) {
            val values = listOf(candle.open, candle.high, candle.low, candle.close)
            if (values.any { !it.isFinite() || it <= 0.0 } ||
                candle.high < maxOf(candle.open, candle.close) ||
                candle.low > minOf(candle.open, candle.close) ||
                candle.high <= candle.low
            ) {
                return Result.failure(IllegalArgumentException("Candle $index contains invalid OHLC values."))
            }
            val directionMatchesBody = when (candle.direction) {
                CandlePixelDirection.BULLISH -> candle.close > candle.open
                CandlePixelDirection.BEARISH -> candle.close < candle.open
            }
            if (!directionMatchesBody) {
                return Result.failure(IllegalArgumentException("Candle $index body conflicts with its pixel direction."))
            }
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

        if (mapped.any { it.timestampEpochMillis <= 0L }) {
            return Result.failure(IllegalArgumentException("A mapped candle timestamp is not a positive epoch value."))
        }

        val segments = mutableListOf<CandleIndexSegment>()
        val gaps = mutableListOf<ScreenshotCandleTimeGap>()
        var segmentStart = 0
        for (index in 1 until mapped.size) {
            val previous = mapped[index - 1]
            val current = mapped[index]
            val delta = runCatching {
                Math.subtractExact(current.timestampEpochMillis, previous.timestampEpochMillis)
            }.getOrElse {
                return Result.failure(IllegalArgumentException(
                    "Visible candle timestamp difference overflows at index $index."
                ))
            }
            when {
                delta == expectedBarDurationMillis -> Unit
                delta > expectedBarDurationMillis && delta % expectedBarDurationMillis == 0L -> {
                    segments += CandleIndexSegment(segmentStart, index - 1)
                    gaps += ScreenshotCandleTimeGap(
                        afterCandleIndex = index - 1,
                        beforeCandleIndex = index,
                        previousTimestampEpochMillis = previous.timestampEpochMillis,
                        nextTimestampEpochMillis = current.timestampEpochMillis,
                        unobservedBarIntervals = delta / expectedBarDurationMillis - 1L
                    )
                    segmentStart = index
                }
                else -> return Result.failure(IllegalArgumentException(
                    "Visible candle interval at index $index is not exactly the declared timeframe; series rejected as irregular or unaligned."
                ))
            }
        }
        segments += CandleIndexSegment(segmentStart, mapped.lastIndex)
        return Result.success(SegmentedScreenshotCandleSeries(mapped, segments, gaps))
    }
}
