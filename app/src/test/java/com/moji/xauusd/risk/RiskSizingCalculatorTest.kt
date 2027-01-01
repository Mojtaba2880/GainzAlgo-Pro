package com.moji.xauusd.risk

import com.moji.xauusd.market.Direction
import org.junit.Assert.*
import org.junit.Test

class RiskSizingCalculatorTest {
    private fun input(
        direction: Direction = Direction.BULLISH,
        balance: Double = 10_000.0,
        riskPercent: Double = 1.0,
        entry: Double = 2400.0,
        stop: Double = 2390.0,
        spread: Double = 0.2,
        slippage: Double = 0.1,
        tickSize: Double = 0.1,
        tickValue: Double = 1.0,
        commission: Double = 2.0,
        swap: Double = 0.0,
        minLot: Double = 0.01,
        lotStep: Double = 0.01,
        maxLot: Double = 100.0
    ) = RiskSizingInput(
        direction, balance, riskPercent, entry, stop, spread, slippage,
        tickSize, tickValue, commission, swap, minLot, lotStep, maxLot
    )

    @Test fun roundsLotsDownAndNeverExceedsRiskBudget() {
        val plan = RiskSizingCalculator.calculate(input())
        assertTrue(plan.errors.joinToString(), plan.valid)
        assertEquals(100.0, plan.riskBudget, 1e-8)
        assertEquals(106.0, plan.riskPerLot, 1e-8)
        assertNotNull(plan.suggestedLotSize)
        assertEquals(0.94, plan.suggestedLotSize!!, 1e-8)
        assertTrue(plan.estimatedLossAtStop!! <= plan.riskBudget)
        assertTrue(plan.estimatedRiskPercent!! <= 1.0)
    }

    @Test fun includesSpreadSlippageCommissionAndSwapBuffer() {
        val base = RiskSizingCalculator.calculate(input(spread = 0.0, slippage = 0.0, commission = 0.0, swap = 0.0))
        val withCosts = RiskSizingCalculator.calculate(input(spread = 0.2, slippage = 0.1, commission = 2.0, swap = 1.0))
        assertTrue(base.valid && withCosts.valid)
        assertTrue(withCosts.riskPerLot > base.riskPerLot)
        assertTrue(withCosts.suggestedLotSize!! < base.suggestedLotSize!!)
    }

    @Test fun blocksWhenCalculatedSizeIsBelowBrokerMinimum() {
        val plan = RiskSizingCalculator.calculate(input(balance = 100.0, minLot = 0.1, lotStep = 0.1))
        assertFalse(plan.valid)
        assertNull(plan.suggestedLotSize)
        assertTrue(plan.errors.any { it.contains("حداقل لات") })
    }

    @Test fun capsAtBrokerMaximumAndReportsTheCap() {
        val plan = RiskSizingCalculator.calculate(input(balance = 1_000_000.0, maxLot = 0.5))
        assertTrue(plan.valid)
        assertTrue(plan.cappedByMaximumLot)
        assertEquals(0.5, plan.suggestedLotSize!!, 1e-9)
        assertTrue(plan.estimatedLossAtStop!! <= plan.riskBudget)
    }

    @Test fun rejectsWrongStopSideAndUnknownNeutralDirection() {
        val invalidBuy = RiskSizingCalculator.calculate(input(stop = 2401.0))
        val neutral = RiskSizingCalculator.calculate(input(direction = Direction.NEUTRAL))
        assertFalse(invalidBuy.valid)
        assertTrue(invalidBuy.errors.any { it.contains("خرید") })
        assertFalse(neutral.valid)
        assertTrue(neutral.errors.any { it.contains("جهت") })
    }

    @Test fun supportsSellSizing() {
        val plan = RiskSizingCalculator.calculate(input(direction = Direction.BEARISH, entry = 2400.0, stop = 2410.0))
        assertTrue(plan.errors.joinToString(), plan.valid)
        assertEquals(10.0, plan.stopDistancePrice, 1e-9)
    }

    @Test fun rejectsInvalidTickMetadataAndNegativeCosts() {
        val badTick = RiskSizingCalculator.calculate(input(tickValue = 0.0))
        val badCost = RiskSizingCalculator.calculate(input(spread = -0.1))
        assertFalse(badTick.valid)
        assertFalse(badCost.valid)
        assertTrue(badTick.errors.any { it.contains("ارزش تیک") })
        assertTrue(badCost.errors.any { it.contains("منفی") })
    }
}
