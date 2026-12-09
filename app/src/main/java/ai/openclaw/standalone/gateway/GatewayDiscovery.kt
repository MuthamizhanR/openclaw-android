package ai.openclaw.standalone.gateway

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DiscoveredGateway(
    val serviceName: String,
    val host: String,
    val port: Int,
)

class GatewayDiscovery(context: Context) {

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val _discovered = MutableStateFlow<List<DiscoveredGateway>>(emptyList())
    val discovered: StateFlow<List<DiscoveredGateway>> = _discovered.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private var listener: NsdManager.DiscoveryListener? = null

    fun startDiscovery() {
        val mgr = nsdManager ?: return
        if (_scanning.value) return
        val newListener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                _scanning.value = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (serviceInfo.serviceType.contains("openclaw")) {
                    @Suppress("DEPRECATION")
                    mgr.resolveService(
                        serviceInfo,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = Unit
                            override fun onServiceResolved(resolved: NsdServiceInfo) {
                                @Suppress("DEPRECATION")
                                val host = resolved.host?.hostAddress ?: return
                                val item = DiscoveredGateway(resolved.serviceName, host, resolved.port)
                                val current = _discovered.value.filterNot { it.host == host && it.port == resolved.port }
                                _discovered.value = current + item
                            }
                        },
                    )
                }
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                _discovered.value = _discovered.value.filterNot { it.serviceName == serviceInfo.serviceName }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                _scanning.value = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _scanning.value = false
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                _scanning.value = false
            }
        }
        listener = newListener
        runCatching {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, newListener)
        }.onFailure {
            _scanning.value = false
        }
    }

    fun stopDiscovery() {
        val mgr = nsdManager ?: return
        val l = listener ?: return
        listener = null
        runCatching { mgr.stopServiceDiscovery(l) }
        _scanning.value = false
    }

    companion object {
        private const val SERVICE_TYPE = "_openclaw-gw._tcp."
    }
}
