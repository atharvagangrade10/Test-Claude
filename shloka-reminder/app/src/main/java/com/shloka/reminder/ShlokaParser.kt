package com.shloka.reminder

/**
 * Reads one or many shlokas out of pasted text. A shloka starts at a markdown heading or at a
 * line that is only a reference ("BG 14.4"). Labels, code fences and Vedabase links are
 * understood but optional. After "Translation", the first paragraph is the translation and
 * anything further is kept as a personal note.
 */
object ShlokaParser {
    private enum class Section { VERSE, TRANSLITERATION, TRANSLATION, NOTE }

    private class Draft(val reference: String) {
        var section = Section.VERSE
        val sanskrit = mutableListOf<String>()
        val transliteration = mutableListOf<String>()
        val translation = mutableListOf<String>()
        val note = mutableListOf<String>()
        var link = ""

        fun build() = Shloka(
            reference = reference,
            sanskrit = breakVerse(join(sanskrit)),
            transliteration = join(transliteration),
            translation = join(translation),
            note = join(note),
            link = link,
        )

        private fun join(lines: List<String>) =
            lines.joinToString("\n").trim().replace(Regex("\n{3,}"), "\n\n")

        /** A verse pasted on a single line gets its line breaks back. */
        private fun breakVerse(s: String) =
            if ('\n' in s) s
            else s.replace(Regex("।\\s+"), "।\n").replace(Regex("उवाच\\s+"), "उवाच\n")
    }

    private val fence = Regex("^```(?:text|txt|sanskrit)?", RegexOption.IGNORE_CASE)
    private val markdownLink = Regex("\\[((?:\\\\.|[^\\]\\\\])*)]\\((https?://[^)\\s]+)\\)")
    private val bareLink = Regex("https?://\\S+")
    private val escape = Regex("\\\\([\\p{Punct}])")
    private val label = Regex(
        "^(sanskrit|devanagari|verse|transliteration|translation|meaning|notes?)" +
            "\\s*(?:\\([^)]*\\))?\\s*(?::\\s*(.*))?$",
        RegexOption.IGNORE_CASE,
    )
    private val listNumber = Regex("^\\d+[.)]\\s+")
    private val reference =
        Regex("^(?:[\\p{IsLatin}\\p{M}'’.\\-]+\\s+){1,5}\\d+(?:[.:]\\d+)+(?:\\s*[-–]\\s*\\d+)?$")
    private val devanagari = Regex("\\p{IsDevanagari}")
    private val linkLeftover = Regex("^vedabase\\s*:?$", RegexOption.IGNORE_CASE)
    private val rule = Regex("^[-_=]{3,}$")

    fun parse(text: String): List<Shloka> {
        val drafts = mutableListOf<Draft>()

        for (raw in text.lines()) {
            var line = raw.trim().replace(fence, "").trim()
            val isHeading = line.startsWith("#")

            val found = markdownLink.find(line)
            val link = (found?.groupValues?.get(2) ?: bareLink.find(line)?.value)?.let(::cleanLink)
            line = line.replace(markdownLink) { if (isHeading) it.groupValues[1] else "" }
                .replace(bareLink, "")
                .replace(escape, "$1")
                .replace("*", "")
                .trimStart('#').trim()

            val labelled = label.matchEntire(line)
            val title = line.replace(listNumber, "").trimEnd(':').trim()
            if (labelled == null && title.isNotEmpty() && (isHeading || reference.matches(title))) {
                drafts += Draft(title).also { it.link = link.orEmpty() }
                continue
            }

            val draft = drafts.lastOrNull() ?: continue
            if (link != null) {
                if (draft.link.isEmpty()) draft.link = link
                if (line.isEmpty() || linkLeftover.matches(line)) continue
            }
            if (rule.matches(line)) continue

            if (labelled != null) {
                draft.section = when (labelled.groupValues[1].lowercase()) {
                    "transliteration" -> Section.TRANSLITERATION
                    "translation", "meaning" -> Section.TRANSLATION
                    "note", "notes" -> Section.NOTE
                    else -> Section.VERSE
                }
                line = labelled.groupValues[2].trim()
                if (line.isEmpty()) continue
            }
            draft.add(line)
        }
        return drafts.map { it.build() }.filter {
            it.sanskrit.isNotEmpty() || it.transliteration.isNotEmpty() || it.translation.isNotEmpty()
        }
    }

    private fun Draft.add(line: String) {
        when (section) {
            Section.VERSE ->
                if (devanagari.containsMatchIn(line)) sanskrit += line else transliteration += line
            Section.TRANSLITERATION -> transliteration += line
            Section.TRANSLATION ->
                if (line.isNotEmpty()) translation += line
                else if (translation.isNotEmpty()) section = Section.NOTE
            Section.NOTE -> note += line
        }
    }

    private fun cleanLink(url: String) =
        url.replace(Regex("([?&])utm_[^&#]*&?"), "$1").trimEnd('?', '&')
}
