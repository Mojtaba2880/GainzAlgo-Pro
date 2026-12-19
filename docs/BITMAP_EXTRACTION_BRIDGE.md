# Android Bitmap candle-geometry bridge

## Implemented in this branch

`BitmapCandleGeometryAdapter` accepts an Android `Bitmap` and explicit screenshot-relative plot bounds. It validates the bounds, copies only the selected plot rectangle, enforces the same 4,000,000-pixel processing ceiling as the platform-independent detector, and returns candidate geometry in original screenshot coordinates.

The adapter does not select plot bounds, infer a chart theme, classify candle direction, map prices, assign timestamps, or create OHLC. It deliberately returns the existing geometry-only candidate contract.

## Why this is not production extraction

The current detector segments high-contrast chromatic connected components. It has not been validated against a labelled corpus of real XAUUSD screenshots and can confuse chart annotations, zones, or other colored objects with candles. A caller-supplied plot rectangle and a verified chart-specific color profile are still required. OCR anchors and axis fits remain candidates until independently benchmarked.

## Required before enabling analysis

1. Add an in-app plot-area selection/calibration interaction with explicit user confirmation and persisted screenshot-relative coordinates.
2. Add supported chart-style/color-profile selection and ambiguity rejection; never infer bullish/bearish semantics from generic RGB thresholds.
3. Validate detector precision/recall and exact visible-candle count against a labelled real-chart corpus spanning supported layouts, zoom levels, themes, annotations, and partial edge candles.
4. Connect only fully verified OHLC/time series to `ImageOnlyScenarioEngine`; keep `AnalysisGate` closed for all unverified or incomplete results.
5. Run regression, API 36 emulator, and physical-device verification.

No screenshot-derived OHLC, trading scenario, or signal is enabled by this bridge.
