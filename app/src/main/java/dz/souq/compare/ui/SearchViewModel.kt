package dz.souq.compare.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dz.souq.compare.data.BrowserLog
import dz.souq.compare.data.ExchangeRates
import dz.souq.compare.data.GeminiClient
import dz.souq.compare.data.HiddenBrowser
import dz.souq.compare.data.OfferExtractor
import dz.souq.compare.data.OuedknissSource
import dz.souq.compare.data.OuedknissWeb
import dz.souq.compare.data.Prefs
import dz.souq.compare.data.RawOffer
import dz.souq.compare.data.SearchHit
import dz.souq.compare.data.WebSearch
import dz.souq.compare.data.extractKeyCandidate
import dz.souq.compare.data.isValidGeminiKey
import dz.souq.compare.model.CHEAPEST_FIRST
import dz.souq.compare.model.Product
import dz.souq.compare.model.Source
import dz.souq.compare.util.ImageUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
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
    /** نص «تفاصيل البحث»: ماذا رأت كل صفحة مخفية. */
    val diagnostics: String? = null,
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
    private val browser = HiddenBrowser(app)
    private val ouedkniss = OuedknissSource(http)
    private val ouedknissWeb = OuedknissWeb(browser)
    private val webSearch = WebSearch(browser)
    private val rates = ExchangeRates(http)

    private val _state = MutableStateFlow(
        UiState(
            showSettings = prefs.apiKey.isBlank() && !prefs.awaitingKey,
            awaitingKey = prefs.awaitingKey,
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var job: Job? = null
    private var foreignJob: Job? = null
    private var searchId = 0

    val apiKey: String get() = prefs.apiKey
    val model: String get() = prefs.model
    val usdRateText: String get() = prefs.usdRate?.let { formatAmount(it) }.orEmpty()

    private fun gemini(): GeminiClient? =
        prefs.apiKey.takeIf { it.isNotBlank() }?.let { key ->
            GeminiClient(http, key, prefs.model) { newModel -> prefs.model = newModel }
        }

    fun onQueryChange(value: String) = _state.update { it.copy(query = value) }

    // ───────────── ربط Gemini ─────────────

    /** زر Gemini: نبدأ انتظار المفتاح، والواجهة تفتح صفحة المفاتيح في Chrome. */
    fun startKeySetup() {
        prefs.awaitingKey = true
        _state.update { it.copy(awaitingKey = true, showSettings = false) }
    }

    fun cancelKeySetup() {
        prefs.awaitingKey = false
        _state.update { it.copy(awaitingKey = false) }
    }

    /**
     * يقرأ مفتاحاً من نص الحافظة ويتحقق منه ويحفظه.
     * manual = true عند الضغط على زر «لصق المفتاح» (نُظهر رسالة إن لم نجد شيئاً).
     */
    fun onClipboardText(text: String?, manual: Boolean = false) {
        val s = _state.value
        if (s.verifyingKey) return
        if (!manual && !s.awaitingKey) return
        val key = extractKeyCandidate(text)
        if (key == null) {
            if (manual) {
                _state.update {
                    it.copy(message = "الحافظة لا تحتوي مفتاحاً. انسخ المفتاح من صفحة Google أولاً.")
                }
            }
            return
        }
        if (key == prefs.apiKey) {
            cancelKeySetup()
            if (manual) _state.update { it.copy(message = "هذا المفتاح محفوظ مسبقاً ✅") }
            return
        }

        _state.update { it.copy(verifyingKey = true) }
        viewModelScope.launch {
            if (isValidGeminiKey(http, key)) {
                prefs.apiKey = key
                prefs.awaitingKey = false
                _state.update {
                    it.copy(
                        verifyingKey = false,
                        awaitingKey = false,
                        showSettings = false,
                        message = "تم ربط Gemini بنجاح ✅",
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

    // ───────────── البحث ─────────────

    fun search(text: String = _state.value.query) {
        val query = text.trim()
        if (query.isEmpty()) return
        job?.cancel()
        foreignJob?.cancel()
        val id = ++searchId

        _state.update {
            it.copy(
                query = query,
                searchedQuery = query,
                results = emptyList(),
                // المصادر الأجنبية لا تُبحث تلقائياً، بل عند الضغط على زرها فقط.
                sources = listOf(Source.OUEDKNISS, Source.WEB).associateWith { SourceStatus(loading = true) },
                message = null,
            )
        }

        job = viewModelScope.launch {
            launch { runSource(id, Source.OUEDKNISS) { searchOuedkniss(query) } }
            launch { runSource(id, Source.WEB) { searchLocalWeb(query) } }
        }
    }

    /** واد كنيس: الواجهة المباشرة ← صفحة الموقع في المتصفح المخفي ← Bing داخل الموقع. */
    private suspend fun searchOuedkniss(query: String): List<Product> {
        attempt("واجهة واد كنيس") { ouedkniss.search(query) }?.takeIf { it.isNotEmpty() }?.let { return it }
        attempt("صفحة واد كنيس") { ouedknissWeb.search(query) }?.takeIf { it.isNotEmpty() }?.let { return it }
        val hits = webSearch.search("$query site:ouedkniss.com")
        return toLocalProducts(query, hits, Source.OUEDKNISS)
    }

    /** المتاجر الجزائرية وفيسبوك وإنستغرام عبر بحث Bing. */
    private suspend fun searchLocalWeb(query: String): List<Product> {
        val queries = listOf(
            "$query prix DA Algérie",
            "$query سعر دج الجزائر",
            "$query prix DA facebook OR instagram",
        )
        val hits = searchAll(queries).filterNot { "ouedkniss.com" in it.url }
        return toLocalProducts(query, hits, Source.WEB)
    }

    /** زر المصادر الأجنبية: AliExpress وTemu وShein وAmazon وeBay… ويضيفها للقائمة المرتبة. */
    fun searchForeign() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) {
            _state.update { it.copy(message = "اكتب اسم السلعة أولاً") }
            return
        }
        if (_state.value.searchedQuery != query) search(query)
        if (_state.value.sources[Source.FOREIGN]?.loading == true) return

        val id = searchId
        _state.update {
            it.copy(
                results = it.results.filter { p -> p.source != Source.FOREIGN },
                sources = it.sources + (Source.FOREIGN to SourceStatus(loading = true)),
                hiddenSources = it.hiddenSources - Source.FOREIGN,
            )
        }
        foreignJob?.cancel()
        foreignJob = viewModelScope.launch {
            runSource(id, Source.FOREIGN) {
                val queries = FOREIGN_STORES.map { "$query site:$it" }
                val hits = searchAll(queries)
                OfferExtractor.extract(query, hits, foreign = true, gemini = gemini()).map { toForeignProduct(it) }
            }
        }
    }

    /** يشغّل عدة عمليات بحث في نفس الوقت ويجمع النتائج. */
    private suspend fun searchAll(queries: List<String>): List<SearchHit> = coroutineScope {
        queries.map { q -> async { attempt("بحث «$q»") { webSearch.search(q) }.orEmpty() } }
            .awaitAll()
            .flatten()
            .distinctBy { it.url }
    }

    private suspend fun toLocalProducts(query: String, hits: List<SearchHit>, source: Source): List<Product> =
        OfferExtractor.extract(query, hits, foreign = false, gemini = gemini()).map { offer ->
            Product(
                title = offer.title,
                price = offer.price?.toLong()?.takeIf { it > 0 },
                url = offer.url,
                source = source,
                seller = offer.seller,
                location = offer.city,
            )
        }

    private suspend fun toForeignProduct(offer: RawOffer): Product {
        val currency = offer.currency ?: "USD"
        return Product(
            title = offer.title,
            price = toDzd(offer.price, currency),
            url = offer.url,
            source = Source.FOREIGN,
            seller = offer.seller,
            originalPrice = offer.price?.let { "${formatAmount(it)} $currency" },
        )
    }

    /**
     * يحوّل السعر إلى دينار. إن وضع المستخدم سعراً للدولار (السوق الموازية)
     * نحوّل أولاً إلى دولار ثم نضرب في سعره، وإلا نستعمل السعر الرسمي.
     */
    private suspend fun toDzd(price: Double?, currency: String): Long? {
        if (price == null || price <= 0) return null
        val table = rates.dzdPerUnit()
        val perUnit = table[currency] ?: return null
        val custom = prefs.usdRate
        val dzd = if (custom != null && currency != "DZD") {
            val usd = table["USD"] ?: return null
            price * perUnit / usd * custom
        } else {
            price * perUnit
        }
        return dzd.toLong().takeIf { it > 0 }
    }

    private fun formatAmount(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.US, "%.2f", value)

    fun searchByImageUri(uri: Uri) {
        val client = gemini()
        if (client == null) {
            _state.update {
                it.copy(message = "للبحث بالصورة اربط Gemini أولاً (زر ✨)", showSettings = true)
            }
            return
        }
        job?.cancel()
        foreignJob?.cancel()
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

    // ───────────── الواجهة والإعدادات ─────────────

    /**
     * الضغط على مصدر فيه خطأ أو بلا نتائج يعرض «تفاصيل البحث»؛
     * وعلى مصدر فيه نتائج يُخفيه أو يُظهره.
     */
    fun toggleSource(source: Source) = _state.update {
        val status = it.sources[source]
        if (status != null && !status.loading && (status.error != null || status.count == 0)) {
            val head = status.error?.let { e -> "${source.label}: $e\n\n" }.orEmpty()
            return@update it.copy(diagnostics = head + BrowserLog.text())
        }
        val hidden = if (source in it.hiddenSources) it.hiddenSources - source else it.hiddenSources + source
        it.copy(hiddenSources = hidden)
    }

    fun openSettings() = _state.update { it.copy(showSettings = true) }
    fun closeSettings() = _state.update { it.copy(showSettings = false) }
    fun dismissMessage() = _state.update { it.copy(message = null) }
    fun showDiagnostics() = _state.update { it.copy(diagnostics = BrowserLog.text()) }
    fun closeDiagnostics() = _state.update { it.copy(diagnostics = null) }

    fun saveSettings(key: String, model: String, usdRate: String) {
        prefs.apiKey = key
        prefs.model = model
        prefs.usdRate = usdRate.replace(',', '.').trim().toDoubleOrNull()?.takeIf { it > 0 }
        _state.update { it.copy(showSettings = false) }
        // تغيّر سعر الصرف: نعيد حساب المصادر الأجنبية إن كانت معروضة.
        if (_state.value.sources.containsKey(Source.FOREIGN)) searchForeign()
    }

    // ───────────── أدوات داخلية ─────────────

    /** ينفّذ block ويُرجع null عند أي خطأ (ما عدا الإلغاء). */
    private suspend fun <T> attempt(name: String, block: suspend () -> T): T? = try {
        val result = block()
        if (result is List<*> && result.isEmpty()) BrowserLog.add("ℹ️ $name: 0 نتيجة")
        result
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        BrowserLog.add("❌ $name: ${friendly(e)}")
        null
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
        is GeminiClient.QuotaException -> "انتهت حصة Gemini المجانية لليوم"
        else -> e.message ?: e.javaClass.simpleName
    }

    private companion object {
        val FOREIGN_STORES = listOf("aliexpress.com", "temu.com", "shein.com", "amazon.com", "ebay.com")
    }
}
