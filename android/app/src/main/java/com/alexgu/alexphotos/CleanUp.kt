package com.alexgu.alexphotos

import kotlin.random.Random

/**
 * One go at tidying up the library: pictures are shown one at a time in random order and each is either kept or
 * marked for the trash. Nothing is deleted here; the marked pictures are only listed for a final question.
 * Changing a session returns a new one, so the screen can simply show the latest.
 */
data class CleanUpSession(
    /** The pictures to go through, in the order they will be shown. */
    val queue: List<LibraryEntry>,
    /** How many have been decided so far; the next one to show is at this position. */
    val position: Int = 0,
    /** Every decision so far, in order, with whether it was "trash". */
    val decisions: List<Pair<LibraryEntry, Boolean>> = emptyList(),
) {
    val current: LibraryEntry? get() = queue.getOrNull(position)
    val upNext: LibraryEntry? get() = queue.getOrNull(position + 1)
    val isFinished: Boolean get() = position >= queue.size
    val total: Int get() = queue.size
    val markedForTrash: List<LibraryEntry> get() = decisions.filter { it.second }.map { it.first }
    val kept: List<LibraryEntry> get() = decisions.filter { !it.second }.map { it.first }

    fun trash(): CleanUpSession = decide(trash = true)

    fun keep(): CleanUpSession = decide(trash = false)

    private fun decide(trash: Boolean): CleanUpSession {
        val shown = current ?: return this
        return copy(position = position + 1, decisions = decisions + (shown to trash))
    }

    /** Takes back the latest decision and shows that picture again. */
    fun undo(): CleanUpSession =
        if (decisions.isEmpty()) this else copy(position = position - 1, decisions = decisions.dropLast(1))

    /** Changes a "trash" decision to "keep", for the picture the person chose to rescue on the final screen. */
    fun unmark(entry: LibraryEntry): CleanUpSession =
        copy(decisions = decisions.map { if (it.first.id == entry.id) entry to false else it })

    companion object {
        /**
         * Starts a session over [entries] in a random order, leaving out pictures [alreadyKept] in an earlier session
         * (remembered by [favoriteKey]) so repeating it makes progress.
         */
        fun start(entries: List<LibraryEntry>, alreadyKept: Set<String>, random: Random = Random.Default): CleanUpSession =
            CleanUpSession(entries.filter { it.key.favoriteKey() !in alreadyKept }.shuffled(random))
    }
}

/** How much of a trash decision a person should be warned about: pictures that exist nowhere but on this phone. */
fun onlyOnPhone(entries: List<LibraryEntry>): List<LibraryEntry> = entries.filter { it.isOnPhone && !it.isBackedUp }
