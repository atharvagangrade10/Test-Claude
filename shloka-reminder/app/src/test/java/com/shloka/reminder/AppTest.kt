package com.shloka.reminder

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowSettings

/** Drives the real screens and alarms on a simulated Android 15 phone. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class AppTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val store get() = Store.get(context)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    @Before fun startWithStarterShlokas() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val starter = context.assets.open("starter_shlokas.md").bufferedReader().readText()
        store.update { AppData(ShlokaParser.parse(starter)) }
        shadowOf(alarms).scheduledAlarms.toList().forEach { alarms.cancel(it.operation!!) }
    }

    @After fun forget() = forgetSingletons()

    private fun fire(alarm: Int = 0) {
        val operation = shadowOf(alarms).scheduledAlarms[alarm].operation!!
        AlarmReceiver().onReceive(context, shadowOf(operation).savedIntent)
    }

    @Test fun addingPastedTextAndSkippingDuplicates() {
        ActivityScenario.launch(MainActivity::class.java).use {
            it.shot("1-shlokas")
            compose.onNodeWithText("Add shloka", useUnmergedTree = true).performClick()
            compose.onNode(hasSetTextAction()).performTextInput(
                "### BG 2.12\nna tv evāhaṁ\n\n### 1\\. BG 9.34\n```text\nमन्मना भव मद्भक्तो मद्याजी मां नमस्कुरु ।\n\nman-manā bhava mad-bhakto\n```\nTranslation:\n\nEngage your mind always in thinking of Me."
            )
            compose.onNodeWithText("Already saved, will be skipped: BG 2.12").assertExists()
            it.shot("2-add")
            compose.onNodeWithText("Save shloka").performClick()
            compose.waitForIdle()
        }
        assertEquals(12, store.data.value.shlokas.size)
        assertEquals("BG 9.34", store.data.value.shlokas.last().reference)
        assertEquals(store.data.value, Store.decode(Store.encode(store.data.value)))
    }

    @Test fun movingAForgottenNoteInThePreview() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Add shloka", useUnmergedTree = true).performClick()
            compose.waitForIdle()
            compose.onNode(hasSetTextAction()).performTextInput("BG 9.34\nTranslation:\nOne.\n\nTwo.\n\nMine.")
            compose.onNodeWithText("Move last paragraph to my note").performScrollTo().performClick()
            compose.onNodeWithText("Move back to translation").performScrollTo().performClick()
            compose.onNodeWithText("My note").assertDoesNotExist()
            compose.onNodeWithText("Move last paragraph to my note").performScrollTo().performClick()
            compose.onNodeWithText("Move back to translation").performScrollTo()
            it.shot("11-move-note")
            compose.onNodeWithText("Save shloka").performClick()
            compose.waitForIdle()
        }
        val saved = store.data.value.shlokas.last()
        assertEquals("One.\n\nTwo.", saved.translation)
        assertEquals("Mine.", saved.note)
    }

    @Test fun searching() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val field = compose.onNode(hasSetTextAction())
            field.performTextInput("pearls thread")
            compose.onNodeWithText("BG 7.7").assertExists()
            compose.onNodeWithText("BG 2.12").assertDoesNotExist()
            it.shot("16-search")
            // Still there after opening a shloka and coming back
            compose.onNodeWithText("BG 7.7").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("pearls thread").assertExists()
            compose.onNodeWithText("BG 2.12").assertDoesNotExist()

            compose.onNodeWithText("Srimad Bhagavatam").performClick()
            compose.onNodeWithText("Nothing found in Srimad Bhagavatam.").assertExists()
            it.shot("17-search-empty")
            compose.onNodeWithText("Search all books").performClick()
            compose.onNodeWithText("BG 7.7").assertExists()
            compose.onNodeWithContentDescription("Clear search").performClick()
            compose.onNodeWithText("BG 2.12").assertExists()
        }
    }

    @Test fun filteringByBookAndSorting() {
        store.update { it.copy(shlokas = it.shlokas + Shloka("CC Madhya 22.54", translation = "Faith.")) }
        ActivityScenario.launch(MainActivity::class.java).use {
            it.shot("9-books")
            compose.onNodeWithText("Chaitanya Charitamrita").performScrollTo().performClick()
            compose.onNodeWithText("CC Madhya 22.54").assertExists()
            compose.onNodeWithText("BG 2.12").assertDoesNotExist()
            compose.onNodeWithText("Sort").performClick()
            it.shot("10-filtered")
            compose.onNodeWithText("Newest first").performClick()
            compose.waitForIdle()
        }
        assertEquals(Sort.NEWEST, store.data.value.sort)
        assertEquals("BG 4.9", store.data.value.ordered.first().reference)
        assertEquals(Sort.NEWEST, Store.decode(Store.encode(store.data.value)).sort)
    }

    @Test fun dataSavedByTheFirstVersionStillOpens() {
        val old = org.json.JSONObject(Store.encode(store.data.value)).apply { remove("sort") }.toString()
        assertEquals(store.data.value, Store.decode(old))
    }

    @Test fun viewingAndEditing() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("BG 2.12").performClick()
            it.shot("3-view")
            compose.onNodeWithContentDescription("Edit").performClick()
            compose.onNodeWithText("My note (optional)").performScrollTo().performTextInput("We are eternal")
            compose.onNodeWithText("Save shloka").performClick()
            compose.onNodeWithText("We are eternal").assertExists()
        }
        assertEquals("We are eternal", store.data.value.shlokas[1].note)
    }

    @Test fun savingAReminderSetsAnAlarmClock() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Reminders").performClick()
            it.shot("4-reminders-empty")
            compose.onNodeWithText("Add reminder", useUnmergedTree = true).performClick()
            it.shot("5-new-reminder")
            compose.onNodeWithText("Save reminder").performClick()
            it.shot("6-reminders")
        }
        val reminder = store.data.value.reminders.single()
        val alarm = shadowOf(alarms).scheduledAlarms.single()
        assertNotNull(alarm.alarmClockInfo)
        assertEquals(
            reminder.nextAfter(ZonedDateTime.now())!!.toInstant().toEpochMilli(),
            alarm.alarmClockInfo!!.triggerTime,
        )
    }

    @Test fun alarmRingsFullScreenThenRepeatsWithTheNextShloka() {
        store.update { it.copy(reminders = listOf(Reminder(7, 0))) }
        Alarms.scheduleAll(context)
        fire()
        val posted = notifications.activeNotifications.single().notification
        assertNotNull(posted.fullScreenIntent)
        assertTrue(posted.flags and Notification.FLAG_INSISTENT != 0)
        assertEquals("BG 2.12", posted.extras.getString(Notification.EXTRA_TITLE))
        // tomorrow's alarm, plus the one that silences the ringing
        val pending = shadowOf(alarms).scheduledAlarms
        assertEquals(2, pending.size)

        fire(pending.indexOfFirst { it.alarmClockInfo == null })
        val quiet = notifications.activeNotifications.single().notification
        assertEquals(0, quiet.flags and Notification.FLAG_INSISTENT)
        assertEquals("BG 2.12", quiet.extras.getString(Notification.EXTRA_TITLE))

        fire(shadowOf(alarms).scheduledAlarms.indexOfFirst { it.alarmClockInfo != null })
        assertEquals(
            "BG 4.9",
            notifications.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TITLE),
        )
    }

    @Test fun opensDirectlyOnlyWhenAllowedOverOtherApps() {
        store.update { it.copy(reminders = listOf(Reminder(7, 0, ring = false))) }
        Alarms.scheduleAll(context)
        ShadowSettings.setCanDrawOverlays(false)
        fire()
        assertNull(shadowOf(context).nextStartedActivity)
        ShadowSettings.setCanDrawOverlays(true)
        fire()
        assertEquals(
            PopupActivity::class.java.name, shadowOf(context).nextStartedActivity.component!!.className,
        )
    }

    @Test fun popupShowsTheShlokaAndCanSnoozeOrClose() {
        val shloka = store.data.value.shlokas[4]
        Alarms.show(context, shloka, ring = true)
        ActivityScenario.launch<PopupActivity>(PopupActivity.intent(context, shloka.id, true)).use {
            it.shot("7-popup-long")
            compose.onNodeWithText("Again in 10 min").performClick()
            compose.waitForIdle()
        }
        assertEquals(0, notifications.activeNotifications.size)
        fire()
        assertEquals(
            "SB 11.2.42",
            notifications.activeNotifications.single().notification.extras.getString(Notification.EXTRA_TITLE),
        )
        val short = store.data.value.shlokas[1]
        ActivityScenario.launch<PopupActivity>(PopupActivity.intent(context, short.id, true)).use {
            it.shot("8-popup")
            compose.onNodeWithText("Done").performClick()
            it.onActivity { popup -> assertTrue(popup.isFinishing) }
        }
        assertEquals(0, notifications.activeNotifications.size)
    }

    @Test fun rebootSetsAlarmsAgain() {
        store.update { it.copy(reminders = listOf(Reminder(7, 0), Reminder(19, 0), Reminder(20, 0, enabled = false))) }
        RescheduleReceiver().onReceive(context as Context, Intent(Intent.ACTION_BOOT_COMPLETED))
        assertEquals(2, shadowOf(alarms).scheduledAlarms.size)
    }
}
