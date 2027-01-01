package com.moji.xauusd.image

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

class TimeAxisCalibratorTest {
    private val zone = ZoneId.of("UTC")
    private fun anchor(label: String, x: Int, method: AxisAnchorPositionMethod = AxisAnchorPositionMethod.OCR_LINE_CENTER) =
        TimeAxisAnchor(label, x, 700, TimeAxisLabelKind.DATE_TIME, label, method)

    @Test fun fitsExplicitDateTimeAnchorsAndMapsOnlyWithinObservedRange() {
        val result = TimeAxisCalibrator.fit(
            listOf(anchor("20 Dec 2026 10:00", 100), anchor("20 Dec 2026 11:00", 300), anchor("20 Dec 2026 12:00", 500)),
            800, 900, zone, 1.0
        )
        assertTrue(result is TimeAxisCalibrationResult.Candidate)
        val model = (result as TimeAxisCalibrationResult.Candidate).calibration
        assertEquals("UTC", model.zoneId)
        assertEquals(InstantMillis("20 Dec 2026 11:30"), model.epochMillisAt(400.0)!!)
        assertNull(model.epochMillisAt(99.0))
        assertNull(model.pixelXAt(model.minimumEpochMillis - 1))
    }

    @Test fun rejectsImpossibleCalendarDatesInsteadOfNormalizingToMonthEnd() {
        val result = TimeAxisCalibrator.fit(
            listOf(
                anchor("31 Feb 2026 10:00", 100),
                anchor("01 Mar 2026 11:00", 200),
                anchor("02 Mar 2026 12:00", 300)
            ),
            800, 900, zone, 1.0
        )

        assertTrue(result is TimeAxisCalibrationResult.Rejected)
        assertTrue((result as TimeAxisCalibrationResult.Rejected).reasons.any {
            it.contains("Every intraday time-axis label")
        })
    }

    @Test fun acceptsLeapDayOnlyForLeapYears() {
        val validLeapYear = TimeAxisCalibrator.fit(
            listOf(
                anchor("28 Feb 2024 10:00", 100),
                anchor("29 Feb 2024 10:00", 200),
                anchor("01 Mar 2024 10:00", 300)
            ),
            800, 900, zone, 1.0
        )
        val invalidCommonYear = TimeAxisCalibrator.fit(
            listOf(
                anchor("28 Feb 2023 10:00", 100),
                anchor("29 Feb 2023 10:00", 200),
                anchor("01 Mar 2023 10:00", 300)
            ),
            800, 900, zone, 1.0
        )

        assertTrue(validLeapYear is TimeAxisCalibrationResult.Candidate)
        assertTrue(invalidCommonYear is TimeAxisCalibrationResult.Rejected)
    }

    @Test fun acceptsDotSeparatedMetaTraderDateTimeAnchorsWithoutDateGuessing() {
        val result = TimeAxisCalibrator.fit(
            listOf(
                anchor("2026.12.20 10:00", 100),
                anchor("2026.12.20 10:05", 200),
                anchor("2026.12.20 10:10", 300)
            ),
            800, 900, zone, 1.0
        )

        assertTrue("A strict year-first dotted MetaTrader date should calibrate: $result",
            result is TimeAxisCalibrationResult.Candidate)
        assertTrue(TimeAxisCalibrator.hasStrictFullYearDateTime("2026.12.20 10:00"))
        assertTrue(TimeAxisCalibrator.hasStrictFullYearDate("2026.12.20"))
        assertFalse(TimeAxisCalibrator.hasStrictFullYearDate("2026.02.31"))
    }

    @Test fun strictFullYearHelpersRejectYearlessAndImpossibleIntradayDates() {
        assertTrue(TimeAxisCalibrator.hasStrictFullYearDateTime("20 Dec 2026 10:00"))
        assertFalse(TimeAxisCalibrator.hasStrictFullYearDateTime("20 Dec 10:00"))
        assertFalse(TimeAxisCalibrator.hasStrictFullYearDateTime("31 Feb 2026 10:00"))
        assertFalse(TimeAxisCalibrator.hasStrictFullYearDateTime("20 Dec 2026"))

        assertTrue(TimeAxisCalibrator.hasStrictFullYearDate("29 Feb 2024"))
        assertFalse(TimeAxisCalibrator.hasStrictFullYearDate("29 Feb 2023"))
        assertFalse(TimeAxisCalibrator.hasStrictFullYearDate("29 Feb"))
    }

    @Test fun rejectsDateOnlyClockOnlyAndMissingYearLabels() {
        val result = TimeAxisCalibrator.fit(
            listOf(
                TimeAxisAnchor("20 Dec", 100, 700, TimeAxisLabelKind.DATE, "20 Dec", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                anchor("11:00", 300).copy(kind = TimeAxisLabelKind.CLOCK)
            ),
            800, 900, zone, 1.0
        )
        assertTrue(result is TimeAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsTwoAnchorsBecauseResidualCannotBeIndependentlyChecked() {
        val result = TimeAxisCalibrator.fit(
            listOf(anchor("20 Dec 2026 10:00", 100), anchor("20 Dec 2026 11:00", 300)),
            800, 900, zone, 1.0
        )
        assertTrue(result is TimeAxisCalibrationResult.Rejected)
        assertTrue((result as TimeAxisCalibrationResult.Rejected).reasons.any {
            it.contains("At least three exact date-time anchors")
        })
    }

    @Test fun pixelMappingDoesNotOverflowWhenEpochIsOutsideObservedRange() {
        val result = TimeAxisCalibrator.fit(
            listOf(
                anchor("20 Dec 2026 10:00", 100),
                anchor("20 Dec 2026 11:00", 300),
                anchor("20 Dec 2026 12:00", 500)
            ),
            800, 900, zone, 1.0
        ) as TimeAxisCalibrationResult.Candidate
        assertNull(result.calibration.pixelXAt(Long.MAX_VALUE))
        assertNull(result.calibration.pixelXAt(Long.MIN_VALUE))
    }

    @Test fun rejectsEstimatedTokenCoordinates() {
        val result = TimeAxisCalibrator.fit(
            listOf(
                anchor("20 Dec 2026 10:00", 100),
                anchor("20 Dec 2026 11:00", 300, AxisAnchorPositionMethod.TEXT_OFFSET_ESTIMATE),
                anchor("20 Dec 2026 12:00", 500)
            ),
            800, 900, zone, 1.0
        )
        assertTrue(result is TimeAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsNonMonotonicLabelsAndNonlinearAxis() {
        val nonMonotonic = TimeAxisCalibrator.fit(
            listOf(
                anchor("20 Dec 2026 11:00", 100),
                anchor("20 Dec 2026 10:00", 300),
                anchor("20 Dec 2026 12:00", 500)
            ),
            800, 900, zone, 1.0
        )
        val nonlinear = TimeAxisCalibrator.fit(
            listOf(anchor("20 Dec 2026 10:00", 100), anchor("20 Dec 2026 11:00", 200), anchor("20 Dec 2026 14:00", 300)),
            800, 900, zone, 1.0
        )
        assertTrue(nonMonotonic is TimeAxisCalibrationResult.Rejected)
        assertTrue(nonlinear is TimeAxisCalibrationResult.Rejected)
    }

    private fun InstantMillis(label: String): Long =
        java.time.LocalDateTime.parse(label, java.time.format.DateTimeFormatter.ofPattern("d MMM uuuu HH:mm", java.util.Locale.ENGLISH))
            .atZone(zone).toInstant().toEpochMilli()

    @Test fun rejectsLocalTimesInsideDaylightSavingGap() {
        val dublin = ZoneId.of("Europe/Dublin")
        val result = TimeAxisCalibrator.fit(
            listOf(
                anchor("29 Mar 2026 00:30", 100),
                anchor("29 Mar 2026 01:30", 300),
                anchor("29 Mar 2026 02:30", 500)
            ),
            800, 900, dublin, 1.0
        )
        assertTrue(result is TimeAxisCalibrationResult.Rejected)
    }

    @Test fun rejectsLocalTimesAmbiguousDuringDaylightSavingOverlap() {
        val dublin = ZoneId.of("Europe/Dublin")
        val result = TimeAxisCalibrator.fit(
            listOf(
                anchor("25 Oct 2026 00:30", 100),
                anchor("25 Oct 2026 01:30", 300),
                anchor("25 Oct 2026 02:30", 500)
            ),
            800, 900, dublin, 1.0
        )
        assertTrue(result is TimeAxisCalibrationResult.Rejected)
    }

    @Test fun dailyAxisAcceptsThreeStrictFullYearDateOnlyAnchorsWhenExplicitlyEnabled() {
        val result = TimeAxisCalibrator.fit(
            listOf(
                TimeAxisAnchor("18 Dec 2026", 100, 850, TimeAxisLabelKind.DATE, "18 Dec 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                TimeAxisAnchor("19 Dec 2026", 300, 850, TimeAxisLabelKind.DATE, "19 Dec 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER),
                TimeAxisAnchor("20 Dec 2026", 500, 850, TimeAxisLabelKind.DATE, "20 Dec 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER)
            ),
            800, 900, zone, 1.0, allowDateOnly = true
        )
        assertTrue("D1 date-only axis should calibrate: $result", result is TimeAxisCalibrationResult.Candidate)
        val candidate = (result as TimeAxisCalibrationResult.Candidate).calibration
        assertEquals(432_000.0, candidate.millisPerPixel, 0.001)
    }

    @Test fun dateOnlyAxisRemainsRejectedForIntradayAndRejectsImpossibleDatesForD1() {
        val anchors = listOf(
            TimeAxisAnchor("18 Dec 2026", 100, 850, TimeAxisLabelKind.DATE, "18 Dec 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER),
            TimeAxisAnchor("19 Dec 2026", 300, 850, TimeAxisLabelKind.DATE, "19 Dec 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER),
            TimeAxisAnchor("20 Dec 2026", 500, 850, TimeAxisLabelKind.DATE, "20 Dec 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER)
        )
        assertTrue(TimeAxisCalibrator.fit(anchors, 800, 900, zone, 1.0) is TimeAxisCalibrationResult.Rejected)
        val impossible = anchors.toMutableList().apply {
            this[1] = TimeAxisAnchor("31 Feb 2026", 300, 850, TimeAxisLabelKind.DATE, "31 Feb 2026", AxisAnchorPositionMethod.OCR_LINE_CENTER)
        }
        assertTrue(TimeAxisCalibrator.fit(impossible, 800, 900, zone, 1.0, allowDateOnly = true) is TimeAxisCalibrationResult.Rejected)
    }

}
