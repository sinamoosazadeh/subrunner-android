package ir.subrunner.vpn

import io.nekohasekai.libbox.TunOptions
import ir.subrunner.engine.AndroidPlatformInterface

/**
 * Platform interface used by the VPN process.
 *
 * Socket protection is mandatory here: without it the engine's own outbound sockets would be
 * routed back into the TUN device and the tunnel would loop.
 */
class VpnTunPlatform(
    private val service: android.net.VpnService,
    private val tunOpener: (TunOptions) -> Int,
) : AndroidPlatformInterface(service) {

    override fun autoDetectInterfaceControl(fd: Int) {
        // VpnService.protect is an instance method: without it the engine's own outbound sockets
        // would be routed back into the TUN device.
        if (!service.protect(fd)) {
            throw IllegalStateException("android: failed to protect socket")
        }
    }

    override fun openTun(options: TunOptions): Int = tunOpener.invoke(options)
}
