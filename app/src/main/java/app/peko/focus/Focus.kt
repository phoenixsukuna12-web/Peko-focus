package app.peko.focus

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Process
import android.service.notification.Condition
import android.service.notification.ZenPolicy

/** Only ever switches PEKO's own DND rule; the user's DND settings are never written. */
class Focus(private val c: Context) {
    private val nm = c.getSystemService(NotificationManager::class.java)
    private val am = c.getSystemService(AlarmManager::class.java)
    val prefs: SharedPreferences = c.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val cid = Uri.parse("condition://app.peko.focus/session")

    var session: Session
        get() = Session(prefs.getLong("end", 0), prefs.getLong("left", 0),
            prefs.getString("segs", "")!!.split(",").filter { it.isNotEmpty() }
                .map { s -> s.split("-").let { Seg(it[0].toLong(), it[1].toLong()) } })
        private set(s) = prefs.edit().putLong("end", s.end).putLong("left", s.left)
            .putString("segs", s.segs.joinToString(",") { "${it.from}-${it.to}" }).apply()

    fun hasDnd() = nm.isNotificationPolicyAccessGranted
    fun hasExact() = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
    fun hasUsage() = c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

    fun dndStatus(): String {
        if (!hasDnd()) return "no access"
        if (Build.VERSION.SDK_INT < 35) return if (session.running) "requested on" else "off"
        val id = prefs.getString("rule", null) ?: return "not created yet"
        val rule = nm.getAutomaticZenRule(id) ?: return "not created yet"
        if (!rule.isEnabled) return "disabled in Android settings"
        return if (nm.getAutomaticZenRuleState(id) == Condition.STATE_TRUE) "ACTIVE" else "off"
    }

    private fun rule(): AutomaticZenRule {
        fun people(k: String) =
            if (prefs.getBoolean(k, true)) ZenPolicy.PEOPLE_TYPE_STARRED else ZenPolicy.PEOPLE_TYPE_NONE
        val policy = ZenPolicy.Builder().allowAlarms(true).allowMedia(true).allowSystem(false)
            .allowCalls(people("calls")).allowMessages(people("messages"))
            .allowRepeatCallers(prefs.getBoolean("repeat", true))
            .allowReminders(false).allowEvents(false).build()
        return AutomaticZenRule("PEKO Focus", null, ComponentName(c, MainActivity::class.java),
            cid, policy, NotificationManager.INTERRUPTION_FILTER_PRIORITY, true)
    }

    private fun setDnd(on: Boolean) {
        if (!hasDnd()) return
        var id = prefs.getString("rule", null)
        if (id == null || nm.getAutomaticZenRule(id) == null) {
            if (!on) return
            id = nm.addAutomaticZenRule(rule())
            prefs.edit().putString("rule", id).putBoolean("dirty", false).apply()
        } else if (prefs.getBoolean("dirty", false)) {
            nm.updateAutomaticZenRule(id, rule())
            prefs.edit().putBoolean("dirty", false).apply()
        }
        val state = if (on) Condition.STATE_TRUE else Condition.STATE_FALSE
        nm.setAutomaticZenRuleState(id!!, Condition(cid, "PEKO Focus", state))
    }

    private fun alarm() = PendingIntent.getBroadcast(c, 1, Intent(c, FocusReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun run(ms: Long) {
        if (!hasDnd() || ms <= 0) return
        session = session.run(System.currentTimeMillis(), ms); sync()
    }
    fun pause() { session = session.pause(System.currentTimeMillis()); sync() }
    fun end() { session = session.finish(System.currentTimeMillis()); sync() }

    /** Makes DND and the end alarm match the stored session. Safe to repeat. */
    fun sync() {
        var s = session
        val now = System.currentTimeMillis()
        if (s.running && s.end <= now) { s = s.finish(now); session = s }
        am.cancel(alarm())
        setDnd(s.running)
        if (!s.running) return
        if (hasExact()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.end, alarm())
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, s.end, alarm())
    }

    fun report(): Map<String, Long> {
        val s = session
        val first = s.segs.firstOrNull() ?: return emptyMap()
        val now = System.currentTimeMillis()
        val q = c.getSystemService(UsageStatsManager::class.java).queryEvents(first.from - 21_600_000, now)
        val e = UsageEvents.Event()
        val list = mutableListOf<Ev>()
        while (q.hasNextEvent()) {
            q.getNextEvent(e)
            list.add(Ev(e.timeStamp, e.packageName ?: "", e.className ?: "", e.eventType))
        }
        val chosen = prefs.getStringSet("apps", emptySet())!!
        return usage(list, s.segs, now).filterKeys { it in chosen }
    }
}

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Focus(context).sync()
}
