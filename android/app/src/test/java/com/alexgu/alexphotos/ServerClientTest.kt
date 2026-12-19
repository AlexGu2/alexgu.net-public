package com.alexgu.alexphotos

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.net.ServerSocket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Random
import java.util.concurrent.CancellationException

/** The app's real client talking to the real server, so the two cannot quietly disagree about the protocol. */
class ServerClientTest {
    private lateinit var server: RealServer
    private lateinit var scratch: File

    @Before
    fun startServer() {
        assumeTrue("Needs Node.js and the server folder", RealServer.isAvailable())
        server = RealServer.start()
        scratch = Files.createTempDirectory("alex-photos-files").toFile()
    }

    @After
    fun stopServer() {
        if (this::server.isInitialized) server.close()
        if (this::scratch.isInitialized) scratch.deleteRecursively()
    }

    private fun randomFile(name: String, bytes: Int): File =
        File(scratch, name).also { file -> file.writeBytes(ByteArray(bytes).also { Random(bytes.toLong()).nextBytes(it) }) }

    private fun sourceFor(file: File, takenAt: Long = 1_700_000_000_000, name: String = file.name) =
        UploadSource(name, file.length(), takenAt, "video/mp4") { FileInputStream(file) }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private val client get() = ServerClient(server.address)

    @Test
    fun aServerWithNoPasswordSaysSoAndReportsItsItems() {
        val health = client.health()
        assertFalse(health.authRequired)
        assertEquals(0, health.items)
    }

    @Test
    fun aLargeFileArrivesInPiecesAndTheServersCopyIsIdentical() {
        val file = randomFile("clip.mp4", 20 * 1024 * 1024 + 123) // two full pieces and a bit
        val progress = mutableListOf<Long>()

        val outcome = client.upload(sourceFor(file), { false }, { progress += it }).outcome

        assertEquals(UploadOutcome.UPLOADED, outcome)
        assertEquals(file.length(), progress.last())
        val saved = server.savedFiles().single()
        assertEquals("clip.mp4", saved.name)
        assertEquals(sha256(file.readBytes()), sha256(saved.readBytes()))
        assertEquals(listOf(true), client.lookup(listOf(FileKey("clip.mp4", file.length(), 1_700_000_000_000))))
        assertEquals(listOf(false), client.lookup(listOf(FileKey("other.mp4", file.length(), 1_700_000_000_000))))
    }

    @Test
    fun sendingTheSameContentAgainIsRecognisedAsAlreadyThere() {
        val file = randomFile("a.mp4", 100_000)
        assertEquals(UploadOutcome.UPLOADED, client.upload(sourceFor(file), { false }, {}).outcome)

        val again = client.upload(sourceFor(file, name = "copy of a.mp4", takenAt = 1_800_000_000_000), { false }, {}).outcome

        assertEquals(UploadOutcome.ALREADY_THERE, again)
        assertEquals(1, server.savedFiles().size)
    }

    @Test
    fun aDeletedPictureGoesToTheServersTrashAndCanBeRestored() {
        val file = randomFile("rabbit.mp4", 50_000)
        val id = client.upload(sourceFor(file), { false }, {}).itemId
        val key = FileKey("rabbit.mp4", file.length(), 1_700_000_000_000)

        client.deleteItem(id)

        assertEquals(0, client.listItems(10, 0).total)
        assertEquals(listOf(false), client.lookup(listOf(key)))
        assertEquals(listOf("rabbit.mp4"), client.listTrash().map { it.name })

        client.restoreItem(id)

        assertEquals(listOf("rabbit.mp4"), client.listItems(10, 0).items.map { it.name })
        assertEquals(listOf(true), client.lookup(listOf(key)))
        assertTrue(client.listTrash().isEmpty())
    }

    @Test
    fun theServersListCarriesEachPicturesFingerprintForTheBackupCheck() {
        val file = randomFile("rabbit.mp4", 40_000)
        client.upload(sourceFor(file), { false }, {})

        assertEquals(sha256(file.readBytes()), client.listItems(10, 0).items.single().sha256)
    }

    @Test
    fun theServerReportsHowMuchItHoldsAndHowMuchRoomIsLeft() {
        val file = randomFile("rabbit.mp4", 40_000)
        client.upload(sourceFor(file), { false }, {})

        val stats = client.stats()

        assertEquals(1, stats.items)
        assertEquals(40_000L, stats.backedUpBytes)
        assertTrue(stats.diskTotalBytes > 0 && stats.diskFreeBytes in 1..stats.diskTotalBytes)
    }

    @Test
    fun anOriginalCanBeStreamedBackAndIsIdentical() {
        val file = randomFile("clip.mp4", 9 * 1024 * 1024 + 7)
        val id = client.upload(sourceFor(file), { false }, {}).itemId
        val received = java.io.ByteArrayOutputStream()

        client.downloadOriginalTo(id, received)

        assertEquals(sha256(file.readBytes()), sha256(received.toByteArray()))
    }

    @Test
    fun streamingAPictureThatIsNotThereFailsInsteadOfWritingNothing() {
        assertThrows(ServerException::class.java) { client.downloadOriginalTo(9999, java.io.ByteArrayOutputStream()) }
    }

    @Test
    fun aServerWithNoSecondCopySaysSo() {
        assertEquals(SecondCopyInfo.NOT_SET_UP, client.stats().secondCopy)
    }

    @Test
    fun aNewServerHasNoSavedAlbumsAndThenGivesBackExactlyWhatWasSaved() {
        assertEquals(ServerOrganization.NEVER_SAVED, client.organization())

        val saved = Organization(
            CustomAlbums().add("Trip", listOf("a.jpg	10	5", "b.jpg	20	6")).add("Pets", listOf("c.jpg	30	7")),
            LockedPictures().lock(listOf("d.jpg	40	8")),
        )
        client.saveOrganization(saved)

        assertEquals(ServerOrganization(true, saved), client.organization())
    }

    @Test
    fun savingAnEmptyOrganizationReplacesWhatWasThere() {
        client.saveOrganization(Organization(CustomAlbums().add("Trip", listOf("a")), LockedPictures().lock(listOf("b"))))
        client.saveOrganization(Organization())

        assertEquals(ServerOrganization(true, Organization()), client.organization())
    }

    @Test
    fun theServerRemembersWhichFolderAPictureCameFrom() {
        val file = randomFile("rabbit.mp4", 30_000)
        val id = client.upload(sourceFor(file), { false }, {}).itemId
        assertNull(client.listItems(10, 0).items.single().folder)

        client.setFolder(id, "DCIM/Camera/")

        assertEquals("DCIM/Camera/", client.listItems(10, 0).items.single().folder)
    }

    @Test
    fun deletingSomethingThatIsNotThereIsAnError() {
        assertThrows(ServerException::class.java) { client.deleteItem(12345) }
    }

    @Test
    fun anInterruptedUploadContinuesFromWhereTheServerGotTo() {
        val file = randomFile("long.mp4", 20 * 1024 * 1024) // 8 MB pieces: 8 + 8 + 4
        var sent = 0L
        assertThrows(CancellationException::class.java) {
            client.upload(sourceFor(file), { sent >= 8 * 1024 * 1024 }, { sent = it })
        }
        assertTrue("nothing should be saved yet", server.savedFiles().isEmpty())

        val progress = mutableListOf<Long>()
        val outcome = client.upload(sourceFor(file), { false }, { progress += it }).outcome

        assertEquals(UploadOutcome.UPLOADED, outcome)
        assertEquals("the second try starts where the first stopped", 8L * 1024 * 1024, progress.first())
        assertArrayEquals(file.readBytes(), server.savedFiles().single().readBytes())
    }

    @Test
    fun anEmptyFileCanBeBackedUp() {
        val file = randomFile("empty.txt", 0)
        assertEquals(UploadOutcome.UPLOADED, client.upload(sourceFor(file), { false }, {}).outcome)
        assertEquals(0L, server.savedFiles().single().length())
    }

    @Test
    fun aPasswordProtectedServerTurnsAwayAPhoneThatHasNotLoggedIn() {
        server.setPassword("a good long password")

        val health = client.health()
        assertTrue(health.authRequired)
        assertNull("the item count is private", health.items)
        assertThrows(NotLoggedInException::class.java) { client.itemCount() }
        assertThrows(NotLoggedInException::class.java) { client.lookup(listOf(FileKey("a.jpg", 1, 1))) }
        val file = randomFile("a.mp4", 1000)
        assertThrows(NotLoggedInException::class.java) { client.upload(sourceFor(file), { false }, {}) }
    }

    @Test
    fun loggingInGivesATokenThatOpensEverythingAndAWrongPasswordIsRefused() {
        server.setPassword("a good long password")

        val refusal = assertThrows(ServerException::class.java) { client.logIn("not the password", "Test phone") }
        assertTrue(refusal.message, refusal.message!!.contains("not right"))
        assertFalse(refusal is NotLoggedInException)

        val token = client.logIn("a good long password", "Test phone")
        val loggedIn = ServerClient(server.address, token)
        assertEquals(0, loggedIn.itemCount())
        val file = randomFile("b.mp4", 300_000)
        assertEquals(UploadOutcome.UPLOADED, loggedIn.upload(sourceFor(file), { false }, {}).outcome)
        assertEquals(1, loggedIn.itemCount())

        assertThrows(NotLoggedInException::class.java) { ServerClient(server.address, token + "x").itemCount() }
    }

    @Test
    fun theBackupCanBeListedInPagesAndEachItemCarriesWhatTheAppNeeds() {
        val first = randomFile("one.mp4", 5_000)
        val second = randomFile("two.mp4", 6_000)
        client.upload(sourceFor(first, takenAt = 1_700_000_000_000), { false }, {})
        client.upload(sourceFor(second, takenAt = 1_800_000_000_000), { false }, {})

        val page = client.listItems(limit = 1, offset = 0)
        assertEquals(2, page.total)
        assertEquals(listOf("two.mp4"), page.items.map { it.name }) // newest first
        val newest = page.items.single()
        assertEquals(6_000L, newest.size)
        assertEquals(1_800_000_000_000, newest.takenAt)
        assertTrue(newest.isVideo)
        assertFalse(newest.hasThumbnail)
        assertEquals(FileKey("two.mp4", 6_000, 1_800_000_000_000), newest.key())

        assertEquals(listOf("one.mp4"), client.listItems(limit = 1, offset = 1).items.map { it.name })
    }

    @Test
    fun aThumbnailMadeOnThePhoneIsStoredAndComesBack() {
        val id = client.upload(sourceFor(randomFile("p.mp4", 2_000)), { false }, {}).itemId
        val thumbnail = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4)

        client.uploadThumbnail(id, thumbnail)

        assertArrayEquals(thumbnail, client.downloadThumbnail(id))
        assertTrue(client.listItems(10, 0).items.single().hasThumbnail)
    }

    @Test
    fun aMissingThumbnailIsAnErrorNotEmptyData() {
        val id = client.upload(sourceFor(randomFile("q.mp4", 2_000)), { false }, {}).itemId
        val problem = assertThrows(ServerException::class.java) { client.downloadThumbnail(id) }
        assertTrue(problem.message, problem.message!!.contains("no thumbnail"))
    }

    @Test
    fun theOriginalComesBackIdenticallyAndTheStreamingAddressNeedsTheLoginHeader() {
        server.setPassword("a good long password")
        val token = client.logIn("a good long password", "Test phone")
        val loggedIn = ServerClient(server.address, token)
        val file = randomFile("r.mp4", 300_000)
        val id = loggedIn.upload(sourceFor(file), { false }, {}).itemId

        assertArrayEquals(file.readBytes(), loggedIn.downloadOriginal(id))
        assertEquals("${server.address}/api/items/$id/file", loggedIn.fileUrl(id))
        assertEquals(mapOf("Authorization" to "Bearer $token"), loggedIn.authorizationHeaders)
        assertTrue(client.authorizationHeaders.isEmpty())
    }

    @Test
    fun aLoginRemovedInTheMiddleOfAnUploadSaysPleaseLogInNotConnectionLost() {
        server.setPassword("a good long password")
        val token = client.logIn("a good long password", "Test phone")
        val loggedIn = ServerClient(server.address, token)
        val file = randomFile("s.mp4", 1_000_000)
        var removed = false

        assertThrows(NotLoggedInException::class.java) {
            loggedIn.upload(sourceFor(file), {
                if (!removed) {
                    removed = true
                    ServerClient(server.address, token).logOut() // the login disappears before the first piece is sent
                }
                false
            }, {})
        }
        assertTrue(server.savedFiles().isEmpty())
    }

    @Test
    fun aServerThatIsNotRunningCountsAsALostConnectionNotAFailedFile() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val unreachable = ServerClient("http://127.0.0.1:$closedPort", firstRetryWaitMilliseconds = 1)
        assertThrows(ConnectionLostException::class.java) { unreachable.health() }
        val file = randomFile("c.mp4", 1000)
        assertThrows(ConnectionLostException::class.java) { unreachable.upload(sourceFor(file), { false }, {}) }
    }

    @Test
    fun stoppingWhileWaitingForAnUnreachableServerStopsAtOnce() {
        val closedPort = ServerSocket(0).use { it.localPort }
        val unreachable = ServerClient("http://127.0.0.1:$closedPort", firstRetryWaitMilliseconds = 60_000)
        val file = randomFile("d.mp4", 1000)
        val started = System.currentTimeMillis()
        assertThrows(CancellationException::class.java) { unreachable.upload(sourceFor(file), { true }, {}) }
        assertTrue("took ${System.currentTimeMillis() - started} ms", System.currentTimeMillis() - started < 5_000)
    }

    @Test
    fun severalFilesSentAtTheSameTimeThroughOneClientAllArriveIntact() {
        val files = (1..6).map { randomFile("f$it.mp4", 9 * 1024 * 1024 + it) } // each takes two pieces
        val shared = client
        val pool = java.util.concurrent.Executors.newFixedThreadPool(3)
        try {
            val outcomes = files.map { file -> pool.submit<UploadResult> { shared.upload(sourceFor(file, name = file.name), { false }, {}) } }
                .map { it.get() }
            assertTrue(outcomes.all { it.outcome == UploadOutcome.UPLOADED })
        } finally {
            pool.shutdown()
        }
        val savedByName = server.savedFiles().associateBy { it.name }
        assertEquals(files.map { it.name }.toSet(), savedByName.keys)
        for (file in files) assertEquals(sha256(file.readBytes()), sha256(savedByName.getValue(file.name).readBytes()))
    }
}
