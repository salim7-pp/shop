package dz.souq.compare.data

import android.net.Uri
import android.util.Base64
import java.net.URLEncoder

/** نتيجة بحث واحدة كما تظهر في محرك البحث. */
data class SearchHit(val title: String, val url: String, val snippet: String)

/** بحث ويب مجاني عبر Bing داخل المتصفح المخفي (بدون أي مفتاح). */
class WebSearch(private val browser: HiddenBrowser) {

    suspend fun search(query: String): List<SearchHit> {
        val url = "https://www.bing.com/search?q=" + URLEncoder.encode(query, "UTF-8") +
            "&setlang=fr&cc=DZ&count=30"
        val array = browser.extract(url, SCRIPT)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val link = realUrl(o.str("url") ?: return@mapNotNull null) ?: return@mapNotNull null
            SearchHit(
                title = o.str("title") ?: return@mapNotNull null,
                url = link,
                snippet = o.str("snippet").orEmpty(),
            )
        }.distinctBy { it.url }
    }

    /** روابط Bing أحياناً تمرّ عبر bing.com/ck/a?u=a1<base64>؛ نستخرج الرابط الحقيقي. */
    private fun realUrl(link: String): String? {
        if (!link.startsWith("http")) return null
        val uri = Uri.parse(link)
        if (uri.host?.endsWith("bing.com") == true) {
            val u = uri.getQueryParameter("u") ?: return null
            val encoded = u.removePrefix("a1")
            val decoded = runCatching {
                String(Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
            }.getOrNull()
            return decoded?.takeIf { it.startsWith("http") }
        }
        return link
    }

    private companion object {
        val SCRIPT = """
            (function () {
              var out = [];
              document.querySelectorAll('li.b_algo').forEach(function (li) {
                var a = li.querySelector('h2 a');
                if (!a) return;
                var p = li.querySelector('.b_caption p, .b_lineclamp2, .b_lineclamp3, .b_lineclamp4, .b_algoSlug');
                var extra = li.querySelector('.b_factrow, .b_vlist2col');
                var snippet = (p ? p.innerText : li.innerText.slice(0, 400)) + (extra ? ' ' + extra.innerText : '');
                out.push({ title: a.innerText, url: a.href, snippet: snippet });
              });
              return out;
            })()
        """.trimIndent()
    }
}
