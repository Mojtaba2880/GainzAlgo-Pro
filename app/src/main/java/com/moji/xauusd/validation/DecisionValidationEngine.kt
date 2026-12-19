package com.moji.xauusd.validation

import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.image.ChartTextAssessment
import com.moji.xauusd.market.Candle
import com.moji.xauusd.market.MarketFeedSnapshot
import com.moji.xauusd.market.NewsFilterResult
import com.moji.xauusd.market.NewsFilterStatus
import com.moji.xauusd.risk.RiskRewardPlan

internal fun hasFreshLastCandleClose(
    candles: List<Candle>,
    intervalMillis: Long,
    nowMillis: Long,
    futureSkewMillis: Long = 30_000L,
    maximumAgeIntervals: Long = 2L
): Boolean {
    if (candles.isEmpty() || intervalMillis <= 0L || nowMillis <= 0L ||
        futureSkewMillis < 0L || maximumAgeIntervals < 0L
    ) return false

    val lastCloseMillis = try {
        Math.addExact(candles.last().epochMillis, intervalMillis)
    } catch (_: ArithmeticException) {
        return false
    }
    if (lastCloseMillis <= 0L) return false

    val latestAllowed = if (futureSkewMillis > Long.MAX_VALUE - nowMillis) {
        Long.MAX_VALUE
    } else {
        nowMillis + futureSkewMillis
    }
    if (lastCloseMillis > latestAllowed) return false

    val maximumAgeMillis = if (maximumAgeIntervals > Long.MAX_VALUE / intervalMillis) {
        Long.MAX_VALUE
    } else {
        maximumAgeIntervals * intervalMillis
    }
    // Both timestamps are positive and lastCloseMillis is bounded by now+futureSkew,
    // so this subtraction cannot overflow.
    return nowMillis - lastCloseMillis <= maximumAgeMillis
}

/**
 * Pixel bounds are inclusive and expressed in the decoded source image coordinate space.
 * A partially clipped candle at the left/right edge is still countable when its visible
 * body or wick is positively identified; its bounds are clipped to the plot rectangle.
 */
data class ImagePixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    // Bounds are inclusive: a one-pixel-wide wick or one-pixel-high body is valid.
    fun hasArea(): Boolean = left <= right && top <= bottom

    // The main chart plot itself must span a two-dimensional region.
    fun hasPositiveArea(): Boolean = left < right && top < bottom

    fun isInside(other: ImagePixelBounds): Boolean =
        hasArea() && other.hasArea() &&
            left >= other.left && top >= other.top &&
            right <= other.right && bottom <= other.bottom
}

/**
 * One pixel detection box per candle visibly present in the image's main price plot.
 * No bars outside these boxes may be synthesized, inferred, backfilled or appended.
 */
data class VisibleCandleCountEvidence(
    val sourceImageSha256: String,
    val plotBounds: ImagePixelBounds,
    /** Ordered from the leftmost visible candle to the rightmost visible candle. */
    val candleBounds: List<ImagePixelBounds>,
    val detectorVersion: String,
    val verified: Boolean
) {
    val visibleCandleCount: Int get() = candleBounds.size
}

data class CandleExtractionEvidence(
    val timeframe: Timeframe,
    val sourceImageSha256: String,
    val candles: List<Candle>,
    val visibleCandleCountEvidence: VisibleCandleCountEvidence,
    val verified: Boolean,
    val extractionVersion: String,
    val calibrationThresholdStudyId: String,
    val calibrationThresholdStudyPassed: Boolean
)

data class ChartFeedMatch(
    val timeframe: Timeframe,
    val imageSha256: String,
    val provider: String,
    val calibrationStudyId: String,
    val matched: Boolean,
    val priceDifference: Double,
    val allowedPriceDifference: Double,
    val timestampDifferenceMillis: Long,
    val allowedTimestampDifferenceMillis: Long,
    val verified: Boolean,
    val overlapCount: Int,
    val extractedCount: Int,
    /** Worst per-candle OHLC price deviation across the exact matched screenshot candles. */
    val priceDifference: Double,
    val overlapRatio: Double,
    val minimumOverlapRatio: Double,
    /** Exact, chronological timestamps shared by the screenshot-derived candles and reference feed. */
    val matchedCandleTimestampsMillis: List<Long> = emptyList()
)

data class StatisticalValidationEvidence(
    val strategyVersion: String,
    val datasetId: String,
    val periodStartMillis: Long,
    val periodEndMillis: Long,
    val outOfSampleTradeCount: Int,
    val minimumRequiredOutOfSampleTrades: Int,
    val calibrationSampleCount: Int,
    val minimumRequiredCalibrationSamples: Int,
    val walkForwardFoldCount: Int,
    val minimumRequiredWalkForwardFolds: Int,
    val sampleSizeStudyId: String,
    val calibrationStudyId: String,
    val costModelVersion: String,
    val minimumSampleStudyApproved: Boolean,
    val calibrationSetIndependent: Boolean,
    val executionCostsIncluded: Boolean,
    val winRate: Double?,
    val expectancyR: Double?,
    val expectancyLowerConfidenceBoundR: Double?,
    val profitFactor: Double?,
    val profitFactorLowerConfidenceBound: Double?,
    val maxDrawdownR: Double?,
    val confidenceIntervalMethod: String,
    val brierScore: Double?,
    val validationReportHash: String
)

data class DecisionEvidence(
    val images: Map<Timeframe, ChartImageRecord>,
    val ocr: Map<Timeframe, ChartTextAssessment>,
    val extraction: Map<Timeframe, CandleExtractionEvidence>,
    val feed: MarketFeedSnapshot?,
    val feedMatches: Map<Timeframe, ChartFeedMatch>,
    val news: NewsFilterResult?,
    val statistics: StatisticalValidationEvidence?,
    val riskReward: RiskRewardPlan?,
    val executionTimeframe: Timeframe,
    val selectedScenarioDirection: com.moji.xauusd.market.Direction?,
    val bullishScenarioEvaluated: Boolean,
    val bearishScenarioEvaluated: Boolean,
    val independentReviewPassed: Boolean
)

data class DecisionValidationResult(val mayIssueSignal: Boolean, val reasons: List<String>)

/** Independent fail-closed validation immediately before a signal can be rendered. */
object DecisionValidationEngine {
    private val required = listOf(Timeframe.H4, Timeframe.H1, Timeframe.M15, Timeframe.M5)

    fun evaluate(evidence: DecisionEvidence, nowMillis: Long = System.currentTimeMillis()): DecisionValidationResult {
        val reasons = mutableListOf<String>()
        if (nowMillis <= 0L) reasons += "زمان مرجع تصمیم معتبر نیست."
        val latestAllowedTimestamp = if (nowMillis > 0L && nowMillis > Long.MAX_VALUE - 30_000L) {
            Long.MAX_VALUE
        } else {
            nowMillis + 30_000L
        }
        if (evidence.executionTimeframe != Timeframe.M5) reasons += "تایم ورود فقط باید M5 باشد."
        if (evidence.selectedScenarioDirection == null ||
            evidence.selectedScenarioDirection == com.moji.xauusd.market.Direction.NEUTRAL
        ) reasons += "جهت سناریوی منتخب باید صریح و معتبر باشد."
        val requiredWithOptionalDaily = if (Timeframe.D1 in evidence.images) listOf(Timeframe.D1) + required else required
        requiredWithOptionalDaily.forEach { timeframe ->
            val image = evidence.images[timeframe]
            if (image == null) {
                reasons += "تصویر $timeframe موجود نیست."
                return@forEach
            }
            if (!image.horizontalLayout || !image.resolutionAdequate || image.widthPx <= 0 || image.heightPx <= 0 ||
                !image.sha256.matches(Regex("[a-fA-F0-9]{64}"))
            ) reasons += "کیفیت یا یکپارچگی تصویر $timeframe کافی نیست."
            val ocr = evidence.ocr[timeframe]
            val axisLabelsValid = ocr != null && if (timeframe == Timeframe.D1) {
                ocr.dateLabels.size >= 2
            } else {
                ocr.timeLabels.size >= 2
            }
            if (ocr == null || !ocr.accepted || ocr.detectedSymbol != "XAUUSD" ||
                ocr.detectedTimeframe != timeframe.name || ocr.priceLabels.size < 2 || !axisLabelsValid
            ) {
                reasons += "نماد/تایم‌فریم/محورهای تصویر $timeframe با اطمینان تأیید نشده‌اند."
            }
            val extracted = evidence.extraction[timeframe]
            val visibleCount = extracted?.visibleCandleCountEvidence
            val visibleCountIsExact = extracted != null && visibleCount != null &&
                visibleCount.verified &&
                visibleCount.sourceImageSha256 == image.sha256 &&
                visibleCount.detectorVersion.isNotBlank() &&
                visibleCount.visibleCandleCount > 0 &&
                visibleCount.candleBounds.size == extracted.candles.size &&
                visibleCount.plotBounds.left >= 0 && visibleCount.plotBounds.top >= 0 &&
                visibleCount.plotBounds.right < image.widthPx &&
                visibleCount.plotBounds.bottom < image.heightPx &&
                visibleCount.plotBounds.hasPositiveArea() &&
                visibleCount.candleBounds.all { it.isInside(visibleCount.plotBounds) } &&
                visibleCount.candleBounds.zipWithNext().all { (left, right) ->
                    left.left < right.left && left.right < right.left
                }
            if (extracted == null || !visibleCountIsExact ||
                !extracted.verified || extracted.timeframe != timeframe ||
                extracted.sourceImageSha256 != image.sha256 || extracted.extractionVersion.isBlank() ||
                extracted.calibrationThresholdStudyId.isBlank() || !extracted.calibrationThresholdStudyPassed ||
                extracted.candles.any { !it.isValid() } ||
                !extracted.candles.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis } ||
                extracted.candles.any { it.epochMillis % intervalMillis(timeframe) != 0L } ||
                !hasFreshLastCandleClose(extracted.candles, intervalMillis(timeframe), nowMillis)
            ) reasons += "تعداد و استخراج کندل‌های قابل‌مشاهدهٔ تصویر $timeframe دقیق و معتبر نیست؛ هیچ کندلی خارج از کادر تصویر مجاز نیست."
            val match = evidence.feedMatches[timeframe]
            val extractedTimestamps = extracted?.candles?.map { it.epochMillis }
            val referenceBarsForMatch = evidence.feed?.candlesByTimeframe?.get(timeframe.name)
            // Aggregate overlap counts are insufficient: prove the exact one-to-one timestamp
            // mapping for every candle visible in this screenshot. Extra feed history is never
            // part of the screenshot-derived sequence.
            val alignedReferenceBars = extracted?.candles?.map { screenshotCandle ->
                referenceBarsForMatch
                    ?.filter { it.epochMillis == screenshotCandle.epochMillis }
                    ?.singleOrNull()
            }
            val exactTimestampOverlap = extractedTimestamps != null &&
                match != null &&
                referenceBarsForMatch != null &&
                extractedTimestamps.isNotEmpty() &&
                extractedTimestamps.distinct().size == extractedTimestamps.size &&
                match.matchedCandleTimestampsMillis == extractedTimestamps &&
                alignedReferenceBars != null &&
                alignedReferenceBars.size == extractedTimestamps.size &&
                alignedReferenceBars.all { it != null }

            // Matching timestamps alone is not enough: verify every extracted candle's
            // OHLC against the one and only reference bar at that timestamp. priceDifference
            // records the worst per-field deviation across the entire visible screenshot set.
            val calculatedWorstOhlcDifference = if (
                exactTimestampOverlap && extracted != null && alignedReferenceBars != null
            ) {
                extracted.candles.indices.maxOf { index ->
                    val screenshotCandle = extracted.candles[index]
                    val referenceCandle = alignedReferenceBars[index]!!
                    maxOf(
                        kotlin.math.abs(screenshotCandle.open - referenceCandle.open),
                        kotlin.math.abs(screenshotCandle.high - referenceCandle.high),
                        kotlin.math.abs(screenshotCandle.low - referenceCandle.low),
                        kotlin.math.abs(screenshotCandle.close - referenceCandle.close)
                    )
                }
            } else {
                Double.POSITIVE_INFINITY
            }
            val reportedOhlcDifferenceIsConsistent = match != null &&
                calculatedWorstOhlcDifference.isFinite() &&
                match.priceDifference.isFinite() &&
                kotlin.math.abs(match.priceDifference - calculatedWorstOhlcDifference) <=
                    1e-9 * maxOf(1.0, calculatedWorstOhlcDifference, match.priceDifference)

            if (match == null || !match.verified || !match.matched || match.timeframe != timeframe ||
                match.imageSha256 != image.sha256 || match.provider.isBlank() || match.calibrationStudyId.isBlank() ||
                !match.priceDifference.isFinite() || !match.allowedPriceDifference.isFinite() ||
                match.allowedPriceDifference < 0.0 || match.priceDifference < 0.0 ||
                match.priceDifference > match.allowedPriceDifference ||
                !reportedOhlcDifferenceIsConsistent ||
                calculatedWorstOhlcDifference > match.allowedPriceDifference ||
                match.timestampDifferenceMillis < 0L ||
                match.timestampDifferenceMillis > match.allowedTimestampDifferenceMillis ||
                visibleCount == null || match.overlapCount != visibleCount.visibleCandleCount ||
                match.extractedCount != visibleCount.visibleCandleCount ||
                !exactTimestampOverlap ||
                !match.overlapRatio.isFinite() || match.overlapRatio != 1.0 ||
                !match.minimumOverlapRatio.isFinite() ||
                match.minimumOverlapRatio !in 0.0..1.0 || match.overlapRatio !in match.minimumOverlapRatio..1.0
            ) reasons += "تطبیق تصویر $timeframe با فید مستقل معتبر نیست یا تعداد/قیمت کندل‌های آن با کندل‌های قابل‌مشاهده در تصویر برابر نیست."
        }
        val feedTimeframes = buildList {
            if (Timeframe.D1 in evidence.images) add("D1" to 86_400_000L)
            addAll(listOf("H4" to 14_400_000L, "H1" to 3_600_000L, "M15" to 900_000L, "M5" to 300_000L))
        }
        val feed = evidence.feed
        if (feed == null || !feed.verified || feed.errors.isNotEmpty() || feed.quote == null ||
            feed.quote.symbol != "XAUUSD" || feed.quote.stale ||
            !feed.quote.marketState.equals("open", ignoreCase = true) ||
            feed.quote.quoteAgeSeconds !in 0L..300L || feed.quote.timestampMillis <= 0L || feed.quote.source.isBlank() ||
            !feed.quote.bid.isFinite() || !feed.quote.ask.isFinite() || !feed.quote.mid.isFinite() ||
            !feed.quote.spread.isFinite() || feed.quote.bid <= 0.0 || feed.quote.ask < feed.quote.bid ||
            feed.quote.mid !in feed.quote.bid..feed.quote.ask || feed.quote.spread < 0.0 ||
            feed.fetchedAtMillis <= 0L || feed.fetchedAtMillis > latestAllowedTimestamp ||
            nowMillis - feed.fetchedAtMillis > 5 * 60_000L ||
            feed.quote.timestampMillis > latestAllowedTimestamp ||
            nowMillis - feed.quote.timestampMillis > 300_000L ||
            feedTimeframes.any { (tf, interval) ->
                val bars = feed.candlesByTimeframe[tf]
                bars == null || bars.size < 50 ||
                    bars.any { !it.isValid() || it.epochMillis % interval != 0L } ||
                    !bars.zipWithNext().all { (a, b) -> b.epochMillis > a.epochMillis } ||
                    !hasFreshLastCandleClose(bars, interval, nowMillis)
            }
        ) reasons += "فید مستقل XAUUSD تازه و معتبر نیست."

        if (evidence.news?.status != NewsFilterStatus.CLEAR || feed?.newsFilter?.status != NewsFilterStatus.CLEAR) {
            reasons += "فیلتر خبر USD وضعیت CLEAR و زمان‌دار ندارد."
        }
        val stats = evidence.statistics
        if (stats == null || stats.strategyVersion.isBlank() || stats.datasetId.isBlank() ||
            stats.validationReportHash.isBlank() || stats.periodStartMillis <= 0L ||
            stats.periodEndMillis <= stats.periodStartMillis || stats.periodEndMillis > latestAllowedTimestamp ||
            stats.sampleSizeStudyId.isBlank() || stats.calibrationStudyId.isBlank() || stats.costModelVersion.isBlank() ||
            stats.minimumRequiredOutOfSampleTrades <= 0 ||
            stats.outOfSampleTradeCount < stats.minimumRequiredOutOfSampleTrades ||
            stats.minimumRequiredCalibrationSamples <= 0 ||
            stats.calibrationSampleCount < stats.minimumRequiredCalibrationSamples ||
            stats.minimumRequiredWalkForwardFolds <= 0 ||
            stats.walkForwardFoldCount < stats.minimumRequiredWalkForwardFolds ||
            !stats.minimumSampleStudyApproved || !stats.calibrationSetIndependent ||
            !stats.executionCostsIncluded ||
            stats.validationReportHash.matches(Regex("[a-fA-F0-9]{64}")).not() ||
            stats.winRate == null || !stats.winRate.isFinite() || stats.winRate !in 0.0..1.0 ||
            stats.expectancyR == null || !stats.expectancyR.isFinite() || stats.expectancyR <= 0.0 ||
            stats.expectancyLowerConfidenceBoundR == null || !stats.expectancyLowerConfidenceBoundR.isFinite() ||
            stats.expectancyLowerConfidenceBoundR <= 0.0 ||
            stats.profitFactor == null || !stats.profitFactor.isFinite() || stats.profitFactor <= 1.0 ||
            stats.profitFactorLowerConfidenceBound == null || !stats.profitFactorLowerConfidenceBound.isFinite() ||
            stats.profitFactorLowerConfidenceBound <= 1.0 ||
            stats.maxDrawdownR == null || !stats.maxDrawdownR.isFinite() || stats.maxDrawdownR < 0.0 ||
            stats.confidenceIntervalMethod.isBlank() ||
            stats.brierScore == null || !stats.brierScore.isFinite() || stats.brierScore !in 0.0..1.0
        ) reasons += "اعتبارسنجی آماری مستقل، خارج از نمونه و همراه با هزینه اجرا کامل نیست."

        val risk = evidence.riskReward
        if (risk != null && evidence.selectedScenarioDirection != null &&
            risk.direction != evidence.selectedScenarioDirection
        ) reasons += "جهت طرح ریسک/بازده با سناریوی منتخب مطابقت ندارد."
        val riskSign = when (risk?.direction) {
            com.moji.xauusd.market.Direction.BULLISH -> 1.0
            com.moji.xauusd.market.Direction.BEARISH -> -1.0
            else -> 0.0
        }
        fun approximatelyEqual(actual: Double, expected: Double): Boolean {
            if (!actual.isFinite() || !expected.isFinite()) return false
            val tolerance = 1e-8 * maxOf(1.0, kotlin.math.abs(actual), kotlin.math.abs(expected))
            return kotlin.math.abs(actual - expected) <= tolerance
        }
        val expectedStopDistance = if (risk == null) Double.NaN else
            riskSign * (risk.entryPrice - risk.stopPrice)
        val expectedTarget1Reward = if (risk == null) Double.NaN else
            riskSign * (risk.target1Price - risk.entryPrice)
        val expectedTarget2Reward = if (risk == null) Double.NaN else
            riskSign * (risk.target2Price - risk.entryPrice)
        val expectedBreakEvenStop = if (risk == null) Double.NaN else
            risk.entryPrice + riskSign * risk.totalRoundTripCost
        if (risk == null || !risk.valid || risk.errors.isNotEmpty() ||
            listOf(risk.entryPrice, risk.stopPrice, risk.target1Price, risk.target2Price,
                risk.stopDistance, risk.totalRoundTripCost, risk.netRiskPerUnit,
                risk.target1NetReward, risk.target2NetReward, risk.target1R, risk.target2R,
                risk.riskFreeTriggerPrice, risk.netBreakEvenStopPrice, risk.partialExitFractionAtTarget1
            ).any { !it.isFinite() } ||
            riskSign == 0.0 ||
            listOf(risk.entryPrice, risk.stopPrice, risk.target1Price, risk.target2Price,
                risk.riskFreeTriggerPrice, risk.netBreakEvenStopPrice).any { it <= 0.0 } ||
            (risk.direction == com.moji.xauusd.market.Direction.BULLISH &&
                !(risk.stopPrice < risk.entryPrice && risk.entryPrice < risk.riskFreeTriggerPrice &&
                    risk.riskFreeTriggerPrice < risk.target1Price && risk.target1Price < risk.target2Price)) ||
            (risk.direction == com.moji.xauusd.market.Direction.BEARISH &&
                !(risk.stopPrice > risk.entryPrice && risk.entryPrice > risk.riskFreeTriggerPrice &&
                    risk.riskFreeTriggerPrice > risk.target1Price && risk.target1Price > risk.target2Price)) ||
            risk.totalRoundTripCost < 0.0 ||
            risk.stopDistance <= 0.0 || !approximatelyEqual(risk.stopDistance, expectedStopDistance) ||
            risk.netRiskPerUnit <= 0.0 ||
            !approximatelyEqual(risk.netRiskPerUnit, risk.stopDistance + risk.totalRoundTripCost) ||
            risk.target1NetReward <= 0.0 || risk.target2NetReward <= risk.target1NetReward ||
            !approximatelyEqual(risk.target1NetReward, expectedTarget1Reward - risk.totalRoundTripCost) ||
            !approximatelyEqual(risk.target2NetReward, expectedTarget2Reward - risk.totalRoundTripCost) ||
            risk.target1R <= 0.0 || risk.target2R <= risk.target1R ||
            !approximatelyEqual(risk.target1R, risk.target1NetReward / risk.netRiskPerUnit) ||
            !approximatelyEqual(risk.target2R, risk.target2NetReward / risk.netRiskPerUnit) ||
            !approximatelyEqual(risk.netBreakEvenStopPrice, expectedBreakEvenStop) ||
            risk.partialExitFractionAtTarget1 !in 0.0..1.0 ||
            risk.partialExitFractionAtTarget1 == 0.0 || risk.partialExitFractionAtTarget1 == 1.0
        ) reasons += "طرح ریسک/بازده با هزینه‌های اجرا معتبر نیست."
        if (!evidence.bullishScenarioEvaluated || !evidence.bearishScenarioEvaluated) {
            reasons += "هر دو سناریوی صعودی و نزولی باید مستقل ارزیابی شوند."
        }
        if (!evidence.independentReviewPassed) reasons += "بازبینی نهایی مستقل تأیید نشده است."

        return DecisionValidationResult(reasons.isEmpty(), reasons)
    }

    private fun intervalMillis(timeframe: Timeframe): Long = when (timeframe) {
        Timeframe.D1 -> 86_400_000L
        Timeframe.H4 -> 14_400_000L
        Timeframe.H1 -> 3_600_000L
        Timeframe.M15 -> 900_000L
        Timeframe.M5 -> 300_000L
    }
}
