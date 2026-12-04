package dz.souq.compare.data

import android.net.Uri
import android.util.Base64
import java.net.URLEncoder

/** نتيجة بحث واحدة كما تظهر في محرك البحث. */
data class SearchHit(val title: String, val url: String, val snippet: String)

/**
 * بحث ويب مجاني داخل المتصفح المخفي (بدون أي مفتاح):
 * Bing أولاً، وإن لم يُرجع شيئاً فـ Google، ثم DuckDuckGo.
 */
class WebSearch(private val browser: HiddenBrowser) {

    suspend fun search(query: String): List<SearchHit> {
        val q = URLEncoder.encode(query, "UTF-8")
        val engines = listOf(
            "https://www.bing.com/search?q=$q&setlang=fr&cc=DZ",
            "https://www.google.com/search?q=$q&hl=fr&gl=dz&num=20",
            "https://lite.duckduckgo.com/lite/?q=$q",
        )
        for (engine in engines) {
            val hits = parse(browser.extract(engine, SCRIPT, timeoutMs = 12_000))
            if (hits.isNotEmpty()) return hits
        }
        return emptyList()
    }

    private fun parse(array: org.json.JSONArray): List<SearchHit> =
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val link = realUrl(o.str("url") ?: return@mapNotNull null) ?: return@mapNotNull null
            SearchHit(
                title = o.str("title") ?: return@mapNotNull null,
                url = link,
                snippet = o.str("snippet").orEmpty(),
            )
        }.distinctBy { it.url }

    /** يفكّ روابط التحويل الخاصة بمحركات البحث ويُرجع رابط الموقع الحقيقي. */
    private fun realUrl(link: String): String? {
        if (!link.startsWith("http")) return null
        val uri = Uri.parse(link)
        val host = uri.host.orEmpty()
        return when {
            host.endsWith("bing.com") -> {
                val u = uri.getQueryParameter("u") ?: return null
                runCatching {
                    String(Base64.decode(u.removePrefix("a1"), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
                }.getOrNull()
            }
            host.endsWith("duckduckgo.com") -> uri.getQueryParameter("uddg")
            host.contains("google.") -> uri.getQueryParameter("q") ?: uri.getQueryParameter("url")
            else -> link
        }?.takeIf { it.startsWith("http") }
    }

    private companion object {
        /**
         * يقرأ نتائج Bing بعناصرها المعروفة، وإن لم يجدها يقرأ أي رابط يحتوي عنواناً (h2/h3)،
         * وهذا يعمل مع Google وDuckDuckGo وأي تغيير في تصميم الصفحات.
         */
        val SCRIPT = """
            (function () {
              var out = [], seen = {};
              function add(a, title, snippet) {
                var h = a.href;
                if (!h || seen[h] || !/^https?:/.test(h) || !title) return;
                seen[h] = 1;
                out.push({ title: title.trim(), url: h, snippet: (snippet || '').trim() });
              }
              document.querySelectorAll('li.b_algo').forEach(function (li) {
                var a = li.querySelector('h2 a');
                if (!a) return;
                var p = li.querySelector('.b_caption p, .b_lineclamp2, .b_lineclamp3, .b_lineclamp4, .b_algoSlug');
                add(a, a.innerText, p ? p.innerText : li.innerText.slice(0, 400));
              });
              if (out.length === 0) {
                var own = location.hostname.replace(/^www\./, '');
                document.querySelectorAll('a').forEach(function (a) {
                  var t = a.querySelector('h3, h2');
                  if (!t && a.parentElement && /^H[23]$/.test(a.parentElement.tagName)) t = a.parentElement;
                  if (!t) return;
                  var redirect = /\/url\?|\/l\/\?|\/ck\/a/.test(a.href);
                  if (a.hostname && a.hostname.indexOf(own) >= 0 && !redirect) return;
                  var box = a.closest('div[data-hveid], div.g, div.result, li, article') || a.parentElement;
                  add(a, t.innerText, box ? box.innerText.slice(0, 400) : '');
                });
                document.querySelectorAll('a.result-link').forEach(function (a) {
                  var tr = a.closest('tr');
                  var sn = tr && tr.nextElementSibling ? tr.nextElementSibling.innerText : '';
                  add(a, a.innerText, sn);
                });
              }
              return out;
            })()
        """.trimIndent()
    }
}
