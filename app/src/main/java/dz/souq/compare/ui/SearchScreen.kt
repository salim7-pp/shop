@file:OptIn(ExperimentalMaterial3Api::class)

package dz.souq.compare.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import dz.souq.compare.data.AI_STUDIO_KEYS_URL
import dz.souq.compare.data.extractKeyCandidate
import dz.souq.compare.model.Product
import dz.souq.compare.model.Source
import dz.souq.compare.util.Prices
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun SearchScreen(vm: SearchViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val uriHandler = LocalUriHandler.current
    val snackbar = remember { SnackbarHostState() }

    var photoUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = photoUri
        if (ok && uri != null) vm.searchByImageUri(uri)
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.searchByImageUri(uri)
    }

    fun openCamera() {
        val dir = File(context.cacheDir, "images").apply { mkdirs() }
        val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        photoUri = uri
        takePicture.launch(uri)
    }

    // زر Gemini: يفتح صفحة المفاتيح في Chrome بالحساب المسجَّل فيه.
    fun connectGemini() {
        vm.startKeySetup()
        openInChrome(context, AI_STUDIO_KEYS_URL)
    }

    // عند عودة المستخدم من Chrome نقرأ الحافظة؛ إن وجدنا مفتاحاً يُحفظ تلقائياً.
    val windowInfo = LocalWindowInfo.current
    LaunchedEffect(windowInfo.isWindowFocused, state.awaitingKey) {
        if (windowInfo.isWindowFocused && state.awaitingKey) {
            // بعض الهواتف لا تسمح بقراءة الحافظة فور العودة، فنحاول عدة مرات.
            repeat(5) {
                delay(400)
                val text = readClipboard(context)
                if (text != null && extractKeyCandidate(text) != null) {
                    vm.onClipboardText(text)
                    return@LaunchedEffect
                }
            }
        }
    }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            vm.dismissMessage()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("سوق DZ · قارن الأسعار", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { connectGemini() }) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = "ربط Gemini")
                    }
                    IconButton(onClick = vm::openSettings) {
                        Icon(Icons.Outlined.Settings, contentDescription = "الإعدادات")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    actionIconContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {

            if (state.awaitingKey) {
                KeySetupBanner(
                    verifying = state.verifyingKey,
                    onPaste = { vm.onClipboardText(readClipboard(context), manual = true) },
                    onOpenAgain = { openInChrome(context, AI_STUDIO_KEYS_URL) },
                    onCancel = vm::cancelKeySetup,
                )
            }

            // شريط البحث
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.query,
                    onValueChange = vm::onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    placeholder = { Text("اسم السلعة… مثلاً: iPhone 15") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focus.clearFocus()
                        vm.search()
                    }),
                    shape = RoundedCornerShape(14.dp),
                )
                Spacer(Modifier.width(8.dp))
                FilledIconButton(onClick = { focus.clearFocus(); vm.search() }) {
                    Icon(Icons.Filled.Search, contentDescription = "بحث")
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedIconButton(onClick = { openCamera() }) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = "صوّر السلعة")
                }
                OutlinedIconButton(onClick = {
                    pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = "اختر صورة")
                }
                Spacer(Modifier.weight(1f))
                val foreignLoading = state.sources[Source.FOREIGN]?.loading == true
                OutlinedButton(
                    onClick = { focus.clearFocus(); vm.searchForeign() },
                    enabled = !foreignLoading,
                    modifier = Modifier.align(Alignment.CenterVertically),
                ) {
                    if (foreignLoading) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Public, contentDescription = null, Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("مصادر أجنبية")
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 10.dp))
            } else {
                Spacer(Modifier.height(14.dp))
            }
            if (state.identifying) {
                Text(
                    "جارٍ التعرّف على السلعة من الصورة…",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            // شرائح المصادر
            if (state.sources.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(Source.entries.filter { it in state.sources }) { source ->
                        SourceChip(
                            source = source,
                            status = state.sources[source] ?: SourceStatus(),
                            selected = source !in state.hiddenSources,
                            onClick = { vm.toggleSource(source) },
                        )
                    }
                }
            }

            val visible = state.visibleResults
            if (state.searchedQuery != null && visible.isNotEmpty()) {
                Text(
                    "${visible.size} عرض · مرتبة من الأرخص إلى الأغلى",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            when {
                state.searchedQuery == null && !state.identifying -> EmptyHint(
                    "اكتب اسم السلعة أو صوّرها، وسنعرض لك كل عروض البيع في الجزائر من الأرخص إلى الأغلى.",
                )
                visible.isEmpty() && !state.isLoading -> EmptyHint("لا توجد نتائج. جرّب اسماً أقصر، أو اضغط على اسم أي مصدر لرؤية تفاصيل البحث.")
                else -> {
                    val cheapestUrl = visible.firstOrNull { it.price != null }?.url
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(visible, key = { it.url }) { product ->
                            ProductCard(
                                product = product,
                                isCheapest = product.url == cheapestUrl,
                                onOpen = { runCatching { uriHandler.openUri(product.url) } },
                            )
                        }
                    }
                }
            }
        }
    }

    state.diagnostics?.let { text ->
        AlertDialog(
            onDismissRequest = vm::closeDiagnostics,
            title = { Text("تفاصيل البحث") },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Text(text, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(ClipboardManager::class.java)
                    cm?.setPrimaryClip(ClipData.newPlainText("تفاصيل البحث", text))
                    vm.closeDiagnostics()
                }) { Text("نسخ") }
            },
            dismissButton = { TextButton(onClick = vm::closeDiagnostics) { Text("إغلاق") } },
        )
    }

    if (state.showSettings) {
        SettingsDialog(
            initialKey = vm.apiKey,
            initialModel = vm.model,
            initialUsdRate = vm.usdRateText,
            onSave = vm::saveSettings,
            onDismiss = vm::closeSettings,
            onConnect = { connectGemini() },
        )
    }
}

/** يفتح الرابط في Chrome (حيث حساب Google مسجَّل)، وإلا في المتصفح الافتراضي. */
private fun openInChrome(context: Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(Intent(intent).setPackage("com.android.chrome"))
    } catch (e: ActivityNotFoundException) {
        runCatching { context.startActivity(intent) }
    }
}

private fun readClipboard(context: Context): String? = runCatching {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}.getOrNull()

@Composable
private fun KeySetupBanner(
    verifying: Boolean,
    onPaste: () -> Unit,
    onOpenAgain: () -> Unit,
    onCancel: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (verifying) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("جارٍ التحقق من المفتاح وحفظه…", fontWeight = FontWeight.Bold)
                }
            } else {
                Text("ربط Gemini", fontWeight = FontWeight.Bold)
                Text(
                    "في صفحة Chrome اضغط «Create API key» ثم انسخ المفتاح وارجع إلى هنا. " +
                        "إن لم يُحفظ تلقائياً اضغط «لصق المفتاح».",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onPaste, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.ContentPaste, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("لصق المفتاح")
                }
                Row {
                    TextButton(onClick = onOpenAgain) { Text("افتح الصفحة مجدداً") }
                    TextButton(onClick = onCancel) { Text("إلغاء") }
                }
            }
        }
    }
}

@Composable
private fun SourceChip(source: Source, status: SourceStatus, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            val suffix = when {
                status.loading -> ""
                status.error != null -> " · خطأ"
                else -> " · ${status.count}"
            }
            Text(source.label + suffix)
        },
        leadingIcon = when {
            status.loading -> {
                { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp) }
            }
            status.error != null -> {
                { Icon(Icons.Outlined.ErrorOutline, contentDescription = status.error, Modifier.size(18.dp)) }
            }
            else -> null
        },
        colors = FilterChipDefaults.filterChipColors(),
    )
}

@Composable
private fun ProductCard(product: Product, isCheapest: Boolean, onOpen: () -> Unit) {
    Card(onClick = onOpen, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (product.imageUrl != null) {
                    AsyncImage(
                        model = product.imageUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        Icons.Outlined.ShoppingBag,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (isCheapest) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondary,
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(
                            "الأرخص",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondary,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    product.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    (if (product.originalPrice != null && product.price != null) "≈ " else "") +
                        Prices.format(product.price),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (product.price != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                val details = listOfNotNull(
                    product.originalPrice?.let { "السعر الأصلي $it" },
                    product.source.label,
                    product.seller?.takeIf { it != "Jumia" && it != "Ouedkniss" },
                    product.location,
                ).joinToString(" · ")
                Text(
                    details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(
            text,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsDialog(
    initialKey: String,
    initialModel: String,
    initialUsdRate: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit,
    onConnect: () -> Unit,
) {
    var key by rememberSaveable { mutableStateOf(initialKey) }
    var model by rememberSaveable { mutableStateOf(initialModel) }
    var usdRate by rememberSaveable { mutableStateOf(initialUsdRate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إعدادات Gemini") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "مفتاح Gemini مجاني، ويُستعمل للبحث بالصورة والبحث في فيسبوك وإنستغرام وبقية المتاجر.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = onConnect, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("ربط Gemini تلقائياً عبر Chrome")
                }
                Text(
                    "أو الصق المفتاح يدوياً:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("مفتاح API") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("النموذج") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = usdRate,
                    onValueChange = { usdRate = it },
                    label = { Text("سعر الدولار بالدينار (اختياري)") },
                    placeholder = { Text("فارغ = السعر الرسمي") },
                    supportingText = { Text("ضع سعر السوق الموازية إن كنت تدفع به للمواقع الأجنبية") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(key, model, usdRate) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("لاحقاً") } },
    )
}
