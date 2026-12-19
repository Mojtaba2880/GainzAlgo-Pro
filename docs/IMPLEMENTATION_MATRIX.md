# Implementation matrix — XAUUSD Chart Analyst

This file separates code that exists from features that are actually validated. A compiled module is not automatically a trading-ready method.

| Requirement | Current implementation | Status / missing proof |
|---|---|---|
| Native Android / Persian RTL | Kotlin Activity UI, Photo Picker, local storage | Partial; physical-device UX and lifecycle testing remain |
| D1/H4/H1/M15/M5 intake | Ordered intake, D1 optional, downstream invalidation, SHA-256; «بازار بسته است» overlay ignored | Implemented at domain/storage level; broader device tests remain |
| Image OCR | ML Kit Latin OCR; explicit XAUUSD/timeframe and edge-positioned price/time labels | Partial; sample screenshots supplied for D1/H4/H1/M15/M5; OCR behavior still needs on-device ML Kit verification and broader confidence calibration |
| Chart geometry / candle extraction | No OHLC pixel extractor | Not implemented; no candle values may be inferred from screenshots |
| Independent XAUUSD reference | Read-only Biquote adapter for quote and closed MTF bars; strict JSON, timestamp, bid/ask, stale and UTC-boundary checks; newest-first bars normalized to chronological order | Partial; third-party feed, not user's broker; mixed-source OHLC and live availability require runtime validation |
| Chart/feed reconciliation | Calibrated matcher requiring an approved study, image hash, unique time matches and worst OHLC error | Framework only; no image extractor or approved calibration study/data |
| SMC / ICT / Dow / structure | Confirmed pivots, close-only BOS/CHOCH, wick sweep/reclaim, FVG, displacement and OB candidates; common event IDs/labels | Partial; full definitions, protected structure, OTE, inducement, premium/discount and broad test corpus missing |
| Classical Price Action | Engulfing, pin-bar, inside/outside-bar candidates | Partial; broader patterns, context and validation missing |
| Wyckoff | Spring/upthrust and volume-conditioned SOS/SOW candidates | Partial; phase sequence, range context, and genuine volume validation missing |
| Supply & Demand | OB candidate zones | Partial; base quality, freshness, retests and zone lifecycle missing |
| Support & Resistance | Confirmed pivot clustering with ATR tolerance | Partial; multi-touch validation and tested clustering missing |
| Auction Market Theory | Explicitly unavailable without TPO / volume-at-price | Not implemented |
| Volume | Relative tick-volume context only when values exist | Partial; provider-specific tick volume is not global gold volume |
| Volatility | ATR-like true range and median range ratio | Partial; thresholds/regime calibration missing |
| Momentum | Return and efficiency ratio | Partial; additional tested features/regime context missing |
| Multi-timeframe | Structural direction summary; M5 remains execution frame; no vote counting | Partial; complete cross-timeframe state and scenario logic missing |
| Liquidity | Sweep of confirmed swing levels | Partial; external/internal pool modelling and equal-high/low pools missing |
| Session | DST-aware London/New York opening windows and UTC Asia window | Partial; exact user strategy windows and holiday/session calendar validation missing |
| Risk / Reward | Exact entry/SL/TP1/TP2 prices, cost-adjusted break-even trigger/stop, partial fraction, explicit swap amount | Calculator implemented; not connected to a validated strategy |
| News / fundamentals | USD high-impact calendar window; UNKNOWN blocks rather than CLEAR | Partial; calendar runtime/source validation and broader fundamental context missing |
| Backtesting | Conservative OHLC simulator; next-bar entry; stop-first ambiguous bars; explicit costs; causal Fibonacci M5 engine with 5/5 pivots, 38.2/50 retracement, immediate-next-bar confirmation, one-tick-beyond-swing stop, dynamic 2R target, and all confirmed still-unbroken opposing pivots (including pre-impulse levels); historical runner uses Bid signal structure and executable-side Bid/Ask simulation, crossed-quote exclusion, DST-aware session-gap audit, independent segments at unclassified gaps, gap/data-end right-censoring, and 3-trade UTC daily cap | Historical research run 56 and post-merge run 57 passed; all 20 Python synthetic regressions passed. 2022–2026 snapshot: 95 closed trades across 42 segments, overall expectancy -0.0531R / PF 0.9224; 2025 OOS +0.333R / PF 1.60 (18 trades); 2026 YTD OOS -0.631R / PF 0.284 (8 trades). One crossed Bid/Ask timestamp was excluded, and 66 unclassified gaps split the sample into independent segments; drawdown and loss-streak metrics reset at segment boundaries, so no continuous equity curve is claimed across unclassified gaps. Research-only/unapproved: no power study, full walk-forward, independent calibration, broker costs, historical news filter, or objective weak/ranging-impulse rule. |
| Probability | Brier score and reliability bins; requires OOS rows and approved sample-size/calibration studies; deterministic bootstrap confidence intervals | Framework only; no independent dataset, sample-size power study or calibrated model |
| Decision gate | Typed fail-closed checks for image, OCR, extraction, feed match, news, stats, risk, both scenarios and independent review; selected scenario direction must be explicit and agree with the Risk/Reward plan; candle-close freshness uses overflow-safe timestamp arithmetic | Unit and Android emulator tests pass for empty evidence, missing/mismatched scenario direction, future-dated stats, inconsistent Risk/Reward, and timestamp overflow. Still a validation framework: extraction and validated live evidence are unavailable and the final decision is not connected to production output; must remain closed |
| Final M5 decision | Fibonacci engine emits research proposals only; no production signal generation | Not implemented; obstacle pivots are a conservative proxy, news/cost/risk/daily-limit/independent-review gates are not fully connected |
| APK / device | CI unit tests, debug APK assembly and API 36 emulator smoke test | Physical Galaxy M33 test and live-feed runtime validation remain separate release checks |

## Non-negotiable release blockers

1. Build a robust image-to-OHLC extractor and validate it against a labelled set of real XAUUSD screenshots from supported chart layouts. Until then, image-based OHLC is unavailable.
2. Select and validate a market-data source for live quotes and historical bid/ask or defensible execution costs. Biquote is a reference feed, not the user's broker feed.
3. Build a historical XAUUSD dataset with documented provenance, coverage, UTC timestamps, bid/ask, spread and gaps. Do not infer a 5-minute history from a spot quote.
4. Implement and test each of the 17 requested analytical methods to operational definitions, including deduplication and explicit unavailable states.
5. Fibonacci M5 rules and the historical Bid/Ask research pipeline exist. Workflow 56 adds 2026 YTD OOS, crossed-quote exclusion and DST-aware gap segmentation. The latest result is 95 closed trades across 42 independent segments; overall expectancy -0.0531R / PF 0.9224. 2025 OOS is +0.333R / PF 1.60 on 18 trades, but 2026 YTD OOS is -0.631R / PF 0.284 on only 8 trades; development and 2024 validation are also negative. This is not sufficient evidence for production; a power study, full walk-forward, fully cost-complete broker-parity data and independent validation remain required.
6. Establish sample-size requirements through a documented power study and calibrate probabilities on a separate untouched dataset.
7. Connect all evidence to the final decision gate; run independent review, Android tests, physical-device tests and regression tests.
8. Only then enable output of Buy / Sell / No Trade, entry trigger, SL, TP1/TP2, break-even, partial exits and invalidation. Never fabricate a win probability.
