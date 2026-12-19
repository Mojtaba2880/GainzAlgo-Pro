package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

class TemporalAnalysisEngineTest {
    private val fiveMinutes = 300_000L

    private fun candle(time: String, open: Double = 2400.0, high: Double = 2401.0,
                       low: Double = 2399.0, close: Double = 2400.5) =
        Candle(Instant.parse(time).toEpochMilli(), open, high, low, close)

    private fun config(
        zone: ZoneId = ZoneId.of("UTC"),
        sessions: List<SessionWindowDefinition> = emptyList(),
        openingMinutes: Long = 15,
        minBars: Int = 20,
        minDays: Int = 10,
        convention: CandleTimestampConvention = CandleTimestampConvention.BAR_OPEN_TIME
    ) = TemporalAnalysisConfig(
        expectedBarDurationMillis = fiveMinutes,
        timestampConvention = convention,
        bucketZone = zone,
        minimumBarsPerBucket = minBars,
        minimumIndependentDaysPerBucket = minDays,
        openingRangeDurationMillis = openingMinutes * 60_000L,
        sessions = sessions
    )

    @Test fun auditsExactIntervalsGapsAndIrregularIntervalsSeparately() {
        val bars = listOf(
            candle("2026-01-05T08:00:00Z"),
            candle("2026-01-05T08:05:00Z"),
            candle("2026-01-05T08:15:00Z"),
            candle("2026-01-05T08:22:00Z")
        )
        val result = TemporalAnalysisEngine.analyze(bars, config())
        assertTrue(result is TemporalAnalysisResult.Valid)
        val cadence = (result as TemporalAnalysisResult.Valid).snapshot.cadence
        assertEquals(3, cadence.observedIntervals)
        assertEquals(1, cadence.exactIntervals)
        assertEquals(1, cadence.gaps)
        assertEquals(1L, cadence.estimatedMissingBars)
        assertEquals(1, cadence.irregularIntervals)
    }

    @Test fun calculatesOpeningRangeOnlyWhenEveryExpectedBarIsPresent() {
        val london = SessionWindowDefinition(
            "LONDON", "London", ZoneId.of("UTC"),
            LocalTime.of(8, 0), LocalTime.of(9, 0),
            setOf(DayOfWeek.MONDAY)
        )
        val completeBars = listOf(
            candle("2026-01-05T08:00:00Z", high = 2402.0, low = 2399.0),
            candle("2026-01-05T08:05:00Z", high = 2403.0, low = 2398.0),
            candle("2026-01-05T08:10:00Z", high = 2401.0, low = 2397.0)
        )
        val completeResult = TemporalAnalysisEngine.analyze(completeBars, config(sessions = listOf(london)))
        assertTrue(completeResult is TemporalAnalysisResult.Valid)
        val complete = (completeResult as TemporalAnalysisResult.Valid)
            .snapshot.sessions.single().openingRanges.single()
        assertTrue(complete.complete)
        assertEquals(3, complete.expectedBars)
        assertEquals(3, complete.observedBars)
        assertEquals(2403.0, complete.high!!, 1e-8)
        assertEquals(2397.0, complete.low!!, 1e-8)
        assertEquals(6.0, complete.range!!, 1e-8)

        val incompleteBars = listOf(
            completeBars[0],
            completeBars[2]
        )
        val incompleteResult = TemporalAnalysisEngine.analyze(incompleteBars, config(sessions = listOf(london)))
        assertTrue(incompleteResult is TemporalAnalysisResult.Valid)
        val incomplete = (incompleteResult as TemporalAnalysisResult.Valid)
            .snapshot.sessions.single().openingRanges.single()
        assertFalse(incomplete.complete)
        assertNull(incomplete.high)
        assertNull(incomplete.low)
        assertNull(incomplete.range)

        // All three expected 5-minute timestamps exist, but an extra off-grid bar
        // inside the same opening window means the observed set is not exact.
        val extraOffGridBar = candle("2026-01-05T08:02:00Z", high = 2405.0, low = 2396.0)
        val withExtraBar = (completeBars + extraOffGridBar).sortedBy { it.epochMillis }
        val extraBarResult = TemporalAnalysisEngine.analyze(withExtraBar, config(sessions = listOf(london)))
        assertTrue(extraBarResult is TemporalAnalysisResult.Valid)
        val extraBarRange = (extraBarResult as TemporalAnalysisResult.Valid)
            .snapshot.sessions.single().openingRanges.single()
        assertFalse(extraBarRange.complete)
        assertEquals(4, extraBarRange.observedBars)
        assertNull(extraBarRange.high)
        assertNull(extraBarRange.low)
        assertNull(extraBarRange.range)
    }

    @Test fun localLondonSessionFollowsDaylightSavingTransitions() {
        val london = SessionWindowDefinition(
            "LONDON", "London", ZoneId.of("Europe/London"),
            LocalTime.of(8, 0), LocalTime.of(9, 0),
            setOf(DayOfWeek.MONDAY)
        )
        val bars = listOf(
            candle("2026-03-23T08:00:00Z"),
            candle("2026-03-30T07:00:00Z")
        )
        val result = TemporalAnalysisEngine.analyze(
            bars,
            config(sessions = listOf(london), openingMinutes = 5)
        )
        assertTrue(result is TemporalAnalysisResult.Valid)
        val session = (result as TemporalAnalysisResult.Valid).snapshot.sessions.single()
        assertEquals(2, session.barCount)
        assertEquals(2, session.tradingDays)
        assertEquals(2, session.openingRanges.size)
    }

    @Test fun weekdaySeasonalityRequiresIndependentDaysAndMinimumBarCount() {
        val bars = buildList {
            val first = Instant.parse("2026-01-05T08:00:00Z").toEpochMilli()
            repeat(10) { week ->
                val base = first + week * 7L * 24L * 60L * 60L * 1000L
                add(Candle(base, 2400.0, 2402.0, 2399.0, 2401.0))
                add(Candle(base + fiveMinutes, 2401.0, 2403.0, 2400.0, 2402.0))
            }
        }
        val result = TemporalAnalysisEngine.analyze(
            bars,
            config(sessions = emptyList(), minBars = 20, minDays = 10)
        )
        assertTrue(result is TemporalAnalysisResult.Valid)
        val snapshot = (result as TemporalAnalysisResult.Valid).snapshot
        val mondayStats = snapshot.dayOfWeek.single { it.bucket == "MONDAY" }
        assertEquals(20, mondayStats.barCount)
        assertEquals(10, mondayStats.independentDays)
        assertTrue(mondayStats.sufficientlySampled)
        assertTrue(snapshot.hourOfDay.single().sufficientlySampled)
    }

    @Test fun overnightSessionBarsBelongToTheSessionStartTradingDate() {
        val overnight = SessionWindowDefinition(
            "OVERNIGHT", "Overnight", ZoneId.of("UTC"),
            LocalTime.of(22, 0), LocalTime.of(2, 0),
            setOf(DayOfWeek.SUNDAY)
        )
        val bars = listOf(
            candle("2026-01-04T23:55:00Z"),
            candle("2026-01-05T00:00:00Z"),
            candle("2026-01-05T00:05:00Z")
        )
        val result = TemporalAnalysisEngine.analyze(
            bars,
            config(sessions = listOf(overnight), openingMinutes = 15)
        )
        assertTrue(result is TemporalAnalysisResult.Valid)
        val session = (result as TemporalAnalysisResult.Valid).snapshot.sessions.single()
        assertEquals(3, session.barCount)
        assertEquals("2026-01-04", session.openingRanges.single().tradingDate.toString())
    }

    @Test fun closeTimestampConventionIsNormalizedToBarOpen() {
        val bars = listOf(
            candle("2026-01-05T08:05:00Z"),
            candle("2026-01-05T08:10:00Z")
        )
        val result = TemporalAnalysisEngine.analyze(
            bars,
            config(convention = CandleTimestampConvention.BAR_CLOSE_TIME)
        )
        assertTrue(result is TemporalAnalysisResult.Valid)
        val snapshot = (result as TemporalAnalysisResult.Valid).snapshot
        assertEquals(Instant.parse("2026-01-05T08:00:00Z").toEpochMilli(), snapshot.firstBarOpenMillis)
        assertEquals(Instant.parse("2026-01-05T08:05:00Z").toEpochMilli(), snapshot.lastBarOpenMillis)
    }

    @Test fun rejectsDuplicateOrNonIncreasingTimestamps() {
        val bars = listOf(
            candle("2026-01-05T08:00:00Z"),
            candle("2026-01-05T08:00:00Z")
        )
        val result = TemporalAnalysisEngine.analyze(bars, config())
        assertTrue(result is TemporalAnalysisResult.Rejected)
    }

    @Test fun temporalNotesRenderActualTimestampConventionAndBucketZone() {
        val bars = listOf(
            candle("2026-01-05T08:00:00Z"),
            candle("2026-01-05T08:05:00Z")
        )
        val result = TemporalAnalysisEngine.analyze(
            bars,
            config(zone = ZoneId.of("Europe/Berlin"), convention = CandleTimestampConvention.BAR_OPEN_TIME)
        )
        assertTrue(result is TemporalAnalysisResult.Valid)
        val notes = (result as TemporalAnalysisResult.Valid).snapshot.notes
        assertTrue(notes.contains("Candle timestamps are interpreted as BAR_OPEN_TIME."))
        assertTrue(notes.contains("Hour and weekday buckets use Europe/Berlin."))
        assertFalse(notes.any { it.contains("${config.") })
    }

}
