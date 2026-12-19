package com.alexgu.alexphotos

/** Finds pictures on the phone that are exact copies of each other (same bytes, whatever the names). */
object Duplicates {
    /**
     * Groups of two or more items that have the same size. Only these can be copies of each other, so only these are
     * worth reading in full. Items of size 0 are ignored.
     */
    fun <T> sameSizeGroups(items: List<T>, sizeOf: (T) -> Long): List<List<T>> =
        items.filter { sizeOf(it) > 0 }.groupBy(sizeOf).values.filter { it.size >= 2 }

    /**
     * Splits each same-size group by fingerprint and keeps the groups of two or more that really are identical. An item
     * whose fingerprint could not be worked out (null) is left out.
     */
    fun <T> identicalGroups(candidates: List<List<T>>, fingerprintOf: (T) -> String?): List<List<T>> =
        candidates.flatMap { group ->
            group.mapNotNull { item -> fingerprintOf(item)?.let { it to item } }
                .groupBy({ it.first }, { it.second })
                .values
                .filter { it.size >= 2 }
        }

    /** Which one of a group of copies to keep (the oldest; the shorter name, then the first listed, if tied) and the rest. */
    fun <T> keepAndExtras(group: List<T>, takenAtOf: (T) -> Long, nameOf: (T) -> String): Pair<T, List<T>> {
        val keep = group.withIndex()
            .minWith(compareBy({ takenAtOf(it.value) }, { nameOf(it.value).length }, { it.index }))
            .value
        return keep to group.filter { it !== keep }
    }
}
