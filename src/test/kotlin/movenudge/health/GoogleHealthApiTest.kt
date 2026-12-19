package movenudge.health

import movenudge.engine.Source
import movenudge.engine.StepMinute
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals

class GoogleHealthApiTest {
    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResource("/google-health/$name")) { "missing fixture $name" }.readText()

    private fun at(hhmm: String) = Instant.parse("2026-12-21T$hhmm:00Z")

    @Test
    fun `a single page of steps becomes step minutes in the snapshot`() {
        val source = GoogleHealthApi { _, _ -> fixture("steps-single-page.json") }

        val snapshot = source.snapshot(since = at("08:00"))

        assertEquals(
            listOf(
                StepMinute(at("09:00"), at("09:01"), 0),
                StepMinute(at("09:01"), at("09:02"), 42),
                StepMinute(at("09:02"), at("09:03"), 7),
            ),
            snapshot.steps,
        )
        assertEquals(at("09:03"), snapshot.newestDataAt)
        assertEquals(Source.GOOGLE_HEALTH_API, snapshot.source)
    }

    @Test
    fun `steps are requested since a civil start time and every page is followed`() {
        val requests = mutableListOf<Pair<String, Map<String, String>>>()
        val source = GoogleHealthApi(zone = ZoneId.of("Asia/Kolkata")) { path, query ->
            requests += path to query
            fixture(if (query["pageToken"] == "page-2-token") "steps-page-2.json" else "steps-page-1.json")
        }

        val snapshot = source.snapshot(since = at("08:00"))

        assertEquals(listOf(10, 20, 30), snapshot.steps.map { it.count })
        assertEquals(listOf("dataTypes/steps/dataPoints", "dataTypes/steps/dataPoints"), requests.map { it.first })
        assertEquals(
            listOf<String?>(null, "page-2-token"),
            requests.map { it.second["pageToken"] },
        )
        assertEquals(
            "steps.interval.civil_start_time >= \"2026-12-21T13:30:00\"",
            requests.first().second["filter"],
        )
    }

    @Test
    fun `an empty response is a snapshot with no steps and no data time`() {
        val source = GoogleHealthApi { _, _ -> fixture("steps-empty.json") }

        val snapshot = source.snapshot(since = at("08:00"))

        assertEquals(emptyList(), snapshot.steps)
        assertEquals(null, snapshot.newestDataAt)
    }
}
