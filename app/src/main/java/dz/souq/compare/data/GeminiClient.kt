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
 *  2) البحث في الويب (Google Search) عن عروض البيع في الجزائر.
 *
 * إن أوقفت Google النموذج المحفوظ، يقرأ العميل اسم النموذج البديل من رسالة الخطأ،
 * ويعيد المحاولة به، ويحفظه عبر onModelChanged.
 */
class GeminiClient(
    private val http: OkHttpClient,
    private val apiKey: String,
    model: String,
    private val onModelChanged: (String) -> Unit = {},
) {
    @Volatile
    private var model: String = model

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

    /** عروض من كل الويب الجزائري: متاجر إلكترونية وفيسبوك وإنستغرام. */
    suspend fun webSearch(query: String): List<Product> = groundedSearch(
        query = query,
        where = """
            Look at Algerian online stores (.dz shops and Algerian e-commerce sites),
            Algerian Facebook pages and Facebook Marketplace posts, Algerian Instagram shops,
            and Algerian classifieds sites.
        """.trimIndent(),
        source = Source.WEB,
    )

    /** بديل عند تعطّل واجهة واد كنيس المباشرة: نبحث في ouedkniss.com عبر Google. */
    suspend fun ouedknissSearch(query: String): List<Product> = groundedSearch(
        query = query,
        where = "Search ONLY listings on ouedkniss.com (use site:ouedkniss.com).",
        source = Source.OUEDKNISS,
    )

    private suspend fun groundedSearch(query: String, where: String, source: Source): List<Product> {
        val prompt = """
            Use Google Search to find offers currently for sale in ALGERIA for: "$query".
            $where
            Return ONLY a JSON array (no markdown, no text before or after), at most 30 items, each:
            {"title": string, "price_dzd": number or null, "seller": string, "url": string, "city": string or null}
            Prices must be in Algerian dinars (DA / DZD). Convert "million" (centimes) as 1 million = 10000 DZD.
            Only include offers you actually found, with their real page URL. Never invent offers or prices.
        """.trimIndent()

        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))

        val response = generate(body)
        val fromJson = parseOffers(textOf(response), source)
        if (fromJson.isNotEmpty()) return fromJson

        // احتياط: إن لم يُرجع النموذج JSON صالحاً نعرض الروابط التي وجدها البحث.
        return groundingLinks(response, source)
    }

    private fun parseOffers(text: String, source: Source): List<Product> {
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
                source = source,
                seller = o.str("seller"),
                location = o.str("city"),
            )
        }
    }

    private fun groundingLinks(response: JSONObject, source: Source): List<Product> {
        val chunks = response.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("groundingMetadata")?.optJSONArray("groundingChunks")
            ?: return emptyList()
        return (0 until chunks.length()).mapNotNull { i ->
            val web = chunks.optJSONObject(i)?.optJSONObject("web") ?: return@mapNotNull null
            val uri = web.str("uri") ?: return@mapNotNull null
            Product(title = web.str("title") ?: uri, price = null, url = uri, source = source)
        }
    }

    private fun textOf(response: JSONObject): String {
        val parts = response.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts") ?: return ""
        return (0 until parts.length()).joinToString("") { parts.optJSONObject(it)?.str("text").orEmpty() }
    }

    private suspend fun generate(body: JSONObject): JSONObject = try {
        post(body)
    } catch (e: ModelRetiredException) {
        model = e.replacement
        onModelChanged(e.replacement)
        post(body)
    }

    private suspend fun post(body: JSONObject): JSONObject = withContext(Dispatchers.IO) {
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
                }.getOrNull() ?: text.take(200)

                if (response.code == 404) {
                    REPLACEMENT.find(message)?.groupValues?.get(1)?.trimEnd('.')
                        ?.takeIf { it.isNotEmpty() && it != model }
                        ?.let { throw ModelRetiredException(it) }
                }
                throw IOException("Gemini ${response.code}: $message")
            }
            JSONObject(text)
        }
    }

    private class ModelRetiredException(val replacement: String) : IOException("model retired")

    private companion object {
        val REPLACEMENT = Regex("""use models/([A-Za-z0-9.\-]+)""")
    }
}
