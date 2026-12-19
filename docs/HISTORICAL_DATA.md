# Historical XAUUSD research data

## Acquisition and provenance

The reproducible workflow is `.github/workflows/historical-xauusd-research.yml`. It pins `dukascopy-node@1.52.0` and requests XAUUSD M5 Bid and Ask candles from 2022-01-01 inclusive to 2026-12-20 exclusive. The latest validated snapshot has 352,402 source timestamps on each side before quote-quality filtering and 352,401 aligned candles after one crossed Bid/Ask timestamp was excluded. The first retained bar is 2022-01-02 23:00 UTC; the last is 2026-12-18 21:55 UTC.

The `dukascopy-node` documentation states that candle timestamps are Unix milliseconds in UTC and mark the start of the period; Bid and Ask OHLC candles are selectable separately. The wrapper is an open-source client for publicly available Dukascopy APIs and explicitly states it is not affiliated with, endorsed by, or vetted by Dukascopy Bank SA:
- https://www.dukascopy-node.app/config/cli
- https://www.dukascopy-node.app/output-formats
- https://www.dukascopy-node.app/custom-batching

## Validation and crossed quotes

Before research, the runner rejects malformed OHLC, non-M5 UTC timestamps, duplicate or mismatched Bid/Ask timestamps, and out-of-window data. If any corresponding Ask OHLC value is below the Bid value, the entire timestamp is excluded from both sides and recorded with the exact field values. It is not repaired, interpolated, or replaced with a neighbouring quote.

In the 2022–2026 snapshot, one timestamp was excluded: 2026-12-15 23:55 UTC. Ask Low and Ask Close were below the corresponding Bid fields. The removal creates an unclassified data interval; the research engine does not bridge it.

## Session gaps and independent segments

The gap audit classifies only two documented XAU precious-metal session transitions, in the DST-aware `America/New_York` timezone:
- Daily maintenance: the XAU session closes at 17:00 and reopens at 18:00 New York time.
- Weekend closure: the Friday 17:00 close to the Sunday 18:00 reopen.

Dukascopy's trading-session table lists XAU trading hours as 18:00–17:00 in `America/New_York`: https://wiki.dukascopy.com/en/page/preview/?url=%2Fdevelopment%2Fdata-export%2Ftrading-sessions. This schedule is used only to classify the reference feed's expected session breaks; it is not assumed to describe the user's broker.

For the latest snapshot the audit identified 985 scheduled daily maintenance gaps, 239 scheduled weekend gaps, and 66 unclassified gaps. An unclassified gap may be a holiday, an early close, a provider interruption, or another unexplained interval; the runner does not guess which.

Every unclassified gap starts a new independent research segment. Confirmed pivots, impulse legs, Fibonacci touches, and immediate-next-bar confirmations cannot bridge the gap. If a simulated position is still open when the gap begins, it is right-censored at the last observed bar and excluded from closed-trade performance. A new independent segment is then evaluated without carrying a position across the unknown interval. Drawdown and consecutive-loss metrics reset between independent segments; the report does not claim a continuous account equity curve across those gaps.

## Execution convention and latest research snapshot

The strategy structure is evaluated on Bid OHLC. Long entries use Ask Open and long exits use Bid OHLC; short entries use Bid Open and short exits use Ask OHLC. This represents the observed historical Bid/Ask spread through executable-side prices rather than adding a second synthetic spread charge.

The latest validated snapshot (workflow run 56; artifact ID `17326275409`) reports:
- Mean closing spread 0.48065, median 0.410, and 95th percentile 0.810.
- 95 closed trades across 42 independent segments; 30 wins and 65 losses.
- Overall expectancy -0.0531R and profit factor 0.9224. Maximum drawdown is 4R within the worst independent segment, not a continuous multi-year account drawdown.
- Development 2022–2023: 47 trades, expectancy -0.1064R, PF 0.8485.
- Validation 2024: 22 trades, expectancy -0.0455R, PF 0.9333.
- Untouched 2025 OOS: 18 trades, expectancy +0.3333R, PF 1.60.
- Untouched 2026 YTD OOS (2026-01-01 to 2026-12-20 exclusive): 8 trades, expectancy -0.6310R, PF 0.2838.

The 2025 and 2026 OOS samples are small. The 2025 result is positive but is not confirmed by the 2026 YTD result. The full sample remains negative and must not be interpreted as evidence of a stable trading edge or as a calibrated win probability. The research status remains `RESEARCH_ONLY_NOT_APPROVED_FOR_LIVE_SIGNALS`.

## Explicit limitations

- Dukascopy reference history is not the user's broker feed. A reference quote is not proof of executable prices at the user's broker.
- The one-tick stop buffer is configured as 0.001 for this research run only. It is not a universal XAUUSD tick size and must not be copied to the user's broker without checking its contract specification.
- The backtest includes historical Bid/Ask spread via separate price sides, but not broker commission, slippage, swap, historical economic-news filters, or broker-specific stop/limit execution rules.
- No time-based exit is imposed by the historical Fibonacci runner. Positions remain open until SL/TP or are right-censored at data end or an unclassified data gap.
- TP1=1R is a milestone only. No partial-exit fraction was specified, so no partial close or break-even transition is fabricated.
- A 3-trade-per-UTC-day cap is used as the conservative end of the guide's 3–5 range. The 1% risk budget is a target policy; position size is not calculated without broker contract and account-currency specifications.
- Prior opposing swing pivots are only a conservative obstacle proxy. They do not constitute a validated strong support/resistance model.
- The qualitative weak/ranging-impulse rule is not applied because the user-provided rule has no objective validated threshold.
- Segment-based metrics are descriptive across independent episodes, not a continuous account simulation across unclassified gaps.
- No statistical power study, complete walk-forward study, independent probability calibration, or independent review is claimed.

Until these gaps are closed, the production decision gate must remain fail-closed and the app must not emit a live Buy/Sell instruction.
