package dev.cowarp

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import dev.cowarp.tunnel.Tunnel

/** The one screen: the VPN switch and its settings, moved through with the D-pad. */
class MainActivity : Activity() {
    private companion object {
        const val REQUEST_VPN = 1
    }

    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var valueVpn: TextView
    private lateinit var valueChina: TextView
    private lateinit var valueApps: TextView
    private lateinit var valueAccount: TextView
    private lateinit var log: TextView

    @Volatile
    private var registering = false
    private val refresh = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)
        status = findViewById(R.id.status)
        valueVpn = findViewById(R.id.value_vpn)
        valueChina = findViewById(R.id.value_china)
        valueApps = findViewById(R.id.value_apps)
        valueAccount = findViewById(R.id.value_account)
        log = findViewById(R.id.log)

        val rowVpn = findViewById<View>(R.id.row_vpn)
        rowVpn.setOnClickListener { toggleVpn() }
        findViewById<View>(R.id.row_china).setOnClickListener {
            prefs.chinaDirect = !prefs.chinaDirect
            restartIfOn()
            render()
        }
        findViewById<View>(R.id.row_apps).setOnClickListener {
            startActivity(Intent(this, AppsActivity::class.java))
        }
        findViewById<View>(R.id.row_account).setOnClickListener { askRegister() }
        rowVpn.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        Status.observe(refresh)
        Account.importPushed(this)?.let { result ->
            result.onSuccess {
                toast(getString(R.string.imported))
                restartIfOn()
            }.onFailure { toast(getString(R.string.import_failed, it.message)) }
        }
        render()
    }

    override fun onPause() {
        Status.unobserve(refresh)
        super.onPause()
    }

    private fun toggleVpn() {
        if (prefs.vpnOn) {
            prefs.vpnOn = false
            WarpVpnService.stop(this)
        } else if (!Account.exists(this)) {
            askRegister()
            return
        } else {
            // Android asks the user once whether this app may be a VPN.
            val consent = VpnService.prepare(this)
            if (consent != null) {
                startActivityForResult(consent, REQUEST_VPN)
                return
            }
            turnOn()
        }
        render()
    }

    @Deprecated("Activity result API needs AndroidX; this app has no dependencies")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_VPN) return
        if (resultCode == RESULT_OK) turnOn() else toast(getString(R.string.consent_refused))
        render()
    }

    private fun turnOn() {
        prefs.vpnOn = true
        WarpVpnService.start(this)
    }

    /** Settings changed: a running VPN is set up again with them. */
    private fun restartIfOn() {
        if (prefs.vpnOn) WarpVpnService.start(this)
    }

    private fun askRegister() {
        if (registering) return
        val replacing = Account.exists(this)
        AlertDialog.Builder(this)
            .setTitle(if (replacing) R.string.replace_title else R.string.register_title)
            .setMessage(if (replacing) R.string.replace_message else R.string.register_message)
            .setPositiveButton(if (replacing) R.string.replace else R.string.register) { _, _ -> register() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun register() {
        registering = true
        render()
        Thread {
            val error = try {
                Account.register(this)
                null
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
            runOnUiThread {
                registering = false
                if (error != null) {
                    Status.log("registering failed: $error")
                    toast(getString(R.string.register_failed, error))
                } else {
                    restartIfOn()
                }
                render()
            }
        }.start()
    }

    private fun render() {
        val hasAccount = Account.exists(this)
        val state = Status.state
        status.text = if (!hasAccount) getString(R.string.state_no_account) else stateLabel(this, state)
        status.setTextColor(
            getColor(
                when {
                    !hasAccount -> R.color.bad
                    state == Tunnel.StateConnected -> R.color.good
                    state == Tunnel.StateConnecting -> R.color.busy
                    else -> R.color.text_dim
                },
            ),
        )
        valueVpn.setText(if (prefs.vpnOn) R.string.on else R.string.off)
        valueChina.setText(if (prefs.chinaDirect) R.string.on else R.string.off)
        val skipped = prefs.skipApps.size
        valueApps.text = if (skipped == 0) getString(R.string.none) else skipped.toString()
        valueAccount.setText(
            when {
                registering -> R.string.account_registering
                hasAccount -> R.string.account_registered
                else -> R.string.account_none
            },
        )
        log.text = Status.lines().takeLast(30).joinToString("\n")
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
