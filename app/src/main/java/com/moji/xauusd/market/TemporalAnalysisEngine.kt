package com.moji.xauusd.market

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class CandleTimestampConvention { BAR_OPEN_TIME, BAR_CLOSE_TIME }

data class SessionWindowDefinition(
    val id: String,
    val displayName: String,
    val zoneId: ZoneId,
    val startTime: LocalTime,
    val endTime: LocalTime,
    val activeDays: Set<DayOfWeek> = setOf(
        DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY
    )
) {
    init {
        require(id.isNotBlank())
        require(displayName.isNotBlank())
        require(startTime != endTime) { "A session cannot have identical start and end times." }
        require(activeDays.isNotEmpty())
    }

    internal fun tradingDateAt(instant: Instant): LocalDate? {
        val local = instant.atZone(zoneId)
        val time = local.toLocalTime()
        val date = when {
            startTime < endTime && time >= startTime && time < endTime -> local.toLocalDate()
            startTime > endTime && time >= startTime -> local.toLocalDate()
            startTime > endTime && time < endTime -> local.toLocalDate().minusDays(1)
            else -> return null
        }
        return date.takeIf { it.dayOfWeek in activeDays }
    }

    internal fun sessionStart(date: LocalDate): Instant = date.atTime(startTime).atZone(zoneId).toInstant()

    internal fun sessionEnd(date: LocalDate): Instant =
        (if (endTime <= startTime) date.plusDays(1) else date)
            .atTime(endTime).atZone(zoneId).toInstant()
}

data class TemporalAnalysisConfig(
    val expectedBarDurationMillis: Long,
    val timestampConvention: CandleTimestampConvention,
    val bucketZone: ZoneId,
    val minimumBarsPerBucket: Int = 30,
    val minimumIndependentDaysPerBucket: Int = 10,
    val openingRangeDurationMillis: Long = 30L * 60L * 1000L,
    val sessions: List<SessionWindowDefinition>
) {
    init {
        require(expectedBarDurationMillis > 0L)
        require(minimumBarsPerBucket >= 1)
        require(minimumIndependentDaysPerBucket >= 1)
        require(openingRangeDurationMillis > 0L)
        require(openingRangeDurationMillis % expectedBarDurationMillis == 0L) {
            "Opening range duration must be an exact multiple of the bar duration."
        }
        require(sessions.map { it.id }.distinct().size == sessions.size) {
            "Session ids must be unique."
        }
        val referenceDate = LocalDate.of(2026, 1, 5)
        sessions.forEach { session ->
            val sessionLength = Duration.between(
                session.sessionStart(referenceDate), session.sessionEnd(referenceDate)
            ).toMillis()
            require(openingRangeDurationMillis <= sessionLength) {
                "Opening range duration cannot exceed session ${session.id} duration."
            }
        }
    }

    companion object {
        /**
         * Indicative FX/CFD session windows, not an exchange calendar or broker trading schedule.
         * Local IANA zones make the definitions follow daylight-saving transitions.
         */
        fun xauusdM5Reference(bucketZone: ZoneId = ZoneId.of("UTC")): TemporalAnalysisConfig = TemporalAnalysisConfig(
            expectedBarDurationMillis = 5L * 60L * 1000L,
            timestampConvention = CandleTimestampConvention.BAR_OPEN_TIME,
            bucketZone = bucketZone,
            minimumBarsPerBucket = 30,
            minimumIndependentDaysPerBucket = 10,
            openingRangeDurationMillis = 30L * 60L * 1000L,
            sessions = listOf(
                SessionWindowDefinition(
                    "TOKYO", "مرجع توکیو", ZoneId.of("Asia/Tokyo"),
                    LocalTime.of(9, 0), LocalTime.of(15, 0)
                ),
                SessionWindowDefinition(
                    "LONDON", "مرجع لندن", ZoneId.of("Europe/London"),
                    LocalTime.of(8, 0), LocalTime.of(16, 30)
                ),
                SessionWindowDefinition(
                    "NEW_YORK", "مرجع نیویورک", ZoneId.of("America/New_York"),
                    LocalTime.of(8, 0), LocalTime.of(17, 0)
                )
            )
        )
    }
}

data class TemporalCadenceAudit(
    val expectedIntervalMillis: Long,
    val observedIntervals: Int,
    val exactIntervals: Int,
    val gaps: Int,
    val estimatedMissingBars: Long,
    val irregularIntervals: Int,
    val largestObservedIntervalMillis: Long?
)

data class TemporalBucketSummary(
    val bucket: String,
    val barCount: Int,
    val independentDays: Int,
    val meanRangePercent: Double,
    val medianRangePercent: Double,
    val meanBarReturnPercent: Double,
    val bullishBarRate: Double,
    val sufficientlySampled: Boolean
)

data class OpeningRangeSummary(
    val sessionId: String,
    val tradingDate: LocalDate,
    val expectedBars: Int,
    val observedBars: Int,
    val complete: Boolean,
    val high: Double?,
    val low: Double?,
    val range: Double?
)

data class SessionTemporalSummary(
    val sessionId: String,
    val displayName: String,
    val barCount: Int,
    val tradingDays: Int,
    val overlapBarCount: Int,
    val meanRangePercent: Double?,
    val medianRangePercent: Double?,
    val openingRanges: List<OpeningRangeSummary>
)

data class TemporalAnalysisSnapshot(
    val bucketZone: String,
    val firstBarOpenMillis: Long,
    val lastBarOpenMillis: Long,
    val barCount: Int,
    val cadence: TemporalCadenceAudit,
    val hourOfDay: List<TemporalBucketSummary>,
    val dayOfWeek: List<TemporalBucketSummary>,
    val sessions: List<SessionTemporalSummary>,
    val notes: List<String>
)

sealed interface TemporalAnalysisResult {
    data class Valid(val snapshot: TemporalAnalysisSnapshot) : TemporalAnalysisResult
    data class Rejected(val reasons: List<String>) : TemporalAnalysisResult
}

/**
 * Descriptive time analysis only. It never predicts a direction or treats recurring
 * clock-time patterns as an entry signal. All timestamps are normalized to bar-open
 * instants before session and calendar classification.
 */
object TemporalAnalysisEngine {
    private data class Observation(
        val candle: Candle,
        val barOpen: Instant,
        val localDate: LocalDate,
        val localHour: Int,
        val weekday: DayOfWeek,
        val rangePercent: Double,
        val returnPercent: Double
    )

    fun analyze(
        candles: List<Candle>,
        config: TemporalAnalysisConfig
    ): TemporalAnalysisResult {
        val errors = validate(candles, config)
        if (errors.isNotEmpty()) return TemporalAnalysisResult.Rejected(errors)

        val observations = candles.map { candle ->
            val openMillis = when (config.timestampConvention) {
                CandleTimestampConvention.BAR_OPEN_TIME -> candle.epochMillis
                CandleTimestampConvention.BAR_CLOSE_TIME -> candle.epochMillis - config.expectedBarDurationMillis
            }
            val instant = Instant.ofEpochMilli(openMillis)
            val local = instant.atZone(config.bucketZone)
            Observation(
                candle = candle,
                barOpen = instant,
                localDate = local.toLocalDate(),
                localHour = local.hour,
                weekday = local.dayOfWeek,
                rangePercent = (candle.high - candle.low) / candle.open * 100.0,
                returnPercent = (candle.close / candle.open - 1.0) * 100.0
            )
        }

        val intervals = observations.zipWithNext { a, b ->
            b.barOpen.toEpochMilli() - a.barOpen.toEpochMilli()
        }
        val exact = intervals.count { it == config.expectedBarDurationMillis }
        val gaps = intervals.filter { it > config.expectedBarDurationMillis && it % config.expectedBarDurationMillis == 0L }
        val irregular = intervals.count {
            it < config.expectedBarDurationMillis ||
                (it > config.expectedBarDurationMillis && it % config.expectedBarDurationMillis != 0L)
        }
        val missing = gaps.sumOf { it / config.expectedBarDurationMillis - 1L }
        val cadence = TemporalCadenceAudit(
            expectedIntervalMillis = config.expectedBarDurationMillis,
            observedIntervals = intervals.size,
            exactIntervals = exact,
            gaps = gaps.size,
            estimatedMissingBars = missing,
            irregularIntervals = irregular,
            largestObservedIntervalMillis = intervals.maxOrNull()
        )

        val hourly = observations.groupBy { it.localHour }.toSortedMap().map { (hour, values) ->
            summarize("Hour $hour", values, config)
        }
        val weekdays = observations.groupBy { it.weekday }.toSortedMap().map { (day, values) ->
            summarize(day.name, values, config)
        }

        val sessionAssignments = observations.associateWith { observation ->
            config.sessions.mapNotNull { session ->
                session.tradingDateAt(observation.barOpen)?.let { session to it }
            }
        }
        val sessionSummaries = config.sessions.mapNotNull { session ->
            val assigned = sessionAssignments.flatMap { (observation, matches) ->
                matches.filter { it.first.id == session.id }.map { observation to it.second }
            }
            if (assigned.isEmpty()) return@mapNotNull null
            val ranges = assigned.map { it.first.rangePercent }
            val tradingDates = assigned.map { it.second }.distinct().sorted()
            val openingRanges = buildOpeningRanges(session, tradingDates, observations, config)
            SessionTemporalSummary(
                sessionId = session.id,
                displayName = session.displayName,
                barCount = assigned.size,
                tradingDays = tradingDates.size,
                overlapBarCount = assigned.count { (observation, _) ->
                    (sessionAssignments[observation]?.size ?: 0) > 1
                },
                meanRangePercent = ranges.average(),
                medianRangePercent = median(ranges),
                openingRanges = openingRanges
            )
        }

        val notes = buildList {
            add("Candle timestamps are interpreted as ${config.timestampConvention}.")
            add("Hour and weekday buckets use ${config.bucketZone.id}.")
            add("Tokyo/London/New York windows are configurable reference windows, not a broker holiday calendar or exact trading schedule.")
            add("Time gaps and irregular intervals are reported; no return or temporal pattern is interpolated across a gap.")
            add("Hour/weekday buckets are sufficiently sampled only after both the configured bar count and independent-day count are met; results remain descriptive, not predictive.")
            if (cadence.gaps > 0 || cadence.irregularIntervals > 0) {
                add("Observed time gaps can make session coverage and opening ranges incomplete; incomplete opening ranges do not expose high/low values.")
            }
        }

        return TemporalAnalysisResult.Valid(
            TemporalAnalysisSnapshot(
                bucketZone = config.bucketZone.id,
                firstBarOpenMillis = observations.first().barOpen.toEpochMilli(),
                lastBarOpenMillis = observations.last().barOpen.toEpochMilli(),
                barCount = observations.size,
                cadence = cadence,
                hourOfDay = hourly,
                dayOfWeek = weekdays,
                sessions = sessionSummaries,
                notes = notes
            )
        )
    }

    private fun buildOpeningRanges(
        session: SessionWindowDefinition,
        tradingDates: List<LocalDate>,
        observations: List<Observation>,
        config: TemporalAnalysisConfig
    ): List<OpeningRangeSummary> {
        val expectedBars = (config.openingRangeDurationMillis / config.expectedBarDurationMillis).toInt()
        return tradingDates.map { date ->
            val start = session.sessionStart(date).toEpochMilli()
            val end = start + config.openingRangeDurationMillis
            val observed = observations.filter {
                val time = it.barOpen.toEpochMilli()
                time >= start && time < end
            }
            val present = observed.map { it.barOpen.toEpochMilli() }.toSet()
            val expectedTimes = (0 until expectedBars).map { index ->
                start + index * config.expectedBarDurationMillis
            }
            // Coverage must be exact: off-grid or duplicate-count extra bars inside the
            // opening window make the range incomplete even when all expected timestamps exist.
            val complete = observed.size == expectedBars && present.size == expectedBars &&
                expectedTimes.all { it in present }
            val high = observed.maxOfOrNull { it.candle.high }.takeIf { complete }
            val low = observed.minOfOrNull { it.candle.low }.takeIf { complete }
            OpeningRangeSummary(
                sessionId = session.id,
                tradingDate = date,
                expectedBars = expectedBars,
                observedBars = observed.size,
                complete = complete,
                high = high,
                low = low,
                range = if (complete && high != null && low != null) high - low else null
            )
        }
    }

    private fun summarize(
        bucket: String,
        values: List<Observation>,
        config: TemporalAnalysisConfig
    ): TemporalBucketSummary {
        val ranges = values.map { it.rangePercent }
        return TemporalBucketSummary(
            bucket = bucket,
            barCount = values.size,
            independentDays = values.map { it.localDate }.distinct().size,
            meanRangePercent = ranges.average(),
            medianRangePercent = median(ranges),
            meanBarReturnPercent = values.map { it.returnPercent }.average(),
            bullishBarRate = values.count { it.candle.close > it.candle.open }.toDouble() / values.size,
            sufficientlySampled = values.size >= config.minimumBarsPerBucket &&
                values.map { it.localDate }.distinct().size >= config.minimumIndependentDaysPerBucket
        )
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return Double.NaN
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        } else sorted[middle]
    }

    private fun validate(candles: List<Candle>, config: TemporalAnalysisConfig): List<String> {
        val errors = mutableListOf<String>()
        if (candles.isEmpty()) errors += "No candles were supplied for temporal analysis."
        if (config.sessions.map { it.id }.distinct().size != config.sessions.size) {
            errors += "Session ids must be unique."
        }
        candles.forEachIndexed { index, candle ->
            if (!candle.isValid()) errors += "Invalid candle at index $index."
            if (index > 0 && candle.epochMillis <= candles[index - 1].epochMillis) {
                errors += "Candle timestamps must be strictly increasing at index $index."
            }
        }
        if (config.timestampConvention == CandleTimestampConvention.BAR_CLOSE_TIME &&
            candles.any { it.epochMillis <= config.expectedBarDurationMillis }
        ) {
            errors += "A close-time candle timestamp cannot be shifted to a positive bar-open timestamp."
        }
        if (candles.size > 1 && config.expectedBarDurationMillis <= 0L) {
            errors += "Expected bar duration must be positive."
        }
        return errors.distinct()
    }
}
