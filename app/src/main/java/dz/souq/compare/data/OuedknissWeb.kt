package dz.souq.compare.data

import dz.souq.compare.model.Product
import dz.souq.compare.model.Source
import dz.souq.compare.util.Prices
import java.net.URLEncoder

/**
 * يفتح صفحة بحث واد كنيس في المتصفح المخفي ويقرأ الإعلانات المعروضة،
 * تماماً كما يراها المستخدم. لا يعتمد على أسماء عناصر الصفحة، بل على روابط الإعلانات.
 */
class OuedknissWeb(private val browser: HiddenBrowser) {

    suspend fun search(query: String): List<Product> {
        val url = "https://www.ouedkniss.com/s/1?keywords=" + URLEncoder.encode(query, "UTF-8")
        val array = browser.extract(url, SCRIPT, timeoutMs = 20_000)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val link = o.str("url") ?: return@mapNotNull null
            val lines = o.str("text").orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
            val priceLine = lines.firstOrNull { PRICE_HINT.containsMatchIn(it) }
            val title = o.str("title")?.takeIf { it.length > 2 && !PRICE_HINT.containsMatchIn(it) }
                ?: lines.firstOrNull { it.length > 3 && !PRICE_HINT.containsMatchIn(it) }
                ?: return@mapNotNull null
            Product(
                title = title,
                price = Prices.parseDzd(priceLine),
                url = link,
                source = Source.OUEDKNISS,
                imageUrl = o.str("img")?.takeIf { it.startsWith("http") },
                seller = "Ouedkniss",
            )
        }
    }

    private companion object {
        val PRICE_HINT = Regex("""(?i)\d.*(\bDA\b|DZD|دج|million|مليون|milliard|مليار)""")

        val SCRIPT = """
            (function () {
              var seen = {}, out = [];
              document.querySelectorAll('a[href]').forEach(function (a) {
                var h = a.href;
                if (!/ouedkniss\.com\/.+-d\d+/.test(h) && !/\/annonce\/\d+/.test(h)) return;
                if (seen[h]) return;
                var card = a;
                for (var i = 0; i < 6 && card.parentElement; i++) {
                  if (card.querySelector('img') && (card.innerText || '').length > 15) break;
                  card = card.parentElement;
                }
                var text = (card.innerText || '').trim();
                if (text.length < 3) return;
                seen[h] = 1;
                var img = card.querySelector('img');
                out.push({
                  url: h,
                  text: text.slice(0, 500),
                  title: ((a.innerText || '').trim().split('\n')[0] || ''),
                  img: img ? (img.currentSrc || img.src || img.getAttribute('data-src')) : null
                });
              });
              return out;
            })()
        """.trimIndent()
    }
}
