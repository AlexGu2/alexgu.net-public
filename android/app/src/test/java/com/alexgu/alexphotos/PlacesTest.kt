package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private fun entry(name: String, takenAt: Long) =
        LibraryEntry("id-$name", FileKey(name, 1L, takenAt), false, 1L, null, false)

    private val paris1 = entry("p1.jpg", 100)
    private val paris2 = entry("p2.jpg", 200)
    private val tokyo = entry("t1.jpg", 300)
    private val nowhere = entry("n.jpg", 400)

    private val eiffel = LatLon(48.8584, 2.2945)
    private val louvre = LatLon(48.8606, 2.3376)
    private val shibuya = LatLon(35.6595, 139.7005)

    private fun key(entry: LibraryEntry) = entry.key.favoriteKey()

    @Test
    fun nearbyLocationsShareACell() {
        assertEquals(Places.cellOf(eiffel), Places.cellOf(louvre))
    }

    @Test
    fun farAwayLocationsGetDifferentCells() {
        assertFalse(Places.cellOf(eiffel) == Places.cellOf(shibuya))
    }

    @Test
    fun theCellIsTheCentreOfItsGridSquare() {
        assertEquals("48.88,2.38", Places.cellOf(eiffel))
        assertEquals("0.13,0.13", Places.cellOf(LatLon(0.1, 0.2)))
        assertEquals("-0.13,-0.13", Places.cellOf(LatLon(-0.1, -0.2)))
    }

    @Test
    fun anUnnamedPlaceIsDescribedByItsCoordinates() {
        assertEquals("Near 48.9\u00B0N, 2.4\u00B0E", Places.fallbackName("48.88,2.38"))
        assertEquals("Near 33.9\u00B0S, 18.4\u00B0W", Places.fallbackName("-33.88,-18.38"))
    }

    @Test
    fun picturesAreGroupedIntoOneAlbumPerPlaceBiggestFirst() {
        val locations = mapOf(key(paris1) to eiffel, key(paris2) to louvre, key(tokyo) to shibuya)

        val albums = Places.albums(listOf(tokyo, paris2, paris1, nowhere), locations, emptyMap())

        assertEquals(2, albums.size)
        assertEquals(listOf(paris2, paris1), albums[0].entries)
        assertEquals(listOf(tokyo), albums[1].entries)
    }

    @Test
    fun picturesWithoutALocationAreLeftOut() {
        assertEquals(emptyList<Album>(), Places.albums(listOf(nowhere), emptyMap(), emptyMap()))
    }

    @Test
    fun namedPlacesUseTheirNameAndTheOthersUseTheCoordinates() {
        val locations = mapOf(key(paris1) to eiffel, key(tokyo) to shibuya)
        val names = mapOf(Places.cellOf(eiffel) to "Paris")

        val albums = Places.albums(listOf(paris1, tokyo), locations, names)

        val labels = albums.map { it.name }.toSet()
        assertTrue(labels.toString(), "\uD83D\uDCCD Paris" in labels)
        assertTrue(labels.toString(), labels.any { it.startsWith("\uD83D\uDCCD Near 35.6") })
    }

    @Test
    fun placeAlbumsAreMarkedAndNeverMistakenForFolders() {
        val album = Places.albums(listOf(paris1), mapOf(key(paris1) to eiffel), emptyMap()).single()

        assertTrue(Places.isPlace(album))
        assertFalse(Places.isPlace(Album("DCIM/Camera/", "Camera", listOf(paris1))))
        assertFalse(Places.isPlace(Album(null, "Other", listOf(paris1))))
    }

    @Test
    fun locationsSurviveBeingSavedAndReadBack() {
        val locations = mapOf(key(paris1) to eiffel, key(tokyo) to shibuya)

        assertEquals(locations, Places.decodeLocations(Places.encodeLocations(locations)))
        assertEquals(emptyMap<String, LatLon>(), Places.decodeLocations(null))
        assertEquals(emptyMap<String, LatLon>(), Places.decodeLocations("not a saved list"))
    }
}
