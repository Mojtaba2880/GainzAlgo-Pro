package com.moji.xauusd.backtest

import org.junit.Assert.*
import org.junit.Test

class WalkForwardPlannerTest {
    @Test fun testWindowsAlwaysFollowTrainingAndDoNotOverlap() {
        val folds = WalkForwardPlanner.plan(totalBars = 1000, trainBars = 500, testBars = 100, stepBars = 100)
        assertEquals(5, folds.size)
        folds.forEach {
            assertEquals(it.trainEndExclusive, it.testStartInclusive)
            assertTrue(it.testEndExclusive <= 1000)
        }
        assertTrue(folds.zipWithNext().all { (a, b) -> b.testStartInclusive >= a.testEndExclusive })
    }

    @Test fun insufficientHistoryReturnsNoFolds() {
        assertTrue(WalkForwardPlanner.plan(totalBars = 100, trainBars = 80, testBars = 30).isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOverlappingTestWindows() {
        WalkForwardPlanner.plan(totalBars = 1000, trainBars = 500, testBars = 100, stepBars = 50)
    }
}
