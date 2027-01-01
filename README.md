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
- OCR preserves exact token boxes and proposes plot bounds from repeated price/time axis labels. When a saved rectangle is absent, the hash-bound OCR proposal is used automatically for candidate-only extraction; manual review/adjustment remains optional. Clearly separated candle candidates continue to be processed when another component is clipped, overlapping or ambiguous; excluded components are counted and shown as local warnings. Automatic hue inference accepts a clearly observed one-sided or two-sided conventional red/green palette; orange/blue and other unsupported hues are never assigned a bullish/bearish direction. Chart timezone and bar-open/bar-close convention are entered explicitly once and inherited by other current timeframe screenshots only when their saved settings agree; conflicting settings are not guessed.
- The bounded screenshot candidate pipeline maps image geometry and OCR price/time axes into candidate OHLC/time series. Exact real-chart candle recall and axis accuracy have not been independently measured.
- An integrated candidate-preview action requires M5 and uses any readable H4/H1/M15 plus optional D1. A missing or unreadable higher timeframe is excluded with a warning instead of blocking the whole preview; limited higher-timeframe coverage increases the no-trade penalty. The validated/production analysis path remains strict. The rightmost visible candle is excluded because its closed state cannot be proved from a static image; the latest contiguous segment must therefore contain at least 11 visible candles to leave 10 closed bars.
- Preview output includes evidence-strength scores, activation/invalidation conditions, visible swing targets and gross R where defensible. Scores are not probabilities.
- A broker-specific risk calculator estimates lot size from the account balance, risk budget, stop distance, tick size/value, lot constraints and user-entered spread/slippage/commission/swap. It rounds down to the lot step and rejects sizes below broker minimum; contract specifications are never assumed.
- An independent benchmark evaluator compares predictions with same-image, SHA-256-bound candle labels and reports TP/FP/FN, Precision/Recall/F1, box IoU, OHLC MAE and timestamp error. Its protocol is documented in `docs/SCREENSHOT_BENCHMARK_PROTOCOL.md`.
- The preview is research-only: it does not create `VerifiedScreenshotExtraction`, does not open `AnalysisGate`, and does not authorize trade execution.
- No runtime broker, quote, market-feed, or external news access is used by the screenshot-only analysis path.
- OCR assessments are bound to the exact source-image SHA-256; stale or cross-image axis anchors are rejected by the extraction pipeline.

## Free and offline operation
- No API key, paid API, account, subscription, or server is required for chart OCR or analysis.
- The merged Android manifest removes `android.permission.INTERNET`; the CI workflow checks the final APK and fails if that permission appears.
- OCR uses `com.google.mlkit:text-recognition:16.0.1`, the **bundled** ML Kit artifact. Its model is packaged into the app at build time instead of being downloaded from Google Play Services at runtime. See the [official ML Kit Android documentation](https://developers.google.com/ml-kit/vision/text-recognition/v2/android).
- Chart images and analysis remain on the device; there is no remote chart-processing endpoint in this screenshot-only application.
- The Android Gradle Plugin automatically signs the `debug` APK with its generated debug certificate. You do **not** need to create, buy, upload, or provide a personal signing keystore, password, API key, or GitHub Actions secret.
- Android does require an installable APK to have a digital signature. This project removes the need for your own release-signing key; it does not create an unsigned APK.
- The GitHub repository is public and the workflow uses a standard GitHub-hosted runner. GitHub states that standard runners in public repositories are free: [GitHub Actions billing](https://docs.github.com/en/actions/concepts/billing-and-usage).
- This is a debug-signed installable build, not a Play Store release. GitHub-hosted workers may generate different debug certificates on different runs. If Android refuses to install a newer APK over an older one because the signatures differ, uninstall the older app before installing the new APK; uninstalling removes the app's local data. Seamless in-place updates require one persistent signing identity.

## Release safety
The app must not issue a signal until screenshot-derived OHLC extraction is validated against an independently labelled real-chart corpus, exact visible-candle recall and axis calibration are measured, candle closure and session gaps are handled without inference, verified extraction is safely connected to the scenario engine, and the required analysis and independent out-of-sample validation are complete. No live-feed reconciliation is part of the screenshot-only runtime path. Missing evidence means no signal and no probability.

See:
- docs/ANALYSIS_ENGINE_SPEC.md
- docs/VALIDATION_AND_BACKTEST.md
- docs/IMPLEMENTATION_MATRIX.md
- docs/ROADMAP.md

## Build
GitHub Actions runs unit tests, assembles the installable debug APK, verifies its signature and absence of the internet permission, and launches an API 36 emulator smoke test. A successful CI run is not proof of installation or correct operation on a physical Galaxy M33 5G.
