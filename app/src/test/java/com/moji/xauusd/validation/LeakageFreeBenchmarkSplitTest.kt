package com.moji.xauusd.validation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LeakageFreeBenchmarkSplitTest {
    private fun hash(value: Char) = value.toString().repeat(64)

    private val train = BenchmarkTimeWindow("train", 1_000L, 2_000L)
    private val validation = BenchmarkTimeWindow("validation", 2_000L, 3_000L)
    private val test = BenchmarkTimeWindow("test", 3_000L, 4_000L)

    @Test
    fun assignsWholeScreenshotsToChronologicalSplits() {
        val samples = listOf(
            BenchmarkSampleWindow(hash('a'), "M5", 1_100L, 1_500L),
            BenchmarkSampleWindow(hash('b'), "H1", 2_100L, 2_500L),
            BenchmarkSampleWindow(hash('c'), "H4", 3_100L, 3_500L)
        )

        val result = LeakageFreeBenchmarkSplit.assign(samples, train, validation, test)

        assertTrue(result.isSuccess)
        assertEquals(listOf(hash('a')), result.getOrThrow().train.map { it.sourceImageSha256 })
        assertEquals(listOf(hash('b')), result.getOrThrow().validation.map { it.sourceImageSha256 })
        assertEquals(listOf(hash('c')), result.getOrThrow().test.map { it.sourceImageSha256 })
    }

    @Test
    fun rejectsDuplicateScreenshotAcrossDataset() {
        val duplicate = hash('a')
        val samples = listOf(
            BenchmarkSampleWindow(duplicate, "M5", 1_100L, 1_500L),
            BenchmarkSampleWindow(duplicate, "M5", 2_100L, 2_500L),
            BenchmarkSampleWindow(hash('c'), "H1", 3_100L, 3_500L)
        )

        assertTrue(LeakageFreeBenchmarkSplit.assign(samples, train, validation, test).isFailure)
    }

    @Test
    fun rejectsScreenshotCrossingSplitBoundary() {
        val samples = listOf(
            BenchmarkSampleWindow(hash('a'), "M5", 1_900L, 2_100L),
            BenchmarkSampleWindow(hash('b'), "H1", 2_100L, 2_500L),
            BenchmarkSampleWindow(hash('c'), "H4", 3_100L, 3_500L)
        )

        assertTrue(LeakageFreeBenchmarkSplit.assign(samples, train, validation, test).isFailure)
    }

    @Test
    fun rejectsOverlappingSplitWindows() {
        val overlappingValidation = BenchmarkTimeWindow("validation", 1_900L, 3_000L)
        val samples = listOf(
            BenchmarkSampleWindow(hash('a'), "M5", 1_100L, 1_500L),
            BenchmarkSampleWindow(hash('b'), "H1", 2_100L, 2_500L),
            BenchmarkSampleWindow(hash('c'), "H4", 3_100L, 3_500L)
        )

        assertTrue(
            LeakageFreeBenchmarkSplit.assign(samples, train, overlappingValidation, test).isFailure
        )
    }
}
