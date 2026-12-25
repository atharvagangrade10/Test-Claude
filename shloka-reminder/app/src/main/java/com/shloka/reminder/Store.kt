package com.shloka.reminder

import android.app.Application
import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.time.DayOfWeek
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class ShlokaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Alarms.createChannels(this)
        Alarms.scheduleAll(this)
    }
}

/** All app data, kept in one small JSON file on the phone. */
class Store private constructor(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "shlokas.json"))
    private val state = MutableStateFlow(
        if (file.baseFile.exists()) decode(file.readFully().decodeToString())
        else AppData(
            shlokas = ShlokaParser.parse(
                context.assets.open("starter_shlokas.md").bufferedReader().use { it.readText() }
            )
        ).also(::write)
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

        fun encode(data: AppData): String = JSONObject()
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
            .toString()

        fun decode(json: String): AppData {
            val root = JSONObject(json)
            return AppData(
                shlokas = root.getJSONArray("shlokas").objects().map {
                    Shloka(
                        id = it.getString("id"), reference = it.getString("reference"),
                        sanskrit = it.getString("sanskrit"),
                        transliteration = it.getString("transliteration"),
                        translation = it.getString("translation"),
                        note = it.getString("note"), link = it.getString("link"),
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
