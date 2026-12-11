package dev.cowarp

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.util.TypedValue
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

/** Picks the apps whose traffic skips the VPN (e.g. Chinese video apps). */
class AppsActivity : Activity() {
    private lateinit var prefs: Prefs
    private var changed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val apps = launchableApps()
        val skip = prefs.skipApps.toMutableSet()

        val title = TextView(this).apply {
            setText(R.string.apps)
            setTextColor(getColor(R.color.text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            setPadding(0, 0, 0, dp(16))
        }
        val list = ListView(this).apply {
            choiceMode = ListView.CHOICE_MODE_MULTIPLE
            adapter = ArrayAdapter(
                this@AppsActivity,
                android.R.layout.simple_list_item_multiple_choice,
                apps.map { it.first },
            )
            apps.forEachIndexed { i, (_, pkg) -> setItemChecked(i, pkg in skip) }
            setOnItemClickListener { _, _, i, _ ->
                val pkg = apps[i].second
                if (isItemChecked(i)) skip += pkg else skip -= pkg
                prefs.skipApps = skip
                changed = true
            }
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(64), dp(40), dp(64), dp(24))
                addView(title)
                addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            },
        )
        list.requestFocus()
    }

    override fun onPause() {
        // A running VPN is set up again without (or with) those apps.
        if (changed && prefs.vpnOn) WarpVpnService.start(this)
        changed = false
        super.onPause()
    }

    /** (label, package) of the apps a launcher shows, TV or phone, sorted by label. */
    private fun launchableApps(): List<Pair<String, String>> {
        val pm = packageManager
        return listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            .flatMap { pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != packageName }
            .distinctBy { it.packageName }
            .map { it.loadLabel(pm).toString() to it.packageName }
            .sortedBy { it.first.lowercase() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
