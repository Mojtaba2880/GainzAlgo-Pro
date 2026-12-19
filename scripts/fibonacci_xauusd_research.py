#!/usr/bin/env python3
"""Reproducible, bid/ask-aware research backtest for the documented XAUUSD M5 Fibonacci setup.

This is research tooling, not a live signal engine. It intentionally reports gross R after
historical bid/ask spread only; broker commission, slippage, swap, historical news and broker
contract specifications are not available in the downloaded public dataset.
"""
from __future__ import annotations

import argparse
from bisect import bisect_left
import csv
import hashlib
import heapq
import json
import math
import statistics
from dataclasses import asdict, dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable
from zoneinfo import ZoneInfo


INTERVAL_MS = 300_000
LEFT_RIGHT_BARS = 5
TARGET_R = 2.0
MAX_TRADES_PER_UTC_DAY = 3
MAX_BARS_AFTER_PIVOT_CONFIRMATION = 2**31 - 1
DEFAULT_RETRACEMENTS = (0.382, 0.50)


@dataclass(frozen=True)
class Bar:
    timestamp: int
    open: float
    high: float
    low: float
    close: float

    def valid(self) -> bool:
        return (
            self.timestamp > 0
            and all(math.isfinite(x) and x > 0 for x in (self.open, self.high, self.low, self.close))
            and self.high >= max(self.open, self.close)
            and self.low <= min(self.open, self.close)
            and self.high >= self.low
        )


@dataclass(frozen=True)
class Pivot:
    source_index: int
    confirmed_index: int
    price: float


@dataclass(frozen=True)
class Setup:
    signal_index: int
    direction: str
    impulse_start_index: int
    impulse_end_index: int
    touch_index: int
    retracement: float
    stop_price: float
    target_r: float
    obstacle_levels: tuple[float, ...]


@dataclass
class Trade:
    signal_index: int
    entry_index: int
    exit_index: int
    direction: str
    entry_price: float
    stop_price: float
    target_price: float
    exit_price: float
    outcome: str
    gross_r_after_spread: float
    obstacle_blocked: bool = False
    segment_id: int = 0


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def read_bars(path: Path) -> dict[int, Bar]:
    result: dict[int, Bar] = {}
    with path.open("r", newline="", encoding="utf-8-sig") as stream:
        reader = csv.DictReader(stream)
        required = {"timestamp", "open", "high", "low", "close"}
        if not reader.fieldnames or not required.issubset(set(reader.fieldnames)):
            raise ValueError(f"{path}: CSV header must contain {sorted(required)}")
        for line, row in enumerate(reader, start=2):
            try:
                bar = Bar(
                    int(row["timestamp"]),
                    float(row["open"]),
                    float(row["high"]),
                    float(row["low"]),
                    float(row["close"]),
                )
            except (TypeError, ValueError) as error:
                raise ValueError(f"{path}:{line}: malformed OHLC row") from error
            if not bar.valid():
                raise ValueError(f"{path}:{line}: invalid OHLC bar")
            if bar.timestamp % INTERVAL_MS != 0:
                raise ValueError(f"{path}:{line}: timestamp is not aligned to a UTC M5 boundary")
            if bar.timestamp in result:
                raise ValueError(f"{path}:{line}: duplicate timestamp {bar.timestamp}")
            result[bar.timestamp] = bar
    if not result:
        raise ValueError(f"{path}: no bars downloaded")
    return result


def validate_bid_ask_alignment(bid: list[Bar], ask: list[Bar]) -> None:
    if len(bid) != len(ask):
        raise ValueError("Bid and ask coverage differs; refusing a silently mismatched dataset")
    for b, a in zip(bid, ask):
        if b.timestamp != a.timestamp:
            raise ValueError("Bid and ask timestamps do not match exactly")
        if any(av < bv for av, bv in zip(
            (a.open, a.high, a.low, a.close),
            (b.open, b.high, b.low, b.close),
        )):
            raise ValueError(f"Ask OHLC below corresponding bid OHLC at {b.timestamp}")
    if not all(a.timestamp > b.timestamp for b, a in zip(bid, bid[1:])):
        raise ValueError("M5 timestamps are not strictly increasing")


def exclude_crossed_bid_ask_bars(
    bid: list[Bar], ask: list[Bar]
) -> tuple[list[Bar], list[Bar], list[dict]]:
    """Exclude whole timestamps where any Ask OHLC field is below Bid.

    A negative side spread is not an executable quote. No OHLC value is repaired
    or interpolated; the exact excluded fields and source timestamp are returned
    for the audit report. Matching timestamp coverage is still required.
    """
    if len(bid) != len(ask):
        raise ValueError("Bid and ask coverage differs before crossed-bar audit")
    kept_bid: list[Bar] = []
    kept_ask: list[Bar] = []
    excluded: list[dict] = []
    fields = ("open", "high", "low", "close")
    for bid_bar, ask_bar in zip(bid, ask):
        if bid_bar.timestamp != ask_bar.timestamp:
            raise ValueError("Bid and ask timestamps do not match before crossed-bar audit")
        inverted = {
            field: {
                "bid": getattr(bid_bar, field),
                "ask": getattr(ask_bar, field),
                "ask_minus_bid": getattr(ask_bar, field) - getattr(bid_bar, field),
            }
            for field in fields
            if getattr(ask_bar, field) < getattr(bid_bar, field)
        }
        if inverted:
            excluded.append({
                "timestamp_ms": bid_bar.timestamp,
                "timestamp_utc": datetime.fromtimestamp(
                    bid_bar.timestamp / 1000, tz=timezone.utc
                ).isoformat(),
                "inverted_fields": inverted,
            })
            continue
        kept_bid.append(bid_bar)
        kept_ask.append(ask_bar)
    if not kept_bid:
        raise ValueError("All bid/ask bars were excluded as crossed or invalid")
    return kept_bid, kept_ask, excluded


def _pivots(
    bars: list[Bar],
    segment_ids: list[int] | None = None,
) -> tuple[list[Pivot], list[Pivot]]:
    if segment_ids is not None and len(segment_ids) != len(bars):
        raise ValueError("Segment identifiers must have one entry per candle")
    highs: list[Pivot] = []
    lows: list[Pivot] = []
    right = LEFT_RIGHT_BARS
    left = LEFT_RIGHT_BARS
    for confirmation_index in range(left + right, len(bars)):
        pivot_index = confirmation_index - right
        window_start = pivot_index - left
        if segment_ids is not None and segment_ids[window_start] != segment_ids[confirmation_index]:
            # Never confirm a five-left/five-right swing across an unclassified data gap.
            continue
        pivot = bars[pivot_index]
        before = bars[window_start:pivot_index]
        after = bars[pivot_index + 1:confirmation_index + 1]
        if all(pivot.high > item.high for item in before) and all(pivot.high > item.high for item in after):
            highs.append(Pivot(pivot_index, confirmation_index, pivot.high))
        if all(pivot.low < item.low for item in before) and all(pivot.low < item.low for item in after):
            lows.append(Pivot(pivot_index, confirmation_index, pivot.low))
    return highs, lows


def _last_swing_before(pivots: list[Pivot], source_indexes: list[int], target: int) -> Pivot | None:
    position = bisect_left(source_indexes, target) - 1
    return pivots[position] if position >= 0 else None


def _active_obstacle_levels(
    direction: str,
    signal_index: int,
    bars: list[Bar],
    confirmed_pivots: list[Pivot],
) -> tuple[float, ...]:
    """Return all confirmed opposing pivots still active at signal time.

    Do not discard a level merely because it predates the impulse: an older,
    unbroken swing can still be resistance/support in the projected path.
    A high pivot ceases to be resistance after a later close above it; a low
    pivot ceases to be support after a later close below it. Wick probes alone
    do not invalidate the level.
    """
    active: list[float] = []
    for pivot in confirmed_pivots:
        if pivot.confirmed_index > signal_index:
            continue
        if direction == "BULLISH":
            broken = any(
                bars[i].close > pivot.price
                for i in range(pivot.confirmed_index + 1, signal_index + 1)
            )
        else:
            broken = any(
                bars[i].close < pivot.price
                for i in range(pivot.confirmed_index + 1, signal_index + 1)
            )
        if not broken:
            active.append(pivot.price)
    return tuple(active)


def generate_setups(
    bars: list[Bar],
    tick_size: float,
    retracements: Iterable[float] = DEFAULT_RETRACEMENTS,
    segment_break_before_indices: Iterable[int] = (),
) -> list[Setup]:
    if not math.isfinite(tick_size) or tick_size <= 0:
        raise ValueError("A positive, explicitly documented tick size is required")
    levels = tuple(sorted(set(float(x) for x in retracements)))
    if not levels or any(not math.isfinite(x) or not 0 < x < 1 for x in levels):
        raise ValueError("Retracement levels must be unique values strictly between 0 and 1")
    if not all(bar.valid() for bar in bars) or not all(
        a.timestamp > b.timestamp for b, a in zip(bars, bars[1:])
    ):
        raise ValueError("Input candles are invalid or not chronological")

    break_indexes = set(segment_break_before_indices)
    if any(not isinstance(index, int) or index <= 0 or index >= len(bars) for index in break_indexes):
        raise ValueError("Segment break indexes must be valid candle indexes after the first bar")
    segment_ids: list[int] = []
    segment_id = 0
    for index in range(len(bars)):
        if index in break_indexes:
            segment_id += 1
        segment_ids.append(segment_id)

    highs, lows = _pivots(bars, segment_ids)
    pending: dict[str, tuple[Setup, float]] = {}
    consumed: set[str] = set()
    setups: list[Setup] = []
    leg_cache: dict[str, tuple[str, Pivot, Pivot]] = {}
    known_highs: list[Pivot] = []
    known_lows: list[Pivot] = []
    known_high_sources: list[int] = []
    known_low_sources: list[int] = []
    high_cursor = 0
    low_cursor = 0
    active_high_heap: list[tuple[float, int, int]] = []
    active_low_heap: list[tuple[float, int, int]] = []
    active_highs: dict[tuple[int, int], Pivot] = {}
    active_lows: dict[tuple[int, int], Pivot] = {}

    for index, candle in enumerate(bars):
        if index in break_indexes:
            # A setup or pending next-bar confirmation cannot cross unknown missing bars.
            pending.clear()
        # A close through a confirmed opposing pivot invalidates that level.
        # Heaps make expiry incremental instead of rescanning every prior candle.
        while active_high_heap and candle.close > active_high_heap[0][0]:
            _, source_index, confirmed_index = heapq.heappop(active_high_heap)
            active_highs.pop((source_index, confirmed_index), None)
        while active_low_heap and candle.close < -active_low_heap[0][0]:
            _, source_index, confirmed_index = heapq.heappop(active_low_heap)
            active_lows.pop((source_index, confirmed_index), None)

        while high_cursor < len(highs) and highs[high_cursor].confirmed_index <= index:
            pivot = highs[high_cursor]
            known_highs.append(pivot)
            known_high_sources.append(pivot.source_index)
            key = (pivot.source_index, pivot.confirmed_index)
            active_highs[key] = pivot
            heapq.heappush(active_high_heap, (pivot.price, *key))
            high_cursor += 1
        while low_cursor < len(lows) and lows[low_cursor].confirmed_index <= index:
            pivot = lows[low_cursor]
            known_lows.append(pivot)
            known_low_sources.append(pivot.source_index)
            key = (pivot.source_index, pivot.confirmed_index)
            active_lows[key] = pivot
            heapq.heappush(active_low_heap, (-pivot.price, *key))
            low_cursor += 1
        legs: list[tuple[str, Pivot, Pivot]] = []

        latest_high = known_highs[-1] if known_highs else None
        latest_low = known_lows[-1] if known_lows else None
        if latest_high:
            prior_low = _last_swing_before(known_lows, known_low_sources, latest_high.source_index)
            if (
                prior_low
                and segment_ids[prior_low.source_index] == segment_ids[latest_high.source_index] == segment_ids[index]
                and latest_high.price > prior_low.price
            ):
                key = f"BULLISH:{prior_low.source_index}:{latest_high.source_index}"
                if key not in leg_cache:
                    leg_cache[key] = ("BULLISH", prior_low, latest_high)
                legs.append(leg_cache[key])
        if latest_low:
            prior_high = _last_swing_before(known_highs, known_high_sources, latest_low.source_index)
            if (
                prior_high
                and segment_ids[prior_high.source_index] == segment_ids[latest_low.source_index] == segment_ids[index]
                and prior_high.price > latest_low.price
            ):
                key = f"BEARISH:{prior_high.source_index}:{latest_low.source_index}"
                if key not in leg_cache:
                    leg_cache[key] = ("BEARISH", prior_high, latest_low)
                legs.append(leg_cache[key])

        for direction, start, end in legs:
            if segment_ids[start.source_index] != segment_ids[end.source_index] or segment_ids[end.source_index] != segment_ids[index]:
                continue
            key = f"{direction}:{start.source_index}:{end.source_index}"
            confirmed_at = end.confirmed_index
            if (
                key in consumed
                or index < confirmed_at
                or index - confirmed_at > MAX_BARS_AFTER_PIVOT_CONFIRMATION
            ):
                continue
            distance = abs(end.price - start.price)
            if distance <= 0:
                continue
            stop = start.price + (-tick_size if direction == "BULLISH" else tick_size)
            first_stop_check = end.source_index + 1 if index == confirmed_at else index
            stop_breached = any(
                bars[check_index].low <= stop if direction == "BULLISH"
                else bars[check_index].high >= stop
                for check_index in range(first_stop_check, index + 1)
            )
            if stop_breached:
                pending.pop(key, None)
                consumed.add(key)
                continue
            active = pending.get(key)
            if active is not None:
                setup, touch_extreme = active
                if index == setup.touch_index + 1:
                    confirmed = (
                        candle.close > touch_extreme
                        if direction == "BULLISH" else candle.close < touch_extreme
                    )
                    pending.pop(key, None)
                    if confirmed:
                        # Only live opposing structure formed from the impulse end onward
                        # can obstruct the executable path; already broken levels are stale.
                        # These maps already contain every confirmed opposing pivot
                        # that remains unbroken as of this signal close. Re-scanning the
                        # historical bars for each setup would undo the incremental-heap
                        # optimization and make long research runs needlessly expensive.
                        obstacles = tuple(
                            pivot.price
                            for pivot in (
                                active_highs.values()
                                if direction == "BULLISH"
                                else active_lows.values()
                            )
                        )
                        setups.append(Setup(
                            index, direction, start.source_index, end.source_index,
                            setup.touch_index, setup.retracement, stop, TARGET_R, obstacles
                        ))
                        consumed.add(key)
                        continue
                    # The immediately following candle failed confirmation. This touch
                    # is invalid; the current candle may independently create a new touch.

            still_before_stop = candle.low > stop if direction == "BULLISH" else candle.high < stop
            touched_levels = []
            if still_before_stop:
                for retracement in levels:
                    level_price = (
                        end.price - distance * retracement
                        if direction == "BULLISH"
                        else end.price + distance * retracement
                    )
                    if candle.low <= level_price <= candle.high:
                        touched_levels.append(retracement)
            # OHLC cannot reveal the intrabar order when one candle spans multiple
            # enabled Fibonacci levels; discard this ambiguous touch rather than pick one.
            if len(touched_levels) == 1:
                retracement = touched_levels[0]
                placeholder = Setup(
                    index, direction, start.source_index, end.source_index,
                    index, retracement, stop, TARGET_R, ()
                )
                touch_extreme = candle.high if direction == "BULLISH" else candle.low
                pending[key] = (placeholder, touch_extreme)

    unique: dict[tuple[str, int, int], Setup] = {}
    for setup in setups:
        unique[(setup.direction, setup.impulse_start_index, setup.impulse_end_index)] = setup
    by_signal: dict[int, list[Setup]] = {}
    for setup in unique.values():
        by_signal.setdefault(setup.signal_index, []).append(setup)
    # Opposing or multiple setups on one close are ambiguous; discard rather than choose.
    return [items[0] for items in by_signal.values() if len(items) == 1]


def backtest(
    bid: list[Bar],
    ask: list[Bar],
    setups: list[Setup],
    segment_break_before_indices: Iterable[int] = (),
) -> list[Trade]:
    if len(bid) != len(ask) or any(b.timestamp != a.timestamp for b, a in zip(bid, ask)):
        raise ValueError("Bid/ask bars must be exactly aligned for execution simulation")
    gap_breaks = set(segment_break_before_indices)
    if any(not isinstance(index, int) or index <= 0 or index >= len(bid) for index in gap_breaks):
        raise ValueError("Execution gap indexes must be valid candle indexes after the first bar")
    trades: list[Trade] = []
    available_from = 1
    daily_counts: dict[str, int] = {}
    segment_ids: list[int] = []
    current_segment = 0
    for index in range(len(bid)):
        if index in gap_breaks:
            current_segment += 1
        segment_ids.append(current_segment)
    for setup in sorted(setups, key=lambda x: x.signal_index):
        entry_index = setup.signal_index + 1
        if entry_index < available_from:
            continue
        if entry_index >= len(bid):
            continue
        if entry_index in gap_breaks:
            trades.append(Trade(
                setup.signal_index, entry_index, entry_index, setup.direction,
                0.0, setup.stop_price, 0.0, math.nan,
                "INVALID_ENTRY_AT_UNCLASSIFIED_GAP", 0.0
            ))
            continue
        day = utc_date(bid[entry_index].timestamp)
        if daily_counts.get(day, 0) >= MAX_TRADES_PER_UTC_DAY:
            trades.append(Trade(setup.signal_index, entry_index, entry_index, setup.direction,
                                0.0, setup.stop_price, 0.0, 0.0, "INVALID_DAILY_LIMIT", 0.0))
            continue
        long = setup.direction == "BULLISH"
        entry = ask[entry_index].open if long else bid[entry_index].open
        stop_distance = entry - setup.stop_price if long else setup.stop_price - entry
        target = entry + stop_distance * setup.target_r if long else entry - stop_distance * setup.target_r
        if not math.isfinite(stop_distance) or stop_distance <= 0 or not math.isfinite(target):
            trades.append(Trade(setup.signal_index, entry_index, entry_index, setup.direction,
                                entry, setup.stop_price, target, entry, "INVALID", 0.0))
            continue
        if not setup.obstacle_levels:
            trades.append(Trade(setup.signal_index, entry_index, entry_index, setup.direction,
                                entry, setup.stop_price, target, entry, "INVALID_NO_OBSTACLE_EVIDENCE", 0.0))
            continue
        blocked = any(
            level > entry and level < target if long else level < entry and level > target
            for level in setup.obstacle_levels
        )
        if blocked:
            trades.append(Trade(setup.signal_index, entry_index, entry_index, setup.direction,
                                entry, setup.stop_price, target, entry, "INVALID_OBSTACLE", 0.0, True))
            continue

        # No time-based exit exists in the user's rules. Keep the position open until
        # SL/TP or the end of available data; right-censored positions are not closed trades.
        last_index = len(bid) - 1
        exit_index = last_index
        exit_price = bid[last_index].close if long else ask[last_index].close
        outcome = "OPEN_AT_DATA_END"
        for i in range(entry_index, last_index + 1):
            if i in gap_breaks:
                # The outcome may have changed during the unobserved interval.
                # Censor the open position; never infer a fill from the first bar after the gap.
                exit_index = i - 1
                exit_price = math.nan
                outcome = "OPEN_AT_UNCLASSIFIED_GAP"
                break
            stop_hit = bid[i].low <= setup.stop_price if long else ask[i].high >= setup.stop_price
            target_hit = bid[i].high >= target if long else ask[i].low <= target
            if stop_hit:
                exit_index = i
                exit_price = min(setup.stop_price, bid[i].open) if long else max(setup.stop_price, ask[i].open)
                outcome = "LOSS"
                break
            if target_hit:
                exit_index = i
                exit_price = target
                outcome = "WIN"
                break
        if outcome in {"OPEN_AT_DATA_END", "OPEN_AT_UNCLASSIFIED_GAP"}:
            trades.append(Trade(
                setup.signal_index, entry_index, exit_index, setup.direction,
                entry, setup.stop_price, target, math.nan, outcome, math.nan
            ))
            daily_counts[day] = daily_counts.get(day, 0) + 1
            if outcome == "OPEN_AT_UNCLASSIFIED_GAP":
                # Close this simulation episode at the data gap. Do not infer the
                # missing exit. A later contiguous segment is evaluated as a new,
                # independent episode with no position carried across the gap.
                available_from = exit_index + 1
            else:
                available_from = len(bid)
            continue

        gross = (exit_price - entry) if long else (entry - exit_price)
        gross_r = gross / stop_distance
        trades.append(Trade(setup.signal_index, entry_index, exit_index, setup.direction,
                            entry, setup.stop_price, target, exit_price, outcome, gross_r))
        daily_counts[day] = daily_counts.get(day, 0) + 1
        available_from = exit_index + 1
    # Each non-contiguous segment is an independent simulation episode. A censored
    # position is never carried across the unknown interval; no continuous account
    # equity curve is claimed between segments.
    for trade in trades:
        segment_index = min(max(trade.entry_index, 0), len(segment_ids) - 1)
        trade.segment_id = segment_ids[segment_index]
    return trades


def metrics(trades: list[Trade]) -> dict:
    valid = [x for x in trades if x.outcome in {"WIN", "LOSS"}]
    censored_at_data_end = [x for x in trades if x.outcome == "OPEN_AT_DATA_END"]
    censored_at_gap = [x for x in trades if x.outcome == "OPEN_AT_UNCLASSIFIED_GAP"]
    wins = [x for x in valid if x.gross_r_after_spread > 0]
    losses = [x for x in valid if x.gross_r_after_spread < 0]
    gross_profit = sum(x.gross_r_after_spread for x in wins)
    gross_loss = -sum(x.gross_r_after_spread for x in losses)
    max_dd = 0.0
    max_streak = 0
    for segment_id in sorted({trade.segment_id for trade in valid}):
        segment_trades = [trade for trade in valid if trade.segment_id == segment_id]
        equity = peak = 0.0
        streak = 0
        for trade in segment_trades:
            equity += trade.gross_r_after_spread
            peak = max(peak, equity)
            max_dd = max(max_dd, peak - equity)
            streak = streak + 1 if trade.gross_r_after_spread < 0 else 0
            max_streak = max(max_streak, streak)
    return {
        "closed_trades": len(valid),
        "independent_segments_with_closed_trades": len({trade.segment_id for trade in valid}),
        "drawdown_and_loss_streak_reset_at_unclassified_gaps": True,
        "open_at_data_end_right_censored": len(censored_at_data_end),
        "open_at_unclassified_gap_right_censored": len(censored_at_gap),
        "right_censored_total": len(censored_at_data_end) + len(censored_at_gap),
        "invalid_or_blocked": len(trades) - len(valid) - len(censored_at_data_end) - len(censored_at_gap),
        "wins": len(wins),
        "losses": len(losses),
        "win_rate_descriptive_only": len(wins) / len(valid) if valid else None,
        "expectancy_gross_R_after_spread": sum(x.gross_r_after_spread for x in valid) / len(valid) if valid else None,
        "profit_factor_gross_after_spread": gross_profit / gross_loss if gross_loss > 0 else None,
        "max_drawdown_gross_R": max_dd if valid else None,
        "max_consecutive_losses": max_streak,
        "no_commission_slippage_swap_or_historical_news": True,
        "not_a_calibrated_probability": True,
    }


def utc_date(timestamp: int) -> str:
    return datetime.fromtimestamp(timestamp / 1000, tz=timezone.utc).date().isoformat()


def classify_market_gap(previous_open_ms: int, next_open_ms: int) -> str:
    """Classify only the well-defined FX/metal daily maintenance and weekend closures.

    Dukascopy M5 bars use UTC timestamps. The regular maintenance break is treated
    in America/New_York local market time to remain DST-aware. Other gaps are
    deliberately left unclassified rather than guessed to be holidays or outages.
    """
    new_york = ZoneInfo("America/New_York")
    previous_close = datetime.fromtimestamp(
        (previous_open_ms + INTERVAL_MS) / 1000, tz=timezone.utc
    ).astimezone(new_york)
    next_open = datetime.fromtimestamp(
        next_open_ms / 1000, tz=timezone.utc
    ).astimezone(new_york)
    market_close = datetime.min.time().replace(hour=17, minute=0)
    market_reopen = datetime.min.time().replace(hour=18, minute=0)

    if (
        previous_close.date() == next_open.date()
        and previous_close.weekday() < 5
        and previous_close.time() == market_close
        and next_open.time() == market_reopen
    ):
        return "SCHEDULED_DAILY_MAINTENANCE"
    if (
        previous_close.weekday() == 4
        and previous_close.time() == market_close
        and next_open.weekday() == 6
        and next_open.time() == market_reopen
    ):
        return "SCHEDULED_WEEKEND_CLOSURE"
    return "UNCLASSIFIED_GAP"


def audit_data_gaps(bars: list[Bar]) -> tuple[list[dict], set[int]]:
    """Return all non-contiguous intervals and segment boundaries for unknown gaps.

    Scheduled daily and weekend market closures are retained as valid trading
    session transitions. Every other gap starts a new independent strategy segment,
    so pivots, impulses, touches and next-bar confirmations cannot bridge missing
    or unexplained bars.
    """
    gaps: list[dict] = []
    segment_break_before_indices: set[int] = set()
    for next_index, (previous, current) in enumerate(zip(bars, bars[1:]), start=1):
        difference = current.timestamp - previous.timestamp
        if difference <= INTERVAL_MS:
            continue
        classification = classify_market_gap(previous.timestamp, current.timestamp)
        if classification == "UNCLASSIFIED_GAP":
            segment_break_before_indices.add(next_index)
        gaps.append({
            "from_utc": datetime.fromtimestamp(
                previous.timestamp / 1000, tz=timezone.utc
            ).isoformat(),
            "to_utc": datetime.fromtimestamp(
                current.timestamp / 1000, tz=timezone.utc
            ).isoformat(),
            "minutes": difference / 60_000,
            "classification": classification,
        })
    return gaps, segment_break_before_indices


def run_period(bid: list[Bar], all_trades: list[Trade], start: str, end: str) -> dict:
    start_ms = int(datetime.fromisoformat(start).replace(tzinfo=timezone.utc).timestamp() * 1000)
    end_ms = int(datetime.fromisoformat(end).replace(tzinfo=timezone.utc).timestamp() * 1000)
    entered_in_period = [
        trade for trade in all_trades
        if start_ms <= bid[trade.entry_index].timestamp < end_ms
    ]
    # A position still open at the period boundary affects later eligibility, but is not
    # counted as a completed observation in this period.
    completed_in_period = [
        trade for trade in entered_in_period
        if bid[trade.exit_index].timestamp < end_ms and
        trade.outcome not in {"OPEN_AT_DATA_END", "OPEN_AT_UNCLASSIFIED_GAP"}
    ]
    return {
        "period_utc": {"start_inclusive": start, "end_exclusive": end},
        "open_at_period_end_excluded": len(entered_in_period) - len(completed_in_period),
        "metrics": metrics(completed_in_period),
        "trades": [asdict(x) for x in completed_in_period],
    }


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--bid", type=Path, required=True)
    parser.add_argument("--ask", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--tick-size", type=float, required=True,
                        help="Reference feed minimum price increment; not the user's broker specification")
    parser.add_argument(
        "--end-date",
        default="2026-12-20",
        help="Exclusive UTC end date (YYYY-MM-DD) for the historical sample",
    )
    args = parser.parse_args()
    try:
        end_date = datetime.strptime(args.end_date, "%Y-%m-%d").date()
    except ValueError as error:
        parser.error(f"--end-date must be a valid YYYY-MM-DD date: {error}")
    if end_date <= datetime(2022, 1, 1).date():
        parser.error("--end-date must be after the fixed 2022-01-01 UTC start date")
    end_date_text = end_date.isoformat()
    args.output.mkdir(parents=True, exist_ok=True)

    bid_map = read_bars(args.bid)
    ask_map = read_bars(args.ask)
    bid_timestamps, ask_timestamps = set(bid_map), set(ask_map)
    if bid_timestamps != ask_timestamps:
        raise ValueError(
            f"Bid/ask timestamp coverage mismatch: bid_only={len(bid_timestamps-ask_timestamps)}, "
            f"ask_only={len(ask_timestamps-bid_timestamps)}"
        )
    source_timestamps = sorted(bid_timestamps)
    source_bid = [bid_map[x] for x in source_timestamps]
    source_ask = [ask_map[x] for x in source_timestamps]
    source_bar_count = len(source_bid)
    bid, ask, crossed_bid_ask_exclusions = exclude_crossed_bid_ask_bars(source_bid, source_ask)
    validate_bid_ask_alignment(bid, ask)
    timestamps = [bar.timestamp for bar in bid]
    requested_start = int(datetime(2022, 1, 1, tzinfo=timezone.utc).timestamp() * 1000)
    requested_end = int(datetime(
        end_date.year, end_date.month, end_date.day, tzinfo=timezone.utc
    ).timestamp() * 1000)
    if timestamps[0] < requested_start or timestamps[-1] >= requested_end:
        raise ValueError("Historical rows fall outside the requested UTC coverage window")
    if timestamps[0] > requested_start + 5 * 24 * 60 * 60 * 1000:
        raise ValueError("Historical feed starts too late; the requested 2022 coverage is incomplete")
    if timestamps[-1] < requested_end - 10 * 24 * 60 * 60 * 1000:
        raise ValueError(
            f"Historical feed ends too early; the requested coverage through {end_date_text} is incomplete"
        )
    if len(bid) < 10_000:
        raise ValueError(f"Insufficient historical M5 coverage after quote audit: {len(bid)} bars")
    # Only explicit scheduled daily/weekend closures remain in one sequence.
    # Every unknown gap starts a fresh segment; no pivot or next-bar confirmation
    # can use bars from both sides of an unexplained hole.
    gaps, segment_break_before_indices = audit_data_gaps(bid)
    setups = generate_setups(
        bid, args.tick_size,
        segment_break_before_indices=segment_break_before_indices
    )
    trades = backtest(
        bid, ask, setups,
        segment_break_before_indices=segment_break_before_indices
    )
    spreads = [a.close - b.close for b, a in zip(bid, ask)]

    report = {
        "dataset": {
            "instrument": "XAUUSD",
            "provider": "Dukascopy historical feed via dukascopy-node@1.52.0",
            "price_sides": ["bid", "ask"],
            "timeframe": "M5",
            "requested_coverage_utc": {"start_inclusive": "2022-01-01", "end_exclusive": end_date_text},
            "timezone": "UTC",
            "first_bar_utc": datetime.fromtimestamp(timestamps[0]/1000, tz=timezone.utc).isoformat(),
            "last_bar_utc": datetime.fromtimestamp(timestamps[-1]/1000, tz=timezone.utc).isoformat(),
            "signal_price_side": "bid",
            "bar_count_bid": len(bid),
            "bar_count_ask": len(ask),
            "source_bar_count_before_crossed_quote_exclusion": source_bar_count,
            "crossed_bid_ask_bars_excluded": len(crossed_bid_ask_exclusions),
            "scheduled_daily_maintenance_gap_count": sum(
                gap["classification"] == "SCHEDULED_DAILY_MAINTENANCE" for gap in gaps
            ),
            "scheduled_weekend_closure_gap_count": sum(
                gap["classification"] == "SCHEDULED_WEEKEND_CLOSURE" for gap in gaps
            ),
            "unclassified_gap_count": sum(
                gap["classification"] == "UNCLASSIFIED_GAP" for gap in gaps
            ),
            "segment_break_count": len(segment_break_before_indices),
            "bid_sha256": sha256_file(args.bid),
            "ask_sha256": sha256_file(args.ask),
            "tick_size_assumption": args.tick_size,
            "tick_size_warning": "Dukascopy reference specification only; never assume this matches the user's broker.",
            "spread_close_mean": statistics.fmean(spreads),
            "spread_close_median": statistics.median(spreads),
            "spread_close_p95": sorted(spreads)[int((len(spreads)-1)*0.95)],
        },
        "strategy": {
            "name": "Fibonacci XAUUSD M5",
            "maximum_trades_per_utc_day": MAX_TRADES_PER_UTC_DAY,
            "risk_budget_fraction_per_trade": 0.01,
            "position_size_note": "1% cash risk is a policy target; lots are not calculated without the user's broker contract and account-currency specifications.",
            "swing_left_right_bars": LEFT_RIGHT_BARS,
            "retracements": list(DEFAULT_RETRACEMENTS),
            "confirmation": "the immediately following M5 candle must close beyond the touch candle extreme; entry next bar open",
            "ambiguous_multi_level_touch": "discarded when one OHLC candle spans multiple enabled retracement levels because intrabar ordering is unknown",
            "stop": "one reference tick beyond impulse swing",
            "final_target": f"{TARGET_R}R from actual next-bar executable-side open",
            "first_target_milestone_R": 1.0,
            "final_target_R": TARGET_R,
            "partial_exit_note": "TP1 is recorded as a 1R milestone only; no partial fraction was specified in the user's rules, so the simulator does not invent one.",
            "time_exit": "none; positions remain open until SL/TP or right-censored at the end of available data",
            "impulse_quality_filter": "not applied; the qualitative weak/ranging-impulse rule needs an objective validated definition",
            "obstacle_filter": "all confirmed opposing swing pivots, including pre-impulse levels, that remain unbroken at signal time; a later close through a pivot expires it; absence of evidence invalidates setup",
        },
        "all_periods": metrics(trades),
        "periods": {
            "development_2022_2023": run_period(bid, trades, "2022-01-01", "2024-01-01"),
            "validation_2024": run_period(bid, trades, "2024-01-01", "2025-01-01"),
            "untouched_2025_oos": run_period(bid, trades, "2025-01-01", "2026-01-01"),
            "untouched_2026_ytd_oos": run_period(bid, trades, "2026-01-01", end_date_text),
        },
        "data_quality_gaps": gaps[:5000],
        "crossed_bid_ask_exclusions": crossed_bid_ask_exclusions,
        "limitations": [
            "Any timestamp where one or more Ask OHLC values fell below the corresponding Bid value was excluded from both sides and recorded; no prices were repaired or interpolated.",
            "Only regular New York 17:00-18:00 daily maintenance and Friday-to-Sunday weekend closures are classified as scheduled. Other gaps are unclassified and break the strategy sequence.",

            "Dukascopy historical data is not the user's broker feed.",
            "Bid/ask spread is represented by separate executable-side OHLC; no intrabar tick path is available.",
            "Commission, slippage, swap, historical economic-news windows and broker-specific stop rules are not included.",
            "TP1 at 1R is a milestone only; partial-exit fraction and break-even transition are not simulated because no fraction/rule was specified.",
            "No time-based exit is specified; positions still open at the end of the dataset are right-censored and excluded from closed-trade performance metrics.",
            "Prior swing pivots are only a conservative obstacle proxy, not a validated strong support/resistance model.",
            "The user's qualitative instruction to avoid weak/ranging impulses has no numeric acceptance rule yet; no arbitrary threshold was invented, so this filter is not applied.",
            "No statistical power study, independent probability calibration or independent research review is supplied.",
            "Metrics are descriptive research results, not expected future performance or a win probability.",
        ],
        "status": "RESEARCH_ONLY_NOT_APPROVED_FOR_LIVE_SIGNALS",
    }
    (args.output / "research_report.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    with (args.output / "trades.csv").open("w", newline="", encoding="utf-8") as stream:
        fields = list(asdict(trades[0]).keys()) if trades else list(Trade.__dataclass_fields__.keys())
        writer = csv.DictWriter(stream, fieldnames=fields)
        writer.writeheader()
        writer.writerows(asdict(x) for x in trades)
    print(json.dumps({
        "bar_count": len(bid),
        "source_bar_count_before_crossed_quote_exclusion": source_bar_count,
        "crossed_bid_ask_bars_excluded": len(crossed_bid_ask_exclusions),
        "unclassified_gap_count": sum(
            gap["classification"] == "UNCLASSIFIED_GAP" for gap in gaps
        ),
        "setups": len(setups),
        "metrics": report["all_periods"],
        "oos_2025": report["periods"]["untouched_2025_oos"]["metrics"],
        "oos_2026_ytd": report["periods"]["untouched_2026_ytd_oos"]["metrics"],
        "report": str(args.output / "research_report.json"),
    }, indent=2))


if __name__ == "__main__":
    main()
