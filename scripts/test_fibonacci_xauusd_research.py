import math
import unittest
from datetime import datetime, timezone
from zoneinfo import ZoneInfo

from fibonacci_xauusd_research import (
    Bar, Setup, Trade, audit_data_gaps, backtest, classify_market_gap,
    exclude_crossed_bid_ask_bars, generate_setups, run_period, validate_bid_ask_alignment
)


class FibonacciResearchTests(unittest.TestCase):
    def setUp(self):
        rows = [
            (105,106,104,105),(103,104,102,103),(101,102,100,101),
            (99,100,98,99),(97,98,96,97),(95,96,94,95),
            (97,98,96,97),(99,100,98,99),(101,102,100,101),
            (103,104,102,103),(105,106,104,105),(108,109,107,108),
            (111,112,110,111),(114,115,113,114),(117,118,116,117),
            (120,121,119,120),(118,119,117,118),(116,117,115,116),
            (114,115,113,114),(112,113,111,112),(110,110.5,109,110),
            (108,109,106.5,107.5),(109.5,112,109,111),(111,113,110,112),
        ]
        self.bull = [
            Bar(1_800_000_000_000 + i * 300_000, *row)
            for i, row in enumerate(rows)
        ]

    def test_bullish_setup_waits_for_confirmed_pivot_and_later_touch_break(self):
        setups = generate_setups(self.bull, 0.001)
        self.assertEqual(1, len(setups))
        setup = setups[0]
        self.assertEqual("BULLISH", setup.direction)
        self.assertEqual(21, setup.touch_index)
        self.assertEqual(22, setup.signal_index)
        self.assertAlmostEqual(0.50, setup.retracement)
        self.assertAlmostEqual(93.999, setup.stop_price)
        self.assertIn(121.0, setup.obstacle_levels)
        self.assertEqual(2.0, setup.target_r)

    def test_bearish_setup_is_mirrored(self):
        mirrored = [
            Bar(
                x.timestamp,
                300-x.open,
                300-x.low,
                300-x.high,
                300-x.close,
            ) for x in self.bull
        ]
        setup = generate_setups(mirrored, 0.001)[0]
        self.assertEqual("BEARISH", setup.direction)
        self.assertEqual(22, setup.signal_index)
        self.assertAlmostEqual(206.001, setup.stop_price)
        self.assertIn(179.0, setup.obstacle_levels)

    def test_same_candle_touch_of_multiple_fib_levels_is_rejected_as_ambiguous(self):
        bars = self.bull[:21] + [
            Bar(self.bull[21].timestamp, 108, 112, 106.5, 107.5),
            Bar(self.bull[22].timestamp, 112, 114, 111, 113),
            Bar(self.bull[23].timestamp, 113, 114, 112, 113),
        ]
        self.assertEqual([], generate_setups(bars, 0.001))

    def test_confirmation_must_be_the_immediately_following_candle(self):
        bars = self.bull[:21] + [
            Bar(self.bull[21].timestamp, 108, 109, 106.5, 107.5),
            Bar(self.bull[22].timestamp, 100, 102, 99, 100),
            Bar(self.bull[23].timestamp, 108, 111, 107, 110),
        ]
        self.assertEqual([], generate_setups(bars, 0.001))

    def test_touch_without_later_close_beyond_extreme_is_not_a_setup(self):
        bars = self.bull[:21] + [
            Bar(self.bull[21].timestamp, 108, 109, 106.5, 107.5),
            Bar(self.bull[22].timestamp, 108, 108.5, 106, 107),
            Bar(self.bull[23].timestamp, 107, 108, 106, 107),
        ]
        self.assertEqual([], generate_setups(bars, 0.001))

    def test_obstacle_filter_keeps_older_unbroken_and_ignores_broken_pivots(self):
        from fibonacci_xauusd_research import Pivot, _active_obstacle_levels

        bars = [
            Bar(1_800_000_000_000 + i * 300_000, 100, 110, 95, close)
            for i, close in enumerate([100, 100, 100, 100, 106, 100, 94, 100])
        ]
        pivots = [
            Pivot(0, 1, 108.0),  # predates the impulse end and remains active
            Pivot(0, 1, 104.0),  # predates the impulse end but is later broken
            Pivot(2, 3, 103.0),  # later close at index 4 breaks this high
            Pivot(4, 5, 102.0),  # remains active at signal index 7
        ]
        self.assertEqual(
            (108.0, 102.0),
            _active_obstacle_levels("BULLISH", 7, bars, pivots),
        )

    def test_generator_keeps_pre_impulse_unbroken_resistance(self):
        prelude = [
            (110,111,109,110),(114,115,113,114),(118,119,117,118),
            (122,123,121,122),(126,127,125,126),(129,132,128,130),
            (125,128,123,125),(120,123,118,120),(115,118,113,115),
            (110,113,108,110),(105,108,103,105),(100,103,98,100),
        ]
        rows = prelude + [
            (bar.open, bar.high, bar.low, bar.close) for bar in self.bull
        ]
        bars = [
            Bar(1_800_000_000_000 + i * 300_000, *row)
            for i, row in enumerate(rows)
        ]
        setups = generate_setups(bars, 0.001)
        self.assertTrue(
            any(
                setup.direction == "BULLISH" and 132.0 in setup.obstacle_levels
                for setup in setups
            )
        )

    def test_crossed_bid_ask_bar_is_excluded_from_both_sides_without_repair(self):
        start = 1_800_000_000_000
        bid = [
            Bar(start + i * 300_000, 2000.0, 2002.0, 1998.0, 2000.0)
            for i in range(3)
        ]
        ask = [
            Bar(bar.timestamp, bar.open + 0.2, bar.high + 0.2,
                bar.low + 0.2, bar.close + 0.2)
            for bar in bid
        ]
        ask[1] = ask[1].__class__(
            ask[1].timestamp, ask[1].open, ask[1].high,
            bid[1].low - 0.1, bid[1].close - 0.05
        )

        clean_bid, clean_ask, excluded = exclude_crossed_bid_ask_bars(bid, ask)
        self.assertEqual([start, start + 600_000], [bar.timestamp for bar in clean_bid])
        self.assertEqual([bar.timestamp for bar in clean_bid], [bar.timestamp for bar in clean_ask])
        self.assertEqual(1, len(excluded))
        self.assertEqual(start + 300_000, excluded[0]["timestamp_ms"])
        self.assertIn("low", excluded[0]["inverted_fields"])
        self.assertIn("close", excluded[0]["inverted_fields"])
        validate_bid_ask_alignment(clean_bid, clean_ask)

    def test_gap_audit_classifies_only_regular_daily_and_weekend_closures(self):
        zone = ZoneInfo("America/New_York")
        def to_ms(value):
            return int(value.replace(tzinfo=zone).timestamp() * 1000)

        daily_before = to_ms(datetime(2026, 1, 5, 16, 55))
        daily_after = to_ms(datetime(2026, 1, 5, 18, 0))
        weekend_before = to_ms(datetime(2026, 1, 9, 16, 55))
        weekend_after = to_ms(datetime(2026, 1, 11, 18, 0))
        unknown_before = to_ms(datetime(2026, 1, 6, 11, 55))
        unknown_after = to_ms(datetime(2026, 1, 6, 12, 5))

        self.assertEqual(
            "SCHEDULED_DAILY_MAINTENANCE",
            classify_market_gap(daily_before, daily_after)
        )
        self.assertEqual(
            "SCHEDULED_WEEKEND_CLOSURE",
            classify_market_gap(weekend_before, weekend_after)
        )
        # The local 17:00/18:00 trading schedule must survive the US DST change.
        dst_weekend_before = to_ms(datetime(2026, 3, 6, 16, 55))
        dst_weekend_after = to_ms(datetime(2026, 3, 8, 18, 0))
        self.assertEqual(
            "SCHEDULED_WEEKEND_CLOSURE",
            classify_market_gap(dst_weekend_before, dst_weekend_after)
        )
        self.assertEqual(
            "UNCLASSIFIED_GAP",
            classify_market_gap(unknown_before, unknown_after)
        )

        bars = [
            Bar(unknown_before, 2000.0, 2001.0, 1999.0, 2000.0),
            Bar(unknown_after, 2000.0, 2001.0, 1999.0, 2000.0),
        ]
        gaps, breaks = audit_data_gaps(bars)
        self.assertEqual(1, len(gaps))
        self.assertEqual("UNCLASSIFIED_GAP", gaps[0]["classification"])
        self.assertEqual({1}, breaks)

    def test_fibonacci_pivot_cannot_be_confirmed_across_unclassified_gap(self):
        self.assertEqual(
            [],
            generate_setups(
                self.bull, 0.001,
                segment_break_before_indices={18}
            )
        )

    def test_fibonacci_setup_cannot_use_confirmation_across_unclassified_gap(self):
        self.assertEqual(
            [],
            generate_setups(
                self.bull, 0.001,
                segment_break_before_indices={22}
            )
        )

    def test_mid_price_requires_exactly_aligned_bid_ask(self):
        bid = self.bull[:2]
        ask = [Bar(x.timestamp, x.open+0.02, x.high+0.02, x.low+0.02, x.close+0.02) for x in bid]
        self.assertIsNone(validate_bid_ask_alignment(bid, ask))
        with self.assertRaises(ValueError):
            validate_bid_ask_alignment(bid, ask[::-1])

    def test_invalid_tick_size_is_rejected(self):
        with self.assertRaises(ValueError):
            generate_setups(self.bull, 0.0)

    def test_swing_stop_breach_before_touch_invalidates_impulse(self):
        bars = list(self.bull)
        bars[20] = Bar(bars[20].timestamp, 100, 105, 93.5, 100)
        self.assertEqual([], generate_setups(bars, 0.001))

    def test_swing_stop_breach_inside_pivot_confirmation_window_invalidates_impulse(self):
        bars = list(self.bull)
        bars[18] = Bar(bars[18].timestamp, 114, 115, 93.5, 114)
        self.assertEqual([], generate_setups(bars, 0.001))

    def test_open_position_is_right_censored_instead_of_forced_closed(self):
        from fibonacci_xauusd_research import metrics

        bid = [
            Bar(1_800_000_000_000 + i*300_000, 100, 110, 95, 100)
            for i in range(30)
        ]
        ask = [
            Bar(x.timestamp, x.open+0.02, x.high+0.02, x.low+0.02, x.close+0.02)
            for x in bid
        ]
        setup = Setup(0, "BULLISH", 0, 1, 0, 0.5, 90.0, 2.0, (130.0,))
        trades = backtest(bid, ask, [setup])
        self.assertEqual("OPEN_AT_DATA_END", trades[0].outcome)
        summary = metrics(trades)
        self.assertEqual(0, summary["closed_trades"])
        self.assertEqual(1, summary["open_at_data_end_right_censored"])
        self.assertIsNone(summary["expectancy_gross_R_after_spread"])

    def test_2026_ytd_oos_period_counts_only_closed_trades_and_right_censors_open(self):
        start = int(datetime(2026, 12, 19, 23, 25, tzinfo=timezone.utc).timestamp() * 1000)
        bid = [
            Bar(start + i * 300_000, 2000.0, 2002.0, 1998.0, 2000.0 + i * 0.1)
            for i in range(5)
        ]
        trades = [
            Trade(0, 1, 2, "BULLISH", 2000.0, 1998.0, 2004.0, 2004.0, "WIN", 2.0),
            Trade(2, 3, 4, "BULLISH", 2000.0, 1998.0, 2004.0, 2000.4,
                  "OPEN_AT_DATA_END", float("nan")),
        ]

        period = run_period(bid, trades, "2026-01-01", "2026-12-20")
        self.assertEqual(1, period["metrics"]["closed_trades"])
        self.assertEqual(1, period["open_at_period_end_excluded"])
        self.assertEqual(2.0, period["metrics"]["expectancy_gross_R_after_spread"])

    def test_backtest_right_censors_open_position_at_gap_and_restarts_independent_segment(self):
        bid = [
            Bar(1_800_000_000_000 + i * 300_000, 100, 101, 99, 100)
            for i in range(10)
        ]
        ask = [
            Bar(bar.timestamp, 100.2, 101.2, 99.2, 100.2)
            for bar in bid
        ]
        setups = [
            Setup(0, "BULLISH", 0, 1, 0, 0.5, 90.0, 2.0, (130.0,)),
            Setup(6, "BULLISH", 2, 4, 6, 0.5, 90.0, 2.0, (130.0,)),
        ]

        trades = backtest(bid, ask, setups, segment_break_before_indices={5})
        self.assertEqual(2, len(trades))
        self.assertEqual("OPEN_AT_UNCLASSIFIED_GAP", trades[0].outcome)
        self.assertEqual(4, trades[0].exit_index)
        self.assertTrue(math.isnan(trades[0].exit_price))
        self.assertTrue(math.isnan(trades[0].gross_r_after_spread))
        self.assertEqual("OPEN_AT_DATA_END", trades[1].outcome)
        self.assertEqual(0, trades[0].segment_id)
        self.assertEqual(1, trades[1].segment_id)

        from fibonacci_xauusd_research import metrics
        summary = metrics(trades)
        self.assertEqual(0, summary["closed_trades"])
        self.assertEqual(1, summary["open_at_unclassified_gap_right_censored"])
        self.assertEqual(1, summary["open_at_data_end_right_censored"])
        self.assertEqual(2, summary["right_censored_total"])
        self.assertEqual(0, summary["invalid_or_blocked"])

    def test_drawdown_and_loss_streak_reset_between_independent_segments(self):
        from fibonacci_xauusd_research import metrics
        trades = [
            Trade(0, 1, 1, "BULLISH", 100.0, 99.0, 102.0, 105.0, "WIN", 5.0,
                  segment_id=0),
            Trade(2, 3, 3, "BULLISH", 100.0, 99.0, 102.0, 99.0, "LOSS", -1.0,
                  segment_id=1),
        ]

        summary = metrics(trades)
        self.assertEqual(2, summary["closed_trades"])
        self.assertEqual(2, summary["independent_segments_with_closed_trades"])
        self.assertTrue(summary["drawdown_and_loss_streak_reset_at_unclassified_gaps"])
        self.assertEqual(1.0, summary["max_drawdown_gross_R"])
        self.assertEqual(1, summary["max_consecutive_losses"])

    def test_daily_trade_limit_is_three_per_utc_day(self):
        bid = [
            Bar(1_800_000_000_000 + i*300_000, 100, 103, 99, 102)
            for i in range(25)
        ]
        ask = [
            Bar(x.timestamp, x.open+0.02, x.high+0.02, x.low+0.02, x.close+0.02)
            for x in bid
        ]
        setups = [
            Setup(i, "BULLISH", 0, 1, i, 0.5, 99.0, 2.0, (110.0,))
            for i in (0, 5, 10, 15)
        ]
        trades = backtest(bid, ask, setups)
        self.assertEqual(4, len(trades))
        self.assertEqual("INVALID_DAILY_LIMIT", trades[-1].outcome)


if __name__ == "__main__":
    unittest.main()
