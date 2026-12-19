package com.moji.xauusd.backtest

import com.moji.xauusd.market.Candle
import com.moji.xauusd.market.Direction
import org.junit.Assert.*
import org.junit.Test

class FibonacciRetracementStrategyTest {
    private fun series(rows: List<DoubleArray>): List<Candle> =
        rows.mapIndexed { i, row ->
            Candle(1_800_000_000_000L + i * 300_000L, row[0], row[1], row[2], row[3])
        }

    @Test fun bullishSetupRequiresConfirmedFiveBarSwingTouchAndLaterCloseAboveTouchHigh() {
        val closes = mutableListOf<DoubleArray>()
        // Establish a five-left/five-right swing low.
        closes += listOf(
            doubleArrayOf(105.0,106.0,104.0,105.0),
            doubleArrayOf(103.0,104.0,102.0,103.0),
            doubleArrayOf(101.0,102.0,100.0,101.0),
            doubleArrayOf(99.0,100.0,98.0,99.0),
            doubleArrayOf(97.0,98.0,96.0,97.0),
            doubleArrayOf(95.0,96.0,94.0,95.0),
            doubleArrayOf(97.0,98.0,96.0,97.0),
            doubleArrayOf(99.0,100.0,98.0,99.0),
            doubleArrayOf(101.0,102.0,100.0,101.0),
            doubleArrayOf(103.0,104.0,102.0,103.0),
            doubleArrayOf(105.0,106.0,104.0,105.0)
        )
        // Swing high at index 16, confirmed only after five right-side bars.
        closes += listOf(
            doubleArrayOf(108.0,109.0,107.0,108.0),
            doubleArrayOf(111.0,112.0,110.0,111.0),
            doubleArrayOf(114.0,115.0,113.0,114.0),
            doubleArrayOf(117.0,118.0,116.0,117.0),
            doubleArrayOf(120.0,121.0,119.0,120.0),
            doubleArrayOf(118.0,119.0,117.0,118.0),
            doubleArrayOf(116.0,117.0,115.0,116.0),
            doubleArrayOf(114.0,115.0,113.0,114.0),
            doubleArrayOf(112.0,113.0,111.0,112.0),
            doubleArrayOf(110.0,110.5,109.0,110.0),
            // 50% retracement of 94 -> 120 is 107; touch bar remains above stop.
            doubleArrayOf(108.0,109.0,106.5,107.5),
            // Confirmation must close above the touch candle high (109).
            doubleArrayOf(109.5,112.0,109.0,111.0),
            doubleArrayOf(111.0,113.0,110.0,112.0)
        )
        val result = FibonacciRetracementStrategy.generate(series(closes), minimumTickSize = 0.01)
        assertEquals(1, result.size)
        val setup = result.single()
        assertEquals(Direction.BULLISH, setup.direction)
        assertEquals(0.50, setup.retracement, 0.000001)
        assertEquals(21, setup.touchIndex)
        assertEquals(22, setup.signalIndex)
        assertEquals(93.99, setup.stopPrice, 0.000001)
        assertEquals(2.0, setup.targetR, 0.000001)
    }

    @Test fun noSetupWhenTouchIsNeverFollowedByCloseBeyondTouchExtreme() {
        val rows = (0..60).map { i ->
            val close = when {
                i < 10 -> 110.0 - i
                i < 22 -> 100.0 + (i - 10) * 2.0
                else -> 122.0 - (i - 22) * 0.8
            }
            doubleArrayOf(close, close + 0.5, close - 0.5, close)
        }
        assertTrue(FibonacciRetracementStrategy.generate(series(rows), minimumTickSize = 0.01).isEmpty())
    }

    @Test fun bearishSetupMirrorsBullishConfirmationRules() {
        val bullishRows = mutableListOf<DoubleArray>()
        bullishRows += listOf(
            doubleArrayOf(105.0,106.0,104.0,105.0),
            doubleArrayOf(103.0,104.0,102.0,103.0),
            doubleArrayOf(101.0,102.0,100.0,101.0),
            doubleArrayOf(99.0,100.0,98.0,99.0),
            doubleArrayOf(97.0,98.0,96.0,97.0),
            doubleArrayOf(95.0,96.0,94.0,95.0),
            doubleArrayOf(97.0,98.0,96.0,97.0),
            doubleArrayOf(99.0,100.0,98.0,99.0),
            doubleArrayOf(101.0,102.0,100.0,101.0),
            doubleArrayOf(103.0,104.0,102.0,103.0),
            doubleArrayOf(105.0,106.0,104.0,105.0),
            doubleArrayOf(108.0,109.0,107.0,108.0),
            doubleArrayOf(111.0,112.0,110.0,111.0),
            doubleArrayOf(114.0,115.0,113.0,114.0),
            doubleArrayOf(117.0,118.0,116.0,117.0),
            doubleArrayOf(120.0,121.0,119.0,120.0),
            doubleArrayOf(118.0,119.0,117.0,118.0),
            doubleArrayOf(116.0,117.0,115.0,116.0),
            doubleArrayOf(114.0,115.0,113.0,114.0),
            doubleArrayOf(112.0,113.0,111.0,112.0),
            doubleArrayOf(110.0,111.0,109.0,110.0),
            doubleArrayOf(108.0,109.0,106.5,107.5),
            doubleArrayOf(109.5,112.0,109.0,111.0),
            doubleArrayOf(111.0,113.0,110.0,112.0)
        )
        val bearishRows = bullishRows.map { row ->
            doubleArrayOf(300.0-row[0], 300.0-row[2], 300.0-row[1], 300.0-row[3])
        }
        val result = FibonacciRetracementStrategy.generate(series(bearishRows), minimumTickSize = 0.01).single()
        assertEquals(Direction.BEARISH, result.direction)
        assertEquals(0.50, result.retracement, 0.000001)
        assertEquals(206.01, result.stopPrice, 0.000001)
        assertEquals(22, result.signalIndex)
    }

    @Test fun configRejectsDuplicateOrOutOfRangeRetracements() {
        assertFalse(FibonacciStrategyConfig(retracementLevels = listOf(0.5, 0.5)).isValid())
        assertFalse(FibonacciStrategyConfig(retracementLevels = listOf(1.0)).isValid())
        assertTrue(FibonacciStrategyConfig().isValid())
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesUnknownOrInvalidMinimumTickSize() {
        FibonacciRetracementStrategy.generate(emptyList(), minimumTickSize = Double.NaN)
    }

    @Test fun setupCreatesNextBarEntryProposalWithDynamicTwoRTarget() {
        val setup = FibonacciSetup(10, Direction.BULLISH, 2, 8, 9, 10, 0.5, 100.0, 2.0, listOf(120.0), true)
        val proposal = FibonacciRetracementStrategy.toTradeProposal(setup)
        assertEquals(10, proposal.signalIndex)
        assertTrue(proposal.targetPrice.isNaN())
        assertEquals(2.0, proposal.targetRMultiple!!, 0.0)
    }
}
