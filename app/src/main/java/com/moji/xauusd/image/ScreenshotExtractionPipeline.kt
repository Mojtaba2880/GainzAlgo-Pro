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
        require(bitmap.width == record.widthPx && bitmap.height == record.heightPx) {
            "Decoded bitmap dimensions do not match the stored screenshot record."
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
        require(ocr.imageWidthPx == bitmap.width && ocr.imageHeightPx == bitmap.height) {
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
            imageWidthPx = bitmap.width,
            imageHeightPx = bitmap.height,
            maxResidualPixels = config.maximumPriceResidualPixels
        )) {
            is PriceAxisCalibrationResult.Candidate -> result.calibration
            is PriceAxisCalibrationResult.Rejected ->
                error("Price-axis calibration rejected: ${result.reasons.joinToString("; ")}")
        }
        val timeCalibration = when (val result = TimeAxisCalibrator.fit(
            anchors = ocr.timeAxisAnchors,
            imageWidthPx = bitmap.width,
            imageHeightPx = bitmap.height,
            zoneId = config.zoneId,
            maxResidualPixels = config.maximumTimeResidualPixels
        )) {
            is TimeAxisCalibrationResult.Candidate -> result.calibration
            is TimeAxisCalibrationResult.Rejected ->
                error("Time-axis calibration rejected: ${result.reasons.joinToString("; ")}")
        }

        val geometry = BitmapCandleGeometryAdapter.detect(
            bitmap = bitmap,
            plotBounds = config.plotBounds,
            allowedRgbColors = config.colorProfile.directionByRgb.keys
        ).getOrThrow().detection
        require(geometry.reason == null) {
            geometry.reason ?: "Candle geometry detection was rejected."
        }
        require(geometry.rejectedComponents == 0) {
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
            imageWidthPx = bitmap.width,
            imageHeightPx = bitmap.height,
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
