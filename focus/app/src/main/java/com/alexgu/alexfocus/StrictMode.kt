package com.alexgu.alexfocus

/** What strict mode does when something comes to the screen during Focus mode. */
object StrictMode {
    enum class Reaction { NOTHING, CLOSE_SHADE, GO_HOME }

    /** The part of Android that draws the notification shade (and also the lock screen and volume slider). */
    private const val SYSTEM_UI = "com.android.systemui"

    /** The screens that could switch Focus mode off: Settings and the screens that uninstall apps. */
    val ESCAPE_ROUTES = setOf(
        "com.android.settings",
        "com.samsung.accessibility",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
    )

    /** Nothing is touched while the phone is locked, so unlocking it and emergency calls work as always. */
    fun reactionTo(packageName: String, phoneLocked: Boolean): Reaction =
        when {
            phoneLocked -> Reaction.NOTHING
            packageName == SYSTEM_UI -> Reaction.CLOSE_SHADE
            packageName in ESCAPE_ROUTES -> Reaction.GO_HOME
            else -> Reaction.NOTHING
        }
}
