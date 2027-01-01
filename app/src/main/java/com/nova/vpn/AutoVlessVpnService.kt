package com.nova.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.annotation.RequiresApi
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.File
import java.net.Inet6Address
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors
import io.nekohasekai.libbox.NetworkInterface as LibboxNetworkInterface

class AutoVlessVpnService :
    VpnService(),
    PlatformInterface {

    companion object {
        private const val TAG = "NOVA VPN"
        private const val MAX_FAILOVER_CANDIDATES = 200
        private const val MAX_FAILOVER_PROBES = 60
        private const val FAILOVER_TUNNEL_SETTLE_MS = 3_000L
        private const val HEALTH_FAILURES_THRESHOLD = 3
        private const val EXTRA_CONFIG = "config"
        private const val EXTRA_CONNECTION_ID = "connection_id"
        private const val EXTRA_ALLOW_AUTO_FAILOVER = "allow_auto_failover"

        private const val ACTION_START = "START"
        private const val ACTION_STOP = "STOP"
        private const val ACTION_CONFIRM_CONNECTED = "CONFIRM_CONNECTED"
        private const val ACTION_DISABLE_KILL_SWITCH = "DISABLE_KILL_SWITCH"

        private const val NOTIFICATION_CHANNEL_ID = "autovless_vpn"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        private var liveService: AutoVlessVpnService? = null

        /**
         * Keep all-server TCP probes on the physical network while VPN is active.
         * When the service is not running, sockets use the normal Android route.
         */
        fun protectProbeSocket(socket: Socket): Boolean =
            liveService?.protect(socket) ?: true

        fun start(
            context: Context,
            config: String,
            connectionId: String,
            allowAutomaticFailover: Boolean = ConnectionStore.autoSelectionEnabled(context)
        ) {
            val intent =
                Intent(
                    context,
                    AutoVlessVpnService::class.java
                ).apply {
                    action = ACTION_START
                    putExtra(EXTRA_CONFIG, config)
                    putExtra(EXTRA_CONNECTION_ID, connectionId)
                    putExtra(EXTRA_ALLOW_AUTO_FAILOVER, allowAutomaticFailover)
                }

            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent =
                Intent(
                    context,
                    AutoVlessVpnService::class.java
                ).apply {
                    action = ACTION_STOP
                }

            context.startService(intent)
        }

        fun disableKillSwitch(context: Context) {
            val intent = Intent(context, AutoVlessVpnService::class.java).apply {
                action = ACTION_DISABLE_KILL_SWITCH
            }
            context.startService(intent)
        }

        fun confirmConnected(context: Context) {
            val intent = Intent(
                context,
                AutoVlessVpnService::class.java
            ).apply {
                action = ACTION_CONFIRM_CONNECTED
            }
            context.startService(intent)
        }
    }

    private val executor =
        Executors.newSingleThreadExecutor()

    private val failoverExecutor =
        Executors.newSingleThreadExecutor()

    private val connectivityManager: ConnectivityManager
        get() =
            getSystemService(
                ConnectivityManager::class.java
            )

    private var commandServer: CommandServer? = null
    @Volatile private var activeConfig: String? = null
    private var singBoxLogClient: SingBoxLogClient? = null
    private var tunDescriptor: ParcelFileDescriptor? = null

    private val mainHandler =
        Handler(Looper.getMainLooper())

    private val healthHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var physicalDefaultNetwork: Network? = null

    private var physicalNetworkCallback:
            ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var interfaceListener:
            InterfaceUpdateListener? = null

    @Volatile
    private var isStarting = false

    @Volatile private var healthFailures = 0
    @Volatile private var automaticFailoverAllowedForSession = true
    @Volatile private var healthRunnable: Runnable? = null

    private val failoverLock = Any()
    @Volatile private var failoverInProgress = false
    @Volatile private var failoverGeneration: Long = 0L

    @Volatile
    private var currentSessionStartId = 0

    @Volatile
    private var latestServiceStartId = 0

    override fun onCreate() {
        super.onCreate()
        liveService = this

        createNotificationChannel()

        startForegroundNotification(
            getString(R.string.vpn_service_starting)
        )

        try {
            setupLibbox()
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Libbox setup failed",
                e
            )
        }
    }

    private fun setupLibbox() {
        val baseDir =
            File(filesDir, "sing-box").apply {
                mkdirs()
            }

        val workingDir =
            File(baseDir, "working").apply {
                mkdirs()
            }

        val tempDir =
            File(cacheDir, "sing-box").apply {
                mkdirs()
            }

        val options =
            SetupOptions().apply {
                basePath =
                    baseDir.absolutePath

                workingPath =
                    workingDir.absolutePath

                tempPath =
                    tempDir.absolutePath

                fixAndroidStack =
                    true

                commandServerListenPort =
                    0

                commandServerSecret =
                    Libbox.randomHex(32).value

                logMaxLines =
                    500

                debug =
                    BuildConfig.DEBUG
            }

        Libbox.setup(options)

        Log.d(
            TAG,
            "Libbox setup complete"
        )
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        latestServiceStartId = startId

        when (intent?.action) {

            ACTION_START -> {
                DiagnosticLogStore.append(
                    this,
                    getString(R.string.vpn_log_start)
                )

                val config =
                    intent.getStringExtra(
                        EXTRA_CONFIG
                    )

                val connectionId =
                    intent.getStringExtra(
                        EXTRA_CONNECTION_ID
                    )

                val allowAutomaticFailover = intent.getBooleanExtra(
                    EXTRA_ALLOW_AUTO_FAILOVER,
                    ConnectionStore.autoSelectionEnabled(this)
                )
                if (
                    !config.isNullOrBlank() &&
                    !connectionId.isNullOrBlank()
                ) {

                    executor.execute {
                        automaticFailoverAllowedForSession = allowAutomaticFailover
                        if (KillSwitchManager.isBlocking(this) &&
                            VpnStatus.state.value == VpnConnectionState.KILL_SWITCH_ACTIVE &&
                            commandServer != null
                        ) {
                            reconnectFromKillSwitch(config, connectionId, startId)
                        } else {
                            startVpn(config, connectionId, startId, allowAutomaticFailover)
                        }
                    }

                } else {
                    Log.e(
                        TAG,
                        "Missing sing-box config"
                    )

                    executor.execute {
                        stopVpn(startId)
                    }
                }
            }

            ACTION_STOP -> {
                executor.execute {
                    stopVpn(startId)
                }
            }

            ACTION_CONFIRM_CONNECTED -> {
                executor.execute {
                    confirmVpnConnected()
                }
            }

            ACTION_DISABLE_KILL_SWITCH -> {
                executor.execute {
                    KillSwitchManager.setEnabled(this, false)
                    KillSwitchManager.setBlocking(this, false)
                    stopVpn(startId)
                }
            }

            else -> {
                if (intent == null) {
                    DiagnosticLogStore.append(this, "Android перезапустил VPN-службу; восстанавливаю последний узел")
                    executor.execute {
                        if (KillSwitchManager.isBlocking(this)) {
                            startKillSwitchTunnel(startId)
                        } else {
                            restoreLastSuccessfulConnection(startId)
                        }
                    }
                } else {
                    Log.w(TAG, "Unknown service action: ${intent.action}")
                }
            }
        }

        val stoppingAction = intent?.action == ACTION_STOP ||
            intent?.action == ACTION_DISABLE_KILL_SWITCH
        return if (stoppingAction && !KillSwitchManager.isEnabled(this)) {
            START_NOT_STICKY
        } else {
            START_STICKY
        }
    }

    private fun restoreLastSuccessfulConnection(startId: Int) {
        if (commandServer != null || isStarting) return
        val candidates = ConnectionStore.loadSubscriptionCandidates(this)
        val selectedId = ConnectionStore.selectedId(this)
        val selected = candidates.firstOrNull { it.id == selectedId }
        val lastId = ConnectionStore.lastSuccessfulId(this)
        val remembered = candidates.firstOrNull { it.id == lastId && it.id != selected?.id }
        val allowAutomaticFailover = ConnectionStore.autoSelectionEnabled(this)
        automaticFailoverAllowedForSession = allowAutomaticFailover
        val ordered = if (allowAutomaticFailover) {
            listOfNotNull(selected, remembered) +
                candidates.filterNot { it.id == selected?.id || it.id == remembered?.id }
        } else {
            // In manual mode Android service restart restores only the explicitly selected node.
            listOfNotNull(selected)
        }

        for (candidate in ordered) {
            try {
                val profile = ConnectionProfileParser.parse(candidate.link)
                val rawConfig = ConnectionConfigBuilder.build(
                    profile,
                    RoutingSettingsStore.load(this)
                )
                val networkConfig = NetworkConfigTransformer.apply(
                    rawConfig,
                    NetworkSettingsStore.load(this)
                )
                val config = ConnectionPreferencesTransformer.apply(
                    networkConfig,
                    ConnectionPreferencesStore.load(this)
                )
                if (LibboxValidator.validate(config).isFailure) continue
                DiagnosticLogStore.append(this, "Восстановление постоянного VPN: ${candidate.name}")
                startVpn(config, candidate.id, startId, allowAutomaticFailover)
                return
            } catch (error: Exception) {
                Log.w(TAG, "Saved VPN node could not be restored: ${candidate.name}", error)
            }
        }

        if (KillSwitchManager.isEnabled(this)) {
            DiagnosticLogStore.append(this, "Не удалось восстановить сервер; включаю внутреннюю блокировку")
            startKillSwitchTunnel(startId)
        } else {
            DiagnosticLogStore.append(this, "Не удалось восстановить VPN: нет сохранённого рабочего узла")
            VpnStatus.set(VpnConnectionState.ERROR)
            stopVpn(startId)
        }
    }

    private fun cancelFailover() {
        synchronized(failoverLock) {
            failoverGeneration += 1L
        }
    }

    private fun startVpn(
        config: String,
        connectionId: String,
        startId: Int,
        allowAutomaticFailover: Boolean = ConnectionStore.autoSelectionEnabled(this)
    ) {
        cancelFailover()
        synchronized(this) {

            if (!VpnLifecyclePolicy.canStart(
                    hasCommandServer = commandServer != null,
                    isStarting = isStarting
                )) {
                Log.d(
                    TAG,
                    "VPN is already running or starting"
                )
                return
            }

            isStarting = true
            currentSessionStartId = startId
            automaticFailoverAllowedForSession = allowAutomaticFailover

            VpnStatus.setActiveConnectionId(
                connectionId
            )

            VpnStatus.set(
                VpnConnectionState.CONNECTING
            )

            try {
                Log.d(
                    TAG,
                    "Creating CommandServer"
                )

                val server =
                    CommandServer(
                        createCommandServerHandler(startId),
                        this
                    )

                commandServer =
                    server

                Log.d(
                    TAG,
                    "Starting CommandServer"
                )

                server.start()

                Log.d(
                    TAG,
                    "Starting physical network monitor"
                )

                startPhysicalNetworkMonitor()

                Log.d(
                    TAG,
                    "Starting sing-box service"
                )

                KillSwitchManager.setBlocking(this, false)
                server.startOrReloadService(
                    config,
                    OverrideOptions()
                )
                activeConfig = config

                singBoxLogClient =
                    SingBoxLogClient(this).also {
                        it.start()
                    }

                Log.d(
                    TAG,
                    "sing-box started"
                )

                DiagnosticLogStore.append(
                    this,
                    "sing-box запущен; проверяю интернет и Telegram"
                )

                VpnStatus.set(
                    VpnConnectionState.VERIFYING
                )

                if (!AppVisibility.isForeground()) {
                    LauncherIconManager.showBlue(this)
                }

                updateForegroundNotification(
                    "Проверяю интернет и Telegram…"
                )
                startHealthMonitor()

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Failed to start sing-box",
                    e
                )

                DiagnosticLogStore.append(
                    this,
                    getString(R.string.vpn_log_connection_error, e.localizedVpnMessage(this))
                )

                if (KillSwitchManager.isEnabled(this)) {
                    if (commandServer != null) {
                        enterKillSwitchMode(startId, config)
                    } else {
                        executor.execute { startKillSwitchTunnel(startId) }
                    }
                } else {
                    stopVpn(startId, startId)
                    VpnStatus.set(VpnConnectionState.ERROR)
                }

            } finally {
                isStarting = false
            }
        }
    }

    private fun confirmVpnConnected() {
        if (commandServer == null) return
        if (VpnStatus.state.value != VpnConnectionState.VERIFYING &&
            VpnStatus.state.value != VpnConnectionState.CONNECTED
        ) return

        VpnStatus.set(VpnConnectionState.CONNECTED)
        LauncherIconManager.showGreen(this)
        updateForegroundNotification(getString(R.string.vpn_service_running))
        DiagnosticLogStore.append(this, "Контрольный HTTP GET через VPN прошёл; доступность Telegram проверяется отдельно")
    }

    private fun releaseVpnResources() {
        stopHealthMonitor()
        stopPhysicalNetworkMonitor()

        singBoxLogClient
            ?.stop()

        singBoxLogClient =
            null

        try {
            commandServer
                ?.closeService()
        } catch (e: Exception) {
            Log.e(
                TAG,
                "closeService failed",
                e
            )
        }

        try {
            commandServer
                ?.close()
        } catch (e: Exception) {
            Log.e(
                TAG,
                "CommandServer close failed",
                e
            )
        }

        commandServer =
            null
        activeConfig = null

        try {
            tunDescriptor
                ?.close()
        } catch (e: Exception) {
            Log.e(
                TAG,
                "TUN close failed",
                e
            )
        }

        tunDescriptor =
            null
    }

    private fun stopVpn(
        stopStartId: Int,
        expectedSessionStartId: Int? = null
    ) {
        synchronized(this) {
            if (
                VpnLifecyclePolicy.isStaleStop(
                    expectedSessionStartId,
                    currentSessionStartId
                )
            ) {
                Log.d(
                    TAG,
                    "Ignoring stale VPN stop for session $expectedSessionStartId; current session is $currentSessionStartId"
                )

                return
            }

            cancelFailover()

            if (KillSwitchManager.isEnabled(this)) {
                enterKillSwitchMode(stopStartId, activeConfig)
                return
            }

            KillSwitchManager.setBlocking(this, false)
            releaseVpnResources()
            activeConfig = null

            currentSessionStartId = 0

            val serviceWillStop =
                stopSelfResult(stopStartId)

            if (serviceWillStop) {
                stopForeground(
                    STOP_FOREGROUND_REMOVE
                )
            }

            DiagnosticLogStore.append(
                this,
                getString(R.string.vpn_log_disconnected)
            )

            VpnStatus.setActiveConnectionId(
                null
            )

            VpnStatus.set(
                VpnConnectionState.DISCONNECTED
            )

            if (
                !AppVisibility.isForeground()
            ) {
                LauncherIconManager.showBlue(
                    this
                )
            }

            Log.d(
                TAG,
                "VPN stopped"
            )
        }
    }

    override fun onDestroy() {
        cancelFailover()
        synchronized(this) {
            releaseVpnResources()

            VpnStatus.setActiveConnectionId(
                null
            )

            if (
                VpnStatus.state.value !=
                VpnConnectionState.ERROR
            ) {
                VpnStatus.set(
                    VpnConnectionState.DISCONNECTED
                )
            }
        }

        executor.shutdownNow()
        failoverExecutor.shutdownNow()
        if (liveService === this) liveService = null

        super.onDestroy()
    }
    override fun onRevoke() {
        val sessionStartId =
            currentSessionStartId

        val stopStartId =
            latestServiceStartId

        if (sessionStartId != 0) {
            executor.execute {
                stopVpn(
                    stopStartId,
                    sessionStartId
                )
            }
        }

        super.onRevoke()
    }

    override fun onBind(
        intent: Intent?
    ): IBinder? {
        return super.onBind(intent)
    }

    // ------------------------------------------------------------
    // Foreground notification
    // ------------------------------------------------------------

    private fun createNotificationChannel() {
        val manager =
            getSystemService(
                NotificationManager::class.java
            )

        val channel =
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Pingwin VPN",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description =
                    getString(R.string.vpn_notification_channel_description)
            }

        manager.createNotificationChannel(
            channel
        )
    }

    private fun startForegroundNotification(
        text: String
    ) {
        startForeground(
            NOTIFICATION_ID,
            buildNotification(text)
        )
    }

    private fun updateForegroundNotification(
        text: String
    ) {
        val manager =
            getSystemService(
                NotificationManager::class.java
            )

        manager.notify(
            NOTIFICATION_ID,
            buildNotification(text)
        )
    }

    private fun buildNotification(
        text: String
    ): android.app.Notification {

        return NotificationCompat
            .Builder(
                this,
                NOTIFICATION_CHANNEL_ID
            )
            .setContentTitle(
                "Pingwin"
            )
            .setContentText(
                text
            )
            .setSmallIcon(
                android.R.drawable.stat_sys_warning
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    // ------------------------------------------------------------
    // PlatformInterface
    // ------------------------------------------------------------

    override fun usePlatformAutoDetectInterfaceControl(): Boolean {
        Log.d(TAG, "usePlatformAutoDetectInterfaceControl CALLED -> true")
        return true
    }

    override fun autoDetectInterfaceControl(
        fd: Int
    ) {
        val network =
            physicalDefaultNetwork

        Log.d(
            TAG,
            "autoDetectInterfaceControl: fd=$fd network=$network"
        )

        if (!protect(fd)) {
            Log.w(
                TAG,
                "protect($fd) returned false"
            )
        }

        if (network == null) {
            Log.e(
                TAG,
                "autoDetectInterfaceControl: no physical network for fd=$fd"
            )
            return
        }

        val duplicate =
            ParcelFileDescriptor.fromFd(fd)

        try {
            network.bindSocket(
                duplicate.fileDescriptor
            )

            Log.d(
                TAG,
                "Network.bindSocket OK: fd=$fd network=$network"
            )
        } catch (e: Exception) {
            Log.e(
                TAG,
                "Network.bindSocket failed: fd=$fd network=$network",
                e
            )
            throw e
        } finally {
            duplicate.close()
        }
    }

    override fun openTun(
        options: TunOptions
    ): Int {

        if (
            prepare(this) != null
        ) {
            error(
                "VPN permission has not been granted"
            )
        }

        val familySettings = NetworkSettingsStore.load(this)
        val builder =
            Builder()
                .setSession(
                    "NOVA VPN"
                )
                .setMtu(
                    options.mtu
                )

        val ipv4 =
            options.inet4Address

        while (ipv4.hasNext()) {
            val address =
                ipv4.next()

            if (familySettings.ipv4Enabled) {
                builder.addAddress(
                    address.address(),
                    address.prefix()
                )
            }
        }

        val ipv6 =
            options.inet6Address

        while (ipv6.hasNext()) {
            val address =
                ipv6.next()

            if (familySettings.ipv6Enabled) {
                builder.addAddress(
                    address.address(),
                    address.prefix()
                )
            }
        }

        if (
            options.autoRoute
        ) {

            val ipv4Routes = options.inet4RouteRange
            var hasIpv4Route = false
            while (ipv4Routes.hasNext()) {
                val route = ipv4Routes.next()
                if (familySettings.ipv4Enabled) {
                    builder.addRoute(route.address(), route.prefix())
                    hasIpv4Route = true
                }
            }
            if (familySettings.ipv4Enabled && !hasIpv4Route) {
                builder.addRoute("0.0.0.0", 0)
            }

            val ipv6Routes = options.inet6RouteRange
            var hasIpv6Route = false
            while (ipv6Routes.hasNext()) {
                val route = ipv6Routes.next()
                if (familySettings.ipv6Enabled) {
                    builder.addRoute(route.address(), route.prefix())
                    hasIpv6Route = true
                }
            }
            if (familySettings.ipv6Enabled && !hasIpv6Route) {
                builder.addRoute("::", 0)
            }
        }

        builder.addDnsServer("77.88.8.8")
        builder.addDnsServer("77.88.8.1")

        if (!KillSwitchManager.isBlocking(this)) {
            AppRoutingConfigurator.apply(
                this,
                builder,
                RoutingSettingsStore.load(this)
            )
        }

        val descriptor =
            builder.establish()
                ?: error(
                    "Android failed to establish VPN interface"
                )

        tunDescriptor =
            descriptor

        Log.d(
            TAG,
            "TUN established, fd=${descriptor.fd}"
        )

        return descriptor.fd
    }

    /*
     * On Android, do not use /proc to determine
     * the process that created the connection.
     */
    override fun useProcFS(): Boolean =
        false

    override fun includeAllNetworks(): Boolean =
        false

    override fun underNetworkExtension(): Boolean =
        false

    override fun clearDNSCache() {
    }

    override fun readWIFIState(): WIFIState? =
        null

    override fun localDNSTransport(): LocalDNSTransport? =
        null

    override fun systemCertificates(): StringIterator? =
        null

    @RequiresApi(Build.VERSION_CODES.Q)
    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        try {
            val uid =
                connectivityManager.getConnectionOwnerUid(
                    ipProtocol,
                    InetSocketAddress(
                        sourceAddress,
                        sourcePort
                    ),
                    InetSocketAddress(
                        destinationAddress,
                        destinationPort
                    )
                )

            if (uid == Process.INVALID_UID) {
                error(
                    "android: connection owner not found"
                )
            }

            val packages =
                packageManager.getPackagesForUid(
                    uid
                )

            return ConnectionOwner().apply {
                userId =
                    uid

                userName =
                    packages?.firstOrNull()
                        ?: ""

                setAndroidPackageNames(
                    StringArray(packages?.toList() ?: emptyList())
                )
            }

        } catch (e: Exception) {
            Log.e(
                TAG,
                "findConnectionOwner failed",
                e
            )

            throw e
        }
    }

    override fun getInterfaces(): NetworkInterfaceIterator {

        val result =
            mutableListOf<LibboxNetworkInterface>()

        for (
        network in
        connectivityManager.allNetworks
        ) {

            val properties =
                connectivityManager
                    .getLinkProperties(network)
                    ?: continue

            val capabilities =
                connectivityManager
                    .getNetworkCapabilities(network)
                    ?: continue

            val interfaceName =
                properties.interfaceName
                    ?: continue

            if (
                interfaceName.startsWith("tun") ||
                capabilities.hasTransport(
                    NetworkCapabilities.TRANSPORT_VPN
                )
            ) {
                continue
            }

            val interfaceIndex =
                resolveInterfaceIndex(
                    properties,
                    interfaceName
                )

            if (interfaceIndex <= 0) {
                Log.w(
                    TAG,
                    "Skipping interface $interfaceName: " +
                            "unable to resolve interface index"
                )
                continue
            }

            val boxInterface =
                LibboxNetworkInterface()

            boxInterface.name =
                interfaceName

            boxInterface.index =
                interfaceIndex

            boxInterface.mtu =
                if (properties.mtu > 0) {
                    properties.mtu
                } else {
                    1500
                }

            boxInterface.type =
                when {

                    capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_WIFI
                    ) ->
                        Libbox.InterfaceTypeWIFI

                    capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_CELLULAR
                    ) ->
                        Libbox.InterfaceTypeCellular

                    capabilities.hasTransport(
                        NetworkCapabilities.TRANSPORT_ETHERNET
                    ) ->
                        Libbox.InterfaceTypeEthernet

                    else ->
                        Libbox.InterfaceTypeOther
                }

            boxInterface.metered =
                !capabilities.hasCapability(
                    NetworkCapabilities
                        .NET_CAPABILITY_NOT_METERED
                )

            var flags = 0

            if (
                capabilities.hasCapability(
                    NetworkCapabilities
                        .NET_CAPABILITY_INTERNET
                )
            ) {
                flags =
                    flags or
                            OsConstants.IFF_UP or
                            OsConstants.IFF_RUNNING
            }

            boxInterface.flags =
                flags

            val addresses =
                properties
                    .linkAddresses
                    .mapNotNull { linkAddress ->
                        val host =
                            linkAddress.address.hostAddress
                                ?.substringBefore("%")

                        if (host.isNullOrBlank()) {
                            null
                        } else {
                            "$host/${linkAddress.prefixLength}"
                        }
                    }

            boxInterface.addresses =
                StringArray(addresses)

            val dnsServers =
                properties
                    .dnsServers
                    .mapNotNull {
                        it.hostAddress
                    }

            boxInterface.dnsServer =
                StringArray(dnsServers)

            Log.d(
                TAG,
                "Interface from LinkProperties: " +
                        "$interfaceName " +
                        "index=$interfaceIndex " +
                        "mtu=${boxInterface.mtu} " +
                        "type=${boxInterface.type} " +
                        "addresses=${addresses.size}"
            )

            result.add(
                boxInterface
            )
        }

        Log.d(
            TAG,
            "getInterfaces(): ${result.size} interfaces"
        )

        return InterfaceArray(
            result.iterator()
        )
    }

    override fun startDefaultInterfaceMonitor(
        listener: InterfaceUpdateListener?
    ) {
        if (listener == null) {
            return
        }

        Log.d(
            TAG,
            "libbox registered default interface listener"
        )

        interfaceListener =
            listener

        val network =
            physicalDefaultNetwork

        if (network != null) {
            notifyDefaultInterface(
                network
            )
        } else {
            Log.w(
                TAG,
                "No physical default network yet when libbox listener registered"
            )
        }
    }

    override fun closeDefaultInterfaceMonitor(
        listener: InterfaceUpdateListener?
    ) {
        Log.d(
            TAG,
            "libbox closed default interface listener"
        )

        if (
            interfaceListener === listener ||
            listener == null
        ) {
            interfaceListener =
                null
        }
    }

    private fun startPhysicalNetworkMonitor() {
        if (physicalNetworkCallback != null) {
            return
        }

        val current =
            connectivityManager.activeNetwork

        if (current != null) {
            val caps =
                connectivityManager
                    .getNetworkCapabilities(current)

            if (
                caps != null &&
                !caps.hasTransport(
                    NetworkCapabilities.TRANSPORT_VPN
                )
            ) {
                physicalDefaultNetwork =
                    current

                Log.d(
                    TAG,
                    "Captured physical network before VPN: $current"
                )
            }
        }

        val request =
            NetworkRequest
                .Builder()
                .addCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET
                )
                .addCapability(
                    NetworkCapabilities.NET_CAPABILITY_NOT_RESTRICTED
                )
                .build()

        val callback =
            object :
                ConnectivityManager.NetworkCallback() {

                override fun onAvailable(
                    network: Network
                ) {
                    val caps =
                        connectivityManager
                            .getNetworkCapabilities(network)

                    if (
                        caps?.hasTransport(
                            NetworkCapabilities.TRANSPORT_VPN
                        ) == true
                    ) {
                        Log.w(
                            TAG,
                            "Ignoring VPN network from physical monitor: $network"
                        )
                        return
                    }

                    physicalDefaultNetwork =
                        network

                    Log.d(
                        TAG,
                        "Physical network available: $network"
                    )

                    notifyDefaultInterface(
                        network
                    )
                }

                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: LinkProperties
                ) {
                    if (
                        network !=
                        physicalDefaultNetwork
                    ) {
                        return
                    }

                    Log.d(
                        TAG,
                        "Physical link properties: " +
                                "network=$network " +
                                "interface=${linkProperties.interfaceName}"
                    )

                    notifyDefaultInterface(
                        network
                    )
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities:
                    NetworkCapabilities
                ) {
                    if (
                        network !=
                        physicalDefaultNetwork
                    ) {
                        return
                    }

                    notifyDefaultInterface(
                        network
                    )
                }

                override fun onLost(
                    network: Network
                ) {
                    if (
                        network !=
                        physicalDefaultNetwork
                    ) {
                        return
                    }

                    Log.d(
                        TAG,
                        "Physical network lost: $network"
                    )

                    physicalDefaultNetwork =
                        null

                    interfaceListener
                        ?.updateDefaultInterface(
                            "",
                            -1,
                            false,
                            false
                        )
                }
            }

        physicalNetworkCallback =
            callback

        if (
            Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.S
        ) {
            connectivityManager
                .registerBestMatchingNetworkCallback(
                    request,
                    callback,
                    mainHandler
                )

            Log.d(
                TAG,
                "Registered best-matching physical network callback"
            )
        } else {
            connectivityManager
                .registerNetworkCallback(
                    request,
                    callback
                )

            Log.d(
                TAG,
                "Registered physical network callback"
            )
        }

        physicalDefaultNetwork
            ?.let {
                notifyDefaultInterface(
                    it
                )
            }
    }

    private fun resolveInterfaceIndex(
        properties: LinkProperties,
        interfaceName: String
    ): Int {
        val osIndex =
            try {
                Os.if_nametoindex(
                    interfaceName
                )
            } catch (e: Exception) {
                Log.w(
                    TAG,
                    "Os.if_nametoindex($interfaceName) failed",
                    e
                )
                0
            }

        if (osIndex > 0) {
            Log.d(
                TAG,
                "Interface index from Os: " +
                        "$interfaceName index=$osIndex"
            )
            return osIndex
        }

        for (linkAddress in properties.linkAddresses) {
            val address =
                linkAddress.address

            if (address is Inet6Address) {
                val scopeId =
                    address.scopeId

                Log.d(
                    TAG,
                    "IPv6 scope candidate: " +
                            "$interfaceName " +
                            "address=${address.hostAddress} " +
                            "scopeId=$scopeId"
                )

                if (scopeId > 0) {
                    Log.d(
                        TAG,
                        "Interface index from IPv6 scope: " +
                                "$interfaceName index=$scopeId"
                    )
                    return scopeId
                }
            }
        }

        Log.e(
            TAG,
            "Unable to resolve interface index for $interfaceName"
        )

        return 0
    }

    private fun notifyDefaultInterface(
        network: Network
    ) {
        val listener =
            interfaceListener
                ?: return

        val properties =
            connectivityManager
                .getLinkProperties(network)
                ?: run {
                    Log.w(
                        TAG,
                        "Default interface: LinkProperties unavailable " +
                                "for network=$network"
                    )
                    return
                }

        val interfaceName =
            properties.interfaceName

        if (interfaceName.isNullOrBlank()) {
            Log.w(
                TAG,
                "Default interface: interfaceName unavailable " +
                        "for network=$network"
            )
            return
        }

        if (
            interfaceName.startsWith("tun")
        ) {
            Log.w(
                TAG,
                "Ignoring VPN interface as physical default: $interfaceName"
            )
            return
        }

        /*
         * On some Honor devices, the rmnet interface name is visible via
         * ConnectivityManager, while NetworkInterface and if_nametoindex()
         * do not provide an index. In that case, use the numeric scopeId
         * of the IPv6 address from LinkProperties. For link-local IPv6,
         * it corresponds to the system interface index.
         */
        val interfaceIndex =
            resolveInterfaceIndex(
                properties,
                interfaceName
            )

        if (interfaceIndex <= 0) {
            Log.e(
                TAG,
                "Default interface unresolved: " +
                        "$interfaceName ifindex=$interfaceIndex"
            )
            return
        }

        Log.d(
            TAG,
            "Default physical interface BEFORE update: " +
                    "$interfaceName index=$interfaceIndex"
        )

        listener.updateDefaultInterface(
            interfaceName,
            interfaceIndex,
            false,
            false
        )

        Log.d(
            TAG,
            "Default physical interface AFTER update: " +
                    "$interfaceName index=$interfaceIndex"
        )
    }

    private fun stopPhysicalNetworkMonitor() {
        val callback =
            physicalNetworkCallback

        if (callback != null) {
            try {
                connectivityManager
                    .unregisterNetworkCallback(
                        callback
                    )
            } catch (_: Exception) {
            }
        }

        physicalNetworkCallback =
            null

        physicalDefaultNetwork =
            null

        interfaceListener =
            null
    }

    override fun sendNotification(
        notification: Notification?
    ) {
        Log.d(
            TAG,
            "libbox notification: " +
                    "${notification?.title}: " +
                    "${notification?.body}"
        )
    }

    // ------------------------------------------------------------
    // CommandServerHandler
    // ------------------------------------------------------------

    private fun createCommandServerHandler(
        sessionStartId: Int
    ): CommandServerHandler =
        object : CommandServerHandler {

            override fun serviceStop() {
                val stopStartId =
                    latestServiceStartId

                executor.execute {
                    stopVpn(
                        stopStartId,
                        sessionStartId
                    )
                }
            }

            override fun serviceReload() {
                Log.d(
                    TAG,
                    "serviceReload requested"
                )
            }

            override fun getSystemProxyStatus():
                    SystemProxyStatus? =
                null

            override fun setSystemProxyEnabled(
                isEnabled: Boolean
            ) {
            }

            override fun writeDebugMessage(
                message: String?
            ) {
                Log.d(
                    TAG,
                    message ?: ""
                )
            }
        }

    // ------------------------------------------------------------
    // libbox iterators
    // ------------------------------------------------------------

    private class InterfaceArray(
        private val iterator:
        Iterator<LibboxNetworkInterface>
    ) : NetworkInterfaceIterator {

        override fun hasNext(): Boolean =
            iterator.hasNext()

        override fun next():
                LibboxNetworkInterface =
            iterator.next()
    }

    private class StringArray(
        private val values: List<String>
    ) : StringIterator {
        private val iterator = values.iterator()

        override fun len(): Int =
            values.size

        override fun hasNext(): Boolean =
            iterator.hasNext()

        override fun next(): String =
            iterator.next()
    }


    // Recheck the tunnel once per minute. After two failures, rank the remaining
    // imported subscription nodes and reload sing-box with the next usable node.
    private fun startHealthMonitor() {
        stopHealthMonitor()
        healthFailures = 0
        val task = object : Runnable {
            override fun run() {
                val scheduledTask = this
                try {
                    failoverExecutor.execute worker@{
                        try {
                            if (healthRunnable !== scheduledTask || commandServer == null) return@worker
                            if (failoverInProgress) return@worker

                            val state = VpnStatus.state.value
                            if (state == VpnConnectionState.KILL_SWITCH_ACTIVE ||
                                state == VpnConnectionState.ERROR ||
                                state == VpnConnectionState.DISCONNECTED
                            ) return@worker

                            if (checkTunnelInternet()) {
                                healthFailures = 0
                                return@worker
                            }

                            healthFailures++
                            if (healthFailures >= HEALTH_FAILURES_THRESHOLD) {
                                healthFailures = 0
                                if (automaticFailoverAllowedForSession &&
                                    ConnectionStore.autoSelectionEnabled(this@AutoVlessVpnService)
                                ) {
                                    switchToNextSubscriptionNode()
                                } else {
                                    DiagnosticLogStore.append(
                                        this@AutoVlessVpnService,
                                        "Ручной режим: соединение нестабильно, но выбранный сервер оставлен без автоматической замены"
                                    )
                                    updateForegroundNotification("NOVA VPN · выбранный сервер · проблема с сетью")
                                }
                            }
                        } finally {
                            if (healthRunnable === scheduledTask) {
                                healthHandler.postDelayed(scheduledTask, 60_000L)
                            }
                        }
                    }
                } catch (error: Exception) {
                    Log.w(TAG, "Health monitor task could not be queued", error)
                }
            }
        }
        healthRunnable = task
        healthHandler.postDelayed(task, 60_000L)
    }

    private fun stopHealthMonitor() {
        healthRunnable?.let(healthHandler::removeCallbacks)
        healthRunnable = null
        healthFailures = 0
    }

    private fun checkTunnelInternet(): Boolean =
        TunnelConnectivityChecker.check(throughProxy = true, timeoutMs = 7_000L).ready

    private fun switchToNextSubscriptionNode() {
        val generation = synchronized(failoverLock) {
            if (failoverInProgress) return
            failoverInProgress = true
            failoverGeneration
        }

        fun cancelled(): Boolean = generation != failoverGeneration

        try {
            if (!automaticFailoverAllowedForSession ||
                !ConnectionStore.autoSelectionEnabled(this)
            ) {
                DiagnosticLogStore.append(this, "Автопереключение пропущено: включён ручной выбор сервера")
                return
            }

            val activeId = VpnStatus.activeConnectionId.value
            val allCandidates = ConnectionStore.loadSubscriptionCandidates(this)
                .filterNot { it.id == activeId }
            if (cancelled()) return

            if (allCandidates.isEmpty()) {
                finishFailoverWithFailure("Автопереключение: в выбранном режиме нет запасных узлов")
                return
            }

            val requestedCountryCode = ServerCountryRoutingStore.load(this)
            val candidatePool = if (requestedCountryCode == null) {
                spreadFailoverCandidates(allCandidates, MAX_FAILOVER_CANDIDATES)
            } else {
                val matching = ServerCountryCatalog.filterByCountry(allCandidates, requestedCountryCode)
                val matchingIds = matching.mapTo(HashSet()) { it.id }
                val unknown = allCandidates.filter {
                    ServerCountryCatalog.detect(it.name + " " + it.source) == null
                }
                val otherCountries = allCandidates.filter {
                    it.id !in matchingIds &&
                        ServerCountryCatalog.detect(it.name + " " + it.source) != null
                }
                (matching + unknown + otherCountries)
                    .distinctBy { it.id }
                    .take(MAX_FAILOVER_CANDIDATES)
            }
            if (cancelled()) return

            if (candidatePool.isEmpty()) {
                finishFailoverWithFailure("Автопереключение: список кандидатов пуст")
                return
            }

            if (requestedCountryCode != null &&
                ServerCountryCatalog.filterByCountry(allCandidates, requestedCountryCode).isEmpty()
            ) {
                DiagnosticLogStore.append(
                    this,
                    "Автопереключение: в названиях не найдено узлов страны $requestedCountryCode; фактическая страна будет проверена после запуска каждого кандидата"
                )
            }

            VpnStatus.set(VpnConnectionState.VERIFYING)
            updateForegroundNotification("Проверяю запасные серверы…")

            val pingResults = try {
                SubscriptionManager.pingCandidates(
                    candidatePool.take(MAX_FAILOVER_PROBES),
                    ::protect,
                    maxConcurrent = 8,
                    timeoutMs = 5_000L,
                    connectTimeoutMs = 1_800
                )
            } catch (error: Exception) {
                Log.w(TAG, "Failover ping failed; keeping subscription order", error)
                emptyList()
            }
            if (cancelled()) return

            val ranked = pingResults.map { it.connection }
            val rankedIds = ranked.mapTo(HashSet()) { it.id }
            val ordered = ranked + candidatePool.filterNot { it.id in rankedIds }

            DiagnosticLogStore.append(
                this,
                "Автопереключение: проверка ${pingResults.size} TCP-узлов; всего в очереди ${ordered.size}"
            )

            for (candidate in ordered) {
                if (cancelled()) return

                val config = try {
                    val profile = ConnectionProfileParser.parse(candidate.link)
                    val rawConfig = ConnectionConfigBuilder.build(
                        profile,
                        RoutingSettingsStore.load(this)
                    )
                    val networkConfig = NetworkConfigTransformer.apply(
                        rawConfig,
                        NetworkSettingsStore.load(this)
                    )
                    ConnectionPreferencesTransformer.apply(
                        networkConfig,
                        ConnectionPreferencesStore.load(this)
                    )
                } catch (error: Exception) {
                    Log.w(TAG, "Failover config build failed for ${candidate.name}", error)
                    continue
                }

                if (LibboxValidator.validate(config).isFailure || cancelled()) continue

                val applied = synchronized(this) {
                    val server = commandServer ?: return@synchronized false
                    if (cancelled()) return@synchronized false
                    try {
                        KillSwitchManager.setBlocking(this, false)
                        server.startOrReloadService(config, OverrideOptions())
                        activeConfig = config
                        true
                    } catch (error: Exception) {
                        Log.w(TAG, "Failover start failed for ${candidate.name}", error)
                        false
                    }
                }
                if (!applied) {
                    if (cancelled()) return
                    continue
                }

                var remaining = FAILOVER_TUNNEL_SETTLE_MS
                while (remaining > 0L && !cancelled()) {
                    val step = minOf(100L, remaining)
                    try {
                        Thread.sleep(step)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return
                    }
                    remaining -= step
                }
                if (cancelled()) return

                val probe = TunnelConnectivityChecker.check(
                    isCancelled = { cancelled() },
                    throughProxy = true,
                    timeoutMs = 7_000L
                )
                if (cancelled()) return
                if (!probe.ready) {
                    DiagnosticLogStore.append(this, "Запасной узел ${candidate.name}: нет подтверждённого интернет-трафика через VPN")
                    continue
                }

                val exitGeo = if (requestedCountryCode != null) {
                    ServerLocationLookup.lookupVpnExit(this, forceRefresh = true)
                } else {
                    null
                }
                if (cancelled()) return

                if (requestedCountryCode != null &&
                    !exitGeo?.countryCode.equals(requestedCountryCode, ignoreCase = true)
                ) {
                    val actual = exitGeo?.let { "${it.country} (${it.countryCode})" } ?: "не удалось определить"
                    DiagnosticLogStore.append(
                        this,
                        "Запасной узел ${candidate.name} отклонён: VPN-выход $actual, выбрана страна $requestedCountryCode"
                    )
                    continue
                }

                val settled = synchronized(this) {
                    if (cancelled() || commandServer == null) return@synchronized false
                    VpnStatus.setActiveConnectionId(candidate.id)
                    ConnectionStore.rememberSuccessful(this, candidate.id)
                    VpnStatus.set(VpnConnectionState.CONNECTED)
                    healthFailures = 0
                    LauncherIconManager.showGreen(this)
                    updateForegroundNotification("NOVA VPN · " + candidate.name)
                    DiagnosticLogStore.append(
                        this,
                        if (exitGeo != null) {
                            "Автопереключение: ${candidate.name}; фактический выход ${exitGeo.country} (${exitGeo.countryCode})"
                        } else {
                            "Автопереключение: " + candidate.name
                        }
                    )
                    true
                }
                if (settled) {
                    startHealthMonitor()
                    return
                }
                return
            }

            if (!cancelled()) {
                val countrySuffix = requestedCountryCode?.let { " в выбранной стране $it" } ?: ""
                finishFailoverWithFailure("Автопереключение: рабочий сервер$countrySuffix не найден")
            }
        } finally {
            synchronized(failoverLock) {
                failoverInProgress = false
            }
        }
    }

    private fun finishFailoverWithFailure(message: String) {
        DiagnosticLogStore.append(this, message)
        VpnStatus.setActiveConnectionId(null)
        if (KillSwitchManager.isEnabled(this)) {
            enterKillSwitchMode(currentSessionStartId, activeConfig)
        } else {
            VpnStatus.set(VpnConnectionState.ERROR)
        }
    }

    private fun reconnectFromKillSwitch(
        config: String,
        connectionId: String,
        startId: Int
    ) {
        cancelFailover()
        synchronized(this) {
            val server = commandServer ?: run {
                startVpn(config, connectionId, startId)
                return
            }
            if (isStarting) return
            isStarting = true
            currentSessionStartId = startId
            VpnStatus.setActiveConnectionId(connectionId)
            VpnStatus.set(VpnConnectionState.CONNECTING)
            try {
                if (LibboxValidator.validate(config).isFailure) {
                    throw IllegalArgumentException("Некорректная конфигурация сервера")
                }
                KillSwitchManager.setBlocking(this, false)
                server.startOrReloadService(config, OverrideOptions())
                activeConfig = config
                VpnStatus.set(VpnConnectionState.VERIFYING)
                updateForegroundNotification("Проверяю восстановленное подключение…")
                startHealthMonitor()
                DiagnosticLogStore.append(this, "Пробую восстановить VPN из режима Kill Switch")
            } catch (error: Exception) {
                Log.w(TAG, "Could not reconnect from Kill Switch", error)
                runCatching {
                    val blockConfig = KillSwitchManager.createBlockingConfig(config)
                    if (LibboxValidator.validate(blockConfig).isFailure) {
                        throw IllegalStateException("Некорректная конфигурация блокировки")
                    }
                    KillSwitchManager.setBlocking(this, true)
                    server.startOrReloadService(blockConfig, OverrideOptions())
                    activeConfig = config
                    VpnStatus.setActiveConnectionId(null)
                    VpnStatus.set(VpnConnectionState.KILL_SWITCH_ACTIVE)
                    updateForegroundNotification("NOVA Kill Switch · трафик заблокирован")
                    DiagnosticLogStore.append(this, "Восстановление не удалось; внутренняя блокировка включена")
                }.onFailure {
                    Log.e(TAG, "Unable to restore the block route", it)
                    VpnStatus.set(VpnConnectionState.ERROR)
                }
            } finally {
                isStarting = false
            }
        }
    }

    private fun enterKillSwitchMode(
        startId: Int,
        sourceConfig: String? = activeConfig
    ) {
        if (!KillSwitchManager.isEnabled(this)) {
            KillSwitchManager.setBlocking(this, false)
            stopVpn(startId)
            return
        }

        val server = commandServer
        if (server == null) {
            startKillSwitchTunnel(startId)
            return
        }

        try {
            val blockConfig = sourceConfig?.let {
                runCatching { KillSwitchManager.createBlockingConfig(it) }.getOrNull()
            }?.takeIf { LibboxValidator.validate(it).isSuccess }
                ?: KillSwitchManager.createBlockingOnlyConfig()

            if (LibboxValidator.validate(blockConfig).isFailure) {
                throw IllegalStateException("Конфигурация блокировки не прошла проверку")
            }

            KillSwitchManager.setBlocking(this, true)
            server.startOrReloadService(blockConfig, OverrideOptions())
            activeConfig = sourceConfig
            stopHealthMonitor()
            VpnStatus.setActiveConnectionId(null)
            VpnStatus.set(VpnConnectionState.KILL_SWITCH_ACTIVE)
            updateForegroundNotification("NOVA Kill Switch · весь трафик заблокирован")
            DiagnosticLogStore.append(
                this,
                "NOVA Kill Switch включён: VPN-интерфейс удерживается, трафик устройства отбрасывается"
            )
        } catch (error: Exception) {
            Log.e(TAG, "Unable to activate internal Kill Switch", error)
            runCatching {
                val emergencyConfig = KillSwitchManager.createBlockingOnlyConfig()
                if (LibboxValidator.validate(emergencyConfig).isFailure) {
                    throw IllegalStateException("Аварийный блокирующий конфиг не прошёл проверку")
                }
                KillSwitchManager.setBlocking(this, true)
                server.startOrReloadService(emergencyConfig, OverrideOptions())
                activeConfig = null
                stopHealthMonitor()
                VpnStatus.setActiveConnectionId(null)
                VpnStatus.set(VpnConnectionState.KILL_SWITCH_ACTIVE)
                updateForegroundNotification("NOVA Kill Switch · трафик заблокирован")
                DiagnosticLogStore.append(this, "Включён аварийный блокирующий TUN")
            }.onFailure { fallbackError ->
                KillSwitchManager.setBlocking(this, false)
                VpnStatus.set(VpnConnectionState.ERROR)
                DiagnosticLogStore.append(
                    this,
                    "Не удалось включить внутреннюю блокировку: ${fallbackError.localizedMessage ?: "ошибка TUN"}"
                )
            }
        }
    }

    private fun startKillSwitchTunnel(startId: Int) {
        synchronized(this) {
            if (commandServer != null) {
                enterKillSwitchMode(startId, activeConfig)
                return
            }
            if (isStarting) return

            isStarting = true
            currentSessionStartId = startId
            try {
                KillSwitchManager.setBlocking(this, true)
                VpnStatus.set(VpnConnectionState.CONNECTING)
                val server = CommandServer(createCommandServerHandler(startId), this)
                commandServer = server
                server.start()
                startPhysicalNetworkMonitor()

                val blockConfig = KillSwitchManager.createBlockingOnlyConfig()
                if (LibboxValidator.validate(blockConfig).isFailure) {
                    throw IllegalStateException("Конфигурация блокировки не прошла проверку")
                }
                server.startOrReloadService(blockConfig, OverrideOptions())
                activeConfig = null
                singBoxLogClient = SingBoxLogClient(this).also { it.start() }
                stopHealthMonitor()
                VpnStatus.setActiveConnectionId(null)
                VpnStatus.set(VpnConnectionState.KILL_SWITCH_ACTIVE)
                updateForegroundNotification("NOVA Kill Switch · весь трафик заблокирован")
                DiagnosticLogStore.append(this, "Аварийный блокирующий TUN запущен внутри NOVA")
            } catch (error: Exception) {
                Log.e(TAG, "Failed to create internal Kill Switch TUN", error)
                KillSwitchManager.setBlocking(this, false)
                releaseVpnResources()
                currentSessionStartId = 0
                VpnStatus.set(VpnConnectionState.ERROR)
                DiagnosticLogStore.append(this, "Не удалось поднять внутренний блокирующий TUN")
            } finally {
                isStarting = false
            }
        }
    }

    private fun spreadFailoverCandidates(
        candidates: List<SavedConnection>,
        limit: Int
    ): List<SavedConnection> {
        if (candidates.size <= limit) return candidates
        val result = ArrayList<SavedConnection>(limit)
        val known = HashSet<String>(limit)
        for (index in 0 until limit) {
            val position = (((index + 0.5) * candidates.size) / limit)
                .toInt()
                .coerceIn(0, candidates.lastIndex)
            val candidate = candidates[position]
            if (known.add(candidate.id)) result += candidate
        }
        return result
    }

}
