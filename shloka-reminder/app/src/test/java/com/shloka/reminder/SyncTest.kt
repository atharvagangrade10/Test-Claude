package com.shloka.reminder

import android.app.AlarmManager
import android.app.Application
import android.net.Uri
import android.util.Base64
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.File
import javax.crypto.spec.SecretKeySpec
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager

/** Runs the real sync code against a small stand-in for GitHub. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xhdpi")
class SyncTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val store get() = Store.get(context)
    private val sync get() = Sync.get(context)
    private val server = MockWebServer()
    private val github = FakeGitHub()

    private class FakeGitHub : Dispatcher() {
        val files = mutableMapOf<String, String>()
        val commits = mutableListOf<String>()
        var token = "good-token"
        var isPrivate = true
        var writable = true
        var beforeWrite: () -> Unit = {}

        val loginAnswers = ArrayDeque<String>()

        fun sha(name: String) = files[name]?.hashCode()?.toString()

        @Synchronized override fun dispatch(request: RecordedRequest): MockResponse {
            fun answer(code: Int, body: String = "{}") = MockResponse().setResponseCode(code).setBody(body)
                .addHeader("GitHub-Authentication-Token-Expiration", "2099-03-01 10:00:00 UTC")
            if (request.path == "/login/device/code") {
                val form = request.body.readUtf8()
                if ("client_id=my-app" !in form) return answer(404)
                return answer(200, """{"device_code":"d","user_code":"WDJB-MJHT","verification_uri":"https://github.com/login/device","interval":0,"expires_in":60}""")
            }
            if (request.path == "/login/oauth/access_token") return answer(200, loginAnswers.removeFirst())
            if (request.getHeader("Authorization") != "Bearer $token") return answer(401)
            val path = request.path!!
            if (!path.startsWith("/repos/you/my-shlokas")) return answer(404)
            val name = path.substringAfter("/contents/", "")
            if (name.isEmpty()) return answer(200, """{"private": $isPrivate}""")
            if (request.method == "GET") {
                val text = files[name] ?: return answer(404)
                val content = Base64.encodeToString(text.encodeToByteArray(), Base64.DEFAULT)
                return answer(200, JSONObject().put("encoding", "base64").put("content", content).put("sha", sha(name)).toString())
            }
            if (!writable) return answer(403)
            beforeWrite().also { beforeWrite = {} }
            val body = JSONObject(request.body.readUtf8())
            if (body.optString("sha") != sha(name).orEmpty()) return answer(409)
            files[name] = Base64.decode(body.getString("content"), Base64.DEFAULT).decodeToString()
            commits += name
            return answer(200)
        }
    }

    @Before fun start() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        TokenVault.key = { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        server.dispatcher = github
        server.start()
        GitHub.api = server.url("").toString().trimEnd('/')
        DeviceLogin.site = GitHub.api
        sync.disconnect()
        File(context.filesDir, "sync_base.json").delete()
        store.update { AppData(Store.starter(context)) }
    }

    @After fun stop() {
        server.shutdown()
        forgetSingletons()
    }

    private fun remote() = Store.decode(github.files.getValue(Sync.BACKUP))
    private fun connect() = sync.connect("you/my-shlokas", "good-token")

    @Test fun firstBackupThenOnlyRealChangesAreSaved() {
        connect()
        assertEquals(listOf(Sync.READABLE, Sync.BACKUP), github.commits)
        assertEquals(store.data.value.forBackup(), remote())
        assertTrue("कृष्णवर्णं" in github.files.getValue(Sync.READABLE))

        store.update { it.copy(lastShownId = it.shlokas[3].id) }
        assertTrue(sync.run())
        assertEquals(2, github.commits.size)

        store.update { it.copy(shlokas = it.shlokas.drop(1)) }
        sync.run()
        assertEquals(10, remote().shlokas.size)
        assertEquals(10, store.data.value.shlokas.size)
    }

    @Test fun picksUpWhatWasAddedOnGitHub() {
        connect()
        github.files[Sync.READABLE] += "\n### CC Madhya 22.54\n\nTranslation:\n\nFaith.\n"
        sync.run()
        assertEquals("CC Madhya 22.54", store.data.value.shlokas.last().reference)
        assertEquals("CC Madhya 22.54", remote().shlokas.last().reference)
        val commits = github.commits.size
        sync.run()
        assertEquals("settles after one round", commits, github.commits.size)
    }

    @Test fun aNewPhoneGetsEverythingBackIncludingAlarms() {
        val fixed = store.data.value.shlokas[2]
        store.update {
            it.copy(
                shlokas = it.shlokas.drop(1) + Shloka("CC Adi 1.1", translation = "x"),
                reminders = listOf(Reminder(6, 30, pick = Pick.FIXED, fixedShlokaId = fixed.id)),
            )
        }
        connect()
        val before = store.data.value

        sync.disconnect()
        File(context.filesDir, "sync_base.json").delete()
        store.update { AppData(Store.starter(context)) }
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val scheduled = alarms.scheduledAlarms.size
        connect()
        assertEquals(before, store.data.value)
        assertEquals("the restored reminder is set", scheduled + 1, alarms.scheduledAlarms.size)
        assertEquals("nothing needed saving", 2, github.commits.size)
    }

    @Test fun aChangeOnGitHubDuringTheSaveIsNotLost() {
        connect()
        store.update { d -> d.copy(shlokas = d.shlokas.map { if (it.reference == "BG 2.12") it.copy(note = "mine") else it }) }
        github.beforeWrite = { github.files[Sync.READABLE] += "\nBG 18.66\nTranslation:\nSurrender.\n" }
        assertTrue(sync.run())
        assertEquals("mine", remote().shlokas.single { it.reference == "BG 2.12" }.note)
        assertTrue(remote().shlokas.any { it.reference == "BG 18.66" })
        assertEquals(remote(), store.data.value.forBackup())
    }

    @Test fun problemsAreExplainedAndNothingIsLost() {
        val before = store.data.value
        val wrong = assertThrows(SyncException::class.java) { sync.connect("you/my-shlokas", "bad") }
        assertTrue("did not accept the token" in wrong.message!!)
        assertThrows(SyncException::class.java) { sync.connect("you/other", "good-token") }
        assertNull(sync.status.value.repo)

        github.writable = false
        connect()
        assertTrue("Contents: Read and write" in sync.status.value.error!!)
        github.writable = true
        assertTrue(sync.run())
        assertNull(sync.status.value.error)

        github.files[Sync.BACKUP] = "{ broken"
        sync.run()
        assertTrue("could not be read" in sync.status.value.error!!)
        assertEquals("{ broken", github.files[Sync.BACKUP])
        assertEquals(before, store.data.value)

        server.shutdown()
        assertFalse("offline is retried", sync.run())
        assertEquals(before, store.data.value)
    }

    @Test fun theTokenIsNotStoredReadably() {
        connect()
        val prefs = context.getSharedPreferences("github", 0).all
        assertFalse(prefs.values.any { "good-token" in it.toString() })
        assertEquals("good-token", TokenVault.decrypt(prefs["token"] as String))
        assertNull(TokenVault.decrypt("AAAA"))
        assertFalse(github.files.values.any { "good-token" in it })
    }

    @Test fun savingToAndRestoringFromAFile() {
        val uri = Uri.fromFile(File(context.cacheDir, "copy.json"))
        assertEquals("Saved 11 shlokas.", saveTo(context, uri))
        store.update { it.copy(shlokas = it.shlokas.take(4)) }
        assertEquals("Added 7 shlokas and 0 reminders.", restoreFrom(context, uri))
        File(context.cacheDir, "copy.json").writeText("hello")
        assertThrows(SyncException::class.java) { restoreFrom(context, uri) }
        assertEquals(11, store.data.value.shlokas.size)
    }

    @Test fun connectingFromTheScreen() {
        github.isPrivate = false
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            compose.onNodeWithText("Backup").performClick()
            activity.shot("12-backup")
            compose.onNodeWithText("Repository").performTextInput("https://github.com/you/my-shlokas.git")
            compose.onNodeWithText("Token").performTextInput("bad")
            compose.onNodeWithText("Connect and back up").performScrollTo().performClick()
            waitFor("did not accept the token")
            activity.shot("13-backup-error")
            compose.onNodeWithText("Token").performTextReplacement("good-token")
            compose.onNodeWithText("Connect and back up").performScrollTo().performClick()
            waitFor("Last backed up")
            compose.onNodeWithText("This repository is public", substring = true).assertExists()
            activity.shot("14-backup-connected")
        }
        assertEquals("you/my-shlokas", sync.status.value.repo)
        assertEquals(11, remote().shlokas.size)
    }

    @Test fun deviceLogin() = runBlocking {
        val login = DeviceLogin("my-app")
        github.loginAnswers += listOf("""{"error":"authorization_pending"}""", """{"access_token":"good-token"}""")
        assertEquals("good-token", login.await(login.start()))

        suspend fun failure(answer: String): String {
            github.loginAnswers += answer
            return runCatching { login.await(login.start()) }.exceptionOrNull()!!.message!!
        }
        assertTrue("cancelled" in failure("""{"error":"access_denied"}"""))
        assertTrue("turn off expiring" in failure("""{"access_token":"x","expires_in":28800,"refresh_token":"y"}"""))
        assertTrue("Client ID" in assertThrows(SyncException::class.java) { DeviceLogin("nope").start() }.message!!)
    }

    @Test fun signingInFromTheScreen() {
        // Stays pending until the test "approves" on GitHub.
        repeat(100_000) { github.loginAnswers += """{"error":"authorization_pending"}""" }
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            compose.onNodeWithText("Backup").performClick()
            compose.onNodeWithText("Repository").performTextInput("you/my-shlokas")
            compose.onNodeWithText("GitHub sign-in").performClick()
            compose.onNodeWithText("Client ID").performTextInput("my-app")
            compose.onNodeWithText("Sign in with GitHub").performScrollTo().performClick()
            waitFor("WDJB-MJHT")
            activity.shot("15-sign-in")
            synchronized(github) {
                github.loginAnswers.clear()
                github.loginAnswers += """{"access_token":"good-token"}"""
            }
            waitFor("Last backed up")
        }
        assertEquals("my-app", sync.clientId)
        assertEquals(11, remote().shlokas.size)
    }

    private fun waitFor(text: String) = compose.waitUntil(10_000) {
        shadowOf(android.os.Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
}
