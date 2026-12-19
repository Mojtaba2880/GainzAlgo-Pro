package com.moji.xauusd.backtest

import com.moji.xauusd.market.Candle
import com.moji.xauusd.market.Direction
import org.junit.Assert.*
import org.junit.Test

class BacktestEngineTest {
    private fun bars(vararg values: Double) = values.mapIndexed { i, close ->
        Candle(i * 300_000L + 1, close, close + 1.0, close - 1.0, close)
    }
    private val costs = ExecutionCosts(0.2, 0.1, 0.0, mapOf(0 to 0.0))

    @Test fun signalEntersOnlyOnFollowingBarAndCountsTarget() {
        val result = BacktestEngine.run(
            bars(100.0, 100.0, 101.0, 102.0),
            listOf(TradeProposal(0, Direction.BULLISH, 98.0, 102.0)), costs
        )
        assertEquals(1, result.trades)
        assertEquals(1, result.wins)
        assertEquals(1, result.tradesDetail.single().entryIndex)
    }

    @Test fun sameBarStopAndTargetUsesPessimisticStopFirst() {
        val result = BacktestEngine.run(
            bars(100.0, 100.0, 100.0, 100.0),
            listOf(TradeProposal(0, Direction.BULLISH, 99.0, 101.0)), costs
        )
        assertEquals(1, result.losses)
        assertEquals(TradeOutcome.LOSS, result.tradesDetail.single().outcome)
    }

    @Test fun invalidRiskRewardProposalIsNotCountedAsAValidTrade() {
        val result = BacktestEngine.run(
            bars(100.0, 100.0, 100.0),
            listOf(TradeProposal(0, Direction.BULLISH, 101.0, 102.0)), costs
        )
        assertEquals(0, result.trades)
        assertEquals(0, result.wins)
        assertEquals(TradeOutcome.INVALID, result.tradesDetail.single().outcome)
    }

    @Test fun targetHitCanStillBeNetLossAfterExplicitCosts() {
        val result = BacktestEngine.run(
            bars(100.0, 100.0, 100.0),
            listOf(TradeProposal(0, Direction.BULLISH, 90.0, 101.0)),
            ExecutionCosts(2.0, 0.0, 0.0, mapOf(0 to 0.0))
        )
        assertEquals(TradeOutcome.LOSS, result.tradesDetail.single().outcome)
        assertEquals(1, result.losses)
    }

    @Test fun requiresSwapCostPerSignalIndex() {
        val missingSwap = ExecutionCosts(0.2, 0.1, 0.0, emptyMap())
        try {
            BacktestEngine.run(
                bars(100.0, 100.0, 101.0),
                listOf(TradeProposal(0, Direction.BULLISH, 98.0, 102.0)),
                missingSwap
            )
            fail("Expected missing per-trade swap to be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected: swap varies with the actual holding period.
        }
    }

    @Test fun dynamicTwoRTargetUsesActualNextBarOpen() {
        val candles = listOf(
            Candle(1, 100.0, 101.0, 99.0, 100.0),
            Candle(300_001, 101.0, 104.0, 100.5, 103.0),
            Candle(600_001, 103.0, 105.5, 102.0, 105.0)
        )
        val result = BacktestEngine.run(
            candles,
            listOf(TradeProposal(0, Direction.BULLISH, 99.0, Double.NaN, targetRMultiple = 2.0)),
            ExecutionCosts(0.0, 0.0, 0.0, mapOf(0 to 0.0))
        )
        assertEquals(1, result.wins)
        assertEquals(105.0, result.tradesDetail.single().exitPrice, 0.000001)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPositiveDynamicTargetMultiple() {
        BacktestEngine.run(
            bars(100.0, 100.0, 101.0),
            listOf(TradeProposal(0, Direction.BULLISH, 98.0, Double.NaN, targetRMultiple = 0.0)),
            costs
        )
    }

    @Test fun priorResistanceInsideTwoRPathInvalidatesProposal() {
        val result = BacktestEngine.run(
            bars(100.0, 101.0, 102.0, 103.0, 104.0),
            listOf(TradeProposal(
                signalIndex = 0,
                direction = Direction.BULLISH,
                stopPrice = 99.0,
                targetPrice = Double.NaN,
                targetRMultiple = 2.0,
                blockingLevels = listOf(103.0),
                obstacleAssessmentAvailable = true
            )),
            ExecutionCosts(0.0, 0.0, 0.0, mapOf(0 to 0.0))
        )
        assertEquals(0, result.trades)
        assertEquals(TradeOutcome.INVALID, result.tradesDetail.single().outcome)
    }

    @Test fun missingObstacleAssessmentFailsClosed() {
        val result = BacktestEngine.run(
            bars(100.0, 101.0, 102.0),
            listOf(TradeProposal(
                signalIndex = 0,
                direction = Direction.BULLISH,
                stopPrice = 99.0,
                targetPrice = Double.NaN,
                targetRMultiple = 2.0,
                obstacleAssessmentAvailable = false
            )),
            ExecutionCosts(0.0, 0.0, 0.0, mapOf(0 to 0.0))
        )
        assertEquals(TradeOutcome.INVALID, result.tradesDetail.single().outcome)
    }

    @Test fun openTradeAtDataEndIsRightCensoredAndExcludedFromClosedMetrics() {
        val noExitBars = bars(100.0, 101.0, 102.0, 103.0)
        val result = BacktestEngine.run(
            noExitBars,
            listOf(TradeProposal(0, Direction.BULLISH, 90.0, 120.0)),
            ExecutionCosts(0.0, 0.0, 0.0, mapOf(0 to 0.0))
        )
        assertEquals(0, result.trades)
        assertEquals(0, result.wins)
        assertEquals(1, result.rightCensoredTrades)
        assertEquals(TradeOutcome.OPEN_AT_DATA_END, result.tradesDetail.single().outcome)
        assertTrue(result.tradesDetail.single().exitPrice.isNaN())
        assertTrue(result.tradesDetail.single().netR.isNaN())
    }

    @Test fun explicitlyConfiguredHoldingHorizonProducesTimeoutEvenAtDataEnd() {
        val result = BacktestEngine.run(
            bars(100.0, 101.0, 101.0),
            listOf(TradeProposal(0, Direction.BULLISH, 90.0, 120.0)),
            ExecutionCosts(0.0, 0.0, 0.0, mapOf(0 to 0.0)),
            maxHoldingBars = 2
        )
        assertEquals(1, result.trades)
        assertEquals(0, result.rightCensoredTrades)
        assertEquals(TradeOutcome.TIMEOUT, result.tradesDetail.single().outcome)
        assertEquals(0.0, result.tradesDetail.single().netR, 0.0)
    }

    @Test fun explicitHoldingHorizonCanExpireBeforeDataEnds() {
        val result = BacktestEngine.run(
            bars(100.0, 101.0, 102.0, 103.0),
            listOf(TradeProposal(0, Direction.BULLISH, 90.0, 120.0)),
            ExecutionCosts(0.0, 0.0, 0.0, mapOf(0 to 0.0)),
            maxHoldingBars = 1
        )
        assertEquals(1, result.trades)
        assertEquals(0, result.rightCensoredTrades)
        assertEquals(TradeOutcome.TIMEOUT, result.tradesDetail.single().outcome)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesUnspecifiedOrInvalidCosts() {
        BacktestEngine.run(bars(100.0, 100.0, 100.0), emptyList(), ExecutionCosts(-1.0, 0.0, 0.0, emptyMap()))
    }
}
