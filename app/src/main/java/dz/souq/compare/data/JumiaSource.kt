package dz.souq.compare.data

import dz.souq.compare.model.Product
import dz.souq.compare.model.Source
import dz.souq.compare.util.Prices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URLEncoder

/** يبحث في jumia.com.dz عبر قراءة صفحة نتائج البحث. */
class JumiaSource(private val http: OkHttpClient) {

    suspend fun search(query: String): List<Product> = withContext(Dispatchers.IO) {
        val url = "https://www.jumia.com.dz/catalog/?q=" + URLEncoder.encode(query, "UTF-8")
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "fr-DZ,fr;q=0.9,ar;q=0.8")
            .build()

        val html = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Jumia HTTP ${response.code}")
            response.body?.string().orEmpty()
        }

        val doc = Jsoup.parse(html, "https://www.jumia.com.dz/")
        doc.select("article.prd").mapNotNull { card ->
            val link = card.selectFirst("a.core") ?: card.selectFirst("a[href]") ?: return@mapNotNull null
            val title = card.selectFirst(".name")?.text()?.trim().orEmpty()
            val href = link.absUrl("href")
            if (title.isEmpty() || href.isEmpty()) return@mapNotNull null

            val image = card.selectFirst("img")?.let { img ->
                img.absUrl("data-src").ifEmpty { img.absUrl("src") }
            }?.takeIf { it.startsWith("http") }

            Product(
                title = title,
                price = Prices.parseDzd(card.selectFirst(".prc")?.text()),
                url = href,
                source = Source.JUMIA,
                imageUrl = image,
                seller = "Jumia",
            )
        }
    }
}
