package com.moji.xauusd.validation

import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.ScreenshotExtractionCandidate
import com.moji.xauusd.image.ScreenshotTimestampConvention
import com.moji.xauusd.market.Candle
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import java.time.ZoneId

/** Inclusive pixel coordinates for one independently labelled candle. */
data class BenchmarkPixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    fun isInside(other: BenchmarkPixelBounds): Boolean =
        left >= other.left && top >= other.top &&
            right <= other.right && bottom <= other.bottom &&
            left <= right && top <= bottom

    fun area(): Long =
        (right - left + 1).toLong() * (bottom - top + 1).toLong()
}

/** One visible candle annotation: the pixel box and independently labelled OHLC/time. */
data class BenchmarkCandle(
    val pixelBounds: BenchmarkPixelBounds,
    val candle: Candle
)

/**
 * Ground truth must be manually labelled from the exact screenshot bytes.
 * Labels are not runtime market data and are never fed into the app's live analysis path.
 */
data class ScreenshotChartGroundTruth(
    val datasetId: String,
    val annotationProtocolVersion: String,
    val sourceImageSha256: String,
    val timeframe: Timeframe,
    val timeAxisZoneId: String,
    val timestampConvention: ScreenshotTimestampConvention,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val plotBounds: BenchmarkPixelBounds,
    val candles: List<BenchmarkCandle>
)

/** One prediction generated from the same immutable screenshot. */
data class ScreenshotChartPrediction(
    val sourceImageSha256: String,
    val timeframe: Timeframe,
    val timeAxisZoneId: String,
    val timestampConvention: ScreenshotTimestampConvention,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val plotBounds: BenchmarkPixelBounds,
    val candles: List<BenchmarkCandle>,
    val extractionVersion: String
)

data class BenchmarkCandleMatch(
    val expectedIndex: Int,
    val predictedIndex: Int,
    val boundingBoxIoU: Double,
    val openAbsoluteError: Double,
    val highAbsoluteError: Double,
    val lowAbsoluteError: Double,
    val closeAbsoluteError: Double,
    val timestampAbsoluteErrorMillis: Double
)

data class ChartExtractionBenchmarkReport(
    val datasetId: String,
    val annotationProtocolVersion: String,
    val extractionVersion: String,
    val sourceImageSha256: String,
    val timeframe: Timeframe,
    val boundingBoxIoUThreshold: Double,
    val expectedCandleCount: Int,
    val detectedCandleCount: Int,
    val truePositive: Int,
    val falsePositive: Int,
    val falseNegative: Int,
    val precision: Double,
    val recall: Double,
    val f1Score: Double,
    val exactCandleCountMatch: Boolean,
    val absoluteCandleCountError: Int,
    val meanBoundingBoxIoU: Double?,
    val openMae: Double?,
    val highMae: Double?,
    val lowMae: Double?,
    val closeMae: Double?,
    val meanOhlcMae: Double?,
    val meanTimestampErrorMillis: Double?,
    val maximumPriceError: Double?,
    val maximumTimestampErrorMillis: Double?,
    val matches: List<BenchmarkCandleMatch>
)

/**
 * Independent screenshot-extraction benchmark.
 *
 * Matching is one-to-one and left-to-right. The dynamic-programming matcher maximizes
 * admissible matches first, then maximizes total box IoU. One prediction cannot match
 * multiple reference candles.
 */
object ChartExtractionBenchmarkEvaluator {
    private const val SKIP_EXPECTED = 1
    private const val SKIP_PREDICTED = 2
    private const val MATCH = 3
    private const val SCORE_EPSILON = 1e-12

    private data class MatchCell(
        val count: Int,
        val totalIou: Double,
        val operation: Int
    )

    fun fromCandidate(candidate: ScreenshotExtractionCandidate): ScreenshotChartPrediction {
        require(candidate.candles.size == candidate.candlePixelBounds.size &&
            candidate.detectedCandleCount == candidate.candles.size
        ) { "Candidate OHLC count, pixel-box count, and detector count must match." }
        require(candidate.timeAxisZoneId.isNotBlank()) { "Candidate chart timezone is missing." }
        return ScreenshotChartPrediction(
            sourceImageSha256 = candidate.sourceImageSha256,
            timeframe = candidate.timeframe,
            timeAxisZoneId = candidate.timeAxisZoneId,
            timestampConvention = candidate.timestampConvention,
            imageWidthPx = candidate.imageWidthPx,
            imageHeightPx = candidate.imageHeightPx,
            plotBounds = BenchmarkPixelBounds(
                candidate.plotBounds.left,
                candidate.plotBounds.top,
                candidate.plotBounds.right,
                candidate.plotBounds.bottom
            ),
            candles = candidate.candles.mapIndexed { index, candle ->
                val box = candidate.candlePixelBounds[index]
                BenchmarkCandle(
                    BenchmarkPixelBounds(box.left, box.highY, box.right, box.lowY),
                    candle
                )
            },
            extractionVersion = "screenshot-candidate-v1"
        )
    }

    fun evaluate(
        groundTruth: ScreenshotChartGroundTruth,
        prediction: ScreenshotChartPrediction,
        boundingBoxIoUThreshold: Double = 0.50
    ): ChartExtractionBenchmarkReport {
        require(boundingBoxIoUThreshold.isFinite() && boundingBoxIoUThreshold in 0.0..1.0) {
            "Bounding-box IoU threshold must be between zero and one."
        }
        require(groundTruth.datasetId.isNotBlank()) { "Independent benchmark dataset ID is required." }
        require(groundTruth.annotationProtocolVersion.isNotBlank()) {
            "Annotation protocol version is required."
        }
        require(prediction.extractionVersion.isNotBlank()) { "Extraction version is required." }
        require(groundTruth.sourceImageSha256.matches(SHA256_PATTERN)) {
            "Ground-truth source SHA-256 is invalid."
        }
        require(prediction.sourceImageSha256.matches(SHA256_PATTERN) &&
            prediction.sourceImageSha256.equals(groundTruth.sourceImageSha256, ignoreCase = true)
        ) { "Prediction and ground truth must reference the exact same screenshot SHA-256." }
        require(prediction.timeframe == groundTruth.timeframe) {
            "Prediction timeframe does not match the ground-truth timeframe."
        }
        require(groundTruth.timeAxisZoneId.isNotBlank() &&
            runCatching { ZoneId.of(groundTruth.timeAxisZoneId) }.isSuccess
        ) { "Ground-truth timezone must be a valid IANA zone." }
        require(prediction.timeAxisZoneId == groundTruth.timeAxisZoneId) {
            "Prediction timezone does not match the labelled screenshot timezone."
        }
        require(prediction.timestampConvention == groundTruth.timestampConvention) {
            "Prediction bar timestamp convention does not match the labelled screenshot convention."
        }
        require(prediction.imageWidthPx == groundTruth.imageWidthPx &&
            prediction.imageHeightPx == groundTruth.imageHeightPx
        ) { "Prediction dimensions differ from the labelled screenshot dimensions." }
        require(prediction.plotBounds == groundTruth.plotBounds) {
            "Prediction plot bounds differ from the independently labelled plot rectangle."
        }

        validateSeries(
            groundTruth.imageWidthPx,
            groundTruth.imageHeightPx,
            groundTruth.plotBounds,
            groundTruth.candles,
            allowEmpty = false,
            label = "ground truth"
        )
        validateSeries(
            prediction.imageWidthPx,
            prediction.imageHeightPx,
            prediction.plotBounds,
            prediction.candles,
            allowEmpty = true,
            label = "prediction"
        )

        val pairs = orderedMatches(
            expected = groundTruth.candles,
            predicted = prediction.candles,
            threshold = boundingBoxIoUThreshold
        )
        val matches = pairs.map { (expectedIndex, predictedIndex, iou) ->
            val expected = groundTruth.candles[expectedIndex].candle
            val actual = prediction.candles[predictedIndex].candle
            BenchmarkCandleMatch(
                expectedIndex = expectedIndex,
                predictedIndex = predictedIndex,
                boundingBoxIoU = iou,
                openAbsoluteError = abs(expected.open - actual.open),
                highAbsoluteError = abs(expected.high - actual.high),
                lowAbsoluteError = abs(expected.low - actual.low),
                closeAbsoluteError = abs(expected.close - actual.close),
                timestampAbsoluteErrorMillis = abs(
                    expected.epochMillis.toDouble() - actual.epochMillis.toDouble()
                )
            )
        }

        val tp = matches.size
        val fp = prediction.candles.size - tp
        val fn = groundTruth.candles.size - tp
        val precision = if (prediction.candles.isEmpty()) 0.0 else tp.toDouble() / prediction.candles.size
        val recall = tp.toDouble() / groundTruth.candles.size
        val f1 = if (precision + recall <= 0.0) 0.0 else 2.0 * precision * recall / (precision + recall)

        fun mean(selector: (BenchmarkCandleMatch) -> Double): Double? =
            matches.takeIf { it.isNotEmpty() }?.map(selector)?.average()

        val openMae = mean { it.openAbsoluteError }
        val highMae = mean { it.highAbsoluteError }
        val lowMae = mean { it.lowAbsoluteError }
        val closeMae = mean { it.closeAbsoluteError }
        val priceErrors = matches.flatMap {
            listOf(it.openAbsoluteError, it.highAbsoluteError, it.lowAbsoluteError, it.closeAbsoluteError)
        }
        val timeErrors = matches.map { it.timestampAbsoluteErrorMillis }
        return ChartExtractionBenchmarkReport(
            datasetId = groundTruth.datasetId,
            annotationProtocolVersion = groundTruth.annotationProtocolVersion,
            extractionVersion = prediction.extractionVersion,
            sourceImageSha256 = groundTruth.sourceImageSha256.lowercase(),
            timeframe = groundTruth.timeframe,
            boundingBoxIoUThreshold = boundingBoxIoUThreshold,
            expectedCandleCount = groundTruth.candles.size,
            detectedCandleCount = prediction.candles.size,
            truePositive = tp,
            falsePositive = fp,
            falseNegative = fn,
            precision = precision,
            recall = recall,
            f1Score = f1,
            exactCandleCountMatch = groundTruth.candles.size == prediction.candles.size,
            absoluteCandleCountError = abs(groundTruth.candles.size - prediction.candles.size),
            meanBoundingBoxIoU = mean { it.boundingBoxIoU },
            openMae = openMae,
            highMae = highMae,
            lowMae = lowMae,
            closeMae = closeMae,
            meanOhlcMae = listOfNotNull(openMae, highMae, lowMae, closeMae)
                .takeIf { it.isNotEmpty() }?.average(),
            meanTimestampErrorMillis = timeErrors.takeIf { it.isNotEmpty() }?.average(),
            maximumPriceError = priceErrors.maxOrNull(),
            maximumTimestampErrorMillis = timeErrors.maxOrNull(),
            matches = matches
        )
    }

    private fun validateSeries(
        imageWidthPx: Int,
        imageHeightPx: Int,
        plotBounds: BenchmarkPixelBounds,
        candles: List<BenchmarkCandle>,
        allowEmpty: Boolean,
        label: String
    ) {
        require(imageWidthPx > 0 && imageHeightPx > 0) { "$label image dimensions must be positive." }
        val imageBounds = BenchmarkPixelBounds(0, 0, imageWidthPx - 1, imageHeightPx - 1)
        require(plotBounds.left < plotBounds.right && plotBounds.top < plotBounds.bottom &&
            plotBounds.isInside(imageBounds)
        ) { "$label plot bounds are invalid." }
        require(allowEmpty || candles.isNotEmpty()) { "$label candle annotations are empty." }
        candles.forEachIndexed { index, item ->
            require(item.pixelBounds.left <= item.pixelBounds.right &&
                item.pixelBounds.top <= item.pixelBounds.bottom &&
                item.pixelBounds.isInside(plotBounds)
            ) { "$label candle box $index is outside the labelled plot rectangle." }
            require(item.candle.isValid()) { "$label candle OHLC/time $index is invalid." }
            if (index > 0) {
                val previous = candles[index - 1]
                require(previous.pixelBounds.left < item.pixelBounds.left &&
                    previous.pixelBounds.right < item.pixelBounds.left
                ) { "$label pixel boxes are not unique, non-overlapping, and left-to-right." }
                require(previous.candle.epochMillis < item.candle.epochMillis) {
                    "$label candle timestamps are not strictly increasing."
                }
            }
        }
    }

    private fun orderedMatches(
        expected: List<BenchmarkCandle>,
        predicted: List<BenchmarkCandle>,
        threshold: Double
    ): List<Triple<Int, Int, Double>> {
        val n = expected.size
        val m = predicted.size
        val dp = Array(n + 1) { Array(m + 1) { MatchCell(0, 0.0, SKIP_EXPECTED) } }
        for (i in 1..n) dp[i][0] = MatchCell(0, 0.0, SKIP_EXPECTED)
        for (j in 1..m) dp[0][j] = MatchCell(0, 0.0, SKIP_PREDICTED)

        for (i in 1..n) {
            for (j in 1..m) {
                var best = dp[i - 1][j].copy(operation = SKIP_EXPECTED)
                val skipPredicted = dp[i][j - 1].copy(operation = SKIP_PREDICTED)
                if (isBetter(skipPredicted, best)) best = skipPredicted

                val iou = intersectionOverUnion(
                    expected[i - 1].pixelBounds,
                    predicted[j - 1].pixelBounds
                )
                if (iou >= threshold) {
                    val previous = dp[i - 1][j - 1]
                    val matched = MatchCell(previous.count + 1, previous.totalIou + iou, MATCH)
                    if (isBetter(matched, best) || sameScore(matched, best)) best = matched
                }
                dp[i][j] = best
            }
        }

        val result = mutableListOf<Triple<Int, Int, Double>>()
        var i = n
        var j = m
        while (i > 0 && j > 0) {
            when (dp[i][j].operation) {
                MATCH -> {
                    val iou = intersectionOverUnion(
                        expected[i - 1].pixelBounds,
                        predicted[j - 1].pixelBounds
                    )
                    result += Triple(i - 1, j - 1, iou)
                    i--
                    j--
                }
                SKIP_EXPECTED -> i--
                SKIP_PREDICTED -> j--
                else -> error("Invalid benchmark matching state.")
            }
        }
        return result.asReversed()
    }

    private fun isBetter(candidate: MatchCell, current: MatchCell): Boolean =
        candidate.count > current.count ||
            candidate.count == current.count &&
            candidate.totalIou > current.totalIou + SCORE_EPSILON

    private fun sameScore(a: MatchCell, b: MatchCell): Boolean =
        a.count == b.count && abs(a.totalIou - b.totalIou) <= SCORE_EPSILON

    private fun intersectionOverUnion(a: BenchmarkPixelBounds, b: BenchmarkPixelBounds): Double {
        val left = max(a.left, b.left)
        val top = max(a.top, b.top)
        val right = min(a.right, b.right)
        val bottom = min(a.bottom, b.bottom)
        if (right < left || bottom < top) return 0.0
        val intersection = (right - left + 1).toLong() * (bottom - top + 1).toLong()
        val union = a.area() + b.area() - intersection
        return if (union <= 0L) 0.0 else intersection.toDouble() / union.toDouble()
    }

    private val SHA256_PATTERN = Regex("[a-fA-F0-9]{64}")
}
