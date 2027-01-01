package com.moji.xauusd.risk

/**
 * Parses digits and decimal/grouping separators commonly used by Persian, German and
 * English keyboards. Ambiguous values are interpreted conservatively and invalid groupings
 * are rejected instead of silently changing the requested risk amount.
 */
object LocalizedRiskNumberParser {
    fun parse(raw: String): Double? {
        val normalized = raw.trim()
            .replace('۰', '0').replace('۱', '1').replace('۲', '2').replace('۳', '3')
            .replace('۴', '4').replace('۵', '5').replace('۶', '6').replace('۷', '7')
            .replace('۸', '8').replace('۹', '9')
            .replace('٠', '0').replace('١', '1').replace('٢', '2').replace('٣', '3')
            .replace('٤', '4').replace('٥', '5').replace('٦', '6').replace('٧', '7')
            .replace('٨', '8').replace('٩', '9')
            .replace('−', '-')
            .replace('\u066c', ' ')
            .replace('\u066b', '.')
            .replace('\u00a0', ' ')
            .replace('\u202f', ' ')
            .replace(" ", "")

        if (normalized.isEmpty()) return null
        val canonical = canonicalizeSeparators(normalized) ?: return null
        if (!canonical.matches(Regex("[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)"))) return null
        return canonical.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun canonicalizeSeparators(value: String): String? {
        val commaCount = value.count { it == ',' }
        val dotCount = value.count { it == '.' }
        return when {
            commaCount > 0 && dotCount > 0 -> {
                if (value.lastIndexOf(',') > value.lastIndexOf('.')) {
                    // German-style: 1.234,56
                    if (commaCount != 1) return null
                    val parts = value.split(',')
                    if (parts.size != 2 || parts[1].isEmpty() || !parts[1].all(Char::isDigit)) return null
                    val integer = parts[0]
                    if (integer.contains('.') && !isGroupedInteger(integer, '.')) return null
                    integer.replace(".", "") + "." + parts[1]
                } else {
                    // English-style: 1,234.56
                    if (dotCount != 1) return null
                    val parts = value.split('.')
                    if (parts.size != 2 || parts[1].isEmpty() && parts[0].isEmpty()) return null
                    val integer = parts[0]
                    if (integer.contains(',') && !isGroupedInteger(integer, ',')) return null
                    integer.replace(",", "") + "." + parts[1]
                }
            }
            commaCount > 1 -> {
                if (!isGroupedInteger(value, ',')) return null
                value.replace(",", "")
            }
            commaCount == 1 -> {
                val parts = value.split(',')
                if (parts.size != 2) return null
                val whole = parts[0]
                val fraction = parts[1]
                if (fraction.isEmpty()) return null
                if (whole.isNotEmpty() && whole != "0" &&
                    whole.removePrefix("+").removePrefix("-").length in 1..3 &&
                    fraction.length == 3 && whole.removePrefix("+").removePrefix("-").all(Char::isDigit) &&
                    !whole.startsWith("-") && !whole.startsWith("+")
                ) {
                    whole + fraction
                } else {
                    whole + "." + fraction
                }
            }
            dotCount > 1 -> {
                if (!isGroupedInteger(value, '.')) return null
                value.replace(".", "")
            }
            else -> value
        }
    }

    private fun isGroupedInteger(value: String, separator: Char): Boolean {
        val escaped = Regex.escape(separator.toString())
        return Regex("^[1-9]\\d{0,2}(?:$escaped\\d{3})+$").matches(value)
    }
}
