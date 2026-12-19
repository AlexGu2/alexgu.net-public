package com.alexgu.alexphotos

import android.net.Uri

/** What to do with a picture another app (such as the camera) asks Alex Photos to open. */
enum class OpenedPictureDecision { SHOW, HIDDEN_IN_LOCKED }

/**
 * A picture that is hidden in Locked is never shown this way, because opening it from another app would skip the
 * screen lock Locked asks for. [key] is null for a picture that is not in the phone's library, which cannot be locked.
 */
fun decideOpenedPicture(key: FileKey?, locked: LockedPictures): OpenedPictureDecision =
    if (key != null && key.favoriteKey() in locked.keys) OpenedPictureDecision.HIDDEN_IN_LOCKED else OpenedPictureDecision.SHOW

/** Only pictures open in the single-picture viewer for now. */
fun canOpenInViewer(mimeType: String?): Boolean = mimeType?.startsWith("image/") == true

/** The one picture being shown because another app opened it, and whether it may be shown. */
data class OpenedPicture(val uri: Uri, val decision: OpenedPictureDecision)
