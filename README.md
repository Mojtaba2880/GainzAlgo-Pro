# XAUUSD Chart Analyst

Native Android application for structured XAUUSD chart intake. The current version is an early, fail-closed foundation: it stores timeframe images and enforces the D1 (optional) → H4 → H1 → M15 → M5 intake order. It does not yet detect candles, extract OHLC, validate live market data, run the analysis methods, or produce trade signals/probabilities.

## Safety and scope
- XAUUSD only; M5 is the execution timeframe.
- Higher timeframes provide context only.
- No entry decision before M5 is supplied.
- No fabricated probabilities or live prices.
- No automated broker orders.
- The analysis gate remains closed until independent image/data validation and out-of-sample statistical evidence exist.

See `docs/ANALYSIS_ENGINE_SPEC.md`, `docs/VALIDATION_AND_BACKTEST.md`, and `docs/ROADMAP.md` for the intended design and unimplemented work.

## Build
The GitHub Actions workflow runs unit tests and assembles a debug APK. A successful build does not establish that the app has been installed or validated on a physical device.
