
package app.peko.focus

data class Phase(
    val durationMs: Long,
    val isFocus: Boolean
) {
    init {
        require(durationMs > 0L)
    }
}

data class Seg(
    val from: Long,
    val to: Long = 0L
)

data class Session(
    val end: Long = 0L,
    val left: Long = 0L,
    val segs: List<Seg> = emptyList(),
    val phases: List<Phase> = emptyList(),
    val phaseIndex: Int = 0
) {
    val running: Boolean
        get() = end > 0L

    val paused: Boolean
        get() = left > 0L

    val activePhase: Phase?
        get() = phases.getOrNull(phaseIndex)

    val isFocus: Boolean
        get() = activePhase?.isFocus == true

    val completed: Boolean
        get() = phases.isNotEmpty() && phaseIndex >= phases.size

    private fun closeSegments(at: Long): List<Seg> =
        segs.map {
            if (it.to == 0L) it.copy(to = at) else it
        }

    fun start(now: Long, schedule: List<Phase>): Session {
        require(schedule.isNotEmpty())

        return Session(
            end = now + schedule.first().durationMs,
            left = 0L,
            segs = if (schedule.first().isFocus) {
                listOf(Seg(now))
            } else {
                emptyList()
            },
            phases = schedule,
            phaseIndex = 0
        )
    }

    fun pause(now: Long): Session {
        if (!running || now >= end) return this

        return copy(
            end = 0L,
            left = end - now,
            segs = if (isFocus) closeSegments(now) else segs
        )
    }

    fun resume(now: Long): Session {
        if (!paused || activePhase == null) return this

        return copy(
            end = now + left,
            left = 0L,
            segs = if (isFocus) segs + Seg(now) else segs
        )
    }

    fun advance(now: Long): Session {
        if (!running || now < end) return this

        val nextIndex = phaseIndex + 1
        val closed = if (isFocus) closeSegments(end) else segs

        if (nextIndex >= phases.size) {
            return copy(
                end = 0L,
                left = 0L,
                segs = closed,
                phaseIndex = phases.size
            )
        }

        val next = phases[nextIndex]

        return copy(
            end = end + next.durationMs,
            left = 0L,
            segs = if (next.isFocus) {
                closed + Seg(end)
            } else {
                closed
            },
            phaseIndex = nextIndex
        )
    }

    fun skip(now: Long): Session {
        if (!running) return this
        return advance(end)
    }

    fun finish(now: Long): Session {
        return copy(
            end = 0L,
            left = 0L,
            segs = if (running && isFocus) {
                closeSegments(minOf(now, end))
            } else {
                segs
            }
        )
    }
}

data class Ev(
    val time: Long,
    val pkg: String,
    val cls: String,
    val type: Int
)

fun usage(
    events: List<Ev>,
    segs: List<Seg>,
    now: Long
): Map<String, Long> {
    val totals = mutableMapOf<String, Long>()
    val starts = mutableMapOf<String, Long>()
    val activities = mutableMapOf<String, MutableSet<String>>()

    fun close(pkg: String, at: Long) {
        val from = starts.remove(pkg) ?: return
        activities.remove(pkg)

        val duration = segs.sumOf { segment ->
            val to = if (segment.to == 0L) now else segment.to
            maxOf(
                0L,
                minOf(at, to) - maxOf(from, segment.from)
            )
        }

        if (duration > 0L) {
            totals[pkg] = (totals[pkg] ?: 0L) + duration
        }
    }

    for (event in events) {
        when (event.type) {
            1 -> {
                starts.putIfAbsent(event.pkg, event.time)
                activities.getOrPut(event.pkg) { mutableSetOf() }
                    .add(event.cls)
            }

            2, 23 -> {
                activities[event.pkg]?.remove(event.cls)

                if (activities[event.pkg]?.isEmpty() == true) {
                    close(event.pkg, event.time)
                }
            }

            16, 26 -> {
                starts.keys.toList().forEach {
                    close(it, event.time)
                }
            }
        }
    }

    starts.keys.toList().forEach {
        close(it, now)
    }

    return totals
}
