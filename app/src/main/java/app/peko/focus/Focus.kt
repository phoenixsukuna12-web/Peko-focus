
package app.peko.focus

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenPolicy

/**
 * Controls PEKO's own Android DND rule.
 * Does not overwrite the user's primary DND configuration.
 */
class Focus(private val c: Context) {

    private val nm = c.getSystemService(NotificationManager::class.java)
    private val am = c.getSystemService(AlarmManager::class.java)

    val prefs: SharedPreferences =
        c.getSharedPreferences("focus", Context.MODE_PRIVATE)

    private val conditionUri =
        Uri.parse("condition://app.peko.focus/session")

    var session: Session
        get() = Session(
            prefs.getLong("end", 0L),
            prefs.getLong("left", 0L),
            prefs.getString("segs", "")!!
                .split(",")
                .filter { it.isNotEmpty() }
                .mapNotNull { value ->
                    val parts = value.split("-")
                    if (parts.size != 2) null
                    else Seg(parts[0].toLong(), parts[1].toLong())
                }
        )
        private set(value) {
            prefs.edit()
                .putLong("end", value.end)
                .putLong("left", value.left)
                .putString(
                    "segs",
                    value.segs.joinToString(",") {
                        "${it.from}-${it.to}"
                    }
                )
                .apply()
        }

    fun hasDnd(): Boolean =
        nm.isNotificationPolicyAccessGranted

    fun hasExact(): Boolean =
        Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()

    fun hasUsage(): Boolean =
        c.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                c.packageName
            ) == AppOpsManager.MODE_ALLOWED

    fun dndStatus(): String {
        if (!hasDnd()) return "Permission not granted"

        if (Build.VERSION.SDK_INT < 35) {
            return if (session.running) "PEKO session active" else "Off"
        }

        val id = prefs.getString("rule", null)
            ?: return "Not created"

        val rule = nm.getAutomaticZenRule(id)
            ?: return "Not created"

        if (!rule.isEnabled) return "Disabled in Android settings"

        return if (
            nm.getAutomaticZenRuleState(id) == Condition.STATE_TRUE
        ) "Active" else "Off"
    }

    private fun createRule(): AutomaticZenRule {
        val policy = ZenPolicy.Builder()
            .allowAlarms(true)
            .allowMedia(true)
            .allowSystem(false)
            .allowCalls(
                if (prefs.getBoolean("calls", true))
                    ZenPolicy.PEOPLE_TYPE_STARRED
                else ZenPolicy.PEOPLE_TYPE_NONE
            )
            .allowMessages(
                if (prefs.getBoolean("messages", true))
                    ZenPolicy.PEOPLE_TYPE_STARRED
                else ZenPolicy.PEOPLE_TYPE_NONE
            )
            .allowRepeatCallers(
                prefs.getBoolean("repeat", true)
            )
            .allowReminders(false)
            .allowEvents(false)
            .build()

        return AutomaticZenRule(
            "PEKO Focus",
            null,
            ComponentName(c, MainActivity::class.java),
            conditionUri,
            policy,
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            true
        )
    }

    private fun setDnd(enabled: Boolean) {
        if (!hasDnd()) return

        var id = prefs.getString("rule", null)

        if (id == null || nm.getAutomaticZenRule(id) == null) {
            if (!enabled) return

            id = nm.addAutomaticZenRule(createRule())

            prefs.edit()
                .putString("rule", id)
                .putBoolean("dirty", false)
                .apply()

        } else if (prefs.getBoolean("dirty", false)) {
            nm.updateAutomaticZenRule(id, createRule())

            prefs.edit()
                .putBoolean("dirty", false)
                .apply()
        }

        val state = if (enabled) {
            Condition.STATE_TRUE
        } else {
            Condition.STATE_FALSE
        }

        nm.setAutomaticZenRuleState(
            id!!,
            Condition(conditionUri, "PEKO Focus", state)
        )
    }

    private fun alarmIntent(): PendingIntent =
        PendingIntent.getBroadcast(
            c,
            1,
            Intent(c, FocusReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )

    fun run(ms: Long) {
        if (!hasDnd() || ms <= 0L) return

        session = session.run(
            System.currentTimeMillis(),
            ms
        )

        sync()
    }

    fun pause() {
        session = session.pause(System.currentTimeMillis())
        sync()
    }

    fun end() {
        session = session.finish(System.currentTimeMillis())
        sync()
    }

    /**
     * Synchronises the current timer, DND state and end alarm.
     */
    fun sync() {
        var current = session
        val now = System.currentTimeMillis()

        if (current.running && current.end <= now) {
            current = current.finish(now)
            session = current
        }

        am.cancel(alarmIntent())

        setDnd(current.running)

        if (!current.running) return

        if (hasExact()) {
            am.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                current.end,
                alarmIntent()
            )
        } else {
            am.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                current.end,
                alarmIntent()
            )
        }
    }

    fun report(): Map<String, Long> {
        val current = session
        val first = current.segs.firstOrNull()
            ?: return emptyMap()

        val now = System.currentTimeMillis()

        val query = c.getSystemService(
            UsageStatsManager::class.java
        ).queryEvents(
            first.from - 21_600_000L,
            now
        )

        val event = UsageEvents.Event()
        val events = mutableListOf<Ev>()

        while (query.hasNextEvent()) {
            query.getNextEvent(event)

            events.add(
                Ev(
                    event.timeStamp,
                    event.packageName ?: "",
                    event.className ?: "",
                    event.eventType
                )
            )
        }

        val selected = prefs.getStringSet(
            "apps",
            emptySet()
        ) ?: emptySet()

        return usage(events, current.segs, now)
            .filterKeys { it in selected }
    }
}

/**
 * Restores PEKO's session state after an alarm,
 * device restart or app update.
 */
class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent
    ) {
        Focus(context).sync()
    }
}
