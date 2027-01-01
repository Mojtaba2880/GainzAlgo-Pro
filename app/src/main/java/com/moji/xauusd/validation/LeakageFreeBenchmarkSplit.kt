package com.moji.xauusd.validation

/**
 * A benchmark sample is assigned by the time interval represented by the screenshot,
 * not by individual candles. This prevents adjacent candles from one chart window being
 * split across train/validation/test.
 */
data class BenchmarkSampleWindow(
    val sourceImageSha256: String,
    val timeframe: String,
    val firstCandleEpochMillis: Long,
    val lastCandleEpochMillis: Long
)

/** Explicit, chronological and non-overlapping windows chosen before inspecting test results. */
data class BenchmarkTimeWindow(
    val name: String,
    val startInclusiveEpochMillis: Long,
    val endExclusiveEpochMillis: Long
)

data class LeakageFreeBenchmarkAssignment(
    val train: List<BenchmarkSampleWindow>,
    val validation: List<BenchmarkSampleWindow>,
    val test: List<BenchmarkSampleWindow>
)

object LeakageFreeBenchmarkSplit {
    /**
     * Validates caller-defined chronological splits. No random row-level split is used.
     * Each screenshot must fit wholly inside exactly one window, and a source image hash
     * may occur only once across the entire corpus. This does not create labels or prove
     * accuracy; it only prevents common temporal/image leakage in an independently labelled set.
     */
    fun assign(
        samples: List<BenchmarkSampleWindow>,
        train: BenchmarkTimeWindow,
        validation: BenchmarkTimeWindow,
        test: BenchmarkTimeWindow
    ): Result<LeakageFreeBenchmarkAssignment> = runCatching {
        require(samples.isNotEmpty()) { "An independently labelled benchmark corpus is required." }
        val windows = listOf(train, validation, test)
        require(windows.map { it.name }.toSet().size == 3 &&
            windows.all { it.name.isNotBlank() }) {
            "Train, validation and test windows must have distinct non-empty names."
        }
        require(windows.all {
            it.startInclusiveEpochMillis >= 0L &&
                it.endExclusiveEpochMillis > it.startInclusiveEpochMillis
        }) { "Every benchmark time window must have a valid positive interval." }
        require(train.endExclusiveEpochMillis <= validation.startInclusiveEpochMillis &&
            validation.endExclusiveEpochMillis <= test.startInclusiveEpochMillis) {
            "Train, validation and test windows must be chronological and non-overlapping."
        }

        val hashes = samples.map { it.sourceImageSha256.lowercase() }
        require(hashes.all { it.matches(Regex("[a-f0-9]{64}")) }) {
            "Every benchmark screenshot must have a valid SHA-256."
        }
        require(hashes.distinct().size == hashes.size) {
            "Duplicate screenshots are not allowed in the benchmark corpus."
        }
        require(samples.all { it.timeframe in setOf("D1", "H4", "H1", "M15", "M5") }) {
            "Benchmark sample contains an unsupported timeframe."
        }
        require(samples.all {
            it.firstCandleEpochMillis >= 0L &&
                it.lastCandleEpochMillis >= it.firstCandleEpochMillis
        }) { "Benchmark sample candle interval is invalid." }

        fun belongs(sample: BenchmarkSampleWindow, window: BenchmarkTimeWindow): Boolean =
            sample.firstCandleEpochMillis >= window.startInclusiveEpochMillis &&
                sample.lastCandleEpochMillis < window.endExclusiveEpochMillis

        val groups = windows.map { window ->
            samples.filter { belongs(it, window) }.also { assigned ->
                require(assigned.isNotEmpty()) {
                    "The ${window.name} split has no independently labelled screenshots."
                }
            }
        }
        require(groups.flatten().size == samples.size) {
            "Every screenshot must fit wholly inside exactly one predeclared split; intervals crossing a boundary are rejected."
        }
        LeakageFreeBenchmarkAssignment(groups[0], groups[1], groups[2])
    }
}
