package com.shloka.reminder

import java.time.DayOfWeek
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderTest {
    private val friday = ZonedDateTime.parse("2026-12-25T08:00:00+05:30[Asia/Kolkata]")

    @Test fun laterToday() = assertEquals(friday.withHour(9), Reminder(9, 0).nextAfter(friday))

    @Test fun theSameMinuteMeansTomorrow() =
        assertEquals(friday.plusDays(1), Reminder(8, 0).nextAfter(friday))

    @Test fun waitsForAChosenDay() = assertEquals(
        friday.plusDays(7).withHour(7),
        Reminder(7, 0, days = setOf(DayOfWeek.FRIDAY)).nextAfter(friday),
    )

    @Test fun offMeansNever() = assertNull(Reminder(9, 0, enabled = false).nextAfter(friday))

    @Test fun picksInOrderAndWraps() {
        val data = AppData(listOf("a", "b", "c").map { Shloka(it, id = it) })
        val order = generateSequence(data) { it.copy(lastShownId = it.choose(null)!!.id) }
            .drop(1).take(4).map { it.lastShownId }.toList()
        assertEquals(listOf("a", "b", "c", "a"), order)
        repeat(30) {
            val random = Reminder(1, 1, pick = Pick.RANDOM)
            assertNotEquals("b", data.copy(lastShownId = "b").choose(random)!!.id)
        }
        assertEquals("c", data.choose(Reminder(1, 1, pick = Pick.FIXED, fixedShlokaId = "c"))!!.id)
        assertNull(AppData().choose(null))
    }
}
