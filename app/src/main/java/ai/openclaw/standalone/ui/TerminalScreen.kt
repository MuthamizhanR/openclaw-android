package ai.openclaw.standalone.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import ai.openclaw.standalone.OpenClawApp
import kotlinx.coroutines.launch

@Composable
fun TerminalScreen() {
    val app = OpenClawApp.instance
    val scope = rememberCoroutineScope()
    val pendingDeepLink by app.pendingDeepLinkCommand.collectAsState()

    val outputLines = remember {
        mutableStateListOf(
            "OpenClaw Standalone Android CLI (Node.js v26 ARM64)",
            "Type 'openclaw <subcommand>', 'node -v', or any shell command.",
            "---",
        )
    }
    var commandInput by remember { mutableStateOf("") }
    var isRunning by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val quickCommands = listOf(
        "openclaw --version",
        "openclaw status",
        "openclaw doctor",
        "openclaw channels status",
        "openclaw plugins list",
        "openclaw cron list",
        "node -v",
    )

    fun execute(cmd: String) {
        val trimmed = cmd.trim()
        if (trimmed.isEmpty() || isRunning) return
        commandInput = ""
        isRunning = true
        outputLines.add("$ $trimmed")
        scope.launch {
            val code = app.localGatewayManager.runCliCommand(trimmed) { line ->
                scope.launch {
                    outputLines.add(line)
                    if (outputLines.size > 600) {
                        outputLines.removeAt(0)
                    }
                    listState.scrollToItem((outputLines.size - 1).coerceAtLeast(0))
                }
            }
            outputLines.add("[exit $code]")
            isRunning = false
            listState.scrollToItem((outputLines.size - 1).coerceAtLeast(0))
        }
    }

    LaunchedEffect(pendingDeepLink) {
        val cmd = pendingDeepLink
        if (!cmd.isNullOrBlank()) {
            app.pendingDeepLinkCommand.value = null
            execute(cmd)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Quick CLI command chips
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(quickCommands) { cmd ->
                        AssistChip(
                            onClick = { execute(cmd) },
                            label = { Text(cmd, style = MaterialTheme.typography.labelSmall) },
                            enabled = !isRunning,
                        )
                    }
                }
                IconButton(onClick = { outputLines.clear() }) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Clear Output")
                }
            }
        }

        // Monospace output console
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(outputLines) { line ->
                Text(
                    text = line,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = when {
                        line.startsWith("$ ") -> MaterialTheme.colorScheme.primary
                        line.startsWith("[error]") -> MaterialTheme.colorScheme.error
                        line.startsWith("[exit ") -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onBackground
                    },
                )
            }
        }

        // Command input bar
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 4.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = commandInput,
                    onValueChange = { commandInput = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !isRunning,
                    placeholder = { Text(if (isRunning) "Running..." else "openclaw status") },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { execute(commandInput) }),
                )
                IconButton(
                    onClick = { execute(commandInput) },
                    enabled = !isRunning && commandInput.isNotBlank(),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Run Command")
                }
            }
        }
    }
}
