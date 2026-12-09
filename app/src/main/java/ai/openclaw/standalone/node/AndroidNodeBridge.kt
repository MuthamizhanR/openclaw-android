package ai.openclaw.standalone.node

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.webkit.JavascriptInterface
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ai.openclaw.standalone.gateway.GatewayState
import ai.openclaw.standalone.gateway.GatewayStore
import ai.openclaw.standalone.gateway.LocalGatewayManager
import ai.openclaw.standalone.gateway.LocalGatewayService
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

class AndroidNodeBridge(
    private val context: Context,
    private val store: GatewayStore,
    private val gatewayManager: LocalGatewayManager,
) {
    private val telemetry = DeviceTelemetry(context)
    private val notifCounter = AtomicInteger(20000)

    @Volatile
    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    init {
        runCatching {
            tts = TextToSpeech(context) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.getDefault()
                    ttsReady = true
                }
            }
        }
    }

    @JavascriptInterface
    fun getDeviceTelemetryJson(): String = telemetry.collectJson().toString()

    @JavascriptInterface
    fun getInstalledAppsJson(): String = telemetry.getLauncherAppsJson().toString()

    @JavascriptInterface
    fun getGatewayToken(): String = store.activeProfile().token

    @JavascriptInterface
    fun getGatewayStatusJson(): String {
        val st = gatewayManager.state.value
        val active = store.activeProfile()
        return buildJsonObject {
            put("activeGatewayId", active.id)
            put("activeBaseUrl", active.baseUrl)
            put("isLocal", active.isLocal)
            put(
                "localState",
                when (st) {
                    is GatewayState.Stopped -> "stopped"
                    is GatewayState.Extracting -> "extracting"
                    is GatewayState.Starting -> "starting"
                    is GatewayState.Running -> "running"
                    is GatewayState.Error -> "error"
                },
            )
            if (st is GatewayState.Running) {
                put("localPort", st.port)
                put("startedAtMs", st.startedAtMs)
            }
        }.toString()
    }

    @SuppressLint("MissingPermission")
    @JavascriptInterface
    fun getLocationJson(): String {
        if (!store.localConfig.value.enableLocationNode) {
            return buildJsonObject { put("error", "disabled_by_user") }.toString()
        }
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) {
            return buildJsonObject { put("error", "permission_denied") }.toString()
        }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return buildJsonObject { put("error", "unavailable") }.toString()

        val providers = lm.getProviders(true)
        var best: Location? = null
        for (p in providers) {
            val loc = runCatching { lm.getLastKnownLocation(p) }.getOrNull() ?: continue
            if (best == null || loc.accuracy < best.accuracy) {
                best = loc
            }
        }
        return if (best != null) {
            buildJsonObject {
                put("latitude", best.latitude)
                put("longitude", best.longitude)
                put("accuracyMeters", best.accuracy.toDouble())
                put("provider", best.provider ?: "unknown")
                put("timeMs", best.time)
            }.toString()
        } else {
            buildJsonObject { put("error", "no_fix") }.toString()
        }
    }

    @JavascriptInterface
    fun copyToClipboard(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("OpenClaw", text))
    }

    @JavascriptInterface
    fun readClipboard(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        return cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
    }

    @JavascriptInterface
    fun showNotification(title: String, body: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val channelId = "openclaw_agent_alerts"
        val channel = NotificationChannel(channelId, "OpenClaw Agent Notifications", NotificationManager.IMPORTANCE_DEFAULT)
        nm.createNotificationChannel(channel)
        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title.ifBlank { "OpenClaw" })
            .setContentText(body)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(notifCounter.incrementAndGet(), notif) }
    }

    @JavascriptInterface
    fun speakText(text: String) {
        if (!store.localConfig.value.enableVoiceNode) return
        if (ttsReady && text.isNotBlank()) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "oc_${System.currentTimeMillis()}")
        }
    }

    @JavascriptInterface
    fun stopSpeaking() {
        tts?.stop()
    }

    @JavascriptInterface
    fun vibrate(durationMs: Long) {
        val ms = durationMs.coerceIn(10L, 1000L)
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
                vm.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    @JavascriptInterface
    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    @JavascriptInterface
    fun restartLocalGateway() {
        LocalGatewayService.restart(context)
    }

    fun release() {
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
        ttsReady = false
    }
}
