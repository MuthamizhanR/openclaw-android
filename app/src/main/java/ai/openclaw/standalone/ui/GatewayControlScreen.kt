package ai.openclaw.standalone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ai.openclaw.standalone.OpenClawApp
import ai.openclaw.standalone.gateway.GatewayState
import ai.openclaw.standalone.gateway.LocalGatewayService
import ai.openclaw.standalone.node.DeviceTelemetry
import kotlinx.coroutines.launch

@Composable
fun GatewayControlScreen(
    onRequestPermissions: () -> Unit,
) {
    val context = LocalContext.current
    val app = OpenClawApp.instance
    val scope = rememberCoroutineScope()

    val gatewayState by app.localGatewayManager.state.collectAsState()
    val logs by app.localGatewayManager.logs.collectAsState()
    val localConfig by app.gatewayStore.localConfig.collectAsState()
    val profiles by app.gatewayStore.profiles.collectAsState()
    val activeId by app.gatewayStore.activeGatewayId.collectAsState()
    val discovered by app.gatewayDiscovery.discovered.collectAsState()
    val scanning by app.gatewayDiscovery.scanning.collectAsState()

    val telemetry = remember { DeviceTelemetry(context).collectJson() }
    var showAddRemoteDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. On-Device Gateway Control Card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "On-Device OpenClaw Gateway (ARM64)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val statusLabel = when (val st = gatewayState) {
                        is GatewayState.Stopped -> "Stopped"
                        is GatewayState.Extracting -> "Extracting runtime (${st.filesExtracted} files)..."
                        is GatewayState.Starting -> "Booting Node.js v26 + OpenClaw..."
                        is GatewayState.Running -> "ONLINE • http://127.0.0.1:${st.port}"
                        is GatewayState.Error -> "ERROR: ${st.message}"
                    }
                    Text(
                        statusLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = when (gatewayState) {
                            is GatewayState.Running -> MaterialTheme.colorScheme.tertiary
                            is GatewayState.Error -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(onClick = { LocalGatewayService.start(context) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.padding(2.dp))
                            Text("Start")
                        }
                        OutlinedButton(onClick = { LocalGatewayService.restart(context) }) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.padding(2.dp))
                            Text("Restart")
                        }
                        OutlinedButton(onClick = { LocalGatewayService.stop(context) }) {
                            Icon(Icons.Default.Stop, contentDescription = null)
                            Spacer(Modifier.padding(2.dp))
                            Text("Stop")
                        }
                    }

                    HorizontalDivider()

                    ToggleRow(
                        title = "Keep Device Awake (WakeLock)",
                        subtitle = "Prevent Android Doze from pausing background channels & cron",
                        checked = localConfig.keepAwake,
                        onCheckedChange = { checked ->
                            app.gatewayStore.updateLocalConfig { it.copy(keepAwake = checked) }
                            LocalGatewayService.syncWakeLock(context)
                        },
                    )
                    ToggleRow(
                        title = "Start Gateway at Boot",
                        subtitle = "Launch foreground service automatically after reboot",
                        checked = localConfig.autoStartOnBoot,
                        onCheckedChange = { checked ->
                            app.gatewayStore.updateLocalConfig { it.copy(autoStartOnBoot = checked) }
                        },
                    )
                    ToggleRow(
                        title = "Expose Gateway on LAN",
                        subtitle = if (localConfig.bindMode == "lan") "Bound to 0.0.0.0:${localConfig.port} (restart to apply)" else "Loopback only (127.0.0.1:${localConfig.port})",
                        checked = localConfig.bindMode == "lan",
                        onCheckedChange = { lan ->
                            app.gatewayStore.updateLocalConfig { it.copy(bindMode = if (lan) "lan" else "loopback") }
                        },
                    )
                }
            }
        }

        // 2. Multi-Gateway Manager + mDNS Discovery
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Gateways & mDNS Discovery",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row {
                            IconButton(
                                onClick = {
                                    if (scanning) app.gatewayDiscovery.stopDiscovery()
                                    else app.gatewayDiscovery.startDiscovery()
                                },
                            ) {
                                Icon(Icons.Default.WifiFind, contentDescription = "Scan LAN")
                            }
                            IconButton(onClick = { showAddRemoteDialog = true }) {
                                Icon(Icons.Default.Add, contentDescription = "Add Remote Gateway")
                            }
                        }
                    }

                    profiles.forEach { profile ->
                        val isActive = profile.id == activeId
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    profile.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                )
                                Text(
                                    profile.baseUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isActive) {
                                Text(
                                    "ACTIVE",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                )
                            } else {
                                TextButton(onClick = { app.gatewayStore.setActiveGateway(profile.id) }) {
                                    Text("Switch")
                                }
                            }
                            if (!profile.isLocal) {
                                IconButton(onClick = { app.gatewayStore.removeRemote(profile.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remove")
                                }
                            }
                        }
                    }

                    if (discovered.isNotEmpty()) {
                        HorizontalDivider()
                        Text("Discovered on LAN (Bonjour/mDNS):", style = MaterialTheme.typography.labelMedium)
                        discovered.forEach { d ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("${d.serviceName} (${d.host}:${d.port})", style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = {
                                    val saved = app.gatewayStore.upsertRemote(
                                        name = d.serviceName,
                                        host = d.host,
                                        port = d.port,
                                        tls = false,
                                        token = "",
                                    )
                                    app.gatewayStore.setActiveGateway(saved.id)
                                }) {
                                    Text("Connect")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Android Companion Node Capabilities & Device Telemetry
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Android Companion Node",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        OutlinedButton(onClick = onRequestPermissions) {
                            Text("Permissions")
                        }
                    }
                    Text(
                        telemetry.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ToggleRow(
                        title = "Voice & TTS Bridge",
                        subtitle = "Allow Control UI to speak replies & capture dictation",
                        checked = localConfig.enableVoiceNode,
                        onCheckedChange = { v -> app.gatewayStore.updateLocalConfig { it.copy(enableVoiceNode = v) } },
                    )
                    ToggleRow(
                        title = "Location Node",
                        subtitle = "Allow OpenClaw agents to query device coordinates",
                        checked = localConfig.enableLocationNode,
                        onCheckedChange = { v -> app.gatewayStore.updateLocalConfig { it.copy(enableLocationNode = v) } },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            scope.launch { app.localGatewayManager.resetGatewayData() }
                        }) {
                            Text("Reset ~/.openclaw")
                        }
                    }
                }
            }
        }

        // 4. Live Gateway Logs
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Live Gateway Logs (${logs.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { app.localGatewayManager.clearLogs() }) {
                    Text("Clear")
                }
            }
        }

        items(logs.takeLast(120).reversed()) { line ->
            Text(
                text = line,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = if (line.contains("error", ignoreCase = true)) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }

        item { Spacer(Modifier.height(48.dp)) }
    }

    if (showAddRemoteDialog) {
        AddRemoteGatewayDialog(
            onDismiss = { showAddRemoteDialog = false },
            onSave = { name, host, port, tls, token ->
                val saved = app.gatewayStore.upsertRemote(name, host, port, tls, token)
                app.gatewayStore.setActiveGateway(saved.id)
                showAddRemoteDialog = false
            },
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun AddRemoteGatewayDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, Int, Boolean, String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("18789") }
    var token by remember { mutableStateOf("") }
    var tls by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Remote OpenClaw Gateway") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host / IP / Tailscale") }, singleLine = true)
                OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port") }, singleLine = true)
                OutlinedTextField(value = token, onValueChange = { token = it }, label = { Text("Gateway Token") }, singleLine = true)
                ToggleRow(title = "Use TLS (HTTPS/WSS)", subtitle = "Enable for reverse-proxied remote Gateways", checked = tls, onCheckedChange = { tls = it })
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = port.toIntOrNull() ?: 18789
                    if (host.isNotBlank()) onSave(name, host, p, tls, token)
                },
            ) {
                Text("Save & Switch")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
