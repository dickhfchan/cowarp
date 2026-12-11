package dev.cowarp

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService

/**
 * Starts the VPN at boot, and again after the app is updated, if its
 * switch is on. Always-on VPN settings are usually hidden on TVs.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (!Prefs(context).vpnOn || !Account.exists(context)) return
        if (VpnService.prepare(context) != null) {
            Status.log("at boot: the VPN isn't allowed any more; open cowarp and turn it on")
            return
        }
        WarpVpnService.start(context)
    }
}
