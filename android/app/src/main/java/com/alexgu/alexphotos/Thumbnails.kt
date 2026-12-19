package com.alexgu.alexphotos

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Size
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

object Thumbnails {
    private const val SIZE_PIXELS = 512
    private const val JPEG_QUALITY = 80

    /** A small JPEG preview of a photo or video on the phone, or null if Android cannot make one. */
    fun make(resolver: ContentResolver, item: MediaItem): ByteArray? =
        try {
            val bitmap = resolver.loadThumbnail(item.uri, Size(SIZE_PIXELS, SIZE_PIXELS), null)
            val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            bitmap.recycle()
            jpeg.toByteArray()
        } catch (_: Exception) {
            null
        }

    /**
     * Turns picture data into a bitmap no larger than needed to fill a screen. Phone photos are far bigger than a
     * screen, and decoding them whole would use a lot of memory. Android's own decoder is used because it turns
     * pictures the right way up (cameras often store portrait photos sideways with a "rotate me" note) and
     * understands formats such as HEIC.
     */
    fun decode(bytes: ByteArray, maxSidePixels: Int): Bitmap? =
        try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                // Software memory, not graphics memory, so the editor can draw on and read the pixels.
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val longest = maxOf(info.size.width, info.size.height)
                var sample = 1
                while (longest / (sample * 2) >= maxSidePixels) sample *= 2
                decoder.setTargetSampleSize(sample)
            }
        } catch (_: Exception) {
            null
        }
}
