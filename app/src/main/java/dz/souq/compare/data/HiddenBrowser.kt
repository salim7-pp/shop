package dz.souq.compare.data

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.coroutines.resume

/**
 * حاوية غير مرئية داخل شاشة التطبيق تُلصق بها صفحات المتصفح المخفي،
 * لأن بعض الهواتف توقف جافاسكربت الصفحات غير الملصقة بالشاشة.
 * تضعها MainActivity.
 */
object BrowserHost {
    @Volatile
    var container: ViewGroup? = null
}

/** سجل مختصر لما رأته الصفحات المخفية، يظهر للمستخدم في «تفاصيل البحث». */
object BrowserLog {
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(line: String) {
        lines.addLast(line)
        while (lines.size > 20) lines.removeFirst()
    }

    @Synchronized
    fun text(): String = if (lines.isEmpty()) "لا توجد تفاصيل بعد." else lines.joinToString("\n\n")
}

/**
 * متصفح مخفي: يفتح صفحة في محرك المتصفح الخاص بالهاتف (مثل مستخدم عادي)،
 * ثم يشغّل سكربت JavaScript يستخرج النتائج من الصفحة بعد اكتمال عرضها.
 */
class HiddenBrowser(context: Context) {

    private val appContext = context.applicationContext

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(url: String, script: String, timeoutMs: Long = 15_000): JSONArray =
        withContext(Dispatchers.Main) {
            val host = BrowserHost.container
            val web = WebView(host?.context ?: appContext)
            try {
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.blockNetworkImage = true
                web.settings.userAgentString = web.settings.userAgentString.replace("; wv", "")
                web.webViewClient = WebViewClient()
                if (host != null) {
                    host.addView(web, FrameLayout.LayoutParams(1080, 2400))
                } else {
                    web.layout(0, 0, 1080, 2400)
                }
                web.loadUrl(url)

                val deadline = SystemClock.elapsedRealtime() + timeoutMs
                delay(1_500)
                while (SystemClock.elapsedRealtime() < deadline) {
                    val found = run(web, script)
                    if (found.length() > 0) {
                        // الصفحات الحديثة تحمّل البطاقات تدريجياً: ننتظر قليلاً ونأخذ الأكثر.
                        delay(1_200)
                        val more = run(web, script)
                        val best = if (more.length() > found.length()) more else found
                        BrowserLog.add("✅ ${label(url)}: ${best.length()} نتيجة")
                        return@withContext best
                    }
                    delay(700)
                }
                BrowserLog.add("⚠️ ${label(url)}: 0 نتيجة\n${describe(web)}")
                JSONArray()
            } finally {
                web.stopLoading()
                host?.removeView(web)
                web.destroy()
            }
        }

    private suspend fun run(web: WebView, script: String): JSONArray {
        val raw = evaluate(web, script)
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }

    /** ماذا تعرض الصفحة فعلاً (عنوانها وبداية نصها) لمعرفة سبب غياب النتائج. */
    private suspend fun describe(web: WebView): String {
        val raw = evaluate(
            web,
            "(function(){return location.href + ' | ' + document.title + ' | ' + " +
                "((document.body && document.body.innerText) || '').replace(/\\s+/g,' ').slice(0,220);})()",
        )
        return runCatching { JSONArray("[$raw]").getString(0) }.getOrDefault(raw.orEmpty())
    }

    private suspend fun evaluate(web: WebView, script: String): String? =
        suspendCancellableCoroutine { cont ->
            web.evaluateJavascript(script) { result -> if (cont.isActive) cont.resume(result) }
        }

    private fun label(url: String): String {
        val uri = Uri.parse(url)
        val q = uri.getQueryParameter("q") ?: uri.getQueryParameter("keywords") ?: ""
        return "${uri.host?.removePrefix("www.")} «$q»"
    }
}
