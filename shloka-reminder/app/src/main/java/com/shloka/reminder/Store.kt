package com.shloka.reminder

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.time.DayOfWeek
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

class ShlokaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Alarms.createChannels(this)
        Alarms.scheduleAll(this)
        val sync = Sync.get(this)
        sync.keepInStep()
        CoroutineScope(Dispatchers.Default).launch {
            // Wait a little after a change, so a few quick edits become one backup.
            Store.get(this@ShlokaApp).data.map { it.forBackup() }.distinctUntilChanged().drop(1)
                .collect { sync.request(delaySeconds = 5) }
        }
    }
}

/** All app data, kept in one small JSON file on the phone. */
class Store private constructor(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "shlokas.json"))
    private val state = MutableStateFlow(
        if (file.baseFile.exists()) decode(file.readFully().decodeToString())
        else AppData(starter(context)).also(::write)
    )
    val data: StateFlow<AppData> = state.asStateFlow()

    @Synchronized
    fun update(change: (AppData) -> AppData) {
        val next = change(state.value)
        write(next)
        state.value = next
    }

    private fun write(data: AppData) {
        val out = file.startWrite()
        try {
            out.write(encode(data).encodeToByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    companion object {
        @Volatile private var instance: Store? = null

        fun get(context: Context): Store = instance ?: synchronized(this) {
            instance ?: Store(context.applicationContext).also { instance = it }
        }

        /** The built-in shlokas of a new install. */
        fun starter(context: Context): List<Shloka> = ShlokaParser.parse(
            context.assets.open("starter_shlokas.md").bufferedReader().use { it.readText() }
        )

        fun encode(data: AppData, indent: Int = 0): String = JSONObject()
            .put("shlokas", JSONArray(data.shlokas.map {
                JSONObject().put("id", it.id).put("reference", it.reference)
                    .put("sanskrit", it.sanskrit).put("transliteration", it.transliteration)
                    .put("translation", it.translation).put("note", it.note).put("link", it.link)
            }))
            .put("reminders", JSONArray(data.reminders.map {
                JSONObject().put("id", it.id).put("hour", it.hour).put("minute", it.minute)
                    .put("days", JSONArray(it.days.map(DayOfWeek::getValue)))
                    .put("pick", it.pick.name).putOpt("fixed", it.fixedShlokaId)
                    .put("ring", it.ring).put("enabled", it.enabled)
            }))
            .putOpt("lastShown", data.lastShownId)
            .put("sort", data.sort.name)
            .let { if (indent > 0) it.toString(indent) else it.toString() }

        fun decode(json: String): AppData {
            val root = JSONObject(json)
            return AppData(
                shlokas = root.getJSONArray("shlokas").objects().map {
                    // Lenient, because the backup file can be edited by hand on GitHub.
                    val reference = it.getString("reference")
                    Shloka(
                        id = it.stringOrNull("id")
                            ?: UUID.nameUUIDFromBytes(reference.encodeToByteArray()).toString(),
                        reference = reference,
                        sanskrit = it.optString("sanskrit"),
                        transliteration = it.optString("transliteration"),
                        translation = it.optString("translation"),
                        note = it.optString("note"), link = it.optString("link"),
                    )
                },
                reminders = root.getJSONArray("reminders").objects().map {
                    val days = it.getJSONArray("days")
                    Reminder(
                        id = it.getString("id"), hour = it.getInt("hour"),
                        minute = it.getInt("minute"),
                        days = (0 until days.length()).map { i -> DayOfWeek.of(days.getInt(i)) }.toSet(),
                        pick = Pick.valueOf(it.getString("pick")),
                        fixedShlokaId = it.stringOrNull("fixed"),
                        ring = it.getBoolean("ring"), enabled = it.getBoolean("enabled"),
                    )
                },
                lastShownId = root.stringOrNull("lastShown"),
                sort = root.stringOrNull("sort")?.let(Sort::valueOf) ?: Sort.VERSE,
            )
        }

        private fun JSONArray.objects() = (0 until length()).map(::getJSONObject)
        private fun JSONObject.stringOrNull(name: String) = if (has(name)) getString(name) else null
    }
}
