package com.shloka.reminder

import android.util.Base64
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

/** [temporary] problems are worth retrying; the rest need the user. */
class SyncException(message: String, val temporary: Boolean = false) : Exception(message)

/** The few GitHub calls the backup needs, limited to one repository. */
class GitHub(private val repo: String, private val token: String) {
    class Info(val isPublic: Boolean, val tokenExpires: String?)
    class RemoteFile(val text: String, val sha: String)
    private class Response(val code: Int, val body: String, val tokenExpires: String?)

    fun info(): Info {
        val response = call("GET", "")
        if (response.code == 404) throw SyncException(
            "GitHub can't find $repo with this sign-in. Check the name, and that access to this repository is allowed."
        )
        check(response)
        return Info(!JSONObject(response.body).optBoolean("private"), response.tokenExpires)
    }

    /** Null if the file does not exist yet. */
    fun read(path: String): RemoteFile? {
        val response = call("GET", "/contents/$path")
        if (response.code == 404) return null
        check(response)
        val json = JSONObject(response.body)
        val text = if (json.optString("encoding") == "base64") {
            Base64.decode(json.getString("content"), Base64.DEFAULT).decodeToString()
        } else { // GitHub leaves out the content of files over 1 MB
            call("GET", "/contents/$path", accept = "application/vnd.github.raw+json").also(::check).body
        }
        return RemoteFile(text, json.getString("sha"))
    }

    /** False if the file changed on GitHub since [previous] was read. */
    fun write(path: String, text: String, previous: RemoteFile?, message: String): Boolean {
        val body = JSONObject()
            .put("message", message)
            .put("content", Base64.encodeToString(text.encodeToByteArray(), Base64.NO_WRAP))
            .putOpt("sha", previous?.sha)
        val response = call("PUT", "/contents/$path", body.toString())
        if (response.code == 409 || response.code == 422) return false
        if (response.code == 403 || response.code == 404) throw SyncException(NO_WRITE)
        check(response)
        return true
    }

    private fun check(response: Response) {
        when (response.code) {
            in 200..299 -> return
            401 -> throw SyncException("GitHub did not accept the token. It may be mistyped, expired or cancelled.")
            403 -> throw SyncException(NO_WRITE)
            else -> throw SyncException(
                "GitHub answered with error ${response.code}.", temporary = response.code >= 500,
            )
        }
    }

    private fun call(
        method: String, path: String, body: String? = null,
        accept: String = "application/vnd.github+json",
    ): Response {
        val connection = URL("$api/repos/$repo$path").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "ShlokaReminder")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.encodeToByteArray()) }
            }
            val code = connection.responseCode
            val limited = connection.getHeaderField("X-RateLimit-Remaining") == "0" ||
                connection.getHeaderField("Retry-After") != null
            if (code == 429 || (code == 403 && limited)) {
                throw SyncException("GitHub is busy. The app will try again later.", temporary = true)
            }
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return Response(
                code, stream?.use { it.readBytes().decodeToString() }.orEmpty(),
                connection.getHeaderField("GitHub-Authentication-Token-Expiration")?.take(10),
            )
        } catch (e: IOException) {
            throw SyncException("Could not reach GitHub. The app will try again when you are online.", temporary = true)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal var api = "https://api.github.com"

        private const val NO_WRITE =
            "GitHub does not let this app save to the repository. The token needs the permission Contents: Read and write."

        private val repoPattern =
            Regex("^(?:(?:https?://)?(?:www\\.)?github\\.com/|git@github\\.com:)?([\\w-]+)/([\\w.-]+?)(?:\\.git)?(?:/.*)?$")

        /** "owner/name" from a web address, clone address or plain name; null if it is neither. */
        fun parseRepo(text: String): String? =
            repoPattern.matchEntire(text.trim())?.let { "${it.groupValues[1]}/${it.groupValues[2]}" }
    }
}

/** Parses a backup, turning any damage into a message instead of a crash. */
fun decodeBackup(text: String, name: String): AppData = try {
    Store.decode(text)
} catch (e: JSONException) {
    throw SyncException("$name could not be read, so nothing was changed.")
} catch (e: RuntimeException) { // unknown day, unknown setting
    throw SyncException("$name could not be read, so nothing was changed.")
}

/**
 * "Sign in with GitHub" for an app without a server: the user types a short code on GitHub.
 * Works with the Client ID of an OAuth app or a GitHub App. No client secret is involved.
 */
class DeviceLogin(private val clientId: String) {
    class Code(val userCode: String, val page: String, val deviceCode: String, val interval: Int, val expiresIn: Int)

    fun start(): Code {
        // "repo" is the narrowest OAuth app scope that can write to a private repository.
        val json = post("/login/device/code", "client_id" to clientId, "scope" to "repo")
        problem(json.optString("error"))
        return Code(
            json.getString("user_code"), json.getString("verification_uri"),
            json.getString("device_code"), json.optInt("interval", 5), json.optInt("expires_in", 900),
        )
    }

    /** Waits until the user has approved on GitHub, and returns the access token. */
    suspend fun await(code: Code): String {
        var interval = code.interval
        val giveUpAt = System.nanoTime() + code.expiresIn * 1_000_000_000L
        while (System.nanoTime() < giveUpAt) {
            delay(interval * 1000L)
            val json = try {
                withContext(Dispatchers.IO) {
                    post(
                        "/login/oauth/access_token", "client_id" to clientId, "device_code" to code.deviceCode,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                    )
                }
            } catch (e: SyncException) {
                if (e.temporary) continue else throw e
            }
            if (json.has("access_token")) {
                if (json.has("expires_in")) throw SyncException(
                    "This sign-in would stop working after a few hours. In your app's settings on GitHub, turn off expiring user access tokens, then sign in again."
                )
                return json.getString("access_token")
            }
            when (val error = json.optString("error")) {
                "authorization_pending" -> Unit
                "slow_down" -> interval = maxOf(json.optInt("interval"), interval + 5)
                else -> problem(error.ifEmpty { "unknown" })
            }
        }
        problem("expired_token")
        error("unreachable")
    }

    private fun problem(error: String) {
        if (error.isEmpty()) return
        throw SyncException(
            when (error) {
                "device_flow_disabled" -> "Turn on Enable Device Flow in your app's settings on GitHub, then try again."
                "expired_token" -> "The code expired. Start the sign-in again."
                "access_denied" -> "The sign-in was cancelled on GitHub."
                "incorrect_client_credentials" -> BAD_CLIENT
                else -> "GitHub refused the sign-in ($error)."
            }
        )
    }

    private fun post(path: String, vararg fields: Pair<String, String>): JSONObject {
        val connection = URL(site + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.doOutput = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "ShlokaReminder")
            val form = fields.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
            connection.outputStream.use { it.write(form.encodeToByteArray()) }
            val code = connection.responseCode
            if (code == 404) throw SyncException(BAD_CLIENT)
            if (code == 429 || code >= 500) throw SyncException("GitHub is busy. Try again in a moment.", temporary = true)
            val stream = if (code < 400) connection.inputStream else connection.errorStream
            return JSONObject(stream?.use { it.readBytes().decodeToString() }.orEmpty())
        } catch (e: IOException) {
            throw SyncException("Could not reach GitHub. Check your connection.", temporary = true)
        } catch (e: JSONException) {
            throw SyncException("GitHub gave an unexpected answer. Try again in a moment.")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        internal var site = "https://github.com"
        private const val BAD_CLIENT = "GitHub doesn't know this Client ID. Copy it again from your app's page on GitHub."
    }
}
