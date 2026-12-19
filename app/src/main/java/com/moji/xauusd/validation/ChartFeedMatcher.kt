package com.moji.xauusd.validation

import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.market.Candle
import kotlin.math.abs

data class FeedMatchCalibration(
    val studyId: String,
    val maximumPriceDifference: Double,
    val maximumTimestampDifferenceMillis: Long,
    val minimumOverlappingCandles: Int,
    val calibrationApproved: Boolean,
    val minimumOverlapRatio: Double = 1.0
)

object ChartFeedMatcher {
    /**
     * Compares already-extracted image candles against a separate provider's closed candles.
     * Thresholds must come from a documented calibration study; no tolerance is invented here.
     */
    fun compare(
        timeframe: Timeframe,
        imageSha256: String,
        extracted: List<Candle>,
        reference: List<Candle>,
        provider: String,
        calibration: FeedMatchCalibration
    ): ChartFeedMatch {
        require(calibration.studyId.isNotBlank())
        require(calibration.maximumPriceDifference.isFinite() && calibration.maximumPriceDifference >= 0.0)
        require(calibration.maximumTimestampDifferenceMillis >= 0L)
        require(calibration.minimumOverlappingCandles >= 2)
        require(calibration.minimumOverlapRatio.isFinite() && calibration.minimumOverlapRatio in 0.0..1.0)
        require(extracted.all { it.isValid() } && reference.all { it.isValid() })
        require(extracted.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis })
        require(reference.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis })
        require(imageSha256.matches(Regex("[a-fA-F0-9]{64}")))
        require(provider.isNotBlank())
        val usedReferenceTimes = mutableSetOf<Long>()
        val overlaps = extracted.mapNotNull { image ->
            val nearest = reference.asSequence()
                .filter { it.epochMillis !in usedReferenceTimes }
                .minByOrNull { abs(it.epochMillis - image.epochMillis) }
                ?: return@mapNotNull null
            val timeDifference = abs(nearest.epochMillis - image.epochMillis)
            if (timeDifference > calibration.maximumTimestampDifferenceMillis) return@mapNotNull null
            usedReferenceTimes += nearest.epochMillis
            Triple(image, nearest, timeDifference)
        }
        val worstOhlcDifference = overlaps.maxOfOrNull { (image, market, _) ->
            maxOf(
                abs(image.open - market.open), abs(image.high - market.high),
                abs(image.low - market.low), abs(image.close - market.close)
            )
        } ?: Double.POSITIVE_INFINITY
        val maxTimeDifference = overlaps.maxOfOrNull { it.third } ?: Long.MAX_VALUE
        val overlapRatio = if (extracted.isNotEmpty()) overlaps.size.toDouble() / extracted.size else 0.0
        val enough = overlaps.size >= calibration.minimumOverlappingCandles && overlapRatio >= calibration.minimumOverlapRatio
        val matched = calibration.calibrationApproved && enough &&
            worstOhlcDifference <= calibration.maximumPriceDifference &&
            maxTimeDifference <= calibration.maximumTimestampDifferenceMillis
        return ChartFeedMatch(
            timeframe, imageSha256, provider, calibration.studyId, matched, worstOhlcDifference,
            calibration.maximumPriceDifference, maxTimeDifference,
            calibration.maximumTimestampDifferenceMillis,
            verified = calibration.calibrationApproved && enough,
            overlapCount = overlaps.size,
            extractedCount = extracted.size,
            overlapRatio = overlapRatio,
            minimumOverlapRatio = calibration.minimumOverlapRatio
        )
    }
}
