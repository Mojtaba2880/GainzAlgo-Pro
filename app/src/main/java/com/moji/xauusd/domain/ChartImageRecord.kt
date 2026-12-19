package com.moji.xauusd.domain

data class ChartImageRecord(
    val timeframe: Timeframe,
    val relativePath: String,
    val sha256: String,
    val widthPx: Int,
    val heightPx: Int,
    val savedAtEpochMs: Long,
    val horizontalLayout: Boolean,
    val resolutionAdequate: Boolean,
    val declaredSymbol: String = "UNVERIFIED"
)
