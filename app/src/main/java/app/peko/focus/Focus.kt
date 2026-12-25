package app.peko.focus

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.service.notification.Condition
import android.service.notification.ZenPolicy

class Focus(private val context: Context) {

    private val app = context.applicationContext
    private val notificationManager =
        app.getSystemService(NotificationManager::class.java)
    private val alarmManager =
        app.getSystemService(AlarmManager::class.java)

    val prefs = app.getSharedPreferences(
        "focus",
        Context.MODE_PRIVATE
    )

    private val conditionUri =
        Uri.parse("condition://app.peko.focus/session")

    private val actionAlarm =
        "app.peko.focus.PHASE_ALARM"

    private fun save(session: Session) {
        prefs.edit()
            .putLong("end", session.end)
            .putLong("left", session.left)
            .putInt("phaseIndex", session.phaseIndex)
            .putString(
                "segs",
                session.segs.joinToString(",") {
                    "${it.from}:${it.to}"
                }
            )
            .putString(
                "phases",
                session.phases.joinToString(",") {
                    "${it.durationMs}:${it.isFocus}"
                }
            )
            .apply()
    }

    val session: Session
        get() {
            val segments = prefs.getString("segs", "")
                .orEmpty()
                .split(",")
                .filter { it.isNotBlank() }
                .mapNotNull {
                    val p = it.split(":")
                    if (p.size != 2) null
                    else Seg(
                        p[0].toLongOrNull() ?: return@mapNotNull null,
                        p[1].toLongOrNull() ?: return@mapNotNull null
                    )
                }

            val phases = prefs.getString("phases", "")
                .orEmpty()
                .split(",")
                .filter { it.isNotBlank() }
                .mapNotNull {
                    val p = it.split(":")
                    if (p.size != 2) null
                    else Phase(
                        p[0].toLongOrNull() ?: return@mapNotNull null,
                        p[1].toBooleanStrictOrNull() ?: return@mapNotNull null
                    )
                }

            return Session(
                end = prefs.getLong("end", 0L),
                left = prefs.getLong("left", 0L),
                segs = segments,
                phases = phases,
                phaseIndex = prefs.getInt("phaseIndex", 0)
            )
        }

    fun hasDnd(): Boolean =
        notificationManager.isNotificationPolicyAccessGranted

    fun hasExact(): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            alarmManager.canScheduleExactAlarms()

    fun hasUsage(): Boolean {
        val ops = app.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            app.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }

    private fun zenPolicy(): ZenPolicy {
        return ZenPolicy.Builder()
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
    }

    private fun createRule(): android.app.AutomaticZenRule {
        return android.app.AutomaticZenRule(
            "PEKO Focus",
            null,
            ComponentName(app, MainActivity::class.java),
            conditionUri,
            zenPolicy(),
            NotificationManager.INTERRUPTION_FILTER_PRIORITY,
            true
        )
    }

    private fun setDnd(enabled: Boolean) {
        if (!hasDnd()) return

        if (Build.VERSION.SDK_INT < 35) {
            // Older Android versions do not expose the same
            // automatic-rule state API.
            notificationManager.setInterruptionFilter(
                if (enabled)
                    NotificationManager.INTERRUPTION_FILTER_PRIORITY
                else
                    NotificationManager.INTERRUPTION_FILTER_ALL
            )
            return
        }

        var id = prefs.getString("rule", null)

        if (id == null ||
            notificationManager.getAutomaticZenRule(id) == null
        ) {
            if (!enabled) return

            id = notificationManager.addAutomaticZenRule(
                createRule()
            )

            prefs.edit()
                .putString("rule", id)
                .apply()
        }

        if (prefs.getBoolean("dirty", false)) {
            notificationManager.updateAutomaticZenRule(
                id!!,
                createRule()
            )
            prefs.edit().putBoolean("dirty", false).apply()
        }

        notificationManager.setAutomaticZenRuleState(
            id!!,
            Condition(
                conditionUri,
                "PEKO Focus",
                if (enabled) Condition.STATE_TRUE
                else Condition.STATE_FALSE
            )
        )
    }

    private fun alarmIntent(): PendingIntent {
        val intent = Intent(app, FocusReceiver::class.java)
            .setAction(actionAlarm)

        return PendingIntent.getBroadcast(
            app,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun start(schedule: List<Phase>) {
        require(schedule.isNotEmpty())
        require(schedule.size <= 100)
        require(schedule.all { it.durationMs in 1_000L..86_400_000L })

        if (!hasDnd()) return

        save(
            Session().start(
                System.currentTimeMillis(),
                schedule
            )
        )
        sync()
    }

    fun run(ms: Long) {
        if (ms <= 0L) return

        start(listOf(Phase(ms, true)))
    }

    fun pause() {
        val current = session
        if (!current.running) return

        save(current.pause(System.currentTimeMillis()))
        sync()
    }

    fun resume() {
        val current = session
        if (!current.paused) return

        save(current.resume(System.currentTimeMillis()))
        sync()
    }

    fun skip() {
        val current = session
        if (!current.running) return

        save(current.skip(System.currentTimeMillis()))
        sync()
    }

    fun end() {
        save(session.finish(System.currentTimeMillis()))
        sync()
    }

    /**
     * Processes every elapsed phase, including phases that passed
     * while Android was asleep or the app was not running.
     */
    @Synchronized
    fun sync() {
        var current = session
        var now = System.currentTimeMillis()

        if (current.running) {
            var safety = 0

            while (current.running &&
                current.end <= now &&
                safety++ < 100
            ) {
                current = current.advance(now)
            }

            save(current)
        }

        alarmManager.cancel(alarmIntent())

        val active = current.running &&
            current.activePhase?.isFocus == true

        setDnd(active)

        if (!current.running) return

        val trigger = current.end

        if (hasExact()) {
            alarmManager.setExactAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                trigger,
                alarmIntent()
            )
        } else {
            alarmManager.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                trigger,
                alarmIntent()
            )
        }
    }

    fun status(): String {
        val current = session

        return when {
            !hasDnd() -> "DND permission required"
            current.running && current.isFocus -> "Focusing"
            current.running -> "On break"
            current.paused -> "Paused"
            current.completed -> "Completed"
            else -> "Stopped"
        }
    }

    fun report(): Map<String, Long> {
        if (!hasUsage()) return emptyMap()

        val current = session
        val first = current.segs.firstOrNull()
            ?: return emptyMap()

        val now = System.currentTimeMillis()

        val query = app.getSystemService(
            UsageStatsManager::class.java
        ).queryEvents(first.from - 21_600_000L, now)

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

class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent
    ) {
        Focus(context).sync()
    }
}

class FocusBootReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent
    ) {
        Focus(context).sync()
    }
}
