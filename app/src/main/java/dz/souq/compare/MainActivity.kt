package dz.souq.compare

import android.os.Bundle
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dz.souq.compare.data.BrowserHost
import dz.souq.compare.ui.AppTheme
import dz.souq.compare.ui.SearchScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AppTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Box {
                        // حاوية شبه معدومة الحجم وشفافة للمتصفح المخفي: تبقى الصفحات «حيّة» فتعمل سكربتاتها.
                        AndroidView(
                            factory = { ctx ->
                                FrameLayout(ctx).apply {
                                    clipChildren = true
                                    BrowserHost.container = this
                                }
                            },
                            onRelease = { if (BrowserHost.container === it) BrowserHost.container = null },
                            modifier = Modifier.size(1.dp).alpha(0f),
                        )
                        SearchScreen()
                    }
                }
            }
        }
    }
}
