package com.moji.xauusd.market

import kotlin.math.abs

/**
 * Deterministic, close-of-candle-only market structure primitives.
 * A pivot is timestamped at the candle on which its right-hand confirmation completes,
 * never at the earlier pivot candle, preventing future leakage in backtests.
 */
object MarketStructureEngine {
    fun analyze(
        candles: List<Candle>,
        leftBars: Int = 2,
        rightBars: Int = 2,
        rangeLookback: Int = 20,
        displacementFactor: Double = 1.8
    ): StructureSnapshot {
        val errors = validate(candles)
        if (errors.isNotEmpty()) return StructureSnapshot(
            Direction.NEUTRAL, emptyList(), null, null, false, errors
        )
        require(leftBars >= 1 && rightBars >= 1 && rangeLookback >= 5 && displacementFactor > 0.0)

        val events = mutableListOf<MarketEvent>()
        var swingHigh: Pair<Int, Double>? = null
        var swingLow: Pair<Int, Double>? = null
        var trend = Direction.NEUTRAL
        val confirmedSwingHighs = mutableListOf<Pair<Int, Double>>()
        val confirmedSwingLows = mutableListOf<Pair<Int, Double>>()
        val sweptHighs = mutableSetOf<Int>()
        val sweptLows = mutableSetOf<Int>()
        val brokenHighs = mutableSetOf<Int>()
        val brokenLows = mutableSetOf<Int>()

        for (i in candles.indices) {
            // Confirm pivots only after all right-side candles have closed.
            val pivotIndex = i - rightBars
            if (pivotIndex >= leftBars) {
                val p = candles[pivotIndex]
                val left = candles.subList(pivotIndex - leftBars, pivotIndex)
                val right = candles.subList(pivotIndex + 1, i + 1)
                if (left.all { p.high > it.high } && right.all { p.high > it.high }) {
                    swingHigh = pivotIndex to p.high
                    confirmedSwingHighs += pivotIndex to p.high
                    events += event(EventType.SWING_HIGH, Direction.BEARISH, pivotIndex, i, p.high, "structure")
                }
                if (left.all { p.low < it.low } && right.all { p.low < it.low }) {
                    swingLow = pivotIndex to p.low
                    confirmedSwingLows += pivotIndex to p.low
                    events += event(EventType.SWING_LOW, Direction.BULLISH, pivotIndex, i, p.low, "structure")
                }
            }

            val c = candles[i]
            val previousTrend = trend
            swingHigh?.let { (pivot, level) ->
                if (i > pivot && pivot !in brokenHighs && c.close > level) {
                    val type = if (trend == Direction.BEARISH) EventType.CHOCH else EventType.BOS
                    events += event(type, Direction.BULLISH, pivot, i, level, "smc", "ict", "dow", "market-structure")
                    brokenHighs += pivot
                    trend = Direction.BULLISH
                }
            }
            swingLow?.let { (pivot, level) ->
                if (i > pivot && pivot !in brokenLows && c.close < level) {
                    val type = if (trend == Direction.BULLISH) EventType.CHOCH else EventType.BOS
                    events += event(type, Direction.BEARISH, pivot, i, level, "smc", "ict", "dow", "market-structure")
                    brokenLows += pivot
                    trend = Direction.BEARISH
                }
            }

            // Retain every confirmed, not-yet-broken swing as a distinct liquidity level.
            // A newer lower high (or higher low) must not hide an older unswept level.
            confirmedSwingHighs.forEach { (idx, level) ->
                if (i > idx && c.close > level) brokenHighs += idx
            }
            confirmedSwingLows.forEach { (idx, level) ->
                if (i > idx && c.close < level) brokenLows += idx
            }

            // A sweep requires wick penetration and a close back inside an active confirmed level.
            confirmedSwingHighs.forEach { (idx, level) ->
                if (i > idx && idx !in brokenHighs && idx !in sweptHighs &&
                    c.high > level && c.close < level
                ) {
                    events += event(EventType.LIQUIDITY_SWEEP, Direction.BEARISH, idx, i, level, "smc", "ict", "liquidity")
                    sweptHighs += idx
                }
            }
            confirmedSwingLows.forEach { (idx, level) ->
                if (i > idx && idx !in brokenLows && idx !in sweptLows &&
                    c.low < level && c.close > level
                ) {
                    events += event(EventType.LIQUIDITY_SWEEP, Direction.BULLISH, idx, i, level, "smc", "ict", "liquidity")
                    sweptLows += idx
                }
            }

            // Three-candle imbalance. All three candles must already be closed.
            if (i >= 2) {
                val a = candles[i - 2]
                                when {
                    a.high < c.low -> events += event(
                        EventType.FVG, Direction.BULLISH, i - 2, i, (a.high + c.low) / 2.0,
                        "smc", "ict", lower = a.high, upper = c.low
                    )
                    a.low > c.high -> events += event(
                        EventType.FVG, Direction.BEARISH, i - 2, i, (c.high + a.low) / 2.0,
                        "smc", "ict", lower = c.high, upper = a.low
                    )
                }
            }

            // Volatility-normalized displacement uses only prior completed ranges.
            if (i >= rangeLookback) {
                val priorRanges = candles.subList(i - rangeLookback, i).map { it.high - it.low }.sorted()
                val median = priorRanges[priorRanges.size / 2]
                val range = c.high - c.low
                val body = abs(c.close - c.open)
                val closesNearHigh = range > 0.0 && (c.high - c.close) / range <= 0.2
                val closesNearLow = range > 0.0 && (c.close - c.low) / range <= 0.2
                val bullish = c.close > c.open && range >= median * displacementFactor && body / range >= 0.55 && closesNearHigh
                val bearish = c.close < c.open && range >= median * displacementFactor && body / range >= 0.55 && closesNearLow
                if (median > 0.0 && (bullish || bearish)) {
                    val dir = if (bullish) Direction.BULLISH else Direction.BEARISH
                    events += event(EventType.DISPLACEMENT, dir, i, i, c.close, "smc", "ict", "momentum")
                    val priorOpposing = (i - 1 downTo maxOf(0, i - 5))
                        .firstOrNull { index ->
                            if (dir == Direction.BULLISH) candles[index].close < candles[index].open
                            else candles[index].close > candles[index].open
                        }
                    if (priorOpposing != null) {
                        val ob = candles[priorOpposing]
                        events += event(
                            EventType.ORDER_BLOCK_CANDIDATE, dir, priorOpposing, i,
                            (ob.high + ob.low) / 2.0, "smc", "ict", "supply-demand",
                            lower = ob.low, upper = ob.high
                        )
                    }
                }
            }
            // Keep variable explicitly tied to closed-bar state for auditability.
            @Suppress("UNUSED_VARIABLE") val priorTrend = previousTrend
        }

        return StructureSnapshot(
            direction = trend,
            events = events.distinctBy { it.id },
            latestConfirmedSwingHigh = swingHigh?.second,
            latestConfirmedSwingLow = swingLow?.second,
            dataValid = true,
            validationErrors = emptyList(),
            activeSwingHighs = confirmedSwingHighs
                .filter { (sourceIndex, _) -> sourceIndex !in brokenHighs }
                .map { (sourceIndex, price) ->
                    ActiveSwingLevel(sourceIndex, price, sourceIndex in sweptHighs)
                },
            activeSwingLows = confirmedSwingLows
                .filter { (sourceIndex, _) -> sourceIndex !in brokenLows }
                .map { (sourceIndex, price) ->
                    ActiveSwingLevel(sourceIndex, price, sourceIndex in sweptLows)
                }
        )
    }

    private fun validate(candles: List<Candle>): List<String> {
        val errors = mutableListOf<String>()
        if (candles.size < 10) errors += "At least 10 closed candles are required."
        candles.forEachIndexed { index, candle ->
            if (!candle.isValid()) errors += "Invalid OHLC candle at index $index."
            if (index > 0 && candle.epochMillis <= candles[index - 1].epochMillis) {
                errors += "Timestamps must be strictly increasing at index $index."
            }
        }
        return errors
    }

    private fun event(
        type: EventType,
        direction: Direction,
        source: Int,
        confirmed: Int,
        price: Double,
        vararg labels: String,
        lower: Double = price,
        upper: Double = price
    ) = MarketEvent(
        id = "${type.name}:$source:$confirmed",
        type = type,
        direction = direction,
        sourceIndex = source,
        confirmedAtIndex = confirmed,
        price = price,
        lowerBound = lower,
        upperBound = upper,
        labels = labels.toSet()
    )
}
