package com.movenudge.app

import org.junit.Assert.assertEquals
import org.junit.Test

class BandBuzzTest {
    private class FakeRinger(private vararg val results: String?) {
        val rings = mutableListOf<Pair<Int, Int>>()
        fun ring(pulses: Int, intensity: Int, done: (String?) -> Unit) {
            rings += pulses to intensity
            done(results.getOrNull(rings.size - 1))
        }
    }

    private var relay = FakeRinger()
    private var direct = FakeRinger()
    private val delays = mutableListOf<Long>()

    private fun buzz(relayRunning: Boolean) = BandBuzz(
        relayRunning = { relayRunning },
        viaRelay = { p, i, done -> relay.ring(p, i, done) },
        direct = { p, i, done -> direct.ring(p, i, done) },
        later = { delay, task -> delays += delay; task() },
    )

    @Test
    fun `while the relay runs the nudge rings through it, two strong pulses`() {
        buzz(relayRunning = true).buzz()
        assertEquals(listOf(2 to 3), relay.rings)
        assertEquals(emptyList<Pair<Int, Int>>(), direct.rings)
    }

    @Test
    fun `without the relay the nudge rings the band directly`() {
        buzz(relayRunning = false).buzz()
        assertEquals(emptyList<Pair<Int, Int>>(), relay.rings)
        assertEquals(listOf(2 to 3), direct.rings)
    }

    @Test
    fun `a busy band is tried once more after five seconds`() {
        direct = FakeRinger("BUSY", null)
        var outcome: String? = "unset"
        buzz(relayRunning = false).buzz { outcome = it }
        assertEquals(2, direct.rings.size)
        assertEquals(listOf(5_000L), delays)
        assertEquals(null, outcome)
    }

    @Test
    fun `busy twice gives up and reports busy`() {
        relay = FakeRinger("BUSY", "BUSY", null)
        var outcome: String? = null
        buzz(relayRunning = true).buzz { outcome = it }
        assertEquals(2, relay.rings.size)
        assertEquals("BUSY", outcome)
    }

    @Test
    fun `any other failure is never retried, since the band may already have buzzed`() {
        direct = FakeRinger("AIR_NO_REPLY", null)
        var outcome: String? = null
        buzz(relayRunning = false).buzz { outcome = it }
        assertEquals(1, direct.rings.size)
        assertEquals(emptyList<Long>(), delays)
        assertEquals("AIR_NO_REPLY", outcome)
    }
}
