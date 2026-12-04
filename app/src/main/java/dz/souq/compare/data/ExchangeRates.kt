package dz.souq.compare.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * أسعار الصرف الرسمية مقابل الدينار، من open.er-api.com (مجاني وبدون مفتاح).
 * تُحفظ في الذاكرة طوال تشغيل التطبيق.
 */
class ExchangeRates(private val http: OkHttpClient) {

    @Volatile
    private var cache: Map<String, Double>? = null

    /** كم ديناراً تساوي وحدة واحدة من كل عملة (مثلاً USD → 132.0). */
    suspend fun dzdPerUnit(): Map<String, Double> {
        cache?.let { return it }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url("https://open.er-api.com/v6/latest/DZD").build()
                http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use null
                    val rates = JSONObject(response.body?.string().orEmpty()).getJSONObject("rates")
                    rates.keys().asSequence().mapNotNull { currency ->
                        val unitsPerDzd = rates.optDouble(currency, 0.0)
                        if (unitsPerDzd > 0) currency to 1.0 / unitsPerDzd else null
                    }.toMap()
                }
            }.getOrNull()
        }
        if (!fetched.isNullOrEmpty()) {
            cache = fetched
            return fetched
        }
        return FALLBACK
    }

    private companion object {
        /** قيم تقريبية تُستعمل فقط إن تعذّر جلب الأسعار من الإنترنت. */
        val FALLBACK = mapOf(
            "DZD" to 1.0,
            "USD" to 132.0,
            "EUR" to 152.0,
            "GBP" to 176.0,
            "CNY" to 18.5,
        )
    }
}
