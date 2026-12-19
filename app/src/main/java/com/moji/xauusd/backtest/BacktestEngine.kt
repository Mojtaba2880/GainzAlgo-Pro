package com.moji.xauusd.backtest

import com.moji.xauusd.market.Candle
import com.moji.xauusd.market.Direction

data class TradeProposal(
    val signalIndex: Int,
    val direction: Direction,
    val stopPrice: Double,
    val targetPrice: Double,
    val targetRMultiple: Double? = null,
    val blockingLevels: List<Double> = emptyList(),
    val obstacleAssessmentAvailable: Boolean = true
)

data class ExecutionCosts(
    val spreadPrice: Double,
    val slippagePricePerSide: Double,
    val commissionPriceEquivalentPerUnit: Double,
    val swapPriceEquivalentPerUnitBySignalIndex: Map<Int, Double>
) {
    fun isValid() =
        listOf(spreadPrice, slippagePricePerSide, commissionPriceEquivalentPerUnit).all { it.isFinite() && it >= 0.0 } &&
            swapPriceEquivalentPerUnitBySignalIndex.values.all { it.isFinite() }
}

enum class TradeOutcome { WIN, LOSS, TIMEOUT, OPEN_AT_DATA_END, INVALID }

data class BacktestTrade(
    val signalIndex: Int,
    val entryIndex: Int,
    val exitIndex: Int,
    val direction: Direction,
    val entryPrice: Double,
    val exitPrice: Double,
    val outcome: TradeOutcome,
    val netR: Double
)

data class BacktestMetrics(
    val trades: Int,
    val wins: Int,
    val losses: Int,
    val winRate: Double?,
    val expectancyR: Double?,
    val profitFactor: Double?,
    val maxDrawdownR: Double?,
    val maxConsecutiveLosses: Int,
    val tradesDetail: List<BacktestTrade>,
    val rightCensoredTrades: Int = 0
)

/**
 * Generic, non-optimizing OHLC execution simulator.
 * Signals are created at candle close and can only enter at the following candle open.
 * If stop and target are both touched in one bar, stop is assumed first (pessimistic).
 * Spread, slippage, commission and per-trade swap are explicit; no execution cost is silently guessed.
 * The default holding horizon is unlimited. Positions still open when source data ends are
 * right-censored and excluded from realized closed-trade statistics.
 */
object BacktestEngine {
    fun run(
        candles: List<Candle>,
        proposals: List<TradeProposal>,
        costs: ExecutionCosts,
        maxHoldingBars: Int = Int.MAX_VALUE
    ): BacktestMetrics {
        require(costs.isValid()) { "Spread, slippage and commission must be non-negative; per-trade swap must be finite." }
        require(maxHoldingBars >= 1)
        require(candles.size >= 3)
        require(candles.all { it.isValid() })
        require(candles.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis })
        require(proposals.map { it.signalIndex }.distinct().size == proposals.size)

        val ordered = proposals.sortedBy { it.signalIndex }
        require(ordered.all { it.signalIndex in 0 until candles.lastIndex })
        require(ordered.all { it.direction != Direction.NEUTRAL })
        require(ordered.all { proposal ->
            (proposal.targetRMultiple == null || proposal.targetRMultiple.isFinite() && proposal.targetRMultiple > 0.0) &&
                proposal.blockingLevels.all { it.isFinite() && it > 0.0 }
        }) { "A dynamic target R multiple and all blocking levels must be finite and positive." }
        require(ordered.all { it.signalIndex in costs.swapPriceEquivalentPerUnitBySignalIndex }) {
            "A per-trade swap amount is required for every signal index."
        }
        val details = mutableListOf<BacktestTrade>()
        var availableFrom = 1

        for (proposal in ordered) {
            val entryIndex = proposal.signalIndex + 1
            if (entryIndex < availableFrom || entryIndex >= candles.size) continue
            val entry = candles[entryIndex].open
            val stopDistance = when (proposal.direction) {
                Direction.BULLISH -> entry - proposal.stopPrice
                Direction.BEARISH -> proposal.stopPrice - entry
                Direction.NEUTRAL -> 0.0
            }
            val resolvedTarget = proposal.targetRMultiple?.let { multiple ->
                entry + (if (proposal.direction == Direction.BULLISH) 1.0 else -1.0) * stopDistance * multiple
            } ?: proposal.targetPrice
            val rewardDistance = when (proposal.direction) {
                Direction.BULLISH -> resolvedTarget - entry
                Direction.BEARISH -> entry - resolvedTarget
                Direction.NEUTRAL -> 0.0
            }
            val obstacleInPath = proposal.blockingLevels.any { level ->
                if (proposal.direction == Direction.BULLISH) level > entry && level < resolvedTarget
                else level < entry && level > resolvedTarget
            }
            if (!proposal.obstacleAssessmentAvailable || obstacleInPath ||
                !stopDistance.isFinite() || !resolvedTarget.isFinite() || !rewardDistance.isFinite() ||
                stopDistance <= 0.0 || rewardDistance <= 0.0
            ) {
                details += BacktestTrade(proposal.signalIndex, entryIndex, entryIndex, proposal.direction, entry, entry,
                    TradeOutcome.INVALID, 0.0)
                continue
            }

            val cost = costs.spreadPrice + 2.0 * costs.slippagePricePerSide + costs.commissionPriceEquivalentPerUnit + costs.swapPriceEquivalentPerUnitBySignalIndex.getValue(proposal.signalIndex)
            val risk = stopDistance + cost
            if (!risk.isFinite() || risk <= 0.0) {
                details += BacktestTrade(proposal.signalIndex, entryIndex, entryIndex, proposal.direction, entry, entry,
                    TradeOutcome.INVALID, 0.0)
                continue
            }
            val horizonLastIndex = entryIndex.toLong() + maxHoldingBars.toLong() - 1L
            val horizonReached = horizonLastIndex <= candles.lastIndex.toLong()
            val lastIndex = minOf(candles.lastIndex.toLong(), horizonLastIndex).toInt()
            var exitIndex = lastIndex
            var exitPrice = candles[lastIndex].close
            var outcome = TradeOutcome.TIMEOUT

            for (i in entryIndex..lastIndex) {
                val bar = candles[i]
                val stopHit = if (proposal.direction == Direction.BULLISH) bar.low <= proposal.stopPrice else bar.high >= proposal.stopPrice
                val targetHit = if (proposal.direction == Direction.BULLISH) bar.high >= resolvedTarget else bar.low <= resolvedTarget
                if (stopHit) {
                    exitIndex = i
                    // A gap through the stop receives the worse opening price.
                    exitPrice = if (proposal.direction == Direction.BULLISH) minOf(proposal.stopPrice, bar.open) else maxOf(proposal.stopPrice, bar.open)
                    outcome = TradeOutcome.LOSS
                    break
                }
                if (targetHit) {
                    exitIndex = i
                    exitPrice = resolvedTarget
                    outcome = TradeOutcome.WIN
                    break
                }
            }

            if (outcome == TradeOutcome.TIMEOUT && !horizonReached) {
                // No SL/TP or explicit time exit was observed before the available data ended.
                // The final close is not an executable exit and must not enter R statistics.
                details += BacktestTrade(
                    proposal.signalIndex, entryIndex, lastIndex, proposal.direction,
                    entry, Double.NaN, TradeOutcome.OPEN_AT_DATA_END, Double.NaN
                )
                availableFrom = lastIndex + 1
                continue
            }

            val signedGross = if (proposal.direction == Direction.BULLISH) exitPrice - entry else entry - exitPrice
            val netR = (signedGross - cost) / risk
            val normalizedOutcome = when {
                netR > 0.0 -> TradeOutcome.WIN
                netR < 0.0 -> TradeOutcome.LOSS
                else -> TradeOutcome.TIMEOUT
            }
            details += BacktestTrade(proposal.signalIndex, entryIndex, exitIndex, proposal.direction, entry, exitPrice, normalizedOutcome, netR)
            availableFrom = exitIndex + 1
        }
        return metrics(details)
    }

    private fun metrics(trades: List<BacktestTrade>): BacktestMetrics {
        val rightCensoredTrades = trades.count { it.outcome == TradeOutcome.OPEN_AT_DATA_END }
        val validTrades = trades.filter {
            it.outcome != TradeOutcome.INVALID && it.outcome != TradeOutcome.OPEN_AT_DATA_END
        }
        if (validTrades.isEmpty()) {
            return BacktestMetrics(0, 0, 0, null, null, null, null, 0, trades, rightCensoredTrades)
        }
        val wins = validTrades.count { it.netR > 0.0 }
        val losses = validTrades.count { it.netR < 0.0 }
        val grossProfit = validTrades.filter { it.netR > 0.0 }.sumOf { it.netR }
        val grossLoss = -validTrades.filter { it.netR < 0.0 }.sumOf { it.netR }
        var equity = 0.0
        var peak = 0.0
        var maxDrawdown = 0.0
        var currentLossStreak = 0
        var maxLossStreak = 0
        validTrades.forEach {
            equity += it.netR
            peak = maxOf(peak, equity)
            maxDrawdown = maxOf(maxDrawdown, peak - equity)
            currentLossStreak = if (it.netR < 0.0) currentLossStreak + 1 else 0
            maxLossStreak = maxOf(maxLossStreak, currentLossStreak)
        }
        return BacktestMetrics(
            validTrades.size, wins, losses, wins.toDouble() / validTrades.size,
            validTrades.sumOf { it.netR } / validTrades.size,
            if (grossLoss > 0.0) grossProfit / grossLoss else null,
            maxDrawdown, maxLossStreak, trades, rightCensoredTrades
        )
    }
}
