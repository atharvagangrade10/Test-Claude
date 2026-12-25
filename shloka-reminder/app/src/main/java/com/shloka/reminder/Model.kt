package com.shloka.reminder

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

data class Shloka(
    val reference: String,
    val sanskrit: String = "",
    val transliteration: String = "",
    val translation: String = "",
    val note: String = "",
    val link: String = "",
    val id: String = UUID.randomUUID().toString(),
) {
    /** "ŚB 5.5.1" and "sb 5.5.1" are the same verse. */
    val key: String
        get() = Normalizer.normalize(reference, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
}

enum class Pick { IN_ORDER, RANDOM, FIXED }

data class Reminder(
    val hour: Int,
    val minute: Int,
    val days: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val pick: Pick = Pick.IN_ORDER,
    val fixedShlokaId: String? = null,
    val ring: Boolean = true,
    val enabled: Boolean = true,
    val id: String = UUID.randomUUID().toString(),
) {
    fun nextAfter(now: ZonedDateTime): ZonedDateTime? {
        if (!enabled) return null
        return (0L..7L).asSequence()
            .map { now.toLocalDate().plusDays(it) }
            .filter { it.dayOfWeek in days }
            .map { it.atTime(LocalTime.of(hour, minute)).atZone(now.zone) }
            .firstOrNull { it.isAfter(now) }
    }
}

data class AppData(
    val shlokas: List<Shloka> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val lastShownId: String? = null,
) {
    fun choose(reminder: Reminder?): Shloka? {
        if (shlokas.isEmpty()) return null
        val last = shlokas.indexOfFirst { it.id == lastShownId }
        val next = shlokas[(last + 1) % shlokas.size]
        return when (reminder?.pick) {
            Pick.FIXED -> shlokas.find { it.id == reminder.fixedShlokaId } ?: next
            Pick.RANDOM -> shlokas.filter { it.id != lastShownId }.randomOrNull() ?: next
            else -> next
        }
    }
}
