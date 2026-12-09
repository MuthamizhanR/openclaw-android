package ai.openclaw.standalone.gateway

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import ai.openclaw.standalone.OpenClawApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val autoStart = runCatching {
                OpenClawApp.instance.gatewayStore.localConfig.value.autoStartOnBoot
            }.getOrDefault(false)
            if (autoStart) {
                LocalGatewayService.start(context)
            }
        }
    }
}
