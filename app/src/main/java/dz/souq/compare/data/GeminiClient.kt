package dz.souq.compare.data

import android.util.Base64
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
 * عميل Gemini لأمرين:
 *  1) التعرّف على السلعة من صورة وإرجاع عبارة بحث قصيرة.
 *  2) البحث في الويب (Google Search) عن عروض البيع في الجزائر،
 *     بما فيها صفحات فيسبوك وإنستغرام والمتاجر الجزائرية الأخرى.
 */
class GeminiClient(
    private val http: OkHttpClient,
    private val apiKey: String,
    private val model: String,
) {

    suspend fun identifyProduct(jpeg: ByteArray): String {
        val prompt = """
            Identify the product in this photo so it can be searched on Algerian shopping sites.
            Reply with ONLY a short search query: brand + model + product type, 2 to 6 words,
            in French or English (as Algerian sellers write it). No explanation, no quotes.
            If the brand or model is not visible, reply with the generic product type in French.
        """.trimIndent()

        val parts = JSONArray()
            .put(JSONObject().put("text", prompt))
            .put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)),
                ),
            )
        val body = JSONObject().put("contents", JSONArray().put(JSONObject().put("parts", parts)))

        val answer = textOf(generate(body))
            .lineSequence().map { it.trim().trim('"', '\'', '*', '`') }.firstOrNull { it.isNotEmpty() }
            ?: throw IOException("لم يتعرّف Gemini على السلعة")
        return answer.take(80)
    }

    suspend fun webSearch(query: String): List<Product> {
        val prompt = """
            Use Google Search to find offers currently for sale in ALGERIA for: "$query".
            Look at Algerian online stores (for example jumia.com.dz, ouedkniss.com and other .dz shops),
            Algerian Facebook pages and Marketplace posts, and Algerian Instagram shops.
            Return ONLY a JSON array (no markdown, no text before or after), at most 20 items, each:
            {"title": string, "price_dzd": number or null, "seller": string, "url": string, "city": string or null}
            Prices must be in Algerian dinars (DA / DZD). Convert "million" (centimes) as 1 million = 10000 DZD.
            Only include offers you actually found, with their real page URL. Never invent offers or prices.
        """.trimIndent()

        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))

        val response = generate(body)
        val fromJson = parseOffers(textOf(response))
        if (fromJson.isNotEmpty()) return fromJson

        // احتياط: إن لم يُرجع النموذج JSON صالحاً نعرض الروابط التي وجدها البحث.
        return groundingLinks(response)
    }

    private fun parseOffers(text: String): List<Product> {
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val array = runCatching { JSONArray(text.substring(start, end + 1)) }.getOrNull() ?: return emptyList()

        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val url = o.str("url")?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val title = o.str("title") ?: return@mapNotNull null
            Product(
                title = title,
                price = o.num("price_dzd")?.toLong()?.takeIf { it > 0 },
                url = url,
                source = Source.WEB,
                seller = o.str("seller"),
                location = o.str("city"),
            )
        }
    }

    private fun groundingLinks(response: JSONObject): List<Product> {
        val chunks = response.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
            ?: return emptyList()
        return (0 until chunks.length()).mapNotNull { i ->
            val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: return@mapNotNull null
            val uri = web.str("uri") ?: return@mapNotNull null
            Product(title = web.str("title") ?: uri, price = null, url = uri, source = Source.WEB)
        }
    }

    private fun textOf(response: JSONObject): String {
        val parts = response.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return (0 until parts.length()).joinToString("") { parts.optJSONObject(it)?.str("text").orEmpty() }
    }

    private suspend fun generate(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .header("x-goog-api-key", apiKey)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()

        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = runCatching {
                    JSONObject(text).getJSONObject("error").getString("message")
                }.getOrNull()
                throw IOException("Gemini ${response.code}: ${message ?: text.take(200)}")
            }
            JSONObject(text)
        }
    }
}
