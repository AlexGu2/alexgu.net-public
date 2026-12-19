package com.alexgu.alexphotos

import android.content.Context

/** The few things the app remembers between runs. */
class AppSettings(context: Context) {
    private val preferences = context.getSharedPreferences("alex-photos", Context.MODE_PRIVATE)

    var serverAddress: String
        get() = preferences.getString(SERVER_ADDRESS_KEY, "").orEmpty()
        set(value) = preferences.edit().putString(SERVER_ADDRESS_KEY, value).apply()

    /**
     * Optional second address for the same server, inside a WireGuard tunnel (for example http://10.8.0.1:8080). The app
     * uses it only while it answers; empty means off.
     */
    var privateAddress: String
        get() = preferences.getString(PRIVATE_ADDRESS_KEY, "").orEmpty()
        set(value) = preferences.edit().putString(PRIVATE_ADDRESS_KEY, value).apply()

    /** Proof of having logged in, given by the server; the password itself is never kept. */
    var authToken: String
        get() = preferences.getString(AUTH_TOKEN_KEY, "").orEmpty()
        set(value) = preferences.edit().putString(AUTH_TOKEN_KEY, value).apply()

    /** Pictures marked with the heart, by [FileKey.favoriteKey]. */
    var favorites: Set<String>
        get() = preferences.getString(FAVORITES_KEY, "").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()
        set(value) = preferences.edit().putString(FAVORITES_KEY, value.joinToString("\n")).apply()

    /** Pictures kept in an earlier Clean up, by [favoriteKey], so a later one does not show them again. */
    var keptInCleanUp: Set<String>
        get() = preferences.getString(KEPT_IN_CLEAN_UP_KEY, "").orEmpty().split('\n').filter { it.isNotEmpty() }.toSet()
        set(value) = preferences.edit().putString(KEPT_IN_CLEAN_UP_KEY, value.joinToString("\n")).apply()

    /** How the person has chosen the app to look; the normal look until they change something. */
    var appearance: Appearance
        get() = Appearance.decode(preferences.getString(APPEARANCE_KEY, null))
        set(value) = preferences.edit().putString(APPEARANCE_KEY, value.sanitized().encode()).apply()

    /** When a backup last finished without a problem, in milliseconds; 0 if none has. */
    var lastGoodBackupAt: Long
        get() = preferences.getLong(LAST_GOOD_BACKUP_KEY, 0L)
        set(value) = preferences.edit().putLong(LAST_GOOD_BACKUP_KEY, value).apply()

    /** Pictures hidden in the Locked album. */
    var lockedPictures: LockedPictures
        get() = LockedPictures.decode(preferences.getString(LOCKED_PICTURES_KEY, null))
        set(value) = preferences.edit().putString(LOCKED_PICTURES_KEY, value.encode()).apply()

    /** True while a change to the albums or Locked list has not reached the server yet, so a later sync sends it. */
    var organizationPending: Boolean
        get() = preferences.getBoolean(ORGANIZATION_PENDING_KEY, false)
        set(value) = preferences.edit().putBoolean(ORGANIZATION_PENDING_KEY, value).apply()

    /** The albums the person made by hand. */
    var customAlbums: CustomAlbums
        get() = CustomAlbums.decode(preferences.getString(CUSTOM_ALBUMS_KEY, null))
        set(value) = preferences.edit().putString(CUSTOM_ALBUMS_KEY, value.encode()).apply()

    /** When the person last tapped "Not now" on the low-storage card, in milliseconds; 0 if never. */
    var storageNudgeDismissedAt: Long
        get() = preferences.getLong(STORAGE_NUDGE_DISMISSED_KEY, 0L)
        set(value) = preferences.edit().putLong(STORAGE_NUDGE_DISMISSED_KEY, value).apply()

    /** On by default: a daily check that tells the person when backups have stopped or the server is nearly full. */
    var healthAlerts: Boolean
        get() = preferences.getBoolean(HEALTH_ALERTS_KEY, true)
        set(value) = preferences.edit().putBoolean(HEALTH_ALERTS_KEY, value).apply()

    /** Off until the person turns it on: new pictures are then backed up in the background. */
    var autoBackup: Boolean
        get() = preferences.getBoolean(AUTO_BACKUP_KEY, false)
        set(value) = preferences.edit().putBoolean(AUTO_BACKUP_KEY, value).apply()

    /** Off by default: backups wait for Wi-Fi so they do not use up mobile data. */
    var backUpOnMobileData: Boolean
        get() = preferences.getBoolean(BACK_UP_ON_MOBILE_DATA_KEY, false)
        set(value) = preferences.edit().putBoolean(BACK_UP_ON_MOBILE_DATA_KEY, value).apply()

    /** On by default: opening pictures that are only on the server is something the person does on purpose. */
    var browseOnMobileData: Boolean
        get() = preferences.getBoolean(BROWSE_ON_MOBILE_DATA_KEY, true)
        set(value) = preferences.edit().putBoolean(BROWSE_ON_MOBILE_DATA_KEY, value).apply()

    /** Which items the next backup should cover; null means everything on the phone. */
    var requestedIds: Set<Long>?
        get() = preferences.getString(REQUESTED_IDS_KEY, null)
            ?.split(',')
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
        set(value) = preferences.edit().apply {
            if (value == null) remove(REQUESTED_IDS_KEY) else putString(REQUESTED_IDS_KEY, value.joinToString(","))
        }.apply()

    private companion object {
        const val SERVER_ADDRESS_KEY = "server-address"
        const val PRIVATE_ADDRESS_KEY = "private-address"
        const val AUTH_TOKEN_KEY = "auth-token"
        const val FAVORITES_KEY = "favorites"
        const val REQUESTED_IDS_KEY = "requested-ids"
        const val KEPT_IN_CLEAN_UP_KEY = "kept-in-clean-up"
        const val LOCKED_PICTURES_KEY = "locked-pictures"
        const val CUSTOM_ALBUMS_KEY = "custom-albums"
        const val ORGANIZATION_PENDING_KEY = "organization-pending"
        const val STORAGE_NUDGE_DISMISSED_KEY = "storage-nudge-dismissed"
        const val LAST_GOOD_BACKUP_KEY = "last-good-backup"
        const val HEALTH_ALERTS_KEY = "health-alerts"
        const val APPEARANCE_KEY = "appearance"
        const val AUTO_BACKUP_KEY = "auto-backup"
        const val BACK_UP_ON_MOBILE_DATA_KEY = "back-up-on-mobile-data"
        const val BROWSE_ON_MOBILE_DATA_KEY = "browse-on-mobile-data"
    }
}
