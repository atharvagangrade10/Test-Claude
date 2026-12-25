package com.shloka.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShlokaParserTest {
    private val pasted = javaClass.getResource("/pasted.md")!!.readText()
    private val all = ShlokaParser.parse(pasted)
    private fun get(reference: String) = all.single { it.reference == reference }

    @Test fun findsEveryShlokaInOrder() = assertEquals(
        listOf(
            "SB 11.5.32", "BG 2.12", "BG 7.2", "BG 7.7", "SB 11.2.42", "BG 7.28",
            "SB 1.2.17", "ŚB 5.5.1", "BG 14.4", "BG 7.24", "BG 4.9",
        ),
        all.map { it.reference },
    )

    @Test fun everyPartIsFilledAndClean() = all.forEach {
        assertTrue(it.reference, it.sanskrit.contains("॥") && it.sanskrit.contains("\n"))
        assertFalse(it.reference, Regex("\\p{IsLatin}").containsMatchIn(it.sanskrit))
        assertFalse(it.reference, Regex("\\p{IsDevanagari}").containsMatchIn(it.transliteration))
        assertTrue(it.reference, it.transliteration.length > 40 && it.translation.length > 80)
        assertTrue(it.link, Regex("https://vedabase\\.io/en/library/(sb|bg)/[\\d/]+/").matches(it.link))
        val text = it.toString()
        listOf("```", "\\", "*", "utm_", "Vedabase").forEach { junk -> assertFalse("$junk in $text", junk in text) }
    }

    @Test fun textGluedToTheFenceIsKept() =
        assertTrue(get("BG 7.28").sanskrit.startsWith("येषां त्वन्तगतं"))

    @Test fun personalNoteIsSeparateFromTranslation() {
        val shloka = get("SB 11.2.42")
        assertTrue(shloka.translation.endsWith("engaged in eating."))
        assertTrue(shloka.note.startsWith("Devotional service") && shloka.note.endsWith("(a second chance)"))
        assertEquals(1, all.count { it.note.isNotEmpty() })
    }

    @Test fun keepsVerseLines() = assertEquals(
        "na tv evāhaṁ jātu nāsaṁ\nna tvaṁ neme janādhipāḥ\nna caiva na bhaviṣyāmaḥ\nsarve vayam ataḥ param",
        get("BG 2.12").transliteration,
    )

    @Test fun unescapesBrackets() = assertTrue("[Supersoul]" in get("SB 1.2.17").translation)

    @Test fun readsOtherReferences() {
        val found = ShlokaParser.parse("CC Ādi 17.21\nharer nāma\nTranslation: Chant.\n\n**Bg. 9.34:**\nman-manā bhava")
        assertEquals(listOf("CC Ādi 17.21", "Bg. 9.34"), found.map { it.reference })
        assertEquals("Chant.", found[0].translation)
    }

    @Test fun ignoresTextWithoutAReference() = assertTrue(ShlokaParser.parse("hello\nworld").isEmpty())

    @Test fun diacriticsDoNotMakeANewVerse() = assertEquals(Shloka("ŚB 5.5.1").key, Shloka("sb 5.5.1").key)
}
