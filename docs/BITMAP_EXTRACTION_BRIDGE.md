# Android Bitmap candle-geometry bridge

## Implemented in this branch

`BitmapCandleGeometryAdapter` accepts an Android `Bitmap` and explicit screenshot-relative plot bounds. It validates the bounds, copies only the selected plot rectangle, enforces the 4,000,000-pixel processing ceiling, and returns candidate geometry in original screenshot coordinates.

`MainActivity` now provides a drag-to-select plot-area interaction. Selection coordinates are transformed from the downsampled preview back to the original screenshot dimensions and persisted by timeframe plus SHA-256; stale bounds are ignored when the source image changes. An Android instrumentation test covers reverse-direction drag mapping. The adapter still does not infer a chart theme, classify candle direction, map prices, assign timestamps, or create OHLC; it returns geometry-only candidates.

`ScreenshotGeometryDiagnostic` is now called from each timeframe card after the user has selected plot bounds and sampled both exact candle colors. It rechecks the current record and stored-file hash, decodes only the saved native-resolution plot crop, runs the color-restricted geometry detector, restores screenshot-relative coordinates, and always recycles the crop bitmap. The UI labels its count as geometric candidates only; this diagnostic does not claim a candle count, produce OHLC, create provenance, or open the analysis gate. Instrumentation coverage includes source-coordinate restoration and rejection of a stale record after image replacement.

`MainActivity` also connects the stored image, saved plot bounds, exact color profile, saved timezone/timestamp convention, and existing OCR assessment to `ScreenshotExtractionPipeline.extract`. The in-app action decodes the hash-verified native-resolution crop, maps candidate pixel geometry through OCR-derived price/time axis fits, and reports only the candidate count and fit residuals. Its residual ceiling is the image diagonal solely to expose candidate diagnostics; it is deliberately not a calibrated acceptance threshold. The output remains explicitly unverified, does not expose a trade signal, does not construct `VerifiedScreenshotExtraction`, and cannot open `AnalysisGate`. D1 is excluded from this candidate action because its daily-axis/date-label handling is not production-ready.

The OCR inspection now computes SHA-256 from the exact image file and attaches it to the assessment. The candidate pipeline rejects OCR anchors unless that hash matches the intake record, preventing same-dimension OCR results from another screenshot being reused. Instrumentation coverage includes explicit rejection of cross-image OCR provenance.

## Corpus-source reconnaissance (2026-12-20)

A potentially relevant *raw-image discovery source* was verified: the [MetaTrader/MQL5 public chart gallery](https://www.mql5.com/en/charts). Its gallery description says that it hosts screenshots created in MetaTrader platforms and accompanying technical-analysis posts, and its listing exposes symbol/timeframe filters. The listing includes XAUUSD examples across multiple timeframes. One directly inspected example is [XAUUSD M5, FeneFX Ltd., MetaTrader 5 Demo, dated 2026-08-08](https://www.mql5.com/en/charts/22074148/xauusd-m5-fenefx-ltd); its [original chart image](https://charts.mql5.com/43/996/xauusd-m5-fenefx-ltd.png) visibly contains chart annotations and a volume pane.

This is **not a labelled validation corpus**:
- The gallery metadata identifies the instrument, timeframe, publication/chart timestamp and broker/platform context, but does not provide pixel-level ground-truth boxes or OHLC labels for every visible candle.
- The inspected example includes non-candle colored regions and a separate volume pane, which are exactly the kinds of confounders the detector must be evaluated against.
- Public visibility does not establish permission to bulk-download, retain, redistribute, or use contributor screenshots for model training. No gallery image is copied into this repository, and no reuse permission is assumed.
- A manually selected example cannot establish precision, recall, edge-candle recall, axis residual thresholds, or performance across chart themes/providers.

Other public chart datasets were also checked as leads, not accepted as validation evidence:
- [Chart Info YOLO](https://huggingface.co/datasets/StephanAkkerman/chart-info-yolo) labels only symbol-title and last-price UI regions, not candle geometry/OHLC.
- [TVTA-Vision](https://huggingface.co/datasets/ismailtasdelen/tvta-vision) describes an 80-sample demonstration set across multiple assets, including gold futures rather than XAUUSD, and is not a real MT5 screenshot corpus with per-candle pixel/OHLC labels.
- [SP500 Chart Dataset](https://huggingface.co/datasets/sogosonnet/SP500-Chart-Dataset) consists of rendered equity charts and forward-return labels, not real XAUUSD screenshots or per-candle pixel annotations.

Accordingly, the real-chart corpus blocker remains **open**. The gallery is only a possible source for a future, permission-cleared annotation effort; it does not authorize creating `VerifiedScreenshotExtraction` or relaxing any fail-closed check.

## Fail-closed provenance boundary

`VerifiedScreenshotExtraction` has a private constructor. There is currently no production factory because the real bitmap-to-OHLC/time pipeline is not complete. Consequently, image intake alone cannot create a token that opens `AnalysisGate`. Tests explicitly assert that even a complete set of screenshots remains blocked.

This is intentional: a same-module caller must not be able to fabricate booleans, candle counts, or image hashes and present them as verified extraction.

## Why this is not production extraction

The detector segments high-contrast chromatic connected components. It has not been validated against a labelled corpus of real XAUUSD screenshots and can confuse chart annotations, zones, or other colored objects with candles. A caller-supplied plot rectangle and a verified chart-specific color profile are still required. OCR anchors and axis fits remain candidates until independently benchmarked.

## Required before enabling analysis

1. Validate plot selection, exact color sampling, timezone selection, and coordinate mapping across real device layouts. The current profile supports only chart bodies matching the two exact sampled colors; unsupported hollow/gradient styles must be rejected.
2. Measure detector precision/recall and exact visible-candle count against a labelled real XAUUSD screenshot corpus spanning supported layouts, zoom levels, themes, annotations, partial edge candles, and chart providers. Synthetic fixtures are not a substitute.
3. Derive price/time residual limits from the labelled corpus; independently verify timezone, timestamp convention, candle closure, and missing-bar/session-gap handling.
4. Only after independent validation may the production provenance factory be added and validated OHLC/time series connected to `ImageOnlyScenarioEngine`; `AnalysisGate` must remain closed for incomplete or unvalidated results.
5. Complete scenario/UI integration, regression, API 36 emulator, and target-device verification.

No screenshot-derived OHLC, trading scenario, or signal is enabled by this bridge.
