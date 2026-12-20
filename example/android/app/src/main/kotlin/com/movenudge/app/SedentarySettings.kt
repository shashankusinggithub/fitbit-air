package com.movenudge.app

import android.content.Context
import movenudge.engine.Settings
import kotlin.time.Duration.Companion.minutes

/**
 * The sitting part of the engine [Settings] the user edits on the Move Nudge page, as whole
 * minutes and steps keyed by name, saved in Move Nudge's preferences. The rest of [Settings]
 * keeps its defaults until ticket 08.
 */
object SedentarySettings {
    private class Field(
        val key: String,
        val label: String,
        val unit: String,
        val range: IntRange,
        val read: (Settings) -> Int,
        val write: (Settings, Int) -> Settings,
    )

    private val fields = listOf(
        Field("sittingThresholdMinutes", "Sitting threshold", "minutes", 15..180,
            { it.sittingThreshold.inWholeMinutes.toInt() }, { s, v -> s.copy(sittingThreshold = v.minutes) }),
        Field("sittingStepLimit", "Sitting step limit", "steps", 10..1000,
            { it.sittingStepLimit }, { s, v -> s.copy(sittingStepLimit = v) }),
        Field("resetWalkSteps", "Reset walk", "steps", 50..2000,
            { it.resetWalkSteps }, { s, v -> s.copy(resetWalkSteps = v) }),
        Field("resetWalkWindowMinutes", "Reset walk window", "minutes", 1..30,
            { it.resetWalkWindow.inWholeMinutes.toInt() }, { s, v -> s.copy(resetWalkWindow = v.minutes) }),
    )

    /** The editable values of [settings], keyed by name. */
    fun values(settings: Settings): Map<String, Int> = fields.associate { it.key to it.read(settings) }

    /** [settings] with [values] applied; a missing key keeps its value, one out of range is refused. */
    fun applyTo(settings: Settings, values: Map<String, Int>): Settings = fields.fold(settings) { current, field ->
        val value = values[field.key] ?: return@fold current
        require(value in field.range) {
            "${field.label} must be ${field.range.first}–${field.range.last} ${field.unit}."
        }
        field.write(current, value)
    }

    /** The settings every poll passes to the engine. */
    fun load(context: Context): Settings {
        val prefs = NudgeService.prefs(context)
        return applyTo(Settings(), fields.filter { prefs.contains(it.key) }.associate { it.key to prefs.getInt(it.key, 0) })
    }

    /** Validates and saves [values]; takes effect on the next poll. */
    fun save(context: Context, values: Map<String, Int>) {
        applyTo(Settings(), values)
        val known = values.filterKeys { key -> fields.any { it.key == key } }
        NudgeService.prefs(context).edit().apply { known.forEach { (k, v) -> putInt(k, v) } }.apply()
    }
}
