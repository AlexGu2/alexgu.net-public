package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class DuplicatesTest {
    private data class Pic(val name: String, val size: Long, val takenAt: Long, val hash: String?)

    private val a1 = Pic("a.jpg", 10, 100, "h1")
    private val a2 = Pic("a (1).jpg", 10, 200, "h1")
    private val sameSizeButDifferent = Pic("b.jpg", 10, 300, "h2")
    private val lonely = Pic("c.jpg", 99, 400, "h3")
    private val empty1 = Pic("e1", 0, 1, "x")
    private val empty2 = Pic("e2", 0, 2, "x")

    @Test
    fun onlyItemsSharingASizeAreWorthComparing() {
        val groups = Duplicates.sameSizeGroups(listOf(a1, lonely, a2, sameSizeButDifferent)) { it.size }

        assertEquals(listOf(listOf(a1, a2, sameSizeButDifferent)), groups)
    }

    @Test
    fun emptyFilesAreIgnored() {
        assertEquals(emptyList<List<Pic>>(), Duplicates.sameSizeGroups(listOf(empty1, empty2)) { it.size })
    }

    @Test
    fun aSizeGroupIsSplitByFingerprintAndOnlyRealCopiesRemain() {
        val groups = Duplicates.identicalGroups(listOf(listOf(a1, a2, sameSizeButDifferent))) { it.hash }

        assertEquals(listOf(listOf(a1, a2)), groups)
    }

    @Test
    fun anItemThatCouldNotBeReadIsLeftOut() {
        val unreadable = a2.copy(hash = null)

        assertEquals(emptyList<List<Pic>>(), Duplicates.identicalGroups(listOf(listOf(a1, unreadable))) { it.hash })
    }

    @Test
    fun threeCopiesStayTogether() {
        val a3 = a1.copy(name = "a (2).jpg", takenAt = 300)

        assertEquals(listOf(listOf(a1, a2, a3)), Duplicates.identicalGroups(listOf(listOf(a1, a2, a3))) { it.hash })
    }

    @Test
    fun theOldestCopyIsKept() {
        val (keep, extras) = Duplicates.keepAndExtras(listOf(a2, a1), { it.takenAt }, { it.name })

        assertEquals(a1, keep)
        assertEquals(listOf(a2), extras)
    }

    @Test
    fun whenDatesTieTheShorterNameIsKept() {
        val copy = a1.copy(name = "a copy of a.jpg")

        val (keep, extras) = Duplicates.keepAndExtras(listOf(copy, a1), { it.takenAt }, { it.name })

        assertEquals(a1, keep)
        assertEquals(listOf(copy), extras)
    }
}
