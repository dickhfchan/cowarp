package dev.cowarp

import android.content.Context
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build

/**
 * What goes through the VPN: everything, except the local network and, with
 * "China direct", China's ranges (APNIC's allocations to CN, from cos's
 * pmos/china-ipv{4,6}.txt). Cloudflare's MASQUE endpoint needs no route of
 * its own: the tunnel's socket is protected (VpnService.protect).
 */
object Routes {
    /** Local, link-local, multicast: casting and the LAN keep working. */
    private val LAN_V4 = listOf(
        "10.0.0.0/8", "100.64.0.0/10", "127.0.0.0/8", "169.254.0.0/16",
        "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/4", "240.0.0.0/4",
    ).map(Cidr::parse)
    private val LAN_V6 = listOf("fc00::/7", "fe80::/10", "ff00::/8").map(Cidr::parse)

    /**
     * FULL: all of China's ranges (5,499 IPv4, 2,019 IPv6).
     * COMPACT: IPv4 ranges of /20 or bigger only (1,672, 99% of China's
     * addresses), for when the full list is too much for Android: a VPN's
     * routes go to the system in one binder call, at most 1 MB.
     */
    enum class Plan { FULL, COMPACT }

    private const val COMPACT_V4_MAX_LENGTH = 20

    private fun china(context: Context, file: String): List<Cidr> =
        context.assets.open(file).bufferedReader().useLines { lines ->
            lines.map(String::trim).filter(String::isNotEmpty).map(Cidr::parse).toList()
        }

    /** Adds the routes to [builder]; returns a line for the log. */
    fun apply(builder: VpnService.Builder, context: Context, chinaDirect: Boolean, ipv6: Boolean, plan: Plan): String {
        var skip4 = LAN_V4
        var skip6 = LAN_V6
        if (chinaDirect) {
            val china4 = china(context, "china-ipv4.txt")
            skip4 = skip4 + if (plan == Plan.FULL) china4 else china4.filter { it.length <= COMPACT_V4_MAX_LENGTH }
            skip6 = skip6 + china(context, "china-ipv6.txt")
        }

        if (Build.VERSION.SDK_INT >= 33) {
            builder.addRoute("0.0.0.0", 0)
            skip4.forEach { builder.excludeRoute(IpPrefix(it.address, it.length)) }
            if (ipv6) {
                builder.addRoute("::", 0)
                skip6.forEach { builder.excludeRoute(IpPrefix(it.address, it.length)) }
            }
            val n = skip4.size + if (ipv6) skip6.size else 0
            return "routes: everything but $n ranges (${plan.name.lowercase()} China list)"
        }

        // Android before 13: add the complement. China's IPv6 complement
        // would be 15,000 routes, so on these, IPv6 only skips the LAN.
        if (plan == Plan.FULL && chinaDirect) {
            skip4 = skip4.filter { it.length <= COMPACT_V4_MAX_LENGTH || it in LAN_V4 }
        }
        val routes4 = Cidrs.complement(skip4, 32)
        routes4.forEach { builder.addRoute(it.address, it.length) }
        var n = routes4.size
        if (ipv6) {
            val routes6 = Cidrs.complement(LAN_V6, 128)
            routes6.forEach { builder.addRoute(it.address, it.length) }
            n += routes6.size
        }
        return "routes: $n (Android ${Build.VERSION.RELEASE}: no route exclusion, compact China list)"
    }
}
