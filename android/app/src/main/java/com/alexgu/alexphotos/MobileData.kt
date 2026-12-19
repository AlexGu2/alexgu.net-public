package com.alexgu.alexphotos

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

/**
 * True when the phone's connection is metered, which is what mobile data is. Home Wi-Fi is not metered; a Wi-Fi
 * connection to a phone's hotspot is, which is the right thing to protect too.
 */
fun isOnMobileData(context: Context): Boolean {
    val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork ?: return false) ?: return false
    return !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
}

/** Whether something the person has not allowed on mobile data must wait for Wi-Fi. */
fun mustWaitForWifi(onMobileData: Boolean, allowedOnMobileData: Boolean): Boolean = onMobileData && !allowedOnMobileData

const val WAIT_FOR_WIFI_BACKUP_MESSAGE = "You're on mobile data, so backups wait for Wi-Fi. You can change this in Settings."
const val WAIT_FOR_WIFI_BROWSE_MESSAGE = "You're on mobile data, so pictures that are only on the server wait for Wi-Fi. You can change this in Settings."
