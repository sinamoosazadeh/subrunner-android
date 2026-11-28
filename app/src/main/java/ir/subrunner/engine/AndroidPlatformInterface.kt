package ir.subrunner.engine

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.system.OsConstants
import android.util.Log
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.NetworkInterfaceIterator
import java.net.InterfaceAddress
import java.net.Inet6Address
import java.net.NetworkInterface
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface

/**
 * Android [PlatformInterface] base with a real default-interface monitor and interface table.
 *
 * Both processes use this: the VPN process adds TUN creation and socket protection on top; the
 * tester process only ever needs interface enumeration so the engine can bind outbound sockets.
 */
open class AndroidPlatformInterface(protected val context: Context) : BasePlatformInterface() {

    private val connectivity: ConnectivityManager? =
        context.getSystemService(ConnectivityManager::class.java)

    private val listeners = CopyOnWriteArrayList<InterfaceUpdateListener>()
    private val defaultNetwork = AtomicReference<Network?>(null)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var monitoring = false

    fun startMonitoring() {
        if (monitoring) return
        monitoring = true
        val manager = connectivity ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                defaultNetwork.set(network)
                notifyInterface(network)
            }

            override fun onLost(network: Network) {
                if (defaultNetwork.get() == network) {
                    val next = manager.activeNetwork
                    defaultNetwork.set(next)
                    notifyInterface(next)
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                if (defaultNetwork.get() == network) notifyInterface(network)
            }
        }
        networkCallback = callback
        runCatching {
            manager.registerDefaultNetworkCallback(callback)
            defaultNetwork.set(manager.activeNetwork)
            notifyInterface(manager.activeNetwork)
        }.onFailure { Log.w(TAG, "network monitor unavailable: ${it.javaClass.simpleName}") }
    }

    fun stopMonitoring() {
        monitoring = false
        val callback = networkCallback ?: return
        networkCallback = null
        runCatching { connectivity?.unregisterNetworkCallback(callback) }
    }

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        // Sockets are protected by the VPN service; the tester process leaves them untracked.
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        listeners.addIfAbsent(listener)
        startMonitoring()
        notifyInterface(defaultNetwork.get() ?: connectivity?.activeNetwork)
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        listeners.remove(listener)
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val manager = connectivity ?: return NetworkInterfaceArray.EMPTY
        val interfaces = ArrayList<LibboxNetworkInterface>()
        val physical = runCatching { NetworkInterface.getNetworkInterfaces()?.toList().orEmpty() }
            .getOrDefault(emptyList())
        @Suppress("DEPRECATION")
        val networks = runCatching { manager.allNetworks.toList() }.getOrDefault(emptyList())
        for (network in networks) {
            val link = runCatching { manager.getLinkProperties(network) }.getOrNull() ?: continue
            val capabilities = runCatching { manager.getNetworkCapabilities(network) }.getOrNull() ?: continue
            val name = link.interfaceName ?: continue
            val runtime = physical.firstOrNull { it.name == name } ?: continue
            val box = LibboxNetworkInterface()
            box.name = name
            box.dnsServer = StringArray(link.dnsServers.mapNotNull { it.hostAddress })
            box.gateway = StringArray(
                link.routes.filter { it.destination.prefixLength == 0 }
                    .mapNotNull { it.gateway }
                    .filterNot { it.isAnyLocalAddress }
                    .mapNotNull { it.hostAddress },
            )
            box.type = when {
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }
            runCatching { box.index = runtime.index }
            runCatching { box.mtu = runtime.mtu }
            box.addresses = StringArray(runtime.interfaceAddresses.map { it.toPrefix() })
            var flags = 0
            if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
            }
            if (runtime.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
            if (runtime.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
            if (runCatching { runtime.supportsMulticast() }.getOrDefault(false)) {
                flags = flags or OsConstants.IFF_MULTICAST
            }
            box.flags = flags
            box.metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            interfaces.add(box)
        }
        return NetworkInterfaceArray(interfaces)
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): io.nekohasekai.libbox.ConnectionOwner {
        val manager = connectivity
            ?: throw IllegalStateException("connectivity unavailable")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Libbox.findConnectionOwner(
                ipProtocol,
                sourceAddress,
                sourcePort,
                destinationAddress,
                destinationPort,
            )
        }
        val uid = manager.getConnectionOwnerUid(
            ipProtocol,
            java.net.InetSocketAddress(sourceAddress, sourcePort),
            java.net.InetSocketAddress(destinationAddress, destinationPort),
        )
        if (uid == android.os.Process.INVALID_UID) {
            throw IllegalStateException("connection owner not found")
        }
        val packages = context.packageManager.getPackagesForUid(uid)?.toList().orEmpty()
        return connectionOwner(uid, packages.firstOrNull(), packages)
    }

    protected fun notifyInterface(network: Network?) {
        val manager = connectivity ?: return
        if (network == null) {
            listeners.forEach { runCatching { it.updateDefaultInterface("", -1, false, false) } }
            return
        }
        val link = runCatching { manager.getLinkProperties(network) }.getOrNull()
        val name = link?.interfaceName ?: ""
        val index = runCatching { NetworkInterface.getByName(name).index }.getOrDefault(-1)
        listeners.forEach {
            runCatching { it.updateDefaultInterface(name, index, false, false) }
        }
    }

    private fun InterfaceAddress.toPrefix(): String = if (address is Inet6Address) {
        "${Inet6Address.getByAddress(address.address).hostAddress}/${networkPrefixLength}"
    } else {
        "${address.hostAddress}/${networkPrefixLength}"
    }

    companion object {
        private const val TAG = "SubRunnerPlatform"
    }
}
