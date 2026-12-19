package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class EconomicNewsFilterTest {
    private val now = Instant.parse("2026-12-19T13:00:00Z").toEpochMilli()

    @Test fun blocksHighImpactUsdNewsWindow() {
        val event = EconomicEvent("1", now + 10 * 60_000L, "USD", "high", "CPI", "exact")
        val result = EconomicNewsFilter.evaluate(EconomicCalendarSnapshot(listOf(event), now, true), now)
        assertEquals(NewsFilterStatus.BLOCKED, result.status)
    }

    @Test fun missingCalendarNeverMeansClear() {
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(null, now).status)
    }

    @Test fun missingExactEventTimeNeverMeansClear() {
        val event = EconomicEvent("1", null, "USD", "high", "CPI", "exact")
        val snapshot = EconomicCalendarSnapshot(listOf(event), now, true)
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(snapshot, now).status)
    }

    @Test fun dateOnlyHighImpactUsdEventNeverMeansClear() {
        val event = EconomicEvent("1", now - 13 * 60 * 60_000L, "USD", "high", "CPI", "date")
        val snapshot = EconomicCalendarSnapshot(listOf(event), now, true)
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(snapshot, now).status)
    }

    @Test fun tentativeHighImpactUsdEventNeverMeansClear() {
        val event = EconomicEvent("1", now + 5 * 60_000L, "USD", "high", "Employment", "tentative")
        val snapshot = EconomicCalendarSnapshot(listOf(event), now, true)
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(snapshot, now).status)
    }

    @Test fun staleCalendarNeverMeansClear() {
        val snapshot = EconomicCalendarSnapshot(emptyList(), now - 10 * 60_000L, true)
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(snapshot, now).status)
    }

    @Test fun malformedVerifiedEventNeverMeansClear() {
        val malformed = EconomicEvent("1", now + 60_000L, "US", "high", "CPI", "exact")
        val snapshot = EconomicCalendarSnapshot(listOf(malformed), now, true)
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(snapshot, now).status)
    }

    @Test fun extremeWindowValuesDoNotOverflowIntoClear() {
        val event = EconomicEvent("1", now + 60_000L, "USD", "high", "CPI", "exact")
        val snapshot = EconomicCalendarSnapshot(listOf(event), now, true)
        assertEquals(
            NewsFilterStatus.BLOCKED,
            EconomicNewsFilter.evaluate(snapshot, now, minutesBefore = Long.MAX_VALUE).status
        )
    }

    @Test fun invalidClockNeverMeansClear() {
        val snapshot = EconomicCalendarSnapshot(emptyList(), now, true)
        assertEquals(NewsFilterStatus.UNKNOWN, EconomicNewsFilter.evaluate(snapshot, 0L).status)
    }
}
