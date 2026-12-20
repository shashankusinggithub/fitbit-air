package com.movenudge.app

import movenudge.engine.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class SedentarySettingsTest {
    @Test
    fun `the defaults are shown as whole minutes and steps`() {
        assertEquals(
            mapOf(
                "sittingThresholdMinutes" to 45, "sittingStepLimit" to 100,
                "resetWalkSteps" to 250, "resetWalkWindowMinutes" to 5,
            ),
            SedentarySettings.values(Settings()),
        )
    }

    @Test
    fun `edited values replace only the sedentary settings`() {
        val edited = SedentarySettings.applyTo(
            Settings(sunGoalMinutes = 30),
            mapOf("sittingThresholdMinutes" to 30, "sittingStepLimit" to 80, "resetWalkSteps" to 150, "resetWalkWindowMinutes" to 3),
        )
        assertEquals(Settings(sittingThreshold = 30.minutes, sittingStepLimit = 80, resetWalkSteps = 150,
            resetWalkWindow = 3.minutes, sunGoalMinutes = 30), edited)
    }

    @Test
    fun `a value outside its range is refused, naming it`() {
        val error = assertThrows(IllegalArgumentException::class.java) {
            SedentarySettings.applyTo(Settings(), mapOf("sittingThresholdMinutes" to 5))
        }
        assertEquals("Sitting threshold must be 15–180 minutes.", error.message)
    }

    @Test
    fun `missing values keep the current ones`() {
        assertEquals(Settings(sittingStepLimit = 60),
            SedentarySettings.applyTo(Settings(), mapOf("sittingStepLimit" to 60)))
    }
}
