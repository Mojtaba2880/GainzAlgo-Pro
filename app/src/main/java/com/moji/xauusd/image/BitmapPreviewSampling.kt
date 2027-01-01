package com.moji.xauusd.image

/**
 * Chooses a power-of-two decode sample that keeps both preview dimensions within
 * the requested bounds. Checking both dimensions independently avoids decoding
 * an unnecessarily large panorama or portrait when only one axis exceeds its limit.
 */
object BitmapPreviewSampling {
    fun calculate(width: Int, height: Int, requestedWidth: Int, requestedHeight: Int): Int {
        require(width > 0 && height > 0) { "Source dimensions must be positive." }
        require(requestedWidth > 0 && requestedHeight > 0) { "Preview bounds must be positive." }

        var sample = 1
        while (width.toLong() / sample > requestedWidth.toLong() ||
            height.toLong() / sample > requestedHeight.toLong()
        ) {
            if (sample > Int.MAX_VALUE / 2) return sample
            sample *= 2
        }
        return sample
    }
}
