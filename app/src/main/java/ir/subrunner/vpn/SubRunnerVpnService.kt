package ir.subrunner.vpn

import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import ir.subrunner.domain.Node
import ir.subrunner.engine.DnsConfig
import ir.subrunner.engine.DnsServerType
import ir.subrunner.engine.EngineValidation
import ir.subrunner.engine.Ipv6Policy
import ir.subrunner.engine.LibboxBootstrap
import ir.subrunner.engine.LibboxEngine
import ir.subrunner.engine.VpnConfigOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The single production VPN service. Runs in the `:vpn` process, owns the TUN device and the only
 * engine instance that carries device traffic.
 *
 * Invariants:
 *  * TUN inbound only — no loopback listener is created in this process,
 *  * every engine socket is protected before use,
 *  * when this process dies the tunnel dies with it; the UI process never proxies traffic.
 */
class SubRunnerVpnService : VpnService(), CommandServerHandler {

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var stateJob: Job? = null

    private var commandServer: CommandServer? = null
    private var platform: VpnTunPlatform? = null
    private var tunFd: ParcelFileDescriptor? = null
    private var tunInterfaceName: String? = null
    private var activeConfig: String? = null
    private var activeOptions = VpnRuntimeOptions()
    private var activeCandidates: List<Node> = emptyList()
    private var engineVersion = "unknown"

    private lateinit var notifications: VpnNotifications
    private val clients = CopyOnWriteArrayList<Messenger>()
    private val foregroundStarted = AtomicBoolean(false)
    private val connecting = AtomicBoolean(false)

    @Volatile
    private var currentState = VpnState()

    private val messenger: Messenger by lazy {
        Messenger(object : Handler(Looper.getMainLooper()) {
            override fun handleMessage(msg: Message) {
                when (msg.what) {
                    VpnProtocol.MSG_REGISTER -> {
                        val replyTo = msg.replyTo ?: return
                        if (clients.none { it.binder == replyTo.binder }) clients.add(replyTo)
                        sendState(replyTo)
                    }
                    VpnProtocol.MSG_QUERY -> msg.replyTo?.let { sendState(it) }
                    VpnProtocol.MSG_CONNECT -> handleConnect(msg)
                    VpnProtocol.MSG_DISCONNECT -> disconnect("requested")
                    VpnProtocol.MSG_RESTART -> {
                        val config = activeConfig ?: return
                        scope.launch { reloadEngine(config) }
                    }
                    else -> super.handleMessage(msg)
                }
            }
        })
    }

    override fun onCreate() {
        super.onCreate()
        notifications = VpnNotifications(this)
        Log.i(TAG, "vpn process ${Process.myPid()} created")
    }

    override fun onBind(intent: Intent?): IBinder = messenger.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            disconnect("user")
            return START_NOT_STICKY
        }
        startForegroundCompat(currentState)
        // Nothing to carry yet: wait for a connect command over the binder, then give up.
        scope.launch {
            delay(45_000)
            if (currentState.phase == VpnPhase.IDLE.name && !foregroundStarted.get()) {
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        Log.w(TAG, "vpn permission revoked by the system")
        disconnect("revoked")
    }

    override fun onDestroy() {
        runCatching { commandServer?.closeService() }
        runCatching { commandServer?.close() }
        runCatching { platform?.stopMonitoring() }
        runCatching { tunFd?.close() }
        scope.cancel()
        super.onDestroy()
    }

    // ---- commands ----------------------------------------------------------------

    private fun handleConnect(msg: Message) {
        val data = msg.data ?: return
        val candidatesJson = data.getString(VpnProtocol.KEY_CANDIDATES_JSON) ?: return
        val optionsJson = data.getString(VpnProtocol.KEY_OPTIONS_JSON)
        val candidates = runCatching {
            json.decodeFromString(ListSerializer(Node.serializer()), candidatesJson)
        }.getOrElse {
            publish(currentState.copy(phase = VpnPhase.ERROR.name, error = "bad candidate payload"))
            return
        }
        val options = optionsJson?.let { raw ->
            runCatching { json.decodeFromString(VpnRuntimeOptions.serializer(), raw) }.getOrNull()
        } ?: VpnRuntimeOptions()
        if (candidates.isEmpty()) {
            publish(currentState.copy(phase = VpnPhase.ERROR.name, error = "no PASSED node selected"))
            return
        }
        if (!connecting.compareAndSet(false, true)) {
            // Already connecting: stop the old tunnel first, then continue with the new request.
            runCatching { commandServer?.closeService() }
        }
        activeCandidates = candidates
        activeOptions = options
        activeConfig = null
        startForegroundCompat(currentState.copy(phase = VpnPhase.PREPARING.name, nodeLabel = labelOf(candidates)))
        scope.launch {
            try {
                connectInternal(candidates, options)
            } catch (e: Exception) {
                Log.e(TAG, "connect failed", e)
                val message = (e.message ?: e.javaClass.simpleName).lineSequence().firstOrNull().orEmpty()
                publish(
                    currentState.copy(
                        phase = VpnPhase.ERROR.name,
                        error = message.take(180),
                        rxBytes = 0,
                        txBytes = 0,
                    ),
                )
                notifications.notifyEvent(
                    NOTIFICATION_EVENT_ID,
                    getString(ir.subrunner.R.string.notif_error),
                    message.take(180),
                )
                teardown()
            } finally {
                connecting.set(false)
            }
        }
    }

    private suspend fun connectInternal(candidates: List<Node>, options: VpnRuntimeOptions) = withContext(Dispatchers.IO) {
        LibboxBootstrap.ensure(this@SubRunnerVpnService, "vpn")
        val engine = LibboxEngine()
        engineVersion = engine.version
        val config = engine.buildVpnConfig(candidates, options.toEngineOptions())
        when (val validation = engine.validate(config)) {
            is EngineValidation.Invalid -> throw IllegalStateException(validation.message)
            EngineValidation.Ok -> Unit
        }
        if (prepare(this@SubRunnerVpnService) != null) {
            throw SecurityException("vpn consent is required")
        }
        activeConfig = config
        publish(currentState.copy(phase = VpnPhase.CONNECTING.name, engineVersion = engineVersion))

        val tunPlatform = VpnTunPlatform(this@SubRunnerVpnService) { tunOptions ->
            establishTun(tunOptions)
        }.also { it.startMonitoring() }
        platform = tunPlatform

        runCatching {
            commandServer?.closeService()
            commandServer?.close()
        }
        val server = CommandServer(this@SubRunnerVpnService, tunPlatform)
        server.start()
        commandServer = server
        server.startOrReloadService(
            config,
            OverrideOptions().apply {
                autoRedirect = false
                if (options.excludedPackages.isNotEmpty()) {
                    excludePackage = ir.subrunner.engine.StringArray(options.excludedPackages)
                }
            },
        )
        publish(
            currentState.copy(
                phase = VpnPhase.CONNECTED.name,
                since = System.currentTimeMillis(),
                engineVersion = engineVersion,
                error = "",
                nodeLabel = labelOf(candidates),
                candidates = candidates.size,
                failover = candidates.size > 1,
                upstream = upstreamName(),
            ),
        )
        startStatsLoop()
    }

    private suspend fun reloadEngine(config: String) {
        val server = commandServer ?: return
        publish(currentState.copy(phase = VpnPhase.RECONNECTING.name))
        runCatching {
            server.startOrReloadService(config, OverrideOptions().apply { autoRedirect = false })
            publish(
                currentState.copy(
                    phase = VpnPhase.CONNECTED.name,
                    upstream = upstreamName(),
                    error = "",
                ),
            )
        }.onFailure {
            publish(currentState.copy(phase = VpnPhase.ERROR.name, error = it.javaClass.simpleName))
        }
    }

    private fun disconnect(reason: String) {
        Log.i(TAG, "disconnect: $reason")
        teardown()
        publish(VpnState(phase = VpnPhase.IDLE.name))
        stopForegroundCompat()
        stopSelf()
    }

    private fun teardown() {
        stateJob?.cancel()
        stateJob = null
        runCatching { commandServer?.closeService() }
        runCatching { commandServer?.close() }
        commandServer = null
        runCatching { platform?.stopMonitoring() }
        platform = null
        runCatching { tunFd?.close() }
        tunFd = null
        activeConfig = null
        tunInterfaceName = null
    }

    // ---- TUN ---------------------------------------------------------------------

    /** Called by the engine (through [VpnTunPlatform]) when it needs the TUN device. */
    private fun establishTun(options: TunOptions): Int {
        val builder = Builder()
            .setSession("SubRunner")
            .setMtu(options.mtu)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) builder.setMetered(false)
        builder.allowBypass()

        val inet4 = options.inet4Address
        while (inet4.hasNext()) {
            val address = inet4.next()
            builder.addAddress(address.address(), address.prefix())
        }
        val inet6 = options.inet6Address
        var hasIpv6 = false
        while (inet6.hasNext()) {
            val address = inet6.next()
            builder.addAddress(address.address(), address.prefix())
            hasIpv6 = true
        }

        val dnsIterator = options.dnsServerAddress
        var dnsCount = 0
        while (dnsIterator.hasNext()) {
            val server = dnsIterator.next()
            builder.addDnsServer(server)
            dnsCount++
            if (!options.autoRoute) builder.addRoute(server, if (server.contains(':')) 128 else 32)
        }
        if (dnsCount == 0) {
            // The engine hijacks DNS on the tun addresses; still advertise a resolver so the
            // platform hands DNS packets to the tunnel instead of the physical network.
            builder.addDnsServer(DEFAULT_DNS_V4)
            if (hasIpv6) builder.addDnsServer(DEFAULT_DNS_V6)
        }

        if (options.autoRoute) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val route4 = options.inet4RouteAddress
                if (route4.hasNext()) {
                    while (route4.hasNext()) builder.addRoute(route4.next().toIpPrefix())
                } else if (options.inet4Address.hasNext()) {
                    builder.addRoute("0.0.0.0", 0)
                }
                val route6 = options.inet6RouteAddress
                if (route6.hasNext()) {
                    while (route6.hasNext()) builder.addRoute(route6.next().toIpPrefix())
                } else if (options.inet6Address.hasNext()) {
                    builder.addRoute("::", 0)
                }
                val exclude4 = options.inet4RouteExcludeAddress
                while (exclude4.hasNext()) builder.excludeRoute(exclude4.next().toIpPrefix())
                val exclude6 = options.inet6RouteExcludeAddress
                while (exclude6.hasNext()) builder.excludeRoute(exclude6.next().toIpPrefix())
            } else {
                if (options.inet4Address.hasNext()) builder.addRoute("0.0.0.0", 0)
                if (options.inet6Address.hasNext()) builder.addRoute("::", 0)
            }

            val includes = options.includePackage
            while (includes.hasNext()) {
                runCatching { builder.addAllowedApplication(includes.next()) }
                    .onFailure { Log.w(TAG, "include package failed") }
            }
            val excludes = options.excludePackage
            while (excludes.hasNext()) {
                runCatching { builder.addDisallowedApplication(excludes.next()) }
                    .onFailure { Log.w(TAG, "exclude package failed") }
            }
        }

        val descriptor = builder.establish()
            ?: throw IllegalStateException("vpn not prepared or consent revoked")
        tunFd = descriptor
        tunInterfaceName = detectTunName()
        return descriptor.fd
    }

    private fun detectTunName(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .firstOrNull { iface ->
                iface.name.startsWith("tun") || iface.name.startsWith("ppp")
            }?.name
    }.getOrNull()

    private fun startStatsLoop() {
        stateJob?.cancel()
        stateJob = scope.launch {
            while (true) {
                delay(STATS_INTERVAL_MS)
                if (currentState.phase != VpnPhase.CONNECTED.name) continue
                val counters = readTunCounters()
                if (counters != null) {
                    publish(currentState.copy(rxBytes = counters.first, txBytes = counters.second))
                } else if (currentState.upstream.isEmpty()) {
                    publish(currentState.copy(upstream = upstreamName()))
                }
            }
        }
    }

    private fun readTunCounters(): Pair<Long, Long>? {
        val name = tunInterfaceName ?: detectTunName()?.also { tunInterfaceName = it } ?: return null
        val base = "/sys/class/net/$name/statistics"
        val rx = runCatching { java.io.File("$base/rx_bytes").readText().trim().toLong() }.getOrNull()
        val tx = runCatching { java.io.File("$base/tx_bytes").readText().trim().toLong() }.getOrNull()
        return if (rx != null && tx != null) rx to tx else null
    }

    private fun upstreamName(): String {
        val connectivity = getSystemService(android.net.ConnectivityManager::class.java) ?: return ""
        val network = connectivity.activeNetwork ?: return ""
        val capabilities = connectivity.getNetworkCapabilities(network) ?: return ""
        return when {
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cell"
            capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            else -> "other"
        }
    }

    // ---- state plumbing ----------------------------------------------------------

    private fun publish(state: VpnState) {
        currentState = state
        val message = Message.obtain(null, VpnProtocol.MSG_STATE).apply {
            data = Bundle().apply {
                putString(VpnProtocol.KEY_STATE_JSON, json.encodeToString(VpnState.serializer(), state))
            }
        }
        clients.forEach { client -> runCatching { client.send(Message.obtain(message)) } }
        if (foregroundStarted.get()) {
            notifications.update(notifications.buildStateNotification(state))
        } else if (state.phase != VpnPhase.IDLE.name) {
            startForegroundCompat(state)
        }
    }

    private fun sendState(target: Messenger) {
        val message = Message.obtain(null, VpnProtocol.MSG_STATE).apply {
            data = Bundle().apply {
                putString(
                    VpnProtocol.KEY_STATE_JSON,
                    json.encodeToString(VpnState.serializer(), currentState),
                )
            }
        }
        runCatching { target.send(message) }
    }

    private fun startForegroundCompat(state: VpnState) {
        val notification = notifications.buildStateNotification(state)
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                VpnNotifications.NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED,
            )
        } else {
            startForeground(VpnNotifications.NOTIFICATION_ID, notification)
        }
        foregroundStarted.set(true)
    }

    private fun stopForegroundCompat() {
        foregroundStarted.set(false)
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    private fun labelOf(candidates: List<Node>): String =
        candidates.firstOrNull()?.displayName?.takeIf { it.isNotBlank() } ?: ""

    // ---- CommandServerHandler ----------------------------------------------------

    override fun serviceStop() {
        disconnect("engine")
    }

    override fun serviceReload() {
        val config = activeConfig ?: return
        scope.launch { reloadEngine(config) }
    }

    override fun getSystemProxyStatus(): SystemProxyStatus? = SystemProxyStatus()

    override fun setSystemProxyEnabled(enabled: Boolean) {
        // SubRunner never rewrites the device-wide HTTP proxy setting.
    }

    override fun triggerNativeCrash() {
        throw IllegalStateException("subrunner: crash trigger disabled")
    }

    override fun writeDebugMessage(message: String?) {
        Log.d(TAG, "engine: $message")
    }

    override fun connectSSHAgent(): Int {
        throw IllegalStateException("subrunner: ssh agent unavailable")
    }

    private fun VpnRuntimeOptions.toEngineOptions(): VpnConfigOptions = VpnConfigOptions(
        mtu = mtu,
        ipv6Policy = runCatching { Ipv6Policy.valueOf(ipv6Policy) }.getOrDefault(Ipv6Policy.PREFER_IPV4),
        dns = DnsConfig(
            type = runCatching { DnsServerType.valueOf(dnsType) }.getOrDefault(DnsServerType.HTTPS),
            server = dnsServer,
        ),
        strictRoute = strictRoute,
        autoRoute = true,
        probeUrl = probeUrl,
        logLevel = "warn",
    )

    companion object {
        private const val TAG = "SubRunnerVpn"
        const val ACTION_STOP = "ir.subrunner.vpn.STOP"
        private const val NOTIFICATION_EVENT_ID = 2000
        private const val STATS_INTERVAL_MS = 1000L
        private const val DEFAULT_DNS_V4 = "1.1.1.1"
        private const val DEFAULT_DNS_V6 = "2606:4700:4700::1111"
    }
}

private fun io.nekohasekai.libbox.RoutePrefix.toIpPrefix(): io.nekohasekai.libbox.IpPrefix =
    io.nekohasekai.libbox.IpPrefix(java.net.InetAddress.getByName(address()), prefix())
