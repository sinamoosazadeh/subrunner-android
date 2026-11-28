package ir.subrunner.engine

import io.nekohasekai.libbox.BridgeOptions
import io.nekohasekai.libbox.BridgeSession
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NeighborUpdateListener
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.PlatformUser
import io.nekohasekai.libbox.ShellSession
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState

/**
 * Complete [PlatformInterface] implementation with safe defaults.
 *
 * Android services subclass this and override only what their process actually supports:
 * the VPN process supplies TUN creation and socket protection, the tester process refuses TUN
 * creation outright (it must never establish a system VPN).
 */
abstract class BasePlatformInterface : PlatformInterface {

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        // No-op by default: the tester process has no VpnService to protect sockets with.
    }

    override fun openTun(options: TunOptions): Int {
        throw IllegalStateException("subrunner: tun inbound is only available in the VPN service")
    }

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int,
    ): ConnectionOwner {
        throw IllegalStateException("subrunner: connection owner lookup unavailable")
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        // Implemented by processes that own a ConnectivityManager monitor.
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
    }

    override fun getInterfaces(): NetworkInterfaceIterator = NetworkInterfaceArray.EMPTY

    override fun underNetworkExtension(): Boolean = false

    override fun includeAllNetworks(): Boolean = false

    override fun readWIFIState(): WIFIState? = null

    override fun clearDNSCache() {
    }

    override fun sendNotification(notification: Notification) {
    }

    override fun cancelNotification(identifier: String, typeID: Int) {
    }

    override fun startNeighborMonitor(listener: NeighborUpdateListener?) {
    }

    override fun closeNeighborMonitor(listener: NeighborUpdateListener?) {
    }

    override fun registerMyInterface(name: String?) {
    }

    override fun usePlatformShell(): Boolean = false

    override fun checkPlatformShell() {
        throw IllegalStateException("subrunner: platform shell is disabled")
    }

    override fun openShellSession(
        user: PlatformUser?,
        command: String?,
        environ: StringIterator?,
        term: String?,
        rows: Int,
        cols: Int,
    ): ShellSession {
        throw IllegalStateException("subrunner: platform shell is disabled")
    }

    override fun lookupSFTPServer(): String {
        throw IllegalStateException("subrunner: sftp is disabled")
    }

    override fun readSystemSSHHostKey(): String {
        throw IllegalStateException("subrunner: ssh is disabled")
    }

    override fun tailscaleHostname(): String = "subrunner"

    override fun usePlatformBridge(): Boolean = false

    override fun createBridge(options: BridgeOptions?): BridgeSession {
        throw IllegalStateException("subrunner: bridge mode is disabled")
    }

    override fun lookupUser(username: String?): PlatformUser {
        throw IllegalStateException("subrunner: user lookup unavailable")
    }

    override fun localDNSTransport(): LocalDNSTransport? = null
}
