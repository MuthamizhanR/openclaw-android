package ai.openclaw.standalone.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import java.io.FileOutputStream

private data class ReadingTab(
    val id: Long,
    val title: String,
    val url: String,
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserTabsScreen() {
    val context = LocalContext.current
    val tabs = remember {
        mutableStateListOf(
            ReadingTab(1L, "OpenClaw Docs", "https://docs.openclaw.ai/"),
            ReadingTab(2L, "ClawHub", "https://clawhub.ai/"),
        )
    }
    var activeIndex by remember { mutableIntStateOf(0) }
    val activeTab = tabs.getOrElse(activeIndex) { tabs.first() }
    var urlInput by remember(activeTab.id) { mutableStateOf(activeTab.url) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    fun navigate(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val normalized = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else if (trimmed.contains(".")) {
            "https://$trimmed"
        } else {
            "https://duckduckgo.com/?q=${android.net.Uri.encode(trimmed)}"
        }
        urlInput = normalized
        tabs[activeIndex] = tabs[activeIndex].copy(url = normalized)
        webViewRef?.loadUrl(normalized)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Tab strip (isolated reading tabs, zero gateway auth/bridge)
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(tabs, key = { _, t -> t.id }) { idx, tab ->
                            FilterChip(
                                selected = idx == activeIndex,
                                onClick = {
                                    activeIndex = idx
                                    urlInput = tab.url
                                    webViewRef?.loadUrl(tab.url)
                                },
                                label = {
                                    Text(
                                        tab.title,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingIcon = if (tabs.size > 1) {
                                    {
                                        IconButton(
                                            onClick = {
                                                tabs.removeAt(idx)
                                                activeIndex = activeIndex.coerceIn(0, tabs.lastIndex)
                                            },
                                            modifier = Modifier.size(18.dp),
                                        ) {
                                            Icon(Icons.Default.Close, contentDescription = "Close Tab")
                                        }
                                    }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            val nextId = (tabs.maxOfOrNull { it.id } ?: 0L) + 1L
                            tabs.add(ReadingTab(nextId, "New Tab", "https://openclaw.ai/"))
                            activeIndex = tabs.lastIndex
                            urlInput = "https://openclaw.ai/"
                            webViewRef?.loadUrl("https://openclaw.ai/")
                        },
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "New Reading Tab")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    IconButton(
                        onClick = { webViewRef?.takeIf { it.canGoBack() }?.goBack() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    IconButton(
                        onClick = { webViewRef?.takeIf { it.canGoForward() }?.goForward() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Forward")
                    }
                    IconButton(
                        onClick = { webViewRef?.reload() },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Reload")
                    }
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Enter URL or search...") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { navigate(urlInput) }),
                    )
                    IconButton(
                        onClick = {
                            val wv = webViewRef ?: return@IconButton
                            if (wv.width > 0 && wv.height > 0) {
                                runCatching {
                                    val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                                    wv.draw(Canvas(bmp))
                                    val dir = File(context.filesDir, "snapshots").apply { mkdirs() }
                                    val out = File(dir, "browser-${System.currentTimeMillis()}.png")
                                    FileOutputStream(out).use { fos -> bmp.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                                    statusBanner = "Saved snapshot: ${out.name}"
                                }
                            }
                        },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Snapshot Page")
                    }
                }

                if (statusBanner != null) {
                    Text(
                        statusBanner.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }

        // Isolated WebView (no OpenClawAndroid JS bridge attached for security parity with Linux Reading Tabs)
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) {
                                urlInput = url
                                val title = view?.title?.take(20)?.ifBlank { url } ?: url
                                if (activeIndex in tabs.indices) {
                                    tabs[activeIndex] = tabs[activeIndex].copy(title = title, url = url)
                                }
                            }
                        }
                    }
                    loadUrl(activeTab.url)
                    webViewRef = this
                }
            },
            update = { wv -> webViewRef = wv },
        )
    }
}
