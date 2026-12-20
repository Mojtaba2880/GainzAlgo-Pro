package com.moji.xauusd.market

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class TemporalSampleThresholdTest {
    @Test fun manyBarsFromTooFewDatesDoNotQualifyAsTemporalSeasonality() {
        val fiveMinutes = 300_000L
        val firstMonday = Instant.parse("2026-01-05T08:00:00Z").toEpochMilli()
        val bars = buildList {
            repeat(5) { week ->
                val dayStart = firstMonday + week * 7L * 24L * 60L * 60L * 1000L
                repeat(8) { index ->
                    val open = 2400.0 + index * 0.1
                    add(Candle(
                        dayStart + index * fiveMinutes,
                        open = open,
                        high = open + 1.0,
                        low = open - 1.0,
                        close = open + 0.25
                    ))
                }
            }
        }
        val config = TemporalAnalysisConfig(
            expectedBarDurationMillis = fiveMinutes,
            timestampConvention = CandleTimestampConvention.BAR_OPEN_TIME,
            bucketZone = ZoneId.of("UTC"),
            minimumBarsPerBucket = 30,
            minimumIndependentDaysPerBucket = 10,
            openingRangeDurationMillis = 30L * 60L * 1000L,
            sessions = emptyList()
        )
        val result = TemporalAnalysisEngine.analyze(bars, config)
        assertTrue(result is TemporalAnalysisResult.Valid)
        val snapshot = (result as TemporalAnalysisResult.Valid).snapshot
        val mondayHour = snapshot.hourOfDay.single()
        val mondayDay = snapshot.dayOfWeek.single()
        assertEquals(40, mondayHour.barCount)
        assertEquals(5, mondayHour.independentDays)
        assertFalse(mondayHour.sufficientlySampled)
        assertEquals(5, mondayDay.independentDays)
        assertFalse(mondayDay.sufficientlySampled)
    }
}
