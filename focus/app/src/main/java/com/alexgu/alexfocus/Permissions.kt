package com.alexgu.alexfocus

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri

/** What Focus mode needs from the phone (three things, and a fourth for strict mode), and the Settings screens where Alex turns them on. */
object Permissions {
    /** Lets Alex Focus see which app is in front. */
    fun usageAccessGranted(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        return usageAccessMode(appOps, context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    // Android 16 added checkOpNoThrow with an attribution tag and marked the older call deprecated; phones before
    // Android 16 only have the older one, and this app supports Android 11 and up, so each is used where it exists.
    @Suppress("DEPRECATION")
    private fun usageAccessMode(appOps: AppOpsManager, packageName: String): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName, null)
        } else {
            appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        }

    /** Lets Alex Focus draw its screen over other apps. */
    fun overlayGranted(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun notificationsGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun allGranted(context: Context): Boolean =
        usageAccessGranted(context) && overlayGranted(context) && notificationsGranted(context)

    /** Whether Alex has switched on the accessibility service that strict mode uses. */
    fun strictModeGranted(context: Context): Boolean {
        val service = ComponentName(context, StrictModeService::class.java)
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == service }
    }

    fun strictModeSettings(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)

    fun usageAccessSettings(context: Context): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, "package:${context.packageName}".toUri())

    fun overlaySettings(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:${context.packageName}".toUri())
}
