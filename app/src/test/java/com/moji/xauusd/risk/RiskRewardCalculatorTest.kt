package com.moji.xauusd.risk

import com.moji.xauusd.market.Direction
import org.junit.Assert.*
import org.junit.Test

class RiskRewardCalculatorTest {
    @Test fun computesNetTargetsAndCostAdjustedBreakEven() {
        val plan = RiskRewardCalculator.calculate(
            RiskRewardInput(Direction.BULLISH, 100.0, 98.0, 104.0, 106.0, 0.2, 0.1, 0.1, 0.0, 1.0, 0.5)
        )
        assertTrue(plan.valid)
        assertEquals(2.0, plan.stopDistance, 0.000001)
        assertEquals(0.5, plan.totalRoundTripCost, 0.000001)
        assertEquals(100.5, plan.netBreakEvenStopPrice, 0.000001)
        assertEquals(102.0, plan.riskFreeTriggerPrice, 0.000001)
        assertTrue(plan.target2R > plan.target1R)
    }

    @Test fun rejectsWrongSideStopsAndTargets() {
        val plan = RiskRewardCalculator.calculate(
            RiskRewardInput(Direction.BEARISH, 100.0, 99.0, 102.0, 103.0, 0.1, 0.1, 0.0, 0.0, 1.0, 0.5)
        )
        assertFalse(plan.valid)
        assertTrue(plan.errors.isNotEmpty())
    }
}
