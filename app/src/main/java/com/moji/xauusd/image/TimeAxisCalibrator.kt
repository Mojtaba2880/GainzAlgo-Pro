package com.moji.xauusd.image

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

data class CalibratedTimeAxisCandidate internal constructor(
    val zoneId: String,
    val millisPerPixel: Double,
    val epochMillisAtPixelZero: Double,
    val minimumPixelX: Int,
    val maximumPixelX: Int,
    val minimumEpochMillis: Long,
    val maximumEpochMillis: Long,
    val anchorCount: Int,
    val maximumResidualPixels: Double,
    val rootMeanSquareResidualPixels: Double
) {
    /** No extrapolation beyond the observed date-time labels is permitted. */
    fun epochMillisAt(pixelX: Double): Long? {
        if (!pixelX.isFinite() || pixelX < minimumPixelX || pixelX > maximumPixelX) return null
        val value = epochMillisAtPixelZero + millisPerPixel * pixelX
        if (!value.isFinite() || value < Long.MIN_VALUE.toDouble() || value > Long.MAX_VALUE.toDouble()) return null
        return value.toLong()
    }

    fun pixelXAt(epochMillis: Long): Double? {
        if (epochMillis < minimumEpochMillis || epochMillis > maximumEpochMillis) return null
        val x = (epochMillis.toDouble() - epochMillisAtPixelZero) / millisPerPixel
        return x.takeIf { it.isFinite() && it >= minimumPixelX && it <= maximumPixelX }
    }
}

sealed interface TimeAxisCalibrationResult {
    data class Candidate(val calibration: CalibratedTimeAxisCandidate) : TimeAxisCalibrationResult
    data class Rejected(val reasons: List<String>) : TimeAxisCalibrationResult
}

/**
 * Calibrates x-pixels against exact OCR date/time anchors. Intraday charts require full
 * date+clock labels. Daily charts may explicitly opt into full-year date-only labels, which
 * map to local midnight only when that wall-clock instant is unambiguous in the supplied
 * timezone. Clock-only labels, estimated positions, ambiguous dates, and extrapolation fail closed.
 */
object TimeAxisCalibrator {
    private fun strictFormatter(pattern: String): DateTimeFormatter =
        DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern(pattern)
            .toFormatter(Locale.ENGLISH)
            .withResolverStyle(ResolverStyle.STRICT)

    // Strict calendar validation is essential: SMART parsing silently turns dates such
    // as 31 Feb into the last day of February, which would fabricate a screenshot time.
    private val formatters = listOf(
        strictFormatter("d MMM uuuu HH:mm"),
        strictFormatter("MMM d uuuu HH:mm"),
        strictFormatter("uuuu-MM-dd HH:mm"),
        strictFormatter("uuuu/MM/dd HH:mm"),
        strictFormatter("uuuu.MM.dd HH:mm"),
        strictFormatter("d MMM uuuu HH:mm:ss"),
        strictFormatter("MMM d uuuu HH:mm:ss")
    )

    private val dateOnlyFormatters = listOf(
        strictFormatter("d MMM uuuu"),
        strictFormatter("MMM d uuuu"),
        strictFormatter("uuuu-MM-dd"),
        strictFormatter("uuuu/MM/dd"),
        strictFormatter("uuuu.MM.dd")
    )

    /** True only for a valid absolute date-time label with an explicit year. */
    internal fun hasStrictFullYearDateTime(label: String): Boolean =
        formatters.any { formatter ->
            runCatching { LocalDateTime.parse(label.trim(), formatter) }.isSuccess
        }

    /** True only for a valid absolute calendar date with an explicit year. */
    internal fun hasStrictFullYearDate(label: String): Boolean =
        dateOnlyFormatters.any { formatter ->
            runCatching { java.time.LocalDate.parse(label.trim(), formatter) }.isSuccess
        }

    fun fit(
        anchors: List<TimeAxisAnchor>,
        imageWidthPx: Int,
        imageHeightPx: Int,
        zoneId: ZoneId,
        maxResidualPixels: Double,
        allowDateOnly: Boolean = false
    ): TimeAxisCalibrationResult {
        val errors = mutableListOf<String>()
        if (imageWidthPx <= 0 || imageHeightPx <= 0) errors += "Image dimensions must be positive."
        if (anchors.size < 3) errors += "At least three exact date-time anchors are required to validate the axis fit."
        if (!maxResidualPixels.isFinite() || maxResidualPixels <= 0.0) {
            errors += "A finite, positive time-axis residual limit must be supplied explicitly."
        }
        if (anchors.any {
                if (allowDateOnly) it.kind == TimeAxisLabelKind.CLOCK
                else it.kind != TimeAxisLabelKind.DATE_TIME
            }) {
            errors += if (allowDateOnly) {
                "Clock-only labels cannot calibrate a daily date axis."
            } else {
                "Date-only and clock-only labels cannot calibrate an intraday time axis."
            }
        }
        if (anchors.any { it.positionMethod != AxisAnchorPositionMethod.OCR_LINE_CENTER }) {
            errors += "Estimated OCR token coordinates are not admissible for time-axis calibration."
        }
        if (anchors.any {
                it.xCenterPx !in 0 until imageWidthPx || it.yCenterPx !in 0 until imageHeightPx
            }) errors += "A time-axis anchor lies outside the decoded image."
        if (anchors.map { it.yCenterPx }.distinct().size > 1) {
            errors += "Time-axis anchors must belong to one consistent horizontal axis row."
        }
        if (anchors.map { it.xCenterPx }.distinct().size != anchors.size) {
            errors += "Each time-axis anchor must have a unique x-coordinate."
        }
        val parsed = anchors.mapNotNull { anchor ->
            parse(anchor.label, zoneId, allowDateOnly)?.let { anchor to it }
        }
        if (parsed.size != anchors.size) errors += if (allowDateOnly) {
            "Every daily time-axis label must contain an unambiguous full-year date or date-time."
        } else {
            "Every intraday time-axis label must contain an unambiguous full date and clock time."
        }
        if (parsed.map { it.second }.distinct().size != parsed.size) {
            errors += "Time-axis anchors must represent unique instants."
        }
        if (errors.isNotEmpty()) return TimeAxisCalibrationResult.Rejected(errors.distinct())

        val ordered = parsed.sortedBy { it.first.xCenterPx }
        val timeDeltas = ordered.zipWithNext { a, b ->
            runCatching { Math.subtractExact(b.second.toEpochMilli(), a.second.toEpochMilli()) }.getOrNull()
        }
        if (timeDeltas.any { it == null || it <= 0L }) {
            return TimeAxisCalibrationResult.Rejected(listOf("Date-time labels must increase strictly from left to right."))
        }
        val meanX = ordered.map { it.first.xCenterPx.toDouble() }.average()
        val meanTime = ordered.map { it.second.toEpochMilli().toDouble() }.average()
        val varianceX = ordered.sumOf { (it.first.xCenterPx - meanX) * (it.first.xCenterPx - meanX) }
        if (!varianceX.isFinite() || varianceX <= 0.0) {
            return TimeAxisCalibrationResult.Rejected(listOf("Time-axis anchor geometry is degenerate."))
        }
        val slope = ordered.sumOf {
            (it.first.xCenterPx - meanX) * (it.second.toEpochMilli().toDouble() - meanTime)
        } / varianceX
        val intercept = meanTime - slope * meanX
        if (!slope.isFinite() || slope <= 0.0 || !intercept.isFinite()) {
            return TimeAxisCalibrationResult.Rejected(listOf("A stable increasing time-axis fit could not be calculated."))
        }
        val residuals = ordered.map { (anchor, instant) ->
            abs((instant.toEpochMilli().toDouble() - intercept) / slope - anchor.xCenterPx)
        }
        val maxResidual = residuals.maxOrNull() ?: Double.POSITIVE_INFINITY
        val rms = sqrt(residuals.sumOf { it * it } / residuals.size)
        if (!maxResidual.isFinite() || !rms.isFinite() || maxResidual > maxResidualPixels) {
            return TimeAxisCalibrationResult.Rejected(listOf("The time-axis fit exceeds the supplied pixel-residual limit."))
        }
        return TimeAxisCalibrationResult.Candidate(
            CalibratedTimeAxisCandidate(
                zoneId = zoneId.id,
                millisPerPixel = slope,
                epochMillisAtPixelZero = intercept,
                minimumPixelX = ordered.first().first.xCenterPx,
                maximumPixelX = ordered.last().first.xCenterPx,
                minimumEpochMillis = ordered.first().second.toEpochMilli(),
                maximumEpochMillis = ordered.last().second.toEpochMilli(),
                anchorCount = ordered.size,
                maximumResidualPixels = maxResidual,
                rootMeanSquareResidualPixels = rms
            )
        )
    }

    private fun parse(label: String, zoneId: ZoneId, allowDateOnly: Boolean): Instant? {
        for (formatter in formatters) {
            val local = runCatching { LocalDateTime.parse(label.trim(), formatter) }.getOrNull() ?: continue
            val validOffsets = zoneId.rules.getValidOffsets(local)
            // A local clock label in a DST gap has no instant; during an overlap it has
            // two possible instants. Neither may be silently shifted or arbitrarily chosen.
            if (validOffsets.size != 1) return null
            return runCatching { local.atOffset(validOffsets.single()).toInstant() }.getOrNull()
        }
        if (!allowDateOnly) return null
        for (formatter in dateOnlyFormatters) {
            val date = runCatching { java.time.LocalDate.parse(label.trim(), formatter) }.getOrNull() ?: continue
            // Daily labels represent the start of the displayed calendar day in the
            // explicitly selected chart timezone. Never silently shift ambiguous midnight.
            val midnight = date.atStartOfDay()
            val validOffsets = zoneId.rules.getValidOffsets(midnight)
            if (validOffsets.size != 1) return null
            return runCatching { midnight.atOffset(validOffsets.single()).toInstant() }.getOrNull()
        }
        return null
    }
}
