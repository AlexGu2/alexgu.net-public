package com.alexgu.alexphotos

import android.content.ContentResolver
import android.content.Context
import android.location.Geocoder
import android.media.ExifInterface
import android.os.Build
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Remembers where each picture on the phone was taken (read once from the picture's own file) and what the places are
 * called, in files on the phone. A picture keeps its place after it is removed from the phone, which a fresh read of
 * the files could not give back.
 */
class PlaceIndex(context: Context) {
    private val appContext = context.applicationContext
    private val locationFile = File(context.filesDir, "places-locations.txt")
    private val noLocationFile = File(context.filesDir, "places-none.txt")
    private val nameFile = File(context.filesDir, "places-names.txt")

    fun locations(): Map<String, LatLon> = Places.decodeLocations(readText(locationFile))

    fun names(): Map<String, String> =
        readText(nameFile).orEmpty().lines().mapNotNull { line ->
            val cell = line.substringBefore('\t')
            val name = line.substringAfter('\t', "")
            if (cell.isNotEmpty() && name.isNotEmpty()) cell to name else null
        }.toMap()

    /**
     * Reads the location of every photo not looked at before, then names any new places. Returns false if nothing new
     * was learned. Videos are skipped.
     */
    suspend fun scan(resolver: ContentResolver, items: List<MediaItem>): Boolean {
        val known = locations().toMutableMap()
        val without = readText(noLocationFile).orEmpty().lines().filter { it.isNotEmpty() }.toMutableSet()
        var changed = false
        for (item in items) {
            if (item.isVideo) continue
            val key = item.key().favoriteKey()
            if (key in known || key in without) continue
            val place = locationOf(resolver, item)
            if (place == null) without += key else known[key] = place
            changed = true
        }
        if (!changed) return false
        locationFile.writeText(Places.encodeLocations(known))
        noLocationFile.writeText(without.joinToString("\n"))
        nameNewPlaces(known.values.map { Places.cellOf(it) }.toSet())
        return true
    }

    private fun locationOf(resolver: ContentResolver, item: MediaItem): LatLon? =
        try {
            item.asUploadSource(resolver).open().use { stream ->
                val found = FloatArray(2)
                if (ExifInterface(stream).getLatLong(found)) LatLon(found[0].toDouble(), found[1].toDouble()) else null
            }
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }

    private suspend fun nameNewPlaces(cells: Set<String>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || !Geocoder.isPresent()) return
        val names = names().toMutableMap()
        val geocoder = Geocoder(appContext, Locale.getDefault())
        for (cell in cells) {
            if (cell in names) continue
            val (latitude, longitude) = cell.split(',').map { it.toDouble() }
            val name = suspendCancellableCoroutine { waiting ->
                try {
                    geocoder.getFromLocation(latitude, longitude, 1) { addresses ->
                        val address = addresses.firstOrNull()
                        waiting.resume(address?.locality ?: address?.subAdminArea ?: address?.adminArea ?: address?.countryName)
                    }
                } catch (_: IOException) {
                    waiting.resume(null)
                }
            }
            if (name != null) names[cell] = name
        }
        nameFile.writeText(names.entries.joinToString("\n") { (cell, name) -> "$cell\t$name" })
    }

    private fun readText(file: File): String? = try {
        if (file.exists()) file.readText() else null
    } catch (_: IOException) {
        null
    }
}
