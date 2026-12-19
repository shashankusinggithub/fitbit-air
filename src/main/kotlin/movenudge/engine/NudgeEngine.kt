package movenudge.engine

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.toKotlinDuration

/** A span of time, e.g. a sedentary period or a sleep session. */
data class Interval(val start: Instant, val end: Instant)

/** Steps counted in one interval (the Google Health API reports 1-minute intervals). */
data class StepMinute(val start: Instant, val end: Instant, val count: Int)

enum class Source { GOOGLE_HEALTH_API, HEALTH_CONNECT }

/** What the HealthSource saw on one poll. */
data class Snapshot(
    val steps: List<StepMinute> = emptyList(),
    val sedentaryPeriods: List<Interval> = emptyList(),
    val sleepSessions: List<Interval> = emptyList(),
    /** End of the newest data point; null when nothing has synced. */
    val newestDataAt: Instant? = null,
    val source: Source = Source.GOOGLE_HEALTH_API,
    val authLapsed: Boolean = false,
)

data class QuietHours(val start: LocalTime, val end: LocalTime)

data class LatLon(val latitude: Double, val longitude: Double)

data class Settings(
    val sittingThreshold: Duration = 45.minutes,
    /** A sitting streak only counts as sitting while the last [sittingThreshold] holds fewer steps than this. */
    val sittingStepLimit: Int = 100,
    val resetWalkSteps: Int = 250,
    val resetWalkWindow: Duration = 5.minutes,
    val quietHours: QuietHours = QuietHours(LocalTime.of(22, 30), LocalTime.of(7, 0)),
    val enabledWeekdays: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val sunGoalMinutes: Int = 20,
    val location: LatLon? = null,
)

/** User actions since the last call. */
sealed interface Event {
    data object WentOut : Event
    data class Snooze(val duration: Duration = 15.minutes) : Event
    data class MeetingPause(val duration: Duration = 1.hours) : Event
}

/** Engine memory between polls; persisted by the shell. */
data class State(
    val sittingStreakStart: Instant? = null,
    val nudgesInStreak: Int = 0,
    val lastNudgeAt: Instant? = null,
    val quietUntil: Instant? = null,
    val sunMinutesToday: Int = 0,
    val sunDate: LocalDate? = null,
    val sunNudgeSentToday: Boolean = false,
    val awakeSince: Instant? = null,
    val reconnectNudgeSent: Boolean = false,
)

sealed interface Decision {
    data class PostSittingNudge(val sittingFor: Duration) : Decision
    data object PostSunNudge : Decision
    data class PostCombinedNudge(val sittingFor: Duration) : Decision
    data object PostReconnectNudge : Decision
    data object ClearNudges : Decision
}

data class Outcome(
    val decisions: List<Decision>,
    val statusLine: String,
    val newState: State,
)

object NudgeEngine {
    fun decide(
        now: Instant,
        snapshot: Snapshot,
        settings: Settings,
        events: List<Event>,
        state: State,
    ): Outcome {
        val steps = snapshot.steps.distinct().sortedBy { it.start }
        val walkEnd = latestResetWalkEnd(steps, settings)?.let { minOf(it, now) }
        val previousStart = state.sittingStreakStart
        val newStreak = walkEnd != null && (previousStart == null || walkEnd > previousStart)
        val streakStart = if (newStreak && walkEnd != null) walkEnd else previousStart ?: now
        val nudgesInStreak = if (newStreak) 0 else state.nudgesInStreak

        val sittingFor = (now - streakStart)
        val sitting = sittingFor >= settings.sittingThreshold &&
            stepsWithin(steps, now - settings.sittingThreshold) < settings.sittingStepLimit
        val decisions = if (sitting && nudgesInStreak == 0) {
            listOf(Decision.PostSittingNudge(sittingFor))
        } else {
            emptyList()
        }
        return Outcome(
            decisions = decisions,
            statusLine = "Sitting ${sittingFor.inWholeMinutes} min",
            newState = state.copy(
                sittingStreakStart = streakStart,
                nudgesInStreak = nudgesInStreak + decisions.size,
                lastNudgeAt = if (decisions.isEmpty()) state.lastNudgeAt else now,
            ),
        )
    }

    /**
     * End of the latest reset walk: [Settings.resetWalkSteps] steps in step records that start
     * within one [Settings.resetWalkWindow]. [steps] must be sorted by start.
     */
    private fun latestResetWalkEnd(steps: List<StepMinute>, settings: Settings): Instant? {
        var latest: Instant? = null
        for ((i, first) in steps.withIndex()) {
            val windowEnd = first.start + settings.resetWalkWindow
            val inWindow = steps.subList(i, steps.size).takeWhile { it.start < windowEnd }
            if (inWindow.sumOf { it.count } >= settings.resetWalkSteps) {
                val end = inWindow.maxOf { it.end }
                if (latest == null || end > latest) latest = end
            }
        }
        return latest
    }

    private fun stepsWithin(steps: List<StepMinute>, since: Instant): Int =
        steps.filter { it.end > since }.sumOf { it.count }

    private operator fun Instant.minus(other: Instant): Duration =
        java.time.Duration.between(other, this).toKotlinDuration()

    private operator fun Instant.plus(d: Duration): Instant = plusSeconds(d.inWholeSeconds)

    private operator fun Instant.minus(d: Duration): Instant = minusSeconds(d.inWholeSeconds)
}
