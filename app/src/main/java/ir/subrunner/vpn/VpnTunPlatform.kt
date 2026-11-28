package ir.subrunner.vpn

import android.content.Context
import io.nekohasekai.libbox.TunOptions
import ir.subrunner.engine.AndroidPlatformInterface

/**
 * Platform interface used by the VPN process.
 *
 * Socket protection is mandatory here: without it the engine's own outbound sockets would be
 * routed back into the TUN device and the tunnel would loop.
 */
class VpnTunPlatform(
    context: Context,
    private val tunOpener: (TunOptions) -> Int,
) : AndroidPlatformInterface(context) {

    override fun autoDetectInterfaceControl(fd: Int) {
        if (!android.net.VpnService.protect(fd)) {
            throw IllegalStateException("android: failed to protect socket")
        }
    }

    override fun openTun(options: TunOptions): Int = tunOpener.invoke(options)
}
