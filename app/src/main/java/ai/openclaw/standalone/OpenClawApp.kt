package ai.openclaw.standalone

import android.app.Application
import ai.openclaw.standalone.gateway.GatewayDiscovery
import ai.openclaw.standalone.gateway.GatewayStore
import ai.openclaw.standalone.gateway.LocalGatewayManager
import ai.openclaw.standalone.gateway.RuntimeExtractor
import ai.openclaw.standalone.node.AndroidNodeBridge
import kotlinx.coroutines.flow.MutableStateFlow

class OpenClawApp : Application() {

    lateinit var gatewayStore: GatewayStore
        private set
    lateinit var runtimeExtractor: RuntimeExtractor
        private set
    lateinit var localGatewayManager: LocalGatewayManager
        private set
    lateinit var gatewayDiscovery: GatewayDiscovery
        private set
    lateinit var nodeBridge: AndroidNodeBridge
        private set

    val pendingSharedText = MutableStateFlow<String?>(null)
    val pendingDeepLinkCommand = MutableStateFlow<String?>(null)

    override fun onCreate() {
        super.onCreate()
        instance = this
        gatewayStore = GatewayStore(this)
        runtimeExtractor = RuntimeExtractor(this)
        localGatewayManager = LocalGatewayManager(this, gatewayStore, runtimeExtractor)
        gatewayDiscovery = GatewayDiscovery(this)
        nodeBridge = AndroidNodeBridge(this, gatewayStore, localGatewayManager)
    }

    override fun onTerminate() {
        gatewayDiscovery.stopDiscovery()
        nodeBridge.release()
        localGatewayManager.stop()
        super.onTerminate()
    }

    companion object {
        lateinit var instance: OpenClawApp
            private set
    }
}
