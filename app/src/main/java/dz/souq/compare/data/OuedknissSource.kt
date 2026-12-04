package dz.souq.compare.data

import dz.souq.compare.model.Product
import dz.souq.compare.model.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * يبحث في ouedkniss.com عبر واجهة GraphQL العامة التي يستخدمها الموقع نفسه.
 * هذه الواجهة غير موثّقة رسمياً وقد يغيّرها الموقع؛ إن توقفت سيظهر خطأ
 * في شريحة "واد كنيس" وتبقى بقية المصادر تعمل.
 */
class OuedknissSource(private val http: OkHttpClient) {

    suspend fun search(query: String): List<Product> = withContext(Dispatchers.IO) {
        val filter = JSONObject()
            .put("categorySlug", JSONObject.NULL)
            .put("origin", JSONObject.NULL)
            .put("connected", false)
            .put("delivery", JSONObject.NULL)
            .put("regionIds", JSONArray())
            .put("cityIds", JSONArray())
            .put("priceRange", JSONArray().put(JSONObject.NULL).put(JSONObject.NULL))
            .put("exchange", false)
            .put("hasPictures", false)
            .put("hasPrice", true)
            .put("priceUnit", JSONObject.NULL)
            .put("fields", JSONArray())
            .put("page", 1)
            .put("count", 48)

        val variables = JSONObject()
            .put("mediaSize", "MEDIUM")
            .put("q", query)
            .put("filter", filter)

        val body = JSONObject()
            .put("operationName", "SearchQuery")
            .put("query", SEARCH_QUERY)
            .put("variables", variables)

        val request = Request.Builder()
            .url("https://api.ouedkniss.com/graphql")
            .header("User-Agent", USER_AGENT)
            .header("Origin", "https://www.ouedkniss.com")
            .header("Referer", "https://www.ouedkniss.com/")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val text = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Ouedkniss HTTP ${response.code}")
            response.body?.string().orEmpty()
        }

        val json = JSONObject(text)
        json.optJSONArray("errors")?.let { errors ->
            if (errors.length() > 0) {
                throw IOException(errors.optJSONObject(0)?.str("message") ?: "Ouedkniss GraphQL error")
            }
        }

        val items = json.optJSONObject("data")
            ?.optJSONObject("search")
            ?.optJSONObject("announcements")
            ?.optJSONArray("data")
            ?: return@withContext emptyList()

        (0 until items.length()).mapNotNull { i -> items.optJSONObject(i)?.let(::parse) }
    }

    private fun parse(o: JSONObject): Product? {
        val id = o.str("id") ?: return null
        val title = o.str("title") ?: return null
        val slug = o.str("slug")
        val url = if (slug != null) "https://www.ouedkniss.com/$slug-d$id"
        else "https://www.ouedkniss.com/announcement/$id"

        return Product(
            title = title,
            price = priceOf(o),
            url = url,
            source = Source.OUEDKNISS,
            imageUrl = o.optJSONObject("defaultMedia")?.str("mediaUrl"),
            seller = "Ouedkniss",
            location = o.optJSONArray("cities")?.optJSONObject(0)?.str("name"),
        )
    }

    /** يحوّل السعر إلى دينار: "مليون" = 10,000 دج، "مليار" = 10,000,000 دج. */
    private fun priceOf(o: JSONObject): Long? {
        val value = o.num("price") ?: o.num("pricePreview") ?: return null
        val unit = o.str("priceUnit")?.uppercase().orEmpty()
        val multiplier = when {
            "BILLION" in unit || "MILLIARD" in unit -> 10_000_000.0
            "MILLION" in unit -> 10_000.0
            else -> 1.0
        }
        return (value * multiplier).toLong().takeIf { it > 0 }
    }

    private companion object {
        val SEARCH_QUERY = """
query SearchQuery(${'$'}q: String, ${'$'}filter: SearchFilterInput, ${'$'}mediaSize: MediaSize = MEDIUM) {
  search(q: ${'$'}q, filter: ${'$'}filter) {
    announcements {
      data {
        id
        title
        slug
        price
        pricePreview
        priceUnit
        cities { name }
        defaultMedia(size: ${'$'}mediaSize) { mediaUrl }
      }
    }
  }
}
"""
    }
}
