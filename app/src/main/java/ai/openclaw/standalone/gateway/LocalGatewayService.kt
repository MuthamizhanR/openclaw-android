package ai.openclaw.standalone.gateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import ai.openclaw.standalone.MainActivity
import ai.openclaw.standalone.OpenClawApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class LocalGatewayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForegroundCompat(buildNotification("Starting OpenClaw Gateway..."))

        val app = OpenClawApp.instance
        serviceScope.launch {
            app.localGatewayManager.state.collect { st ->
                val text = when (st) {
                    is GatewayState.Stopped -> "Gateway stopped"
                    is GatewayState.Extracting -> "Unpacking runtime (${st.filesExtracted} files)..."
                    is GatewayState.Starting -> "Booting OpenClaw Gateway..."
                    is GatewayState.Running -> "Online at http://127.0.0.1:${st.port}"
                    is GatewayState.Error -> "Error: ${st.message}"
                }
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIF_ID, buildNotification(text))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = OpenClawApp.instance
        when (intent?.action) {
            ACTION_STOP -> {
                releaseWakeLock()
                app.localGatewayManager.stop()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_RESTART -> {
                syncWakeLock(app.gatewayStore.localConfig.value.keepAwake)
                app.localGatewayManager.restart()
            }
            ACTION_SYNC_WAKELOCK -> {
                syncWakeLock(app.gatewayStore.localConfig.value.keepAwake)
            }
            else -> {
                syncWakeLock(app.gatewayStore.localConfig.value.keepAwake)
                app.localGatewayManager.start()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun syncWakeLock(keepAwake: Boolean) {
        if (keepAwake) {
            if (wakeLock?.isHeld != true) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenClaw::LocalGateway").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        } else {
            releaseWakeLock()
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "OpenClaw Local Gateway",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps the on-device OpenClaw AI Gateway running in the background"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val restartIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LocalGatewayService::class.java).setAction(ACTION_RESTART),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, LocalGatewayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("OpenClaw Gateway")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, "Restart", restartIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "openclaw_gateway"
        private const val NOTIF_ID = 18789
        const val ACTION_START = "ai.openclaw.standalone.ACTION_START"
        const val ACTION_STOP = "ai.openclaw.standalone.ACTION_STOP"
        const val ACTION_RESTART = "ai.openclaw.standalone.ACTION_RESTART"
        const val ACTION_SYNC_WAKELOCK = "ai.openclaw.standalone.ACTION_SYNC_WAKELOCK"

        fun start(context: Context) {
            val intent = Intent(context, LocalGatewayService::class.java).setAction(ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LocalGatewayService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun restart(context: Context) {
            val intent = Intent(context, LocalGatewayService::class.java).setAction(ACTION_RESTART)
            context.startForegroundService(intent)
        }

        fun syncWakeLock(context: Context) {
            val intent = Intent(context, LocalGatewayService::class.java).setAction(ACTION_SYNC_WAKELOCK)
            runCatching { context.startService(intent) }
        }
    }
}
