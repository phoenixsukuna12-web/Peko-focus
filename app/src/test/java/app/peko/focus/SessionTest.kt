package app.peko.focus

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionTest {
    @Test fun pauseKeepsRemaining() {
        val p = Session().run(1000, 5000).pause(3000)
        assertEquals(3000L, p.left)
        val r = p.run(10000, p.left)
        assertEquals(13000L, r.end)
        assertEquals(listOf(Seg(1000, 3000), Seg(10000)), r.segs)
    }
    @Test fun lateFinishStopsAtEnd() =
        assertEquals(listOf(Seg(0, 100)), Session().run(0, 100).finish(900).segs)
    @Test fun usageExcludesPause() {
        val ev = listOf(Ev(0, "a", "x", 1), Ev(500, "a", "x", 2))
        assertEquals(200L, usage(ev, listOf(Seg(100, 200), Seg(400, 600)), 600)["a"])
    }
    @Test fun screenOffStopsCounting() {
        val ev = listOf(Ev(0, "a", "x", 1), Ev(50, "", "", 16))
        assertEquals(50L, usage(ev, listOf(Seg(0)), 900)["a"])
    }
}
