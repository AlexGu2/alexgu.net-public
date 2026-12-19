package com.alexgu.alexfocus

import android.content.Context
import android.content.Intent

/** An app on the phone that can be opened from its icon. */
data class InstalledApp(val packageName: String, val name: String)

object AllowedApps {
    /** The apps Alex can choose to keep usable, by name. Settings and Alex Focus itself are not choices. */
    fun choices(context: Context): List<InstalledApp> {
        val manager = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return manager.queryIntentActivities(launcher, 0)
            .map { InstalledApp(it.activityInfo.packageName, it.loadLabel(manager).toString()) }
            .filter { it.packageName != context.packageName && it.packageName !in StrictMode.ESCAPE_ROUTES }
            .distinctBy { it.packageName }
            .sortedBy { it.name.lowercase() }
    }
}
