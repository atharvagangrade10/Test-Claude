package com.shloka.reminder

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    private val starter = ShlokaParser.parse(File("src/main/assets/starter_shlokas.md").readText())
    private val search = ShlokaSearch(starter + Shloka("SB 17.2", note = "x") + Shloka("CC Madhya 22.54", note = "Śraddhā"))
    private fun find(query: String) = search.find(query).map { it.reference }

    @Test fun byReference() {
        listOf("BG 2.12", "bg2.12", "gita 2.12", "2.12").forEach { assertEquals(it, listOf("BG 2.12"), find(it)) }
        assertEquals(listOf("BG 7.2", "BG 7.28", "BG 7.24"), find("bg 7.2"))
        assertEquals("not 17.2", listOf("BG 7.2", "BG 7.28", "BG 7.24"), find("7.2"))
        assertEquals(listOf("ŚB 5.5.1"), find("sb 5.5.1"))
        assertEquals(listOf("CC Madhya 22.54"), find("chaitanya madhya"))
    }

    @Test fun diacriticsAndSpellingDoNotMatter() {
        listOf("kṛṣṇa-varṇaṁ", "krsna varnam", "krishna varnam", "KRISHNA VARNAM")
            .forEach { assertEquals(it, listOf("SB 11.5.32"), find(it)) }
        assertEquals(listOf("SB 1.2.17"), find("shrnvatam"))
        assertEquals(listOf("CC Madhya 22.54"), find("shraddha"))
        assertEquals(listOf("BG 2.12"), find("janadhipah"))
    }

    @Test fun byDevanagariTranslationAndNote() {
        assertEquals(listOf("BG 7.7"), find("मणिगणा"))
        assertEquals("vowel signs matter", emptyList<String>(), find("मणिगणी"))
        assertEquals("either way of writing visarga", listOf("SB 11.2.42"), find("भक्तिः"))
        assertEquals(listOf("BG 7.7"), find("thread pearls"))
        assertEquals(listOf("SB 11.2.42"), find("second chance"))
    }

    @Test fun blankFindsAllAndNonsenseNothing() {
        assertEquals(13, find("  ").size)
        assertEquals(13, find("...").size)
        assertTrue(find("zzz").isEmpty())
    }
}
