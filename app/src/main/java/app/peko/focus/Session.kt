
package app.peko.focus

import org.junit.Assert.*
import org.junit.Test

class SessionTest {

    @Test
    fun startCreatesFirstFocusPhase() {
        val schedule = listOf(
            Phase(25 * 60_000L, true),
            Phase(5 * 60_000L, false)
        )

        val session = Session().start(1000L, schedule)

        assertTrue(session.running)
        assertTrue(session.isFocus)
        assertEquals(1000L + 25 * 60_000L, session.end)
        assertEquals(0, session.phaseIndex)
        assertEquals(1, session.segs.size)
    }

    @Test
    fun pauseAndResumePreserveRemainingTime() {
        val session = Session().start(
            1000L,
            listOf(Phase(60_000L, true))
        )

        val paused = session.pause(11_000L)

        assertFalse(paused.running)
        assertTrue(paused.paused)
        assertEquals(50_000L, paused.left)

        val resumed = paused.resume(20_000L)

        assertTrue(resumed.running)
        assertFalse(resumed.paused)
        assertEquals(70_000L, resumed.end)
    }

    @Test
    fun focusAutomaticallyAdvancesToBreak() {
        val schedule = listOf(
            Phase(25_000L, true),
            Phase(5_000L, false),
            Phase(25_000L, true)
        )

        val session = Session().start(1000L, schedule)
        val next = session.advance(26_000L)

        assertTrue(next.running)
        assertFalse(next.isFocus)
        assertEquals(1, next.phaseIndex)
        assertEquals(31_000L, next.end)
        assertEquals(1, next.segs.size)
    }

    @Test
    fun breakAutomaticallyAdvancesToFocus() {
        val schedule = listOf(
            Phase(25_000L, true),
            Phase(5_000L, false),
            Phase(25_000L, true)
        )

        val first = Session().start(1000L, schedule)
        val second = first.advance(26_000L)
        val third = second.advance(31_000L)

        assertTrue(third.running)
        assertTrue(third.isFocus)
        assertEquals(2, third.phaseIndex)
        assertEquals(56_000L, third.end)
        assertEquals(2, third.segs.size)
    }

    @Test
    fun finalPhaseCompletesSession() {
        val session = Session().start(
            1000L,
            listOf(Phase(10_000L, true))
        )

        val completed = session.advance(11_000L)

        assertFalse(completed.running)
        assertFalse(completed.paused)
        assertTrue(completed.completed)
        assertEquals(1, completed.phaseIndex)
    }

    @Test
    fun skipMovesToNextPhase() {
        val session = Session().start(
            1000L,
            listOf(
                Phase(25_000L, true),
                Phase(5_000L, false)
            )
        )

        val skipped = session.skip(5000L)

        assertTrue(skipped.running)
        assertFalse(skipped.isFocus)
        assertEquals(1, skipped.phaseIndex)
        assertEquals(31_000L, skipped.end)
    }

    @Test
    fun finishStopsSession() {
        val session = Session().start(
            1000L,
            listOf(Phase(60_000L, true))
        )

        val finished = session.finish(11_000L)

        assertFalse(finished.running)
        assertFalse(finished.paused)
        assertEquals(0L, finished.end)
        assertEquals(0L, finished.left)
        assertEquals(11_000L, finished.segs.first().to)
    }
}

