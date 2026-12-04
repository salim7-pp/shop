package dz.souq.compare.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dz.souq.compare.data.GEMINI_KEY
import dz.souq.compare.data.GeminiClient
import dz.souq.compare.data.isValidGeminiKey
import dz.souq.compare.data.OuedknissSource
import dz.souq.compare.data.Prefs
import dz.souq.compare.model.CHEAPEST_FIRST
import dz.souq.compare.model.Product
import dz.souq.compare.model.Source
import dz.souq.compare.util.ImageUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

data class SourceStatus(
    val loading: Boolean = false,
    val count: Int = 0,
    val error: String? = null,
)

data class UiState(
    val query: String = "",
    val searchedQuery: String? = null,
    /** كل النتائج، مرتبة دائماً من الأرخص إلى الأغلى. */
    val results: List<Product> = emptyList(),
    val sources: Map<Source, SourceStatus> = emptyMap(),
    val hiddenSources: Set<Source> = emptySet(),
    val identifying: Boolean = false,
    val message: String? = null,
    val showSettings: Boolean = false,
    /** فتحنا صفحة المفتاح في Chrome وننتظر أن ينسخ المستخدم المفتاح ويعود. */
    val awaitingKey: Boolean = false,
    val verifyingKey: Boolean = false,
) {
    val visibleResults: List<Product> get() = results.filter { it.source !in hiddenSources }
    val isLoading: Boolean get() = identifying || sources.values.any { it.loading }
}

class SearchViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = Prefs(app)
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .build()
    private val ouedkniss = OuedknissSource(http)

    private val _state = MutableStateFlow(UiState(showSettings = prefs.apiKey.isBlank()))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    private var searchId = 0

    val apiKey: String get() = prefs.apiKey
    val model: String get() = prefs.model

    private fun gemini(): GeminiClient? =
        prefs.apiKey.takeIf { it.isNotBlank() }?.let { key ->
            GeminiClient(http, key, prefs.model) { newModel -> prefs.model = newModel }
        }

    /** واد كنيس مباشرة أولاً؛ إن فشلت أو لم تُرجع شيئاً نبحث فيها عبر Gemini. */
    private suspend fun searchOuedkniss(query: String): List<Product> {
        val direct = runCatching { ouedkniss.search(query) }
        direct.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        val items = direct.getOrNull()
        if (!items.isNullOrEmpty()) return items

        val client = gemini() ?: return direct.getOrThrow()
        return client.ouedknissSearch(query)
    }

    fun onQueryChange(value: String) = _state.update { it.copy(query = value) }

    /** زر Gemini: نبدأ انتظار المفتاح، والواجهة تفتح صفحة المفاتيح في Chrome. */
    fun startKeySetup() = _state.update { it.copy(awaitingKey = true, showSettings = false) }

    fun cancelKeySetup() = _state.update { it.copy(awaitingKey = false) }

    /**
     * تُستدعى عند عودة المستخدم للتطبيق: إن وجدنا مفتاح Gemini في الحافظة
     * نتحقق منه ونحفظه تلقائياً.
     */
    fun onClipboardText(text: String?) {
        val s = _state.value
        if (!s.awaitingKey || s.verifyingKey) return
        val key = GEMINI_KEY.find(text.orEmpty())?.value ?: return

        _state.update { it.copy(verifyingKey = true) }
        viewModelScope.launch {
            val valid = isValidGeminiKey(http, key)
            if (valid) {
                prefs.apiKey = key
                _state.update {
                    it.copy(
                        verifyingKey = false,
                        awaitingKey = false,
                        message = "تم ربط Gemini بنجاح ✅ البحث بالصورة والويب جاهز",
                    )
                }
            } else {
                _state.update {
                    it.copy(
                        verifyingKey = false,
                        message = "المفتاح المنسوخ لا يعمل. أنشئ مفتاحاً جديداً وانسخه ثم ارجع.",
                    )
                }
            }
        }
    }

    fun search(text: String = _state.value.query) {
        val query = text.trim()
        if (query.isEmpty()) return
        job?.cancel()
        val id = ++searchId

        _state.update {
            it.copy(
                query = query,
                searchedQuery = query,
                results = emptyList(),
                sources = Source.entries.associateWith { SourceStatus(loading = true) },
                message = null,
            )
        }

        job = viewModelScope.launch {
            launch { runSource(id, Source.OUEDKNISS) { searchOuedkniss(query) } }
            launch {
                val client = gemini()
                if (client == null) {
                    finish(id, Source.WEB, emptyList(), "أضف مفتاح Gemini من الإعدادات")
                } else {
                    runSource(id, Source.WEB) { client.webSearch(query) }
                }
            }
        }
    }

    fun searchByImageUri(uri: Uri) {
        val client = gemini()
        if (client == null) {
            _state.update {
                it.copy(message = "للبحث بالصورة أضف مفتاح Gemini أولاً", showSettings = true)
            }
            return
        }
        job?.cancel()
        val id = ++searchId
        _state.update { it.copy(identifying = true, message = null) }

        job = viewModelScope.launch {
            try {
                val jpeg = withContext(Dispatchers.IO) {
                    ImageUtils.toJpeg(getApplication<Application>().contentResolver, uri)
                }
                val name = client.identifyProduct(jpeg)
                if (id != searchId) return@launch
                _state.update { it.copy(identifying = false, query = name) }
                search(name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == searchId) {
                    _state.update {
                        it.copy(identifying = false, message = "تعذّر التعرّف على الصورة: ${friendly(e)}")
                    }
                }
            }
        }
    }

    /** الضغط على مصدر فيه خطأ يعرض نص الخطأ؛ وعلى مصدر سليم يُخفيه أو يُظهره. */
    fun toggleSource(source: Source) = _state.update {
        val error = it.sources[source]?.error
        if (error != null) return@update it.copy(message = "${source.label}: $error")
        val hidden = if (source in it.hiddenSources) it.hiddenSources - source else it.hiddenSources + source
        it.copy(hiddenSources = hidden)
    }

    fun openSettings() = _state.update { it.copy(showSettings = true) }
    fun closeSettings() = _state.update { it.copy(showSettings = false) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun saveSettings(key: String, model: String) {
        prefs.apiKey = key
        prefs.model = model
        _state.update { it.copy(showSettings = false) }
    }

    private suspend fun runSource(id: Int, source: Source, block: suspend () -> List<Product>) {
        try {
            finish(id, source, block(), null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            finish(id, source, emptyList(), friendly(e))
        }
    }

    /** يضيف نتائج مصدر واحد ويعيد ترتيب الكل من الأرخص إلى الأغلى. */
    private fun finish(id: Int, source: Source, items: List<Product>, error: String?) {
        if (id != searchId) return
        _state.update { s ->
            val merged = (s.results + items).distinctBy { it.url }.sortedWith(CHEAPEST_FIRST)
            s.copy(
                results = merged,
                sources = s.sources + (source to SourceStatus(loading = false, count = items.size, error = error)),
            )
        }
    }

    private fun friendly(e: Exception): String = when (e) {
        is UnknownHostException -> "لا يوجد اتصال بالإنترنت"
        is SocketTimeoutException -> "انتهت مهلة الاتصال"
        else -> e.message ?: e.javaClass.simpleName
    }
}
