# XAUUSD Chart Analyst

Native Android application for XAUUSD chart intake and evidence-based M5 analysis. Version 0.3.0 development build. Candidate analysis and risk-sizing tools are integrated; the project is not yet a validated live-trading system.

## Scope
- XAUUSD only.
- M5 is the only execution timeframe.
- D1 is an optional context timeframe, followed by H4 → H1 → M15 → M5. Ignore the screenshot overlay «بازار بسته است»; it does not invalidate D1.
- Higher timeframes are contextual only.
- No broker order execution.
- No fabricated prices, candle values, win probabilities or trade signals.

## Current code
- Persian RTL Android UI, Photo Picker, private image storage, SHA-256, ordered D1-optional → H4 → H1 → M15 → M5 intake, with the market-closed overlay ignored.
- On-device OCR for chart title/timeframe and price/time axis labels.
- Hash-bound plot selection, exact bullish/bearish color sampling, explicit chart timezone/timestamp convention, native-resolution plot cropping, and pixel-geometry diagnostics.
- OCR preserves exact token boxes where available and proposes plot bounds from repeated price/time axis labels. The proposal is preloaded into the selector but must be visually confirmed; uncertain layouts fall back to manual selection. Chart timezone and bar-open/bar-close convention remain explicit per-image settings.
- The bounded screenshot candidate pipeline maps image geometry and OCR price/time axes into candidate OHLC/time series. Exact real-chart candle recall and axis accuracy have not been independently measured.
- An integrated candidate-preview action connects H4/H1/M15/M5 (plus D1 when configured) to multi-timeframe market structure and bullish/bearish/no-trade scenario analysis. The rightmost visible candle is excluded because its closed state cannot be proved from a static image.
- Preview output includes evidence-strength scores, activation/invalidation conditions, visible swing targets and gross R where defensible. Scores are not probabilities.
- A broker-specific risk calculator estimates lot size from the account balance, risk budget, stop distance, tick size/value, lot constraints and user-entered spread/slippage/commission/swap. It rounds down to the lot step and rejects sizes below broker minimum; contract specifications are never assumed.
- An independent benchmark evaluator compares predictions with same-image, SHA-256-bound candle labels and reports TP/FP/FN, Precision/Recall/F1, box IoU, OHLC MAE and timestamp error. Its protocol is documented in `docs/SCREENSHOT_BENCHMARK_PROTOCOL.md`.
- The preview is research-only: it does not create `VerifiedScreenshotExtraction`, does not open `AnalysisGate`, and does not authorize trade execution.
- No runtime broker, quote, market-feed, or external news access is used by the screenshot-only analysis path.

- OCR assessments are bound to the exact source-image SHA-256; stale or cross-image axis anchors are rejected by the extraction pipeline.

## Release safety
The app must not issue a signal until screenshot-derived OHLC extraction is validated against an independently labelled real-chart corpus, exact visible-candle recall and axis calibration are measured, candle closure and session gaps are handled without inference, verified extraction is safely connected to the scenario engine, and the required analysis and independent out-of-sample validation are complete. No live-feed reconciliation is part of the screenshot-only runtime path. Missing evidence means no signal and no probability.

See:
- docs/ANALYSIS_ENGINE_SPEC.md
- docs/VALIDATION_AND_BACKTEST.md
- docs/IMPLEMENTATION_MATRIX.md
- docs/ROADMAP.md

## Build
GitHub Actions runs unit tests, assembles a debug APK and launches an API 36 emulator smoke test. A successful CI run is not proof of installation or correct operation on a physical Galaxy M33 5G.
