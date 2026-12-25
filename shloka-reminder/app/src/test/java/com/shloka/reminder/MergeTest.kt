package com.shloka.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MergeTest {
    private fun s(ref: String, note: String = "", translation: String = "t", id: String = ref) =
        Shloka(ref, translation = translation, note = note, id = id)
    private val a = s("BG 1.1")
    private val b = s("BG 1.2")
    private val c = s("BG 1.3")
    private fun data(vararg s: Shloka) = AppData(s.toList())

    @Test fun additionsOnBothSidesAreKept() =
        assertEquals(listOf(a, c, b), Merge.threeWay(data(a), data(a, b), data(a, c)).shlokas)

    @Test fun deletionsOnEitherSideCarryOver() {
        assertEquals(listOf(b), Merge.threeWay(data(a, b), data(b), data(a, b)).shlokas)
        assertEquals(listOf(b), Merge.threeWay(data(a, b), data(a, b), data(b)).shlokas)
    }

    @Test fun anEditBeatsADeletion() {
        val edited = a.copy(note = "n")
        assertEquals(listOf(edited), Merge.threeWay(data(a), data(edited), data()).shlokas)
        assertEquals(listOf(edited), Merge.threeWay(data(a), data(), data(edited)).shlokas)
    }

    @Test fun editsToDifferentPartsAreCombined() {
        val merged = Merge.threeWay(data(a), data(a.copy(note = "mine")), data(a.copy(translation = "theirs")))
        assertEquals(listOf(a.copy(note = "mine", translation = "theirs")), merged.shlokas)
        val clash = Merge.threeWay(data(a), data(a.copy(note = "phone")), data(a.copy(note = "web")))
        assertEquals("phone", clash.shlokas.single().note)
    }

    @Test fun newPhoneTakesOverTheBackup() {
        // On the old phone: 1.1 got a note, 1.2 was deleted, 1.3 was added.
        val remote = AppData(
            listOf(a.copy(id = "old-a", note = "n"), c), listOf(Reminder(6, 0, id = "r")), sort = Sort.NEWEST,
        )
        val phone = AppData(listOf(a.copy(id = "new-a"), b.copy(id = "new-b")), lastShownId = "new-a")
        val base = Merge.firstSyncBase(listOf(a.copy(id = "x"), b.copy(id = "y")), phone, remote)
        val merged = Merge.threeWay(base, phone, remote)
        assertEquals(remote.copy(lastShownId = "old-a"), merged)
    }

    @Test fun restoringAFileOnlyAdds() {
        val fixed = Reminder(6, 0, pick = Pick.FIXED, fixedShlokaId = "file-a")
        val file = AppData(listOf(a.copy(id = "file-a", note = "old"), b), listOf(fixed))
        val restored = Merge.addMissing(data(a.copy(note = "new"), c), file)
        assertEquals(listOf(a.copy(note = "new"), c, b), restored.shlokas)
        assertEquals(a.id, restored.reminders.single().fixedShlokaId)
        assertEquals(restored, Merge.addMissing(restored, file))
    }

    @Test fun readableFileReadsBackTheSame() {
        val starter = ShlokaParser.parse(java.io.File("src/main/assets/starter_shlokas.md").readText())
        val data = AppData(starter)
        val back = ShlokaParser.parse(Markdown.render(data))
        assertEquals(data.ordered.map { it.copy(id = "") }, back.map { it.copy(id = "") })
        assertEquals(data, Merge.applyMarkdown(Markdown.render(data), data, data))
    }

    @Test fun handEditsInTheReadableFile() {
        val old = data(a.copy(note = "keep *this* exactly"), b)
        val text = Markdown.render(old).replaceFirst("Translation:\n\nt", "Translation:\n\nbetter") +
            "\nCC Madhya 22.54\nTranslation:\nFaith.\n"
        val result = Merge.applyMarkdown(text, old, old).shlokas
        assertEquals(a.copy(translation = "better", note = "keep *this* exactly"), result[0])
        assertEquals(b, result[1])
        assertEquals("CC Madhya 22.54", result[2].reference)
        assertEquals("missing text deletes nothing", old, Merge.applyMarkdown("", old, old))
    }

    @Test fun staleReadableFileDoesNotUndoChangesInTheBackup() {
        val base = data(a, b)
        val backup = data(a.copy(note = "edited in json"))
        assertEquals(backup, Merge.applyMarkdown(Markdown.render(base), backup, base))
    }

    @Test fun repositoryAddresses() {
        listOf(
            "https://github.com/you/my-shlokas.git", "https://github.com/you/my-shlokas", "you/my-shlokas",
            " github.com/you/my-shlokas/ ", "git@github.com:you/my-shlokas.git",
            "https://github.com/you/my-shlokas/tree/main",
        ).forEach { assertEquals(it, "you/my-shlokas", GitHub.parseRepo(it)) }
        listOf("", "my-shlokas", "https://gitlab.com/you/my-shlokas", "you/my shlokas")
            .forEach { assertNull(it, GitHub.parseRepo(it)) }
    }
}
