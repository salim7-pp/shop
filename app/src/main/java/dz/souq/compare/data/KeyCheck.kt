package dz.souq.compare.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** شكل مفاتيح Google API: تبدأ بـ AIza وطولها 39 حرفاً. */
val GEMINI_KEY = Regex("""AIza[0-9A-Za-z_\-]{35}""")

/** يتحقق من أن المفتاح يعمل بطلب قائمة النماذج (لا يستهلك أي حصة). */
suspend fun isValidGeminiKey(http: OkHttpClient, key: String): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val request = Request.Builder()
            .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1")
            .header("x-goog-api-key", key)
            .build()
        http.newCall(request).execute().use { it.isSuccessful }
    }.getOrDefault(false)
}

/** صفحة إنشاء المفاتيح في Google AI Studio. */
const val AI_STUDIO_KEYS_URL = "https://aistudio.google.com/apikey"
