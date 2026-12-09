package ai.openclaw.standalone

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import ai.openclaw.standalone.gateway.LocalGatewayService
import ai.openclaw.standalone.ui.OpenClawShell
import ai.openclaw.standalone.ui.theme.OpenClawTheme

class MainActivity : ComponentActivity() {

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        handleIncomingIntent(intent)

        val app = OpenClawApp.instance
        if (app.gatewayStore.activeProfile().isLocal) {
            LocalGatewayService.start(this)
        }

        requestInitialPermissions()

        setContent {
            val systemDark = isSystemInDarkTheme()
            var darkTheme by rememberSaveable { mutableStateOf(systemDark) }

            OpenClawTheme(darkTheme = darkTheme) {
                OpenClawShell(
                    darkTheme = darkTheme,
                    onToggleTheme = { darkTheme = !darkTheme },
                    onRequestPermissions = { requestCompanionPermissions() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun requestInitialPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
        }
    }

    private fun requestCompanionPermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }.toTypedArray()
        permissionLauncher.launch(perms)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val app = OpenClawApp.instance
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!shared.isNullOrBlank()) {
                    app.pendingSharedText.value = shared
                }
            }
            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return
                if (uri.scheme == "openclaw") {
                    val host = uri.host.orEmpty()
                    val name = uri.getQueryParameter("name").orEmpty()
                    val cliCmd = when (host) {
                        "plugins" -> if (name.isNotBlank()) "openclaw plugins install $name" else "openclaw plugins list"
                        "skills" -> if (name.isNotBlank()) "openclaw skills install $name" else "openclaw skills list"
                        else -> "openclaw status"
                    }
                    app.pendingDeepLinkCommand.value = cliCmd
                }
            }
        }
    }
}
