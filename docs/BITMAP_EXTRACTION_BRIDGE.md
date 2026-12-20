# Android Bitmap candle-geometry bridge

## Implemented in this branch

`BitmapCandleGeometryAdapter` accepts an Android `Bitmap` and explicit screenshot-relative plot bounds. It validates the bounds, copies only the selected plot rectangle, enforces the 4,000,000-pixel processing ceiling, and returns candidate geometry in original screenshot coordinates.

`MainActivity` now provides a drag-to-select plot-area interaction. Selection coordinates are transformed from the downsampled preview back to the original screenshot dimensions and persisted by timeframe plus SHA-256; stale bounds are ignored when the source image changes. An Android instrumentation test covers reverse-direction drag mapping. The adapter still does not infer a chart theme, classify candle direction, map prices, assign timestamps, or create OHLC; it returns geometry-only candidates.

## Fail-closed provenance boundary

`VerifiedScreenshotExtraction` has a private constructor. There is currently no production factory because the real bitmap-to-OHLC/time pipeline is not complete. Consequently, image intake alone cannot create a token that opens `AnalysisGate`. Tests explicitly assert that even a complete set of screenshots remains blocked.

This is intentional: a same-module caller must not be able to fabricate booleans, candle counts, or image hashes and present them as verified extraction.

## Why this is not production extraction

The detector segments high-contrast chromatic connected components. It has not been validated against a labelled corpus of real XAUUSD screenshots and can confuse chart annotations, zones, or other colored objects with candles. A caller-supplied plot rectangle and a verified chart-specific color profile are still required. OCR anchors and axis fits remain candidates until independently benchmarked.

## Required before enabling analysis

1. Validate the in-app plot selector on device and add supported chart-style/color-profile selection with ambiguity rejection; never infer bullish/bearish semantics from generic RGB thresholds.
2. Validate detector precision/recall and exact visible-candle count against a labelled real-chart corpus spanning supported layouts, zoom levels, themes, annotations, and partial edge candles.
3. Connect only fully verified OHLC/time series to `ImageOnlyScenarioEngine`; only that pipeline may construct provenance evidence and AnalysisGate must remain closed for incomplete results.
4. Run regression, API 36 emulator, and physical-device verification.

No screenshot-derived OHLC, trading scenario, or signal is enabled by this bridge.
