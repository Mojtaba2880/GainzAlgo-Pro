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
    fun infer(candidates: List<CandlePixelCandidate>): Result<CandlePixelColorProfile> =
        runCatching {
            require(candidates.isNotEmpty()) { "No candle candidates are available for color inference." }

            val directions = candidates.associate { candidate ->
                val rgb = candidate.dominantRgb
                require(rgb in 0x000000..0xFFFFFF) { "A candle contains an invalid RGB value." }
                val red = (rgb ushr 16) and 0xff
                val green = (rgb ushr 8) and 0xff
                val blue = rgb and 0xff

                val direction = when {
                    green >= red + 32 && green >= blue + 16 ->
                        CandlePixelDirection.BULLISH
                    red >= green + 32 && red >= blue + 16 ->
                        CandlePixelDirection.BEARISH
                    else -> error(
                        "Candle color is not clearly green or red; direction cannot be inferred safely."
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
