package com.alexgu.alexphotos

import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PreviewDiskCacheTest {
    private lateinit var folder: File

    @Before
    fun makeFolder() {
        folder = Files.createTempDirectory("alex-photos-previews").toFile()
    }

    @After
    fun removeFolder() {
        folder.deleteRecursively()
    }

    @Test
    fun aKeptPreviewComesBackIdenticalAndAnUnknownOneDoesNot() {
        val cache = PreviewDiskCache(File(folder, "server-a"))
        cache.put(7, byteArrayOf(1, 2, 3, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), cache.get(7))
        assertNull(cache.get(8))
    }

    @Test
    fun aSecondCacheOnTheSameFolderSeesWhatTheFirstKept() {
        PreviewDiskCache(folder).put(1, byteArrayOf(9, 9))
        // As after the app is closed and opened again.
        assertArrayEquals(byteArrayOf(9, 9), PreviewDiskCache(folder).get(1))
    }

    @Test
    fun leavesNoHalfWrittenFilesBehind() {
        val cache = PreviewDiskCache(folder)
        cache.put(1, ByteArray(10))
        assertTrue(folder.listFiles()!!.none { it.name.endsWith(".part") })
    }

    @Test
    fun whenFullItForgetsTheOldestFirst() {
        val cache = PreviewDiskCache(folder, maxBytes = 100)
        for (id in 1L..5L) {
            cache.put(id, ByteArray(40))
            File(folder, "$id.jpg").setLastModified(1_000_000L + id * 1000) // older ids are older files
        }
        cache.trim()
        assertNull(cache.get(1))
        assertNull(cache.get(2))
        assertEquals(40, cache.get(5)!!.size)
        assertFalse(folder.listFiles()!!.sumOf { it.length() } > 100)
    }
}
