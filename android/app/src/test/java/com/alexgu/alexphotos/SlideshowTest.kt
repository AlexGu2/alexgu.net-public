package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlideshowTest {
    @Test
    fun goesToTheNextPhoto() {
        assertEquals(1, Slideshow.nextPage(0, listOf(false, false, false)))
        assertEquals(2, Slideshow.nextPage(1, listOf(false, false, false)))
    }

    @Test
    fun wrapsRoundToTheStartAfterTheLastPicture() {
        assertEquals(0, Slideshow.nextPage(2, listOf(false, false, false)))
    }

    @Test
    fun skipsVideos() {
        assertEquals(3, Slideshow.nextPage(0, listOf(false, true, true, false)))
        assertEquals(0, Slideshow.nextPage(3, listOf(false, true, true, false)))
    }

    @Test
    fun hasNowhereToGoWithOnlyOnePhoto() {
        assertNull(Slideshow.nextPage(0, listOf(false)))
        assertNull(Slideshow.nextPage(1, listOf(true, false, true)))
    }

    @Test
    fun hasNowhereToGoWhenEverythingIsAVideoOrThereIsNothing() {
        assertNull(Slideshow.nextPage(0, listOf(true, true)))
        assertNull(Slideshow.nextPage(0, emptyList()))
    }

    @Test
    fun startingOnAVideoStillFindsTheNextPhoto() {
        assertEquals(1, Slideshow.nextPage(0, listOf(true, false)))
    }
}
