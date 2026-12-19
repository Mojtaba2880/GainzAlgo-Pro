# Progress scorecard — 2026-12-19

## Purpose and calculation

This scorecard measures verified completion of product requirements, not elapsed effort, commit count, documentation volume, or whether a build happens to be green. The denominator is 100 weighted points.

For each requirement: `earned points = requirement weight × evidence factor`.

| Evidence state | Factor | Acceptance meaning |
|---|---:|---|
| Not implemented | 0.00 | No working implementation evidenced |
| Framework only | 0.15 | Types/interfaces/scaffolding exist, but the operational capability is absent |
| Partial | 0.25 | A limited subset exists; important required behavior or validation is missing |
| Implemented, not operationally validated | 0.50 | Implementation exists, but required end-to-end/domain validation is incomplete |
| Validated | 0.75 | Acceptance tests and representative domain evidence pass; independent release review remains |
| Independently reviewed and release-validated | 1.00 | Independent review, full acceptance evidence, and applicable release checks pass |

A row cannot receive a higher factor merely because its code compiles or its documentation was updated. A feature that is not safe to use in production remains below full credit.

## Weighted baseline

Baseline: `main` at commit `7b6dcc6513d84c226294e162580b4286ab52e70a`. Open PR #4 is excluded because it remains a draft and has not been merged into main.

| Requirement | Weight | Main-branch evidence state | Factor | Earned |
|---|---:|---|---:|---:|
| Native Android / Persian RTL and lifecycle | 2 | Partial; physical-device UX/lifecycle checks remain | 0.25 | 0.50 |
| Multi-timeframe image intake and local integrity | 3 | Domain/storage implementation exists; broader device validation remains | 0.50 | 1.50 |
| OCR symbol, timeframe and axis-label intake | 4 | Partial; on-device and confidence validation remain | 0.25 | 1.00 |
| Chart geometry and pixel-to-OHLC extraction | 9 | Not implemented | 0.00 | 0.00 |
| Live/reference market data and broker parity | 5 | Partial; Biquote is not the user's broker and runtime parity is unvalidated | 0.25 | 1.25 |
| Chart-to-feed reconciliation | 4 | Framework only; no approved extractor/calibration corpus | 0.15 | 0.60 |
| SMC / ICT / Dow / market structure | 6 | Partial candidates; definitions and corpus incomplete | 0.25 | 1.50 |
| Classical Price Action | 3 | Candidate patterns only; context and validation incomplete | 0.25 | 0.75 |
| Wyckoff | 3 | Candidate events only; phase/range and volume validation incomplete | 0.25 | 0.75 |
| Supply and Demand | 3 | Candidate zones only; lifecycle validation incomplete | 0.25 | 0.75 |
| Support and Resistance | 2 | Pivot clustering exists; multi-touch validation incomplete | 0.25 | 0.50 |
| Auction Market Theory | 2 | Not implemented; required TPO/volume-at-price source unavailable | 0.00 | 0.00 |
| Volume analysis | 2 | Limited relative tick-volume context only | 0.25 | 0.50 |
| Volatility analysis | 2 | Basic range features exist; regime calibration missing | 0.25 | 0.50 |
| Momentum analysis | 2 | Basic return/efficiency features exist; validation missing | 0.25 | 0.50 |
| Multi-timeframe synthesis | 4 | Partial structural summary; scenario logic incomplete | 0.25 | 1.00 |
| Liquidity modelling | 3 | Confirmed-swing sweep only; pool modelling incomplete | 0.25 | 0.75 |
| Session and calendar context | 2 | Session windows exist; strategy/holiday calendar validation missing | 0.25 | 0.50 |
| Risk / Reward and execution costs | 5 | Calculator exists but is not connected to a validated strategy | 0.50 | 2.50 |
| News and fundamental filter | 4 | Partial; runtime source validation and broader context missing | 0.25 | 1.00 |
| Strategy, historical backtest and robustness | 8 | Research engine and synthetic regressions pass, but overall expectancy is negative and research is not production-approved | 0.50 | 4.00 |
| Probability and statistical calibration | 5 | Brier/reliability framework only; no power study or calibrated independent model | 0.15 | 0.75 |
| Fail-closed decision gate | 6 | Core gate and negative-evidence tests exist; production evidence/output is not connected | 0.50 | 3.00 |
| Final M5 Buy / Sell / No Trade decision | 4 | Not implemented as a production decision | 0.00 | 0.00 |
| Regression, release, emulator and physical-device verification | 7 | Main-branch CI evidence exists; physical Galaxy M33 validation and independent release review remain | 0.50 | 3.50 |
| **Total** | **100** | | | **27.60** |

## Current measured completion

**27.60 / 100 weighted points = 27.6%.**

This is a conservative evidence score for the main-branch baseline, not a probability of success, a measure of trading profitability, or a time estimate. It does not count unmerged PR #4. The score can decrease if a previously accepted capability is found defective or its evidence is invalidated.

## Material blockers

1. A labelled real-chart corpus and a validated image-to-OHLC extractor do not exist.
2. The reference feed is not broker-parity data; historical and live execution costs are incomplete.
3. Several analytical families are only candidates or partial features; Auction Market Theory is unavailable without suitable data.
4. Historical Fibonacci research is not approved for live use: overall expectancy is -0.0531R and profit factor is 0.9224; 2026 YTD OOS is negative (-0.6310R, PF 0.2838 on 8 trades).
5. No documented power study, adequate untouched calibration sample, or independent probability model exists.
6. The final decision gate is not connected to validated production evidence and output.
7. Physical-device testing, independent release review, and final release validation remain incomplete.

## Recalculation policy

Recalculate only after inspecting the exact target-branch commit, changed code, test results, relevant datasets, and review evidence. Record the new commit SHA and update both evidence state and earned points. Do not award points for a successful build alone. The APK remains withheld until every requirement is complete, independently reviewed, and release-validated.
