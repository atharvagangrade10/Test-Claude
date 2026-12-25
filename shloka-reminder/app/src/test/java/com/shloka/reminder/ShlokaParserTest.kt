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

    @Test fun unlabelledParagraphsStayInTheTranslationUntilMoved() {
        val shloka = get("SB 11.2.42")
        assertEquals("", shloka.note)
        val moved = shloka.moveLastParagraphToNote()
        assertTrue(moved.translation.endsWith("engaged in eating."))
        assertTrue(moved.note.startsWith("Devotional service") && moved.note.endsWith("(a second chance)"))
        assertEquals("a single paragraph never moves", moved, moved.moveLastParagraphToNote())
    }

    @Test fun starterNoteIsLabelled() {
        val starter = ShlokaParser.parse(java.io.File("src/main/assets/starter_shlokas.md").readText())
        assertEquals(listOf("SB 11.2.42"), starter.filter { it.note.isNotEmpty() }.map { it.reference })
        val shloka = starter.single { it.note.isNotEmpty() }
        assertTrue(shloka.translation.endsWith("engaged in eating."))
        assertTrue(shloka.note.startsWith("Devotional service"))
    }

    @Test fun longTranslationAndLabelledNote() = listOf("Note: Mine.", "**My note:**\n\nMine.", "Notes\nMine.").forEach {
        val shloka = ShlokaParser.parse(
            "BG 1.1\nTranslation:\n\nOne.\n\nTwo.\n\n\nThree.\n\n$it\n\nMore.\n\n[Vedabase](https://vedabase.io/x/)"
        ).single()
        assertEquals("One.\n\nTwo.\n\nThree.", shloka.translation)
        assertEquals("Mine.\n\nMore.", shloka.note)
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
