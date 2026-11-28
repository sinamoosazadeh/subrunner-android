package ir.subrunner.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import io.nekohasekai.libbox.InterfaceUpdateListener
import java.net.NetworkInterface

/**
 * Feeds the engine's default-interface monitor with real Android connectivity data so that
 * engine sockets follow Wi-Fi <-> cellular transitions instead of being pinned to a dead network.
 */
class DefaultNetworkMonitor(private val context: Context) {

    private val connectivity: ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)

    @Volatile
    private var listener: InterfaceUpdateListener? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = refresh()

        override fun onLost(network: Network) = refresh()

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = refresh()

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) = refresh()
    }

    private var registered = false

    @Synchronized
    fun start(listener: InterfaceUpdateListener) {
        this.listener = listener
        if (!registered) {
            try {
                connectivity?.registerDefaultNetworkCallback(callback)
                registered = true
            } catch (e: Exception) {
                Log.w(TAG, "cannot register default network callback", e)
            }
        }
        refresh()
    }

    @Synchronized
    fun stop(listener: InterfaceUpdateListener?) {
        this.listener = null
        if (registered) {
            try {
                connectivity?.unregisterNetworkCallback(callback)
            } catch (e: Exception) {
                Log.w(TAG, "cannot unregister default network callback", e)
            }
            registered = false
        }
    }

    fun refresh() {
        val target = listener ?: return
        val manager = connectivity ?: return
        val network = manager.activeNetwork ?: return
        val caps = manager.getNetworkCapabilities(network) ?: return
        val properties = manager.getLinkProperties(network) ?: return
        val interfaceName = properties.interfaceName ?: return
        val index = try {
            NetworkInterface.getByName(interfaceName)?.index ?: 0
        } catch (e: Exception) {
            0
        }
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val constrained = if (android.os.Build.VERSION.SDK_INT >= 28) {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_CONGESTED)
        } else {
            false
        }
        try {
            target.updateDefaultInterface(interfaceName, index, metered, constrained)
            target.updateNetworkPath(
                when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                    else -> "other"
                },
            )
        } catch (e: Exception) {
            Log.w(TAG, "failed to update engine network state", e)
        }
    }

    companion object {
        private const val TAG = "SubRunnerNetwork"

        /** Builds the platform interface list backing routing decisions. */
        fun collectInterfaces(context: Context): List<io.nekohasekai.libbox.NetworkInterface> {
            val manager = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
            val result = mutableListOf<io.nekohasekai.libbox.NetworkInterface>()
            val javaInterfaces = try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            } catch (e: Exception) {
                emptyList()
            }
            for (network in manager.allNetworks) {
                val properties = manager.getLinkProperties(network) ?: continue
                val caps = manager.getNetworkCapabilities(network) ?: continue
                val name = properties.interfaceName ?: continue
                val javaInterface = javaInterfaces.firstOrNull { it.name == name } ?: continue
                val boxInterface = io.nekohasekai.libbox.NetworkInterface()
                boxInterface.name = name
                boxInterface.index = javaInterface.index
                boxInterface.mtu = runCatching { javaInterface.mtu }.getOrDefault(1500)
                boxInterface.dnsServer = StringArray.of(
                    properties.dnsServers.mapNotNull { it.hostAddress },
                )
                boxInterface.gateway = StringArray.of(
                    properties.routes
                        .filter { it.destination.prefixLength == 0 }
                        .mapNotNull { it.gateway?.hostAddress }
                        .filterNot { it == "0.0.0.0" || it == "::" },
                )
                boxInterface.addresses = StringArray.of(
                    javaInterface.interfaceAddresses.mapNotNull { address ->
                        val host = address.address?.hostAddress ?: return@mapNotNull null
                        "$host/${address.networkPrefixLength}"
                    },
                )
                boxInterface.type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> io.nekohasekai.libbox.Libbox.InterfaceTypeWIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> io.nekohasekai.libbox.Libbox.InterfaceTypeCellular
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> io.nekohasekai.libbox.Libbox.InterfaceTypeEthernet
                    else -> io.nekohasekai.libbox.Libbox.InterfaceTypeOther
                }
                var flags = 0
                if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    flags = android.system.OsConstants.IFF_UP or android.system.OsConstants.IFF_RUNNING
                }
                if (javaInterface.isLoopback) flags = flags or android.system.OsConstants.IFF_LOOPBACK
                if (javaInterface.isPointToPoint) flags = flags or android.system.OsConstants.IFF_POINTOPOINT
                if (runCatching { javaInterface.supportsMulticast() }.getOrDefault(false)) {
                    flags = flags or android.system.OsConstants.IFF_MULTICAST
                }
                boxInterface.flags = flags
                boxInterface.metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                result.add(boxInterface)
            }
            return result
        }
    }
}
