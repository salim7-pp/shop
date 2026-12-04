package dz.souq.compare.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString(KEY_API, "").orEmpty()
        set(value) = sp.edit().putString(KEY_API, value.trim()).apply()

    /** النماذج التي أوقفتها Google تُستبدل تلقائياً بالنموذج الافتراضي الحالي. */
    var model: String
        get() = sp.getString(KEY_MODEL, null)
            ?.takeIf { it.isNotBlank() && it !in RETIRED_MODELS }
            ?: DEFAULT_MODEL
        set(value) = sp.edit().putString(KEY_MODEL, value.trim()).apply()

    /**
     * سعر الدولار بالدينار الذي يضعه المستخدم (مثلاً سعر السوق الموازية).
     * إن كان null نستعمل السعر الرسمي.
     */
    var usdRate: Double?
        get() = sp.getString(KEY_USD_RATE, null)?.toDoubleOrNull()?.takeIf { it > 0 }
        set(value) = sp.edit().putString(KEY_USD_RATE, value?.toString()).apply()

    /** هل ننتظر مفتاحاً من Chrome؟ يُحفظ كي لا يضيع إن أغلق أندرويد التطبيق في الخلفية. */
    var awaitingKey: Boolean
        get() = sp.getBoolean(KEY_AWAITING, false)
        set(value) = sp.edit().putBoolean(KEY_AWAITING, value).apply()

    companion object {
        private const val KEY_AWAITING = "awaiting_key"
        private const val KEY_USD_RATE = "usd_rate"
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        private val RETIRED_MODELS = setOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")
        private const val KEY_API = "gemini_key"
        private const val KEY_MODEL = "gemini_model"
    }
}
