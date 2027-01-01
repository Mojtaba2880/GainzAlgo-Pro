package com.moji.xauusd.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Looper
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.market.Candle
import com.moji.xauusd.market.CandleIndexSegment
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.time.ZoneId

/**
 * Explicit calibration inputs. None of these values are inferred from a generic chart theme.
 */
data class ScreenshotExtractionConfig(
    val timeframe: Timeframe,
    val plotBounds: BitmapPlotBounds,
    val colorProfile: CandlePixelColorProfile? = null,
    val timeframeDurationMillis: Long,
    val zoneId: ZoneId,
    val timestampConvention: ScreenshotTimestampConvention,
    val maximumPriceResidualPixels: Double,
    val maximumTimeResidualPixels: Double
)

data class ScreenshotTimeAxisSettings(
    val zoneId: String,
    val timestampConvention: ScreenshotTimestampConvention
) {
    fun validate(): String? = runCatching { ZoneId.of(zoneId) }
        .fold(onSuccess = { null }, onFailure = { "An explicit valid chart timezone is required." })
}

/**
 * End-to-end screenshot extraction candidate. This is intentionally NOT verified provenance:
 * real-chart corpus validation, exact visible-candle recall, and device calibration are still
 * required before this data can be supplied to AnalysisGate or authorize scenarios.
 */
data class ScreenshotExtractionCandidate(
    val sourceImageSha256: String,
    val timeframe: Timeframe,
    /** Explicit timezone selected for this screenshot; never inferred from the phone. */
    val timeAxisZoneId: String = "",
    /** Explicit bar-open/bar-close label interpretation used for this image. */
    val timestampConvention: ScreenshotTimestampConvention,
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val plotBounds: BitmapPlotBounds,
    /** Exactly the OHLC bars visible in the screenshot; no bars are synthesized across gaps. */
    val candles: List<Candle>,
    val candlePixelBounds: List<CandlePixelCandidate>,
    /** Contiguous runs of visible candles; analysis must not form patterns across these boundaries. */
    val segments: List<CandleIndexSegment>,
    /** Explicitly unclassified time gaps between visible segments. */
    val timeGaps: List<ScreenshotCandleTimeGap>,
    val priceAxisResidualPixels: Double,
    val timeAxisResidualPixels: Double,
    val detectedCandleCount: Int,
    /** Visible edge candidates excluded because their body or wick may be clipped. */
    val incompleteCandleCount: Int = 0,
    /** Ambiguous/overlapping color components ignored while other candidates remained usable. */
    val ignoredAmbiguousComponentCount: Int = 0,
    /** Non-blocking per-image geometry warnings; no unseen OHLC values are fabricated. */
    val warnings: List<String> = emptyList()
)

object ScreenshotExtractionPipeline {
    /**
     * Decode exactly the user-selected plot rectangle at native resolution.
     * Bounds are inclusive and screenshot-relative. The file's decoded dimensions must
     * match the immutable intake record; oversized crops are rejected before allocation.
     * The decoder verifies the file SHA-256 itself before decoding the selected region.
     */
    fun decodePlotCrop(
        imageFile: File,
        record: ChartImageRecord,
        plotBounds: BitmapPlotBounds
    ): Result<Bitmap> = runCatching {
        check(Looper.myLooper() != Looper.getMainLooper()) {
            "Screenshot plot decoding must run off the Android main thread."
        }
        require(imageFile.isFile && imageFile.length() > 0L) {
            "Stored screenshot file is missing or empty."
        }
        require(record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Stored screenshot SHA-256 is invalid."
        }
        val actualHash = sha256(imageFile)
        require(actualHash.equals(record.sha256, ignoreCase = true)) {
            "Stored screenshot content does not match the intake SHA-256."
        }
        require(record.widthPx > 0 && record.heightPx > 0 &&
            plotBounds.isInside(record.widthPx, record.heightPx)) {
            "Selected plot bounds are invalid for the stored screenshot dimensions."
        }
        val cropWidth = plotBounds.right - plotBounds.left + 1
        val cropHeight = plotBounds.bottom - plotBounds.top + 1
        require(cropWidth.toLong() * cropHeight.toLong() <= MAX_PLOT_PIXELS) {
            "Selected plot crop exceeds the safe pixel-processing limit."
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(imageFile.absolutePath, bounds)
        require(bounds.outWidth == record.widthPx && bounds.outHeight == record.heightPx) {
            "Stored screenshot dimensions do not match the intake record."
        }

        val decoder = BitmapRegionDecoder.newInstance(imageFile.absolutePath, false)
            ?: error("Unable to create screenshot region decoder.")
        try {
            val crop = decoder.decodeRegion(
                Rect(plotBounds.left, plotBounds.top, plotBounds.right + 1, plotBounds.bottom + 1),
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            ) ?: error("Unable to decode the selected plot crop.")
            if (crop.width != cropWidth || crop.height != cropHeight) {
                crop.recycle()
                error("Decoded plot crop dimensions differ from the selected bounds.")
            }
            // Re-hash after region decoding to close the file-mutation race between the
            // initial integrity check and BitmapRegionDecoder reading the image bytes.
            val hashAfterDecode = sha256(imageFile)
            if (!hashAfterDecode.equals(record.sha256, ignoreCase = true)) {
                crop.recycle()
                error("Stored screenshot changed while its plot region was being decoded.")
            }
            crop
        } finally {
            decoder.recycle()
        }
    }

    fun extract(
        bitmap: Bitmap,
        record: ChartImageRecord,
        ocr: ChartTextAssessment,
        config: ScreenshotExtractionConfig
    ): Result<ScreenshotExtractionCandidate> = runCatching {
        require(!bitmap.isRecycled) { "Decoded chart bitmap has been recycled." }
        require(bitmap.width == config.plotBounds.right - config.plotBounds.left + 1 &&
            bitmap.height == config.plotBounds.bottom - config.plotBounds.top + 1) {
            "Decoded plot crop dimensions do not match the selected source-image plot bounds."
        }
        require(record.widthPx > 0 && record.heightPx > 0 &&
            config.plotBounds.isInside(record.widthPx, record.heightPx)) {
            "Selected plot bounds are invalid for the original screenshot dimensions."
        }
        require(record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Stored screenshot SHA-256 is invalid."
        }
        require(record.timeframe == config.timeframe) {
            "Extraction timeframe does not match the source screenshot."
        }
        require(ocr.sourceImageSha256?.equals(record.sha256, ignoreCase = true) == true) {
            "OCR assessment is not bound to the exact source screenshot SHA-256."
        }
        require(ocr.accepted && ocr.detectedSymbol == "XAUUSD" &&
            ocr.detectedTimeframe == config.timeframe.name) {
            "OCR did not validate XAUUSD and the expected screenshot timeframe."
        }
        require(ocr.imageWidthPx == record.widthPx && ocr.imageHeightPx == record.heightPx) {
            "OCR anchors are not expressed in original screenshot coordinates."
        }
        require(config.timeframeDurationMillis > 0L) {
            "An explicit positive timeframe duration is required."
        }
        require(config.maximumPriceResidualPixels.isFinite() &&
            config.maximumPriceResidualPixels > 0.0 &&
            config.maximumTimeResidualPixels.isFinite() &&
            config.maximumTimeResidualPixels > 0.0) {
            "Explicit positive axis calibration residual limits are required."
        }
        // Fit the exact same axis-label set used to derive the automatic plot bounds.
        // Mixing token-only anchors into this fit would make its edge margin disagree with
        // the plot rectangle and could reject otherwise visible candles at the plot boundary.
        val exactPriceAnchors = ocr.priceAxisAnchors.filter { anchor ->
            anchor.positionMethod == AxisAnchorPositionMethod.OCR_LINE_CENTER &&
                anchor.labelLeftPx != null && anchor.labelTopPx != null &&
                anchor.labelRightPx != null && anchor.labelBottomPx != null &&
                anchor.labelLeftPx <= anchor.labelRightPx &&
                anchor.labelTopPx <= anchor.labelBottomPx
        }
        val priceCalibration = when (val result = PriceAxisCalibrator.fit(
            anchors = exactPriceAnchors,
            imageWidthPx = record.widthPx,
            imageHeightPx = record.heightPx,
            maxResidualPixels = config.maximumPriceResidualPixels
        )) {
            is PriceAxisCalibrationResult.Candidate -> result.calibration
            is PriceAxisCalibrationResult.Rejected ->
                error("Price-axis calibration rejected: ${result.reasons.joinToString("; ")}")
        }
        val localBounds = BitmapPlotBounds(0, 0, bitmap.width - 1, bitmap.height - 1)
        val localGeometry = BitmapCandleGeometryAdapter.detect(
            bitmap = bitmap,
            plotBounds = localBounds,
            allowedRgbColors = config.colorProfile?.directionByRgb?.keys
        ).getOrThrow().detection
        val geometry = localGeometry.copy(
            candidates = localGeometry.candidates.map { candidate ->
                candidate.copy(
                    left = candidate.left + config.plotBounds.left,
                    right = candidate.right + config.plotBounds.left,
                    highY = candidate.highY + config.plotBounds.top,
                    lowY = candidate.lowY + config.plotBounds.top,
                    bodyTopY = candidate.bodyTopY + config.plotBounds.top,
                    bodyBottomY = candidate.bodyBottomY + config.plotBounds.top
                )
            }
        )
        require(geometry.reason == null) {
            geometry.reason ?: "Candle geometry detection was rejected."
        }
        // Do not fail an entire timeframe because one edge candle or annotation is unclear.
        // Keep only fully visible candidates for OHLC; report local exclusions independently.
        val geometrySelection = ScreenshotCandleGeometryPolicy.select(geometry).getOrThrow()
        val completeCandidates = geometrySelection.completeCandidates
        require(completeCandidates.size >= MINIMUM_CANDLES) {
            "Only ${completeCandidates.size} fully visible candles remain after excluding " +
                "${geometrySelection.incompleteCandidateCount} clipped and " +
                "${geometrySelection.ignoredAmbiguousComponentCount} ambiguous components; " +
                "at least $MINIMUM_CANDLES complete candles are needed for this preview."
        }

        // A single screenshot may legitimately show only bullish or only bearish candles.
        // Infer each clear component independently; a missing opposite color is not an error.
        val colorProfile = config.colorProfile ?: CandlePixelColorProfileInference
            .infer(completeCandidates).getOrThrow()

        val ohlc = ScreenshotOhlcPixelMapper.map(
            candidates = completeCandidates,
            colorProfile = colorProfile,
            calibration = priceCalibration,
            // The auto plot proposal extends half a median tick beyond the OCR labels.
            // Map that small edge area, but never extrapolate outside the selected plot.
            plotBounds = config.plotBounds
        ).getOrThrow()
        val series = ScreenshotCandleSeriesMapper.mapRelative(
            ohlc = ohlc,
            expectedBarDurationMillis = config.timeframeDurationMillis
        ).getOrThrow()
        require(series.candles.size == completeCandidates.size) {
            "Mapped OHLC/time candle count differs from the fully visible candle candidate count."
        }
        require(series.segments.isNotEmpty() &&
            series.segments.sumOf { it.lastIndex - it.firstIndex + 1 } == series.candles.size
        ) {
            "Visible candle segment boundaries do not cover the extracted candle series exactly."
        }
        // Extraction preserves every valid visible segment for diagnostics.
        // Candidate preview separately drops the rightmost potentially-open candle and
        // enforces its ten-closed-bar minimum in ImageOnlyScenarioEngine.
        ScreenshotExtractionCandidate(
            sourceImageSha256 = record.sha256,
            timeframe = config.timeframe,
            timeAxisZoneId = config.zoneId.id,
            timestampConvention = config.timestampConvention,
            imageWidthPx = record.widthPx,
            imageHeightPx = record.heightPx,
            plotBounds = config.plotBounds,
            candles = series.candles.map {
                Candle(
                    epochMillis = it.timestampEpochMillis,
                    open = it.open,
                    high = it.high,
                    low = it.low,
                    close = it.close
                )
            },
            candlePixelBounds = completeCandidates,
            segments = series.segments,
            timeGaps = series.gaps,
            priceAxisResidualPixels = priceCalibration.maximumResidualPixels,
            timeAxisResidualPixels = 0.0,
            detectedCandleCount = completeCandidates.size,
            incompleteCandleCount = geometrySelection.incompleteCandidateCount,
            ignoredAmbiguousComponentCount = geometrySelection.ignoredAmbiguousComponentCount,
            warnings = geometrySelection.warnings + listOf(
                "زمان واقعی و فاصلهٔ سشن‌ها از تصویر استخراج نشدند؛ ترتیب کندل‌ها فقط به‌صورت نسبی نگهداری شده است."
            )
        )
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private const val MINIMUM_CANDLES = 10
    private const val MAX_PLOT_PIXELS = 4_000_000L
}
