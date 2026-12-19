package com.moji.xauusd.domain

enum class Timeframe(val label: String, val order: Int, val required: Boolean) {
    D1("D1 · روزانه · نادیده گرفته می‌شود", 0, false),
    H4("H4 · چهار ساعته", 1, true),
    H1("H1 · یک ساعته", 2, true),
    M15("M15 · پانزده دقیقه", 3, true),
    M5("M5 · پنج دقیقه · ورود", 4, true)
}
