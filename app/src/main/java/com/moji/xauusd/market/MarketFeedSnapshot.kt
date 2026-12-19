package com.moji.xauusd.market

data class MarketQuote(
    val symbol: String,
    val bid: Double,
    val ask: Double,
    val mid: Double,
    val spread: Double,
    val timestampMillis: Long,
    val source: String,
    val marketState: String,
    val stale: Boolean,
    val quoteAgeSeconds: Long
)

data class MarketFeedSnapshot(
    val quote: MarketQuote?,
    val candlesByTimeframe: Map<String, List<Candle>>,
    val fetchedAtMillis: Long,
    val verified: Boolean,
    val errors: List<String>,
    val newsFilter: NewsFilterResult? = null
)
