package com.alexgu.alexfocus

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

/** Every finished focus session, kept in a file on the phone so nothing is lost while offline or after a restart. */
class SessionStore(private val file: File) {
    @Synchronized
    fun all(): List<FocusSession> {
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            (0 until array.length()).map { index ->
                val entry = array.getJSONObject(index)
                FocusSession(
                    id = entry.getString("id"),
                    startedAt = entry.getLong("startedAt"),
                    seconds = entry.getInt("seconds"),
                    plannedSeconds = entry.getInt("plannedSeconds"),
                    uploaded = entry.optBoolean("uploaded", false),
                )
            }
        } catch (_: Exception) {
            // A damaged file must not stop the app; the sessions already on the server are safe.
            emptyList()
        }
    }

    /** Saves a session. One that is already there (same id) is left alone. */
    @Synchronized
    fun add(session: FocusSession) {
        val current = all()
        if (current.any { it.id == session.id }) return
        save(current + session)
    }

    fun pending(): List<FocusSession> = all().filter { !it.uploaded }

    @Synchronized
    fun markUploaded(ids: Set<String>) {
        save(all().map { if (it.id in ids) it.copy(uploaded = true) else it })
    }

    fun secondsOn(day: LocalDate, zone: ZoneId = ZoneId.systemDefault()): Int =
        all()
            .filter { Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate() == day }
            .sumOf { it.seconds }

    private fun save(sessions: List<FocusSession>) {
        val array = JSONArray()
        for (session in sessions) {
            array.put(
                JSONObject()
                    .put("id", session.id)
                    .put("startedAt", session.startedAt)
                    .put("seconds", session.seconds)
                    .put("plannedSeconds", session.plannedSeconds)
                    .put("uploaded", session.uploaded),
            )
        }
        // Write a new file and swap it in, so a crash half way never leaves a broken file.
        val temporary = File(file.parentFile, file.name + ".new")
        temporary.writeText(array.toString())
        if (!temporary.renameTo(file)) {
            file.delete()
            check(temporary.renameTo(file)) { "Could not save the focus sessions." }
        }
    }
}
