package movenudge.health

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import movenudge.engine.Snapshot
import movenudge.engine.Source
import movenudge.engine.StepMinute
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** Where the engine's [Snapshot] comes from. */
fun interface HealthSource {
    fun snapshot(since: Instant): Snapshot
}

/**
 * Google Health API v4 adapter. [get] performs one authorised GET of `path` (relative to
 * `https://health.googleapis.com/v4/users/me/`) with the given query parameters and returns the body.
 */
class GoogleHealthApi(
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val get: (path: String, query: Map<String, String>) -> String,
) : HealthSource {
    override fun snapshot(since: Instant): Snapshot {
        val steps = dataPoints(STEPS_PATH, "steps", since).mapNotNull { it.steps?.toStepMinute() }
        return Snapshot(
            steps = steps,
            newestDataAt = steps.maxOfOrNull { it.end },
            source = Source.GOOGLE_HEALTH_API,
        )
    }

    /** Every data point of one type whose civil (phone-local) start is at or after [since], across all pages. */
    private fun dataPoints(path: String, filterType: String, since: Instant): List<DataPoint> {
        val civilSince = LocalDateTime.ofInstant(since, zone).truncatedTo(ChronoUnit.SECONDS).format(CIVIL_TIME)
        val filter = "$filterType.interval.civil_start_time >= \"$civilSince\""
        val points = mutableListOf<DataPoint>()
        var pageToken: String? = null
        do {
            val query = buildMap {
                put("filter", filter)
                put("pageSize", PAGE_SIZE)
                pageToken?.let { put("pageToken", it) }
            }
            val page = json.decodeFromString<DataPointsPage>(get(path, query))
            points += page.dataPoints
            pageToken = page.nextPageToken?.takeIf { it.isNotEmpty() }
        } while (pageToken != null)
        return points
    }

    @Serializable
    private class DataPointsPage(val dataPoints: List<DataPoint> = emptyList(), val nextPageToken: String? = null)

    @Serializable
    private class DataPoint(val steps: Steps? = null)

    @Serializable
    private class Steps(val interval: ApiInterval, val count: String = "0") {
        fun toStepMinute() = StepMinute(Instant.parse(interval.startTime), Instant.parse(interval.endTime), count.toInt())
    }

    @Serializable
    private class ApiInterval(val startTime: String, val endTime: String)

    private companion object {
        const val STEPS_PATH = "dataTypes/steps/dataPoints"
        const val PAGE_SIZE = "10000"
        val CIVIL_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
        val json = Json { ignoreUnknownKeys = true }
    }
}
