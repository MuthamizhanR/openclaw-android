package ai.openclaw.standalone.gateway

import android.content.Context
import android.system.Os
import ai.openclaw.standalone.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream

sealed class ExtractState {
    data object Idle : ExtractState()
    data class Extracting(val filesExtracted: Int, val currentFile: String) : ExtractState()
    data object Ready : ExtractState()
    data class Failed(val error: String) : ExtractState()
}

class RuntimeExtractor(private val context: Context) {

    private val _state = MutableStateFlow<ExtractState>(ExtractState.Idle)
    val state: StateFlow<ExtractState> = _state.asStateFlow()

    val runtimeDir: File get() = File(context.filesDir, "openclaw")
    val openClawEntry: File get() = File(runtimeDir, "node_modules/openclaw/openclaw.mjs")
    val cacertFile: File get() = File(context.filesDir, "etc/cacert.pem")
    private val versionMarker: File get() = File(runtimeDir, ".runtime-version")

    fun isRuntimeReady(): Boolean {
        return versionMarker.isFile &&
            versionMarker.readText().trim().startsWith(RUNTIME_VERSION) &&
            openClawEntry.isFile &&
            cacertFile.isFile
    }

    suspend fun ensureExtracted(): Result<File> = withContext(Dispatchers.IO) {
        try {
            extractCacert()
            if (isRuntimeReady()) {
                _state.value = ExtractState.Ready
                return@withContext Result.success(openClawEntry)
            }

            _state.value = ExtractState.Extracting(0, "Preparing OpenClaw runtime...")
            if (runtimeDir.exists()) {
                runtimeDir.deleteRecursively()
            }
            runtimeDir.mkdirs()

            val canonicalRoot = runtimeDir.canonicalPath + File.separator
            var count = 0

            context.assets.open("openclaw-runtime.tgz").use { raw ->
                BufferedInputStream(raw, 65536).use { buffered ->
                    GzipCompressorInputStream(buffered).use { gz ->
                        TarArchiveInputStream(gz).use { tar ->
                            var entry: TarArchiveEntry? = tar.nextEntry
                            while (entry != null) {
                                val outFile = File(runtimeDir, entry.name)
                                val canonicalOut = outFile.canonicalPath
                                if (!canonicalOut.startsWith(canonicalRoot) && canonicalOut != runtimeDir.canonicalPath) {
                                    throw SecurityException("Blocked unsafe tar path: ${entry.name}")
                                }

                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else if (entry.isSymbolicLink) {
                                    outFile.parentFile?.mkdirs()
                                    if (outFile.exists()) outFile.delete()
                                    runCatching { Os.symlink(entry.linkName, outFile.absolutePath) }
                                } else if (entry.isFile) {
                                    outFile.parentFile?.mkdirs()
                                    FileOutputStream(outFile).use { fos ->
                                        tar.copyTo(fos, 32768)
                                    }
                                    if ((entry.mode and 0x40) != 0) {
                                        outFile.setExecutable(true, false)
                                    }
                                }

                                count++
                                if (count % 150 == 0) {
                                    _state.value = ExtractState.Extracting(count, entry.name)
                                }
                                entry = tar.nextEntry
                            }
                        }
                    }
                }
            }

            if (!openClawEntry.isFile) {
                error("Extraction completed but openclaw.mjs was not found at ${openClawEntry.absolutePath}")
            }

            versionMarker.writeText(BuildConfig.VERSION_NAME)
            _state.value = ExtractState.Ready
            Result.success(openClawEntry)
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            _state.value = ExtractState.Failed(msg)
            Result.failure(t)
        }
    }

    private fun extractCacert() {
        cacertFile.parentFile?.mkdirs()
        if (!cacertFile.isFile || cacertFile.length() == 0L) {
            context.assets.open("cacert.pem").use { input ->
                FileOutputStream(cacertFile).use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    suspend fun clearRuntime() = withContext(Dispatchers.IO) {
        runtimeDir.deleteRecursively()
        _state.value = ExtractState.Idle
    }

    companion object {
        private const val RUNTIME_VERSION = "2026.12.6"
    }
}
