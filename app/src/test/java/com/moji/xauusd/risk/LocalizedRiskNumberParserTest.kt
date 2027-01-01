package com.moji.xauusd.risk

import org.junit.Assert.*
import org.junit.Test

class LocalizedRiskNumberParserTest {
    @Test fun parsesEnglishAndPersianDigits() {
        assertEquals(2400.5, LocalizedRiskNumberParser.parse("2400.50")!!, 1e-12)
        assertEquals(2400.5, LocalizedRiskNumberParser.parse("۲۴۰۰٫۵۰")!!, 1e-12)
        assertEquals(2400.5, LocalizedRiskNumberParser.parse("٢٤٠٠.٥٠")!!, 1e-12)
    }

    @Test fun distinguishesDecimalCommaFromThousandsSeparators() {
        assertEquals(0.25, LocalizedRiskNumberParser.parse("0,25")!!, 1e-12)
        assertEquals(1000.0, LocalizedRiskNumberParser.parse("1,000")!!, 1e-12)
        assertEquals(10_000.0, LocalizedRiskNumberParser.parse("10,000")!!, 1e-12)
        assertEquals(1234.5, LocalizedRiskNumberParser.parse("1,234.50")!!, 1e-12)
        assertEquals(1234.5, LocalizedRiskNumberParser.parse("1.234,50")!!, 1e-12)
    }

    @Test fun supportsPersianThousandsSeparatorAndWhitespace() {
        assertEquals(12_345.67, LocalizedRiskNumberParser.parse("۱۲٬۳۴۵٫۶۷")!!, 1e-12)
        assertEquals(1234.5, LocalizedRiskNumberParser.parse(" 1 234,50 ")!!, 1e-12)
    }

    @Test fun rejectsMalformedOrNonFiniteValues() {
        assertNull(LocalizedRiskNumberParser.parse(""))
        assertNull(LocalizedRiskNumberParser.parse("1,23,4"))
        assertNull(LocalizedRiskNumberParser.parse("1.2.3"))
        assertNull(LocalizedRiskNumberParser.parse("NaN"))
        assertNull(LocalizedRiskNumberParser.parse("Infinity"))
    }
}
