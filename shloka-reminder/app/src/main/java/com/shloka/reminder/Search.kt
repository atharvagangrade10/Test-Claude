package com.shloka.reminder

import java.text.Normalizer

/**
 * Finds shlokas by reference, verse, translation or note. Diacritics don't matter, and common
 * English spellings work too: "krishna", "krsna" and "kṛṣṇa" are the same.
 */
class ShlokaSearch(shlokas: List<Shloka>) {
    private val entries = shlokas.map { shloka ->
        val text = with(shloka) {
            listOf(reference, book.title, sanskrit, transliteration, translation, note).joinToString(" ")
        }
        // ṛ is written both "ri" and "r"
        shloka to " ${fold(text, vocalicR = "ri")} ${fold(text, vocalicR = "r")} "
    }

    /** Every word has to appear, in any order. A blank query finds everything. */
    fun find(query: String): List<Shloka> {
        val words = fold(query, vocalicR = "ri").split(" ").filter { it.isNotEmpty() }
        return entries.filter { (_, text) ->
            // Numbers match from their start, so 7.2 finds 7.24 but not 17.2.
            words.all { if (it[0].isDigit()) " $it" in text else it in text }
        }.map { it.first }
    }

    private fun fold(text: String, vocalicR: String) =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
            .replace("r\u0323", vocalicR)
            .replace(latinMarks, "")
            .replace(ignored, "")
            .replace(betweenLetterAndDigit, " ")
            .replace(separators, " ")
            .replace("sh", "s").replace("ch", "c").replace("w", "v")
            .replace("aa", "a").replace("ee", "i").replace("oo", "u")

    private companion object {
        val latinMarks = Regex("\\p{InCombiningDiacriticalMarks}+")
        // Joiners, and visarga, which is often typed as a colon.
        val ignored = Regex("[\u200c\u200d\u0903:]")
        val betweenLetterAndDigit = Regex("(?<=[a-z])(?=\\d)")
        // Everything but letters, vowel signs, digits, and the dot inside 2.12
        val separators = Regex("(?:(?!(?<=\\d)\\.(?=\\d))[^\\p{L}\\p{M}\\p{N}])+")
    }
}
