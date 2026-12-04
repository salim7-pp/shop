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

    companion object {
        const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
        private val RETIRED_MODELS = setOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-1.5-flash")
        private const val KEY_API = "gemini_key"
        private const val KEY_MODEL = "gemini_model"
    }
}
