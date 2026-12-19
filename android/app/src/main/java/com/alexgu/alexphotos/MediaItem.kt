package com.alexgu.alexphotos

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import java.io.IOException

/** One photo or video on the phone. */
data class MediaItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val size: Long,
    val takenAt: Long,
    val mimeType: String,
    val isVideo: Boolean,
    /** The folder it is in on the phone, for example "DCIM/Camera/". */
    val folder: String? = null,
)

fun MediaItem.key() = FileKey(name, size, takenAt)

/** Opens the untouched original; photos keep their location data when Android allows it. */
fun MediaItem.asUploadSource(resolver: ContentResolver): UploadSource = UploadSource(name, size, takenAt, mimeType) {
    val original = if (isVideo) uri else MediaStore.setRequireOriginal(uri)
    val descriptor = try {
        resolver.openAssetFileDescriptor(original, "r")
    } catch (_: SecurityException) {
        resolver.openAssetFileDescriptor(uri, "r")
    } catch (_: UnsupportedOperationException) {
        resolver.openAssetFileDescriptor(uri, "r")
    }
    descriptor?.createInputStream() ?: throw IOException("Could not open $name.")
}

object MediaLibrary {
    /**
     * Every photo and video the app is allowed to see, newest first. With [trashedOnly], the ones that are in Android's
     * trash instead (which a normal listing leaves out). With [onlyId], just that one picture or video.
     */
    fun load(resolver: ContentResolver, trashedOnly: Boolean = false, onlyId: Long? = null): List<MediaItem> {
        val images = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
        val videos = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.MEDIA_TYPE,
            MediaStore.MediaColumns.RELATIVE_PATH,
        )
        val onlyThatOne = if (onlyId == null) "" else " AND ${MediaStore.Files.FileColumns._ID} = $onlyId"
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN ($images, $videos)$onlyThatOne"
        val found = mutableListOf<MediaItem>()
        val arguments = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putString(
                ContentResolver.QUERY_ARG_SQL_SORT_ORDER,
                "${MediaStore.MediaColumns.DATE_TAKEN} DESC, ${MediaStore.Files.FileColumns.DATE_ADDED} DESC",
            )
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trashedOnly) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
        }
        resolver.query(MediaStore.Files.getContentUri("external"), projection, arguments, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val takenColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
            val addedColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
            val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val typeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)
            while (cursor.moveToNext()) {
                val isVideo = cursor.getInt(typeColumn) == videos
                val id = cursor.getLong(idColumn)
                val collection = if (isVideo) {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
                val taken = cursor.getLong(takenColumn)
                found += MediaItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    name = cursor.getString(nameColumn) ?: "unnamed",
                    size = cursor.getLong(sizeColumn),
                    takenAt = if (taken > 0) taken else cursor.getLong(addedColumn) * 1000,
                    mimeType = cursor.getString(mimeColumn) ?: if (isVideo) "video/mp4" else "image/jpeg",
                    isVideo = isVideo,
                    folder = cursor.getString(pathColumn)?.takeIf { it.isNotBlank() },
                )
            }
        }
        return found
    }
}
