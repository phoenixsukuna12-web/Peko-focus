package app.peko.focus

/** Pure session logic, unit tested. to == 0 means the segment is still open. */
data class Seg(val from: Long, val to: Long = 0)
data class Session(val end: Long = 0, val left: Long = 0, val segs: List<Seg> = emptyList()) {
    val running get() = end > 0
    val paused get() = left > 0
    private fun closed(at: Long) = segs.map { if (it.to == 0L) it.copy(to = at) else it }
    fun run(now: Long, ms: Long) =
        Session(now + ms, 0, (if (running || paused) closed(now) else emptyList()) + Seg(now))
    fun pause(now: Long) = if (running && now < end) Session(0, end - now, closed(now)) else this
    fun finish(now: Long) = Session(0, 0, closed(if (running) minOf(now, end) else now))
}

data class Ev(val time: Long, val pkg: String, val cls: String, val type: Int)

/** Foreground milliseconds per package inside the focus segments. */
fun usage(events: List<Ev>, segs: List<Seg>, now: Long): Map<String, Long> {
    val total = mutableMapOf<String, Long>()
    val since = mutableMapOf<String, Long>()
    val open = mutableMapOf<String, MutableSet<String>>()
    fun close(p: String, at: Long) {
        val from = since.remove(p) ?: return
        open.remove(p)
        val ms = segs.sumOf { maxOf(0L, minOf(at, if (it.to == 0L) now else it.to) - maxOf(from, it.from)) }
        if (ms > 0) total[p] = (total[p] ?: 0L) + ms
    }
    for (e in events) when (e.type) {
        1 -> { since.getOrPut(e.pkg) { e.time }; open.getOrPut(e.pkg) { mutableSetOf() }.add(e.cls) }
        2, 23 -> { open[e.pkg]?.remove(e.cls); if (open[e.pkg]?.isEmpty() == true) close(e.pkg, e.time) }
        16, 26 -> since.keys.toList().forEach { close(it, e.time) }
    }
    since.keys.toList().forEach { close(it, now) }
    return total
}
