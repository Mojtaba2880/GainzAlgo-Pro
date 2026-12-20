package com.moji.xauusd.image

import com.moji.xauusd.domain.ChartImageRecord
import com.moji.xauusd.storage.ChartSessionStore

/**
 * Runs a bounded, provenance-checked pixel-geometry diagnostic on the exact stored image.
 *
 * The result contains geometry candidates only. It is not OHLC, does not verify candle
 * completeness, and must never be used to construct VerifiedScreenshotExtraction.
 */
class ScreenshotGeometryDiagnostic(private val store: ChartSessionStore) {
    fun inspect(record: ChartImageRecord): Result<BitmapCandleGeometryResult> = runCatching {
        val current = store.records()[record.timeframe]
            ?: error("No current screenshot is stored for this timeframe.")
        require(current.sha256.equals(record.sha256, ignoreCase = true)) {
            "The screenshot was replaced; diagnostic cancelled."
        }
        require(store.verifyIntegrity(record)) {
            "Stored screenshot integrity check failed."
        }
        val plotBounds = store.plotBounds(record)
            ?: error("A plot area has not been selected for this screenshot.")
        // A saved palette is an optional explicit override. Without one, detect all
        // chromatic candle candidates and infer only a clearly separated green/red palette.
        // Ambiguous or one-sided palettes fail closed instead of being assigned a direction.
        val profile = store.colorProfile(record)
        require(profile == null || profile.validate() == null) {
            profile?.validate() ?: "The saved candle color profile is invalid."
        }

        val crop = ScreenshotExtractionPipeline.decodePlotCrop(
            store.imageFile(record), record, plotBounds
        ).getOrThrow()
        try {
            val localBounds = BitmapPlotBounds(0, 0, crop.width - 1, crop.height - 1)
            val local = BitmapCandleGeometryAdapter.detect(
                bitmap = crop,
                plotBounds = localBounds,
                allowedRgbColors = profile?.directionByRgb?.keys
            ).getOrThrow()
            if (profile == null) {
                CandlePixelColorProfileInference.infer(local.detection.candidates).getOrThrow()
            }
            val absoluteDetection = local.detection.copy(
                candidates = local.detection.candidates.map { candidate ->
                    candidate.copy(
                        left = candidate.left + plotBounds.left,
                        right = candidate.right + plotBounds.left,
                        highY = candidate.highY + plotBounds.top,
                        lowY = candidate.lowY + plotBounds.top,
                        bodyTopY = candidate.bodyTopY + plotBounds.top,
                        bodyBottomY = candidate.bodyBottomY + plotBounds.top
                    )
                }
            )
            BitmapCandleGeometryResult(
                imageWidthPx = record.widthPx,
                imageHeightPx = record.heightPx,
                plotBounds = plotBounds,
                detection = absoluteDetection
            )
        } finally {
            crop.recycle()
        }
    }
}
