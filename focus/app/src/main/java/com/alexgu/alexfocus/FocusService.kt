package com.alexgu.alexfocus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telecom.TelecomManager

/**
 * Runs while Focus mode is on. Twice a second it looks at which app is in front and, if it is not one that is always
 * allowed, draws the Focus screen over it. When the timer reaches zero it ends Focus mode.
 */
class FocusService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tracker = ForegroundTracker()
    private var allowed: Set<String> = emptySet()
    private var lastEventTime = 0L
    private var overlay: CoverOverlay? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!checkOnce()) return
            handler.postDelayed(this, POLL_MILLISECONDS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(ACTIVE_CHANNEL, "Focus mode running", NotificationManager.IMPORTANCE_LOW),
        )
        manager.createNotificationChannel(
            NotificationChannel(DONE_CHANNEL, "Focus finished", NotificationManager.IMPORTANCE_DEFAULT),
        )
        overlay = CoverOverlay(this, onOpenPhone = ::openPhone, onOpenFocus = ::openApp, onOpenAllowed = ::openAllowed)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val active = focusApp.active.get()
        if (active == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = runningNotification(active, System.currentTimeMillis())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            // Before Android 14 the service type comes only from the manifest.
            startForeground(NOTIFICATION_ID, notification)
        }
        allowed = allowedPackages()
        overlay?.allowedApps = AllowedApps.choices(this).filter { it.packageName in focusApp.rules.allowedApps }
        handler.removeCallbacks(tick)
        handler.post(tick)
        // If Android stops the service, it starts it again and the timer, kept on disk, carries on.
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        overlay?.hide()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** One look at the clock and the screen. Returns false when Focus mode has ended and the loop should stop. */
    private fun checkOnce(): Boolean {
        val now = System.currentTimeMillis()
        val active = focusApp.active.get()
        if (active == null) {
            stopSelf()
            return false
        }
        if (active.isPomodoro && FocusTimer.isFinished(active, now)) {
            val next = FocusController.advancePomodoro(this, now)
            announcePomodoro(active, next)
            chime()
            if (next == null) return false
            overlay?.hide()
            return true
        }
        if (FocusTimer.isFinished(active, now)) {
            val session = FocusController.end(this, now)
            if (session != null) announceFinished(session)
            return false
        }
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, runningNotification(active, now))
        if (Permissions.usageAccessGranted(this) && Permissions.overlayGranted(this)) {
            if (!active.onBreak && Blocklist.shouldCover(foregroundPackage(now), allowed, active.blocking)) {
                overlay?.show(FocusTimer.clock(FocusTimer.shownSeconds(active, now)), coverCaption(active))
            } else {
                overlay?.hide()
            }
        }
        return true
    }

    /** The app now in front, from Android's usage events (the system keeps a log of apps coming to the front). */
    private fun foregroundPackage(now: Long): String? {
        val manager = getSystemService(UsageStatsManager::class.java)
        val from = if (lastEventTime == 0L) now - FIRST_LOOK_BACK_MILLISECONDS else lastEventTime - OVERLAP_MILLISECONDS
        val events = manager.queryEvents(from, now)
        val event = UsageEvents.Event()
        val seen = mutableListOf<Pair<Boolean, String>>()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> seen += true to event.packageName
                UsageEvents.Event.ACTIVITY_PAUSED -> seen += false to event.packageName
            }
        }
        lastEventTime = now
        return tracker.update(seen)
    }

    /** The apps that stay usable: this one, the phone app, the system's own screens, and the ones Alex chose. */
    private fun allowedPackages(): Set<String> {
        val packages = HashSet(Blocklist.ALWAYS_ALLOWED)
        packages += packageName
        packages += focusApp.rules.allowedApps
        getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { packages += it }
        return packages
    }

    private fun openPhone() {
        startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openAllowed(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName) ?: return
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun openApp() {
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }

    private fun openAppIntent(): PendingIntent =
        PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun coverCaption(active: ActiveFocus): String =
        if (active.isOpenEnded) {
            "so far. ${Blocklist.coveredApps(active.blocking)} are covered until you end Focus mode."
        } else {
            "left. ${Blocklist.coveredApps(active.blocking)} are covered until the timer ends."
        }

    private fun runningNotification(active: ActiveFocus, now: Long): Notification =
        Notification.Builder(this, ACTIVE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_focus)
            .setContentTitle(runningTitle(active))
            .setContentText(runningText(active, now))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun runningTitle(active: ActiveFocus): String =
        when {
            active.isPomodoro -> Pomodoro.title(active)
            active.blocking == Blocking.SOCIALS -> "No socials mode is on"
            else -> "Focus mode is on"
        }

    private fun runningText(active: ActiveFocus, now: Long): String {
        val clock = FocusTimer.clock(FocusTimer.shownSeconds(active, now))
        return when {
            active.onBreak -> "$clock left. Every app is open until the break ends."
            else -> "$clock ${if (active.isOpenEnded) "so far" else "left"}. ${Blocklist.coveredApps(active.blocking)} are covered."
        }
    }

    /** A short chime between a round and a break, played as ordinary media audio (not as a notification sound). */
    private fun chime() {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            player.setDataSource(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            player.setOnCompletionListener { it.release() }
            player.setOnErrorListener { failed, _, _ -> failed.release().let { true } }
            player.prepare()
            player.start()
        } catch (problem: java.io.IOException) {
            player.release()
        }
    }

    /** Buzzes when a Pomodoro round or break ends, saying what starts now. */
    private fun announcePomodoro(finished: ActiveFocus, next: ActiveFocus?) {
        val (title, text) = when {
            next == null -> "Pomodoro finished" to "You finished all ${Pomodoro.ROUNDS} rounds. Other apps are open again."
            next.onBreak -> Pomodoro.title(next) to "Round ${finished.pomodoroRound} done. Apps are open for ${next.plannedSeconds / 60} minutes."
            else -> Pomodoro.title(next) to "Break over. ${Blocklist.coveredApps(next.blocking)} are covered again."
        }
        val notification = Notification.Builder(this, DONE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_focus)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(DONE_NOTIFICATION_ID, notification)
    }

    private fun announceFinished(session: FocusSession) {
        val minutes = session.seconds / 60
        val notification = Notification.Builder(this, DONE_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_focus)
            .setContentTitle("Focus finished")
            .setContentText("You focused for $minutes ${if (minutes == 1) "minute" else "minutes"}. Other apps are open again.")
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(DONE_NOTIFICATION_ID, notification)
    }

    private companion object {
        const val ACTIVE_CHANNEL = "focus-running"
        const val DONE_CHANNEL = "focus-finished"
        const val NOTIFICATION_ID = 1
        const val DONE_NOTIFICATION_ID = 2
        const val POLL_MILLISECONDS = 500L
        const val FIRST_LOOK_BACK_MILLISECONDS = 60_000L
        const val OVERLAP_MILLISECONDS = 2_000L
    }
}
