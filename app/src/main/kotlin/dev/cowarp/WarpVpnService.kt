package dev.cowarp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import dev.cowarp.tunnel.Listener
import dev.cowarp.tunnel.Protector
import dev.cowarp.tunnel.Tunnel
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/**
 * The VPN: Android's tun device, carried to Cloudflare by the Go tunnel
 * (usque). Started (or restarted, after a settings change) with [start];
 * stopped with [stop].
 */
class WarpVpnService : VpnService() {
    companion object {
        private const val ACTION_STOP = "dev.cowarp.STOP"
        private const val MTU = 1280
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL = "vpn"

        // The watchdog, as cos-warp-watchdog: every 30 s, ask Cloudflare
        // whether traffic comes through WARP; after 3 failures, reconnect.
        private const val CHECK_URL = "https://1.1.1.1/cdn-cgi/trace"
        private const val CHECK_EVERY_S = 30L
        private const val CHECK_FAILURES = 3

        /**
         * Starts and stops the tunnel, one thing at a time, off the main
         * thread. One for the process, not per service instance: switching
         * off and on again, the old instance's stop runs before the new
         * one's start.
         */
        private val worker = Executors.newSingleThreadExecutor()

        fun start(context: Context) {
            val intent = Intent(context, WarpVpnService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, WarpVpnService::class.java).setAction(ACTION_STOP))
        }
    }

    private lateinit var prefs: Prefs
    private var watchdog: ScheduledExecutorService? = null
    @Volatile
    private var tunnelUp = false

    /** The networks the tunnel can run over (not VPNs). */
    private val networks = mutableSetOf<Network>()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val protector = object : Protector {
        override fun protect(fd: Int) = this@WarpVpnService.protect(fd)
    }

    private val listener = object : Listener {
        override fun onState(state: String) {
            Status.setState(state)
            if (tunnelUp) notificationManager().notify(NOTIFICATION_ID, notification(state))
        }

        override fun onLog(line: String) = Status.log(line)
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        if (Build.VERSION.SDK_INT >= 26) {
            notificationManager().createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_LOW),
            )
        }
        watchNetworks()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Stopping (sent with startService, so no need to go foreground), or
        // restarted by Android after the switch was turned off.
        if (intent?.action == ACTION_STOP || (intent == null && !prefs.vpnOn)) {
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground()
        worker.execute(::bringUp)
        return START_STICKY
    }

    private fun goForeground() {
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification(Tunnel.StateConnecting), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notification(Tunnel.StateConnecting))
            }
        } catch (e: Exception) {
            // Android 12+ can refuse from the background (e.g. a restart after
            // the process was killed); the running VPN keeps the process up anyway.
            Status.log("can't run in the foreground: $e")
        }
    }

    override fun onRevoke() {
        Status.log("Android took the VPN away (another VPN app, or its permission removed)")
        prefs.vpnOn = false
        super.onRevoke() // stops the service
    }

    override fun onDestroy() {
        watchdog?.shutdownNow()
        networkCallback?.let { connectivity().unregisterNetworkCallback(it) }
        tunnelUp = false
        worker.execute { Tunnel.stop() }
        super.onDestroy()
    }

    /** Sets up (or replaces) the VPN interface and starts the tunnel on it. */
    private fun bringUp() {
        val config = Account.load(this)
        if (config == null) {
            Status.log("no WARP account: register one first")
            return giveUp()
        }
        val account = JSONObject(config)
        val ipv4 = account.getString("ipv4")
        val ipv6 = account.optString("ipv6")
        val tun = establish(ipv4, ipv6, Routes.Plan.FULL)
            ?: establish(ipv4, ipv6, Routes.Plan.COMPACT)
            ?: return giveUp()
        try {
            Tunnel.start(config, tun.detachFd(), MTU, protector, listener)
        } catch (e: Exception) {
            Status.log("tunnel: ${e.message}")
            return giveUp()
        }
        tunnelUp = true
        startWatchdog()
    }

    private fun establish(ipv4: String, ipv6: String, plan: Routes.Plan): ParcelFileDescriptor? {
        val hasIpv6 = ipv6.isNotEmpty()
        val builder = Builder()
            .setSession("Cloudflare WARP")
            .setMtu(MTU)
            .addAddress(ipv4, 32)
            .addDnsServer("1.1.1.1")
            .addDnsServer("1.0.0.1")
        if (hasIpv6) builder.addAddress(ipv6, 128).addDnsServer("2606:4700:4700::1111")
        val routes = Routes.apply(builder, this, prefs.chinaDirect, hasIpv6, plan)
        for (app in prefs.skipApps) {
            try {
                builder.addDisallowedApplication(app)
            } catch (_: PackageManager.NameNotFoundException) {
                // Uninstalled since it was picked.
            }
        }
        if (Build.VERSION.SDK_INT >= 29) builder.setMetered(false)
        builder.setConfigureIntent(openApp())
        return try {
            val tun = builder.establish()
            if (tun == null) Status.log("the VPN isn't allowed: open cowarp and turn it on") else Status.log(routes)
            tun
        } catch (e: Exception) {
            Status.log("can't set up the VPN with the ${plan.name.lowercase()} China list: $e")
            null
        }
    }

    /** From the worker: the VPN can't run; stop, leaving the switch as it is. */
    private fun giveUp() {
        Status.setState(Tunnel.StateStopped)
        stopSelf()
    }

    private fun startWatchdog() {
        watchdog?.shutdownNow()
        var failures = 0
        watchdog = Executors.newSingleThreadScheduledExecutor().apply {
            scheduleWithFixedDelay({
                if (!hasNetwork()) {
                    failures = 0
                } else if (warpOn()) {
                    if (failures > 0) Status.log("tunnel check ok")
                    failures = 0
                } else if (++failures < CHECK_FAILURES) {
                    Status.log("tunnel check failed ($failures)")
                } else {
                    Status.log("tunnel check failed ($failures): reconnecting")
                    failures = 0
                    Tunnel.reconnect()
                }
            }, CHECK_EVERY_S, CHECK_EVERY_S, TimeUnit.SECONDS)
        }
    }

    /** Whether Cloudflare sees this request come through WARP (it goes through the VPN). */
    private fun warpOn(): Boolean = try {
        val c = URL(CHECK_URL).openConnection() as HttpsURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.useCaches = false
        try {
            c.inputStream.bufferedReader().useLines { lines -> lines.any { it == "warp=on" } }
        } finally {
            c.disconnect()
        }
    } catch (_: IOException) {
        false
    }

    private fun hasNetwork() = synchronized(networks) { networks.isNotEmpty() }

    /** Tracks the networks under the VPN; when one comes back after none, reconnects at once. */
    private fun watchNetworks() {
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val wasNone = synchronized(networks) { networks.isEmpty().also { networks += network } }
                if (wasNone && tunnelUp) {
                    Status.log("network back: reconnecting")
                    Tunnel.reconnect()
                }
            }

            override fun onLost(network: Network) {
                synchronized(networks) { networks -= network }
            }
        }
        connectivity().registerNetworkCallback(request, callback)
        networkCallback = callback
    }

    private fun connectivity() = getSystemService(ConnectivityManager::class.java)

    private fun notificationManager() = getSystemService(NotificationManager::class.java)

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun notification(state: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_title, stateLabel(this, state)))
            .setContentIntent(openApp())
            .setOngoing(true)
            .build()
    }
}

fun stateLabel(context: Context, state: String): String = context.getString(
    when (state) {
        Tunnel.StateConnected -> R.string.state_connected
        Tunnel.StateConnecting -> R.string.state_connecting
        else -> R.string.state_off
    },
)
