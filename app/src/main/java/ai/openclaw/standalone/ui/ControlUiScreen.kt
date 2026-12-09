package ai.openclaw.standalone.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import ai.openclaw.standalone.OpenClawApp
import ai.openclaw.standalone.gateway.GatewayState
import ai.openclaw.standalone.gateway.LocalGatewayService
import java.io.File
import java.io.FileOutputStream

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ControlUiScreen(
    onOpenGatewayLogs: () -> Unit,
) {
    val context = LocalContext.current
    val app = OpenClawApp.instance
    val gatewayState by app.localGatewayManager.state.collectAsState()
    val profiles by app.gatewayStore.profiles.collectAsState()
    val activeId by app.gatewayStore.activeGatewayId.collectAsState()
    val activeProfile = profiles.firstOrNull { it.id == activeId } ?: profiles.first()

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var currentUrl by remember { mutableStateOf(activeProfile.authenticatedControlUiUrl) }
    var snapshotNotice by remember { mutableStateOf<String?>(null) }
    var loadError by remember { mutableStateOf<String?>(null) }

    val canShowWebUi = !activeProfile.isLocal || gatewayState is GatewayState.Running

    Column(modifier = Modifier.fillMaxSize()) {
        // Slim Control UI toolbar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 2.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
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
                    onClick = {
                        loadError = null
                        webViewRef?.reload()
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = "Reload")
                }
                IconButton(
                    onClick = {
                        loadError = null
                        webViewRef?.loadUrl(activeProfile.authenticatedControlUiUrl)
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.Home, contentDescription = "Control UI Home")
                }
                Text(
                    text = snapshotNotice ?: "${activeProfile.name} • ${activeProfile.baseUrl}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp),
                )
                IconButton(
                    onClick = {
                        val wv = webViewRef ?: return@IconButton
                        if (wv.width > 0 && wv.height > 0) {
                            runCatching {
                                val bmp = Bitmap.createBitmap(wv.width, wv.height, Bitmap.Config.ARGB_8888)
                                wv.draw(Canvas(bmp))
                                val dir = File(context.filesDir, "snapshots").apply { mkdirs() }
                                val out = File(dir, "control-ui-${System.currentTimeMillis()}.png")
                                FileOutputStream(out).use { fos -> bmp.compress(Bitmap.CompressFormat.PNG, 100, fos) }
                                snapshotNotice = "Saved ${out.name}"
                            }.onFailure {
                                snapshotNotice = "Snapshot failed"
                            }
                        }
                    },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "PNG Snapshot")
                }
            }
        }

        if (!canShowWebUi) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (val st = gatewayState) {
                        is GatewayState.Extracting -> {
                            CircularProgressIndicator()
                            Text(
                                "Unpacking OpenClaw Runtime",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "${st.filesExtracted} files extracted\n${st.detail}",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        is GatewayState.Starting -> {
                            CircularProgressIndicator()
                            Text(
                                "Booting On-Device OpenClaw Gateway...",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                "Node.js v26 ARM64 + SQLite + 80+ plugins initializing on 127.0.0.1:${activeProfile.port}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedButton(onClick = onOpenGatewayLogs) {
                                Text("View Live Boot Logs")
                            }
                        }
                        is GatewayState.Error -> {
                            Text(
                                "Gateway Error",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                st.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { LocalGatewayService.restart(context) }) {
                                    Text("Retry Start")
                                }
                                OutlinedButton(onClick = onOpenGatewayLogs) {
                                    Text("Inspect Logs")
                                }
                            }
                        }
                        else -> {
                            Text(
                                "Local OpenClaw Gateway is Stopped",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Button(onClick = { LocalGatewayService.start(context) }) {
                                Text("Start On-Device Gateway")
                            }
                        }
                    }
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            settings.loadsImagesAutomatically = true
                            settings.blockNetworkImage = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

                            addJavascriptInterface(app.nodeBridge, "OpenClawAndroid")

                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: PermissionRequest?) {
                                    request?.grant(request.resources)
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank()) currentUrl = url
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        loadError = error?.description?.toString()
                                    }
                                }
                            }
                            loadUrl(activeProfile.authenticatedControlUiUrl)
                            webViewRef = this
                        }
                    },
                    update = { wv ->
                        webViewRef = wv
                    },
                )

                if (loadError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .padding(12.dp),
                        shape = MaterialTheme.shapes.medium,
                        tonalElevation = 4.dp,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Connection note: $loadError",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.size(8.dp))
                            Button(onClick = {
                                loadError = null
                                webViewRef?.loadUrl(activeProfile.authenticatedControlUiUrl)
                            }) {
                                Text("Reload")
                            }
                        }
                    }
                }
            }
        }
    }
}
