package com.alexgu.alexphotos

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.IOException
import java.io.OutputStream
import java.util.Locale

/** Puts a picture that is only on the server back into the phone's own gallery. */
object SaveToPhone {
    private val PHOTO_TYPES = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "heif" to "image/heif",
    )
    private val VIDEO_TYPES = mapOf(
        "mp4" to "video/mp4",
        "mov" to "video/quicktime",
        "3gp" to "video/3gpp",
        "mkv" to "video/x-matroska",
        "webm" to "video/webm",
    )

    /** The kind of file from its name's ending; a video never gets a photo type, and unknown names fall back to JPEG or MP4. */
    fun mimeTypeFor(name: String, isVideo: Boolean): String {
        val ending = name.substringAfterLast('.', "").lowercase(Locale.US)
        return if (isVideo) VIDEO_TYPES[ending] ?: "video/mp4" else PHOTO_TYPES[ending] ?: "image/jpeg"
    }

    /**
     * Adds a new file to the gallery (in DCIM/Alex Photos) and fills it by calling [write] with its output stream. The
     * picture only appears once it is complete; if anything fails, nothing is left behind.
     */
    fun save(resolver: ContentResolver, name: String, isVideo: Boolean, takenAt: Long, write: (OutputStream) -> Unit): Uri {
        val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val details = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeTypeFor(name, isVideo))
            put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/Alex Photos")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, details) ?: throw IOException("The phone would not make room for $name.")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("The phone would not let the app write $name.")
            output.use(write)
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            // Android reads the date from the file when it is finished and leaves it empty if the file has none; the
            // library recognises a picture by its date, so put the original one back.
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DATE_TAKEN, takenAt) }, null, null)
            return uri
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }
}
