package app.peko.focus

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.widget.*

class MainActivity : Activity() {
    private lateinit var focus: Focus
    private var live: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val s = focus.session
            if (s.running && s.end <= System.currentTimeMillis()) { focus.sync(); render() }
            live?.text = status()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        focus = Focus(this)
        if (state == null) link(intent)
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); link(intent) }
    override fun onResume() { super.onResume(); focus.sync(); render(); handler.post(tick) }
    override fun onPause() { handler.removeCallbacks(tick); super.onPause() }

    /** Any web page can open peko:// links, so each one needs a confirming tap. */
    private fun link(i: Intent) {
        val u = i.data?.takeIf { it.scheme == "peko" } ?: return
        val secs = u.getQueryParameter("secs")?.toLongOrNull() ?: 0
        val (question, action) = when (u.host) {
            "run" -> if (secs in 1..28800) "Focus for ${clock(secs * 1000)}?" to { focus.run(secs * 1000) } else return
            "pause" -> "Pause focus?" to { focus.pause() }
            "end" -> "End focus?" to { focus.end() }
            else -> return
        }
        if (u.host == "run" && !focus.hasDnd()) { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); return }
        AlertDialog.Builder(this).setMessage(question)
            .setPositiveButton("Yes") { _, _ -> action(); render(); moveTaskToBack(true) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun open(action: String) = startActivity(Intent(action))
    private fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    private fun name(p: String) = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
    } catch (e: Exception) { p }

    private fun status(): String {
        val s = focus.session
        val head = when {
            s.running -> "Focusing: ${clock(maxOf(0, s.end - System.currentTimeMillis()))} left"
            s.paused -> "Paused: ${clock(s.left)} left"
            else -> "No session"
        }
        val rows = if (!focus.hasUsage()) "Usage tracking off" else focus.report().entries
            .sortedByDescending { it.value }.joinToString("\n") { "${name(it.key)}: ${clock(it.value)}" }
            .ifEmpty { "No selected app use recorded" }
        return "$head\nPEKO DND mode: ${focus.dndStatus()}\n\nDistractions (detected, NOT blocked)\n$rows"
    }

    private fun chooseApps() {
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(main, 0).map { it.activityInfo.packageName }
            .distinct().filter { it != packageName }.sortedBy { name(it).lowercase() }
        val picked = focus.prefs.getStringSet("apps", emptySet())!!.toMutableSet()
        AlertDialog.Builder(this).setTitle("Distracting apps")
            .setMultiChoiceItems(apps.map { name(it) as CharSequence }.toTypedArray(),
                BooleanArray(apps.size) { apps[it] in picked }) { _, i, on ->
                if (on) picked.add(apps[i]) else picked.remove(apps[i])
            }
            .setPositiveButton("Save") { _, _ -> focus.prefs.edit().putStringSet("apps", picked).apply(); render() }
            .show()
    }

    private fun render() {
        val s = focus.session
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(48, 48, 48, 48) }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 18f; setPadding(0, 16, 0, 16) }.also { box.addView(it) }
        fun button(t: String, f: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        live = label(status())
        if (s.running) button("Pause") { focus.pause(); render() }
        if (s.paused && focus.hasDnd()) button("Resume") { focus.run(focus.session.left); render() }
        if (s.running || s.paused) button("End") { focus.end(); render() }
        else if (focus.hasDnd()) button("Start 25 minutes") { focus.run(1_500_000); render() }

        label("Permissions\nDND access (required): ${yes(focus.hasDnd())}\nExact alarms (recommended): ${yes(focus.hasExact())}\nUsage access (optional): ${yes(focus.hasUsage())}")
        button("DND access") { open(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS) }
        if (!focus.hasExact()) button("Allow exact alarms") {
            startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
        }
        button("Usage access (lets PEKO see which apps you use)") { open(Settings.ACTION_USAGE_ACCESS_SETTINGS) }
        button("Choose distracting apps") { chooseApps() }
        label("To block apps, turn on Android's own Focus mode: Settings > Digital Wellbeing. PEKO cannot switch it on or check it.")
        button("Open Android Settings") { open(Settings.ACTION_SETTINGS) }
        label("Alarms and media stay on. Also allow:")
        listOf("calls" to "Starred callers", "messages" to "Starred messages", "repeat" to "Repeat callers").forEach { (k, t) ->
            box.addView(Switch(this).apply {
                text = t; isChecked = focus.prefs.getBoolean(k, true); isEnabled = !s.running && !s.paused
                setOnCheckedChangeListener { _, on -> focus.prefs.edit().putBoolean(k, on).putBoolean("dirty", true).apply() }
            })
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box) })
    }
    private fun yes(b: Boolean) = if (b) "granted" else "not granted"
}
