package com.shloka.reminder

/** Combines the phone's data with a backup. Pure functions, so every case can be tested. */
object Merge {
    /**
     * Three-way merge. [base] is what both sides held after the last sync, which tells an
     * addition on one side from a deletion on the other. Different edits to one shloka are
     * combined part by part; if the same part changed on both sides, the phone's text wins and
     * the other stays in the GitHub history.
     */
    fun threeWay(base: AppData, phone: AppData, remote: AppData): AppData {
        val local = alignIds(phone, remote.shlokas)
        return local.copy(
            shlokas = lists(base.shlokas, local.shlokas, remote.shlokas, Shloka::id, ::shloka),
            reminders = lists(base.reminders, local.reminders, remote.reminders, Reminder::id) { b, l, r ->
                if (l == b) r else l
            },
            sort = if (local.sort == base.sort) remote.sort else local.sort,
        )
    }

    /**
     * The base for a phone that never synced with an existing backup: the built-in shlokas.
     * A fresh install then takes over the backup, without bringing back deleted built-in ones.
     */
    fun firstSyncBase(starter: List<Shloka>, phone: AppData, remote: AppData): AppData {
        val ids = (phone.shlokas + remote.shlokas).associate { it.key to it.id }
        return AppData(starter.map { it.copy(id = ids[it.key] ?: it.id) })
    }

    /** Restoring from a file only ever adds. */
    fun addMissing(phone: AppData, file: AppData): AppData {
        val aligned = alignIds(file, phone.shlokas)
        val keys = phone.shlokas.map { it.key }.toSet()
        val reminderIds = phone.reminders.map { it.id }.toSet()
        return phone.copy(
            shlokas = phone.shlokas + aligned.shlokas.filter { it.key !in keys },
            reminders = phone.reminders + aligned.reminders.filter { it.id !in reminderIds },
        )
    }

    /**
     * Applies hand edits in the readable file to the backup data. Additions and changes count;
     * a shloka missing from the text is not treated as deleted.
     */
    fun applyMarkdown(markdown: String, backup: AppData, base: AppData?): AppData {
        val before = (base ?: backup).shlokas.groupBy { it.key }
        val current = backup.shlokas.groupBy { it.key }
        val added = mutableListOf<Shloka>()
        val changed = mutableMapOf<String, Shloka>()
        for (written in ShlokaParser.parse(markdown).distinctBy { it.key }) {
            val old = before[written.key]
            val now = current[written.key]
            if (old == null && now == null) added += written
            if (old?.size != 1 || now?.size != 1) continue
            // Compare with how the old one reads back, so formatting is never taken for an edit.
            val shown = ShlokaParser.parse(Markdown.render(old.single())).singleOrNull() ?: continue
            val target = now.single()
            fun part(get: (Shloka) -> String) = if (get(written) == get(shown)) get(target) else get(written)
            changed[target.id] = combine(target, ::part)
        }
        return backup.copy(shlokas = backup.shlokas.map { changed[it.id] ?: it } + added)
    }

    private fun <T : Any> lists(
        base: List<T>, local: List<T>, remote: List<T>, id: (T) -> String, both: (T?, T, T) -> T,
    ): List<T> {
        val b = base.associateBy(id)
        val l = local.associateBy(id)
        val r = remote.associateBy(id)
        return (r.keys + l.keys).mapNotNull { key ->
            val old = b[key]
            val mine = l[key]
            val theirs = r[key]
            when {
                mine != null && theirs != null -> if (mine == theirs) mine else both(old, mine, theirs)
                // Missing on one side: deleted there, unless it is new or edited on the other.
                mine != null -> mine.takeIf { it != old }
                else -> theirs.takeIf { it != old }
            }
        }
    }

    private fun shloka(base: Shloka?, local: Shloka, remote: Shloka) = combine(local) { get ->
        val l = get(local)
        val r = get(remote)
        when {
            base == null -> r.ifEmpty { l }
            l == get(base) -> r
            else -> l
        }
    }

    private fun combine(shloka: Shloka, part: ((Shloka) -> String) -> String) = shloka.copy(
        reference = part(Shloka::reference), sanskrit = part(Shloka::sanskrit),
        transliteration = part(Shloka::transliteration), translation = part(Shloka::translation),
        note = part(Shloka::note), link = part(Shloka::link),
    )

    /** The same verse can have different ids on two phones; adopt the ids in [others]. */
    private fun alignIds(data: AppData, others: List<Shloka>): AppData {
        val otherIds = others.map { it.id }.toSet()
        val ownIds = data.shlokas.map { it.id }.toSet()
        val byKey = others.filter { it.id !in ownIds }.associateBy { it.key }
        val renamed = data.shlokas.filter { it.id !in otherIds }.distinctBy { it.key }
            .mapNotNull { own -> byKey[own.key]?.let { own.id to it.id } }.toMap()
        fun new(id: String?) = renamed[id] ?: id
        return data.copy(
            shlokas = data.shlokas.map { it.copy(id = renamed[it.id] ?: it.id) },
            reminders = data.reminders.map { it.copy(fixedShlokaId = new(it.fixedShlokaId)) },
            lastShownId = new(data.lastShownId),
        )
    }
}

/** The readable copy, in the same format the app accepts when pasting. */
object Markdown {
    fun render(data: AppData): String = buildString {
        append("# My shlokas\n")
        data.copy(sort = Sort.VERSE).ordered.groupBy { it.book }.forEach { (book, shlokas) ->
            append("\n## ${book.title}\n")
            shlokas.forEach { append("\n").append(render(it)) }
        }
    }

    fun render(shloka: Shloka): String = buildList {
        add("### ${shloka.reference}")
        val verse = listOf(shloka.sanskrit, shloka.transliteration).filter { it.isNotEmpty() }
        if (verse.isNotEmpty()) add("```text\n${verse.joinToString("\n\n")}\n```")
        if (shloka.translation.isNotEmpty()) add("Translation:\n\n${shloka.translation}")
        if (shloka.note.isNotEmpty()) add("Note:\n\n${shloka.note}")
        if (shloka.link.isNotEmpty()) add("[Vedabase](${shloka.link})")
    }.joinToString("\n\n", postfix = "\n")
}
