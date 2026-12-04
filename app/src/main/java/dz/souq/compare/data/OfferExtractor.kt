package dz.souq.compare.data

import dz.souq.compare.util.Prices
import kotlinx.coroutines.CancellationException

/** عرض بعد الاستخراج: السعر بعملته الأصلية (DZD للمصادر المحلية). */
data class RawOffer(
    val title: String,
    val url: String,
    val price: Double?,
    val currency: String?,
    val seller: String?,
    val city: String?,
)

/**
 * يحوّل نتائج البحث إلى عروض: بـ Gemini إن توفّر (أدق)، وإلا بقراءة الأسعار من النص مباشرة.
 * إن انتهت حصة Gemini ننتقل تلقائياً للقراءة المباشرة فلا يتوقف البحث.
 */
object OfferExtractor {

    suspend fun extract(
        query: String,
        hits: List<SearchHit>,
        foreign: Boolean,
        gemini: GeminiClient?,
    ): List<RawOffer> {
        if (hits.isEmpty()) return emptyList()
        if (gemini != null) {
            try {
                val extracted = gemini.extractOffers(query, hits, foreign)
                if (extracted.isNotEmpty()) {
                    return extracted.map { e ->
                        val hit = hits[e.hitIndex]
                        RawOffer(
                            title = e.title,
                            url = hit.url,
                            price = e.price,
                            currency = e.currency ?: if (foreign) null else "DZD",
                            seller = e.seller ?: host(hit.url),
                            city = e.city,
                        )
                    }.distinctBy { it.url }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                // حصة منتهية أو خطأ مؤقت: نكمل بالقراءة المباشرة.
            }
        }
        return hits.map { hit -> plain(hit, foreign) }
    }

    private fun plain(hit: SearchHit, foreign: Boolean): RawOffer {
        val text = hit.title + " " + hit.snippet
        if (foreign) {
            var price: Double? = null
            var currency: String? = null
            val prefix = PREFIX_PRICE.find(text)
            val suffix = SUFFIX_PRICE.find(text)
            if (prefix != null) {
                price = prefix.groupValues[2].replace(',', '.').toDoubleOrNull()
                currency = currencyOf(prefix.groupValues[1])
            } else if (suffix != null) {
                price = suffix.groupValues[1].replace(',', '.').toDoubleOrNull()
                currency = currencyOf(suffix.groupValues[2])
            }
            return RawOffer(hit.title, hit.url, price, currency, host(hit.url), null)
        }
        val priceText = LOCAL_PRICE.find(text)?.value
        return RawOffer(hit.title, hit.url, Prices.parseDzd(priceText)?.toDouble(), "DZD", host(hit.url), null)
    }

    private fun currencyOf(symbol: String): String = when (symbol.uppercase().trim()) {
        "€", "EUR" -> "EUR"
        "£", "GBP" -> "GBP"
        "¥", "CNY", "RMB" -> "CNY"
        else -> "USD"
    }

    private fun host(url: String): String? =
        runCatching { java.net.URI(url).host?.removePrefix("www.") }.getOrNull()

    private val LOCAL_PRICE =
        Regex("""(?i)\d[\d\s., ]*\s*(DA|DZD|دج|millions?|مليون|milliards?|مليار)""")
    private val PREFIX_PRICE =
        Regex("""(?i)(US\s?\$|\$|€|£|¥)\s?(\d{1,6}(?:[.,]\d{1,2})?)""")
    private val SUFFIX_PRICE =
        Regex("""(?i)(\d{1,6}(?:[.,]\d{1,2})?)\s?(USD|EUR|€)""")
}
