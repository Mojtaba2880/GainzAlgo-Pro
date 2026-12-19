package com.moji.xauusd.backtest

data class WalkForwardFold(
    val foldNumber: Int,
    val trainStartInclusive: Int,
    val trainEndExclusive: Int,
    val testStartInclusive: Int,
    val testEndExclusive: Int
)

object WalkForwardPlanner {
    /**
     * Chronological rolling-origin split. Every test window starts after its training window;
     * test windows never overlap, preventing accidental reuse of the same OOS bars.
     */
    fun plan(totalBars: Int, trainBars: Int, testBars: Int, stepBars: Int = testBars): List<WalkForwardFold> {
        require(totalBars > 0)
        require(trainBars > 0 && testBars > 0 && stepBars >= testBars)
        val folds = mutableListOf<WalkForwardFold>()
        var trainStart = 0
        var fold = 1
        while (trainStart + trainBars + testBars <= totalBars) {
            val trainEnd = trainStart + trainBars
            val testEnd = trainEnd + testBars
            folds += WalkForwardFold(fold, trainStart, trainEnd, trainEnd, testEnd)
            trainStart += stepBars
            fold++
        }
        return folds
    }
}
