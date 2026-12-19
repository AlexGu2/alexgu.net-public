package com.alexgu.alexfocus

import android.content.Context
import android.media.RingtoneManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The countdown between sets. Lives outside the screen, so it keeps going while another tab is open. */
object RestTimer {
    const val DEFAULT_SECONDS = 150
    const val STEP_SECONDS = 15

    /** When the rest ends, in milliseconds since 1970; 0 when no rest is running. */
    var endsAt by mutableLongStateOf(0L)
        private set
    var length by mutableStateOf(DEFAULT_SECONDS)

    private val handler = Handler(Looper.getMainLooper())
    private var finish: Runnable? = null

    fun start(context: Context, now: Long = System.currentTimeMillis()) = until(context, now + length * 1000L)

    fun add(context: Context, seconds: Int) = until(context, endsAt + seconds * 1000L)

    fun stop() {
        finish?.let(handler::removeCallbacks)
        finish = null
        endsAt = 0L
    }

    private fun until(context: Context, time: Long) {
        stop()
        endsAt = time
        val application = context.applicationContext
        val ring = Runnable {
            endsAt = 0L
            RingtoneManager.getRingtone(application, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))?.play()
        }
        finish = ring
        handler.postDelayed(ring, (time - System.currentTimeMillis()).coerceAtLeast(0))
    }
}
