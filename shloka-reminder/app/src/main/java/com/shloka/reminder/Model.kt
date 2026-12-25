package com.shloka.reminder

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.UUID

enum class Book(val title: String, private val names: Regex?) {
    GITA("Bhagavad Gita", Regex("^(bg|b g|((sh?r(i|ee) ?(ma[dt] )?)?bhag\\w* ?)?gh?(i|ee)ta)\\b")),
    BHAGAVATAM(
        "Srimad Bhagavatam",
        Regex("^(sb|s b)\\b|^(sh?r(i|ee) ?ma[dt] ?)?bhaga?[vw]at\\w* (puranam? |canto )?\\d"),
    ),
    CHARITAMRITA(
        "Chaitanya Charitamrita",
        Regex("^(cc|c c|(sh?r(i|ee) )?ch?aitanya ?ch?arit\\w*)\\b|^(adi|madhya|antya)( lila)? \\d"),
    ),
    OTHER("Other", null);

    companion object {
        /** [name] is a reference in lower case without diacritics or punctuation. */
        fun of(name: String) = entries.firstOrNull { it.names?.containsMatchIn(name) == true } ?: OTHER
    }
}

enum class Sort(val title: String) {
    VERSE("Chapter and verse"),
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
}

data class Shloka(
    val reference: String,
    val sanskrit: String = "",
    val transliteration: String = "",
    val translation: String = "",
    val note: String = "",
    val link: String = "",
    val id: String = UUID.randomUUID().toString(),
) {
    private val plainReference: String
        get() = Normalizer.normalize(reference, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    /** For a personal note that was pasted without its "Note:" label. */
    fun moveLastParagraphToNote(): Shloka {
        val paragraphs = translation.split("\n\n")
        if (paragraphs.size < 2) return this
        return copy(
            translation = paragraphs.dropLast(1).joinToString("\n\n"),
            note = listOf(paragraphs.last(), note).filter { it.isNotEmpty() }.joinToString("\n\n"),
        )
    }

    val book: Book get() = Book.of(plainReference)

    /** Adi, Madhya and Antya, then chapter and verse as numbers, so 7.7 comes before 7.24. */
    private val position: List<Int>
        get() {
            val lila = listOf("adi", "madhya", "antya").indexOfFirst { it in plainReference.split(" ") }
            val numbers = Regex("\\d+").findAll(plainReference).map { it.value.toIntOrNull() ?: Int.MAX_VALUE }
            return (if (book == Book.CHARITAMRITA) listOf(lila) else emptyList()) + numbers
        }

    /** "ŚB 5.5.1", "sb 5.5.1" and "Srimad Bhagavatam 5.5.1" are the same verse. */
    val key: String
        get() = if (book == Book.OTHER) plainReference else "$book ${position.joinToString(".")}"

    companion object {
        val byVerse = Comparator<Shloka> { a, b ->
            val x = a.position
            val y = b.position
            x.zip(y).firstOrNull { (m, n) -> m != n }?.let { (m, n) -> m.compareTo(n) }
                ?: x.size.compareTo(y.size)
        }
    }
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
    val sort: Sort = Sort.VERSE,
) {
    /** Book by book, sorted as chosen. Reminders set to "next in order" follow this too. */
    val ordered: List<Shloka> by lazy {
        val sorted = when (sort) { // new shlokas are always added at the end
            Sort.VERSE -> shlokas.sortedWith(Shloka.byVerse)
            Sort.NEWEST -> shlokas.reversed()
            Sort.OLDEST -> shlokas
        }
        sorted.sortedBy { it.book }
    }

    fun choose(reminder: Reminder?): Shloka? {
        if (shlokas.isEmpty()) return null
        val last = ordered.indexOfFirst { it.id == lastShownId }
        val next = ordered[(last + 1) % ordered.size]
        return when (reminder?.pick) {
            Pick.FIXED -> shlokas.find { it.id == reminder.fixedShlokaId } ?: next
            Pick.RANDOM -> shlokas.filter { it.id != lastShownId }.randomOrNull() ?: next
            else -> next
        }
    }
}
