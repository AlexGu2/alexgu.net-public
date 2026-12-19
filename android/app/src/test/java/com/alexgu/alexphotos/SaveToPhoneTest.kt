package com.alexgu.alexphotos

import org.junit.Assert.assertEquals
import org.junit.Test

class SaveToPhoneTest {
    @Test
    fun theKindOfFileIsGuessedFromItsName() {
        assertEquals("image/jpeg", SaveToPhone.mimeTypeFor("IMG_1.JPG", isVideo = false))
        assertEquals("image/png", SaveToPhone.mimeTypeFor("shot.png", isVideo = false))
        assertEquals("video/mp4", SaveToPhone.mimeTypeFor("clip.mp4", isVideo = true))
    }

    @Test
    fun anUnknownNameFallsBackToJpegForPhotosAndMp4ForVideos() {
        assertEquals("image/jpeg", SaveToPhone.mimeTypeFor("mystery", isVideo = false))
        assertEquals("video/mp4", SaveToPhone.mimeTypeFor("mystery", isVideo = true))
    }

    @Test
    fun aVideoNameNeverGetsAPhotoType() {
        assertEquals("video/mp4", SaveToPhone.mimeTypeFor("odd.jpg", isVideo = true))
    }
}
