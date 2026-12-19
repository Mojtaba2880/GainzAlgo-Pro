package com.moji.xauusd.validation

import org.junit.Assert.*
import org.junit.Test

class DecisionValidationEngineTest {
    @Test fun neverIssuesSignalFromEmptyEvidence() {
        val result = DecisionValidationEngine.evaluate(
            DecisionEvidence(
                emptyMap(), emptyMap(), emptyMap(), null, emptyMap(), null, null, null,
                bullishScenarioEvaluated = false, bearishScenarioEvaluated = false,
                independentReviewPassed = false
            )
        )
        assertFalse(result.mayIssueSignal)
        assertTrue(result.reasons.size >= 8)
    }
}
