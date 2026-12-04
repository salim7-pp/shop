package dz.souq.compare.data

import android.util.Base64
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
 * عميل Gemini، يُستعمل فقط في مهام مجانية (بدون بحث Google المدفوع):
 *  1) التعرّف على السلعة من صورة.
 *  2) قراءة نتائج البحث واستخراج العنوان والسعر والعملة منها.
 *
 * إن أوقفت Google النموذج المحفوظ، يقرأ العميل اسم البديل من رسالة الخطأ ويعيد المحاولة به.
 */
class GeminiClient(
    private val http: OkHttpClient,
    private val apiKey: String,
    model: String,
    private val onModelChanged: (String) -> Unit = {},
) {
    @Volatile
    private var model: String = model

    /** عرض استخرجه Gemini من نتيجة بحث رقم hitIndex. */
    data class Extracted(
        val hitIndex: Int,
        val title: String,
        val price: Double?,
        val currency: String?,
        val seller: String?,
        val city: String?,
    )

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

    /**
     * يقرأ نتائج البحث ويُرجع فقط ما هو عرض بيع للسلعة، مع سعره وعملته.
     * الروابط تؤخذ من النتائج نفسها (عبر hitIndex) فلا يمكن لـ Gemini اختراع روابط.
     */
    suspend fun extractOffers(query: String, hits: List<SearchHit>, foreign: Boolean): List<Extracted> {
        if (hits.isEmpty()) return emptyList()
        val list = JSONArray()
        hits.forEachIndexed { i, h ->
            list.put(JSONObject().put("i", i).put("title", h.title).put("url", h.url).put("snippet", h.snippet.take(400)))
        }
        val currencyRule = if (foreign) {
            "Keep the price in its original currency and give the ISO code (USD, EUR, GBP, CNY...)."
        } else {
            "Prices are in Algerian dinars: DA, DZD, دج → currency DZD. " +
                "\"million\"/\"مليون\" means million centimes = 10000 DZD each (e.g. 12 millions = 120000 DZD)."
        }
        val prompt = """
            The user is shopping for: "$query".
            Below are web search results (JSON). Keep ONLY results that are an offer to sell this product
            (or a very close variant). Skip articles, reviews, category pages without a product, and unrelated items.
            $currencyRule
            Use ONLY information present in the title/snippet. If no price is visible, use null. Never invent.
            Return ONLY a JSON array (no markdown), each item:
            {"i": result index, "title": short clean product title, "price": number or null, "currency": string or null, "seller": string or null, "city": string or null}

            Results:
            $list
        """.trimIndent()

        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("temperature", 0))

        val text = textOf(generate(body))
        val start = text.indexOf('[')
        val end = text.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val array = JSONArray(text.substring(start, end + 1))

        return (0 until array.length()).mapNotNull { k ->
            val o = array.optJSONObject(k) ?: return@mapNotNull null
            val i = o.optInt("i", -1).takeIf { it in hits.indices } ?: return@mapNotNull null
            Extracted(
                hitIndex = i,
                title = o.str("title") ?: hits[i].title,
                price = o.num("price")?.takeIf { it > 0 },
                currency = o.str("currency")?.uppercase(),
                seller = o.str("seller"),
                city = o.str("city"),
            )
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
                if (response.code == 429) throw QuotaException(message)
                throw IOException("Gemini ${response.code}: $message")
            }
            JSONObject(text)
        }
    }

    /** انتهت الحصة المجانية (الخطأ 429). */
    class QuotaException(message: String) : IOException(message)

    private class ModelRetiredException(val replacement: String) : IOException("model retired")

    private companion object {
        val REPLACEMENT = Regex("""use models/([A-Za-z0-9.\-]+)""")
    }
}
