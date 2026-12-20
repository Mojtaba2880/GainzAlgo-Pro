package com.moji.xauusd.image

/**
 * Infers the conventional green=bullish / red=bearish palette from detected candle pixels.
 *
 * This deliberately supports only clearly separable green/red themes. Blue/white,
 * monochrome, hollow-candle, and ambiguous palettes are rejected instead of guessed.
 * JPEG color variation is handled by classifying each component's dominant RGB into
 * a color family, not by requiring one exact sampled RGB value.
 */
object CandlePixelColorProfileInference {
    private const val MIN_CHANNEL_SPREAD = 48
    private const val MIN_MAX_CHANNEL = 88
    private const val GREEN_HUE_MIN_DEGREES = 90.0
    private const val GREEN_HUE_MAX_DEGREES = 165.0
    private const val RED_HUE_MAX_DEGREES = 12.0
    private const val RED_HUE_MIN_DEGREES = 348.0

    fun infer(candidates: List<CandlePixelCandidate>): Result<CandlePixelColorProfile> =
        runCatching {
            require(candidates.isNotEmpty()) { "No candle candidates are available for color inference." }

            val directions = candidates.associate { candidate ->
                val rgb = candidate.dominantRgb
                require(rgb in 0x000000..0xFFFFFF) { "A candle contains an invalid RGB value." }
                val red = (rgb ushr 16) and 0xff
                val green = (rgb ushr 8) and 0xff
                val blue = rgb and 0xff
                val maximum = maxOf(red, green, blue)
                val minimum = minOf(red, green, blue)
                val channelSpread = maximum - minimum
                require(maximum >= MIN_MAX_CHANNEL && channelSpread >= MIN_CHANNEL_SPREAD) {
                    "Candle color has insufficient contrast for safe direction inference."
                }

                val hueDegrees = when (maximum) {
                    red -> 60.0 * (((green - blue).toDouble() / channelSpread) % 6.0)
                    green -> 60.0 * ((blue - red).toDouble() / channelSpread + 2.0)
                    else -> 60.0 * ((red - green).toDouble() / channelSpread + 4.0)
                }.let { hue -> if (hue < 0.0) hue + 360.0 else hue }

                // Restrict automatic inference to narrow conventional red and green
                // hue families. Yellow/orange, cyan/blue, purple, pink and ambiguous
                // hues are not treated as bearish/bullish candles.
                val direction = when {
                    hueDegrees in GREEN_HUE_MIN_DEGREES..GREEN_HUE_MAX_DEGREES ->
                        CandlePixelDirection.BULLISH
                    hueDegrees <= RED_HUE_MAX_DEGREES || hueDegrees >= RED_HUE_MIN_DEGREES ->
                        CandlePixelDirection.BEARISH
                    else -> error(
                        "Candle color is outside the supported conventional green/red hue families."
                    )
                }
                rgb to direction
            }

            require(directions.values.contains(CandlePixelDirection.BULLISH) &&
                directions.values.contains(CandlePixelDirection.BEARISH)) {
                "Both clearly green and red candle bodies must be visible to infer chart color semantics."
            }

            CandlePixelColorProfile(directions).also { profile ->
                require(profile.directionByRgb.values.all { it == CandlePixelDirection.BULLISH ||
                    it == CandlePixelDirection.BEARISH })
            }
        }
}
