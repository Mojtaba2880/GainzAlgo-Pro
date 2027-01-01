# Progress scorecard — 2026-12-19 (full-scope baseline)

## Purpose and calculation

This scorecard measures evidence-backed completion of the full product scope recorded in `docs/IMPLEMENTATION_MATRIX.md`, including both the 17 core analytical families and the expanded analysis families. It does not measure elapsed effort, commit count, documentation volume, or build success alone.

For each requirement: `earned points = requirement weight × evidence factor`.

| Evidence state | Factor | Acceptance meaning |
|---|---:|---|
| Not implemented | 0.00 | No working implementation evidenced |
| Framework only | 0.15 | Types/interfaces/scaffolding exist, but the operational capability is absent |
| Partial | 0.25 | A limited subset exists; important required behavior or validation is missing |
| Implemented, not operationally validated | 0.50 | Implementation exists, but required end-to-end/domain validation is incomplete |
| Validated | 0.75 | Acceptance tests and representative domain evidence pass; independent release review remains |
| Independently reviewed and release-validated | 1.00 | Independent review, full acceptance evidence, and applicable release checks pass |

A row cannot receive a higher factor merely because its code compiles or its documentation was updated. Where a broad family contains a small working subset but most required capability is absent, it remains Partial or Not implemented as shown below.

## Full-scope weighted baseline

Baseline: `main` at commit `7b6dcc6513d84c226294e162580b4286ab52e70a`. Open PR #4 and PR #5 are excluded because they are unmerged drafts. The 29 rows below cover the core requirements plus the expanded families explicitly included in the implementation matrix. Shared concepts are grouped to avoid counting the same implementation twice.

| Requirement | Weight | Main-branch evidence state | Factor | Earned |
|---|---:|---|---:|---:|
| Native Android / Persian RTL and lifecycle | 2 | Partial; physical-device UX/lifecycle checks remain | 0.25 | 0.50 |
| Multi-timeframe image intake and local integrity | 2 | Domain/storage implementation exists; broader device validation remains | 0.50 | 1.00 |
| OCR symbol, timeframe and axis-label intake | 3 | Partial; on-device and confidence validation remain | 0.25 | 0.75 |
| Chart geometry and pixel-to-OHLC extraction | 9 | Not implemented | 0.00 | 0.00 |
| Screenshot price/time axis calibration and pixel-to-price mapping | 4 | OCR labels exist, but calibrated axis-anchor geometry is not implemented on main | 0.15 | 0.60 |
| Visible-candle pixel evidence and image-to-OHLC consistency | 3 | No unique screenshot-derived candle geometry or verified image/OHLC mapping on main | 0.00 | 0.00 |
| SMC / ICT / Dow / market structure | 4 | Partial candidates; definitions, protected structure and corpus incomplete | 0.25 | 1.00 |
| Classical Price Action | 2 | Candidate patterns only; context and validation incomplete | 0.25 | 0.50 |
| Wyckoff | 2 | Candidate events only; phase/range and volume validation incomplete | 0.25 | 0.50 |
| Supply and Demand | 2 | Candidate zones only; lifecycle validation incomplete | 0.25 | 0.50 |
| Support and Resistance | 2 | Pivot clustering exists; multi-touch validation incomplete | 0.25 | 0.50 |
| Auction Market / Market Profile | 3 | Not implemented; TPO and volume-at-price data unavailable | 0.00 | 0.00 |
| Volume and order-flow analysis | 3 | Limited relative tick-volume context only; aggressor-side/order-flow evidence absent | 0.25 | 0.75 |
| Volatility analysis | 2 | Basic range features exist; regime calibration missing | 0.25 | 0.50 |
| Momentum analysis | 2 | Basic return/efficiency features exist; validation missing | 0.25 | 0.50 |
| Multi-timeframe synthesis | 3 | Partial structural summary; complete state and scenario logic missing | 0.25 | 0.75 |
| Liquidity modelling | 2 | Confirmed-swing sweep only; external/internal pool modelling incomplete | 0.25 | 0.50 |
| Session, temporal and seasonality analysis | 4 | Session windows exist; strategy/holiday calendar and time-bucket validation incomplete on main | 0.25 | 1.00 |
| Risk / Reward and execution costs | 5 | Calculator exists but is not connected to a validated strategy or broker-complete cost model | 0.50 | 2.50 |
| Screenshot-visible macro/intermarket context | 4 | External news/calendar and market feeds are not part of the screenshot-only runtime; no screenshot-panel extraction is implemented | 0.00 | 0.00 |
| Positioning and derivatives | 2 | Not implemented; COT, futures OI, ETF-flow and options sources not integrated | 0.00 | 0.00 |
| Sentiment analysis | 2 | Not implemented with a documented, validated provider and sampling method | 0.00 | 0.00 |
| Classical chart geometry, harmonic, Elliott and cycle analysis | 5 | Not implemented to operational definitions with causal pivots and invalidation | 0.00 | 0.00 |
| Strategy, historical backtest and robustness | 8 | Research engine and synthetic regressions pass, but overall expectancy is negative and research is not production-approved | 0.50 | 4.00 |
| Quantitative analysis, probability and statistical calibration | 5 | Brier/reliability framework only; no completed power study or independently calibrated model | 0.15 | 0.75 |
| Portfolio and scenario risk | 3 | No validated account-level exposure, correlated-position or portfolio stress engine | 0.00 | 0.00 |
| Fail-closed decision gate | 5 | Core gate and negative-evidence tests exist; validated production evidence/output is not connected | 0.50 | 2.50 |
| Final M5 Buy / Sell / No Trade decision | 3 | Not implemented as a production decision | 0.00 | 0.00 |
| Regression, release, emulator and physical-device verification | 4 | Main-branch CI evidence exists; physical Galaxy M33 validation and independent release review remain | 0.50 | 2.00 |
| **Total** | **100** | | | **21.60** |

## Current measured completion

**21.60 / 100 weighted points = 21.60%.**

This scorecard corrects the previous denominator by excluding live/reference feed, broker parity and chart-to-feed matching from the screenshot-only product scope. It also removes credit previously assigned to an external USD news-window framework, because external calendars/news are not part of the app's screenshot-analysis path. The resulting 29-row, 100-point model measures image intake, screenshot-derived analysis, model research and release evidence; it is not a probability of success, a measure of trading profitability, or a time estimate.

Legacy Biquote and chart/feed reconciliation code may remain in the repository for historical research, but neither is a product requirement, release blocker, nor source of completion credit for screenshot analysis. PR #4's screenshot-axis and visible-candle evidence work is tracked separately below; it does not establish that a pixel-to-OHLC detector is implemented.

## PR #4 feature-branch snapshot — 2026-12-20

This is a separate, non-merged working-branch calculation; it does not replace the `main` baseline above.

- PR #4 branch head inspected: `6f0a56c6fb085a78ba097fcb3e50f860c3122338`.
- Screenshot price/time axis calibration (weight 4): main factor 0.15 (0.60 earned); PR #4 contains OCR axis anchors and an affine calibration candidate with bounds, monotonicity and residual checks. Branch factor 0.50 (2.00 earned), because implementation and regression tests exist but representative real-chart calibration and current CI validation are not complete. Increment: **+1.40 points**.
- Visible-candle image evidence contract (weight 3): main factor 0.00; PR #4 adds the unique in-plot pixel-box/count/OHLC consistency guard and negative regression cases, but no actual pixel detector. Branch factor 0.15 (0.45 earned). Increment: **+0.45 point**.
- Temporal analysis (weight 4): main factor 0.25 (1.00 earned). PR #4 implements timestamp convention handling, cadence/gap audit, DST-aware IANA sessions, opening-range completeness, hour/weekday distributions and regression coverage. Branch factor 0.50 (2.00 earned), with operational/domain validation incomplete. Increment: **+1.00 point**.
- Final M5 scenarios (weight 3): main factor 0.00. PR #4 adds a first image-only scenario evidence-scoring engine, bullish/bearish/no-trade cases, activation/invalidation/target candidates and initial regression tests. As the real pixel-to-OHLC extractor is absent and the engine is not connected to image intake/UI, branch factor remains framework-only (0.15), earning 0.45 points. Increment: **+0.45 point**.
- All other row factors remain unchanged. The feature-branch working calculation is **24.90 / 100 = 24.90%** (21.60 main baseline + 1.40 axis calibration + 0.45 screenshot-evidence contract + 1.00 temporal analysis + 0.45 scenario-engine framework).
- CI run #349 (`50538081221`) failed in Kotlin compilation because `MainActivity.kt` was malformed; APK assembly and emulator smoke tests were skipped. Commit `1d52e46181aeb3ccbbf17a9f0409002f8585c5bc` repairs the file. Run #350 (`50538544817`) was cancelled before unit tests completed. Run #351 (`50538636738`) checked earlier head `413eb420722ff18de9251cef5822d2818e22943c`: unit tests and debug APK assembly passed, but API 36 emulator smoke test was cancelled after subsequent branch updates. Run #354 (`50538936141`) checked earlier head `a2521bc8661996c8a744d9584beed01366fb0180`: unit tests and debug APK assembly passed, but emulator smoke test was cancelled after subsequent branch updates. The APK artifact from #354 still contained `android.permission.INTERNET` due to a transitive manifest entry; the current head adds a Manifest Merger removal rule and an instrumentation test to detect this. CI run #358 (`50539212389`) for head `7383360c0d8703b52b91e73002fb617e8c4de2b0` completed successfully: unit tests, debug APK assembly, and API 36 emulator smoke test all passed. The APK merged manifest was inspected and contains no INTERNET permission. The latest head `6f0a56c6fb085a78ba097fcb3e50f860c3122338` adds a geometry-only chromatic candle candidate detector and synthetic tests; Android CI run #363 (`50539879387`) for latest head `6f0a56c6fb085a78ba097fcb3e50f860c3122338` completed successfully: unit tests, debug APK assembly/upload, and API 36 emulator smoke test all passed. This validates the current synthetic test/build path only; it does not establish real-chart detector accuracy or end-to-end OHLC extraction.
- A conservative pixel-geometry candidate detector now exists with synthetic tests, but it is not connected to Bitmap/OCR intake and does not produce OHLC, candle direction or timestamps. The production pixel-to-OHLC detector and labelled real-chart corpus remain unimplemented. The app UI no longer exposes legacy Biquote feed controls; the image-only scenario engine is not connected to a production extractor/UI flow. PR #4 remains open and unmerged, so this score is not part of the merged-main baseline.

## Material blockers

1. A labelled real-chart corpus and a validated image-to-OHLC extractor do not exist.
2. The screenshot-only runtime deliberately has no reference-feed or broker-parity dependency. Separate historical execution-cost research remains incomplete and cannot be used to validate screenshot-derived scenario scores.
3. Several core and expanded analytical families are only candidates, partial or not implemented; Auction Market / Market Profile lacks required TPO or volume-at-price data.
4. Historical Fibonacci research is not approved for live use: overall expectancy is -0.0531R and profit factor is 0.9224; 2026 YTD OOS is negative (-0.6310R, PF 0.2838 on 8 trades).
5. No documented power study, adequate untouched calibration sample, or independent probability model exists.
6. Portfolio-level exposure and scenario-risk validation are not implemented.
7. The final decision gate is not connected to fully validated production evidence and output.
8. Physical-device testing, independent release review, and final release validation remain incomplete.

## Recalculation policy

Recalculate only after inspecting the exact target-branch commit, changed code, test results, relevant datasets, and review evidence. Record the new commit SHA and update both evidence state and earned points. Do not award points for a successful build alone. If a capability is found defective or its evidence invalidated, its score must decrease. The APK remains withheld until every requirement is complete, independently reviewed, and release-validated.
