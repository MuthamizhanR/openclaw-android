package ai.openclaw.standalone.gateway

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.UUID

@Serializable
data class GatewayProfile(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val tls: Boolean = false,
    val token: String = "",
    val tlsFingerprintSha256: String = "",
    val isLocal: Boolean = false,
) {
    val baseUrl: String
        get() = "${if (tls) "https" else "http"}://$host:$port"

    val wsUrl: String
        get() = "${if (tls) "wss" else "ws"}://$host:$port"

    val authenticatedControlUiUrl: String
        get() = if (token.isNotBlank()) "$baseUrl/?token=$token" else baseUrl
}

@Serializable
data class LocalGatewayConfig(
    val port: Int = 18789,
    val bindMode: String = "loopback",
    val keepAwake: Boolean = true,
    val autoStartOnBoot: Boolean = false,
    val enableCameraNode: Boolean = true,
    val enableVoiceNode: Boolean = true,
    val enableLocationNode: Boolean = true,
)

class GatewayStore(context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefs: SharedPreferences = createSecurePrefs(context)

    val localToken: String = getOrCreateLocalToken()

    private val _localConfig = MutableStateFlow(loadLocalConfig())
    val localConfig: StateFlow<LocalGatewayConfig> = _localConfig.asStateFlow()

    private val _profiles = MutableStateFlow(loadProfiles())
    val profiles: StateFlow<List<GatewayProfile>> = _profiles.asStateFlow()

    private val _activeGatewayId = MutableStateFlow(prefs.getString(KEY_ACTIVE_ID, LOCAL_ID) ?: LOCAL_ID)
    val activeGatewayId: StateFlow<String> = _activeGatewayId.asStateFlow()

    fun activeProfile(): GatewayProfile {
        val current = _profiles.value
        return current.firstOrNull { it.id == _activeGatewayId.value } ?: current.first()
    }

    fun localProfile(): GatewayProfile {
        val cfg = _localConfig.value
        return GatewayProfile(
            id = LOCAL_ID,
            name = "On-Device Gateway (Android)",
            host = "127.0.0.1",
            port = cfg.port,
            tls = false,
            token = localToken,
            isLocal = true,
        )
    }

    @Synchronized
    fun updateLocalConfig(transform: (LocalGatewayConfig) -> LocalGatewayConfig) {
        val updated = transform(_localConfig.value)
        _localConfig.value = updated
        prefs.edit().putString(KEY_LOCAL_CONFIG, json.encodeToString(updated)).apply()
        refreshProfiles()
    }

    @Synchronized
    fun upsertRemote(
        name: String,
        host: String,
        port: Int,
        tls: Boolean,
        token: String,
        tlsFingerprintSha256: String = "",
        existingId: String? = null,
    ): GatewayProfile {
        val remotes = loadRemoteProfiles().toMutableList()
        val id = existingId ?: UUID.randomUUID().toString()
        val profile = GatewayProfile(
            id = id,
            name = name.ifBlank { "$host:$port" },
            host = host.trim(),
            port = port,
            tls = tls,
            token = token.trim(),
            tlsFingerprintSha256 = tlsFingerprintSha256.trim(),
            isLocal = false,
        )
        val idx = remotes.indexOfFirst { it.id == id }
        if (idx >= 0) remotes[idx] = profile else remotes.add(profile)
        saveRemoteProfiles(remotes)
        refreshProfiles()
        return profile
    }

    @Synchronized
    fun removeRemote(id: String) {
        if (id == LOCAL_ID) return
        val remotes = loadRemoteProfiles().filterNot { it.id == id }
        saveRemoteProfiles(remotes)
        if (_activeGatewayId.value == id) {
            setActiveGateway(LOCAL_ID)
        }
        refreshProfiles()
    }

    @Synchronized
    fun setActiveGateway(id: String) {
        val target = if (_profiles.value.any { it.id == id }) id else LOCAL_ID
        _activeGatewayId.value = target
        prefs.edit().putString(KEY_ACTIVE_ID, target).apply()
    }

    private fun refreshProfiles() {
        _profiles.value = loadProfiles()
    }

    private fun loadProfiles(): List<GatewayProfile> {
        return listOf(localProfile()) + loadRemoteProfiles()
    }

    private fun loadRemoteProfiles(): List<GatewayProfile> {
        val raw = prefs.getString(KEY_REMOTES, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<GatewayProfile>>(raw) }.getOrDefault(emptyList())
    }

    private fun saveRemoteProfiles(remotes: List<GatewayProfile>) {
        prefs.edit().putString(KEY_REMOTES, json.encodeToString(remotes)).apply()
    }

    private fun loadLocalConfig(): LocalGatewayConfig {
        val raw = prefs.getString(KEY_LOCAL_CONFIG, null) ?: return LocalGatewayConfig()
        return runCatching { json.decodeFromString<LocalGatewayConfig>(raw) }.getOrDefault(LocalGatewayConfig())
    }

    private fun getOrCreateLocalToken(): String {
        val existing = prefs.getString(KEY_LOCAL_TOKEN, null)
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        prefs.edit().putString(KEY_LOCAL_TOKEN, token).apply()
        return token
    }

    private fun createSecurePrefs(context: Context): SharedPreferences {
        return runCatching {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            context.getSharedPreferences(PREFS_NAME + "_fallback", Context.MODE_PRIVATE)
        }
    }

    companion object {
        const val LOCAL_ID = "local"
        private const val PREFS_NAME = "openclaw_standalone_secure_prefs"
        private const val KEY_LOCAL_TOKEN = "local_gateway_token"
        private const val KEY_LOCAL_CONFIG = "local_gateway_config"
        private const val KEY_REMOTES = "remote_gateway_profiles"
        private const val KEY_ACTIVE_ID = "active_gateway_id"
    }
}
