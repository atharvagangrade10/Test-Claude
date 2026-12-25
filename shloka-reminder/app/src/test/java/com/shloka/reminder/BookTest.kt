package com.shloka.reminder

import org.junit.Assert.assertEquals
import org.junit.Test

class BookTest {
    private fun check(book: Book, vararg references: String) =
        references.forEach { assertEquals(it, book, Shloka(it).book) }

    @Test fun recognisesBooksHoweverTheyAreWritten() {
        check(
            Book.GITA, "BG 2.12", "Bg. 9.34", "B.G. 2.12", "Bhagavad-gītā 2.12",
            "Bhagwat Gita 2.12", "Bhagavad Gita As It Is 2.12", "Gita 2.12",
            "Bhagwad Geeta 2.12", "Shrimad Bhagavad Gita 2.12", "Bhagavadgita 2.12",
        )
        check(
            Book.BHAGAVATAM, "SB 1.2.17", "ŚB 5.5.1", "S.B. 5.5.1", "Śrīmad-Bhāgavatam 1.2.6",
            "Srimad Bhagavatam 1.2.6", "Shrimad Bhagwatam 1.2.6", "Shrimat Bhagwatam 1.2.6",
            "Bhagavatam 1.2.6", "Bhagavata 1.2.6", "Shrimad Bhagwat 1.2.6",
        )
        check(
            Book.CHARITAMRITA, "CC Ādi 17.21", "Cc. Madhya 8.128", "Caitanya-caritāmṛta Antya 20.12",
            "Śrī Caitanya-caritāmṛta, Madhya-līlā 22.54", "Chaitanya Charitamrita Adi 1.1",
            "Chaitanya Charitamrit Adi 1.1", "Ādi-līlā 17.21", "Madhya 8.128",
        )
        check(Book.OTHER, "Brahma-saṁhitā 5.1", "Śrī Īśopaniṣad 1", "Shrimad Something 1.1", "Morning prayer",
            "Uddhava Gita 1.1", "Chaitanya Bhagavata 1.1", "Bhagavat Sandarbha 1.1")
    }

    private fun ordered(sort: Sort, vararg references: String) =
        AppData(references.map { Shloka(it) }, sort = sort).ordered.map { it.reference }

    @Test fun sortsVersesAsNumbersWithinEachBook() = assertEquals(
        listOf(
            "BG 7.7", "BG 7.24", "BG 14.4", "SB 1.2.17", "SB 11.2.42",
            "CC Ādi 17.21", "CC Madhya 8.128", "CC Antya 1.1", "Brahma-saṁhitā 5.1",
        ),
        ordered(
            Sort.VERSE, "Brahma-saṁhitā 5.1", "CC Antya 1.1", "SB 11.2.42", "BG 14.4", "CC Madhya 8.128",
            "BG 7.24", "CC Ādi 17.21", "SB 1.2.17", "BG 7.7",
        ),
    )

    @Test fun sortsByWhenAdded() {
        assertEquals(listOf("BG 1.1", "BG 9.9", "SB 1.1.1"), ordered(Sort.NEWEST, "BG 9.9", "SB 1.1.1", "BG 1.1"))
        assertEquals(listOf("BG 9.9", "BG 1.1", "SB 1.1.1"), ordered(Sort.OLDEST, "BG 9.9", "SB 1.1.1", "BG 1.1"))
    }

    @Test fun sameVerseUnderAnotherNameIsADuplicate() {
        assertEquals(Shloka("ŚB 5.5.1").key, Shloka("Srimad Bhagavatam 5.5.1").key)
        assertEquals(Shloka("CC Ādi 17.21").key, Shloka("Adi-lila 17.21").key)
    }
}
