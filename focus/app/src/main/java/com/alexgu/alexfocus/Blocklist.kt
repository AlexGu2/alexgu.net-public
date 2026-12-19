package com.alexgu.alexfocus

/** Decides which apps get covered while Focus mode is on. */
object Blocklist {
    /** Apps that always stay usable: the system's own screens and the phone, so calls and emergencies always work. */
    val ALWAYS_ALLOWED = setOf(
        "android",
        "com.android.systemui",
        "com.android.incallui",
        "com.samsung.android.incallui",
        "com.android.emergency",
        "com.samsung.android.emergency",
        // The pop-up that asks for a permission, so an allowed app can still ask.
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.dialer",
    )

    /** The social media apps No socials mode covers, by their Play Store package names. */
    val SOCIAL_APPS = setOf(
        "com.zhiliaoapp.musically", // TikTok
        "com.ss.android.ugc.trill", // TikTok, as sold in some countries
        "com.instagram.android",
        "com.instagram.barcelona", // Threads
        "com.substack.app",
        "com.twitter.android", // X
        "com.facebook.katana", // Facebook
        "com.facebook.lite",
        "com.snapchat.android",
        "com.reddit.frontpage",
        "com.google.android.youtube",
        "com.discord",
        "com.bereal.ft",
        "com.pinterest",
        "com.linkedin.android",
    )

    /**
     * True when the app now in front must be covered. Nothing known yet means nothing to cover. Covering everything
     * spares only the allowed apps; No socials mode covers the social apps and nothing else.
     */
    fun shouldCover(foregroundPackage: String?, allowed: Set<String>, blocking: Blocking = Blocking.EVERYTHING): Boolean =
        foregroundPackage != null &&
            when (blocking) {
                Blocking.EVERYTHING -> foregroundPackage !in allowed
                Blocking.SOCIALS -> foregroundPackage in SOCIAL_APPS
            }

    /** How the screens name what is covered: "Other apps" or "Social apps". */
    fun coveredApps(blocking: Blocking): String = if (blocking == Blocking.SOCIALS) "Social apps" else "Other apps"
}

/** Follows which app is in front, from the system's stream of "this app came to the front" events. */
class ForegroundTracker(initial: String? = null) {
    var current: String? = initial
        private set

    /** `events` are (isResumed, package) in time order; only apps coming to the front change the answer. */
    fun update(events: List<Pair<Boolean, String>>): String? {
        for ((resumed, packageName) in events) {
            if (resumed) current = packageName
        }
        return current
    }
}
