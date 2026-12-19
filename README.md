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
- On-device OCR for chart title/timeframe and labels located near price/time axes. It does **not** extract OHLC candles.
- Read-only Biquote XAUUSD reference quote and multi-timeframe bars. This is not the user's broker feed; its documentation describes mixed-source OHLC.
- Initial closed-bar market-structure and OHLC context features.
- USD high-impact economic-calendar filter, cost-adjusted risk/reward calculator, generic conservative backtest, calibration metrics and a fail-closed decision gate.

## Release safety
The app must not issue a signal until chart OHLC extraction is validated against real screenshots, market data is reconciled, all required methods are implemented and tested, and a strategy has passed cost-aware out-of-sample and walk-forward validation. Missing evidence means no signal and no probability.

See:
- docs/ANALYSIS_ENGINE_SPEC.md
- docs/VALIDATION_AND_BACKTEST.md
- docs/IMPLEMENTATION_MATRIX.md
- docs/ROADMAP.md

## Build
GitHub Actions runs unit tests, assembles a debug APK and launches an API 36 emulator smoke test. A successful CI run is not proof of installation or correct operation on a physical Galaxy M33 5G.
