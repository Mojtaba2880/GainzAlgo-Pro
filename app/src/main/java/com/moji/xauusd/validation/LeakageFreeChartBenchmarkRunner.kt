package com.moji.xauusd.validation

/**
 * Corpus-level runner that applies the predeclared chronological split before calculating
 * any extraction metrics. Predictions are matched by the exact source screenshot hash.
 */
data class LeakageFreeChartBenchmarkReport(
    val datasetId: String,
    val annotationProtocolVersion: String,
    val extractionVersion: String,
    val train: BenchmarkSplitMetrics,
    val validation: BenchmarkSplitMetrics,
    val test: BenchmarkSplitMetrics
)

data class BenchmarkSplitMetrics(
    val screenshotCount: Int,
    val expectedCandleCount: Int,
    val detectedCandleCount: Int,
    val truePositive: Int,
    val falsePositive: Int,
    val falseNegative: Int,
    val precision: Double,
    val recall: Double,
    val f1Score: Double,
    val exactCountScreenshotCount: Int,
    val exactCountRate: Double,
    val meanBoundingBoxIoU: Double?,
    val openMae: Double?,
    val highMae: Double?,
    val lowMae: Double?,
    val closeMae: Double?,
    val meanOhlcMae: Double?,
    val meanTimestampErrorMillis: Double?,
    val maximumPriceError: Double?,
    val maximumTimestampErrorMillis: Double?
)

object LeakageFreeChartBenchmarkRunner {
    fun evaluate(
        groundTruth: List<ScreenshotChartGroundTruth>,
        predictions: List<ScreenshotChartPrediction>,
        train: BenchmarkTimeWindow,
        validation: BenchmarkTimeWindow,
        test: BenchmarkTimeWindow,
        boundingBoxIoUThreshold: Double = 0.50
    ): Result<LeakageFreeChartBenchmarkReport> = runCatching {
        require(groundTruth.isNotEmpty()) { "An independently labelled screenshot corpus is required." }
        require(predictions.isNotEmpty()) { "Predictions for the benchmark corpus are required." }
        require(groundTruth.map { it.datasetId }.distinct().size == 1) {
            "A benchmark run must use exactly one dataset ID."
        }
        require(groundTruth.map { it.annotationProtocolVersion }.distinct().size == 1) {
            "A benchmark run must use exactly one annotation protocol version."
        }
        require(predictions.map { it.extractionVersion }.distinct().size == 1) {
            "A benchmark run must use exactly one extraction version."
        }

        val truthByHash = groundTruth.associateBy { it.sourceImageSha256.lowercase() }
        require(truthByHash.size == groundTruth.size) {
            "Duplicate screenshot hashes exist in the ground-truth corpus."
        }
        val predictionsByHash = predictions.associateBy { it.sourceImageSha256.lowercase() }
        require(predictionsByHash.size == predictions.size) {
            "Duplicate screenshot predictions exist in the benchmark run."
        }
        require(predictionsByHash.keys == truthByHash.keys) {
            "Every labelled screenshot must have exactly one prediction, with no extra images."
        }

        val samples = groundTruth.map { truth ->
            require(truth.candles.isNotEmpty()) {
                "Ground-truth screenshot ${truth.sourceImageSha256} has no labelled candles."
            }
            BenchmarkSampleWindow(
                sourceImageSha256 = truth.sourceImageSha256,
                timeframe = truth.timeframe.name,
                firstCandleEpochMillis = truth.candles.first().candle.epochMillis,
                lastCandleEpochMillis = truth.candles.last().candle.epochMillis
            )
        }
        val assignment = LeakageFreeBenchmarkSplit.assign(samples, train, validation, test).getOrThrow()

        fun evaluateSplit(split: List<BenchmarkSampleWindow>): BenchmarkSplitMetrics {
            val reports = split.map { sample ->
                val hash = sample.sourceImageSha256.lowercase()
                ChartExtractionBenchmarkEvaluator.evaluate(
                    groundTruth = truthByHash.getValue(hash),
                    prediction = predictionsByHash.getValue(hash),
                    boundingBoxIoUThreshold = boundingBoxIoUThreshold
                )
            }
            val expected = reports.sumOf { it.expectedCandleCount }
            val detected = reports.sumOf { it.detectedCandleCount }
            val tp = reports.sumOf { it.truePositive }
            val fp = reports.sumOf { it.falsePositive }
            val fn = reports.sumOf { it.falseNegative }
            val matches = reports.flatMap { it.matches }
            fun mean(selector: (BenchmarkCandleMatch) -> Double): Double? =
                matches.takeIf { it.isNotEmpty() }?.map(selector)?.average()
            val precision = if (detected == 0) 0.0 else tp.toDouble() / detected
            val recall = if (expected == 0) 0.0 else tp.toDouble() / expected
            val f1 = if (precision + recall == 0.0) 0.0
                else 2.0 * precision * recall / (precision + recall)
            val openMae = mean { it.openAbsoluteError }
            val highMae = mean { it.highAbsoluteError }
            val lowMae = mean { it.lowAbsoluteError }
            val closeMae = mean { it.closeAbsoluteError }
            val priceErrors = matches.flatMap {
                listOf(it.openAbsoluteError, it.highAbsoluteError, it.lowAbsoluteError, it.closeAbsoluteError)
            }
            val timestampErrors = matches.map { it.timestampAbsoluteErrorMillis }
            val exactCount = reports.count { it.exactCandleCountMatch }
            return BenchmarkSplitMetrics(
                screenshotCount = reports.size,
                expectedCandleCount = expected,
                detectedCandleCount = detected,
                truePositive = tp,
                falsePositive = fp,
                falseNegative = fn,
                precision = precision,
                recall = recall,
                f1Score = f1,
                exactCountScreenshotCount = exactCount,
                exactCountRate = exactCount.toDouble() / reports.size,
                meanBoundingBoxIoU = mean { it.boundingBoxIoU },
                openMae = openMae,
                highMae = highMae,
                lowMae = lowMae,
                closeMae = closeMae,
                meanOhlcMae = listOfNotNull(openMae, highMae, lowMae, closeMae)
                    .takeIf { it.isNotEmpty() }?.average(),
                meanTimestampErrorMillis = timestampErrors.takeIf { it.isNotEmpty() }?.average(),
                maximumPriceError = priceErrors.maxOrNull(),
                maximumTimestampErrorMillis = timestampErrors.maxOrNull()
            )
        }

        LeakageFreeChartBenchmarkReport(
            datasetId = groundTruth.first().datasetId,
            annotationProtocolVersion = groundTruth.first().annotationProtocolVersion,
            extractionVersion = predictions.first().extractionVersion,
            train = evaluateSplit(assignment.train),
            validation = evaluateSplit(assignment.validation),
            test = evaluateSplit(assignment.test)
        )
    }
}
