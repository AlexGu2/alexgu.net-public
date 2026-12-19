package com.alexgu.alexphotos

/** The albums made by hand and the Locked pictures: the two things the phone app and the website share. */
data class Organization(val albums: CustomAlbums = CustomAlbums(), val locked: LockedPictures = LockedPictures()) {
    val isEmpty: Boolean get() = albums.albums.isEmpty() && locked.keys.isEmpty()
}

/** What the server has saved. [saved] is false until some device (the phone or the website) saves for the first time. */
data class ServerOrganization(val saved: Boolean, val organization: Organization) {
    companion object {
        val NEVER_SAVED = ServerOrganization(false, Organization())
    }
}

sealed interface SyncDecision {
    /** Both already agree, or there is nothing to share. */
    data object Nothing : SyncDecision

    /** The phone's albums and Locked list go up to the server. */
    data object SendPhoneCopy : SyncDecision

    /** The server's copy (maybe changed on the website) replaces the phone's. */
    data class UseServerCopy(val organization: Organization) : SyncDecision
}

/**
 * Decides how the phone and the server settle on one set of albums. Whichever device changed last has saved its copy
 * on the server, so the server's copy wins, with two exceptions: a server that has never been given anything takes the
 * phone's, and a change made on the phone that could not be sent yet ([pendingOnPhone]) is sent rather than lost.
 */
fun decideSync(onPhone: Organization, pendingOnPhone: Boolean, server: ServerOrganization): SyncDecision =
    when {
        pendingOnPhone -> SyncDecision.SendPhoneCopy
        !server.saved -> if (onPhone.isEmpty) SyncDecision.Nothing else SyncDecision.SendPhoneCopy
        server.organization == onPhone -> SyncDecision.Nothing
        else -> SyncDecision.UseServerCopy(server.organization)
    }
