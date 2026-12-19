package com.moji.xauusd.backtest

import com.moji.xauusd.market.Candle
import com.moji.xauusd.market.Direction
import com.moji.xauusd.market.EventType
import com.moji.xauusd.market.MarketStructureEngine
import java.util.PriorityQueue

/**
 * Deterministic implementation of the user's XAUUSD M5 Fibonacci pullback rules.
 *
 * Pivots use five closed bars on each side by default. A pivot is not actionable until
 * its right-side confirmation bars have closed. The pullback must touch an enabled
 * retracement, then the immediately following M5 candle must close beyond the touch candle's extreme.
 * Entry is always the following bar open; the stop is beyond the impulse swing and
 * the target is derived from the actual entry at exactly the configured R multiple.
 *
 * This produces research proposals only. It does not certify data, costs, news, room
 * to target, sample size, or profitability and must not open the production decision gate.
 */
data class FibonacciStrategyConfig(
    val leftBars: Int = 5,
    val rightBars: Int = 5,
    val retracementLevels: List<Double> = listOf(0.382, 0.50),
    val targetR: Double = 2.0,
    val stopBufferTicks: Int = 1,
    val maximumBarsAfterPivotConfirmation: Int = Int.MAX_VALUE
) {
    fun isValid(): Boolean =
        leftBars >= 1 && rightBars >= 1 &&
            retracementLevels.isNotEmpty() &&
            retracementLevels.all { it.isFinite() && it > 0.0 && it < 1.0 } &&
            retracementLevels.distinct().size == retracementLevels.size &&
            targetR.isFinite() && targetR > 0.0 &&
            stopBufferTicks >= 1 && maximumBarsAfterPivotConfirmation >= 1
}

data class FibonacciSetup(
    val signalIndex: Int,
    val direction: Direction,
    val impulseStartIndex: Int,
    val impulseEndIndex: Int,
    val touchIndex: Int,
    val confirmationIndex: Int,
    val retracement: Double,
    val stopPrice: Double,
    val targetR: Double,
    val obstacleLevels: List<Double>,
    val obstacleAssessmentAvailable: Boolean
)

object FibonacciRetracementStrategy {
    private fun lastSwingBefore(
        events: List<com.moji.xauusd.market.MarketEvent>,
        sourceIndex: Int
    ): com.moji.xauusd.market.MarketEvent? {
        var low = 0
        var high = events.lastIndex
        var candidate = -1
        while (low <= high) {
            val middle = low + (high - low) / 2
            if (events[middle].sourceIndex < sourceIndex) {
                candidate = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return events.getOrNull(candidate)
    }

    private data class Leg(
        val direction: Direction,
        val startIndex: Int,
        val endIndex: Int,
        val startPrice: Double,
        val endPrice: Double,
        val confirmedAt: Int
    ) {
        val key get() = "${direction.name}:$startIndex:$endIndex"
        val distance get() = kotlin.math.abs(endPrice - startPrice)
    }

    private data class PendingTouch(
        val leg: Leg,
        val touchIndex: Int,
        val touchExtreme: Double,
        val retracement: Double
    )

    fun generate(
        candles: List<Candle>,
        minimumTickSize: Double,
        config: FibonacciStrategyConfig = FibonacciStrategyConfig()
    ): List<FibonacciSetup> {
        require(config.isValid()) { "Fibonacci strategy configuration is invalid." }
        require(minimumTickSize.isFinite() && minimumTickSize > 0.0) {
            "A verified positive XAUUSD minimum tick size is required to place the stop beyond the swing."
        }
        if (candles.size < config.leftBars + config.rightBars + 3) return emptyList()
        if (candles.any { !it.isValid() } ||
            !candles.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis }
        ) return emptyList()

        val structure = MarketStructureEngine.analyze(
            candles,
            leftBars = config.leftBars,
            rightBars = config.rightBars
        )
        if (!structure.dataValid) return emptyList()

        val highs = structure.events.filter { it.type == EventType.SWING_HIGH }
        val lows = structure.events.filter { it.type == EventType.SWING_LOW }
        val pending = mutableMapOf<String, PendingTouch>()
        val consumed = mutableSetOf<String>()
        val results = mutableListOf<FibonacciSetup>()
        val legCache = mutableMapOf<String, Leg>()
        val confirmedHighs = mutableListOf<com.moji.xauusd.market.MarketEvent>()
        val confirmedLows = mutableListOf<com.moji.xauusd.market.MarketEvent>()
        val activeHighs = linkedMapOf<Int, com.moji.xauusd.market.MarketEvent>()
        val activeLows = linkedMapOf<Int, com.moji.xauusd.market.MarketEvent>()
        val highExpiry = PriorityQueue<com.moji.xauusd.market.MarketEvent>(compareBy { it.price })
        val lowExpiry = PriorityQueue<com.moji.xauusd.market.MarketEvent>(compareByDescending { it.price })
        var highCursor = 0
        var lowCursor = 0
        val levels = config.retracementLevels.sorted()

        candles.indices.forEach { index ->
            val close = candles[index].close
            while (highExpiry.peek()?.price?.let { close > it } == true) {
                val expired = highExpiry.remove()
                activeHighs.remove(expired.sourceIndex)
            }
            while (lowExpiry.peek()?.price?.let { close < it } == true) {
                val expired = lowExpiry.remove()
                activeLows.remove(expired.sourceIndex)
            }
            while (highCursor < highs.size && highs[highCursor].confirmedAtIndex <= index) {
                val pivot = highs[highCursor++]
                confirmedHighs += pivot
                activeHighs[pivot.sourceIndex] = pivot
                highExpiry.add(pivot)
            }
            while (lowCursor < lows.size && lows[lowCursor].confirmedAtIndex <= index) {
                val pivot = lows[lowCursor++]
                confirmedLows += pivot
                activeLows[pivot.sourceIndex] = pivot
                lowExpiry.add(pivot)
            }
            val legs = buildList {
                val high = confirmedHighs.lastOrNull()
                if (high != null) {
                    val low = lastSwingBefore(confirmedLows, high.sourceIndex)
                    if (low != null && high.price > low.price) {
                        val key = "${Direction.BULLISH.name}:${low.sourceIndex}:${high.sourceIndex}"
                        add(legCache.getOrPut(key) {
                            Leg(Direction.BULLISH, low.sourceIndex, high.sourceIndex,
                                low.price, high.price, high.confirmedAtIndex)
                        })
                    }
                }
                val low = confirmedLows.lastOrNull()
                if (low != null) {
                    val high = lastSwingBefore(confirmedHighs, low.sourceIndex)
                    if (high != null && high.price > low.price) {
                        val key = "${Direction.BEARISH.name}:${high.sourceIndex}:${low.sourceIndex}"
                        add(legCache.getOrPut(key) {
                            Leg(Direction.BEARISH, high.sourceIndex, low.sourceIndex,
                                high.price, low.price, low.confirmedAtIndex)
                        })
                    }
                }
            }

            legs.forEach { leg ->
                if (leg.key in consumed || index < leg.confirmedAt ||
                    index - leg.confirmedAt > config.maximumBarsAfterPivotConfirmation ||
                    leg.distance <= 0.0
                ) return@forEach

                val stop = leg.startPrice +
                    (if (leg.direction == Direction.BULLISH) -1.0 else 1.0) *
                    minimumTickSize * config.stopBufferTicks
                val firstStopCheckIndex = if (index == leg.confirmedAt) leg.endIndex + 1 else index
                val stopBreached = (firstStopCheckIndex..index).any { checkIndex ->
                    if (leg.direction == Direction.BULLISH) {
                        candles[checkIndex].low <= stop
                    } else {
                        candles[checkIndex].high >= stop
                    }
                }
                if (stopBreached) {
                    pending.remove(leg.key)
                    consumed += leg.key
                    return@forEach
                }
                val activeTouch = pending[leg.key]
                if (activeTouch != null && index == activeTouch.touchIndex + 1) {
                    val confirmed = if (leg.direction == Direction.BULLISH) {
                        candles[index].close > activeTouch.touchExtreme
                    } else {
                        candles[index].close < activeTouch.touchExtreme
                    }
                    pending.remove(leg.key)
                    if (confirmed) {
                        // Keep all confirmed opposing pivots, including older levels that
                        // may still obstruct the target path. A later close through a level
                        // invalidates it; age alone does not make structure stale.
                        // The active maps are maintained incrementally as closes break
                        // old levels; no historical rescan is needed at each signal.
                        val obstacleLevels = if (leg.direction == Direction.BULLISH) {
                            activeHighs.values.map { it.price }
                        } else {
                            activeLows.values.map { it.price }
                        }
                        results += FibonacciSetup(
                            signalIndex = index,
                            direction = leg.direction,
                            impulseStartIndex = leg.startIndex,
                            impulseEndIndex = leg.endIndex,
                            touchIndex = activeTouch.touchIndex,
                            confirmationIndex = index,
                            retracement = activeTouch.retracement,
                            stopPrice = stop,
                            targetR = config.targetR,
                            obstacleLevels = obstacleLevels,
                            obstacleAssessmentAvailable = obstacleLevels.isNotEmpty()
                        )
                        pending.remove(leg.key)
                        consumed += leg.key
                        return@forEach
                    }
                    // Failed next-bar confirmation invalidates this touch. The current
                    // candle may still independently qualify as a fresh touch.
                }

                val candle = candles[index]
                val stillBeforeStop = if (leg.direction == Direction.BULLISH) {
                    candle.low > stop
                } else {
                    candle.high < stop
                }
                val touchedLevels = if (stillBeforeStop) {
                    levels.filter { retracement ->
                        val levelPrice = if (leg.direction == Direction.BULLISH) {
                            leg.endPrice - leg.distance * retracement
                        } else {
                            leg.endPrice + leg.distance * retracement
                        }
                        candle.low <= levelPrice && candle.high >= levelPrice
                    }
                } else emptyList()
                // OHLC cannot reveal intrabar order when one candle spans multiple
                // enabled Fibonacci levels; reject this ambiguous touch.
                if (touchedLevels.size == 1) {
                    pending[leg.key] = PendingTouch(
                        leg, index,
                        if (leg.direction == Direction.BULLISH) candle.high else candle.low,
                        touchedLevels.single()
                    )
                }
            }
        }
        val uniqueByLeg = results.distinctBy {
            "${it.direction}:${it.impulseStartIndex}:${it.impulseEndIndex}"
        }
        // Never choose between simultaneous or conflicting setups on the same M5 close.
        return uniqueByLeg.groupBy { it.signalIndex }.values
            .filter { it.size == 1 }
            .map { it.single() }
    }

    fun toTradeProposal(setup: FibonacciSetup): TradeProposal =
        TradeProposal(
            signalIndex = setup.signalIndex,
            direction = setup.direction,
            stopPrice = setup.stopPrice,
            targetPrice = Double.NaN,
            targetRMultiple = setup.targetR,
            blockingLevels = setup.obstacleLevels,
            obstacleAssessmentAvailable = setup.obstacleAssessmentAvailable
        )
}
