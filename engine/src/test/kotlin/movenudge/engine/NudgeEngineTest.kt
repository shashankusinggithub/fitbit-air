package movenudge.engine

import movenudge.engine.Decision.PostSittingNudge
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

private fun at(hhmm: String): Instant = Instant.parse("2026-12-21T${hhmm}:00Z")

/** Steps spread over consecutive 1-minute intervals starting at [hhmm]. */
private fun walk(hhmm: String, vararg counts: Int): List<StepMinute> =
    counts.mapIndexed { i, c ->
        val start = at(hhmm).plusSeconds(60L * i)
        StepMinute(start, start.plusSeconds(60), c)
    }

/** Drives the engine through a sequence of polls, carrying state like the shell does. */
private class Timeline(val settings: Settings = Settings()) {
    var state = State()

    fun poll(hhmm: String, steps: List<StepMinute> = emptyList()): Outcome {
        val outcome = NudgeEngine.decide(at(hhmm), Snapshot(steps = steps), settings, emptyList(), state)
        state = outcome.newState
        return outcome
    }
}

class NudgeEngineTest {
    @Test
    fun `sitting streak past the threshold posts a sitting nudge`() {
        val t = Timeline()
        t.poll("09:00")
        val outcome = t.poll("09:46")
        assertEquals(listOf(PostSittingNudge(46.minutes)), outcome.decisions)
    }

    @Test
    fun `sitting streak shorter than the threshold posts nothing`() {
        val t = Timeline()
        t.poll("09:00")
        assertEquals(emptyList(), t.poll("09:44").decisions)
    }

    @Test
    fun `reset walk ends the sitting streak`() {
        val t = Timeline()
        t.poll("09:00")
        val resetWalk = walk("09:30", 60, 60, 60, 60, 60) // 300 steps in 5 min
        assertEquals(emptyList(), t.poll("09:50", resetWalk).decisions)
        assertEquals(emptyList(), t.poll("10:19", resetWalk).decisions)
        assertEquals(listOf(PostSittingNudge(45.minutes)), t.poll("10:20", resetWalk).decisions)
    }

    @Test
    fun `coffee steps do not reset the sitting streak`() {
        val t = Timeline()
        t.poll("09:00")
        val coffee = walk("09:10", 20, 20) + walk("09:30", 25, 15) // 80 steps, no reset walk
        assertEquals(listOf(PostSittingNudge(46.minutes)), t.poll("09:46", coffee).decisions)
    }

    @Test
    fun `steps at the sitting step limit within the threshold block the sitting nudge`() {
        val t = Timeline()
        t.poll("09:00")
        val pacing = walk("09:10", 30) + walk("09:20", 30) + walk("09:30", 30) + walk("09:40", 10) // 100 steps
        assertEquals(emptyList(), t.poll("09:46", pacing).decisions)
    }

    @Test
    fun `threshold, sitting step limit and reset walk size come from settings`() {
        val t = Timeline(Settings(sittingThreshold = 30.minutes, sittingStepLimit = 20, resetWalkSteps = 50))
        t.poll("09:00")
        assertEquals(listOf(PostSittingNudge(30.minutes)), t.poll("09:30", walk("09:10", 19)).decisions)
        val smallWalk = walk("09:40", 25, 25) // a reset walk under these settings
        assertEquals(emptyList(), t.poll("10:11", smallWalk).decisions)
        assertEquals(listOf(PostSittingNudge(30.minutes)), t.poll("10:12", smallWalk).decisions)
        val t2 = Timeline(Settings(sittingThreshold = 30.minutes, sittingStepLimit = 20))
        t2.poll("09:00")
        assertEquals(emptyList(), t2.poll("09:30", walk("09:10", 20)).decisions)
    }

    @Test
    fun `a sitting nudge is not posted again on the next poll`() {
        val t = Timeline()
        t.poll("09:00")
        t.poll("09:45")
        assertEquals(emptyList(), t.poll("09:48").decisions)
    }

    @Test
    fun `first poll starts the streak at a reset walk already in the snapshot`() {
        val t = Timeline()
        assertEquals("Sitting 10 min", t.poll("09:50", walk("09:35", 60, 60, 60, 60, 60)).statusLine)
    }

    @Test
    fun `a reset walk still in progress never makes the streak negative`() {
        val t = Timeline()
        t.poll("09:00")
        assertEquals("Sitting 0 min", t.poll("09:50", walk("09:48", 60, 60, 60, 60, 60)).statusLine)
    }

    @Test
    fun `one long step record (Health Connect) can be a reset walk`() {
        val t = Timeline()
        t.poll("09:00")
        val record = listOf(StepMinute(at("09:30"), at("09:40"), 400))
        assertEquals("Sitting 10 min", t.poll("09:50", record).statusLine)
    }

    @Test
    fun `duplicate step minutes are counted once`() {
        val t = Timeline()
        t.poll("09:00")
        val slowWalk = walk("09:30", 30, 30, 30, 30, 30) // 150 steps, not a reset walk
        assertEquals("Sitting 50 min", t.poll("09:50", slowWalk + slowWalk).statusLine)
    }

    @Test
    fun `status line shows the sitting streak in minutes`() {
        val t = Timeline()
        assertEquals("Sitting 0 min", t.poll("09:00").statusLine)
        assertEquals("Sitting 32 min", t.poll("09:32").statusLine)
        assertEquals("Sitting 10 min", t.poll("09:50", walk("09:35", 60, 60, 60, 60, 60)).statusLine)
    }
}
