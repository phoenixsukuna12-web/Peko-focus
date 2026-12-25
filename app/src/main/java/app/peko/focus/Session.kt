package app.peko.focus

/**
 * Represents one focus or break phase.
 * A phase is active when end > 0.
 */
data class Seg(
    val from: Long,
    val to: Long = 0L
)

data class Session(
    val end: Long = 0L,
    val left: Long = 0L,
    val segs: List<Seg> = emptyList()
) {
    val running: Boolean
        get() = end > 0L

    val paused: Boolean
        get() = left > 0L

    private fun closeOpenSegments(at: Long): List<Seg> =
        segs.map { segment ->
            if (segment.to == 0L) segment.copy(to = at)
            else segment
        }

    fun run(now: Long, durationMs: Long): Session {
        require(durationMs > 0L)

        val previous = if (running || paused) {
            closeOpenSegments(now)
        } else {
            emptyList()
        }

        return Session(
            end = now + durationMs,
            left = 0L,
            segs = previous + Seg(now)
        )
    }

    fun pause(now: Long): Session {
        if (!running || now >= end) return this

        return Session(
            end = 0L,
            left = end - now,
            segs = closeOpenSegments(now)
        )
    }

    fun finish(now: Long): Session {
        val finishAt = if (running) minOf(now, end) else now

        return Session(
            end = 0L,
            left = 0L,
            segs = closeOpenSegments(finishAt)
        )
    }
}

data class Ev(
    val time: Long,
    val pkg: String,
    val cls: String,
    val type: Int
)

/**
 * Calculates foreground usage inside recorded focus segments.
 */
fun usage(
    events: List<Ev>,
    segs: List<Seg>,
    now: Long
): Map<String, Long> {
    val total = mutableMapOf<String, Long>()
    val since = mutableMapOf<String, Long>()
    val open = mutableMapOf<String, MutableSet<String>>()

    fun close(pkg: String, at: Long) {
        val from = since.remove(pkg) ?: return
        open.remove(pkg)

        val duration = segs.sumOf { segment ->
            val end = if (segment.to == 0L) now else segment.to

            maxOf(
                0L,
                minOf(at, end) - maxOf(from, segment.from)
            )
        }

        if (duration > 0L) {
            total[pkg] = (total[pkg] ?: 0L) + duration
        }
    }

    for (event in events) {
        when (event.type) {
            1 -> {
                since.getOrPut(event.pkg) { event.time }
                open.getOrPut(event.pkg) { mutableSetOf() }
                    .add(event.cls)
            }

            2, 23 -> {
                open[event.pkg]?.remove(event.cls)

                if (open[event.pkg]?.isEmpty() == true) {
                    close(event.pkg, event.time)
                }
            }

            16, 26 -> {
                since.keys.toList().forEach {
                    close(it, event.time)
                }
            }
        }
    }

    since.keys.toList().forEach {
        close(it, now)
    }

    return total
}
