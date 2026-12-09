package ai.openclaw.standalone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import ai.openclaw.standalone.OpenClawApp
import ai.openclaw.standalone.gateway.GatewayState

enum class OpenClawTab(val label: String, val icon: ImageVector) {
    ControlUi("OpenClaw", Icons.Default.Dashboard),
    Browser("Browser", Icons.Default.Language),
    Terminal("CLI", Icons.Default.Terminal),
    Gateway("Gateway", Icons.Default.Dns),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenClawShell(
    darkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onRequestPermissions: () -> Unit,
) {
    val app = OpenClawApp.instance
    val gatewayState by app.localGatewayManager.state.collectAsState()
    val pendingDeepLink by app.pendingDeepLinkCommand.collectAsState()

    var activeTab by rememberSaveable { mutableStateOf(OpenClawTab.ControlUi) }

    LaunchedEffect(pendingDeepLink) {
        if (!pendingDeepLink.isNullOrBlank()) {
            activeTab = OpenClawTab.Terminal
        }
    }

    val isWideScreen = LocalConfiguration.current.screenWidthDp >= 720

    val statusDotColor = when (gatewayState) {
        is GatewayState.Running -> MaterialTheme.colorScheme.tertiary
        is GatewayState.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.secondary
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            "OpenClaw",
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Surface(
                            color = statusDotColor.copy(alpha = 0.18f),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Text(
                                text = when (gatewayState) {
                                    is GatewayState.Running -> "LOCAL ONLINE"
                                    is GatewayState.Starting -> "BOOTING"
                                    is GatewayState.Extracting -> "UNPACKING"
                                    is GatewayState.Error -> "ERROR"
                                    is GatewayState.Stopped -> "STOPPED"
                                },
                                color = statusDotColor,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onToggleTheme) {
                        Icon(
                            imageVector = if (darkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = "Toggle Light/Dark Theme",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
        bottomBar = {
            if (!isWideScreen) {
                NavigationBar {
                    OpenClawTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (isWideScreen) {
                NavigationRail(modifier = Modifier.fillMaxHeight()) {
                    OpenClawTab.entries.forEach { tab ->
                        NavigationRailItem(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }

            // Keep ControlUiScreen permanently mounted so switching tabs NEVER destroys or reloads the live WebView/WebSocket session.
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .zIndex(if (activeTab == OpenClawTab.ControlUi) 1f else 0f)
                        .alpha(if (activeTab == OpenClawTab.ControlUi) 1f else 0f),
                ) {
                    ControlUiScreen(
                        onOpenGatewayLogs = { activeTab = OpenClawTab.Gateway },
                    )
                }

                if (activeTab != OpenClawTab.ControlUi) {
                    Surface(
                        color = MaterialTheme.colorScheme.background,
                        modifier = Modifier
                            .fillMaxSize()
                            .zIndex(2f),
                    ) {
                        when (activeTab) {
                            OpenClawTab.Browser -> BrowserTabsScreen()
                            OpenClawTab.Terminal -> TerminalScreen()
                            OpenClawTab.Gateway -> GatewayControlScreen(
                                onRequestPermissions = onRequestPermissions,
                            )
                            OpenClawTab.ControlUi -> Unit
                        }
                    }
                }
            }
        }
    }
}
