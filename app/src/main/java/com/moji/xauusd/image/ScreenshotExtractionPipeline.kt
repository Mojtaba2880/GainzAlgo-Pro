package com.moji.xauusd.image

import android.graphics.Bitmap
import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.domain.Timeframe
import com.moji.xauusd.market.Candle
import java.time.ZoneId

/**
 * Explicit calibration inputs. None of these values are inferred from a generic chart theme.
 */
data class ScreenshotExtractionConfig(
    val timeframe: Timeframe,
    val plotBounds: BitmapPlotBounds,
    val colorProfile: CandlePixelColorProfile,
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
    val imageWidthPx: Int,
    val imageHeightPx: Int,
    val plotBounds: BitmapPlotBounds,
    val candles: List<Candle>,
    val candlePixelBounds: List<CandlePixelCandidate>,
    val priceAxisResidualPixels: Double,
    val timeAxisResidualPixels: Double,
    val detectedCandleCount: Int
)

object ScreenshotExtractionPipeline {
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
        require(record.sha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Stored screenshot SHA-256 is invalid."
        }
        require(record.timeframe == config.timeframe) {
            "Extraction timeframe does not match the source screenshot."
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
        require(config.colorProfile.validate() == null) {
            config.colorProfile.validate() ?: "Explicit candle color profile is invalid."
        }

        val priceCalibration = when (val result = PriceAxisCalibrator.fit(
            anchors = ocr.priceAxisAnchors,
            imageWidthPx = record.widthPx,
            imageHeightPx = record.heightPx,
            maxResidualPixels = config.maximumPriceResidualPixels
        )) {
            is PriceAxisCalibrationResult.Candidate -> result.calibration
            is PriceAxisCalibrationResult.Rejected ->
                error("Price-axis calibration rejected: ${result.reasons.joinToString("; ")}")
        }
        val timeCalibration = when (val result = TimeAxisCalibrator.fit(
            anchors = ocr.timeAxisAnchors,
            imageWidthPx = record.widthPx,
            imageHeightPx = record.heightPx,
            zoneId = config.zoneId,
            maxResidualPixels = config.maximumTimeResidualPixels
        )) {
            is TimeAxisCalibrationResult.Candidate -> result.calibration
            is TimeAxisCalibrationResult.Rejected ->
                error("Time-axis calibration rejected: ${result.reasons.joinToString("; ")}")
        }

        val localBounds = BitmapPlotBounds(0, 0, bitmap.width - 1, bitmap.height - 1)
        val localGeometry = BitmapCandleGeometryAdapter.detect(
            bitmap = bitmap,
            plotBounds = localBounds,
            allowedRgbColors = config.colorProfile.directionByRgb.keys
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
        require(geometry.rejectedColumnGroups == 0) {
            "One or more chart components were rejected; exact visible-candle recall is not established."
        }
        require(geometry.candidates.size >= MINIMUM_CANDLES) {
            "Fewer than $MINIMUM_CANDLES visible candle candidates were detected."
        }

        val ohlc = ScreenshotOhlcPixelMapper.map(
            candidates = geometry.candidates,
            colorProfile = config.colorProfile,
            calibration = priceCalibration
        ).getOrThrow()
        val series = ScreenshotCandleSeriesMapper.map(
            ohlc = ohlc,
            timeAxis = timeCalibration,
            expectedBarDurationMillis = config.timeframeDurationMillis,
            convention = config.timestampConvention
        ).getOrThrow()
        require(series.size == geometry.candidates.size) {
            "Mapped OHLC/time candle count differs from detected visible candle count."
        }

        ScreenshotExtractionCandidate(
            sourceImageSha256 = record.sha256,
            timeframe = config.timeframe,
            imageWidthPx = record.widthPx,
            imageHeightPx = record.heightPx,
            plotBounds = config.plotBounds,
            candles = series.map {
                Candle(
                    epochMillis = it.timestampEpochMillis,
                    open = it.open,
                    high = it.high,
                    low = it.low,
                    close = it.close
                )
            },
            candlePixelBounds = geometry.candidates,
            priceAxisResidualPixels = priceCalibration.maximumResidualPixels,
            timeAxisResidualPixels = timeCalibration.maximumResidualPixels,
            detectedCandleCount = geometry.candidates.size
        )
    }

    private const val MINIMUM_CANDLES = 10
}
