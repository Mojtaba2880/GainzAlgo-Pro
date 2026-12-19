package com.moji.xauusd.validation

import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.market.Candle
import kotlin.math.abs

data class FeedMatchCalibration(
    val studyId: String,
    val maximumMeanAbsolutePriceDifference: Double,
    val maximumTimestampDifferenceMillis: Long,
    val minimumOverlappingCandles: Int,
    val calibrationApproved: Boolean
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
        require(calibration.maximumMeanAbsolutePriceDifference.isFinite() && calibration.maximumMeanAbsolutePriceDifference >= 0.0)
        require(calibration.maximumTimestampDifferenceMillis >= 0L)
        require(calibration.minimumOverlappingCandles >= 2)
        val byTime = reference.associateBy { it.epochMillis }
        val overlaps = extracted.mapNotNull { image ->
            val market = byTime[image.epochMillis] ?: return@mapNotNull null
            image to market
        }
        val meanDifference = overlaps.takeIf { it.isNotEmpty() }?.map { (image, market) ->
            (abs(image.open - market.open) + abs(image.high - market.high) +
                abs(image.low - market.low) + abs(image.close - market.close)) / 4.0
        }?.average() ?: Double.POSITIVE_INFINITY
        val maxTimeDifference = extracted.mapNotNull { image ->
            reference.minOfOrNull { abs(it.epochMillis - image.epochMillis) }
        }.maxOrNull() ?: Long.MAX_VALUE
        val enough = overlaps.size >= calibration.minimumOverlappingCandles
        val matched = calibration.calibrationApproved && enough &&
            meanDifference <= calibration.maximumMeanAbsolutePriceDifference &&
            maxTimeDifference <= calibration.maximumTimestampDifferenceMillis
        return ChartFeedMatch(
            timeframe, imageSha256, provider, matched, meanDifference,
            calibration.maximumMeanAbsolutePriceDifference, maxTimeDifference,
            calibration.maximumTimestampDifferenceMillis,
            verified = calibration.calibrationApproved && enough && imageSha256.isNotBlank() && provider.isNotBlank()
        )
    }
}
