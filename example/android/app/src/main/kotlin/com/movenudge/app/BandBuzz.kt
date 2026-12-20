package com.movenudge.app

/** Rings the band [pulses] times at [intensity] (wire value), then reports an error code, or null once sent. */
typealias BandRing = (pulses: Int, intensity: Int, done: (errorCode: String?) -> Unit) -> Unit

/**
 * How a nudge reaches the Fitbit Air. The band has one Bluetooth link per app, so while
 * Air Relay's relay is running the nudge goes through its queue; otherwise it rings directly.
 * The phone notification is posted before this and stays the fallback when the buzz fails.
 */
class BandBuzz(
    private val relayRunning: () -> Boolean,
    private val viaRelay: BandRing,
    private val direct: BandRing,
    private val later: (delayMillis: Long, task: () -> Unit) -> Unit,
) {
    fun buzz(done: (errorCode: String?) -> Unit = {}) = attempt(retriesLeft = 1, done)

    private fun attempt(retriesLeft: Int, done: (String?) -> Unit) {
        // Chosen per attempt: the relay may have started or stopped in between.
        val ring = if (relayRunning()) viaRelay else direct
        ring(PULSES, HIGH) { error ->
            // BUSY means nothing reached the band, so one retry cannot double-buzz.
            // Any other failure is ambiguous and never retried.
            if (error == BUSY && retriesLeft > 0) later(BUSY_RETRY_MILLIS) { attempt(retriesLeft - 1, done) }
            else done(error)
        }
    }

    companion object {
        const val PULSES = 2
        /** HapticIntensity.HIGH's wire value. */
        const val HIGH = 3
        const val BUSY = "BUSY"
        const val BUSY_RETRY_MILLIS = 5_000L
    }
}
