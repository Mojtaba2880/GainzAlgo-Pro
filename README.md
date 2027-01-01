# XAUUSD Chart Analyst

Native Android application for XAUUSD chart intake and evidence-based M5 analysis. This project is under active development; current modules are a partial foundation, not a finished trading system.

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
- A hash-bound screenshot candidate pipeline maps image geometry and OCR price/time axes into candidate OHLC/time series. Plot bounds and chart timezone/timestamp convention are still selected by the user; exact real-chart candle recall and axis accuracy have not been independently measured.
- An integrated candidate-preview action connects H4/H1/M15/M5 (plus D1 when configured) to multi-timeframe market structure and bullish/bearish/no-trade scenario analysis. The rightmost visible candle is excluded because its closed state cannot be proved from a static image.
- Preview output includes evidence-strength scores, activation/invalidation conditions, visible swing targets and gross R where defensible. Scores are not probabilities; account risk percentage, lot size and net R are not inferred without account, contract and execution-cost inputs.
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
