package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlbumsTest {
    private fun picture(name: String, takenAt: Long, folder: String?) = LibraryEntry(
        id = "L$name",
        key = FileKey(name, 100, takenAt),
        isVideo = false,
        localId = 1,
        serverId = null,
        serverHasPreview = false,
        folder = folder,
    )

    @Test
    fun aFolderIsNamedByItsLastPart() {
        assertEquals("Camera", albumName("DCIM/Camera/"))
        assertEquals("Screenshots", albumName("Pictures/Screenshots"))
        assertEquals("Other", albumName(null))
        assertEquals("Other", albumName("/"))
    }

    @Test
    fun picturesAreGroupedByFolderWithTheFolderOfTheNewestPictureFirst() {
        val albums = groupByAlbum(
            listOf(
                picture("new-screenshot", 500, "Pictures/Screenshots/"),
                picture("camera-1", 400, "DCIM/Camera/"),
                picture("camera-2", 300, "DCIM/Camera/"),
                picture("old-download", 100, "Download/"),
            ),
        )
        assertEquals(listOf("Screenshots", "Camera", "Download"), albums.map { it.name })
        assertEquals(listOf("camera-1", "camera-2"), albums[1].entries.map { it.key.name })
    }

    @Test
    fun picturesWithNoKnownFolderGatherInOther() {
        val albums = groupByAlbum(listOf(picture("a", 2, null), picture("b", 1, null), picture("c", 3, "DCIM/Camera/")))
        assertEquals(listOf("Camera", "Other"), albums.map { it.name })
        assertNull(albums[1].folder)
        assertEquals(2, albums[1].entries.size)
    }

    @Test
    fun twoFoldersWithTheSameNameAreToldApartByTheirPath() {
        val albums = groupByAlbum(listOf(picture("a", 2, "DCIM/Screenshots/"), picture("b", 1, "Pictures/Screenshots/")))
        assertEquals(listOf("DCIM/Screenshots", "Pictures/Screenshots"), albums.map { it.name })
    }

    @Test
    fun aPictureTakesTheFolderFromThePhoneAndOtherwiseFromTheServer() {
        val key = FileKey("a.jpg", 10, 1000)
        val serverCopy = ServerItem(7, "a.jpg", "image/jpeg", 10, 1000, hasThumbnail = true, folder = "Pictures/Edited/")
        val onlyOnServer = ServerItem(8, "b.jpg", "image/jpeg", 20, 2000, hasThumbnail = true, folder = "Download/")
        val merged = mergeLibrary(listOf(LocalFile(1, key, false, "DCIM/Camera/")), listOf(serverCopy, onlyOnServer))
        assertEquals("DCIM/Camera/", merged.single { it.key.name == "a.jpg" }.folder)
        assertEquals("Download/", merged.single { it.key.name == "b.jpg" }.folder)

        val phoneWithoutFolder = mergeLibrary(listOf(LocalFile(1, key, false)), listOf(serverCopy))
        assertEquals("Pictures/Edited/", phoneWithoutFolder.single().folder)
    }
}
