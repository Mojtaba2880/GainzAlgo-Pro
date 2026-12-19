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

    private fun bullishFixture() = listOf(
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
        // Does not reach the 38.2% level; the next bar reaches 50%.
        doubleArrayOf(110.0,110.5,109.0,110.0),
        doubleArrayOf(108.0,109.0,106.5,107.5),
        doubleArrayOf(109.5,112.0,109.0,111.0),
        doubleArrayOf(111.0,113.0,110.0,112.0)
    )

    @Test fun bullishSetupRequiresConfirmedFiveBarSwingTouchAndLaterCloseAboveTouchHigh() {
        val result = FibonacciRetracementStrategy.generate(
            series(bullishFixture()), minimumTickSize = 0.01
        )
        assertEquals(1, result.size)
        val setup = result.single()
        assertEquals(Direction.BULLISH, setup.direction)
        assertEquals(0.50, setup.retracement, 0.000001)
        assertEquals(21, setup.touchIndex)
        assertEquals(22, setup.signalIndex)
        assertEquals(93.99, setup.stopPrice, 0.000001)
        assertEquals(2.0, setup.targetR, 0.000001)
        assertTrue(setup.obstacleAssessmentAvailable)
        assertTrue(setup.obstacleLevels.any { kotlin.math.abs(it - 121.0) < 0.000001 })
    }

    @Test fun keepsPreImpulseConfirmedResistanceWhileItRemainsUnbroken() {
        val prelude = listOf(
            doubleArrayOf(110.0,111.0,109.0,110.0),
            doubleArrayOf(114.0,115.0,113.0,114.0),
            doubleArrayOf(118.0,119.0,117.0,118.0),
            doubleArrayOf(122.0,123.0,121.0,122.0),
            doubleArrayOf(126.0,127.0,125.0,126.0),
            doubleArrayOf(129.0,132.0,128.0,130.0),
            doubleArrayOf(125.0,128.0,123.0,125.0),
            doubleArrayOf(120.0,123.0,118.0,120.0),
            doubleArrayOf(115.0,118.0,113.0,115.0),
            doubleArrayOf(110.0,113.0,108.0,110.0),
            doubleArrayOf(105.0,108.0,103.0,105.0),
            doubleArrayOf(100.0,103.0,98.0,100.0)
        )
        val result = FibonacciRetracementStrategy.generate(
            series(prelude + bullishFixture()), minimumTickSize = 0.01
        )

        assertTrue(
            result.any { setup ->
                setup.direction == Direction.BULLISH &&
                    setup.obstacleLevels.any { kotlin.math.abs(it - 132.0) < 0.000001 }
            }
        )
    }

    @Test fun bearishSetupMirrorsBullishConfirmationRules() {
        val bearishRows = bullishFixture().map { row ->
            doubleArrayOf(300.0-row[0], 300.0-row[2], 300.0-row[1], 300.0-row[3])
        }
        val result = FibonacciRetracementStrategy.generate(
            series(bearishRows), minimumTickSize = 0.01
        ).single()
        assertEquals(Direction.BEARISH, result.direction)
        assertEquals(0.50, result.retracement, 0.000001)
        assertEquals(206.01, result.stopPrice, 0.000001)
        assertEquals(22, result.signalIndex)
    }

    @Test fun aSwingStopBreachBeforeTheFibTouchInvalidatesTheWholeImpulse() {
        val rows = bullishFixture().toMutableList()
        rows[20] = doubleArrayOf(100.0,105.0,93.5,100.0)
        assertTrue(
            FibonacciRetracementStrategy.generate(series(rows), minimumTickSize = 0.01).isEmpty()
        )
    }

    @Test fun aSwingStopBreachDuringRightSidePivotConfirmationInvalidatesTheImpulse() {
        val rows = bullishFixture().toMutableList()
        rows[18] = doubleArrayOf(114.0,115.0,93.5,114.0)
        assertTrue(
            FibonacciRetracementStrategy.generate(series(rows), minimumTickSize = 0.01).isEmpty()
        )
    }

    @Test fun aSingleCandleTouchingMultipleFibLevelsIsRejectedAsAmbiguous() {
        val rows = bullishFixture().take(21).toMutableList().apply {
            add(doubleArrayOf(108.0,112.0,106.5,107.5))
            add(doubleArrayOf(112.0,114.0,111.0,113.0))
            add(doubleArrayOf(113.0,114.0,112.0,113.0))
        }
        assertTrue(FibonacciRetracementStrategy.generate(series(rows), minimumTickSize = 0.01).isEmpty())
    }

    @Test fun confirmationMustBeTheImmediatelyFollowingCandle() {
        val rows = bullishFixture().take(21).toMutableList().apply {
            add(doubleArrayOf(108.0,109.0,106.5,107.5))
            add(doubleArrayOf(100.0,102.0,99.0,100.0))
            add(doubleArrayOf(108.0,111.0,107.0,110.0))
        }
        assertTrue(FibonacciRetracementStrategy.generate(series(rows), minimumTickSize = 0.01).isEmpty())
    }

    @Test fun noSetupWhenTouchIsNeverFollowedByCloseBeyondTouchExtreme() {
        val rows = bullishFixture().toMutableList()
        rows[22] = doubleArrayOf(108.0,108.5,106.0,107.0)
        rows[23] = doubleArrayOf(107.0,108.0,106.0,107.0)
        assertTrue(FibonacciRetracementStrategy.generate(series(rows), minimumTickSize = 0.01).isEmpty())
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
        val setup = FibonacciSetup(
            10, Direction.BULLISH, 2, 8, 9, 10, 0.5, 100.0, 2.0, listOf(120.0), true
        )
        val proposal = FibonacciRetracementStrategy.toTradeProposal(setup)
        assertEquals(10, proposal.signalIndex)
        assertTrue(proposal.targetPrice.isNaN())
        assertEquals(2.0, proposal.targetRMultiple!!, 0.0)
    }
}
