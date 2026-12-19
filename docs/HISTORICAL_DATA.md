# Historical XAUUSD research data

## Acquisition

The reproducible research workflow is `.github/workflows/historical-xauusd-research.yml`. It pins `dukascopy-node@1.52.0` and requests XAUUSD M5 bid and ask candles from 2022-01-01 inclusive to 2026-01-01 exclusive. The direct-download fallback requests volume columns, but the current Fibonacci runner does not consume volume; a reused earlier source artifact may not contain that optional column.

The CLI documentation states that candle timestamps are Unix milliseconds in UTC and mark the start of each period; bid and ask candle prices are separately selectable. M5 history is downloaded in daily periods. The wrapper is an open-source client for Dukascopy's publicly available APIs and explicitly states it is not affiliated with, endorsed by, or vetted by Dukascopy Bank SA:
- https://www.dukascopy-node.app/config/cli
- https://www.dukascopy-node.app/output-formats
- https://www.dukascopy-node.app/custom-batching

## Validation and execution convention

Before research, the script rejects duplicate timestamps, invalid OHLC bars, non-M5 UTC timestamps, bid/ask timestamp mismatches, and any corresponding ask OHLC value below bid. It records non-contiguous timestamps as data gaps; weekend and market-session closures are expected and are not silently interpolated.

The strategy structure is evaluated on bid OHLC, matching the conventional bid chart reference. Long entries use ask open and long exits use bid OHLC; short entries use bid open and short exits use ask OHLC. The historical spread is therefore represented by executable-side prices rather than being added a second time as a synthetic spread charge.

The research run is divided chronologically into 2022–2023 development, 2024 validation and 2025 out-of-sample periods. The script emits a JSON report, trade CSV, source hashes, coverage and gap details, and spread summaries. The workflow retains raw bid/ask CSVs and reports as a time-limited Actions artifact.

## Explicit limitations

- Dukascopy reference history is not the user's broker feed. A reference quote is not proof of executable prices at the user's broker.
- The one-tick stop buffer is configured as 0.001 for this research run only. It is not a universal XAUUSD tick size and must not be copied to the user's broker without checking its contract specification.
- The backtest includes historical bid/ask spread via separate price sides, but not broker commission, slippage, swap, historical economic-news filters, or broker-specific stop/limit execution rules.
- The 48-bar timeout is the simulator's research horizon, not an extra entry rule in the user's Fibonacci guide.
- TP1=1R is a milestone only. No partial-exit fraction was specified, so no partial close or break-even transition is fabricated.
- A 3-trade-per-UTC-day cap is used as the conservative end of the guide's 3–5 range. The 1% risk budget is a target policy; position size is not calculated without broker contract and account-currency specifications.
- Prior opposing swing pivots are only a conservative obstacle proxy. They do not constitute a validated strong support/resistance model.
- No statistical power study, independent probability calibration, or independent review is claimed. Descriptive historical metrics are not a calibrated win probability or a claim of future profitability.

Until these gaps are closed, the production decision gate must remain fail-closed and the app must not emit a live Buy/Sell instruction.
