package dz.souq.compare.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var apiKey: String
        get() = sp.getString(KEY_API, "").orEmpty()
        set(value) = sp.edit().putString(KEY_API, value.trim()).apply()

    var model: String
        get() = sp.getString(KEY_MODEL, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL
        set(value) = sp.edit().putString(KEY_MODEL, value.trim()).apply()

    companion object {
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        private const val KEY_API = "gemini_key"
        private const val KEY_MODEL = "gemini_model"
    }
}
