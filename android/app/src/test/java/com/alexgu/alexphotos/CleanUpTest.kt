package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CleanUpTest {
    private fun entry(number: Int, onPhone: Boolean = true, onServer: Boolean = true) = LibraryEntry(
        id = "L$number",
        key = FileKey("IMG_$number.jpg", 1000L + number, 1_700_000_000_000L + number),
        isVideo = false,
        localId = if (onPhone) number.toLong() else null,
        serverId = if (onServer) number.toLong() else null,
        serverHasPreview = onServer,
    )

    private val library = (1..10).map { entry(it) }

    @Test
    fun showsEveryPictureOnceInARandomOrder() {
        val session = CleanUpSession.start(library, emptySet(), Random(1))
        assertEquals(library.map { it.id }.toSet(), session.queue.map { it.id }.toSet())
        assertEquals(10, session.queue.size)
        assertFalse("the order should be shuffled", session.queue.map { it.id } == library.map { it.id })
    }

    @Test
    fun differentSeedsGiveDifferentOrders() {
        val first = CleanUpSession.start(library, emptySet(), Random(1)).queue.map { it.id }
        val second = CleanUpSession.start(library, emptySet(), Random(2)).queue.map { it.id }
        assertFalse(first == second)
    }

    @Test
    fun leavesOutPicturesKeptInAnEarlierSession() {
        val keptBefore = setOf(library[0].key.favoriteKey(), library[1].key.favoriteKey())
        val session = CleanUpSession.start(library, keptBefore, Random(1))
        assertEquals(8, session.total)
        assertTrue(session.queue.none { it.id == "L1" || it.id == "L2" })
    }

    @Test
    fun swipingMovesOnAndRemembersWhichWayEachPictureWent() {
        var session = CleanUpSession.start(library, emptySet(), Random(3))
        val first = session.current!!
        val second = session.upNext!!
        session = session.trash().keep()
        assertEquals(2, session.position)
        assertEquals(listOf(first.id), session.markedForTrash.map { it.id })
        assertEquals(listOf(second.id), session.kept.map { it.id })
    }

    @Test
    fun finishesAfterTheLastPicture() {
        var session = CleanUpSession.start(library.take(2), emptySet(), Random(4))
        assertFalse(session.isFinished)
        session = session.trash().trash()
        assertTrue(session.isFinished)
        assertNull(session.current)
        // Swiping with nothing left changes nothing.
        assertEquals(session, session.keep())
    }

    @Test
    fun undoBringsBackTheLastPictureAndForgetsTheDecision() {
        var session = CleanUpSession.start(library, emptySet(), Random(5))
        val first = session.current!!
        session = session.trash()
        session = session.undo()
        assertEquals(first.id, session.current!!.id)
        assertTrue(session.markedForTrash.isEmpty())
        assertEquals(session, session.undo())
    }

    @Test
    fun aMarkedPictureCanBeRescuedOnTheFinalScreen() {
        var session = CleanUpSession.start(library.take(3), emptySet(), Random(6)).trash().trash().trash()
        val rescued = session.markedForTrash[1]
        session = session.unmark(rescued)
        assertEquals(2, session.markedForTrash.size)
        assertFalse(session.markedForTrash.any { it.id == rescued.id })
        assertTrue(session.kept.any { it.id == rescued.id })
    }

    @Test
    fun theTrashShowsOneRowPerPictureWhetherItWaitsOnThePhoneTheServerOrBoth() {
        fun phone(number: Int) = PhoneTrashed(
            key = FileKey("IMG_$number.jpg", 1000L + number, 1_700_000_000_000L + number),
            isVideo = false,
            file = "content://media/$number",
        )
        fun server(number: Int) = ServerItem(
            id = 100L + number,
            name = "IMG_$number.jpg",
            mimeType = "image/jpeg",
            size = 1000L + number,
            takenAt = 1_700_000_000_000L + number,
            hasThumbnail = true,
        )
        val rows = pairTrash(phone = listOf(phone(1), phone(2)), server = listOf(server(2), server(3)))
        assertEquals(3, rows.size)
        assertEquals(listOf(3, 2, 1), rows.map { (it.key.takenAt - 1_700_000_000_000L).toInt() })
        assertEquals("On your server", rows[0].whereItWaits())
        assertEquals("On this phone and on your server", rows[1].whereItWaits())
        assertEquals("On this phone", rows[2].whereItWaits())
        assertEquals(102L, rows[1].serverId)
    }

    @Test
    fun warnsAboutPicturesThatExistOnlyOnThePhone() {
        val everywhere = entry(1)
        val phoneOnly = entry(2, onServer = false)
        val serverOnly = entry(3, onPhone = false)
        assertEquals(listOf(phoneOnly), onlyOnPhone(listOf(everywhere, phoneOnly, serverOnly)))
    }
}
