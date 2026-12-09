package ai.openclaw.standalone.gateway

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

sealed class GatewayState {
    data object Stopped : GatewayState()
    data class Extracting(val filesExtracted: Int, val detail: String) : GatewayState()
    data object Starting : GatewayState()
    data class Running(val port: Int, val startedAtMs: Long) : GatewayState()
    data class Error(val message: String) : GatewayState()
}

class LocalGatewayManager(
    private val context: Context,
    private val store: GatewayStore,
    private val extractor: RuntimeExtractor,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<GatewayState>(GatewayState.Stopped)
    val state: StateFlow<GatewayState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val logLock = Any()
    private val logBuffer = ArrayDeque<String>(MAX_LOG_LINES)

    @Volatile
    private var process: Process? = null
    private var startJob: Job? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    val nodeBinary: File
        get() = File(context.applicationInfo.nativeLibraryDir, "libnode_bin.so")

    val homeDir: File
        get() = File(context.filesDir, "home").apply { mkdirs() }

    val tmpDir: File
        get() = File(context.cacheDir, "tmp").apply { mkdirs() }

    val preloadFile: File
        get() = File(context.filesDir, "etc/android-preload.cjs")

    private fun ensureAndroidPreload(): File {
        val file = preloadFile
        file.parentFile?.mkdirs()
        // Provide deterministic Linux boot_id and pid-ns inode when Android SELinux blocks /proc reads.
        val script = """
            const fs = require("node:fs");
            const os = require("node:os");
            const BOOT_ID = "8d958ad7-e763-46b6-82ae-531e6fe9bb99";
            const origReadFileSync = fs.readFileSync;
            fs.readFileSync = function (p, ...args) {
              if (typeof p === "string" && p === "/proc/sys/kernel/random/boot_id") {
                try {
                  return origReadFileSync.call(this, p, ...args);
                } catch {
                  const wantStr = typeof args[0] === "string" || (args[0] && typeof args[0] === "object" && args[0].encoding);
                  return wantStr ? BOOT_ID + "\n" : Buffer.from(BOOT_ID + "\n");
                }
              }
              return origReadFileSync.call(this, p, ...args);
            };
            const origReadlinkSync = fs.readlinkSync;
            fs.readlinkSync = function (p, ...args) {
              if (typeof p === "string" && p === "/proc/self/ns/pid") {
                try {
                  return origReadlinkSync.call(this, p, ...args);
                } catch {
                  return "pid:[4026531836]";
                }
              }
              return origReadlinkSync.call(this, p, ...args);
            };
            const origHostname = os.hostname;
            os.hostname = function () {
              try {
                const h = origHostname.call(this);
                return h && h !== "localhost" ? h : "openclaw-android";
              } catch {
                return "openclaw-android";
              }
            };
        """.trimIndent()
        runCatching { file.writeText(script) }
        return file
    }

    fun buildEnvironment(): Map<String, String> {
        val nativeDir = context.applicationInfo.nativeLibraryDir
        val binDir = File(context.filesDir, "bin").apply { mkdirs() }
        val preload = ensureAndroidPreload()
        val cfg = store.localConfig.value
        return mapOf(
            "LD_LIBRARY_PATH" to nativeDir,
            "OPENSSL_CONF" to "/dev/null",
            "SSL_CERT_FILE" to extractor.cacertFile.absolutePath,
            "NODE_EXTRA_CA_CERTS" to extractor.cacertFile.absolutePath,
            "NODE_OPTIONS" to "--require ${preload.absolutePath}",
            "HOME" to homeDir.absolutePath,
            "TMPDIR" to tmpDir.absolutePath,
            "TEMP" to tmpDir.absolutePath,
            "OPENCLAW_GATEWAY_TOKEN" to store.localToken,
            "OPENCLAW_GATEWAY_PORT" to cfg.port.toString(),
            "NO_COLOR" to "1",
            "TERM" to "xterm-256color",
            "PATH" to "${binDir.absolutePath}:$nativeDir:/system/bin:/system/xbin",
        )
    }

    fun start() {
        if (_state.value is GatewayState.Running || _state.value is GatewayState.Starting || _state.value is GatewayState.Extracting) {
            return
        }
        startJob?.cancel()
        startJob = scope.launch {
            startInternal()
        }
    }

    fun stop() {
        startJob?.cancel()
        startJob = null
        val p = process
        process = null
        if (p != null) {
            appendLog("[android] Stopping OpenClaw Gateway...")
            runCatching { p.destroy() }
            runCatching {
                if (!p.waitFor(3, TimeUnit.SECONDS)) {
                    p.destroyForcibly()
                }
            }
        }
        _state.value = GatewayState.Stopped
    }

    fun restart() {
        scope.launch {
            stop()
            delay(500)
            startInternal()
        }
    }

    fun clearLogs() {
        synchronized(logLock) {
            logBuffer.clear()
            _logs.value = emptyList()
        }
    }

    suspend fun resetGatewayData() = withContext(Dispatchers.IO) {
        stop()
        File(homeDir, ".openclaw").deleteRecursively()
        appendLog("[android] Cleared ~/.openclaw state directory.")
    }

    private suspend fun startInternal() {
        val node = nodeBinary
        if (!node.isFile) {
            val err = "Embedded Node.js binary not found at ${node.absolutePath}"
            appendLog("[error] $err")
            _state.value = GatewayState.Error(err)
            return
        }

        val extractMonitor = scope.launch {
            extractor.state.collect { st ->
                if (st is ExtractState.Extracting) {
                    _state.value = GatewayState.Extracting(st.filesExtracted, st.currentFile)
                }
            }
        }

        val entryResult = extractor.ensureExtracted()
        extractMonitor.cancel()

        val entry = entryResult.getOrElse { err ->
            val msg = "Runtime extract failed: ${err.message}"
            appendLog("[error] $msg")
            _state.value = GatewayState.Error(msg)
            return
        }

        val cfg = store.localConfig.value
        ensureOpenClawConfig(cfg.bindMode)
        clearStaleLocks()
        _state.value = GatewayState.Starting
        appendLog("[android] Booting OpenClaw Gateway on ${cfg.bindMode}:${cfg.port} (Node ARM64)...")

        val cmd = listOf(
            node.absolutePath,
            entry.absolutePath,
            "gateway",
            "run",
            "--port", cfg.port.toString(),
            "--bind", cfg.bindMode,
            "--allow-unconfigured",
            "--token", store.localToken,
            "--force",
        )

        val pb = ProcessBuilder(cmd)
            .directory(homeDir)
            .redirectErrorStream(true)
        pb.environment().apply {
            clear()
            putAll(buildEnvironment())
        }

        val proc = try {
            pb.start()
        } catch (t: Throwable) {
            val msg = "Failed to spawn Node.js: ${t.message}"
            appendLog("[error] $msg")
            _state.value = GatewayState.Error(msg)
            return
        }
        process = proc

        // Stream logs continuously
        scope.launch {
            runCatching {
                BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        appendLog(line)
                        line = reader.readLine()
                    }
                }
            }
            val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
            if (process === proc) {
                process = null
                appendLog("[android] Gateway process exited (code=$exitCode)")
                if (_state.value !is GatewayState.Stopped) {
                    val lastErr = synchronized(logLock) {
                        logBuffer.lastOrNull { line ->
                            !line.startsWith("[android]") &&
                                (line.contains("error", ignoreCase = true) ||
                                    line.contains("failed", ignoreCase = true) ||
                                    line.contains("refusing", ignoreCase = true) ||
                                    line.contains("cannot", ignoreCase = true) ||
                                    line.contains("bind", ignoreCase = true))
                        } ?: logBuffer.lastOrNull { !it.startsWith("[android]") && it.isNotBlank() }
                    }
                    if (cfg.bindMode != "loopback") {
                        appendLog("[android] Non-loopback bind failed; falling back to loopback (127.0.0.1)...")
                        store.updateLocalConfig { it.copy(bindMode = "loopback") }
                        delay(500)
                        startInternal()
                    } else {
                        val detail = if (!lastErr.isNullOrBlank()) "code=$exitCode: $lastErr" else "code=$exitCode"
                        _state.value = GatewayState.Error("Gateway exited ($detail)")
                    }
                }
            }
        }

        // Probe HTTP readiness up to 90 seconds (first boot builds SQLite schema + 80 plugins)
        val startedAt = System.currentTimeMillis()
        val deadline = startedAt + 90_000L
        val probeUrl = "http://127.0.0.1:${cfg.port}/"
        while (System.currentTimeMillis() < deadline && process === proc && proc.isAlive) {
            if (probeHttp(probeUrl)) {
                appendLog("[android] OpenClaw Gateway ONLINE at $probeUrl")
                _state.value = GatewayState.Running(cfg.port, System.currentTimeMillis())
                return
            }
            delay(800)
        }

        if (process === proc && proc.isAlive) {
            // Still alive after 90s; mark running so user can view UI/logs
            appendLog("[android] Gateway process alive; opening Control UI at $probeUrl")
            _state.value = GatewayState.Running(cfg.port, System.currentTimeMillis())
        } else if (_state.value is GatewayState.Starting) {
            _state.value = GatewayState.Error("Gateway failed to become ready. Check logs.")
        }
    }

    private fun probeHttp(url: String): Boolean {
        return runCatching {
            val req = Request.Builder().url(url).get().build()
            httpClient.newCall(req).execute().use { resp ->
                resp.code in 100..599
            }
        }.getOrDefault(false)
    }

    suspend fun runCliCommand(rawCommand: String, onLine: (String) -> Unit): Int = withContext(Dispatchers.IO) {
        val trimmed = rawCommand.trim()
        if (trimmed.isEmpty()) return@withContext 0

        val entryResult = extractor.ensureExtracted()
        val entry = entryResult.getOrElse {
            onLine("[error] Runtime not ready: ${it.message}")
            return@withContext 1
        }

        val cmd: List<String> = when {
            trimmed == "openclaw" || trimmed.startsWith("openclaw ") -> {
                val rest = trimmed.removePrefix("openclaw").trim()
                val args = if (rest.isEmpty()) emptyList() else splitShellArgs(rest)
                listOf(nodeBinary.absolutePath, entry.absolutePath) + args
            }
            trimmed == "node" || trimmed.startsWith("node ") -> {
                val rest = trimmed.removePrefix("node").trim()
                val args = if (rest.isEmpty()) listOf("-v") else splitShellArgs(rest)
                listOf(nodeBinary.absolutePath) + args
            }
            else -> {
                listOf("/system/bin/sh", "-c", trimmed)
            }
        }

        val pb = ProcessBuilder(cmd)
            .directory(homeDir)
            .redirectErrorStream(true)
        pb.environment().apply {
            clear()
            putAll(buildEnvironment())
        }

        try {
            val proc = pb.start()
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                var line = reader.readLine()
                while (line != null && isActive) {
                    onLine(line)
                    line = reader.readLine()
                }
            }
            proc.waitFor()
        } catch (t: Throwable) {
            onLine("[error] ${t.message}")
            1
        }
    }

    private fun splitShellArgs(input: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when {
                quote != null -> {
                    if (c == quote) {
                        quote = null
                    } else if (c == '\\' && quote == '"' && i + 1 < input.length) {
                        i++
                        current.append(input[i])
                    } else {
                        current.append(c)
                    }
                }
                c == '\'' || c == '"' -> quote = c
                c.isWhitespace() -> {
                    if (current.isNotEmpty()) {
                        result.add(current.toString())
                        current.setLength(0)
                    }
                }
                else -> current.append(c)
            }
            i++
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }

    private fun ensureOpenClawConfig(bindMode: String) {
        val stateDir = File(homeDir, ".openclaw").apply { mkdirs() }
        val configFile = File(stateDir, "openclaw.json")
        if (!configFile.exists() || configFile.length() == 0L) {
            val defaultConfig = """
                {
                  "gateway": {
                    "mode": "local",
                    "bind": "$bindMode",
                    "controlUi": {
                      "dangerouslyAllowHostHeaderOriginFallback": true
                    }
                  }
                }
            """.trimIndent()
            runCatching { configFile.writeText(defaultConfig) }
        }
    }

    private fun clearStaleLocks() {
        runCatching {
            // Android process restarts/updates leave stale PID lockfiles that OpenClaw refuses to break
            // when /proc inspection is restricted by SELinux.
            File(homeDir, ".openclaw/tmp").deleteRecursively()
            tmpDir.listFiles()?.forEach { f ->
                if (f.name.startsWith("openclaw") || f.name.endsWith(".lock")) {
                    f.deleteRecursively()
                }
            }
            File(homeDir, ".openclaw/state").listFiles()?.forEach { f ->
                if (f.name.endsWith(".lock")) {
                    f.delete()
                }
            }
        }
    }

    private fun appendLog(line: String) {
        android.util.Log.i("OpenClawGateway", line)
        synchronized(logLock) {
            if (logBuffer.size >= MAX_LOG_LINES) {
                logBuffer.removeFirst()
            }
            logBuffer.addLast(line)
            _logs.value = logBuffer.toList()
        }
    }

    companion object {
        private const val MAX_LOG_LINES = 400
    }
}
