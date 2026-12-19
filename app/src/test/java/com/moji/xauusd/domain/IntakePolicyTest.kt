package com.moji.xauusd.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntakePolicyTest {
    private fun record(tf: Timeframe) = ChartImageRecord(
        timeframe = tf,
        relativePath = "${tf.name}.image",
        sha256 = "a".repeat(64),
        widthPx = 1600,
        heightPx = 900,
        savedAtEpochMs = 1L,
        horizontalLayout = true,
        resolutionAdequate = true
    )

    @Test fun h1RequiresH4() {
        assertFalse(IntakePolicy.canAdd(Timeframe.H1, emptyMap()))
        assertTrue(IntakePolicy.canAdd(Timeframe.H1, mapOf(Timeframe.H4 to record(Timeframe.H4))))
    }

    @Test fun m5RequiresM15() {
        val beforeM15 = mapOf(Timeframe.H4 to record(Timeframe.H4), Timeframe.H1 to record(Timeframe.H1))
        assertFalse(IntakePolicy.canAdd(Timeframe.M5, beforeM15))
        assertTrue(IntakePolicy.canAdd(Timeframe.M5, beforeM15 + (Timeframe.M15 to record(Timeframe.M15))))
    }

    @Test fun dailyChartIsOptional() {
        assertTrue(IntakePolicy.canAdd(Timeframe.H4, emptyMap()))
        assertTrue(IntakePolicy.canAdd(Timeframe.D1, emptyMap()))
        val h4 = mapOf(Timeframe.H4 to record(Timeframe.H4))
        assertFalse(IntakePolicy.canAdd(Timeframe.D1, h4))
    }

    @Test fun replacingDailyChartInvalidatesAllDownstreamAnalysisTimeframes() {
        val existing = setOf(Timeframe.D1, Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        assertEquals(setOf(Timeframe.D1), IntakePolicy.retainedTimeframesAfterSave(Timeframe.D1, existing))
    }

    @Test fun replacingHigherTimeframeStillInvalidatesOnlyDownstreamCharts() { 
        val existing = setOf(Timeframe.D1, Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)
        assertEquals(setOf(Timeframe.D1, Timeframe.H4), IntakePolicy.retainedTimeframesAfterSave(Timeframe.H4, existing))
    }

    @Test fun nextRequiredUsesTheConfiguredSequence() {
        assertTrue(IntakePolicy.nextRequired(emptyMap()) == Timeframe.H4)
        val records = mapOf(Timeframe.H4 to record(Timeframe.H4), Timeframe.H1 to record(Timeframe.H1))
        assertTrue(IntakePolicy.nextRequired(records) == Timeframe.M15)
        assertNull(IntakePolicy.nextRequired(Timeframe.entries.filter { it.required }.associateWith(::record)))
    }
}
