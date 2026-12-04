package dz.souq.compare.util

import java.text.NumberFormat
import java.util.Locale

object Prices {
    private val NUMBER = Regex("""\d[\d\s  .,]*""")
    private val SPACES = Regex("""[\s  ]""")
    private val TRAILING_DECIMALS = Regex("""[.,]\d{1,2}$""")

    /**
     * يحوّل نصاً مثل "12,500 DA" أو "45 000 دج" أو "120 millions" إلى دينار.
     * ملاحظة: في الجزائر "مليون" تعني مليون سنتيم = 10,000 دج.
     */
    fun parseDzd(text: String?): Long? {
        if (text.isNullOrBlank()) return null
        val match = NUMBER.find(text) ?: return null
        val raw = match.value.replace(SPACES, "").trimEnd('.', ',')
        if (raw.isEmpty()) return null

        val lower = text.lowercase()
        if ("milliard" in lower || "مليار" in lower) {
            val v = raw.replace(',', '.').toDoubleOrNull() ?: return null
            return (v * 10_000_000).toLong().takeIf { it > 0 }
        }
        if ("million" in lower || "مليون" in lower) {
            val v = raw.replace(',', '.').toDoubleOrNull() ?: return null
            return (v * 10_000).toLong().takeIf { it > 0 }
        }
        val noDecimals = raw.replace(TRAILING_DECIMALS, "")
        return noDecimals.filter { it.isDigit() }.toLongOrNull()?.takeIf { it > 0 }
    }

    fun format(price: Long?): String =
        if (price == null) "السعر غير مذكور"
        else NumberFormat.getIntegerInstance(Locale.FRANCE).format(price) + " دج"
}
