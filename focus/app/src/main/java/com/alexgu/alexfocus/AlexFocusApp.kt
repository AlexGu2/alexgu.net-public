package com.alexgu.alexfocus

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import androidx.core.content.edit
import java.io.File

/** The default server: the same home server as Alex Photos, which also serves the dashboard. */
const val DEFAULT_SERVER = "https://dashboard.alexgu.net"

/** The focus timer that is running now, if any. Kept on disk so it survives the app being closed or the phone restarting. */
class ActiveFocusStore(private val preferences: SharedPreferences) {
    fun get(): ActiveFocus? =
        if (preferences.contains(STARTED_AT)) {
            ActiveFocus(
                preferences.getLong(STARTED_AT, 0),
                preferences.getInt(PLANNED_SECONDS, 0),
                Blocking.entries.firstOrNull { it.name == preferences.getString(BLOCKING, null) } ?: Blocking.EVERYTHING,
                preferences.getInt(POMODORO_ROUND, 0),
                preferences.getBoolean(ON_BREAK, false),
            )
        } else {
            null
        }

    fun set(active: ActiveFocus) {
        preferences.edit {
            putLong(STARTED_AT, active.startedAt)
            putInt(PLANNED_SECONDS, active.plannedSeconds)
            putString(BLOCKING, active.blocking.name)
            putInt(POMODORO_ROUND, active.pomodoroRound)
            putBoolean(ON_BREAK, active.onBreak)
        }
    }

    fun clear() {
        preferences.edit { clear() }
    }

    private companion object {
        const val STARTED_AT = "startedAt"
        const val PLANNED_SECONDS = "plannedSeconds"
        const val BLOCKING = "blocking"
        const val POMODORO_ROUND = "pomodoroRound"
        const val ON_BREAK = "onBreak"
    }
}

/** The server address and the login the server gave this phone. The password itself is never kept. */
class AppSettings(private val preferences: SharedPreferences) {
    var serverAddress: String
        get() = preferences.getString(SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER
        set(value) = preferences.edit { putString(SERVER, value) }

    var token: String?
        get() = preferences.getString(TOKEN, null)
        set(value) = preferences.edit { putString(TOKEN, value) }

    val deviceName: String get() = "Alex Dashboard on ${Build.MODEL}"

    val isLoggedIn: Boolean get() = token != null

    fun client(): ServerClient = ServerClient(serverAddress, token)

    private companion object {
        const val SERVER = "server"
        const val TOKEN = "token"
    }
}

class AlexFocusApp : Application() {
    val sessions: SessionStore by lazy { SessionStore(File(filesDir, "sessions.json")) }
    val lifts: LiftStore by lazy { LiftStore(File(filesDir, "lifts.json")) }
    val active: ActiveFocusStore by lazy { ActiveFocusStore(getSharedPreferences("focus", Context.MODE_PRIVATE)) }
    val rules: RulesStore by lazy { RulesStore(getSharedPreferences("rules", Context.MODE_PRIVATE)) }
    val settings: AppSettings by lazy { AppSettings(getSharedPreferences("settings", Context.MODE_PRIVATE)) }
}

val Context.focusApp: AlexFocusApp get() = applicationContext as AlexFocusApp
