package dev.cowarp

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.cowarp.tunnel.Tunnel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The user's settings. */
class Prefs(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("cowarp", Context.MODE_PRIVATE)

    /** The VPN switch: on means keep it up, and start it at boot. */
    var vpnOn: Boolean
        get() = p.getBoolean("vpn_on", false)
        set(v) = p.edit().putBoolean("vpn_on", v).apply()

    var chinaDirect: Boolean
        get() = p.getBoolean("china_direct", true)
        set(v) = p.edit().putBoolean("china_direct", v).apply()

    /** Packages whose traffic skips the VPN. */
    var skipApps: Set<String>
        get() = p.getStringSet("skip_apps", emptySet())!!.toSet()
        set(v) = p.edit().putStringSet("skip_apps", v).apply()
}

/**
 * The WARP account: usque's usque.json, in the app's private files. It
 * holds the account's private key, so it never leaves the device.
 */
object Account {
    private const val FILE = "usque.json"

    private fun file(context: Context) = File(context.filesDir, FILE)

    fun exists(context: Context) = file(context).exists()

    fun load(context: Context): String? = file(context).takeIf { it.exists() }?.readText()

    private fun save(context: Context, json: String) {
        val target = file(context)
        val tmp = File(target.path + ".tmp")
        tmp.writeText(json)
        check(tmp.renameTo(target)) { "can't save $FILE" }
    }

    /** Registers a new account for this device (network; not on the main thread). */
    fun register(context: Context) {
        save(context, Tunnel.register("cowarp ${Build.MODEL}"))
        Status.log("registered a WARP account")
    }

    /**
     * Takes a usque.json pushed with adb to the app's external files
     * (/sdcard/Android/data/dev.cowarp/files/usque.json) as the account,
     * and deletes it there. Null if there's none; else null on success or
     * the reason it can't be used.
     */
    fun importPushed(context: Context): Result<Unit>? {
        val pushed = File(context.getExternalFilesDir(null) ?: return null, FILE)
        if (!pushed.exists()) return null
        return try {
            val json = pushed.readText()
            Tunnel.checkConfig(json)
            save(context, json)
            Status.log("imported a WARP account from usque.json")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            pushed.delete()
        }
    }
}

/** The tunnel's state and log, shown by the app. */
object Status {
    private val main = Handler(Looper.getMainLooper())
    private val lines = ArrayDeque<String>()
    private val observers = mutableListOf<() -> Unit>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** One of Tunnel.StateConnecting, StateConnected, StateStopped. */
    @Volatile
    var state: String = Tunnel.StateStopped
        private set

    fun setState(s: String) {
        state = s
        changed()
    }

    fun log(line: String) {
        Log.i("cowarp", line)
        synchronized(lines) {
            lines.addLast("${time.format(Date())} $line")
            while (lines.size > 200) lines.removeFirst()
        }
        changed()
    }

    fun lines(): List<String> = synchronized(lines) { lines.toList() }

    /** Main thread only. */
    fun observe(o: () -> Unit) {
        observers += o
    }

    fun unobserve(o: () -> Unit) {
        observers -= o
    }

    private fun changed() {
        main.post { observers.toList().forEach { it() } }
    }
}
