package com.alexgu.alexfocus

import android.content.SharedPreferences
import androidx.core.content.edit

/** What Alex has chosen about Focus mode, and the unlocks and streak, kept on the phone. */
class RulesStore(private val preferences: SharedPreferences) {
    /** Package names of the apps that stay usable during Focus mode, besides the phone. */
    var allowedApps: Set<String>
        // A copy, because Android does not allow changing the set it hands out.
        get() = preferences.getStringSet(ALLOWED_APPS, emptySet()).orEmpty().toSet()
        set(value) = preferences.edit { putStringSet(ALLOWED_APPS, value) }

    var strict: Boolean
        get() = preferences.getBoolean(STRICT, false)
        set(value) = preferences.edit { putBoolean(STRICT, value) }

    var unlocksLeft: Int
        get() = preferences.getInt(UNLOCKS_LEFT, FocusRules.STARTING_UNLOCKS)
        set(value) = preferences.edit { putInt(UNLOCKS_LEFT, value) }

    var streak: Int
        get() = preferences.getInt(STREAK, 0)
        set(value) = preferences.edit { putInt(STREAK, value) }

    private companion object {
        const val ALLOWED_APPS = "allowedApps"
        const val STRICT = "strict"
        const val UNLOCKS_LEFT = "unlocksLeft"
        const val STREAK = "streak"
    }
}
