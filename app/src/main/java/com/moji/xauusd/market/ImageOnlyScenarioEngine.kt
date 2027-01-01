package com.moji.xauusd.market

import java.time.ZoneId
import com.moji.xauusd.image.ScreenshotExtractionCandidate

data class ScreenshotPixelBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    fun hasArea(): Boolean = left <= right && top <= bottom

    fun isInside(other: ScreenshotPixelBounds): Boolean =
        hasArea() && other.hasArea() &&
            left >= other.left && top >= other.top &&
            right <= other.right && bottom <= other.bottom
}

/**
 * OHLC series extracted only from one user-supplied chart screenshot.
 * Every visible candle must map one-to-one to a unique in-plot pixel box.
 * No external feed bars may be appended, substituted, or used to repair this series.
 */
data class ScreenshotTimeframeData(
    val timeframe: String,
    val sourceImageSha256: String,
    /** Explicit IANA timezone selected for this exact screenshot's time axis. */
    val timeAxisZoneId: String,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val plotBounds: ScreenshotPixelBounds,
    val candlePixelBounds: List<ScreenshotPixelBounds>,
    val visibleCandleCount: Int,
    val candles: List<Candle>,
    /** Complete partition of visible bars; each segment is contiguous in timeframe time. */
    val segments: List<CandleIndexSegment>,
    val lastVisibleCandleClosed: Boolean,
    val extractionVerified: Boolean,
    val priceAxisCalibrationVerified: Boolean,
    val timeAxisCalibrationVerified: Boolean
)

data class ScenarioCase(
    val direction: Direction,
    val strengthPercent: Double,
    val evidence: List<String>,
    val activationLevel: Double?,
    val invalidationLevel: Double?,
    val targetCandidates: List<Double>,
    val activationCondition: String,
    val invalidationCondition: String
)

data class ImageOnlyScenarioAssessment(
    val referencePrice: Double,
    val bullish: ScenarioCase,
    val bearish: ScenarioCase,
    val noTradePercent: Double,
    val scoreLabel: String,
    val limitations: List<String>,
    /** Descriptive chart-timezone/session statistics from the latest contiguous screenshot-derived M5 segment. */
    val temporalAnalysis: TemporalAnalysisSnapshot
)

sealed interface ImageOnlyScenarioResult {
    data class Valid(val assessment: ImageOnlyScenarioAssessment) : ImageOnlyScenarioResult
    data class Rejected(val reasons: List<String>) : ImageOnlyScenarioResult
}

/**
 * Produces relative scenario-evidence strength from screenshot-derived OHLC only.
 *
 * Percentages are normalized evidence scores, NOT calibrated probabilities of profit,
 * price direction, or target reach. A separate untouched validation dataset is required
 * before any statistical-probability claim can be made.
 */
object ImageOnlyScenarioEngine {
    private val requiredTimeframes = listOf("H4", "H1", "M15", "M5")

    fun analyze(
        screenshots: Map<String, ScreenshotTimeframeData>
    ): ImageOnlyScenarioResult = analyzeInternal(screenshots, candidatePreview = false)

    /**
     * Non-trading preview from screenshot OHLC candidates.
     * The rightmost visible candle is dropped because a static screenshot cannot prove it
     * has closed. Every retained candle therefore has a later visible candle to its right.
     * This method never creates VerifiedScreenshotExtraction evidence.
     */
    fun analyzeCandidatePreview(
        candidates: Map<String, ScreenshotExtractionCandidate>
    ): ImageOnlyScenarioResult {
        val converted = linkedMapOf<String, ScreenshotTimeframeData>()
        val conversionWarnings = mutableListOf<String>()
        var m5Failure: String? = null
        candidates.forEach { (key, candidate) ->
            val conversion = runCatching {
                require(key == candidate.timeframe.name) {
                    "کلید تایم‌فریم $key با کاندیدای ${candidate.timeframe.name} مطابقت ندارد."
                }
                candidate.toPreviewData()
            }
            conversion.onSuccess { converted[key] = it }
                .onFailure { error ->
                    val reason = error.message ?: "خطای نامشخص"
                    if (key == "M5") m5Failure = reason
                    else conversionWarnings += "$key: $reason؛ تایم‌فریم اختیاری کنار گذاشته شد."
                }
        }
        if ("M5" !in candidates || m5Failure != null || "M5" !in converted) {
            return ImageOnlyScenarioResult.Rejected(
                listOf("تصویر M5 برای پیش‌نمایش معتبر نیست: ${m5Failure ?: "تصویر M5 موجود نیست."}")
            )
        }
        return analyzeInternal(
            converted, candidatePreview = true, candidatePreviewWarnings = conversionWarnings
        )
    }

    private fun ScreenshotExtractionCandidate.toPreviewData(): ScreenshotTimeframeData {
        require(timeAxisZoneId.isNotBlank()) {
            "منطقهٔ زمانی صریح برای تصویر ${timeframe.name} ثبت نشده است."
        }
        require(candles.size >= 2 && detectedCandleCount == candles.size &&
            candlePixelBounds.size == candles.size
        ) {
            "تعداد OHLC، کاندیداهای پیکسلی و شمارش تصویر ${timeframe.name} برابر نیست."
        }
        require(segments.isNotEmpty() && segments.last().lastIndex == candles.lastIndex) {
            "مرزبندی کندل‌های ${timeframe.name} آخرین کندل قابل‌مشاهده را پوشش نمی‌دهد."
        }
        val retainedCount = candles.size - 1
        val retainedSegments = segments.mapIndexed { index, segment ->
            if (index == segments.lastIndex) segment.copy(lastIndex = segment.lastIndex - 1) else segment
        }
        require(retainedSegments.last().candleCount > 0) {
            "پس از کنارگذاشتن کندل آخر، دادهٔ پیوسته‌ای برای ${timeframe.name} باقی نماند."
        }
        return ScreenshotTimeframeData(
            timeframe = timeframe.name,
            sourceImageSha256 = sourceImageSha256,
            timeAxisZoneId = timeAxisZoneId,
            imageWidthPx = imageWidthPx,
            imageHeightPx = imageHeightPx,
            plotBounds = ScreenshotPixelBounds(plotBounds.left, plotBounds.top, plotBounds.right, plotBounds.bottom),
            candlePixelBounds = candlePixelBounds.dropLast(1).map {
                ScreenshotPixelBounds(it.left, it.highY, it.right, it.lowY)
            },
            visibleCandleCount = retainedCount,
            candles = candles.dropLast(1),
            segments = retainedSegments,
            // The retained rightmost bar is followed by the discarded visible bar, so it is closed.
            lastVisibleCandleClosed = true,
            extractionVerified = false,
            priceAxisCalibrationVerified = false,
            timeAxisCalibrationVerified = false
        )
    }

    private fun analyzeInternal(
        screenshots: Map<String, ScreenshotTimeframeData>,
        candidatePreview: Boolean,
        candidatePreviewWarnings: List<String> = emptyList()
    ): ImageOnlyScenarioResult {
        val optionalDailyRejection = screenshots["D1"]?.let {
            optionalDailyRejection(it, candidatePreview)
        }
        var usableScreenshots = if (optionalDailyRejection != null) screenshots - "D1" else screenshots
        val errors = mutableListOf<String>()
        val previewInputWarnings = if (candidatePreview) {
            listOf("H4", "H1", "M15")
                .filter { it !in usableScreenshots }
                .map { "تصویر $it در پیش‌نمایش موجود نیست؛ تحلیل با تایم‌فریم‌های خوانا ادامه یافت." } +
                candidatePreviewWarnings
        } else emptyList()
        val repeatedSourceHashes = usableScreenshots.values
            .groupBy { it.sourceImageSha256.lowercase() }
            .filterValues { it.size > 1 }
        if (repeatedSourceHashes.isNotEmpty()) {
            errors += "یک تصویر تکراری نمی‌تواند دادهٔ چند تایم‌فریم را تأمین کند."
        }
        (if (candidatePreview) listOf("M5") else requiredTimeframes)
            .filter { it !in usableScreenshots }
            .forEach { errors += "تصویر تایم‌فریم $it موجود نیست." }

        val validatedScreenshots = usableScreenshots.toMutableMap()
        val candidateFrameWarnings = mutableListOf<String>()
        usableScreenshots.toMap().forEach { (key, data) ->
            val frameErrors = mutableListOf<String>()
            if (key != data.timeframe) frameErrors += "کلید تایم‌فریم $key با دادهٔ ${data.timeframe} یکسان نیست."
            if (data.timeframe !in setOf("D1", "H4", "H1", "M15", "M5")) {
                frameErrors += "تایم‌فریم ${data.timeframe} پشتیبانی نمی‌شود."
            }
            if (runCatching { ZoneId.of(data.timeAxisZoneId) }.isFailure) {
                frameErrors += "منطقهٔ زمانی نمودار $key نامعتبر است؛ منطقهٔ زمانی باید صریح و معتبر باشد."
            }
            if (!data.sourceImageSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
                frameErrors += "شناسهٔ تصویر $key معتبر نیست."
            }
            if (data.imageWidthPx <= 0 || data.imageHeightPx <= 0 ||
                data.plotBounds.left < 0 || data.plotBounds.top < 0 ||
                data.plotBounds.right >= data.imageWidthPx ||
                data.plotBounds.bottom >= data.imageHeightPx ||
                data.plotBounds.left >= data.plotBounds.right ||
                data.plotBounds.top >= data.plotBounds.bottom
            ) frameErrors += "محدودهٔ نمودار تصویر $key معتبر نیست."
            if (!candidatePreview && !data.extractionVerified) frameErrors += "استخراج کندل‌های تصویر $key تأیید نشده است."
            if (!candidatePreview && !data.priceAxisCalibrationVerified) frameErrors += "کالیبراسیون محور قیمت تصویر $key تأیید نشده است."
            if (!candidatePreview && !data.timeAxisCalibrationVerified) frameErrors += "کالیبراسیون محور زمان تصویر $key تأیید نشده است."
            if (data.visibleCandleCount <= 0 ||
                data.visibleCandleCount != data.candles.size ||
                data.visibleCandleCount != data.candlePixelBounds.size
            ) {
                frameErrors += "تعداد جعبه‌های پیکسلی کندل‌ها و OHLC تایم‌فریم $key دقیقاً برابر نیست."
            }
            if (!data.lastVisibleCandleClosed) {
                frameErrors += "آخرین کندل قابل‌مشاهدهٔ تصویر $key هنوز بسته نشده؛ ورود بر اساس کندل ناتمام ممنوع است."
            }
            if (data.candlePixelBounds.any { !it.isInside(data.plotBounds) } ||
                !data.candlePixelBounds.zipWithNext().all { (left, right) ->
                    left.left < right.left && left.right < right.left
                }
            ) frameErrors += "جعبه‌های کندل تصویر $key خارج از نمودار، هم‌پوشان یا نامرتب‌اند."
            if (data.candles.size < 10) frameErrors += "حداقل ۱۰ کندل قابل‌مشاهده برای ساختار $key لازم است."
            validateSegments(data)?.let { frameErrors += "$key: $it" }
            data.candles.forEachIndexed { index, candle ->
                if (!candle.isValid()) frameErrors += "OHLC کندل $index در تصویر $key معتبر نیست."
                if (index > 0 && candle.epochMillis <= data.candles[index - 1].epochMillis) {
                    frameErrors += "ترتیب زمانی کندل‌های تصویر $key معتبر نیست."
                }
            }

            if (frameErrors.isNotEmpty() && candidatePreview && key != "M5") {
                validatedScreenshots.remove(key)
                candidateFrameWarnings += frameErrors.map { "$key: $it؛ این تایم‌فریم کنار گذاشته شد." }
            } else {
                errors += frameErrors
            }
        }
        if (candidatePreview) usableScreenshots = validatedScreenshots
        // A timestamp mismatch must not discard an otherwise readable screenshot set.
        // Keep each timeframe available for its own visual/structural reading, but exclude
        // unaligned frames from the combined higher-timeframe vote. This avoids false hard
        // failures caused by bar-open/bar-close labels, chart timezone settings or capture lag.
        val unalignedTimeframes = linkedSetOf<String>()
        val alignmentWarnings = mutableListOf<String>()
        if (candidatePreview) {
            // Candidate timestamps are deliberately relative ordering coordinates, not chart
            // timestamps. Keep higher-timeframe structures visible, but never claim they are
            // synchronized with M5 or include them in a combined directional vote.
            unalignedTimeframes += usableScreenshots.keys.filter { it != "M5" }
            if (unalignedTimeframes.isNotEmpty()) {
                alignmentWarnings += "زمان واقعی تایم‌فریم‌ها از تصویر قابل‌تأیید نیست؛ ساختار تایم‌فریم‌های بالاتر جداگانه نمایش داده می‌شود و در رأی ترکیبی با M5 دخالت ندارد."
            }
        } else {
            val referenceM5Time = usableScreenshots["M5"]?.candles?.lastOrNull()?.epochMillis
            if (referenceM5Time != null) {
                (requiredTimeframes.filter { it != "M5" } + listOf("D1").filter { it in usableScreenshots })
                    .forEach { timeframe ->
                        val latest = usableScreenshots[timeframe]?.candles?.lastOrNull()?.epochMillis
                        val tolerance = timeframeIntervalMillis(timeframe)
                        if (latest != null && tolerance != null) {
                            val difference = runCatching {
                                Math.subtractExact(referenceM5Time, latest).let {
                                    if (it == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(it)
                                }
                            }.getOrElse { Long.MAX_VALUE }
                            if (difference > tolerance) {
                                unalignedTimeframes += timeframe
                                alignmentWarnings += "زمان آخرین کندل $timeframe با M5 حدود ${difference / 60_000L} دقیقه اختلاف دارد؛ ساختار این تایم‌فریم جداگانه خوانده می‌شود، اما در رأی ترکیبی جهت بازار استفاده نمی‌شود."
                            }
                        }
                    }
            }
        }
        if (errors.isNotEmpty()) return ImageOnlyScenarioResult.Rejected(errors.distinct())

        // Structure and technical features are calculated only on the latest
        // contiguous segment. No pattern, swing, or momentum may bridge an unknown gap.
        val structures = usableScreenshots.mapValues { (_, data) ->
            MarketStructureEngine.analyze(latestSegmentCandles(data))
        }
        structures.forEach { (timeframe, structure) ->
            if (!structure.dataValid) {
                errors += "ساختار استخراج‌شده از تصویر $timeframe معتبر نیست: ${structure.validationErrors.joinToString("؛ ")}"
            }
        }
        if (errors.isNotEmpty()) return ImageOnlyScenarioResult.Rejected(errors.distinct())

        val m5Data = usableScreenshots.getValue("M5")
        val m5Candles = latestSegmentCandles(m5Data)
        val m5Structure = structures.getValue("M5")
        val marketContext = runCatching { TechnicalFeatureEngine.analyze(m5Candles) }.getOrElse {
            return ImageOnlyScenarioResult.Rejected(listOf("ویژگی‌های تکنیکال M5 از تصویر قابل محاسبه نیست: ${it.message ?: "خطای نامشخص"}"))
        }
        // Candidate screenshots have relative bar ordering only. Never classify their
        // neutral ordering coordinates as dates, hours, weekdays, or trading sessions.
        val temporalAnalysis = if (candidatePreview) {
            TemporalAnalysisSnapshot(
                bucketZone = "UNAVAILABLE",
                firstBarOpenMillis = 0L,
                lastBarOpenMillis = 0L,
                barCount = m5Candles.size,
                cadence = TemporalCadenceAudit(
                    expectedIntervalMillis = timeframeIntervalMillis("M5")!!,
                    observedIntervals = 0,
                    exactIntervals = 0,
                    gaps = 0,
                    estimatedMissingBars = 0L,
                    irregularIntervals = 0,
                    largestObservedIntervalMillis = null
                ),
                hourOfDay = emptyList(),
                dayOfWeek = emptyList(),
                sessions = emptyList(),
                notes = listOf("تاریخ و ساعت واقعی از تصویر قابل‌تأیید نیست؛ تحلیل روز/ساعت/سشن انجام نشد.")
            )
        } else {
            when (val temporal = TemporalAnalysisEngine.analyze(
                m5Candles,
                TemporalAnalysisConfig.xauusdM5Reference(bucketZone = ZoneId.of(m5Data.timeAxisZoneId))
            )) {
                is TemporalAnalysisResult.Valid -> temporal.snapshot
                is TemporalAnalysisResult.Rejected -> return ImageOnlyScenarioResult.Rejected(
                    listOf("تحلیل زمانی M5 از دادهٔ تصویری رد شد: ${temporal.reasons.joinToString("؛ ")}")
                )
            }
        }

        var bullishPoints = 0.0
        var bearishPoints = 0.0
        var noTradePoints = 25.0
        val bullishEvidence = mutableListOf<String>()
        val bearishEvidence = mutableListOf<String>()

        fun addDirectional(direction: Direction, points: Double, reason: String) {
            when (direction) {
                Direction.BULLISH -> {
                    bullishPoints += points
                    bullishEvidence += reason
                }
                Direction.BEARISH -> {
                    bearishPoints += points
                    bearishEvidence += reason
                }
                Direction.NEUTRAL -> Unit
            }
        }

        // Higher-timeframe alignment is one composite factor, not four independent votes.
        // A partial preview never treats one or two available frames as a complete HTF bias.
        val alignedHigherFrameCount = listOf("D1", "H4", "H1", "M15")
            .count { it in structures && it !in unalignedTimeframes }
        val higherDirections = listOf("D1", "H4", "H1", "M15")
            .filterNot { it in unalignedTimeframes }
            .mapNotNull { structures[it]?.direction }
            .filter { it != Direction.NEUTRAL }
        val higherBullish = higherDirections.count { it == Direction.BULLISH }
        val higherBearish = higherDirections.count { it == Direction.BEARISH }
        if (alignedHigherFrameCount >= 3) {
            when {
                higherBullish > higherBearish && higherBullish >= 3 ->
                    addDirectional(Direction.BULLISH, 20.0, "ساختار تایم‌فریم‌های بالاتر عمدتاً صعودی است.")
                higherBearish > higherBullish && higherBearish >= 3 ->
                    addDirectional(Direction.BEARISH, 20.0, "ساختار تایم‌فریم‌های بالاتر عمدتاً نزولی است.")
                higherBullish > higherBearish && higherBullish >= 2 ->
                    addDirectional(Direction.BULLISH, 12.0, "بخشی از تایم‌فریم‌های بالاتر صعودی‌اند، اما هم‌راستایی کامل نیست.")
                higherBearish > higherBullish && higherBearish >= 2 ->
                    addDirectional(Direction.BEARISH, 12.0, "بخشی از تایم‌فریم‌های بالاتر نزولی‌اند، اما هم‌راستایی کامل نیست.")
                higherBullish > 0 && higherBearish > 0 -> noTradePoints += 10.0
            }
        } else {
            noTradePoints += 12.0
        }

        addDirectional(
            m5Structure.direction, 20.0,
            when (m5Structure.direction) {
                Direction.BULLISH -> "ساختار بسته‌شدهٔ M5 صعودی است."
                Direction.BEARISH -> "ساختار بسته‌شدهٔ M5 نزولی است."
                Direction.NEUTRAL -> ""
            }
        )

        val latestBreak = m5Structure.events.lastOrNull {
            it.type == EventType.BOS || it.type == EventType.CHOCH
        }
        latestBreak?.let {
            addDirectional(it.direction, 15.0, "آخرین شکست ساختار M5 از نوع ${it.type} و هم‌جهت با ${it.direction} است.")
        }

        m5Structure.events.lastOrNull { it.type == EventType.LIQUIDITY_SWEEP }?.let {
            addDirectional(it.direction, 10.0, "آخرین sweep تأییدشدهٔ نقدینگی در M5 جهت ${it.direction} دارد.")
        }
        m5Structure.events.lastOrNull { it.type == EventType.DISPLACEMENT }?.let {
            addDirectional(it.direction, 10.0, "آخرین جابه‌جایی قدرتمند قیمت در M5 جهت ${it.direction} دارد.")
        }

        val patternDirection = when {
            marketContext.priceAction.any {
                it == PriceActionPattern.BULLISH_ENGULFING || it == PriceActionPattern.BULLISH_PIN_BAR
            } && marketContext.priceAction.none {
                it == PriceActionPattern.BEARISH_ENGULFING || it == PriceActionPattern.BEARISH_PIN_BAR
            } -> Direction.BULLISH
            marketContext.priceAction.any {
                it == PriceActionPattern.BEARISH_ENGULFING || it == PriceActionPattern.BEARISH_PIN_BAR
            } && marketContext.priceAction.none {
                it == PriceActionPattern.BULLISH_ENGULFING || it == PriceActionPattern.BULLISH_PIN_BAR
            } -> Direction.BEARISH
            else -> Direction.NEUTRAL
        }
        addDirectional(patternDirection, 8.0, "الگوی کندلی آخرین بخش قابل‌مشاهدهٔ M5 با جهت ${patternDirection} سازگار است.")

        marketContext.momentumReturn?.let { momentum ->
            when {
                momentum > 0.0 -> addDirectional(Direction.BULLISH, 5.0, "مومنتوم ۱۰ کندلی M5 مثبت است.")
                momentum < 0.0 -> addDirectional(Direction.BEARISH, 5.0, "مومنتوم ۱۰ کندلی M5 منفی است.")
            }
        }

        val higherBias = if (alignedHigherFrameCount >= 3) {
            when {
                higherBullish > higherBearish -> Direction.BULLISH
                higherBearish > higherBullish -> Direction.BEARISH
                else -> Direction.NEUTRAL
            }
        } else Direction.NEUTRAL
        if (higherBias != Direction.NEUTRAL && m5Structure.direction != Direction.NEUTRAL &&
            higherBias != m5Structure.direction
        ) {
            noTradePoints += 15.0
        }
        if (bullishPoints == 0.0 && bearishPoints == 0.0) noTradePoints += 15.0
        if (kotlin.math.abs(bullishPoints - bearishPoints) < 10.0) noTradePoints += 10.0

        val percentages = normalizedPercentages(bullishPoints, bearishPoints, noTradePoints)
        val currentPrice = m5Candles.last().close
        // Only confirmed, close-unbroken, unswept levels can be future activation/target
        // candidates. A wick-swept level has already been reached and is not a future target.
        val swingHighsAbove = m5Structure.activeSwingHighs
            .filter { it.price > currentPrice && !it.swept }
            .map { it.price }.distinct().sorted().take(2)
        val swingLowsBelow = m5Structure.activeSwingLows
            .filter { it.price < currentPrice && !it.swept }
            .map { it.price }.distinct().sortedDescending().take(2)

        // Invalidation levels must also be on the structurally correct side of the
        // reference close. Sweeps remain valid invalidation candidates until a close breaks them.
        val activeLowsBelow = m5Structure.activeSwingLows
            .filter { it.price < currentPrice }
            .map { it.price }.distinct().sortedDescending()
        val activeHighsAbove = m5Structure.activeSwingHighs
            .filter { it.price > currentPrice }
            .map { it.price }.distinct().sorted()

        val bullActivation = swingHighsAbove.firstOrNull()
        val bullInvalidation = activeLowsBelow.firstOrNull()
        val bearActivation = swingLowsBelow.firstOrNull()
        val bearInvalidation = activeHighsAbove.firstOrNull()

        val assessment = ImageOnlyScenarioAssessment(
            referencePrice = currentPrice,
            bullish = ScenarioCase(
                direction = Direction.BULLISH,
                strengthPercent = percentages[0],
                evidence = bullishEvidence.distinct(),
                activationLevel = bullActivation,
                invalidationLevel = bullInvalidation,
                targetCandidates = swingHighsAbove,
                activationCondition = bullActivation?.let {
                    "تأیید صعود فقط پس از بسته‌شدن کندل M5 بالای سطح ساختاری ${formatPrice(it)}."
                } ?: "در دادهٔ فعلی سطح شکست صعودیِ بالاتر از قیمت آخر قابل‌مشاهده نیست؛ ورود تعقیبی صادر نمی‌شود.",
                invalidationCondition = bullInvalidation?.let {
                    "بسته‌شدن M5 پایین ${formatPrice(it)} سناریوی صعودی را باطل می‌کند."
                } ?: "کف ابطال از تصویر فعلی قابل‌استخراج نیست."
            ),
            bearish = ScenarioCase(
                direction = Direction.BEARISH,
                strengthPercent = percentages[1],
                evidence = bearishEvidence.distinct(),
                activationLevel = bearActivation,
                invalidationLevel = bearInvalidation,
                targetCandidates = swingLowsBelow,
                activationCondition = bearActivation?.let {
                    "تأیید نزول فقط پس از بسته‌شدن کندل M5 پایین سطح ساختاری ${formatPrice(it)}."
                } ?: "در دادهٔ فعلی سطح شکست نزولیِ پایین‌تر از قیمت آخر قابل‌مشاهده نیست؛ ورود تعقیبی صادر نمی‌شود.",
                invalidationCondition = bearInvalidation?.let {
                    "بسته‌شدن M5 بالای ${formatPrice(it)} سناریوی نزولی را باطل می‌کند."
                } ?: "سقف ابطال از تصویر فعلی قابل‌استخراج نیست."
            ),
            noTradePercent = percentages[2],
            scoreLabel = if (candidatePreview) "امتیاز آزمایشی شواهد از OHLC کاندیدا؛ نه سیگنال و نه احتمال برد." else "درصد قدرت شواهد تصویری؛ احتمال واقعی برد یا رسیدن به هدف نیست.",
            limitations = (if (candidatePreview) listOf(
                "این پیش‌نمایش از استخراج پیکسلیِ مستقل‌تأییدنشده استفاده می‌کند و برای ورود یا اجرای معامله مجاز نیست.",
                "آخرین کندل قابل‌مشاهدهٔ هر تصویر کنار گذاشته شد؛ امتیازها فقط برای بررسی پژوهشی هستند."
            ) else emptyList()) + listOf(
                "فقط کندل‌ها و سطوح قابل‌مشاهده در تصاویر ورودی تحلیل شده‌اند؛ هیچ قیمت یا کندلی از بیرون تصویر افزوده نشده است.",
                "سطوح هدف فقط از swingهای قابل‌مشاهده استخراج می‌شوند؛ نبود سطح معتبر به‌معنای ناموجود بودن هدف قابل‌دفاع است.",
                "برای تبدیل امتیاز شواهد به احتمال آماری واقعی، کالیبراسیون مستقل و آزمون خارج از نمونه لازم است.",
                if (candidatePreview) {
                    "تاریخ، ساعت، روز هفته و سشن از تصویر فاقد لنگر زمان قابل‌تأیید نیست؛ هیچ زمان ساختگی برای این تحلیل استفاده نشده است."
                } else {
                    "تحلیل ساعت و روز صرفاً توصیفی است و فقط از آخرین بخش پیوستهٔ M5 تصویر محاسبه شده؛ زمان روز هیچ امتیاز یا جهت معاملاتی ایجاد نمی‌کند."
                },
                if (candidatePreview) {
                    "زمان‌بندی سشن‌های توکیو، لندن و نیویورک در این پیش‌نمایش غیرفعال است."
                } else {
                    "منطقهٔ زمانی دسته‌بندی ساعت و روز از تنظیم صریح محور زمانِ همان تصویر M5 گرفته شده؛ پنجره‌های سشن همچنان با منطقه‌های زمانی مستقل IANA محاسبه می‌شوند."
                },
                if (!candidatePreview) "پنجره‌های توکیو، لندن و نیویورک زمان‌های مرجع عمومی‌اند، نه تقویم تعطیلات یا برنامهٔ معاملاتی بروکر." else ""
            ) + previewInputWarnings + candidateFrameWarnings + alignmentWarnings + usableScreenshots.filterValues { it.segments.size > 1 }.map { (timeframe, data) ->
                "$timeframe: ${data.segments.size - 1} فاصلهٔ زمانی نامشخص؛ فقط آخرین قطعهٔ پیوسته تحلیل شد و نوع فاصله تعیین نشده است."
            } + listOfNotNull(optionalDailyRejection?.let { "تصویر اختیاری D1 استفاده نشد: $it" }),
            temporalAnalysis = temporalAnalysis
        )
        return ImageOnlyScenarioResult.Valid(assessment)
    }

    /**
     * D1 is optional. If supplied but incomplete or malformed, omit it from context rather
     * than allowing a non-required image to invalidate otherwise complete H4/H1/M15/M5 input.
     */
    private fun optionalDailyRejection(
        data: ScreenshotTimeframeData,
        candidatePreview: Boolean
    ): String? {
        if (data.timeframe != "D1") return "شناسهٔ تایم‌فریم نامعتبر است."
        if (!data.sourceImageSha256.matches(Regex("[a-fA-F0-9]{64}"))) return "هش تصویر معتبر نیست."
        if (runCatching { ZoneId.of(data.timeAxisZoneId) }.isFailure) {
            return "منطقهٔ زمانی محور D1 نامعتبر است."
        }
        if (data.imageWidthPx <= 0 || data.imageHeightPx <= 0 ||
            data.plotBounds.left < 0 || data.plotBounds.top < 0 ||
            data.plotBounds.right >= data.imageWidthPx || data.plotBounds.bottom >= data.imageHeightPx ||
            data.plotBounds.left >= data.plotBounds.right || data.plotBounds.top >= data.plotBounds.bottom
        ) return "ابعاد یا محدودهٔ نمودار معتبر نیست."
        if (!candidatePreview && (!data.extractionVerified || !data.priceAxisCalibrationVerified || !data.timeAxisCalibrationVerified)) {
            return "استخراج کندل یا کالیبراسیون محور تأیید نشده است."
        }
        if (data.visibleCandleCount < 10 || data.visibleCandleCount != data.candles.size ||
            data.visibleCandleCount != data.candlePixelBounds.size
        ) return "تعداد کندل‌های قابل‌مشاهده با OHLC و محدوده‌های پیکسلی برابر نیست."
        validateSegments(data)?.let { return it }
        if (!data.lastVisibleCandleClosed) return "آخرین کندل قابل‌مشاهده بسته نشده است."
        if (data.candlePixelBounds.any { !it.isInside(data.plotBounds) } ||
            !data.candlePixelBounds.zipWithNext().all { (left, right) ->
                left.left < right.left && left.right < right.left
            }
        ) return "محدوده‌های کندل خارج از نمودار، هم‌پوشان یا نامرتب‌اند."
        data.candles.forEachIndexed { index, candle ->
            if (!candle.isValid()) return "OHLC کندل $index معتبر نیست."
            if (index > 0 && candle.epochMillis <= data.candles[index - 1].epochMillis) {
                return "ترتیب زمانی کندل‌ها معتبر نیست."
            }
        }
        return null
    }

    private fun timeframeIntervalMillis(timeframe: String): Long? = when (timeframe) {
        "M5" -> 5L * 60_000L
        "M15" -> 15L * 60_000L
        "H1" -> 60L * 60_000L
        "H4" -> 4L * 60L * 60_000L
        "D1" -> 24L * 60L * 60_000L
        else -> null
    }

    /**
     * Segments must partition all visible candle indexes without overlap or omission.
     * Timestamps must advance by exactly one timeframe inside a segment; segment
     * boundaries may contain only an exact multiple gap, which remains unclassified.
     */
    private fun validateSegments(data: ScreenshotTimeframeData): String? {
        val candles = data.candles
        val segments = data.segments
        if (candles.isEmpty() || segments.isEmpty()) {
            return "مرزبندی قطعه‌های کندل موجود نیست."
        }
        if (segments.first().firstIndex != 0 ||
            segments.last().lastIndex != candles.lastIndex ||
            segments.any { it.firstIndex < 0 || it.lastIndex < it.firstIndex || it.lastIndex >= candles.size } ||
            segments.zipWithNext().any { (left, right) -> left.lastIndex + 1 != right.firstIndex }
        ) {
            return "قطعه‌های کندل تمام دادهٔ قابل‌مشاهده را دقیق و بدون هم‌پوشانی پوشش نمی‌دهند."
        }
        if (segments.last().candleCount < 10) {
            return "آخرین بخش پیوستهٔ ${data.timeframe} کمتر از ۱۰ کندل دارد؛ تحلیل ساختار مجاز نیست."
        }
        val interval = timeframeIntervalMillis(data.timeframe)
            ?: return "مدت تایم‌فریم ${data.timeframe} مشخص نیست."
        for (segment in segments) {
            for (index in (segment.firstIndex + 1)..segment.lastIndex) {
                val delta = candles[index].epochMillis - candles[index - 1].epochMillis
                if (delta != interval) {
                    return "فاصلهٔ کندل‌های داخل یک قطعهٔ ${data.timeframe} دقیقاً برابر مدت تایم‌فریم نیست."
                }
            }
        }
        for (index in 1 until segments.size) {
            val previous = candles[segments[index - 1].lastIndex]
            val next = candles[segments[index].firstIndex]
            val delta = next.epochMillis - previous.epochMillis
            if (delta <= interval || delta % interval != 0L) {
                return "مرز وقفهٔ ${data.timeframe} هم‌تراز با مضرب صحیح تایم‌فریم نیست؛ علت فاصله نامشخص می‌ماند."
            }
        }
        return null
    }

    private fun latestSegmentCandles(data: ScreenshotTimeframeData): List<Candle> {
        val segment = data.segments.last()
        return data.candles.subList(segment.firstIndex, segment.lastIndex + 1)
    }

    private fun normalizedPercentages(bullish: Double, bearish: Double, noTrade: Double): List<Double> {
        val values = listOf(bullish.coerceAtLeast(0.0), bearish.coerceAtLeast(0.0), noTrade.coerceAtLeast(0.0))
        val total = values.sum().takeIf { it > 0.0 } ?: return listOf(0.0, 0.0, 100.0)
        val exactTenths = values.map { it / total * 1000.0 }
        val floors = exactTenths.map { kotlin.math.floor(it).toInt() }.toMutableList()
        var remainder = 1000 - floors.sum()
        exactTenths.indices.sortedByDescending { exactTenths[it] - floors[it] }.forEach { index ->
            if (remainder > 0) {
                floors[index] += 1
                remainder -= 1
            }
        }
        return floors.map { it / 10.0 }
    }

    private fun formatPrice(value: Double): String = String.format(java.util.Locale.US, "%.2f", value)
}
