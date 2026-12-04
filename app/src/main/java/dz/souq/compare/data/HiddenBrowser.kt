package dz.souq.compare.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import kotlin.coroutines.resume

/**
 * متصفح مخفي: يفتح صفحة في محرك المتصفح الخاص بالهاتف (مثل مستخدم عادي)،
 * ثم يشغّل سكربت JavaScript يستخرج النتائج من الصفحة بعد اكتمال عرضها.
 * لا يحتاج أي مفتاح، ويعمل مع المواقع التي تُبنى صفحاتها بالجافاسكربت.
 */
class HiddenBrowser(context: Context) {

    private val appContext = context.applicationContext

    /**
     * يفتح url وينفّذ script (يجب أن يُرجع مصفوفة) كل فترة حتى تظهر نتائج أو تنتهي المهلة.
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun extract(url: String, script: String, timeoutMs: Long = 15_000): JSONArray =
        withContext(Dispatchers.Main) {
            val web = WebView(appContext)
            try {
                web.settings.javaScriptEnabled = true
                web.settings.domStorageEnabled = true
                web.settings.blockNetworkImage = true
                web.settings.userAgentString = web.settings.userAgentString.replace("; wv", "")
                web.webViewClient = WebViewClient()
                web.layout(0, 0, 1080, 2400)
                web.loadUrl(url)

                val deadline = SystemClock.elapsedRealtime() + timeoutMs
                delay(1_500)
                while (SystemClock.elapsedRealtime() < deadline) {
                    val found = run(web, script)
                    if (found.length() > 0) {
                        // الصفحات الحديثة تحمّل البطاقات تدريجياً: ننتظر قليلاً ونأخذ الأكثر.
                        delay(1_200)
                        val more = run(web, script)
                        return@withContext if (more.length() > found.length()) more else found
                    }
                    delay(700)
                }
                JSONArray()
            } finally {
                web.stopLoading()
                web.destroy()
            }
        }

    private suspend fun run(web: WebView, script: String): JSONArray {
        val raw = suspendCancellableCoroutine { cont ->
            web.evaluateJavascript(script) { result -> if (cont.isActive) cont.resume(result) }
        }
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }
}
