package com.moji.xauusd.market

import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

enum class SessionWindow { ASIA, LONDON_OPEN, NEW_YORK_OPEN, OVERLAP, OTHER }
enum class PriceActionPattern { BULLISH_ENGULFING, BEARISH_ENGULFING, BULLISH_PIN_BAR, BEARISH_PIN_BAR, INSIDE_BAR, OUTSIDE_BAR }
enum class WyckoffCandidate { SPRING, UPTHRUST, SOS_CANDIDATE, SOW_CANDIDATE }

data class PriceZone(
    val lower: Double,
    val upper: Double,
    val midpoint: Double,
    val touches: Int,
    val kind: String
)

data class VolumeContext(
    val available: Boolean,
    val sourceDescription: String?,
    val latestRelativeVolume: Double?,
    val note: String
)

data class MarketContext(
    val structure: StructureSnapshot,
    val atr: Double?,
    val volatilityRatio: Double?,
    val momentumReturn: Double?,
    val efficiencyRatio: Double?,
    val session: SessionWindow,
    val priceAction: List<PriceActionPattern>,
    val wyckoffCandidates: List<WyckoffCandidate>,
    val supportResistance: List<PriceZone>,
    val supplyDemandZones: List<PriceZone>,
    val volume: VolumeContext,
    val auctionMarketTheoryAvailable: Boolean,
    val notes: List<String>
)

/**
 * OHLC-derived context features. Every pattern is a candidate, not an independent vote
 * or a trade probability. Missing volume-at-price remains explicitly unavailable.
 */
object TechnicalFeatureEngine {
    fun analyze(candles: List<Candle>, tickVolumeSource: String? = null, volumeSourceVerified: Boolean = false): MarketContext {
        val structure = MarketStructureEngine.analyze(candles)
        require(structure.dataValid) { structure.validationErrors.joinToString("; ") }
        val atr = atr(candles, 14)
        val volatility = volatilityRatio(candles, 20)
        val momentum = momentum(candles, 10)
        val efficiency = efficiencyRatio(candles, 10)
        val session = sessionWindow(candles.last().epochMillis)
        val patterns = priceAction(candles)
        val hasVolume = volumeSourceVerified && !tickVolumeSource.isNullOrBlank() && candles.all { it.tickVolume != null }
        val wyckoff = wyckoffCandidates(candles, hasVolume)
        val sr = supportResistance(structure.events, atr ?: 0.0)
        val zones = structure.events.filter { it.type == EventType.ORDER_BLOCK_CANDIDATE }
            .map { PriceZone(it.lowerBound, it.upperBound, it.price, 1, "order-block-candidate") }
        val relativeVolume = if (hasVolume) {
            val values = candles.takeLast(21).mapNotNull { it.tickVolume }
            if (values.size >= 11) {
                val baseline = values.dropLast(1).sorted()[values.dropLast(1).size / 2]
                if (baseline > 0.0) values.last() / baseline else null
            } else null
        } else null
        val notes = buildList {
            if (!hasVolume) add("حجم معتبر در تمام کندل‌ها موجود نیست؛ تحلیل حجم غیرفعال است.")
            add("Auction Market Theory بدون دادهٔ توزیع حجم در قیمت یا TPO واقعی قابل محاسبه نیست.")
            add("Wyckoff و Price Action فقط candidate هستند و به‌تنهایی سیگنال محسوب نمی‌شوند.")
        }
        return MarketContext(
            structure, atr, volatility, momentum, efficiency, session, patterns, wyckoff,
            sr, zones, VolumeContext(hasVolume, tickVolumeSource.takeIf { hasVolume }, relativeVolume,
                if (hasVolume && !tickVolumeSource.isNullOrBlank()) "Tick volume موجود است؛ حجم جهانی بازار طلا نیست."
                else "حجم تأییدشده برای نتیجه‌گیری موجود نیست."),
            auctionMarketTheoryAvailable = false,
            notes = notes
        )
    }

    /** Wilder-smoothed Average True Range, using only completed bars. */
    fun atr(candles: List<Candle>, period: Int): Double? {
        if (period < 1 || candles.size <= period) return null
        val trueRanges = (1 until candles.size).map { i ->
            val current = candles[i]
            val previousClose = candles[i - 1].close
            maxOf(current.high - current.low, abs(current.high - previousClose), abs(current.low - previousClose))
        }
        if (trueRanges.size < period) return null
        var value = trueRanges.take(period).average()
        trueRanges.drop(period).forEach { range ->
            value = (value * (period - 1) + range) / period
        }
        return value
    }

    fun volatilityRatio(candles: List<Candle>, lookback: Int): Double? {
        if (lookback < 5 || candles.size < lookback * 2 + 1) return null
        val ranges = candles.map { it.high - it.low }
        val baseline = ranges.dropLast(1).takeLast(lookback).sorted()
        val median = baseline[baseline.size / 2]
        return if (median > 0.0) ranges.last() / median else null
    }

    fun momentum(candles: List<Candle>, period: Int): Double? {
        if (period < 1 || candles.size <= period) return null
        val start = candles[candles.size - period - 1].close
        return if (start > 0.0) candles.last().close / start - 1.0 else null
    }

    fun efficiencyRatio(candles: List<Candle>, period: Int): Double? {
        if (period < 1 || candles.size <= period) return null
        val window = candles.takeLast(period + 1)
        val net = abs(window.last().close - window.first().close)
        val path = window.zipWithNext().sumOf { (a, b) -> abs(b.close - a.close) }
        return if (path > 0.0) net / path else 0.0
    }

    fun sessionWindow(epochMillis: Long): SessionWindow {
        val instant = Instant.ofEpochMilli(epochMillis)
        val london = instant.atZone(ZoneId.of("Europe/London"))
        val newYork = instant.atZone(ZoneId.of("America/New_York"))
        val londonOpen = london.hour in 8..10
        val newYorkOpen = newYork.hour in 8..10
        return when {
            londonOpen && newYorkOpen -> SessionWindow.OVERLAP
            londonOpen -> SessionWindow.LONDON_OPEN
            newYorkOpen -> SessionWindow.NEW_YORK_OPEN
            instant.atZone(ZoneId.of("UTC")).hour in 0..5 -> SessionWindow.ASIA
            else -> SessionWindow.OTHER
        }
    }

    private fun priceAction(candles: List<Candle>): List<PriceActionPattern> {
        if (candles.size < 2) return emptyList()
        val p = candles[candles.lastIndex - 1]
        val c = candles.last()
        val priorBody = abs(p.close - p.open)
        val body = abs(c.close - c.open)
        val upperWick = c.high - maxOf(c.open, c.close)
        val lowerWick = minOf(c.open, c.close) - c.low
        val range = c.high - c.low
        return buildList {
            if (c.close > c.open && p.close < p.open && c.open <= p.close && c.close >= p.open && body >= priorBody) add(PriceActionPattern.BULLISH_ENGULFING)
            if (c.close < c.open && p.close > p.open && c.open >= p.close && c.close <= p.open && body >= priorBody) add(PriceActionPattern.BEARISH_ENGULFING)
            if (range > 0.0 && lowerWick >= body * 2.0 && upperWick <= body && c.close >= c.low + range * 0.65) add(PriceActionPattern.BULLISH_PIN_BAR)
            if (range > 0.0 && upperWick >= body * 2.0 && lowerWick <= body && c.close <= c.low + range * 0.35) add(PriceActionPattern.BEARISH_PIN_BAR)
            if (c.high < p.high && c.low > p.low) add(PriceActionPattern.INSIDE_BAR)
            if (c.high > p.high && c.low < p.low) add(PriceActionPattern.OUTSIDE_BAR)
        }
    }

    private fun wyckoffCandidates(candles: List<Candle>, volumeVerified: Boolean): List<WyckoffCandidate> {
        if (candles.size < 22) return emptyList()
        val current = candles.last()
        val range = candles.subList(candles.size - 21, candles.lastIndex)
        val priorHigh = range.maxOf { it.high }
        val priorLow = range.minOf { it.low }
        return buildList {
            if (current.low < priorLow && current.close > priorLow) add(WyckoffCandidate.SPRING)
            if (current.high > priorHigh && current.close < priorHigh) add(WyckoffCandidate.UPTHRUST)
            val volumes = if (volumeVerified) candles.takeLast(21).mapNotNull { it.tickVolume } else emptyList()
            if (volumes.size == 21) {
                val baseline = volumes.dropLast(1).sorted()[10]
                if (baseline > 0.0 && current.close > priorHigh && current.tickVolume!! > baseline * 1.5) add(WyckoffCandidate.SOS_CANDIDATE)
                if (baseline > 0.0 && current.close < priorLow && current.tickVolume!! > baseline * 1.5) add(WyckoffCandidate.SOW_CANDIDATE)
            }
        }
    }

    private fun supportResistance(events: List<MarketEvent>, atr: Double): List<PriceZone> {
        val pivots = events.filter { it.type == EventType.SWING_HIGH || it.type == EventType.SWING_LOW }
        if (pivots.isEmpty()) return emptyList()
        val tolerance = if (atr > 0.0) atr * 0.25 else 0.0
        val clusters = mutableListOf<MutableList<MarketEvent>>()
        pivots.sortedBy { it.price }.forEach { event ->
            val cluster = clusters.firstOrNull { group ->
                abs(group.map { it.price }.average() - event.price) <= tolerance
            }
            if (cluster == null) clusters += mutableListOf(event) else cluster += event
        }
        return clusters.map { group ->
            val price = group.map { it.price }.average()
            PriceZone(price - tolerance, price + tolerance, price, group.size,
                if (group.any { it.type == EventType.SWING_HIGH }) "resistance" else "support")
        }.sortedByDescending { it.touches }
    }
}
